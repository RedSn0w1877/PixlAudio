package com.theveloper.pixelplay.data.social.web

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.social.web.FakeSpotify.Companion.tokenJson
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class WebPlayerTokenProviderTest {
    private val session = FakeSession()
    private val spotify = FakeSpotify()

    private fun TestScope.clock(): () -> Long = { NOW_MS + currentTime }
    private fun TestScope.provider() = WebPlayerTokenProvider(session, spotify.healthy(clock()), clock())
    private fun TokenOutcome.access() = (this as TokenOutcome.Ok).token.accessToken

    @Test
    fun `everyone who asks at once shares one sign-in`() = runTest {
        val tokens = provider()
        val got = List(8) { async { tokens.token().access() } }.awaitAll()
        assertThat(got.toSet()).containsExactly("token-1")
        assertThat(spotify.count("/api/token")).isEqualTo(1)
        assertThat(spotify.count("clienttoken")).isEqualTo(1)
    }

    @Test
    fun `the request carries the cookie, a code on Spotify's clock, and the live version`() = runTest {
        val serverMs = NOW_MS + 10 * 60_000L // the phone is ten minutes slow
        val tokens = provider()
        spotify.on("/api/server-time") { WebResponse(200, """{"serverTime":${serverMs / 1000}}""") }
        spotify.on("/api/token", 200, tokenJson("t", serverMs + 3_600_000L))
        val token = (tokens.token() as TokenOutcome.Ok).token
        val request = spotify.requests.first { "/api/token" in it.url }
        val code = WebPlayerTotp.code(WebPlayerTotp.keyFromSecret(WebPlayerSecret.BUNDLED.secret), serverMs)
        assertThat(request.headers["Cookie"]).isEqualTo("sp_dc=cookie-1")
        assertThat(request.url).contains("reason=init&productType=web-player&totp=$code&totpServer=$code&totpVer=61")
        assertThat(token.clientVersion).isEqualTo("1.3.17.5.gabc")
        assertThat(token.clientToken).isEqualTo("ct")
        assertThat(tokens.clockOffsetMs).isGreaterThan(9 * 60_000L)
        // Still an hour on this phone, whatever its clock says.
        advanceTimeBy(50 * 60_000L)
        tokens.token()
        assertThat(spotify.count("/api/token")).isEqualTo(1)
    }

    @Test
    fun `a token is replaced shortly before it ends`() = runTest {
        val tokens = provider()
        assertThat(tokens.token().access()).isEqualTo("token-1")
        advanceTimeBy(58 * 60_000L)
        assertThat(tokens.token().access()).isEqualTo("token-1")
        advanceTimeBy(90_000L)
        assertThat(tokens.token().access()).isEqualTo("token-2")
    }

    @Test
    fun `a rejected token is replaced once, however many report it`() = runTest {
        val tokens = provider()
        val old = tokens.token().access()
        val got = List(5) { async { tokens.token(rejected = old).access() } }.awaitAll()
        assertThat(got.toSet()).containsExactly("token-2")
        assertThat(spotify.count("/api/token")).isEqualTo(2)
    }

    @Test
    fun `not connected asks nothing`() = runTest {
        session.cookie = null
        assertThat(provider().token()).isEqualTo(TokenOutcome.NotConnected)
        assertThat(spotify.requests).isEmpty()
    }

    @Test
    fun `trouble never ends the sign-in`() = runTest {
        val tokens = provider()
        val troubles = listOf<() -> Unit>(
            { spotify.offline("/api/token") },
            { spotify.on("/api/token", 503) },
            { spotify.on("/api/token", 302) },
            { spotify.on("/api/token", 200, "<html>Welcome to Hotel Wi-Fi</html>") },
            { spotify.on("/api/token", 429, "", "Retry-After" to "7") },
        )
        for (trouble in troubles) {
            trouble()
            assertThat(tokens.token()).isInstanceOf(TokenOutcome.Unavailable::class.java)
            assertThat(session.expired).isFalse()
            advanceTimeBy(60_000L)
        }
        spotify.on("/api/token", 200, tokenJson("back", NOW_MS + currentTime + 3_600_000L))
        assertThat(tokens.token().access()).isEqualTo("back")
    }

    @Test
    fun `one refusal of the cookie is checked again before it counts`() = runTest {
        val tokens = provider()
        var asked = 0
        spotify.on("/api/token") { if (++asked == 1) WebResponse(401, "") else WebResponse(200, tokenJson("ok", NOW_MS + 3_600_000L)) }
        assertThat(tokens.token().access()).isEqualTo("ok")
        assertThat(session.expired).isFalse()
    }

    @Test
    fun `two refusals, or anonymous tokens for our cookie, end it`() = runTest {
        val tokens = provider()
        spotify.on("/api/token", 401)
        assertThat(tokens.token()).isEqualTo(TokenOutcome.Expired)
        assertThat(session.expired).isTrue()

        session.signIn("cookie-2")
        spotify.on("/api/token", 200, tokenJson("anon", NOW_MS + 3_600_000L, anonymous = true))
        assertThat(tokens.token()).isEqualTo(TokenOutcome.Expired)
        assertThat(session.expired).isTrue()
    }

    @Test
    fun `a dead cookie is recognised by the redirect Spotify answers it with`() = runTest {
        val tokens = provider()
        // As answered live on 22 December 2026; a hotel's redirect is not that.
        spotify.on("/api/token", 302, "", "Location" to "https://login.hotel.example/?_authfailed=1")
        assertThat(tokens.token()).isInstanceOf(TokenOutcome.Unavailable::class.java)
        advanceTimeBy(60_000L)
        spotify.on(
            "/api/token", 302, "",
            "Location" to "https://open.spotify.com/api/token?reason=init&productType=web-player&totp=1&totpServer=1&totpVer=61&_authfailed=1",
            "Set-Cookie" to "sp_dc=; Max-Age=0; Domain=.spotify.com",
        )
        assertThat(tokens.token()).isEqualTo(TokenOutcome.Expired)
        assertThat(session.expired).isTrue()
        assertThat(session.cookie).isEqualTo("cookie-1")
    }

    @Test
    fun `a sign-in that lands while the old cookie is refused is not marked expired`() = runTest {
        val tokens = provider()
        spotify.on("/api/token") {
            if (it.headers["Cookie"] == "sp_dc=cookie-1") WebResponse(401, "") else WebResponse(200, tokenJson("fresh", NOW_MS + 3_600_000L))
        }
        val outcome = async { tokens.token() }
        advanceTimeBy(500L)
        session.signIn("cookie-2")
        assertThat(outcome.await().access()).isEqualTo("fresh")
        assertThat(session.expired).isFalse()
    }

    @Test
    fun `429 is waited out without asking again`() = runTest {
        val tokens = provider()
        spotify.on("/api/token", 429, "", "Retry-After" to "20")
        assertThat((tokens.token() as TokenOutcome.Unavailable).retryAfterMs).isEqualTo(20_000L)
        advanceTimeBy(5_000L)
        assertThat((tokens.token() as TokenOutcome.Unavailable).retryAfterMs).isEqualTo(15_000L)
        assertThat(spotify.count("/api/token")).isEqualTo(1)
        advanceTimeBy(15_000L)
        spotify.on("/api/token", 200, tokenJson("later", NOW_MS + 3_600_000L))
        assertThat(tokens.token().access()).isEqualTo("later")
    }

    @Test
    fun `a rotated secret is found in the web player and kept`() = runTest {
        val tokens = provider()
        spotify.on("web-player.1.js", 200, """x=[{secret:'newSecret',version:62},{secret:'old',version:61}]""")
        spotify.on("/api/token") {
            if ("totpVer=62" in it.url) WebResponse(200, tokenJson("found", NOW_MS + 3_600_000L)) else WebResponse(400, "")
        }
        assertThat(tokens.token().access()).isEqualTo("found")
        assertThat(session.discovered).isEqualTo(WebPlayerSecret(62, "newSecret"))
        assertThat(session.expired).isFalse()
    }

    @Test
    fun `when no secret works the web player isn't downloaded over and over`() = runTest {
        val tokens = provider()
        spotify.on("web-player.1.js", 200, "nothing here")
        spotify.on("/api/token", 400)
        repeat(10) {
            assertThat(tokens.token()).isInstanceOf(TokenOutcome.Unavailable::class.java)
            advanceTimeBy(60_000L)
        }
        assertThat(spotify.count("web-player.1.js")).isEqualTo(1)
        assertThat(session.expired).isFalse()
    }

    @Test
    fun `a look for the new secret that was cut short is made again soon`() = runTest {
        val tokens = provider()
        spotify.on("/api/token") {
            if ("totpVer=62" in it.url) WebResponse(200, tokenJson("found", NOW_MS + 3_600_000L)) else WebResponse(400, "")
        }
        // The listener leaves in the middle of the download.
        spotify.on("web-player.1.js", 200, """x=[{secret:'newSecret',version:62}]""")
        val visit = launch { tokens.token() }
        while (spotify.count("web-player.1.js") == 0) advanceTimeBy(10L)
        visit.cancel()
        // The connection breaks during the next one.
        advanceTimeBy(46_000L)
        spotify.offline("web-player.1.js")
        assertThat(tokens.token()).isInstanceOf(TokenOutcome.Unavailable::class.java)
        assertThat(spotify.count("web-player.1.js")).isEqualTo(2)
        advanceTimeBy(46_000L)
        spotify.on("web-player.1.js", 200, """x=[{secret:'newSecret',version:62}]""")
        assertThat(tokens.token().access()).isEqualTo("found")
    }

    @Test
    fun `two odd answers in a row don't silence every later try`() = runTest {
        val tokens = provider()
        spotify.on("web-player.1.js", 200, "nothing here")
        spotify.on("/api/token", 403)
        tokens.token()
        advanceTimeBy(5_000L)
        val before = spotify.count("/api/token")
        tokens.token()
        assertThat(spotify.count("/api/token")).isEqualTo(before + 1)
        advanceTimeBy(5_000L)
        spotify.on("/api/token", 200, tokenJson("fine", NOW_MS + 3_600_000L))
        assertThat(tokens.token().access()).isEqualTo("fine")
    }

    @Test
    fun `a refused cookie isn't sent again for a while, whoever asks`() = runTest {
        val tokens = provider()
        spotify.on("/api/token", 401)
        repeat(5) { assertThat(tokens.token()).isEqualTo(TokenOutcome.Expired); advanceTimeBy(30_000L) }
        assertThat(spotify.count("/api/token")).isEqualTo(2)
        spotify.on("/api/token", 200, tokenJson("back", NOW_MS + 3_600_000L))
        advanceTimeBy(4 * 60_000L)
        assertThat(tokens.token().access()).isEqualTo("back")
    }

    @Test
    fun `a newer cookie in the answer replaces the stored one`() = runTest {
        val tokens = provider()
        spotify.on("/api/token", 200, tokenJson("t", NOW_MS + 3_600_000L), "Set-Cookie" to "sp_dc=cookie-1b; Domain=.spotify.com; Secure; HttpOnly")
        assertThat(tokens.token().access()).isEqualTo("t")
        assertThat(session.cookie).isEqualTo("cookie-1b")
        tokens.token()
        assertThat(spotify.count("/api/token")).isEqualTo(1)
    }

    @Test
    fun `no client token is no problem, and isn't asked for every time`() = runTest {
        val tokens = provider()
        spotify.offline("clienttoken")
        assertThat((tokens.token() as TokenOutcome.Ok).token.clientToken).isNull()
        tokens.token()
        assertThat(spotify.count("clienttoken")).isEqualTo(1)
    }

    @Test
    fun `a caller that leaves doesn't block the next one`() = runTest {
        val tokens = provider()
        val first = launch { tokens.token() }
        advanceTimeBy(60L)
        first.cancel()
        assertThat(tokens.token()).isInstanceOf(TokenOutcome.Ok::class.java)
    }

    // ─── Calls made with those tokens ────────────────────────────────────────────────────

    @Test
    fun `a 401 gets one fresh token`() = runTest {
        val api = SpclientApi(provider(), spotify, clock())
        spotify.on("/feed") { if (it.headers["Authorization"] == "Bearer token-1") WebResponse(401, "") else WebResponse(200, "{}") }
        assertThat(api.feed()).isEqualTo(WebCall.Ok("{}"))
        spotify.on("/feed", 401)
        assertThat(api.feed()).isInstanceOf(WebCall.Unavailable::class.java)
        assertThat(session.expired).isFalse()
        assertThat(spotify.count("/feed")).isEqualTo(4)
    }

    @Test
    fun `a 400 is tried again without the client token`() = runTest {
        val api = SpclientApi(provider(), spotify, clock())
        spotify.on("/feed") { if ("client-token" in it.headers) WebResponse(400, "") else WebResponse(200, "{}") }
        assertThat(api.feed()).isEqualTo(WebCall.Ok("{}"))
        assertThat(api.feed()).isEqualTo(WebCall.Ok("{}"))
        assertThat(spotify.count("/feed")).isEqualTo(3) // the second call already goes without
    }

    @Test
    fun `lookups told to wait don't hold up the feed`() = runTest {
        val api = SpclientApi(provider(), spotify, clock())
        spotify.on("/profile/", 429, "", "Retry-After" to "60")
        assertThat((api.profile("al") as WebCall.Unavailable).retryAfterMs).isEqualTo(60_000L)
        assertThat(api.profile("bo")).isInstanceOf(WebCall.Unavailable::class.java)
        assertThat(spotify.count("/profile/")).isEqualTo(1)
        assertThat(api.feed()).isInstanceOf(WebCall.Ok::class.java)
    }

    @Test
    fun `the feed is asked for the way the web player does`() = runTest {
        val api = SpclientApi(provider(), spotify, clock())
        api.feed()
        val request = spotify.requests.last()
        assertThat(request.url).isEqualTo("https://spclient.wg.spotify.com/listening-activity/v1/feed")
        assertThat(request.jsonBody).isEqualTo("""{"unused":true,"resultLimit":100}""")
        spotify.on("/subscribe", 200, "{}")
        api.subscribe(listOf("al"), "id=")
        assertThat(objectOf(spotify.requests.last().jsonBody!!))
            .isEqualTo(objectOf("""{"subscriptions":[{"username":"al","pusher":{"connectionId":"id="}}]}"""))
        api.profile("jörg k")
        assertThat(spotify.requests.last().url).contains("/profile/j%C3%B6rg%20k?")
    }
}

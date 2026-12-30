package com.theveloper.pixelplay.data.social.web

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the token provider keeps between runs; [SpotifyWebSession] on the phone, a fake in tests. */
interface WebSessionStore {
    /** The `sp_dc` cookie of the listener's Spotify web sign-in; null when not connected, or not [isReadable]. */
    fun spDc(): String?

    /** False while the phone won't open its secure storage: nobody knows yet whether there is a sign-in. */
    fun isReadable(): Boolean = true

    /** Spotify handed out a newer cookie for the same sign-in. Ignored when [old] is no longer the stored one. */
    fun rotateSpDc(old: String, new: String)

    /** Spotify refused [spDc] for good. Ignored when a newer sign-in replaced it meanwhile. */
    fun markExpired(spDc: String)

    /** Spotify accepted [spDc]: whatever was thought before, it works. */
    fun markWorking(spDc: String)

    /** Secrets to try, best first: a manual override, the newest found in the web player, the bundled one. */
    fun secrets(): List<WebPlayerSecret>
    fun saveDiscovered(secret: WebPlayerSecret)

    /** A random id made once on this phone (not a hardware id). */
    fun webDeviceId(): String

    /** The web player's version as last read from its page, and when. */
    fun clientVersion(): Pair<String, Long>?
    fun saveClientVersion(version: String, atMs: Long)
}

/** Everything a request to Spotify's web services needs. Never logged. */
class WebToken(val accessToken: String, val clientToken: String?, val clientVersion: String) {
    override fun toString(): String = "WebToken(…)"
}

sealed interface TokenOutcome {
    class Ok(val token: WebToken) : TokenOutcome

    /** Nobody is signed in to the friend feed. */
    data object NotConnected : TokenOutcome

    /** Spotify refused the stored sign-in, twice: the listener has to sign in again. */
    data object Expired : TokenOutcome

    /** No answer, or an odd one. Says nothing about the sign-in; try again after [retryAfterMs]. */
    data class Unavailable(val reason: String, val code: Int? = null, val retryAfterMs: Long? = null) : TokenOutcome
}

/**
 * Buys access tokens the way Spotify's web player does: `GET open.spotify.com/api/token` with the
 * `sp_dc` cookie and a one-time code ([WebPlayerTotp]) on Spotify's own clock, plus the
 * `client-token` its services like to see.
 *
 * - One request at a time: callers that arrive meanwhile share its answer, failures included.
 * - A token is reused until shortly before it ends, or until a caller reports it refused.
 * - A refused code moves on to the next secret, then looks for a new one in the web player's own
 *   JavaScript (at most every [DISCOVERY_EVERY_MS]).
 * - Only Spotify refusing the cookie twice in a row counts as expired. Timeouts, 429, 5xx, a Wi-Fi
 *   sign-in page: none of those touch the sign-in.
 * - A refused cookie isn't sent again for [EXPIRED_MEMORY_MS], whoever asks; a new one is used at once.
 */
class WebPlayerTokenProvider(
    private val session: WebSessionStore,
    private val transport: WebTransport,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Access(val spDc: String, val token: String, val clientId: String?, val expiresAtMs: Long)
    private class ClientToken(val value: String, val clientId: String, val refreshAtMs: Long)

    private val mutex = Mutex()
    private var access: Access? = null
    private var clientToken: ClientToken? = null
    private var clientTokenRetryAtMs = 0L
    private var failure: TokenOutcome.Unavailable? = null
    private var failureUntilMs = 0L
    private var failedSpDc: String? = null
    private var expiredSpDc: String? = null
    private var expiredUntilMs = 0L
    private val refusedSecrets = HashMap<WebPlayerSecret, Long>()
    private var nextDiscoveryAtMs = 0L
    private var versionRetryAtMs = 0L

    /** Spotify's clock minus this phone's, as last measured. */
    @Volatile
    var clockOffsetMs = 0L
        private set

    /** A usable token. [rejected]: the access token a service just answered 401 to; it is not handed out again. */
    suspend fun token(rejected: String? = null): TokenOutcome = mutex.withLock {
        // A second round only when the listener signed in (or out) while the first was under way.
        repeat(2) {
            val spDc = session.spDc()
                ?: return@withLock if (session.isReadable()) TokenOutcome.NotConnected else TokenOutcome.Unavailable("The saved sign-in can't be read yet")
            if (expiredSpDc == spDc && now() < expiredUntilMs) return@withLock TokenOutcome.Expired
            val held = access
            if (held != null && (held.spDc != spDc || held.token == rejected)) access = null
            access?.takeIf { now() < it.expiresAtMs - TOKEN_MARGIN_MS }?.let { return@withLock ok(it) }
            if (failedSpDc != spDc) failure = null
            failure?.takeIf { now() < failureUntilMs }?.let { return@withLock it.copy(retryAfterMs = failureUntilMs - now()) }

            when (val reply = acquire(spDc)) {
                is Reply.Granted -> {
                    failure = null
                    expiredSpDc = null
                    access = reply.access
                    if (session.spDc() == reply.access.spDc) return@withLock ok(reply.access)
                }
                is Reply.SignedOut -> if (session.spDc() == spDc) {
                    session.markExpired(spDc)
                    expiredSpDc = spDc
                    expiredUntilMs = now() + EXPIRED_MEMORY_MS
                    return@withLock TokenOutcome.Expired
                }
                is Reply.Failed -> if (session.spDc() == spDc) {
                    val outcome = TokenOutcome.Unavailable(reply.reason, reply.code, reply.retryAfterMs)
                    failure = outcome
                    failedSpDc = spDc
                    failureUntilMs = now() + (reply.retryAfterMs ?: SHARED_FAILURE_MS)
                    return@withLock outcome
                }
                is Reply.Refused -> error("resolved in acquire")
            }
        }
        TokenOutcome.Unavailable("The sign-in changed while connecting")
    }

    /** A service answered 400 to a request carrying [value]: go without it for a while (they accept that). */
    suspend fun rejectClientToken(value: String) = mutex.withLock {
        if (clientToken?.value == value) {
            clientToken = null
            clientTokenRetryAtMs = now() + CLIENT_TOKEN_RETRY_MS
        }
    }

    /** Forgets every token (new sign-in, sign-out). */
    suspend fun reset() = mutex.withLock {
        access = null
        failure = null
        failureUntilMs = 0L
        expiredSpDc = null
        refusedSecrets.clear()
    }

    private suspend fun ok(held: Access): TokenOutcome.Ok {
        val version = session.clientVersion()?.first ?: WebPlayer.BUNDLED_CLIENT_VERSION
        return TokenOutcome.Ok(WebToken(held.token, clientTokenFor(held.clientId, version), version))
    }

    // ─── Access token ────────────────────────────────────────────────────────────────────

    private sealed interface Reply {
        class Granted(val access: Access) : Reply
        /** The code wasn't accepted: another secret may be. */
        class Refused(val code: Int) : Reply
        /** Spotify doesn't know this cookie (any more). */
        class SignedOut(val code: Int) : Reply
        class Failed(val reason: String, val code: Int? = null, val retryAfterMs: Long? = null) : Reply
    }

    private suspend fun acquire(spDc: String): Reply {
        refreshClientVersion()
        val reply = acquireOnce(spDc)
        if (reply !is Reply.SignedOut) return reply
        // One refusal can be a hiccup on Spotify's side; the listener is only asked to sign in after two.
        delay(CONFIRM_DELAY_MS)
        return acquireOnce(spDc)
    }

    private suspend fun acquireOnce(spDc: String): Reply {
        refusedSecrets.values.removeAll { now() - it >= REFUSED_SECRET_MS }
        var refusedWith = HTTP_BAD_REQUEST
        val known = session.secrets()
        val untried = known.filter { it !in refusedSecrets }
        untried.forEachIndexed { index, secret ->
            var reply = request(spDc, secret)
            // A code can expire on the way; the best secret gets a second one before it counts as refused.
            if (reply is Reply.Refused && index == 0) reply = request(spDc, secret)
            if (reply !is Reply.Refused) return reply
            refusedWith = reply.code
            refusedSecrets[secret] = now()
        }
        val found = discoverSecret()
        if (found != null) {
            val reply = request(spDc, found)
            if (reply !is Reply.Refused) {
                session.saveDiscovered(found)
                return reply
            }
            refusedWith = reply.code
            refusedSecrets[found] = now()
        } else if (untried.isEmpty()) {
            // Two odd answers in a row can look like a refused secret: the best one still gets one request a try.
            val best = known.firstOrNull()
            val reply = best?.let { request(spDc, it) }
            if (reply != null && reply !is Reply.Refused) {
                refusedSecrets.remove(best)
                return reply
            }
        }
        return Reply.Failed("Spotify didn't accept the request (HTTP $refusedWith)", refusedWith)
    }

    private suspend fun request(spDc: String, secret: WebPlayerSecret): Reply {
        val spotifyNow = spotifyNowMs()
        val code = WebPlayerTotp.code(WebPlayerTotp.keyFromSecret(secret.secret), spotifyNow)
        val url = "$TOKEN_URL?reason=init&productType=web-player&totp=$code&totpServer=$code&totpVer=${secret.version}"
        val response = try {
            transport.execute(WebRequest("Sign-in token", url, WebPlayer.BROWSER_HEADERS + ("Cookie" to "sp_dc=$spDc")))
        } catch (e: IOException) {
            return Reply.Failed("No connection to Spotify")
        }
        // A cookie Spotify doesn't know is first sent back to the same address, marked `_authfailed`.
        if (response.code in 300..399 && isAuthFailed(response.header("Location"))) return Reply.SignedOut(response.code)
        when (response.code) {
            HTTP_UNAUTHORIZED -> return Reply.SignedOut(response.code)
            HTTP_BAD_REQUEST, HTTP_FORBIDDEN -> return Reply.Refused(response.code)
            HTTP_TOO_MANY -> return Reply.Failed(
                "Spotify asked to wait", response.code, HttpTimes.retryAfterMs(response.header("Retry-After"), now()) ?: RATE_LIMIT_MS
            )
        }
        if (!response.isSuccessful) return Reply.Failed("Sign-in HTTP ${response.code}", response.code)
        val json = objectOf(response.body) ?: return Reply.Failed("Unreadable sign-in answer", response.code)
        val token = json.text("accessToken")?.takeIf { it.isNotBlank() } ?: return Reply.Failed("Sign-in answer without a token", response.code)
        // The cookie was sent, so an anonymous token means it no longer signs anyone in.
        if (json.text("isAnonymous") == "true") return Reply.SignedOut(response.code)

        val expiresAtMs = json.number("accessTokenExpirationTimestampMs")?.let { it - clockOffsetMs }?.takeIf { it > now() }
            ?: (now() + DEFAULT_TOKEN_TTL_MS)
        session.markWorking(spDc)
        var current = spDc
        response.headers("Set-Cookie").firstNotNullOfOrNull { WebPlayer.cookieValue(it, "sp_dc", setOf(spDc)) }?.let { newer ->
            session.rotateSpDc(spDc, newer)
            if (session.spDc() == newer) current = newer
        }
        return Reply.Granted(Access(current, token, json.text("clientId")?.takeIf { it.isNotBlank() }, expiresAtMs))
    }

    /** Only Spotify's own redirect counts; a Wi-Fi sign-in page can say anything. */
    private fun isAuthFailed(location: String?): Boolean =
        location != null && (location.startsWith("$TOKEN_URL?") || location.startsWith("/api/token?")) && "_authfailed" in location

    /** Spotify's time now: the code must match its clock, not the phone's. Falls back to the `Date` header, then the phone. */
    private suspend fun spotifyNowMs(): Long {
        try {
            val response = transport.execute(WebRequest("Spotify's clock", SERVER_TIME_URL, WebPlayer.BROWSER_HEADERS))
            val serverMs = response.takeIf { it.isSuccessful }?.let { objectOf(it.body)?.number("serverTime") }?.takeIf { it > 0L }?.let { it * 1000L }
                ?: HttpTimes.dateMs(response.header("Date"))
            if (serverMs != null) clockOffsetMs = serverMs - now()
        } catch (e: IOException) {
            // The offset measured last time is still the best guess.
        }
        return now() + clockOffsetMs
    }

    // ─── What the web player's page tells ────────────────────────────────────────────────

    private suspend fun refreshClientVersion() {
        val known = session.clientVersion()
        if (known != null && now() - known.second in 0 until VERSION_EVERY_MS) return
        if (now() < versionRetryAtMs) return
        val version = fetchText("Web player page", WebPlayer.PAGE_URL)?.let(WebPlayer::clientVersion)
        if (version != null) session.saveClientVersion(version, now()) else versionRetryAtMs = now() + VERSION_RETRY_MS
    }

    /** The newest secret in the web player's JavaScript, unless it was just refused. */
    private suspend fun discoverSecret(): WebPlayerSecret? {
        if (now() < nextDiscoveryAtMs) return null
        // Only a look that was finished counts for long: the listener may leave, or lose the connection, half way through.
        nextDiscoveryAtMs = now() + DISCOVERY_RETRY_MS
        val html = fetchText("Web player page", WebPlayer.PAGE_URL) ?: return null
        WebPlayer.clientVersion(html)?.let { session.saveClientVersion(it, now()) }
        val scripts = WebPlayerSecrets.scriptUrls(html).take(MAX_SCRIPTS)
        var allRead = scripts.isNotEmpty()
        var found: WebPlayerSecret? = null
        for (script in scripts) {
            val js = fetchText("Web player script", script)
            if (js == null) allRead = false
            found = js?.let(WebPlayerSecrets::parse)?.firstOrNull { it !in refusedSecrets }
            if (found != null) break
        }
        nextDiscoveryAtMs = now() + if (found != null || allRead) DISCOVERY_EVERY_MS else DISCOVERY_RETRY_MS
        return found
    }

    private suspend fun fetchText(label: String, url: String): String? = try {
        transport.execute(WebRequest(label, url, mapOf("User-Agent" to WebPlayer.USER_AGENT), maxBytes = MAX_SCRIPT_BYTES))
            .takeIf { it.isSuccessful }?.body
    } catch (e: IOException) {
        null
    }

    // ─── Client token ────────────────────────────────────────────────────────────────────

    /** Optional: the services answer without it, so any trouble here only means going without. */
    private suspend fun clientTokenFor(clientId: String?, version: String): String? {
        if (clientId == null) return null
        clientToken?.takeIf { it.clientId == clientId && now() < it.refreshAtMs }?.let { return it.value }
        if (now() < clientTokenRetryAtMs) return null
        val granted = try {
            requestClientToken(clientId, version)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (granted == null) clientTokenRetryAtMs = now() + CLIENT_TOKEN_RETRY_MS
        clientToken = granted
        return granted?.value
    }

    private suspend fun requestClientToken(clientId: String, version: String): ClientToken? {
        val body = jsonOf(
            "client_data" to jsonOf(
                "client_version" to version,
                "client_id" to clientId,
                "js_sdk_data" to jsonOf(
                    "device_brand" to "unknown",
                    "device_model" to "unknown",
                    "os" to "windows",
                    "os_version" to "NT 10.0",
                    "device_id" to session.webDeviceId(),
                    "device_type" to "computer",
                ),
            ),
        )
        val response = transport.execute(WebRequest("Client token", CLIENT_TOKEN_URL, WebPlayer.BROWSER_HEADERS, jsonBody = body.toString()))
        if (!response.isSuccessful) return null
        val granted = objectOf(response.body)?.child("granted_token") ?: return null
        val value = granted.text("token")?.takeIf { it.isNotBlank() } ?: return null
        val refreshAfterSec = (granted.number("refresh_after_seconds") ?: 1_800L).coerceIn(300L, 14L * 24 * 3_600)
        return ClientToken(value, clientId, now() + refreshAfterSec * 1000L)
    }

    private companion object {
        const val SERVER_TIME_URL = "${WebPlayer.ORIGIN}/api/server-time"
        const val TOKEN_URL = "${WebPlayer.ORIGIN}/api/token"
        const val CLIENT_TOKEN_URL = "https://clienttoken.spotify.com/v1/clienttoken"

        const val HTTP_BAD_REQUEST = 400
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        const val HTTP_TOO_MANY = 429

        const val TOKEN_MARGIN_MS = 60_000L
        const val DEFAULT_TOKEN_TTL_MS = 30 * 60_000L
        /** A failure answers everyone who asks in the next moments, so a burst of lookups is one request. */
        const val SHARED_FAILURE_MS = 3_000L
        const val RATE_LIMIT_MS = 30_000L
        const val CONFIRM_DELAY_MS = 1_500L
        const val REFUSED_SECRET_MS = 3 * 60_000L
        const val DISCOVERY_EVERY_MS = 15 * 60_000L
        const val DISCOVERY_RETRY_MS = 45_000L
        /** Shorter than the feed's own first look back ([SpotifyFriendFeed]), which must reach Spotify. */
        const val EXPIRED_MEMORY_MS = 4 * 60_000L
        const val VERSION_EVERY_MS = 24 * 60 * 60_000L
        const val VERSION_RETRY_MS = 30 * 60_000L
        const val CLIENT_TOKEN_RETRY_MS = 10 * 60_000L
        const val MAX_SCRIPTS = 8
        const val MAX_SCRIPT_BYTES = 16L * 1024 * 1024
    }
}

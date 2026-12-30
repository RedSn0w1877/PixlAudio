package com.theveloper.pixelplay.data.social.web

import com.google.gson.JsonArray
import java.io.IOException
import java.net.URLEncoder

/** What a call to Spotify's web services came to. */
sealed interface WebCall {
    data class Ok(val body: String) : WebCall
    /** Spotify answered, but not with the thing asked for (404: it doesn't exist). */
    data class Http(val code: Int) : WebCall
    data object NotConnected : WebCall
    data object Expired : WebCall
    /** No useful answer; [retryAfterMs] when Spotify said how long to wait. */
    data class Unavailable(val reason: String, val code: Int? = null, val retryAfterMs: Long? = null) : WebCall
}

/**
 * The calls the web player's Friends panel makes to `spclient.wg.spotify.com`, with the same rules
 * for all of them: a 401 gets one fresh token, a 400 is retried once without the client token, and
 * a 429 closes that kind of call (feed or lookups, so names never hold up the feed) for as long as
 * Spotify asks.
 */
class SpclientApi(
    private val tokens: WebPlayerTokenProvider,
    private val transport: WebTransport,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private enum class Lane { FEED, LOOKUPS }

    private val closedUntilMs = java.util.concurrent.ConcurrentHashMap<Lane, Long>()

    /** What everyone the listener follows (or chats with) plays: [ListeningActivityParser.parseFeed]. */
    suspend fun feed(): WebCall =
        call(Lane.FEED, "Friend activity", "$HOST/listening-activity/v1/feed", jsonOf("unused" to true, "resultLimit" to FEED_LIMIT).toString())

    /** Asks for pushes about [usernames] on the socket [connectionId]: [ListeningActivityParser.parseSubscription]. */
    suspend fun subscribe(usernames: Collection<String>, connectionId: String): WebCall {
        val subscriptions = JsonArray()
        usernames.forEach { subscriptions.add(jsonOf("username" to it, "pusher" to jsonOf("connectionId" to connectionId))) }
        return call(Lane.FEED, "Live updates", "$HOST/listening-activity/v1/subscribe", jsonOf("subscriptions" to subscriptions).toString())
    }

    /** Name and picture of one person: [LookupParser.profile]. */
    suspend fun profile(username: String): WebCall {
        val name = URLEncoder.encode(username, "UTF-8").replace("+", "%20")
        return call(
            Lane.LOOKUPS, "Friend's name",
            "$HOST/user-profile-view/v3/profile/$name?playlist_limit=0&artist_limit=0&episode_limit=0&market=from_token"
        )
    }

    /** Title, artists and cover of one track: [LookupParser.track]. */
    suspend fun track(trackId: String): WebCall {
        val gid = SpotifyIds.gid(trackId) ?: return WebCall.Http(HTTP_NOT_FOUND)
        return call(Lane.LOOKUPS, "Song details", "$HOST/metadata/4/track/$gid?market=from_token")
    }

    private suspend fun call(lane: Lane, label: String, url: String, jsonBody: String? = null): WebCall {
        var rejected: String? = null
        var withClientToken = true
        while (true) {
            val wait = (closedUntilMs[lane] ?: 0L) - now()
            if (wait > 0L) return WebCall.Unavailable("Spotify asked to wait", HTTP_TOO_MANY, wait)
            val token = when (val outcome = tokens.token(rejected)) {
                is TokenOutcome.Ok -> outcome.token
                TokenOutcome.NotConnected -> return WebCall.NotConnected
                TokenOutcome.Expired -> return WebCall.Expired
                is TokenOutcome.Unavailable -> return WebCall.Unavailable(outcome.reason, outcome.code, outcome.retryAfterMs)
            }
            val clientToken = token.clientToken?.takeIf { withClientToken }
            val headers = buildMap {
                putAll(WebPlayer.BROWSER_HEADERS)
                put("Authorization", "Bearer ${token.accessToken}")
                put("spotify-app-version", token.clientVersion)
                clientToken?.let { put("client-token", it) }
            }
            val response = try {
                transport.execute(WebRequest(label, url, headers, jsonBody))
            } catch (e: IOException) {
                return WebCall.Unavailable("No connection to Spotify")
            }
            when {
                response.isSuccessful -> return WebCall.Ok(response.body)
                response.code == HTTP_UNAUTHORIZED && rejected == null -> rejected = token.accessToken
                response.code == HTTP_BAD_REQUEST && clientToken != null -> {
                    withClientToken = false
                    tokens.rejectClientToken(clientToken)
                }
                response.code == HTTP_TOO_MANY -> {
                    val pause = HttpTimes.retryAfterMs(response.header("Retry-After"), now()) ?: RATE_LIMIT_MS
                    closedUntilMs[lane] = now() + pause
                    return WebCall.Unavailable("Spotify asked to wait", response.code, pause)
                }
                // A fresh token refused too says something is off at Spotify, not that the sign-in ended.
                response.code == HTTP_UNAUTHORIZED || response.code >= 500 || response.code in 300..399 ->
                    return WebCall.Unavailable("$label HTTP ${response.code}", response.code)
                else -> return WebCall.Http(response.code)
            }
        }
    }

    private companion object {
        const val HOST = "https://spclient.wg.spotify.com"
        const val FEED_LIMIT = 100
        const val RATE_LIMIT_MS = 30_000L
        const val HTTP_BAD_REQUEST = 400
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_NOT_FOUND = 404
        const val HTTP_TOO_MANY = 429
    }
}

package com.theveloper.pixelplay.data.social.web

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.theveloper.pixelplay.di.SpotifyWebOkHttpClient
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber

// ─── Buddylist JSON (`presence-view/v1/buddylist`) ─────────────────────────────────────────

data class BuddyListResponse(@SerializedName("friends") val friends: List<BuddyDto>? = null)

data class BuddyDto(
    @SerializedName("timestamp") val timestamp: Long? = null,
    @SerializedName("user") val user: BuddyUserDto? = null,
    @SerializedName("track") val track: BuddyTrackDto? = null
)

data class BuddyUserDto(
    @SerializedName("uri") val uri: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("imageUrl") val imageUrl: String? = null
)

data class BuddyRefDto(
    @SerializedName("uri") val uri: String? = null,
    @SerializedName("name") val name: String? = null
)

data class BuddyTrackDto(
    @SerializedName("uri") val uri: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("imageUrl") val imageUrl: String? = null,
    @SerializedName("album") val album: BuddyRefDto? = null,
    @SerializedName("artist") val artist: BuddyRefDto? = null,
    @SerializedName("context") val context: BuddyRefDto? = null
)

/** One friend's latest Spotify play, as the feed reports it. */
data class SpotifyBuddy(
    val userId: String,
    val name: String,
    val imageUrl: String?,
    val trackId: String?,
    val trackName: String,
    val artistName: String,
    val albumName: String?,
    val artUrl: String?,
    val contextName: String?,
    /** When the play was reported (epoch ms). */
    val timestampMs: Long
) {
    companion object {
        fun from(dto: BuddyDto): SpotifyBuddy? {
            val userId = dto.user?.uri
                ?.takeIf { it.startsWith("spotify:user:") }
                ?.removePrefix("spotify:user:")
                ?.takeIf { it.isNotBlank() }
                ?: return null
            val track = dto.track ?: return null
            return SpotifyBuddy(
                userId = userId,
                name = dto.user.name?.takeIf { it.isNotBlank() } ?: userId,
                imageUrl = dto.user.imageUrl?.takeIf { it.isNotBlank() },
                trackId = track.uri?.takeIf { it.startsWith("spotify:track:") }?.removePrefix("spotify:track:"),
                trackName = track.name?.takeIf { it.isNotBlank() } ?: return null,
                artistName = track.artist?.name.orEmpty(),
                albumName = track.album?.name?.takeIf { it.isNotBlank() },
                artUrl = track.imageUrl?.takeIf { it.isNotBlank() },
                contextName = track.context?.name?.takeIf { it.isNotBlank() },
                timestampMs = dto.timestamp ?: 0L
            )
        }

        fun parse(json: String, gson: Gson = Gson()): List<SpotifyBuddy> =
            runCatching { gson.fromJson(json, BuddyListResponse::class.java) }.getOrNull()
                ?.friends.orEmpty().mapNotNull(::from)
    }
}

sealed interface FriendFeedResult {
    data class Ok(val friends: List<SpotifyBuddy>) : FriendFeedResult
    /** No web session stored. */
    data object NotConnected : FriendFeedResult
    /** The stored session was refused: sign in again. */
    data object Expired : FriendFeedResult
    /** Network trouble or Spotify changed something; the last known feed stays on screen. */
    data class Failed(val detail: String) : FriendFeedResult
}

/** One stage of Developer Mode's "Test friend feed" check. */
data class FriendFeedDiagnosticStage(val name: String, val ok: Boolean, val detail: String = "")

/**
 * Spotify's Friend Activity feed, the way the desktop app reads it (community route, see
 * spotify-buddylist): the `sp_dc` cookie buys a web-player token from `open.spotify.com/api/token`
 * (with the web player's TOTP, falling back to [WebPlayerTokenBridge] if Spotify rotates or
 * obfuscates the secret), and that token reads `presence-view/v1/buddylist`.
 *
 * Uses its own plain OkHttp client ([SpotifyWebOkHttpClient]): the app's default client rewrites
 * User-Agent, and these endpoints expect a browser.
 */
@Singleton
class SpotifyBuddyListClient @Inject constructor(
    @SpotifyWebOkHttpClient private val http: OkHttpClient,
    private val session: SpotifyWebSession,
    private val webTokenBridge: WebPlayerTokenBridge,
) {
    private val gson = Gson()
    private val mutex = Mutex()
    private var token: String? = null
    private var tokenExpiresAtMs = 0L
    private var clientId: String? = null
    private var clientToken: String? = null
    private var clientTokenExpiresAtMs = 0L
    private var lastTokenSource: String = ""
    private var lastDiscoveryFailAtMs = 0L

    private data class TokenResponse(
        @SerializedName("accessToken") val accessToken: String? = null,
        @SerializedName("accessTokenExpirationTimestampMs") val expiresAtMs: Long? = null,
        @SerializedName("clientId") val clientId: String? = null,
        @SerializedName("isAnonymous") val isAnonymous: Boolean? = null
    )

    private data class ServerTime(@SerializedName("serverTime") val serverTime: Long? = null)

    private sealed interface TokenResult {
        data class Ok(val token: String, val fromWebView: Boolean) : TokenResult
        data object Expired : TokenResult
        data object SecretRefused : TokenResult
        data class Failed(val detail: String) : TokenResult
    }

    suspend fun friends(): FriendFeedResult = withContext(Dispatchers.IO) {
        if (session.spDc() == null) return@withContext FriendFeedResult.NotConnected
        mutex.withLock {
            try {
                fetchFriendsLocked(preferWebView = false).first
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "friend feed failed")
                FriendFeedResult.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Stage-by-stage check for Developer Mode ("Test friend feed"). */
    suspend fun runDiagnostics(): List<FriendFeedDiagnosticStage> = withContext(Dispatchers.IO) {
        val stages = ArrayList<FriendFeedDiagnosticStage>()
        val spDc = session.spDc()
        val hasCookie = spDc != null
        stages += FriendFeedDiagnosticStage(
            "Web session (sp_dc)",
            hasCookie && !session.expired.value,
            when {
                !hasCookie -> "not signed in (tap \"See friends' Spotify\" first)"
                session.expired.value -> "saved cookie marked expired; sign in again"
                else -> "present (${spDc!!.length} chars)"
            }
        )
        if (!hasCookie) return@withContext stages

        mutex.withLock {
            // Force a fresh round-trip so diagnostics reflects live Spotify behaviour.
            reset()
            val tok = validToken(preferWebView = false)
            when (tok) {
                is TokenResult.Ok -> stages += FriendFeedDiagnosticStage("Web player token", true, lastTokenSource)
                TokenResult.Expired -> {
                    session.markExpired()
                    stages += FriendFeedDiagnosticStage("Web player token", false, "session expired or anonymous; sign in again")
                    return@withLock stages
                }
                TokenResult.SecretRefused -> {
                    stages += FriendFeedDiagnosticStage("Web player token", false, "TOTP secret refused (v${session.secret().version})")
                    return@withLock stages
                }
                is TokenResult.Failed -> {
                    stages += FriendFeedDiagnosticStage("Web player token", false, tok.detail)
                    return@withLock stages
                }
            }

            ensureClientTokenLocked()
            stages += FriendFeedDiagnosticStage(
                "Client token",
                clientToken != null,
                if (clientToken != null) "present" else "unavailable (optional; trying buddylist anyway)"
            )

            val (result, hostDetail) = fetchFriendsLocked(preferWebView = false)
            when (result) {
                is FriendFeedResult.Ok -> stages += FriendFeedDiagnosticStage(
                    "Friend activity (buddylist)",
                    true,
                    if (result.friends.isEmpty()) "0 friends returned ($hostDetail)"
                    else "${result.friends.size} friends ($hostDetail)"
                )
                FriendFeedResult.NotConnected -> stages += FriendFeedDiagnosticStage("Friend activity (buddylist)", false, "not connected")
                FriendFeedResult.Expired -> stages += FriendFeedDiagnosticStage("Friend activity (buddylist)", false, "session expired (HTTP 401)")
                is FriendFeedResult.Failed -> stages += FriendFeedDiagnosticStage("Friend activity (buddylist)", false, result.detail)
            }
            stages
        }
    }

    /** Drops the cached token (sign-out, new sign-in). */
    fun reset() {
        token = null
        tokenExpiresAtMs = 0L
        clientId = null
        clientToken = null
        clientTokenExpiresAtMs = 0L
        lastTokenSource = ""
    }

    private suspend fun fetchFriendsLocked(preferWebView: Boolean): Pair<FriendFeedResult, String> {
        var retriedAuth = false
        var useWebView = preferWebView
        while (true) {
            val okTok = when (val tok = validToken(preferWebView = useWebView)) {
                is TokenResult.Ok -> tok
                TokenResult.Expired -> {
                    session.markExpired()
                    return FriendFeedResult.Expired to ""
                }
                TokenResult.SecretRefused -> return FriendFeedResult.Failed("web player secret refused") to ""
                is TokenResult.Failed -> return FriendFeedResult.Failed(tok.detail) to ""
            }
            val bearer = okTok.token

            ensureClientTokenLocked()
            var lastFailure = "buddylist unreachable"
            var gotAuthRejection = false

            for (url in BUDDYLIST_URLS) {
                val host = url.toHttpUrl().host
                val builder = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Authorization", "Bearer $bearer")
                    .header("Accept", "application/json")
                    .header("Origin", WEB_PLAYER_ORIGIN)
                    .header("Referer", WEB_PLAYER_URL)
                    .header("app-platform", "WebPlayer")
                clientToken?.let { builder.header("client-token", it) }

                val outcome = runCatching {
                    http.newCall(builder.build()).execute().use { response ->
                        val body = response.body?.string().orEmpty()
                        Triple(response.code, response.isSuccessful, body)
                    }
                }
                if (outcome.isFailure) {
                    val err = outcome.exceptionOrNull()
                    if (err is CancellationException) throw err
                    lastFailure = "$host: ${err?.message ?: "network error"}"
                    continue
                }
                val (code, ok, body) = outcome.getOrThrow()
                if (ok) {
                    val friends = SpotifyBuddy.parse(body, gson)
                    Timber.tag(TAG).d("buddylist %s -> %d friends (source=%s)", host, friends.size, lastTokenSource)
                    val detail = if (lastTokenSource.isNotBlank()) "$host, $lastTokenSource" else host
                    return FriendFeedResult.Ok(friends) to detail
                }
                Timber.tag(TAG).w("buddylist %s HTTP %d: %s", host, code, body.take(200))
                lastFailure = "buddylist HTTP $code ($host)"
                if (code == 401 || code == 403) {
                    gotAuthRejection = true
                    break
                }
            }

            if (gotAuthRejection && !retriedAuth && !okTok.fromWebView) {
                retriedAuth = true
                token = null
                tokenExpiresAtMs = 0L
                clientToken = null
                clientTokenExpiresAtMs = 0L
                // If OkHttp's token was rejected by spclient, retry via the real web player WebView
                // so we get both a web-player accessToken and its matching client-token.
                useWebView = true
                continue
            }
            return FriendFeedResult.Failed(lastFailure) to ""
        }
    }

    private suspend fun validToken(preferWebView: Boolean): TokenResult {
        val cached = token
        if (!preferWebView && cached != null && System.currentTimeMillis() < tokenExpiresAtMs - TOKEN_MARGIN_MS) {
            if (lastTokenSource.isBlank()) lastTokenSource = "cached"
            // fromWebView = false on cache hit so an early-revoked cached token still triggers one fresh WebView fetch.
            return TokenResult.Ok(cached, fromWebView = false)
        }
        val spDc = session.spDc() ?: return TokenResult.Expired

        if (!preferWebView) {
            val secret = session.secret()
            val first = fetchToken(secret)
            if (first is TokenResult.Ok || first is TokenResult.Expired) return first
            if (first is TokenResult.SecretRefused) {
                // The secret rotated: look for the new one in the web player bundle.
                val discovered = discoverSecret()
                if (discovered != null) {
                    val second = fetchToken(discovered)
                    if (second is TokenResult.Ok || second is TokenResult.Expired) return second
                }
            }
            Timber.tag(TAG).i("Direct token path did not succeed (%s); trying web player WebView bridge", first)
        }

        return when (val web = webTokenBridge.fetchTokens(spDc)) {
            is WebViewTokenResult.Ok -> {
                val t = web.tokens
                token = t.accessToken
                tokenExpiresAtMs = t.expiresAtMs
                if (!t.clientId.isNullOrBlank()) clientId = t.clientId
                if (!t.clientToken.isNullOrBlank()) {
                    clientToken = t.clientToken
                    clientTokenExpiresAtMs = System.currentTimeMillis() + CLIENT_TOKEN_TTL_MS
                }
                lastTokenSource = "web player"
                TokenResult.Ok(t.accessToken, fromWebView = true)
            }
            WebViewTokenResult.Expired -> TokenResult.Expired
            is WebViewTokenResult.Failed -> TokenResult.Failed("web player token: ${web.detail}")
        }
    }

    private fun fetchToken(secret: WebPlayerSecret): TokenResult {
        val spDc = session.spDc() ?: return TokenResult.Expired
        val key = WebPlayerTotp.keyFromSecret(secret.secret)
        val now = System.currentTimeMillis()
        // Never send a literal "unavailable" string for totpServer — Spotify rejects it with HTTP 400.
        val serverMs = serverTimeMs() ?: now
        val totpLocal = WebPlayerTotp.code(key, now)
        val totpServer = WebPlayerTotp.code(key, serverMs)

        // Spotify's current web player sends productType=web-player&reason=init; keep the older
        // web_player&transport variant as a single fallback.
        val variants = listOf(
            "init" to "web-player",
            "transport" to "web_player",
        )
        var lastResult: TokenResult = TokenResult.SecretRefused
        for ((reason, productType) in variants) {
            val url = TOKEN_URL.toHttpUrl().newBuilder()
                .addQueryParameter("reason", reason)
                .addQueryParameter("productType", productType)
                .addQueryParameter("totp", totpLocal)
                .addQueryParameter("totpServer", totpServer)
                .addQueryParameter("totpVer", secret.version.toString())
                .build()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("Origin", WEB_PLAYER_ORIGIN)
                .header("Referer", WEB_PLAYER_URL)
                .header("app-platform", "WebPlayer")
                .header("Cookie", "sp_dc=$spDc")
                .build()
            val result = http.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 401) return@use TokenResult.Expired
                if (response.code == 400 || response.code == 403) {
                    Timber.tag(TAG).w("token refused (HTTP %d, %s/%s) with totpVer %d: %s",
                        response.code, reason, productType, secret.version, body.take(160))
                    return@use TokenResult.SecretRefused
                }
                if (!response.isSuccessful) return@use TokenResult.Failed("token HTTP ${response.code}")
                val parsed = runCatching { gson.fromJson(body, TokenResponse::class.java) }.getOrNull()
                    ?: return@use TokenResult.Failed("token unreadable")
                // An anonymous token means the cookie no longer signs anyone in.
                if (parsed.isAnonymous == true) return@use TokenResult.Expired
                val access = parsed.accessToken?.takeIf { it.isNotBlank() } ?: return@use TokenResult.Failed("no token")
                token = access
                tokenExpiresAtMs = parsed.expiresAtMs ?: (System.currentTimeMillis() + 30 * 60_000L)
                if (!parsed.clientId.isNullOrBlank()) clientId = parsed.clientId
                lastTokenSource = "totp v${secret.version} ($productType)"
                TokenResult.Ok(access, fromWebView = false)
            }
            if (result is TokenResult.Ok || result is TokenResult.Expired) return result
            lastResult = result
        }
        return lastResult
    }

    private fun ensureClientTokenLocked() {
        val cid = clientId ?: return
        if (clientToken != null && System.currentTimeMillis() < clientTokenExpiresAtMs - TOKEN_MARGIN_MS) return
        runCatching {
            val payload = JSONObject().put(
                "client_data",
                JSONObject()
                    .put("client_version", WEB_PLAYER_VERSION)
                    .put("client_id", cid)
                    .put(
                        "js_sdk_data",
                        JSONObject()
                            .put("device_brand", "unknown")
                            .put("device_model", "unknown")
                            .put("os", "windows")
                            .put("os_version", "NT 10.0")
                            .put("device_id", cid)
                            .put("device_type", "computer")
                    )
            )
            val request = Request.Builder()
                .url(CLIENT_TOKEN_URL)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("Origin", WEB_PLAYER_ORIGIN)
                .header("Referer", WEB_PLAYER_URL)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            http.newCall(request).execute().use { r ->
                if (!r.isSuccessful) return@use
                val body = r.body?.string().orEmpty()
                val granted = JSONObject(body).optJSONObject("granted_token") ?: return@use
                val tok = granted.optString("token").takeIf { it.isNotBlank() } ?: return@use
                val refreshAfterSec = granted.optLong("refresh_after_seconds", 1800L).coerceAtLeast(300L)
                clientToken = tok
                clientTokenExpiresAtMs = System.currentTimeMillis() + refreshAfterSec * 1000L
            }
        }.onFailure { Timber.tag(TAG).d(it, "client-token fetch failed (non-fatal)") }
    }

    private fun serverTimeMs(): Long? = runCatching {
        val request = Request.Builder()
            .url(SERVER_TIME_URL)
            .header("User-Agent", USER_AGENT)
            .header("Origin", WEB_PLAYER_ORIGIN)
            .header("Referer", WEB_PLAYER_URL)
            .build()
        http.newCall(request).execute().use { r ->
            if (r.isSuccessful) {
                gson.fromJson(r.body?.string().orEmpty(), ServerTime::class.java)?.serverTime?.let { return@use it * 1000L }
            }
            // /api/server-time may 404: Spotify's HTTP Date header still carries exact server time.
            r.header("Date")?.let { dateHeader ->
                runCatching {
                    ZonedDateTime.parse(dateHeader, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                }.getOrNull()
            }
        }
    }.getOrNull()

    /** Reads the newest secret out of the web player's bundle; null when none newer was found. */
    private fun discoverSecret(): WebPlayerSecret? {
        val now = System.currentTimeMillis()
        if (now - session.lastDiscoveryMs < DISCOVERY_INTERVAL_MS) return null
        if (now - lastDiscoveryFailAtMs < DISCOVERY_FAIL_BACKOFF_MS) return null
        val found = runCatching {
            val html = get(WEB_PLAYER_URL) ?: return@runCatching null
            var best: WebPlayerSecret? = null
            for (script in WebPlayerSecrets.scriptUrls(html).take(MAX_SCRIPTS)) {
                val js = get(script) ?: continue
                val parsed = WebPlayerSecrets.parse(js).firstOrNull() ?: continue
                if (best == null || parsed.version > best.version) best = parsed
            }
            best?.takeIf { it.version != session.secret().version }
        }.getOrNull()
        if (found != null) {
            session.lastDiscoveryMs = now
            Timber.tag(TAG).i("web player secret v%d found", found.version)
            session.saveDiscovered(found)
        } else {
            lastDiscoveryFailAtMs = now
        }
        return found
    }

    private fun get(url: String): String? {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        return http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val body = r.body ?: return@use null
            if (body.contentLength() > MAX_SCRIPT_BYTES) return@use null
            body.string()
        }
    }

    private companion object {
        const val TAG = "FriendFeed"
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36"
        const val WEB_PLAYER_ORIGIN = "https://open.spotify.com"
        const val WEB_PLAYER_URL = "https://open.spotify.com/"
        const val WEB_PLAYER_VERSION = "1.2.52.442.g01583f44"
        const val SERVER_TIME_URL = "https://open.spotify.com/api/server-time"
        const val TOKEN_URL = "https://open.spotify.com/api/token"
        const val CLIENT_TOKEN_URL = "https://clienttoken.spotify.com/v1/clienttoken"
        val BUDDYLIST_URLS = listOf(
            "https://guc-spclient.spotify.com/presence-view/v1/buddylist",
            "https://spclient.wg.spotify.com/presence-view/v1/buddylist",
        )
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val TOKEN_MARGIN_MS = 60_000L
        const val CLIENT_TOKEN_TTL_MS = 30 * 60_000L
        const val DISCOVERY_INTERVAL_MS = 24 * 60 * 60_000L
        const val DISCOVERY_FAIL_BACKOFF_MS = 15 * 60_000L
        const val MAX_SCRIPTS = 8
        const val MAX_SCRIPT_BYTES = 12L * 1024 * 1024
    }
}

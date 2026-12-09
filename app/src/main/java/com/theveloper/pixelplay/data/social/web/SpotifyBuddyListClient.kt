package com.theveloper.pixelplay.data.social.web

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.theveloper.pixelplay.di.SpotifyWebOkHttpClient
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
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

/**
 * Spotify's Friend Activity feed, the way the desktop app reads it (community route, see
 * spotify-buddylist): the `sp_dc` cookie buys a web-player token from `open.spotify.com/api/token`
 * (with the web player's TOTP), and that token reads `presence-view/v1/buddylist`.
 *
 * Uses its own plain OkHttp client ([SpotifyWebOkHttpClient]): the app's default client rewrites
 * User-Agent, and these endpoints expect a browser.
 */
@Singleton
class SpotifyBuddyListClient @Inject constructor(
    @SpotifyWebOkHttpClient private val http: OkHttpClient,
    private val session: SpotifyWebSession,
) {
    private val gson = Gson()
    private val mutex = Mutex()
    private var token: String? = null
    private var tokenExpiresAtMs = 0L

    private data class TokenResponse(
        @SerializedName("accessToken") val accessToken: String? = null,
        @SerializedName("accessTokenExpirationTimestampMs") val expiresAtMs: Long? = null,
        @SerializedName("isAnonymous") val isAnonymous: Boolean? = null
    )

    private data class ServerTime(@SerializedName("serverTime") val serverTime: Long? = null)

    private sealed interface TokenResult {
        data class Ok(val token: String) : TokenResult
        data object Expired : TokenResult
        data object SecretRefused : TokenResult
        data class Failed(val detail: String) : TokenResult
    }

    suspend fun friends(): FriendFeedResult = withContext(Dispatchers.IO) {
        if (session.spDc() == null) return@withContext FriendFeedResult.NotConnected
        mutex.withLock {
            try {
                var retried = false
                while (true) {
                    val bearer = when (val t = validToken()) {
                        is TokenResult.Ok -> t.token
                        TokenResult.Expired -> { session.markExpired(); return@withLock FriendFeedResult.Expired }
                        TokenResult.SecretRefused -> return@withLock FriendFeedResult.Failed("web player secret refused")
                        is TokenResult.Failed -> return@withLock FriendFeedResult.Failed(t.detail)
                    }
                    val request = Request.Builder()
                        .url(BUDDYLIST_URL)
                        .header("User-Agent", USER_AGENT)
                        .header("Authorization", "Bearer $bearer")
                        .header("Accept", "application/json")
                        .build()
                    http.newCall(request).execute().use { response ->
                        if (response.code == 401 && !retried) {
                            retried = true
                            token = null
                            return@use
                        }
                        if (!response.isSuccessful) return@withLock FriendFeedResult.Failed("buddylist HTTP ${response.code}")
                        val body = response.body?.string().orEmpty()
                        return@withLock FriendFeedResult.Ok(SpotifyBuddy.parse(body, gson))
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                FriendFeedResult.Failed("unreachable")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "friend feed failed")
                FriendFeedResult.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Drops the cached token (sign-out, new sign-in). */
    fun reset() {
        token = null
        tokenExpiresAtMs = 0L
    }

    private fun validToken(): TokenResult {
        val cached = token
        if (cached != null && System.currentTimeMillis() < tokenExpiresAtMs - TOKEN_MARGIN_MS) return TokenResult.Ok(cached)
        val first = fetchToken(session.secret())
        if (first !is TokenResult.SecretRefused) return first
        // The secret rotated: look for the new one in the web player itself (at most once a day).
        val discovered = discoverSecret() ?: return first
        return fetchToken(discovered)
    }

    private fun fetchToken(secret: WebPlayerSecret): TokenResult {
        val spDc = session.spDc() ?: return TokenResult.Expired
        val key = WebPlayerTotp.keyFromSecret(secret.secret)
        val now = System.currentTimeMillis()
        val serverMs = serverTimeMs()
        val url = TOKEN_URL.toHttpUrl().newBuilder()
            .addQueryParameter("reason", "transport")
            .addQueryParameter("productType", "web_player")
            .addQueryParameter("totp", WebPlayerTotp.code(key, now))
            .addQueryParameter("totpServer", serverMs?.let { WebPlayerTotp.code(key, it) } ?: "unavailable")
            .addQueryParameter("totpVer", secret.version.toString())
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .header("Cookie", "sp_dc=$spDc")
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (response.code == 401) return TokenResult.Expired
            if (response.code == 400 || response.code == 403) {
                Timber.tag(TAG).w("token refused (HTTP %d) with totpVer %d", response.code, secret.version)
                return TokenResult.SecretRefused
            }
            if (!response.isSuccessful) return TokenResult.Failed("token HTTP ${response.code}")
            val parsed = runCatching { gson.fromJson(body, TokenResponse::class.java) }.getOrNull()
                ?: return TokenResult.Failed("token unreadable")
            // An anonymous token means the cookie no longer signs anyone in.
            if (parsed.isAnonymous == true) return TokenResult.Expired
            val access = parsed.accessToken?.takeIf { it.isNotBlank() } ?: return TokenResult.Failed("no token")
            token = access
            tokenExpiresAtMs = parsed.expiresAtMs ?: (System.currentTimeMillis() + 30 * 60_000L)
            return TokenResult.Ok(access)
        }
    }

    private fun serverTimeMs(): Long? = runCatching {
        val request = Request.Builder().url(SERVER_TIME_URL).header("User-Agent", USER_AGENT).build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) return@use null
            gson.fromJson(r.body?.string().orEmpty(), ServerTime::class.java)?.serverTime?.let { it * 1000L }
        }
    }.getOrNull()

    /** Reads the newest secret out of the web player's bundle; null when none newer was found. */
    private fun discoverSecret(): WebPlayerSecret? {
        val now = System.currentTimeMillis()
        if (now - session.lastDiscoveryMs < DISCOVERY_INTERVAL_MS) return null
        session.lastDiscoveryMs = now
        return runCatching {
            val html = get(WEB_PLAYER_URL) ?: return@runCatching null
            var best: WebPlayerSecret? = null
            for (script in WebPlayerSecrets.scriptUrls(html).take(MAX_SCRIPTS)) {
                val js = get(script) ?: continue
                val found = WebPlayerSecrets.parse(js).firstOrNull() ?: continue
                if (best == null || found.version > best.version) best = found
            }
            best?.takeIf { it.version != session.secret().version }?.also {
                Timber.tag(TAG).i("web player secret v%d found", it.version)
                session.saveDiscovered(it)
            }
        }.getOrNull()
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
        const val WEB_PLAYER_URL = "https://open.spotify.com/"
        const val SERVER_TIME_URL = "https://open.spotify.com/api/server-time"
        const val TOKEN_URL = "https://open.spotify.com/api/token"
        const val BUDDYLIST_URL = "https://guc-spclient.spotify.com/presence-view/v1/buddylist"
        const val TOKEN_MARGIN_MS = 60_000L
        const val DISCOVERY_INTERVAL_MS = 24 * 60 * 60_000L
        const val MAX_SCRIPTS = 8
        const val MAX_SCRIPT_BYTES = 12L * 1024 * 1024
    }
}

package com.theveloper.pixelplay.data.social.web

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * The Spotify web sign-in behind "See friends' Spotify": the `sp_dc` cookie the web player is
 * signed in with (from the sign-in screen), kept encrypted, plus the few things the web player's
 * token request needs (its secret, its version, a random id made on this phone).
 *
 * Spotify's official Web API has no friend feed; this is the community route the
 * spotify-buddylist projects use. It is separate from the OAuth login (which stays the source of
 * everything else).
 */
@Singleton
class SpotifyWebSession @Inject constructor(
    @ApplicationContext private val context: Context
) : FeedSession {
    private val encrypted = PatientOpener(
        open = { encryptedPrefs().also(::adoptPlain) },
        pause = Thread::sleep,
        now = SystemClock::elapsedRealtime,
        onFailure = { Timber.w(it, "Spotify web session: encrypted prefs unavailable") },
    )

    /** Where things go while the encrypted store can't be opened; [adoptPlain] moves them over once it can. */
    private val plain: SharedPreferences by lazy { context.getSharedPreferences(PREFS_NAME_FALLBACK, Context.MODE_PRIVATE) }

    /** The encrypted store, or the plain one for as long as that can't be opened. */
    private val prefs: SharedPreferences get() = encrypted.get() ?: plain

    private fun encryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    /** What the listener did while the Keystore was out (signed in, or out) holds: it moves to the encrypted store, and leaves the plain one. */
    private fun adoptPlain(encrypted: SharedPreferences) {
        val cookie = plain.getString(KEY_SP_DC, null)?.takeIf { it.isNotBlank() }
        if (cookie != null) {
            encrypted.edit().putString(KEY_SP_DC, cookie).putBoolean(KEY_EXPIRED, plain.getBoolean(KEY_EXPIRED, false)).apply()
        } else if (plain.getBoolean(KEY_SIGNED_OUT, false)) {
            encrypted.edit().remove(KEY_SP_DC).remove(KEY_EXPIRED).apply()
        } else return
        plain.edit().clear().apply()
    }

    private inline fun <T> read(fallback: T, block: (SharedPreferences) -> T): T = try {
        block(prefs)
    } catch (e: Exception) {
        // An entry the Keystore can't open any more reads as absent.
        Timber.w(e, "Spotify web session: unreadable entry")
        fallback
    }

    // ─── The sign-in ─────────────────────────────────────────────────────────────────────

    @Volatile
    private var cookie: String? = null

    /** The cookie, or that there is none, is known for sure. */
    @Volatile
    private var cookieRead = false
    private var failedReads = 0
    private var failedReadAtMs = 0L

    @Synchronized
    override fun spDc(): String? {
        if (cookieRead) return cookie
        val store = encrypted.get()
        if (store == null) {
            // A sign-in made meanwhile is good; "none" is only an answer once the encrypted store is given up on.
            val kept = plain.getString(KEY_SP_DC, null)?.takeIf { it.isNotBlank() }
            if (kept == null && plain.getBoolean(KEY_SIGNED_OUT, false)) cookieRead = true
            if (encrypted.gaveUp) cookieRead = true
            cookie = kept
            return kept
        }
        try {
            cookie = store.getString(KEY_SP_DC, null)?.takeIf { it.isNotBlank() }
            cookieRead = true
        } catch (e: Exception) {
            Timber.w(e, "Spotify web session: unreadable sign-in")
            // The Keystore can stumble on a single entry too. One that stays unreadable is gone.
            val nowMs = SystemClock.elapsedRealtime()
            if (failedReads == 0 || nowMs - failedReadAtMs >= PatientOpener.FIRST_WAIT_MS) {
                failedReads++
                failedReadAtMs = nowMs
            }
            cookieRead = failedReads >= PatientOpener.ROUNDS
        }
        return cookie
    }

    @Synchronized
    override fun isReadable(): Boolean = spDc() != null || cookieRead

    override fun isExpired(): Boolean = read(false) { it.getBoolean(KEY_EXPIRED, false) }

    /** A completed sign-in. */
    @Synchronized
    fun signIn(spDc: String) = store(spDc)

    @Synchronized
    override fun rotateSpDc(old: String, new: String) {
        if (spDc() == old) store(new)
    }

    @Synchronized
    override fun markExpired(spDc: String) {
        if (spDc() == spDc) prefs.edit().putBoolean(KEY_EXPIRED, true).apply()
    }

    @Synchronized
    override fun markWorking(spDc: String) {
        if (spDc() == spDc && isExpired()) prefs.edit().putBoolean(KEY_EXPIRED, false).apply()
    }

    private fun store(value: String) {
        prefs.edit().putString(KEY_SP_DC, value).putBoolean(KEY_EXPIRED, false).remove(KEY_SIGNED_OUT).apply()
        cookie = value
        cookieRead = true
    }

    /** Main thread (the WebView's cookies). */
    @Synchronized
    fun disconnect() {
        val store = encrypted.get()
        (store ?: plain).edit().remove(KEY_SP_DC).remove(KEY_EXPIRED)
            // The encrypted copy can't be reached: it goes as soon as it can.
            .apply { if (store == null) putBoolean(KEY_SIGNED_OUT, true) }
            .apply()
        cookie = null
        cookieRead = true
        clearWebViewCookie()
    }

    /** Drops the WebView's own copy, so Spotify's page shows its sign-in form instead of the old account. */
    fun clearWebViewCookie() {
        // The cookie is Secure: Chromium only lets an https URL with Secure expire it.
        runCatching {
            val cookies = CookieManager.getInstance()
            cookies.setCookie("https://spotify.com/", "sp_dc=; Max-Age=0; Path=/; Domain=.spotify.com; Secure")
            cookies.setCookie("https://open.spotify.com/", "sp_dc=; Max-Age=0; Path=/; Secure")
            cookies.setCookie("https://accounts.spotify.com/", "sp_dc=; Max-Age=0; Path=/; Secure")
            cookies.flush()
        }
    }

    // ─── What the token request needs ────────────────────────────────────────────────────

    override fun secrets(): List<WebPlayerSecret> =
        listOfNotNull(manualSecret(), discoveredSecret(), WebPlayerSecret.BUNDLED).distinct()

    private fun discoveredSecret(): WebPlayerSecret? = read(null) {
        val version = it.getInt(KEY_FOUND_VERSION, -1)
        val secret = it.getString(KEY_FOUND_SECRET, null)
        if (version >= WebPlayerSecret.BUNDLED.version && !secret.isNullOrEmpty()) WebPlayerSecret(version, secret) else null
    }

    fun manualSecret(): WebPlayerSecret? = read(null) {
        val version = it.getInt(KEY_MANUAL_VERSION, -1)
        val secret = it.getString(KEY_MANUAL_SECRET, null)
        if (version > 0 && !secret.isNullOrEmpty()) WebPlayerSecret(version, secret) else null
    }

    fun setManualSecret(value: WebPlayerSecret?) {
        prefs.edit().apply {
            if (value == null) { remove(KEY_MANUAL_VERSION); remove(KEY_MANUAL_SECRET) }
            else { putInt(KEY_MANUAL_VERSION, value.version); putString(KEY_MANUAL_SECRET, value.secret) }
        }.apply()
    }

    override fun saveDiscovered(secret: WebPlayerSecret) {
        prefs.edit().putInt(KEY_FOUND_VERSION, secret.version).putString(KEY_FOUND_SECRET, secret.secret).apply()
    }

    @Synchronized
    override fun webDeviceId(): String =
        read(null) { it.getString(KEY_DEVICE_ID, null) } ?: UUID.randomUUID().toString().also { id ->
            prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        }

    override fun clientVersion(): Pair<String, Long>? = read(null) {
        it.getString(KEY_CLIENT_VERSION, null)?.let { version -> version to it.getLong(KEY_CLIENT_VERSION_AT, 0L) }
    }

    override fun saveClientVersion(version: String, atMs: Long) {
        prefs.edit().putString(KEY_CLIENT_VERSION, version).putLong(KEY_CLIENT_VERSION_AT, atMs).apply()
    }

    private companion object {
        const val PREFS_NAME = "spotify_web_session"
        const val PREFS_NAME_FALLBACK = "spotify_web_session_plain"
        const val KEY_SP_DC = "sp_dc"
        const val KEY_EXPIRED = "sp_dc_expired"
        const val KEY_SIGNED_OUT = "signed_out"
        const val KEY_MANUAL_VERSION = "totp_manual_version"
        const val KEY_MANUAL_SECRET = "totp_manual_secret"
        const val KEY_FOUND_VERSION = "totp_found_version"
        const val KEY_FOUND_SECRET = "totp_found_secret"
        const val KEY_DEVICE_ID = "web_device_id"
        const val KEY_CLIENT_VERSION = "web_client_version"
        const val KEY_CLIENT_VERSION_AT = "web_client_version_at"
    }
}

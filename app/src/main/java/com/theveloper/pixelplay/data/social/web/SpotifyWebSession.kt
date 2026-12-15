package com.theveloper.pixelplay.data.social.web

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber

/**
 * The Spotify web session behind "See your friends' Spotify activity": the `sp_dc` cookie the
 * web player is signed in with (from the sign-in screen), kept encrypted, plus the TOTP secret
 * the web player uses (auto-discovered, or set by hand in diagnostics).
 *
 * Spotify's official Web API has no friend feed; this is the community route the
 * spotify-buddylist projects use. It is separate from the OAuth login (which stays the source of
 * everything else).
 */
@Singleton
class SpotifyWebSession @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences by lazy { createPrefs() }

    private fun createPrefs(): SharedPreferences = try {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        Timber.e(e, "Spotify web session: encrypted prefs unavailable, using plain prefs")
        context.getSharedPreferences(PREFS_NAME_FALLBACK, Context.MODE_PRIVATE)
    }

    private val _isConnected by lazy { MutableStateFlow(spDc() != null) }
    /** A web session is stored (it may still turn out expired: see [markExpired]). */
    val isConnected: StateFlow<Boolean> by lazy { _isConnected.asStateFlow() }

    private val _expired = MutableStateFlow(false)
    /** Spotify refused the stored session: the friend feed needs a new sign-in. */
    val expired: StateFlow<Boolean> = _expired.asStateFlow()

    fun spDc(): String? = prefs.getString(KEY_SP_DC, null)?.takeIf { it.isNotBlank() }

    /** Reads `sp_dc` from the WebView's cookie jar for open.spotify.com; false when it isn't there yet. */
    fun captureFromCookies(cookieHeader: String?): Boolean {
        val value = cookieHeader?.split(';')
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("sp_dc=") }
            ?.removePrefix("sp_dc=")
            ?.takeIf { it.isNotBlank() }
            ?: return false
        prefs.edit().putString(KEY_SP_DC, value).apply()
        _isConnected.value = true
        _expired.value = false
        return true
    }

    fun markExpired() {
        _expired.value = true
    }

    fun disconnect() {
        prefs.edit().remove(KEY_SP_DC).apply()
        _isConnected.value = false
        _expired.value = false
        // The WebView's own copy too, so the next sign-in starts clean. Use https:// URLs with
        // Secure so Chromium reliably expires Spotify's Secure sp_dc cookie.
        runCatching {
            val cm = CookieManager.getInstance()
            cm.setCookie("https://spotify.com/", "sp_dc=; Max-Age=0; Path=/; Domain=.spotify.com; Secure")
            cm.setCookie("https://open.spotify.com/", "sp_dc=; Max-Age=0; Path=/; Secure")
            cm.setCookie("https://accounts.spotify.com/", "sp_dc=; Max-Age=0; Path=/; Secure")
            cm.flush()
        }
    }

    // ─── TOTP secret ─────────────────────────────────────────────────────────────────────

    /** The secret to use: a manual override, else the last one discovered, else the bundled one. */
    fun secret(): WebPlayerSecret {
        manualSecret()?.let { return it }
        val version = prefs.getInt(KEY_FOUND_VERSION, -1)
        val secret = prefs.getString(KEY_FOUND_SECRET, null)
        if (version > WebPlayerSecret.BUNDLED.version && !secret.isNullOrEmpty()) return WebPlayerSecret(version, secret)
        return WebPlayerSecret.BUNDLED
    }

    fun manualSecret(): WebPlayerSecret? {
        val version = prefs.getInt(KEY_MANUAL_VERSION, -1)
        val secret = prefs.getString(KEY_MANUAL_SECRET, null)
        return if (version > 0 && !secret.isNullOrEmpty()) WebPlayerSecret(version, secret) else null
    }

    fun setManualSecret(value: WebPlayerSecret?) {
        prefs.edit().apply {
            if (value == null) { remove(KEY_MANUAL_VERSION); remove(KEY_MANUAL_SECRET) }
            else { putInt(KEY_MANUAL_VERSION, value.version); putString(KEY_MANUAL_SECRET, value.secret) }
        }.apply()
    }

    fun saveDiscovered(value: WebPlayerSecret) {
        prefs.edit().putInt(KEY_FOUND_VERSION, value.version).putString(KEY_FOUND_SECRET, value.secret).apply()
    }

    var lastDiscoveryMs: Long
        get() = prefs.getLong(KEY_LAST_DISCOVERY, 0L)
        set(value) { prefs.edit().putLong(KEY_LAST_DISCOVERY, value).apply() }

    private companion object {
        const val PREFS_NAME = "spotify_web_session"
        const val PREFS_NAME_FALLBACK = "spotify_web_session_plain"
        const val KEY_SP_DC = "sp_dc"
        const val KEY_MANUAL_VERSION = "totp_manual_version"
        const val KEY_MANUAL_SECRET = "totp_manual_secret"
        const val KEY_FOUND_VERSION = "totp_found_version"
        const val KEY_FOUND_SECRET = "totp_found_secret"
        const val KEY_LAST_DISCOVERY = "totp_last_discovery"
    }
}

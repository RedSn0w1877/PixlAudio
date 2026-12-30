package com.theveloper.pixelplay.data.social

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The listener's sharing switches, in plain SharedPreferences (small, no Room table):
 *
 * - "Show what I play on Spotify" ([mirrorEnabled]): the silent Spotify player follows PixlAudio
 *   so Spotify records a genuine play. Off by default; only kept on once this phone passed the
 *   silent self-test ([mirrorVerified]).
 * - [mirrorOnMobileData]: the silent player streams too (about twice the data), so it waits for
 *   Wi-Fi unless this is on.
 * - "Share with PixlAudio friends" ([shareStatus]): publish now playing and this week's minutes
 *   to the status playlist ([statusPlaylistId]) friends read.
 */
@Singleton
class ListeningShareSettings @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _mirrorEnabled = MutableStateFlow(prefs.getBoolean(KEY_MIRROR_ENABLED, false))
    val mirrorEnabled: StateFlow<Boolean> = _mirrorEnabled.asStateFlow()

    private val _mirrorOnMobileData = MutableStateFlow(prefs.getBoolean(KEY_MIRROR_MOBILE_DATA, false))
    val mirrorOnMobileData: StateFlow<Boolean> = _mirrorOnMobileData.asStateFlow()

    private val _mirrorVerified = MutableStateFlow(prefs.getBoolean(KEY_MIRROR_VERIFIED, false))
    val mirrorVerified: StateFlow<Boolean> = _mirrorVerified.asStateFlow()

    // Off until Friends is first opened: nothing is created on the listener's Spotify profile unasked.
    private val _shareStatus = MutableStateFlow(prefs.getBoolean(KEY_SHARE_STATUS, false))
    val shareStatus: StateFlow<Boolean> = _shareStatus.asStateFlow()

    private val _statusPlaylistId = MutableStateFlow(prefs.getString(KEY_STATUS_PLAYLIST, null))
    val statusPlaylistId: StateFlow<String?> = _statusPlaylistId.asStateFlow()

    fun setMirrorEnabled(value: Boolean) = put(KEY_MIRROR_ENABLED, value) { _mirrorEnabled.value = it }
    fun setMirrorOnMobileData(value: Boolean) = put(KEY_MIRROR_MOBILE_DATA, value) { _mirrorOnMobileData.value = it }
    fun setMirrorVerified(value: Boolean) = put(KEY_MIRROR_VERIFIED, value) { _mirrorVerified.value = it }
    fun setShareStatus(value: Boolean) = put(KEY_SHARE_STATUS, value) { _shareStatus.value = it }

    /** Friends opened: sharing with PixlAudio friends starts on, unless the listener already chose. */
    fun onFriendsOpened() {
        if (!prefs.contains(KEY_SHARE_STATUS)) setShareStatus(true)
    }

    fun setStatusPlaylistId(value: String?) {
        prefs.edit().apply { if (value == null) remove(KEY_STATUS_PLAYLIST) else putString(KEY_STATUS_PLAYLIST, value) }.apply()
        _statusPlaylistId.value = value
    }

    /** Other status playlists in the listener's Spotify library: a friend may hold one of those links, so they are kept current too. */
    var otherStatusPlaylists: List<String>
        get() = playlistIds(KEY_OTHER_PLAYLISTS)
        set(value) = putPlaylistIds(KEY_OTHER_PLAYLISTS, value)

    /** Status playlists whose link friends hold and that Spotify no longer had; tried again now and then. */
    var lostStatusPlaylists: List<String>
        get() = playlistIds(KEY_LOST_PLAYLISTS)
        set(value) = putPlaylistIds(KEY_LOST_PLAYLISTS, value)

    /**
     * Rounds in a row in which Spotify had nothing behind [statusPlaylistId]. Kept over a restart: a playlist that was gone
     * needs more than a new text once it is back ([StatusPublisher]).
     */
    var statusPlaylistRefusals: Int
        get() = prefs.getInt(KEY_REFUSALS, 0)
        set(value) = prefs.edit().putInt(KEY_REFUSALS, value).apply()

    /** When the library was last searched for [otherStatusPlaylists]. */
    var othersCheckedAtMs: Long
        get() = prefs.getLong(KEY_OTHERS_CHECKED_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_OTHERS_CHECKED_AT, value).apply()

    private val _inviteAgain = MutableStateFlow(prefs.getBoolean(KEY_INVITE_AGAIN, false))

    /** The invite link is not the one friends were sent, and hasn't been sent since. */
    val inviteAgain: StateFlow<Boolean> = _inviteAgain.asStateFlow()

    fun setInviteAgain(value: Boolean) = put(KEY_INVITE_AGAIN, value) { _inviteAgain.value = it }

    private fun playlistIds(key: String): List<String> = prefs.getString(key, null).orEmpty().split(',').filter { it.isNotEmpty() }

    private fun putPlaylistIds(key: String, ids: List<String>) =
        prefs.edit().putString(key, ids.distinct().takeLast(MAX_KEPT_PLAYLISTS).joinToString(",")).apply()

    /** The status friends read last ([StatusCodec] text), kept so a restart carries on from it. */
    fun lastStatus(): String? = prefs.getString(KEY_LAST_STATUS, null)

    fun setLastStatus(text: String) = prefs.edit().putString(KEY_LAST_STATUS, text).apply()

    private fun put(key: String, value: Boolean, publish: (Boolean) -> Unit) {
        prefs.edit().putBoolean(key, value).apply()
        publish(value)
    }

    private companion object {
        const val PREFS_NAME = "listening_share"
        const val KEY_MIRROR_ENABLED = "mirror_enabled"
        const val KEY_MIRROR_MOBILE_DATA = "mirror_mobile_data"
        const val KEY_MIRROR_VERIFIED = "mirror_verified"
        const val KEY_SHARE_STATUS = "share_status"
        const val KEY_STATUS_PLAYLIST = "status_playlist_id"
        const val KEY_LAST_STATUS = "last_status"
        const val KEY_OTHER_PLAYLISTS = "other_status_playlists"
        const val KEY_LOST_PLAYLISTS = "lost_status_playlists"
        const val KEY_REFUSALS = "status_playlist_refusals"
        const val KEY_OTHERS_CHECKED_AT = "other_status_playlists_checked_at"
        const val KEY_INVITE_AGAIN = "invite_again"
        const val MAX_KEPT_PLAYLISTS = 5
    }
}

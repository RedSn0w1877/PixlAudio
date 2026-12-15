package com.theveloper.pixelplay.data.spotify.mirror

/**
 * The proof that the silent Spotify player is silent. Every frame of its page reports, every
 * 2 s and on every play, how many media elements it holds, how many play, and how many are not
 * muted at volume 0 (assets/spotify_mirror/silence.js).
 *
 * It is a violation when:
 * - any report counts a loud element, or
 * - Spotify says the mirror plays but no frame has confirmed a playing, silent element for
 *   [confirmWindowMs] (the playing element would then sit somewhere the guard does not reach).
 *
 * Pure; the caller serialises calls.
 */
class SilenceWatch(private val confirmWindowMs: Long = CONFIRM_WINDOW_MS) {
    private var remotePlayingSinceMs: Long? = null
    private var lastConfirmedAtMs = Long.MIN_VALUE / 2

    /** True while Spotify says the mirror is playing and silence must be continuously confirmed. */
    val isWatching: Boolean get() = remotePlayingSinceMs != null

    /** Returns true when this report is a violation. */
    fun onReport(playing: Int, loud: Int, nowMs: Long): Boolean {
        if (loud > 0) return true
        if (playing > 0) lastConfirmedAtMs = nowMs
        return false
    }

    fun onRemotePlaying(nowMs: Long) {
        if (remotePlayingSinceMs == null) remotePlayingSinceMs = nowMs
    }

    fun onRemoteStopped() {
        remotePlayingSinceMs = null
    }

    /** Returns true when the mirror has played unconfirmed for too long. */
    fun check(nowMs: Long): Boolean {
        val since = remotePlayingSinceMs ?: return false
        if (nowMs - since < confirmWindowMs) return false
        return nowMs - lastConfirmedAtMs > confirmWindowMs
    }

    companion object {
        const val CONFIRM_WINDOW_MS = 6_000L
    }
}

package com.theveloper.pixelplay.data.spotify.mirror

/**
 * The proof that the silent Spotify player is silent. The frames of its page report, every few
 * seconds and whenever something starts, how many media elements they hold, how many play, and
 * how many are not muted at volume 0 (assets/spotify_mirror/silence.js).
 *
 * Two things can go wrong, and [MirrorEngine] treats them differently:
 * - a report counts a loud element ([onReport] returns true): proven, the mirror is off for good;
 * - Spotify says the mirror plays but no frame has confirmed a playing, silent element for
 *   [confirmWindowMs] ([check]): unproven, so the page goes at once and is tried again later.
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
        /** Two missed answers in a row (the app asks every [MirrorEngine.BEAT_MS]). */
        const val CONFIRM_WINDOW_MS = 12_000L
    }
}

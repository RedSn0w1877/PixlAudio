package com.theveloper.pixelplay.data.spotify.mirror

/**
 * How far the silent player's audio really gets. Pure.
 *
 * The SDK is no witness for that: between two of its own events it works its position out from the time that has
 * passed, so it "plays on" through a dead connection. The page's media elements do know, and silence.js reports their
 * clock with every silence report.
 */
class MediaClock {
    private var lastMs: Long? = null
    private var lastAtMs = 0L

    /** When the clock was last seen to move (or the watch began). */
    var movedAtMs = 0L
        private set

    /** Audio really played since [restart]; jumps (a seek, the next song's element) don't count. */
    var playedMs = 0L
        private set

    /** Time lost to standing still since [restart]: how far the SDK's position is ahead of the truth. */
    var lostMs = 0L
        private set

    fun restart(nowMs: Long) {
        // An element reports the moment it starts, just before the SDK says so: that report is where to measure from.
        if (nowMs - lastAtMs > REPORT_JITTER_MS) lastMs = null
        movedAtMs = nowMs
        playedMs = 0L
        lostMs = 0L
    }

    /** The position was changed on purpose: what was lost before it is made good. */
    fun forgiveLoss() {
        lostMs = 0L
        // The next report compares with a position from before the jump.
        lastMs = null
    }

    /** One report of a page that plays: the sum of its playing elements' positions. */
    fun onReport(clockMs: Long, nowMs: Long) {
        val before = lastMs
        val passed = nowMs - lastAtMs
        lastMs = clockMs
        lastAtMs = nowMs
        if (before == null || clockMs == before) {
            if (before != null) lostMs += passed
            return
        }
        movedAtMs = nowMs
        val step = clockMs - before
        if (step in 0L..passed + REPORT_JITTER_MS) {
            playedMs += step
            // A report is a little early or late every time; only a real gap is a loss.
            if (passed - step > REPORT_JITTER_MS) lostMs += passed - step
        }
    }

    private companion object {
        const val REPORT_JITTER_MS = 1_000L
    }
}

/** "Test Spotify sharing" passes on proof only: a frame said that an element plays, silent, and its clock moved on. Pure. */
class SilentPlayProof {
    private val clock = MediaClock()
    private var started = false

    /** At least one report counted a playing element and none that could be heard. */
    var confirmedSilent = false
        private set
    var loud = false
        private set

    val advanced: Boolean get() = clock.playedMs >= ENOUGH_MS
    val playedMs: Long get() = clock.playedMs

    fun onReport(playing: Int, loudElements: Int, clockMs: Long?, nowMs: Long) {
        if (loudElements > 0) loud = true
        if (playing <= 0) return
        if (loudElements == 0) confirmedSilent = true
        if (!started) {
            started = true
            clock.restart(nowMs)
        }
        if (clockMs != null) clock.onReport(clockMs, nowMs)
    }

    companion object {
        const val ENOUGH_MS = 2_000L
    }
}

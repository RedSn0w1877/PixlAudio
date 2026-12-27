package com.theveloper.pixelplay.listenparty

/**
 * Turns the host player's position readings into [PartyTimeline]s worth sending.
 *
 * A reading wobbles by a few milliseconds, so while the music simply goes on the line is only moved to the median of
 * nine readings, and only sent again when it moved or is two seconds old. A pause, a new song, another speed or a jump
 * goes out at once.
 */
class AnchorTracker {
    private var seq = 0L
    private var sentAtUs = 0L
    private var pendingJump = false
    private val residuals = ArrayList<Long>()

    var current: PartyTimeline? = null
        private set

    /** A reading taken at [nowUs]. Returns the line to send, or null when what the guests have is still right. */
    fun sample(key: String, playing: Boolean, posUs: Long, nowUs: Long, ratePpm: Long): PartyTimeline? {
        val line = current
        val pos = maxOf(posUs, 0L)
        if (line == null || line.key != key || line.playing != playing || line.ratePpm != ratePpm) {
            return send(key, playing, pos, nowUs, ratePpm)
        }
        val off = pos - line.posAt(nowUs)
        val distance = if (off < 0) -off else off
        if (!playing) {
            if (distance > PAUSED_JUMP_US || nowUs - sentAtUs >= RESEND_US) return send(key, false, pos, nowUs, ratePpm)
            return null
        }
        if (distance > JUMP_US) {
            // One odd reading right around a buffer change is not a seek; two are, and a big one always is.
            if (distance > SURE_JUMP_US || pendingJump) return send(key, true, pos, nowUs, ratePpm)
            pendingJump = true
            return null
        }
        pendingJump = false
        residuals.add(off)
        if (residuals.size < WINDOW) return null
        val middle = residuals.sorted()[WINDOW / 2]
        residuals.clear()
        val moved = middle > MOVED_US || middle < -MOVED_US
        if (!moved && nowUs - sentAtUs < RESEND_US) return null
        return send(key, true, maxOf(line.posAt(nowUs) + middle, 0L), nowUs, ratePpm)
    }

    /** Nothing plays any more (the queue was emptied). */
    fun clear() {
        current = null
        pendingJump = false
        residuals.clear()
    }

    private fun send(key: String, playing: Boolean, posUs: Long, nowUs: Long, ratePpm: Long): PartyTimeline {
        seq += 1
        sentAtUs = nowUs
        pendingJump = false
        residuals.clear()
        val line = PartyTimeline(seq, key, playing, posUs, nowUs, ratePpm)
        current = line
        return line
    }

    companion object {
        const val WINDOW = 9
        const val MOVED_US = 3_000L
        const val JUMP_US = 60_000L
        const val SURE_JUMP_US = 300_000L
        const val PAUSED_JUMP_US = 20_000L
        const val RESEND_US = 2_000_000L
    }
}

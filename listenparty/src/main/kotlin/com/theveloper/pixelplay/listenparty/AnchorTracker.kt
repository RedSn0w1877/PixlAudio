package com.theveloper.pixelplay.listenparty

/**
 * Turns the host player's position readings into [PartyTimeline]s worth sending.
 *
 * Every move of the line is a correction every guest has to make, so a reading that wobbles, or that wanders for a second
 * after a start, must not move it: while the music simply goes on the line moves to the median of nine readings, and only
 * when that is [MOVED_US] away. Otherwise the same line is repeated every two seconds. A pause, a new song or another speed
 * goes out at once, a seek with the second reading that shows it.
 */
class AnchorTracker {
    private var seq = 0L
    private var sentAtUs = 0L
    private var awayFor = 0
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
            // One odd reading right around a buffer change is not a seek. A small distance has to last longer than a big one.
            awayFor++
            if (awayFor >= if (distance > SEEK_US) SEEK_READINGS else JUMP_READINGS) return send(key, true, pos, nowUs, ratePpm)
            return null
        }
        awayFor = 0
        residuals.add(off)
        if (residuals.size < WINDOW) return null
        val middle = residuals.sorted()[WINDOW / 2]
        residuals.clear()
        val moved = middle > MOVED_US || middle < -MOVED_US
        if (!moved && nowUs - sentAtUs < RESEND_US) return null
        // Said again unmoved: adding what is within the wobble each time would let the line wander.
        return send(key, true, maxOf(line.posAt(nowUs) + (if (moved) middle else 0L), 0L), nowUs, ratePpm)
    }

    /** Nothing plays any more (the queue was emptied). */
    fun clear() {
        current = null
        awayFor = 0
        residuals.clear()
    }

    private fun send(key: String, playing: Boolean, posUs: Long, nowUs: Long, ratePpm: Long): PartyTimeline {
        seq += 1
        sentAtUs = nowUs
        awayFor = 0
        residuals.clear()
        val line = PartyTimeline(seq, key, playing, posUs, nowUs, ratePpm)
        current = line
        return line
    }

    companion object {
        const val WINDOW = 9
        const val MOVED_US = 6_000L
        const val JUMP_US = 80_000L
        const val JUMP_READINGS = 8
        const val SEEK_US = 400_000L
        const val SEEK_READINGS = 2
        const val PAUSED_JUMP_US = 20_000L
        const val RESEND_US = 2_000_000L
    }
}

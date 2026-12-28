package com.theveloper.pixelplay.listenparty

/**
 * How far the host's clock is ahead of this phone's, from ping / pong pairs.
 *
 * One round trip does not say when in between the host answered, only that it was somewhere in between: the true offset is
 * within half the round trip of the middle. Every answer is such a range, so the truth is where all ranges overlap. The value
 * is only moved when an answer proves it wrong. A ping that waited for a sleeping radio has a wide range and moves nothing,
 * where an average would follow it and drag the music along.
 *
 * Two crystals drift apart a little, so an answer's range widens as it ages.
 */
class ClockSync {
    private class Sample(val offsetUs: Long, val rttUs: Long, val atUs: Long) {
        fun halfUs(nowUs: Long): Long = rttUs / 2 + 1 + maxOf(nowUs - atUs, 0L) * DRIFT_PPM / 1_000_000
    }

    private val samples = ArrayList<Sample>()
    private var value: Long? = null
    private var lowUs = 0L
    private var highUs = 0L

    /**
     * One answered ping: sent at [t0] and answered at [t3] on this phone's clock, received at [t1] and answered at [t2] on
     * the host's. False when the numbers cannot be true.
     */
    fun add(t0: Long, t1: Long, t2: Long, t3: Long): Boolean {
        val rtt = (t3 - t0) - (t2 - t1)
        if (t3 < t0 || t2 < t1 || rtt < 0 || rtt > MAX_RTT_US) return false
        samples.add(Sample(((t1 - t0) + (t2 - t3)) / 2, rtt, t3))
        if (samples.size > MAX_SAMPLES) {
            // The one that says least goes, never the newest.
            var widest = 0
            for (i in 1 until samples.size - 1) if (samples[i].halfUs(t3) > samples[widest].halfUs(t3)) widest = i
            samples.removeAt(widest)
        }
        settle(t3)
        return true
    }

    private fun settle(nowUs: Long) {
        while (true) {
            var low = Long.MIN_VALUE
            var high = Long.MAX_VALUE
            for (sample in samples) {
                val half = sample.halfUs(nowUs)
                low = maxOf(low, sample.offsetUs - half)
                high = minOf(high, sample.offsetUs + half)
            }
            if (low <= high || samples.size == 1) {
                lowUs = low
                highUs = high
                break
            }
            // They cannot all be true: a clock was set anew. The oldest is the likeliest to speak of the clock before.
            samples.removeAt(0)
        }
        if (samples.size < MIN_SAMPLES) {
            // Right after such a change what was known is wrong by an unknown amount; until then there was nothing.
            value = value?.coerceIn(lowUs, highUs)
            return
        }
        value = (value ?: (lowUs + (highUs - lowUs) / 2)).coerceIn(lowUs, highUs)
    }

    fun reset() {
        samples.clear()
        value = null
        lowUs = 0
        highUs = 0
    }

    /** The offset to add to this phone's clock to get the host's; null until enough pings were answered. */
    fun offsetUs(): Long? = value

    /** How wrong [offsetUs] can be at most. */
    fun boundUs(): Long? = value?.let { maxOf(highUs - it, it - lowUs) }

    /** The fastest round trip among the answers kept. */
    fun bestRttUs(): Long? = samples.minOfOrNull { it.rttUs }

    /** The last answered round trip. */
    fun lastRttUs(): Long? = samples.lastOrNull()?.rttUs

    companion object {
        const val MIN_SAMPLES = 4
        const val MAX_SAMPLES = 32
        const val MAX_RTT_US = 2_000_000L

        /** More than two phones' crystals differ. */
        const val DRIFT_PPM = 100L
    }
}

package com.theveloper.pixelplay.listenparty

/**
 * How far the host's clock is ahead of this phone's, from ping / pong pairs (the NTP arithmetic).
 *
 * Wi-Fi delays are lopsided when a radio sleeps or the link is busy carrying the song, and a lopsided trip is a wrong
 * offset. The fastest round trips are the ones that waited for nothing, so only those count.
 */
class ClockSync {
    private class Sample(val offsetUs: Long, val rttUs: Long, val atUs: Long)

    private val samples = ArrayList<Sample>()

    /**
     * One answered ping: sent at [t0] and answered at [t3] on this phone's clock, received at [t1] and answered at [t2] on
     * the host's. False when the numbers cannot be true.
     */
    fun add(t0: Long, t1: Long, t2: Long, t3: Long): Boolean {
        val rtt = (t3 - t0) - (t2 - t1)
        if (t3 < t0 || t2 < t1 || rtt < 0 || rtt > MAX_RTT_US) return false
        samples.add(Sample(((t1 - t0) + (t2 - t3)) / 2, rtt, t3))
        while (samples.size > MAX_SAMPLES || (samples.size > MIN_SAMPLES && t3 - samples[0].atUs > KEEP_US)) samples.removeAt(0)
        return true
    }

    fun reset() = samples.clear()

    /** The offset to add to this phone's clock to get the host's; null until enough pings were answered. */
    fun offsetUs(): Long? {
        if (samples.size < MIN_SAMPLES) return null
        val best = samples.sortedWith(compareBy<Sample> { it.rttUs }.thenByDescending { it.atUs })
        val limit = best[0].rttUs * 3 / 2 + 1_000
        var sum = 0L
        var count = 0
        for (sample in best) {
            if (count == BEST || sample.rttUs > limit) break
            sum += sample.offsetUs - best[0].offsetUs
            count++
        }
        return best[0].offsetUs + sum / count
    }

    /** The fastest round trip seen lately: half of it bounds how wrong [offsetUs] can be. */
    fun bestRttUs(): Long? = samples.minOfOrNull { it.rttUs }

    companion object {
        const val MIN_SAMPLES = 4
        const val MAX_SAMPLES = 32
        const val BEST = 5
        const val MAX_RTT_US = 2_000_000L
        const val KEEP_US = 30_000_000L
    }
}

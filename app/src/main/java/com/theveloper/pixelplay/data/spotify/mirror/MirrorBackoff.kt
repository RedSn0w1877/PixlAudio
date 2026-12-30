package com.theveloper.pixelplay.data.spotify.mirror

/**
 * Exponential backoff with jitter (±20 %): [baseMs], twice that, and so on up to [maxMs]. Pure;
 * [random] returns 0.0 until 1.0.
 */
class MirrorBackoff(
    private val baseMs: Long,
    private val maxMs: Long,
    private val random: () -> Double,
) {
    var failures = 0
        private set

    /** Counts one more failure and returns how long to wait. */
    fun next(): Long {
        failures++
        val raw = baseMs shl (failures - 1).coerceAtMost(MAX_SHIFT)
        return (raw.coerceAtMost(maxMs) * (1.0 - JITTER + 2 * JITTER * random())).toLong()
    }

    fun reset() {
        failures = 0
    }

    private companion object {
        const val JITTER = 0.2
        const val MAX_SHIFT = 16
    }
}

package com.theveloper.pixelplay.presentation.lyrics.model

import kotlin.math.max

/**
 * The small pump of light on what the singer leans on ("the lors get a slight pump of light glowing just
 * like BARELY BARELY lighter", Hoa, 2026-12-31). Light only: no size and no movement.
 *
 * A timed piece gets it when it is long **for its song**: at least [MIN_MS], at least [FROM_RATIO] times the
 * song's median piece, and among the longest [LONGEST_SHARE] of the song. The unit is what the source timed:
 * with syllable times only "lors" of "colors", with word times the word.
 *
 * It is meant to be rare. In real songs a fifth of the pieces is spread over four lines out of five, a twentieth
 * over about one in five (`SungPumpTest` counts it).
 *
 * Runs once per song in [PreparedLyricsBuilder], off the main thread.
 */
object SungPump {
    /** Off switch. */
    const val ENABLED = true

    /** The strongest pump there is. The one number for the owner's taste: the weaker ones follow it. */
    const val CEILING = 0.17f

    /** The weakest pump, as a share of [CEILING]: 0.12 of 0.17. */
    const val WEAKEST_SHARE = 0.12f / 0.17f

    const val MIN_MS = 300L
    const val FROM_RATIO = 1.6f
    const val FULL_RATIO = 3f

    /** One piece in twenty at most. */
    const val LONGEST_SHARE = 0.05f

    /** With fewer pieces than this there is no "usual" length to compare with. */
    const val MIN_PIECES = 20

    /** Strength of a piece [ratio] times as long as the song's median piece, once it qualifies. */
    fun strength(ratio: Float): Float {
        val x = ((ratio - FROM_RATIO) / (FULL_RATIO - FROM_RATIO)).coerceIn(0f, 1f)
        val soft = x * x * (3f - 2f * x)
        return CEILING * (WEAKEST_SHARE + (1f - WEAKEST_SHARE) * soft)
    }

    /** The pump of every piece of a song, 0 for none. [durationsMs] holds the pieces whose length the source knows. */
    fun strengths(durationsMs: LongArray): FloatArray {
        val n = durationsMs.size
        val out = FloatArray(n)
        if (!ENABLED || n < MIN_PIECES) return out
        val sorted = durationsMs.sortedArray()
        val median = (sorted[(n - 1) / 2] + sorted[n / 2]) / 2f
        if (median <= 0f) return out
        // Shortest length that is still among the longest twentieth. Equal lengths stay in or out together.
        val room = (n * LONGEST_SHARE).toInt()
        val shortest = max(MIN_MS, if (room < 1) Long.MAX_VALUE else sorted[n - room - 1] + 1L)
        for (i in 0 until n) {
            val ratio = durationsMs[i] / median
            if (durationsMs[i] >= shortest && ratio >= FROM_RATIO) out[i] = strength(ratio)
        }
        return out
    }
}

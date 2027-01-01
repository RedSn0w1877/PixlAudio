package com.theveloper.pixelplay.data.service.player

import kotlinx.coroutines.delay

/**
 * How [InstrumentalCrossfadeController.crossfadeToInstrumental] places the switch from the vocals to the
 * instrumental.
 *
 * @property startAtPositionMs the player position to start fading at (the next gap between sung words),
 *   or null to start as soon as the instrumental is in step. A position already passed starts at once.
 * @property fadeMs the length of the fade, clamped to [CrossfadeRamp.MIN_FADE_MS]..[CrossfadeRamp.MAX_FADE_MS].
 * @property maxWaitMs the longest the start may wait for [startAtPositionMs] (a paused or seeking player
 *   never gets there).
 */
data class CrossfadeRequest(
    val startAtPositionMs: Long? = null,
    val fadeMs: Long = CrossfadeRamp.DEFAULT_FADE_MS,
    val maxWaitMs: Long = CrossfadeRamp.DEFAULT_MAX_WAIT_MS,
)

/**
 * The timing maths of the Sing crossfade, apart from any player so it is unit-tested with virtual time:
 * a linear equal-gain ramp and the wait for a position. What lines the two players up is [StepKeeper].
 */
internal object CrossfadeRamp {
    const val DEFAULT_FADE_MS = 700L
    const val MIN_FADE_MS = 300L
    const val MAX_FADE_MS = 700L

    /** Out, and in again, when the two may not overlap ([cross]). */
    const val APART_FADE_MS = 140L

    /** A ramp changes the volumes this often. */
    const val STEP_MS = 16L

    /** Waiting for a position looks at the player this often. */
    const val POSITION_POLL_MS = 8L

    /** The longest a switch waits for its planned start. */
    const val DEFAULT_MAX_WAIT_MS = 1_200L

    fun clampFadeMs(fadeMs: Long): Long = fadeMs.coerceIn(MIN_FADE_MS, MAX_FADE_MS)

    /**
     * Moves two volumes in step: the outgoing one from [outFrom] to [outTo], the incoming one from [inFrom]
     * to [inTo], over [durationMs]. With the vocals and the instrumental both at [outFrom] / [inTo] equal to
     * the player's own volume the two always add up to that volume (equal gain), which keeps the instrumental
     * steady and fades only the vocals out of the correlated mix.
     *
     * The progress comes from [clock], not from counting steps, so a slow frame cannot stretch the fade.
     * Returns false, leaving the volumes where they were, as soon as [stillValid] says the ramp no longer
     * applies (the song changed, the player went away); true once both volumes sit exactly on their targets.
     */
    suspend fun ramp(
        durationMs: Long,
        outFrom: Float,
        outTo: Float,
        inFrom: Float,
        inTo: Float,
        setOut: (Float) -> Unit,
        setIn: (Float) -> Unit,
        stillValid: () -> Boolean,
        clock: () -> Long,
    ): Boolean {
        val duration = durationMs.coerceAtLeast(1L)
        val startedAt = clock()
        while (true) {
            if (!stillValid()) return false
            val t = ((clock() - startedAt).toFloat() / duration).coerceIn(0f, 1f)
            if (t >= 1f) {
                setOut(outTo)
                setIn(inTo)
                return true
            }
            setOut(outFrom + (outTo - outFrom) * t)
            setIn(inFrom + (inTo - inFrom) * t)
            delay(STEP_MS)
        }
    }

    /**
     * From one version of the song to the other. Two that are [apart] (not in step, see [StepKeeper.APART_MS]) are never
     * heard at once: the one goes before the other comes, which is a short breath instead of an echo.
     */
    suspend fun cross(
        apart: Boolean,
        durationMs: Long,
        outFrom: Float,
        setOut: (Float) -> Unit,
        inFrom: Float,
        inTo: Float,
        setIn: (Float) -> Unit,
        stillValid: () -> Boolean,
        clock: () -> Long,
    ): Boolean {
        if (!apart) return ramp(durationMs, outFrom, 0f, inFrom, inTo, setOut, setIn, stillValid, clock)
        return ramp(APART_FADE_MS, outFrom, 0f, inFrom, inFrom, setOut, {}, stillValid, clock) &&
            ramp(APART_FADE_MS, 0f, 0f, inFrom, inTo, {}, setIn, stillValid, clock)
    }

    /**
     * Waits until [position] reaches [targetMs], for at most [maxWaitMs]. A target already passed returns
     * at once ("if already late, start now"); the hard stop starts the switch anyway. False only when
     * [stillValid] stopped being true.
     */
    suspend fun awaitPosition(
        position: () -> Long,
        targetMs: Long,
        maxWaitMs: Long,
        stillValid: () -> Boolean,
        clock: () -> Long,
    ): Boolean {
        val giveUpAt = clock() + maxWaitMs
        while (position() < targetMs) {
            if (!stillValid()) return false
            if (clock() >= giveUpAt) break
            delay(POSITION_POLL_MS)
        }
        return stillValid()
    }
}

/**
 * The numbers of a Spatial audio rendition swap (cloud-audio-spec §6.3, [SpatialRenditionSwap]), kept beside Sing's and
 * apart from them: Sing's fades stay 300-700 ms with no "time left" rule, and nothing here goes through
 * [CrossfadeRamp.clampFadeMs].
 */
internal object RenditionSwapTiming {
    /** §6.3: a short linear crossfade of about 250 ms. */
    const val FADE_MS = 250L

    /** §6.3: a render takes over mid-song only with at least 20 s left. */
    const val MIN_REMAINING_MS = 20_000L

    /** A seek counts as in flight for this long after it was asked for. */
    const val SEEK_SETTLE_MS = 1_000L

    /**
     * A render switches in mid-song only when its length is within this of the audio playing (iOS: the same 50 ms).
     * A render made from other audio of the song (SpotiFLAC's file vs the video's stream, which can have another intro
     * or length) would land in the wrong place; it is used from the next play instead.
     */
    const val LINE_UP_TOLERANCE_MS = 50L

    /** The time lining the two up may take before the fade starts anyway. Nobody hears it: the song plays on. */
    const val ALIGN_BUDGET_MS = 6_000L
}

package com.theveloper.pixelplay.presentation.lyrics

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableLongStateOf
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sign

/**
 * A primitive `Long` supplier. The lyrics frame loop reads positions through these every frame; a
 * `() -> Long` is a `Function0<Long>` whose `invoke()` boxes each millisecond value.
 */
fun interface LongSource {
    fun getAsLong(): Long
}

private val ZeroLongSource = LongSource { 0L }

/**
 * The lyrics time base (spec §3.4). Once per frame, [tick] reads the player position through
 * [positionProvider] (expected to be the frame-accurate, speed-aware `framePositionMs()` on the
 * main thread), adds the lyric sync offset, and publishes the result in [nowMs].
 *
 * - **Corrections:** the player corrects its own position every few seconds, by up to a few hundred ms.
 *   Such a step is not shown but owed, and paid back while playing at [CORRECTION_PACE] of the pace,
 *   so the light neither stops nor rushes, and time never steps back. A pause keeps what is owed.
 * - **Seek detection:** a jump of more than [SEEK_THRESHOLD_MS] away from the prediction
 *   (last time + elapsed frame time × speed while playing) counts as a seek, and so does any step right
 *   after a tapped line ([expectJump]); the engine picks it up once through [consumeSeek].
 *
 * [nowMs] is snapshot state: read it only in draw (and only for hot rows), never in composition.
 */
@Stable
class LyricsClock(
    private val positionProvider: LongSource,
    private val offsetMsProvider: LongSource = ZeroLongSource,
) {
    private val nowState = mutableLongStateOf(0L)

    /** Lyrics time in ms: `playerPosition + lyricsSyncOffset`, guarded. Snapshot state. */
    val nowMs: Long get() = nowState.longValue

    /** Same value as [nowMs] without a snapshot read, for the frame loop. */
    var currentMs: Long = 0L
        private set

    /** Set by the owner from the player state; the guard and the prediction only apply while playing. */
    var isPlaying: Boolean = false

    /** Playback speed used to predict the next position (seek detection only). */
    var playbackSpeed: Float = 1f

    /** Number of seeks detected since construction or [reset]. */
    var seekCount: Int = 0
        private set

    /** [currentMs] with the parts of a millisecond that frames of 8.3 ms would lose. */
    private var exactMs = 0.0

    private var initialized = false
    private var lastFrameNanos = 0L
    private var lastOffsetMs = 0L
    private var lastRawMs = 0L

    /** What is left of the corrections: how far the published time still runs ahead of (or behind) the player. */
    private var owedMs = 0.0
    private var sinceStepMs = Double.MAX_VALUE

    /** Steps that came less than [STEPS_APART_MS] after the one before. */
    private var stepsInRow = 0

    /** Time since the clock was last playing; it has not played yet. */
    private var pausedForMs = Double.MAX_VALUE

    /** How much longer the player may take to land on a tapped line. */
    private var jumpWithinMs = 0.0
    private var seekPending = false
    private var rebasePending = false

    /**
     * Reads the lyrics time right now (player position + offset) without publishing it or
     * touching the guard. The frame loop uses it while idle to notice a seek or an offset change
     * that happened while paused. As long as the player stands where the last [tick] saw it this is
     * [currentMs], also with a part of a correction still to be paid back.
     */
    fun peekMs(): Long {
        val raw = positionProvider.getAsLong() + offsetMsProvider.getAsLong()
        return if (initialized && raw == lastRawMs) currentMs else raw
    }

    /**
     * The frame loop went idle: the next [tick] must not predict across the idle gap (that gap is
     * wall-clock time with no frames, and would read as a seek on resume).
     */
    fun rebase() {
        rebasePending = true
    }

    /**
     * Samples the player once. Call exactly once per frame, before `LyricsEngine.step`.
     * @return `true` if this sample was a seek.
     */
    fun tick(frameNanos: Long): Boolean {
        val offset = offsetMsProvider.getAsLong()
        val raw = positionProvider.getAsLong() + offset
        val offsetChanged = offset != lastOffsetMs
        lastOffsetMs = offset
        if (!initialized) {
            initialized = true
            lastFrameNanos = frameNanos
            adopt(raw)
            return false
        }
        val wallMs = ((frameNanos - lastFrameNanos) / 1e6).coerceAtLeast(0.0)
        val elapsedMs = if (rebasePending) 0.0 else wallMs
        rebasePending = false
        lastFrameNanos = frameNanos
        sinceStepMs += wallMs
        pausedForMs = if (isPlaying) 0.0 else pausedForMs + wallMs

        val expectedMs = if (isPlaying) elapsedMs * playbackSpeed else 0.0
        val predicted = exactMs + expectedMs
        val stepMs = (raw - lastRawMs) - expectedMs
        val isStep = abs(stepMs) > MIN_STEP_MS + elapsedMs
        val landed = isStep && jumpWithinMs > 0.0
        jumpWithinMs -= elapsedMs
        // A user's timing nudge is intentional, even when it moves backwards by only 100 ms.
        val isSeek = offsetChanged || landed || abs(raw - predicted) > SEEK_THRESHOLD_MS
        if (isSeek) {
            jumpWithinMs = 0.0
            seekPending = true
            seekCount++
            adopt(raw)
            return true
        }
        if (!isPlaying) {
            if (raw != lastRawMs) followWhilePaused(raw, isStep, wallMs)
            return false
        }
        // The controller's position is extrapolated between the session's updates (every 3 s) and each update
        // corrects it by up to a few hundred ms: the player's own position runs a little fast, then steps back.
        // Snapping to that made the words jump every few seconds (Hoa, 2026-11-11), and easing it in within a third
        // of a second still held the light for up to 0.18 s. The steps are now paid back slowly instead.
        lastRawMs = raw
        if (isStep) owedMs = if (isCorrection(stepMs)) owedMs - stepMs else 0.0
        val paid = CORRECTION_PACE * elapsedMs
        owedMs = if (abs(owedMs) <= paid) 0.0 else owedMs - sign(owedMs) * paid
        // The rest of the difference is a few ms of frame jitter.
        val eased = predicted + (raw + owedMs - predicted) * EASE_PER_FRAME
        if (eased > exactMs) publish(eased)
        return false
    }

    /** Counts a step of the player's time. Larger ones and those of a finger on the seek bar are no corrections. */
    private fun isCorrection(stepMs: Double): Boolean {
        stepsInRow = if (sinceStepMs <= STEPS_APART_MS) stepsInRow + 1 else 1
        sinceStepMs = 0.0
        return abs(stepMs) <= MAX_CORRECTION_MS && stepsInRow < STEPS_OF_A_FINGER
    }

    /** Paused, and the player's time is not the one of the last frame. */
    private fun followWhilePaused(raw: Long, isStep: Boolean, wallMs: Double) {
        val movedMs = (raw - lastRawMs).toDouble()
        // The session's answer to the pause: a moment later it tells where the player really stopped.
        val isAnswer = isStep && pausedForMs <= STEPS_APART_MS && isCorrection(movedMs)
        when {
            // The music plays and the clock has not been told yet: the light goes along.
            movedMs > 0.0 && movedMs <= min(wallMs + MIN_STEP_MS, LATE_NOTICE_MS) -> {
                lastRawMs = raw
                publish(exactMs + movedMs)
            }
            // A few ms of jitter must not drop what is owed.
            isAnswer || (!isStep && owedMs != 0.0) -> {
                lastRawMs = raw
                owedMs -= movedMs
            }
            else -> adopt(raw)
        }
    }

    /** The listener tapped a line: the player's next step is the way there, however short it is. */
    fun expectJump() {
        jumpWithinMs = JUMP_WITHIN_MS
    }

    /** Returns whether a seek happened since the last call, and clears the flag. */
    fun consumeSeek(): Boolean {
        val s = seekPending
        seekPending = false
        return s
    }

    /** Flags a seek the owner knows about (e.g. tap-to-seek) without waiting for detection. */
    fun markSeek() {
        seekPending = true
        seekCount++
    }

    /** Forget the history (song change): the next [tick] adopts the position as-is. */
    fun reset() {
        initialized = false
        seekPending = false
        jumpWithinMs = 0.0
    }

    /** Takes the player's time as it is. */
    private fun adopt(rawMs: Long) {
        lastRawMs = rawMs
        owedMs = 0.0
        publish(rawMs.toDouble())
    }

    private fun publish(value: Double) {
        exactMs = value
        val ms = floor(value).toLong()
        currentMs = ms
        if (nowState.longValue != ms) nowState.longValue = ms
    }

    companion object {
        const val SEEK_THRESHOLD_MS = 1_000L

        /** The share of a small disagreement with the player taken per frame while playing (see [tick]). */
        const val EASE_PER_FRAME = 0.12

        /** How much faster or slower than the music the lyrics may run while a correction is paid back. */
        const val CORRECTION_PACE = 0.10

        /** Largest step that counts as a correction; anything bigger is followed right away. Several add up. */
        const val MAX_CORRECTION_MS = 400.0

        /** Smaller steps than this (on top of a frame's length) are jitter. */
        const val MIN_STEP_MS = 12.0

        /** Steps closer together than this belong together: two corrections, or a finger on the seek bar. */
        const val STEPS_APART_MS = 500.0

        /** From this many steps in a row on it is a finger, and the lyrics follow it at once. */
        const val STEPS_OF_A_FINGER = 4

        /** How long after a tap on a line the player's step to it may come. */
        const val JUMP_WITHIN_MS = 500.0

        /** The most that the screen hears too late that the music plays again. */
        const val LATE_NOTICE_MS = 100.0
    }
}

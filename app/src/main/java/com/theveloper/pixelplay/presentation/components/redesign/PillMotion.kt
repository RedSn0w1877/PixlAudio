package com.theveloper.pixelplay.presentation.components.redesign

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * The springy selection pill of the Library tabs and the Search filters (owner item 2), as pure
 * math with no Android in it, so every number is unit tested and the iOS port can copy them.
 *
 * Units: positions are fractional tab indexes (2.5 = halfway between the third and fourth tab),
 * velocities are tabs per second unless the name says dp, sizes are px or dp as named.
 *
 *  - The pill never moves by itself: it chases a target (the pager's position, the finger while
 *    dragging, or the selected tab) through [SpringFollower] with the FOLLOW spring, so it trails
 *    the finger a touch and overshoots a touch when it lands.
 *  - Speed stretches it along the row ([stretchFraction]): wider by up to 32 %, a little shorter,
 *    corners always fully round. Landing on a tab adds a short squash ([SpringFollower] with the
 *    SQUASH spring, kicked by [arrivalSquashKick]).
 *  - Letting go picks a tab with [snapTarget]: a fling goes one tab in its direction, a slow
 *    release goes to the nearest.
 */
object PillMotion {
    /** The pill chasing its target. ~0.17 s to settle from a tab away, ~3 % overshoot. */
    const val FOLLOW_STIFFNESS = 900f
    const val FOLLOW_DAMPING = 0.72f

    /** The pager travelling to a tapped tab or to the tab a drag was released on (page content). */
    const val TRAVEL_STIFFNESS = 420f
    const val TRAVEL_DAMPING = 0.78f

    /** The landing squash: soft and wobbly, settles in ~0.35 s. */
    const val SQUASH_STIFFNESS = 700f
    const val SQUASH_DAMPING = 0.42f

    /** Speed at which the stretch is full, and the full stretch (fraction of the pill's width). */
    const val STRETCH_FULL_SPEED_DP_PER_S = 2400f
    const val STRETCH_MAX = 0.32f

    /** How much of the stretch the height gives back (a 32 % stretch makes it 7 % shorter). */
    const val HEIGHT_PER_STRETCH = 0.22f

    /** Landing squash: kick velocity per dp/s of arrival speed, and its cap (fraction). */
    const val SQUASH_KICK_PER_DP_PER_S = 0.0028f
    const val SQUASH_KICK_MAX = 4.2f
    const val SQUASH_MAX = 0.12f

    /** A release faster than this (tabs per second) is a fling: one tab in its direction. */
    const val FLING_MIN_TABS_PER_S = 2.5f

    /** Below these the follower counts as settled. */
    const val SETTLE_POSITION = 0.0015f
    const val SETTLE_VELOCITY = 0.02f

    /** Press: the pill and a pressed tab label shrink to this. */
    const val PRESS_SCALE = 0.94f

    /** Pill inset inside the track, track height, side padding of a tab label (dp). */
    const val TRACK_HEIGHT_DP = 48f
    const val PILL_INSET_DP = 4f
    const val SLOT_PADDING_DP = 16f

    /** Reduce motion: the pill jumps and fades in over this long. */
    const val REDUCED_FADE_SECONDS = 0.15f

    /**
     * Left edge and width of the pill at [position] between the tab slots ([lefts], [widths] in
     * px, physical, so right to left layouts just have decreasing lefts). Written into [out]
     * ([0] = left, [1] = width) so a frame allocates nothing.
     */
    fun interpolateSlot(position: Float, lefts: FloatArray, widths: FloatArray, count: Int, out: FloatArray) {
        if (count <= 0) {
            out[0] = 0f; out[1] = 0f
            return
        }
        val p = position.coerceIn(0f, (count - 1).toFloat())
        val i = floor(p).toInt().coerceIn(0, count - 1)
        val j = (i + 1).coerceAtMost(count - 1)
        val f = p - i
        out[0] = lefts[i] + (lefts[j] - lefts[i]) * f
        out[1] = widths[i] + (widths[j] - widths[i]) * f
    }

    /** Extra width from speed (0..[STRETCH_MAX]); eased out so slow drags barely stretch. */
    fun stretchFraction(speedDpPerS: Float): Float {
        val x = (abs(speedDpPerS) / STRETCH_FULL_SPEED_DP_PER_S).coerceIn(0f, 1f)
        val eased = 1f - (1f - x) * (1f - x)
        return eased * STRETCH_MAX
    }

    /** Width multiplier for a stretch and a landing squash (squash > 0 = wider and shorter). */
    fun widthScale(stretch: Float, squash: Float): Float = 1f + stretch + squash * 0.6f

    /** Height multiplier for a stretch and a landing squash. */
    fun heightScale(stretch: Float, squash: Float): Float =
        (1f - stretch * HEIGHT_PER_STRETCH - squash).coerceIn(0.75f, 1.1f)

    /** Kick (squash velocity, per second) for landing at [speedDpPerS]. */
    fun arrivalSquashKick(speedDpPerS: Float): Float =
        (abs(speedDpPerS) * SQUASH_KICK_PER_DP_PER_S).coerceAtMost(SQUASH_KICK_MAX)

    /**
     * The tab a release at [position] picks: past [minFlingTabsPerSecond] the next tab in the
     * fling's direction (counted from where the pill is, so a fling from 2.0 forward is 3 and
     * from 2.9 forward is also 3), otherwise the nearest tab.
     */
    fun snapTarget(
        position: Float,
        velocityTabsPerSecond: Float,
        count: Int,
        minFlingTabsPerSecond: Float = FLING_MIN_TABS_PER_S,
    ): Int {
        if (count <= 1) return 0
        val last = count - 1
        val target = when {
            velocityTabsPerSecond > minFlingTabsPerSecond -> floor(position + 1e-3f).toInt() + 1
            velocityTabsPerSecond < -minFlingTabsPerSecond -> ceil(position - 1e-3f).toInt() - 1
            else -> position.roundToInt()
        }
        return target.coerceIn(0, last)
    }

    /**
     * Fractional tab index under [x] (physical px), piecewise linear between the slot [centers];
     * works for increasing (left to right) and decreasing (right to left) centers. Clamped to
     * the first and last tab.
     */
    fun indexAtX(x: Float, centers: FloatArray, count: Int): Float {
        if (count <= 1) return 0f
        val increasing = centers[count - 1] >= centers[0]
        for (i in 0 until count - 1) {
            val a = centers[i]
            val b = centers[i + 1]
            val inside = if (increasing) x <= b else x >= b
            if (inside) {
                val span = b - a
                if (span == 0f) return i.toFloat()
                return (i + (x - a) / span).coerceIn(0f, (count - 1).toFloat())
            }
        }
        return (count - 1).toFloat()
    }

    /** How much of the pill sits on tab [index] (1 = centred on it, 0 = a tab or more away). */
    fun coverage(position: Float, index: Int): Float = (1f - abs(position - index)).coerceIn(0f, 1f)

    /** The tab the pill is over, for the crossing haptic. */
    fun nearestTab(position: Float, count: Int): Int =
        if (count <= 0) 0 else position.roundToInt().coerceIn(0, count - 1)

    /**
     * True when the pill passed or reached [landing] between [previous] and [current] (sign change
     * or arrival within [SETTLE_POSITION]): the moment of the landing squash and confirm haptic.
     */
    fun arrived(previous: Float, current: Float, landing: Int): Boolean {
        val a = previous - landing
        val b = current - landing
        if (abs(b) <= SETTLE_POSITION * 4f) return true
        return (a < 0f && b >= 0f) || (a > 0f && b <= 0f)
    }
}

/**
 * A damped spring chasing a moving target, stepped by the frame time (semi-implicit Euler in
 * 4 ms sub-steps, stable for any stiffness used here). Plain fields, no allocation per step.
 */
class SpringFollower(
    var stiffness: Float = PillMotion.FOLLOW_STIFFNESS,
    var dampingRatio: Float = PillMotion.FOLLOW_DAMPING,
) {
    var position = 0f
    var velocity = 0f

    fun snapTo(value: Float) {
        position = value
        velocity = 0f
    }

    /** Advances [dtSeconds] (capped at 64 ms so a dropped frame doesn't fling it) toward [target]. */
    fun step(target: Float, dtSeconds: Float) {
        var remaining = dtSeconds.coerceIn(0f, MAX_STEP)
        val damping = 2f * dampingRatio * sqrt(stiffness)
        while (remaining > 0f) {
            val h = if (remaining < SUB_STEP) remaining else SUB_STEP
            val accel = -stiffness * (position - target) - damping * velocity
            velocity += accel * h
            position += velocity * h
            remaining -= h
        }
    }

    fun isSettled(
        target: Float,
        positionEpsilon: Float = PillMotion.SETTLE_POSITION,
        velocityEpsilon: Float = PillMotion.SETTLE_VELOCITY,
    ): Boolean = abs(position - target) < positionEpsilon && abs(velocity) < velocityEpsilon

    private companion object {
        const val SUB_STEP = 0.004f
        const val MAX_STEP = 0.064f
    }
}

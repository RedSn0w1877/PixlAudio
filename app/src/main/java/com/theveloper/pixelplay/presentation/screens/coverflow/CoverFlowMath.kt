package com.theveloper.pixelplay.presentation.screens.coverflow

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

/*
 * Cover Flow (owner item 5, "iPod style carousel / shuffling screen"), the pure part.
 *
 * Positions are fractional cover indexes: 0 = the first cover centred, 2.5 = halfway between the third and
 * the fourth. Every cover is drawn from d = index - position alone, so the carousel needs one float of state
 * and no recomposition per frame (the layers read it). Sizes are fractions of the cover size S, so the same
 * numbers serve portrait, landscape and the iOS port. No Android here; tested by CoverFlowMathTest.
 *
 * Sign convention: d > 0 is right of centre. Compose's rotationY > 0 brings a layer's right edge towards the
 * viewer, so a right-hand cover turned by +angle faces the centre (its inner edge recedes), as on the iPod.
 */
object CoverFlowMath {

    // ── Geometry (fractions of the cover size S) ──

    /** Side covers turn this far about Y (degrees). */
    const val SIDE_ANGLE = 65f

    /** The first neighbour's centre sits this far from the middle (x S). */
    const val FIRST_OFFSET = 0.70f

    /** Every further cover in a stack sits this much further out (x S). */
    const val STACK_STEP = 0.24f

    /** Neighbours recede to this scale ... */
    const val SIDE_SCALE = 0.84f

    /** ... and each further one a little more. */
    const val STACK_SCALE_STEP = 0.015f

    /** Covers fade out between these distances from the centre. */
    const val FADE_START = 3.5f
    const val FADE_END = 4.5f

    /** Covers composed each side of the centre (2 x 4 + 1 = 9 at once). */
    const val WINDOW = 4

    /** Reflection under a cover: its height (x S), its gap (x S) and its top alpha. */
    const val REFLECTION_HEIGHT = 0.30f
    const val REFLECTION_GAP = 0.02f
    const val REFLECTION_ALPHA = 0.32f

    /** Cover corner radius (x S). */
    const val CORNER = 0.07f

    /** Camera distance of the 3D layers, in dp-scaled units (x density). */
    const val CAMERA_DISTANCE = 14f

    /** Reduce motion: flat covers side by side, one every [FLAT_STEP] x S, neighbours at [FLAT_SIDE_SCALE]. */
    const val FLAT_STEP = 0.92f
    const val FLAT_SIDE_SCALE = 0.80f

    // ── Feel ──

    /** A finger travelling this far (x S) moves the carousel one cover. */
    const val DRAG_STEP = 0.50f

    /** Past either end the carousel follows the finger at this rate, up to [EDGE_LIMIT] covers. */
    const val EDGE_RESISTANCE = 0.35f
    const val EDGE_LIMIT = 0.45f

    /** Decay time constant of a fling (s): an undisturbed fling travels velocity x [FLING_TAU] covers. */
    const val FLING_TAU = 0.32f

    /** Below this (covers/s) a release just settles on the nearest cover. */
    const val FLING_MIN_VELOCITY = 1.2f

    /** A decay hands over to the settle spring this close (covers) to its target. */
    const val FLING_HANDOFF = 0.30f

    /** The settle spring after a fling or a tap: a little bounce, quick. */
    const val SNAP_DAMPING = 0.62f
    const val SNAP_STIFFNESS = 420f

    /** Scrubbing chases the scrubbed cover with a stiff, non-bouncy spring. */
    const val SCRUB_DAMPING = 1f
    const val SCRUB_STIFFNESS = 1400f

    /** The shuffle spin: at least this many covers of travel (a wind-up first when the target is closer). */
    const val SPIN_MIN_TRAVEL = 14f

    /** The wind-up before a short spin: an ease-in-out of this length (ms), plus [WINDUP_MS_PER_COVER] per cover, capped. */
    const val WINDUP_BASE_MS = 240
    const val WINDUP_MS_PER_COVER = 8
    const val WINDUP_MAX_MS = 420

    /** The spin's length (s): BASE + PER_LN x ln(1 + covers), clamped to MIN..MAX. Quartic ease-out. */
    const val SPIN_BASE_S = 0.70f
    const val SPIN_PER_LN_S = 0.12f
    const val SPIN_MIN_S = 0.80f
    const val SPIN_MAX_S = 1.60f

    /** The spin hands over to the landing spring this close (covers) to its target; that spring bounces. */
    const val SPIN_HANDOFF = 0.50f
    const val LAND_DAMPING = 0.38f
    const val LAND_STIFFNESS = 260f

    /** The flip (tap the centre cover): 180 degrees on a spring; the card grows to the back's size. */
    const val FLIP_DAMPING = 0.78f
    const val FLIP_STIFFNESS = 260f
    const val FLIP_MAX_SCALE = 1.22f

    /** Neighbours and the title fade to this while the centre cover shows its back. */
    const val FLIPPED_DIM_ALPHA = 0.18f

    /** At most one per-cover haptic tick per this many ms (a spin passes several covers a frame). */
    const val TICK_MIN_INTERVAL_MS = 28L

    /** Motion blur on the whole carousel: none below MIN, the top bucket from FULL (dp/s at the first-neighbour step). */
    const val BLUR_MIN_SPEED_DP_PER_S = 2600f
    const val BLUR_FULL_SPEED_DP_PER_S = 8000f
    const val BLUR_MAX_BUCKET = 3

    // ── The cover transform ──

    private fun clamp01(x: Float) = x.coerceIn(0f, 1f)

    /** Ease-out on the first step, so a cover turns quickly as it leaves the centre. */
    private fun turn(t: Float): Float {
        val c = clamp01(t)
        return c * (2f - c)
    }

    /** Rotation about Y (degrees) of a cover [d] covers from the centre. */
    fun rotationY(d: Float, flat: Boolean = false): Float {
        if (flat) return 0f
        return SIDE_ANGLE * turn(abs(d)) * sign(d)
    }

    /** Horizontal offset of a cover's centre from the middle, in units of S. */
    fun offsetX(d: Float, flat: Boolean = false): Float {
        if (flat) return d * FLAT_STEP
        val a = abs(d)
        val out = if (a <= 1f) FIRST_OFFSET * turn(a) else FIRST_OFFSET + STACK_STEP * (a - 1f)
        return out * sign(d)
    }

    /** Scale of a cover [d] covers from the centre. */
    fun scale(d: Float, flat: Boolean = false): Float {
        val a = abs(d)
        if (flat) return 1f - (1f - FLAT_SIDE_SCALE) * clamp01(a)
        return (1f - (1f - SIDE_SCALE) * turn(a) - STACK_SCALE_STEP * max(a - 1f, 0f)).coerceAtLeast(0.6f)
    }

    /** Opacity: 1 inside the window, fading to 0 at its edge. */
    fun alpha(d: Float): Float = clamp01(1f - (abs(d) - FADE_START) / (FADE_END - FADE_START))

    /** Draw order: the centre on top, then outwards. */
    fun zIndex(index: Int, centre: Int): Float = -abs(index - centre).toFloat()

    /** The cover nearest the centre at [position]. */
    fun centreIndex(position: Float, count: Int): Int =
        if (count <= 0) 0 else (floor(position + 0.5f).toInt()).coerceIn(0, count - 1)

    /** First and last index composed around [centre] (inclusive). */
    fun windowStart(centre: Int): Int = max(0, centre - WINDOW)
    fun windowEnd(centre: Int, count: Int): Int = min(count - 1, centre + WINDOW)

    /**
     * Which cover a tap [dxOverS] (tap x minus the carousel's middle, over S) lands on, at [position]. The centre
     * cover wins inside its own width; otherwise the nearest cover on the tapped side (the inner ones are on top).
     */
    fun hitIndex(dxOverS: Float, position: Float, count: Int, flat: Boolean = false): Int {
        if (count <= 0) return -1
        val centre = centreIndex(position, count)
        val dCentre = centre - position
        val half = 0.5f * scale(dCentre, flat)
        if (abs(dxOverS - offsetX(dCentre, flat)) <= half) return centre
        var best = centre
        var bestDistance = Float.MAX_VALUE
        val from = windowStart(centre)
        val to = windowEnd(centre, count)
        for (i in from..to) {
            if (i == centre) continue
            val x = offsetX(i - position, flat)
            if (sign(x) != sign(dxOverS)) continue
            val distance = abs(x - dxOverS)
            if (distance < bestDistance) {
                bestDistance = distance
                best = i
            }
        }
        return best
    }

    // ── Dragging ──

    /** The position after moving by [deltaCovers] from [position], with resistance past the ends. */
    fun dragTo(position: Float, deltaCovers: Float, count: Int): Float {
        if (count <= 0) return 0f
        val last = (count - 1).toFloat()
        val outside = position < 0f || position > last
        val next = position + if (outside) deltaCovers * EDGE_RESISTANCE else deltaCovers
        return next.coerceIn(-EDGE_LIMIT, last + EDGE_LIMIT)
    }

    // ── Fling: exponential decay that lands exactly on a cover, then a spring ──

    /** Where a release at [position] moving [velocity] covers/s settles. */
    fun snapTarget(position: Float, velocity: Float, count: Int): Int {
        if (count <= 0) return 0
        val last = count - 1
        val here = position.roundToInt().coerceIn(0, last)
        if (abs(velocity) < FLING_MIN_VELOCITY) return here
        var target = (position + velocity * FLING_TAU).roundToInt()
        // A flick always moves at least one cover the way it was thrown (counted from where it is).
        val ahead = if (velocity > 0f) floor(position).toInt() + 1 else kotlin.math.ceil(position).toInt() - 1
        if (velocity > 0f && target < ahead) target = ahead
        if (velocity < 0f && target > ahead) target = ahead
        return target.coerceIn(0, last)
    }

    /**
     * The decay's time constant so a release at [position] with [velocity] glides exactly onto [target]; NaN when
     * it cannot (target behind the motion, too close, or too slow): then the spring alone settles it.
     */
    fun decayTau(position: Float, velocity: Float, target: Float): Float {
        val distance = target - position
        if (abs(distance) <= FLING_HANDOFF || abs(velocity) < FLING_MIN_VELOCITY) return Float.NaN
        if (sign(distance) != sign(velocity)) return Float.NaN
        return (distance / velocity).coerceAtMost(1.2f)
    }

    /** Position on the decay [t] seconds after the release. */
    fun decayPosition(start: Float, velocity: Float, tau: Float, t: Float): Float =
        start + velocity * tau * (1f - exp(-t / tau))

    /** Velocity on the decay [t] seconds after the release. */
    fun decayVelocity(velocity: Float, tau: Float, t: Float): Float = velocity * exp(-t / tau)

    /** Time (s) the decay reaches [FLING_HANDOFF] covers from its target (0 when it already is). */
    fun decayHandoffTime(start: Float, velocity: Float, tau: Float): Float {
        val reach = abs(velocity * tau)
        if (reach <= FLING_HANDOFF) return 0f
        return tau * ln(reach / FLING_HANDOFF)
    }

    // ── Shuffle spin ──

    /**
     * Where a spin from [start] to [target] begins its final run: [start] itself when the target is at least
     * [SPIN_MIN_TRAVEL] covers away, otherwise a wind-up point that far on the far side of the target (the side
     * the carousel is already on when it has room, else the other). Never outside 0..count-1.
     */
    fun spinVia(start: Float, target: Int, count: Int): Float {
        if (count <= 1) return start
        val last = (count - 1).toFloat()
        val t = target.toFloat()
        if (abs(t - start) >= SPIN_MIN_TRAVEL) return start
        val fromLeft = t - SPIN_MIN_TRAVEL
        val fromRight = t + SPIN_MIN_TRAVEL
        val preferLeft = start <= t
        val first = if (preferLeft) fromLeft else fromRight
        val second = if (preferLeft) fromRight else fromLeft
        if (first in 0f..last) return first
        if (second in 0f..last) return second
        // A short library: the far end with the most room.
        return if (t - 0f >= last - t) 0f else last
    }

    /** Wind-up duration (ms) for a move of [covers]. */
    fun windupMs(covers: Float): Int = (WINDUP_BASE_MS + WINDUP_MS_PER_COVER * abs(covers)).toInt().coerceAtMost(WINDUP_MAX_MS)

    /** The final run's length (s) over [covers]. */
    fun spinDuration(covers: Float): Float =
        (SPIN_BASE_S + SPIN_PER_LN_S * ln(1f + abs(covers))).coerceIn(SPIN_MIN_S, SPIN_MAX_S)

    /** Quartic ease-out position of the final run at time [t] of [duration]. */
    fun spinPosition(from: Float, to: Float, duration: Float, t: Float): Float {
        val u = clamp01(t / duration)
        return from + (to - from) * (1f - (1f - u).pow(4))
    }

    /** Its velocity (covers/s). */
    fun spinVelocity(from: Float, to: Float, duration: Float, t: Float): Float {
        val u = clamp01(t / duration)
        return (to - from) * 4f * (1f - u).pow(3) / duration
    }

    /** Time (s) the run reaches [SPIN_HANDOFF] covers from its end (0 when the run is shorter than that). */
    fun spinHandoffTime(from: Float, to: Float, duration: Float): Float {
        val distance = abs(to - from)
        if (distance <= SPIN_HANDOFF) return 0f
        return duration * (1f - (SPIN_HANDOFF / distance).pow(0.25f))
    }

    // ── Scrubber ──

    /** The cover a scrubber touch at [x] on a track [width] wide points at. */
    fun scrubberIndex(x: Float, width: Float, count: Int): Int {
        if (count <= 1 || width <= 0f) return 0
        val f = clamp01(x / width)
        return (f * (count - 1)).roundToInt().coerceIn(0, count - 1)
    }

    /** The scrubber thumb's fraction along the track at [position]. */
    fun scrubberFraction(position: Float, count: Int): Float =
        if (count <= 1) 0f else clamp01(position / (count - 1))

    // ── Sorting and the scrub letter ──

    private val articles = arrayOf("the ", "a ", "an ")

    /** Sort key: case-folded, trimmed, a leading "The", "A" or "An" dropped. */
    fun sortKey(title: String): String {
        var s = title.trim().lowercase()
        for (a in articles) {
            if (s.length > a.length && s.startsWith(a)) {
                s = s.substring(a.length).trimStart()
                break
            }
        }
        return s
    }

    /** The letter shown while scrubbing: the sort key's first letter, upper case; "#" for digits and symbols. */
    fun indexLetter(title: String): String {
        val key = sortKey(title)
        val c = key.firstOrNull() ?: return "#"
        return if (c.isLetter()) c.uppercaseChar().toString() else "#"
    }
}

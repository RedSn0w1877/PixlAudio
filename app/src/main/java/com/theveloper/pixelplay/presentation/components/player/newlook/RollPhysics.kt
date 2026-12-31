package com.theveloper.pixelplay.presentation.components.player.newlook

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The motion of a song change, exactly the approved model (`mockups/stage5.py`): a rope of [BEADS]
 * beads hangs across the title. A bead is pulled to the next song when the wave reaches it, and
 * neighbours drag each other along.
 *
 * Positions count songs, not a fraction: each [turn] adds one, so quick taps add up and the drum
 * keeps spinning. They have nothing to do with the queue index, which moves without a song change.
 *
 * Pure and free of allocations per frame. The rope runs in fixed steps, so it moves the same on 60
 * and 120 Hz and after a slow frame.
 */
internal class RollPhysics {
    private val x = DoubleArray(BEADS)
    private val v = DoubleArray(BEADS)
    private val goal = DoubleArray(BEADS)

    /** The last [LATE_STEPS] steps: the upper line of a two-line title moves that much later. */
    private val pastX = Array(LATE_STEPS) { DoubleArray(BEADS) }
    private val pastV = Array(LATE_STEPS) { DoubleArray(BEADS) }
    private var oldest = 0

    private class Wave(val direction: Int) {
        var age = 0
        var reached = 0
    }

    private val waves = ArrayList<Wave>(4)

    /** Time not yet used up by whole steps, in seconds. */
    private var rest = 0.0

    /** Where the drum is heading. */
    var target = 0
        private set

    /** Only the positions [first]..[last] may be drawn: never a song beyond the target. */
    var first = 0
        private set
    var last = 0
        private set

    var moving = false
        private set

    /** One song on ([direction] > 0, rolls up) or back (rolls down). */
    fun turn(direction: Int) {
        if (direction == 0) return
        // A turn back on the way must not bring up a song that was not on the drum yet.
        first = maxOf(first, floor(lowest()).toInt())
        last = minOf(last, ceil(highest()).toInt())
        target += direction.sign
        first = minOf(first, target)
        last = maxOf(last, target)
        waves += Wave(direction.sign)
        moving = true
    }

    /** Runs the rope for [seconds]. After a long pause it simply arrives. */
    fun advance(seconds: Float) {
        if (!moving) return
        rest += seconds.coerceIn(0f, MAX_CATCH_UP_S)
        val steps = floor(rest * HZ).toInt()
        rest -= steps / HZ
        repeat(steps) { step() }
        // Songs that have turned out of sight stay away, also when the rope swings back.
        while (first < target && lowest() - first > EDGE) first++
        while (last > target && last - highest() > EDGE) last--
        if (settled()) stop()
    }

    /** Ends the motion at the target at once. */
    fun stop() {
        x.fill(target.toDouble())
        v.fill(0.0)
        goal.fill(target.toDouble())
        for (i in 0 until LATE_STEPS) {
            x.copyInto(pastX[i])
            v.copyInto(pastV[i])
        }
        waves.clear()
        rest = 0.0
        first = target
        last = target
        moving = false
    }

    /**
     * How far the drum has turned past the song at [position], in songs, at the place [at] (0 = left
     * end of the title, 1 = right end). [late] is the upper line of a two-line title.
     */
    fun offset(position: Int, at: Float, late: Boolean = false): Float =
        (along(if (late) pastX[oldest] else x, at) - position + along(if (late) pastV[oldest] else v, at) * rest).toFloat()

    /** Songs per second at the place [at]. */
    fun speed(at: Float, late: Boolean = false): Float = along(if (late) pastV[oldest] else v, at).toFloat()

    private fun along(beads: DoubleArray, at: Float): Double {
        val u = at.coerceIn(0f, 1f) * (BEADS - 1)
        val i = u.toInt().coerceAtMost(BEADS - 2)
        return beads[i] + (beads[i + 1] - beads[i]) * (u - i)
    }

    private fun step() {
        x.copyInto(pastX[oldest])
        v.copyInto(pastV[oldest])
        oldest = (oldest + 1) % LATE_STEPS

        for (w in waves.indices) {
            val wave = waves[w]
            while (wave.reached < BEADS && wave.age >= WaveSteps[wave.reached]) {
                // Next runs from the right edge to the left, previous from the left to the right.
                val bead = if (wave.direction > 0) BEADS - 1 - wave.reached else wave.reached
                goal[bead] += wave.direction.toDouble()
                wave.reached++
            }
            wave.age++
        }
        while (waves.isNotEmpty() && waves[0].reached == BEADS) waves.removeAt(0)

        for (i in 0 until BEADS) {
            val left = x[if (i > 0) i - 1 else i]
            val right = x[if (i < BEADS - 1) i + 1 else i]
            v[i] += (STIFFNESS * (goal[i] - x[i]) - DAMPING * v[i] + COUPLING * (left + right - 2 * x[i])) / HZ
        }
        for (i in 0 until BEADS) x[i] += v[i] / HZ
    }

    private fun lowest(): Double {
        var low = Double.MAX_VALUE
        for (i in 0 until BEADS) low = minOf(low, x[i], pastX[oldest][i])
        return low
    }

    private fun highest(): Double {
        var high = -Double.MAX_VALUE
        for (i in 0 until BEADS) high = maxOf(high, x[i], pastX[oldest][i])
        return high
    }

    private fun settled(): Boolean {
        if (waves.isNotEmpty()) return false
        for (i in 0 until BEADS) {
            if (abs(x[i] - target) > STILL || abs(v[i]) > STILL_SPEED) return false
            if (abs(pastX[oldest][i] - target) > STILL || abs(pastV[oldest][i]) > STILL_SPEED) return false
        }
        return true
    }

    companion object {
        const val BEADS = 13
        const val HZ = 480.0
        private const val STIFFNESS = 230.0
        private val DAMPING = 2 * 0.61 * sqrt(STIFFNESS)
        private const val COUPLING = 190.0

        /** The wave needs .021 s from bead to bead. */
        private val WaveSteps = IntArray(BEADS) { ceil(it * 0.021 * HZ - 1e-6).toInt() }

        /** .04 s. */
        private const val LATE_STEPS = 19

        /** A step off by this much moves a title letter by less than a third of a pixel. */
        private const val STILL = 0.0015
        private const val STILL_SPEED = 0.015

        private const val MAX_CATCH_UP_S = 1f

        /** Beyond this many songs of offset a letter is behind the drum (see [RollDrum]). */
        private const val EDGE = RollDrum.EDGE_ANGLE / (PI / 2)
    }
}

/** How one letter sits on the drum. Reused for all letters, so a frame allocates nothing. */
internal class DrumPose {
    /** Down from its place in the line, in the unit of the radius. */
    var y = 0f
    var scaleY = 1f

    /** Radians, around the middle of the letter. */
    var tilt = 0f
    var alpha = 1f

    /** Vertical blur, sigma in dp. The sideways blur is [RollDrum.BLUR_SIDEWAYS] of it. */
    var blur = 0f
}

/** The drum the letters sit on: a quarter turn per song. */
internal object RollDrum {
    const val EDGE_ANGLE = 1.5
    const val MAX_TILT = 0.2f
    const val MAX_BLUR = 12f
    const val BLUR_SIDEWAYS = 0.15f

    /** Radius as a share of the letter size: one line, two lines. */
    const val RADIUS = 0.8f
    const val RADIUS_TWO_LINES = 0.62f

    /** Sigma in dp per song per second: title letters, small texts. */
    const val TITLE_BLUR = 0.62f
    const val SMALL_BLUR = 0.26f

    /** The slope of the rope is taken this far (dp) to both sides of a letter. */
    const val SLOPE_REACH = 14f

    /**
     * Blur steps, sigma in dp. Letters side by side with the same step share one layer, so few and
     * wide steps keep a title of 16 letters at eight layers at most. A letter is in one step for a
     * few frames only: nobody can tell them apart.
     */
    private val BlurSteps = floatArrayOf(0f, 1f, 2.4f, 5f, 9f)
    val blurStepCount: Int get() = BlurSteps.size

    fun blurOfStep(step: Int): Float = BlurSteps[step]

    fun blurStep(sigma: Float): Int {
        var step = 0
        while (step < BlurSteps.lastIndex && sigma > (BlurSteps[step] + BlurSteps[step + 1]) / 2) step++
        return step
    }

    /** Android 11 cannot blur: there a fast letter gets fainter instead. */
    fun fadeInsteadOfBlur(sigma: Float): Float = 1f - min(0.6f, sigma * 0.1f)

    /**
     * Places a letter. [offset] and [speed] come from the rope at the middle of the letter, [slope]
     * is the change of the rope from [SLOPE_REACH] left of it to [SLOPE_REACH] right of it, [radius]
     * is in dp. False when the letter is behind the drum.
     */
    fun place(offset: Float, speed: Float, slope: Float, radius: Float, blurPerSpeed: Float, out: DrumPose): Boolean {
        val angle = offset * (PI / 2).toFloat()
        if (abs(angle) > EDGE_ANGLE) return false
        val facing = cos(angle)
        val seenSpeed = abs(speed) * facing
        out.y = -radius * sin(angle)
        out.scaleY = facing * (1f + min(0.22f, seenSpeed * 0.016f))
        out.tilt = (atan2(-radius * (PI / 2).toFloat() * facing * slope, 2 * SLOPE_REACH) * 0.45f).coerceIn(-MAX_TILT, MAX_TILT)
        out.alpha = facing.pow(1.3f)
        out.blur = min(MAX_BLUR, seenSpeed * blurPerSpeed)
        return true
    }
}

/** With "remove animations" nothing rolls: the old song fades into the new one in 200 ms. */
internal class RollFade {
    var from = 0
        private set
    var to = 0
        private set

    /** 0 = only [from], 1 = only [to]. */
    var progress = 1f
        private set
    val moving: Boolean get() = progress < 1f

    fun start(position: Int) {
        // A tap during a fade goes on from the song that is easier to see.
        if (progress >= 0.5f) {
            from = to
            progress = 1f - progress
        }
        to = position
        if (from == to) progress = 1f
    }

    fun advance(seconds: Float) {
        progress = (progress + seconds.coerceAtLeast(0f) / DURATION_S).coerceAtMost(1f)
    }

    fun stop(position: Int) {
        from = position
        to = position
        progress = 1f
    }

    /** How visible the song at [position] is. */
    fun alpha(position: Int): Float = when (position) {
        to -> progress
        from -> 1f - progress
        else -> 0f
    }

    private companion object {
        const val DURATION_S = 0.2f
    }
}

/**
 * Which way a change of the queue index rolls: 1 = next, -1 = previous, 0 = no roll. From the last
 * song to the first (repeat all) is one step on, not all the way back.
 */
internal fun rollDirection(fromIndex: Int, toIndex: Int, count: Int): Int = when {
    fromIndex == toIndex -> 0
    count > 2 && fromIndex == count - 1 && toIndex == 0 -> 1
    count > 2 && fromIndex == 0 && toIndex == count - 1 -> -1
    else -> (toIndex - fromIndex).sign
}

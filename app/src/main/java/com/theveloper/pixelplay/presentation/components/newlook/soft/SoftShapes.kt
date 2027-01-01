package com.theveloper.pixelplay.presentation.components.newlook.soft

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The shapes that stand for "working": star, clover, oval, flower, pentagon, triangle, cookie, round and
 * round. Each is a radius that goes up and down around a circle, kept as a few cosines: that is smooth by
 * itself, two of them blend into one another by plain mixing, and a shader can draw it without a table.
 */
internal object SoftShapes {

    /** One shape: its radius at angle a is the sum of c(k) * cos(k * [fold] * a). On average 1. */
    class Wave(val fold: Int, val parts: FloatArray) {
        fun radius(angle: Float): Float {
            var sum = 0f
            for (k in parts.indices) sum += parts[k] * cos(k * fold * angle)
            return sum
        }
    }

    /** Between two shapes: [share] of the way from [from] to [to], turned by [turn]. */
    class Moment(val from: Wave, val to: Wave, val share: Float, val turn: Float) {
        fun radius(angle: Float): Float {
            val a = angle - turn
            return from.radius(a) + (to.radius(a) - from.radius(a)) * share
        }
    }

    const val PARTS = 8

    /** A new shape comes this often, in seconds, and takes this long to become. */
    const val EVERY = 1.6f
    const val BECOMING = 0.55f

    val all: List<Wave> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        listOf(
            wave(4, 7f) { (abs(cos(it)).pow(0.66) + abs(sin(it)).pow(0.66)).pow(-1 / 0.66) },
            wave(4, 4f) { around(it, 4) { u -> 0.56 * cos(u) + sqrt((0.3 - 0.3136 * sin(u) * sin(u)).coerceAtLeast(0.0)) } },
            wave(2, 0f) { 1 / hypot(cos(it) / 1.24, sin(it) / 0.82) },
            wave(8, 5f) { 0.72 + 0.3 * abs(cos(4 * it)).pow(0.8) },
            wave(5, 19f) { around(it, 5) { u -> 1 / cos(u) } },
            wave(3, 30f) { around(it, 3) { u -> 1 / cos(u) } },
            wave(9, 0f) { 1 + 0.062 * cos(9 * it) },
        )
    }

    /**
     * What it is [seconds] after it began. It always turns the same way, a little quicker while it becomes
     * another shape.
     */
    fun at(seconds: Float): Moment {
        val time = seconds.coerceAtLeast(0f)
        val round = (time / EVERY).toInt()
        val share = swing(((time - round * EVERY - (EVERY - BECOMING)) / BECOMING).coerceIn(0f, 1f))
        return Moment(all[round % all.size], all[(round + 1) % all.size], share, time * 1.35f + (round + share) * 0.7f)
    }

    /** From 0 to 1, a little past it on the way. */
    private fun swing(t: Float): Float = when {
        t <= 0f -> 0f
        t >= 1f -> 1f
        else -> 1f - (1f - t).pow(3) * (1f - 1.1f * t) * cos(t * 2.2f)
    }

    /** The same side [fold] times around the circle; [side] gets the angle from its middle. */
    private inline fun around(angle: Double, fold: Int, side: (Double) -> Double): Double {
        val one = 2 * PI / fold
        return side(((angle % one) + one) % one - one / 2)
    }

    /** [round]: how far its corners are rubbed off, in half degrees. */
    private fun wave(fold: Int, round: Float, radius: (Double) -> Double): Wave {
        val steps = 720
        val rub = round * 2 * PI / steps
        val parts = DoubleArray(PARTS) { k ->
            var sum = 0.0
            for (i in 0 until steps) {
                val a = 2 * PI * i / steps
                sum += radius(a) * cos(k * fold * a)
            }
            sum / steps * (if (k == 0) 1 else 2) * exp(-(k * fold * rub).pow(2) / 2)
        }
        // All of them equally large to the eye.
        val size = sqrt(parts[0] * parts[0] + parts.drop(1).sumOf { it * it } / 2)
        return Wave(fold, FloatArray(PARTS) { (parts[it] / size).toFloat() })
    }
}

/** Draws the shape into this path, around [middle]. */
internal fun Path.become(shape: SoftShapes.Moment, middle: Offset, radius: Float) {
    rewind()
    for (i in 0 until OUTLINE_POINTS) {
        val angle = (2 * PI * i / OUTLINE_POINTS).toFloat()
        val r = radius * shape.radius(angle)
        val x = middle.x + r * cos(angle)
        val y = middle.y + r * sin(angle)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

private const val OUTLINE_POINTS = 120

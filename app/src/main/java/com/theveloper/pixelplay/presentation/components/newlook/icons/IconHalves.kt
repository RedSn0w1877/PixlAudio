package com.theveloper.pixelplay.presentation.components.newlook.icons

import androidx.compose.ui.graphics.Path
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.mix
import kotlin.math.hypot

/**
 * "Play" cut into two halves, each of which flows into one bar of "Pause". Every point on the edge of a
 * half has its place on the edge of its bar, and in between it lies between the two.
 *
 * @param play the outline of the triangle, [left] and [right] those of the bars.
 */
internal class IconHalves(play: IconPart, left: IconPart, right: IconPart) {
    private val halves: List<FloatArray>
    private val bars: List<FloatArray>

    init {
        val triangle = edge(play)
        var from = Float.MAX_VALUE
        var to = -Float.MAX_VALUE
        for (i in triangle.indices step 2) {
            from = minOf(from, triangle[i])
            to = maxOf(to, triangle[i])
        }
        val cut = (from + to) / 2f
        // They overlap by a hair, or the cut would be seen as a line.
        halves = listOf(even(cutOff(triangle, cut + OVERLAP, keepsLeft = true)), even(cutOff(triangle, cut - OVERLAP, keepsLeft = false)))
        bars = listOf(even(edge(left)), even(edge(right)))
    }

    /** @param paused 0 = "Play", 1 = "Pause". A spring may go past both. */
    fun addTo(path: Path, paused: Float) {
        for (i in halves.indices) {
            val a = halves[i]
            val b = bars[i]
            for (at in a.indices step 2) {
                val x = mix(a[at], b[at], paused)
                val y = mix(a[at + 1], b[at + 1], paused)
                if (at == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
    }

    private companion object {
        const val OVERLAP = 4f

        /** Points on each of the four sides of a half. */
        const val SIDE = 24
        const val BEND_STEPS = 8

        /** The outline as many short lines: x, y, x, y .. */
        fun edge(part: IconPart): FloatArray {
            val out = ArrayList<Float>()
            var at = 0
            for (verb in part.verbs) {
                val p = part.points
                when (verb) {
                    IconPart.MOVE, IconPart.LINE -> {
                        out += p[at]
                        out += p[at + 1]
                    }
                    IconPart.BEND -> {
                        val x = out[out.size - 2]
                        val y = out[out.size - 1]
                        for (i in 1..BEND_STEPS) {
                            val t = i / BEND_STEPS.toFloat()
                            val rest = 1f - t
                            out += rest * rest * x + 2f * rest * t * p[at] + t * t * p[at + 2]
                            out += rest * rest * y + 2f * rest * t * p[at + 1] + t * t * p[at + 3]
                        }
                    }
                }
                at += IconPart.pointsOf(verb) * 2
            }
            return out.toFloatArray()
        }

        /** What lies on one side of the upright line at [cut]. */
        fun cutOff(edge: FloatArray, cut: Float, keepsLeft: Boolean): FloatArray {
            val out = ArrayList<Float>()
            fun kept(x: Float) = if (keepsLeft) x <= cut else x >= cut
            for (i in edge.indices step 2) {
                val x = edge[i]
                val y = edge[i + 1]
                val next = (i + 2) % edge.size
                val nextX = edge[next]
                val nextY = edge[next + 1]
                if (kept(x)) {
                    out += x
                    out += y
                }
                if (kept(x) != kept(nextX)) {
                    out += cut
                    out += mix(y, nextY, (cut - x) / (nextX - x))
                }
            }
            return out.toFloatArray()
        }

        /**
         * The same edge with [SIDE] points from each corner to the next, beginning at the upper left one: so
         * the corners of a half and of a bar belong together, however long their sides are.
         */
        fun even(edge: FloatArray): FloatArray {
            val count = edge.size / 2
            fun furthest(score: (Float, Float) -> Float) = (0 until count).maxBy { score(edge[2 * it], edge[2 * it + 1]) }
            val corners = intArrayOf(furthest { x, y -> -x - y }, furthest { x, y -> x - y }, furthest { x, y -> x + y }, furthest { x, y -> y - x })
            // The drawables run either way round. All of these run clockwise.
            val step = if ((corners[1] - corners[0]).mod(count) < (corners[3] - corners[0]).mod(count)) 1 else -1
            val out = FloatArray(4 * SIDE * 2)
            for (c in 0 until 4) {
                val steps = ((corners[(c + 1) % 4] - corners[c]) * step).mod(count)
                fun x(i: Int) = edge[2 * (corners[c] + i * step).mod(count)]
                fun y(i: Int) = edge[2 * (corners[c] + i * step).mod(count) + 1]
                var length = 0f
                for (i in 0 until steps) length += hypot(x(i + 1) - x(i), y(i + 1) - y(i))
                var i = 0
                var before = 0f
                for (k in 0 until SIDE) {
                    val goal = length * k / SIDE
                    while (i < steps - 1 && before + hypot(x(i + 1) - x(i), y(i + 1) - y(i)) < goal) {
                        before += hypot(x(i + 1) - x(i), y(i + 1) - y(i))
                        i++
                    }
                    val piece = hypot(x(i + 1) - x(i), y(i + 1) - y(i))
                    val part = if (piece > 0f) ((goal - before) / piece).coerceIn(0f, 1f) else 0f
                    out[2 * (c * SIDE + k)] = mix(x(i), x(i + 1), part)
                    out[2 * (c * SIDE + k) + 1] = mix(y(i), y(i + 1), part)
                }
            }
            return out
        }
    }
}

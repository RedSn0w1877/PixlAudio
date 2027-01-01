package com.theveloper.pixelplay.presentation.components.newlook

import com.theveloper.pixelplay.presentation.components.redesign.SpringFollower
import kotlin.math.abs
import kotlin.math.max

/**
 * Where the tabs of a [TabSlider] stand. Every tab is a narrow spot with its icon; the one under the
 * pill is wide and shows its name. Between two tabs the width moves over from one to the other, so
 * the row is always exactly as long as its track.
 *
 * All sizes in px, counted from the start of the track (its left edge, or its right one when mirrored).
 */
internal class SliderPlaces(
    private val inset: Float,
    /** The spot of a tab without its name. */
    val narrow: Float,
    /** The spot of a tab with its name, and the pill at rest. */
    val wide: Float,
    val count: Int,
) {
    /** How much of its name tab [index] shows while the row stands at [position]: 0 to 1. */
    fun openness(index: Int, position: Float): Float = max(0f, 1f - abs(position - index))

    fun width(index: Int, position: Float): Float = narrow + (wide - narrow) * openness(index, position)

    fun start(index: Int, position: Float): Float =
        // The tabs before [index] share the extra width as far as the row has come towards [index].
        inset + index * narrow + (wide - narrow) * (index - position).coerceIn(0f, 1f)

    /** The two ends of the pill. They may look out of the row by a hair when it lands. */
    fun pillStart(position: Float): Float = inset + narrow * position.coerceIn(-SWING, count - 1 + SWING)
    fun pillEnd(position: Float): Float = pillStart(position) + wide

    companion object {
        private const val SWING = 0.04f

        /**
         * @param room the track without its insets.
         * @param wish how wide the widest name wants its spot to be. It gets that much, and at least
         *   [leastWide], as long as every other tab keeps [leastNarrow].
         */
        fun fit(room: Float, inset: Float, count: Int, wish: Float, leastWide: Float, leastNarrow: Float): SliderPlaces {
            val n = count.coerceAtLeast(1)
            if (n == 1) return SliderPlaces(inset, room, room, n)
            val most = max(room - (n - 1) * leastNarrow, room / n)
            val wide = max(wish, leastWide).coerceAtMost(most)
            return SliderPlaces(inset, (room - wide) / (n - 1), wide, n)
        }
    }
}

/**
 * The pill of a [TabSlider]: the end that goes ahead is quick, the other one follows, so the pill
 * stretches while it travels and is itself again when it arrives. Under a finger both keep up with it.
 * Positions are tabs: 1.5 is half way between the second and the third.
 */
internal class SliderPill(at: Float) {
    private val startEnd = SpringFollower(AHEAD, DAMPING).apply { snapTo(at) }
    private val farEnd = SpringFollower(AHEAD, DAMPING).apply { snapTo(at) }

    val start: Float get() = startEnd.position
    val end: Float get() = farEnd.position

    /** One frame towards [goal]. False once it stands still there. */
    fun step(goal: Float, seconds: Float, held: Boolean): Boolean {
        val onwards = goal > (start + end) / 2f
        startEnd.stiffness = if (held) HELD else if (onwards) BEHIND else AHEAD
        farEnd.stiffness = if (held) HELD else if (onwards) AHEAD else BEHIND
        startEnd.step(goal, seconds)
        farEnd.step(goal, seconds)
        val rests = startEnd.isSettled(goal) && farEnd.isSettled(goal)
        if (rests) jump(goal)
        return !rests
    }

    fun jump(to: Float) {
        startEnd.snapTo(to)
        farEnd.snapTo(to)
    }

    companion object {
        const val AHEAD = 760f
        const val BEHIND = 250f
        const val HELD = 900f
        const val DAMPING = 0.8f

        /** The lists travel to a tapped tab on this spring, without any swing. */
        const val PAGES = 300f
    }
}

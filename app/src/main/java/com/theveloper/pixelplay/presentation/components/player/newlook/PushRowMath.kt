package com.theveloper.pixelplay.presentation.components.player.newlook

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The numbers of the new player's buttons, without Compose, so they can be tested.
 *
 * The push: a pressed button grows and its direct neighbours pay for it, so the row itself never
 * gets wider and its outer edges never move. All widths are in one unit (px or dp), chosen by the
 * caller. "Pressed" is 0 at rest and 1 under the finger; the spring may run a little past both.
 */
internal object PushRowMath {

    /** Width shares of the transport row: skip 80, play 166, skip 80 on a 390 wide screen. */
    const val SKIP_WEIGHT = 80f
    const val PLAY_WEIGHT = 166f

    /** How much of its own width a pressed button gains. */
    const val PLAY_PUSH = 0.15f
    const val SKIP_PUSH = 0.27f

    /** The spring of every press: width and corners. */
    const val PRESS_DAMPING = 0.6f
    const val PRESS_STIFFNESS = 800f

    /** A released button lets go only after this much of the push, so the fastest tap is seen. */
    const val SEEN = 0.75f

    /** Corners in dp. The playing one belongs to the full height of the row, 96. */
    const val PRESSED_CORNER = 16f
    const val PLAYING_CORNER = 28f
    private const val FULL_HEIGHT = 96f

    /**
     * The icon kick 9 e^(-9t) sin(27t) in dp, written as the spring it is: at rest, target 0, hit
     * with a speed. A spring can be hit again while it still moves, so quick taps add up.
     */
    private const val KICK_SIZE = 9f
    private const val KICK_DECAY = 9f
    private const val KICK_TURN = 27f
    const val KICK_STIFFNESS = KICK_DECAY * KICK_DECAY + KICK_TURN * KICK_TURN
    val KICK_DAMPING = KICK_DECAY / sqrt(KICK_STIFFNESS)
    const val KICK_VELOCITY = KICK_SIZE * KICK_TURN

    /**
     * Widths at rest of previous, play and next for [room] (the row without its gaps). A skip never
     * gets narrower than [minWidth] while there is room for it.
     */
    fun transportWidths(room: Float, minWidth: Float, out: FloatArray) {
        val skip = (room * SKIP_WEIGHT / (2 * SKIP_WEIGHT + PLAY_WEIGHT))
            .coerceAtLeast(minWidth)
            .coerceAtMost(room / 3f)
        out[0] = skip
        out[1] = room - 2 * skip
        out[2] = skip
    }

    /** What button [index] of the transport row gains when pressed. */
    fun transportPush(index: Int): Float = if (index == 1) PLAY_PUSH else SKIP_PUSH

    /**
     * The widths while some buttons are pressed: each one grows by [push] of its own rest width.
     * A button in the middle takes half from each neighbour, one at an end takes all of it from its
     * only neighbour. The sum of [out] is always the sum of [rest].
     */
    inline fun pushed(rest: FloatArray, pressed: FloatArray, out: FloatArray, push: (Int) -> Float) {
        rest.copyInto(out)
        val last = rest.lastIndex
        if (last < 1) return
        for (i in rest.indices) {
            val gain = rest[i] * push(i) * pressed[i]
            out[i] += gain
            when (i) {
                0 -> out[1] -= gain
                last -> out[last - 1] -= gain
                else -> {
                    out[i - 1] -= gain / 2f
                    out[i + 1] -= gain / 2f
                }
            }
        }
    }

    /**
     * Whole-pixel edges for [widths]: button i runs from out[i] to out[i + 1]. The edges are rounded,
     * not the widths, so the last one is always exactly [total].
     */
    fun edges(widths: FloatArray, total: Int, out: IntArray) {
        var end = 0f
        out[0] = 0
        for (i in widths.indices) {
            end += widths[i]
            out[i + 1] = end.roundToInt().coerceIn(out[i], maxOf(out[i], total))
        }
        out[widths.size] = total
    }

    /** Previous and next: a pill at rest, 16 under the finger. */
    fun skipCorner(height: Float, pressed: Float): Float = mix(height / 2f, PRESSED_CORNER, pressed)

    /**
     * Play: a pill when paused, 28 while playing, 16 under the finger from either of them. A lower
     * row makes the 28 smaller with it, or playing would look like the pill of the pause.
     */
    fun playCorner(height: Float, playing: Float, pressed: Float): Float =
        mix(mix(height / 2f, PLAYING_CORNER * height / FULL_HEIGHT, playing), PRESSED_CORNER, pressed.coerceAtLeast(0f))

    /** From [rest] to [down] with the press. */
    fun mix(rest: Float, down: Float, pressed: Float): Float = rest + (down - rest) * pressed

    /**
     * How a pill with an icon and a word fits into [max]. [icon] counts its gap to the word. A long
     * word or large text first takes the side padding, then the icon's place, and is cut last.
     */
    fun fitPill(max: Int, word: Int, icon: Int, side: Int, tightSide: Int): PillFit {
        val full = 2 * side + icon + word
        if (full <= max) return PillFit(width = full, word = word, showIcon = true)
        if (2 * tightSide + icon + word <= max) return PillFit(width = max, word = word, showIcon = true)
        return PillFit(
            width = minOf(max, 2 * side + word),
            word = minOf(word, (max - 2 * tightSide).coerceAtLeast(0)),
            showIcon = false,
        )
    }

    data class PillFit(val width: Int, val word: Int, val showIcon: Boolean)

    /**
     * Width of the group of three beside the pill: [wanted] whenever the pill's [pill] fits next to
     * it, otherwise it gives way down to [least] (its buttons stay 48 wide).
     */
    fun groupWidth(room: Int, pill: Int, gap: Int, wanted: Int, least: Int): Int =
        (room - gap - pill).coerceIn(least, wanted).coerceAtMost(maxOf(room, 0))
}

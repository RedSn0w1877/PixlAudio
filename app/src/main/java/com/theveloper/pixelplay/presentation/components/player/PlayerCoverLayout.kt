package com.theveloper.pixelplay.presentation.components.player

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where the cover card sits in the portrait full player (owner, 2026-12-03: "bring the song cover
 * down halfway"). The cover no longer bleeds to the top edge: it is a large rounded card in the
 * free space between the top bar and the title, with the title and controls below. Pure Kotlin,
 * unit-tested (PlayerCoverLayoutTest).
 *
 * To move the card up or down, change [VERTICAL_BIAS] only.
 */
internal object PlayerCoverLayout {
    /**
     * How far down the card sits in the free space between the top bar and the title:
     * 0 = right under the top bar, 0.5 = centred (the default), 1 = right above the title.
     * It only has an effect when the free space is taller than the card is wide.
     */
    const val VERTICAL_BIAS = 0.5f

    /** Space at the card's left and right (dp). The card is at most the width minus twice this. */
    const val SIDE_GUTTER_DP = 24f

    /** The least space kept above and below the card (dp). */
    const val MIN_VERTICAL_GAP_DP = 16f

    /** Card corner radius (dp): Material 3 Expressive extra-large-increased. */
    const val CORNER_DP = 32f

    /** The card's box in the player's own pixels. */
    data class Placement(val x: Int, val y: Int, val size: Int)

    /**
     * The square card for a player [width] px wide whose free space runs from [top] (under the top
     * bar) to [bottom] (the title row's top). Never negative; zero-sized when there is no room.
     */
    fun place(width: Int, top: Int, bottom: Int, gutterPx: Int, minGapPx: Int, bias: Float = VERTICAL_BIAS): Placement {
        val free = max(0, bottom - top)
        val maxByHeight = max(0, free - 2 * minGapPx)
        val maxByWidth = max(0, width - 2 * gutterPx)
        val size = min(maxByWidth, maxByHeight)
        val slack = maxByHeight - size
        val y = top + minGapPx + (slack * bias.coerceIn(0f, 1f)).roundToInt()
        val x = (width - size) / 2
        return Placement(x = x, y = if (size == 0) top else y, size = size)
    }
}

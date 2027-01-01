package com.theveloper.pixelplay.presentation.screens.home

import com.theveloper.pixelplay.presentation.components.newlook.HeadShape
import com.theveloper.pixelplay.presentation.components.player.newlook.WideTitleMath
import kotlin.math.max
import kotlin.math.min

/** The places of Home's upper part and its tiles, in dp. From the approved picture, 390 x 844. */
internal object HomeHeadMath {
    /** The picture is a little lower than wide. */
    private const val COVER_SHAPE = 350f / 390f

    /** Of the window: on a low or wide one the page below needs its room too. */
    private const val MAX_COVER = 0.45f

    /** The name stands on this line, just above the end of the picture. */
    const val NAME_ABOVE_END = 2f

    /** Beside everything on the page. */
    const val SIDE = 24f

    /** Between the name and the line under it, and how high that is. */
    const val TO_LINE = 8f
    const val LINE = 22f

    private const val BUTTONS_HEIGHT = 64f

    /** The greeting and the buttons beside it, with the gap above them. */
    private const val TOP_BUTTONS = 56f
    private const val APART = 8f

    /** Wider than this the short name would be pulled out of shape. */
    private const val MAX_NAME = 420f
    private const val MIN_NAME_BESIDES = 240f
    private const val BUTTONS = 342f
    private const val LEAST_BUTTONS = 246f
    private const val GAP = 32f

    /** What has to be seen of the page below the buttons: the name of its first part and a row of tiles. */
    private const val NEXT = 137f

    /**
     * @param cover the height of the picture. It is as wide as the window.
     * @param name how wide the name is, and [nameRoom] how high it may get.
     * @param besides the buttons stand to the right of the name instead of under it.
     * @param toButtons from the line under the name to the buttons under that.
     */
    data class Sizes(
        val cover: Float,
        val name: Float,
        val nameRoom: Float,
        val buttons: Float,
        val besides: Boolean,
        val toButtons: Float,
    )

    /**
     * @param room the width that is left between the sides, without cutouts and [SIDE]s.
     * @param top the status bar.
     * @param bars what the menu bar and the mini player take from the lower edge.
     */
    fun sizes(shape: HeadShape, width: Float, height: Float, room: Float, top: Float, bars: Float): Sizes {
        if (width <= 0f || height <= 0f) return Sizes(0f, 0f, 0f, 0f, false, 0f)
        val line = shape == HeadShape.LINE
        val besides = line || room >= BUTTONS + GAP + MIN_NAME_BESIDES
        val buttons = if (line) (room - GAP - MIN_NAME_BESIDES).coerceIn(LEAST_BUTTONS, BUTTONS) else BUTTONS
        val name = min(MAX_NAME, if (besides) room - GAP - buttons else room).coerceAtLeast(0f)
        val toButtons = if (shape == HeadShape.TALL) 14f else 8f
        val rest = TO_LINE + LINE - NAME_ABOVE_END + if (besides) 0f else toButtons + BUTTONS_HEIGHT
        val most = min(min(width * COVER_SHAPE, height * MAX_COVER), height - bars - rest - NEXT)
        // The name of one line is never pushed into the greeting.
        val free = top + TOP_BUTTONS
        val least = free + APART / 2f + WideTitleMath.SIZE_SP + NAME_ABOVE_END
        val cover = max(most, least)
        return Sizes(
            cover = cover,
            name = name,
            nameRoom = cover - NAME_ABOVE_END - free,
            buttons = if (besides) buttons else name,
            besides = besides,
            toButtons = toButtons,
        )
    }

    // ---- Tiles

    private const val TILE = 167f
    const val TILE_GAP = 8f

    /** How many tiles stand side by side: two on every phone held upright. */
    fun columns(room: Float): Int = ((room + TILE_GAP) / (TILE + TILE_GAP)).toInt().coerceIn(2, 6)

    fun tileWidth(room: Float, columns: Int): Float = ((room - TILE_GAP * (columns - 1)) / columns).coerceAtLeast(0f)

    /** So many mixes are shown before all of them are asked for: two rows, or one that is long. */
    fun firstMixes(columns: Int): Int = if (columns < 4) columns * 2 else columns
}

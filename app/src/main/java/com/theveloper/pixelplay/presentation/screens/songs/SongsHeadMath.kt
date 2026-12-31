package com.theveloper.pixelplay.presentation.screens.songs

import com.theveloper.pixelplay.presentation.components.newlook.HeadShape
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.player.newlook.WideTitleMath
import kotlin.math.max
import kotlin.math.min

/** The places of what stands over a list of songs, in dp. From the approved picture, 390 x 844. */
internal object SongsHeadMath {
    /** The cover is a little taller than wide. */
    private const val COVER_SHAPE = 430f / 390f

    /** Of the window: on a low or wide one the songs need their room too. */
    private const val MAX_COVER = 0.52f

    /** Whole down to here, most of it here; the page's ground takes over from there. */
    val MELT = PlayerGroundMath.MeltShape(start = 0.62f, knee = 0.78f)

    /** The name stands on this line, below the end of the cover, however many lines it has. */
    const val NAME_UNDER_COVER = 20f

    /** Beside the name, the line under it and the buttons. */
    const val SIDE = 24f

    /** Between that line and the text below it, and how high one line of that is. */
    const val TO_LINE = 8f
    const val LINE = 22f

    /** The buttons at the top of the page, with the gap above them. */
    private const val TOP_BUTTONS = 56f
    private const val APART = 8f

    /** Wider than this a short name would be pulled out of shape. */
    private const val MAX_NAME = 420f
    private const val MIN_NAME_BESIDES = 240f

    /** Play, shuffle and the third one. On a small phone on its side "Play" gives some of its width to the name. */
    private const val BUTTONS = 342f
    private const val LEAST_BUTTONS = 246f
    private const val BUTTONS_HEIGHT = 64f
    private const val GAP = 32f

    /** From the left edge of the name to where it begins beside the arrow back. */
    private const val PAST_BACK = 52f

    /** One song, and the gap over it. */
    private const val SONG = 58f

    /**
     * @param cover its height. It is as wide as the window.
     * @param name how wide the name is.
     * @param nameRoom how high it may get: whatever stands above it stays free.
     * @param pastBack how much further in it begins, to stand beside the arrow back and not under it.
     * @param buttons the width of play, shuffle and the third one.
     * @param besides the buttons stand to the right of the name instead of under it.
     * @param toButtons from the text under the name to the buttons under that.
     * @param below from the last of all to the first song.
     */
    data class Sizes(
        val cover: Float,
        val name: Float,
        val nameRoom: Float,
        val pastBack: Float,
        val buttons: Float,
        val besides: Boolean,
        val toButtons: Float,
        val below: Float,
    )

    /**
     * @param room the width that is left between the sides, without cutouts and [SIDE]s.
     * @param top the status bar.
     * @param bars what the menu bar and the mini player take from the lower edge.
     */
    fun sizes(shape: HeadShape, width: Float, height: Float, room: Float, top: Float, bars: Float): Sizes {
        if (width <= 0f || height <= 0f) return Sizes(0f, 0f, 0f, 0f, 0f, false, 0f, 0f)
        val line = shape == HeadShape.LINE
        val besides = line || room >= BUTTONS + GAP + MIN_NAME_BESIDES
        val pastBack = if (line) PAST_BACK else 0f
        val buttons = if (line) (room - pastBack - GAP - MIN_NAME_BESIDES).coerceIn(LEAST_BUTTONS, BUTTONS) else BUTTONS
        val name = min(MAX_NAME, if (besides) room - pastBack - GAP - buttons else room).coerceAtLeast(0f)
        val toButtons = if (shape == HeadShape.TALL) 14f else 8f
        val below = if (shape == HeadShape.TALL) 18f else 8f

        // What stands below the cover, down to the first song.
        val rest = NAME_UNDER_COVER + TO_LINE + LINE + below + if (besides) 0f else toButtons + BUTTONS_HEIGHT
        // The buttons and one song stand clear of the mini player ..
        val most = min(min(width * COVER_SHAPE, height * MAX_COVER), height - bars - rest - SONG)
        // .. but neither they nor a name of one line are pushed into the buttons at the top.
        val free = top + TOP_BUTTONS
        val least = if (besides) free + APART + BUTTONS_HEIGHT - LINE - TO_LINE else free + APART / 2f + WideTitleMath.SIZE_SP
        val cover = max(most, least - NAME_UNDER_COVER)
        return Sizes(
            cover = cover,
            name = name,
            nameRoom = cover + NAME_UNDER_COVER - if (line) top else free,
            pastBack = pastBack,
            buttons = if (besides) buttons else name,
            besides = besides,
            toButtons = toButtons,
            below = below,
        )
    }

    /**
     * How far the cover is gone when it has been scrolled by [scrolled], both in one unit: 0 while its
     * whole part is still under the clock, 1 when only its faded end is.
     */
    fun gone(scrolled: Float, cover: Float): Float {
        if (cover <= 0f) return 1f
        val t = ((scrolled / cover - GOES_FROM) / (GONE_AT - GOES_FROM)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private const val GOES_FROM = 0.52f
    private const val GONE_AT = 0.86f
}

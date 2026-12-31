package com.theveloper.pixelplay.presentation.screens.songs

import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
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

    /** Wider than this a short name would be pulled out of shape. */
    private const val MAX_NAME = 420f
    private const val BUTTONS = 342f
    private const val GAP = 32f

    /**
     * @param cover its height. It is as wide as the window.
     * @param name how wide the name is.
     * @param buttons the width of play, shuffle and the third one.
     * @param besides the buttons stand to the right of the name instead of under it.
     */
    data class Sizes(val cover: Float, val name: Float, val buttons: Float, val besides: Boolean)

    /** @param room the width that is left between the sides, without cutouts and [SIDE]s. */
    fun sizes(width: Float, height: Float, room: Float): Sizes {
        val cover = min(width * COVER_SHAPE, height * MAX_COVER)
        val besides = room >= BUTTONS + GAP + MIN_NAME_BESIDES
        val name = min(MAX_NAME, if (besides) room - BUTTONS - GAP else room).coerceAtLeast(0f)
        return Sizes(cover, name, if (besides) BUTTONS else name, besides)
    }

    private const val MIN_NAME_BESIDES = 240f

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

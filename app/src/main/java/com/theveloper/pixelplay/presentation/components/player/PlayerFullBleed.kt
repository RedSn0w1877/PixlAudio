package com.theveloper.pixelplay.presentation.components.player

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The portrait full player's cover: full width at the very top (edge to edge, under the status bar
 * and the header), a little taller than a square since the new player ([STILL_ASPECT]). It melts into
 * the ground made of its own colours (newlook/PlayerGround, owner 2026-12-30).
 *
 * An animated cover plays in the same place at its natural aspect (a tall 3:4 video is W × 4W/3).
 * Pure Kotlin, unit-tested (PlayerFullBleedTest).
 */
internal object PlayerFullBleed {

    /**
     * Height, in pixels, of the picture at the top of a [width]-wide player: the cover (square) or
     * the video at its natural [contentAspect] (width / height), full width. A bad aspect gives a square.
     */
    fun topAreaHeight(width: Int, contentAspect: Float): Int {
        if (width <= 0) return 0
        val aspect = if (contentAspect > 0f && !contentAspect.isInfinite()) contentAspect else 1f
        return max(1, (width / aspect).roundToInt())
    }

    /**
     * Width / height of the still cover in the approved picture of the new player (30 December 2026,
     * 390 x 470): the square cover fills it and loses a twelfth at each side, and in return it reaches
     * the title instead of ending in an empty stretch above it.
     */
    const val STILL_ASPECT = 390f / 470f

    /** Of the player's height: past this the taller cover would run in under the title. */
    private const val STILL_MAX_SHARE = 0.6f

    /**
     * The still cover's width / height on a [width] x [height] player. On a short or wide one (an old
     * phone, a tablet, an unfolded one) a square already reaches the title, so nothing is cut off.
     */
    fun stillAspect(width: Int, height: Int): Float =
        if (width > 0 && width / STILL_ASPECT <= height * STILL_MAX_SHARE) STILL_ASPECT else 1f

    /**
     * The shorter side, in pixels, at which a video of [contentAspect] is drawn on a [width]×[height]
     * portrait player (full width, natural aspect): the rendition only needs to be that sharp
     * ([com.theveloper.pixelplay.data.canvas.HlsVariantPicker]). 1080 px on a 1080-wide phone.
     */
    @Suppress("UNUSED_PARAMETER")
    fun videoShortSidePx(width: Int, height: Int, contentAspect: Float): Int {
        if (width <= 0) return 1
        return max(1, min(width, topAreaHeight(width, contentAspect)))
    }

    /**
     * Blur of the copy a cover passes through on a song change, as a fraction of the picture's width
     * (Gaussian σ): about 19 px on a 1080 px wide player, and the enlarging softens it further.
     */
    const val BLUR_SIGMA_FRACTION = 0.018f

    /** Side, in texels, of the decoded cover the copy is blurred from (and of a video frame grab). */
    const val BLUR_TEXELS = 128

    /** The area that takes the cover's gestures: the picture between the top bar and the title. */
    fun gestureBand(topInsetPx: Int, contentTopPx: Int): IntRange =
        topInsetPx until max(topInsetPx, contentTopPx)
}

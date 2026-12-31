package com.theveloper.pixelplay.presentation.components.player

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The portrait full player's cover, "extended" (owner, 2026-12-09, with two reference screenshots:
 * "it continues at the bottom and it looks like it's extending the image sorta but blurred, and make
 * the album smaller"). The sharp cover is full width at the very top (edge to edge, under the status
 * bar and the header), a little taller than a square since the new player ([STILL_ASPECT]). Below it the
 * same picture carries on down to the bottom edge, blurred: a lightly blurred copy, aligned texel
 * for texel with the sharp square, melts in over the square's lower part, and a heavily blurred copy
 * takes over below it. Past the square both go on as the picture's reflection for
 * [REFLECT_FRACTION] of its height, then their last row runs straight down to the bottom. Real colours only: no saturation
 * boost, no colour bands. What lies over it (the song's surface colour rising behind the text, the
 * dark scrim under the status bar) belongs to newlook/PlayerGround.
 *
 * An animated cover plays in the same place at its natural aspect (a tall 3:4 video is W × 4W/3),
 * with the same continuation computed for that taller area. Pure Kotlin, unit-tested (PlayerFullBleedTest).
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
     * Where the two blurred copies fade in, as fractions of the top picture's height (1 = its bottom
     * edge; values above 1 are below the picture). The soft copy goes from clear at [softStart] to
     * opaque at [softEnd]; the deep copy, drawn over it, from [deepStart] to [deepEnd].
     */
    data class Continuation(val softStart: Float, val softEnd: Float, val deepStart: Float, val deepEnd: Float)

    /**
     * The still cover: sharp for its first three quarters, then it melts into the soft copy, as in
     * the approved picture; the deep blur takes over from its bottom edge on (a soft reflection any
     * longer reads as a lake under the cover).
     */
    val STILL = Continuation(softStart = 0.74f, softEnd = 1f, deepStart = 0.96f, deepEnd = 1.16f)

    /**
     * A video: it moves, and the blurred copy over it doesn't, so only its last ~sixth melts
     * (a frozen strip any taller reads as a smudge on the moving picture).
     */
    val VIDEO = Continuation(softStart = 0.84f, softEnd = 0.98f, deepStart = 0.96f, deepEnd = 1.14f)

    /**
     * Blur of the two copies, as a fraction of the picture's width (Gaussian σ). On a 1080 px wide
     * player: soft ≈ 19 px, deep ≈ 76 px.
     */
    const val SOFT_SIGMA_FRACTION = 0.018f
    const val DEEP_SIGMA_FRACTION = 0.070f

    /** Side, in texels, of the decoded cover the copies are blurred from (and of a video frame grab). */
    const val BLUR_TEXELS = 128

    /**
     * How far below the picture its blurred copies go on as its reflection (a fraction of its
     * height); from there the last reflected row carries on straight down to the bottom edge, so a
     * tall screen never shows the top of the picture again near its bottom.
     */
    const val REFLECT_FRACTION = 0.30f

    /** [REFLECT_FRACTION] of a [size]-row copy, in rows (at least 1). */
    fun reflectRows(size: Int): Int = max(1, (size * REFLECT_FRACTION).roundToInt()).coerceAtMost(max(1, size))

    /** The scrim under the status bar, as stops over its own height: [top] at the top edge, clear at the bottom. */
    fun topScrimStops(top: Float): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>(EASE_STEPS + 1)
        for (i in 0..EASE_STEPS) {
            val t = i / EASE_STEPS.toFloat()
            out += t to (top * (1f - smoothstep(t)))
        }
        return out
    }

    /** The area that takes the cover's gestures: the picture between the top bar and the title. */
    fun gestureBand(topInsetPx: Int, contentTopPx: Int): IntRange =
        topInsetPx until max(topInsetPx, contentTopPx)

    private const val EASE_STEPS = 6

    private fun smoothstep(t: Float): Float = t * t * (3f - 2f * t)
}

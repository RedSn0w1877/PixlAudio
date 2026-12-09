package com.theveloper.pixelplay.presentation.components.player

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The portrait full player's cover, "extended" (owner, 2026-12-09, with two reference screenshots:
 * "it continues at the bottom and it looks like it's extending the image sorta but blurred, and make
 * the album smaller"). The sharp cover is a full-width square at the very top (edge to edge, under
 * the status bar and the header), at its natural size: no zoom to the player's height. Below it the
 * same picture carries on down to the bottom edge, blurred: a lightly blurred copy, aligned texel
 * for texel with the sharp square, melts in over the square's lower part, and a heavily blurred copy
 * takes over below it. Past the square both go on as the picture's reflection for
 * [REFLECT_FRACTION] of its height, then their last row runs straight down to the bottom. Real colours only: no saturation
 * boost, no colour bands, no tint. The only other thing drawn is a mild neutral darkening under the
 * header buttons and behind the song block, for legibility.
 *
 * An animated cover plays in the same place at its natural aspect (a tall 3:4 video is W × 4W/3),
 * with the same continuation computed for that taller area. Pure Kotlin, unit-tested (PlayerFullBleedTest).
 */
internal object PlayerFullBleed {

    /** The top scrim runs this far below the top bar (dp), then is clear. */
    const val TOP_SCRIM_EXTRA_DP = 48f

    /** The bottom scrim starts this far above the title row's top (dp), clear there. */
    const val BOTTOM_SCRIM_LEAD_DP = 140f

    /** Black alpha of the scrims: at the very top, at the title row, at the bottom edge. */
    data class ScrimAlphas(val top: Float, val title: Float, val end: Float)

    /**
     * Dark theme. Milder than the full-bleed version's 0.40 / 0.56 / 0.80: the continuation is
     * already soft, so the darkening only has to carry the light title and controls.
     */
    val DARK = ScrimAlphas(top = 0.30f, title = 0.40f, end = 0.58f)

    /** Light theme: a touch lighter, still dark enough for the light text that sits on it. */
    val LIGHT = ScrimAlphas(top = 0.26f, title = 0.36f, end = 0.52f)

    fun scrimAlphas(darkTheme: Boolean): ScrimAlphas = if (darkTheme) DARK else LIGHT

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
     * The still cover: its last ~third melts into the soft copy, the deep blur takes over just past
     * its bottom edge (a soft reflection any longer reads as a lake under the cover).
     */
    val STILL = Continuation(softStart = 0.62f, softEnd = 0.94f, deepStart = 0.92f, deepEnd = 1.14f)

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

    /**
     * The bottom scrim as gradient stops over its own height [heightPx], which starts [leadPx]
     * above the title row: clear at its top, [ScrimAlphas.title] at the title row, then
     * [ScrimAlphas.end] at the bottom. Eased (smoothstep, a few stops), so neither end shows as an edge.
     * Returns pairs (fraction, alpha), fractions rising from 0 to 1.
     */
    fun bottomScrimStops(heightPx: Float, leadPx: Float, alphas: ScrimAlphas): List<Pair<Float, Float>> {
        if (heightPx <= 0f) return listOf(0f to alphas.end, 1f to alphas.end)
        val titleAt = (leadPx / heightPx).coerceIn(0f, 1f)
        val out = ArrayList<Pair<Float, Float>>(EASE_STEPS + 2)
        for (i in 0..EASE_STEPS) {
            val t = i / EASE_STEPS.toFloat()
            out += (titleAt * t) to (alphas.title * smoothstep(t))
        }
        if (titleAt < 1f) out += 1f to alphas.end
        return out
    }

    /** The top scrim's stops over its own height: [ScrimAlphas.top] at the top edge, clear at the bottom. */
    fun topScrimStops(alphas: ScrimAlphas): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>(EASE_STEPS + 1)
        for (i in 0..EASE_STEPS) {
            val t = i / EASE_STEPS.toFloat()
            out += t to (alphas.top * (1f - smoothstep(t)))
        }
        return out
    }

    /** The area that takes the cover's gestures: the picture between the top bar and the title. */
    fun gestureBand(topInsetPx: Int, contentTopPx: Int): IntRange =
        topInsetPx until max(topInsetPx, contentTopPx)

    private const val EASE_STEPS = 6

    private fun smoothstep(t: Float): Float = t * t * (3f - 2f * t)
}

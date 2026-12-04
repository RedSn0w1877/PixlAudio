package com.theveloper.pixelplay.presentation.components.player

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The portrait full player's full-bleed cover (owner, 2026-12-04: "replace the full screen thing
 * and the bottom part ... just seamlessly continue the song cover instead of faking it with blurred
 * colors"). The cover, or its animated video, fills the whole player edge to edge, aspect-fill and
 * centre-cropped; the title and controls sit on it. The only thing drawn over the picture is a
 * neutral dark scrim: a short one under the header buttons and one rising behind the song block.
 * No blurred copy, no colour band, no card. Pure Kotlin, unit-tested (PlayerFullBleedTest).
 *
 * A tall 3:4 video on a ~9:20 phone is scaled to the player's height and loses a little of each
 * side; a square still is scaled to the height too and loses more of each side (centred).
 */
internal object PlayerFullBleed {

    /** The top scrim runs this far below the top bar (dp), then is clear. */
    const val TOP_SCRIM_EXTRA_DP = 48f

    /** The bottom scrim starts this far above the title row's top (dp), clear there. */
    const val BOTTOM_SCRIM_LEAD_DP = 140f

    /** Black alpha of the scrims: at the very top, at the title row, at the bottom edge. */
    data class ScrimAlphas(val top: Float, val title: Float, val end: Float)

    /** Dark theme: a deeper scrim, like the rest of the dark player. */
    val DARK = ScrimAlphas(top = 0.40f, title = 0.56f, end = 0.80f)

    /** Light theme: a touch lighter, still dark enough for the light text that sits on it. */
    val LIGHT = ScrimAlphas(top = 0.32f, title = 0.50f, end = 0.74f)

    fun scrimAlphas(darkTheme: Boolean): ScrimAlphas = if (darkTheme) DARK else LIGHT

    /** Where a picture of [contentAspect] (width / height) goes to cover a [width]×[height] box. */
    data class Fill(val x: Int, val y: Int, val width: Int, val height: Int)

    /**
     * Aspect-fill, centred: the smallest scale at which the picture covers the box. The overflow is
     * split evenly on both sides (so x or y is ≤ 0). An empty box or a bad aspect gives the box.
     */
    fun aspectFill(width: Int, height: Int, contentAspect: Float): Fill {
        if (width <= 0 || height <= 0 || !(contentAspect > 0f) || contentAspect.isInfinite()) {
            return Fill(0, 0, max(0, width), max(0, height))
        }
        val boxAspect = width.toFloat() / height
        val w: Int
        val h: Int
        if (boxAspect > contentAspect) {
            // The box is wider than the picture: fit the width, crop top and bottom.
            w = width
            h = max(height, (width / contentAspect).roundToInt())
        } else {
            // The box is taller (any phone in portrait): fit the height, crop the sides.
            h = height
            w = max(width, (height * contentAspect).roundToInt())
        }
        return Fill(x = (width - w) / 2, y = (height - h) / 2, width = w, height = h)
    }

    /**
     * The shorter side, in pixels, at which a video of [contentAspect] is drawn on a [width]×[height]
     * player: the rendition only needs to be that sharp ([com.theveloper.pixelplay.data.canvas.HlsVariantPicker]).
     */
    fun videoShortSidePx(width: Int, height: Int, contentAspect: Float): Int {
        val fill = aspectFill(width, height, contentAspect)
        return max(1, min(fill.width, fill.height))
    }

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

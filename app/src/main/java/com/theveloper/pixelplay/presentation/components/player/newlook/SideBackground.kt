package com.theveloper.pixelplay.presentation.components.player.newlook

import com.theveloper.pixelplay.ui.theme.CoverColorMath
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The numbers of the backgrounds one can pick for the player on its side. PlayerAmbientEffects draws
 * with them, [sideCalmingShare] reckons with them. No Android, tested in SideBackgroundTest.
 */
internal object SideBackground {

    /** The blurred cover. */
    const val COVER = 0.5f

    /**
     * How far a button has to stand out from the blurred cover behind it. On the approved ground it
     * is 1.3 on average in light and 1.8 in dark; the cover may take a part of that, not all.
     */
    const val EDGE_LIGHT = 1.2
    const val EDGE_DARK = 1.5

    /**
     * How much of the [ground] has to come back over the greys [behind] a [button] for that. All
     * greys 0..1 as the screen counts. The button is on the one side, all that is behind it on the other.
     */
    fun shareForButtons(behind: FloatArray, ground: Float, button: Float, dark: Boolean): Float {
        val edge = CoverColorMath.luminanceOfGrey(button.toDouble()) + 0.05
        val limit = CoverColorMath.greyOf((if (dark) edge / EDGE_DARK else edge * EDGE_LIGHT) - 0.05).toFloat()
        // Not even the ground alone is that far from the button: then it is all there is to have.
        if (if (dark) ground >= limit else ground <= limit) return 1f
        return behind.maxOf { grey ->
            if (if (dark) grey <= limit else grey >= limit) 0f else (limit - grey) / (ground - grey)
        }
    }

    // ---- The flowing gradient

    /** Each of the three glows in its middle, and how much is left at [GLOW_SHOULDER] of its radius. */
    const val GLOW = 0.62f
    const val GLOW_SHOULDER = 0.55f
    const val GLOW_AT_SHOULDER = 0.7f

    /** All three on one spot. */
    const val GLOWS_TOGETHER = 1f - (1f - GLOW) * (1f - GLOW) * (1f - GLOW)

    /**
     * The colour of a glow: the hue of [tint], and a brightness on the far side of the ground, away
     * from the buttons that stand on it ([button]). In light that is brighter than the ground, in
     * dark about as bright as its brightest spots. So no glow ever takes a button its edge.
     */
    fun glow(surface: Int, button: Int, tint: Int): Int {
        val ground = CoverColorMath.labOf(surface)[0]
        val above = CoverColorMath.labOf(button)[0]
        val lab = CoverColorMath.labOf(tint)
        val chroma = hypot(lab[1], lab[2])
        val lightness = if (ground > above) min(ground + 0.045, 0.965) else ground + (above - ground) * 0.4
        // A grey cover keeps a grey page.
        return CoverColorMath.color(lightness, if (chroma < 0.01) 0.0 else max(chroma, 0.12), atan2(lab[2], lab[1]))
    }

    // ---- The mesh

    /** Points lie loosely in this many columns and rows, so no part of the page stays empty. */
    const val MESH_COLUMNS = 6
    const val MESH_ROWS = 3
    const val MESH_POINTS = MESH_COLUMNS * MESH_ROWS
    const val MESH_LINE = 0.34f
    const val MESH_DOT = 0.6f
    const val MESH_LINE_DP = 1.5f
    const val MESH_DOT_DP = 3f

    /** Points nearer than this are joined: as far apart as they lie on average, and a third more. */
    fun meshReach(width: Float, height: Float): Float = 1.35f * sqrt(width * height / MESH_POINTS)

    /** The line between two points [distance] apart, 1 = at its strongest. It goes out only near the end. */
    fun meshLine(distance: Float, reach: Float): Float {
        val far = (distance / reach).coerceIn(0f, 1f)
        return 1f - far * far * far
    }

    // ---- The waveform: at the top of a bar and at its foot

    const val WAVE_TOP = 0.35f
    const val WAVE_FOOT = 0.12f
}

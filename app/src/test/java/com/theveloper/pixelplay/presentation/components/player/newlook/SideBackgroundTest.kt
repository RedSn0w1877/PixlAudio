package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.data.preferences.PlayerAmbientStyle
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import com.theveloper.pixelplay.ui.theme.coverScheme
import com.theveloper.pixelplay.ui.theme.generateColorSchemeFromSeed
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The backgrounds of the player on its side: visible, and neither text nor buttons get lost in them. */
class SideBackgroundTest {

    private class Side(val name: String, val dark: Boolean, val scheme: ColorScheme, val palette: CoverColorMath.Palette?) {
        val look = GroundLook(colorful = palette != null, darkTheme = dark, surface = { scheme.surface })

        /** Every spot of the ground, or the plain surface. */
        val spots: List<Int> = palette?.let { (if (dark) it.darkGround else it.lightGround).distinct() } ?: listOf(scheme.surface.toArgb())
    }

    private val sides: List<Side> = buildList {
        val base = generateColorSchemeFromSeed(Color.Blue)
        fun cover(color: (x: Int, y: Int) -> Color) = CoverColorMath.palette(IntArray(96 * 96) { color(it % 96, it / 96).toArgb() }, 96)
        val covers = buildMap {
            put("white", cover { _, _ -> Color.White })
            put("black", cover { _, _ -> Color.Black })
            put("black over white", cover { _, y -> if (y < 48) Color.Black else Color.White })
            for (hue in 0 until 360 step 30) {
                put("hue $hue", cover { _, _ -> Color.hsv(hue.toFloat(), 0.9f, 0.8f) })
                put("hue $hue, dark to pale", cover { x, y -> Color.hsv(hue.toFloat(), 1f - x / 120f, 0.1f + y / 110f) })
            }
        }
        for (dark in listOf(true, false)) {
            for ((name, palette) in covers) {
                val scheme = coverScheme(if (dark) base.dark else base.light, palette, AlbumArtPaletteStyle.TONAL_SPOT, dark)
                add(Side("$name dark=$dark", dark, scheme, palette))
            }
            // High contrast text, or the app's own colours in the player.
            for (hue in 0 until 360 step 60) generateColorSchemeFromSeed(Color.hsv(hue.toFloat(), 0.8f, 0.8f)).let {
                add(Side("plain $hue dark=$dark", dark, if (dark) it.dark else it.light, null))
            }
        }
    }

    private fun over(top: Int, under: Int, opacity: Float): Int {
        fun mix(shift: Int): Int {
            val a = (under shr shift) and 0xFF
            val b = (top shr shift) and 0xFF
            return Math.round(a + (b - a) * opacity)
        }
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /** The gradient over one spot of the ground, with every mixture of its three glows, and the calming layer. */
    private fun Side.gradientOver(spot: Int): List<Int> {
        val glows = scheme.glows().map { it.toArgb() }
        val calm = sideCalmingShare(PlayerAmbientStyle.FLOWING_GRADIENT, look, scheme, palette?.darkest ?: 0f, palette?.brightest ?: 1f)
        val parts = listOf(0f, 0.3f, 0.7f, 1f)
        return parts.flatMap { a -> parts.flatMap { b -> parts.map { c ->
            var color = spot
            for ((glow, part) in glows.zip(listOf(a, b, c))) color = over(glow, color, SideBackground.GLOW * part)
            over(scheme.surface.toArgb(), color, calm)
        } } }
    }

    /** The finding: 1.06 to 1.09 in light, where the approved picture has 1.31 on average. */
    @Test
    fun `a button on the gradient stands out as well as on the approved ground`() {
        for (side in sides) {
            val button = side.scheme.secondaryContainer.toArgb()
            for (spot in side.spots) {
                val approved = CoverColorMath.contrast(button, spot)
                // A plain surface is as far from its buttons as it gets; there it only has to stay clear.
                val least = if (side.palette != null) minOf(approved, if (side.dark) 1.4 else 1.25) - 0.02 else 1.1
                for (color in side.gradientOver(spot)) {
                    val seen = CoverColorMath.contrast(button, color)
                    assertTrue(seen >= least, "${side.name}: %.2f on #%06x, without the gradient %.2f".format(seen, color and 0xFFFFFF, approved))
                }
            }
        }
    }

    @Test
    fun `text on the gradient keeps 4,5 to 1 without anything between them`() {
        for (side in sides) {
            assertEquals(0f, sideCalmingShare(PlayerAmbientStyle.FLOWING_GRADIENT, side.look, side.scheme, 0f, 1f), side.name)
            for (spot in side.spots) for (color in side.gradientOver(spot)) {
                val seen = CoverColorMath.contrast(PlayerInk.quiet(side.scheme).toArgb(), color)
                assertTrue(seen >= 4.5, "${side.name}: %.2f on #%06x".format(seen, color and 0xFFFFFF))
            }
        }
    }

    @Test
    fun `the gradient can be seen`() {
        for (side in sides) {
            val ground = side.scheme.surface.toArgb()
            val before = CoverColorMath.labOf(ground)
            val most = side.gradientOver(ground).maxOf { color ->
                val lab = CoverColorMath.labOf(color)
                kotlin.math.sqrt((0..2).sumOf { (lab[it] - before[it]) * (lab[it] - before[it]) })
            }
            assertTrue(most >= 0.015, "${side.name}: $most")
        }
    }

    @Test
    fun `text and buttons keep their contrast on the blended cover, dark or bright`() {
        for (side in sides) for ((darkest, brightest) in listOf(0f to 1f, 0f to 0.3f, 0.7f to 1f, 0.5f to 0.5f)) {
            val share = sideCalmingShare(PlayerAmbientStyle.BLENDED_COVER, side.look, side.scheme, darkest, brightest)
            val spots = side.spots.sortedBy { CoverColorMath.luminance(it) }
            val middle = spots[spots.size / 2]
            for (grey in listOf(darkest, brightest)) {
                val cover = Color(grey, grey, grey).toArgb()
                fun seen(spot: Int) = over(spot, over(cover, spot, SideBackground.COVER), share)
                for (spot in listOf(spots.first(), middle, spots.last())) {
                    val text = CoverColorMath.contrast(PlayerInk.quiet(side.scheme).toArgb(), seen(spot))
                    assertTrue(text >= 4.4, "${side.name}, cover $grey: text %.2f, share $share".format(text))
                }
                if (side.palette == null) continue
                val container = side.scheme.secondaryContainer.toArgb()
                val button = CoverColorMath.contrast(container, seen(middle))
                val approved = CoverColorMath.contrast(container, middle)
                val least = minOf(approved, if (side.dark) SideBackground.EDGE_DARK else SideBackground.EDGE_LIGHT) - 0.1
                assertTrue(button >= least, "${side.name}, cover $grey: button %.2f, on the ground %.2f, share $share".format(button, approved))
            }
        }
    }

    /** The finding: six faint dots and not one line. */
    @Test
    fun `the mesh has lines, and they can be seen`() {
        // Landscape phone and tablet: a point has a neighbour within reach wherever it is.
        for ((width, height) in listOf(844f to 390f, 1280f to 800f)) {
            val reach = SideBackground.meshReach(width, height)
            val apart = kotlin.math.sqrt(width * height / SideBackground.MESH_POINTS)
            assertTrue(reach > 1.3f * apart && reach < 1.6f * apart, "$reach")
            // A line between two neighbours is still at more than half of its strength.
            assertTrue(SideBackground.meshLine(apart, reach) > 0.55f)
        }
        assertEquals(1f, SideBackground.meshLine(0f, 100f))
        assertEquals(0f, SideBackground.meshLine(100f, 100f))
        for (side in sides) {
            val calm = sideCalmingShare(PlayerAmbientStyle.LOW_POLY_MESH, side.look, side.scheme, 0f, 1f)
            val ground = side.scheme.surface.toArgb()
            val line = over(ground, over(side.scheme.tertiary.toArgb(), ground, SideBackground.MESH_LINE * 0.55f), calm)
            val seen = CoverColorMath.contrast(line, ground)
            assertTrue(seen >= 1.15, "${side.name}: a line has %.2f, calmed by $calm".format(seen))
        }
    }
}

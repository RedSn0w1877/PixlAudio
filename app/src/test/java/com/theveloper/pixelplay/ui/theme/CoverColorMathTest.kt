package com.theveloper.pixelplay.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoverColorMathTest {

    private val size = 96

    private fun cover(color: (x: Int, y: Int) -> Int) = IntArray(size * size) { color(it % size, it / size) }

    private fun rgb(r: Int, g: Int, b: Int) =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    private fun hsv(hue: Float, saturation: Float, value: Float) = Color.hsv(hue, saturation, value).toArgb()

    /** The covers that are hard on text: extremes, every strong hue, opposites side by side, noise. */
    private val covers: Map<String, IntArray> = buildMap {
        put("white", cover { _, _ -> rgb(255, 255, 255) })
        put("black", cover { _, _ -> rgb(0, 0, 0) })
        put("grey", cover { _, _ -> rgb(128, 128, 128) })
        put("black over white", cover { _, y -> if (y < 48) rgb(0, 0, 0) else rgb(255, 255, 255) })
        put("white with a red dot", cover { x, y -> if (hypot(x - 48f, y - 48f) < 12f) rgb(230, 20, 20) else rgb(255, 255, 255) })
        for (hue in 0 until 360 step 15) {
            put("hue $hue", cover { _, _ -> hsv(hue.toFloat(), 1f, 1f) })
            put("dark hue $hue", cover { _, y -> hsv(hue.toFloat(), 0.9f, 0.15f + y / 200f) })
            put("pale hue $hue", cover { x, _ -> hsv(hue.toFloat(), 0.15f + x / 300f, 0.95f) })
            put("hue $hue beside its opposite", cover { x, _ -> hsv(if (x < 48) hue.toFloat() else (hue + 180f) % 360f, 1f, 1f) })
            put("hue $hue over its opposite", cover { _, y -> hsv(if (y < 48) hue.toFloat() else (hue + 180f) % 360f, 1f, 0.8f) })
        }
        put("rainbow", cover { x, _ -> hsv(x * 360f / size, 1f, 1f) })
        put("rainbow down", cover { _, y -> hsv(y * 360f / size, 1f, 1f) })
        put("chequered", cover { x, y -> if ((x / 12 + y / 12) % 2 == 0) rgb(255, 230, 0) else rgb(20, 0, 160) })
        val random = Random(7)
        put("noise", cover { _, _ -> rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) })
    }

    private val palettes = covers.mapValues { CoverColorMath.palette(it.value, size) }

    private fun assertContrast(least: Double, a: Int, b: Int, what: String) {
        val contrast = CoverColorMath.contrast(a, b)
        assertTrue(contrast >= least, "$what: only %.2f, #%08x on #%08x".format(contrast, a, b))
    }

    // ---- What the owner asked for: it always reads

    @Test
    fun `text keeps 4,5 to 1 on every spot of the ground, whatever the cover`() {
        for ((name, palette) in palettes) for (dark in listOf(true, false)) for (style in AlbumArtPaletteStyle.entries) {
            val roles = CoverColorMath.roles(palette.main.styled(style), dark)
            for (spot in (if (dark) palette.darkGround else palette.lightGround).distinct()) {
                assertContrast(4.5, roles.text, spot, "$name dark=$dark $style title")
                assertContrast(4.5, roles.quietText, spot, "$name dark=$dark $style artist")
                // The wave, the thumb and the heart are shapes, not text.
                assertContrast(3.0, roles.primary, spot, "$name dark=$dark $style accent")
            }
        }
    }

    @Test
    fun `text on buttons keeps 4,5 to 1 for every hue and strength`() {
        for (degrees in 0 until 360 step 3) for (chroma in listOf(0.03, 0.08, 0.12, 0.3)) for (dark in listOf(true, false)) {
            val roles = CoverColorMath.roles(CoverColorMath.MainColor(degrees * PI / 180, chroma), dark)
            val where = "$degrees degrees, chroma $chroma, dark=$dark"
            assertContrast(4.5, roles.onPrimary, roles.primary, "$where play")
            assertContrast(4.5, roles.onContainer, roles.container, "$where skip")
            assertContrast(4.5, roles.quietText, roles.container, "$where small text on a button")
        }
    }

    /** The scheme the queue, the menus and the mini player get. */
    @Test
    fun `every pair of the whole scheme keeps 4,5 to 1`() {
        val base = generateColorSchemeFromSeed(Color(0xFF3366AA))
        for ((name, palette) in palettes) for (dark in listOf(true, false)) for (style in AlbumArtPaletteStyle.entries) {
            val scheme = coverScheme(if (dark) base.dark else base.light, palette, style, dark)
            for ((pair, colors) in pairs(scheme)) {
                assertContrast(4.5, colors.first.toArgb(), colors.second.toArgb(), "$name dark=$dark $style $pair")
            }
            // The mini player writes on the second fill.
            assertContrast(4.5, scheme.onSurface.toArgb(), scheme.secondaryContainer.toArgb(), "$name dark=$dark $style title in the mini player")
            assertContrast(4.5, scheme.onSurfaceVariant.toArgb(), scheme.secondaryContainer.toArgb(), "$name dark=$dark $style artist in the mini player")
        }
    }

    private fun pairs(s: ColorScheme) = buildMap {
        put("primary", s.onPrimary to s.primary)
        put("a filled button", s.onPrimary to s.accentFill)
        put("primaryContainer", s.onPrimaryContainer to s.primaryContainer)
        put("secondary", s.onSecondary to s.secondary)
        put("secondaryContainer", s.onSecondaryContainer to s.secondaryContainer)
        put("tertiary", s.onTertiary to s.tertiary)
        put("tertiaryContainer", s.onTertiaryContainer to s.tertiaryContainer)
        put("inverse", s.inverseOnSurface to s.inverseSurface)
        val surfaces = mapOf(
            "surface" to s.surface, "background" to s.background, "surfaceVariant" to s.surfaceVariant,
            "bright" to s.surfaceBright, "dim" to s.surfaceDim, "lowest" to s.surfaceContainerLowest,
            "low" to s.surfaceContainerLow, "container" to s.surfaceContainer, "high" to s.surfaceContainerHigh,
            "highest" to s.surfaceContainerHighest,
        )
        for ((name, surface) in surfaces) {
            put("text on $name", s.onSurface to surface)
            put("quiet text on $name", s.onSurfaceVariant to surface)
            // The reason line of the queue, Material's text buttons, the name of a chosen field.
            put("primary on $name", s.primary to surface)
        }
    }

    private fun blended(ink: Color, under: Color, share: Float): Int = Color(
        under.red + (ink.red - under.red) * share,
        under.green + (ink.green - under.green) * share,
        under.blue + (ink.blue - under.blue) * share,
    ).toArgb()

    @Test
    fun `fills keep the approved main colour, words get a darker one in light only`() {
        val base = generateColorSchemeFromSeed(Color(0xFF3366AA))
        for ((name, palette) in palettes) for (dark in listOf(true, false)) {
            val roles = CoverColorMath.roles(palette.main, dark)
            val scheme = coverScheme(if (dark) base.dark else base.light, palette, AlbumArtPaletteStyle.TONAL_SPOT, dark)
            assertEquals(Color(roles.primary), scheme.accentFill, name)
            if (dark) assertEquals(scheme.accentFill, scheme.primary, name)
            else assertTrue(CoverColorMath.luminance(roles.primaryText) < CoverColorMath.luminance(roles.primary), name)
        }
        // Not made from a cover: one colour for both, whatever the generator put into the tint.
        val plain = base.light.copy(surfaceTint = Color.Red).withPlainAccent()
        assertEquals(base.light.primary, plain.accentFill)
    }

    // ---- The approved recipe

    /** The numbers mockups/vivid.py gives for the same two pictures. */
    @Test
    fun `gives the colours of the approved pictures`() {
        val evening = CoverColorMath.palette(cover { x, y -> rgb(250 - y, 120 - (y + 1) / 2 + x / 4, 60 + y) }, size)
        assertRoles(CoverColorMath.roles(evening.main, dark = true), 0xfef2ee, 0xf2cabc, 0xfdae91, 0x391002, 0x853412, 0xfdeee9)
        assertRoles(CoverColorMath.roles(evening.main, dark = false), 0x2e0c02, 0x642e19, 0x9a3400, 0xffffff, 0xffab8c, 0x410d00)
        assertClose(0x4d1200, CoverColorMath.flatColor(evening.darkGround), "surface")
        assertClose(0xfecfbd, CoverColorMath.flatColor(evening.lightGround), "surface")
        assertClose(0x420439, evening.darkGround[5 * CoverColorMath.GROUND_WIDTH + 19], "top of the ground")
        assertClose(0x4b1800, evening.darkGround[78 * CoverColorMath.GROUND_WIDTH + 19], "end of the ground")

        val forest = CoverColorMath.palette(
            cover { x, y -> rgb(20 + x / 3, if ((x / 24) % 2 == 1) 90 + y / 2 else 60, 40 + x / 4) }, size,
        )
        assertRoles(CoverColorMath.roles(forest.main, dark = true), 0xeef9ee, 0xbfdec2, 0x7cde89, 0x012809, 0x106225, 0xe5f8e6)
        assertRoles(CoverColorMath.roles(forest.main, dark = false), 0x011f06, 0x1b4b23, 0x006f24, 0xffffff, 0x8cd895, 0x002b06)
        assertClose(0xb1eeb6, forest.lightGround[41 * CoverColorMath.GROUND_WIDTH + 3], "left edge")
        assertClose(0xb7e2cc, forest.lightGround[41 * CoverColorMath.GROUND_WIDTH + 35], "right edge")
    }

    private fun assertRoles(roles: CoverColorMath.Roles, text: Int, quiet: Int, primary: Int, onPrimary: Int, container: Int, onContainer: Int) {
        assertClose(text, roles.text, "text")
        assertClose(quiet, roles.quietText, "quiet text")
        assertClose(primary, roles.primary, "primary")
        assertClose(onPrimary, roles.onPrimary, "on primary")
        assertClose(container, roles.container, "container")
        assertClose(onContainer, roles.onContainer, "on container")
    }

    /** The two programs shrink a picture a little differently: a step or five of 255 is the same colour. */
    private fun assertClose(expected: Int, actual: Int, what: String) {
        val off = listOf(16, 8, 0).maxOf { abs(((expected shr it) and 0xFF) - ((actual shr it) and 0xFF)) }
        assertTrue(off <= 5, "$what: #%06x instead of #%06x".format(actual and 0xFFFFFF, expected))
    }

    @Test
    fun `a grey cover stays grey, a coloured spot is not enough to change that`() {
        for (name in listOf("white", "black", "grey", "black over white")) {
            val palette = palettes.getValue(name)
            assertEquals(0.0, palette.main.chroma)
            for (dark in listOf(true, false)) for (style in AlbumArtPaletteStyle.entries) {
                val roles = CoverColorMath.roles(palette.main.styled(style), dark)
                for (color in listOf(roles.text, roles.primary, roles.container)) assertGrey(color, name)
                (if (dark) palette.darkGround else palette.lightGround).forEach { assertGrey(it, name) }
            }
        }
        assertEquals(0.0, CoverColorMath.mainColor(cover { x, y -> if (x < 6 && y < 6) rgb(255, 0, 0) else rgb(90, 90, 90) }, size).chroma)
    }

    private fun assertGrey(color: Int, what: String) {
        val channels = listOf((color shr 16) and 0xFF, (color shr 8) and 0xFF, color and 0xFF)
        assertTrue(channels.max() - channels.min() <= 1, "$what gave #%06x".format(color and 0xFFFFFF))
    }

    @Test
    fun `the ground keeps the hues of the cover and turns it upside down`() {
        // Blue sky over an orange desert: orange at the top of the page, blue at its end.
        val palette = CoverColorMath.palette(cover { _, y -> if (y < 48) rgb(40, 110, 230) else rgb(230, 120, 30) }, size)
        for (ground in listOf(palette.darkGround, palette.lightGround)) {
            val top = ground[4 * CoverColorMath.GROUND_WIDTH + 19]
            val end = ground[80 * CoverColorMath.GROUND_WIDTH + 19]
            assertTrue((top shr 16) and 0xFF > top and 0xFF, "top #%06x".format(top and 0xFFFFFF))
            assertTrue(end and 0xFF > (end shr 16) and 0xFF, "end #%06x".format(end and 0xFFFFFF))
        }
    }

    @Test
    fun `the ground has one brightness - light and dark covers end up the same`() {
        for ((name, palette) in palettes) {
            for (spot in palette.darkGround) {
                assertTrue(CoverColorMath.labOf(spot)[0] in 0.19..0.35, "$name #%06x".format(spot and 0xFFFFFF))
            }
            for (spot in palette.lightGround) {
                assertTrue(CoverColorMath.labOf(spot)[0] in 0.83..0.94, "$name #%06x".format(spot and 0xFFFFFF))
            }
        }
    }

    @Test
    fun `a hue that cannot be that colourful gives up colour, not lightness`() {
        for (degrees in 0 until 360 step 5) for (lightness in listOf(0.275, 0.47, 0.82, 0.885)) {
            val shown = CoverColorMath.labOf(CoverColorMath.color(lightness, 0.3, degrees * PI / 180))[0]
            assertEquals(lightness, shown, 0.012, "$degrees degrees")
        }
    }

    @Test
    fun `measures how bright a cover is at the top and at most`() {
        val palette = palettes.getValue("black over white")
        assertEquals(0f, palette.topLight, 0.01f)
        assertEquals(0f, palette.headLight, 0.01f)
        assertEquals(1f, palette.brightest, 0.01f)
        assertEquals(1f, palettes.getValue("white").topLight, 0.01f)
        assertEquals(1f, palettes.getValue("white").headLight, 0.01f)
        assertEquals(0.5f, palettes.getValue("grey").topLight, 0.01f)
    }

    @Test
    fun `the palette style of the settings still counts`() {
        val main = CoverColorMath.MainColor(hue = 0.5, chroma = 0.05)
        assertEquals(main.hue, main.styled(AlbumArtPaletteStyle.TONAL_SPOT).hue)
        assertTrue(main.styled(AlbumArtPaletteStyle.VIBRANT).strength > main.strength)
        assertEquals(main.hue - 50 * PI / 180, main.styled(AlbumArtPaletteStyle.FRUIT_SALAD).hue, 1e-9)
        assertEquals(main.hue + 240 * PI / 180, main.styled(AlbumArtPaletteStyle.EXPRESSIVE).hue, 1e-9)
    }

    @Test
    fun `errors and the fixed roles stay the base scheme's`() {
        val base = generateColorSchemeFromSeed(Color(0xFF3366AA)).dark
        val scheme = coverScheme(base, palettes.getValue("hue 30"), AlbumArtPaletteStyle.TONAL_SPOT, dark = true)
        assertEquals(base.error, scheme.error)
        assertEquals(base.errorContainer, scheme.errorContainer)
        assertEquals(base.primaryFixed, scheme.primaryFixed)
        assertEquals(base.onPrimaryFixedVariant, scheme.onPrimaryFixedVariant)
    }
}

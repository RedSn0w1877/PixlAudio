package com.theveloper.pixelplay.presentation.components.newlook

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.components.player.newlook.PageScheme
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.player.newlook.Songs
import com.theveloper.pixelplay.presentation.components.player.newlook.cardOff
import com.theveloper.pixelplay.presentation.components.queue.undoInk
import com.theveloper.pixelplay.presentation.components.scoped.SheetSchemes
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import com.theveloper.pixelplay.ui.theme.CoverColorsCache
import com.theveloper.pixelplay.ui.theme.DarkColorScheme
import com.theveloper.pixelplay.ui.theme.LightColorScheme
import com.theveloper.pixelplay.ui.theme.coverBox
import com.theveloper.pixelplay.ui.theme.withPlainAccent
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every pair of colours the pages of the new look put together reads (4.5:1), on every spot of the ground. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class PageColorsTest {

    private val covers = PlayerPageCovers()

    @Before
    fun paintCovers() = covers.install()

    @Test
    fun `words and icons on everything they stand on`() {
        for (song in Songs) for (dark in listOf(true, false)) for (highContrast in listOf(true, false)) {
            val scheme = SheetSchemes.of(covers.schemes(song), dark, highContrast).player
            val colors = PageColors(PageScheme(scheme), dark, highContrast)
            val ground = CoverColorsCache.peek(song.albumArtUriString)?.takeIf { !highContrast }?.ground(dark)
            // The darkest and the brightest spot of the cover's ground, or the plain surface.
            val spots = if (ground == null) listOf(scheme.surface) else {
                val all = IntArray(ground.width * ground.height).also { ground.getPixels(it, 0, ground.width, 0, 0, ground.width, ground.height) }
                listOf(Color(all.minBy(CoverColorMath::luminance)), Color(all.maxBy(CoverColorMath::luminance)))
            }
            fun check(what: String, ink: Color, on: Color, atLeast: Double = 4.5) {
                val contrast = CoverColorMath.contrast(ink.compositeOver(on).toArgb(), on.toArgb())
                assertTrue("$what of ${song.title}, dark $dark, high contrast $highContrast: $contrast", contrast >= atLeast)
            }
            for (spot in spots) {
                check("Title", colors.title(), spot)
                check("Second line", colors.quiet(), spot)
                check("Reason", colors.accentText(), spot)
                check("Icon of a switch that is off", colors.onOff(), colors.off().compositeOver(spot))
                check("Icon of a button at the top", colors.onBox(), colors.topButton().compositeOver(spot))
            }
            check("Title of a row in its box", colors.title(), colors.box())
            check("Second line of a row in its box", colors.quiet(), colors.box())
            check("Reason of a row in its box", colors.accentText(), colors.box())
            check("Words of the menu", colors.onBox(), colors.box())
            check("Second line of a row of the menu", colors.onBox().copy(alpha = 0.85f), colors.box())
            check("Words of what is off in the player's menu", colors.onBox(), cardOff(colors.box(), dark))
            check("Title of the card", colors.onAccent(), colors.accent())
            check("Second line of the card", colors.onAccentQuiet(), colors.accent())
            check("Words of the undo bar", scheme.inverseOnSurface, scheme.inverseSurface)
            check("Undo", undoInk(scheme, highContrast), scheme.inverseSurface)
            check("Bin", colors.onRemove, colors.remove)
        }
    }

    /** Until a cover's colours are made, and with high contrast text, a page wears the app's own scheme. */
    @Test
    fun `switches of a page without a cover`() {
        for ((dark, scheme) in listOf(true to DarkColorScheme, false to LightColorScheme)) for (highContrast in listOf(true, false)) {
            val colors = PageColors(PageScheme(scheme.withPlainAccent().withReadableBoxes()), dark, highContrast)
            fun check(what: String, ink: Color, on: Color) {
                val contrast = CoverColorMath.contrast(ink.compositeOver(on).toArgb(), on.toArgb())
                assertTrue("$what, dark $dark: $contrast", contrast >= 4.5)
            }
            check("Title", colors.title(), scheme.surface)
            check("Second line", colors.quiet(), scheme.surface)
            check("Icon of a switch that is off", colors.onOff(), colors.off().compositeOver(scheme.surface))
            check("Icon of a switch that is on", colors.onAccent(), colors.accent())
            check("Icon of a button at the top", colors.onBox(), colors.topButton().compositeOver(scheme.surface))
            check("Icon of a button", colors.onBox(), colors.box().compositeOver(scheme.surface))
        }
    }

    /** The name of a playlist, on its tile's own colour and over the last bit of the picture that shines through. */
    @Test
    fun `names on tiles`() {
        val mains = Songs.mapNotNull { CoverColorsCache.peek(it.albumArtUriString)?.main }
        assertTrue(mains.isNotEmpty())
        for (main in mains) for (style in AlbumArtPaletteStyle.entries) for (dark in listOf(true, false)) {
            val box = coverBox(main, style, dark)
            fun contrast(on: Color) = CoverColorMath.contrast(box.ink.toArgb(), on.toArgb())
            assertTrue("$style, dark $dark: ${contrast(box.fill)}", contrast(box.fill) >= 4.5)
            // The large letters begin where a sixth of the picture is left; at their size 3:1 reads.
            for (picture in listOf(Color.Black, Color.White)) {
                val behind = picture.copy(alpha = 0.16f).compositeOver(box.fill)
                assertTrue("$style over $picture, dark $dark: ${contrast(behind)}", contrast(behind) >= 3.0)
            }
        }
    }
}

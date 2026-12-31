package com.theveloper.pixelplay.presentation.components.newlook

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.theveloper.pixelplay.presentation.components.player.newlook.PageScheme
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.player.newlook.Songs
import com.theveloper.pixelplay.presentation.components.queue.undoInk
import com.theveloper.pixelplay.presentation.components.scoped.SheetSchemes
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import com.theveloper.pixelplay.ui.theme.CoverColorsCache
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
                check("Icon of a switch that is off", colors.onBox(), colors.off().compositeOver(spot))
                check("Icon of a button at the top", colors.onBox(), colors.topButton().compositeOver(spot))
            }
            check("Title of a row in its box", colors.title(), colors.box())
            check("Second line of a row in its box", colors.quiet(), colors.box())
            check("Reason of a row in its box", colors.accentText(), colors.box())
            check("Words of the menu", colors.onBox(), colors.box())
            check("Title of the card", colors.onAccent(), colors.accent())
            check("Second line of the card", colors.onAccentQuiet(), colors.accent())
            check("Words of the undo bar", scheme.inverseOnSurface, scheme.inverseSurface)
            check("Undo", undoInk(scheme, highContrast), scheme.inverseSurface)
            check("Bin", colors.onRemove, colors.remove)
        }
    }
}

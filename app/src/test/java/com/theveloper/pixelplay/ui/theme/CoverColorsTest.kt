package com.theveloper.pixelplay.ui.theme

import android.app.Application
import android.os.Looper
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemeProcessor
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The schemes of a cover are made once, not on the main thread, and kept with its ground. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CoverColorsTest {

    private val uri = "art://made-once"
    private val base = generateColorSchemeFromSeed(Color(0xFF3366AA))

    private fun colors() = CoverColorsCache.put(uri, IntArray(96 * 96) { Color(0xFFC63A1C).toArgb() }, 96)

    @After
    fun forget() = CoverColorsCache.clear()

    @Test
    fun `asked again, the same schemes come back`() {
        val colors = colors()
        assertNull("nothing is built on the way", colors.peekSchemes(AlbumArtPaletteStyle.TONAL_SPOT))
        val first = colors.schemes(base, AlbumArtPaletteStyle.TONAL_SPOT)
        assertSame(first, colors.schemes(base, AlbumArtPaletteStyle.TONAL_SPOT))
        assertSame("equal colours read from the database are no other base", first, colors.schemes(base.copy(), AlbumArtPaletteStyle.TONAL_SPOT))
        assertSame(first, colors.peekSchemes(AlbumArtPaletteStyle.TONAL_SPOT))
    }

    @Test
    fun `each palette style has its own, and another base makes new ones`() {
        val colors = colors()
        val calm = colors.schemes(base, AlbumArtPaletteStyle.TONAL_SPOT)
        val turned = colors.schemes(base, AlbumArtPaletteStyle.EXPRESSIVE)
        assertNotSame(calm, turned)
        assertSame(calm, colors.peekSchemes(AlbumArtPaletteStyle.TONAL_SPOT))
        assertSame(turned, colors.peekSchemes(AlbumArtPaletteStyle.EXPRESSIVE))
        assertNull(colors.peekSchemes(AlbumArtPaletteStyle.VIBRANT))

        val other = base.copy(light = base.light.copy(error = Color.Magenta))
        val rebuilt = colors.schemes(other, AlbumArtPaletteStyle.TONAL_SPOT)
        assertEquals(Color.Magenta, rebuilt.light.error)
        assertSame(rebuilt, colors.peekSchemes(AlbumArtPaletteStyle.TONAL_SPOT))
    }

    @Test
    fun `the player's pair is built off the main thread`() {
        colors()
        val processor = ColorSchemeProcessor(ApplicationProvider.getApplicationContext(), mockk(relaxed = true))
        val builtOnMain = mutableListOf<Boolean>()
        val watched = spyk(base)
        every { watched.light } answers {
            builtOnMain += Looper.myLooper() == Looper.getMainLooper()
            base.light
        }
        assertNull(processor.peekVividColors(uri, AlbumArtPaletteStyle.TONAL_SPOT))
        val pair: ColorSchemePair = runBlocking { processor.withVividColors(uri, watched, AlbumArtPaletteStyle.TONAL_SPOT) }
        assertNotNull(pair.vivid)
        assertTrue("$builtOnMain", builtOnMain.isNotEmpty())
        assertFalse("$builtOnMain", builtOnMain.any { it })
        assertSame("ready for the next skip", pair.vivid, processor.peekVividColors(uri, AlbumArtPaletteStyle.TONAL_SPOT))
    }
}

package com.theveloper.pixelplay.presentation.screens.search

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.player.newlook.PageScheme
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.ui.theme.CoverColorsCache
import com.theveloper.pixelplay.ui.theme.DarkColorScheme
import com.theveloper.pixelplay.ui.theme.coverBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A genre in Search gets its cover's colours at once, and never shows one that stays for a moment only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-mdpi")
class BrowseTileTest {

    @get:Rule
    val compose = createComposeRule()

    private var picture by mutableStateOf<String?>(null)
    private val style = AlbumArtPaletteStyle.TONAL_SPOT

    private fun show() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val colors = remember { PageColors(PageScheme(DarkColorScheme), dark = true) }
            Box(Modifier.width(167.dp).testTag("tile")) { BrowseTile("Hip-hop", "hip_hop", picture, style, colors, onClick = {}) }
        }
        compose.mainClock.advanceTimeByFrame()
    }

    @Before
    fun setUp() = PlayerPageCovers().install()

    /** The tile's own colour, at its start, where no picture is. */
    private fun colour(): Color = compose.onNodeWithTag("tile").captureToImage().toPixelMap().let { it[3, it.height / 2] }

    private fun boxOf(uri: String): Color? = CoverColorsCache.peekMain(uri)?.let { coverBox(it, style, dark = true).fill }

    @Test
    fun `while the colours of its cover are made it is as quiet as the page, and then has them at once`() {
        picture = cover("l-g6").also(CoverColorsCache::forget)
        show()
        // As quiet as the page, or, where the other thread was quicker than this one, already in them.
        val seen = linkedSetOf(colour())
        // They are made on another thread: that takes real time.
        for (i in 0 until 100) {
            Thread.sleep(20)
            Snapshot.sendApplyNotifications()
            compose.mainClock.advanceTimeByFrame()
            seen += colour()
            if (colour() == boxOf(picture!!)) break
        }
        assertEquals(listOf(DarkColorScheme.secondaryContainer, boxOf(picture!!)), listOf(DarkColorScheme.secondaryContainer) + (seen - DarkColorScheme.secondaryContainer))
    }

    @Test
    fun `without a cover it has a colour of its own`() {
        show()
        assertNotEquals(DarkColorScheme.secondaryContainer, colour())
    }
}

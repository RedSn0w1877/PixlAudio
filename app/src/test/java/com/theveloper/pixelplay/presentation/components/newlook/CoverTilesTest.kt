package com.theveloper.pixelplay.presentation.components.newlook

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
import com.theveloper.pixelplay.presentation.components.player.newlook.PageScheme
import com.theveloper.pixelplay.ui.theme.CoverBox
import com.theveloper.pixelplay.ui.theme.DarkColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A tile gets its first colours at once, and only later ones fade in: scrolling must not flash. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-mdpi")
class CoverTilesTest {

    @get:Rule
    val compose = createComposeRule()

    private var picture by mutableStateOf<String?>(null)
    private var box by mutableStateOf<CoverBox?>(null)

    @Before
    fun show() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val colors = remember { PageColors(PageScheme(DarkColorScheme), dark = true) }
            Box(Modifier.width(160.dp).testTag("tile")) { PictureTile("", picture, box, colors, onClick = {}) }
        }
        compose.mainClock.advanceTimeBy(500)
    }

    /** Changes something and draws one frame with it. */
    private fun set(change: () -> Unit) {
        change()
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeByFrame()
    }

    /** The tile's own colour, at its lower edge. */
    private fun colour(): Color = compose.onNodeWithTag("tile").captureToImage().toPixelMap().let { it[it.width / 2, it.height - 3] }

    @Test
    fun `the first colours are there at once, others fade in`() {
        val plain = DarkColorScheme.secondaryContainer
        assertEquals(plain, colour())
        set {
            picture = "https://covers.test/a"
            box = CoverBox(Color.Red, Color.White)
        }
        assertEquals(Color.Red, colour())
        // Another picture, whose colours are not made yet: it keeps the ones it has.
        set {
            picture = "https://covers.test/b"
            box = null
        }
        assertEquals(Color.Red, colour())
        set { box = CoverBox(Color.Blue, Color.White) }
        compose.mainClock.advanceTimeBy(64)
        assertNotEquals(Color.Red, colour())
        assertNotEquals(Color.Blue, colour())
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(Color.Blue, colour())
        // And without a picture it is a plain tile again.
        set {
            picture = null
            box = null
        }
        assertEquals(plain, colour())
    }
}

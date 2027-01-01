package com.theveloper.pixelplay.presentation.components.newlook

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.theveloper.pixelplay.presentation.components.player.newlook.SetTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A name never gets higher than its page allows, whatever size of text the user has. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class WideNameTest {

    @get:Rule
    val compose = createComposeRule()

    private var asked by mutableStateOf(Asked("", 0, 0, 1f))
    private var made: Pair<Asked, SetTitle?>? = null

    private data class Asked(val name: String, val width: Int, val room: Int, val text: Float, val direction: LayoutDirection = LayoutDirection.Ltr, val size: Float = 48f, val oneLine: Boolean = false)

    private fun set(name: String, width: Int, room: Int, text: Float = 1f, direction: LayoutDirection = LayoutDirection.Ltr, size: Float = 48f, oneLine: Boolean = false): SetTitle {
        val now = Asked(name, width, room, text, direction, size, oneLine)
        asked = now
        // It is set on another thread: that takes real time, not the clock's.
        for (i in 1..200) {
            compose.waitForIdle()
            made?.let { (what, set) -> if (what == now && set != null) return set }
            Thread.sleep(20)
        }
        throw AssertionError("$now was never set: $made")
    }

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(2f, asked.text), LocalLayoutDirection provides asked.direction) {
            made = asked to rememberWideName(asked.name, asked.width, asked.room, asked.size, asked.oneLine)
        }
    }

    /** They stand above the line about the album: at the left edge, in Arabic at the right one, whatever they are written in. */
    @Test
    fun `a very short name ends before the edge`() {
        show()
        for (name in listOf("505", "Ivy", "X", "حب")) for (direction in LayoutDirection.entries) {
            val line = set(name, 684, 700, direction = direction).lines.single()
            val width = line.whole.getLineRight(0) - line.whole.getLineLeft(0)
            assertTrue("$name is $width wide", width < 684f * 0.8f)
            assertEquals("$name, $direction", if (direction == LayoutDirection.Ltr) 0f else 684f - width, line.left, 0.5f)
            // Its letters, cut apart for the roll, stand where the whole word has them.
            assertTrue(line.pieces.x.all { it >= -1f && it < width })
        }
        // One that is long enough fills it as before.
        val full = set("Kill Bill", 684, 700).lines.single()
        assertEquals(684f, full.whole.getLineRight(0) - full.whole.getLineLeft(0), 2f)
        assertEquals(0f, full.left)
    }

    /** On the tiles of Home, 24 high. */
    @Test
    fun `on a small tile a long name gets smaller before it is broken`() {
        show()
        assertEquals(48, set("Night Drive", 278, 144, size = 24f, oneLine = true).height)
        for (name in listOf("Slow Mornings", "Your Friday nights")) {
            val line = set(name, 248, 144, size = 24f, oneLine = true)
            assertEquals(name, 1, line.lines.size)
            assertTrue("$name is ${line.height} high", line.height in 36..48)
        }
        // One that is too long even so is broken, in the full height.
        val two = set("Because you listened to SZA", 248, 144, size = 24f, oneLine = true)
        assertEquals(2, two.lines.size)
        assertTrue("${two.height}", two.height in 88..96)
    }

    @Test
    fun `it stays in its room`() {
        show()
        val long = "When We All Fall Asleep, Where Do We Go?"
        // Enough room: 48 for a line, twice as many pixels.
        assertEquals(96, set("Currents", 680, 700).height)
        assertEquals(2, set(long, 680, 700).lines.size)
        for (name in listOf("25", "Currents", "Hit Me Hard and Soft", long)) for (text in listOf(1f, 1.3f, 2f)) for ((width, room) in listOf(726 to 104, 660 to 196, 480 to 196, 680 to 700)) {
            val set = set(name, width, room, text)
            assertTrue("$name in $width x $room, text $text: ${set.height}", set.height <= room)
            // And no smaller than it has to be.
            assertTrue("$name in $width x $room, text $text: ${set.height}", set.height >= minOf(room / 2, 90))
        }
    }
}

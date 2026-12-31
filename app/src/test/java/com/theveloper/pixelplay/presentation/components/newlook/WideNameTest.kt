package com.theveloper.pixelplay.presentation.components.newlook

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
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

    private data class Asked(val name: String, val width: Int, val room: Int, val text: Float)

    private fun set(name: String, width: Int, room: Int, text: Float = 1f): SetTitle {
        val now = Asked(name, width, room, text)
        asked = now
        // It is set on another thread: that takes real time, not the clock's.
        for (i in 1..200) {
            compose.waitForIdle()
            made?.let { (what, set) -> if (what == now && set != null) return set }
            Thread.sleep(20)
        }
        throw AssertionError("$now was never set: $made")
    }

    @Test
    fun `it stays in its room`() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, asked.text)) {
                made = asked to rememberWideName(asked.name, asked.width, asked.room)
            }
        }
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

package com.theveloper.pixelplay.presentation.components.newlook.icons

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.LocalMaterialTheme
import com.theveloper.pixelplay.presentation.components.ToggleSegmentButton
import com.theveloper.pixelplay.presentation.components.newlook.PageMenuItem
import com.theveloper.pixelplay.presentation.components.newlook.RowButton
import com.theveloper.pixelplay.presentation.components.newlook.SheetRow
import com.theveloper.pixelplay.presentation.screens.SettingsItem
import com.theveloper.pixelplay.presentation.screens.SwitchSettingItem
import com.theveloper.pixelplay.presentation.screens.ThemeSelectorItem
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Rows and buttons that are not the new look's own buttons: a tap moves the icon in them, composes nothing for it, and lets it rest. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class IconPlacesTest {

    @get:Rule
    val compose = createComposeRule()

    @Test fun `a row of the settings`() = moves {
        SettingsItem("Lyrics", "How they look", leadingIcon = { Icon(movingIcon(R.drawable.player_lyrics_24), null) }) { }
    }

    @Test fun `a switch in the settings`() = moves(onSwitch = true) {
        SwitchSettingItem("Shuffle", "Keep it on", false, {}, leadingIcon = { Icon(movingIcon(R.drawable.symbol_shuffle_24), null) })
    }

    @Test fun `a choice in the settings`() = moves {
        ThemeSelectorItem("Library", "Tabs", mapOf("a" to "Tabs"), "a", {}, leadingIcon = { Icon(movingIcon(R.drawable.symbol_library_music_24), null) }, lockedNote = null)
    }

    @Test fun `a menu`() = moves { PageMenuItem(R.drawable.symbol_playlist_add_24, "New playlist") { } }
    @Test fun `a sheet`() = moves { SheetRow(R.drawable.player_queue_music_24, "Add to queue", {}) }
    @Test fun `a button in a list`() = moves { RowButton(R.drawable.symbol_add_24, "Keep", { Color.White }) { } }
    @Test fun `a switch in the menu of the lyrics`() = moves {
        Box(Modifier.height(56.dp).width(120.dp)) {
            ToggleSegmentButton(Modifier, false, activeColor = MaterialTheme.colorScheme.primary, onClick = {}, iconId = R.drawable.symbol_repeat_24, contentDesc = "Repeat")
        }
    }

    @OptIn(InternalComposeTracingApi::class)
    private fun moves(onSwitch: Boolean = false, place: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PixelPlayTheme(darkTheme = true) {
                // Without the ripple, which changes the pixels too.
                CompositionLocalProvider(LocalRippleConfiguration provides null, LocalMaterialTheme provides MaterialTheme.colorScheme) {
                    Column(Modifier.testTag("place").background(MaterialTheme.colorScheme.surface).padding(8.dp)) { place() }
                }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        val rest = picture()
        val target = if (onSwitch) compose.onNode(isToggleable()) else compose.onNodeWithTag("place")
        target.performTouchInput { click(if (onSwitch) center else Offset(32.dp.toPx(), centerY)) }
        // A sheet that opens over it has its own frames.
        compose.mainClock.advanceTimeBy(160)
        val composed = ArrayList<String>()
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                if (info.startsWith("com.theveloper") && "icon" in info.lowercase()) composed += info
            }

            override fun traceEventEnd() = Unit
            override fun isTraceInProgress() = true
        })
        val one = picture()
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        val two = picture()
        Composer.setTracer(null)
        assertNotEquals("it moves", one, two)
        assertEquals("composed for it", emptyList<String>(), composed)
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals("it is what it was", rest, picture())
    }

    /** Where the icon stands. */
    private fun picture(): List<Int> {
        val pixels = compose.onNodeWithTag("place").captureToImage().toPixelMap()
        return (0 until minOf(pixels.width, 128)).flatMap { x -> (0 until pixels.height).map { y -> pixels[x, y].toArgb() } }
    }
}

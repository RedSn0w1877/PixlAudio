package com.theveloper.pixelplay.presentation.screens.settings

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.settings.SettingsPage
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.model.SettingsCategory
import com.theveloper.pixelplay.presentation.screens.SettingsSubsection
import com.theveloper.pixelplay.presentation.screens.SliderSettingsItem
import com.theveloper.pixelplay.presentation.screens.SwitchSettingItem
import com.theveloper.pixelplay.presentation.screens.ThemeSelectorItem
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The settings on the 390 x 844 screen of the approved picture (`pictures/settings-round-1.jpg`). The PNGs land in
 * `app/build/outputs/roborazzi/new-settings/`; they are looked at, not compared.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class SettingsPageTest {
    @get:Rule
    val compose = createComposeRule()
    private val covers = PlayerPageCovers()

    @Before
    fun paint() = covers.install()

    private val home = SettingsHomeContent(
        name = "Mia",
        lines = mapOf(
            SettingsCategory.PLAYBACK to "Crossfade 6 s, Studio Pro", SettingsCategory.APPEARANCE to "Dark", SettingsCategory.LIBRARY to "4.2 GB on this phone",
            SettingsCategory.BEHAVIOR to "Vibration on", SettingsCategory.ABOUT to "Version 0.7.6",
        ),
    )

    private fun show(title: String, dark: Boolean, coverId: String? = "l-g2", rows: LazyListScope.() -> Unit) {
        compose.setContent {
            PixelPlayTheme(darkTheme = dark) {
                val schemes = { uri: String -> covers.schemes(queueSong(uri.substringAfterLast('/'))).vivid }
                SettingsPage(title, rememberCoverPage(coverId?.let(::cover), peek = schemes, make = { schemes(it) }), onBack = {}, rows = rows)
            }
        }
        compose.waitForIdle()
    }

    private fun capture(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/new-settings/$name.png")
    private fun to(words: String) = compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(words))

    private fun pictures(name: String, dark: Boolean, coverId: String? = "l-g2") {
        show("Settings", dark, coverId) { settingsHome(home, dark, {}, {}, {}, {}) }
        capture("top-$name")
        to("Developer mode")
        capture("end-$name")
    }

    /** Every row that there can be, down to the last one. */
    @Test
    fun `developer mode brings its rows to the end of the page`() {
        show("Settings", true) { settingsHome(home.copy(developerMode = true, offersPlus = true), true, {}, {}, {}, {}) }
        to("Developer mode")
        compose.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp() }
        compose.waitForIdle()
        capture("end-developer-dark")
        val ids = SettingsCategory.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun `the first page, dark`() = pictures("dark", true)
    @Test fun `the first page, light`() = pictures("light", false)
    @Test fun `without a song, dark`() = pictures("plain-dark", true, null)
    @Test fun `without a song, light`() = pictures("plain-light", false, null)

    @Test fun `a page of settings, dark`() = settings(true)
    @Test fun `a page of settings, light`() = settings(false)

    private var shuffle by mutableStateOf(true)
    private var quality by mutableStateOf("SP")
    private var fade by mutableStateOf("true")

    private fun settings(dark: Boolean) {
        showPlayback(dark)
        capture("playback-" + if (dark) "dark" else "light")
    }

    private fun showPlayback(dark: Boolean) = show("Playback", dark) {
        item {
            Column {
                SettingsSubsection("Between songs") {
                    ThemeSelectorItem("Crossfade", "One song flows into the next", mapOf("true" to "Enabled", "false" to "Disabled"), fade, { fade = it }, { Icon(Icons.Rounded.Check, null) })
                    SliderSettingsItem("Crossfade duration", 6000f, 1000f..12000f, 10, {}, valueText = { "6 s" })
                    SwitchSettingItem("Persistent shuffle", "Remember it after closing the app", shuffle, { shuffle = it }, { Icon(Icons.Rounded.Check, null) })
                }
            }
        }
        item {
            Column {
                SettingsSubsection("Sound") {
                    ThemeSelectorItem(
                        "Audio quality", "Higher quality sounds better and uses more mobile data.",
                        linkedMapOf("L" to "Low", "M" to "Medium", "H" to "High", "P" to "Pro", "SP" to "Studio Pro"), quality, { quality = it }, { Icon(Icons.Rounded.Check, null) },
                    )
                    ThemeSelectorItem(
                        "Player background", "What moves behind the cover",
                        mapOf("a" to "Blended cover, slow", "b" to "Aurora in the colours of the cover", "c" to "Nothing"), "b", {}, { Icon(Icons.Rounded.Check, null) },
                    )
                }
            }
        }
    }

    @Test
    fun `a row is its switch, and two answers that mean on and off are one`() {
        showPlayback(dark = true)
        compose.onNode(hasText("Persistent shuffle")).assertHeightIsAtLeast(64.dp).assertIsOn().performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Persistent shuffle")).assertIsOff()
        compose.onNode(hasText("Crossfade") and hasText("One song flows into the next")).assertIsOn().performClick()
        compose.waitForIdle()
        assertEquals("false", fade)
    }

    @Test
    fun `short answers are one touch away`() {
        showPlayback(dark = true)
        compose.onNode(hasText("Studio Pro")).assertIsSelected()
        compose.onNode(hasText("High")).performClick()
        compose.waitForIdle()
        assertEquals("H", quality)
        compose.onNode(hasText("High")).assertIsSelected()
        // Too many letters to stand side by side: the row says what is chosen.
        compose.onNode(hasText("Aurora in the colours of the cover")).assertExists()
    }

    @Test
    fun `every row opens its page`() {
        val opened = mutableListOf<SettingsCategory>()
        show("Settings", true) { settingsHome(home, true, {}, {}, { opened += it }, {}) }
        for (category in SettingsGroup.entries.flatMap { it.rows }) {
            val name = org.robolectric.RuntimeEnvironment.getApplication().getString(category.titleRes)
            to(name)
            compose.onNode(hasText(name) and hasClickAction()).performClick()
        }
        assertEquals(SettingsGroup.entries.flatMap { it.rows }, opened)
    }
}

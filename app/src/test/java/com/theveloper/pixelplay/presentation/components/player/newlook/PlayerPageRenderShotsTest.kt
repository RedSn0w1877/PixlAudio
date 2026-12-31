package com.theveloper.pixelplay.presentation.components.player.newlook

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of the new player's page: the same composables the app shows, laid out by the same code,
 * on the 390 x 844 screen of the approved picture (`pictures/player-round-4-dark-and-light.jpg`), so
 * the two can be put side by side. The colours come from the cover the way the app gets them.
 *
 * The PNGs land in `app/build/outputs/roborazzi/new-player/`; they are looked at, not compared. The
 * covers are painted. To see real ones, put `s1.jpg` .. `s5.jpg` into `app/build/shot-covers/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class PlayerPageRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()

    @Before
    fun paintCovers() = covers.install()

    @Test fun `short name, dark`() = still("kill-bill-dark", KILL_BILL, dark = true)
    @Test fun `short name, light`() = still("kill-bill-light", KILL_BILL, dark = false)
    @Test fun `middle name, dark`() = still("borderline-dark", BORDERLINE, dark = true)
    @Test fun `middle name, light`() = still("borderline-light", BORDERLINE, dark = false)
    @Test fun `long name, dark`() = still("feels-like-dark", FEELS_LIKE, dark = true)
    @Test fun `long name, light`() = still("feels-like-light", FEELS_LIKE, dark = false)
    @Test fun `bright cover, dark`() = still("earfquake-dark", EARFQUAKE, dark = true)
    @Test fun `bright cover, light`() = still("earfquake-light", EARFQUAKE, dark = false)
    @Test fun `black cover, light`() = still("my-eyes-light", MY_EYES, dark = false)
    @Test fun `with the quality text`() = still("quality-text-dark", BORDERLINE, dark = true) { badge = "High • 48 kHz" }
    @Test fun `not liked`() = still("not-liked-light", BORDERLINE, dark = false) { liked = false }
    @Test fun `paused, dark`() = still("paused-dark", KILL_BILL, dark = true) { playing = false }
    @Test fun `paused, light`() = still("paused-light", BORDERLINE, dark = false) { playing = false }
    @Test fun `while it opens`() = still("placeholders-dark", FEELS_LIKE, dark = true) { waiting = true }
    @Test fun `song that keeps loading`() = still("loading-light", KILL_BILL, dark = false) { loading = true }

    @Test
    fun `next is pressed`() {
        val stage = PlayerPageStage(KILL_BILL)
        show(stage, dark = true)
        compose.onNodeWithContentDescription("Next track").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(180)
        capture("next-pressed-dark")
    }

    @Test
    fun `play is pressed`() {
        val stage = PlayerPageStage(BORDERLINE)
        show(stage, dark = false)
        compose.onNodeWithContentDescription("Pause").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(180)
        capture("play-pressed-light")
    }

    @Test fun `the roll to the next song, dark`() = roll("roll-next-dark", KILL_BILL, BORDERLINE, dark = true)
    @Test fun `the roll to the next song, light`() = roll("roll-next-light", KILL_BILL, BORDERLINE, dark = false)
    @Test fun `the roll back to the previous song, dark`() = roll("roll-back-dark", FEELS_LIKE, EARFQUAKE, dark = true)
    @Test fun `the roll back to the previous song, light`() = roll("roll-back-light", BORDERLINE, KILL_BILL, dark = false)

    @Test
    @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, dark`() = still("landscape-dark", KILL_BILL, dark = true) { landscape = true }

    @Test
    @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side with two lines, light`() = still("landscape-two-lines-light", FEELS_LIKE, dark = false) { landscape = true }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun `tablet, upright`() = still("tablet-light", BORDERLINE, dark = false)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun `tablet, on its side`() = still("tablet-landscape-dark", BORDERLINE, dark = true) { landscape = true }

    @Test fun `shuffle, repeat and timer, dark`() = modes("queue-and-menu-modes-dark", dark = true)
    @Test fun `shuffle, repeat and timer, light`() = modes("queue-and-menu-modes-light", dark = false)

    /** The group at the top of the queue in three states, and the pair in the song's menu in two. */
    private fun modes(name: String, dark: Boolean) {
        val pair = covers.schemes(Songs[BORDERLINE])
        compose.setContent {
            PixelPlayTheme(darkTheme = dark, colorSchemePairOverride = pair) {
                Column(
                    Modifier.width(390.dp).background(MaterialTheme.colorScheme.surfaceContainer).testTag("player").padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PlayerQueueModes(false, false, Player.REPEAT_MODE_OFF, false, {}, {}, {})
                    PlayerQueueModes(true, false, Player.REPEAT_MODE_ALL, false, {}, {}, {})
                    PlayerQueueModes(false, false, Player.REPEAT_MODE_ONE, true, {}, {}, {})
                    PlayerMenuModes(false, false, Player.REPEAT_MODE_OFF, {}, {})
                    PlayerMenuModes(true, false, Player.REPEAT_MODE_ONE, {}, {})
                }
            }
        }
        compose.waitForIdle()
        capture(name)
    }

    private fun still(name: String, index: Int, dark: Boolean, set: PlayerPageStage.() -> Unit = {}) {
        show(PlayerPageStage(index).apply(set), dark)
        capture(name)
    }

    /** Five moments of one change, counted from the tap. */
    private fun roll(name: String, from: Int, to: Int, dark: Boolean) {
        val stage = PlayerPageStage(from)
        show(stage, dark)
        stage.index = to
        var shownAt = 0L
        for ((i, at) in longArrayOf(96, 176, 256, 368, 560).withIndex()) {
            compose.mainClock.advanceTimeBy(at - shownAt)
            shownAt = at
            capture("$name-${i + 1}")
        }
    }

    private fun show(stage: PlayerPageStage, dark: Boolean) {
        compose.mainClock.autoAdvance = false
        compose.setContent { stage.Page(dark, covers::schemes) }
        // Everything that starts (covers, the wave) comes to rest or into its rhythm.
        repeat(8) { compose.mainClock.advanceTimeBy(200) }
    }

    private fun capture(name: String) {
        compose.onNodeWithTag("player").captureRoboImage("build/outputs/roborazzi/new-player/$name.png")
    }
}

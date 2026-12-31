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
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.data.preferences.PlayerAmbientStyle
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
 * on the 390 x 844 screen of the approved picture (`pictures/colour-turned-up-1-player-home-artists.jpg`),
 * so the two can be put side by side. The colours come from the cover the way the app gets them.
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
    @Test fun `very short name, dark`() = still("505-dark", FIVE_O_FIVE, dark = true)
    @Test fun `very short name, light`() = still("505-light", FIVE_O_FIVE, dark = false)
    @Test fun `three thin letters, dark`() = still("ivy-dark", IVY, dark = true)
    @Test fun `three thin letters, light`() = still("ivy-light", IVY, dark = false)
    @Test fun `from a very short name to a long one`() = roll("roll-short-long-light", FIVE_O_FIVE, KILL_BILL, dark = false)
    @Test fun `from two lines to a very short name`() = roll("roll-long-short-dark", FEELS_LIKE, IVY, dark = true)

    @Test @Config(qualifiers = "ar-ldrtl-w390dp-h844dp-xxhdpi")
    fun `very short name, right to left`() = still("505-rtl-light", FIVE_O_FIVE, dark = false)

    @Test fun `middle name, dark`() = still("borderline-dark", BORDERLINE, dark = true)
    @Test fun `middle name, light`() = still("borderline-light", BORDERLINE, dark = false)
    @Test fun `long name, dark`() = still("feels-like-dark", FEELS_LIKE, dark = true)
    @Test fun `long name, light`() = still("feels-like-light", FEELS_LIKE, dark = false)
    @Test fun `bright cover, dark`() = still("earfquake-dark", EARFQUAKE, dark = true)
    @Test fun `bright cover, light`() = still("earfquake-light", EARFQUAKE, dark = false)
    @Test fun `black cover, light`() = still("my-eyes-light", MY_EYES, dark = false)
    @Test fun `white cover, light`() = still("white-cover-light", WHITE_COVER, dark = false)
    @Test fun `white cover, dark`() = still("white-cover-dark", WHITE_COVER, dark = true)
    @Test fun `no cover, light`() = still("no-cover-light", NO_COVER, dark = false)
    @Test fun `no cover, dark`() = still("no-cover-dark", NO_COVER, dark = true)
    @Test fun `high contrast text, dark`() = still("high-contrast-dark", BORDERLINE, dark = true) { highContrastText = true }
    @Test fun `high contrast text, light`() = still("high-contrast-light", BORDERLINE, dark = false) { highContrastText = true }
    @Test fun `with the quality text`() = still("quality-text-dark", BORDERLINE, dark = true) { badge = "High • 48 kHz" }
    @Test fun `not liked`() = still("not-liked-light", BORDERLINE, dark = false) { liked = false }
    @Test fun `paused, dark`() = still("paused-dark", KILL_BILL, dark = true) { playing = false }
    @Test fun `paused, light`() = still("paused-light", BORDERLINE, dark = false) { playing = false }
    @Test fun `while it opens`() = still("placeholders-dark", FEELS_LIKE, dark = true) { waiting = true }
    @Test fun `song that keeps loading`() = still("loading-light", KILL_BILL, dark = false) { loading = true }

    @Test
    fun `more names than fit run by`() {
        show(PlayerPageStage(WHITE_COVER), dark = true)
        // Two seconds of rest, then 25 dp a second.
        repeat(4) { compose.mainClock.advanceTimeBy(1_000) }
        capture("long-artist-running-dark")
    }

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

    /** What a tap does to the icons: the skip, the lyrics, the queue, the heart, one after the other. */
    @Test fun `the icons move, light`() = icons("icons-light", FIVE_O_FIVE, dark = false)
    @Test fun `the icons move, dark`() = icons("icons-dark", IVY, dark = true)

    private fun icons(name: String, index: Int, dark: Boolean) {
        val stage = PlayerPageStage(index).apply {
            liked = false
            playing = false
        }
        stage.actions = PlayerPageActions({}, {}, {}, {}, { stage.liked = !stage.liked }, {}, {}, { stage.playing = !stage.playing }, {}, {})
        show(stage, dark)
        for (button in listOf("Next track", "Open Queue", "Sound", "Playing on this phone", "Favorite", "Play")) {
            compose.onNodeWithContentDescription(button).performTouchInput { click(center) }
        }
        compose.onNodeWithText("Lyrics").performTouchInput { click(center) }
        var at = 0L
        for ((i, ms) in longArrayOf(96, 176, 288, 448, 1_200).withIndex()) {
            compose.mainClock.advanceTimeBy(ms - at)
            at = ms
            capture("$name-${i + 1}")
        }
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

    /** The backgrounds of the settings. Without sound the waveform lies flat. */
    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, blended cover`() = background("landscape-blended-dark", FEELS_LIKE, PlayerAmbientStyle.BLENDED_COVER, dark = true)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, flowing gradient, dark`() = background("landscape-gradient-dark", BORDERLINE, PlayerAmbientStyle.FLOWING_GRADIENT, dark = true)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, flowing gradient, light`() = background("landscape-gradient-light", KILL_BILL, PlayerAmbientStyle.FLOWING_GRADIENT, dark = false)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, mesh`() = background("landscape-mesh-dark", EARFQUAKE, PlayerAmbientStyle.LOW_POLY_MESH, dark = true)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, waveform`() = background("landscape-waveform-dark", KILL_BILL, PlayerAmbientStyle.AUDIO_WAVEFORM, dark = true)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, flowing gradient, a bright cover, light`() = background("landscape-gradient-pink-light", EARFQUAKE, PlayerAmbientStyle.FLOWING_GRADIENT, dark = false)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, flowing gradient, many colours, light`() = background("landscape-gradient-park-light", FEELS_LIKE, PlayerAmbientStyle.FLOWING_GRADIENT, dark = false)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, flowing gradient, blue, dark`() = background("landscape-gradient-blue-dark", KILL_BILL, PlayerAmbientStyle.FLOWING_GRADIENT, dark = true)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, flowing gradient, high contrast text, light`() =
        background("landscape-gradient-plain-light", BORDERLINE, PlayerAmbientStyle.FLOWING_GRADIENT, dark = false) { highContrastText = true }

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, flowing gradient, high contrast text, dark`() =
        background("landscape-gradient-plain-dark", BORDERLINE, PlayerAmbientStyle.FLOWING_GRADIENT, dark = true) { highContrastText = true }

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, mesh, light`() = background("landscape-mesh-light", KILL_BILL, PlayerAmbientStyle.LOW_POLY_MESH, dark = false)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, blended cover, light`() = background("landscape-blended-light", BORDERLINE, PlayerAmbientStyle.BLENDED_COVER, dark = false)

    private fun background(name: String, index: Int, style: PlayerAmbientStyle, dark: Boolean, set: PlayerPageStage.() -> Unit = {}) =
        still(name, index, dark) {
            landscape = true
            background = style
            set()
        }

    /** The second skip comes 128 ms after the first. */
    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, two quick skips, light`() {
        val stage = PlayerPageStage(KILL_BILL).apply {
            landscape = true
            carousel = false
        }
        show(stage, dark = false)
        stage.index = BORDERLINE
        compose.mainClock.advanceTimeBy(128)
        capture("landscape-two-skips-light-1")
        stage.index = EARFQUAKE
        for (i in 2..6) {
            compose.mainClock.advanceTimeBy(if (i == 2) 16 else 112)
            capture("landscape-two-skips-light-$i")
        }
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun `tablet, upright`() = still("tablet-light", BORDERLINE, dark = false)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun `tablet, on its side`() = still("tablet-landscape-dark", BORDERLINE, dark = true) { landscape = true }

    @Test fun `shuffle and repeat in the menu, dark`() = modes("menu-modes-dark", dark = true)
    @Test fun `shuffle and repeat in the menu, light`() = modes("menu-modes-light", dark = false)

    /** The pair in the song's menu in two states. The queue's switches are in QueuePageRenderShotsTest. */
    private fun modes(name: String, dark: Boolean) {
        val pair = covers.schemes(Songs[BORDERLINE]).vivid
        compose.setContent {
            PixelPlayTheme(darkTheme = dark, colorSchemePairOverride = pair) {
                Column(
                    Modifier.width(390.dp).background(MaterialTheme.colorScheme.surfaceContainer).testTag("player").padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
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

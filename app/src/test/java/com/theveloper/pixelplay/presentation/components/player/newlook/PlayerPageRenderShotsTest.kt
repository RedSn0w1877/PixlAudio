package com.theveloper.pixelplay.presentation.components.player.newlook

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.data.preferences.PlayerAmbientStyle
import com.theveloper.pixelplay.presentation.components.LocalMaterialTheme
import com.theveloper.pixelplay.presentation.components.MiniPlayerContentInternal
import com.theveloper.pixelplay.presentation.components.QueuePlaylistSongItem
import com.theveloper.pixelplay.presentation.components.scoped.SheetSchemes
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

    @Test fun `shuffle, repeat and timer, dark`() = modes("queue-and-menu-modes-dark", dark = true)
    @Test fun `shuffle, repeat and timer, light`() = modes("queue-and-menu-modes-light", dark = false)

    /** The group at the top of the queue in three states, and the pair in the song's menu in two. */
    private fun modes(name: String, dark: Boolean) {
        val pair = covers.schemes(Songs[BORDERLINE]).vivid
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

    @Test fun `rows of the queue with their reason line, light`() = queueRows("queue-reason-line-light", dark = false)
    @Test fun `rows of the queue with their reason line, dark`() = queueRows("queue-reason-line-dark", dark = true)

    /** Today's queue rows, the playing song and a suggestion, in the colours of three songs. */
    private fun queueRows(name: String, dark: Boolean) {
        // The bars of the playing song never stand still.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Column(Modifier.width(390.dp).testTag("player")) {
                for (index in listOf(KILL_BILL, MY_EYES, FEELS_LIKE)) {
                    val pair = covers.schemes(Songs[index]).vivid
                    PixelPlayTheme(darkTheme = dark, colorSchemePairOverride = pair) {
                        Column(
                            Modifier.background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            for (playing in listOf(true, false)) QueuePlaylistSongItem(
                                onClick = {}, song = Songs[index], isCurrentSong = playing, isPlaying = true.takeIf { playing },
                                isDragging = false, onRemoveClick = {}, dragHandle = {}, isReorderModeEnabled = true,
                                onMoreOptionsClick = {}, isDragHandleVisible = true, isRemoveButtonVisible = false, isFromPlaylist = true,
                                whyLine = "Because you played Borderline".takeIf { !playing },
                                groupedShape = RoundedCornerShape(12.dp),
                            )
                        }
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        capture(name)
    }

    @Test fun `mini player, dark`() = mini("mini-player-dark", dark = true)
    @Test fun `mini player, light`() = mini("mini-player-light", dark = false)

    /** The mini player of three songs, in the colours it takes from them. */
    private fun mini(name: String, dark: Boolean) {
        compose.setContent {
            PixelPlayTheme(darkTheme = dark) {
                Column(
                    Modifier.width(390.dp).background(MaterialTheme.colorScheme.surface).testTag("player").padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    for (index in listOf(KILL_BILL, BORDERLINE, FEELS_LIKE)) {
                        val scheme = SheetSchemes.of(covers.schemes(Songs[index]), dark, highContrastText = false).player
                        CompositionLocalProvider(LocalMaterialTheme provides scheme) {
                            Box(Modifier.background(scheme.primaryContainer, RoundedCornerShape(32.dp))) {
                                MiniPlayerContentInternal(
                                    song = Songs[index], isPlaying = true, isCastConnecting = false, isPreparingPlayback = false,
                                    onPlayPause = { }, onPrevious = { }, onNext = { }, canScroll = false, progressProvider = { 0.39f },
                                )
                            }
                        }
                    }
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

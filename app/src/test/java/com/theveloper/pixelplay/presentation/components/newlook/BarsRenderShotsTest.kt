package com.theveloper.pixelplay.presentation.components.newlook

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.data.preferences.NavBarStyle
import com.theveloper.pixelplay.presentation.components.DismissUndoBar
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.viewmodel.PillNews
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of the menu bar and the mini player on the 390 x 844 screen of the approved ones: Home in
 * `pictures/colour-turned-up-1-player-home-artists.jpg`, the Library in `colour-turned-up-2-albums-library.jpg`.
 * They are looked at, not compared, and land in `app/build/outputs/roborazzi/new-bars/`. The covers are
 * painted. To see real ones, put `l-g5.jpg`, `l-g2.jpg`, `s2.jpg` .. into `app/build/shot-covers/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class BarsRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()
    private val stage = BarsStage()

    @Before
    fun paintCovers() = covers.install()

    @Test fun `on Home, dark`() = still("home-dark", true, HOME) { route = Screen.Home.route }
    @Test fun `on Home, light`() = still("home-light", false, HOME) { route = Screen.Home.route }
    @Test fun `in the Library, dark`() = still("library-dark", true, LIBRARY)
    @Test fun `in the Library, light`() = still("library-light", false, LIBRARY)

    @Test fun `on a page in the app's own colours, dark`() = still("plain-dark", true, null) { route = Screen.Home.route }
    @Test fun `on a page in the app's own colours, light`() = still("plain-light", false, null) { route = Screen.Home.route }
    @Test fun `high contrast text, dark`() = still("high-contrast-dark", true, HOME, highContrastText = true)
    @Test fun `high contrast text, light`() = still("high-contrast-light", false, HOME, highContrastText = true)

    @Test fun `paused, dark`() = still("paused-dark", true, HOME) { playing = false }
    @Test fun `paused, light`() = still("paused-light", false, LIBRARY) { playing = false }
    @Test fun `another device plays, dark`() = still("device-dark", true, LIBRARY) { device = "Living room speaker" }
    @Test fun `it connects, light`() = still("connecting-light", false, HOME) { connecting = true }
    @Test fun `it still loads, dark`() = still("preparing-dark", true, HOME) { preparing = true }
    @Test fun `nothing has been played yet, light`() = still("no-song-light", false, HOME) { song = null }
    @Test fun `a song without a cover, light`() = still("no-cover-light", false, LIBRARY) { song = queueSong("x", "Voice memo", "Me").copy(albumArtUriString = null) }

    @Test fun `long names, light`() = still("long-light", false, HOME) { song = LongNames }

    @Test
    fun `long names pass by, dark`() {
        stage.song = LongNames
        stage.runs = true
        show(true, LIBRARY)
        compose.mainClock.advanceTimeBy(2_500)
        capture("long-running-dark")
    }

    @Test fun `only icons, dark`() = still("compact-dark", true, LIBRARY) { compact = true }
    @Test fun `across the whole screen, light`() = still("full-width-light", false, LIBRARY) { style = NavBarStyle.FULL_WIDTH; corner = 24 }
    @Test fun `across the whole screen, dark`() = still("full-width-dark", true, HOME) { style = NavBarStyle.FULL_WIDTH; corner = 24 }
    @Test fun `corners of 12, dark`() = still("corners-dark", true, HOME) { corner = 12 }
    @Test fun `three buttons, light`() = still("three-buttons-light", false, HOME) { inset = 48.dp }
    @Test fun `on Search, dark`() = still("search-dark", true, LIBRARY) { route = Screen.Search.route }
    @Test fun `on Search, light`() = still("search-light", false, LIBRARY) { route = Screen.Search.route }

    @Test
    fun `play is pressed`() {
        show(false, HOME)
        compose.onNodeWithContentDescription("Pause").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(180)
        capture("pressed-light")
    }

    /** The front end of the pill runs ahead, the other one follows. */
    @Test
    fun `the pill travels`() {
        stage.route = Screen.Home.route
        show(true, LIBRARY)
        compose.onNodeWithContentDescription("Library").performClick()
        moments("travel-dark", 48, 96, 160, 240, 400)
    }

    @Test
    fun `the pill goes and the search button fills`() {
        show(true, LIBRARY)
        compose.onNodeWithContentDescription("Search").performClick()
        moments("to-search-dark", 48, 96, 160, 240, 400)
    }

    /** The list goes up: the menu curls up, the mini player drops beside it. */
    @Test fun `curls up, dark`() = curl("curl-dark", true, LIBRARY)
    @Test fun `curls up, light`() = curl("curl-light", false, HOME) { route = Screen.Home.route }
    @Test fun `curls up on Search, dark`() = curl("curl-search-dark", true, LIBRARY) { route = Screen.Search.route }
    @Test fun `curls up in the compact bar`() = curl("curl-compact-dark", true, LIBRARY) { compact = true }
    @Test fun `curls up on the band`() = curl("curl-full-width-light", false, LIBRARY) { style = NavBarStyle.FULL_WIDTH; corner = 24 }

    @Test @Config(qualifiers = "ar-ldrtl-w390dp-h844dp-xxhdpi")
    fun `curls up from right to left`() = curl("curl-rtl-dark", true, LIBRARY)

    private fun curl(name: String, dark: Boolean, cover: String, set: BarsStage.() -> Unit = {}) {
        stage.set()
        show(dark, cover)
        compose.onNodeWithTag("songs").performTouchInput { swipe(Offset(centerX, 600f.dp.toPx()), Offset(centerX, 420f.dp.toPx()), 120) }
        moments(name, 32, 80, 130, 200, 900)
        compose.runOnIdle { stage.news = PillNews.Saving(4, 12) }
        repeat(8) { compose.mainClock.advanceTimeBy(100) }
        capture("$name-6")
    }

    @Test fun `the pill says things, dark`() = says("pill-dark", true, HOME)
    @Test fun `the pill says things, light`() = says("pill-light", false, LIBRARY)

    private fun says(name: String, dark: Boolean, cover: String) {
        stage.route = Screen.Home.route
        show(dark, cover)
        val all = listOf(PillNews.Mixing, PillNews.Mixed(50), PillNews.Saving(4, 12), PillNews.Saved(12, 12), PillNews.Asks("Mia", 1), PillNews.TakingVoice(43))
        for ((i, news) in all.withIndex()) {
            compose.runOnIdle { stage.news = news }
            repeat(10) { compose.mainClock.advanceTimeBy(100) }
            capture("$name-${i + 1}")
        }
    }

    /** It was swiped away: Undo stands where it was. */
    @Test fun `undo, dark`() = undo("undo-dark", true, LIBRARY)
    @Test fun `undo, light`() = undo("undo-light", false, HOME)

    private fun undo(name: String, dark: Boolean, cover: String) {
        val schemes = covers.schemes(queueSong(cover.substringAfterLast('/'))).vivid!!
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PixelPlayTheme(darkTheme = dark) {
                val page = rememberCoverPage(cover, peek = { schemes }, make = { schemes })
                Box(Modifier.fillMaxSize().testTag("bars")) {
                    PageGroundFill(page.ground, Modifier.matchParentSize())
                    with(stage.apply { song = null }) { Bars(page.colors) }
                    DismissUndoBar(page.colors, {}, {}, 4_000, Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 100.dp))
                    SystemBars(page.colors.target.onSurface)
                }
            }
        }
        repeat(8) { compose.mainClock.advanceTimeBy(200) }
        capture(name)
    }

    @Test @Config(qualifiers = "de-w360dp-h780dp-xxhdpi")
    fun `narrow and German`() = still("german-dark", true, LIBRARY)

    @Test @Config(fontScale = 1.6f)
    fun `large text`() = still("large-text-light", false, LIBRARY)

    @Test @Config(fontScale = 2f, qualifiers = "de-w360dp-h780dp-xxhdpi")
    fun `the largest text, narrow and German`() = still("largest-text-german-dark", true, HOME)

    @Test @Config(qualifiers = "ar-ldrtl-w390dp-h844dp-xxhdpi")
    fun `right to left`() = still("rtl-light", false, HOME)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side`() = still("landscape-dark", true, LIBRARY)

    @Test @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun `tablet`() = still("tablet-light", false, HOME)

    private fun still(name: String, dark: Boolean, cover: String?, highContrastText: Boolean = false, set: BarsStage.() -> Unit = {}) {
        stage.set()
        show(dark, cover, highContrastText)
        capture(name)
    }

    private fun show(dark: Boolean, cover: String?, highContrastText: Boolean = false) = on {
        BarsPage(stage, dark, cover, covers, highContrastText)
    }

    private fun on(content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { content() }
        repeat(8) { compose.mainClock.advanceTimeBy(200) }
    }

    /** Counted from the tap. */
    private fun moments(name: String, vararg times: Long) {
        compose.waitForIdle()
        // A frame until the first step: the clock of the movement starts with it.
        var at = -16L
        for ((i, ms) in times.withIndex()) {
            compose.mainClock.advanceTimeBy(ms - at)
            at = ms
            capture("$name-${i + 1}")
        }
    }

    private fun capture(name: String) {
        compose.onNodeWithTag("bars").captureRoboImage("build/outputs/roborazzi/new-bars/$name.png")
    }

    private companion object {
        const val HOME = "https://covers.test/l-g5"
        const val LIBRARY = "https://covers.test/l-g2"
        val LongNames = queueSong("s3", "Feels Like We Only Go Backwards", "Tame Impala, Someone Else & Another One Who Sings")
    }
}

package com.theveloper.pixelplay.presentation.components.newlook

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.player.newlook.PageScheme
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.viewmodel.PillNews
import com.theveloper.pixelplay.ui.theme.DarkColorScheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the menu bar and the mini player do, and what they do not do while a song plays. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-mdpi")
class BarsTest {

    @get:Rule
    val compose = createComposeRule()

    private val stage = BarsStage()

    /** The names of all functions that were composed while [run] ran. */
    @OptIn(InternalComposeTracingApi::class)
    private fun composedBy(run: () -> Unit): List<String> {
        val names = mutableListOf<String>()
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                names += info
            }

            override fun traceEventEnd() = Unit
            override fun isTraceInProgress() = true
        })
        try {
            run()
        } finally {
            Composer.setTracer(null)
        }
        return names
    }

    @OptIn(InternalComposeTracingApi::class)
    @After
    fun stopTracing() = Composer.setTracer(null)

    private fun show(set: BarsStage.() -> Unit = {}) {
        stage.set()
        compose.setContent {
            val colors = remember { PageColors(PageScheme(DarkColorScheme), dark = true) }
            Box(Modifier.fillMaxSize()) {
                with(stage) { Bars(colors) }
            }
        }
        compose.waitForIdle()
    }

    /** For a stopped clock: what was changed is composed, laid out and there. */
    private fun settle() = repeat(3) {
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
    }

    private fun named(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction())
    private fun assertPlace(name: String, left: Dp, top: Dp, right: Dp, bottom: Dp) {
        val at = named(name).getUnclippedBoundsInRoot()
        for ((was, is_) in listOf(left to at.left, top to at.top, right to at.right, bottom to at.bottom)) {
            assertTrue("$name is at $at", abs((was - is_).value) <= 1f)
        }
    }

    @Test
    fun `everything stands where the approved picture has it`() {
        show()
        // 390 x 844: from the source of the picture, in dp.
        assertPlace("Pause", 256.dp, 686.dp, 312.dp, 734.dp)
        assertPlace("Next track", 316.dp, 686.dp, 364.dp, 734.dp)
        assertPlace("Search", 310.dp, 754.dp, 374.dp, 818.dp)
        val title = compose.onNodeWithText("Borderline", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("The title is at $title", abs(title.left.value - 86f) <= 1f && abs(title.top.value - 689f) <= 1f)
        val artist = compose.onNodeWithText("Tame Impala", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("The artist is at $artist", abs(artist.top.value - 711f) <= 1f)
    }

    @Test
    fun `the tabs open their pages and say which one is open`() {
        show { route = Screen.Home.route }
        named("Home").assertIsSelected()
        named("Library").performClick()
        compose.waitForIdle()
        assertEquals(listOf("open library"), stage.done)
        named("Library").assertIsSelected()
        assertEquals(Role.Tab, named("Library").fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role))
        // The page that is open already is not opened again.
        named("Library").performClick()
        assertEquals(1, stage.done.size)
    }

    /** From an album the tab goes back to the page it belongs to, and stays chosen meanwhile. */
    @Test
    fun `the tab of a page above it leads back`() {
        show()
        stage.route = Screen.AlbumDetail.route
        compose.waitForIdle()
        named("Library").assertIsSelected()
        named("Library").performClick()
        assertEquals(listOf("open library"), stage.done)
    }

    /** The field is on the page. The button opens it, and on its own page it asks for the keyboard. */
    @Test
    fun `search opens its page, and a second tap begins to type`() {
        show()
        named("Search").performClick()
        compose.waitForIdle()
        named("Search").assertIsSelected()
        named("Library").assertIsNotSelected()
        named("Home").assertIsNotSelected()
        named("Search").performClick()
        assertEquals(listOf("open search", "type"), stage.done)
        named("Library").performClick()
        compose.waitForIdle()
        assertEquals("open library", stage.done.last())
        named("Library").assertIsSelected()
        named("Search").assertIsNotSelected()
    }

    /** An album that was found lies over the Search page, and the button leads back to it. */
    @Test
    fun `search stays chosen under a page that was opened from it`() {
        show { route = Screen.Search.route }
        stage.route = Screen.AlbumDetail.route
        compose.waitForIdle()
        named("Search").assertIsSelected()
        named("Search").performClick()
        assertEquals(listOf("open search"), stage.done)
    }

    /** As in the approved picture: no pill on the track, and the button in the main colour. */
    @Test
    fun `on the search page the button is filled and no tab is`() {
        show { route = Screen.Search.route }
        val picture = compose.onRoot().captureToImage().toPixelMap()
        assertTrue(near(picture[342, 762], DarkColorScheme.primary))
        assertTrue(near(picture[40, 786], DarkColorScheme.secondaryContainer))
        // Nothing of it runs on.
        val before = compose.mainClock.currentTime
        compose.waitForIdle()
        assertEquals(before, compose.mainClock.currentTime)
    }

    @Test
    fun `play, pause and next`() {
        show()
        named("Pause").performClick()
        compose.waitForIdle()
        named("Play").performClick()
        compose.waitForIdle()
        named("Next track").performClick()
        assertEquals(listOf("play or pause", "play or pause", "next"), stage.done)
    }

    /** Only the hand-over to another device locks them. A song that still loads can be paused. */
    @Test
    fun `buttons while it connects and while it loads`() {
        show { connecting = true }
        compose.mainClock.autoAdvance = false
        named("Pause").assertIsNotEnabled()
        named("Next track").assertIsNotEnabled()
        compose.onNodeWithText("Connecting…", useUnmergedTree = true).assertIsDisplayed()
        stage.connecting = false
        stage.preparing = true
        settle()
        compose.onNodeWithText("Preparing playback…", useUnmergedTree = true).assertIsDisplayed()
        named("Pause").performClick()
        assertEquals(listOf("play or pause"), stage.done)
        stage.preparing = false
        settle()
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun `another device has its name in place of the artist`() {
        show { device = "Kitchen" }
        compose.onNodeWithText("Playing on Kitchen", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Tame Impala", useUnmergedTree = true).assertDoesNotExist()
    }

    /** The line follows the song without composing anything. */
    @Test
    fun `the progress line`() {
        show()
        fun end(): Int {
            val picture = compose.onRoot().captureToImage().toPixelMap()
            val y = 743
            return 1 + (40 until 374).last { x -> near(picture[x, y], DarkColorScheme.primary) }
        }
        assertEquals(16f + 358f * 0.39f, end().toFloat(), 1.5f)
        val composed = composedBy {
            stage.share.floatValue = 0.7f
            compose.waitForIdle()
        }
        assertEquals(16f + 358f * 0.7f, end().toFloat(), 1.5f)
        assertEquals("Nothing is composed again", emptyList<String>(), composed)
        // The counter counts: another song is composed.
        assertTrue(composedBy { stage.song = queueSong("s1", "Kill Bill", "SZA"); compose.waitForIdle() }.any { "MiniPlayer" in it })
    }

    private fun near(a: Color, b: Color) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue) < 0.06f

    /** Playing with a title that fits: no frame is asked for, or this would never come to rest. */
    @Test
    fun `at rest nothing runs`() {
        show { runs = true }
        val before = compose.mainClock.currentTime
        compose.waitForIdle()
        compose.waitForIdle()
        assertEquals(before, compose.mainClock.currentTime)
    }

    /** It goes by three times, then it rests at its beginning. */
    @Test
    fun `a title that is too long passes by and comes to rest`() {
        show()
        compose.mainClock.autoAdvance = false
        stage.runs = true
        stage.song = queueSong("s3", "A song with a name that is a good deal longer than the bar is wide", "Somebody")
        fun words(): List<Int> {
            compose.mainClock.advanceTimeByFrame()
            val picture = compose.onRoot().captureToImage().toPixelMap()
            return (86 until 248).flatMap { x -> (690 until 710).map { y -> picture[x, y].toArgb() } }
        }
        settle()
        val start = words()
        compose.mainClock.advanceTimeBy(6_000)
        assertFalse("It moves", start == words())
        compose.mainClock.advanceTimeBy(120_000)
        assertEquals("It rests where it began", start, words())
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun `everything is large enough for a finger, also in the compact bar`() {
        show { compact = true }
        for (name in listOf("Home", "Library", "Search", "Pause", "Next track")) {
            named(name).assertWidthIsAtLeast(48.dp)
            named(name).assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    @Config(fontScale = 2f)
    fun `both lines stay inside with the largest text`() {
        show()
        val title = compose.onNodeWithText("Borderline", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val artist = compose.onNodeWithText("Tame Impala", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("$title", title.top >= 676.dp)
        assertTrue("$artist", artist.bottom <= 744.dp - ProgressLineHeight)
        assertTrue(artist.top >= title.bottom - 1.dp)
    }

    @Test
    fun `scrolling makes room, and the ball or scrolling back opens the menu again`() {
        val covers = PlayerPageCovers().apply { install() }
        compose.setContent { BarsPage(stage, dark = true, cover = null, covers = covers, rows = 40) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Home").assertExists()

        compose.onNodeWithTag("songs").performTouchInput { swipe(Offset(centerX, 600f), Offset(centerX, 480f), 200) }
        compose.waitForIdle()
        // One thing to tap is left of the menu, and the button for the next song has gone.
        compose.onNodeWithContentDescription("Home").assertDoesNotExist()
        compose.onNodeWithContentDescription("Next track").assertIsNotDisplayed()
        val ball = compose.onNodeWithContentDescription("Open the menu").getBoundsInRoot()
        assertEquals(16f, ball.left.value, 0.6f)
        assertEquals(64f, ball.right.value - ball.left.value, 0.6f)
        // Play is still there, in the row of the menu.
        val play = compose.onNodeWithContentDescription("Pause").getBoundsInRoot()
        assertEquals((ball.top.value + ball.bottom.value) / 2f, (play.top.value + play.bottom.value) / 2f, 0.6f)
        assertTrue(play.right.value < 300f)
        compose.onNodeWithContentDescription("Pause").performClick()
        assertEquals(listOf("play or pause"), stage.done)

        compose.onNodeWithContentDescription("Open the menu").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Home").assertExists()
        compose.onNodeWithContentDescription("Next track").assertExists()

        compose.onNodeWithTag("songs").performTouchInput { swipe(Offset(centerX, 600f), Offset(centerX, 480f), 200) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Home").assertDoesNotExist()
        compose.onNodeWithTag("songs").performTouchInput { swipe(Offset(centerX, 480f), Offset(centerX, 560f), 200) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Home").assertExists()
    }

    @Test
    fun `without a mini player the menu keeps its place`() {
        val covers = PlayerPageCovers().apply { install() }
        stage.song = null
        compose.setContent { BarsPage(stage, dark = true, cover = null, covers = covers) }
        compose.onNodeWithTag("songs").performTouchInput { swipe(Offset(centerX, 600f), Offset(centerX, 400f), 200) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Home").assertExists()
    }

    @Test
    fun `the pill plays the new mix and lets a guest in`() {
        val covers = PlayerPageCovers().apply { install() }
        stage.news = PillNews.Mixed(50)
        compose.setContent { BarsPage(stage, dark = true, cover = null, covers = covers) }
        compose.onNodeWithText("50 fresh songs").assertExists()
        compose.onNodeWithContentDescription("Play").performClick()
        stage.news = PillNews.Asks("Mia", 7)
        compose.waitForIdle()
        compose.onNodeWithText("Mia wants to join").assertExists()
        compose.onNodeWithContentDescription("Let in").performClick()
        assertEquals(listOf("act on ${PillNews.Mixed(50)}", "act on ${PillNews.Asks("Mia", 7)}"), stage.done)
        stage.news = null
        compose.waitForIdle()
        compose.onNodeWithText("Mia wants to join").assertDoesNotExist()
    }
}

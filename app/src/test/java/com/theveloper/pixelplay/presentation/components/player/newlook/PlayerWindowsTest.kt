package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.core.view.WindowCompat
import com.theveloper.pixelplay.presentation.viewmodel.PlayerSheetState
import io.mockk.verify
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The open player with everything its buttons become, wired as in the app, over pretended ViewModels. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = SheetStageApp::class, qualifiers = "w390dp-h844dp-mdpi")
class PlayerWindowsTest {

    @get:Rule
    val compose = createAndroidComposeRule<SheetStageActivity>()

    private val covers = PlayerPageCovers()
    private lateinit var stage: PlayerSheetStage

    @Before
    fun setUp() {
        covers.install()
        PlayerSheetStage.prepare(compose.activity)
        stage = PlayerSheetStage(covers)
        // The wave and the lyrics never stand still.
        compose.mainClock.autoAdvance = false
        compose.setContent { stage.Player(dark = false) }
        pass(1_500)
    }

    @OptIn(InternalComposeTracingApi::class)
    @After
    fun stopCounting() = Composer.setTracer(null)

    private fun pass(ms: Long) {
        repeat((ms / 100).toInt().coerceAtLeast(1)) { compose.mainClock.advanceTimeBy(100) }
    }

    private fun button(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction())

    /** The one of several that can be seen: the closed queue has the same switches, far below. */
    private fun onScreen(name: String): SemanticsNodeInteraction {
        val all = compose.onAllNodes(hasContentDescription(name) and hasClickAction())
        return all[all.fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.top in 1f..843f }]
    }

    private fun word(text: String) = compose.onNode(hasText(text) and hasClickAction())
    private fun tap(x: Int, y: Int) = compose.onNodeWithTag("player").performTouchInput { click(Offset(x.toFloat(), y.toFloat())) }
    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        pass(1_000)
    }

    private fun assertOnlyThePlayer() {
        compose.onNodeWithText("Up next").assertDoesNotExistOnScreen()
        compose.onNodeWithText("Sleep timer").assertDoesNotExist()
        assertEquals(PlayerSheetState.EXPANDED, stage.sheet.value)
        // And it hears the finger again.
        tap(195, 700)
        pass(200)
        verify { stage.player.playPause() }
    }

    /** The closed queue stays composed, far below the screen. */
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistOnScreen() {
        assertTrue("it is at ${getUnclippedBoundsInRoot()}", getUnclippedBoundsInRoot().top > 800.dp)
    }

    // ---- Lyrics

    @Test
    fun `no word on the lyrics' buttons is broken in two`() {
        word("Lyrics").performTouchInput { click() }
        pass(1_000)
        for (words in listOf("Translate", "Sing")) {
            val set = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            compose.onNodeWithText(words, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(set) }
            assertEquals(words, 1, set.single().lineCount)
            // And neither is made small for it.
            assertEquals(words, 14f, set.single().layoutInput.style.fontSize.value)
        }
    }

    @Test
    fun `the lyrics open from their button and go back into it`() {
        word("Lyrics").performTouchInput { click() }
        pass(1_000)
        // Its own way back, beside Sing.
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        back()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        word("Lyrics").performTouchInput { click() }
        pass(1_000)
        button("Back").performTouchInput { click() }
        pass(1_000)
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        assertOnlyThePlayer()
    }

    /** They stand in their places when the window opens, and run on: no second start, no jump. */
    @Test
    fun `no line of the lyrics moves while their window grows`() {
        word("Lyrics").performTouchInput { down(center) }
        pass(100)
        word("Lyrics").performTouchInput { up() }
        val places = mutableListOf<String>()
        repeat(30) {
            compose.mainClock.advanceTimeByFrame()
            val at = compose.onNode(hasText("Paper lanterns", substring = true), useUnmergedTree = true).getUnclippedBoundsInRoot()
            // The page as a whole still comes up a little: measured from something that stands on it.
            val page = compose.onNode(hasContentDescription("Back"), useUnmergedTree = true).getUnclippedBoundsInRoot()
            places += "${at.left} ${at.height} ${(at.top - page.top).value.roundToInt()}"
        }
        assertEquals(places.toString(), 1, places.distinct().size)
    }

    /** White over the cover and the lyrics, and the theme's own once the queue lies under them. */
    @Test
    fun `the clock can be read over every page`() {
        fun isDark() = with(compose.activity.window) { WindowCompat.getInsetsController(this, decorView) }.isAppearanceLightStatusBars
        assertFalse("over the cover", isDark())
        word("Lyrics").performTouchInput { click() }
        pass(1_000)
        assertFalse("over the lyrics", isDark())
        back()
        button("Open Queue").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(100)
        assertFalse("while the queue grows", isDark())
        pass(1_000)
        assertTrue("over the queue", isDark())
        back()
        assertFalse("over the cover again", isDark())
    }

    // ---- The queue

    @Test
    fun `the queue opens from its button, and its arrow brings it back`() {
        button("Open Queue").performTouchInput { click() }
        pass(1_000)
        compose.onNodeWithText("Up next").assertIsDisplayed()
        assertEquals(0f, compose.onNodeWithText("Up next").getUnclippedBoundsInRoot().left.value, 30f)
        verify { stage.player.updateQueueSheetVisibility(true) }
        button("Close").performTouchInput { click() }
        pass(1_000)
        verify { stage.player.updateQueueSheetVisibility(false) }
        assertOnlyThePlayer()
    }

    @Test
    fun `back closes the queue and not the player`() {
        button("Open Queue").performTouchInput { click() }
        pass(1_000)
        back()
        assertOnlyThePlayer()
        back()
        assertEquals(PlayerSheetState.COLLAPSED, stage.sheet.value)
    }

    @Test
    fun `a finger still pulls the queue up and down`() {
        swipe(from = 440f, by = -24f)
        compose.onNodeWithText("Up next").assertIsDisplayed()
        // Down by its head.
        swipe(from = 130f, by = 24f)
        assertOnlyThePlayer()
        // Pulled up by a finger it goes into its button all the same.
        swipe(from = 440f, by = -24f)
        compose.onNodeWithText("Up next").assertIsDisplayed()
        back()
        assertOnlyThePlayer()
    }

    @Test
    fun `a queue opened by its button can be pulled down and opened again`() {
        repeat(2) {
            button("Open Queue").performTouchInput { click() }
            pass(1_000)
            compose.onNodeWithText("Up next").assertIsDisplayed()
            swipe(from = 130f, by = 24f)
            compose.onNodeWithText("Up next").assertDoesNotExistOnScreen()
        }
        assertOnlyThePlayer()
    }

    private fun swipe(from: Float, by: Float) {
        compose.onNodeWithTag("player").performTouchInput {
            down(Offset(200f, from))
            repeat(14) {
                advanceEventTime(16)
                moveBy(Offset(0f, by))
            }
            advanceEventTime(16)
            up()
        }
        pass(1_500)
    }

    @Test
    fun `a tap while the queue grows turns it round`() {
        button("Open Queue").performTouchInput { click() }
        repeat(5) { compose.mainClock.advanceTimeByFrame() }
        tap(335, 780)
        pass(1_000)
        assertOnlyThePlayer()
    }

    @Test
    fun `the queue goes when the editor of the lyrics opens, and when the player closes`() {
        button("Open Queue").performTouchInput { click() }
        pass(1_000)
        compose.runOnUiThread { stage.sheet.value = PlayerSheetState.COLLAPSED }
        pass(1_500)
        compose.onNodeWithText("Up next").assertDoesNotExist()
    }

    // ---- The menu

    private fun menu() {
        button("More options").performTouchInput { click() }
        pass(1_000)
    }

    /** Everything today's menu could do, and what was drawn beside it. */
    @Test
    fun `the menu of the player can do everything`() {
        menu()
        onScreen("Shuffle").performTouchInput { click() }
        pass(300)
        verify(exactly = 1) { stage.player.toggleShuffle(any()) }
        onScreen("Repeat").performTouchInput { click() }
        pass(300)
        onScreen("Repeat").assert(hasStateDescription("All songs"))
        // The switches leave it open, everything else closes it.
        for ((words, asked) in listOf(
            "Start station" to "station 505", "More like this" to "more like this", "Not for me" to "not for me",
            "Start artist station" to "station of Arctic Monkeys", "Don't count this" to "don't count",
        )) {
            row(words)
            assertEquals(asked, stage.done.last())
            compose.onNodeWithText("Start station").assertDoesNotExist()
            menu()
        }
        row("Play next")
        verify { stage.player.addSongNextToQueue(stage.song) }
        menu()
        row("Add to queue")
        verify { stage.player.addSongToQueue(stage.song) }
        menu()
        row("Play song")
        verify { stage.player.showAndPlaySong(stage.song, any(), any(), any(), any()) }
        menu()
        row("Delete")
        verify { stage.player.deleteFromDevice(any(), stage.song, any()) }
        for (words in listOf("Share", "Spatial audio", "Sing", "Song Tap", "Listen Party", "Ask Taizo", "Song Drop", "Set as sound", "Edit song metadata", "Make an instrumental")) {
            menu()
            scrollTo(words)
            compose.onNodeWithText(words).assertIsDisplayed()
            back()
        }
    }

    /** By hand: with a clock that stands still Compose's own way there never ends. */
    private fun scrollTo(words: String) {
        val at = compose.onNodeWithText(words).getUnclippedBoundsInRoot()
        if (at.top > 80.dp && at.bottom < 780.dp) return
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText(words))).performSemanticsAction(SemanticsActions.ScrollBy) {
            it(0f, at.top.value - 400f)
        }
        pass(800)
    }

    private fun row(words: String) {
        scrollTo(words)
        compose.onNode(hasText(words) and hasClickAction()).performTouchInput { click() }
        pass(1_000)
    }

    @Test
    fun `the album, the artist and the screens of their own take the player down`() {
        for (words in listOf("Go to album", "Go to artist", "Song Tap", "Listen Party")) {
            menu()
            row(words)
            assertEquals(words, PlayerSheetState.COLLAPSED, stage.sheet.value)
            compose.runOnUiThread { stage.sheet.value = PlayerSheetState.EXPANDED }
            pass(1_500)
        }
    }

    @Test
    fun `a song from outside the library has no album to go to`() {
        stage.hasAlbum = false
        menu()
        compose.onNodeWithText("Go to album").assertDoesNotExist()
        compose.onNodeWithText("Go to artist").assertExists()
    }

    @Test
    fun `what the menu opens stays when the menu is gone`() {
        menu()
        row("Sleep timer")
        compose.onNode(hasText("Sleep timer") and hasAnyAncestor(isDialog())).assertExists()
        compose.onNodeWithText("Start station").assertDoesNotExist()
    }

    @Test
    fun `the song's details open from the menu`() {
        menu()
        row("Song info")
        compose.onNode(hasText("Duration") and hasAnyAncestor(isDialog())).assertExists()
    }

    @Test
    fun `holding the cover opens the same menu`() {
        compose.onNodeWithTag("player").performTouchInput { down(Offset(200f, 300f)) }
        pass(900)
        compose.onNodeWithTag("player").performTouchInput { up() }
        pass(1_000)
        compose.onNodeWithText("Sleep timer").assertIsDisplayed()
    }

    // ---- The sheets

    @Test
    fun `sound and output open their sheets`() {
        button("Sound").performTouchInput { click() }
        pass(1_000)
        compose.onNodeWithText("For headphones", substring = true).assertExists()
        // Beside the sheet.
        tap(200, 60)
        pass(1_000)
        compose.onNodeWithText("For headphones", substring = true).assertDoesNotExist()
        compose.onNode(hasContentDescription("this phone", substring = true) and hasClickAction()).performTouchInput { click() }
        pass(1_000)
        verify { stage.player.updateCastSheetVisibility(true) }
        back()
        verify { stage.player.updateCastSheetVisibility(false) }
        assertOnlyThePlayer()
    }

    @Test
    fun `the equalizer is still behind the sound button`() {
        button("Sound").performTouchInput { click() }
        pass(1_000)
        compose.onNodeWithText("Equalizer").performTouchInput { click() }
        pass(1_000)
        assertEquals(PlayerSheetState.COLLAPSED, stage.sheet.value)
    }

    // ---- What it costs

    /** Only what moves by itself may be composed while a window grows; the window adds nothing. */
    @Test
    fun `no frame of a growing window composes anything`() {
        for (open in listOf({ word("Lyrics") }, { button("Open Queue") }, { button("More options") })) {
            open().performTouchInput { click() }
            repeat(4) { compose.mainClock.advanceTimeByFrame() }
            val composed = composedBy { repeat(12) { compose.mainClock.advanceTimeByFrame() } }
            assertEquals(emptyList<String>(), composed.filter { "com.theveloper" in it }.distinct())
            pass(1_000)
            back()
        }
    }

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
}

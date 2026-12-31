package com.theveloper.pixelplay.presentation.components.queue

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.theveloper.pixelplay.data.service.player.AutoplayUiState
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.player.newlook.Songs
import com.theveloper.pixelplay.presentation.viewmodel.QueueWhy
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of the queue on the 390 x 844 screen of the approved ones (`pictures/queue-round-2-dark-and-light.jpg`,
 * colours from `pictures/colour-turned-up-3-search-queue.jpg`): the same songs, the same three moments.
 *
 * The PNGs land in `app/build/outputs/roborazzi/new-queue/`; they are looked at, not compared. The covers
 * are painted. To see real ones, put `s2.jpg` and `q1.jpg` .. `q15.jpg` into `app/build/shot-covers/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class QueuePageRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()

    @Before
    fun paintCovers() = covers.install()

    @Test fun `as approved, dark`() = still("queue-dark", dark = true) { repeat = Player.REPEAT_MODE_ALL }
    @Test fun `as approved, light`() = still("queue-light", dark = false) { repeat = Player.REPEAT_MODE_ALL }
    @Test fun `a song is carried, dark`() = carried("queue-drag-dark", dark = true)
    @Test fun `a song is carried, light`() = carried("queue-drag-light", dark = false)
    @Test fun `a song is swiped away, dark`() = swiped("queue-swipe-dark", dark = true)
    @Test fun `a song is swiped away, light`() = swiped("queue-swipe-light", dark = false)

    @Test fun `another song's colours, dark`() = still("queue-blue-dark", dark = true) { queue = listOf(Songs[0]) + ApprovedQueue }
    @Test fun `another song's colours, light`() = still("queue-blue-light", dark = false) { queue = listOf(Songs[0]) + ApprovedQueue }
    @Test fun `no cover, light`() = still("queue-no-cover-light", dark = false) { queue = listOf(Songs[6]) + ApprovedQueue }
    @Test fun `high contrast text, dark`() = still("queue-high-contrast-dark", dark = true) { highContrastText = true }
    @Test fun `high contrast text, light`() = still("queue-high-contrast-light", dark = false) { highContrastText = true }

    @Test fun `scrolled, dark`() = scrolled("queue-scrolled-dark", dark = true)
    @Test fun `scrolled, light`() = scrolled("queue-scrolled-light", dark = false)

    @Test fun `suggestions, dark`() = still("queue-suggestions-dark", dark = true, set = suggestions)
    @Test fun `suggestions, light`() = still("queue-suggestions-light", dark = false, set = suggestions)
    @Test fun `the end of the queue, paused`() = still("queue-end-light", dark = false) {
        queue = ApprovedQueue.take(4)
        sounds = false
    }

    @Test fun `played songs above`() {
        val stage = QueuePageStage(ApprovedQueue, playing = 2).apply { showPlayed = true }
        show(stage, dark = true)
        capture("queue-played-dark")
    }

    @Test fun `removed, with undo`() = still("queue-undo-dark", dark = true) { removed = QueueRemoved(true, "Espresso", 1) }
    @Test fun `several removed, with undo`() = still("queue-undo-light", dark = false) { removed = QueueRemoved(true, "Espresso", 3) }
    @Test fun `empty`() = still("queue-empty-dark", dark = true) {
        queue = emptyList()
        playing = -1
    }

    @Test fun `with the host`() = still("queue-host-light", dark = false) {
        askHost = true
        source = "Endless Listening"
        picks = QueuePicks(notes = mapOf(1 to "Two from the nineties, then something brand new."), hostNotes = true)
    }

    @Test fun `all chosen, dark`() = still("queue-choosing-all-dark", dark = true) {
        order.follow(queue, 0)
        selection.start()
        selection.chooseAll(order.rows, from = 0, playing = 0)
    }

    @Test fun `choosing, dark`() = choosing("queue-choosing-dark", dark = true)
    @Test fun `choosing, light`() = choosing("queue-choosing-light", dark = false)

    @Test fun `menu, dark`() = menu("queue-menu-dark", dark = true)
    @Test fun `menu, light`() = menu("queue-menu-light", dark = false)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side`() = still("queue-landscape-dark", dark = true) { shuffle = true }

    @Test @Config(qualifiers = "w411dp-h450dp-xxhdpi")
    fun `half of a screen, dark`() = still("queue-half-dark", dark = true)

    @Test @Config(qualifiers = "w411dp-h450dp-xxhdpi")
    fun `half of a screen, light`() = still("queue-half-light", dark = false) { shuffle = true }

    @Test @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun `tablet`() = still("queue-tablet-light", dark = false)

    @Test @Config(qualifiers = "de-w360dp-h780dp-xxhdpi")
    fun `narrow and German`() = still("queue-german-dark", dark = true) { source = "Liebste Songs (gemischt)" }

    @Test @Config(fontScale = 1.6f)
    fun `large text`() = still("queue-large-text-light", dark = false, set = suggestions)

    /** The next song begins: its colours come in, its row turns into the card. */
    @Test
    fun `the song changes`() {
        val stage = QueuePageStage(listOf(Songs[1], Songs[0]) + ApprovedQueue.drop(2))
        show(stage, dark = true)
        stage.playing = 1
        var at = 0L
        for ((i, ms) in longArrayOf(64, 160, 320, 700).withIndex()) {
            compose.mainClock.advanceTimeBy(ms - at)
            at = ms
            capture("queue-next-dark-${i + 1}")
        }
    }

    /** The approved film: the songs run to their places, those that rise in front. */
    @Test fun `it is shuffled, light`() = shuffled("queue-shuffled-light", dark = false)
    @Test fun `it is shuffled, dark`() = shuffled("queue-shuffled-dark", dark = true)

    private fun shuffled(name: String, dark: Boolean) {
        val stage = QueuePageStage(ApprovedQueue).apply {
            repeat = Player.REPEAT_MODE_ONE
            shuffled = queue.take(1) + listOf(4, 0, 6, 2, 8, 1, 5, 3, 7).map { queue[1 + it] } + queue.drop(10)
        }
        show(stage, dark)
        compose.onNodeWithContentDescription("Shuffle").performClick()
        stage.shuffle = true
        var at = 0L
        for ((i, ms) in longArrayOf(64, 144, 224, 320, 448, 900).withIndex()) {
            compose.mainClock.advanceTimeBy(ms - at)
            at = ms
            capture("$name-${i + 1}")
        }
    }

    /** A song is carried down by one, and just then it begins to play (skipped to from the notification). */
    @Test
    fun `the song changes while one is carried`() {
        val stage = QueuePageStage(ApprovedQueue)
        show(stage, dark = true)
        compose.onNodeWithTag("queue").performTouchInput {
            // The handle of the second row, by a little more than a row.
            down(Offset(346.dp.toPx(), 378.dp.toPx()))
            repeat(18) { moveBy(Offset(0f, 5.dp.toPx())) }
        }
        repeat(5) { compose.mainClock.advanceTimeBy(100) }
        capture("queue-carried-change-1")
        stage.playing = 2
        repeat(8) { compose.mainClock.advanceTimeBy(100) }
        capture("queue-carried-change-2")
    }

    private val suggestions: QueuePageStage.() -> Unit = {
        picks = QueuePicks(
            ids = setOf("q3", "q4", "q5", "q6"),
            why = mapOf(
                "q3" to QueueWhy("because_liked", "Kill Bill"),
                "q4" to QueueWhy("new_release", "Frank Ocean"),
                "q5" to QueueWhy("similar_artist", "Rosalía"),
            ),
            notes = mapOf(1 to "Two from your pop side, then something new from Fred again.."),
        )
        autoplay = AutoplayUiState()
    }

    private fun choosing(name: String, dark: Boolean) = still(name, dark) {
        order.follow(queue, 0)
        selection.start()
        selection.toggle(order.rows.key(2))
        selection.toggle(order.rows.key(3))
    }

    private fun scrolled(name: String, dark: Boolean) {
        show(QueuePageStage(ApprovedQueue), dark)
        compose.onNodeWithTag("queue").performTouchInput {
            down(Offset(centerX, 600.dp.toPx()))
            repeat(10) { moveBy(Offset(0f, -23.dp.toPx())) }
            up()
        }
        repeat(6) { compose.mainClock.advanceTimeBy(200) }
        capture(name)
    }

    private fun carried(name: String, dark: Boolean) {
        val stage = QueuePageStage(ApprovedQueue).apply { shuffle = true }
        show(stage, dark)
        // Delilah by its handle, one row further down, as in the approved picture.
        compose.onNodeWithTag("queue").performTouchInput {
            down(Offset(346.dp.toPx(), 444.dp.toPx()))
            repeat(18) { moveBy(Offset(0f, 5.dp.toPx())) }
        }
        repeat(5) { compose.mainClock.advanceTimeBy(100) }
        capture(name)
    }

    private fun swiped(name: String, dark: Boolean) {
        val stage = QueuePageStage(ApprovedQueue).apply {
            repeat = Player.REPEAT_MODE_ONE
            timer = true
        }
        show(stage, dark)
        compose.onNodeWithTag("queue").performTouchInput {
            down(Offset(260.dp.toPx(), 378.dp.toPx()))
            moveBy(Offset(-viewConfiguration.touchSlop, 0f))
            repeat(14) { moveBy(Offset(-9.dp.toPx(), 0f)) }
        }
        repeat(8) { compose.mainClock.advanceTimeBy(100) }
        capture(name)
    }

    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    private fun menu(name: String, dark: Boolean) {
        show(QueuePageStage(ApprovedQueue).apply { sounds = false }, dark)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/new-queue/$name.png")
    }

    private fun still(name: String, dark: Boolean, set: QueuePageStage.() -> Unit = {}) {
        show(QueuePageStage(ApprovedQueue).apply(set), dark)
        capture(name)
    }

    private fun show(stage: QueuePageStage, dark: Boolean) {
        // The bars of the playing song never stand still.
        compose.mainClock.autoAdvance = false
        compose.setContent { stage.Page(dark, covers::schemes) }
        repeat(8) { compose.mainClock.advanceTimeBy(200) }
    }

    private fun capture(name: String) {
        compose.onNodeWithTag("queue").captureRoboImage("build/outputs/roborazzi/new-queue/$name.png")
    }
}

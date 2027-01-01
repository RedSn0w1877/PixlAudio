package com.theveloper.pixelplay.presentation.components.queue

import android.app.Application
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.player.newlook.Songs
import com.theveloper.pixelplay.presentation.viewmodel.QueueWhy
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

/** Everything the queue can do, done with a finger, and that a long queue composes only what changed. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class QueuePageTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()

    @Before
    fun paintCovers() = covers.install()

    @OptIn(InternalComposeTracingApi::class)
    @After
    fun stopCounting() = Composer.setTracer(null)

    // ---- The head

    @Test
    fun `the buttons at the top`() = everyButtonWorks()

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    fun `the buttons at the top, on a small phone on its side`() = everyButtonWorks()

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.5f)
    fun `the buttons at the top, on a narrow phone with large text`() = everyButtonWorks()

    @Test
    @Config(qualifiers = "w411dp-h450dp-xhdpi")
    fun `on half of a screen the name and the number keep their place`() {
        everyButtonWorks()
        compose.onNodeWithText("Up next").assertIsDisplayed().assertWidthIsAtLeast(100.dp)
        compose.onNodeWithText("Your Mix").assertIsDisplayed()
        compose.onNodeWithText(" · 24 songs").assertIsDisplayed()
        // Two songs after the playing one, still.
        song("Espresso").assertIsDisplayed()
    }

    private fun everyButtonWorks() {
        val stage = show(QueuePageStage(ApprovedQueue))
        for ((name, asked) in listOf(
            "Close" to "close", "Save as playlist" to "save", "Shuffle" to "shuffle", "Repeat" to "repeat", "Sleep timer" to "timer",
        )) {
            compose.onNodeWithContentDescription(name).assertIsDisplayed().assertIsBigEnough().performClick()
            assertEquals(asked, stage.done.last())
        }
    }

    private fun SemanticsNodeInteraction.assertIsBigEnough() = assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    @Test
    fun `the switches say what they are set to`() {
        val stage = show(QueuePageStage(ApprovedQueue))
        fun state(name: String) = compose.onNodeWithContentDescription(name).fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        assertEquals(listOf("Off", "Off", "Off"), listOf("Shuffle", "Repeat", "Sleep timer").map(::state))
        stage.shuffle = true
        stage.repeat = Player.REPEAT_MODE_ONE
        stage.timer = true
        compose.waitForIdle()
        assertEquals(listOf("On", "This song", "On"), listOf("Shuffle", "Repeat", "Sleep timer").map(::state))
    }

    @Test
    fun `the menu clears, saves, chooses and goes to the playing song`() {
        val stage = show(QueuePageStage(ApprovedQueue, playing = 3).apply { showPlayed = true })
        menu("Clear queue")
        menu("Save as playlist")
        assertEquals(listOf("clear", "save"), stage.done)
        assertEquals(0, stage.listState.firstVisibleItemIndex)
        menu("Locate current song")
        assertEquals(3, stage.listState.firstVisibleItemIndex)
        menu("Select songs")
        assertTrue(stage.selection.isActive)
    }

    private fun menu(item: String) {
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.onNodeWithText(item).performClick()
        compose.waitForIdle()
    }

    @Test
    fun `source and number of songs`() {
        val stage = show(QueuePageStage(ApprovedQueue))
        compose.onNodeWithText("Up next").assertIsDisplayed()
        compose.onNodeWithText("Your Mix").assertIsDisplayed()
        compose.onNodeWithText(" · 24 songs").assertIsDisplayed()
        stage.queue = ApprovedQueue.take(2)
        compose.waitForIdle()
        compose.onNodeWithText(" · 1 song").assertIsDisplayed()
        stage.queue = emptyList()
        stage.playing = -1
        compose.waitForIdle()
        compose.onNodeWithText("Queue is empty for now.").assertIsDisplayed()
    }

    // ---- The rows

    @Test
    fun `a tap plays, a long press opens the song's menu`() {
        val stage = show(QueuePageStage(ApprovedQueue))
        song("Espresso").performClick()
        song("Espresso").performTouchInput { longClick() }
        song("Borderline").performClick()
        song("Borderline").performTouchInput { longClick() }
        assertEquals(listOf("play q2 at 2", "options q2", "tap s2 at 0", "options s2"), stage.done)
    }

    @Test
    fun `a tap on the handle does nothing`() {
        val stage = show(QueuePageStage(ApprovedQueue))
        song("Espresso").performTouchInput { click(Offset(width - 28.dp.toPx(), centerY)) }
        song("Espresso").performTouchInput { longClick(Offset(width - 28.dp.toPx(), centerY)) }
        assertEquals(emptyList<String>(), stage.done)
    }

    private fun song(title: String) = compose.onNode(hasText(title) and hasClickAction())

    @Test
    fun `a full swipe removes, a short one does not`() {
        val stage = show(QueuePageStage(ApprovedQueue))
        swipe("Espresso", dp = 90)
        assertEquals(emptyList<String>(), stage.done)
        // To the right nothing happens.
        swipe("Espresso", dp = -220)
        assertEquals(emptyList<String>(), stage.done)
        swipe("Espresso", dp = 220)
        assertEquals(listOf("remove q2 at 2"), stage.done)
        compose.onNodeWithText("Espresso").assertDoesNotExist()
        song("Delilah").assertIsDisplayed()
        // The playing song stays.
        swipe("Borderline", dp = 220)
        assertEquals(1, stage.done.size)
    }

    private fun swipe(title: String, dp: Int) {
        song(title).performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(-dp.dp.toPx() / 20, 0f)) }
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun `the handle moves a song`() {
        val stage = show(QueuePageStage(ApprovedQueue))
        drag("Kill Bill", rows = 2)
        assertEquals(listOf("move 1 to 3"), stage.done)
        assertEquals(listOf("s2", "q2", "q3", "q1", "q4"), stage.queue.take(5).map { it.id })
        assertFalse(stage.order.isWaiting)
        drag("Nights", rows = -3)
        assertEquals("move 4 to 1", stage.done.last())
        // Not over the playing song.
        drag("Nights", rows = -3)
        assertEquals("s2", stage.queue.first().id)
        // Pulling a row by its cover scrolls and moves nothing.
        assertEquals(2, stage.done.count { it.startsWith("move") })
    }

    /** By the handle at the end of the row, one row being 66 high. */
    private fun drag(title: String, rows: Int) {
        song(title).performTouchInput {
            down(Offset(width - 28.dp.toPx(), centerY))
            repeat(20) { moveBy(Offset(0f, rows * 66.dp.toPx() / 20)) }
            advanceEventTime(300)
            move()
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun `a move the player refuses is taken back`() {
        val stage = show(QueuePageStage(ApprovedQueue).apply { movesSongs = false })
        drag("Kill Bill", rows = 2)
        assertEquals(listOf("move 1 to 3"), stage.done)
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertFalse(stage.order.isWaiting)
        assertEquals("q1", stage.order.rows.song(1).id)
    }

    @Test
    fun `another song begins while one is carried`() {
        val stage = show(QueuePageStage(ApprovedQueue))
        fun carry(title: String, rows: Int) = song(title).performTouchInput {
            down(Offset(width - 28.dp.toPx(), centerY))
            repeat(20) { moveBy(Offset(0f, rows * 66.dp.toPx() / 20)) }
        }
        fun card() = compose.onNode(hasStateDescription("Now playing"))
        // The next one, down by one. It begins to play in the finger's hand.
        carry("Kill Bill", rows = 1)
        compose.waitForIdle()
        assertTrue(stage.order.isCarrying)
        stage.playing = 1
        compose.waitForIdle()
        card().assert(hasText("Kill Bill"))
        song("Espresso").assertIsDisplayed()
        compose.onNodeWithTag("queue").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), stage.done)
        // A later one, up to the first place. It stays the next one.
        carry("Nights", rows = -2)
        compose.waitForIdle()
        stage.playing = 2
        compose.waitForIdle()
        card().assert(hasText("Espresso"))
        compose.onNodeWithTag("queue").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf("move 4 to 3"), stage.done)
        assertEquals(listOf("q2", "q4", "q3"), stage.queue.drop(2).take(3).map { it.id })
    }

    @Test
    fun `without a finger, for TalkBack`() {
        val stage = show(QueuePageStage(ApprovedQueue))
        act("Espresso", "Move up")
        act("Espresso", "Move up")
        assertEquals("Not over the playing song", listOf("move 2 to 1"), stage.done)
        act("Espresso", "Move down")
        act("Espresso", "Remove from queue")
        assertEquals(listOf("move 2 to 1", "move 1 to 2", "remove q2 at 2"), stage.done)
    }

    private fun act(title: String, label: String) {
        val actions = song(title).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        val action = actions.first { it.label == label }
        compose.runOnIdle { action.action() }
        compose.waitForIdle()
    }

    @Test
    fun `pulling the head or the list at its top pulls the sheet`() {
        val stage = show(QueuePageStage(ApprovedQueue))
        compose.onNodeWithText("Up next").performTouchInput { pullDown() }
        compose.waitForIdle()
        assertEquals(listOf("pull", "let go"), stage.done)
        assertTrue(stage.sheetOffset.floatValue > 50f)
        stage.done.clear()
        stage.sheetOffset.floatValue = 0f
        song("Kill Bill").performTouchInput { pullDown() }
        compose.waitForIdle()
        assertEquals(listOf("pull", "let go"), stage.done)
        // Not from the middle of the list: there it scrolls.
        stage.done.clear()
        song("From The Start").performTouchInput { down(center); repeat(10) { moveBy(Offset(0f, -40.dp.toPx())) }; up() }
        compose.waitForIdle()
        compose.onNodeWithTag("queue").performTouchInput { down(Offset(200f, height * 0.6f)); repeat(4) { moveBy(Offset(0f, 10.dp.toPx())) }; up() }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), stage.done)
    }

    private fun androidx.compose.ui.test.TouchInjectionScope.pullDown() {
        down(center)
        repeat(10) { moveBy(Offset(0f, 12.dp.toPx())) }
        up()
    }

    // ---- Suggestions

    @Test
    fun `suggestions with their reason, under the Autoplay line`() {
        val stage = show(QueuePageStage(ApprovedQueue).apply {
            picks = QueuePicks(ids = setOf("q2", "q3"), why = mapOf("q2" to QueueWhy("because_liked", "Kill Bill")), notes = mapOf(1 to "One from your side."))
        })
        compose.onNodeWithText("Because you liked Kill Bill").performClick()
        assertEquals(listOf("why q2 because_liked"), stage.done)
        compose.onNodeWithText("One from your side.").assertIsDisplayed()
        compose.onNodeWithText("Autoplay").assertIsDisplayed()
        for ((choice, level) in listOf("Familiar" to 0, "Discover" to 2)) {
            compose.onNodeWithText(choice).performClick()
            assertEquals("novelty $level", stage.done.last())
        }
        compose.onNodeWithText("Refresh picks").performClick()
        assertEquals("refresh", stage.done.last())
        compose.onNodeWithContentDescription("How picks work").performClick()
        assertEquals("how", stage.done.last())
        compose.onNodeWithContentDescription("Autoplay").performClick()
        assertEquals("autoplay false", stage.done.last())
    }

    @Test
    fun `without suggestions the Autoplay line ends the queue`() {
        show(QueuePageStage(ApprovedQueue.take(3)))
        val line = compose.onNodeWithText("Autoplay").assertIsDisplayed().fetchSemanticsNode().positionInRoot.y
        assertTrue(line > song("Espresso").fetchSemanticsNode().positionInRoot.y)
        compose.onNodeWithText("Refresh picks").assertDoesNotExist()
    }

    // ---- Several songs

    @Test
    fun `choosing several songs`() {
        val stage = show(QueuePageStage(ApprovedQueue))
        menu("Select songs")
        compose.onNodeWithText("0 songs selected").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove from queue").assertIsNotEnabled()
        song("Espresso").performClick()
        song("Nights").performClick()
        song("DtMF").performClick()
        song("DtMF").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2 songs selected").assertIsDisplayed()
        assertEquals("Nothing plays while choosing", emptyList<String>(), stage.done)
        compose.onNodeWithContentDescription("More actions").performClick()
        assertEquals("more q2 q4", stage.done.last())
        compose.onNodeWithContentDescription("Remove from queue").performClick()
        assertEquals("remove q2 q4", stage.done.last())
        assertFalse(stage.selection.isActive)
        menu("Select songs")
        compose.onNodeWithContentDescription("Select All").performClick()
        // The songs still to come, as many as the head says.
        compose.onNodeWithText("24 songs selected").assertIsDisplayed()
        song("Borderline").performClick()
        compose.waitForIdle()
        assertEquals(ApprovedQueue.size, stage.selection.count)
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Up next").assertIsDisplayed()
        assertEquals(0, stage.selection.count)
    }

    // ---- Shuffled

    /** As in the approved film: the fifth song first, then the first, the seventh .. */
    private fun mixed(songs: List<Song>) = songs.take(1) + listOf(4, 0, 6, 2, 8, 1, 5, 3, 7).map { songs[1 + it] } + songs.drop(10)

    private fun top(title: String): Float = song(title).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun `shuffled by a tap the songs run to their places, one after the other`() {
        val stage = show(QueuePageStage(ApprovedQueue).apply { shuffled = mixed(queue) })
        val first = top("Kill Bill")
        val apart = top("Espresso") - first
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Shuffle").performClick()
        fun row(title: String) = (top(title) - first) / apart
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        assertTrue(stage.glide.isRunning)
        assertEquals("nothing jumps", 1f, row("Espresso"), 0.2f)
        compose.mainClock.advanceTimeBy(100)
        // The upper ones have left, the lower ones wait for their turn.
        assertTrue("Kill Bill at ${row("Kill Bill")}", row("Kill Bill") > 0.3f)
        assertTrue("From The Start at ${row("From The Start")}", row("From The Start") < 5.15f)
        // Frame after frame, and nothing of it is composed or measured anew.
        val composed = counting { repeat(20) { compose.mainClock.advanceTimeByFrame() } }
        assertEquals(emptyMap<String, Int>(), composed)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertFalse(stage.glide.isRunning)
        for ((place, title) in listOf("DtMF", "Kill Bill", "Blinding Lights", "Delilah", "BIRDS OF A FEATHER", "Espresso").withIndex()) {
            assertEquals(title, place.toFloat(), row(title), 0.01f)
        }
    }

    @Test
    fun `scrolled down it stays there when it is shuffled`() {
        val stage = show(QueuePageStage(ApprovedQueue).apply { shuffled = queue.take(1) + queue.drop(1).reversed() })
        compose.runOnIdle { kotlinx.coroutines.runBlocking { stage.listState.scrollToItem(5, 20) } }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Shuffle").performClick()
        compose.waitForIdle()
        assertEquals(5 to 20, stage.listState.firstVisibleItemIndex to stage.listState.firstVisibleItemScrollOffset)
    }

    @Test
    fun `shuffled by someone else, or changed by one song, nothing glides`() {
        val stage = show(QueuePageStage(ApprovedQueue))
        compose.mainClock.autoAdvance = false
        fun assertPlain() = repeat(4) {
            compose.mainClock.advanceTimeByFrame()
            assertFalse(stage.glide.isRunning)
        }
        stage.queue = mixed(stage.queue)
        assertPlain()
        // Tapped, but the player only lost a song from the end.
        compose.onNodeWithContentDescription("Shuffle").performClick()
        stage.queue = stage.queue.dropLast(1)
        assertPlain()
        compose.mainClock.autoAdvance = true
    }

    // ---- Long queues

    /** 2,000 songs, the playing one in the middle, as many rows on screen as ever. */
    private fun longQueue() = QueuePageStage(listOf(Songs[1]) + (1..1_999).map { queueSong("n$it") })

    @Test
    fun `a song change composes the rows that change, not the others`() {
        val stage = show(longQueue())
        val composed = counting {
            stage.playing = 1
            compose.waitForIdle()
        }
        // The next song's row becomes the card, one row comes in at the bottom.
        assertTrue("Rows composed: $composed", composed.of("QueueSong") <= 2)
        assertEquals(1, composed.of("PlayingSongCard"))
    }

    @Test
    fun `with the played songs shown no other row is composed at all`() {
        val stage = show(longQueue().apply { showPlayed = true })
        val composed = counting {
            stage.playing = 1
            compose.waitForIdle()
        }
        assertTrue("Rows composed: $composed", composed.of("QueueSong") <= 1)
    }

    @Test
    fun `pause and play touch the card alone`() {
        val stage = show(longQueue())
        val composed = counting {
            stage.sounds = true
            compose.mainClock.autoAdvance = false
            repeat(20) { compose.mainClock.advanceTimeBy(100) }
            stage.sounds = false
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
        assertEquals("Rows composed: $composed", 0, composed.of("QueueSong"))
        assertTrue("Cards composed: $composed", composed.of("PlayingSongCard") <= 2)
    }

    @Test
    fun `the colours of a new song fade without composing a row`() {
        val stage = show(longQueue().apply { showPlayed = true })
        // The same place in the queue, other colours.
        stage.queue = listOf(Songs[0]) + stage.queue.drop(1)
        compose.mainClock.autoAdvance = false
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        val composed = counting { repeat(30) { compose.mainClock.advanceTimeByFrame() } }
        assertEquals("$composed", 0, composed.of("QueueSong") + composed.of("PlayingSongCard") + composed.of("QueueHeader") + composed.of("QueuePage"))
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun `a carried song composes no other row`() {
        val stage = show(longQueue())
        compose.runOnIdle { }
        val composed = counting { drag("Song n2", rows = 4) }
        assertEquals(listOf("move 2 to 6"), stage.done)
        // The carried one gets its box and loses it again; that the queue changed is no reason either.
        assertTrue("Rows composed: $composed", composed.of("QueueSong") <= 4)
    }

    @Test
    fun `a timer that runs and a queue told again compose no row`() {
        val stage = show(longQueue())
        val composed = counting {
            stage.timer = true
            compose.waitForIdle()
            stage.queue = stage.queue.toList()
            compose.waitForIdle()
        }
        assertEquals("$composed", 0, composed.of("QueueSong"))
    }

    @Test
    fun `scrolling through a long queue composes each row once`() {
        val stage = show(longQueue())
        val composed = counting {
            compose.onNodeWithTag("queue").performTouchInput {
                down(Offset(centerX, height * 0.8f))
                repeat(60) { moveBy(Offset(0f, -11.dp.toPx())) }
                up()
            }
            compose.waitForIdle()
        }
        val passed = stage.listState.firstVisibleItemIndex
        assertTrue("Far enough: $passed", passed > 8)
        // Those that came in, and a few ahead of the finger.
        assertTrue("$passed rows came in, composed: $composed", composed.of("QueueSong") in passed - 2..passed + 6)
    }

    // ---- Tools

    /** How often each composable of the app ran. Skipped ones do not count. */
    @OptIn(InternalComposeTracingApi::class)
    private fun counting(action: () -> Unit): Map<String, Int> {
        val runs = HashMap<String, Int>()
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                if (info.startsWith("com.theveloper")) runs.merge(info.substringBefore(" (").substringAfterLast('.'), 1, Int::plus)
            }

            override fun traceEventEnd() = Unit
            override fun isTraceInProgress() = true
        })
        action()
        Composer.setTracer(null)
        return runs
    }

    private fun Map<String, Int>.of(name: String) = this[name] ?: 0

    private fun show(stage: QueuePageStage): QueuePageStage {
        // Without sound the bars rest, and the clock may run by itself.
        stage.sounds = false
        compose.setContent { stage.Page(true, covers::schemes) }
        compose.waitForIdle()
        return stage
    }
}

package com.theveloper.pixelplay.presentation.components

import android.app.Application
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.blocking.BlockedArtist
import com.theveloper.pixelplay.data.blocking.BlockedArtistIndex
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.service.player.AutoplayUiState
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowLayerHost
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.ApprovedQueue
import com.theveloper.pixelplay.presentation.components.queue.Borderline
import com.theveloper.pixelplay.presentation.utils.BlockedArtistsUi
import com.theveloper.pixelplay.presentation.utils.BrainUi
import com.theveloper.pixelplay.presentation.utils.LocalBlockedArtistsUi
import com.theveloper.pixelplay.presentation.utils.LocalBrainUi
import com.theveloper.pixelplay.presentation.viewmodel.PlayerUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.QueueWhy
import com.theveloper.pixelplay.presentation.viewmodel.RemovedQueueSong
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The queue as the player shows it, over a pretended ViewModel: every touch reaches what it is meant for. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class QueueBottomSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()
    private val viewModel = mockk<PlayerViewModel>(relaxed = true)
    private val playlists = mockk<PlaylistViewModel>(relaxed = true)
    private val done = mutableListOf<String>()

    private var queue by mutableStateOf<List<Song>>(ApprovedQueue)
    private var index by mutableIntStateOf(0)
    private var playing by mutableStateOf(false)
    private var visible by mutableStateOf(true)

    /** Whether the pretended player does what it is asked for. */
    private var removes = false
    private val uiState = MutableStateFlow(PlayerUiState())
    private val picks = MutableStateFlow(emptySet<String>())
    private val showPlayed = MutableStateFlow(false)

    @Before
    fun setUp() {
        covers.install()
        every { viewModel.showQueueHistory } returns showPlayed
        every { viewModel.playerUiState } returns uiState
        every { viewModel.themeStateHolder.peekPlayerSchemes(any()) } returns null
        with(viewModel.brainSession) {
            every { autoplayUiState } returns MutableStateFlow(AutoplayUiState())
            every { engineQueueIds } returns picks
            every { queueWhy } returns MutableStateFlow(persistentMapOf("q2" to QueueWhy("because_liked", "Kill Bill")))
            every { endless.active } returns MutableStateFlow(false)
            every { endless.hostNotesEnabled } returns MutableStateFlow(false)
            coEvery { setNoteHistory.heardSongIds(any()) } returns emptySet()
        }
    }

    private fun show() {
        val brain = BrainUi(
            startSongStation = {}, startArtistStation = { _, _ -> }, notForMe = {},
            showWhy = { song, key, _, _, _ -> done += "why ${song.id} $key" }, showHowPicksWork = { done += "how" },
            swiped = { done += "swiped ${it.id}" }, refreshPicks = { done += "refresh" },
        )
        val blocked = BlockedArtistsUi(BlockedArtistIndex(listOf(BlockedArtist(77L, "SZA"))), { done += "allow $it" }, { _, _ -> }, { _, _ -> })
        compose.setContent {
            PixelPlayTheme(darkTheme = false) {
                CompositionLocalProvider(LocalBrainUi provides brain, LocalBlockedArtistsUi provides blocked) { WindowLayerHost {
                    val none = mutableStateOf<String?>(null)
                    QueueBottomSheet(
                        viewModel = viewModel, playlistViewModel = playlists,
                        queue = queue, currentQueueSourceName = "Your Mix", currentSong = queue.getOrNull(index), currentMediaItemIndex = index,
                        isVisible = visible, isPlaying = playing, repeatMode = 0, isShuffleOn = false,
                        targetScheme = { covers.schemes(Borderline).vivid!!.light }, coverGround = true,
                        onDismiss = { done += "close" },
                        onSongInfoClick = { done += "options ${it.id}" },
                        onPlaySong = { song, at -> done += "play ${song.id} at $at" },
                        onRemoveSongs = { spots ->
                            done += "remove " + spots.joinToString(" ") { "${it.songId}@${it.index}" }
                            if (removes) {
                                uiState.value = PlayerUiState(showQueueItemUndoBar = true, removedQueueSongs = spots.map { RemovedQueueSong(queue[it.index], it.index) }.toImmutableList())
                                queue = queue.filterIndexed { i, _ -> spots.none { it.index == i } }
                            }
                        },
                        onReorder = { from, to -> done += "move $from to $to" },
                        onToggleRepeat = { done += "repeat" }, onToggleShuffle = { done += "shuffle" }, onClearQueue = { done += "clear" },
                        activeTimerValueDisplay = none, activeTimerDurationMinutes = mutableStateOf(null),
                        playCount = mutableFloatStateOf(1f), isEndOfTrackTimerActive = mutableStateOf(false),
                        onSetPredefinedTimer = {}, onSetEndOfTrackTimer = {}, onOpenCustomTimePicker = {}, onCancelTimer = {},
                        onCancelCountedPlay = {}, onPlayCounter = {},
                        onRequestSaveAsPlaylist = { songs, name, confirm ->
                            done += "save ${songs.size} as $name"
                            confirm("Mine", setOf("q3", "q1"))
                        },
                        onQueueDragStart = {}, onQueueDrag = {}, onQueueRelease = { _, _ -> },
                        queueSheetOffset = Animatable(0f),
                    )
                } }
            }
        }
        compose.waitForIdle()
    }

    private fun song(title: String) = compose.onNode(hasText(title) and hasClickAction())

    private fun swipeAway(title: String) {
        song(title).performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(-11.dp.toPx(), 0f)) }
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun `the playing song pauses and goes on`() {
        show()
        song("Borderline").performClick()
        assertEquals(listOf("play s2 at 0"), done)
        verify(exactly = 0) { viewModel.playPause() }
        // The bars never stand still while there is sound.
        compose.mainClock.autoAdvance = false
        playing = true
        compose.mainClock.advanceTimeBy(500)
        song("Borderline").performClick()
        verify(exactly = 1) { viewModel.playPause() }
        assertEquals(1, done.size)
    }

    @Test
    fun `places count from the start of the queue, also when the played songs are hidden`() {
        index = 3
        show()
        compose.onNodeWithText("Kill Bill").assertDoesNotExist()
        song("Nights").performClick()
        swipeAway("DtMF")
        assertEquals(listOf("play q4 at 4", "remove q5@5"), done)
        showPlayed.value = true
        compose.waitForIdle()
        compose.onNodeWithText(" · 21 songs").assertIsDisplayed()
    }

    @Test
    fun `a suggestion swiped away is told to the app`() {
        picks.value = setOf("q2")
        show()
        compose.onNodeWithText("Because you liked Kill Bill").performClick()
        swipeAway("Espresso")
        swipeAway("Delilah")
        assertEquals(listOf("why q2 because_liked", "remove q2@2", "swiped q2", "remove q3@3"), done)
    }

    @Test
    fun `a song of a blocked artist asks first`() {
        show()
        song("Kill Bill").performClick()
        assertEquals(emptyList<String>(), done)
        compose.onNode(hasText("Play anyway") and hasAnyAncestor(isDialog()) and hasClickAction()).performClick()
        assertEquals(listOf("allow q1", "play q1 at 1"), done)
    }

    @Test
    fun `save, clear and undo`() {
        show()
        compose.onNodeWithContentDescription("Save as playlist").performClick()
        assertEquals(listOf("save 25 as Your Mix queue"), done)
        verify { playlists.createPlaylist(name = "Mine", songIds = listOf("q1", "q3"), isQueueGenerated = true) }
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.onNodeWithText("Clear queue").performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Clear") and hasAnyAncestor(isDialog()) and hasClickAction()).performClick()
        assertEquals("clear", done.last())
        uiState.value = PlayerUiState(showQueueItemUndoBar = true, removedQueueSongs = persistentListOf(RemovedQueueSong(ApprovedQueue[2], 2)))
        compose.waitForIdle()
        compose.onNodeWithText("Undo").performClick()
        verify { viewModel.undoRemoveSongFromQueue() }
    }

    @Test
    fun `several songs are removed by their places, and closing the queue ends choosing`() {
        picks.value = setOf("q4")
        show()
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.onNodeWithText("Select songs").performClick()
        song("Espresso").performClick()
        song("Nights").performClick()
        compose.onNodeWithContentDescription("Remove from queue").performClick()
        assertEquals(listOf("remove q2@2 q4@4", "swiped q4"), done)
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.onNodeWithText("Select songs").performClick()
        visible = false
        compose.waitForIdle()
        visible = true
        compose.waitForIdle()
        compose.onNodeWithText("Up next").assertIsDisplayed()
    }

    @Test
    fun `all are taken out but the playing song, and can be brought back`() {
        removes = true
        index = 1
        showPlayed.value = true
        show()
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.onNodeWithText("Select songs").performClick()
        // On its own it cannot go: without it the player closes, and takes Undo along.
        song("Kill Bill").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Remove from queue").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Select All").performClick()
        song("Kill Bill").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("25 songs selected").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove from queue").performClick()
        index = 0
        compose.waitForIdle()
        assertEquals(24, done.single().removePrefix("remove ").split(" ").size)
        assertEquals(listOf("q1"), queue.map { it.id })
        song("Kill Bill").assertIsDisplayed()
        compose.onNodeWithText("24 songs removed").assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        verify(exactly = 1) { viewModel.undoRemoveSongFromQueue() }
    }

    @Test
    fun `the list goes along with the player`() {
        show()
        index = 12
        compose.waitForIdle()
        song("Song number 12").assertIsDisplayed()
        // Hidden it waits, but it goes too.
        visible = false
        showPlayed.value = true
        compose.waitForIdle()
        index = 20
        compose.waitForIdle()
        song("Song number 20").assertIsDisplayed()
    }
}

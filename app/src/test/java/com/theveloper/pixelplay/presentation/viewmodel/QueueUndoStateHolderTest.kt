package com.theveloper.pixelplay.presentation.viewmodel

import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.utils.MediaItemBuilder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Songs go out of the queue one by one or several at once, and Undo puts every one back where it was. */
@OptIn(ExperimentalCoroutinesApi::class)
class QueueUndoStateHolderTest {

    private val holder = QueueUndoStateHolder()

    /** The ids in the player's queue. */
    private val player = mutableListOf<String>()
    private var state = PlayerUiState()
    private val controller = mockk<MediaController>(relaxed = true)

    @BeforeEach
    fun setUp() {
        every { controller.mediaItemCount } answers { player.size }
        every { controller.getMediaItemAt(any()) } answers { item(player[firstArg()]) }
        every { controller.removeMediaItems(any(), any()) } answers { player.subList(firstArg(), secondArg()).clear() }
        every { controller.addMediaItems(any<Int>(), any()) } answers { player.addAll(firstArg(), secondArg<List<MediaItem>>().map { it.mediaId }) }
        mockkObject(MediaItemBuilder)
        every { MediaItemBuilder.build(any()) } answers { item(firstArg<Song>().id) }
    }

    @AfterEach
    fun tearDown() = unmockkObject(MediaItemBuilder)

    private fun item(id: String) = MediaItem.Builder().setMediaId(id).build()

    private fun queue(ids: String) {
        player.clear()
        player += ids.map { it.toString() }
        state = PlayerUiState(currentPlaybackQueue = player.map(::song).toImmutableList())
    }

    private fun song(id: String) = Song(
        id = id, title = id, artist = "", artistId = 1L, album = "", albumId = 1L, path = "", contentUriString = "",
        albumArtUriString = null, duration = 1L, mimeType = null, bitrate = null, sampleRate = null,
    )

    private fun TestScope.remove(vararg spots: Pair<Int, String>) = holder.removeFromQueue(
        backgroundScope, controller, spots.map { (index, id) -> QueueSpot(index, id) }, { state }, { state = it(state) },
    )

    private fun undo() = holder.undoRemoveSongFromQueue(controller, { state }, { state = it(state) })
    private val ids get() = player.joinToString("")

    @Test
    fun `one song goes and comes back`() = runTest {
        queue("abcd")
        remove(2 to "c")
        assertEquals("abd", ids)
        assertTrue(state.showQueueItemUndoBar)
        assertEquals(listOf("c"), state.removedQueueSongs.map { it.song.id })
        undo()
        assertEquals("abcd", ids)
        assertFalse(state.showQueueItemUndoBar)
        assertTrue(state.removedQueueSongs.isEmpty())
    }

    @Test
    fun `of two copies the one that was swiped goes`() = runTest {
        queue("abca")
        remove(3 to "a")
        assertEquals("abc", ids)
        undo()
        assertEquals("abca", ids)
    }

    @Test
    fun `without a place, or with an old one, the first one with the id goes`() = runTest {
        queue("abca")
        remove(-1 to "a")
        assertEquals("bca", ids)
        queue("abca")
        remove(9 to "c")
        assertEquals("aba", ids)
        queue("abca")
        remove(0 to "nobody")
        assertEquals("abca", ids)
        assertFalse(state.showQueueItemUndoBar)
    }

    @Test
    fun `several go at once, neighbours in one message, and all come back`() = runTest {
        queue("abcdefgh")
        remove(6 to "g", 1 to "b", 2 to "c", 3 to "d")
        assertEquals("aefh", ids)
        verify(exactly = 2) { controller.removeMediaItems(any(), any()) }
        undo()
        assertEquals("abcdefgh", ids)
        verify(exactly = 2) { controller.addMediaItems(any<Int>(), any()) }
        verify(exactly = 0) { controller.addMediaItem(any<Int>(), any()) }
    }

    @Test
    fun `thousands of songs are two messages to the player, there and back`() = runTest {
        player += (0..2_000).map { "s$it" }
        state = PlayerUiState(currentPlaybackQueue = player.map(::song).toImmutableList())
        val before = player.toList()
        remove(*(1..2_000).map { it to "s$it" }.toTypedArray())
        assertEquals(listOf("s0"), player)
        undo()
        assertEquals(before, player)
        verify(exactly = 1) { controller.removeMediaItems(any(), any()) }
        verify(exactly = 1) { controller.addMediaItems(any<Int>(), any()) }
    }

    @Test
    fun `both copies are chosen`() = runTest {
        queue("aba")
        remove(-1 to "a", -1 to "a")
        assertEquals("b", ids)
        undo()
        assertEquals("aba", ids)
    }

    @Test
    fun `the offer ends after four seconds, and a new one starts over`() = runTest {
        queue("abcd")
        remove(0 to "a")
        advanceTimeBy(3_000)
        remove(0 to "b")
        advanceTimeBy(3_000)
        assertTrue(state.showQueueItemUndoBar)
        assertEquals(listOf("b"), state.removedQueueSongs.map { it.song.id })
        advanceTimeBy(1_500)
        assertFalse(state.showQueueItemUndoBar)
        undo()
        assertEquals("cd", ids)
    }
}

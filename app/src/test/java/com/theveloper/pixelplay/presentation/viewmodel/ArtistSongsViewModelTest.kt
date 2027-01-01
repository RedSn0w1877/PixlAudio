package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.artist.CannedCatalog
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.data
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.song
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.MusicRepository
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Every song by an artist, when the connection goes and comes back. */
@OptIn(ExperimentalCoroutinesApi::class)
class ArtistSongsViewModelTest {
    @TempDir
    lateinit var folder: File
    private lateinit var catalog: CannedCatalog
    private val music = mockk<MusicRepository>(relaxed = true)
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val singer = listOf("11" to "Mira Vale")
    private var model: ArtistSongsViewModel? = null

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(main)
        catalog = CannedCatalog(folder)
        every { music.getArtistById(any()) } returns flowOf(null)
        every { music.getSongsForArtist(any()) } returns flowOf(emptyList())
    }

    @AfterEach
    fun tearDown() {
        runBlocking { model?.viewModelScope?.coroutineContext?.job?.cancelAndJoin() }
        Dispatchers.resetMain()
        main.close()
    }

    private fun open() = ArtistSongsViewModel(
        SavedStateHandle(mapOf("artistId" to "99", "name" to "Mira Vale", "online" to "11")), music, mockk(relaxed = true), catalog.pages(), mockk(relaxed = true), Dispatchers.Default,
    ).also { model = it }

    private suspend fun ArtistSongsViewModel.until(what: (ArtistSongsUi) -> Boolean) = withContext(Dispatchers.Default) { withTimeout(10_000) { ui.first(what) } }

    private fun songs(from: Int, count: Int = 20) = (from until from + count).map { song("$it", "Song ${'a' + it / 26}${'a' + it % 26}", singer) }.toTypedArray()

    @Test
    fun `without a connection it does not read for ever, and goes on when it is asked again`() = runBlocking {
        catalog.isOffline = true
        val model = open()
        // Somebody looks at the page all the time.
        val watching = launch(Dispatchers.Default) { model.ui.collect { } }
        val stopped = model.until { it.isStopped }
        assertFalse(stopped.isReading)
        assertEquals(0, stopped.count)

        catalog.isOffline = false
        catalog.answer("offset=0&", data(*songs(0)))
        model.again()
        val whole = model.until { it.count == 20 && !it.isReading }
        assertFalse(whole.isStopped)
        watching.cancelAndJoin()
    }

    @Test
    fun `what was found stays while the rest is asked for once more`() = runBlocking {
        catalog.answer("offset=0&", data(*songs(0), next = "more"))
        catalog.answer("offset=20&", "no answer")
        every { music.getSongsForArtist(any()) } returns flowOf(listOf(Song.emptySong().copy(id = "mine", title = "Rare", dateAdded = 1)))
        val model = open()
        val counts = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val watching = launch(Dispatchers.Default) { model.ui.collect { counts += it.count } }
        model.until { it.isStopped && it.count == 21 }
        counts.clear()
        catalog.slowMs = 50
        catalog.answer("offset=20&", data(*songs(20, 5)))
        model.again()
        assertEquals(26, model.until { it.count == 26 && !it.isReading }.count)
        assertTrue(counts.all { it >= 21 }, "$counts")
        watching.cancelAndJoin()
    }
}

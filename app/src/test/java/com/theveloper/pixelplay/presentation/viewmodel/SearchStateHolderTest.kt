package com.theveloper.pixelplay.presentation.viewmodel

import com.theveloper.pixelplay.data.blocking.BlockedArtistIndex
import com.theveloper.pixelplay.data.blocking.BlockedArtistsRepository
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.data.network.spotify.SpotifyTrack
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.searchhistory.FakeSearchHistoryDao
import com.theveloper.pixelplay.data.searchhistory.SearchHistoryKind
import com.theveloper.pixelplay.data.searchhistory.SearchHistoryRepository
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.youtube.InnerTubeClient
import com.theveloper.pixelplay.data.youtube.YouTubeSearchResult
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Library and network answer in their own time; what is shown is always the newest. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchStateHolderTest {

    private val music = mockk<MusicRepository>(relaxed = true)
    private val spotify = mockk<SpotifyRepository>(relaxed = true)
    private val tube = mockk<InnerTubeClient>(relaxed = true)
    private val blocked = mockk<BlockedArtistsRepository> { every { current } returns BlockedArtistIndex.EMPTY }
    private val dao = FakeSearchHistoryDao()
    private var now = 1_000L

    /** How long each of them takes for which words. */
    private val libraryTakes = HashMap<String, Long>()
    private var catalogTakes = 100L
    private var webTakes = 100L

    private fun TestScope.holder() = SearchStateHolder(
        music, SearchHistoryRepository(dao, { false }, { now++ }), spotify, mockk(relaxed = true), mockk(relaxed = true), tube, blocked, mockk(relaxed = true),
    ).also {
        every { music.searchAll(any(), any()) } answers {
            val (words, filter) = firstArg<String>() to secondArg<SearchFilterType>()
            flow {
                delay(libraryTakes[words] ?: 5L)
                emit(listOf(SearchResultItem.SongItem(queueSong("$words $filter", "$words $filter"))))
            }
        }
        coEvery { spotify.knownSpotifyIds() } returns setOf("owned")
        coEvery { spotify.searchCatalog(any(), any(), any()) } coAnswers {
            delay(catalogTakes)
            SpotifyRepository.CatalogSearchResults(listOf(SpotifyTrack("owned", "Owned"), SpotifyTrack("s ${firstArg<String>()}", "On Spotify")))
        }
        coEvery { tube.searchMusic(any(), any(), any()) } coAnswers {
            delay(webTakes)
            listOf(YouTubeSearchResult("y ${firstArg<String>()}", "On the web", "Somebody", null, 100))
        }
        it.background = StandardTestDispatcher(testScheduler)
        it.initialize(backgroundScope)
        runCurrent()
    }

    private fun SearchStateHolder.songs() = found.value.songs.map { it.id }
    private fun SearchStateHolder.online() = found.value.online.run { catalog.map { it.spotifyId } + web.map { it.videoId } }

    @Test
    fun `the library answers soon, the network when the typing pauses`() = runTest {
        val holder = holder()
        for (words in listOf("k", "ke", "ken", "kend")) {
            holder.performSearch(words)
            advanceTimeBy(80)
        }
        assertEquals("", holder.found.value.query, "nobody is asked while letters follow one another")
        assertTrue(holder.found.value.online.isSearching, "but it is known that something will come")
        advanceTimeBy(100)
        assertEquals(listOf("kend ALL"), holder.songs())
        assertEquals("kend", holder.found.value.query)
        assertTrue(holder.online().isEmpty())
        advanceTimeBy(500)
        assertEquals(listOf("s kend", "y kend"), holder.online(), "without what the library has")
        assertFalse(holder.found.value.online.isSearching)
        coVerify(exactly = 1) { spotify.searchCatalog(any(), any(), any()) }
        coVerify(exactly = 0) { music.searchAll("ken", any()) }
    }

    @Test
    fun `an old answer never takes the place of a newer one`() = runTest {
        val holder = holder()
        libraryTakes["slow"] = 2_000L
        catalogTakes = 3_000L
        holder.performSearch("slow")
        advanceTimeBy(700)
        holder.performSearch("slow songs")
        advanceTimeBy(200)
        assertEquals(listOf("slow songs ALL"), holder.songs())
        catalogTakes = 10L
        val seen = HashSet<String>()
        backgroundScope.launch { holder.found.collect { found -> seen += found.songs.map { it.id } + holder.online() } }
        advanceTimeBy(10_000)
        assertEquals(setOf("slow songs ALL", "s slow songs", "y slow songs"), seen)
    }

    @Test
    fun `an empty field empties the page at once, and nothing comes after it`() = runTest {
        val holder = holder()
        holder.performSearch("kend")
        advanceTimeBy(1_000)
        holder.performSearch("kendr")
        holder.performSearch("  ")
        assertEquals(SearchFound(), holder.found.value)
        advanceTimeBy(5_000)
        assertEquals(SearchFound(), holder.found.value)
    }

    @Test
    fun `songs online stay until there are others, unless the words are quite different`() = runTest {
        val holder = holder()
        holder.performSearch("kend")
        advanceTimeBy(1_000)
        holder.performSearch("kendrick")
        advanceTimeBy(300)
        assertEquals(listOf("kendrick ALL"), holder.songs())
        assertEquals(listOf("s kend", "y kend"), holder.online())
        advanceTimeBy(1_000)
        assertEquals(listOf("s kendrick", "y kendrick"), holder.online())
        holder.performSearch("abba")
        assertTrue(holder.online().isEmpty())
    }

    @Test
    fun `another filter asks the library at once and leaves the network alone`() = runTest {
        val holder = holder()
        holder.performSearch("kend")
        advanceTimeBy(1_000)
        holder.updateSearchFilter(SearchFilterType.ARTISTS)
        assertEquals(SearchFilterType.ALL, holder.found.value.filter, "what is shown says what it is")
        advanceTimeBy(20)
        assertEquals(SearchFilterType.ARTISTS, holder.found.value.filter)
        assertEquals(listOf("kend ARTISTS"), holder.songs())
        assertEquals(listOf("s kend", "y kend"), holder.online())
        holder.updateSearchFilter(SearchFilterType.ARTISTS)
        holder.updateSearchFilter(SearchFilterType.ALL)
        advanceTimeBy(2_000)
        coVerify(exactly = 1) { spotify.searchCatalog(any(), any(), any()) }
        coVerify(exactly = 1) { tube.searchMusic(any(), any(), any()) }
    }

    @Test
    fun `a filter without words asks nobody`() = runTest {
        val holder = holder()
        holder.updateSearchFilter(SearchFilterType.SONGS)
        advanceTimeBy(2_000)
        coVerify(exactly = 0) { music.searchAll(any(), any()) }
    }

    /** The catalogue stands first. What the others found would be pushed down by it. */
    @Test
    fun `the web waits a moment for the catalogue, but not for long`() = runTest {
        val holder = holder()
        webTakes = 50L
        catalogTakes = 600L
        holder.performSearch("kend")
        advanceTimeBy(420 + 300)
        assertTrue(holder.online().isEmpty())
        advanceTimeBy(400)
        assertEquals(listOf("s kend", "y kend"), holder.online())
        catalogTakes = 9_000L
        holder.performSearch("abba")
        advanceTimeBy(420 + 50 + 1_500 + 10)
        assertEquals(listOf("y abba"), holder.online())
        assertEquals("y abba", holder.found.value.online.top?.id)
        assertTrue(holder.found.value.online.isSearching)
        advanceTimeBy(9_000)
        assertEquals(listOf("s abba", "y abba"), holder.online())
        assertEquals("y abba", holder.found.value.online.top?.id, "the card stays what it was")
    }

    @Test
    fun `without a connection it says so, and tries again when asked`() = runTest {
        val holder = holder()
        // The catalogue is silent about its troubles.
        coEvery { spotify.searchCatalog(any(), any(), any()) } returns SpotifyRepository.CatalogSearchResults()
        coEvery { tube.searchMusic(any(), any(), any()) } throws IOException("offline")
        holder.performSearch("kend")
        advanceTimeBy(1_000)
        assertEquals(listOf("kend ALL"), holder.songs(), "the library does not need one")
        holder.found.value.online.run { assertTrue(failed && !isSearching && isEmpty) }
        coEvery { tube.searchMusic(any(), any(), any()) } returns listOf(YouTubeSearchResult("y", "On the web", "Somebody", null, 100))
        holder.searchOnlineAgain()
        assertTrue(holder.found.value.online.isSearching)
        advanceTimeBy(1_000)
        assertEquals(listOf("y"), holder.online())
        assertFalse(holder.found.value.online.failed)
    }

    @Test
    fun `one that fails does not take the other along`() = runTest {
        val holder = holder()
        coEvery { spotify.searchCatalog(any(), any(), any()) } throws IOException("signed out")
        holder.performSearch("kend")
        advanceTimeBy(1_000)
        assertEquals(listOf("y kend"), holder.online())
        assertFalse(holder.found.value.online.failed)
    }

    @Test
    fun `a library that cannot be read shows nothing, and the next words work`() = runTest {
        val holder = holder()
        every { music.searchAll("bad", any()) } returns flow { throw IllegalStateException("no such table") }
        holder.performSearch("bad")
        advanceTimeBy(300)
        assertEquals("bad", holder.found.value.query)
        assertTrue(holder.found.value.hasNothingOwned)
        holder.performSearch("bad bunny")
        advanceTimeBy(300)
        assertEquals(listOf("bad bunny ALL"), holder.songs())
    }

    @Test
    fun `it answers again when the library changes`() = runTest {
        val holder = holder()
        val library = MutableStateFlow(listOf<SearchResultItem>(SearchResultItem.SongItem(queueSong("a", "kend a"))))
        every { music.searchAll("kend", any()) } returns library
        holder.performSearch("kend")
        advanceTimeBy(1_000)
        library.value = library.value + SearchResultItem.SongItem(queueSong("b", "kend b"))
        runCurrent()
        assertEquals(listOf("a", "b"), holder.songs())
        assertEquals(listOf("s kend", "y kend"), holder.online())
    }

    @Test
    fun `a tapped song is on its way until it is in the library`() = runTest {
        val holder = holder()
        holder.performSearch("kend")
        advanceTimeBy(1_000)
        coEvery { spotify.importYouTubeMusicTracks(any()) } coAnswers {
            delay(500)
            1
        }
        every { spotify.youTubeMusicSyntheticId(any()) } returns "synthetic"
        every { music.getSong(any()) } returns flowOf(queueSong("played"))
        var played: String? = null
        backgroundScope.launch { played = holder.playYouTubeMusicTrack("y kend")?.id }
        runCurrent()
        assertEquals(setOf("y kend"), holder.fetching.value)
        advanceTimeBy(600)
        assertEquals("played", played)
        assertTrue(holder.fetching.value.isEmpty())
        assertEquals(listOf("s kend"), holder.online())
        assertNull(holder.playYouTubeMusicTrack("unknown"))
    }

    // ---- What was searched before

    @Test
    fun `recent songs and albums say whose they are`() = runTest {
        val holder = holder()
        every { music.getSongsByIds(listOf("7")) } returns flowOf(listOf(queueSong("7", "Espresso", "Sabrina Carpenter")))
        every { music.getAlbumById(3L) } returns flowOf(Album(3L, "Currents", "Tame Impala", 2015, 0L, null, 13))
        holder.onSearchResultOpened("esp", SearchHistoryKind.SONG, "7", "Espresso", null)
        until { holder.searchHistory.value.size == 1 }
        holder.onSearchResultOpened("curr", SearchHistoryKind.ALBUM, "3", "Currents", null)
        until { holder.searchHistory.value.size == 2 }
        holder.onSearchResultOpened("clai", SearchHistoryKind.ARTIST, "9", "Clairo", null)
        until { holder.searchHistory.value.size == 3 }
        holder.onSearchQuerySubmitted("gym")
        until { holder.searchHistory.value.size == 4 }
        assertEquals(listOf("gym" to null, "Clairo" to null, "Currents" to "Tame Impala", "Espresso" to "Sabrina Carpenter"), holder.searchHistory.value.map { it.title to it.artist })
    }

    @Test
    fun `remove, clear and undo`() = runTest {
        val holder = holder()
        // Two spellings of one artist: one row on the page.
        holder.onSearchResultOpened("bey", SearchHistoryKind.ARTIST, "9", "Beyoncé", null)
        until { holder.searchHistory.value.size == 1 }
        holder.onSearchResultOpened("beyonce", SearchHistoryKind.ARTIST, "9", "Beyoncé", null)
        until { holder.searchHistory.value.size == 2 }
        holder.onSearchQuerySubmitted("gym")
        until { holder.searchHistory.value.size == 3 }
        holder.deleteSearchHistoryItem("beyonce")
        until { dao.rows.size == 1 }
        assertEquals(listOf("gym"), holder.searchHistory.value.map { it.query })
        holder.undoSearchHistoryRemoval()
        until { holder.searchHistory.value.size == 3 }
        holder.clearSearchHistory()
        until { dao.rows.isEmpty() }
        assertTrue(holder.searchHistory.value.isEmpty())
        holder.undoSearchHistoryRemoval()
        until { holder.searchHistory.value.size == 3 }
    }

    /** Somebody forgets everything while the artists of the rows are still being looked up. */
    @Test
    fun `a slow look at the history does not bring back what was cleared`() = runTest {
        val holder = holder()
        every { music.getAlbumById(3L) } returns flow {
            delay(1_000)
            emit(null)
        }
        holder.onSearchResultOpened("curr", SearchHistoryKind.ALBUM, "3", "Currents", null)
        until { dao.rows.size == 1 }
        repeat(20) {
            Thread.sleep(5)
            runCurrent()
        }
        holder.clearSearchHistory()
        until { dao.rows.isEmpty() }
        advanceTimeBy(2_000)
        assertTrue(holder.searchHistory.value.isEmpty())
    }

    /** The history has threads of its own, which the test's clock does not know. */
    private fun TestScope.until(isSo: () -> Boolean) {
        repeat(400) {
            runCurrent()
            if (isSo()) return
            Thread.sleep(5)
        }
        throw AssertionError("It never came to that")
    }

    @Test
    fun `the field is asked for until it has the keyboard`() = runTest {
        val holder = holder()
        assertFalse(holder.fieldWanted.value)
        holder.askForField()
        assertTrue(holder.fieldWanted.value)
        holder.fieldGiven()
        assertFalse(holder.fieldWanted.value)
    }
}

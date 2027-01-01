package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.artist.CannedCatalog
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.LOGO_11
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.album
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.artist
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.found
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.letters
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.song
import com.theveloper.pixelplay.data.artist.CatalogSongs
import com.theveloper.pixelplay.data.artist.LibraryArtists
import com.theveloper.pixelplay.data.artist.LovedArtists
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.ArtistImageRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.presentation.components.newlook.PageHint
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** The page of an artist over the library and a canned catalogue: what comes at once, what comes later, and what never moves. */
@OptIn(ExperimentalCoroutinesApi::class)
class ArtistDetailViewModelTest {
    @TempDir
    lateinit var folder: File
    private lateinit var catalog: CannedCatalog

    private val artistNow = MutableStateFlow<Artist?>(Artist(5L, "Mira Vale", 2))
    private val songsNow = MutableStateFlow(listOf(mine("a", "Paper Boats"), mine("b", "Rare")))
    private val music = mockk<MusicRepository>(relaxed = true)
    private val images = mockk<ArtistImageRepository>(relaxed = true)
    private val themes = mockk<ThemeStateHolder>(relaxed = true)
    private val catalogSongs = mockk<CatalogSongs>(relaxed = true)
    private val loved = mockk<LovedArtists>(relaxed = true)
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val opened = ArrayList<ArtistDetailViewModel>()
    private val lovedKeys = MutableStateFlow(emptySet<String>())

    private fun mine(id: String, title: String, favorite: Boolean = false) =
        Song.emptySong().copy(id = id, title = title, artist = "Mira Vale", album = "Boat House", albumId = 1L, isFavorite = favorite, dateAdded = 1)

    @BeforeEach
    fun setUp() {
        // Real time: in the time of a test, which skips every wait, the patience with the catalogue would be over at once.
        Dispatchers.setMain(main)
        catalog = CannedCatalog(folder)
        catalog.answer("search?types=songs", found(song("1", "Paper Boats", listOf("11" to "Mira Vale"))))
        catalog.answer(
            "/artists/11?",
            artist(
                "11", "Mira Vale", lettering = 1200 to 300, bio = "She grew up by the sea and sings about it.",
                songs = listOf(song("1", "Paper Boats", listOf("11" to "Mira Vale")), song("2", "Anchor", listOf("11" to "Mira Vale"))),
                albums = listOf(album("a1", "Boat House", "2025-03-01")), latest = album("a1", "Boat House", "2025-03-01"), similar = listOf("44" to "Nils Ahlin"),
            ),
        )
        catalog.picturesByName["theirs"] = letters()
        catalog.files[LOGO_11] = "theirs".toByteArray()
        every { music.getArtistById(any()) } returns flowOf(null)
        every { music.getArtistById(5L) } returns artistNow
        every { music.getSongsForArtist(5L) } returns songsNow
        coEvery { music.getArtistIdByName(any()) } returns null
        coEvery { images.getEffectiveArtistImageUrl(any(), any()) } returns "https://cdn/first-hit.jpg"
        every { loved.keys } returns lovedKeys
    }

    @AfterEach
    fun tearDown() {
        runBlocking { opened.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() } }
        Dispatchers.resetMain()
        main.close()
    }

    private fun open(vararg arguments: Pair<String, String?> = arrayOf("artistId" to "5")): ArtistDetailViewModel {
        val pages = catalog.pages()
        return ArtistDetailViewModel(
            context = mockk(relaxed = true), musicRepository = music, artistImageRepository = images, engagementDao = mockk(relaxed = true), pages = pages,
            catalogSongs = catalogSongs, library = LibraryArtists(pages, music, mockk(relaxed = true) { coEvery { isrcFor(any()) } returns null }), loved = loved,
            themeStateHolder = themes, savedStateHandle = SavedStateHandle(mapOf(*arguments)),
        ).also { opened += it }
    }

    private suspend fun ArtistDetailViewModel.until(what: (ArtistDetailUiState) -> Boolean): ArtistDetailUiState =
        withContext(Dispatchers.Default) { withTimeout(15_000) { uiState.first(what) } }

    @Test
    fun `the library's artist gets page, lettering and picture of the right one`() = runBlocking {
        val state = open().until { it.parts != null && it.look is NameLook.Drawn && it.effectiveImageUrl != null }
        assertEquals("11", state.onlineId)
        assertEquals("a", state.parts!!.top[0].song.id)
        assertEquals("Pop · Lund", state.parts.line)
        assertEquals("https://a.mzstatic.com/11/1200x1200bb.jpg", state.effectiveImageUrl)
        // Before they are shown.
        coVerify { catalogSongs.register(match { tracks -> tracks.map { it.title } == listOf("Paper Boats", "Anchor") }) }
        coVerify(timeout = 5_000) { images.setSureArtistImage(5L, "Mira Vale", "https://a.mzstatic.com/11/1200x1200bb.jpg") }
        coVerify(exactly = 0) { images.getEffectiveArtistImageUrl(any(), any()) }
    }

    @Test
    fun `an artist of the same name whose songs are others stays the library's own`() = runBlocking {
        songsNow.value = listOf(mine("x", "Loud Engines"), mine("y", "Iron"))
        val state = open().until { it.parts != null && it.look != NameLook.Unknown && it.effectiveImageUrl != null }
        assertNull(state.onlineId)
        assertEquals(NameLook.Written, state.look)
        assertEquals(listOf("x", "y"), state.parts!!.top.map { it.song.id }.sorted())
        assertEquals("https://cdn/first-hit.jpg", state.effectiveImageUrl)
    }

    @Test
    fun `without a connection the page is complete from the library, and the second time from the disk`() = runBlocking {
        catalog.isOffline = true
        val alone = open().until { it.parts != null && it.look != NameLook.Unknown }
        assertEquals(listOf("Boat House"), alone.parts!!.albums.map { it.title })
        assertNull(alone.parts.latest)

        catalog.isOffline = false
        open().until { it.look is NameLook.Drawn }
        catalog.isOffline = true
        val again = open().until { it.parts != null && it.look != NameLook.Unknown }
        assertTrue(again.look is NameLook.Drawn)
        assertEquals("Boat House", again.parts!!.latest?.title)
        assertEquals("She grew up by the sea and sings about it.", again.parts.about)
    }

    @Test
    fun `an artist the library has nothing of opens by a song, or by the id`() = runBlocking {
        val bySong = open("artistId" to "99", "name" to "Mira Vale", "song" to "Paper Boats").until { it.parts != null }
        assertNull(bySong.artist)
        assertEquals("11", bySong.onlineId)
        assertEquals(2, bySong.parts!!.top.size)
        val byId = open("artistId" to "99", "name" to "Mira Vale", "online" to "11").until { it.parts != null }
        assertEquals("11", byId.onlineId)
    }

    @Test
    fun `a similar artist with the name of one in the library is not mixed up with them`() = runBlocking {
        catalog.answer("/artists/22?", artist("22", "Mira Vale", songs = listOf(song("7", "Loud Engines", listOf("22" to "Mira Vale")))))
        val state = open("artistId" to "5", "name" to "Mira Vale", "online" to "22").until { it.parts != null }
        assertEquals("22", state.onlineId)
        assertNull(state.artist)
        assertEquals(listOf("Loud Engines"), state.parts!!.top.map { it.title })
        assertTrue(state.songs.isEmpty())
    }

    @Test
    fun `any write to the library asks nobody again and moves nothing`() = runBlocking {
        val model = open()
        val before = model.until { it.parts != null && it.look is NameLook.Drawn && it.effectiveImageUrl != null }
        val asked = catalog.asked.size
        artistNow.value = artistNow.value!!.copy(imageUrl = "https://cdn/first-hit.jpg")
        songsNow.value = listOf(mine("a", "Paper Boats", favorite = true), mine("b", "Rare"))
        val after = model.until { state -> state.parts!!.top[0].song.isFavorite }
        assertEquals(before.parts!!.top.map { it.song.id }, after.parts!!.top.map { it.song.id })
        assertSame(before.parts.albums, after.parts.albums)
        assertEquals(before.effectiveImageUrl, after.effectiveImageUrl)
        assertEquals(asked, catalog.asked.size)
    }

    @Test
    fun `the listener's own picture stays`() = runBlocking {
        artistNow.value = artistNow.value!!.copy(customImageUri = "/data/own.jpg")
        val state = open().until { it.parts != null && it.look is NameLook.Drawn }
        assertEquals("/data/own.jpg", state.effectiveImageUrl)
        coVerify(exactly = 0) { images.setSureArtistImage(any(), any(), any()) }
    }

    @Test
    fun `play takes what most people know first and then all the library has`() = runBlocking {
        val model = open()
        model.until { it.parts != null }
        assertEquals(listOf("Paper Boats", "Anchor", "Rare"), model.songsToPlay(isOnline = true).map { it.title })
        model.removeSong("a")
        assertFalse(model.uiState.value.parts!!.top.any { it.song.id == "a" })
    }

    /** Files of the phone have no id for streaming. */
    @Test
    fun `without a connection what is on the phone plays first, and a shuffled queue holds nothing else`() = runBlocking {
        open().until { it.look is NameLook.Drawn }
        catalog.isOffline = true
        val model = open()
        model.until { it.parts != null }
        assertEquals(listOf("Paper Boats", "Rare", "Anchor"), model.songsToPlay(isOnline = false).map { it.title })
        assertEquals(listOf("Paper Boats", "Rare"), model.songsToShuffle(isOnline = false).map { it.title })
        // Nothing of an artist is on the phone: then all of it is tried, and the player says what is wrong.
        val outside = open("artistId" to "99", "name" to "Mira Vale", "online" to "11")
        outside.until { it.parts != null }
        assertEquals(2, outside.songsToShuffle(isOnline = false).size)
    }

    // ---- An answer that takes its time

    @Test
    fun `the library's songs are there after a second, and what comes late moves none of them`() = runBlocking {
        catalog.slowMs = 1_500
        val model = open()
        val first = model.until { it.parts != null }
        assertEquals(listOf("a", "b"), first.parts!!.top.map { it.song.id })
        assertNull(first.onlineId)
        val late = model.until { it.onlineId == "11" }
        assertEquals(first.parts.top, late.parts!!.top)
        assertEquals(first.parts.albums, late.parts.albums.take(first.parts.albums.size))
        assertNull(late.parts.latest)
        assertEquals("She grew up by the sea and sings about it.", late.parts.about)
    }

    @Test
    fun `an artist outside the library gets everything, however long it takes`() = runBlocking {
        catalog.slowMs = 1_500
        val model = open("artistId" to "99", "name" to "Mira Vale", "online" to "11")
        assertTrue(model.until { it.isAsking }.parts == null)
        val state = model.until { it.parts != null }
        assertEquals(listOf("Paper Boats", "Anchor"), state.parts!!.top.map { it.title })
        assertEquals("Boat House", state.parts.latest?.title)
        assertEquals(2, model.songsToPlay(isOnline = true).size)
    }

    @Test
    fun `one that is known to be nobody does not ask, and has no empty places`() = runBlocking {
        songsNow.value = listOf(mine("x", "Loud Engines"), mine("y", "Iron"))
        open().until { it.parts != null && it.look != NameLook.Unknown }
        val asked = catalog.asked.size
        catalog.slowMs = 60_000
        val again = open()
        assertFalse(again.until { it.parts != null }.isAsking)
        assertEquals(asked, catalog.asked.size)
    }

    // ---- Two of one name

    private fun theBand() {
        catalog.answer("term=Mira%20Vale%20Loud%20Engines", found(song("7", "Loud Engines", listOf("22" to "Mira Vale"))))
        catalog.answer("/artists/22?", artist("22", "Mira Vale", songs = listOf(song("7", "Loud Engines", listOf("22" to "Mira Vale")))))
    }

    @Test
    fun `two of one name, each opened by a song of their own, one after the other`() = runBlocking {
        theBand()
        suspend fun by(title: String) = open("artistId" to "99", "name" to "Mira Vale", "song" to title).until { it.parts != null }
        assertEquals("11", by("Paper Boats").onlineId)
        assertEquals("22", by("Loud Engines").onlineId)
        assertEquals("11", by("Paper Boats").onlineId)
    }

    @Test
    fun `a song of somebody else of the name is not taken for the library's artist`() = runBlocking {
        theBand()
        for (round in 1..2) {
            val other = open("artistId" to "5", "name" to "Mira Vale", "song" to "Loud Engines").until { it.parts != null }
            assertEquals("22", other.onlineId)
            assertTrue(other.isAnother)
            assertNull(other.artist)
            assertEquals(listOf("Loud Engines"), other.parts!!.top.map { it.title })
        }
        // And one of the same artist that the library lacks leads to the library's.
        catalog.answer("term=Mira%20Vale%20Anchor", found(song("2", "Anchor", listOf("11" to "Mira Vale"))))
        val same = open("artistId" to "5", "name" to "Mira Vale", "song" to "Anchor").until { it.parts != null }
        assertEquals("11", same.onlineId)
        assertFalse(same.isAnother)
        assertEquals("a", same.parts!!.top[0].song.id)
    }

    @Test
    fun `any write to the library does not bring its artist back to the page of another`() = runBlocking {
        theBand()
        val model = open("artistId" to "5", "name" to "Mira Vale", "online" to "22")
        model.until { it.parts != null && it.isAnother }
        songsNow.value = listOf(mine("a", "Paper Boats", favorite = true), mine("b", "Rare"))
        withContext(Dispatchers.Default) { kotlinx.coroutines.delay(300) }
        assertTrue(model.uiState.value.songs.isEmpty())
        assertEquals("22", model.uiState.value.onlineId)
    }

    // ---- The photo of what was tapped

    @Test
    fun `the photo that was tapped stays until the page's own is there, and without a connection for good`() = runBlocking {
        PageHints.putArtist(PageHints.online("11"), PageHint("Mira Vale", "https://a.mzstatic.com/small.jpg"))
        val pictures = java.util.concurrent.CopyOnWriteArrayList<String?>()
        val model = open("artistId" to "99", "name" to "Mira Vale", "online" to "11")
        val watching = launch(Dispatchers.Default) { model.uiState.collect { pictures += it.effectiveImageUrl } }
        model.until { it.effectiveImageUrl == "https://a.mzstatic.com/11/1200x1200bb.jpg" }
        watching.cancelAndJoin()
        assertTrue(pictures.none { it == null }, "$pictures")

        folder.resolve("page").deleteRecursively()
        catalog.isOffline = true
        val offline = open("artistId" to "99", "name" to "Mira Vale", "online" to "11").until { it.parts != null && it.look != NameLook.Unknown }
        assertEquals("https://a.mzstatic.com/small.jpg", offline.effectiveImageUrl)
    }

    @Test
    fun `the heart is the artist's, whatever the case of the name`() = runBlocking {
        val model = open()
        model.until { it.parts != null }
        lovedKeys.value = setOf("mira vale")
        assertTrue(withContext(Dispatchers.Default) { withTimeout(5_000) { model.isLoved.first { it } } })
    }

    @Test
    fun `without a name and without an entry there is no page`() = runBlocking {
        assertNotNull(open("artistId" to "99").until { !it.isLoading }.error)
        assertNotNull(open("artistId" to "no number").until { !it.isLoading }.error)
    }

    @Test
    fun `screen input comparison ignores only the stored image url of an artist without a custom image`() {
        val artist = Artist(5L, "Mira Vale", 2)
        val songs = listOf(mine("a", "Paper Boats"))
        assertTrue(isSameArtistScreenInput(artist, songs, artist.copy(imageUrl = "x"), songs))
        assertFalse(isSameArtistScreenInput(artist, songs, artist.copy(name = "Other"), songs))
        assertFalse(isSameArtistScreenInput(artist, songs, artist.copy(customImageUri = "/c.jpg"), songs))
        assertFalse(isSameArtistScreenInput(artist, songs, artist, listOf(mine("a", "Paper Boats", favorite = true))))
        assertTrue(isSameArtistScreenInput(null, songs, null, songs))
        assertFalse(isSameArtistScreenInput(null, songs, artist, songs))
    }
}

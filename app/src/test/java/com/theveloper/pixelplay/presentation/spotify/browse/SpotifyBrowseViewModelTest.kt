package com.theveloper.pixelplay.presentation.spotify.browse

import com.theveloper.pixelplay.data.blocking.BlockedArtistsRepository
import com.theveloper.pixelplay.data.network.spotify.SpotifyAlbumFull
import com.theveloper.pixelplay.data.network.spotify.SpotifyArtistFull
import com.theveloper.pixelplay.data.network.spotify.SpotifyTrack
import com.theveloper.pixelplay.data.spotify.SpotifyAuthManager
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Answers arrive late and out of order; each may only end up on the page that asked for it. */
@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyBrowseViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val artist = SpotifyArtistFull(id = "artist", name = "Marlow Hayes")
    private val album = SpotifyAlbumFull(id = "album", name = "Good Bones")

    private fun track(id: String) = SpotifyTrack(id = id, name = "Song $id")

    private val repository = mockk<SpotifyRepository>(relaxed = true) {
        every { isLoggedIn } returns MutableStateFlow(true)
        coEvery { getMyTopTracks(any()) } returns listOf(track("top"))
        coEvery { getMyTopArtists(any()) } returns listOf(artist)
        coEvery { getArtistTopTracks(any(), any()) } returns listOf(track("artist's"))
        coEvery { getArtistAlbums(any()) } returns emptyList()
        coEvery { getAlbumTracks(any()) } returns listOf(track("album's"))
    }
    private var missingScopes: Set<String>? = emptySet()
    private val auth = mockk<SpotifyAuthManager>(relaxed = true) { every { missingScopes(any()) } answers { missingScopes } }
    private val blocked = mockk<BlockedArtistsRepository>(relaxed = true) { every { current } returns mockk(relaxed = true) }

    @BeforeEach fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterEach fun tearDown() = Dispatchers.resetMain()

    private fun browse(test: suspend TestScope.(SpotifyBrowseViewModel) -> Unit) = runTest(dispatcher) {
        test(SpotifyBrowseViewModel(mockk(relaxed = true), repository, auth, blocked))
    }

    private fun results(id: String) = SpotifyRepository.CatalogSearchResults(tracks = listOf(track(id)))

    @Test
    fun `typing over a running search says nothing about the search that was given up`() = browse { model ->
        coEvery { repository.searchCatalog("da", any(), any()) } coAnswers { delay(5_000); results("da") }
        coEvery { repository.searchCatalog("daf", any(), any()) } coAnswers { delay(1_000); results("daf") }
        advanceUntilIdle()
        model.onQueryChange("da")
        advanceTimeBy(1_000)
        model.onQueryChange("daf")
        runCurrent()
        assertNull(model.uiState.value.message)
        assertTrue(model.uiState.value.isLoading)
        advanceUntilIdle()
        assertEquals(listOf("daf"), model.uiState.value.tracks.map { it.id })
        assertFalse(model.uiState.value.isLoading)
    }

    @Test
    fun `a late home answer stays off the artist's page`() = browse { model ->
        coEvery { repository.getMyTopTracks(any()) } coAnswers { delay(1_000); listOf(track("top")) }
        coEvery { repository.getArtistTopTracks(any(), any()) } coAnswers { delay(3_000); listOf(track("artist's")) }
        runCurrent()
        model.openArtist(artist)
        advanceTimeBy(2_000)
        assertTrue(model.uiState.value.isLoading)
        advanceUntilIdle()
        assertEquals(listOf("artist's"), model.uiState.value.tracks.map { it.id })
    }

    @Test
    fun `an album left before it answered does not follow the listener home`() = browse { model ->
        coEvery { repository.getAlbumTracks(any()) } coAnswers { delay(5_000); listOf(track("album's")) }
        advanceUntilIdle()
        model.openAlbum(album)
        runCurrent()
        assertTrue(model.goBack())
        advanceUntilIdle()
        assertEquals(BrowseLevel.Home, model.uiState.value.level)
        assertEquals(listOf("top"), model.uiState.value.tracks.map { it.id })
    }

    @Test
    fun `empty lists mean a missing permission only when it is missing`() {
        coEvery { repository.getMyTopTracks(any()) } returns emptyList()
        coEvery { repository.getMyTopArtists(any()) } returns emptyList()
        browse { model -> advanceUntilIdle(); assertFalse(model.uiState.value.topReadDenied) }
        missingScopes = setOf("user-top-read")
        browse { model -> advanceUntilIdle(); assertTrue(model.uiState.value.topReadDenied) }
    }

    @Test
    fun `a failed request is an empty answer, not a crash`() = browse { model ->
        coEvery { repository.getAlbumTracks(any()) } throws IllegalStateException("odd answer")
        advanceUntilIdle()
        model.openAlbum(album)
        advanceUntilIdle()
        assertTrue(model.uiState.value.tracks.isEmpty())
        assertFalse(model.uiState.value.isLoading)
    }
}

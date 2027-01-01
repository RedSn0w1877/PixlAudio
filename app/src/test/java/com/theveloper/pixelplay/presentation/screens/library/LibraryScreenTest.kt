package com.theveloper.pixelplay.presentation.screens.library

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.navigation.NavController
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.data.preferences.LibraryNavigationMode
import com.theveloper.pixelplay.data.worker.SyncProgress
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowLayerHost
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.screens.LibraryScreen
import com.theveloper.pixelplay.presentation.viewmodel.AiAvailability
import com.theveloper.pixelplay.presentation.viewmodel.LibraryViewModel
import com.theveloper.pixelplay.presentation.viewmodel.MultiSelectionStateHolder
import com.theveloper.pixelplay.presentation.viewmodel.PlayerSheetState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistSelectionStateHolder
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SongInfoBottomSheetViewModel
import com.theveloper.pixelplay.presentation.viewmodel.StablePlayerState
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The library as the app shows it, over pretended ViewModels: every touch reaches what it is meant for. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class LibraryScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val covers = PlayerPageCovers()
    private val player = mockk<PlayerViewModel>(relaxed = true)
    private val library = mockk<LibraryViewModel>(relaxed = true)
    private val playlists = mockk<PlaylistViewModel>(relaxed = true)
    private val info = mockk<SongInfoBottomSheetViewModel>(relaxed = true)
    private val nav = mockk<NavController>(relaxed = true)

    private val tab = MutableStateFlow(LibraryTabId.SONGS)
    private val tabs = MutableStateFlow(listOf("SONGS", "ALBUMS", "ARTIST", "PLAYLISTS", "LIKED"))
    private val ui = MutableStateFlow(PlayerUiState(isLoadingInitialSongs = false, isLoadingLibraryCategories = false))
    private val stable = MutableStateFlow(StablePlayerState())
    private val sorting = MutableStateFlow(false)
    private val instrumental = MutableStateFlow(false)
    private val mode = MutableStateFlow(LibraryNavigationMode.TAB_ROW)
    private val songSelection = MultiSelectionStateHolder(mockk(relaxed = true), mockk(relaxed = true))
    private val playlistSelection = PlaylistSelectionStateHolder()
    private val syncing = MutableStateFlow(false)

    @Before
    fun setUp() {
        covers.install()
        every { player.lastLibraryTabIndexFlow } returns MutableStateFlow(0)
        every { player.favoriteSongIds } returns MutableStateFlow(emptySet())
        every { player.currentLibraryTabId } returns tab
        every { player.libraryTabsFlow } returns tabs
        every { player.onLibraryTabSelected(any()) } answers { tab.value = LibraryTabId.fromStorageKey(tabs.value[firstArg()]) }
        every { player.libraryNavigationMode } returns mode
        every { player.sheetState } returns MutableStateFlow(PlayerSheetState.COLLAPSED)
        every { player.syncManager.isFetchingChanges } returns flowOf(false)
        every { player.syncManager.isSyncing } returns syncing
        every { player.syncManager.syncProgress } returns MutableStateFlow(SyncProgress(isRunning = true, phase = SyncProgress.SyncPhase.SYNCING_CLOUD))
        every { player.selectedSongForInfo } returns MutableStateFlow(null)
        every { player.isSortingSheetVisible } returns sorting
        every { player.showSortingSheet() } answers { sorting.value = true }
        every { player.hideSortingSheet() } answers { sorting.value = false }
        every { player.playerUiState } returns ui
        every { player.stablePlayerState } returns stable
        every { player.hasActiveAiProviderApiKey } returns MutableStateFlow(true)
        every { player.aiAvailability } returns MutableStateFlow(AiAvailability.Checking)
        every { player.isGeneratingAiPlaylist } returns MutableStateFlow(false)
        every { player.aiError } returns MutableStateFlow(null)
        every { player.multiSelectionStateHolder } returns songSelection
        every { player.playlistSelectionStateHolder } returns playlistSelection
        every { player.navBarCompactMode } returns MutableStateFlow(false)
        every { player.instrumentalizedOnly } returns instrumental
        every { player.toggleInstrumentalizedOnly() } answers { instrumental.value = !instrumental.value }
        every { player.songCountFlow } returns MutableStateFlow(28)
        every { player.albumsFlow } returns MutableStateFlow(ApprovedAlbums.toImmutableList())
        every { player.artistsFlow } returns MutableStateFlow(ApprovedArtists.toImmutableList())
        every { player.scrollToIndexEvent } returns MutableSharedFlow()
        every { player.availableSortOptions } returns MutableStateFlow(SortOption.SONGS)
        every { player.themeStateHolder.peekPlayerSchemes(any()) } returns null
        coEvery { player.themeStateHolder.pageSchemes(any()) } answers { covers.schemes(queueSong(firstArg<String>().substringAfterLast('/'))).vivid }
        every { player.observeSongs(any()) } answers { flowOf(firstArg<List<String>>().map { queueSong(it) }) }
        coEvery { player.getSongsForCurrentFavoriteSelection() } returns ApprovedSongs.reversed()
        coEvery { player.getSongsForCurrentLibrarySelection() } returns ApprovedSongs

        every { library.isLoadingLibrary } returns MutableStateFlow(false)
        every { library.songsPagingFlow } returns flowOf(PagingData.from(ApprovedSongs, Loaded))
        every { library.favoritesPagingFlow } returns flowOf(PagingData.from(ApprovedSongs.reversed(), Loaded))
        every { library.albumsPagingFlow } returns flowOf(PagingData.from(ApprovedAlbums, Loaded))
        every { library.artistsPagingFlow } returns flowOf(PagingData.from(ApprovedArtists, Loaded))
        every { library.newestAlbumCover } returns MutableStateFlow(cover("l-g2"))
        every { library.likedCover } returns MutableStateFlow(cover("l-g5"))
        every { library.likedCount } returns MutableStateFlow(28)
        every { library.artistsAsList } returns MutableStateFlow(false)
        every { library.playlistsAsList } returns MutableStateFlow(false)

        every { playlists.uiState } returns MutableStateFlow(PlaylistUiState(playlists = ApprovedPlaylists))
        every { playlists.playlistCreationEvent } returns MutableSharedFlow()
        every { info.isSendingToWatch } returns MutableStateFlow(false)
        every { info.activeWatchTransfer } returns MutableStateFlow(null)
    }

    private fun show() {
        compose.setContent { PixelPlayTheme(darkTheme = true) { WindowLayerHost { LibraryScreen(nav, player, playlists, library, info) } } }
        compose.waitForIdle()
    }

    private fun tab(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction() and isSelectable())
    private fun row(title: String) = compose.onNode(hasText(title) and hasClickAction())
    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test
    fun `the tabs of the user, with the length of each list`() {
        show()
        compose.onNodeWithText("28 songs").assertIsDisplayed()
        for ((name, line) in listOf("Albums" to "20 albums", "Artists" to "30 artists", "Playlists" to "8 playlists", "Liked" to "28 songs")) {
            tab(name).performClick()
            compose.waitForIdle()
            compose.onNodeWithText(line).assertIsDisplayed()
        }
        verify { player.onLibraryTabSelected(4) }
        // The app has no folders to show since its music comes from Spotify.
        compose.onNodeWithContentDescription("Folders").assertDoesNotExist()
    }

    @Test
    fun `play and shuffle mean the list that is shown`() {
        show()
        compose.onNodeWithContentDescription("Play").performClick()
        compose.onNodeWithContentDescription("Shuffle Play").performClick()
        verify(exactly = 1) { player.showAndPlaySongFromLibrary(match { it.id == "l-g4" }) }
        verify(exactly = 1) { player.shuffleAllSongs() }
        tab("Liked").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Play").performClick()
        compose.onNodeWithContentDescription("Shuffle Play").performClick()
        verify(exactly = 1) { player.showAndPlaySongFromFavorites(match { it.id == "n20" }) }
        verify(exactly = 1) { player.shuffleFavoriteSongs() }
        row("Song number 19").performClick()
        verify(exactly = 1) { player.showAndPlaySongFromFavorites(match { it.id == "n19" }) }
    }

    @Test
    fun `back ends choosing, and so does another tab`() {
        show()
        row("Espresso").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        back()
        compose.onNodeWithText("Library").assertIsDisplayed()
        assertEquals(emptyList<Song>(), songSelection.selectedSongs.value)

        row("Espresso").performTouchInput { longClick() }
        tab("Playlists").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<Song>(), songSelection.selectedSongs.value)
        compose.onNodeWithText("Sunday").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        back()
        assertEquals(0, playlistSelection.selectedPlaylists.value.size)
        tab("Albums").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Blonde").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        back()
        compose.onNodeWithText("Library").assertIsDisplayed()
    }

    @Test
    fun `all of them, and what can be done with them`() {
        show()
        row("Espresso").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Select All").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("28 selected").assertIsDisplayed()
        tab("Albums").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Blonde").performTouchInput { longClick() }
        compose.waitForIdle()
        // Six albums at most, as before.
        compose.onNodeWithContentDescription("Select All").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("6 selected").assertIsDisplayed()
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Library").assertIsDisplayed()
    }

    @Test
    fun `the options of the songs`() {
        stable.value = StablePlayerState(currentSong = queueSong("l-f1", "Espresso", "Sabrina Carpenter"))
        show()
        compose.onNodeWithText("Recently added").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Duration").performClick()
        verify { player.sortSongs(match { it.methodKey == "song_duration" }) }
        compose.waitForIdle()
        compose.onNodeWithText("Recently added").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Show instrumentalized songs only").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Recently added · Instrumental").assertExists()
        compose.onNodeWithText("Locate current song").performScrollTo().performClick()
        compose.waitForIdle()
        verify(exactly = 1) { player.requestLocateCurrentSong() }
        compose.onNodeWithText("Locate current song").assertDoesNotExist()
    }

    @Test
    fun `the options of the albums`() {
        every { player.availableSortOptions } returns MutableStateFlow(SortOption.ALBUMS)
        show()
        tab("Albums").performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("List") and isSelectable()).performClick()
        verify(exactly = 1) { player.setAlbumsListView(true) }
        compose.onNodeWithText("Recently added").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Cover Flow").performScrollTo().performClick()
        verify(exactly = 1) { player.setAlbumsCoverFlow() }
        // Nothing plays: there is nothing to go to.
        compose.onNodeWithText("Locate current song").assertDoesNotExist()
        compose.onNodeWithText("Play a random album").performScrollTo().performClick()
        verify(exactly = 1) { player.shuffleRandomAlbum() }
    }

    @Test
    fun `artists and playlists remember their view`() {
        show()
        tab("Artists").performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("List") and isSelectable()).performClick()
        verify(exactly = 1) { library.setArtistsAsList(true) }
        tab("Playlists").performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("List") and isSelectable()).performClick()
        verify(exactly = 1) { library.setPlaylistsAsList(true) }
        compose.onNodeWithText("Liked Songs").performClick()
        compose.waitForIdle()
        assertEquals(LibraryTabId.LIKED, tab.value)
    }

    @Test
    fun `add makes a playlist or opens the order of the tabs`() {
        show()
        compose.onNodeWithContentDescription("Add").performClick()
        compose.onNodeWithText("Reorder tabs").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Reorder library tabs").assertExists()
    }

    @Test
    fun `the library is read again without taking the lists away`() {
        syncing.value = true
        show()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("Syncing cloud sources…").assertIsDisplayed()
        row("Espresso").assertIsDisplayed()
    }

    @Test
    fun `the compact way keeps its circle and its sheet`() {
        mode.value = LibraryNavigationMode.COMPACT_PILL
        show()
        compose.onNodeWithContentDescription("Library tabs").performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasText("Artists") and hasClickAction()).onFirst().performClick()
        compose.waitForIdle()
        assertEquals(LibraryTabId.ARTISTS, tab.value)
        compose.onNodeWithText("30 artists").assertIsDisplayed()
    }

    private companion object {
        val Loaded = LoadStates(
            refresh = LoadState.NotLoading(true),
            prepend = LoadState.NotLoading(true),
            append = LoadState.NotLoading(true),
        )
    }
}

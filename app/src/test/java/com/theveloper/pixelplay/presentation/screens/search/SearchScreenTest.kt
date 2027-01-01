package com.theveloper.pixelplay.presentation.screens.search

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.NavOptionsBuilder
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchHistoryItem
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.data.searchhistory.SearchHistoryKind
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.PageHint
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowLayerHost
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.screens.SearchScreen
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.viewmodel.MultiSelectionStateHolder
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistSelectionStateHolder
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SearchBrowseViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SearchFound
import com.theveloper.pixelplay.presentation.viewmodel.StablePlayerState
import com.theveloper.pixelplay.presentation.viewmodel.ThemeStateHolder
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Search over pretended ViewModels: what they know gets to its place, and every touch to what it is meant for. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class SearchScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val covers = PlayerPageCovers()
    private val player = mockk<PlayerViewModel>(relaxed = true)
    private val playlists = mockk<PlaylistViewModel>(relaxed = true)
    private val browse = mockk<SearchBrowseViewModel>(relaxed = true)
    private val nav = mockk<NavController>(relaxed = true)
    private val themes = mockk<ThemeStateHolder>(relaxed = true)

    private var words by mutableStateOf("")
    private var onlyFilled by mutableStateOf(false)
    private val found = MutableStateFlow(SearchFound())
    private val filter = MutableStateFlow(SearchFilterType.ALL)
    private val fetching = MutableStateFlow<ImmutableSet<String>>(persistentSetOf())
    private val history = MutableStateFlow<ImmutableList<SearchHistoryItem>>(SomeRecents)
    private val private = MutableStateFlow(false)
    private val wanted = MutableStateFlow(false)
    private val tiles = MutableStateFlow<BrowseTiles?>(ApprovedBrowse.tiles)
    private val restingCover = MutableStateFlow<String?>(cover("l-f2"))
    private val stable = MutableStateFlow(StablePlayerState())
    private val songs = MultiSelectionStateHolder(mockk(relaxed = true), mockk(relaxed = true))
    private val lists = PlaylistSelectionStateHolder()

    @Before
    fun setUp() {
        covers.install()
        every { nav.currentBackStackEntry!!.lifecycle.currentState } returns Lifecycle.State.RESUMED
        every { player.searchQuery } answers { words }
        every { player.searchQueryFilledOnly } answers { onlyFilled }
        every { player.updateSearchQuery(any()) } answers {
            onlyFilled = false
            words = firstArg()
        }
        every { player.fillSearchQuery(any()) } answers {
            onlyFilled = true
            words = firstArg()
        }
        every { player.onSearchQuerySubmitted(any()) } answers { onlyFilled = false }
        every { player.searchFound } returns found
        every { player.searchFilter } returns filter
        every { player.updateSearchFilter(any()) } answers { filter.value = firstArg() }
        every { player.searchFetching } returns fetching
        every { player.searchHistory } returns history
        every { player.searchFieldWanted } returns wanted
        every { player.searchFieldGiven() } answers { wanted.value = false }
        every { player.brainSession.privateSessionActive } returns private
        every { player.genres } returns MutableStateFlow(ApprovedBrowse.genres)
        every { player.isGenreGridView } returns MutableStateFlow(true)
        every { player.customGenreIcons } returns MutableStateFlow(emptyMap())
        every { player.stablePlayerState } returns stable
        every { player.multiSelectionStateHolder } returns songs
        every { player.playlistSelectionStateHolder } returns lists
        every { player.selectedSongForInfo } returns MutableStateFlow(null)
        every { player.favoriteSongIds } returns MutableStateFlow(emptySet())
        every { player.observeSongs(any()) } answers { flowOf(firstArg<List<String>>().map { queueSong(it) }) }
        coEvery { player.getSongs(any()) } answers { firstArg<List<String>>().filter { it != "gone" }.map { queueSong(it) } }
        every { player.themeStateHolder } returns themes
        every { themes.peekPlayerSchemes(any()) } answers { firstArg<String?>()?.let { covers.schemes(queueSong(it.substringAfterLast('/'))).vivid } }
        coEvery { themes.pageSchemes(any()) } answers { covers.schemes(queueSong(firstArg<String>().substringAfterLast('/'))).vivid }
        every { themes.paletteStyle } returns AlbumArtPaletteStyle.TONAL_SPOT
        every { browse.tiles } returns tiles
        every { browse.artists } returns nobodyDrawn()
        every { browse.cover } returns restingCover
    }

    @OptIn(InternalComposeTracingApi::class)
    @After
    fun stopCounting() = Composer.setTracer(null)

    private fun show() {
        val frame = SongsPageFrame(PaddingValues(top = 46.dp, bottom = 24.dp), menuBar = 90.dp, bars = 150.dp, playback = object : androidx.compose.runtime.State<PlaybackRowState> { override val value = PlaybackRowState() })
        compose.setContent { PixelPlayTheme(darkTheme = true) { WindowLayerHost { SearchScreen(player, nav, playlists, browse, frame) } } }
        compose.waitForIdle()
    }

    private fun answer(what: SearchFound = ApprovedFound, typed: String = "kend") {
        words = typed
        found.value = what
        compose.waitForIdle()
    }

    private fun went(route: String) = verify { nav.navigate(route, any<NavOptionsBuilder.() -> Unit>()) }
    private fun remembered(kind: SearchHistoryKind?, id: String?, title: String?, picture: String?, typed: String = "kend") =
        verify(exactly = 1) { player.onSearchResultOpened(typed, kind, id, title, picture) }

    // ---- Typing

    @Test
    fun `letters are searched, and the page waits for the answer`() {
        show()
        verify(exactly = 1) { player.loadSearchHistory(any()) }
        compose.onNode(hasSetTextAction()).performTextInput("kend")
        compose.waitForIdle()
        verify { player.performSearch("kend") }
        // Nothing has been found yet: no empty page in between.
        compose.onNodeWithText("Clairo").assertIsDisplayed()
        compose.onNode(hasContentDescription("All")).assertDoesNotExist()
        answer()
        compose.onNode(hasContentDescription("All")).assertIsSelected()
        compose.onNodeWithText("Clairo").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performImeAction()
        verify(exactly = 1) { player.onSearchQuerySubmitted("kend") }
        compose.onNode(hasContentDescription("Clear search")).performClick()
        compose.waitForIdle()
        verify { player.performSearch("") }
        compose.onNodeWithText("Clairo").assertIsDisplayed()
    }

    @Test
    fun `the field waits for words with all searches, and gives the tiles back`() {
        show()
        compose.onNodeWithText("Browse").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Gym").assertIsDisplayed()
        compose.onNodeWithText("Browse").assertDoesNotExist()
        // Only put into the field: it is not searched, and the list stays.
        compose.onNode(hasContentDescription("Put rainy evening in the search field")).performClick()
        compose.waitForIdle()
        assertEquals("rainy evening", words)
        verify(exactly = 0) { player.performSearch("rainy evening") }
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
        verify(exactly = 1) { player.performSearch("rainy evening") }
    }

    @Test
    fun `the button of the menu bar brings the keyboard`() {
        show()
        wanted.value = true
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsFocused()
        assertTrue("it is asked for once", !wanted.value)
    }

    @Test
    fun `nothing is remembered in a private session`() {
        private.value = true
        show()
        compose.onNodeWithText("Clairo").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Browse").assertIsDisplayed()
        history.value = persistentListOf(SomeRecents[3].copy(query = "kendrick", key = "kendrick"))
        answer()
        compose.onNodeWithText("kendrick").assertDoesNotExist()
        private.value = false
        compose.waitForIdle()
        compose.onNodeWithText("kendrick").performClick()
        compose.waitForIdle()
        assertEquals("kendrick", words)
        verify(exactly = 1) { player.onSearchQuerySubmitted("kendrick") }
    }

    // ---- What was searched before

    @Test
    fun `recent things open again, words are searched again`() {
        history.value = persistentListOf(SomeRecents[0], SomeRecents[1], SomeRecents[2])
        show()
        compose.onNodeWithText("Clairo").performClick()
        went(Screen.ArtistDetail.createRoute(1L, "Clairo"))
        remembered(SearchHistoryKind.ARTIST, "1", "Clairo", cover("a-clairo"), "Clairo")
        compose.onNodeWithText("Currents").performClick()
        went(Screen.AlbumDetail.createRoute(2L))
        assertEquals(PageHint("Currents", cover("l-g2")), PageHints.ofAlbum("2"))
        compose.onNodeWithText("Espresso").performClick()
        compose.waitForIdle()
        verify(exactly = 1) { player.showAndPlaySong(match { it.id == "3" }, match { it.size == 1 }, "Search: Espresso", any(), any(), any(), any()) }
        history.value = persistentListOf(SomeRecents[3], SomeRecents[4], SomeRecents[2].copy(targetId = "gone"))
        compose.waitForIdle()
        compose.onNodeWithText("Gym").performClick()
        went(Screen.PlaylistDetail.createRoute("5"))
        // The song was deleted: its words are searched.
        compose.onNodeWithText("Espresso").performClick()
        compose.waitForIdle()
        assertEquals("Espresso", words)
        compose.onNodeWithText("“rainy evening”").performClick()
        compose.waitForIdle()
        assertEquals("rainy evening", words)
        verify(exactly = 1) { player.onSearchQuerySubmitted("rainy evening") }
    }

    @Test
    fun `remove and clear can be undone`() {
        compose.mainClock.autoAdvance = false
        show()
        compose.onNode(hasContentDescription("Remove Clairo from recent searches")).performClick()
        compose.mainClock.advanceTimeBy(500)
        verify(exactly = 1) { player.deleteSearchHistoryItem("clairo") }
        compose.onNodeWithText("Removed from recent searches").assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        compose.mainClock.advanceTimeBy(500)
        verify(exactly = 1) { player.undoSearchHistoryRemoval() }
        compose.onNode(hasContentDescription("Clear all")).performClick()
        compose.mainClock.advanceTimeBy(500)
        verify(exactly = 1) { player.clearSearchHistory() }
        compose.onNodeWithText("Recent searches cleared").assertIsDisplayed()
    }

    // ---- Browsing

    @Test
    fun `tiles and genres`() {
        show()
        compose.onNodeWithText("Pop").performClick()
        went(Screen.SpotifyBrowse.createRoute("Pop"))
        tiles.value = ApprovedBrowse.tiles!!.copy(startStations = true)
        compose.waitForIdle()
        compose.onNodeWithText("Pop").performClick()
        verify(exactly = 1) { player.startGenreStationByName("Pop", any()) }
        to("Dream Pop")
        compose.onNodeWithText("Dream Pop").performClick()
        went(Screen.GenreDetail.createRoute("dream+pop"))
        compose.onNode(hasContentDescription("List")).performClick()
        verify(exactly = 1) { player.toggleGenreViewMode() }
        // The one that is on already.
        compose.onNode(hasContentDescription("Grid")).performClick()
        verify(exactly = 1) { player.toggleGenreViewMode() }
        compose.onNodeWithText("Dream Pop").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNode(hasContentDescription("Select All")).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("4 selected").assertIsDisplayed()
        back()
        compose.onNodeWithText("Search").assertIsDisplayed()
    }

    // ---- What was found

    @Test
    fun `results open and play, and are remembered with the words`() {
        show()
        answer()
        compose.onNode(hasText("Kendrick Lamar") and hasText("Artist · 12 songs")).performClick()
        went(Screen.ArtistDetail.createRoute(1L, "Kendrick Lamar"))
        remembered(SearchHistoryKind.ARTIST, "1", "Kendrick Lamar", cover("a-kendrick"))
        button("Play, Kendrick Lamar").performClick()
        verify(exactly = 1) { player.playArtist(Kendrick) }
        compose.onNode(hasText("Like That") and hasClickAction()).performClick()
        // All songs that were found go on after it, in their order.
        verify(exactly = 1) { player.showAndPlaySong(FoundSongs[1], FoundSongs, "Search: kend", any(), any(), any(), any()) }
        remembered(SearchHistoryKind.SONG, "a-kendrick-s2", "Like That", cover("a-kendrick-s2"))
        to("GNX")
        compose.onNode(hasText("GNX") and hasClickAction()).performClick()
        went(Screen.AlbumDetail.createRoute(1L))
        assertEquals(PageHint("GNX", cover("a-kendrick-b0")), PageHints.ofAlbum("1"))
        button("Play, DAMN.").performClick()
        verify(exactly = 1) { player.playAlbum(ApprovedFound.albums[1]) }
        to("Kendrick, mostly")
        stable.value = StablePlayerState(isShuffleEnabled = true)
        button("Play, Kendrick, mostly").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        verify(exactly = 1) { player.playSongs(match<List<Song>> { it.size == 2 }, match { it.id == "l-g6" }, "Kendrick, mostly", any()) }
        verify(exactly = 1) { player.toggleShuffle(any()) }
    }

    @Test
    fun `songs online`() {
        show()
        answer()
        to("euphoria")
        compose.onNode(hasText("euphoria") and hasClickAction()).performClick()
        verify(exactly = 1) { player.playCatalogTrack("l-a1", "euphoria") }
        remembered(null, null, null, null)
        button("Like meet the grahams without playing it").performSemanticsAction(SemanticsActions.OnClick)
        verify(exactly = 1) { player.likeCatalogTrack("l-a2", "meet the grahams") }
        to("The Heart Part 6")
        compose.onNode(hasText("The Heart Part 6") and hasClickAction()).performClick()
        verify(exactly = 1) { player.playYouTubeMusicTrack("l-a4", "The Heart Part 6") }
    }

    @Test
    fun `an empty playlist says so`() {
        coEvery { player.getSongs(any()) } returns emptyList()
        show()
        val gym = Playlist("g", "Gym", emptyList())
        answer(SearchFound("gym", best = SearchResultItem.PlaylistItem(gym), playlists = persistentListOf(gym)), "gym")
        button("Play, Gym").performClick()
        compose.waitForIdle()
        verify(exactly = 1) { player.sendToast("This playlist is empty.") }
    }

    // ---- Choosing

    @Test
    fun `songs and albums are chosen, and back ends it`() {
        show()
        answer()
        compose.onNode(hasText("Like That") and hasClickAction()).performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNode(hasText("Not Like Us") and hasClickAction()).performClick()
        compose.waitForIdle()
        assertEquals(listOf("a-kendrick-s2", "a-kendrick-s3"), songs.selectedSongs.value.map { it.id })
        button("Select All").performClick()
        assertEquals("also those behind \"See all\"", FoundSongs.size, songs.selectedSongs.value.size)
        back()
        assertTrue(songs.selectedSongs.value.isEmpty())
        to("GNX")
        compose.onNode(hasText("GNX") and hasClickAction()).performTouchInput { longClick() }
        compose.waitForIdle()
        button("Select All").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("3 selected").assertIsDisplayed()
        // Another filter shows other things: nothing stays chosen.
        compose.onNode(hasContentDescription("Artists")).performClick()
        compose.waitForIdle()
        assertEquals(SearchFilterType.ARTISTS, filter.value)
        compose.onNodeWithText("Search").assertIsDisplayed()
        // Nor when the page goes back to its tiles.
        filter.value = SearchFilterType.ALL
        compose.onNode(hasScrollToIndexAction() and !isSideways).performScrollToNode(hasText("Like That"))
        compose.onNode(hasText("Like That") and hasClickAction()).performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNode(hasContentDescription("Clear search")).performClick()
        compose.waitForIdle()
        assertTrue(songs.selectedSongs.value.isEmpty())
    }

    // ---- What it wears

    @Test
    fun `the page takes the colours of a match that stays, not of every letter`() {
        show()
        compose.mainClock.autoAdvance = false
        answer()
        compose.mainClock.advanceTimeBy(300)
        verify(exactly = 0) { themes.peekPlayerSchemes(cover("a-kendrick")) }
        found.value = ApprovedFound.copy(query = "kendr", best = SearchResultItem.SongItem(FoundSongs[0]))
        compose.mainClock.advanceTimeBy(1_000)
        verify(exactly = 0) { themes.peekPlayerSchemes(cover("a-kendrick")) }
        verify { themes.peekPlayerSchemes(cover("l-g6")) }
    }

    // ---- What is composed

    @OptIn(InternalComposeTracingApi::class)
    @Test
    fun `a letter does not compose the screen`() {
        show()
        answer()
        val runs = mutableListOf<String>()
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                if (info.startsWith("com.theveloper")) runs += info.substringBefore(" (").substringAfterLast('.')
            }

            override fun traceEventEnd() = Unit
            override fun isTraceInProgress() = true
        })
        words = "kendr"
        compose.waitForIdle()
        Composer.setTracer(null)
        assertTrue("$runs", "SearchField" in runs)
        for (other in listOf("SearchScreen", "SearchPage", "ResultList", "ListSongRow", "BestCard")) assertTrue("$other in $runs", other !in runs)
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun button(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction())
    private val isSideways = SemanticsMatcher("goes sideways") { it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null }
    private fun to(text: String) {
        compose.onNode(hasScrollToIndexAction() and !isSideways).performScrollToNode(hasText(text) or hasAnyDescendant(hasText(text)))
        compose.waitForIdle()
    }
}

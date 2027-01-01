package com.theveloper.pixelplay.presentation.screens.search

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.viewmodel.OnlineSong
import com.theveloper.pixelplay.presentation.viewmodel.SearchFound
import com.theveloper.pixelplay.presentation.viewmodel.SearchOnline
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of the Search page on the 390 x 844 screen of the approved ones (`pictures/search-round-1-dark-and-light.jpg`,
 * colours from `pictures/colour-turned-up-3-search-queue.jpg`), with the same words.
 *
 * The PNGs land in `app/build/outputs/roborazzi/new-search/`; they are looked at, not compared. The covers are
 * painted. To see real ones, put `a-kendrick.jpg`, `l-g6.jpg` and the others into `app/build/shot-covers/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class SearchPageRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()
    private lateinit var stage: SearchStage

    @Before
    fun setUp() {
        covers.install()
        stage = SearchStage(covers)
    }

    // ---- The approved two, and how they go on

    @Test fun `before typing, dark`() = browse("dark", true)
    @Test fun `before typing, light`() = browse("light", false)

    private fun browse(name: String, dark: Boolean) {
        show(dark)
        capture("browse-$name")
        scrollBy(520)
        capture("browse-scrolled-$name")
        scrollBy(2000)
        capture("browse-end-$name")
    }

    @Test fun `results, dark`() = results("dark", true)
    @Test fun `results, light`() = results("light", false)

    private fun results(name: String, dark: Boolean) {
        stage.find(ApprovedFound)
        show(dark)
        capture("results-$name")
        scrollBy(420)
        capture("results-scrolled-$name")
        scrollBy(2000)
        capture("results-end-$name")
    }

    @Test
    fun `the filters, light`() {
        stage.find(ApprovedFound)
        show(false)
        for (tab in listOf(SearchTab.SONGS, SearchTab.ARTISTS, SearchTab.ALBUMS, SearchTab.PLAYLISTS)) {
            stage.tab = tab
            stage.content = stage.content.copy(found = ApprovedFound.only(tab.filter))
            settle()
            capture("filter-${tab.name.lowercase()}-light")
        }
    }

    // ---- The card

    @Test
    fun `a song on the card, dark`() = card("card-song-dark", true, SearchResultItem.SongItem(FoundSongs[0]))

    @Test
    fun `a song with a bright cover and a long name, light`() = card("card-bright-light", false, SearchResultItem.SongItem(FoundSongs[1].copy(title = "Feels Like We Only Go Backwards", albumArtUriString = "https://covers.test/s6")))

    @Test
    fun `an album without a cover, light`() = card("card-no-picture-light", false, SearchResultItem.AlbumItem(ApprovedFound.albums[2]))

    @Test
    fun `an artist without a picture, dark`() = card("card-no-picture-dark", true, SearchResultItem.ArtistItem(ApprovedFound.artists[2]))

    @Test fun `an artist with lettering, dark`() = lettering("card-lettering-dark", true)
    @Test fun `an artist with lettering, light`() = lettering("card-lettering-light", false)

    private fun lettering(name: String, dark: Boolean) {
        val drawn = com.theveloper.pixelplay.presentation.screens.artist.someLettering(org.robolectric.RuntimeEnvironment.getApplication(), "a-kendrick", "KENDRICK", 0xFFFFFFFF.toInt())
        io.mockk.every { stage.artists.peek(any()) } returns drawn
        card(name, dark, SearchResultItem.ArtistItem(Kendrick))
    }

    private fun card(name: String, dark: Boolean, best: SearchResultItem) {
        stage.find(ApprovedFound.copy(best = best))
        show(dark)
        capture(name)
    }

    @Test
    fun `only songs online, one on its way, dark`() {
        stage.find(SearchFound(query = "kend", online = ApprovedFound.online.copy(top = OnlineSong.Catalog(ApprovedFound.online.catalog[0]))))
        stage.content = stage.content.copy(fetching = persistentSetOf("l-a1", "l-a2"))
        show(true)
        capture("online-dark")
    }

    // ---- Typing and choosing

    @Test
    fun `remembered searches over the results, and a song that plays, dark`() {
        stage.suggestions = listOf(SomeRecents[3].copy(query = "kendrick lamar", key = "a"), SomeRecents[3].copy(query = "kendji girac", key = "b"), SomeRecents[3].copy(query = "kenya grace strangers", key = "c"))
        stage.playing = PlaybackRowState("a-kendrick-s2", isPlaying = true)
        stage.find(ApprovedFound)
        show(true)
        capture("typing-dark")
    }

    @Test
    fun `all recent searches, light`() {
        stage.content = stage.content.copy(shows = SearchShows.RECENT)
        show(false)
        capture("recent-light")
    }

    @Test
    fun `songs are chosen, dark`() {
        stage.find(ApprovedFound.copy(best = SearchResultItem.SongItem(FoundSongs[0])))
        stage.choice = SearchChoice(songs = Choice(true, setOf("l-g6", "a-kendrick-s3")) { if (it == "l-g6") 1 else 2 })
        show(true)
        capture("choosing-songs-dark")
    }

    @Test
    fun `genres are chosen, light`() {
        stage.choice = SearchChoice(genres = Choice(true, setOf("rock")) { 1 })
        show(false)
        scrollBy(520)
        capture("choosing-genres-light")
    }

    // ---- Without something

    @Test fun `nothing found, dark`() = nothing("nothing-dark", true, SearchOnline("kend"))
    @Test fun `nothing found and offline, light`() = nothing("offline-light", false, SearchOnline("kend", failed = true))
    @Test fun `still looking, light`() = nothing("looking-light", false, SearchOnline("kend", isSearching = true))

    private fun nothing(name: String, dark: Boolean, online: SearchOnline) {
        stage.find(SearchFound(query = "kend", online = online))
        show(dark)
        capture(name)
    }

    @Test
    fun `the first time, dark`() {
        stage.content = SearchContent(tiles = BrowseTiles())
        show(true)
        capture("first-dark")
    }

    @Test
    fun `a private session, without any cover, light`() {
        stage.pageCover = null
        stage.content = ApprovedBrowse.copy(isPrivate = true, genres = persistentListOf())
        show(false)
        capture("private-plain-light")
    }

    @Test
    fun `genres as a list, high contrast text, dark`() {
        stage.highContrastText = true
        stage.content = ApprovedBrowse.copy(genresAsList = true)
        show(true)
        capture("high-contrast-dark")
        scrollBy(900)
        capture("genre-list-dark")
    }

    // ---- Other windows

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, dark`() = window("landscape-dark", true, PaddingValues(top = 24.dp, bottom = 24.dp, start = 40.dp))

    @Test @Config(qualifiers = "w411dp-h450dp-xxhdpi")
    fun `half of a screen, light`() = window("half-light", false, PaddingValues(top = 24.dp, bottom = 24.dp))

    @Test @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun `tablet, light`() = window("tablet-light", false, PaddingValues(top = 24.dp, bottom = 24.dp))

    @Test @Config(qualifiers = "de-w360dp-h640dp-xxhdpi")
    fun `small and German, dark`() = window("small-german-dark", true, PaddingValues(top = 24.dp, bottom = 24.dp))

    @Test @Config(fontScale = 1.6f)
    fun `large text, light`() = window("large-text-light", false, stage.insets)

    @Test @Config(qualifiers = "ar-ldrtl-w390dp-h844dp-xxhdpi")
    fun `right to left, dark`() = window("rtl-dark", true, stage.insets)

    private fun window(name: String, dark: Boolean, insets: PaddingValues) {
        stage.insets = insets
        show(dark)
        capture("$name-browse")
        stage.find(ApprovedFound)
        settle()
        capture("$name-results")
    }

    // ----

    private fun show(dark: Boolean) {
        // The bars of a playing song and the loading shapes never stand still.
        compose.mainClock.autoAdvance = false
        compose.setContent { stage.Page(dark) }
        settle()
    }

    private fun scrollBy(dp: Int) {
        val px = with(compose.density) { dp.dp.toPx() }
        compose.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().maxBy { it.size.height }.let { tallest ->
            compose.onNode(androidx.compose.ui.test.SemanticsMatcher("the list") { it.id == tallest.id }).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px) }
        }
        settle()
    }

    /** Colours are made on another thread: that takes real time, not the clock's. */
    private fun settle() = repeat(12) {
        // With a stopped clock a change from outside is not noticed by itself.
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy(100)
        Thread.sleep(20)
    }

    private fun capture(name: String) {
        compose.onNodeWithTag("search").captureRoboImage("build/outputs/roborazzi/new-search/$name.png")
    }
}

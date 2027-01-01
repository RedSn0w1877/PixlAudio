package com.theveloper.pixelplay.presentation.screens.search

import com.theveloper.pixelplay.presentation.screens.artist.someLettering
import io.mockk.coEvery
import io.mockk.coVerify
import org.robolectric.RuntimeEnvironment
import android.app.Application
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTextExactly
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.viewmodel.OnlineSong
import com.theveloper.pixelplay.presentation.viewmodel.SearchFound
import com.theveloper.pixelplay.presentation.viewmodel.SearchOnline
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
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

/** Every touch on the Search page asks for what it is meant for, nothing jumps, and only what changed is composed. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class SearchPageTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()

    @Before
    fun paintCovers() = covers.install()

    @OptIn(InternalComposeTracingApi::class)
    @After
    fun stopCounting() = Composer.setTracer(null)

    // ---- Where things stand, in dp, from the source of the approved picture

    @Test
    fun `before typing everything stands where the picture has it`() {
        show()
        assertEquals(118f, top(hasSetTextAction()), 1f)
        assertEquals(56f, height(hasSetTextAction()), 1f)
        assertEquals(196f, top(heading("Recent")), 1f)
        assertEquals(228f, top(row("Clairo")), 1f)
        assertEquals(294f, top(row("Currents")), 1f)
        assertEquals(444f, top(heading("Browse")), 1f)
        assertEquals(Rect(16f, 482f, 191f, 574f), at(row("Pop")))
        assertEquals(Rect(199f, 582f, 374f, 674f), at(row("R&B")))
    }

    @Test
    fun `the results stand where the picture has them`() {
        show { find(ApprovedFound) }
        assertEquals(186f, top(hasContentDescription("All")) - 4f, 1f)
        assertEquals(Rect(16f, 252f, 374f, 442f), at(hasText("Kendrick Lamar") and hasText("Artist", substring = true)))
        assertEquals(460f, top(heading("Songs")), 1f)
        assertEquals(492f, top(row("luther")), 1f)
        assertEquals(Rect(294f, 362f, 358f, 426f), at(hasContentDescription("Play, Kendrick Lamar")))
    }

    // ---- Before typing

    @Test
    fun `recent searches open, go and can all be cleared`() {
        val stage = show()
        node("Clairo").performClick()
        button("Remove Currents from recent searches").assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp).performClick()
        node("Espresso").performTouchInput { longClick() }
        button("Clear all").assertTouchHeightIsEqualTo(48.dp).performClick()
        assertEquals(
            listOf(SearchAsk.OpenRecent(SomeRecents[0]), SearchAsk.RemoveRecent(SomeRecents[1]), SearchAsk.RemoveRecent(SomeRecents[2]), SearchAsk.ClearRecents),
            stage.asked,
        )
        compose.onNodeWithText("Album · Tame Impala").assertIsDisplayed()
        compose.onNodeWithText("“rainy evening”").assertDoesNotExist()
    }

    @Test
    fun `the waiting field shows all searches, and the first ones stay where they are`() {
        val stage = show()
        scrollBy(200f)
        val scrolled = stage.browse.firstVisibleItemIndex to stage.browse.firstVisibleItemScrollOffset
        stage.content = stage.content.copy(shows = SearchShows.RECENT)
        compose.waitForIdle()
        assertEquals(228f, top(row("Clairo")), 1f)
        compose.onNodeWithText("“rainy evening”").assertIsDisplayed()
        compose.onNodeWithText("Browse").assertDoesNotExist()
        button("Put rainy evening in the search field").performClick()
        assertEquals(SearchAsk.FillIn(SomeRecents[3]), stage.asked.single())
        stage.content = stage.content.copy(shows = SearchShows.BROWSE)
        compose.waitForIdle()
        assertEquals("the page stands where it stood", scrolled, stage.browse.firstVisibleItemIndex to stage.browse.firstVisibleItemScrollOffset)
    }

    @Test
    fun `a private session says why nothing is there`() {
        show { content = content.copy(isPrivate = true) }
        compose.onNodeWithText("Private session is on, so searches aren't saved.").assertIsDisplayed()
        compose.onNodeWithText("Clairo").assertDoesNotExist()
        compose.onNodeWithText("Pop").assertIsDisplayed()
    }

    @Test
    fun `tiles to browse, and the genres of the library`() {
        val stage = show()
        node("Latin").performClick()
        assertEquals("latin", (stage.asked.last() as SearchAsk.Browse).category.id)
        to("Rock")
        node("Rock").performClick()
        node("Rock").performTouchInput { longClick() }
        val rock = ApprovedBrowse.genres[2]
        assertEquals(listOf(SearchAsk.OpenGenre(rock), SearchAsk.ChooseGenre(rock)), stage.asked.takeLast(2))
        button("List").performClick()
        assertEquals(SearchAsk.GenresAsList(true), stage.asked.last())
        stage.choice = SearchChoice(genres = Choice(true, setOf("rock")) { 1 })
        compose.waitForIdle()
        node("Rock").assertIsSelected()
        node("Dream Pop").performClick()
        assertEquals(SearchAsk.ChooseGenre(ApprovedBrowse.genres[0]), stage.asked.last())
    }

    // ---- The field

    @Test
    fun `typing, sending and clearing`() {
        val stage = show()
        compose.onNode(hasSetTextAction()).performTextInput("kend")
        assertEquals("kend", stage.words)
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(listOf("search kend"), stage.done)
        button("Clear search").performClick()
        assertEquals("", stage.words)
        // Words that come from elsewhere have the cursor at their end.
        stage.words = "rainy "
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput("evening")
        assertEquals("rainy evening", stage.words)
        // Nothing to look for.
        stage.words = " "
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(1, stage.done.size)
    }

    // ---- Results

    @Test
    fun `the card of an artist`() {
        val stage = show { find(ApprovedFound) }
        compose.onNode(hasText("Kendrick Lamar") and hasText("Artist · 12 songs")).performClick()
        button("Play, Kendrick Lamar").performClick()
        assertEquals(listOf(SearchAsk.OpenArtist(Kendrick), SearchAsk.PlayArtist(Kendrick)), stage.asked)
        // It does not stand a second time among the artists.
        to("Kendra Morris")
        compose.onNode(hasTextExactly("Kendrick Lamar") and hasClickAction()).assertDoesNotExist()
    }

    /** In place of the name, and still called by it. It is only asked for once the match has stayed for a moment. */
    @Test
    fun `an artist's own lettering comes late, once, and moves nothing`() {
        val drawn = someLettering(RuntimeEnvironment.getApplication(), "nobody", "KENDRICK", 0xFFFFFFFF.toInt())
        compose.mainClock.autoAdvance = false
        val stage = show {
            coEvery { artists.lettering(any()) } returns drawn
            find(ApprovedFound)
        }
        compose.mainClock.advanceTimeBy(300)
        val card = hasText("Artist · 12 songs") and hasClickAction()
        val before = compose.onNode(card).fetchSemanticsNode().boundsInRoot
        coVerify(exactly = 0) { stage.artists.lettering(any()) }
        repeat(20) {
            compose.mainClock.advanceTimeBy(100)
            Thread.sleep(15)
        }
        coVerify(exactly = 1) { stage.artists.lettering(Kendrick) }
        compose.onNode(hasContentDescription("Kendrick Lamar") and hasText("Artist · 12 songs")).assertExists()
        assertEquals(before, compose.onNode(card).fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun `the card of a song plays, has a menu and can be chosen`() {
        val stage = show { find(ApprovedFound.copy(best = SearchResultItem.SongItem(FoundSongs[0]))) }
        val card = compose.onNode(hasText("luther") and hasText("Song · Kendrick Lamar & SZA"))
        card.performClick()
        button("Play, luther").performClick()
        button("More options for luther").performClick()
        card.performTouchInput { longClick() }
        assertEquals(listOf("play luther", "play luther", "menu luther", "choose luther"), stage.done)
        stage.choice = SearchChoice(songs = Choice(true, setOf("l-g6")) { 1 })
        compose.waitForIdle()
        card.assertIsSelected().performClick()
        assertEquals("choose luther", stage.done.last())
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        button("Select All").performClick()
        button("More options").performClick()
        button("Cancel").performClick()
        assertEquals(listOf(SearchAsk.ChooseAll, SearchAsk.MoreForChosen, SearchAsk.StopChoosing), stage.asked)
    }

    @Test
    fun `songs, artists, albums and playlists`() {
        val stage = show { find(ApprovedFound) }
        node("Like That").performClick()
        node("Like That").performTouchInput { longClick() }
        button("More options for Like That").performClick()
        assertEquals(listOf("play Like That", "choose Like That", "menu Like That"), stage.done)
        // The first six, and all of them when asked.
        compose.onNodeWithText("Alright").assertDoesNotExist()
        button("See all: Songs").performClick()
        to("Alright")
        to("Kendra Morris")
        tile("Kendra Morris").performClick()
        button("Play, Kendra Morris").performClick()
        val kendra = ApprovedFound.artists[1]
        assertEquals(listOf(SearchAsk.OpenArtist(kendra), SearchAsk.PlayArtist(kendra)), stage.asked)
        to("DAMN.")
        val damn = ApprovedFound.albums[1]
        tile("DAMN.").performClick()
        button("Play, DAMN.").performClick()
        tile("DAMN.").performTouchInput { longClick() }
        assertEquals(listOf(SearchAsk.OpenAlbum(damn), SearchAsk.PlayAlbum(damn), SearchAsk.ChooseAlbum(damn)), stage.asked.takeLast(3))
        to("Kendrick, mostly")
        val list = ApprovedFound.playlists[0]
        tile("Kendrick, mostly").performClick()
        button("Play, Kendrick, mostly").performClick()
        tile("Kendrick, mostly").performTouchInput { longClick() }
        assertEquals(listOf(SearchAsk.OpenPlaylist(list, "https://covers.test/l-g6"), SearchAsk.PlayPlaylist(list), SearchAsk.ChoosePlaylist(list)), stage.asked.takeLast(3))
    }

    @Test
    fun `songs online are played or liked, and wait while they come`() {
        val stage = show { find(ApprovedFound) }
        to("euphoria")
        val euphoria = OnlineSong.Catalog(ApprovedFound.online.catalog[0])
        row2("euphoria").performClick()
        button("Like euphoria without playing it").performClick()
        assertEquals(listOf(SearchAsk.PlayOnline(euphoria), SearchAsk.LikeOnline(euphoria)), stage.asked)
        compose.mainClock.autoAdvance = false
        stage.content = stage.content.copy(fetching = persistentSetOf("l-a1"))
        compose.mainClock.advanceTimeBy(100)
        row2("euphoria").performClick()
        assertEquals("a second tap does nothing", 2, stage.asked.size)
        button("Like euphoria without playing it").assertDoesNotExist()
        stage.content = stage.content.copy(fetching = persistentSetOf())
        compose.mainClock.advanceTimeBy(100)
        compose.mainClock.autoAdvance = true
        to("The Heart Part 6")
        row2("The Heart Part 6").performClick()
        assertEquals(SearchAsk.PlayOnline(OnlineSong.Web(ApprovedFound.online.web[0])), stage.asked.last())
    }

    @Test
    fun `without anything in the library the first song online is on the card`() {
        val top = OnlineSong.Catalog(ApprovedFound.online.catalog[0])
        val stage = show { find(SearchFound(query = "kend", online = ApprovedFound.online.copy(top = top))) }
        compose.onNode(hasText("euphoria") and hasText("Song · Kendrick Lamar")).assertIsDisplayed()
        button("Play, euphoria").performClick()
        assertEquals(SearchAsk.PlayOnline(top), stage.asked.single())
        compose.onNodeWithText("meet the grahams").assertIsDisplayed()
    }

    @Test
    fun `nothing found, still looking, and nobody reached`() {
        val stage = show { find(SearchFound(query = "kend", online = SearchOnline("kend", isSearching = true))) }
        compose.onNodeWithText("No results for \"kend\"").assertDoesNotExist()
        stage.find(SearchFound(query = "kend", online = SearchOnline("kend")))
        compose.waitForIdle()
        compose.onNodeWithText("No results for \"kend\"").assertIsDisplayed()
        stage.find(SearchFound(query = "kend", online = SearchOnline("kend", failed = true)))
        compose.waitForIdle()
        compose.onNodeWithText("Songs online could not be searched. Check your connection.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        assertEquals(SearchAsk.TryAgain, stage.asked.single())
        // There are no artists online: whatever the network does, this is the answer.
        stage.find(SearchFound(query = "kend", filter = SearchFilterType.ARTISTS, online = ApprovedFound.online))
        compose.waitForIdle()
        compose.onNodeWithText("No results for \"kend\"").assertIsDisplayed()
    }

    @Test
    fun `remembered searches finish the words`() {
        val stage = show {
            suggestions = listOf(SomeRecents[3])
            find(ApprovedFound)
        }
        compose.onNodeWithText("rainy evening").performClick()
        assertEquals(SearchAsk.SearchAgain(SomeRecents[3]), stage.asked.single())
    }

    // ---- The filters

    @Test
    fun `the slider is a filter, by tap and by finger`() {
        val stage = show { find(ApprovedFound) }
        compose.onNode(hasContentDescription("All")).assertIsSelected()
        compose.onNode(hasContentDescription("Albums")).performClick()
        compose.waitForIdle()
        assertEquals(listOf("filter ALBUMS"), stage.done)
        compose.onNode(hasContentDescription("Albums")).assertIsSelected()
        // On its way over the others nothing is searched.
        compose.onNode(hasContentDescription("Albums")).performTouchInput {
            down(center)
            repeat(20) { moveBy(androidx.compose.ui.geometry.Offset(-14.dp.toPx(), 0f)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("filter ALBUMS", "filter ALL"), stage.done)
    }

    @Test
    fun `each filter shows its own kind`() {
        val stage = show { find(ApprovedFound.only(SearchFilterType.ARTISTS)) }
        compose.onNodeWithText("Kendrick Lamar").assertIsDisplayed()
        compose.onNodeWithText("euphoria").assertDoesNotExist()
        for ((filter, name) in listOf(SearchFilterType.ALBUMS to "GNX", SearchFilterType.PLAYLISTS to "Kendrick, mostly", SearchFilterType.SONGS to "Like That")) {
            stage.find(ApprovedFound.only(filter))
            compose.waitForIdle()
            compose.onNodeWithText(name).assertIsDisplayed()
            compose.onNodeWithText("Kendra Morris").assertDoesNotExist()
        }
        to("euphoria")
    }

    // ---- Nothing jumps

    @Test
    fun `songs that come later stand below and move nothing`() {
        val stage = show { find(ApprovedFound.copy(online = SearchOnline("kend", isSearching = true))) }
        scrollBy(900f)
        val before = at(row("Kendrick, mostly"))
        stage.content = stage.content.copy(found = ApprovedFound)
        compose.waitForIdle()
        assertEquals(before, at(row("Kendrick, mostly")))
        // A like makes another song of the same one.
        stage.content = stage.content.copy(found = ApprovedFound.copy(songs = FoundSongs.map { it.copy(isFavorite = true) }.toImmutableList()))
        compose.waitForIdle()
        assertEquals(before, at(row("Kendrick, mostly")))
    }

    @Test
    fun `other words begin at the top, and a list at its top stays there`() {
        val stage = show { find(ApprovedFound) }
        scrollBy(900f)
        stage.find(ApprovedFound.copy(query = "kendr"), "kendr")
        compose.waitForIdle()
        assertEquals(252f, top(hasContentDescription("Play, Kendrick Lamar")) - 110f, 1f)
        // Something before the first row: it has to be seen.
        stage.find(ApprovedFound.copy(query = "kendr", best = null), "kendr")
        compose.waitForIdle()
        stage.find(ApprovedFound.copy(query = "kendr"), "kendr")
        compose.waitForIdle()
        assertEquals(252f, top(hasContentDescription("Play, Kendrick Lamar")) - 110f, 1f)
    }

    // ---- What is composed

    @Test
    fun `a letter composes the field and nothing else`() {
        val stage = show { find(ApprovedFound) }
        val runs = count {
            stage.words = "kendr"
            compose.waitForIdle()
        }
        assertEquals("$runs", 1, runs.of("SearchField"))
        for (other in listOf("SearchPage", "ResultList", "BestCard", "ListSongRow", "TabSlider", "RoundTile", "MenuBar", "Browse")) assertEquals("$other in $runs", 0, runs.of(other))
    }

    @Test
    fun `the same answer once more composes no row`() {
        val stage = show { find(ApprovedFound) }
        val runs = count {
            stage.content = stage.content.copy(found = ApprovedFound.copy(online = ApprovedFound.online.copy(isSearching = true)))
            compose.waitForIdle()
        }
        assertTrue("the counter counts: $runs", runs.of("ResultList") > 0)
        assertEquals("$runs", 0, runs.of("ListSongRow") + runs.of("RoundTile") + runs.of("CoverTile") + runs.of("BestCard"))
    }

    @Test
    fun `another song composes two rows`() {
        val stage = show {
            playing = PlaybackRowState("l-g6", isPlaying = false)
            find(ApprovedFound)
        }
        val runs = count {
            stage.playing = PlaybackRowState("a-kendrick-s2", isPlaying = false)
            compose.waitForIdle()
        }
        assertEquals("$runs", 2, runs.of("ListSongRow"))
        assertEquals("$runs", 0, runs.of("SearchPage") + runs.of("ResultList") + runs.of("BestCard"))
    }

    @Test
    fun `the slider travels and the list scrolls without composing the page`() {
        val stage = show { find(ApprovedFound) }
        scrollBy(900f)
        scrollBy(-900f)
        val scrolling = count { repeat(8) { scrollBy(6f) } }
        assertEquals("$scrolling", 0, scrolling.of("SearchPage") + scrolling.of("ResultList") + scrolling.of("ListSongRow") + scrolling.of("BestCard"))
        compose.mainClock.autoAdvance = false
        compose.onNode(hasContentDescription("Songs") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        val travelling = count { repeat(10) { compose.mainClock.advanceTimeByFrame() } }
        assertEquals("$travelling", 0, travelling.of("SearchPage") + travelling.of("TabSlider") + travelling.of("ListSongRow"))
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun `other colours compose no tile and no row`() {
        val stage = show()
        val runs = count {
            stage.pageCover = "https://covers.test/l-g1"
            compose.waitForIdle()
        }
        assertEquals("$runs", 0, runs.of("BrowseTile") + runs.of("RecentRow") + runs.of("PartName"))
    }

    @Test
    fun `at rest nothing runs`() {
        show { find(ApprovedFound) }
        val before = compose.mainClock.currentTime
        compose.waitForIdle()
        compose.waitForIdle()
        assertEquals(before, compose.mainClock.currentTime)
    }

    // ----

    private fun show(set: SearchStage.() -> Unit = {}): SearchStage {
        val stage = SearchStage(covers).apply(set)
        compose.setContent { stage.Page(true) }
        compose.waitForIdle()
        return stage
    }

    private val isSideways = SemanticsMatcher("goes sideways") { it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null }
    private fun page() = compose.onNode(hasScrollToIndexAction() and !isSideways)
    private fun to(text: String) {
        page().performScrollToNode(hasText(text) or hasAnyDescendant(hasText(text)))
        compose.waitForIdle()
    }

    private fun scrollBy(dp: Float) {
        val px = with(compose.density) { dp.dp.toPx() }
        page().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px) }
        compose.waitForIdle()
    }

    private fun row(title: String) = hasText(title) and hasClickAction()
    private fun node(title: String) = compose.onNode(row(title))

    /** Without the button on it, which has the name too. */
    private fun tile(title: String) = compose.onAllNodes(row(title) and !hasContentDescription("Play, $title")).onFirst()
    private fun row2(title: String) = compose.onNode(row(title))
    private fun button(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction())
    private fun heading(name: String) = hasText(name) and isHeading()
    private fun at(what: SemanticsMatcher): Rect = compose.onNode(what).fetchSemanticsNode().boundsInRoot.let { px ->
        fun dp(value: Float) = Math.round(value / compose.density.density).toFloat()
        Rect(dp(px.left), dp(px.top), dp(px.right), dp(px.bottom))
    }

    private fun top(what: SemanticsMatcher) = at(what).top
    private fun height(what: SemanticsMatcher) = at(what).height

    /** How often each of the app's composables ran in [action], by name. */
    @OptIn(InternalComposeTracingApi::class)
    private fun count(action: () -> Unit): Map<String, Int> {
        val runs = mutableMapOf<String, Int>()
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
}

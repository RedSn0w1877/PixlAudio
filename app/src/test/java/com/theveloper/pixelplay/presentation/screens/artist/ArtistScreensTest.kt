package com.theveloper.pixelplay.presentation.screens.artist

import android.app.Application
import android.content.Intent
import android.net.ConnectivityManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.navigation.NavOptionsBuilder
import com.theveloper.pixelplay.data.artist.OnlineRelease
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.presentation.viewmodel.ArtistDetailUiState
import com.theveloper.pixelplay.presentation.viewmodel.ArtistListRow
import com.theveloper.pixelplay.presentation.viewmodel.ArtistSongOrder
import com.theveloper.pixelplay.presentation.viewmodel.ArtistSongsUi
import com.theveloper.pixelplay.presentation.viewmodel.NameLook
import com.theveloper.pixelplay.presentation.viewmodel.OnlineAlbumUi
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The artist's pages over pretended ViewModels: every touch reaches what it is meant for, and nothing moves by itself. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class ArtistScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val covers = PlayerPageCovers()
    private lateinit var stage: ArtistStage
    private val density get() = compose.activity.resources.displayMetrics.density

    @Before
    fun setUp() {
        covers.install()
        stage = ArtistStage(covers, compose.activity.applicationContext)
        // Without the stand-ins for mini player and menu bar.
        stage.bars = 150.dp
    }

    @OptIn(InternalComposeTracingApi::class)
    @After
    fun stopCounting() = Composer.setTracer(null)

    private fun zara() {
        stage.zara()
        compose.setContent { stage.ArtistPage(true) }
        settle()
    }

    /** Names and lettering are made on other threads: that takes real time. */
    private fun settle() = repeat(8) {
        Thread.sleep(30)
        compose.waitForIdle()
    }

    private fun to(what: SemanticsMatcher) {
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(what)
        compose.waitForIdle()
    }

    private fun tap(what: SemanticsMatcher) {
        to(what)
        compose.onNode(what).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun button(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction())
    private fun went(route: String) = verify(exactly = 1) { stage.nav.navigate(route, any<NavOptionsBuilder.() -> Unit>()) }
    private val songs = ZaraParts.top.map { it.song }

    // ---- The head

    @Test
    fun `play, shuffle and the heart`() {
        zara()
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        verify(exactly = 1) { stage.player.playSongs(songs, songs[0], "Zara Larsson", any()) }
        button("Shuffle play artist").performClick()
        compose.waitForIdle()
        verify(exactly = 1) { stage.player.playSongsShuffled(songs, "Zara Larsson", any(), true) }
        button("Love this artist").performClick()
        verify(exactly = 1) { stage.artist.setLoved(false) }
    }

    @Test
    fun `without a connection play and shuffle say so, and every song shuffles what is on the phone`() {
        zara()
        shadowOf(compose.activity.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        button("Shuffle play artist").performClick()
        compose.waitForIdle()
        verify(exactly = 1) { stage.artist.songsToPlay(false) }
        coVerify(exactly = 1) { stage.artist.songsToShuffle(false) }
    }

    @Test
    fun `its name is said once, as a heading, whether it is drawn or written`() {
        zara()
        compose.onNode(hasContentDescription("Zara Larsson") and isHeading()).assertIsDisplayed()
        compose.runOnIdle { stage.state.value = stage.state.value.copy(look = NameLook.Written) }
        settle()
        compose.onNode(hasContentDescription("Zara Larsson") and isHeading()).assertIsDisplayed()
    }

    @Test
    fun `back and share`() {
        zara()
        button("Share").performClick()
        val sent = shadowOf(compose.activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals("Zara Larsson\nhttps://open.spotify.com/search/Zara%20Larsson/artists", sent.getStringExtra(Intent.EXTRA_TEXT))
        button("Back").performClick()
        verify(exactly = 1) { stage.nav.popBackStack() }
    }

    @Test
    fun `the menu has the station, block and the picture`() {
        every { stage.blocked.index.contains(5L, "Zara Larsson") } returns false
        zara()
        fun choose(words: String) {
            button("More options").performClick()
            settle()
            compose.onNodeWithText(words).performClick()
            settle()
        }
        choose("Start station")
        verify(exactly = 1) { stage.brain.startArtistStation }
        choose("Block artist")
        verify(exactly = 1) { stage.blocked.block }
        // No picture of the listener's own, so nothing to take back.
        button("More options").performClick()
        settle()
        compose.onNodeWithText("Reset to default").assertDoesNotExist()
        compose.onNodeWithText("Change photo").assertIsDisplayed()
        compose.runOnIdle { stage.state.value = stage.state.value.copy(artist = stage.state.value.artist!!.copy(customImageUri = "/own.jpg")) }
        settle()
        compose.onNodeWithText("Reset to default").performClick()
        settle()
        verify(exactly = 1) { stage.artist.clearCustomImage() }
    }

    // ---- What is below

    @Test
    fun `a song plays among the others, has its menu, and can be chosen`() {
        zara()
        val row = hasText("Midnight Sun") and hasText("Midnight Sun · 2025") and hasClickAction()
        tap(row)
        verify(exactly = 1) { stage.player.showAndPlaySong(songs[1], songs, "Zara Larsson", any(), any(), any(), any()) }
        button("More options for Midnight Sun").performClick()
        verify(exactly = 1) { stage.player.selectSongForInfo(songs[1]) }
        compose.onNode(row).performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        button("Select All").performClick()
        compose.onNodeWithText("5 selected").assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(0, stage.selection.selectedSongs.value.size)
    }

    @Test
    fun `the newest release plays and opens`() {
        coEvery { stage.artist.songsOf(ZaraParts.latest!!) } returns someSongs(2)
        zara()
        button("Play, Fast Emotion").performClick()
        compose.waitForIdle()
        verify(exactly = 1) { stage.player.playSongs(someSongs(2), someSongs(2)[0], "Fast Emotion", any()) }
        compose.onNodeWithText("New single · Nov 19").assertIsDisplayed()
        compose.onNode(hasText("Fast Emotion") and hasClickAction()).performClick()
        went(Screen.OnlineAlbum.createRoute("a-zara-l", 5L))
    }

    @Test
    fun `without a connection an album the library has opens from there`() {
        zara()
        val both = ZaraParts.latest!!.copy(libraryId = 8L)
        compose.runOnIdle { stage.state.value = stage.state.value.copy(parts = ZaraParts.copy(latest = both)) }
        shadowOf(compose.activity.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        compose.waitForIdle()
        compose.onNode(hasText("Fast Emotion") and hasClickAction()).performClick()
        went(Screen.AlbumDetail.createRoute(8L))
    }

    @Test
    fun `one that cannot be had says so`() {
        coEvery { stage.artist.songsOf(any()) } returns emptyList()
        zara()
        button("Play, Fast Emotion").performClick()
        compose.waitForIdle()
        verify(exactly = 1) { stage.player.sendToast(any()) }
        verify(exactly = 0) { stage.player.playSongs(any(), any(), any(), any()) }
    }

    @Test
    fun `every song, an album, all of them, the text and a similar artist`() {
        zara()
        tap(hasText("Every song by Zara Larsson") and hasClickAction())
        went(Screen.ArtistSongs.createRoute(5L, "Zara Larsson", "11"))
        to(hasContentDescription("See all: Albums"))
        compose.onNodeWithText("Singles and EPs").assertDoesNotExist()
        tap(hasContentDescription("See all: Albums"))
        to(hasText("Singles and EPs"))
        tap(hasText("Four Songs") and hasText("2023 · EP"))
        went(Screen.OnlineAlbum.createRoute("a-zara-s0", 5L))
        to(hasText("Zara Larsson grew up", substring = true))
        to(hasText("Fans also like"))
        tap(hasText("Dua Lipa") and hasClickAction())
        went(Screen.ArtistDetail.createRoute(SpotifyRepository.unifiedArtistId("Dua Lipa"), "Dua Lipa", online = "zara0"))
    }

    // ---- Nothing jumps

    private fun top(what: SemanticsMatcher) = compose.onNode(what).fetchSemanticsNode().boundsInRoot.top / density

    @Test
    fun `lettering and lists that come late move nothing`() {
        stage.state.value = ArtistDetailUiState(name = "Zara Larsson", effectiveImageUrl = cover("a-zara"), isLoading = false)
        compose.setContent { stage.ArtistPage(true) }
        settle()
        // Before the disk has been looked at nobody knows where the parts will stand.
        compose.onNodeWithText("Top songs").assertDoesNotExist()
        compose.runOnIdle { stage.state.value = stage.state.value.copy(isAsking = true) }
        settle()
        val play = top(hasText("Play") and hasClickAction())
        val head = top(hasText("Top songs"))
        compose.onNode(hasText("Play") and hasClickAction()).assertIsNotEnabled()
        for (look in listOf(NameLook.Written, NameLook.Drawn(stage.lettering("a-zara", "Zara Larsson", 0xFFE0177B.toInt())))) {
            compose.runOnIdle { stage.state.value = stage.state.value.copy(look = look) }
            settle()
            assertEquals(play, top(hasText("Play") and hasClickAction()), 0.01f)
        }
        compose.runOnIdle { stage.zara() }
        settle()
        assertEquals(play, top(hasText("Play") and hasClickAction()), 0.01f)
        assertEquals(head, top(hasText("Top songs")), 0.01f)
    }

    /** Whether the catalogue does not know them or cannot be asked: no place is kept for a release that never comes. */
    @Test
    fun `the library's songs stand where their places were`() {
        stage.libraryOnly(withParts = false)
        compose.setContent { stage.ArtistPage(true) }
        settle()
        val head = top(hasText("Top songs"))
        compose.runOnIdle { stage.libraryOnly() }
        settle()
        assertEquals(head, top(hasText("Top songs")), 0.01f)
        assertEquals(592f, head, 1f)
        assertEquals(636f, top(hasText("Bags") and hasClickAction()), 1f)
    }

    /** In the places of the approved picture, from its source: 462 photo, 496 play, 584 the newest, 704 top songs, 52 covers from 754. */
    @Test
    fun `everything stands where it was drawn`() {
        zara()
        assertEquals(496f, top(hasText("Play") and hasClickAction()), 1f)
        assertEquals(584f, top(hasText("Fast Emotion") and hasClickAction()), 1f)
        assertEquals(54f, top(hasContentDescription("Back")), 1f)
        assertEquals(704f, top(hasText("Top songs")), 1f)
        // A row begins 6 above its cover.
        assertEquals(748f, top(hasText("Stateside") and hasClickAction()), 1f)
    }

    @OptIn(InternalComposeTracingApi::class)
    @Test
    fun `scrolling the head composes nothing of it, and another playing song only its row`() {
        zara()
        val seen = HashMap<String, Int>()
        Composer.setTracer(object : CompositionTracer {
            override fun isTraceInProgress() = true
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                val name = info.substringBefore(" (").substringAfterLast('.')
                if (name in setOf("ArtistHead", "ArtistPage", "LatestCard", "ArtistDetailScreen", "ListSongRow")) seen[name] = (seen[name] ?: 0) + 1
            }
            override fun traceEventEnd() = Unit
        })
        repeat(6) {
            compose.onAllNodes(hasScrollToIndexAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 12 * density) }
            compose.waitForIdle()
        }
        // Rows that come into sight are composed once, the rest not at all.
        assertEquals(setOf<String>(), seen.keys - "ListSongRow")
        seen.clear()
        compose.runOnIdle { stage.playing = com.theveloper.pixelplay.presentation.components.PlaybackRowState(songs[0].id, false) }
        compose.waitForIdle()
        assertTrue("$seen", (seen["ListSongRow"] ?: 0) <= 1 && seen.keys - "ListSongRow" == setOf<String>())
    }

    // ---- Low windows

    private fun everythingHasItsPlace() {
        stage.bars = 174.dp
        stage.insets = PaddingValues(top = 24.dp, bottom = 16.dp)
        zara()
        fun bounds(what: SemanticsMatcher) = compose.onNode(what).fetchSemanticsNode().boundsInRoot
        val play = bounds(hasText("Play") and hasClickAction())
        for (name in listOf("Back", "Share", "More options")) assertFalse(name, bounds(hasContentDescription(name) and hasClickAction()).overlaps(play))
        val free = compose.activity.resources.displayMetrics.heightPixels - 174 * density
        assertTrue("Play ends at ${play.bottom} of $free", play.bottom <= free + 1)
    }

    @Test @Config(qualifiers = "w844dp-h390dp-land-xhdpi") fun `on its side`() = everythingHasItsPlace()
    @Test @Config(qualifiers = "w411dp-h450dp-xhdpi") fun `on half of a screen`() = everythingHasItsPlace()

    @Test
    fun `an error says what is wrong and leads back`() {
        stage.state.value = ArtistDetailUiState(error = "Could not find the artist.", isLoading = false)
        compose.setContent { stage.ArtistPage(true) }
        compose.onNodeWithText("Could not find the artist.").assertIsDisplayed()
        button("Back").performClick()
        verify(exactly = 1) { stage.nav.popBackStack() }
    }

    // ---- Every song

    @Test
    fun `the list plays from a song on, is searched, ordered and shuffled`() {
        stage.list.value = ArtistSongsUi("Zara Larsson", cover("a-zara"), ZaraParts.top.map { ArtistListRow.OfSong(it) }, songs, 311, hasOthers = true, isReading = false)
        compose.setContent { stage.SongsPage(true) }
        settle()
        compose.onNodeWithText("Zara Larsson · 311 songs").assertIsDisplayed()
        compose.onNode(hasText("Lush Life") and hasClickAction()).performClick()
        verify(exactly = 1) { stage.player.showAndPlaySong(songs[2], songs, "Zara Larsson", any(), any(), any(), any()) }
        button("Shuffle play artist").performClick()
        verify(exactly = 1) { stage.player.playSongsShuffled(songs, "Zara Larsson", any(), true) }
        compose.onNode(hasSetTextAction()).performTextInput("lush")
        verify { stage.songs.look("lush") }
        for ((words, order) in listOf("Newest first" to ArtistSongOrder.NEWEST, "By album" to ArtistSongOrder.ALBUM)) {
            button("Order and filter").performClick()
            settle()
            compose.onNodeWithText(words).performClick()
            settle()
            verify(exactly = 1) { stage.songs.order(order) }
        }
        button("Order and filter").performClick()
        settle()
        compose.onNodeWithText("Only songs in your library").performClick()
        verify(exactly = 1) { stage.songs.onlyMine(true) }
    }

    @Test
    fun `by album each of them plays, and opens where the library has it`() {
        val albums = listOf(ArtistListRow.OfAlbum("So Good", 2017, null, 8L, songs.take(2)), ArtistListRow.OfSong(ZaraParts.top[0]), ArtistListRow.OfAlbum("Midnight Sun", 2025, null, null, songs.drop(2)))
        stage.list.value = ArtistSongsUi("Zara Larsson", null, albums, songs, 5, ArtistSongOrder.ALBUM, isReading = false)
        compose.setContent { stage.SongsPage(true) }
        settle()
        button("Play So Good").performClick()
        verify(exactly = 1) { stage.player.showAndPlaySong(songs[0], songs.take(2), "So Good", any(), any(), any(), any()) }
        compose.onNode(hasText("So Good") and hasText("2017 · 2 songs")).performClick()
        went(Screen.AlbumDetail.createRoute(8L))
    }

    @Test
    fun `a list that could not be read to its end says so, and can be asked for again`() {
        stage.list.value = ArtistSongsUi("Zara Larsson", cover("a-zara"), ZaraParts.top.map { ArtistListRow.OfSong(it) }, songs, 5, isReading = false, isStopped = true)
        compose.setContent { stage.SongsPage(true) }
        settle()
        compose.onNodeWithText("Could not load the rest of the songs").assertIsDisplayed()
        compose.onNodeWithText("Finding more songs").assertDoesNotExist()
        compose.onNode(hasText("Retry") and hasClickAction()).performClick()
        verify(exactly = 1) { stage.songs.again() }
        // With nothing at all as well, and not when only the listener's own songs are wanted.
        compose.runOnIdle { stage.list.value = ArtistSongsUi("Zara Larsson", isReading = false, isStopped = true) }
        settle()
        compose.onNodeWithText("Could not load the songs").assertIsDisplayed()
        compose.onNodeWithText("No songs yet").assertDoesNotExist()
        compose.runOnIdle { stage.list.value = ArtistSongsUi("Zara Larsson", null, ZaraParts.top.take(1).map { ArtistListRow.OfSong(it) }, songs.take(1), 5, onlyMine = true, isReading = false, isStopped = true) }
        settle()
        compose.onNodeWithText("Could not load the rest of the songs").assertDoesNotExist()
    }

    // ---- An album of the catalogue

    /** A tap that waited for the songs would open the menu by itself when they come. */
    @Test
    fun `the menu of an album waits for its songs`() {
        compose.setContent { stage.AlbumPage(true) }
        settle()
        button("More options").assertIsNotEnabled()
        compose.runOnIdle { stage.online.value = OnlineAlbumUi(OnlineRelease("a1", "Midnight Sun", "Zara Larsson", "2025-09-26", cover("a-zara-b2"), 5), songs, isLoading = false) }
        settle()
        compose.onNodeWithText("Play next").assertDoesNotExist()
        button("More options").performClick()
        settle()
        compose.onNodeWithText("Play next").assertIsDisplayed()
    }

    @Test
    fun `an album of the catalogue plays like any other`() {
        stage.online.value = OnlineAlbumUi(OnlineRelease("a1", "Midnight Sun", "Zara Larsson", "2025-09-26", cover("a-zara-b2"), 5), songs.mapIndexed { i, song -> song.copy(trackNumber = i + 1) }, isLoading = false)
        compose.setContent { stage.AlbumPage(true) }
        settle()
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        verify(exactly = 1) { stage.player.playSongs(match { it.size == 5 }, any(), "Midnight Sun", any()) }
        button("Favorite").performClick()
        verify(exactly = 1) { stage.player.likeSelectedSongs(match { it.size == 5 }) }
    }

    @Test
    fun `one that cannot be had says so and leads back`() {
        stage.online.value = OnlineAlbumUi(isLoading = false)
        compose.setContent { stage.AlbumPage(true) }
        compose.onNodeWithText("Could not open this album").assertIsDisplayed()
        button("Back").performClick()
        verify(exactly = 1) { stage.nav.popBackStack() }
    }
}

package com.theveloper.pixelplay.presentation.screens.songs

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.PageHint
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.presentation.screens.Mix
import com.theveloper.pixelplay.presentation.viewmodel.AlbumDetailUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel.Companion.FOLDER_PLAYLIST_PREFIX
import com.theveloper.pixelplay.presentation.viewmodel.StablePlayerState
import io.mockk.every
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Albums, playlists and mixes as the app shows them, over pretended ViewModels: every touch reaches what it is meant for. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class SongsScreensTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val covers = PlayerPageCovers()
    private lateinit var stage: SongsStage

    @Before
    fun setUp() {
        covers.install()
        stage = SongsStage(covers, compose.activity.applicationContext)
        // Without the stand-ins for mini player and menu bar.
        stage.bars = 150.dp
    }

    @OptIn(InternalComposeTracingApi::class)
    @After
    fun stopCounting() = Composer.setTracer(null)

    // ---- Albums

    private fun album() {
        stage.show(Currents, CurrentsSongs)
        compose.setContent { stage.AlbumPage(true) }
        compose.waitForIdle()
    }

    @Test
    fun `play begins with the first song, in order`() {
        every { stage.player.stablePlayerState } returns MutableStateFlow(StablePlayerState(isShuffleEnabled = true))
        album()
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        verify(exactly = 1) { stage.player.playSongs(CurrentsSongs, CurrentsSongs[0], "Currents", any()) }
        verify(exactly = 1) { stage.player.toggleShuffle(any()) }
        button("Shuffle play album").performClick()
        verify(exactly = 1) { stage.player.playSongsShuffled(CurrentsSongs, "Currents", any(), true) }
    }

    @Test
    fun `a song plays among the others, and has its menu`() {
        album()
        row("Let It Happen").performClick()
        verify(exactly = 1) { stage.player.showAndPlaySong(CurrentsSongs[0], CurrentsSongs, "Currents", any(), any(), any(), any()) }
        button("More options for Let It Happen").assertIsBigEnough().performClick()
        verify(exactly = 1) { stage.player.selectSongForInfo(CurrentsSongs[0]) }
    }

    @Test
    fun `its name is a heading, and the line says the rest`() {
        album()
        compose.onNode(hasText("Currents") and isHeading()).assertIsDisplayed()
        compose.onNodeWithText("Tame Impala · 2015 · 13 songs · 51 min").assertIsDisplayed()
    }

    @Test
    fun `the heart likes all songs, and takes back only its own`() {
        val before = CurrentsSongs.take(3).map { it.id }.toSet()
        stage.favorites.value = before
        album()
        assertEquals("Off", button("Favorite").state())
        button("Favorite").performClick()
        // The library tells of the album again: every song knows now that it is liked.
        stage.show(Currents, CurrentsSongs.map { it.copy(isFavorite = true) })
        compose.waitForIdle()
        assertEquals(CurrentsSongs.map { it.id }.toSet(), stage.favorites.value)
        assertEquals("On", button("Favorite").state())
        button("Favorite").performClick()
        compose.waitForIdle()
        assertEquals(before, stage.favorites.value)
        assertEquals("Off", button("Favorite").state())
    }

    @Test
    fun `an album that was liked as a whole before loses all its hearts`() {
        stage.favorites.value = CurrentsSongs.map { it.id }.toSet() + "another"
        album()
        assertEquals("On", button("Favorite").state())
        button("Favorite").performClick()
        compose.waitForIdle()
        assertEquals(setOf("another"), stage.favorites.value)
    }

    // ---- Mixes

    @Test
    fun `a mix wears the cover of its tile until its songs are there`() {
        val reading = someMix(emptyList(), reading = true)
        compose.setContent { stage.MixPage(true, Mix(reading.name, reading.songs, reading.reasons, reading.newIds, isReading = true, coverHint = cover("l-m1"))) }
        compose.waitForIdle()
        verify { stage.player.themeStateHolder.peekPlayerSchemes(cover("l-m1")) }
        compose.onNode(hasText("Daily Mix") and isHeading()).assertIsDisplayed()
    }

    // ---- Low windows

    /** Nothing at the top of the page lies over something else, and Play is not behind the mini player. */
    private fun everythingHasItsPlace(name: String) {
        // With the mini player that a playing song brings.
        stage.bars = 174.dp
        stage.insets = PaddingValues(top = 24.dp, bottom = 16.dp)
        stage.show(Currents.copy(title = name), CurrentsSongs)
        compose.setContent { stage.AlbumPage(true) }
        // The name is set on another thread: that takes real time, not the clock's.
        repeat(10) {
            Thread.sleep(50)
            compose.waitForIdle()
        }
        val title = bounds(hasText(name) and isHeading())
        val play = bounds(hasText("Play") and hasClickAction())
        val density = compose.activity.resources.displayMetrics.density
        val buttons = listOf("Back", "Download all songs", "More options").map { it to bounds(hasContentDescription(it) and hasClickAction()) }
        for ((button, place) in buttons + ("Play" to play)) assertFalse("$button at $place, $name at $title", place.overlaps(title))
        for ((button, place) in buttons) assertFalse("$button at $place, Play at $play", place.overlaps(play))
        assertTrue("The clock ends at ${24 * density}, the name begins at ${title.top}", title.top >= 24 * density - 1f)
        val free = compose.activity.resources.displayMetrics.heightPixels - 174 * density
        assertTrue("Play ends at ${play.bottom} of $free", play.bottom <= free)
    }

    private fun bounds(what: SemanticsMatcher) = compose.onNode(what).fetchSemanticsNode().boundsInRoot

    @Test @Config(qualifiers = "w844dp-h390dp-land-xhdpi")
    fun `on its side, a short name`() = everythingHasItsPlace("Currents")

    @Test @Config(qualifiers = "w844dp-h390dp-land-xhdpi")
    fun `on its side, a name on two lines`() = everythingHasItsPlace("When We All Fall Asleep, Where Do We Go?")

    /** Before Android 14 large text makes large letters larger too: twice 96 for each line. */
    @Test @Config(sdk = [30], qualifiers = "w844dp-h390dp-land-xhdpi", fontScale = 2f)
    fun `on its side with the largest text`() = everythingHasItsPlace("When We All Fall Asleep, Where Do We Go?")

    @Test @Config(sdk = [30], qualifiers = "w640dp-h360dp-land-xhdpi", fontScale = 2f)
    fun `on its side, a small phone with the largest text`() = everythingHasItsPlace("Hit Me Hard and Soft")

    @Test @Config(qualifiers = "w411dp-h450dp-xhdpi")
    fun `on half of a screen`() = everythingHasItsPlace("When We All Fall Asleep, Where Do We Go?")

    @Test @Config(qualifiers = "w844dp-h390dp-land-xhdpi")
    fun `on its side one song is there to see`() {
        everythingHasItsPlace("Currents")
        val free = compose.activity.resources.displayMetrics.run { heightPixels - 174 * density }
        assertTrue(bounds(hasText("Let It Happen") and hasClickAction()).bottom <= free + 4 * compose.activity.resources.displayMetrics.density)
        row("Nangs").performTouchInput { longClick() }
        compose.waitForIdle()
        // The name makes room for what is being done.
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNode(hasText("Currents") and isHeading()).assertDoesNotExist()
    }

    @Test @Config(qualifiers = "es-w360dp-h740dp-xhdpi", fontScale = 1.3f)
    fun `the number of songs leaves the buttons beside it their place`() {
        album()
        compose.runOnUiThread { CurrentsSongs.take(12).forEach(stage.selection::toggleSelection) }
        compose.waitForIdle()
        compose.onNodeWithText("12 seleccionados").assertIsDisplayed()
        for (words in listOf(R.string.common_select_all, R.string.library_selection_more_options, R.string.common_cancel)) {
            button(compose.activity.getString(words)).assertIsDisplayed().assertIsBigEnough()
        }
        button(compose.activity.getString(R.string.common_cancel)).performClick()
        assertEquals(0, stage.selection.selectedSongs.value.size)
    }

    @Test
    fun `download, more and back are at the top`() {
        album()
        button("Download all songs").assertIsBigEnough().performClick()
        verify(exactly = 1) { stage.albums.download() }
        for ((words, done) in listOf<Pair<String, () -> Unit>>(
            "Play next" to { verify(exactly = 1) { stage.player.addSelectedAsNext(CurrentsSongs) } },
            "Add to queue" to { verify(exactly = 1) { stage.player.addSelectedToQueue(CurrentsSongs) } },
            "Start station from this album" to { verify(exactly = 1) { stage.brain.startAlbumStation } },
        )) {
            button("More options").performClick()
            compose.waitForIdle()
            compose.onNodeWithText(words).performClick()
            compose.waitForIdle()
            done()
        }
        button("Back").assertIsBigEnough().performClick()
        verify(exactly = 1) { stage.nav.popBackStack() }
    }

    @Test
    fun `songs are chosen by a long press, and back ends it`() {
        album()
        row("Nangs").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        // The row of buttons over the cover made room.
        button("Back").assertDoesNotExist()
        row("Let It Happen").performClick()
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        button("Select All").performClick()
        compose.onNodeWithText("13 selected").assertIsDisplayed()
        back()
        button("Back").assertIsDisplayed()
        assertEquals(0, stage.selection.selectedSongs.value.size)
        verify(exactly = 0) { stage.nav.popBackStack() }
    }

    @Test
    fun `what was chosen is forgotten when the page is left`() {
        var there by mutableStateOf(true)
        stage.show(Currents, CurrentsSongs)
        compose.setContent { if (there) stage.AlbumPage(true) }
        compose.waitForIdle()
        row("Nangs").performTouchInput { longClick() }
        assertEquals(1, stage.selection.selectedSongs.value.size)
        there = false
        compose.waitForIdle()
        assertEquals(0, stage.selection.selectedSongs.value.size)
    }

    @Test
    fun `the tile that was tapped gives the page its first frame`() {
        PageHints.putAlbum("77", PageHint("Currents", cover("al-currents")))
        compose.setContent { stage.AlbumPage(true, id = "77") }
        compose.waitForIdle()
        compose.onNode(hasText("Currents") and isHeading()).assertIsDisplayed()
        compose.onNodeWithContentDescription("Cover of Currents").assertIsDisplayed()
        // Nothing to play yet, and nothing for the menu to do.
        compose.onNode(hasText("Play") and hasClickAction()).assertIsNotEnabled()
        compose.onNode(hasContentDescription("More options") and hasClickAction()).assertIsNotEnabled()
        stage.show(Currents, CurrentsSongs)
        compose.waitForIdle()
        row("Let It Happen").assertIsDisplayed()
    }

    @Test
    fun `an error says what is wrong and leads back`() {
        stage.album.value = AlbumDetailUiState(error = "Album not found")
        compose.setContent { stage.AlbumPage(true) }
        compose.onNodeWithText("Album not found").assertIsDisplayed()
        button("Back").performClick()
        verify(exactly = 1) { stage.nav.popBackStack() }
    }

    // ---- Playlists

    private fun playlist(playlist: Playlist = Summer, id: String = playlist.id) {
        stage.show(playlist, SummerSongs)
        compose.setContent { stage.PlaylistPage(true, id, playlist.coverImageUri) }
        compose.waitForIdle()
    }

    private fun menu(words: String) {
        button("More Options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(words).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test
    fun `a playlist plays, shuffles, and plays from a song on`() {
        playlist()
        compose.onNodeWithText("24 songs · 1 h 22 min").assertIsDisplayed()
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        verify(exactly = 1) { stage.player.playSongs(SummerSongs, SummerSongs[0], "Summer 26", any()) }
        button("Shuffle play playlist").performClick()
        verify(exactly = 1) { stage.player.playSongsShuffled(SummerSongs, "Summer 26", "p1", true) }
        row("Delilah").performClick()
        verify(exactly = 1) { stage.player.playSongs(SummerSongs, SummerSongs[0], "Summer 26", "p1") }
        verify { stage.playlists.loadPlaylistDetails("p1") }
        button("Edit playlist").assertIsBigEnough()
        button("Add songs").assertIsBigEnough()
    }

    @Test
    fun `everything the old page could do is in its menu`() {
        playlist()
        menu("Start station from this playlist")
        verify(exactly = 1) { stage.brain.startPlaylistStation }
        menu("Download all songs")
        verify(exactly = 1) { stage.playlists.downloadAllSongsInCurrentPlaylist() }
        menu("Process all on-device")
        verify(exactly = 1) { stage.playlists.instrumentalizeAllSongsInCurrentPlaylist() }
        menu("Process all in cloud")
        verify(exactly = 1) { stage.cloud.startNow(SummerSongs, "Summer 26") }
        menu("Set default transition")
        menu("Sort Songs")
        verify(exactly = 1) { stage.player.showSortingSheet() }
        compose.onNodeWithText("Duration").performScrollTo().performClick()
        verify(exactly = 1) { stage.playlists.sortPlaylistSongs(match { it.methodKey == "song_duration" }) }
        compose.waitForIdle()
        assertEquals(false, stage.sorting.value)
        menu("Delete playlist")
        verify(exactly = 0) { stage.playlists.deletePlaylist(any()) }
        compose.onNode(hasText("Delete") and hasClickAction()).performClick()
        verify(exactly = 1) { stage.playlists.deletePlaylist("p1") }
        verify(exactly = 1) { stage.nav.popBackStack() }
    }

    @Test
    fun `the menu knows the order`() {
        stage.show(Summer, SummerSongs)
        stage.playlist.value = stage.playlist.value.copy(currentPlaylistSongsSortOption = SortOption.SongArtist)
        compose.setContent { stage.PlaylistPage(true, picture = Summer.coverImageUri) }
        button("More Options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Export Playlist").assertExists()
        compose.onNode(hasText("Sort Songs") and hasText("Artist", substring = true)).assertExists()
    }

    @Test
    fun `songs are put in order by their handles, and told once`() {
        playlist()
        menu("Reorder songs")
        compose.onNodeWithText("Reorder songs").assertIsDisplayed()
        button("More options for Delilah").assertDoesNotExist()
        // What the handle does, for whoever cannot drag.
        val actions = row("Sexy to Someone").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Move up", "Move down"), actions.map { it.label })
        compose.runOnUiThread { actions[0].action() }
        compose.waitForIdle()
        val swapped = listOf(SummerSongs[1], SummerSongs[0]) + SummerSongs.drop(2)
        verify(exactly = 1) { stage.playlists.savePlaylistSongOrder("p1", swapped.map { it.id }) }
        button("Done").performClick()
        compose.waitForIdle()
        button("More options for Delilah").assertExists()
    }

    @Test
    fun `a handle carries its song along`() {
        playlist()
        menu("Reorder songs")
        val density = compose.activity.resources.displayMetrics.density
        compose.onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 300f * density) }
        compose.waitForIdle()
        val row = row("Delilah").fetchSemanticsNode().boundsInRoot
        compose.onNode(hasScrollToIndexAction()).performTouchInput {
            // The handle is the last 48 of the row.
            down(Offset(row.right - 24.dp.toPx(), row.center.y))
            repeat(16) { moveBy(Offset(0f, 5.dp.toPx())) }
        }
        compose.waitForIdle()
        verify(exactly = 0) { stage.playlists.savePlaylistSongOrder(any(), any()) }
        compose.onNode(hasScrollToIndexAction()).performTouchInput { up() }
        compose.waitForIdle()
        verify(exactly = 1) { stage.playlists.savePlaylistSongOrder("p1", match { it[0] == "l-f3" && it[1] == "l-n2" && it.size == 24 }) }
    }

    @Test
    fun `songs are taken out one by one`() {
        playlist()
        menu("Remove songs")
        compose.onNodeWithText("Remove songs").assertIsDisplayed()
        row("Delilah").performClick()
        compose.onAllNodes(hasContentDescription("Remove from playlist"))[0].performClick()
        verify(exactly = 1) { stage.playlists.removeSongFromPlaylist("p1", "l-n2") }
        back()
        compose.onNodeWithText("Remove songs").assertDoesNotExist()
    }

    @Test
    fun `looking for a song leaves only what fits`() {
        playlist()
        menu("Find in this list")
        compose.onNode(hasContentDescription("Find in this list")).performTextInput("nights")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Delilah")).fetchSemanticsNodes().isEmpty() }
        row("Nights").assertIsDisplayed().performClick()
        verify(exactly = 1) { stage.player.playSongs(listOf(SummerSongs[3]), SummerSongs[3], "Summer 26", "p1") }
        compose.onNode(hasContentDescription("Find in this list")).performTextInput("zzz")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("No matches", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        button("Cancel").performClick()
        compose.waitForIdle()
        row("Delilah").assertExists()
        button("Back").assertExists()
    }

    @Test
    fun `a folder can be played, sorted and searched, but not changed`() {
        playlist(Playlist("${FOLDER_PLAYLIST_PREFIX}music", "Music", SummerSongs.map { it.id }))
        button("Edit playlist").assertDoesNotExist()
        button("Add songs").assertDoesNotExist()
        button("More Options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Sort Songs").assertExists()
        compose.onNodeWithText("Find in this list").assertExists()
        for (words in listOf("Reorder songs", "Remove songs", "Delete playlist", "Export Playlist")) compose.onNodeWithText(words).assertDoesNotExist()
    }

    @Test
    fun `where a playlist comes from`() {
        playlist(Summer.copy(source = "SPOTIFY"))
        compose.onNodeWithText("From Spotify · 24 songs · 1 h 22 min").assertIsDisplayed()
        stage.playlist.value = PlaylistUiState(currentPlaylistDetails = Summer.copy(isAiGenerated = true), currentPlaylistSongs = SummerSongs)
        compose.waitForIdle()
        compose.onNodeWithText("Made with AI · 24 songs · 1 h 22 min").assertIsDisplayed()
    }

    @Test
    fun `an empty playlist offers to add songs`() {
        stage.show(Summer.copy(songIds = emptyList()), emptyList())
        compose.setContent { stage.PlaylistPage(true) }
        compose.onNodeWithText("This playlist is empty.").assertIsDisplayed()
        button("Add songs").assertIsDisplayed()
        compose.onNode(hasText("Play") and hasClickAction()).assertIsNotEnabled()
        // It can be named, given a cover and deleted all the same.
        button("Edit playlist").assertExists()
    }

    @Test
    fun `one that is gone leads back`() {
        stage.playlist.value = PlaylistUiState(playlistNotFound = true)
        compose.setContent { stage.PlaylistPage(true) }
        compose.onNodeWithText("Playlist not found.").assertIsDisplayed()
        button("Back").performClick()
        verify(exactly = 1) { stage.nav.popBackStack() }
    }

    // ---- Mixes

    @Test
    fun `a mix says why its songs are there and keeps the new ones`() {
        val done = mutableListOf<String>()
        compose.setContent { stage.MixPage(true, someMix(), onRemix = { done += "remix" }, onAsk = { done += "ask" }, done = { done += it }) }
        compose.waitForIdle()
        compose.onNodeWithText("Made for you · 24 songs · 1 h 22 min").assertIsDisplayed()
        compose.onNode(hasText("Why these?", substring = true)).assertExists()
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        button("Shuffle").performClick()
        button("Remix this mix").performClick()
        button("AI Playlist Generator").performClick()
        assertEquals(listOf("play", "shuffle", "remix", "ask"), done)
        button("Save mix to a playlist").assertIsBigEnough()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("BIRDS OF A FEATHER"))
        compose.onAllNodes(hasContentDescription("Save"))[0].performClick()
        verify(exactly = 1) { stage.player.brainSession.saveEngineSongs(listOf("l-g4")) }
        compose.onNodeWithContentDescription("Saved").assertExists()
    }

    @Test
    fun `one that is made once a week can be saved beside play`() {
        compose.setContent { stage.MixPage(true, someMix()) }
        compose.waitForIdle()
        button("Remix this mix").assertDoesNotExist()
        button("Save mix to a playlist").assertIsBigEnough()
    }

    // ---- Long lists

    private val many = List(2_000) { queueSong("m$it", "Song number $it", "Artist $it") }

    @Test
    fun `with another song only its row and the one before are composed`() {
        stage.playing = PlaybackRowState("m1", false)
        stage.show(Summer.copy(songIds = many.map { it.id }), many)
        compose.setContent { stage.PlaylistPage(true, picture = Summer.coverImageUri) }
        compose.waitForIdle()
        val runs = count {
            stage.playing = PlaybackRowState("m2", false)
            compose.waitForIdle()
        }
        assertTrue("$runs", runs.of("ListSongRow") in 1..2)
        assertEquals("$runs", 0, runs.of("SongsPage") + runs.of("SongsHeader") + runs.of("PlaylistDetailScreen"))
    }

    @Test
    fun `scrolling composes neither the page nor its head`() {
        stage.show(Summer.copy(songIds = many.map { it.id }), many)
        compose.setContent { stage.PlaylistPage(true, picture = Summer.coverImageUri) }
        compose.waitForIdle()
        val list = compose.onNode(hasScrollToIndexAction())
        val runs = count {
            repeat(20) {
                list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 40f) }
                compose.waitForIdle()
            }
        }
        assertEquals("$runs", 0, runs.of("SongsPage") + runs.of("SongsHeader") + runs.of("MeltingCover") + runs.of("PlaylistDetailScreen"))
        list.performScrollToIndex(1_000)
        compose.waitForIdle()
        row("Song number 999").assertIsDisplayed()
    }

    @Test
    fun `choosing one more song composes its row alone`() {
        stage.show(Summer.copy(songIds = many.map { it.id }), many)
        compose.setContent { stage.PlaylistPage(true, picture = Summer.coverImageUri) }
        compose.runOnUiThread { stage.selection.toggleSelection(many[0]) }
        compose.waitForIdle()
        val runs = count {
            compose.runOnUiThread { stage.selection.toggleSelection(many[1]) }
            compose.waitForIdle()
        }
        assertTrue("$runs", runs.of("ListSongRow") <= 1)
        assertEquals("$runs", 0, runs.of("MeltingCover") + runs.of("WideName") + runs.of("PlayButtons"))
    }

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

    private fun button(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction())
    private fun row(title: String) = compose.onNode(hasText(title) and hasClickAction())
    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun SemanticsNodeInteraction.state() = fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
    private fun SemanticsNodeInteraction.assertIsBigEnough() = assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
}

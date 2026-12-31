package com.theveloper.pixelplay.presentation.screens.songs

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.theveloper.pixelplay.data.cache.SongCacheStateCache
import com.theveloper.pixelplay.data.database.SongCacheState
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.PageHint
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.presentation.viewmodel.AlbumDetailUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistUiState
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of the album and playlist pages on the 390 x 844 screen of the approved ones
 * (`pictures/album-and-playlist-round-1.jpg`, colours from `pictures/colour-turned-up-2-albums-library.jpg`),
 * with the same songs.
 *
 * The PNGs land in `app/build/outputs/roborazzi/new-album/`; they are looked at, not compared. The covers
 * are painted. To see real ones, put `al-currents.jpg`, `al-igor.jpg` and `l-f4.jpg` .. into `app/build/shot-covers/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class SongsPageRenderShotsTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val covers = PlayerPageCovers()
    private lateinit var stage: SongsStage

    @Before
    fun setUp() {
        covers.install()
        stage = SongsStage(covers, compose.activity.applicationContext)
        stage.favorites.value = (CurrentsSongs + IgorSongs).map { it.id }.toSet()
    }

    @After
    fun forget() {
        SongCacheStateCache.update(emptyMap())
    }

    // ---- The approved four

    @Test fun `album, dark`() = album("album-dark", true)
    @Test fun `album, light`() = album("album-light", false)
    @Test fun `album scrolled, dark`() = scrolledAlbum("album-scrolled-dark", true)
    @Test fun `album scrolled, light`() = scrolledAlbum("album-scrolled-light", false)
    @Test fun `another album, dark`() = album("igor-dark", true, Igor, IgorSongs)
    @Test fun `another album, light`() = album("igor-light", false, Igor, IgorSongs)
    @Test fun `playlist, dark`() = playlist("playlist-dark", true)
    @Test fun `playlist, light`() = playlist("playlist-light", false)

    private fun scrolledAlbum(name: String, dark: Boolean) {
        stage.playing = PlaybackRowState("al-currents-3", true)
        stage.inBar = "The Moment" to "al-currents"
        stage.clockOverCover = false
        stage.show(Currents, CurrentsSongs)
        show { stage.AlbumPage(dark) }
        scrollBy(430)
        capture(name)
    }

    // ---- Names

    @Test fun `a long name on two lines, dark`() = album("two-lines-dark", true, Igor.copy(title = "Sgt. Pepper's Lonely Hearts Club Band", artist = "The Beatles", year = 1967), IgorSongs)
    @Test fun `a long name on two lines, light`() = album("two-lines-light", false, Currents.copy(title = "When We All Fall Asleep, Where Do We Go?", artist = "Billie Eilish", year = 2019), CurrentsSongs)
    @Test fun `two letters, light`() = album("two-letters-light", false, Igor.copy(title = "25", artist = "Adele", year = 2015), IgorSongs)
    @Test fun `far too long, dark`() = album("too-long-dark", true, Currents.copy(title = "The Rise and Fall of a Midwest Princess and Everything That Happened Afterwards in the Big City", artist = "A band with a rather long name & some friends"), CurrentsSongs)

    // ---- What the pages can do

    @Test fun `playlist scrolled and playing, dark`() = scrolledPlaylist("playlist-scrolled-dark", true)
    @Test fun `playlist scrolled and playing, light`() = scrolledPlaylist("playlist-scrolled-light", false)

    private fun scrolledPlaylist(name: String, dark: Boolean) {
        stage.playing = PlaybackRowState("l-g4", true)
        stage.inBar = "BIRDS OF A FEATHER" to "l-g4"
        stage.clockOverCover = false
        stage.show(Summer, SummerSongs)
        show { stage.PlaylistPage(dark, picture = Summer.coverImageUri) }
        scrollBy(460)
        capture(name)
    }

    @Test
    fun `two discs, other artists, downloads, dark`() {
        val songs = CurrentsSongs.mapIndexed { i, song ->
            song.copy(discNumber = if (i < 3) 1 else 2, trackNumber = if (i < 3) i + 1 else i - 2, spotifyId = "s$i", artist = if (i == 1) "Someone Else" else song.artist)
        }
        SongCacheStateCache.update(mapOf("s0" to SongCacheState.DOWNLOADED, "s1" to SongCacheState.DOWNLOADING, "s4" to SongCacheState.FAILED))
        stage.favorites.value = emptySet()
        stage.clockOverCover = false
        stage.show(Currents, songs)
        show { stage.AlbumPage(true) }
        capture("downloading-dark")
        scrollBy(430)
        capture("two-discs-dark")
    }

    @Test
    fun `everything is on the phone, light`() {
        val songs = IgorSongs.mapIndexed { i, song -> song.copy(spotifyId = "s$i") }
        SongCacheStateCache.update(songs.associate { it.spotifyId!! to SongCacheState.DOWNLOADED })
        album("downloaded-light", false, Igor, songs)
    }

    @Test fun `choosing at the top, dark`() = choosing("choosing-dark", true, 0)
    @Test fun `choosing further down, light`() = choosing("choosing-scrolled-light", false, 380)

    private fun choosing(name: String, dark: Boolean, scrolled: Int) {
        stage.clockOverCover = scrolled == 0
        stage.show(Currents, CurrentsSongs)
        show { stage.AlbumPage(dark) }
        if (scrolled > 0) scrollBy(scrolled)
        compose.runOnUiThread { listOf(0, 3).forEach { stage.selection.toggleSelection(CurrentsSongs[it]) } }
        settle()
        capture(name)
    }

    @Test fun `putting in order, dark`() = task("order-dark", true, "Reorder songs")
    @Test fun `taking out, light`() = task("remove-light", false, "Remove songs")

    private fun task(name: String, dark: Boolean, words: String) {
        stage.clockOverCover = false
        stage.show(Summer, SummerSongs)
        show { stage.PlaylistPage(dark, picture = Summer.coverImageUri) }
        openMenu("More Options")
        compose.onNode(hasText(words)).performSemanticsAction(SemanticsActions.OnClick)
        settle()
        scrollBy(400)
        capture(name)
    }

    @Test
    fun `looking for a song, dark`() {
        stage.clockOverCover = false
        stage.show(Summer, SummerSongs)
        show { stage.PlaylistPage(true, picture = Summer.coverImageUri) }
        openMenu("More Options")
        compose.onNode(hasText("Find in this list")).performSemanticsAction(SemanticsActions.OnClick)
        settle()
        compose.onNode(hasContentDescription("Find in this list")).performTextInput("number 1")
        Thread.sleep(300)
        settle()
        capture("find-dark")
    }

    @Test fun `the menu of an album, dark`() = menu("menu-album-dark", true)
    @Test fun `the menu of a playlist, light`() = menu("menu-playlist-light", false)

    @OptIn(ExperimentalRoborazziApi::class)
    private fun menu(name: String, dark: Boolean) {
        stage.show(Currents, CurrentsSongs)
        stage.show(Summer, SummerSongs)
        show { if (dark) stage.AlbumPage(true) else stage.PlaylistPage(false, picture = Summer.coverImageUri) }
        compose.mainClock.autoAdvance = true
        openMenu(if (dark) "More options" else "More Options")
        compose.waitForIdle()
        captureScreenRoboImage("$FOLDER/$name.png")
    }

    // ---- Mixes

    @Test fun `mix, dark`() = mix("mix-dark", true)
    @Test fun `mix, light`() = mix("mix-light", false)

    @Test
    fun `a mix without songs, being mixed, dark`() {
        show { stage.MixPage(true, someMix(emptyList(), reading = true), onRemix = {}, remixing = true) }
        capture("mix-reading-dark")
    }

    @Test
    fun `a list that has nothing yet, light`() {
        stage.clockOverCover = true
        show { stage.MixPage(false, someMix(emptyList())) }
        capture("mix-empty-light")
    }

    private fun mix(name: String, dark: Boolean) {
        show { stage.MixPage(dark, someMix(), onRemix = {}, onAsk = {}) }
        capture(name)
        stage.clockOverCover = false
        scrollBy(380)
        capture("$name-scrolled")
    }

    // ---- Without something

    @Test fun `an empty playlist, light`() = playlist("empty-light", false, Playlist("p1", "Road Trip", emptyList()), emptyList())
    @Test fun `one with a colour, dark`() = playlist("colour-dark", true, Playlist("p1", "Workout", SummerSongs.map { it.id }, coverColorArgb = 0xFF1B6E53.toInt(), coverIconName = "Headphones"))
    @Test fun `one with a colour, light`() = playlist("colour-light", false, Playlist("p1", "Workout", SummerSongs.map { it.id }, coverColorArgb = 0xFFB3261E.toInt(), coverIconName = "Headphones"))
    @Test fun `from Spotify, first cover, dark`() = playlist("spotify-dark", true, Playlist("p1", "Songs for a very long drive home", SummerSongs.map { it.id }, source = "SPOTIFY"), picture = cover("l-n2"))

    @Test
    fun `an album without a cover, light`() = album("no-cover-light", false, Album(4, "Voice Memos", "Unknown", 0, 0, null, 2), listOf(queueSong("a", "Memo 1").copy(albumArtUriString = null), queueSong("b", "Memo 2").copy(albumArtUriString = null)))

    @Test
    fun `while it is read, dark`() {
        PageHints.putAlbum("1", PageHint("Currents", cover("al-currents")))
        show { stage.AlbumPage(true) }
        capture("reading-dark")
    }

    @Test
    fun `not there, light`() {
        stage.playlist.value = PlaylistUiState(playlistNotFound = true)
        stage.clockOverCover = false
        show { stage.PlaylistPage(false) }
        capture("not-found-light")
    }

    @Test
    fun `an error, dark`() {
        stage.album.value = AlbumDetailUiState(error = "Album not found")
        show { stage.AlbumPage(true) }
        capture("error-dark")
    }

    @Test fun `high contrast text, dark`() = contrast("high-contrast-dark", true)
    @Test fun `high contrast text, light`() = contrast("high-contrast-light", false)

    private fun contrast(name: String, dark: Boolean) {
        stage.highContrastText = true
        album(name, dark)
    }

    // ---- Other windows

    /** With a song that plays, as it is most of the time: the mini player takes its part of the low window. */
    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, dark`() = onItsSide("landscape-dark", true, Currents, CurrentsSongs)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, light`() = onItsSide("landscape-light", false, Igor, IgorSongs)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, a long name, light`() = onItsSide("landscape-two-lines-light", false, Currents.copy(title = "When We All Fall Asleep, Where Do We Go?", artist = "Billie Eilish", year = 2019), CurrentsSongs)

    /** Before Android 14 the largest text makes these letters twice as large too. */
    @Test @Config(sdk = [30], qualifiers = "w844dp-h390dp-land-xxhdpi", fontScale = 2f)
    fun `on its side, the largest text, Android 11, dark`() = onItsSide("landscape-largest-text-dark", true, Currents.copy(title = "When We All Fall Asleep, Where Do We Go?", artist = "Billie Eilish", year = 2019), CurrentsSongs)

    @Test @Config(qualifiers = "w640dp-h360dp-land-xxhdpi")
    fun `on its side, a small phone, dark`() = onItsSide("landscape-small-dark", true, Igor.copy(title = "Hit Me Hard and Soft", artist = "Billie Eilish"), IgorSongs)

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, choosing, dark`() {
        stage.insets = OnItsSide
        stage.show(Currents, CurrentsSongs)
        show { stage.AlbumPage(true) }
        compose.runOnUiThread { stage.selection.toggleSelection(CurrentsSongs[0]) }
        settle()
        capture("landscape-choosing-dark")
    }

    private fun onItsSide(name: String, dark: Boolean, album: Album, songs: List<Song>) {
        stage.insets = OnItsSide
        album(name, dark, album, songs)
    }

    private val OnItsSide = PaddingValues(top = 24.dp, bottom = 24.dp, start = 40.dp)

    @Test @Config(qualifiers = "w411dp-h450dp-xxhdpi")
    fun `half of a screen, dark`() = half("half-dark", true)

    @Test @Config(qualifiers = "w411dp-h450dp-xxhdpi")
    fun `half of a screen, light`() = half("half-light", false)

    private fun half(name: String, dark: Boolean) {
        stage.insets = PaddingValues(top = 24.dp, bottom = 24.dp)
        album(name, dark)
    }

    @Test @Config(qualifiers = "es-w360dp-h740dp-xxhdpi", fontScale = 1.3f)
    fun `choosing in Spanish, large text, dark`() {
        stage.show(Currents, CurrentsSongs)
        show { stage.AlbumPage(true) }
        compose.runOnUiThread { CurrentsSongs.take(12).forEach(stage.selection::toggleSelection) }
        settle()
        capture("choosing-spanish-dark")
    }

    /** Playboi Carti is on one song: he is named there, and the album's own artist nowhere. */
    @Test
    fun `other artists on an album, light`() {
        val songs = IgorSongs.mapIndexed { i, song -> if (i == 1) song.copy(artist = "Tyler, The Creator, Playboi Carti") else song }
        stage.show(Igor, songs)
        stage.clockOverCover = false
        show { stage.AlbumPage(false) }
        scrollBy(360)
        capture("guests-light")
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun `tablet`() {
        stage.bars = 120.dp
        playlist("tablet-light", false)
    }

    @Test @Config(qualifiers = "de-w360dp-h640dp-xxhdpi")
    fun `small and German`() {
        stage.bars = 150.dp
        album("small-german-dark", true, Igor.copy(title = "Hit Me Hard and Soft"), IgorSongs)
    }

    @Test @Config(fontScale = 1.6f)
    fun `large text`() = album("large-text-light", false)

    @Test @Config(qualifiers = "ar-ldrtl-w390dp-h844dp-xxhdpi")
    fun `right to left`() = playlist("rtl-dark", true, Summer.copy(name = "أغاني الصيف"))

    private fun album(name: String, dark: Boolean, album: Album = Currents, songs: List<Song> = CurrentsSongs) {
        stage.show(album, songs.map { if (it.artist == Currents.artist || it.artist == Igor.artist) it.copy(artist = album.artist) else it })
        show { stage.AlbumPage(dark) }
        capture(name)
    }

    private fun playlist(name: String, dark: Boolean, playlist: Playlist = Summer, songs: List<Song> = SummerSongs, picture: String? = playlist.coverImageUri) {
        stage.show(playlist, songs)
        show { stage.PlaylistPage(dark, picture = picture) }
        capture(name)
    }

    private fun openMenu(name: String) {
        compose.onNode(hasContentDescription(name) and hasClickAction()).performClick()
        settle()
    }

    private fun scrollBy(dp: Int) {
        val px = dp * compose.activity.resources.displayMetrics.density
        compose.onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px) }
        settle()
    }

    private fun show(page: @Composable () -> Unit) {
        // The bars of a playing song and the loading shapes never stand still.
        compose.mainClock.autoAdvance = false
        compose.setContent { page() }
        settle()
    }

    /** The names are set on another thread: that takes real time, not the clock's. */
    private fun settle() = repeat(12) {
        compose.mainClock.advanceTimeBy(100)
        Thread.sleep(20)
    }

    private fun capture(name: String) {
        compose.onNodeWithTag("page").captureRoboImage("$FOLDER/$name.png")
    }

    private companion object {
        const val FOLDER = "build/outputs/roborazzi/new-album"
    }
}

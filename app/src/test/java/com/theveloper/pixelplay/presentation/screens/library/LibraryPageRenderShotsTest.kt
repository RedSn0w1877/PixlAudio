package com.theveloper.pixelplay.presentation.screens.library

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.worker.SyncProgress
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of the library on the 390 x 844 screen of the approved ones (`pictures/library-round-3-calm.jpg`,
 * colours from `pictures/colour-turned-up-2-albums-library.jpg`), with the same songs, albums and playlists.
 *
 * The PNGs land in `app/build/outputs/roborazzi/new-library/`; they are looked at, not compared. The covers
 * are painted. To see real ones, put `l-g1.jpg` .. `l-n3.jpg` and `l-a0.jpg` .. `l-a11.jpg` into `app/build/shot-covers/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class LibraryPageRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()

    @Before
    fun paintCovers() {
        covers.install()
        // The tiles find the colours of their covers in memory, like the page its own.
        for (id in listOf("l-g5", "l-m1", "l-f4", "l-n2", "l-f3", "l-m4", "l-f2")) covers.schemes(queueSong(id))
    }

    @Test fun `songs, dark`() = still("songs-dark", true, 0)
    @Test fun `songs, light`() = still("songs-light", false, 0)
    @Test fun `albums, dark`() = still("albums-dark", true, 1)
    @Test fun `albums, light`() = still("albums-light", false, 1)
    @Test fun `artists, dark`() = still("artists-dark", true, 2)
    @Test fun `artists, light`() = still("artists-light", false, 2)
    @Test fun `playlists, dark`() = still("playlists-dark", true, 3)
    @Test fun `playlists, light`() = still("playlists-light", false, 3)
    @Test fun `liked, dark`() = still("liked-dark", true, 4)
    @Test fun `liked, light`() = still("liked-light", false, 4)
    @Test fun `folders, dark`() = still("folders-dark", true, 5)
    @Test fun `folders, light`() = still("folders-light", false, 5)
    @Test fun `a folder with songs, dark`() = still("folder-open-dark", true, 5) { openFolder = folders[0] }

    @Test fun `the five tabs of the app, dark`() = still("five-tabs-dark", true, 0) { tabs = AllTabs - LibraryTabId.FOLDERS }
    @Test fun `the five tabs of the app, light`() = still("five-tabs-light", false, 3) { tabs = AllTabs - LibraryTabId.FOLDERS }

    @Test fun `a song plays, dark`() = still("songs-playing-dark", true, 0) { playing = PlaybackRowState("l-n2", true) }
    @Test fun `the song is paused, dark`() = still("songs-paused-dark", true, 0) { playing = PlaybackRowState("l-n2", false); barsStage.playing = false }
    @Test fun `a song plays, light`() = still("songs-playing-light", false, 0) { playing = PlaybackRowState("l-n2", true) }

    @Test fun `albums as a list, dark`() = still("albums-list-dark", true, 1) { albumsAsList = true }
    @Test fun `artists as a list, light`() = still("artists-list-light", false, 2) { artistsAsList = true }
    @Test fun `playlists as a list, dark`() = still("playlists-list-dark", true, 3) { playlistsAsList = true }
    @Test fun `playlists as a list, light`() = still("playlists-list-light", false, 3) { playlistsAsList = true }

    @Test fun `choosing songs, dark`() = still("choosing-songs-dark", true, 0) { chosenSongs = listOf("l-f1", "l-f4") }
    @Test fun `choosing albums, light`() = still("choosing-albums-light", false, 1) { chosenAlbums = listOf(2L, 3L) }
    @Test fun `choosing playlists, dark`() = still("choosing-playlists-dark", true, 3) { chosenPlaylists = listOf("p2") }

    @Test fun `scrolled songs, dark`() = scrolled("songs-scrolled-dark", true, 0)
    @Test fun `scrolled playlists, light`() = scrolled("playlists-scrolled-light", false, 3)

    @Test fun `nothing yet, signed out, dark`() = still("empty-dark", true, 0) { nothing() }
    @Test fun `nothing yet, signed out, light`() = still("empty-light", false, 1) { nothing() }
    @Test fun `no playlists yet, light`() = still("empty-playlists-light", false, 3) { nothing() }
    @Test fun `loading songs, dark`() = still("loading-songs-dark", true, 0) { nothing(); isReading = true }
    @Test fun `loading albums, light`() = still("loading-albums-light", false, 1) { nothing(); isReading = true }
    @Test fun `loading artists, dark`() = still("loading-artists-dark", true, 2) { nothing(); isReading = true }
    @Test fun `it cannot be opened, light`() = still("trouble-light", false, 0) { counts = emptyMap(); fails = true }
    @Test fun `the first reading, dark`() = still("first-reading-dark", true, 0) {
        nothing()
        firstReading = true
        sync = SyncProgress(isRunning = true, currentCount = 380, totalCount = 1204, phase = SyncProgress.SyncPhase.SAVING_TO_DATABASE)
    }
    @Test fun `read again, light`() = still("read-again-light", false, 1) { sync = SyncProgress(isRunning = true, phase = SyncProgress.SyncPhase.SYNCING_CLOUD) }

    @Test fun `one pill in place of the slider, dark`() = still("compact-dark", true, 3) { compact = true }
    @Test fun `a transfer to the watch, light`() = still("watch-light", false, 0) { sending = true }
    @Test fun `high contrast text, dark`() = still("high-contrast-dark", true, 3) { highContrastText = true }
    @Test fun `high contrast text, light`() = still("high-contrast-light", false, 0) { highContrastText = true }
    @Test fun `no cover at all, light`() = still("no-cover-light", false, 0) { newestCover = null }
    @Test fun `another newest album, dark`() = still("blue-dark", true, 3) { newestCover = cover("l-g1") }

    /** With a song that plays, as it is most of the time: the mini player takes its part of the low window. */
    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side`() = still("landscape-dark", true, 1) { insets = Landscape }

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, songs, light`() = still("landscape-songs-light", false, 0) { insets = Landscape }

    @Test @Config(qualifiers = "w411dp-h450dp-xxhdpi")
    fun `half of a screen, dark`() = still("half-dark", true, 0) { insets = Landscape }

    @Test @Config(qualifiers = "w411dp-h450dp-xxhdpi")
    fun `half of a screen, light`() = still("half-light", false, 3) { insets = Landscape }

    /** Albums is tapped, then moved to the fourth place: the pill has to stand on it. */
    @Test
    fun `after the tabs got another order, dark`() {
        val stage = LibraryPageStage()
        show(stage, dark = true)
        compose.onNodeWithTag("library").performTouchInput {
            down(Offset(154.dp.toPx(), 148.dp.toPx()))
            up()
        }
        compose.waitForIdle()
        repeat(10) { compose.mainClock.advanceTimeBy(100) }
        stage.tabs = listOf(LibraryTabId.SONGS, LibraryTabId.ARTISTS, LibraryTabId.PLAYLISTS, LibraryTabId.ALBUMS, LibraryTabId.LIKED, LibraryTabId.FOLDERS)
        // The clock stands still, but the change must get around.
        compose.waitForIdle()
        repeat(4) { compose.mainClock.advanceTimeBy(100) }
        capture("reordered-dark")
    }

    private val Landscape = PaddingValues(top = 24.dp, bottom = 24.dp)

    @Test @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun `tablet`() = still("tablet-light", false, 3)

    @Test @Config(qualifiers = "de-w360dp-h780dp-xxhdpi")
    fun `narrow and German`() = still("german-dark", true, 4) { tabs = AllTabs - LibraryTabId.FOLDERS }

    @Test @Config(fontScale = 1.6f)
    fun `large text`() = still("large-text-light", false, 0)

    @Test @Config(qualifiers = "ar-ldrtl-w390dp-h844dp-xxhdpi")
    fun `right to left`() = still("rtl-dark", true, 3)

    @Test fun `half way to the albums, dark`() = halfWay("half-way-dark", true, 0, 0.5f)
    @Test fun `on the way to the playlists, light`() = halfWay("on-the-way-light", false, 1, 0.4f)

    /** A tap on the playlists: the front end of the pill runs ahead, the lists travel after it. */
    @Test fun `the pill travels far`() = travels("travel-dark", 224, 48, 112, 192, 304, 480, 800)

    /** The same moments as in the approved film, the tap at 0.7 s of `pictures/library-slider-moves.mp4`. */
    @Test fun `the pill travels to its neighbour`() = travels("to-albums-dark", 154, 48, 96, 160, 240, 400)

    private fun travels(name: String, x: Int, vararg moments: Long) {
        show(LibraryPageStage(), dark = true)
        compose.onNodeWithTag("library").performTouchInput {
            down(Offset(x.dp.toPx(), 148.dp.toPx()))
            up()
        }
        compose.waitForIdle()
        // A frame until the first step: the clock of the movement starts with it.
        var at = -16L
        for ((i, ms) in moments.withIndex()) {
            compose.mainClock.advanceTimeBy(ms - at)
            at = ms
            capture("$name-${i + 1}")
        }
    }

    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    @Test
    fun `the menu behind add, dark`() {
        show(LibraryPageStage(), dark = true)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithContentDescription("Add").performClick()
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/new-library/menu-dark.png")
    }

    @Test fun `the options of the songs, dark`() = options("options-songs-dark", true, 0)
    @Test fun `the options of the albums, light`() = options("options-albums-light", false, 1)

    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    private fun options(name: String, dark: Boolean, tab: Int) {
        val stage = LibraryPageStage(startTab = tab)
        show(stage, dark)
        compose.mainClock.autoAdvance = true
        compose.runOnIdle { stage.sort.open() }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/new-library/$name.png")
    }

    /** The compact way: all tabs in a sheet. */
    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    @Test
    fun `the sheet with the tabs, light`() {
        val stage = LibraryPageStage(startTab = 3).apply { compact = true }
        show(stage, dark = false)
        compose.mainClock.autoAdvance = true
        stage.tabsSheet = true
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/new-library/tabs-sheet-light.png")
    }

    private fun LibraryPageStage.nothing() {
        songs = emptyList()
        liked = emptyList()
        albums = emptyList()
        artists = emptyList()
        playlists = emptyList()
        counts = emptyMap()
    }

    /** The finger holds the slider between two tabs. */
    private fun halfWay(name: String, dark: Boolean, tab: Int, share: Float) {
        show(LibraryPageStage(startTab = tab), dark)
        compose.onNodeWithTag("library").performTouchInput {
            down(Offset((75 + 48 * tab).dp.toPx(), 148.dp.toPx()))
            moveBy(Offset(viewConfiguration.touchSlop, 0f))
            repeat(8) { moveBy(Offset(48.dp.toPx() * share / 8f, 0f)) }
        }
        // The clock stands still, but what the touch has written must get around.
        compose.waitForIdle()
        repeat(6) { compose.mainClock.advanceTimeBy(100) }
        capture(name)
    }

    private fun scrolled(name: String, dark: Boolean, tab: Int) {
        show(LibraryPageStage(startTab = tab), dark)
        compose.onNodeWithTag("library").performTouchInput {
            down(Offset(centerX, 600.dp.toPx()))
            repeat(10) { moveBy(Offset(0f, -14.dp.toPx())) }
            // Held for a moment, so it does not fly on.
            advanceEventTime(300)
            moveBy(Offset(0f, -1f))
            up()
        }
        repeat(3) { compose.mainClock.advanceTimeBy(100) }
        capture(name)
    }

    private fun still(name: String, dark: Boolean, tab: Int, set: LibraryPageStage.() -> Unit = {}) {
        show(LibraryPageStage(startTab = tab).apply(set), dark)
        capture(name)
    }

    private fun show(stage: LibraryPageStage, dark: Boolean) {
        // The bars of a playing song and the loading shapes never stand still.
        compose.mainClock.autoAdvance = false
        compose.setContent { stage.Page(dark, covers) }
        repeat(10) { compose.mainClock.advanceTimeBy(200) }
    }

    private fun capture(name: String) {
        compose.onNodeWithTag("library").captureRoboImage("build/outputs/roborazzi/new-library/$name.png")
    }
}

package com.theveloper.pixelplay.presentation.screens.artist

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
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.theveloper.pixelplay.data.artist.OnlineRelease
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.presentation.viewmodel.ArtistDetailUiState
import com.theveloper.pixelplay.presentation.viewmodel.ArtistListRow
import com.theveloper.pixelplay.presentation.viewmodel.ArtistSongList
import com.theveloper.pixelplay.presentation.viewmodel.ArtistSongOrder
import com.theveloper.pixelplay.presentation.viewmodel.ArtistSongsUi
import com.theveloper.pixelplay.presentation.viewmodel.OnlineAlbumUi
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of the artist's page on the 390 x 844 screen of the approved ones (`pictures/artist-page-round-2-top.jpg`
 * and `-scrolled.jpg`, colours from `pictures/colour-turned-up-1-player-home-artists.jpg`).
 *
 * The PNGs land in `app/build/outputs/roborazzi/new-artist/`; they are looked at, not compared. Photos and lettering
 * are painted. To see real ones, put `a-zara.jpg`, `a-zara-logo.png` .. into `app/build/shot-covers/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class ArtistPageRenderShotsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val covers = PlayerPageCovers()
    private lateinit var stage: ArtistStage

    @Before
    fun setUp() {
        covers.install()
        stage = ArtistStage(covers, compose.activity.applicationContext)
    }

    // ---- The approved ones

    @Test fun `zara, dark`() = page("zara-dark", true) { zara() }
    @Test fun `zara, light`() = page("zara-light", false) { zara() }
    @Test fun `billie, dark`() = page("billie-dark", true) { billie() }
    @Test fun `billie, light`() = page("billie-light", false) { billie() }
    @Test fun `kendrick, dark`() = page("kendrick-dark", true) { kendrick() }
    @Test fun `kendrick, light`() = page("kendrick-light", false) { kendrick() }
    @Test fun `clairo, dark`() = page("clairo-dark", true) { clairo() }
    @Test fun `clairo, light`() = page("clairo-light", false) { clairo() }

    @Test fun `scrolled, dark`() = scrolled("dark", true)
    @Test fun `scrolled, light`() = scrolled("light", false)

    private fun scrolled(name: String, dark: Boolean) {
        stage.zara()
        stage.clockOverCover = false
        show { stage.ArtistPage(dark) }
        scrollBy(600)
        capture("scrolled-1-$name")
        scrollBy(560)
        capture("scrolled-2-$name")
    }

    // ---- What it can do

    @Test
    fun `albums and faces opened, dark`() {
        stage.zara()
        stage.clockOverCover = false
        show { stage.ArtistPage(true) }
        // By hand: with the clock stopped, looking for something by scrolling would never end.
        for ((down, what) in listOf(900 to hasContentDescription("See all: Albums"), 900 to hasText("Zara Larsson grew up", substring = true), 400 to hasContentDescription("See all: Fans also like"))) {
            scrollBy(down)
            compose.onNode(what).performSemanticsAction(SemanticsActions.OnClick)
            settle()
        }
        scrollBy(400)
        capture("opened-end-dark")
        scrollBy(-900)
        capture("opened-albums-dark")
    }

    @Test
    fun `choosing songs, light`() {
        stage.zara()
        stage.playing = PlaybackRowState(ZaraParts.top[1].song.id, true)
        show { stage.ArtistPage(false) }
        scrollBy(420)
        compose.runOnUiThread { listOf(0, 2).forEach { stage.selection.toggleSelection(ZaraParts.top[it].song) } }
        settle()
        stage.clockOverCover = false
        settle()
        capture("choosing-light")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun `its menu, dark`() {
        stage.zara()
        show { stage.ArtistPage(true) }
        compose.mainClock.autoAdvance = true
        compose.onNode(hasContentDescription("More options") and hasClickAction()).performClick()
        compose.waitForIdle()
        captureScreenRoboImage("$FOLDER/menu-dark.png")
    }

    // ---- While it is read, without the catalogue, and nothing at all

    @Test
    fun `being found out, dark`() {
        stage.state.value = ArtistDetailUiState(name = "Zara Larsson", effectiveImageUrl = cover("a-zara"), isLoading = false, isAsking = true)
        show { stage.ArtistPage(true) }
        capture("reading-dark")
    }

    @Test fun `the library alone, light`() = alone("library-alone-light", false)
    @Test fun `the library alone, dark`() = alone("library-alone-dark", true)

    private fun alone(name: String, dark: Boolean) = page(name, dark) { libraryOnly() }

    @Test
    fun `the library's songs being waited for, light`() = page("reading-library-light", false) { libraryOnly(withParts = false) }

    @Test
    fun `no picture, light`() = page("no-picture-light", false) {
        clairo("Mira")
        state.value = state.value.copy(effectiveImageUrl = null)
    }

    // ---- Names

    @Test fun `a short name, dark`() = page("short-name-dark", true) { clairo("SZA") }
    @Test fun `a long name, light`() = page("long-name-light", false) { clairo("Florence and the Machine") }

    // ---- Other windows

    @Test @Config(qualifiers = "w844dp-h390dp-land-xhdpi")
    fun `on its side, dark`() {
        stage.insets = PaddingValues(top = androidx.compose.ui.unit.Dp(24f), bottom = androidx.compose.ui.unit.Dp(16f))
        page("on-its-side-dark", true) { billie() }
    }

    @Test @Config(qualifiers = "w411dp-h450dp-xhdpi")
    fun `half a screen, light`() {
        stage.insets = PaddingValues(top = androidx.compose.ui.unit.Dp(24f), bottom = androidx.compose.ui.unit.Dp(16f))
        page("half-light", false) { zara() }
    }

    /** Pale lettering on a dark photo: it has to keep its size on a low one. */
    @Test @Config(qualifiers = "w411dp-h450dp-xhdpi")
    fun `half a screen with pale lettering, light`() {
        stage.insets = PaddingValues(top = androidx.compose.ui.unit.Dp(24f), bottom = androidx.compose.ui.unit.Dp(16f))
        page("half-pale-light", false) { billie() }
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun `a small phone with pale lettering, light`() {
        stage.insets = PaddingValues(top = androidx.compose.ui.unit.Dp(24f), bottom = androidx.compose.ui.unit.Dp(16f))
        page("small-pale-light", false) { kendrick() }
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun `tablet, light`() = page("tablet-light", false) { kendrick() }

    @Test @Config(qualifiers = "de-w360dp-h640dp-xxhdpi", fontScale = 1.3f)
    fun `small, German and large, dark`() = page("small-german-dark", true) { zara() }

    @Test @Config(qualifiers = "ar-ldrtl-w390dp-h844dp-xxhdpi")
    fun `right to left, dark`() = page("rtl-dark", true) { clairo("فيروز") }

    // ---- Every song, and an album

    private fun list(order: ArtistSongOrder, words: String = "", reading: Boolean = false): ArtistSongsUi {
        val all = ZaraParts.top + ZaraParts.top.mapIndexed { i, row -> row.copy(song = row.song.copy(id = "more$i", title = "Another song $i")) }
        val rows = ArtistSongList.rows(all, order, words, emptyMap(), null)
        return ArtistSongsUi("Zara Larsson", cover("a-zara"), rows, rows.mapNotNull { (it as? ArtistListRow.OfSong)?.row?.song }, 311, order, hasOthers = true, isReading = reading)
    }

    @Test fun `every song, dark`() = everySong("every-song-dark", true, list(ArtistSongOrder.POPULAR))
    @Test fun `every song, light`() = everySong("every-song-light", false, list(ArtistSongOrder.POPULAR))
    @Test fun `by album, light`() = everySong("every-song-albums-light", false, list(ArtistSongOrder.ALBUM))
    @Test fun `looked for, dark`() = everySong("every-song-search-dark", true, list(ArtistSongOrder.POPULAR, "midnight"), "midnight")
    @Test fun `stopped early, dark`() = everySong("every-song-stopped-dark", true, list(ArtistSongOrder.POPULAR).let { it.copy(rows = it.rows.take(3), songs = it.songs.take(3), count = 3, isStopped = true) })
    @Test fun `nothing without a connection, light`() = everySong("every-song-offline-light", false, ArtistSongsUi("Zara Larsson", cover("a-zara"), isReading = false, isStopped = true))
    @Test fun `nothing found, light`() = everySong("every-song-none-light", false, list(ArtistSongOrder.POPULAR, "xyz"), "xyz")

    private fun everySong(name: String, dark: Boolean, ui: ArtistSongsUi, words: String = "") {
        stage.list.value = ui
        stage.words.value = words
        stage.clockOverCover = false
        show { stage.SongsPage(dark) }
        capture(name)
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun `its order, light`() {
        stage.list.value = list(ArtistSongOrder.POPULAR)
        show { stage.SongsPage(false) }
        compose.mainClock.autoAdvance = true
        compose.onNode(hasContentDescription("Order and filter") and hasClickAction()).performClick()
        compose.waitForIdle()
        captureScreenRoboImage("$FOLDER/every-song-order-light.png")
    }

    @Test
    fun `an album of the catalogue, dark`() {
        stage.online.value = OnlineAlbumUi(
            OnlineRelease("a1", "Midnight Sun", "Zara Larsson", "2025-09-26", cover("a-zara-b2"), 5),
            ZaraParts.top.mapIndexed { i, row -> row.song.copy(trackNumber = i + 1, artist = "Zara Larsson", artists = emptyList()) }, isLoading = false,
        )
        show { stage.AlbumPage(true) }
        capture("online-album-dark")
    }

    private fun page(name: String, dark: Boolean, who: ArtistStage.() -> Unit) {
        stage.who()
        show { stage.ArtistPage(dark) }
        capture(name)
    }

    private fun scrollBy(dp: Int) {
        val px = dp * compose.activity.resources.displayMetrics.density
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px) }
        settle()
    }

    private fun show(page: @Composable () -> Unit) {
        // The bars of a playing song and the loading shapes never stand still.
        compose.mainClock.autoAdvance = false
        compose.setContent { page() }
        settle()
    }

    /** Names and lettering are made on other threads: that takes real time, not the clock's. */
    private fun settle() = repeat(14) {
        compose.mainClock.advanceTimeBy(100)
        Thread.sleep(25)
    }

    private fun capture(name: String) {
        compose.onNodeWithTag("page").captureRoboImage("$FOLDER/$name.png")
    }

    private companion object {
        const val FOLDER = "build/outputs/roborazzi/new-artist"
    }
}

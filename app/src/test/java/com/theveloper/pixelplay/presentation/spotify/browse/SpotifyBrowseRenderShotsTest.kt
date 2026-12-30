package com.theveloper.pixelplay.presentation.spotify.browse

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.data.network.spotify.SpotifyAlbumFull
import com.theveloper.pixelplay.data.network.spotify.SpotifyAlbumRef
import com.theveloper.pixelplay.data.network.spotify.SpotifyArtistFull
import com.theveloper.pixelplay.data.network.spotify.SpotifyArtistRef
import com.theveloper.pixelplay.data.network.spotify.SpotifyImage
import com.theveloper.pixelplay.data.network.spotify.SpotifyTrack
import com.theveloper.pixelplay.presentation.components.redesign.RedesignShots
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Browse Spotify in each of its states; the pictures land in `app/build/outputs/roborazzi/redesign/browse-*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h1500dp-xxhdpi")
class SpotifyBrowseRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    /** What was handed to "add", as the listener would name it. */
    private val addedTo = mutableListOf<String>()

    @Before
    fun covers() = RedesignShots.installCovers(ApplicationProvider.getApplicationContext<Application>())

    // ─── Home ────────────────────────────────────────────────────────────────────────────────

    @Test
    fun homeDark() = shoot("browse-home-dark", Home)

    @Test
    fun homeLight() = shoot("browse-home-light", Home, dark = false)

    @Test
    @Config(qualifiers = "w411dp-h2300dp-xxhdpi")
    fun homeSmallPhoneBigTextDark() = shoot("browse-home-w320-font150-dark", Home, width = 320.dp, fontScale = 1.5f)

    @Test
    fun homeLoadingDark() = shoot("browse-home-loading-dark", SpotifyBrowseUiState(isLoading = true))

    @Test
    @Config(qualifiers = "w411dp-h800dp-xxhdpi")
    fun homeReconnectDark() = shoot("browse-home-reconnect-dark", SpotifyBrowseUiState(topReadDenied = true))

    @Test
    @Config(qualifiers = "w411dp-h800dp-xxhdpi")
    fun homeReconnectLight() = shoot("browse-home-reconnect-light", SpotifyBrowseUiState(topReadDenied = true), dark = false)

    @Test
    @Config(qualifiers = "w411dp-h900dp-xxhdpi")
    fun homeReconnectSmallPhoneBigTextDark() =
        shoot("browse-home-reconnect-w320-font150-dark", SpotifyBrowseUiState(topReadDenied = true), width = 320.dp, fontScale = 1.5f)

    @Test
    @Config(qualifiers = "w411dp-h800dp-xxhdpi")
    fun homeStartDark() = shoot("browse-home-start-dark", SpotifyBrowseUiState())

    @Test
    @Config(qualifiers = "w411dp-h800dp-xxhdpi")
    fun signedOutDark() = shoot("browse-signed-out-dark", SpotifyBrowseUiState(), connected = false)

    /** The plus of the tapped song, and only that one, is a check from then on. */
    @Test
    fun addingASongTurnsItsPlusIntoACheck() {
        shoot("browse-home-dark", Home)
        compose.onNodeWithContentDescription("Add Paper Lanterns to library").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Paper Lanterns"), addedTo)
        compose.onNodeWithContentDescription("Paper Lanterns added to library").assertExists()
        compose.onNodeWithContentDescription("Add Slow Tide to library").assertExists()
        capture("browse-home-added-dark")
    }

    // ─── Results ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun resultsDark() = shoot("browse-results-dark", Results)

    @Test
    fun resultsLight() = shoot("browse-results-light", Results, dark = false)

    @Test
    @Config(qualifiers = "w411dp-h2300dp-xxhdpi")
    fun resultsSmallPhoneBigTextDark() = shoot("browse-results-w320-font150-dark", Results, width = 320.dp, fontScale = 1.5f)

    @Test
    fun resultsLoadingDark() =
        shoot("browse-results-loading-dark", SpotifyBrowseUiState(query = "marlow", level = BrowseLevel.Results, isLoading = true))

    @Test
    @Config(qualifiers = "w411dp-h800dp-xxhdpi")
    fun nothingFoundDark() = shoot(
        "browse-nothing-found-dark",
        SpotifyBrowseUiState(query = "marlwo hayse papr", level = BrowseLevel.Results),
        nothingFoundFor = "marlwo hayse papr",
    )

    /** The field is one node from Home to the results: the level changes under the typing and the focus stays. */
    @Test
    fun typingKeepsTheFieldFocused() {
        var state by mutableStateOf(Home)
        var text by mutableStateOf("")
        RedesignShots.shoot(compose, "browse-home-dark", dark = true) { Browse(state, searchText = text, onSearchTextChange = { text = it }) }
        compose.onNode(hasSetTextAction()).performTextInput("marlow")
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsFocused()

        state = Home.copy(query = "marlow", level = BrowseLevel.Results, isLoading = true)
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsFocused()

        state = Results
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsFocused()
        assertEquals("marlow", text)
        capture("browse-typing-dark")
    }

    // ─── Artist ──────────────────────────────────────────────────────────────────────────────

    @Test
    @Config(qualifiers = "w411dp-h1800dp-xxhdpi")
    fun artistDark() = shoot("browse-artist-dark", Artist)

    @Test
    @Config(qualifiers = "w411dp-h1800dp-xxhdpi")
    fun artistLight() = shoot("browse-artist-light", Artist, dark = false)

    /** The longest name there is, and no picture. */
    @Test
    @Config(qualifiers = "w411dp-h2700dp-xxhdpi")
    fun artistSmallPhoneBigTextDark() = shoot(
        "browse-artist-w320-font150-dark",
        Artist.copy(level = BrowseLevel.Artist(Orchestra), artistAlbums = Artist.artistAlbums.take(3)),
        width = 320.dp,
        fontScale = 1.5f,
    )

    @Test
    fun artistLoadingDark() = shoot("browse-artist-loading-dark", Artist.copy(isLoading = true))

    @Test
    @Config(qualifiers = "w411dp-h900dp-xxhdpi")
    fun artistEmptyDark() =
        shoot("browse-artist-empty-dark", Artist.copy(level = BrowseLevel.Artist(Orchestra), tracks = emptyList(), artistAlbums = emptyList()))

    @Test
    @Config(qualifiers = "w411dp-h1800dp-xxhdpi")
    fun addingAllTurnsEveryPlusIntoACheck() {
        shoot("browse-artist-dark", Artist)
        compose.onNodeWithText("Add all").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Marlow Hayes's top songs"), addedTo)
        compose.onNodeWithText("All added").assertExists()
        capture("browse-artist-all-added-dark")
    }

    // ─── Album ───────────────────────────────────────────────────────────────────────────────

    @Test
    fun albumDark() = shoot("browse-album-dark", Album)

    @Test
    fun albumLight() = shoot("browse-album-light", Album, dark = false)

    /** No cover, and a name that takes three lines. */
    @Test
    @Config(qualifiers = "w411dp-h2300dp-xxhdpi")
    fun albumSmallPhoneBigTextDark() =
        shoot("browse-album-w320-font150-dark", Album.copy(level = BrowseLevel.Album(LongAlbum)), width = 320.dp, fontScale = 1.5f)

    @Test
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    fun albumLoadingDark() = shoot("browse-album-loading-dark", Album.copy(isLoading = true))

    @Test
    @Config(qualifiers = "w411dp-h900dp-xxhdpi")
    fun albumEmptyDark() = shoot("browse-album-empty-dark", Album.copy(tracks = emptyList()))

    @Test
    fun addingTheAlbumSaysSo() {
        shoot("browse-album-dark", Album)
        compose.onNodeWithText("Add album to library").performClick()
        compose.waitForIdle()
        assertEquals(listOf("The Weather Indoors"), addedTo)
        compose.onNodeWithText("Album added to library").assertExists()
        capture("browse-album-added-dark")
    }

    // ─── Drawing ─────────────────────────────────────────────────────────────────────────────

    private fun shoot(
        name: String,
        state: SpotifyBrowseUiState,
        dark: Boolean = true,
        width: Dp = 411.dp,
        fontScale: Float = 1f,
        connected: Boolean = true,
        nothingFoundFor: String? = null,
    ) = RedesignShots.shoot(compose, name, dark, width, fontScale) {
        Browse(state, connected = connected, nothingFoundFor = nothingFoundFor)
    }

    /** What the last [shoot] drew, as it is now. */
    private fun capture(name: String) {
        compose.onNodeWithTag("shot").captureRoboImage("build/outputs/roborazzi/redesign/$name.png")
    }

    @Composable
    private fun Browse(
        state: SpotifyBrowseUiState,
        searchText: String = state.query,
        onSearchTextChange: (String) -> Unit = {},
        connected: Boolean = true,
        nothingFoundFor: String? = null,
    ) {
        SpotifyBrowseContent(
            state = state,
            isLoggedIn = connected,
            searchText = searchText,
            nothingFoundFor = nothingFoundFor,
            onSearchTextChange = onSearchTextChange,
            onBack = {},
            onOpenArtist = {},
            onOpenAlbum = {},
            onAddTracks = { _, label -> addedTo += label },
            onConnect = {},
            onReloadHome = {},
        )
    }

    private companion object {
        fun image(name: String) = listOf(SpotifyImage(url = "https://covers.test/$name", width = 640, height = 640))

        fun artist(name: String, vararg genres: String, picture: Boolean = true) = SpotifyArtistFull(
            id = "artist-$name",
            name = name,
            images = if (picture) image(name) else null,
            genres = genres.toList(),
        )

        fun album(name: String, by: String, year: String, type: String, songs: Int, cover: Boolean = true) = SpotifyAlbumFull(
            id = "album-$name",
            name = name,
            images = if (cover) image(name) else null,
            releaseDate = "$year-05-12",
            totalTracks = songs,
            albumType = type,
            artists = listOf(SpotifyArtistRef(id = "artist-$by", name = by)),
        )

        fun track(name: String, by: String, seconds: Int, cover: Boolean = true) = SpotifyTrack(
            id = "track-$name",
            name = name,
            durationMs = seconds * 1000L,
            artists = by.split(", ").map { SpotifyArtistRef(id = "artist-$it", name = it) },
            album = SpotifyAlbumRef(id = "album-of-$name", name = name, images = if (cover) image("song $name") else null),
        )

        val Marlow = artist("Marlow Hayes", "indie folk", "chamber pop")
        val Orchestra = artist("Orquesta Sinfónica Internacional de Valparaíso y Amigos", "orchestral", "latin classical", picture = false)
        val Artists = listOf(
            Marlow,
            artist("Nadia Okafor", "neo soul"),
            artist("Velvet Harbour", "dream pop"),
            Orchestra,
            artist("Kestrel", "ambient"),
        )

        val Songs = listOf(
            track("Slow Tide", "Marlow Hayes", 214),
            track("Paper Lanterns", "Nadia Okafor, Kestrel", 187),
            track("We Were Never Going to Make It Home Before the Rain Came Down (Live from the Old Observatory)", "Velvet Harbour", 402),
            track("Northbound", "Kestrel", 263, cover = false),
            track("Good Bones", "Marlow Hayes", 198),
            track("Ember", "Nadia Okafor", 231),
            track("Quiet Machines", "Orquesta Sinfónica Internacional de Valparaíso y Amigos, Marlow Hayes", 355),
            track("Second Floor", "Velvet Harbour", 176),
            track("Salt", "Kestrel", 149),
            track("Letters to the Coast", "Marlow Hayes", 247),
        )

        val Home = SpotifyBrowseUiState(tracks = Songs, topArtists = Artists)

        val Albums = listOf(
            album("The Weather Indoors", "Marlow Hayes", "2024", "album", 9),
            album("Good Bones", "Marlow Hayes", "2022", "single", 2),
            album("Everything We Left on the Kitchen Table", "Marlow Hayes", "2019", "album", 12, cover = false),
            album("Hayes & Okafor", "Marlow Hayes, Nadia Okafor", "2017", "single", 4),
        )

        val Results = SpotifyBrowseUiState(
            query = "marlow",
            level = BrowseLevel.Results,
            tracks = Songs.take(7),
            artists = Artists,
            albums = Albums,
        )

        val Artist = SpotifyBrowseUiState(
            query = "marlow",
            level = BrowseLevel.Artist(Marlow),
            tracks = listOf(Songs[0], Songs[4], Songs[9], Songs[6], track("Hollow Year", "Marlow Hayes", 221), track("Carry", "Marlow Hayes", 172)),
            artists = Artists,
            artistAlbums = Albums,
        )

        val AlbumSongs = listOf(
            track("Slow Tide", "Marlow Hayes", 214),
            track("Good Bones", "Marlow Hayes", 198),
            track("The Weather Indoors", "Marlow Hayes", 301),
            track("Half a Letter", "Marlow Hayes, Nadia Okafor", 243),
            track("What the Lighthouse Keeper Told His Daughter on the Last Night of Summer", "Marlow Hayes", 388),
            track("Carry", "Marlow Hayes", 172),
            track("Hollow Year", "Marlow Hayes", 221),
            track("Interlude", "Marlow Hayes", 59),
            track("Letters to the Coast", "Marlow Hayes", 247),
        )

        val Album = SpotifyBrowseUiState(query = "marlow", level = BrowseLevel.Album(Albums[0]), tracks = AlbumSongs, artists = Artists)
        val LongAlbum = album("Everything We Left on the Kitchen Table and Other Stories", "Marlow Hayes", "2019", "album", 9, cover = false)
    }
}

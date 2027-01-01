package com.theveloper.pixelplay.presentation.screens.search

import com.theveloper.pixelplay.data.artist.LibraryArtists
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.CatalogTrack
import com.theveloper.pixelplay.data.model.Genre
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchHistoryItem
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.YouTubeMusicTrack
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.BarsStage
import com.theveloper.pixelplay.presentation.components.newlook.SystemBars
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.rememberSongListTools
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowLayerHost
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.viewmodel.SearchFound
import com.theveloper.pixelplay.presentation.viewmodel.SearchOnline
import com.theveloper.pixelplay.ui.theme.LocalHighContrastText
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.flowOf

/** The Search page as the app shows it, with plain values in place of what the ViewModels know. */
internal class SearchStage(private val covers: PlayerPageCovers) {
    var content by mutableStateOf(ApprovedBrowse)
    var choice by mutableStateOf(SearchChoice())
    var words by mutableStateOf("")
    var suggestions by mutableStateOf<List<SearchHistoryItem>>(emptyList())
    var playing by mutableStateOf(PlaybackRowState())
    var tab by mutableStateOf(SearchTab.ALL)
    var pageCover by mutableStateOf<String?>(cover("l-f2"))
    var keyboard by mutableStateOf(0.dp)
    var highContrastText = false
    var reduceMotion = false
    var bars: Dp = 168.dp
    var insets = PaddingValues(top = 46.dp, bottom = 24.dp)
    val barsStage = BarsStage().apply { route = Screen.Search.route }
    lateinit var browse: LazyGridState

    val artists = nobodyDrawn()

    /** What was asked for; songs are played, chosen and asked about by their list's tools. */
    val asked = mutableListOf<SearchAsk>()
    val done = mutableListOf<String>()

    fun find(what: SearchFound, typed: String = "kend") {
        words = typed
        content = content.copy(shows = SearchShows.RESULTS, found = what)
        pageCover = SearchCard.of(what)?.picture ?: pageCover
    }

    @Composable
    fun Page(dark: Boolean) {
        PixelPlayTheme(darkTheme = dark) {
            CompositionLocalProvider(LocalHighContrastText provides highContrastText) {
                WindowLayerHost(Modifier.testTag("search")) {
                    Box(Modifier.fillMaxSize()) {
                        val schemes = { uri: String -> covers.schemes(queueSong(uri.substringAfterLast('/'))).vivid }
                        val page = rememberCoverPage(pageCover, peek = schemes, make = { schemes(it) })
                        browse = rememberLazyGridState()
                        val playback = remember { derivedStateOf { playing } }
                        val songs = rememberSongListTools({ done += "play ${it.title}" }, { done += "choose ${it.title}" }, { done += "menu ${it.title}" })
                        val tools = remember {
                            SearchTools(
                                songs = songs,
                                playback = playback,
                                suggestions = object : State<List<SearchHistoryItem>> { override val value get() = suggestions },
                                songsOf = { ids -> flowOf(ids.map { queueSong(it) }) },
                                artists = artists,
                                ask = { asked += it },
                            )
                        }
                        val slide = rememberFilterSlide(tab.ordinal, {
                            tab = SearchTab.entries[it]
                            done += "filter ${tab.name}"
                        }, reduceMotion)
                        SearchPage(
                            content = content, choice = choice, cover = page, style = AlbumArtPaletteStyle.TONAL_SPOT, ownSigns = emptyMap(), slide = slide, tab = tab,
                            reduceMotion = reduceMotion, tools = tools, frame = remember(bars, insets) { SongsPageFrame(insets, menuBar = 90.dp, bars = bars, playback = playback) },
                            keyboard = keyboard, browseState = browse,
                            field = { SearchField({ words }, { words = it }, { done += "search $it" }, wanted = false, onGiven = {}, onFocus = {}, colors = page.colors, modifier = it) },
                        )
                        if (bars == 168.dp) {
                            with(barsStage) { Bars(page.colors) }
                            SystemBars(page.colors.target.onSurface)
                        }
                    }
                }
            }
        }
    }
}

/** Nobody has lettering, unless a test says so. */
internal fun nobodyDrawn() = mockk<LibraryArtists>().also {
    every { it.peek(any()) } returns null
    coEvery { it.kept(any()) } returns null
    coEvery { it.lettering(any()) } returns null
}

// ---- The approved pictures: `pictures/search-round-1-dark-and-light.jpg`, colours `pictures/colour-turned-up-3-search-queue.jpg`

private fun recent(kind: String?, id: String?, title: String, picture: String?, artist: String? = null, query: String = title) =
    SearchHistoryItem(id = title.hashCode().toLong(), query = query, timestamp = 1L, key = title.lowercase(), kind = kind, targetId = id, targetTitle = title, imageUrl = picture?.let(::cover), artist = artist)

internal val SomeRecents = persistentListOf(
    recent("artist", "1", "Clairo", "a-clairo"),
    recent("album", "2", "Currents", "l-g2", "Tame Impala"),
    recent("song", "3", "Espresso", "l-f1", "Sabrina Carpenter"),
    recent(null, null, "rainy evening", null),
    recent("playlist", "5", "Gym", null),
    recent("artist", "6", "An artist with a name that is rather long", null),
)

internal val ApprovedBrowse = SearchContent(
    recents = SomeRecents,
    tiles = BrowseTiles(
        categories = persistentListOf(
            SearchCategory("pop", "Pop"), SearchCategory("hiphop", "Hip-hop"), SearchCategory("latin", "Latin"), SearchCategory("rnb", "R&B"),
            SearchCategory("electronic", "Electronic"), SearchCategory("indie", "Indie"), SearchCategory("jazz", "Jazz"), SearchCategory("classical", "Classical"),
        ),
        covers = persistentMapOf(
            "pop" to cover("l-m1"), "hiphop" to cover("l-g6"), "latin" to cover("l-f4"), "rnb" to cover("l-g3"), "electronic" to cover("l-n2"), "indie" to cover("l-f3"),
        ),
        genreCovers = persistentMapOf("dream pop" to cover("l-a3")),
    ),
    genres = listOf("Dream Pop", "Progressive House", "Rock", "Alternative R&B and something long").map { Genre(it.lowercase(), it) }.toImmutableList(),
)

private fun song(id: String, title: String, artist: String): Song = queueSong(id, title, artist)

internal val Kendrick = Artist(1L, "Kendrick Lamar", 12, imageUrl = cover("a-kendrick"))

internal val FoundSongs = listOf(
    song("l-g6", "luther", "Kendrick Lamar & SZA"), song("a-kendrick-s2", "Like That", "Future, Metro Boomin & Kendrick Lamar"), song("a-kendrick-s3", "Not Like Us", "Kendrick Lamar"),
    song("a-kendrick-s0", "30 For 30", "SZA & Kendrick Lamar"), song("a-kendrick-s1", "So Good", "Westside Boogie & Kendrick Lamar"), song("a-kendrick-s4", "goosebumps", "Travis Scott & Kendrick Lamar"),
    song("s1", "HUMBLE.", "Kendrick Lamar"), song("s4", "Alright", "Kendrick Lamar"),
).toImmutableList()

internal fun album(id: Long, title: String, artist: String, picture: String?) = Album(id, title, artist, 2024, 0L, picture?.let(::cover), 12)

internal val ApprovedFound = SearchFound(
    query = "kend",
    best = SearchResultItem.ArtistItem(Kendrick),
    songs = FoundSongs,
    artists = persistentListOf(Kendrick, Artist(2L, "Kendra Morris", 3, cover("a-billie")), Artist(3L, "Kenny Kendall", 1), Artist(4L, "The Kendalls", 2, cover("a-zara"))),
    albums = persistentListOf(album(1L, "GNX", "Kendrick Lamar", "a-kendrick-b0"), album(2L, "DAMN.", "Kendrick Lamar", "a-kendrick-b1"), album(3L, "Kendrick's Early Years", "Various Artists", null)),
    playlists = persistentListOf(Playlist("p", "Kendrick, mostly", listOf("l-g6", "a-kendrick-s3"))),
    online = SearchOnline(
        query = "kend",
        catalog = listOf("l-a1" to "euphoria", "l-a2" to "meet the grahams").map { (id, name) -> CatalogTrack(id, name, "Kendrick Lamar", "", cover(id), 200_000L) }.toImmutableList(),
        web = listOf("l-a4" to "The Heart Part 6", "l-a5" to "A live session nobody else has").map { (id, name) -> YouTubeMusicTrack(id, name, "Kendrick Lamar", null, cover(id), 200_000L) }.toImmutableList(),
    ),
)

/** What the library gives for one of the filters. */
internal fun SearchFound.only(filter: SearchFilterType) = copy(
    filter = filter,
    songs = if (filter == SearchFilterType.SONGS) songs else persistentListOf(),
    artists = if (filter == SearchFilterType.ARTISTS) artists else persistentListOf(),
    albums = if (filter == SearchFilterType.ALBUMS) albums else persistentListOf(),
    playlists = if (filter == SearchFilterType.PLAYLISTS) playlists else persistentListOf(),
)

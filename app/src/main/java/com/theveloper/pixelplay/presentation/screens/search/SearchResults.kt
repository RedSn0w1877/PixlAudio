package com.theveloper.pixelplay.presentation.screens.search

import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.artist.Lettering
import com.theveloper.pixelplay.data.artist.LibraryArtists
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchHistoryItem
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.ChosenMark
import com.theveloper.pixelplay.presentation.components.newlook.CoverTile
import com.theveloper.pixelplay.presentation.components.newlook.EmptyRow
import com.theveloper.pixelplay.presentation.components.newlook.InPlaceOfList
import com.theveloper.pixelplay.presentation.components.newlook.ListSongRow
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageRow
import com.theveloper.pixelplay.presentation.components.newlook.PageSongRow
import com.theveloper.pixelplay.presentation.components.newlook.RoundTile
import com.theveloper.pixelplay.presentation.components.newlook.RowButton
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverShape
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverSize
import com.theveloper.pixelplay.presentation.components.newlook.SongListTools
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.components.newlook.TileGap
import com.theveloper.pixelplay.presentation.components.newlook.countText
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.isBlocked
import com.theveloper.pixelplay.presentation.components.newlook.rememberSidewaysState
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import com.theveloper.pixelplay.presentation.components.rememberAppGridState
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.screens.home.isReadingLate
import com.theveloper.pixelplay.presentation.screens.library.CoverColumns
import com.theveloper.pixelplay.presentation.screens.library.CoverRowGap
import com.theveloper.pixelplay.presentation.screens.library.PlaylistPicture
import com.theveloper.pixelplay.presentation.screens.library.RoundColumns
import com.theveloper.pixelplay.presentation.screens.library.RoundGap
import com.theveloper.pixelplay.presentation.screens.library.RoundRowGap
import com.theveloper.pixelplay.presentation.screens.library.playlistPicture
import com.theveloper.pixelplay.presentation.viewmodel.OnlineSong
import com.theveloper.pixelplay.presentation.viewmodel.SearchFound
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

/** Where things stand on the page: rows run to its side, whatever has no padding of its own stands further in. */
@Immutable
internal class SearchSides(val rows: PaddingValues, val tiles: PaddingValues, val bottom: Dp)

/** Under the slider the first thing comes up out of this much. */
internal val ResultsTop = 14.dp

/** Among everything else so many songs are enough to begin with: artists and albums come after them. */
internal const val FIRST_SONGS = 6

private val AlbumWidth = 150.dp
private val ArtistWidth = 108.dp

/** What the results need to know besides what was found. */
@Immutable
internal class SearchTools(
    val songs: SongListTools,
    val playback: State<PlaybackRowState>,
    val suggestions: State<List<SearchHistoryItem>>,
    /** Songs by their ids, for the covers of playlists. */
    val songsOf: (List<String>) -> Flow<List<Song>>,
    val artists: LibraryArtists,
    val ask: (SearchAsk) -> Unit,
)

/**
 * What was found, for the filter it was found with. Another answer for the same words changes the list where
 * it changed; with other words the list begins at its top.
 */
@Composable
internal fun SearchResults(found: SearchFound, fetching: ImmutableSet<String>, choice: SearchChoice, tools: SearchTools, colors: PageColors, sides: SearchSides) {
    val hasOnline = found.wantsOnline && !found.online.isEmpty
    when (found.filter) {
        SearchFilterType.ARTISTS -> if (found.artists.isEmpty()) Nothing(found, colors, sides, tools.ask) else ArtistTiles(found, colors, sides, tools.ask)
        SearchFilterType.ALBUMS -> if (found.albums.isEmpty()) Nothing(found, colors, sides, tools.ask) else AlbumTiles(found, choice, colors, sides, tools.ask)
        else -> when {
            !found.hasNothingOwned || hasOnline -> ResultList(found, fetching, choice, tools, colors, sides)
            found.wantsOnline && found.online.isSearching -> StillLooking(colors, sides)
            else -> Nothing(found, colors, sides, tools.ask)
        }
    }
}

/** The library has nothing, and the network has not answered yet. */
@Composable
private fun StillLooking(colors: PageColors, sides: SearchSides) {
    if (!isReadingLate()) return
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = ResultsTop), verticalArrangement = Arrangement.spacedBy(SongRowGap), userScrollEnabled = false) {
        items(8) { EmptyRow(colors, Modifier.padding(sides.rows)) }
    }
}

@Composable
private fun Nothing(found: SearchFound, colors: PageColors, sides: SearchSides, ask: (SearchAsk) -> Unit) {
    val failed = found.wantsOnline && found.online.failed
    InPlaceOfList(
        icon = if (failed) R.drawable.symbol_cloud_off_24 else R.drawable.symbol_search_24,
        title = stringResource(R.string.search_no_results_for_query, found.query),
        text = stringResource(if (failed) R.string.search_online_unreachable else R.string.search_try_different_or_filters),
        colors = colors,
        bottom = sides.bottom,
        action = if (failed) stringResource(R.string.library_action_retry) else null,
        onAction = { ask(SearchAsk.TryAgain) },
    )
}

/** Runs [toTop] when [found] is another answer that has to be seen from its beginning, before it is laid out. */
@Composable
private fun BeginAtTop(found: SearchFound, isAtTop: () -> Boolean, toTop: () -> Unit) {
    val shown = remember { arrayOf(found) }
    SideEffect {
        if (shown[0] === found) return@SideEffect
        val otherWords = shown[0].query != found.query
        shown[0] = found
        // A list at its top holds on to its first row: what comes before that one would stay out of sight.
        if (otherWords || isAtTop()) toTop()
    }
}

// ---- Everything, songs, playlists: a list

@Composable
private fun ResultList(found: SearchFound, fetching: ImmutableSet<String>, choice: SearchChoice, tools: SearchTools, colors: PageColors, sides: SearchSides) {
    val listState = rememberAppListState()
    BeginAtTop(found, { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }) { listState.requestScrollToItem(0) }
    val all = found.filter == SearchFilterType.ALL
    val card = remember(found) { if (all) SearchCard.of(found) else null }
    val songs = remember(found.songs, card) { found.songs.without(card) }
    val artists = remember(found.artists, card) { found.artists.without(card) }
    val albums = remember(found.albums, card) { found.albums.without(card) }
    val playlists = remember(found.playlists, card) { found.playlists.without(card) }
    // For these words only: the next ones begin with the first songs again.
    var allSongsOf by rememberSaveable { mutableStateOf("") }
    val showsAll = !all || allSongsOf == found.query
    val suggestions by tools.suggestions
    val ask = tools.ask

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = ResultsTop, bottom = sides.bottom),
    ) {
        if (suggestions.isNotEmpty() && choice.count == null) item(key = "searched before", contentType = "searched before") {
            SearchedBefore(suggestions, sides.rows, colors, ask, Modifier.padding(bottom = 10.dp))
        }
        if (card != null) item(key = "best", contentType = "best") {
            Best(card, fetching, choice, tools, colors, Modifier.padding(sides.rows))
        }
        // Alone on the page they need no name: the slider says what they are.
        if (songs.isNotEmpty()) {
            if (all) item(key = "songs", contentType = "name") {
                val more = songs.size > FIRST_SONGS
                PartName(
                    name = stringResource(R.string.library_tab_songs),
                    colors = colors,
                    modifier = Modifier.padding(sides.tiles),
                    action = if (more) stringResource(if (showsAll) R.string.search_show_less else R.string.search_show_all) else null,
                    actionName = stringResource(if (showsAll) R.string.home_show_less_of else R.string.home_see_all_of, stringResource(R.string.library_tab_songs)),
                    onAction = { allSongsOf = if (showsAll) "" else found.query },
                )
            }
            items(if (showsAll) songs else songs.take(FIRST_SONGS), key = { "song ${it.id}" }, contentType = { "song" }) { song ->
                ListSongRow(
                    song = song,
                    playback = tools.playback,
                    chosen = choice.songs.of(song.id),
                    number = choice.songs.numberOf(song.id),
                    colors = colors,
                    tools = tools.songs,
                    modifier = Modifier.padding(sides.rows).padding(bottom = SongRowGap),
                )
            }
        }
        if (artists.isNotEmpty()) {
            item(key = "artists", contentType = "name") { PartName(stringResource(R.string.library_tab_artists), colors, Modifier.padding(sides.tiles), bottom = PartBottomOverTiles) }
            item(key = "artist row", contentType = "artists") {
                Sideways(found, artists, { it.id }, sides, RoundGap) { ArtistTile(it, colors, ask, Modifier.width(ArtistWidth)) }
            }
        }
        if (albums.isNotEmpty()) {
            item(key = "albums", contentType = "name") { PartName(stringResource(R.string.library_tab_albums), colors, Modifier.padding(sides.tiles), bottom = PartBottomOverTiles) }
            item(key = "album row", contentType = "albums") {
                Sideways(found, albums, { it.id }, sides, TileGap) { AlbumTile(it, choice, colors, ask, Modifier.width(AlbumWidth)) }
            }
        }
        if (playlists.isNotEmpty()) {
            if (all) item(key = "playlists", contentType = "name") { PartName(stringResource(R.string.library_tab_playlists), colors, Modifier.padding(sides.tiles)) }
            items(playlists, key = { "playlist ${it.id}" }, contentType = { "playlist" }) { playlist ->
                PlaylistRow(playlist, choice, tools, colors, Modifier.padding(sides.rows).padding(bottom = SongRowGap))
            }
        }
        if (found.wantsOnline) online(found, card, fetching, colors, sides, ask)
    }
}

/** The songs that are not in the library, always last. They may come later than the rest: then they fade in. */
private fun LazyListScope.online(found: SearchFound, card: SearchCard?, fetching: ImmutableSet<String>, colors: PageColors, sides: SearchSides, ask: (SearchAsk) -> Unit) {
    val onCard = (card as? SearchCard.Online)?.song?.id
    val catalog = found.online.catalog.filterNot { it.spotifyId == onCard }
    val web = found.online.web.filterNot { it.videoId == onCard }
    if (catalog.isNotEmpty()) {
        item(key = "catalog", contentType = "name") { PartName(stringResource(R.string.search_more_on_spotify), colors, comesIn().padding(sides.tiles)) }
        items(catalog, key = { "catalog ${it.spotifyId}" }, contentType = { "online" }) { OnlineRow(OnlineSong.Catalog(it), it.spotifyId in fetching, colors, ask, comesIn().padding(sides.rows)) }
    }
    if (web.isNotEmpty()) {
        item(key = "web", contentType = "name") { PartName(stringResource(R.string.search_from_youtube_music), colors, comesIn().padding(sides.tiles)) }
        items(web, key = { "web ${it.videoId}" }, contentType = { "online" }) { OnlineRow(OnlineSong.Web(it), it.videoId in fetching, colors, ask, comesIn().padding(sides.rows)) }
    }
}

private fun LazyItemScope.comesIn(): Modifier = Modifier.animateItem(fadeInSpec = spring(stiffness = 700f), placementSpec = null, fadeOutSpec = null)

/** A row that goes sideways. Other words begin at its start. */
@Composable
private fun <T> Sideways(found: SearchFound, things: List<T>, key: (T) -> Any, sides: SearchSides, gap: Dp, tile: @Composable (T) -> Unit) {
    val state = rememberSidewaysState()
    BeginAtTop(found, { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }) { state.requestScrollToItem(0) }
    LazyRow(state = state, modifier = Modifier.fillMaxWidth(), contentPadding = sides.tiles, horizontalArrangement = Arrangement.spacedBy(gap)) {
        items(things, key = key, contentType = { "tile" }) { tile(it) }
    }
}

// ---- The card

@Composable
private fun Best(card: SearchCard, fetching: ImmutableSet<String>, choice: SearchChoice, tools: SearchTools, colors: PageColors, modifier: Modifier) {
    val ask = tools.ask
    when (card) {
        is SearchCard.Online -> {
            val play = { ask(SearchAsk.PlayOnline(card.song)) }
            val busy = card.song.id in fetching
            val line = "${stringResource(R.string.search_history_kind_song)} · ${card.song.artist}"
            val missing = R.drawable.symbol_music_note_24
            BestCard(BestCardWords(card.song.title, line, card.picture, missing), colors, { if (!busy) play() }, play, modifier, busy = busy)
        }
        is SearchCard.Mine -> when (val item = card.item) {
            is SearchResultItem.ArtistItem -> BestCard(
                words = BestCardWords(
                    name = item.artist.name,
                    line = "${stringResource(R.string.search_history_kind_artist)} · ${countText(R.plurals.library_count_songs, item.artist.songCount)}",
                    picture = card.picture,
                    missing = R.drawable.symbol_artist_24,
                ),
                colors = colors,
                onOpen = { ask(SearchAsk.OpenArtist(item.artist)) },
                onPlay = { ask(SearchAsk.PlayArtist(item.artist)) },
                modifier = modifier,
                lettering = rememberLettering(item.artist, tools.artists),
            )
            is SearchResultItem.AlbumItem -> BestCard(
                words = BestCardWords(item.album.title, "${stringResource(R.string.search_history_kind_album)} · ${item.album.artist}", card.picture, R.drawable.symbol_album_24),
                colors = colors,
                onOpen = { ask(SearchAsk.OpenAlbum(item.album)) },
                onPlay = { ask(SearchAsk.PlayAlbum(item.album)) },
                onChoose = { ask(SearchAsk.ChooseAlbum(item.album)) },
                chosen = choice.albums.of(item.album.id),
                number = choice.albums.numberOf(item.album.id),
                modifier = modifier,
            )
            is SearchResultItem.PlaylistItem -> {
                val picture = playlistPicture(item.playlist, tools.songsOf)?.uri
                BestCard(
                    words = BestCardWords(
                        name = item.playlist.name,
                        line = "${stringResource(R.string.search_history_kind_playlist)} · ${countText(R.plurals.library_count_songs, item.playlist.songIds.size)}",
                        picture = picture,
                        missing = R.drawable.player_queue_music_24,
                    ),
                    colors = colors,
                    onOpen = { ask(SearchAsk.OpenPlaylist(item.playlist, picture)) },
                    onPlay = { ask(SearchAsk.PlayPlaylist(item.playlist)) },
                    onChoose = { ask(SearchAsk.ChoosePlaylist(item.playlist)) },
                    chosen = choice.playlists.of(item.playlist.id),
                    number = choice.playlists.numberOf(item.playlist.id),
                    modifier = modifier,
                )
            }
            is SearchResultItem.SongItem -> {
                val song = item.song
                val blocked = isBlocked(song)
                val play = { if (blocked) tools.songs.asked = song else tools.songs.onPlay(song) }
                BestCard(
                    words = BestCardWords(song.title, "${stringResource(R.string.search_history_kind_song)} · ${song.displayArtist}", card.picture, R.drawable.symbol_music_note_24),
                    colors = colors,
                    onOpen = play,
                    onPlay = play,
                    onChoose = { tools.songs.onChoose(song) },
                    onMore = { tools.songs.onMore(song) },
                    // It was online a moment ago and is still being fetched.
                    busy = song.spotifyId?.let { it in fetching } == true,
                    chosen = choice.songs.of(song.id),
                    number = choice.songs.numberOf(song.id),
                    modifier = modifier,
                )
            }
        }
    }
}

/** While somebody types, the best match changes with every letter: it is only asked for once it stays. */
@Composable
private fun rememberLettering(artist: Artist, artists: LibraryArtists): Lettering? {
    var lettering by remember(artist.id, artist.name) { mutableStateOf(artists.peek(artist)) }
    LaunchedEffect(artist.id, artist.name) {
        if (lettering != null) return@LaunchedEffect
        lettering = artists.kept(artist)
        if (lettering != null) return@LaunchedEffect
        delay(LETTERING_WAIT_MS)
        lettering = artists.lettering(artist)
    }
    return lettering
}

private const val LETTERING_WAIT_MS = 600L

// ---- One of each

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OnlineRow(song: OnlineSong, busy: Boolean, colors: PageColors, ask: (SearchAsk) -> Unit, modifier: Modifier = Modifier) {
    PageSongRow(
        title = song.title,
        artist = song.artist,
        coverUri = song.coverUri?.takeIf { it.isNotBlank() },
        colors = colors,
        onClick = { if (!busy) ask(SearchAsk.PlayOnline(song)) },
        endPadding = 0.dp,
        end = { ink ->
            if (busy) Box(Modifier.size(48.dp), Alignment.Center) { LoadingIndicator(color = colors.target.primary, modifier = Modifier.size(32.dp)) }
            // What comes straight from the web is played or left: it has no heart.
            else if (song is OnlineSong.Catalog) RowButton(R.drawable.player_favorite_24, stringResource(R.string.search_online_like, song.title), ink) { ask(SearchAsk.LikeOnline(song)) }
        },
        modifier = modifier.padding(bottom = SongRowGap),
    )
}

@Composable
private fun PlaylistRow(playlist: Playlist, choice: SearchChoice, tools: SearchTools, colors: PageColors, modifier: Modifier = Modifier) {
    val ask = tools.ask
    val chosen = choice.playlists.of(playlist.id)
    val picture = playlistPicture(playlist, tools.songsOf)?.uri
    PageRow(
        title = playlist.name,
        second = countText(R.plurals.library_count_songs, playlist.songIds.size),
        colors = colors,
        onClick = { ask(if (chosen != null) SearchAsk.ChoosePlaylist(playlist) else SearchAsk.OpenPlaylist(playlist, picture)) },
        onLongClick = { ask(SearchAsk.ChoosePlaylist(playlist)) },
        onLongClickLabel = stringResource(R.string.library_action_select),
        chosen = chosen,
        endPadding = 0.dp,
        end = if (chosen != null) null else {
            { ink -> RowButton(R.drawable.player_play_24, playName(playlist.name), ink) { ask(SearchAsk.PlayPlaylist(playlist)) } }
        },
        modifier = modifier,
    ) {
        Box(Modifier.size(RowCoverSize)) {
            PlaylistPicture(playlist, picture, colors)
            if (chosen != null) ChosenMark(chosen, choice.playlists.numberOf(playlist.id), RowCoverShape, colors)
        }
    }
}

@Composable
private fun ArtistTile(artist: Artist, colors: PageColors, ask: (SearchAsk) -> Unit, modifier: Modifier = Modifier) {
    RoundTile(artist.name, artist.effectiveImageUrl, colors, onClick = { ask(SearchAsk.OpenArtist(artist)) }, modifier) {
        PlayOnTile(artist.name, colors) { ask(SearchAsk.PlayArtist(artist)) }
    }
}

@Composable
private fun AlbumTile(album: Album, choice: SearchChoice, colors: PageColors, ask: (SearchAsk) -> Unit, modifier: Modifier = Modifier) {
    val chosen = choice.albums.of(album.id)
    CoverTile(
        title = album.title,
        second = album.artist,
        coverUri = album.albumArtUriString?.takeIf { it.isNotBlank() },
        colors = colors,
        onClick = { ask(if (chosen != null) SearchAsk.ChooseAlbum(album) else SearchAsk.OpenAlbum(album)) },
        onLongClick = { ask(SearchAsk.ChooseAlbum(album)) },
        onLongClickLabel = stringResource(R.string.library_action_select),
        chosen = chosen,
        chosenNumber = choice.albums.numberOf(album.id),
        over = if (chosen != null) null else {
            { PlayOnTile(album.title, colors) { ask(SearchAsk.PlayAlbum(album)) } }
        },
        modifier = modifier,
    )
}

/** All of an album or artist at once, without opening its page. */
@Composable
private fun BoxScope.PlayOnTile(of: String, colors: PageColors, onPlay: () -> Unit) {
    PressButton(
        press = rememberButtonPress(),
        onClick = onPlay,
        container = { colors.coverButton() },
        contentColor = colors.onCoverButton,
        shape = { CircleShape },
        name = playName(of),
        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(36.dp),
    ) {
        Icon(movingIcon(R.drawable.player_play_24), tint = colors.onCoverButton, contentDescription = null, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun playName(of: String) = "${stringResource(R.string.common_play)}, $of"

// ---- Only artists, only albums: tiles

@Composable
private fun ArtistTiles(found: SearchFound, colors: PageColors, sides: SearchSides, ask: (SearchAsk) -> Unit) {
    val gridState = rememberAppGridState()
    BeginAtTop(found, { gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0 }) { gridState.requestScrollToItem(0) }
    LazyVerticalGrid(
        columns = RoundColumns,
        state = gridState,
        modifier = Modifier.fillMaxSize().padding(sides.tiles),
        contentPadding = PaddingValues(top = ResultsTop, bottom = sides.bottom),
        horizontalArrangement = Arrangement.spacedBy(RoundGap),
        verticalArrangement = Arrangement.spacedBy(RoundRowGap),
    ) {
        items(found.artists, key = { it.id }, contentType = { "artist" }) { ArtistTile(it, colors, ask) }
    }
}

@Composable
private fun AlbumTiles(found: SearchFound, choice: SearchChoice, colors: PageColors, sides: SearchSides, ask: (SearchAsk) -> Unit) {
    val gridState = rememberAppGridState()
    BeginAtTop(found, { gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0 }) { gridState.requestScrollToItem(0) }
    LazyVerticalGrid(
        columns = CoverColumns,
        state = gridState,
        modifier = Modifier.fillMaxSize().padding(sides.tiles),
        contentPadding = PaddingValues(top = ResultsTop, bottom = sides.bottom),
        horizontalArrangement = Arrangement.spacedBy(TileGap),
        verticalArrangement = Arrangement.spacedBy(CoverRowGap),
    ) {
        items(found.albums, key = { it.id }, contentType = { "album" }) { AlbumTile(it, choice, colors, ask) }
    }
}

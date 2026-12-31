package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.paging.compose.LazyPagingItems
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.data.model.StorageFilter
import com.theveloper.pixelplay.presentation.components.albumFastScrollLabel
import com.theveloper.pixelplay.presentation.components.artistFastScrollLabel
import com.theveloper.pixelplay.presentation.components.motion.rememberFirstAppearanceStagger
import com.theveloper.pixelplay.presentation.components.motion.rememberStaggerIn
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.newlook.CoverTile
import com.theveloper.pixelplay.presentation.components.newlook.EmptyRow
import com.theveloper.pixelplay.presentation.components.newlook.EmptyTile
import com.theveloper.pixelplay.presentation.components.newlook.EmptyTileKind
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageRow
import com.theveloper.pixelplay.presentation.components.newlook.PageScrollBar
import com.theveloper.pixelplay.presentation.components.newlook.PageSongRow
import com.theveloper.pixelplay.presentation.components.newlook.RoundTile
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverSize
import com.theveloper.pixelplay.presentation.components.newlook.RowPicture
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.components.newlook.TileGap
import com.theveloper.pixelplay.presentation.components.newlook.countText
import com.theveloper.pixelplay.presentation.components.rememberAppGridState
import com.theveloper.pixelplay.presentation.components.rememberAppListState

/** The albums as covers side by side, or as a list. */
@Composable
internal fun LibraryAlbums(
    albums: LazyPagingItems<Album>,
    list: Boolean,
    isReading: Boolean,
    order: SortOption,
    storageFilter: StorageFilter,
    choice: Choice<Long>,
    onOpen: (Album) -> Unit,
    onChoose: (Album) -> Unit,
    colors: PageColors,
    padding: LibraryPadding,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    val gridState = rememberAppGridState()
    val listState = rememberAppListState()
    BeginAtTop(order.storageKey, albums) { if (list) listState.scrollToItem(0) else gridState.scrollToItem(0) }
    val choose = stringResource(R.string.library_action_select)
    val label = remember(albums, order) { { index: Int -> albumFastScrollLabel(albums.peek(index), order) } }
    when (albums.shows(isReading)) {
        ListShows.LOADING -> if (list) LoadingRows(colors, padding) else LoadingTiles(EmptyTileKind.COVER, colors, padding)
        ListShows.TROUBLE -> Trouble(R.string.library_album_detail_error_loading_albums, albums, colors, padding)
        ListShows.NOTHING -> LibraryNothing(LibraryTabId.ALBUMS, storageFilter, colors, padding)
        ListShows.ITEMS -> Refreshable(refreshing, onRefresh, colors) {
            val stagger = rememberFirstAppearanceStagger(hasContent = true)
            if (list) {
                LazyColumn(Modifier.fillMaxSize(), listState, padding.rows, verticalArrangement = Arrangement.spacedBy(SongRowGap)) {
                    items(count = albums.itemCount, key = { albums.peek(it)?.id ?: "empty $it" }, contentType = { "album" }) { index ->
                        val album = albums[index]
                        val place = rememberStaggerIn(stagger, index)
                        if (album == null) EmptyRow(colors, place) else {
                            val chosen = choice.of(album.id)
                            PageSongRow(
                                title = album.title,
                                artist = "${album.artist} · ${countText(R.plurals.library_count_songs, album.songCount)}",
                                coverUri = album.albumArtUriString,
                                colors = colors,
                                onClick = { if (chosen != null) onChoose(album) else onOpen(album) },
                                onLongClick = { onChoose(album) },
                                onLongClickLabel = choose,
                                chosen = chosen,
                                chosenNumber = choice.numberOf(album.id),
                                modifier = place,
                            )
                        }
                    }
                }
                PageScrollBar(listState, colors, scrollBarPlace(padding), label)
            } else {
                LazyVerticalGrid(
                    columns = CoverColumns,
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = padding.tiles,
                    horizontalArrangement = Arrangement.spacedBy(TileGap),
                    verticalArrangement = Arrangement.spacedBy(CoverRowGap),
                ) {
                    items(count = albums.itemCount, key = { albums.peek(it)?.id ?: "empty $it" }, contentType = { "album" }) { index ->
                        val album = albums[index]
                        val place = rememberStaggerIn(stagger, index)
                        if (album == null) EmptyTile(EmptyTileKind.COVER, colors, place) else {
                            val chosen = choice.of(album.id)
                            CoverTile(
                                title = album.title,
                                second = album.artist,
                                coverUri = album.albumArtUriString,
                                colors = colors,
                                onClick = { if (chosen != null) onChoose(album) else onOpen(album) },
                                onLongClick = { onChoose(album) },
                                onLongClickLabel = choose,
                                chosen = chosen,
                                chosenNumber = choice.numberOf(album.id),
                                modifier = place,
                            )
                        }
                    }
                }
                PageScrollBar(gridState, colors, scrollBarPlace(padding), label)
            }
        }
    }
}

/** The artists as round pictures, or as a list with the number of their songs. */
@Composable
internal fun LibraryArtists(
    artists: LazyPagingItems<Artist>,
    list: Boolean,
    isReading: Boolean,
    order: SortOption,
    storageFilter: StorageFilter,
    onOpen: (Artist) -> Unit,
    colors: PageColors,
    padding: LibraryPadding,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    val gridState = rememberAppGridState()
    val listState = rememberAppListState()
    BeginAtTop(order.storageKey, artists) { if (list) listState.scrollToItem(0) else gridState.scrollToItem(0) }
    val label = remember(artists, order) { { index: Int -> artistFastScrollLabel(artists.peek(index), order) } }
    when (artists.shows(isReading)) {
        ListShows.LOADING -> if (list) LoadingRows(colors, padding, round = true) else LoadingTiles(EmptyTileKind.ROUND, colors, padding)
        ListShows.TROUBLE -> Trouble(R.string.library_artist_error_loading_artists, artists, colors, padding)
        ListShows.NOTHING -> LibraryNothing(LibraryTabId.ARTISTS, storageFilter, colors, padding)
        ListShows.ITEMS -> Refreshable(refreshing, onRefresh, colors) {
            val stagger = rememberFirstAppearanceStagger(hasContent = true)
            if (list) {
                LazyColumn(Modifier.fillMaxSize(), listState, padding.rows, verticalArrangement = Arrangement.spacedBy(SongRowGap)) {
                    items(count = artists.itemCount, key = { artists.peek(it)?.id ?: "empty $it" }, contentType = { "artist" }) { index ->
                        val artist = artists[index]
                        val place = rememberStaggerIn(stagger, index)
                        if (artist == null) EmptyRow(colors, place, round = true) else PageRow(
                            title = artist.name,
                            second = countText(R.plurals.library_count_songs, artist.songCount),
                            colors = colors,
                            onClick = { onOpen(artist) },
                            modifier = place,
                        ) {
                            RowPicture(artist.effectiveImageUrl, R.drawable.symbol_artist_24, RowCoverSize, CircleShape, colors, face = true)
                        }
                    }
                }
                PageScrollBar(listState, colors, scrollBarPlace(padding), label)
            } else {
                LazyVerticalGrid(
                    columns = RoundColumns,
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = padding.tiles,
                    horizontalArrangement = Arrangement.spacedBy(RoundGap),
                    verticalArrangement = Arrangement.spacedBy(RoundRowGap),
                ) {
                    items(count = artists.itemCount, key = { artists.peek(it)?.id ?: "empty $it" }, contentType = { "artist" }) { index ->
                        val artist = artists[index]
                        val place = rememberStaggerIn(stagger, index)
                        if (artist == null) EmptyTile(EmptyTileKind.ROUND, colors, place)
                        else RoundTile(artist.name, artist.effectiveImageUrl, colors, onClick = { onOpen(artist) }, place)
                    }
                }
                PageScrollBar(gridState, colors, scrollBarPlace(padding), label)
            }
        }
    }
}

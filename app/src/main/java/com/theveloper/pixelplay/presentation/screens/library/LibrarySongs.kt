package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.paging.compose.LazyPagingItems
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.data.model.StorageFilter
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.motion.rememberFirstAppearanceStagger
import com.theveloper.pixelplay.presentation.components.motion.rememberStaggerIn
import com.theveloper.pixelplay.presentation.components.newlook.AskBlocked
import com.theveloper.pixelplay.presentation.components.newlook.EmptyRow
import com.theveloper.pixelplay.presentation.components.newlook.ListSongRow
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageScrollBar
import com.theveloper.pixelplay.presentation.components.newlook.SongListTools
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.components.newlook.goTo
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.components.songFastScrollLabel
import kotlinx.coroutines.flow.Flow

/** What is chosen in a list. [placeOf] says as which one, counted from 1. */
@Immutable
internal class Choice<T>(val isActive: Boolean, val ids: Set<T>, val placeOf: (T) -> Int?) {
    /** Null while nobody is choosing. */
    fun of(id: T): Boolean? = if (isActive) id in ids else null
    fun numberOf(id: T): Int? = if (isActive && id in ids) placeOf(id) else null
}

/** The songs of the library, or the liked ones: read page by page, a row as every list of songs has it. */
@Composable
internal fun LibrarySongs(
    tab: LibraryTabId,
    songs: LazyPagingItems<Song>,
    isReading: Boolean,
    order: SortOption,
    storageFilter: StorageFilter,
    playback: State<PlaybackRowState>,
    choice: Choice<String>,
    tools: SongListTools,
    colors: PageColors,
    padding: LibraryPadding,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    /** Rows to go to: the playing song was looked for. */
    wanted: Flow<Int>,
) {
    val listState = rememberAppListState()
    BeginAtTop(order.storageKey, songs) { listState.scrollToItem(0) }
    LaunchedEffect(wanted, listState) { wanted.collect { listState.goTo(it) } }
    when (songs.shows(isReading)) {
        ListShows.LOADING -> LoadingRows(colors, padding)
        ListShows.TROUBLE -> Trouble(R.string.library_error_loading_songs, songs, colors, padding)
        ListShows.NOTHING -> LibraryNothing(tab, storageFilter, colors, padding)
        ListShows.ITEMS -> Refreshable(refreshing, onRefresh, colors) {
            val stagger = rememberFirstAppearanceStagger(hasContent = true)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding.rows,
                verticalArrangement = Arrangement.spacedBy(SongRowGap),
            ) {
                items(count = songs.itemCount, key = { songs.peek(it)?.id ?: it }, contentType = { "song" }) { index ->
                    val song = songs[index]
                    val place = rememberStaggerIn(stagger, index)
                    if (song == null) EmptyRow(colors, place)
                    else ListSongRow(song, playback, choice.of(song.id), choice.numberOf(song.id), colors, tools, place)
                }
            }
            PageScrollBar(listState, colors, scrollBarPlace(padding), label = remember(songs, order) { { songFastScrollLabel(songs.peek(it), order) } })
        }
    }
    AskBlocked(tools, colors)
}

package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.MusicFolder
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.data.model.StorageFilter
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.PlaylistArtCollage
import com.theveloper.pixelplay.presentation.components.newlook.AskBlocked
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.newlook.ListSongRow
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageRow
import com.theveloper.pixelplay.presentation.components.newlook.PageScrollBar
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverShape
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverSize
import com.theveloper.pixelplay.presentation.components.newlook.RowPicture
import com.theveloper.pixelplay.presentation.components.newlook.SongListTools
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.components.newlook.countText
import com.theveloper.pixelplay.presentation.components.newlook.goTo
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.components.subcomps.Breadcrumbs

/**
 * The folders of the phone: one inside the other with the songs in them, or all of them at once, each to
 * be opened like a playlist.
 *
 * @param openFolder the folder that is open, null for the first level.
 * @param asPlaylists all folders at once.
 * @param rootPath where the first level is, and [rootName] what that is called.
 * @param wantedSong a song to go to as soon as its folder is open.
 */
@Composable
internal fun LibraryFolders(
    folders: List<MusicFolder>,
    openFolder: MusicFolder?,
    asPlaylists: Boolean,
    rootPath: String,
    rootName: String,
    isReading: Boolean,
    order: SortOption,
    playback: State<PlaybackRowState>,
    choice: Choice<String>,
    tools: SongListTools,
    onOpen: (String) -> Unit,
    onOpenAsPlaylist: (MusicFolder) -> Unit,
    onUp: () -> Unit,
    colors: PageColors,
    padding: LibraryPadding,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    wantedSong: String?,
    onFoundSong: () -> Unit,
) {
    AnimatedContent(
        targetState = asPlaylists to openFolder?.path,
        label = "folder",
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            val side = if (goesDeeper(initialState.second, targetState.second)) 1 else -1
            (slideInHorizontally { it * side } + fadeIn()) togetherWith (slideOutHorizontally { -it * side } + fadeOut())
        },
    ) { (all, path) ->
        // The one that slides out keeps what it showed.
        val kept = remember { arrayOf<MusicFolder?>(null) }
        if (openFolder?.path == path) kept[0] = openFolder
        val folder = kept[0]
        val shown = remember(folder, folders, all, order) {
            when {
                folder != null -> folder.subFolders
                all -> allFolders(folders)
                else -> folders
            }.inOrder(order)
        }
        val songs = remember(folder, order) { folder?.songs.orEmpty().inFolderOrder(order) }
        val listState = rememberAppListState()
        BeginAtTop(order.storageKey, null) { listState.scrollToItem(0) }
        LaunchedEffect(wantedSong, songs) {
            val at = songs.indexOfFirst { it.id == wantedSong }
            if (wantedSong == null || at < 0) return@LaunchedEffect
            listState.goTo(shown.size + at + if (all) 0 else 1)
            onFoundSong()
        }
        if (shown.isEmpty() && songs.isEmpty() && path == null) {
            if (isReading) LoadingRows(colors, padding) else LibraryNothing(LibraryTabId.FOLDERS, StorageFilter.OFFLINE, colors, padding)
            return@AnimatedContent
        }
        Refreshable(refreshing, onRefresh, colors) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding.rows,
                verticalArrangement = Arrangement.spacedBy(SongRowGap),
            ) {
                if (folder != null && !all) item(key = "way", contentType = "way") {
                    PageTheme(colors) {
                        Box(Modifier.padding(start = 6.dp, bottom = 8.dp)) {
                            Breadcrumbs(folder, rootPath, rootName, onFolderClick = onOpen, onNavigateBack = onUp)
                        }
                    }
                }
                items(shown, key = { it.path }, contentType = { "folder" }) { item ->
                    PageRow(
                        title = item.name,
                        second = countText(R.plurals.library_count_songs, item.totalSongCount),
                        colors = colors,
                        onClick = { if (all) onOpenAsPlaylist(item) else onOpen(item.path) },
                    ) {
                        if (all) PageTheme(colors) { PlaylistArtCollage(remember(item) { item.firstSongs(4) }, Modifier.size(RowCoverSize)) }
                        else RowPicture(null, R.drawable.symbol_folder_filled_24, RowCoverSize, RowCoverShape, colors)
                    }
                }
                items(songs, key = { it.id }, contentType = { "song" }) { song ->
                    ListSongRow(song, playback, choice.of(song.id), choice.numberOf(song.id), colors, tools)
                }
            }
            PageScrollBar(listState, colors, scrollBarPlace(padding))
        }
    }
    AskBlocked(tools, colors)
}

/** Whether the way from one folder to another leads further in. Null is the first level. */
internal fun goesDeeper(from: String?, to: String?): Boolean = when {
    from == to || from == null -> true
    to == null -> false
    else -> !isInside(from, to)
}

/** These are paths of the phone, also when the tests run on Windows. */
private fun isInside(path: String, folder: String): Boolean {
    val inner = path.trimEnd('/')
    val outer = folder.trimEnd('/')
    return inner != outer && inner.startsWith("$outer/")
}

private fun allFolders(folders: List<MusicFolder>): List<MusicFolder> =
    folders.flatMap { folder -> (if (folder.songs.isEmpty()) emptyList() else listOf(folder)) + allFolders(folder.subFolders) }

private fun MusicFolder.firstSongs(count: Int): List<Song> {
    val found = songs.take(count).toMutableList()
    for (folder in subFolders) {
        if (found.size >= count) break
        found += folder.firstSongs(count - found.size)
    }
    return found
}

private fun List<MusicFolder>.inOrder(order: SortOption): List<MusicFolder> {
    val byName = compareBy<MusicFolder> { it.name.lowercase() }.thenBy { it.path }
    return sortedWith(
        when (order) {
            SortOption.FolderNameZA -> compareByDescending<MusicFolder> { it.name.lowercase() }.thenBy { it.path }
            SortOption.FolderSongCountAsc -> compareBy<MusicFolder> { it.totalSongCount }.then(byName)
            SortOption.FolderSongCountDesc -> compareByDescending<MusicFolder> { it.totalSongCount }.then(byName)
            SortOption.FolderSubdirCountAsc -> compareBy<MusicFolder> { it.totalSubFolderCount }.then(byName)
            SortOption.FolderSubdirCountDesc -> compareByDescending<MusicFolder> { it.totalSubFolderCount }.then(byName)
            else -> byName
        }
    )
}

/** The songs inside a folder only follow the name of the order. */
internal fun List<Song>.inFolderOrder(order: SortOption): List<Song> {
    val rest = compareBy<Song> { it.artist.lowercase() }.thenBy { it.id }
    val byTitle = if (order == SortOption.FolderNameZA) compareByDescending<Song> { it.title.lowercase() }
    else compareBy { it.title.lowercase() }
    return sortedWith(byTitle.then(rest))
}

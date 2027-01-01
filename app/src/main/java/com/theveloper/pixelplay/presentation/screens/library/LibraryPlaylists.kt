package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.foundation.gestures.detectTapGestures
import android.util.LruCache
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.data.model.StorageFilter
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.components.PlaylistCover
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.newlook.ChosenMark
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageRow
import com.theveloper.pixelplay.presentation.components.newlook.PageScrollBar
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.PictureTile
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverShape
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverSize
import com.theveloper.pixelplay.presentation.components.newlook.RowPicture
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.components.newlook.TileGap
import com.theveloper.pixelplay.presentation.components.newlook.countText
import com.theveloper.pixelplay.presentation.components.newlook.emptyPlace
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverBox
import com.theveloper.pixelplay.presentation.components.newlook.rememberSwitchShare
import com.theveloper.pixelplay.presentation.components.playlistFastScrollLabel
import com.theveloper.pixelplay.presentation.components.rememberAppGridState
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.screens.getIconByName
import com.theveloper.pixelplay.ui.theme.CoverBox
import com.theveloper.pixelplay.utils.resolvePlaylistCoverContentColor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** The liked songs among the playlists. */
@Immutable
internal class LikedTile(val count: Int, val coverUri: String?)

private const val LIKED = "liked songs"

/** The liked song's face is high up in its picture; other covers are cut a little above their middle. */
private const val LIKED_BIAS = -0.56f

/**
 * The playlists as tiles, each in the colours of its own cover, with the liked songs large over them; or
 * as a list, where they can be put in order by their handles.
 *
 * @param liked null when the user has no such tab to go to.
 * @param songsOf songs by their ids, for the covers.
 * @param onOpen gets the picture too that stands for the playlist here.
 */
@Composable
internal fun LibraryPlaylists(
    playlists: List<Playlist>,
    liked: LikedTile?,
    list: Boolean,
    isReading: Boolean,
    order: SortOption,
    style: AlbumArtPaletteStyle,
    songsOf: (List<String>) -> Flow<List<Song>>,
    choice: Choice<String>,
    onOpen: (Playlist, picture: String?) -> Unit,
    onOpenLiked: () -> Unit,
    onChoose: (Playlist) -> Unit,
    onOrder: (List<String>) -> Unit,
    colors: PageColors,
    padding: LibraryPadding,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    when {
        playlists.isEmpty() && isReading -> LoadingRows(colors, padding)
        playlists.isEmpty() && liked == null -> LibraryNothing(LibraryTabId.PLAYLISTS, StorageFilter.ALL, colors, padding)
        else -> Refreshable(refreshing, onRefresh, colors) {
            if (list) PlaylistRows(playlists, liked, order, songsOf, choice, onOpen, onOpenLiked, onChoose, onOrder, colors, padding)
            else PlaylistTiles(playlists, liked, order, style, songsOf, choice, onOpen, onOpenLiked, onChoose, colors, padding)
        }
    }
}

@Composable
private fun BoxScope.PlaylistTiles(
    playlists: List<Playlist>,
    liked: LikedTile?,
    order: SortOption,
    style: AlbumArtPaletteStyle,
    songsOf: (List<String>) -> Flow<List<Song>>,
    choice: Choice<String>,
    onOpen: (Playlist, picture: String?) -> Unit,
    onOpenLiked: () -> Unit,
    onChoose: (Playlist) -> Unit,
    colors: PageColors,
    padding: LibraryPadding,
) {
    val gridState = rememberAppGridState()
    BeginAtTop(order.storageKey, null) { gridState.scrollToItem(0) }
    ShowNewOnTop(liked != null, { gridState.firstVisibleItemIndex <= 1 && gridState.firstVisibleItemScrollOffset == 0 }) { gridState.scrollToItem(0) }
    val choose = stringResource(R.string.library_action_select)
    LazyVerticalGrid(
        columns = CoverColumns,
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = padding.tiles,
        horizontalArrangement = Arrangement.spacedBy(TileGap),
        verticalArrangement = Arrangement.spacedBy(TileGap),
    ) {
        if (liked != null) item(key = LIKED, span = { GridItemSpan(maxLineSpan) }, contentType = "liked") {
            PictureTile(
                name = stringResource(R.string.library_liked_songs),
                pictureUri = liked.coverUri,
                box = rememberCoverBox(liked.coverUri, style, colors.dark),
                colors = colors,
                onClick = { if (!choice.isActive) onOpenLiked() },
                big = true,
                bias = LIKED_BIAS,
                glyph = { ink -> Icon(painterResource(R.drawable.player_favorite_filled_24), tint = ink, contentDescription = null, modifier = Modifier.size(48.dp)) },
            )
        }
        items(playlists, key = { it.id }, contentType = { "playlist" }) { playlist ->
            val chosen = choice.of(playlist.id)
            val own = playlist.ownBox(colors)
            val shown = playlistPicture(playlist, songsOf)
            val picture = shown?.uri
            PictureTile(
                name = playlist.name,
                pictureUri = picture,
                box = own ?: rememberCoverBox(picture, style, colors.dark),
                colors = colors,
                onClick = { if (chosen != null) onChoose(playlist) else onOpen(playlist, picture) },
                onLongClick = { onChoose(playlist) },
                onLongClickLabel = choose,
                chosen = chosen,
                chosenNumber = choice.numberOf(playlist.id),
                glyph = { ink ->
                    // Empty while its first songs are still being read: a sign would only flash.
                    if (shown != null) PlaylistSign(playlist, ink)
                },
            )
        }
    }
    PageScrollBar(gridState, colors, scrollBarPlace(padding), label = remember(playlists, order, liked != null) {
        { playlistFastScrollLabel(playlists.getOrNull(if (liked == null) it else it - 1), order) }
    })
}

@Composable
private fun BoxScope.PlaylistRows(
    playlists: List<Playlist>,
    liked: LikedTile?,
    order: SortOption,
    songsOf: (List<String>) -> Flow<List<Song>>,
    choice: Choice<String>,
    onOpen: (Playlist, picture: String?) -> Unit,
    onOpenLiked: () -> Unit,
    onChoose: (Playlist) -> Unit,
    onOrder: (List<String>) -> Unit,
    colors: PageColors,
    padding: LibraryPadding,
) {
    val listState = rememberAppListState()
    // The first drag makes the user's own order out of any other one. That is no reason to jump to the top.
    var ordered by remember { mutableStateOf(false) }
    BeginAtTop(order.storageKey, null) { if (ordered) ordered = false else listState.scrollToItem(0) }
    ShowNewOnTop(liked != null, { listState.firstVisibleItemIndex <= 1 && listState.firstVisibleItemScrollOffset == 0 }) { listState.scrollToItem(0) }
    // The rows move under the finger; what the app keeps is told once, when it lets go.
    var rows by remember { mutableStateOf(playlists) }
    var moved by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    fun move(id: Any?, to: Int): Boolean {
        val from = rows.indexOfFirst { it.id == id }
        if (from < 0 || to !in rows.indices || from == to) return false
        rows = rows.toMutableList().apply { add(to, removeAt(from)) }
        return true
    }
    val reorder = rememberReorderableLazyListState(listState) { carried, over ->
        // By id: the places of the list may be a frame behind.
        if (move(carried.key, rows.indexOfFirst { it.id == over.key })) {
            moved = true
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }
    LaunchedEffect(reorder.isAnyItemDragging, playlists) {
        if (reorder.isAnyItemDragging) return@LaunchedEffect
        if (moved) {
            moved = false
            ordered = order != SortOption.PlaylistCustomOrder
            onOrder(rows.map { it.id })
        } else {
            rows = playlists
        }
    }
    val choose = stringResource(R.string.library_action_select)
    val up = stringResource(R.string.queue_cd_move_up)
    val down = stringResource(R.string.queue_cd_move_down)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = padding.rows,
        verticalArrangement = Arrangement.spacedBy(SongRowGap),
    ) {
        if (liked != null) item(key = LIKED, contentType = "liked") {
            PageRow(
                title = stringResource(R.string.library_liked_songs),
                second = countText(R.plurals.library_count_songs, liked.count),
                colors = colors,
                onClick = { if (!choice.isActive) onOpenLiked() },
            ) {
                RowPicture(liked.coverUri, R.drawable.player_favorite_filled_24, RowCoverSize, RowCoverShape, colors)
            }
        }
        items(rows, key = { it.id }, contentType = { "playlist" }) { playlist ->
            val chosen = choice.of(playlist.id)
            val shown = playlistPicture(playlist, songsOf)
            val picture = shown?.uri
            ReorderableItem(reorder, key = playlist.id, enabled = chosen == null) { carried ->
                PageRow(
                    title = playlist.name,
                    second = countText(R.plurals.library_count_songs, playlist.songIds.size),
                    colors = colors,
                    onClick = { if (chosen != null) onChoose(playlist) else onOpen(playlist, picture) },
                    onLongClick = { onChoose(playlist) },
                    onLongClickLabel = choose,
                    lift = rememberSwitchShare(carried),
                    chosen = chosen,
                    end = if (chosen != null) null else {
                        { ink ->
                            PlaylistOrigin(playlist, ink)
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .draggableHandle()
                                    // A tap that was meant to drag must not open the playlist.
                                    .pointerInput(Unit) { detectTapGestures { } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(painterResource(R.drawable.symbol_drag_handle_24), tint = ink, contentDescription = null)
                            }
                        }
                    },
                    modifier = Modifier.semantics {
                        // What the handle does, for whoever cannot drag.
                        if (chosen == null) customActions = listOf(up to -1, down to 1).map { (name, step) ->
                            CustomAccessibilityAction(name) {
                                move(playlist.id, rows.indexOfFirst { it.id == playlist.id } + step).also { if (it) onOrder(rows.map { row -> row.id }) }
                            }
                        }
                    },
                ) {
                    Box(Modifier.size(RowCoverSize)) {
                        if (shown != null) PlaylistPicture(playlist, picture, colors)
                        else Box(Modifier.fillMaxSize().emptyPlace(RowCoverShape, colors))
                        if (chosen != null) ChosenMark(chosen, choice.numberOf(playlist.id), RowCoverShape, colors)
                    }
                }
            }
        }
    }
    PageScrollBar(listState, colors, scrollBarPlace(padding), label = remember(playlists, order, liked != null) {
        { playlistFastScrollLabel(rows.getOrNull(if (liked == null) it else it - 1), order) }
    })
}

/** The first liked song brings a tile over all others. A list that stands at its top would hold on to the one that was first until then. */
@Composable
private fun ShowNewOnTop(isThere: Boolean, isAtTop: () -> Boolean, toTop: suspend () -> Unit) {
    var was by remember { mutableStateOf(isThere) }
    LaunchedEffect(isThere) {
        if (isThere && !was && isAtTop()) toTop()
        was = isThere
    }
}

/** Where a playlist comes from, when it was not made by hand. */
@Composable
private fun PlaylistOrigin(playlist: Playlist, ink: ColorProducer) {
    val (icon, name) = when {
        playlist.isAiGenerated -> R.drawable.gemini_ai to "AI"
        playlist.source == "SPOTIFY" -> R.drawable.symbol_album_24 to "Spotify"
        else -> return
    }
    Icon(painterResource(icon), tint = ink, contentDescription = name, modifier = Modifier.padding(start = 4.dp).size(18.dp))
}

/** A playlist whose owner picked a colour and a sign for it. */
private fun Playlist.ownBox(colors: PageColors): CoverBox? {
    val color = coverColorArgb ?: return null
    if (coverImageUri != null) return null
    return CoverBox(fill = Color(color), ink = resolvePlaylistCoverContentColor(color, colors.target))
}

/** The picture of a playlist in the list: the cover its owner made, in the shape it was given, else its first song's. */
@Composable
internal fun PlaylistPicture(playlist: Playlist, picture: String?, colors: PageColors) {
    if (playlist.coverImageUri != null || playlist.coverColorArgb != null) {
        PageTheme(colors) { PlaylistCover(playlist, emptyList(), size = RowCoverSize) }
    } else {
        RowPicture(picture, R.drawable.player_queue_music_24, RowCoverSize, RowCoverShape, colors)
    }
}

private fun List<Song>.firstCover(): String? = firstNotNullOfOrNull { song -> song.albumArtUriString?.takeIf { it.isNotBlank() } }

@Composable
private fun PlaylistSign(playlist: Playlist, ink: ColorProducer) {
    val own = if (playlist.coverColorArgb == null) null else getIconByName(playlist.coverIconName)
    val modifier = Modifier.size(40.dp)
    if (own != null) Icon(rememberVectorPainter(own), tint = ink, contentDescription = null, modifier = modifier)
    else Icon(painterResource(R.drawable.player_queue_music_24), tint = ink, contentDescription = null, modifier = modifier)
}

/** The picture that stands for a playlist, or that it has none. */
@Immutable
internal data class PlaylistFace(val uri: String?)

/**
 * The faces of the playlists that were on screen last. Reading one takes a moment, and in that moment a
 * tile that scrolls in or comes back would stand there without its picture and in another colour.
 */
internal object PlaylistFaces {
    private val faces = LruCache<String, PlaylistFace>(300)

    fun of(playlistId: String): PlaylistFace? = faces.get(playlistId)
    fun put(playlistId: String, face: PlaylistFace) {
        faces.put(playlistId, face)
    }
}

/** The cover its owner gave it, or the one of its first songs. Null while these are being read for the first time. */
@Composable
internal fun playlistPicture(playlist: Playlist, songsOf: (List<String>) -> Flow<List<Song>>): PlaylistFace? {
    val ids = remember(playlist.songIds) { playlist.songIds.take(4) }
    if (playlist.coverImageUri != null || playlist.coverColorArgb != null || ids.isEmpty()) return PlaylistFace(playlist.coverImageUri)
    val faces = remember(playlist.id, ids, songsOf) {
        songsOf(ids).map { songs -> PlaylistFace(songs.firstCover()) }.distinctUntilChanged().onEach { PlaylistFaces.put(playlist.id, it) }
    }
    val face by faces.collectAsStateWithLifecycle(remember(playlist.id) { PlaylistFaces.of(playlist.id) })
    return face
}

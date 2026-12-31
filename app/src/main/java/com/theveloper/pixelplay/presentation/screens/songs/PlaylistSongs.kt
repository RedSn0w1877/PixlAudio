package com.theveloper.pixelplay.presentation.screens.songs

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.newlook.ListSongRow
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.RowButton
import com.theveloper.pixelplay.presentation.components.newlook.SongListTools
import com.theveloper.pixelplay.presentation.components.newlook.rememberSwitchShare
import com.theveloper.pixelplay.presentation.utils.LocalAppHapticsConfig
import com.theveloper.pixelplay.presentation.utils.performAppCompatHapticFeedback
import kotlinx.coroutines.flow.distinctUntilChanged
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState

/** What the end of a row in a playlist is for. */
internal enum class PlaylistTask { LISTEN, ORDER, REMOVE }

/**
 * The songs of a playlist while a finger carries one of them: the rows move at once, and [onOrder] is told
 * the new order once, when the finger lets go.
 */
@Stable
internal class PlaylistOrder(songs: List<Song>) {
    var songs by mutableStateOf(songs)
        private set
    private var moved = false
    internal var onOrder: (List<Song>) -> Unit = {}

    fun move(id: Any?, to: Int): Boolean {
        val from = songs.indexOfFirst { it.id == id }
        if (from < 0 || to !in songs.indices || from == to) return false
        songs = songs.toMutableList().apply { add(to, removeAt(from)) }
        moved = true
        return true
    }

    /** One place up or down, without a finger. */
    fun step(id: String, by: Int): Boolean = move(id, songs.indexOfFirst { it.id == id } + by).also { if (it) release() }

    fun release() {
        if (!moved) return
        moved = false
        onOrder(songs)
    }

    /** The app has another list now. While one is being changed here it has to wait. */
    fun follow(songs: List<Song>) {
        if (!moved) this.songs = songs
    }
}

@Composable
internal fun rememberPlaylistOrder(playlistId: String?, songs: List<Song>, onOrder: (List<Song>) -> Unit): PlaylistOrder {
    val order = remember(playlistId) { PlaylistOrder(songs) }
    order.onOrder = onOrder
    // During composition: a frame with the songs of before would show the empty list of a playlist that has some.
    remember(order, songs) { order.follow(songs) }
    return order
}

@Composable
internal fun rememberPlaylistReorder(order: PlaylistOrder, listState: LazyListState, bottom: Dp): ReorderableLazyListState {
    val reorder = rememberReorderableLazyListState(listState, scrollThresholdPadding = PaddingValues(bottom = bottom)) { carried, over ->
        // By id: the places of the list may be a frame behind, and its first one is no song.
        order.move(carried.key, order.songs.indexOfFirst { it.id == over.key })
    }
    LaunchedEffect(reorder, order) {
        snapshotFlow { reorder.isAnyItemDragging }.distinctUntilChanged().collect { if (!it) order.release() }
    }
    return reorder
}

/**
 * @param songs what is shown: all of them, or what was found.
 * @param onRemove takes a song out of the playlist.
 */
internal fun LazyListScope.playlistSongs(
    songs: List<Song>,
    order: PlaylistOrder,
    reorder: ReorderableLazyListState,
    task: PlaylistTask,
    playback: State<PlaybackRowState>,
    choice: Choice<String>,
    tools: SongListTools,
    onRemove: (Song) -> Unit,
    colors: PageColors,
) {
    items(songs, key = { it.id }, contentType = { "song" }) { song ->
        PlaylistSongRow(song, order, reorder, task, playback, choice.of(song.id), choice.numberOf(song.id), tools, onRemove, colors)
    }
}

@Composable
private fun LazyItemScope.PlaylistSongRow(
    song: Song,
    order: PlaylistOrder,
    reorder: ReorderableLazyListState,
    task: PlaylistTask,
    playback: State<PlaybackRowState>,
    chosen: Boolean?,
    number: Int?,
    tools: SongListTools,
    onRemove: (Song) -> Unit,
    colors: PageColors,
) {
    ReorderableItem(reorder, key = song.id, enabled = task == PlaylistTask.ORDER) { carried ->
        val instead: (@Composable (ColorProducer) -> Unit)? = when (task) {
            PlaylistTask.LISTEN -> null
            PlaylistTask.REMOVE -> { ink ->
                RowButton(R.drawable.symbol_remove_circle_24, stringResource(R.string.queue_cd_remove_from_playlist), ink) { onRemove(song) }
            }
            PlaylistTask.ORDER -> { ink ->
                val view = LocalView.current
                val haptics = LocalAppHapticsConfig.current
                Box(
                    Modifier
                        .size(48.dp)
                        .draggableHandle(
                            onDragStarted = { performAppCompatHapticFeedback(view, haptics, HapticFeedbackConstantsCompat.GESTURE_START) },
                            onDragStopped = { performAppCompatHapticFeedback(view, haptics, HapticFeedbackConstantsCompat.GESTURE_END) },
                        )
                        // A tap that was meant to drag must not play the song.
                        .pointerInput(Unit) { detectTapGestures { } },
                    contentAlignment = Alignment.Center,
                ) {
                    // Silent for TalkBack: the row itself offers "Move up" and "Move down".
                    Icon(painterResource(R.drawable.symbol_drag_handle_24), tint = ink, contentDescription = null)
                }
            }
        }
        ListSongRow(
            song = song,
            playback = playback,
            chosen = chosen,
            number = number,
            colors = colors,
            tools = tools,
            lift = rememberSwitchShare(carried),
            instead = instead,
            modifier = if (task == PlaylistTask.ORDER) Modifier.steps(song, order) else Modifier,
        )
    }
}

/** What the handle does, for whoever cannot drag. */
@Composable
private fun Modifier.steps(song: Song, order: PlaylistOrder): Modifier {
    val up = stringResource(R.string.queue_cd_move_up)
    val down = stringResource(R.string.queue_cd_move_down)
    return semantics {
        customActions = listOf(
            CustomAccessibilityAction(up) { order.step(song.id, -1) },
            CustomAccessibilityAction(down) { order.step(song.id, +1) },
        )
    }
}

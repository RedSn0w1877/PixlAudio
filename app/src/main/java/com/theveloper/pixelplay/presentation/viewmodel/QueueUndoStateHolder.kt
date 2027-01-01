package com.theveloper.pixelplay.presentation.viewmodel

import androidx.compose.runtime.Immutable
import androidx.media3.session.MediaController
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.utils.MediaItemBuilder
import dagger.hilt.android.scopes.ViewModelScoped
import javax.inject.Inject
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One place in the queue. The same song can be in it twice, so the id alone is not enough. */
@Immutable
data class QueueSpot(
    /** Where it was seen, -1 when that is not known: then the first one with the id is meant. */
    val index: Int,
    val songId: String,
)

/** A song that was taken out of the queue, and where it was. */
@Immutable
data class RemovedQueueSong(val song: Song, val index: Int)

@ViewModelScoped
class QueueUndoStateHolder @Inject constructor() {
    private var queueItemUndoTimerJob: Job? = null

    /** Takes [spots] out of the queue and offers to bring them back, all at once, for a few seconds. */
    fun removeFromQueue(
        scope: CoroutineScope,
        mediaController: MediaController?,
        spots: List<QueueSpot>,
        getUiState: () -> PlayerUiState,
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
    ) {
        val controller = mediaController ?: return
        val queue = getUiState().currentPlaybackQueue

        // The places are looked up in the CONTROLLER, so the right items go even when the UI state is
        // slightly out of sync with the player.
        val taken = HashSet<Int>()
        val removed = ArrayList<RemovedQueueSong>(spots.size)
        for (spot in spots) {
            val index = controller.indexOf(spot, taken)
            if (index < 0) continue
            val song = queue.getOrNull(index)?.takeIf { it.id == spot.songId } ?: queue.find { it.id == spot.songId } ?: continue
            taken += index
            removed += RemovedQueueSong(song, index)
        }
        if (removed.isEmpty()) return
        removed.sortBy { it.index }

        // From the end, so the places before stay right.
        for (run in removed.runs().asReversed()) controller.removeMediaItems(run.first().index, run.last().index + 1)

        updateUiState { it.copy(showQueueItemUndoBar = true, removedQueueSongs = removed.toImmutableList()) }

        queueItemUndoTimerJob?.cancel()
        queueItemUndoTimerJob = scope.launch {
            delay(4000L)
            if (getUiState().showQueueItemUndoBar) updateUiState(::withoutUndo)
        }
    }

    /** Neighbours belong together: each call is a message to the player, and with one per song it would get thousands. */
    private fun List<RemovedQueueSong>.runs(): List<List<RemovedQueueSong>> = buildList {
        var from = 0
        for (i in 1..this@runs.size) {
            if (i < this@runs.size && this@runs[i].index == this@runs[i - 1].index + 1) continue
            add(this@runs.subList(from, i))
            from = i
        }
    }

    private fun MediaController.indexOf(spot: QueueSpot, taken: Set<Int>): Int {
        if (spot.index in 0 until mediaItemCount && spot.index !in taken && getMediaItemAt(spot.index).mediaId == spot.songId) return spot.index
        return (0 until mediaItemCount).firstOrNull { it !in taken && getMediaItemAt(it).mediaId == spot.songId } ?: -1
    }

    fun undoRemoveSongFromQueue(
        mediaController: MediaController?,
        getUiState: () -> PlayerUiState,
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
    ) {
        val removed = getUiState().removedQueueSongs
        if (removed.isEmpty()) return

        // Lowest place first: then each one lands exactly where it was.
        mediaController?.let { controller ->
            for (run in removed.runs()) {
                controller.addMediaItems(run.first().index.coerceAtMost(controller.mediaItemCount), run.map { MediaItemBuilder.build(it.song) })
            }
        }

        hideQueueItemUndoBar(updateUiState)
    }

    fun hideQueueItemUndoBar(
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
    ) {
        queueItemUndoTimerJob?.cancel()
        updateUiState(::withoutUndo)
    }

    private fun withoutUndo(state: PlayerUiState): PlayerUiState =
        state.copy(showQueueItemUndoBar = false, removedQueueSongs = persistentListOf())

    fun onCleared() {
        queueItemUndoTimerJob?.cancel()
    }
}

package com.theveloper.pixelplay.presentation.components.queue

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.viewmodel.QueueSpot
import com.theveloper.pixelplay.presentation.viewmodel.QueueWhy

/** Everything the queue can be asked to do. An index is a place in the player's queue, played songs included. */
@Immutable
internal class QueueActions(
    val onClose: () -> Unit,
    val onPlay: (Song, Int) -> Unit,
    /** The playing song was tapped: the card has no buttons, so this pauses it or goes on. */
    val onPlayingTap: (Song, Int) -> Unit,
    /** The song's own menu. */
    val onOptions: (Song) -> Unit,
    val onRemove: (Song, QueueSpot) -> Unit,
    val onMove: (from: Int, to: Int) -> Unit,
    /** The line under a suggestion was tapped. */
    val onWhy: (Song, QueueWhy) -> Unit,
    /** A song of a blocked artist is to play all the same. */
    val onPlayBlocked: (Song, Int) -> Unit,
    val onShuffle: () -> Unit,
    val onRepeat: () -> Unit,
    val onTimer: () -> Unit,
    val onSave: () -> Unit,
    val onClear: () -> Unit,
    val onRemoveChosen: () -> Unit,
    val onMoreForChosen: () -> Unit,
)

/** One object for good that always does what [latest] does, so new lambdas never compose a row again. */
@Composable
internal fun rememberQueueActions(latest: QueueActions): QueueActions {
    val now by rememberUpdatedState(latest)
    return remember {
        QueueActions(
            onClose = { now.onClose() },
            onPlay = { song, index -> now.onPlay(song, index) },
            onPlayingTap = { song, index -> now.onPlayingTap(song, index) },
            onOptions = { now.onOptions(it) },
            onRemove = { song, spot -> now.onRemove(song, spot) },
            onMove = { from, to -> now.onMove(from, to) },
            onWhy = { song, why -> now.onWhy(song, why) },
            onPlayBlocked = { song, index -> now.onPlayBlocked(song, index) },
            onShuffle = { now.onShuffle() },
            onRepeat = { now.onRepeat() },
            onTimer = { now.onTimer() },
            onSave = { now.onSave() },
            onClear = { now.onClear() },
            onRemoveChosen = { now.onRemoveChosen() },
            onMoreForChosen = { now.onMoreForChosen() },
        )
    }
}

package com.theveloper.pixelplay.presentation.components.queue

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.EditMultipleSongsSheet
import com.theveloper.pixelplay.presentation.components.MultiSelectionBottomSheet
import com.theveloper.pixelplay.presentation.components.PlaylistBottomSheet
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel

private enum class ChosenStep { MENU, PLAYLIST, EDIT }

/**
 * What the app can do with several songs, for the ones chosen in the queue: the same sheet as in the
 * library and in search, and from there the playlist picker and the editor.
 *
 * @param onDismiss the sheet is closed, the songs stay chosen.
 * @param onDone something was done with them.
 */
@Composable
internal fun QueueChosenSheet(songs: List<Song>, viewModel: PlayerViewModel, onDismiss: () -> Unit, onDone: () -> Unit) {
    var step by remember { mutableStateOf(ChosenStep.MENU) }
    val activity = LocalActivity.current
    when (step) {
        ChosenStep.MENU -> {
            val favorites by viewModel.favoriteSongIds.collectAsStateWithLifecycle()
            fun then(action: () -> Unit) = {
                action()
                onDone()
            }
            MultiSelectionBottomSheet(
                selectedSongs = songs,
                favoriteSongIds = favorites,
                // The sheet also calls this after every choice in it.
                onDismiss = { if (step == ChosenStep.MENU) onDismiss() },
                onPlayAll = then { viewModel.playSelectedSongs(songs) },
                onAddToQueue = then { viewModel.addSelectedToQueue(songs) },
                onPlayNext = then { viewModel.addSelectedAsNext(songs) },
                onAddToPlaylist = { step = ChosenStep.PLAYLIST },
                onToggleLikeAll = { like ->
                    if (like) viewModel.likeSelectedSongs(songs) else viewModel.unlikeSelectedSongs(songs)
                    onDone()
                },
                onShareAll = then { viewModel.shareSelectedAsZip(songs) },
                onDeleteAll = { _, onResult ->
                    activity?.let {
                        viewModel.deleteSelectedFromDevice(it, songs) {
                            onResult(true)
                            onDone()
                        }
                    }
                },
                onBatchEdit = { step = ChosenStep.EDIT },
            )
        }

        ChosenStep.PLAYLIST -> {
            val playlistViewModel: PlaylistViewModel = hiltViewModel()
            val playlists by playlistViewModel.uiState.collectAsStateWithLifecycle()
            PlaylistBottomSheet(
                playlistUiState = playlists,
                songs = songs,
                onDismiss = onDone,
                bottomBarHeight = 0.dp,
                playerViewModel = viewModel,
            )
        }

        ChosenStep.EDIT -> EditMultipleSongsSheet(
            visible = true,
            songs = songs,
            onDismiss = onDone,
            onSave = viewModel::saveBatchMetadata,
        )
    }
}

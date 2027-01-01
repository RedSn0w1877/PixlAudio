package com.theveloper.pixelplay.presentation.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.viewmodel.MixDetailViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel

/**
 * One made-for-you list (docs/brain-spec.md, 8.2): its songs with the line that says why each is here. The
 * brain plans these lists, so there is no mixing anew.
 */
@Composable
fun MixDetailScreen(
    playerViewModel: PlayerViewModel,
    navController: NavController,
    viewModel: MixDetailViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val hint = remember(viewModel) { PageHints.ofMix(viewModel.mixId) }
    fun play(song: Song) {
        viewModel.expectPlay()
        playerViewModel.showAndPlaySong(song, ui.songs, ui.title, isVoluntaryPlay = false)
    }
    MixPage(
        mix = Mix(ui.title.ifEmpty { hint?.name.orEmpty() }, ui.songs, ui.reasons, ui.novelIds, isReading = !ui.loaded, note = ui.note, coverHint = hint?.coverUri),
        onPlay = { ui.songs.firstOrNull()?.let(::play) },
        onShuffle = {
            viewModel.expectPlay()
            playerViewModel.playSongsShuffled(songsToPlay = ui.songs, queueName = ui.title, startAtZero = true)
        },
        onPlaySong = ::play,
        player = playerViewModel,
        playlists = playlistViewModel,
        nav = navController,
    )
}

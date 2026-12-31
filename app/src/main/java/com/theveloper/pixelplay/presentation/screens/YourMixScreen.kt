package com.theveloper.pixelplay.presentation.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel

/**
 * "Your Mix": the list the home page shows the beginning of, whole. Where there is none yet, the Daily Mix
 * stands in for it, and before that one a few songs of the library.
 */
@Composable
fun YourMixScreen(
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel,
    navController: NavController,
) {
    val queueName = stringResource(R.string.home_your_mix_shelf_title)
    val own by playerViewModel.yourMixSongs.collectAsStateWithLifecycle()
    val daily by playerViewModel.dailyMixSongs.collectAsStateWithLifecycle()
    val preview by playerViewModel.homeMixPreviewSongs.collectAsStateWithLifecycle()
    val reasons by playerViewModel.mixReasons.collectAsStateWithLifecycle()
    val newIds by playerViewModel.mixNovelSongIds.collectAsStateWithLifecycle()
    val remixing by playerViewModel.isRegeneratingYourMix.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { playerViewModel.onMixSurfaceOpened(full = true) }
    val isOnlyPreview = own.isEmpty() && daily.isEmpty()
    val songs = own.ifEmpty { daily.ifEmpty { preview } }

    fun play(song: Song) {
        playerViewModel.expectMixPlay(queueName, isYourMix = true)
        if (isOnlyPreview) playerViewModel.showAndPlaySongFromLibrary(song, queueName = queueName)
        else playerViewModel.showAndPlaySong(song, songs, queueName)
    }
    MixPage(
        mix = Mix(stringResource(R.string.home_your_mix_name), songs, reasons, newIds, isReading = songs.isEmpty()),
        onPlay = {
            songs.firstOrNull()?.let(::play)
            if (playerViewModel.stablePlayerState.value.isShuffleEnabled) playerViewModel.toggleShuffle()
        },
        onShuffle = {
            if (isOnlyPreview) {
                playerViewModel.shuffleAllSongs(queueName = queueName)
            } else {
                playerViewModel.expectMixPlay(queueName, isYourMix = true)
                playerViewModel.playSongsShuffled(songsToPlay = songs, queueName = queueName, startAtZero = true)
            }
        },
        onPlaySong = ::play,
        player = playerViewModel,
        playlists = playlistViewModel,
        nav = navController,
        onRemix = playerViewModel::regenerateYourMix,
        remixing = remixing,
    )
}

package com.theveloper.pixelplay.presentation.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.AiPlaylistSheet
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel

/** What Home and the lists of mixes call this one. */
internal const val DAILY_MIX_ID = "daily"

/** The Daily Mix, with a sheet in which the listener can say what they would like to hear instead. */
@Composable
fun DailyMixScreen(
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel,
    navController: NavController,
) {
    val name = stringResource(R.string.daily_mix_title)
    val songs by playerViewModel.dailyMixSongs.collectAsStateWithLifecycle()
    val reasons by playerViewModel.mixReasons.collectAsStateWithLifecycle()
    val newIds by playerViewModel.mixNovelSongIds.collectAsStateWithLifecycle()
    val canAsk by playerViewModel.hasActiveAiProviderApiKey.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { playerViewModel.onMixSurfaceOpened(full = true) }

    fun play(song: Song) {
        playerViewModel.expectMixPlay(name, isYourMix = false)
        playerViewModel.showAndPlaySong(song, songs, name, isVoluntaryPlay = false)
    }
    MixPage(
        mix = Mix(name, songs, reasons, newIds, isReading = songs.isEmpty(), coverHint = remember { PageHints.ofMix(DAILY_MIX_ID)?.coverUri }),
        onPlay = {
            playerViewModel.expectMixPlay(name, isYourMix = false)
            playerViewModel.playSongs(songs, songs.first(), name)
            if (playerViewModel.stablePlayerState.value.isShuffleEnabled) playerViewModel.toggleShuffle()
        },
        onShuffle = {
            playerViewModel.expectMixPlay(name, isYourMix = false)
            playerViewModel.playSongsShuffled(songsToPlay = songs, queueName = name, startAtZero = true)
        },
        onPlaySong = ::play,
        player = playerViewModel,
        playlists = playlistViewModel,
        nav = navController,
        onRemoved = { playerViewModel.removeFromDailyMix(it.id) },
        onRemix = playerViewModel::forceUpdateDailyMix,
        // Without an AI the button says why there is none.
        onAsk = { if (canAsk) playerViewModel.showAiPlaylistSheet() else playerViewModel.sendToast(playerViewModel.aiUnavailableMessage()) },
    )
    AskForMix(playerViewModel)
}

@Composable
private fun AskForMix(player: PlayerViewModel) {
    val open by player.showAiPlaylistSheet.collectAsStateWithLifecycle()
    if (!open) return
    val isMaking by player.isGeneratingAiPlaylist.collectAsStateWithLifecycle()
    val isDone by player.aiSuccess.collectAsStateWithLifecycle()
    val status by player.aiStatus.collectAsStateWithLifecycle()
    val error by player.aiError.collectAsStateWithLifecycle()
    AiPlaylistSheet(
        onDismiss = { player.dismissAiPlaylistSheet() },
        onGenerateClick = { prompt, minLength, maxLength -> player.generateAiPlaylist(prompt, minLength, maxLength, saveAsPlaylist = false) },
        isGenerating = isMaking,
        isSuccess = isDone,
        status = status,
        error = error,
        onRetry = { player.retryLastPlaylistGeneration() },
    )
}

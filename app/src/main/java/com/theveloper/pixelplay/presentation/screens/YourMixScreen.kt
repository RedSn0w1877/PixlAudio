package com.theveloper.pixelplay.presentation.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import kotlinx.collections.immutable.ImmutableList

/**
 * "Your Mix" as it is right now, and how it is played: the same from the top of Home and from its own page.
 *
 * @param isOnlyPreview there is no mix yet, only a few songs of the library.
 */
@Stable
internal class YourMix(
    val songs: ImmutableList<Song>,
    private val isOnlyPreview: Boolean,
    private val queueName: String,
    private val player: PlayerViewModel,
) {
    fun play(song: Song) {
        player.expectMixPlay(queueName, isYourMix = true)
        if (isOnlyPreview) player.showAndPlaySongFromLibrary(song, queueName = queueName)
        else player.showAndPlaySong(song, songs, queueName)
    }

    /** From the first song on, in the mix's own order. */
    fun playAll() {
        songs.firstOrNull()?.let(::play)
        if (player.stablePlayerState.value.isShuffleEnabled) player.toggleShuffle()
    }

    fun shuffle() {
        if (isOnlyPreview) {
            player.shuffleAllSongs(queueName = queueName)
        } else {
            player.expectMixPlay(queueName, isYourMix = true)
            player.playSongsShuffled(songsToPlay = songs, queueName = queueName, startAtZero = true)
        }
    }
}

/** Where there is no mix yet, the Daily Mix stands in for it, and before that one a few songs of the library. */
@Composable
internal fun rememberYourMix(player: PlayerViewModel): YourMix {
    val own by player.yourMixSongs.collectAsStateWithLifecycle()
    val daily by player.dailyMixSongs.collectAsStateWithLifecycle()
    val preview by player.homeMixPreviewSongs.collectAsStateWithLifecycle()
    // Not translated: the brain knows the queue by this name.
    val queueName = stringResource(R.string.home_your_mix_queue_name)
    return remember(own, daily, preview, queueName, player) {
        YourMix(own.ifEmpty { daily.ifEmpty { preview } }, isOnlyPreview = own.isEmpty() && daily.isEmpty(), queueName, player)
    }
}

/** Plays the mix as it is at this moment, from somewhere that does not show it. */
internal fun playYourMix(player: PlayerViewModel, queueName: String) =
    YourMix(player.yourMixSongs.value, isOnlyPreview = false, queueName, player).playAll()

/** What Home and the lists of mixes call this one. */
internal const val YOUR_MIX_ID = "your"

/** "Your Mix": the list the home page shows the beginning of, whole. */
@Composable
fun YourMixScreen(
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel,
    navController: NavController,
) {
    val yourMix = rememberYourMix(playerViewModel)
    val reasons by playerViewModel.mixReasons.collectAsStateWithLifecycle()
    val newIds by playerViewModel.mixNovelSongIds.collectAsStateWithLifecycle()
    val remixing by playerViewModel.isRegeneratingYourMix.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { playerViewModel.onMixSurfaceOpened(full = true) }

    MixPage(
        mix = Mix(
            stringResource(R.string.home_your_mix_name), yourMix.songs, reasons, newIds,
            isReading = yourMix.songs.isEmpty(), coverHint = remember { PageHints.ofMix(YOUR_MIX_ID)?.coverUri },
        ),
        onPlay = yourMix::playAll,
        onShuffle = yourMix::shuffle,
        onPlaySong = yourMix::play,
        player = playerViewModel,
        playlists = playlistViewModel,
        nav = navController,
        onRemix = playerViewModel::regenerateYourMix,
        remixing = remixing,
    )
}

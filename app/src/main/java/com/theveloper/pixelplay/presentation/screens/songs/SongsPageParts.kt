package com.theveloper.pixelplay.presentation.screens.songs

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.cache.SongCacheStateCache
import com.theveloper.pixelplay.data.database.SongCacheState
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.MiniPlayerBottomSpacer
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.newlook.countText
import com.theveloper.pixelplay.presentation.components.rememberPlaybackRowState
import com.theveloper.pixelplay.presentation.components.resolveNavBarOccupiedHeight
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What the app around a page of songs leaves to it. */
internal class SongsPageFrame(
    val insets: PaddingValues,
    /** The menu bar with the system bar. */
    val menuBar: Dp,
    /** The same and the mini player, when there is one. */
    val bars: Dp,
    val playback: State<PlaybackRowState>,
) {
    /** Always with a mini player: the cover must not shrink when the first song is played. */
    val mostBars: Dp get() = maxOf(bars, menuBar + MiniPlayerHeight + MiniPlayerBottomSpacer)
}

@Composable
internal fun rememberSongsPageFrame(player: PlayerViewModel): SongsPageFrame {
    val playback = rememberPlaybackRowState(player.stablePlayerState)
    val hasSong by remember(playback) { derivedStateOf { playback.value.hasCurrentSong } }
    val compact by player.navBarCompactMode.collectAsStateWithLifecycle()
    val menuBar = resolveNavBarOccupiedHeight(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(), compact)
    return SongsPageFrame(
        insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues(),
        menuBar = menuBar,
        bars = menuBar + if (hasSong) MiniPlayerHeight + MiniPlayerBottomSpacer else 0.dp,
        playback = playback,
    )
}

/** Choosing songs of [songs] with a long press. What is chosen belongs to the page: it begins and ends with nothing. */
@Composable
internal fun rememberChosenSongs(player: PlayerViewModel, songs: List<Song>, sheets: SongSheets): Pair<Choice<String>, SongsBar?> {
    val holder = player.multiSelectionStateHolder
    DisposableEffect(holder) {
        holder.clearSelection()
        onDispose { holder.clearSelection() }
    }
    val choosing by holder.isSelectionMode.collectAsStateWithLifecycle()
    val ids by holder.selectedSongIds.collectAsStateWithLifecycle()
    val choice = remember(choosing, ids) { Choice(choosing, ids, holder::getSelectionIndex) }
    val bar = remember(choosing, ids, songs) {
        if (!choosing) null
        else SongsBar.Choosing(ids.size, onAll = { holder.selectAll(songs) }, onMore = { sheets.chosen = true }, onStop = holder::clearSelection)
    }
    return choice to bar
}

/** "13 songs · 51 min". */
@Composable
internal fun songsLine(songs: List<Song>): String {
    val minutes = remember(songs) { ((songs.sumOf { it.duration.coerceAtLeast(0L) } + 30_000L) / 60_000L).toInt() }
    val count = countText(R.plurals.library_count_songs, songs.size)
    return when {
        minutes >= 60 -> "$count · ${stringResource(R.string.duration_hours_minutes_long, minutes / 60, minutes % 60)}"
        minutes > 0 -> "$count · ${stringResource(R.string.duration_minutes_long, minutes)}"
        else -> count
    }
}

/** How much of a list is on the phone. */
internal enum class OfflineState {
    /** Nothing of it can be downloaded: these are files of the phone. */
    NOTHING, NOT_YET, ON_THE_WAY, ALL;

    companion object {
        /** @param ids the songs that can be downloaded. */
        fun of(ids: List<String>, states: Map<String, Int>): OfflineState = when {
            ids.isEmpty() -> NOTHING
            ids.all { states[it] == SongCacheState.DOWNLOADED } -> ALL
            ids.any { states[it] == SongCacheState.DOWNLOADING } -> ON_THE_WAY
            else -> NOT_YET
        }
    }
}

/** Changes only when the answer for the whole list does, not with every song that arrives. */
@Composable
internal fun rememberOfflineState(songs: List<Song>): OfflineState {
    val ids = remember(songs) { songs.mapNotNull { song -> song.spotifyId?.takeIf { it.isNotBlank() } }.distinct() }
    val flow = remember(ids) { SongCacheStateCache.states.map { OfflineState.of(ids, it) }.distinctUntilChanged() }
    val state by flow.collectAsStateWithLifecycle(remember(ids) { OfflineState.of(ids, SongCacheStateCache.states.value) })
    return state
}

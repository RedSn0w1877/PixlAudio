package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.brain.BrainFeedback
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.cache.DownloadProgressCache
import com.theveloper.pixelplay.data.database.SongCacheState
import com.theveloper.pixelplay.data.cache.SongCacheStateCache
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonCard
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.CardRow
import com.theveloper.pixelplay.presentation.components.player.ListenEntry
import com.theveloper.pixelplay.presentation.utils.LocalBrainUi
import com.theveloper.pixelplay.ui.theme.LocalPixelPlayDarkTheme

/** What the menu of the player has beside what the menu of every song has. */
@Immutable
internal class PlayerMenu(
    val window: ButtonWindow,
    val shuffle: Boolean,
    val shuffleLocked: Boolean,
    val repeatMode: Int,
    val onShuffle: () -> Unit,
    val onRepeat: () -> Unit,
    /** How long the sleep timer still runs, null when it does not. It counts every second. */
    val timer: () -> String?,
    val onTimer: () -> Unit,
    /** Spatial audio, Sing and the others. */
    val listen: List<ListenEntry>,
    /** Everything there is to know about the song: genre, blocked artists, format, file. */
    val onInfo: () -> Unit,
    /** Something the menu has opened is still there, although the menu itself is gone. */
    val onLinger: (Boolean) -> Unit,
)

/** What can be done with any song, for its menu. A null is something this song cannot do. */
@Immutable
internal class SongMenuActions(
    val onAddToPlaylist: () -> Unit,
    /** Null when the library has no such album. */
    val onAlbum: (() -> Unit)?,
    val onArtist: () -> Unit,
    val onShare: () -> Unit,
    val onSongDrop: () -> Unit,
    val onPlayNext: () -> Unit,
    val onAddToQueue: () -> Unit,
    val onPlay: () -> Unit,
    val onLike: () -> Unit,
    val onDownload: (String) -> Unit,
    val onRemoveDownload: (String) -> Unit,
    val onTone: () -> Unit,
    val onEdit: (() -> Unit)?,
    val onDelete: () -> Unit,
    /** What the watch says about this song, and what a tap does; the first is null without a watch. */
    val watch: String?,
    val onSendToWatch: (() -> Unit)?,
)

/** The switched off half of the pair at the top: the card's own colour, lighter. In the dark less of it, or white letters would get lost on it. */
internal fun cardOff(card: Color, dark: Boolean): Color = lerp(card, Color.White, if (dark) 0.12f else 0.34f)

/**
 * The menu behind the player's three dots, as the card they become: shuffle and repeat with what they are
 * set to, and under them everything that can be done with the song. A tap does one thing and closes the
 * menu; the switches leave it open.
 *
 * @param more what stands at its end, with controls of its own.
 */
@Composable
internal fun PlayerMenuCard(song: Song, isFavorite: Boolean, menu: PlayerMenu, actions: SongMenuActions, more: @Composable () -> Unit = {}) {
    val window = menu.window
    ButtonCard(window, stringResource(R.string.player_cd_more_options)) {
        // A tap closes the menu into its button, except when the player itself goes away: then it fades.
        @Composable
        fun Row(@DrawableRes icon: Int, words: String, second: String? = null, leaves: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) =
            CardRow(icon, words, {
                window.close(fades = leaves)
                onClick()
            }, second, enabled)

        val off = cardOff(MaterialTheme.colorScheme.secondaryContainer, LocalPixelPlayDarkTheme.current)
        Box(Modifier.padding(bottom = 10.dp)) {
            PlayerMenuModes(
                isShuffleOn = menu.shuffle,
                shuffleLocked = menu.shuffleLocked,
                repeatMode = menu.repeatMode,
                onShuffle = menu.onShuffle,
                onRepeat = menu.onRepeat,
                off = off,
            )
        }
        val brain = LocalBrainUi.current
        Row(R.drawable.symbol_playlist_add_24, stringResource(R.string.song_info_cd_add_to_playlist), onClick = actions.onAddToPlaylist)
        TimerRow(menu)
        if (brain != null) Row(R.drawable.symbol_sensors_24, stringResource(R.string.brain_start_station)) { brain.startSongStation(song) }
        if (actions.onAlbum != null) Row(R.drawable.symbol_album_24, stringResource(R.string.player_menu_go_to_album), leaves = true, onClick = actions.onAlbum)
        Row(R.drawable.symbol_artist_24, stringResource(R.string.player_menu_go_to_artist), leaves = song.artists.size <= 1, onClick = actions.onArtist)
        Row(R.drawable.symbol_share_24, stringResource(R.string.common_share), onClick = actions.onShare)

        for (entry in menu.listen) {
            Row(entry.symbol, entry.title, second = entry.state ?: entry.supporting.takeIf { entry.isBusy }, leaves = entry.leaves, onClick = entry.onClick)
        }

        Row(R.drawable.symbol_play_next_24, stringResource(R.string.row_action_play_next), onClick = actions.onPlayNext)
        Row(R.drawable.player_queue_music_24, stringResource(R.string.row_action_add_to_queue), onClick = actions.onAddToQueue)
        Row(R.drawable.player_play_24, stringResource(R.string.song_info_cd_play), onClick = actions.onPlay)
        CardRow(
            icon = if (isFavorite) R.drawable.player_favorite_filled_24 else R.drawable.player_favorite_24,
            words = stringResource(if (isFavorite) R.string.song_info_cd_remove_from_favorites else R.string.song_info_cd_add_to_favorites),
            onClick = actions.onLike,
        )
        if (brain != null) {
            Row(R.drawable.symbol_thumb_up_24, stringResource(R.string.brain_more_like_this)) { brain.moreLikeThis(song) }
            Row(R.drawable.symbol_thumb_down_24, stringResource(R.string.brain_not_for_me)) { brain.notForMe(song) }
            val artist = remember(song.id) { BrainFeedback.artistOf(song) }
            if (artist.isNotEmpty()) {
                Row(R.drawable.symbol_sensors_24, stringResource(R.string.brain_start_artist_station)) { brain.startArtistStation(artist, emptyList()) }
            }
            Row(R.drawable.symbol_visibility_off_24, stringResource(R.string.brain_dont_count)) { brain.dontCount(song) }
        }
        song.spotifyId?.let { OfflineRow(it, actions) }
        Row(R.drawable.symbol_mobile_share_24, stringResource(R.string.songdrop_button), onClick = actions.onSongDrop)
        if (actions.watch != null) {
            Row(R.drawable.symbol_watch_arrow_down_24, actions.watch, enabled = actions.onSendToWatch != null) { actions.onSendToWatch?.invoke() }
        }
        Row(R.drawable.symbol_notifications_active_24, stringResource(R.string.song_info_set_sound_as_long), onClick = actions.onTone)
        if (actions.onEdit != null) Row(R.drawable.symbol_edit_24, stringResource(R.string.song_info_cd_edit_metadata), onClick = actions.onEdit)
        Row(R.drawable.symbol_info_24, stringResource(R.string.song_info_audio_format_label), onClick = menu.onInfo)
        Row(R.drawable.symbol_delete_24, stringResource(R.string.song_info_action_delete), onClick = actions.onDelete)
        CardInTheMenu(off, more)
    }
}

/**
 * A card with a fill of its own, in the colours of the menu. In those of the page behind, the page seemed to
 * shine through a hole in the menu, most of all while the window closes and cuts the card in two.
 */
@Composable
private fun CardInTheMenu(fill: Color, card: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.onSecondaryContainer
    val own = remember(scheme, fill) { scheme.copy(surfaceContainer = fill, onSurface = ink, onSurfaceVariant = ink, secondary = ink, error = ink) }
    MaterialTheme(colorScheme = own, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, content = card)
}

/** In a scope of its own, because of the seconds. */
@Composable
private fun TimerRow(menu: PlayerMenu) {
    val left = menu.timer()
    CardRow(
        icon = if (left == null) R.drawable.symbol_bedtime_24 else R.drawable.symbol_bedtime_filled_24,
        words = stringResource(R.string.queue_cd_sleep_timer_action),
        second = left,
        onClick = {
            menu.window.close()
            menu.onTimer()
        },
    )
}

/** Keeps the song on the phone, or not any more. The menu stays open, so that it can be seen how far that is. */
@Composable
private fun OfflineRow(spotifyId: String, actions: SongMenuActions) {
    val states by SongCacheStateCache.states.collectAsState()
    val reasons by SongCacheStateCache.failureReasons.collectAsState()
    val progress by DownloadProgressCache.progress.collectAsState()
    val state = states[spotifyId]
    CardRow(
        icon = when (state) {
            SongCacheState.DOWNLOADED -> R.drawable.symbol_download_done_24
            SongCacheState.DOWNLOADING -> R.drawable.symbol_downloading_24
            else -> R.drawable.symbol_download_24
        },
        words = stringResource(
            when (state) {
                SongCacheState.DOWNLOADED -> R.string.song_offline_action_remove
                SongCacheState.DOWNLOADING -> R.string.song_offline_action_downloading
                else -> R.string.song_offline_action_download
            }
        ),
        second = when (state) {
            SongCacheState.DOWNLOADED -> stringResource(R.string.song_offline_downloaded)
            SongCacheState.DOWNLOADING -> progress[spotifyId]?.let { "$it%" }
            SongCacheState.FAILED -> reasons[spotifyId] ?: stringResource(R.string.song_offline_failed)
            else -> null
        },
        enabled = state != SongCacheState.DOWNLOADING,
        onClick = { if (state == SongCacheState.DOWNLOADED) actions.onRemoveDownload(spotifyId) else actions.onDownload(spotifyId) },
    )
}

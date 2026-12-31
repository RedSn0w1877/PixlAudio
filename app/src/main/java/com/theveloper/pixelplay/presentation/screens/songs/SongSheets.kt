package com.theveloper.pixelplay.presentation.screens.songs

import android.app.Activity
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.AdaptiveModalBottomSheet
import com.theveloper.pixelplay.presentation.components.EditMultipleSongsSheet
import com.theveloper.pixelplay.presentation.components.MultiSelectionBottomSheet
import com.theveloper.pixelplay.presentation.components.PlaylistBottomSheet
import com.theveloper.pixelplay.presentation.components.SongInfoBottomSheet
import com.theveloper.pixelplay.presentation.components.newlook.PageHint
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.newlook.SheetRow
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateSafelyReplacing
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SongInfoBottomSheetViewModel
import java.net.URLEncoder

/** Which sheets about songs are open on a page. [SongSheetsHost] shows them. */
@Stable
internal class SongSheets(private val player: PlayerViewModel) {
    /** The menu of one song. */
    var menu by mutableStateOf(false)

    /** What can be done with the chosen songs. */
    var chosen by mutableStateOf(false)

    /** Several songs get the same album, artist or genre. */
    var editing by mutableStateOf(false)

    /** The songs that are to be put into a playlist; empty while nobody asks. */
    var forPlaylist by mutableStateOf<List<Song>>(emptyList())

    fun openMenu(song: Song) {
        player.selectSongForInfo(song)
        menu = true
    }
}

@Composable
internal fun rememberSongSheets(player: PlayerViewModel): SongSheets = remember(player) { SongSheets(player) }

/**
 * The menu of a song with all it leads to, the menu of the chosen songs, and the list of playlists to put
 * songs into. The same for every page with songs.
 *
 * @param onPlay "Play" in the menu of a song.
 * @param onRemoved the song was taken out of the list or deleted.
 * @param playlistId the playlist that is open, if one is.
 * @param info of the page, if it has one already.
 */
@Composable
internal fun SongSheetsHost(
    sheets: SongSheets,
    player: PlayerViewModel,
    playlists: PlaylistViewModel,
    nav: NavController,
    bottomBarHeight: Dp,
    onPlay: (Song) -> Unit = player::showAndPlaySong,
    onRemoved: (Song) -> Unit = {},
    playlistId: String? = null,
    info: SongInfoBottomSheetViewModel? = null,
) {
    val song by player.selectedSongForInfo.collectAsStateWithLifecycle()
    song?.takeIf { sheets.menu }?.let { SongMenu(it, sheets, player, nav, onPlay, onRemoved, info ?: hiltViewModel()) }
    if (sheets.chosen || sheets.editing) ChosenSongs(sheets, player)
    if (sheets.forPlaylist.isNotEmpty()) {
        val state by playlists.uiState.collectAsStateWithLifecycle()
        PlaylistBottomSheet(
            playlistUiState = state,
            songs = sheets.forPlaylist,
            onDismiss = { sheets.forPlaylist = emptyList() },
            bottomBarHeight = bottomBarHeight,
            playerViewModel = player,
            playlistViewModel = playlists,
            currentPlaylistId = playlistId,
        )
    }
}

@Composable
private fun SongMenu(
    song: Song,
    sheets: SongSheets,
    player: PlayerViewModel,
    nav: NavController,
    onPlay: (Song) -> Unit,
    onRemoved: (Song) -> Unit,
    info: SongInfoBottomSheetViewModel,
) {
    val favorites by player.favoriteSongIds.collectAsStateWithLifecycle()
    val addedToQueue = stringResource(R.string.library_toast_added_to_queue)
    val playingNext = stringResource(R.string.library_toast_playing_next)
    fun goTo(route: String, instead: String) {
        nav.navigateSafelyReplacing(route = route, patternToPop = instead)
        sheets.menu = false
    }
    SongInfoBottomSheet(
        song = song,
        isFavorite = song.id in favorites,
        onToggleFavorite = { player.toggleFavoriteSpecificSong(song) },
        onDismiss = { sheets.menu = false },
        onPlaySong = { onPlay(song) },
        onAddToQueue = {
            player.addSongToQueue(song)
            player.sendToast(addedToQueue)
        },
        onAddNextToQueue = {
            player.addSongNextToQueue(song)
            player.sendToast(playingNext)
        },
        onAddToPlayList = { sheets.forPlaylist = listOf(song) },
        onDeleteFromDevice = player::deleteFromDevice,
        onNavigateToAlbum = {
            PageHints.putAlbum(song.albumId.toString(), PageHint(song.album, song.albumArtUriString?.takeIf { it.isNotBlank() }))
            goTo(Screen.AlbumDetail.createRoute(song.albumId), Screen.AlbumDetail.route)
        },
        onNavigateToArtist = { goTo(Screen.ArtistDetail.createRoute(song.artistId), Screen.ArtistDetail.route) },
        onNavigateToArtistById = { goTo(Screen.ArtistDetail.createRoute(it), Screen.ArtistDetail.route) },
        onNavigateToGenre = {
            val genre = song.genre
            if (genre != null) goTo(Screen.GenreDetail.createRoute(URLEncoder.encode(genre, "UTF-8")), Screen.GenreDetail.route)
            else sheets.menu = false
        },
        onEditSong = { title, artist, album, albumArtist, composer, genre, lyrics, track, disc, trackGain, albumGain, cover ->
            player.editSongMetadata(song, title, artist, album, albumArtist, composer, genre, lyrics, track, disc, trackGain, albumGain, cover)
        },
        removeFromListTrigger = { onRemoved(song) },
        songInfoViewModel = info,
    )
}

@Composable
private fun ChosenSongs(sheets: SongSheets, player: PlayerViewModel) {
    val songs by player.multiSelectionStateHolder.selectedSongs.collectAsStateWithLifecycle()
    if (songs.isEmpty()) return
    val favorites by player.favoriteSongIds.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity
    fun close(action: () -> Unit) {
        action()
        sheets.chosen = false
    }
    if (sheets.chosen) MultiSelectionBottomSheet(
        selectedSongs = songs,
        favoriteSongIds = favorites,
        onDismiss = { sheets.chosen = false },
        onPlayAll = { close { player.playSelectedSongs(songs) } },
        onAddToQueue = { close { player.addSelectedToQueue(songs) } },
        onPlayNext = { close { player.addSelectedAsNext(songs) } },
        onAddToPlaylist = { close { sheets.forPlaylist = songs } },
        onToggleLikeAll = { like -> close { if (like) player.likeSelectedSongs(songs) else player.unlikeSelectedSongs(songs) } },
        onShareAll = { close { player.shareSelectedAsZip(songs) } },
        onDeleteAll = { _, onComplete ->
            if (activity != null) player.deleteSelectedFromDevice(activity, songs) { close { onComplete(true) } }
        },
        onBatchEdit = { close { sheets.editing = true } },
    )
    if (sheets.editing) EditMultipleSongsSheet(
        visible = true,
        songs = songs,
        onDismiss = { sheets.editing = false },
        onSave = { edited, title, artist, album, albumArtist, composer, genre, lyrics, track, disc, trackGain, albumGain, cover ->
            player.saveBatchMetadata(
                songs = edited,
                title = title,
                artist = artist,
                album = album,
                albumArtist = albumArtist,
                composer = composer,
                genre = genre,
                lyrics = lyrics,
                trackNumber = track,
                discNumber = disc,
                replayGainTrackGainDb = trackGain,
                replayGainAlbumGainDb = albumGain,
                coverArtUpdate = cover,
            )
        },
    )
}

/** One line of an [ActionsSheet]. */
@Immutable
internal class SheetAction(@DrawableRes val icon: Int, val words: String, val second: String? = null, val onClick: () -> Unit)

/** What is behind the three dots of a page: a list of things to do. A tap does one and closes the sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActionsSheet(title: String, actions: List<SheetAction>, onDismiss: () -> Unit) {
    AdaptiveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 4.dp, end = 4.dp, bottom = 16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp).semantics { heading() },
            )
            for (action in actions) SheetRow(action.icon, action.words, {
                onDismiss()
                action.onClick()
            }, action.second)
        }
    }
}

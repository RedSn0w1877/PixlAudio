package com.theveloper.pixelplay.presentation.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.newlook.AskBlocked
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageButtonGroup
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.PlayButtons
import com.theveloper.pixelplay.presentation.components.newlook.SideButton
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.rememberSongListTools
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowKind
import com.theveloper.pixelplay.presentation.components.newlook.window.rememberButtonWindow
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.screens.songs.ActionsCard
import com.theveloper.pixelplay.presentation.screens.songs.BackEnds
import com.theveloper.pixelplay.presentation.screens.songs.NoSongsPage
import com.theveloper.pixelplay.presentation.screens.songs.OfflineState
import com.theveloper.pixelplay.presentation.screens.songs.SheetAction
import com.theveloper.pixelplay.presentation.screens.songs.SongSheetsHost
import com.theveloper.pixelplay.presentation.screens.songs.SongsHead
import com.theveloper.pixelplay.presentation.screens.songs.SongsPage
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.SongsSign
import com.theveloper.pixelplay.presentation.screens.songs.albumSongs
import com.theveloper.pixelplay.presentation.screens.songs.discsOf
import com.theveloper.pixelplay.presentation.screens.songs.readingRows
import com.theveloper.pixelplay.presentation.screens.songs.rememberChosenSongs
import com.theveloper.pixelplay.presentation.screens.songs.rememberOfflineState
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongSheets
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.songsLine
import com.theveloper.pixelplay.presentation.utils.LocalBrainUi
import com.theveloper.pixelplay.presentation.viewmodel.AlbumDetailViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel

/** An album: [SongsPage] with numbered songs. */
@Composable
internal fun AlbumDetailScreen(
    albumId: String,
    navController: NavController,
    playerViewModel: PlayerViewModel,
    viewModel: AlbumDetailViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    frame: SongsPageFrame = rememberSongsPageFrame(playerViewModel),
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val hint = remember(albumId) { PageHints.ofAlbum(albumId) }
    val album = ui.album
    val songs = ui.songs
    val coverUri = if (album == null) hint?.coverUri else album.albumArtUriString?.takeIf { it.isNotBlank() }
    val themes = playerViewModel.themeStateHolder
    val cover = rememberCoverPage(coverUri, peek = themes::peekPlayerSchemes, make = themes::pageSchemes)
    val colors = cover.colors
    val back: () -> Unit = remember(navController) { { navController.popBackStack() } }

    val problem = ui.error
    if (problem != null && album == null) {
        NoSongsPage(stringResource(R.string.common_error), problem, cover, frame.insets, frame.bars, back)
        return
    }

    val sheets = rememberSongSheets(playerViewModel)
    val (choice, bar) = rememberChosenSongs(playerViewModel, songs, sheets)
    val tools = rememberSongListTools(
        onPlay = { playerViewModel.showAndPlaySong(it, songs, album?.title.orEmpty()) },
        onChoose = playerViewModel.multiSelectionStateHolder::toggleSelection,
        onMore = sheets::openMenu,
    )
    val discs = remember(songs, album?.artist) { discsOf(songs, album?.artist.orEmpty()) }
    val menu = rememberButtonWindow(WindowKind.CARD)
    val listState = rememberAppListState()
    BackEnds(bar)

    SongsPage(
        head = SongsHead(
            name = album?.title ?: hint?.name.orEmpty(),
            coverUri = coverUri,
            by = album?.artist,
            line = if (album == null) "" else listOfNotNull(album.year.takeIf { it > 0 }?.toString(), songsLine(songs)).joinToString(" · "),
            sign = SongsSign(plain = R.drawable.symbol_album_24),
            isReading = album == null,
        ),
        cover = cover,
        listState = listState,
        frame = frame,
        onBack = back,
        bar = bar,
        topButtons = { AlbumButtons(songs, viewModel::download, menu, colors) },
        buttons = {
            PlayButtons(
                onPlay = {
                    playerViewModel.playSongs(songs, songs.first(), album?.title.orEmpty())
                    if (playerViewModel.stablePlayerState.value.isShuffleEnabled) playerViewModel.toggleShuffle()
                },
                onShuffle = { playerViewModel.playSongsShuffled(songs, album?.title.orEmpty(), startAtZero = true) },
                shuffleName = stringResource(R.string.common_shuffle_play_album),
                colors = colors,
                enabled = songs.isNotEmpty(),
            ) { AlbumHeart(albumId, songs, playerViewModel, colors) }
        },
    ) {
        if (album == null) readingRows(cover) else albumSongs(discs, frame.playback, choice, tools, colors)
    }
    AskBlocked(tools, colors)

    if (menu.isMade && album != null && songs.isNotEmpty()) ActionsCard(menu, colors, albumActions(album, songs, playerViewModel, onAddToPlaylist = { sheets.forPlaylist = songs }))
    PageTheme(colors) {
        SongSheetsHost(
            sheets = sheets,
            player = playerViewModel,
            playlists = playlistViewModel,
            nav = navController,
            bottomBarHeight = frame.menuBar,
            onRemoved = { removed -> viewModel.update(songs.filterNot { it.id == removed.id }) },
        )
    }
}

/** Download and more. The first one shows how far that has come. */
@Composable
private fun AlbumButtons(songs: List<Song>, onDownload: () -> Unit, menu: ButtonWindow, colors: PageColors) {
    val offline = rememberOfflineState(songs)
    PageButtonGroup {
        PageButton(
            icon = when (offline) {
                OfflineState.ALL -> R.drawable.symbol_download_done_24
                OfflineState.ON_THE_WAY -> R.drawable.symbol_downloading_24
                else -> R.drawable.symbol_download_24
            },
            name = stringResource(R.string.playlist_download_all_label),
            state = when (offline) {
                OfflineState.ALL -> stringResource(R.string.song_offline_downloaded)
                OfflineState.ON_THE_WAY -> stringResource(R.string.song_offline_downloading)
                else -> null
            },
            onClick = onDownload,
            colors = colors,
            place = ConnectedPlace.FIRST,
            overCover = true,
        )
        PageButton(R.drawable.symbol_more_horiz_24, stringResource(R.string.library_selection_more_options), menu::open, colors, place = ConnectedPlace.LAST, iconSize = 26.dp, enabled = songs.isNotEmpty(), overCover = true, opens = menu)
    }
}

/**
 * The heart of an album is on when all its songs are liked, and likes them all. Switched off again, only
 * the ones it had liked lose their heart, and not those that had one before.
 */
@Composable
internal fun AlbumHeart(albumId: String, songs: List<Song>, player: PlayerViewModel, colors: PageColors) {
    val favorites by player.favoriteSongIds.collectAsStateWithLifecycle()
    val on = remember(songs, favorites) { songs.isNotEmpty() && songs.all { it.id in favorites } }
    // By their ids: every like makes new songs of them, which know that they are liked.
    var liked by rememberSaveable(albumId) { mutableStateOf<List<String>?>(null) }
    SideButton(
        icon = R.drawable.player_favorite_24,
        iconOn = R.drawable.player_favorite_filled_24,
        name = stringResource(R.string.common_favorite),
        on = on,
        onClick = {
            if (on) {
                val own = liked
                player.unlikeSelectedSongs(if (own == null) songs else songs.filter { it.id in own })
                liked = null
            } else {
                // And not only the missing ones: a second tap can come while the first one is still at work.
                liked = (liked.orEmpty() + songs.map { it.id }.filterNot { it in favorites }).distinct()
                player.likeSelectedSongs(songs)
            }
        },
        colors = colors,
        enabled = songs.isNotEmpty(),
    )
}

@Composable
private fun albumActions(album: Album, songs: List<Song>, player: PlayerViewModel, onAddToPlaylist: () -> Unit): List<SheetAction> = buildList {
    if (songs.isEmpty()) return@buildList
    add(SheetAction(R.drawable.symbol_play_next_24, stringResource(R.string.row_action_play_next)) { player.addSelectedAsNext(songs) })
    add(SheetAction(R.drawable.player_queue_music_24, stringResource(R.string.row_action_add_to_queue)) { player.addSelectedToQueue(songs) })
    add(SheetAction(R.drawable.symbol_playlist_add_24, stringResource(R.string.song_info_cd_add_to_playlist)) { onAddToPlaylist() })
    val brain = LocalBrainUi.current
    if (brain != null) add(SheetAction(R.drawable.symbol_sensors_24, stringResource(R.string.brain_start_album_station)) { brain.startAlbumStation(album.title, songs) })
}

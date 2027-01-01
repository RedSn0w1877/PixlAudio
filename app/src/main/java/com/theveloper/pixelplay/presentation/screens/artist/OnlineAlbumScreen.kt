package com.theveloper.pixelplay.presentation.screens.artist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.newlook.AskBlocked
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.PlayButtons
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.rememberSongListTools
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowKind
import com.theveloper.pixelplay.presentation.components.newlook.window.rememberButtonWindow
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.screens.AlbumHeart
import com.theveloper.pixelplay.presentation.screens.songs.ActionsCard
import com.theveloper.pixelplay.presentation.screens.songs.BackEnds
import com.theveloper.pixelplay.presentation.screens.songs.NoSongsPage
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
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongSheets
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.songsLine
import com.theveloper.pixelplay.presentation.utils.LocalBrainUi
import com.theveloper.pixelplay.presentation.viewmodel.OnlineAlbumViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel

/** An album of the online catalogue, in the look of any other ([SongsPage]). The heart takes its songs into the library. */
@Composable
internal fun OnlineAlbumScreen(
    albumId: String,
    navController: NavController,
    playerViewModel: PlayerViewModel,
    viewModel: OnlineAlbumViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    frame: SongsPageFrame = rememberSongsPageFrame(playerViewModel),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val hint = remember(albumId) { PageHints.ofAlbum("online $albumId") }
    val release = ui.release
    val songs = ui.songs
    val name = release?.title ?: hint?.name.orEmpty()
    val coverUri = hint?.coverUri ?: release?.cover
    val themes = playerViewModel.themeStateHolder
    val cover = rememberCoverPage(coverUri, peek = themes::peekPlayerSchemes, make = themes::pageSchemes)
    val colors = cover.colors
    val back: () -> Unit = remember(navController) { { navController.popBackStack() } }
    if (release == null && !ui.isLoading) {
        NoSongsPage(stringResource(R.string.artist_album_unavailable), stringResource(R.string.artist_check_connection), cover, frame.insets, frame.bars, back)
        return
    }

    val sheets = rememberSongSheets(playerViewModel)
    val (choice, bar) = rememberChosenSongs(playerViewModel, songs, sheets)
    val tools = rememberSongListTools(
        onPlay = { playerViewModel.showAndPlaySong(it, songs, name) },
        onChoose = playerViewModel.multiSelectionStateHolder::toggleSelection,
        onMore = sheets::openMenu,
    )
    val menu = rememberButtonWindow(WindowKind.CARD)
    BackEnds(bar)
    SongsPage(
        head = SongsHead(
            name = name,
            coverUri = coverUri,
            by = release?.artist,
            line = if (release == null) "" else listOfNotNull(release.year.takeIf { it > 0 }?.toString(), songsLine(songs)).joinToString(" · "),
            sign = SongsSign(plain = R.drawable.symbol_album_24),
            isReading = release == null,
        ),
        cover = cover,
        listState = rememberAppListState(),
        frame = frame,
        onBack = back,
        bar = bar,
        topButtons = { PageButton(R.drawable.symbol_more_horiz_24, stringResource(R.string.library_selection_more_options), menu::open, colors, iconSize = 26.dp, enabled = songs.isNotEmpty(), overCover = true, opens = menu) },
        buttons = {
            PlayButtons(
                onPlay = {
                    playerViewModel.playSongs(songs, songs.first(), name)
                    if (playerViewModel.stablePlayerState.value.isShuffleEnabled) playerViewModel.toggleShuffle()
                },
                onShuffle = { playerViewModel.playSongsShuffled(songs, name, startAtZero = true) },
                shuffleName = stringResource(R.string.common_shuffle_play_album),
                colors = colors,
                enabled = songs.isNotEmpty(),
            ) { AlbumHeart("online $albumId", songs, playerViewModel, colors) }
        },
    ) {
        if (release == null) readingRows(cover) else albumSongs(discsOf(songs, release.artist), frame.playback, choice, tools, colors)
    }
    AskBlocked(tools, colors)
    if (menu.isMade && songs.isNotEmpty()) ActionsCard(menu, colors, actions(name, songs, playerViewModel) { sheets.forPlaylist = songs })
    PageTheme(colors) { SongSheetsHost(sheets, playerViewModel, playlistViewModel, navController, frame.menuBar) }
}

@Composable
private fun actions(name: String, songs: List<Song>, player: PlayerViewModel, onAddToPlaylist: () -> Unit): List<SheetAction> = buildList {
    add(SheetAction(R.drawable.symbol_play_next_24, stringResource(R.string.row_action_play_next)) { player.addSelectedAsNext(songs) })
    add(SheetAction(R.drawable.player_queue_music_24, stringResource(R.string.row_action_add_to_queue)) { player.addSelectedToQueue(songs) })
    add(SheetAction(R.drawable.symbol_playlist_add_24, stringResource(R.string.song_info_cd_add_to_playlist)) { onAddToPlaylist() })
    val brain = LocalBrainUi.current
    if (brain != null) add(SheetAction(R.drawable.symbol_sensors_24, stringResource(R.string.brain_start_album_station)) { brain.startAlbumStation(name, songs) })
}

package com.theveloper.pixelplay.presentation.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.PlaylistShapeType
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.presentation.components.AdaptiveAlertDialog
import com.theveloper.pixelplay.presentation.components.LibrarySortBottomSheet
import com.theveloper.pixelplay.presentation.components.SongPickerBottomSheet
import com.theveloper.pixelplay.presentation.components.newlook.AskBlocked
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.Notice
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageButtonGroup
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.PlayButtons
import com.theveloper.pixelplay.presentation.components.newlook.SideButton
import com.theveloper.pixelplay.presentation.components.newlook.listBottom
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.rememberSongListTools
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowKind
import com.theveloper.pixelplay.presentation.components.newlook.window.rememberButtonWindow
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.components.rememberFindInList
import com.theveloper.pixelplay.presentation.components.rememberFindPullConnection
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateSafely
import com.theveloper.pixelplay.presentation.screens.cloudstudio.CloudMessageToasts
import com.theveloper.pixelplay.presentation.screens.cloudstudio.CloudStudioCopy
import com.theveloper.pixelplay.presentation.screens.library.orderName
import com.theveloper.pixelplay.presentation.screens.songs.ActionsCard
import com.theveloper.pixelplay.presentation.screens.songs.BackEnds
import com.theveloper.pixelplay.presentation.screens.songs.NoSongsPage
import com.theveloper.pixelplay.presentation.screens.songs.OfflineState
import com.theveloper.pixelplay.presentation.screens.songs.PlaylistTask
import com.theveloper.pixelplay.presentation.screens.songs.SheetAction
import com.theveloper.pixelplay.presentation.screens.songs.SongSheetsHost
import com.theveloper.pixelplay.presentation.screens.songs.SongsBar
import com.theveloper.pixelplay.presentation.screens.songs.SongsHead
import com.theveloper.pixelplay.presentation.screens.songs.SongsPage
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.SongsSign
import com.theveloper.pixelplay.presentation.screens.songs.playlistSongs
import com.theveloper.pixelplay.presentation.screens.songs.readingRows
import com.theveloper.pixelplay.presentation.screens.songs.rememberChosenSongs
import com.theveloper.pixelplay.presentation.screens.songs.rememberOfflineState
import com.theveloper.pixelplay.presentation.screens.songs.rememberPlaylistOrder
import com.theveloper.pixelplay.presentation.screens.songs.rememberPlaylistReorder
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongSheets
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.songsLine
import com.theveloper.pixelplay.presentation.utils.LocalBrainUi
import com.theveloper.pixelplay.presentation.viewmodel.CloudStudioViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistSongsOrderMode
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel.Companion.FOLDER_PLAYLIST_PREFIX
import com.theveloper.pixelplay.ui.theme.CoverColorsCache
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A playlist: [SongsPage] with covers in its rows. One made by hand, a smart one, one from Spotify or from
 * the AI; and a folder of the phone, which can be played, sorted and searched, but not changed.
 */
@Composable
internal fun PlaylistDetailScreen(
    playlistId: String,
    onBackClick: () -> Unit,
    onDeletePlayListClick: () -> Unit,
    playerViewModel: PlayerViewModel,
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    navController: NavController,
    cloudStudio: CloudStudioViewModel = hiltViewModel(),
    frame: SongsPageFrame = rememberSongsPageFrame(playerViewModel),
) {
    val ui by playlistViewModel.uiState.collectAsStateWithLifecycle()
    val hint = remember(playlistId) { PageHints.ofPlaylist(playlistId) }
    val playlist = ui.currentPlaylistDetails
    val isFolder = playlistId.startsWith(FOLDER_PLAYLIST_PREFIX)
    CloudMessageToasts(cloudStudio)
    LaunchedEffect(playlistId) { playlistViewModel.loadPlaylistDetails(playlistId) }

    val picture = if (playlist == null) hint?.coverUri else remember(playlist, ui.currentPlaylistSongs) { playlist.picture(ui.currentPlaylistSongs) }
    // One with a colour in place of a cover wears that colour.
    val colour = playlist?.coverColorArgb?.takeIf { picture == null }?.let(CoverColorsCache::plain)
    val themes = playerViewModel.themeStateHolder
    val cover = rememberCoverPage(picture ?: colour, peek = themes::peekPlayerSchemes, make = themes::pageSchemes)
    val colors = cover.colors

    if (ui.playlistNotFound) {
        NoSongsPage(stringResource(R.string.playlist_not_found), "", cover, frame.insets, frame.bars, onBackClick)
        return
    }

    val order = rememberPlaylistOrder(playlist?.id, ui.currentPlaylistSongs) { songs ->
        if (playlist != null && !isFolder) playlistViewModel.savePlaylistSongOrder(playlist.id, songs.map { it.id })
    }
    val songs = order.songs
    val name = playlist?.name ?: hint?.name.orEmpty()
    val listState = rememberAppListState()
    val find = rememberFindInList(songs)
    val shown = find.displayed(songs)
    val sheets = rememberSongSheets(playerViewModel)
    val dialogs = remember { PlaylistDialogs() }
    val menu = rememberButtonWindow(WindowKind.CARD)
    var task by remember { mutableStateOf(PlaylistTask.LISTEN) }
    val (choice, choosing) = rememberChosenSongs(playerViewModel, shown, sheets)
    val bar = when {
        choosing != null -> choosing
        find.visible -> remember(find) { SongsBar.Finding(find) }
        task == PlaylistTask.ORDER -> SongsBar.Doing(stringResource(R.string.playlist_cd_reorder_songs)) { task = PlaylistTask.LISTEN }
        task == PlaylistTask.REMOVE -> SongsBar.Doing(stringResource(R.string.playlist_cd_remove_songs)) { task = PlaylistTask.LISTEN }
        else -> null
    }
    BackEnds(bar)
    val tools = rememberSongListTools(
        onPlay = { playerViewModel.playSongs(shown, it, name, playlistId) },
        onChoose = playerViewModel.multiSelectionStateHolder::toggleSelection,
        onMore = sheets::openMenu,
    )
    val reorder = rememberPlaylistReorder(order, listState, bottom = listBottom(frame.bars))
    val onRemove = remember(playlistViewModel, playlistId) { { song: Song -> playlistViewModel.removeSongFromPlaylist(playlistId, song.id) } }

    SongsPage(
        head = SongsHead(
            name = name,
            coverUri = picture,
            by = playlist?.maker(),
            line = if (playlist == null) "" else songsLine(songs),
            sign = SongsSign(playlist?.coverColorArgb, getIconByName(playlist?.coverIconName)),
            isReading = playlist == null,
        ),
        cover = cover,
        listState = listState,
        frame = frame,
        onBack = onBackClick,
        listModifier = Modifier.nestedScroll(rememberFindPullConnection(find, listState)),
        bar = bar,
        topButtons = if (playlist == null) null else {
            {
                PageButtonGroup {
                    if (!isFolder) {
                        PageButton(R.drawable.symbol_edit_24, stringResource(R.string.playlist_action_edit_playlist), { dialogs.edit = true }, colors, place = ConnectedPlace.FIRST, overCover = true)
                    }
                    PageButton(
                        icon = R.drawable.symbol_more_horiz_24,
                        name = stringResource(R.string.playlist_more_options_title),
                        onClick = menu::open,
                        colors = colors,
                        place = if (isFolder) ConnectedPlace.ALONE else ConnectedPlace.LAST,
                        iconSize = 26.dp,
                        overCover = true,
                        opens = menu,
                    )
                }
            }
        },
        buttons = {
            PlayButtons(
                onPlay = {
                    playerViewModel.playSongs(songs, songs.first(), name)
                    if (playerViewModel.stablePlayerState.value.isShuffleEnabled) playerViewModel.toggleShuffle()
                },
                onShuffle = { playerViewModel.playSongsShuffled(songsToPlay = songs, queueName = name, playlistId = playlistId, startAtZero = true) },
                shuffleName = stringResource(R.string.playlist_cd_shuffle_play),
                colors = colors,
                enabled = songs.isNotEmpty(),
                third = if (isFolder) null else {
                    { SideButton(R.drawable.symbol_add_24, stringResource(R.string.playlist_cd_add_songs), { dialogs.add = true }, colors, enabled = playlist != null) }
                },
            )
        },
    ) {
        when {
            playlist == null -> readingRows(cover)

            songs.isEmpty() -> item(key = "empty", contentType = "notice") {
                Box(Modifier.fillMaxWidth().padding(top = 12.dp), Alignment.Center) {
                    Notice(null, stringResource(R.string.playlist_empty_title), if (isFolder) stringResource(R.string.playlist_empty_folder_label) else "", colors)
                }
            }

            shown.isEmpty() -> item(key = "no match", contentType = "notice") {
                Box(Modifier.fillMaxWidth().padding(top = 12.dp), Alignment.Center) {
                    Notice(null, stringResource(R.string.find_in_list_no_matches, find.query.trim()), "", colors)
                }
            }

            else -> playlistSongs(shown, order, reorder, if (find.visible || choosing != null) PlaylistTask.LISTEN else task, frame.playback, choice, tools, onRemove, colors)
        }
    }
    AskBlocked(tools, colors)

    PageTheme(colors) {
        if (playlist != null) {
            PlaylistSheets(
                playlist = playlist,
                songs = songs,
                isFolder = isFolder,
                dialogs = dialogs,
                menu = menu,
                colors = colors,
                player = playerViewModel,
                playlists = playlistViewModel,
                cloudStudio = cloudStudio,
                nav = navController,
                order = if (ui.playlistSongsOrderMode is PlaylistSongsOrderMode.Manual) SortOption.SongDefaultOrder else ui.currentPlaylistSongsSortOption,
                listState = listState,
                onFind = {
                    task = PlaylistTask.LISTEN
                    find.show()
                },
                onTask = { task = it },
                onDeleted = onDeletePlayListClick,
            )
        }
        SongSheetsHost(
            sheets = sheets,
            player = playerViewModel,
            playlists = playlistViewModel,
            nav = navController,
            bottomBarHeight = frame.menuBar,
            onRemoved = onRemove,
            playlistId = playlistId,
        )
    }
}

/** Which of its sheets and dialogs are open. */
private class PlaylistDialogs {
    var edit by mutableStateOf(false)
    var add by mutableStateOf(false)
    var delete by mutableStateOf(false)
}

@Composable
private fun Playlist.maker(): String? = when {
    source == SpotifyRepository.SPOTIFY_PLAYLIST_SOURCE -> stringResource(R.string.playlist_owner_spotify)
    // Taizo and the older AI generator both only set isAiGenerated, so the app can't tell which one made
    // it: say AI rather than claim Taizo.
    isAiGenerated -> stringResource(R.string.playlist_owner_ai)
    else -> null
}

/**
 * The playlist's own picture; none when its owner gave it a colour and an icon; else the cover of its
 * first song that has one. That song is the first by the saved order, so another order on the page does
 * not change the picture.
 */
private fun Playlist.picture(songs: List<Song>): String? {
    coverImageUri?.takeIf { it.isNotBlank() }?.let { return it }
    if (coverColorArgb != null || songs.isEmpty()) return null
    val byId = songs.associateBy { it.id }
    return songIds.firstNotNullOfOrNull { byId[it]?.cover() }
        // The ids of folders and some others do not line up.
        ?: songs.firstNotNullOfOrNull { it.cover() }
}

private fun Song.cover(): String? = albumArtUriString?.takeIf { it.isNotBlank() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistSheets(
    playlist: Playlist,
    songs: List<Song>,
    isFolder: Boolean,
    dialogs: PlaylistDialogs,
    menu: ButtonWindow,
    colors: PageColors,
    player: PlayerViewModel,
    playlists: PlaylistViewModel,
    cloudStudio: CloudStudioViewModel,
    nav: NavController,
    order: SortOption,
    listState: LazyListState,
    onFind: () -> Unit,
    onTask: (PlaylistTask) -> Unit,
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        if (uri != null) playlists.exportM3u(playlist, uri, context)
    }

    if (menu.isMade) {
        val offline = rememberOfflineState(songs)
        val brain = LocalBrainUi.current
        val actions = buildList {
            if (brain != null && songs.isNotEmpty() && !isFolder) {
                add(SheetAction(R.drawable.symbol_sensors_24, stringResource(R.string.brain_start_playlist_station)) { brain.startPlaylistStation(playlist.name, songs) })
            }
            add(SheetAction(R.drawable.symbol_sort_24, stringResource(R.string.playlist_sort_songs_title), orderName(order)) { player.showSortingSheet() })
            add(SheetAction(R.drawable.symbol_search_24, stringResource(R.string.find_in_list_label), onClick = onFind))
            if (isFolder) return@buildList
            if (songs.isNotEmpty()) {
                add(SheetAction(R.drawable.symbol_swap_vert_24, stringResource(R.string.playlist_cd_reorder_songs)) { onTask(PlaylistTask.ORDER) })
                add(SheetAction(R.drawable.symbol_remove_circle_24, stringResource(R.string.playlist_cd_remove_songs)) { onTask(PlaylistTask.REMOVE) })
            }
            add(
                SheetAction(
                    icon = if (offline == OfflineState.ALL) R.drawable.symbol_download_done_24 else R.drawable.symbol_download_24,
                    words = stringResource(R.string.playlist_download_all_label),
                    second = when (offline) {
                        OfflineState.ALL -> stringResource(R.string.song_offline_downloaded)
                        OfflineState.ON_THE_WAY -> stringResource(R.string.song_offline_downloading)
                        else -> null
                    },
                    onClick = playlists::downloadAllSongsInCurrentPlaylist,
                )
            )
            add(SheetAction(R.drawable.symbol_transition_24, stringResource(R.string.playlist_action_set_default_transition)) { nav.navigateSafely(Screen.EditTransition.createRoute(playlist.id)) })
            add(SheetAction(R.drawable.symbol_auto_awesome_24, stringResource(R.string.playlist_instrumentalize_all_label), onClick = playlists::instrumentalizeAllSongsInCurrentPlaylist))
            // Always offered; with cloud processing off the toast says where to turn it on.
            add(SheetAction(R.drawable.symbol_cloud_upload_24, stringResource(R.string.playlist_process_all_cloud_label), CloudStudioCopy.WIFI_HINT) { cloudStudio.startNow(songs, playlist.name) })
            add(SheetAction(R.drawable.symbol_file_export_24, stringResource(R.string.playlist_action_export_playlist)) { export.launch("${PlaylistViewModel.sanitizeFileName(playlist.name)}.m3u") })
            add(SheetAction(R.drawable.symbol_delete_24, stringResource(R.string.playlist_action_delete_playlist)) { dialogs.delete = true })
        }
        ActionsCard(menu, colors, actions)
    }

    if (dialogs.add) {
        SongPickerBottomSheet(
            playerViewModel = player,
            initiallySelectedSongIds = playlist.songIds.toSet(),
            onDismiss = { dialogs.add = false },
            onConfirm = { ids ->
                playlists.addSongsToPlaylist(playlist.id, ids.toList())
                dialogs.add = false
            },
        )
    }

    if (dialogs.edit) {
        EditPlaylistDialog(
            visible = true,
            currentName = playlist.name,
            currentImageUri = playlist.coverImageUri,
            currentColor = playlist.coverColorArgb,
            currentIconName = playlist.coverIconName,
            currentShapeType = PlaylistShapeType.entries.firstOrNull { it.name == playlist.coverShapeType } ?: PlaylistShapeType.Circle,
            currentShapeDetail1 = playlist.coverShapeDetail1,
            currentShapeDetail2 = playlist.coverShapeDetail2,
            currentShapeDetail3 = playlist.coverShapeDetail3,
            currentShapeDetail4 = playlist.coverShapeDetail4,
            onDismiss = { dialogs.edit = false },
            onSave = { name, imageUri, color, icon, scale, panX, panY, shapeType, d1, d2, d3, d4 ->
                playlists.updatePlaylistParameters(
                    playlistId = playlist.id,
                    name = name,
                    coverImageUri = imageUri,
                    coverColor = color,
                    coverIcon = icon,
                    cropScale = scale,
                    cropPanX = panX,
                    cropPanY = panY,
                    coverShapeType = shapeType,
                    coverShapeDetail1 = d1,
                    coverShapeDetail2 = d2,
                    coverShapeDetail3 = d3,
                    coverShapeDetail4 = d4,
                )
                dialogs.edit = false
            },
        )
    }

    if (dialogs.delete) {
        AdaptiveAlertDialog(
            onDismissRequest = { dialogs.delete = false },
            title = { Text(stringResource(R.string.playlist_dialog_delete_title)) },
            text = { Text(stringResource(R.string.playlist_dialog_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    dialogs.delete = false
                    playlists.deletePlaylist(playlist.id)
                    onDeleted()
                }) { Text(stringResource(R.string.common_delete), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            },
            dismissButton = {
                TextButton(onClick = { dialogs.delete = false }) { Text(stringResource(R.string.common_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            },
        )
    }

    val sorting by player.isSortingSheetVisible.collectAsStateWithLifecycle()
    if (sorting) {
        fun sort(option: SortOption) {
            playlists.sortPlaylistSongs(option)
            scope.launch {
                // The songs in their new order come a moment later.
                delay(100)
                listState.animateScrollToItem(0)
            }
        }
        LibrarySortBottomSheet(
            title = stringResource(R.string.playlist_sort_songs_title),
            options = PlaylistOrders,
            selectedOption = order,
            onDismiss = { player.hideSortingSheet() },
            onOptionSelected = {
                sort(it)
                player.hideSortingSheet()
            },
            onDirectionToggle = ::sort,
        )
    }
}

/** Read when it is needed: these objects refer to one another while they are being made. */
private val PlaylistOrders: List<SortOption>
    get() = listOf(
        SortOption.SongDefaultOrder,
        SortOption.SongTitleAZ,
        SortOption.SongTitleZA,
        SortOption.SongArtist,
        SortOption.SongArtistDesc,
        SortOption.SongAlbum,
        SortOption.SongAlbumDesc,
        SortOption.SongDateAdded,
        SortOption.SongDateAddedAsc,
        SortOption.SongDuration,
        SortOption.SongDurationAsc,
    )

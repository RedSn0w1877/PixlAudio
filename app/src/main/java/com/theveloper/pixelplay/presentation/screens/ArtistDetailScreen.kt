package com.theveloper.pixelplay.presentation.screens

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.artist.OnlineArtistRef
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.presentation.components.newlook.AskBlocked
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageHint
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.newlook.PageMenu
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.countText
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.rememberSongListTools
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowKind
import com.theveloper.pixelplay.presentation.components.newlook.window.rememberButtonWindow
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateSafely
import com.theveloper.pixelplay.presentation.screens.artist.ArtistAsk
import com.theveloper.pixelplay.presentation.screens.artist.ArtistContent
import com.theveloper.pixelplay.presentation.screens.artist.ArtistPage
import com.theveloper.pixelplay.presentation.screens.artist.ArtistSongsTools
import com.theveloper.pixelplay.presentation.screens.songs.BackEnds
import com.theveloper.pixelplay.presentation.screens.songs.NoSongsPage
import com.theveloper.pixelplay.presentation.screens.songs.SongSheetsHost
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.rememberChosenSongs
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongSheets
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongsPageFrame
import com.theveloper.pixelplay.presentation.utils.LocalBlockedArtistsUi
import com.theveloper.pixelplay.presentation.utils.LocalBrainUi
import com.theveloper.pixelplay.presentation.viewmodel.ArtistDetailUiState
import com.theveloper.pixelplay.presentation.viewmodel.ArtistDetailViewModel
import com.theveloper.pixelplay.presentation.viewmodel.ArtistRelease
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * The page of any artist: gathers what [ArtistPage] shows and does what is asked for there.
 *
 * @param today for "New single".
 */
@Composable
internal fun ArtistDetailScreen(
    artistId: String,
    navController: NavController,
    playerViewModel: PlayerViewModel,
    viewModel: ArtistDetailViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    frame: SongsPageFrame = rememberSongsPageFrame(playerViewModel),
    today: LocalDate = remember { LocalDate.now() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isLoved by viewModel.isLoved.collectAsStateWithLifecycle()
    val picture = state.effectiveImageUrl?.takeIf { it.isNotBlank() }
    val themes = playerViewModel.themeStateHolder
    val cover = rememberCoverPage(picture, peek = themes::peekPlayerSchemes, make = themes::pageSchemes)
    val colors = cover.colors
    LaunchedEffect(Unit) { playerViewModel.collapsePlayerSheet() }

    val problem = state.error
    if (problem != null && state.parts == null && state.songs.isEmpty()) {
        NoSongsPage(stringResource(R.string.common_error), problem, cover, frame.insets, frame.bars) { navController.popBackStack() }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val top = state.parts?.top.orEmpty()
    val topSongs = remember(top) { top.map { it.song } }
    val sheets = rememberSongSheets(playerViewModel)
    val (choice, bar) = rememberChosenSongs(playerViewModel, topSongs, sheets)
    val tools = rememberSongListTools(
        onPlay = { playerViewModel.showAndPlaySong(it, topSongs, state.name) },
        onChoose = playerViewModel.multiSelectionStateHolder::toggleSelection,
        onMore = sheets::openMenu,
    )
    BackEnds(bar)
    val menu = rememberButtonWindow(WindowKind.CARD)
    val choosePicture = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { viewModel.setCustomImage(it) } }
    var fetching by remember { mutableStateOf<String?>(null) }

    fun play(release: ArtistRelease) {
        if (fetching != null) return
        fetching = release.key
        scope.launch {
            try {
                val songs = viewModel.songsOf(release)
                if (songs.isEmpty()) playerViewModel.sendToast(context.getString(R.string.search_online_cannot_play, release.title))
                else playerViewModel.playSongs(songs, songs.first(), release.title)
            } finally {
                fetching = null
            }
        }
    }
    val onAsk: (ArtistAsk) -> Unit = { ask ->
        when (ask) {
            ArtistAsk.Back -> navController.popBackStack()
            ArtistAsk.Share -> shareArtist(context, state.name)
            ArtistAsk.Play -> viewModel.songsToPlay(isOnline(context)).let { songs ->
                songs.firstOrNull()?.let { playerViewModel.playSongs(songs, it, state.name) }
                if (songs.isNotEmpty() && playerViewModel.stablePlayerState.value.isShuffleEnabled) playerViewModel.toggleShuffle()
            }
            ArtistAsk.Shuffle -> scope.launch {
                viewModel.songsToShuffle(isOnline(context)).takeIf { it.isNotEmpty() }?.let { playerViewModel.playSongsShuffled(it, state.name, startAtZero = true) }
            }
            is ArtistAsk.Love -> viewModel.setLoved(ask.isLoved)
            ArtistAsk.EverySong -> {
                PageHints.putArtistSongs(state.ownId, PageHint(state.name, picture))
                navController.navigateSafely(Screen.ArtistSongs.createRoute(state.ownId, state.name, state.onlineId))
            }
            is ArtistAsk.Open -> open(ask.release, state, navController, isOnline(context))
            is ArtistAsk.PlayRelease -> play(ask.release)
            is ArtistAsk.OpenArtist -> openSimilar(ask.artist, playerViewModel, navController)
        }
    }
    val currentAsk by rememberUpdatedState(onAsk)
    val ask = remember { { it: ArtistAsk -> currentAsk(it) } }

    val content = ArtistContent(
        name = state.name,
        picture = picture,
        look = state.look,
        line = state.parts?.line?.takeIf { it.isNotEmpty() } ?: if (state.songs.isEmpty() || state.parts == null) ""
            else "${countText(R.plurals.library_count_songs, state.songs.size)} · ${countText(R.plurals.library_count_albums, state.albumSections.size)}",
        parts = state.parts,
        isAsking = state.isAsking,
        isInLibrary = state.songs.isNotEmpty(),
        isLoved = isLoved,
        canPlay = state.songs.isNotEmpty() || topSongs.isNotEmpty(),
        isReading = state.isLoading || (picture == null && state.parts == null),
        fetching = fetching,
    )
    ArtistPage(
        content = content,
        cover = cover,
        choice = choice,
        bar = bar,
        songs = remember(tools, frame.playback) { ArtistSongsTools(tools, frame.playback) },
        menu = menu,
        listState = rememberAppListState(),
        frame = frame,
        today = today,
        ask = ask,
    )
    AskBlocked(tools, colors)
    ArtistMenu(menu, state, colors, onPicture = { choosePicture.launch("image/*") }, onOwnPicture = viewModel::clearCustomImage)
    PageTheme(colors) {
        SongSheetsHost(
            sheets = sheets,
            player = playerViewModel,
            playlists = playlistViewModel,
            nav = navController,
            bottomBarHeight = frame.menuBar,
            onRemoved = { viewModel.removeSong(it.id) },
        )
    }
}

/** The id every list of the library knows the artist by, also one it has nothing of. */
private val ArtistDetailUiState.libraryId: Long get() = artist?.id ?: SpotifyRepository.unifiedArtistId(name)

/** The same for the library's songs of them: none when the library only has somebody else of the name. */
private val ArtistDetailUiState.ownId: Long get() = if (isAnother) 0L else libraryId

/** What the three dots become: a station, block, and the picture. */
@Composable
private fun ArtistMenu(window: ButtonWindow, state: ArtistDetailUiState, colors: PageColors, onPicture: () -> Unit, onOwnPicture: () -> Unit) {
    val brain = LocalBrainUi.current
    val blocked = LocalBlockedArtistsUi.current
    val context = LocalContext.current
    PageMenu(window, stringResource(R.string.artist_cd_more_options), colors) {
        if (brain != null) Item(R.drawable.symbol_sensors_24, stringResource(R.string.brain_start_station), { brain.startArtistStation(state.name, state.songs) })
        if (blocked != null) {
            val isBlocked = remember(blocked.index, state.libraryId, state.name) { blocked.index.contains(state.libraryId, state.name) }
            val done = stringResource(if (isBlocked) R.string.blocked_artist_toast_unblocked else R.string.blocked_artist_toast_blocked, state.name)
            Item(
                icon = if (isBlocked) R.drawable.symbol_check_24 else R.drawable.symbol_remove_circle_24,
                words = stringResource(if (isBlocked) R.string.blocked_unblock_artist else R.string.blocked_block_artist),
                onClick = {
                    if (isBlocked) blocked.unblock(state.libraryId, state.name) else blocked.block(state.libraryId, state.name)
                    Toast.makeText(context, done, Toast.LENGTH_SHORT).show()
                },
            )
        }
        // A picture is kept with the library's entry. Without one there is nothing to keep it with.
        if (state.artist != null) {
            Item(R.drawable.symbol_edit_24, stringResource(R.string.artist_action_change_photo), onPicture)
            if (!state.artist.customImageUri.isNullOrBlank()) Item(R.drawable.symbol_delete_24, stringResource(R.string.artist_action_reset_to_default), onOwnPicture)
        }
    }
}

/** The whole album where the catalogue has it; else, and without a connection, what the library has of it. */
private fun open(release: ArtistRelease, state: ArtistDetailUiState, nav: NavController, isOnline: Boolean) {
    if (release.onlineId != null && (isOnline || release.libraryId == null)) {
        PageHints.putAlbum("online ${release.onlineId}", PageHint(release.title, release.cover))
        nav.navigateSafely(Screen.OnlineAlbum.createRoute(release.onlineId, state.ownId))
    } else if (release.libraryId != null) {
        PageHints.putAlbum(release.libraryId.toString(), PageHint(release.title, release.cover))
        nav.navigateSafely(Screen.AlbumDetail.createRoute(release.libraryId))
    }
}

internal fun isOnline(context: Context): Boolean = context.getSystemService(ConnectivityManager::class.java)?.activeNetwork != null

private fun openSimilar(artist: OnlineArtistRef, player: PlayerViewModel, nav: NavController) {
    val id = SpotifyRepository.unifiedArtistId(artist.name)
    PageHints.putArtist(PageHints.online(artist.id), PageHint(artist.name, artist.picture))
    artist.picture?.let(player.themeStateHolder::preparePageColors)
    // On top of this page, so that back leads here again.
    nav.navigateSafely(Screen.ArtistDetail.createRoute(id, artist.name, online = artist.id))
}

/** A link everybody can open: the search for the name, which begins with the artist. */
private fun shareArtist(context: Context, name: String) {
    val words = java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "$name\nhttps://open.spotify.com/search/$words/artists")
    }
    runCatching { context.startActivity(Intent.createChooser(send, name)) }
}

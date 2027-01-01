package com.theveloper.pixelplay.presentation.screens

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.Genre
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchHistoryItem
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.searchhistory.SearchHistoryKind
import com.theveloper.pixelplay.data.searchhistory.SearchHistoryRules
import com.theveloper.pixelplay.presentation.components.AlbumMultiSelectionOptionSheet
import com.theveloper.pixelplay.presentation.components.GenreMultiSelectionOptionSheet
import com.theveloper.pixelplay.presentation.components.PlaylistMultiSelectionBottomSheet
import com.theveloper.pixelplay.presentation.components.newlook.AskBlocked
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageHint
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.rememberSongListTools
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateSafely
import com.theveloper.pixelplay.presentation.navigation.navigateSafelyReplacing
import com.theveloper.pixelplay.presentation.screens.library.MergePlaylistsDialog
import com.theveloper.pixelplay.presentation.screens.search.SearchAsk
import com.theveloper.pixelplay.presentation.screens.search.SearchCard
import com.theveloper.pixelplay.presentation.screens.search.SearchChoice
import com.theveloper.pixelplay.presentation.screens.search.SearchContent
import com.theveloper.pixelplay.presentation.screens.search.SearchField
import com.theveloper.pixelplay.presentation.screens.search.SearchPage
import com.theveloper.pixelplay.presentation.screens.search.SearchShows
import com.theveloper.pixelplay.presentation.screens.search.SearchTab
import com.theveloper.pixelplay.presentation.screens.search.SearchTools
import com.theveloper.pixelplay.presentation.screens.search.rememberFilterSlide
import com.theveloper.pixelplay.presentation.screens.songs.SongSheets
import com.theveloper.pixelplay.presentation.screens.songs.SongSheetsHost
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongSheets
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongsPageFrame
import com.theveloper.pixelplay.presentation.viewmodel.OnlineSong
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SearchBrowseViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SearchFound
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import java.net.URLEncoder
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MAX_ALBUM_MULTI_SELECTION = 6

/** While somebody types the best match changes with every letter. The page only takes its colours once it stays. */
private const val COLOURS_WAIT_MS = 600L

/** A keyboard, and not the line of the system's gestures. */
private val LeastKeyboard = 8.dp

/**
 * Search: gathers what there is to show and does what is asked for. What is typed lives in the player's view
 * model and is only read by the field and by the search itself, so a letter does not compose the page.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun SearchScreen(
    playerViewModel: PlayerViewModel,
    navController: NavController,
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    browseViewModel: SearchBrowseViewModel = hiltViewModel(),
    frame: SongsPageFrame = rememberSongsPageFrame(playerViewModel),
) {
    // ---- What there is

    val found by playerViewModel.searchFound.collectAsStateWithLifecycle()
    val filter by playerViewModel.searchFilter.collectAsStateWithLifecycle()
    val fetching by playerViewModel.searchFetching.collectAsStateWithLifecycle()
    val history by playerViewModel.searchHistory.collectAsStateWithLifecycle()
    val isPrivate by playerViewModel.brainSession.privateSessionActive.collectAsStateWithLifecycle()
    val tiles by browseViewModel.tiles.collectAsStateWithLifecycle()
    val restingCover by browseViewModel.cover.collectAsStateWithLifecycle()
    val genres by playerViewModel.genres.collectAsStateWithLifecycle()
    val genresAsTiles by playerViewModel.isGenreGridView.collectAsStateWithLifecycle()
    val ownSigns by playerViewModel.customGenreIcons.collectAsStateWithLifecycle()
    LaunchedEffect(playerViewModel) { playerViewModel.loadSearchHistory() }

    // ---- The field

    var hasFocus by remember { mutableStateOf(false) }
    val fieldWanted by playerViewModel.searchFieldWanted.collectAsStateWithLifecycle()
    val leave = rememberLeaveField()
    val keyboard = rememberKeyboardHeight()
    LetGoWithKeyboard(keyboard, { hasFocus }, leave)
    DisposableEffect(playerViewModel, leave) {
        onDispose {
            playerViewModel.searchFieldGiven()
            if (hasFocus) leave()
        }
    }
    LaunchedEffect(playerViewModel) {
        // Words that were only put into the field wait for the search key.
        snapshotFlow { playerViewModel.searchQuery.takeUnless { playerViewModel.searchQueryFilledOnly } }
            .collect { words -> if (words != null) playerViewModel.performSearch(words) }
    }

    // One row for each thing that was opened, no matter with which words.
    val recents = remember(history) { SearchHistoryRules.collapseByTarget(history) { it.targetKey }.toImmutableList() }
    // Derived: a letter changes none of them unless it really does.
    val currentFound by rememberUpdatedState(found)
    val currentPrivate by rememberUpdatedState(isPrivate)
    val currentHistory by rememberUpdatedState(history)
    val shows by remember(playerViewModel) {
        derivedStateOf {
            val hasWords = playerViewModel.searchQuery.isNotBlank() && !playerViewModel.searchQueryFilledOnly
            when {
                // Until the first answer is there the page stays as it is: it would be empty for a moment.
                hasWords && currentFound.query.isNotEmpty() -> SearchShows.RESULTS
                hasFocus && !currentPrivate && currentHistory.isNotEmpty() -> SearchShows.RECENT
                else -> SearchShows.BROWSE
            }
        }
    }
    val suggestions = remember(playerViewModel) {
        derivedStateOf {
            val typed = playerViewModel.searchQuery
            if (currentPrivate || typed.isBlank()) emptyList()
            else SearchHistoryRules.suggest(currentHistory, typed).filterNot { it.query.equals(typed.trim(), ignoreCase = true) }
        }
    }

    // ---- What is chosen

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val songHolder = playerViewModel.multiSelectionStateHolder
    val playlistHolder = playerViewModel.playlistSelectionStateHolder
    val choosesSongs by songHolder.isSelectionMode.collectAsStateWithLifecycle()
    val chosenSongs by songHolder.selectedSongIds.collectAsStateWithLifecycle()
    val choosesPlaylists by playlistHolder.isSelectionMode.collectAsStateWithLifecycle()
    val chosenPlaylists by playlistHolder.selectedPlaylistIds.collectAsStateWithLifecycle()
    var chosenAlbums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var chosenGenres by remember { mutableStateOf<List<Genre>>(emptyList()) }
    val choice = remember(choosesSongs, chosenSongs, choosesPlaylists, chosenPlaylists, chosenAlbums, chosenGenres) {
        SearchChoice(
            songs = Choice(choosesSongs, chosenSongs, songHolder::getSelectionIndex),
            playlists = Choice(choosesPlaylists, chosenPlaylists, playlistHolder::getSelectionIndex),
            albums = Choice(chosenAlbums.isNotEmpty(), chosenAlbums.mapTo(HashSet()) { it.id }) { id -> chosenAlbums.indexOfFirst { it.id == id } + 1 },
            genres = Choice(chosenGenres.isNotEmpty(), chosenGenres.mapTo(HashSet()) { it.id }) { id -> chosenGenres.indexOfFirst { it.id == id } + 1 },
        )
    }
    val sheets = rememberSongSheets(playerViewModel)
    var opened by remember { mutableStateOf(ChosenSheet.NONE) }
    val stopChoosing = {
        songHolder.clearSelection()
        playlistHolder.clearSelection()
        chosenAlbums = emptyList()
        chosenGenres = emptyList()
        sheets.chosen = false
        opened = ChosenSheet.NONE
    }
    // What is chosen belongs to what is shown: genres before typing, all the others among the results.
    LaunchedEffect(shows == SearchShows.RESULTS) { stopChoosing() }
    DisposableEffect(songHolder, playlistHolder) {
        onDispose {
            songHolder.clearSelection()
            playlistHolder.clearSelection()
        }
    }
    BackHandler(enabled = choice.count != null) { stopChoosing() }
    fun noMoreAlbums() = playerViewModel.sendToast(context.getString(R.string.library_toast_max_albums_selection, MAX_ALBUM_MULTI_SELECTION))

    // ---- What it wears

    val themes = playerViewModel.themeStateHolder
    val settled = rememberSettledPicture(found, shows == SearchShows.RESULTS)
    val cover = rememberCoverPage(settled ?: restingCover, peek = themes::peekPlayerSchemes, make = themes::pageSchemes)
    val colors = cover.colors
    val reduceMotion = rememberReduceMotion()

    // ---- What it does

    val snackbar = remember { SnackbarHostState() }
    val removed = stringResource(R.string.search_history_removed)
    val cleared = stringResource(R.string.search_history_cleared)
    val undo = stringResource(R.string.common_undo)
    fun offerUndo(message: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(message, undo, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) playerViewModel.undoSearchHistoryRemoval()
        }
    }
    fun search(words: String) {
        playerViewModel.updateSearchQuery(words)
        playerViewModel.onSearchQuerySubmitted(words)
        leave()
    }
    val doing = remember(playerViewModel, navController, leave) { SearchDoing(playerViewModel, navController, leave) }
    val tools = rememberSongListTools(
        onPlay = { song ->
            // The songs that were found, in the order they are in, go on after it.
            doing.play(song, found.songs)
        },
        onChoose = songHolder::toggleSelection,
        onMore = {
            leave()
            sheets.openMenu(it)
        },
    )
    val onAsk: (SearchAsk) -> Unit = { ask ->
        when (ask) {
            is SearchAsk.OpenRecent -> if (!doing.openRecent(ask.item, orElse = ::search) { scope.launch { it() } }) search(ask.item.query)
            is SearchAsk.FillIn -> playerViewModel.fillSearchQuery(ask.item.query)
            is SearchAsk.RemoveRecent -> {
                playerViewModel.deleteSearchHistoryItem(ask.item.key)
                offerUndo(removed)
            }
            SearchAsk.ClearRecents -> {
                playerViewModel.clearSearchHistory()
                offerUndo(cleared)
            }
            is SearchAsk.Browse -> {
                // No filter for the library: it opens the catalogue with that search, so what comes is alive.
                val look: () -> Unit = { navController.navigateSafely(Screen.SpotifyBrowse.createRoute(ask.category.query)) }
                if (tiles?.startStations == true) playerViewModel.startGenreStationByName(ask.category.name, look) else look()
            }
            is SearchAsk.OpenGenre -> navController.navigateSafely(Screen.GenreDetail.createRoute(URLEncoder.encode(ask.genre.id, "UTF-8")))
            is SearchAsk.ChooseGenre -> chosenGenres = if (chosenGenres.any { it.id == ask.genre.id }) chosenGenres.filterNot { it.id == ask.genre.id } else chosenGenres + ask.genre
            is SearchAsk.GenresAsList -> if (ask.list == genresAsTiles) playerViewModel.toggleGenreViewMode()

            is SearchAsk.SearchAgain -> search(ask.item.query)
            is SearchAsk.OpenArtist -> doing.openArtist(ask.artist)
            is SearchAsk.PlayArtist -> doing.playArtist(ask.artist)
            is SearchAsk.OpenAlbum -> doing.openAlbum(ask.album)
            is SearchAsk.PlayAlbum -> doing.playAlbum(ask.album)
            is SearchAsk.ChooseAlbum -> when {
                chosenAlbums.any { it.id == ask.album.id } -> chosenAlbums = chosenAlbums.filterNot { it.id == ask.album.id }
                chosenAlbums.size >= MAX_ALBUM_MULTI_SELECTION -> noMoreAlbums()
                else -> chosenAlbums = chosenAlbums + ask.album
            }
            is SearchAsk.OpenPlaylist -> doing.openPlaylist(ask.playlist, ask.picture)
            is SearchAsk.PlayPlaylist -> scope.launch { doing.playPlaylist(ask.playlist, nothingIn = context.getString(R.string.search_playlist_empty)) }
            is SearchAsk.ChoosePlaylist -> playlistHolder.toggleSelection(ask.playlist)
            is SearchAsk.PlayOnline -> doing.playOnline(ask.song)
            is SearchAsk.LikeOnline -> playerViewModel.likeCatalogTrack(ask.song.id, ask.song.title)
            SearchAsk.TryAgain -> playerViewModel.searchOnlineAgain()

            SearchAsk.ChooseAll -> when {
                choice.songs.isActive -> songHolder.selectAll(found.songs)
                choice.playlists.isActive -> playlistHolder.selectAll(found.playlists)
                choice.albums.isActive -> {
                    val room = MAX_ALBUM_MULTI_SELECTION - chosenAlbums.size
                    if (room <= 0) noMoreAlbums() else chosenAlbums = chosenAlbums + found.albums.filterNot { it.id in choice.albums.ids }.take(room)
                }
                else -> chosenGenres = genres
            }
            SearchAsk.MoreForChosen -> when {
                choice.songs.isActive -> sheets.chosen = true
                choice.playlists.isActive -> opened = ChosenSheet.PLAYLISTS
                choice.albums.isActive -> opened = ChosenSheet.ALBUMS
                else -> opened = ChosenSheet.GENRES
            }
            SearchAsk.StopChoosing -> stopChoosing()
        }
    }
    val currentAsk by rememberUpdatedState(onAsk)
    val searchTools = remember(tools, frame.playback, suggestions, playerViewModel) {
        SearchTools(tools, frame.playback, suggestions, playerViewModel::observeSongs, browseViewModel.artists) { currentAsk(it) }
    }
    val slide = rememberFilterSlide(SearchTab.of(filter).ordinal, { index ->
        stopChoosing()
        playerViewModel.updateSearchFilter(SearchTab.entries[index].filter)
    }, reduceMotion)

    Box(Modifier.fillMaxSize()) {
        SearchPage(
            content = SearchContent(shows, recents, isPrivate, tiles, genres, !genresAsTiles, found, fetching),
            choice = choice,
            cover = cover,
            style = themes.paletteStyle,
            ownSigns = ownSigns,
            slide = slide,
            tab = SearchTab.of(filter),
            reduceMotion = reduceMotion,
            tools = searchTools,
            frame = frame,
            keyboard = keyboard,
            browseState = rememberLazyGridState(),
            field = { place ->
                SearchField(
                    words = remember(playerViewModel) { { playerViewModel.searchQuery } },
                    onWords = playerViewModel::updateSearchQuery,
                    onSubmit = playerViewModel::onSearchQuerySubmitted,
                    wanted = fieldWanted,
                    onGiven = playerViewModel::searchFieldGiven,
                    onFocus = { hasFocus = it },
                    colors = colors,
                    modifier = place,
                )
            },
        )
        PageTheme(colors) {
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = maxOf(frame.bars, keyboard) + 8.dp))
        }
    }

    AskBlocked(tools, colors)
    SongSheetsHost(
        sheets = sheets,
        player = playerViewModel,
        playlists = playlistViewModel,
        nav = navController,
        bottomBarHeight = frame.menuBar,
    )
    ChosenSheets(opened, chosenAlbums, chosenGenres, sheets, colors, playerViewModel, playlistViewModel, onClose = { opened = ChosenSheet.NONE }, onDone = stopChoosing)
}

private enum class ChosenSheet { NONE, ALBUMS, PLAYLISTS, GENRES }

/** What can be done with the chosen albums, playlists or genres. That of songs is among the [SongSheets]. */
@Composable
private fun ChosenSheets(
    opened: ChosenSheet,
    albums: List<Album>,
    genres: List<Genre>,
    sheets: SongSheets,
    colors: PageColors,
    player: PlayerViewModel,
    playlistViewModel: PlaylistViewModel,
    onClose: () -> Unit,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current as? Activity
    fun andDone(action: () -> Unit): () -> Unit = {
        action()
        onDone()
    }
    fun intoPlaylist(songs: suspend () -> List<Song>): () -> Unit = {
        scope.launch {
            val all = songs()
            onDone()
            sheets.forPlaylist = all
        }
    }
    when (opened) {
        ChosenSheet.NONE -> Unit
        ChosenSheet.ALBUMS -> if (albums.isNotEmpty()) PageTheme(colors) {
            AlbumMultiSelectionOptionSheet(
                selectedAlbums = albums,
                maxSelection = MAX_ALBUM_MULTI_SELECTION,
                onDismiss = onClose,
                onPlay = andDone { player.playSelectedAlbums(albums) },
                onPlayNext = andDone { player.addSelectedAlbumsAsNext(albums) },
                onAddToQueue = andDone { player.addSelectedAlbumsToQueue(albums) },
                onAddToPlaylist = intoPlaylist { player.getSongsForAlbums(albums) },
            )
        }
        ChosenSheet.GENRES -> if (genres.isNotEmpty()) PageTheme(colors) {
            GenreMultiSelectionOptionSheet(
                selectedGenres = genres,
                onDismiss = onClose,
                onPlay = andDone { player.playSelectedGenres(genres) },
                onPlayNext = andDone { player.addSelectedGenresAsNext(genres) },
                onAddToQueue = andDone { player.addSelectedGenresToQueue(genres) },
                onAddToPlaylist = intoPlaylist { player.getSongsForGenres(genres) },
            )
        }
        ChosenSheet.PLAYLISTS -> {
            val playlists by player.playlistSelectionStateHolder.selectedPlaylists.collectAsStateWithLifecycle()
            if (playlists.isEmpty()) return
            val ids = playlists.map { it.id }
            var merges by remember { mutableStateOf(false) }
            PageTheme(colors) {
                if (merges) MergePlaylistsDialog(ids, playlistViewModel, onDismiss = onClose, onMerged = onDone)
                else PlaylistMultiSelectionBottomSheet(
                    selectedPlaylists = playlists,
                    onDismiss = onClose,
                    onDeleteAll = andDone { playlistViewModel.deletePlaylistsInBatch(ids) },
                    onExportAll = andDone { playlistViewModel.exportPlaylistsAsM3u(ids) },
                    onMergeAll = { merges = true },
                    onShareAll = andDone { if (activity != null) playlistViewModel.shareSelectedPlaylistsAsZip(ids, activity) },
                )
            }
        }
    }
}

/** What opens and plays. Everything that does also remembers the words it was found with. */
@Stable
private class SearchDoing(private val player: PlayerViewModel, private val nav: NavController, private val leave: () -> Unit) {

    /** Nothing is written in a private session; the history takes care of that. */
    private fun keep(kind: SearchHistoryKind?, id: String?, title: String?, picture: String?) {
        val words = player.searchQuery
        if (words.isNotBlank()) player.onSearchResultOpened(words, kind, id, title, picture)
        leave()
    }

    fun play(song: Song, songs: List<Song>) {
        val name = player.searchQuery.trim().takeIf { it.isNotEmpty() }?.let { "Search: $it" } ?: "Search Results"
        player.showAndPlaySong(song, if (songs.any { it.id == song.id }) songs else listOf(song), name)
        keep(SearchHistoryKind.SONG, song.id, song.title, song.albumArtUriString)
    }

    fun openArtist(artist: Artist) {
        val picture = artist.effectiveImageUrl
        PageHints.putArtist(artist.id.toString(), PageHint(artist.name, picture))
        if (picture != null) player.themeStateHolder.preparePageColors(picture)
        nav.navigateSafelyReplacing(Screen.ArtistDetail.createRoute(artist.id, artist.name), Screen.ArtistDetail.route)
        keep(SearchHistoryKind.ARTIST, artist.id.toString(), artist.name, artist.effectiveImageUrl)
    }

    fun playArtist(artist: Artist) {
        player.playArtist(artist)
        keep(SearchHistoryKind.ARTIST, artist.id.toString(), artist.name, artist.effectiveImageUrl)
    }

    fun openAlbum(album: Album) {
        goToAlbum(album.id, album.title, album.albumArtUriString)
        keep(SearchHistoryKind.ALBUM, album.id.toString(), album.title, album.albumArtUriString)
    }

    fun playAlbum(album: Album) {
        player.playAlbum(album)
        keep(SearchHistoryKind.ALBUM, album.id.toString(), album.title, album.albumArtUriString)
    }

    fun openPlaylist(playlist: Playlist, picture: String?) {
        goToPlaylist(playlist.id, playlist.name, picture)
        keep(SearchHistoryKind.PLAYLIST, playlist.id, playlist.name, picture)
    }

    suspend fun playPlaylist(playlist: Playlist, nothingIn: String) {
        val songs = player.getSongs(playlist.songIds)
        if (songs.isEmpty()) {
            player.sendToast(nothingIn)
        } else {
            player.playSongs(songs, songs.first(), playlist.name)
            if (player.stablePlayerState.value.isShuffleEnabled) player.toggleShuffle()
        }
        keep(SearchHistoryKind.PLAYLIST, playlist.id, playlist.name, playlist.coverImageUri)
    }

    fun playOnline(song: OnlineSong) {
        when (song) {
            is OnlineSong.Catalog -> player.playCatalogTrack(song.id, song.title)
            is OnlineSong.Web -> player.playYouTubeMusicTrack(song.id, song.title)
        }
        keep(null, null, null, null)
    }

    /** False when the row is only words, or what it meant cannot be had: then its words are searched. */
    fun openRecent(item: SearchHistoryItem, orElse: (String) -> Unit, run: (suspend () -> Unit) -> Unit): Boolean {
        val id = item.targetId ?: return false
        val picture = item.imageUrl?.takeIf { it.isNotBlank() }
        when (item.openKind) {
            SearchHistoryKind.ARTIST -> nav.navigateSafelyReplacing(Screen.ArtistDetail.createRoute(id.toLongOrNull() ?: return false, item.title), Screen.ArtistDetail.route)
            SearchHistoryKind.ALBUM -> goToAlbum(id.toLongOrNull() ?: return false, item.title, picture)
            SearchHistoryKind.PLAYLIST -> goToPlaylist(id, item.title, picture)
            SearchHistoryKind.SONG -> run {
                val song = player.getSongs(listOf(id)).firstOrNull()
                if (song != null) player.showAndPlaySong(song, listOf(song), "Search: ${item.query}") else orElse(item.query)
            }
            SearchHistoryKind.QUERY, null -> return false
        }
        leave()
        // Used again, it goes back to the top.
        player.onSearchResultOpened(item.query, item.openKind, id, item.targetTitle, item.imageUrl)
        return true
    }

    private fun goToAlbum(id: Long, title: String, cover: String?) {
        val picture = cover?.takeIf { it.isNotBlank() }
        PageHints.putAlbum(id.toString(), PageHint(title, picture))
        if (picture != null) player.themeStateHolder.preparePageColors(picture)
        nav.navigateSafelyReplacing(Screen.AlbumDetail.createRoute(id), Screen.AlbumDetail.route)
    }

    private fun goToPlaylist(id: String, name: String, picture: String?) {
        PageHints.putPlaylist(id, PageHint(name, picture))
        if (picture != null) player.themeStateHolder.preparePageColors(picture)
        nav.navigateSafely(Screen.PlaylistDetail.createRoute(id))
    }
}

/**
 * The picture of the best match, once it has stood there for a moment. Another filter keeps it: it shows
 * the same words. Null while nothing is searched.
 */
@Composable
private fun rememberSettledPicture(found: SearchFound, showsResults: Boolean): String? {
    val picture = remember(found) { SearchCard.of(found)?.picture }
    // A page that comes back with its results has their colours from the start.
    var settled by remember { mutableStateOf(picture.takeIf { showsResults }) }
    LaunchedEffect(picture, showsResults) {
        if (!showsResults) {
            settled = null
        } else if (picture != null && (found.filter == SearchFilterType.ALL || settled == null)) {
            delay(COLOURS_WAIT_MS)
            settled = picture
        }
    }
    return settled.takeIf { showsResults }
}

// ---- The keyboard

/** Where the keyboard is going: it changes once for each way, not on every frame of it. */
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun rememberKeyboardHeight(): Dp {
    val height = with(LocalDensity.current) { WindowInsets.imeAnimationTarget.getBottom(this).toDp() }
    return if (height > LeastKeyboard) height else 0.dp
}

@Composable
private fun rememberLeaveField(): () -> Unit {
    val focus: FocusManager = LocalFocusManager.current
    val keyboard: SoftwareKeyboardController? = LocalSoftwareKeyboardController.current
    return remember(focus, keyboard) {
        {
            focus.clearFocus()
            keyboard?.hide()
        }
    }
}

/**
 * Back or a swipe that hides the keyboard leaves the field with its focus. It lets go of it, and the tiles
 * come back. Only for a keyboard that was there: with one of plastic the field keeps the focus.
 */
@Composable
private fun LetGoWithKeyboard(keyboard: Dp, hasFocus: () -> Boolean, leave: () -> Unit) {
    val isUp = keyboard > 0.dp
    var wasUp by remember { mutableStateOf(false) }
    LaunchedEffect(isUp) {
        if (!isUp && wasUp && hasFocus()) leave()
        wasUp = isUp
    }
}

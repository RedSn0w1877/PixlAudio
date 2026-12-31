@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.theveloper.pixelplay.presentation.screens

import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Trace
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import androidx.paging.compose.collectAsLazyPagingItems
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.FolderSource
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.MusicFolder
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.data.model.StorageFilter
import com.theveloper.pixelplay.data.model.toLibraryTabIdOrNull
import com.theveloper.pixelplay.data.preferences.LibraryNavigationMode
import com.theveloper.pixelplay.data.worker.SyncProgress
import com.theveloper.pixelplay.presentation.components.AdaptiveAlertDialog
import com.theveloper.pixelplay.presentation.components.AlbumMultiSelectionOptionSheet
import com.theveloper.pixelplay.presentation.components.CreateAiPlaylistDialog
import com.theveloper.pixelplay.presentation.components.EditMultipleSongsSheet
import com.theveloper.pixelplay.presentation.components.MiniPlayerBottomSpacer
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.components.MultiSelectionBottomSheet
import com.theveloper.pixelplay.presentation.components.PlaylistBottomSheet
import com.theveloper.pixelplay.presentation.components.PlaylistCreationTypeDialog
import com.theveloper.pixelplay.presentation.components.PlaylistMultiSelectionBottomSheet
import com.theveloper.pixelplay.presentation.components.ReorderTabsSheet
import com.theveloper.pixelplay.presentation.components.SongInfoBottomSheet
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.rememberPagerSlide
import com.theveloper.pixelplay.presentation.components.newlook.rememberSongListTools
import com.theveloper.pixelplay.presentation.components.rememberPlaybackRowState
import com.theveloper.pixelplay.presentation.components.resolveNavBarOccupiedHeight
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateSafely
import com.theveloper.pixelplay.presentation.navigation.navigateSafelyReplacing
import com.theveloper.pixelplay.presentation.screens.coverflow.CoverFlowAlbumsPage
import com.theveloper.pixelplay.presentation.screens.library.AlbumView
import com.theveloper.pixelplay.presentation.screens.library.Choice
import com.theveloper.pixelplay.presentation.screens.library.CompactTabs
import com.theveloper.pixelplay.presentation.screens.library.FirstReading
import com.theveloper.pixelplay.presentation.screens.library.LibraryActions
import com.theveloper.pixelplay.presentation.screens.library.LibraryAlbums
import com.theveloper.pixelplay.presentation.screens.library.LibraryArtists
import com.theveloper.pixelplay.presentation.screens.library.LibraryFolders
import com.theveloper.pixelplay.presentation.screens.library.LibraryLine
import com.theveloper.pixelplay.presentation.screens.library.LibraryLists
import com.theveloper.pixelplay.presentation.screens.library.LibraryOptions
import com.theveloper.pixelplay.presentation.screens.library.LibraryOptionsSheet
import com.theveloper.pixelplay.presentation.screens.library.LibraryPage
import com.theveloper.pixelplay.presentation.screens.library.LibraryPlaylists
import com.theveloper.pixelplay.presentation.screens.library.LibrarySongs
import com.theveloper.pixelplay.presentation.screens.library.LibraryTabsSheet
import com.theveloper.pixelplay.presentation.screens.library.LibraryTools
import com.theveloper.pixelplay.presentation.screens.library.LikedTile
import com.theveloper.pixelplay.presentation.screens.library.SyncNews
import com.theveloper.pixelplay.presentation.screens.library.WatchTransferPill
import com.theveloper.pixelplay.presentation.screens.library.WatchTransferProgressDialog
import com.theveloper.pixelplay.presentation.screens.library.countText
import com.theveloper.pixelplay.presentation.screens.library.firstCirclePage
import com.theveloper.pixelplay.presentation.screens.library.inFolderOrder
import com.theveloper.pixelplay.presentation.screens.library.nearestCirclePage
import com.theveloper.pixelplay.presentation.screens.library.orderName
import com.theveloper.pixelplay.presentation.viewmodel.AiAvailability
import com.theveloper.pixelplay.presentation.viewmodel.LibraryViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlayerSheetState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SongInfoBottomSheetViewModel
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import java.io.File
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Also the lower corners of the playlists in the "add to playlist" sheet. */
val PlayerSheetCollapsedCornerRadius = 32.dp
private const val MAX_ALBUM_MULTI_SELECTION = 6
private const val PULL_REFRESH_MIN_VISIBLE_MS = 900L
private const val PULL_REFRESH_MAX_VISIBLE_MS = 1_500L
private const val INLINE_SYNC_MIN_VISIBLE_MS = 600L

/** The library is usually there sooner than this: "reading" would only flash. */
private const val FIRST_READING_WAIT_MS = 500L

private data class LibraryScreenPlayerProjection(
    val currentFolder: MusicFolder? = null,
    val folderSourceRootPath: String = "",
    val folderSource: FolderSource = FolderSource.INTERNAL,
    val isFoldersPlaylistView: Boolean = false,
    val currentStorageFilter: StorageFilter = StorageFilter.ALL,
    val currentSongSortOption: SortOption = SortOption.SongDateAdded,
    val currentAlbumSortOption: SortOption = SortOption.AlbumDateAdded,
    val currentArtistSortOption: SortOption = SortOption.ArtistDateAdded,
    val currentFavoriteSortOption: SortOption = SortOption.LikedSongDateLiked,
    val currentFolderSortOption: SortOption = SortOption.FolderNameAZ,
    val isAlbumsListView: Boolean = false,
    val isAlbumsCoverFlow: Boolean = false,
    val isSdCardAvailable: Boolean = false,
    val musicFolders: ImmutableList<MusicFolder> = persistentListOf(),
    val isLoadingLibraryCategories: Boolean = true,
    val isSyncingLibrary: Boolean = false,
    val isLoadingInitialSongs: Boolean = true,
    val hideLocalMedia: Boolean = false
)

private fun PlayerUiState.toLibraryScreenProjection(): LibraryScreenPlayerProjection =
    LibraryScreenPlayerProjection(
        currentFolder = currentFolder,
        folderSourceRootPath = folderSourceRootPath,
        folderSource = folderSource,
        isFoldersPlaylistView = isFoldersPlaylistView,
        currentStorageFilter = currentStorageFilter,
        currentSongSortOption = currentSongSortOption,
        currentAlbumSortOption = currentAlbumSortOption,
        currentArtistSortOption = currentArtistSortOption,
        currentFavoriteSortOption = currentFavoriteSortOption,
        currentFolderSortOption = currentFolderSortOption,
        isAlbumsListView = isAlbumsListView,
        isAlbumsCoverFlow = isAlbumsCoverFlow,
        isSdCardAvailable = isSdCardAvailable,
        musicFolders = musicFolders,
        isLoadingLibraryCategories = isLoadingLibraryCategories,
        isSyncingLibrary = isSyncingLibrary,
        isLoadingInitialSongs = isLoadingInitialSongs,
        hideLocalMedia = hideLocalMedia
    )

@RequiresApi(Build.VERSION_CODES.R)
@OptIn(ExperimentalPermissionsApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun LibraryScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    libraryViewModel: LibraryViewModel = hiltViewModel(),
    songInfoBottomSheetViewModel: SongInfoBottomSheetViewModel = hiltViewModel()
) {
    // La recolección de estados de alto nivel se mantiene mínima.
    val context = LocalContext.current
    val lastTabIndex by playerViewModel.lastLibraryTabIndexFlow.collectAsStateWithLifecycle()
    val favoriteIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    // Cover Flow (owner item 5): turning a phone to landscape on Library > Albums expands it full screen, like the
    // iPod. Only on the turn itself (not when Library is shown already in landscape), only on phones, only on the
    // Albums tab (in any of its views), and not under the open player.
    val libraryConfiguration = LocalConfiguration.current
    val libraryLandscape = libraryConfiguration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val libraryOnPhone = libraryConfiguration.smallestScreenWidthDp < 600
    var lastLibraryLandscape by rememberSaveable { mutableStateOf(libraryLandscape) }
    LaunchedEffect(libraryLandscape) {
        val turned = libraryLandscape && !lastLibraryLandscape
        lastLibraryLandscape = libraryLandscape
        if (turned && libraryOnPhone &&
            navController.currentDestination?.route == Screen.Library.route &&
            playerViewModel.currentLibraryTabId.value == LibraryTabId.ALBUMS &&
            playerViewModel.sheetState.value == PlayerSheetState.COLLAPSED
        ) {
            navController.navigateSafely(Screen.CoverFlow.createRoute(rotated = true))
        }
    }
    val syncManager = playerViewModel.syncManager
    var isRefreshing by remember { mutableStateOf(false) }
    // The pull-to-refresh spinner is reserved for user gestures. Automatic sync
    // and long-running refresh work show as a thin line over the lists (SyncNews), so they stay put.
    val isFetchingChanges by syncManager.isFetchingChanges
        .collectAsStateWithLifecycle(initialValue = false)
    val isSyncing by syncManager.isSyncing
        .collectAsStateWithLifecycle(initialValue = false)
    // NOTE: syncProgress is NOT collected here. It is collected inside SyncNews and FirstReading
    // to avoid triggering recomposition of the entire LibraryScreen on every progress tick.

    var showSongInfoBottomSheet by remember { mutableStateOf(false) }
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    var playlistSheetSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    val selectedSongForInfo by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()
    val tabTitles by playerViewModel.libraryTabsFlow.collectAsStateWithLifecycle()
    val currentTabId by playerViewModel.currentLibraryTabId.collectAsStateWithLifecycle()
    val libraryNavigationMode by playerViewModel.libraryNavigationMode.collectAsStateWithLifecycle()
    val isCompactNavigation = libraryNavigationMode == LibraryNavigationMode.COMPACT_PILL
    val tabCount = tabTitles.size.coerceAtLeast(1)
    val normalizedLastTabIndex = lastTabIndex.mod(tabCount)
    val pagerState = if (isCompactNavigation) {
        rememberPagerState(initialPage = firstCirclePage(tabCount, normalizedLastTabIndex)) { Int.MAX_VALUE }
    } else {
        rememberPagerState(initialPage = normalizedLastTabIndex) { tabCount }
    }
    // In the compact mode the pages go round in a circle, so a page is not a tab.
    val tabAt: (Int) -> Int = remember(tabCount, isCompactNavigation) {
        { page -> if (isCompactNavigation) page.mod(tabCount) else page.coerceIn(0, tabCount - 1) }
    }
    val currentTabIndex by remember(pagerState, tabAt) { derivedStateOf { tabAt(pagerState.currentPage) } }
    val isSortSheetVisible by playerViewModel.isSortingSheetVisible.collectAsStateWithLifecycle()
    val isSendingToWatch by songInfoBottomSheetViewModel.isSendingToWatch.collectAsStateWithLifecycle()
    val activeWatchTransfer by songInfoBottomSheetViewModel.activeWatchTransfer.collectAsStateWithLifecycle()
    var showWatchTransferDialog by remember { mutableStateOf(false) }
    val canNavigateBackInFolders by remember(playerViewModel) {
        playerViewModel.playerUiState
            .map { uiState -> uiState.currentFolder != null && uiState.folderBackGestureNavigationEnabled }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val hasActiveAiProviderApiKey by playerViewModel.hasActiveAiProviderApiKey.collectAsStateWithLifecycle()
    // Only why AI is off and whether a cloud key is missing: the raw availability changes with
    // every Gemini Nano download progress update, which would recompose the whole Library screen.
    val aiBlockedReason by remember(playerViewModel) {
        playerViewModel.aiAvailability
            .map { availability ->
                availability.reasonRes to
                    (availability is AiAvailability.NeedsCloudSetup)
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = Pair<Int?, Boolean>(null, false))
    val isGeneratingAiPlaylist by playerViewModel.isGeneratingAiPlaylist.collectAsStateWithLifecycle()
    val aiError by playerViewModel.aiError.collectAsStateWithLifecycle()
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showPlaylistCreationTypeDialog by remember { mutableStateOf(false) }
    var showCreateAiPlaylistDialog by remember { mutableStateOf(false) }
    var aiGenerationRequestedFromDialog by remember { mutableStateOf(false) }

    val m3uImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { playlistViewModel.importM3u(it) }
    }

    var showReorderTabsSheet by remember { mutableStateOf(false) }
    var showTabSwitcherSheet by remember { mutableStateOf(false) }

    LaunchedEffect(activeWatchTransfer?.requestId) {
        if (activeWatchTransfer == null) {
            showWatchTransferDialog = false
        }
    }

    // Multi-selection state
    val multiSelectionState = playerViewModel.multiSelectionStateHolder
    val selectedSongs by multiSelectionState.selectedSongs.collectAsStateWithLifecycle()
    val isSelectionMode by multiSelectionState.isSelectionMode.collectAsStateWithLifecycle()
    val selectedSongIds by multiSelectionState.selectedSongIds.collectAsStateWithLifecycle()
    var showMultiSelectionSheet by remember { mutableStateOf(false) }
    var selectedAlbums by remember { mutableStateOf<List<Album>>(emptyList()) }
    val selectedAlbumIds = remember(selectedAlbums) { selectedAlbums.map { it.id }.toSet() }
    val isAlbumSelectionMode = selectedAlbums.isNotEmpty()
    var showAlbumMultiSelectionSheet by remember { mutableStateOf(false) }
    var showBatchEditSheet by remember { mutableStateOf(false) }

    val songChoice = remember(isSelectionMode, selectedSongIds) {
        Choice(isSelectionMode, selectedSongIds, multiSelectionState::getSelectionIndex)
    }
    val toggleAlbumSelection: (Album) -> Unit = remember(selectedAlbums, playerViewModel, context) {
        { album ->
            val existingIndex = selectedAlbums.indexOfFirst { it.id == album.id }
            if (existingIndex >= 0) {
                selectedAlbums = selectedAlbums.toMutableList().also { it.removeAt(existingIndex) }
            } else if (selectedAlbums.size >= MAX_ALBUM_MULTI_SELECTION) {
                playerViewModel.sendToast(context.getString(R.string.library_toast_max_albums_selection, MAX_ALBUM_MULTI_SELECTION))
            } else {
                selectedAlbums = selectedAlbums + album
            }
        }
    }

    val albumChoice = remember(selectedAlbums) {
        Choice(selectedAlbums.isNotEmpty(), selectedAlbumIds) { id -> selectedAlbums.indexOfFirst { it.id == id } + 1 }
    }

    // Playlist multi-selection state and callbacks
    val playlistMultiSelectionState = playerViewModel.playlistSelectionStateHolder
    val selectedPlaylists by playlistMultiSelectionState.selectedPlaylists.collectAsStateWithLifecycle()
    val selectedPlaylistIds by playlistMultiSelectionState.selectedPlaylistIds.collectAsStateWithLifecycle()
    val isPlaylistSelectionMode by playlistMultiSelectionState.isSelectionMode.collectAsStateWithLifecycle()
    var showPlaylistMultiSelectionSheet by remember { mutableStateOf(false) }
    var showMergePlaylistDialog by remember { mutableStateOf(false) }
    var pendingMergePlaylistIds by remember { mutableStateOf(emptyList<String>()) }

    val playlistChoice = remember(isPlaylistSelectionMode, selectedPlaylists) {
        Choice(isPlaylistSelectionMode, selectedPlaylistIds) { id -> selectedPlaylists.indexOfFirst { it.id == id } + 1 }
    }

    val stableOnMoreOptionsClick: (Song) -> Unit = remember {
        { song ->
            playerViewModel.selectSongForInfo(song)
            showSongInfoBottomSheet = true
        }
    }
    // Pull-to-refresh uses incremental sync for speed. The spinner gives manual
    // refreshes a short tactile confirmation, then longer work hands off to the
    // inline sync indicator.
    var isMinDelayActive by remember { mutableStateOf(false) }
    var refreshGeneration by remember { mutableStateOf(0) }

    val onRefresh: () -> Unit = remember(scope, syncManager) {
        {
            val currentRefreshGeneration = refreshGeneration + 1
            refreshGeneration = currentRefreshGeneration
            isMinDelayActive = true
            isRefreshing = true
            syncManager.incrementalSync()
            scope.launch {
                delay(PULL_REFRESH_MIN_VISIBLE_MS)
                if (currentRefreshGeneration != refreshGeneration) return@launch
                isMinDelayActive = false
                // If the changes phase already finished while the tactile minimum was
                // still active, hide the spinner now.
                val stillFetching = syncManager.isFetchingChanges.first()
                if (!stillFetching) {
                    isRefreshing = false
                    return@launch
                }

                val remainingVisibleMs =
                    (PULL_REFRESH_MAX_VISIBLE_MS - PULL_REFRESH_MIN_VISIBLE_MS)
                        .coerceAtLeast(0L)
                if (remainingVisibleMs > 0L) {
                    delay(remainingVisibleMs)
                }
                if (currentRefreshGeneration != refreshGeneration) return@launch
                // Long-running refresh work continues through the inline indicator.
                isRefreshing = false
            }
        }
    }

    LaunchedEffect(isFetchingChanges) {
        if (!isFetchingChanges && !isMinDelayActive) {
            isRefreshing = false
        }
    }

    // Minimum-visible gate for the inline sync indicator. It covers automatic
    // startup syncs and manual refreshes once the pull spinner has handed off.
    // Fast no-op phases finish in tens of milliseconds, so the small linear bar is
    // held briefly to avoid single-frame flicker.
    var inlineSyncVisible by remember { mutableStateOf(false) }
    var inlineSyncShownAt by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(isSyncing, isRefreshing) {
        if (isSyncing && !isRefreshing) {
            if (!inlineSyncVisible) {
                inlineSyncShownAt = System.currentTimeMillis()
                inlineSyncVisible = true
            }
        } else if (isRefreshing) {
            inlineSyncVisible = false
            inlineSyncShownAt = null
        } else if (inlineSyncVisible) {
            val shownAt = inlineSyncShownAt
            val elapsed = if (shownAt != null) {
                System.currentTimeMillis() - shownAt
            } else {
                INLINE_SYNC_MIN_VISIBLE_MS
            }
            val remaining = INLINE_SYNC_MIN_VISIBLE_MS - elapsed
            if (remaining > 0) {
                delay(remaining)
            }
            // If sync flipped back to visible during the delay this LaunchedEffect
            // is cancelled and re-runs, so reaching this line means we should hide.
            inlineSyncVisible = false
            inlineSyncShownAt = null
        }
    }

    // P1-1: derivedStateOf ensures BackHandler only recomposes when the boolean RESULT changes,
    // not every time any individual selection state emits.
    val hasSelectionInCurrentTab by remember {
        derivedStateOf {
            when (currentTabId) {
                LibraryTabId.PLAYLISTS -> isPlaylistSelectionMode
                // The list itself: a value read outside would stay what it was when this was remembered.
                LibraryTabId.ALBUMS -> selectedAlbums.isNotEmpty()
                LibraryTabId.SONGS,
                LibraryTabId.LIKED,
                LibraryTabId.FOLDERS -> isSelectionMode
                LibraryTabId.ARTISTS -> false
            }
        }
    }
    val canHandleFolderBack by remember {
        derivedStateOf {
            currentTabId == LibraryTabId.FOLDERS &&
                    canNavigateBackInFolders &&
                    !isSortSheetVisible
        }
    }

    BackHandler(enabled = hasSelectionInCurrentTab || canHandleFolderBack) {
        when {
            hasSelectionInCurrentTab -> {
                when (currentTabId) {
                    LibraryTabId.PLAYLISTS -> {
                        playlistMultiSelectionState.clearSelection()
                        showPlaylistMultiSelectionSheet = false
                        showMergePlaylistDialog = false
                        pendingMergePlaylistIds = emptyList()
                    }

                    LibraryTabId.ALBUMS -> {
                        selectedAlbums = emptyList()
                        showAlbumMultiSelectionSheet = false
                    }

                    LibraryTabId.SONGS,
                    LibraryTabId.LIKED,
                    LibraryTabId.FOLDERS -> {
                        multiSelectionState.clearSelection()
                        showMultiSelectionSheet = false
                    }

                    LibraryTabId.ARTISTS -> Unit
                }
            }

            canHandleFolderBack -> {
                playerViewModel.navigateBackFolder()
            }
        }
    }

    // Feedback for Playlist Creation
    LaunchedEffect(Unit) {
        playlistViewModel.playlistCreationEvent.collect { success ->
            if (success) {
                showCreatePlaylistDialog = false
                Toast.makeText(context, context.getString(R.string.library_toast_playlist_created), Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(
        showCreateAiPlaylistDialog,
        aiGenerationRequestedFromDialog,
        isGeneratingAiPlaylist,
        aiError
    ) {
        if (!showCreateAiPlaylistDialog || !aiGenerationRequestedFromDialog || isGeneratingAiPlaylist) {
            return@LaunchedEffect
        }

        if (aiError == null) {
            showCreateAiPlaylistDialog = false
            playerViewModel.clearAiPlaylistError()
        }
        aiGenerationRequestedFromDialog = false
    }

    LaunchedEffect(hasActiveAiProviderApiKey, showCreateAiPlaylistDialog) {
        if (!hasActiveAiProviderApiKey && showCreateAiPlaylistDialog) {
            showCreateAiPlaylistDialog = false
            aiGenerationRequestedFromDialog = false
            playerViewModel.clearAiPlaylistError()
        }
    }
    // La lógica de carga diferida (lazy loading) se mantiene.
    LaunchedEffect(Unit) {
        Trace.beginSection("LibraryScreen.InitialTabLoad")
        playerViewModel.onLibraryTabSelected(normalizedLastTabIndex)
        Trace.endSection()
    }

    LaunchedEffect(currentTabIndex) {
        Trace.beginSection("LibraryScreen.PageChangeTabLoad")
        playerViewModel.onLibraryTabSelected(currentTabIndex)
        Trace.endSection()

        // Clear selection when switching tabs
        multiSelectionState.clearSelection()
        playlistMultiSelectionState.clearSelection()
        selectedAlbums = emptyList()
        showMultiSelectionSheet = false
        showPlaylistMultiSelectionSheet = false
        showAlbumMultiSelectionSheet = false
    }


    val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val navBarCompactMode by playerViewModel.navBarCompactMode.collectAsStateWithLifecycle()
    val bottomBarHeightDp = resolveNavBarOccupiedHeight(systemNavBarInset, navBarCompactMode)

    // ---- What the page shows
    val playerUiState by remember(playerViewModel) {
        playerViewModel.playerUiState
            .map { uiState -> uiState.toLibraryScreenProjection() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = LibraryScreenPlayerProjection())
    val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
    val instrumentalOnly by playerViewModel.instrumentalizedOnly.collectAsStateWithLifecycle()
    val isLibraryLoading by libraryViewModel.isLoadingLibrary.collectAsStateWithLifecycle()
    val artistsAsList by libraryViewModel.artistsAsList.collectAsStateWithLifecycle()
    val playlistsAsList by libraryViewModel.playlistsAsList.collectAsStateWithLifecycle()
    val newestAlbumCover by libraryViewModel.newestAlbumCover.collectAsStateWithLifecycle()
    val likedCover by libraryViewModel.likedCover.collectAsStateWithLifecycle()
    val likedCount by libraryViewModel.likedCount.collectAsStateWithLifecycle()
    val hasCurrentSong by remember(playerViewModel) {
        playerViewModel.stablePlayerState
            .map { state -> state.currentSong != null && state.currentSong != Song.emptySong() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    val themes = playerViewModel.themeStateHolder
    val cover = rememberCoverPage(newestAlbumCover, peek = themes::peekPlayerSchemes, make = themes::pageSchemes)
    val colors = cover.colors
    val reduceMotion = rememberReduceMotion()
    val tabs = remember(tabTitles) { tabTitles.map { it.toLibraryTabIdOrNull() ?: LibraryTabId.SONGS } }
    val slide = rememberPagerSlide(pagerState) { reduceMotion }

    val isLibraryContentEmpty by remember(playerViewModel) {
        combine(playerViewModel.songCountFlow, playerViewModel.albumsFlow, playerViewModel.artistsFlow) { songCount, albums, artists ->
            songCount == 0 && albums.isEmpty() && artists.isEmpty()
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = true)
    val isFirstReading = isLibraryContentEmpty &&
        (playerUiState.isSyncingLibrary || playerUiState.isLoadingInitialSongs || playerUiState.isLoadingLibraryCategories)
    val showFirstReading by produceState(false, isFirstReading) {
        if (isFirstReading) delay(FIRST_READING_WAIT_MS)
        value = isFirstReading
    }

    // How long each list is. The lists say it themselves, so it is right with every filter, and the
    // number is still there when the page comes back.
    val lists = remember { LibraryLists() }
    fun orderOf(tab: LibraryTabId): SortOption = when (tab) {
        LibraryTabId.SONGS -> playerUiState.currentSongSortOption
        LibraryTabId.ALBUMS -> playerUiState.currentAlbumSortOption
        LibraryTabId.ARTISTS -> playerUiState.currentArtistSortOption
        LibraryTabId.PLAYLISTS -> playlistUiState.currentPlaylistSortOption
        LibraryTabId.LIKED -> playerUiState.currentFavoriteSortOption
        LibraryTabId.FOLDERS -> playerUiState.currentFolderSortOption
    }
    val lineOf: @Composable (LibraryTabId) -> LibraryLine = { tab ->
        val coverFlow = tab == LibraryTabId.ALBUMS && playerUiState.isAlbumsCoverFlow
        val filtered = tab == LibraryTabId.SONGS && instrumentalOnly
        val count = when (tab) {
            LibraryTabId.PLAYLISTS -> playlistUiState.playlists.size
            LibraryTabId.FOLDERS -> playerUiState.currentFolder?.totalSongCount ?: playerUiState.musicFolders.size
            // Cover Flow has a list of its own.
            LibraryTabId.ALBUMS -> lists.counts[tab] ?: if (coverFlow) playerViewModel.albumsFlow.collectAsStateWithLifecycle().value.size else null
            else -> lists.counts[tab]
        }
        val words = when (tab) {
            LibraryTabId.SONGS, LibraryTabId.LIKED -> R.plurals.library_count_songs
            LibraryTabId.ALBUMS -> R.plurals.library_count_albums
            LibraryTabId.ARTISTS -> R.plurals.library_count_artists
            LibraryTabId.PLAYLISTS -> R.plurals.library_count_playlists
            LibraryTabId.FOLDERS -> if (playerUiState.currentFolder == null) R.plurals.library_count_folders else R.plurals.library_count_songs
        }
        // An empty list has nothing to put in order. A filter that leaves nothing has to stay in reach.
        if (showFirstReading || count == 0 && !filtered) LibraryLine() else LibraryLine(
            count = if (count == null) "" else countText(words, count),
            order = when {
                // Cover Flow is always A to Z: its letters say where one is.
                coverFlow -> stringResource(R.string.library_view_mode_cover_flow)
                filtered -> "${orderName(orderOf(tab))} · ${stringResource(R.string.library_filter_instrumental)}"
                else -> orderName(orderOf(tab))
            },
            tools = when (tab) {
                LibraryTabId.SONGS, LibraryTabId.LIKED -> LibraryTools.PLAY
                LibraryTabId.FOLDERS -> if (playerUiState.currentFolder?.songs.isNullOrEmpty()) LibraryTools.NONE else LibraryTools.PLAY
                else -> LibraryTools.VIEW
            },
            list = when (tab) {
                LibraryTabId.ALBUMS -> if (coverFlow) null else playerUiState.isAlbumsListView
                LibraryTabId.ARTISTS -> artistsAsList
                else -> playlistsAsList
            },
            canPlay = count != null,
        )
    }

    // ---- What it does
    val songTools = rememberSongListTools(
        onPlay = playerViewModel::showAndPlaySongFromLibrary,
        onChoose = multiSelectionState::toggleSelection,
        onMore = stableOnMoreOptionsClick,
    )
    val likedTools = rememberSongListTools(
        onPlay = playerViewModel::showAndPlaySongFromFavorites,
        onChoose = multiSelectionState::toggleSelection,
        onMore = stableOnMoreOptionsClick,
    )
    val folderName = playerUiState.currentFolder?.name ?: stringResource(R.string.library_folder_name_fallback)
    val folderSongs = remember(playerUiState.currentFolder, playerUiState.currentFolderSortOption) {
        playerUiState.currentFolder?.songs.orEmpty().inFolderOrder(playerUiState.currentFolderSortOption)
    }
    val folderTools = rememberSongListTools(
        onPlay = { playerViewModel.showAndPlaySong(it, folderSongs, folderName) },
        onChoose = multiSelectionState::toggleSelection,
        onMore = stableOnMoreOptionsClick,
    )
    val playLiked: suspend () -> Unit = {
        (lists.first(LibraryTabId.LIKED) ?: playerViewModel.getSongsForCurrentFavoriteSelection().firstOrNull())
            ?.let { playerViewModel.showAndPlaySongFromFavorites(it) }
    }
    val playSongs: suspend () -> Unit = {
        (lists.first(LibraryTabId.SONGS) ?: playerViewModel.getSongsForCurrentLibrarySelection().firstOrNull())
            ?.let { playerViewModel.showAndPlaySongFromLibrary(it) }
    }
    fun chooseAll() {
        when (currentTabId) {
            LibraryTabId.PLAYLISTS -> playlistMultiSelectionState.selectAll(playlistUiState.playlists)
            LibraryTabId.ALBUMS -> {
                val room = MAX_ALBUM_MULTI_SELECTION - selectedAlbums.size
                if (room <= 0) {
                    playerViewModel.sendToast(context.getString(R.string.library_toast_max_albums_selection, MAX_ALBUM_MULTI_SELECTION))
                } else {
                    selectedAlbums = selectedAlbums + playerViewModel.albumsFlow.value.filterNot { it.id in selectedAlbumIds }.take(room)
                }
            }
            LibraryTabId.LIKED -> scope.launch { multiSelectionState.selectAll(playerViewModel.getSongsForCurrentFavoriteSelection()) }
            LibraryTabId.SONGS -> scope.launch { multiSelectionState.selectAll(playerViewModel.getSongsForCurrentLibrarySelection()) }
            LibraryTabId.FOLDERS -> multiSelectionState.selectAll(folderSongs)
            LibraryTabId.ARTISTS -> Unit
        }
    }
    val actions = remember { LibraryActions() }
    SideEffect {
        actions.follow(LibraryActions(
            onNewPlaylist = { showPlaylistCreationTypeDialog = true },
            onImport = { m3uImportLauncher.launch("audio/x-mpegurl") },
            onArrangeTabs = { showReorderTabsSheet = true },
            onSettings = { navController.navigateSafely(Screen.Settings.route) },
            onShuffle = { tab -> if (tab == LibraryTabId.LIKED) playerViewModel.shuffleFavoriteSongs() else playerViewModel.shuffleAllSongs() },
            onPlay = { tab ->
                when (tab) {
                    LibraryTabId.LIKED -> scope.launch { playLiked() }
                    LibraryTabId.FOLDERS -> folderSongs.firstOrNull()?.let { folderTools.onPlay(it) }
                    else -> scope.launch { playSongs() }
                }
            },
            onListView = { tab, list ->
                when (tab) {
                    LibraryTabId.ALBUMS -> playerViewModel.setAlbumsListView(list)
                    LibraryTabId.ARTISTS -> libraryViewModel.setArtistsAsList(list)
                    else -> libraryViewModel.setPlaylistsAsList(list)
                }
            },
            onOptions = { playerViewModel.showSortingSheet() },
            onChooseAll = ::chooseAll,
            onMoreForChosen = {
                when (currentTabId) {
                    LibraryTabId.PLAYLISTS -> showPlaylistMultiSelectionSheet = true
                    LibraryTabId.ALBUMS -> showAlbumMultiSelectionSheet = true
                    else -> showMultiSelectionSheet = true
                }
            },
            onStopChoosing = {
                multiSelectionState.clearSelection()
                playlistMultiSelectionState.clearSelection()
                selectedAlbums = emptyList()
            },
        ))
    }

    // ---- To the playing song
    val likedRows = remember { MutableSharedFlow<Int>(extraBufferCapacity = 1) }
    var wantedFolderSong by remember { mutableStateOf<String?>(null) }
    val goToPlaying: (() -> Unit)? = when {
        !hasCurrentSong -> null
        currentTabId == LibraryTabId.SONGS -> playerViewModel::requestLocateCurrentSong
        currentTabId == LibraryTabId.LIKED -> {
            {
                scope.launch {
                    val playing = playerViewModel.stablePlayerState.value.currentSong?.id
                    val row = playerViewModel.getSongsForCurrentFavoriteSelection().indexOfFirst { it.id == playing }
                    if (row >= 0) likedRows.emit(row)
                    else playerViewModel.sendToast(context.getString(R.string.player_view_model_song_not_found_in_list))
                }
            }
        }
        currentTabId == LibraryTabId.FOLDERS && !playerUiState.isFoldersPlaylistView -> {
            {
                playerViewModel.stablePlayerState.value.currentSong?.let { song ->
                    // Its own folder first, if another one is open.
                    if (folderSongs.none { it.id == song.id }) {
                        song.path.takeIf { it.startsWith("/") }?.let { File(it).parentFile?.path }?.let(playerViewModel::navigateToFolder)
                    }
                    wantedFolderSong = song.id
                }
            }
        }
        else -> null
    }

    val syncProgress: @Composable () -> State<SyncProgress> = {
        syncManager.syncProgress.collectAsStateWithLifecycle(initialValue = SyncProgress())
    }
    val playbackRowState = rememberPlaybackRowState(playerViewModel.stablePlayerState)
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val bars = bottomBarHeightDp + if (hasCurrentSong) MiniPlayerHeight + MiniPlayerBottomSpacer else 0.dp

    LibraryPage(
        tabs = tabs,
        pager = pagerState,
        tabAt = tabAt,
        slide = slide.takeIf { !isCompactNavigation },
        lineOf = lineOf,
        chosen = when {
            currentTabId == LibraryTabId.PLAYLISTS && isPlaylistSelectionMode -> selectedPlaylists.size
            currentTabId == LibraryTabId.ALBUMS && isAlbumSelectionMode -> selectedAlbums.size
            isSelectionMode -> selectedSongs.size
            else -> null
        },
        cover = cover,
        actions = actions,
        reduceMotion = reduceMotion,
        insets = insets,
        bars = bars,
        compactTabs = {
            CompactTabs(tabs.getOrElse(currentTabIndex) { LibraryTabId.SONGS }, tabs.size, currentTabIndex, showTabSwitcherSheet, { showTabSwitcherSheet = true }, colors)
        },
        beside = if (!isSendingToWatch) null else {
            { WatchTransferPill(activeWatchTransfer?.progress ?: 0f, activeWatchTransfer != null, { showWatchTransferDialog = true }, colors) }
        },
        news = { SyncNews(inlineSyncVisible && !isLibraryContentEmpty, syncProgress, colors) },
        instead = if (!showFirstReading) null else ({ FirstReading(syncProgress, colors, bars) }),
    ) { tab, padding ->
        when (tab) {
            LibraryTabId.SONGS -> {
                val songs = libraryViewModel.songsPagingFlow.collectAsLazyPagingItems()
                lists.Watch(tab, songs, isLibraryLoading)
                LibrarySongs(
                    tab = tab,
                    songs = songs,
                    isReading = isLibraryLoading,
                    order = playerUiState.currentSongSortOption,
                    storageFilter = playerUiState.currentStorageFilter,
                    playback = playbackRowState,
                    choice = songChoice,
                    tools = songTools,
                    colors = colors,
                    padding = padding,
                    refreshing = isRefreshing,
                    onRefresh = {
                        onRefresh()
                        songs.refresh()
                    },
                    wanted = playerViewModel.scrollToIndexEvent,
                )
            }

            LibraryTabId.LIKED -> {
                val songs = libraryViewModel.favoritesPagingFlow.collectAsLazyPagingItems()
                lists.Watch(tab, songs, isReading = false)
                LibrarySongs(
                    tab = tab,
                    songs = songs,
                    isReading = false,
                    order = playerUiState.currentFavoriteSortOption,
                    storageFilter = playerUiState.currentStorageFilter,
                    playback = playbackRowState,
                    choice = songChoice,
                    tools = likedTools,
                    colors = colors,
                    padding = padding,
                    refreshing = isRefreshing,
                    onRefresh = {
                        onRefresh()
                        songs.refresh()
                    },
                    wanted = likedRows,
                )
            }

            LibraryTabId.ALBUMS -> if (playerUiState.isAlbumsCoverFlow) {
                PageTheme(colors) {
                    CoverFlowAlbumsPage(playerViewModel = playerViewModel, bottomPadding = bars + 12.dp, modifier = Modifier.fillMaxSize())
                }
            } else {
                val albums = libraryViewModel.albumsPagingFlow.collectAsLazyPagingItems()
                lists.Watch(tab, albums, playerUiState.isLoadingLibraryCategories)
                LibraryAlbums(
                    albums = albums,
                    list = playerUiState.isAlbumsListView,
                    isReading = playerUiState.isLoadingLibraryCategories,
                    order = playerUiState.currentAlbumSortOption,
                    storageFilter = playerUiState.currentStorageFilter,
                    choice = albumChoice,
                    onOpen = { navController.navigateSafelyReplacing(Screen.AlbumDetail.createRoute(it.id), Screen.AlbumDetail.route) },
                    onChoose = toggleAlbumSelection,
                    colors = colors,
                    padding = padding,
                    refreshing = isRefreshing,
                    onRefresh = onRefresh,
                )
            }

            LibraryTabId.ARTISTS -> {
                val artists = libraryViewModel.artistsPagingFlow.collectAsLazyPagingItems()
                lists.Watch(tab, artists, playerUiState.isLoadingLibraryCategories)
                LibraryArtists(
                    artists = artists,
                    list = artistsAsList,
                    isReading = playerUiState.isLoadingLibraryCategories,
                    order = playerUiState.currentArtistSortOption,
                    storageFilter = playerUiState.currentStorageFilter,
                    onOpen = { navController.navigateSafelyReplacing(Screen.ArtistDetail.createRoute(it.id), Screen.ArtistDetail.route) },
                    colors = colors,
                    padding = padding,
                    refreshing = isRefreshing,
                    onRefresh = onRefresh,
                )
            }

            // Nothing for the moment until the liked songs are counted: their tile stands over all others.
            LibraryTabId.PLAYLISTS -> likedCount?.let { liked ->
                LibraryPlaylists(
                    playlists = playlistUiState.playlists,
                    liked = if (LibraryTabId.LIKED !in tabs || liked == 0) null else LikedTile(liked, likedCover),
                    list = playlistsAsList,
                    isReading = playlistUiState.isLoading,
                    order = playlistUiState.currentPlaylistSortOption,
                    style = themes.paletteStyle,
                    songsOf = playerViewModel::observeSongs,
                    choice = playlistChoice,
                    onOpen = { navController.navigateSafely(Screen.PlaylistDetail.createRoute(it.id)) },
                    onOpenLiked = {
                        val at = tabs.indexOf(LibraryTabId.LIKED)
                        if (isCompactNavigation) scope.launch { pagerState.animateScrollToPage(nearestCirclePage(pagerState.currentPage, at, tabs.size)) }
                        else slide.goTo(at)
                    },
                    onChoose = playlistMultiSelectionState::toggleSelection,
                    onOrder = playlistViewModel::savePlaylistOrder,
                    colors = colors,
                    padding = padding,
                    refreshing = isRefreshing,
                    onRefresh = onRefresh,
                )
            }

            LibraryTabId.FOLDERS -> LibraryFolders(
                folders = playerUiState.musicFolders,
                openFolder = playerUiState.currentFolder,
                asPlaylists = playerUiState.isFoldersPlaylistView,
                rootPath = playerUiState.folderSourceRootPath.ifBlank { Environment.getExternalStorageDirectory().path },
                rootName = playerUiState.folderSource.displayName,
                isReading = playerUiState.isLoadingLibraryCategories,
                order = playerUiState.currentFolderSortOption,
                playback = playbackRowState,
                choice = songChoice,
                tools = folderTools,
                onOpen = playerViewModel::navigateToFolder,
                onOpenAsPlaylist = { folder ->
                    navController.navigateSafelyReplacing(
                        route = Screen.PlaylistDetail.createRoute("${PlaylistViewModel.FOLDER_PLAYLIST_PREFIX}${Uri.encode(folder.path)}"),
                        patternToPop = Screen.PlaylistDetail.route,
                    )
                },
                onUp = playerViewModel::navigateBackFolder,
                colors = colors,
                padding = padding,
                refreshing = isRefreshing,
                onRefresh = onRefresh,
                wantedSong = wantedFolderSong,
                onFoundSong = { wantedFolderSong = null },
            )
        }
    }

    if (isSortSheetVisible) {
        val availableSortOptions by playerViewModel.availableSortOptions.collectAsStateWithLifecycle()
        val orders = remember(availableSortOptions, currentTabId) {
            (listOf(currentTabId.defaultSort).filter { default -> availableSortOptions.none { it.storageKey == default.storageKey } } + availableSortOptions)
                .distinctBy { it.storageKey }
        }
        LibraryOptionsSheet(
            tab = currentTabId,
            options = LibraryOptions(
                orders = orders,
                order = orders.firstOrNull { it.storageKey == orderOf(currentTabId).storageKey } ?: currentTabId.defaultSort,
                onOrder = { option ->
                    when (currentTabId) {
                        LibraryTabId.SONGS -> playerViewModel.sortSongs(option)
                        LibraryTabId.ALBUMS -> playerViewModel.sortAlbums(option)
                        LibraryTabId.ARTISTS -> playerViewModel.sortArtists(option)
                        LibraryTabId.PLAYLISTS -> playlistViewModel.sortPlaylists(option)
                        LibraryTabId.LIKED -> playerViewModel.sortFavoriteSongs(option)
                        LibraryTabId.FOLDERS -> playerViewModel.sortFolders(option)
                    }
                },
                albumView = when {
                    playerUiState.isAlbumsCoverFlow -> AlbumView.COVER_FLOW
                    playerUiState.isAlbumsListView -> AlbumView.LIST
                    else -> AlbumView.GRID
                },
                onAlbumView = { if (it == AlbumView.COVER_FLOW) playerViewModel.setAlbumsCoverFlow() else playerViewModel.setAlbumsListView(it == AlbumView.LIST) },
                instrumentalOnly = instrumentalOnly,
                onInstrumentalOnly = playerViewModel::toggleInstrumentalizedOnly,
                foldersAsPlaylists = playerUiState.isFoldersPlaylistView,
                onFoldersAsPlaylists = playerViewModel::setFoldersPlaylistView,
                folderSource = playerUiState.folderSource,
                hasSdCard = playerUiState.isSdCardAvailable,
                onFolderSource = playerViewModel::setFoldersSource,
                onGoToPlaying = goToPlaying,
                onRandom = { if (currentTabId == LibraryTabId.ALBUMS) playerViewModel.shuffleRandomAlbum() else playerViewModel.shuffleRandomArtist() },
            ),
            onDismiss = { playerViewModel.hideSortingSheet() },
            colors = colors,
        )
    }



    PlaylistCreationTypeDialog(
        visible = showPlaylistCreationTypeDialog,
        onDismiss = { showPlaylistCreationTypeDialog = false },
        onManualSelected = {
            showPlaylistCreationTypeDialog = false
            showCreatePlaylistDialog = true
        },
        onAiSelected = {
            if (hasActiveAiProviderApiKey) {
                showPlaylistCreationTypeDialog = false
                playerViewModel.clearAiPlaylistError()
                playerViewModel.prewarmAi()
                showCreateAiPlaylistDialog = true
            } else {
                Toast.makeText(context, playerViewModel.aiUnavailableMessage(), Toast.LENGTH_SHORT).show()
            }
        },
        isAiEnabled = hasActiveAiProviderApiKey,
        disabledReason = aiBlockedReason.first?.let { stringResource(it) },
        showKeyIcon = aiBlockedReason.second,
        onSetupAiClick = {
            navController.navigateSafely(Screen.SettingsCategory.createRoute("ai"))
        }
    )

    CreatePlaylistDialog(
        visible = showCreatePlaylistDialog,
        playerViewModel = playerViewModel,
        onDismiss = { showCreatePlaylistDialog = false },
        onGenerateClick = {
            showCreatePlaylistDialog = false
            if (hasActiveAiProviderApiKey) {
                playerViewModel.clearAiPlaylistError()
                playerViewModel.prewarmAi()
                showCreateAiPlaylistDialog = true
            } else {
                Toast.makeText(context, playerViewModel.aiUnavailableMessage(), Toast.LENGTH_SHORT).show()
            }
        },
        onCreate = { name, imageUri, color, icon, songIds, cropScale, cropPanX, cropPanY, shapeType, d1, d2, d3, d4, smartRuleKey ->
            playlistViewModel.createPlaylist(
                name = name,
                coverImageUri = imageUri,
                coverColor = color,
                coverIcon = icon,
                songIds = songIds,
                cropScale = cropScale,
                cropPanX = cropPanX,
                cropPanY = cropPanY,
                isAiGenerated = false,
                isQueueGenerated = false,
                coverShapeType = shapeType,
                coverShapeDetail1 = d1,
                coverShapeDetail2 = d2,
                coverShapeDetail3 = d3,
                coverShapeDetail4 = d4,
                smartRuleKey = smartRuleKey
            )
        }
    )

    CreateAiPlaylistDialog(
        visible = showCreateAiPlaylistDialog && hasActiveAiProviderApiKey,
        isGenerating = isGeneratingAiPlaylist,
        error = aiError,
        onDismiss = {
            showCreateAiPlaylistDialog = false
            aiGenerationRequestedFromDialog = false
            playerViewModel.clearAiPlaylistError()
        },
        onGenerate = { playlistName, prompt, minLength, maxLength ->
            aiGenerationRequestedFromDialog = true
            playerViewModel.generateAiPlaylist(
                prompt = prompt,
                minLength = minLength,
                maxLength = maxLength,
                saveAsPlaylist = true,
                playlistName = playlistName
            )
        }
    )

    if (showWatchTransferDialog && activeWatchTransfer != null) {
        val currentWatchTransfer = activeWatchTransfer!!
        WatchTransferProgressDialog(
            transfer = currentWatchTransfer,
            onDismiss = { showWatchTransferDialog = false },
            onCancelTransfer = {
                songInfoBottomSheetViewModel.cancelWatchTransfer(currentWatchTransfer.requestId)
                showWatchTransferDialog = false
            }
        )
    }

    if (showSongInfoBottomSheet && selectedSongForInfo != null) {
        val currentSong = selectedSongForInfo
        val isFavorite = remember(currentSong?.id, favoriteIds) { derivedStateOf { currentSong?.let {
            favoriteIds.contains(
                it.id)
        } } }.value ?: false

        if (currentSong != null) {
            SongInfoBottomSheet(
                song = currentSong,
                isFavorite = isFavorite,
                onToggleFavorite = {
                    playerViewModel.toggleFavoriteSpecificSong(currentSong)
                },
                onDismiss = { showSongInfoBottomSheet = false },
                onPlaySong = {
                    playerViewModel.showAndPlaySong(currentSong)
                },
                onAddToQueue = {
                    playerViewModel.addSongToQueue(currentSong)
                    playerViewModel.sendToast(context.getString(R.string.library_toast_added_to_queue))
                },
                onAddNextToQueue = {
                    playerViewModel.addSongNextToQueue(currentSong)
                    playerViewModel.sendToast(context.getString(R.string.library_toast_playing_next))
                },
                onAddToPlayList = {
                    playlistSheetSongs = listOf(currentSong)
                    showPlaylistBottomSheet = true
                },
                onDeleteFromDevice = playerViewModel::deleteFromDevice,
                onNavigateToAlbum = {
                    navController.navigateSafelyReplacing(
                        route = Screen.AlbumDetail.createRoute(currentSong.albumId),
                        patternToPop = Screen.AlbumDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtist = {
                    navController.navigateSafelyReplacing(
                        route = Screen.ArtistDetail.createRoute(currentSong.artistId),
                        patternToPop = Screen.ArtistDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtistById = { artistId ->
                    navController.navigateSafelyReplacing(
                        route = Screen.ArtistDetail.createRoute(artistId),
                        patternToPop = Screen.ArtistDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToGenre = {
                    currentSong.genre?.let {
                        navController.navigateSafelyReplacing(
                            route = Screen.GenreDetail.createRoute(java.net.URLEncoder.encode(it, "UTF-8")),
                            patternToPop = Screen.GenreDetail.route
                        )
                    }
                    showSongInfoBottomSheet = false
                },
                onEditSong = { newTitle, newArtist, newAlbum, newAlbumArtist, newComposer, newGenre, newLyrics, newTrackNumber, newDiscNumber, replayGainTrackGainDb, replayGainAlbumGainDb, coverArtUpdate ->
                    playerViewModel.editSongMetadata(
                        currentSong,
                        newTitle,
                        newArtist,
                        newAlbum,
                        newAlbumArtist,
                        newComposer,
                        newGenre,
                        newLyrics,
                        newTrackNumber,
                        newDiscNumber,
                        replayGainTrackGainDb,
                        replayGainAlbumGainDb,
                        coverArtUpdate
                    )
                },
                removeFromListTrigger = {},
                songInfoViewModel = songInfoBottomSheetViewModel
            )
        }
    }

    if (showPlaylistBottomSheet) {
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()

        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = playlistSheetSongs,
            onDismiss = { showPlaylistBottomSheet = false },
            bottomBarHeight = bottomBarHeightDp,
            playerViewModel = playerViewModel,
        )
    }

    // Multi-Selection Bottom Sheet
    if (showMultiSelectionSheet && selectedSongs.isNotEmpty()) {
        val activity = context as? android.app.Activity

        MultiSelectionBottomSheet(
            selectedSongs = selectedSongs,
            favoriteSongIds = favoriteIds,
            onDismiss = { showMultiSelectionSheet = false },
            onPlayAll = {
                playerViewModel.playSelectedSongs(selectedSongs)
                showMultiSelectionSheet = false
            },
            onAddToQueue = {
                playerViewModel.addSelectedToQueue(selectedSongs)
                showMultiSelectionSheet = false
            },
            onPlayNext = {
                playerViewModel.addSelectedAsNext(selectedSongs)
                showMultiSelectionSheet = false
            },
            onAddToPlaylist = {
                playlistSheetSongs = selectedSongs
                showMultiSelectionSheet = false
                showPlaylistBottomSheet = true
            },
            onToggleLikeAll = { shouldLike ->
                if (shouldLike) {
                    playerViewModel.likeSelectedSongs(selectedSongs)
                } else {
                    playerViewModel.unlikeSelectedSongs(selectedSongs)
                }
                showMultiSelectionSheet = false
            },
            onShareAll = {
                playerViewModel.shareSelectedAsZip(selectedSongs)
                showMultiSelectionSheet = false
            },
            onDeleteAll = { _, onComplete ->
                activity?.let {
                    playerViewModel.deleteSelectedFromDevice(it, selectedSongs) {
                        showMultiSelectionSheet = false
                        onComplete(true)
                    }
                }
            },
            onBatchEdit = {
                showMultiSelectionSheet = false
                showBatchEditSheet = true
            }
        )
    }

    // Album Multi-Selection Option Sheet
    if (showAlbumMultiSelectionSheet && selectedAlbums.isNotEmpty()) {
        AlbumMultiSelectionOptionSheet(
            selectedAlbums = selectedAlbums,
            maxSelection = MAX_ALBUM_MULTI_SELECTION,
            onDismiss = { showAlbumMultiSelectionSheet = false },
            onPlay = {
                playerViewModel.playSelectedAlbums(selectedAlbums)
                selectedAlbums = emptyList()
                showAlbumMultiSelectionSheet = false
            },
            onPlayNext = {
                playerViewModel.addSelectedAlbumsAsNext(selectedAlbums)
                selectedAlbums = emptyList()
                showAlbumMultiSelectionSheet = false
            },
            onAddToQueue = {
                playerViewModel.addSelectedAlbumsToQueue(selectedAlbums)
                selectedAlbums = emptyList()
                showAlbumMultiSelectionSheet = false
            },
            onAddToPlaylist = {
                scope.launch {
                    val songs = playerViewModel.getSongsForAlbums(selectedAlbums)
                    playlistSheetSongs = songs
                    showPlaylistBottomSheet = true
                    selectedAlbums = emptyList()
                    showAlbumMultiSelectionSheet = false
                }
            }
        )
    }

    // Playlist Multi-Selection Bottom Sheet
    if (showPlaylistMultiSelectionSheet && selectedPlaylists.isNotEmpty()) {
        val activity = context as? android.app.Activity

        PlaylistMultiSelectionBottomSheet(
            selectedPlaylists = selectedPlaylists,
            onDismiss = {
                showPlaylistMultiSelectionSheet = false
            },
            onDeleteAll = {
                playlistViewModel.deletePlaylistsInBatch(selectedPlaylistIds.toList())
                showPlaylistMultiSelectionSheet = false
                playlistMultiSelectionState.clearSelection()
            },
            onExportAll = {
                playlistViewModel.exportPlaylistsAsM3u(selectedPlaylistIds.toList())
                showPlaylistMultiSelectionSheet = false
                playlistMultiSelectionState.clearSelection()
            },
            onMergeAll = {
                pendingMergePlaylistIds = selectedPlaylistIds.toList()
                showMergePlaylistDialog = true
                showPlaylistMultiSelectionSheet = false
            },
            onShareAll = {
                activity?.let {
                    playlistViewModel.shareSelectedPlaylistsAsZip(selectedPlaylistIds.toList(), it)
                }
                showPlaylistMultiSelectionSheet = false
                playlistMultiSelectionState.clearSelection()
            }
        )
    }

    if (showTabSwitcherSheet) {
        LibraryTabsSheet(
            tabs = tabs,
            selected = currentTabIndex,
            onTab = { index ->
                scope.launch { pagerState.animateScrollToPage(nearestCirclePage(pagerState.currentPage, index, tabs.size)) }
                showTabSwitcherSheet = false
            },
            onArrange = {
                showTabSwitcherSheet = false
                showReorderTabsSheet = true
            },
            onDismiss = { showTabSwitcherSheet = false },
            colors = colors,
        )
    }

    if (showReorderTabsSheet) {
        PageTheme(colors) {
            ReorderTabsSheet(
                tabs = tabTitles,
                onReorder = { newOrder ->
                    playerViewModel.saveLibraryTabsOrder(newOrder)
                },
                onReset = {
                    playerViewModel.resetLibraryTabsOrder()
                },
                onDismiss = { showReorderTabsSheet = false }
            )
        }
    }

    // Merge Playlists Dialog
    if (showMergePlaylistDialog && pendingMergePlaylistIds.isNotEmpty()) {
        var mergePlaylistName by remember { mutableStateOf("") }

        AdaptiveAlertDialog(
            onDismissRequest = {
                showMergePlaylistDialog = false
                pendingMergePlaylistIds = emptyList()
                mergePlaylistName = ""
            },
            title = { Text(stringResource(R.string.merge_playlists_dialog_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.merge_playlists_dialog_prompt))
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = mergePlaylistName,
                        onValueChange = { mergePlaylistName = it },
                        placeholder = { Text(stringResource(R.string.merge_playlists_dialog_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            R.string.merge_playlists_dialog_body,
                            pendingMergePlaylistIds.size
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (mergePlaylistName.isNotEmpty()) {
                            playlistViewModel.mergePlaylistsIntoOne(
                                pendingMergePlaylistIds,
                                mergePlaylistName
                            )
                            playlistMultiSelectionState.clearSelection()
                            showMergePlaylistDialog = false
                            pendingMergePlaylistIds = emptyList()
                            mergePlaylistName = ""
                        }
                    }
                ) {
                    Text(stringResource(R.string.common_merge))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showMergePlaylistDialog = false
                    pendingMergePlaylistIds = emptyList()
                    mergePlaylistName = ""
                }) {
                    Text(stringResource(R.string.common_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        )
    }

    // Batch Edit Sheet
    if (showBatchEditSheet && selectedSongs.isNotEmpty()) {
        EditMultipleSongsSheet(
            visible = showBatchEditSheet,
            songs = selectedSongs,
            onDismiss = { showBatchEditSheet = false },
            onSave = { songs, title, artist, album, albumArtist, composer, genre, lyrics, trackNumber, discNumber, replayGainTrackGainDb, replayGainAlbumGainDb, coverArtUpdate ->
                playerViewModel.saveBatchMetadata(
                    songs = songs,
                    title = title,
                    artist = artist,
                    album = album,
                    albumArtist = albumArtist,
                    composer = composer,
                    genre = genre,
                    lyrics = lyrics,
                    trackNumber = trackNumber,
                    discNumber = discNumber,
                    replayGainTrackGainDb = replayGainTrackGainDb,
                    replayGainAlbumGainDb = replayGainAlbumGainDb,
                    coverArtUpdate = coverArtUpdate
                )
            }
        )
    }
}

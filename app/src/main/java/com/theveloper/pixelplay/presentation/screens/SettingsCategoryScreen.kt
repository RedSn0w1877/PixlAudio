package com.theveloper.pixelplay.presentation.screens

import com.theveloper.pixelplay.presentation.components.CollapsingHeaderHeight
import com.theveloper.pixelplay.presentation.components.AdaptivePressSurface
import com.theveloper.pixelplay.presentation.components.AdaptiveFullScreenDialog
import com.theveloper.pixelplay.presentation.components.AdaptiveDialogSurface
import com.theveloper.pixelplay.presentation.components.AdaptiveAlertDialog
import com.theveloper.pixelplay.presentation.components.AdaptiveModalBottomSheet
import androidx.compose.material3.Switch
import com.theveloper.pixelplay.presentation.components.ScreenChrome
import com.theveloper.pixelplay.presentation.navigation.navigateSafely
import com.theveloper.pixelplay.presentation.components.BackupModuleSelectionDialog
import com.theveloper.pixelplay.data.preferences.AiPreferencesRepository
import com.theveloper.pixelplay.data.preferences.AlbumArtQuality
import androidx.annotation.StringRes
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.Date
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.rotate

import android.content.Context
import android.content.Intent
import android.app.Activity
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.backup.model.BackupHistoryEntry
import com.theveloper.pixelplay.data.backup.model.BackupOperationType
import com.theveloper.pixelplay.data.backup.model.BackupSection
import com.theveloper.pixelplay.data.backup.model.BackupTransferProgressUpdate
import com.theveloper.pixelplay.data.backup.model.ModuleRestoreDetail
import com.theveloper.pixelplay.data.backup.model.RestorePlan
import com.theveloper.pixelplay.data.preferences.AppLanguage
import com.theveloper.pixelplay.data.preferences.AppThemeMode
import com.theveloper.pixelplay.data.preferences.AudioQuality
import com.theveloper.pixelplay.data.preferences.PlayerAmbientStyle
import com.theveloper.pixelplay.data.preferences.CollagePattern
import com.theveloper.pixelplay.data.preferences.CarouselStyle
import com.theveloper.pixelplay.data.preferences.LaunchTab
import com.theveloper.pixelplay.data.preferences.LibraryNavigationMode
import com.theveloper.pixelplay.data.preferences.NavBarStyle
import com.theveloper.pixelplay.data.preferences.ThemePreference
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.LyricsSourcePreference
import com.theveloper.pixelplay.presentation.components.CollapsibleCommonTopBar
import com.theveloper.pixelplay.presentation.components.rememberCollapseFraction
import com.theveloper.pixelplay.presentation.components.rememberCollapsingHeaderContentPadding
import com.theveloper.pixelplay.presentation.components.ExpressiveTopBarContent
import com.theveloper.pixelplay.presentation.components.FileExplorerDialog
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.model.LocalDeveloperMode
import com.theveloper.pixelplay.presentation.model.SettingsCategory
import com.theveloper.pixelplay.presentation.model.visibleBackupSections
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.spatial.SpatialAudioDeveloperRows
import com.theveloper.pixelplay.presentation.spatial.SpatialAudioSettingsRows
import com.theveloper.pixelplay.presentation.viewmodel.LyricsRefreshProgress
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SettingsViewModel
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Notes
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon

/** Playback: the queue, the sound, then Tidal. */
private const val TIDAL_ITEM = 2

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsCategoryScreen(
    categoryId: String,
    navController: NavController,
    playerViewModel: PlayerViewModel,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    /** Opened by the notice that Tidal needs a new sign-in: its tile is what the listener came for. */
    toTidal: Boolean = false,
    onBackClick: () -> Unit
) {
    val category = SettingsCategory.fromId(categoryId) ?: return
    val context = LocalContext.current
    // Rows a normal listener wouldn't understand only show here, at the bottom of their category
    // under "Advanced". Hiding one never changes the value behind it.
    val developerMode = LocalDeveloperMode.current

    // Hoisted string resources (for use inside lambdas/callbacks)
    val toastLibrarySyncFinished = stringResource(R.string.settings_toast_library_sync_finished)
    val syncFullRescanLabel = stringResource(R.string.settings_label_sync_full_rescan)
    val toastFullRescanStarted = stringResource(R.string.settings_toast_full_rescan_started)
    val toastBatteryAlreadyDisabled = stringResource(R.string.settings_toast_battery_already_disabled)
    val toastBatterySettingsUnavailable = stringResource(R.string.settings_toast_battery_settings_unavailable)
    val dialogPaletteRegeneratedFormat = stringResource(R.string.settings_dialog_palette_regenerated)
    val dialogPaletteRegenerateFailedFormat = stringResource(R.string.settings_dialog_palette_regenerate_failed)
    val toastRegeneratedPalettesAllFormat = stringResource(R.string.settings_toast_regenerated_palettes_all)
    val toastRegeneratedPalettesPartialFormat = stringResource(R.string.settings_toast_regenerated_palettes_partial)
    val syncIndicatorRebuilding = stringResource(R.string.settings_label_sync_rebuilding)
    val toastRebuildingDatabase = stringResource(R.string.settings_toast_rebuilding_database)
    val toastDailyMixRegenerationStarted = stringResource(R.string.settings_toast_daily_mix_regeneration_started)
    val toastStatsRegenerationStarted = stringResource(R.string.settings_toast_stats_regeneration_started)
    val backupFileNameFormat = stringResource(R.string.settings_backup_file_name_format)
    
    // State Collection (Duplicated from SettingsScreen for now to ensure functionality)
    val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val currentAiApiKey by settingsViewModel.currentAiApiKey.collectAsStateWithLifecycle()
    val currentAiModel by settingsViewModel.currentAiModel.collectAsStateWithLifecycle()
    val currentAiSystemPrompt by settingsViewModel.currentAiSystemPrompt.collectAsStateWithLifecycle()
    val aiProvider by settingsViewModel.aiProvider.collectAsStateWithLifecycle()
    val currentPath by settingsViewModel.currentPath.collectAsStateWithLifecycle()
    val directoryChildren by settingsViewModel.currentDirectoryChildren.collectAsStateWithLifecycle()
    val availableStorages by settingsViewModel.availableStorages.collectAsStateWithLifecycle()
    val selectedStorageIndex by settingsViewModel.selectedStorageIndex.collectAsStateWithLifecycle()
    val isLoadingDirectories by settingsViewModel.isLoadingDirectories.collectAsStateWithLifecycle()
    val isExplorerPriming by settingsViewModel.isExplorerPriming.collectAsStateWithLifecycle()
    val isExplorerReady by settingsViewModel.isExplorerReady.collectAsStateWithLifecycle()
    val isCurrentDirectoryResolved by settingsViewModel.isCurrentDirectoryResolved.collectAsStateWithLifecycle()
    val isSyncing by settingsViewModel.isSyncing.collectAsStateWithLifecycle()
    // Sync and backup progress tick many times a second; they are collected only where they are
    // shown (the scanning subsection and the progress dialog) so a tick doesn't recompose the
    // whole category. The palette targets are a full-library Room query that re-runs on every
    // library write: only the Developer category (and the sheet it opens) uses them.
    val paletteRegenerateTargets = if (category == SettingsCategory.DEVELOPER) {
        playerViewModel.paletteRegenerationTargets.collectAsStateWithLifecycle().value
    } else {
        emptyList()
    }
    val explorerRoot = settingsViewModel.explorerRoot()
    if (category == SettingsCategory.LIBRARY) {
        // Refreshed once when the category opens (it used to run inside the storage subsection,
        // which is now a lazy item that can leave and re-enter composition while scrolling).
        LaunchedEffect(Unit) { settingsViewModel.refreshStorageUsage() }
    }

    // Local State
    var showExplorerSheet by remember { mutableStateOf(false) }
    // Model tuning knobs (temperature/top-p/top-k/penalties), the token-usage
    // ledger, and the song-sampling controls are engineer-facing settings that
    // most people never need to touch — Developer mode only, and collapsed even there.
    var showAdvancedAiSettings by remember { mutableStateOf(false) }
    var refreshRequested by remember { mutableStateOf(false) }
    var syncRequestObservedRunning by remember { mutableStateOf(false) }
    var syncIndicatorLabel by remember { mutableStateOf<String?>(null) }
    var showClearLyricsDialog by remember { mutableStateOf(false) }
    var showTapTimingDialog by remember { mutableStateOf(false) }
    var showRebuildDatabaseWarning by remember { mutableStateOf(false) }
    var showRegenerateDailyMixDialog by remember { mutableStateOf(false) }
    var showRegenerateStatsDialog by remember { mutableStateOf(false) }
    var showRegenerateAllPalettesDialog by remember { mutableStateOf(false) }
    var showExportDataDialog by remember { mutableStateOf(false) }
    var showImportFlow by remember { mutableStateOf(false) }
    var exportSections by remember { mutableStateOf(BackupSection.defaultSelection) }
    var importFileUri by remember { mutableStateOf<Uri?>(null) }
    var minSongDurationDraft by remember(uiState.minSongDuration) {
        mutableStateOf(uiState.minSongDuration.toFloat())
    }
    var minTracksPerAlbumDraft by remember(uiState.minTracksPerAlbum) {
        mutableStateOf(uiState.minTracksPerAlbum.toFloat())
    }
    var albumArtCacheLimitDraft by remember(uiState.albumArtCacheLimitMb) {
        mutableStateOf(uiState.albumArtCacheLimitMb.toFloat())
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            settingsViewModel.exportAppData(uri, exportSections)
        }
    }

    val importFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            importFileUri = uri
            settingsViewModel.inspectBackupFile(uri)
        }
    }

    LaunchedEffect(Unit) {
        settingsViewModel.dataTransferEvents.collectLatest { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(isSyncing, refreshRequested) {
        if (!refreshRequested) return@LaunchedEffect

        if (isSyncing) {
            syncRequestObservedRunning = true
        } else if (syncRequestObservedRunning) {
            Toast.makeText(context, toastLibrarySyncFinished, Toast.LENGTH_SHORT).show()
            refreshRequested = false
            syncRequestObservedRunning = false
            syncIndicatorLabel = null
        }
    }

    var showPaletteRegenerateSheet by remember { mutableStateOf(false) }
    var isPaletteRegenerateRunning by remember { mutableStateOf(false) }
    var isPaletteBulkRegenerateRunning by remember { mutableStateOf(false) }
    var paletteBulkCompletedCount by remember { mutableStateOf(0) }
    var paletteBulkTotalCount by remember { mutableStateOf(0) }
    var paletteSongSearchQuery by remember { mutableStateOf("") }
    val paletteRegenerateSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isAnyPaletteRegenerateRunning = isPaletteRegenerateRunning || isPaletteBulkRegenerateRunning
    val filteredPaletteSongs = remember(paletteRegenerateTargets, paletteSongSearchQuery) {
        val query = paletteSongSearchQuery.trim()
        if (query.isBlank()) {
            paletteRegenerateTargets
        } else {
            paletteRegenerateTargets.filter { song ->
                song.title.contains(query, ignoreCase = true) ||
                    song.displayArtist.contains(query, ignoreCase = true) ||
                    song.album.contains(query, ignoreCase = true)
            }
        }
    }

    // The on-device AI status and the cloud model list only show in Developer mode.
    LaunchedEffect(category, developerMode) {
        if (category == SettingsCategory.AI_INTEGRATION && developerMode) settingsViewModel.refreshOnDeviceAi()
    }

    // Auto-load models when entering the AI settings page or when provider/key changes
    LaunchedEffect(category, aiProvider, developerMode) {
        if (category == SettingsCategory.AI_INTEGRATION && developerMode) {
            // Small delay to let StateFlows settle after navigation
            kotlinx.coroutines.delay(200)
            settingsViewModel.loadModelsForCurrentProvider()
        }
    }

    // TopBar Animations (identical to SettingsScreen)
    // TopBar Animations (identical to SettingsScreen)
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val lazyListState = rememberLazyListState()
    var goToTidal by rememberSaveable(toTidal) { mutableStateOf(toTidal) }
    LaunchedEffect(goToTidal) {
        if (!goToTidal) return@LaunchedEffect
        lazyListState.scrollToItem(TIDAL_ITEM)
        goToTidal = false
    }
    
    val categoryTitle = stringResource(category.titleRes)
    val isLongTitle = categoryTitle.length > 13
    
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val minTopBarHeight = 64.dp + statusBarHeight
    val maxTopBarHeight = if (isLongTitle) 200.dp else 180.dp //for 2 lines use 220 and make text use \n

    val minTopBarHeightPx = with(density) { minTopBarHeight.toPx() }
    val maxTopBarHeightPx = with(density) { maxTopBarHeight.toPx() }
    
    val titleMaxLines = if (isLongTitle) 2 else 1

    val topBarHeight = remember(maxTopBarHeightPx) { CollapsingHeaderHeight(maxTopBarHeightPx) }
    // Derived, and read only by the top bar below: the per-frame header height never recomposes
    // this (very large) screen body.
    val collapseFraction by rememberCollapseFraction(topBarHeight, minTopBarHeightPx, maxTopBarHeightPx)

    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val delta = available.y
                val isScrollingDown = delta < 0

                if (!isScrollingDown &&
                                (lazyListState.firstVisibleItemIndex > 0 ||
                                        lazyListState.firstVisibleItemScrollOffset > 0)
                ) {
                    return Offset.Zero
                }

                val previousHeight = topBarHeight.value
                val newHeight =
                        (previousHeight + delta).coerceIn(minTopBarHeightPx, maxTopBarHeightPx)
                val consumed = newHeight - previousHeight

                if (consumed.roundToInt() != 0) {
                    topBarHeight.snapTo(newHeight)
                }

                val canConsumeScroll = !(isScrollingDown && newHeight == minTopBarHeightPx)
                return if (canConsumeScroll) Offset(0f, consumed) else Offset.Zero
            }
        }
    }

    LaunchedEffect(lazyListState.isScrollInProgress) {
        if (!lazyListState.isScrollInProgress) {
            val shouldExpand = topBarHeight.value > (minTopBarHeightPx + maxTopBarHeightPx) / 2
            val canExpand =
                    lazyListState.firstVisibleItemIndex == 0 &&
                            lazyListState.firstVisibleItemScrollOffset == 0

            val targetValue =
                    if (shouldExpand && canExpand) maxTopBarHeightPx else minTopBarHeightPx

            if (topBarHeight.value != targetValue) {
                coroutineScope.launch {
                    topBarHeight.animateTo(targetValue, spring(stiffness = Spring.StiffnessMedium))
                }
            }
        }
    }

    Box(
        modifier =
            Modifier.nestedScroll(nestedScrollConnection).fillMaxSize()
    ) {
        // Top padding follows the header height, read by the list's measure pass (layout only).
        val listContentPadding = rememberCollapsingHeaderContentPadding(
            height = topBarHeight,
            extraTop = 8.dp,
            start = 16.dp,
            end = 16.dp,
            bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
        )

        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = listContentPadding
        ) {
            // Each subsection is its own lazy item, so opening a category composes only what is
            // on screen and a state change recomposes only the subsection that reads it.
            when (category) {
                SettingsCategory.LIBRARY -> {
                    item(key = "library_blocked_artists", contentType = "settings_subsection") {
                        SettingsBlockedArtistsSection(navController = navController)
                    }
                    item(key = "library_listening_history", contentType = "settings_subsection") {
                        SettingsListeningHistorySection(navController = navController)
                    }
                    item(key = "library_storage", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(
                                title = stringResource(R.string.settings_storage_section),
                                addBottomSpace = developerMode
                            ) {
                                val storageUsage by settingsViewModel.storageUsage.collectAsStateWithLifecycle()

                                val reclaimable = storageUsage?.autoCachedBytes ?: 0L
                                ActionSettingsItem(
                                    title = stringResource(R.string.settings_storage_title),
                                    subtitle = storageUsage?.let {
                                        stringResource(
                                            R.string.settings_storage_subtitle,
                                            formatOfflineBytes(context, it.downloadedBytes),
                                            it.downloadedCount,
                                            formatOfflineBytes(context, it.autoCachedBytes)
                                        )
                                    } ?: stringResource(R.string.settings_storage_subtitle_loading),
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Rounded.DownloadDone,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    },
                                    // Solo se ofrece liberar la caché temporal: borrar lo que el
                                    // usuario descargó a mano no es "liberar espacio", es perder
                                    // algo que pidió guardar.
                                    primaryActionLabel = if (reclaimable > 0L) {
                                        stringResource(R.string.settings_storage_action_free, formatOfflineBytes(context, reclaimable))
                                    } else {
                                        stringResource(R.string.settings_storage_action_nothing)
                                    },
                                    onPrimaryAction = {
                                        settingsViewModel.clearAutoCache { freed ->
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.settings_storage_freed, formatOfflineBytes(context, freed)),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    enabled = reclaimable > 0L
                                )
                                LosslessStreamCacheSettingsCard()
                            }
                        }
                    }
                    if (developerMode) {
                        item(key = "library_advanced", contentType = "settings_subsection") {
                            Column {
                                SettingsSubsection(
                                    title = stringResource(R.string.settings_section_advanced),
                                    addBottomSpace = false
                                ) {
                                    SettingsItem(
                                        title = stringResource(R.string.settings_artists_title),
                                        subtitle = stringResource(R.string.settings_artists_subtitle),
                                        leadingIcon = { Icon(Icons.Outlined.Person, null, tint = MaterialTheme.colorScheme.secondary) },
                                        trailingIcon = { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.settings_cd_open), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                        onClick = { navController.navigateSafely(Screen.ArtistSettings.route) }
                                    )
                                    SliderSettingsItem(
                                        label = stringResource(R.string.settings_min_tracks_per_album),
                                        value = minTracksPerAlbumDraft,
                                        valueRange = 1f..5f,
                                        steps = 3, // 1, 2, 3, 4, 5
                                        onValueChange = { minTracksPerAlbumDraft = it },
                                        onValueChangeFinished = {
                                            val selectedTracks = minTracksPerAlbumDraft.toInt()
                                            if (selectedTracks != uiState.minTracksPerAlbum) {
                                                settingsViewModel.setMinTracksPerAlbum(selectedTracks)
                                            }
                                        },
                                        valueText = { value -> "${value.toInt()}" }
                                    )
                                    SliderSettingsItem(
                                        label = stringResource(R.string.settings_album_art_cache_limit),
                                        value = albumArtCacheLimitDraft,
                                        valueRange = 50f..1500f,
                                        steps = 28, // 50, 100, 150, ... 1500 (30 stops)
                                        onValueChange = { albumArtCacheLimitDraft = it },
                                        onValueChangeFinished = {
                                            val selectedLimit = albumArtCacheLimitDraft.toInt()
                                            if (selectedLimit != uiState.albumArtCacheLimitMb) {
                                                settingsViewModel.setAlbumArtCacheLimitMb(selectedLimit)
                                            }
                                        },
                                        valueText = { value -> "${value.toInt()} MB" }
                                    )
                                }
                            }
                        }
                    }
                }
                SettingsCategory.APPEARANCE -> {
                    item(key = "appearance_theme", contentType = "settings_subsection") {
                        Column {
                            val useSmoothCorners by settingsViewModel.useSmoothCorners.collectAsStateWithLifecycle()
                            val accentColor by settingsViewModel.accentColor.collectAsStateWithLifecycle()
                            SettingsSubsection(title = stringResource(R.string.settings_global_theme_section)) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_app_language_title),
                                    description = stringResource(R.string.settings_app_language_subtitle),
                                    options = AppLanguage.getLanguageOptions(context),
                                    selectedKey = uiState.appLanguageTag,
                                    onSelectionChanged = {
                                        settingsViewModel.setAppLanguage(it)
                                        (context as? Activity)?.recreate()
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.Language, null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_app_theme_title),
                                    description = stringResource(R.string.settings_app_theme_subtitle),
                                    options = mapOf(
                                        AppThemeMode.LIGHT to stringResource(R.string.settings_theme_light),
                                        AppThemeMode.DARK to stringResource(R.string.settings_theme_dark),
                                        AppThemeMode.FOLLOW_SYSTEM to stringResource(R.string.settings_theme_follow_system)
                                    ),
                                    selectedKey = uiState.appThemeMode,
                                    onSelectionChanged = { settingsViewModel.setAppThemeMode(it) },
                                    leadingIcon = { Icon(Icons.Outlined.LightMode, null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                AccentColorSettingItem(
                                    selectedHex = accentColor,
                                    onSelect = settingsViewModel::setAccentColor
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_disable_blur_all_over_title),
                                    subtitle = stringResource(R.string.settings_disable_blur_all_over_subtitle),
                                    checked = uiState.disableBlurAllOver,
                                    onCheckedChange = { settingsViewModel.setDisableBlurAllOver(it) },
                                    leadingIcon = { Icon(Icons.Rounded.BlurOff, null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_show_scrollbar_title),
                                    subtitle = stringResource(R.string.settings_show_scrollbar_subtitle),
                                    checked = uiState.showScrollbar,
                                    onCheckedChange = { settingsViewModel.setShowScrollbar(it) },
                                    leadingIcon = { Icon(Icons.Rounded.UnfoldMore, null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_smooth_corners_title),
                                    subtitle = stringResource(R.string.settings_smooth_corners_subtitle),
                                    checked = useSmoothCorners,
                                    onCheckedChange = settingsViewModel::setUseSmoothCorners,
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_rounded_corner_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                            }
                        }
                    }
                    item(key = "appearance_now_playing", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(title = stringResource(R.string.settings_now_playing_section)) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_player_theme_title),
                                    description = stringResource(R.string.settings_player_theme_subtitle),
                                    options = mapOf(
                                        ThemePreference.ALBUM_ART to stringResource(R.string.settings_player_theme_album_art),
                                        // Stored as "dynamic" (backups); the player uses the app's accent.
                                        ThemePreference.DYNAMIC to stringResource(R.string.settings_player_theme_accent)
                                    ),
                                    selectedKey = uiState.playerThemePreference,
                                    onSelectionChanged = { settingsViewModel.setPlayerThemePreference(it) },
                                    leadingIcon = { Icon(Icons.Outlined.PlayCircle, null, tint = MaterialTheme.colorScheme.secondary) },
                                    // Locked (album art) until it is fixed.
                                    lockedNote = stringResource(R.string.common_broken_fix_soon)
                                )
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_player_ambient_effects_title),
                                    description = stringResource(R.string.settings_player_ambient_effects_subtitle),
                                    options = linkedMapOf(
                                        PlayerAmbientStyle.OFF.name to stringResource(R.string.settings_player_ambient_style_off),
                                        PlayerAmbientStyle.BLENDED_COVER.name to stringResource(R.string.settings_player_ambient_style_blended_cover),
                                        PlayerAmbientStyle.FLOWING_GRADIENT.name to stringResource(R.string.settings_player_ambient_style_flowing_gradient),
                                        PlayerAmbientStyle.LOW_POLY_MESH.name to stringResource(R.string.settings_player_ambient_style_low_poly_mesh),
                                        PlayerAmbientStyle.AUDIO_WAVEFORM.name to stringResource(R.string.settings_player_ambient_style_audio_waveform)
                                    ),
                                    selectedKey = uiState.playerAmbientStyle.name,
                                    onSelectionChanged = { key ->
                                        runCatching { PlayerAmbientStyle.valueOf(key) }.getOrNull()?.let { settingsViewModel.setPlayerAmbientStyle(it) }
                                    },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_align_justify_space_even_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                // Animated covers (data/canvas): Always / Wi-Fi only (default) / Off.
                                val animatedCoversMode by playerViewModel.animatedCover.mode.collectAsStateWithLifecycle()
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_animated_covers_title),
                                    description = stringResource(R.string.settings_animated_covers_subtitle),
                                    options = linkedMapOf(
                                        com.theveloper.pixelplay.data.canvas.AnimatedCoversMode.ALWAYS.storageKey to stringResource(R.string.settings_animated_covers_always),
                                        com.theveloper.pixelplay.data.canvas.AnimatedCoversMode.WIFI_ONLY.storageKey to stringResource(R.string.settings_animated_covers_wifi_only),
                                        com.theveloper.pixelplay.data.canvas.AnimatedCoversMode.OFF.storageKey to stringResource(R.string.settings_animated_covers_off)
                                    ),
                                    selectedKey = animatedCoversMode.storageKey,
                                    onSelectionChanged = { key ->
                                        playerViewModel.animatedCover.setMode(
                                            com.theveloper.pixelplay.data.canvas.AnimatedCoversMode.fromStorageKey(key)
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.PlayCircle, null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                SettingsItem(
                                    title = stringResource(R.string.settings_album_art_palette_title),
                                    subtitle = stringResource(R.string.settings_album_art_palette_subtitle, uiState.albumArtPaletteStyle.label),
                                    leadingIcon = { Icon(Icons.Outlined.Style, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    onClick = { navController.navigateSafely(Screen.PaletteStyle.route) }
                                )
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_carousel_style_title),
                                    description = stringResource(R.string.settings_carousel_style_subtitle),
                                    options = mapOf(
                                        CarouselStyle.NO_PEEK to stringResource(R.string.settings_carousel_no_peek),
                                        CarouselStyle.ONE_PEEK to stringResource(R.string.settings_carousel_one_peek)
                                    ),
                                    selectedKey = uiState.carouselStyle,
                                    onSelectionChanged = { settingsViewModel.setCarouselStyle(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_view_carousel_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                            }
                        }
                    }
                    item(key = "appearance_collage", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(title = stringResource(R.string.settings_home_collage_section)) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_collage_pattern_title),
                                    description = stringResource(R.string.settings_collage_pattern_subtitle),
                                    options = CollagePattern.entries.associate { it.storageKey to it.label },
                                    selectedKey = uiState.collagePattern.storageKey,
                                    onSelectionChanged = { key ->
                                        settingsViewModel.setCollagePattern(CollagePattern.fromStorageKey(key))
                                    },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_view_column_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_auto_rotate_patterns_title),
                                    subtitle = stringResource(R.string.settings_auto_rotate_patterns_subtitle),
                                    checked = uiState.collageAutoRotate,
                                    onCheckedChange = { settingsViewModel.setCollageAutoRotate(it) },
                                    leadingIcon = { Icon(movingIcon(R.drawable.symbol_shuffle_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                            }
                        }
                    }
                    item(key = "appearance_navigation", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(
                                title = stringResource(R.string.settings_navigation_section),
                                addBottomSpace = developerMode
                            ) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_default_tab_title),
                                    description = stringResource(R.string.settings_default_tab_subtitle),
                                    options = mapOf(
                                        LaunchTab.HOME to stringResource(R.string.settings_default_tab_home),
                                        LaunchTab.SEARCH to stringResource(R.string.common_search),
                                        LaunchTab.LIBRARY to stringResource(R.string.settings_default_tab_library),
                                    ),
                                    selectedKey = uiState.launchTab,
                                    onSelectionChanged = { settingsViewModel.setLaunchTab(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.tab_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_library_navigation_title),
                                    description = stringResource(R.string.settings_library_navigation_subtitle),
                                    options = mapOf(
                                        LibraryNavigationMode.TAB_ROW to stringResource(R.string.settings_library_nav_tab_row),
                                        LibraryNavigationMode.COMPACT_PILL to stringResource(R.string.settings_library_nav_compact_pill)
                                    ),
                                    selectedKey = uiState.libraryNavigationMode,
                                    onSelectionChanged = { settingsViewModel.setLibraryNavigationMode(it) },
                                    leadingIcon = { Icon(movingIcon(R.drawable.symbol_library_music_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_navbar_style_title),
                                    description = stringResource(R.string.settings_navbar_style_subtitle),
                                    options = mapOf(
                                        NavBarStyle.DEFAULT to stringResource(R.string.settings_navbar_style_default),
                                        NavBarStyle.FULL_WIDTH to stringResource(R.string.settings_navbar_style_full_width)
                                    ),
                                    selectedKey = uiState.navBarStyle,
                                    onSelectionChanged = { settingsViewModel.setNavBarStyle(it) },
                                    leadingIcon = { Icon(Icons.Outlined.Style, null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_compact_mode_title),
                                    subtitle = stringResource(R.string.settings_compact_mode_subtitle),
                                    checked = uiState.navBarCompactMode,
                                    onCheckedChange = { settingsViewModel.setNavBarCompactMode(it) },
                                    leadingIcon = {
                                        Icon(
                                            painterResource(R.drawable.rounded_view_week_24),
                                            null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                )
                            }
                        }
                    }
                    if (developerMode) {
                        item(key = "appearance_advanced", contentType = "settings_subsection") {
                            Column {
                                SettingsSubsection(
                                    title = stringResource(R.string.settings_section_advanced),
                                    addBottomSpace = false
                                ) {
                                    SwitchSettingItem(
                                        title = stringResource(R.string.settings_show_player_file_info_title),
                                        subtitle = stringResource(R.string.settings_show_player_file_info_subtitle),
                                        checked = uiState.showPlayerFileInfo,
                                        onCheckedChange = { settingsViewModel.setShowPlayerFileInfo(it) },
                                        leadingIcon = { Icon(painterResource(R.drawable.rounded_attach_file_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                    )
                                    // Moved here from Experimental.
                                    ThemeSelectorItem(
                                        label = stringResource(R.string.settings_exp_album_art_resolution),
                                        description = stringResource(R.string.settings_exp_album_art_resolution_subtitle),
                                        options = AlbumArtQuality.entries.associate { quality ->
                                            quality.name to stringResource(albumArtQualityLineRes(quality))
                                        },
                                        selectedKey = uiState.albumArtQuality.name,
                                        onSelectionChanged = { key ->
                                            runCatching { AlbumArtQuality.valueOf(key) }.getOrNull()?.let { settingsViewModel.setAlbumArtQuality(it) }
                                        },
                                        leadingIcon = { Icon(painterResource(R.drawable.outline_high_quality_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                    )
                                    SettingsItem(
                                        title = stringResource(R.string.settings_navbar_corner_title),
                                        subtitle = stringResource(R.string.settings_navbar_corner_subtitle),
                                        leadingIcon = { Icon(painterResource(R.drawable.rounded_rounded_corner_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                        trailingIcon = { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                        onClick = { navController.navigateSafely("nav_bar_corner_radius") }
                                    )
                                }
                            }
                        }
                    }
                }
                SettingsCategory.PLAYBACK -> {
                    item(key = "playback_queue", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(title = stringResource(R.string.settings_queue_transitions_section)) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_crossfade_title),
                                    description = stringResource(R.string.settings_crossfade_subtitle),
                                    options = mapOf("true" to stringResource(R.string.settings_label_enabled), "false" to stringResource(R.string.settings_label_disabled)),
                                    selectedKey = if (uiState.isCrossfadeEnabled) "true" else "false",
                                    onSelectionChanged = { settingsViewModel.setCrossfadeEnabled(it.toBoolean()) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_align_justify_space_even_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                if (uiState.isCrossfadeEnabled) {
                                    SliderSettingsItem(
                                        label = stringResource(R.string.settings_crossfade_duration_title),
                                        value = uiState.crossfadeDuration.toFloat(),
                                        valueRange = 1000f..12000f,
                                        steps= 10,
                                        onValueChange = { settingsViewModel.setCrossfadeDuration(it.toInt()) },
                                        valueText = { value -> "${(value / 1000).toInt()}s" }
                                    )
                                }
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_persistent_shuffle_title),
                                    subtitle = stringResource(R.string.settings_persistent_shuffle_subtitle),
                                    checked = uiState.persistentShuffleEnabled,
                                    onCheckedChange = { settingsViewModel.setPersistentShuffleEnabled(it) },
                                    leadingIcon = { Icon(movingIcon(R.drawable.symbol_shuffle_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_show_queue_history_title),
                                    subtitle = stringResource(R.string.settings_show_queue_history_subtitle),
                                    checked = uiState.showQueueHistory,
                                    onCheckedChange = { settingsViewModel.setShowQueueHistory(it) },
                                    leadingIcon = { Icon(movingIcon(R.drawable.player_queue_music_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                            }
                        }
                    }
                    item(key = "playback_quality", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(title = stringResource(R.string.settings_sound_section)) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_audio_quality_title),
                                    description = stringResource(R.string.settings_audio_quality_subtitle),
                                    options = linkedMapOf(
                                        AudioQuality.LOW.name to stringResource(R.string.settings_audio_quality_low),
                                        AudioQuality.MEDIUM.name to stringResource(R.string.settings_audio_quality_medium),
                                        AudioQuality.HIGH.name to stringResource(R.string.settings_audio_quality_high),
                                        AudioQuality.PRO.name to stringResource(R.string.settings_audio_quality_pro),
                                        AudioQuality.STUDIO_PRO.name to stringResource(R.string.settings_audio_quality_studio_pro)
                                    ),
                                    selectedKey = uiState.audioQuality.name,
                                    onSelectionChanged = { key ->
                                        settingsViewModel.setAudioQuality(AudioQuality.fromStoredName(key))
                                    },
                                    leadingIcon = { Icon(painterResource(R.drawable.outline_high_quality_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                // Spatial audio (cloud-audio-spec §6.5): profile, cloud renders, prepare ahead, songs ready.
                                SpatialAudioSettingsRows(navController = navController)
                            }
                        }
                    }
                    item(key = "playback_remote_lossless", contentType = "settings_subsection") {
                        Column {
                            RemoteLosslessCatalogSettingsSection(onSignIn = { navController.navigateSafely(Screen.TidalLogin.route) })
                        }
                    }
                    item(key = "playback_headphones_volume", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(title = stringResource(R.string.settings_headphones_volume_section)) {
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_headphones_resume_title),
                                    subtitle = stringResource(R.string.settings_headphones_resume_subtitle),
                                    checked = uiState.resumeOnHeadsetReconnect,
                                    onCheckedChange = { settingsViewModel.setResumeOnHeadsetReconnect(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_headphones_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_pause_on_volume_zero),
                                    subtitle = stringResource(R.string.settings_pause_on_volume_zero_desc),
                                    checked = uiState.pauseOnVolumeZero,
                                    onCheckedChange = { settingsViewModel.setPauseOnVolumeZero(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_volume_down_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                            }
                        }
                    }
                    item(key = "playback_cast", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(title = stringResource(R.string.settings_cast_section)) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_cast_autoplay_title),
                                    description = stringResource(R.string.settings_cast_autoplay_subtitle),
                                    options = mapOf("false" to stringResource(R.string.settings_label_enabled), "true" to stringResource(R.string.settings_label_disabled)),
                                    selectedKey = if (uiState.disableCastAutoplay) "true" else "false",
                                    onSelectionChanged = { settingsViewModel.setDisableCastAutoplay(it.toBoolean()) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_cast_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                            }
                        }
                    }
                    item(key = "playback_background", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(
                                title = stringResource(R.string.settings_background_playback_section),
                                addBottomSpace = developerMode
                            ) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.settings_keep_playing_title),
                                    description = stringResource(R.string.settings_keep_playing_subtitle),
                                    options = mapOf("true" to stringResource(R.string.settings_label_on), "false" to stringResource(R.string.settings_label_off)),
                                    selectedKey = if (uiState.keepPlayingInBackground) "true" else "false",
                                    onSelectionChanged = { settingsViewModel.setKeepPlayingInBackground(it.toBoolean()) },
                                    leadingIcon = { Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                SettingsItem(
                                    title = stringResource(R.string.settings_battery_optimization_title),
                                    subtitle = stringResource(R.string.settings_battery_optimization_subtitle),
                                    onClick = {
                                        val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
                                        if (powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
                                            Toast.makeText(context, toastBatteryAlreadyDisabled, Toast.LENGTH_SHORT).show()
                                            return@SettingsItem
                                        }
                                        try {
                                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                                data = "package:${context.packageName}".toUri()
                                            }
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            try {
                                                val fallbackIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                                context.startActivity(fallbackIntent)
                                            } catch (e2: Exception) {
                                                Toast.makeText(context, toastBatterySettingsUnavailable, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_all_inclusive_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                            }
                        }
                    }
                    if (developerMode) {
                        item(key = "playback_advanced", contentType = "settings_subsection") {
                            Column {
                                SettingsSubsection(
                                    title = stringResource(R.string.settings_section_advanced),
                                    addBottomSpace = false
                                ) {
                                    SwitchSettingItem(
                                        title = stringResource(R.string.settings_replaygain_enable_title),
                                        subtitle = stringResource(R.string.settings_replaygain_enable_subtitle),
                                        checked = uiState.replayGainEnabled,
                                        onCheckedChange = { settingsViewModel.setReplayGainEnabled(it) },
                                        leadingIcon = { Icon(painterResource(R.drawable.rounded_volume_down_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                    )
                                    AnimatedVisibility(
                                        visible = uiState.replayGainEnabled,
                                        enter = expandVertically(animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(animationSpec = spring(stiffness = 400f)),
                                        exit = shrinkVertically(animationSpec = spring(stiffness = 500f)) + fadeOut(animationSpec = spring(stiffness = 500f))
                                    ) {
                                        ThemeSelectorItem(
                                            label = stringResource(R.string.settings_gain_mode_title),
                                            description = stringResource(R.string.settings_gain_mode_subtitle),
                                            options = mapOf("track" to stringResource(R.string.settings_gain_mode_track), "album" to stringResource(R.string.settings_gain_mode_album)),
                                            selectedKey = if (uiState.replayGainUseAlbumGain) "album" else "track",
                                            onSelectionChanged = { settingsViewModel.setReplayGainUseAlbumGain(it == "album") },
                                            leadingIcon = { Icon(painterResource(R.drawable.rounded_volume_down_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                        )
                                    }
                                    SwitchSettingItem(
                                        title = stringResource(R.string.settings_hifi_mode_title),
                                        subtitle = if (uiState.hiFiModeDeviceSupported)
                                            stringResource(R.string.settings_hifi_mode_supported_subtitle)
                                        else
                                            stringResource(R.string.settings_hifi_mode_unsupported_subtitle),
                                        checked = uiState.hiFiModeEnabled,
                                        onCheckedChange = { settingsViewModel.setHiFiModeEnabled(it) },
                                        enabled = uiState.hiFiModeDeviceSupported,
                                        leadingIcon = { Icon(painterResource(R.drawable.outline_high_quality_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                    )
                                    // Spatial audio's Developer mode rows (§6.5): route, caps, storage, diagnostics.
                                    SpatialAudioDeveloperRows()
                                }
                            }
                        }
                    }
                }
                SettingsCategory.LYRICS -> {
                    item(key = "lyrics_screen", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(
                                title = stringResource(R.string.settings_lyrics_screen_section),
                                addBottomSpace = developerMode
                            ) {
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_immersive_lyrics_title),
                                    subtitle = stringResource(R.string.settings_immersive_lyrics_subtitle),
                                    checked = uiState.immersiveLyricsEnabled,
                                    onCheckedChange = { settingsViewModel.setImmersiveLyricsEnabled(it) },
                                    leadingIcon = { Icon(movingIcon(R.drawable.player_lyrics_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )

                                if (uiState.immersiveLyricsEnabled) {
                                    ThemeSelectorItem(
                                        label = stringResource(R.string.settings_auto_hide_delay_title),
                                        description = stringResource(R.string.settings_auto_hide_delay_subtitle),
                                        options = mapOf(
                                            "3000" to stringResource(R.string.settings_auto_hide_delay_3s),
                                            "4000" to stringResource(R.string.settings_auto_hide_delay_4s),
                                            "5000" to stringResource(R.string.settings_auto_hide_delay_5s),
                                            "6000" to stringResource(R.string.settings_auto_hide_delay_6s)
                                        ),
                                        selectedKey = uiState.immersiveLyricsTimeout.toString(),
                                        onSelectionChanged = { settingsViewModel.setImmersiveLyricsTimeout(it.toLong()) },
                                        leadingIcon = { Icon(Icons.Rounded.Timer, null, tint = MaterialTheme.colorScheme.secondary) }
                                    )
                                }

                                // Moved here from Experimental.
                                LyricBlurSettingItems(
                                    enabled = uiState.animatedLyricsBlurEnabled,
                                    strength = uiState.animatedLyricsBlurStrength,
                                    onEnabledChange = settingsViewModel::setAnimatedLyricsBlurEnabled,
                                    onStrengthChange = settingsViewModel::setAnimatedLyricsBlurStrength
                                )
                            }
                        }
                    }
                    if (developerMode) {
                        item(key = "lyrics_advanced", contentType = "settings_subsection") {
                            Column {
                                SettingsSubsection(
                                    title = stringResource(R.string.settings_section_advanced),
                                    addBottomSpace = false
                                ) {
                                    ThemeSelectorItem(
                                        label = stringResource(R.string.settings_lyrics_source_priority_title),
                                        description = stringResource(R.string.settings_lyrics_source_priority_subtitle),
                                        options = mapOf(
                                            LyricsSourcePreference.EMBEDDED_FIRST.name to stringResource(R.string.settings_lyrics_embedded_first),
                                            LyricsSourcePreference.API_FIRST.name to stringResource(R.string.settings_lyrics_online_first),
                                            LyricsSourcePreference.LOCAL_FIRST.name to stringResource(R.string.settings_lyrics_local_first)
                                        ),
                                        selectedKey = uiState.lyricsSourcePreference.name,
                                        onSelectionChanged = { key ->
                                            settingsViewModel.setLyricsSourcePreference(
                                                LyricsSourcePreference.fromName(key)
                                            )
                                        },
                                        leadingIcon = { Icon(movingIcon(R.drawable.player_lyrics_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                    )
                                    val lyricsTapOffsetMs by settingsViewModel.lyricsTapOffsetMs.collectAsStateWithLifecycle()
                                    SettingsItem(
                                        title = stringResource(R.string.settings_lyrics_tap_timing),
                                        subtitle = stringResource(R.string.settings_lyrics_tap_timing_sub, lyricsTapOffsetMs),
                                        leadingIcon = { Icon(Icons.Rounded.TouchApp, null, tint = MaterialTheme.colorScheme.secondary) },
                                        onClick = { showTapTimingDialog = true }
                                    )
                                    SettingsItem(
                                        title = stringResource(R.string.settings_reset_imported_lyrics_title),
                                        subtitle = stringResource(R.string.settings_reset_imported_lyrics_subtitle),
                                        leadingIcon = { Icon(Icons.Outlined.ClearAll, null, tint = MaterialTheme.colorScheme.secondary) },
                                        onClick = { showClearLyricsDialog = true }
                                    )
                                }
                            }
                        }
                    }
                }
                SettingsCategory.SING -> {
                    item(key = "sing_ready", contentType = "settings_subsection") {
                        Column {
                            com.theveloper.pixelplay.presentation.components.AutomaticStudioSettingsCard()
                            Spacer(Modifier.height(20.dp))
                        }
                    }
                    item(key = "sing_cloud", contentType = "settings_subsection") {
                        SettingsSingCloudSection(navController = navController)
                    }
                }
                SettingsCategory.ENDLESS -> {
                    item(key = "endless_section", contentType = "settings_subsection") {
                        EndlessSettingsSection(navController = navController, playerViewModel = playerViewModel)
                    }
                }
                SettingsCategory.SONG_TAP -> {
                    item(key = "song_tap_settings", contentType = "settings_subsection") {
                        SettingsSongTap(navController = navController)
                    }
                }
                SettingsCategory.LISTEN_PARTY -> {
                    item(key = "listen_party_settings", contentType = "settings_subsection") {
                        SettingsListenParty(navController = navController)
                    }
                }
                SettingsCategory.BEHAVIOR -> {
                    item(key = "behavior_gestures_haptics", contentType = "settings_subsection") {
                        SettingsGesturesAndHaptics(
                            tapBackgroundClosesPlayer = uiState.tapBackgroundClosesPlayer,
                            onTapBackgroundClosesPlayer = { settingsViewModel.setTapBackgroundClosesPlayer(it) },
                            hapticFeedbackEnabled = uiState.hapticsEnabled,
                            onHapticFeedbackEnabled = { settingsViewModel.setHapticsEnabled(it) }
                        )
                    }
                }
                SettingsCategory.AI_INTEGRATION -> {
                    // Where AI runs (one plain line) and Ask Taizo, for everyone.
                    item(key = "ai_claude_status", contentType = "settings_subsection") {
                        Column {
                            ClaudeStatusAndAssistantRows(playerViewModel = playerViewModel)
                            Spacer(Modifier.height(20.dp))
                        }
                    }
                    item(key = "ai_prompt", contentType = "settings_subsection") {
                        Column {
                            // Prompt Behavior Section
                            SettingsSubsection(
                                title = stringResource(R.string.settings_prompt_behavior_section),
                                addBottomSpace = developerMode
                            ) {
                                AiSystemPromptItem(
                                    systemPrompt = currentAiSystemPrompt,
                                    defaultPrompt = com.theveloper.pixelplay.data.preferences.AiPreferencesRepository.DEFAULT_SYSTEM_PROMPT,
                                    onSystemPromptSave = { settingsViewModel.onAiSystemPromptChange(it) },
                                    onReset = { settingsViewModel.resetAiSystemPrompt() },
                                    title = stringResource(R.string.settings_system_prompt_title),
                                    subtitle = stringResource(R.string.settings_system_prompt_subtitle)
                                )
                            }
                        }
                    }
                    val provider = com.theveloper.pixelplay.data.ai.provider.AiProvider.fromString(aiProvider)
                    val isCloudAssistantOn = provider != com.theveloper.pixelplay.data.ai.provider.AiProvider.ON_DEVICE
                    // Everything below is Developer mode only (where the AI runs, keys, models, tuning),
                    // so a normal listener's list ends with the personality card above.
                    if (!developerMode) return@LazyColumn
                    item(key = "ai_advanced_header", contentType = "settings_subsection") {
                        SettingsAdvancedHeader()
                    }
                    // On-device AI first: it is the default for every AI feature. Each row collects
                    // only the flows it shows.
                    item(key = "ai_on_device", contentType = "settings_subsection") {
                        Column {
                            val nanoStatus by settingsViewModel.nanoStatus.collectAsStateWithLifecycle()
                            val modelState by settingsViewModel.downloadedModelState.collectAsStateWithLifecycle()
                            val useDownloadedModel by settingsViewModel.useDownloadedModel.collectAsStateWithLifecycle()
                            val modelLoadError by settingsViewModel.downloadedModelLoadError.collectAsStateWithLifecycle()
                            val legacyModelBytes by settingsViewModel.legacyImportedModelBytes.collectAsStateWithLifecycle()
                            var showDownloadDialog by remember { mutableStateOf(false) }
                            var showDeleteDialog by remember { mutableStateOf(false) }
                            val spec = settingsViewModel.downloadedModelSpec
                            val modelReady = modelState is com.theveloper.pixelplay.data.ai.local.DownloadedModelState.Ready
                            val answerer = when {
                                isCloudAssistantOn -> LocalAiAnswerer.CLOUD
                                useDownloadedModel && modelReady -> LocalAiAnswerer.DOWNLOADED_MODEL
                                else -> LocalAiAnswerer.NANO
                            }

                            SettingsSubsection(title = stringResource(R.string.settings_local_ai_section)) {
                                GeminiNanoStatusRow(
                                    status = nanoStatus,
                                    answerer = answerer,
                                    onGetReady = { settingsViewModel.prepareNano() }
                                )
                                if (settingsViewModel.isDownloadedModelSupported) {
                                    SwitchSettingItem(
                                        title = stringResource(R.string.settings_local_ai_use_downloaded_title),
                                        subtitle = stringResource(
                                            R.string.settings_local_ai_use_downloaded_subtitle,
                                            spec.displayName,
                                            android.text.format.Formatter.formatShortFileSize(context, spec.sizeBytes)
                                        ),
                                        checked = useDownloadedModel,
                                        onCheckedChange = { enabled ->
                                            settingsViewModel.setUseDownloadedModel(enabled)
                                            // Offer the download; never start one by itself.
                                            if (enabled && modelState is com.theveloper.pixelplay.data.ai.local.DownloadedModelState.NotDownloaded) {
                                                showDownloadDialog = true
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.secondary)
                                        }
                                    )
                                    if (useDownloadedModel || modelState !is com.theveloper.pixelplay.data.ai.local.DownloadedModelState.NotDownloaded) {
                                        DownloadedModelRow(
                                            spec = spec,
                                            state = modelState,
                                            loadError = modelLoadError,
                                            cloudIsOn = isCloudAssistantOn,
                                            onDownload = { showDownloadDialog = true },
                                            onCancel = { settingsViewModel.cancelModelDownload() },
                                            onDelete = { showDeleteDialog = true }
                                        )
                                    }
                                }
                                legacyModelBytes?.let { bytes ->
                                    ActionSettingsItem(
                                        title = stringResource(R.string.settings_local_ai_legacy_title),
                                        subtitle = stringResource(
                                            R.string.settings_local_ai_legacy_subtitle,
                                            android.text.format.Formatter.formatShortFileSize(context, bytes)
                                        ),
                                        icon = {
                                            Icon(
                                                painter = painterResource(R.drawable.rounded_upload_file_24),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary
                                            )
                                        },
                                        primaryActionLabel = stringResource(R.string.settings_local_ai_legacy_action),
                                        onPrimaryAction = { settingsViewModel.removeLegacyImportedModel() }
                                    )
                                }
                            }

                            if (showDownloadDialog) {
                                // Free space is checked off the main thread; the button waits for it.
                                val hasRoomForModel by androidx.compose.runtime.produceState(initialValue = true) {
                                    value = settingsViewModel.checkRoomForModelDownload()
                                }
                                DownloadModelDialog(
                                    spec = spec,
                                    hasRoom = hasRoomForModel,
                                    onConfirm = { allowMetered ->
                                        showDownloadDialog = false
                                        settingsViewModel.downloadModel(allowMetered)
                                    },
                                    onDismiss = { showDownloadDialog = false }
                                )
                            }
                            if (showDeleteDialog) {
                                DeleteModelDialog(
                                    sizeBytes = (modelState as? com.theveloper.pixelplay.data.ai.local.DownloadedModelState.Ready)?.sizeBytes
                                        ?: spec.sizeBytes,
                                    onConfirm = {
                                        showDeleteDialog = false
                                        settingsViewModel.deleteDownloadedModel()
                                    },
                                    onDismiss = { showDeleteDialog = false }
                                )
                            }
                        }
                    }
                    // The built-in Claude key's monthly budget (device-local).
                    item(key = "ai_claude_budget", contentType = "settings_subsection") {
                        Column {
                            ClaudeBudgetRows()
                        }
                    }
                    // Cloud assistants: optional, off by default, and never an automatic fallback.
                    item(key = "ai_provider", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(title = stringResource(R.string.settings_cloud_ai_section)) {
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_cloud_ai_switch_title),
                                    subtitle = if (isCloudAssistantOn) {
                                        stringResource(R.string.settings_cloud_ai_switch_on, provider.displayName)
                                    } else {
                                        stringResource(R.string.settings_cloud_ai_switch_off)
                                    },
                                    checked = isCloudAssistantOn,
                                    onCheckedChange = { settingsViewModel.setCloudAssistantEnabled(it) },
                                    leadingIcon = { Icon(Icons.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                if (isCloudAssistantOn) {
                                    ThemeSelectorItem(
                                        label = stringResource(R.string.settings_cloud_ai_provider_title),
                                        description = stringResource(R.string.settings_cloud_ai_provider_subtitle),
                                        options = com.theveloper.pixelplay.data.ai.provider.AiProvider.cloudProviders.associate {
                                            it.name to it.displayName
                                        },
                                        selectedKey = aiProvider,
                                        onSelectionChanged = { settingsViewModel.onAiProviderChange(it) },
                                        leadingIcon = { Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.secondary) }
                                    )
                                    SwitchSettingItem(
                                        title = stringResource(R.string.settings_safe_token_title),
                                        subtitle = if (uiState.isSafeTokenLimitEnabled) {
                                            stringResource(R.string.settings_safe_token_on)
                                        } else {
                                            stringResource(R.string.settings_safe_token_off)
                                        },
                                        checked = uiState.isSafeTokenLimitEnabled,
                                        onCheckedChange = { settingsViewModel.setSafeTokenLimitEnabled(it) },
                                        leadingIcon = {
                                            Icon(
                                                painterResource(R.drawable.rounded_monitoring_24),
                                                null,
                                                tint = if (uiState.isSafeTokenLimitEnabled) MaterialTheme.colorScheme.primary
                                                       else MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                    // Consolidated API Key Section — only for a cloud assistant (on-device has no key).
                    if (isCloudAssistantOn) {
                        item(key = "ai_credentials", contentType = "settings_subsection") {
                            Column {
                                SettingsSubsection(title = stringResource(R.string.settings_credentials_section)) {
                                    val sourceLabel = when(provider) {
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.GEMINI -> stringResource(R.string.settings_ai_source_gemini)
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.DEEPSEEK -> stringResource(R.string.settings_ai_source_deepseek)
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.GROQ -> stringResource(R.string.settings_ai_source_groq)
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.MISTRAL -> stringResource(R.string.settings_ai_source_mistral)
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.NVIDIA -> stringResource(R.string.settings_ai_source_nvidia)
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.KIMI -> stringResource(R.string.settings_ai_source_kimi)
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.GLM -> stringResource(R.string.settings_ai_source_glm)
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.OPENAI -> stringResource(R.string.settings_ai_source_openai)
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.OPENROUTER -> "OpenRouter (openrouter.ai)"
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.OLLAMA -> "Ollama (local server)"
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.CUSTOM -> "Custom Provider"
                                        com.theveloper.pixelplay.data.ai.provider.AiProvider.ON_DEVICE -> "On-device"
                                    }

                                    // Gemini is the one provider with a genuine no-cost, no-card-required
                                    // free tier — surfacing the signup link right here turns "go find an
                                    // API key somewhere" into a single tap, for the provider where that
                                    // tap actually leads somewhere free.
                                    if (provider == com.theveloper.pixelplay.data.ai.provider.AiProvider.GEMINI && currentAiApiKey.isBlank()) {
                                        SettingsItem(
                                            title = stringResource(R.string.settings_ai_get_free_key),
                                            subtitle = stringResource(R.string.settings_ai_get_free_key_subtitle),
                                            onClick = {
                                                try {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, "https://aistudio.google.com/apikey".toUri())
                                                    )
                                                } catch (e: Exception) {
                                                    Toast.makeText(context, "Couldn't open the browser", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            leadingIcon = { Icon(Icons.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.primary) }
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }

                                    AiApiKeyItem(
                                        apiKey = currentAiApiKey,
                                        onApiKeySave = { settingsViewModel.onAiApiKeyChange(it) },
                                        title = stringResource(R.string.settings_ai_api_key_title, provider.displayName),
                                        subtitle = stringResource(R.string.settings_ai_api_key_subtitle, sourceLabel)
                                    )
                                }
                            }
                        }
                    }
                    // Model Selection Section
                    if (isCloudAssistantOn && currentAiApiKey.isNotBlank()) {
                        item(key = "ai_model", contentType = "settings_subsection") {
                            Column {
                                    SettingsSubsection(title = stringResource(R.string.settings_model_selection_section)) {
                                        if (uiState.isLoadingModels) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(16.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                                ) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(24.dp),
                                                        strokeWidth = 2.dp
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.settings_loading_models),
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        } else if (uiState.modelsFetchError != null) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.errorContainer,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = uiState.modelsFetchError ?: stringResource(R.string.settings_models_fetch_failed),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                                    modifier = Modifier.padding(16.dp)
                                                )
                                            }
                                        } else if (uiState.availableModels.isNotEmpty()) {
                                            SearchableModelSelector(
                                                label = stringResource(R.string.settings_ai_model_title),
                                                description = stringResource(R.string.settings_ai_model_subtitle),
                                                models = uiState.availableModels,
                                                selectedModelName = currentAiModel.ifEmpty { uiState.availableModels.firstOrNull()?.name ?: "" },
                                                onModelSelected = { settingsViewModel.onAiModelChange(it) },
                                                leadingIcon = { Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.secondary) }
                                            )
                                        }
                                    }
                            }
                        }
                    }
                    // Base URL Section (only for configurable URL providers)
                    if (isCloudAssistantOn && provider.hasConfigurableUrl) {
                        item(key = "ai_base_url", contentType = "settings_subsection") {
                            Column {
                                val currentAiBaseUrl by settingsViewModel.currentAiBaseUrl.collectAsStateWithLifecycle()
                                    SettingsSubsection(title = "API Base URL") {
                                        AiApiKeyItem(
                                            apiKey = currentAiBaseUrl,
                                            onApiKeySave = { settingsViewModel.onAiBaseUrlChange(provider, it) },
                                            title = "Base URL",
                                            subtitle = if (provider == com.theveloper.pixelplay.data.ai.provider.AiProvider.OLLAMA)
                                                "e.g. http://192.168.1.50:11434/v1 (your Ollama server's LAN address)"
                                            else
                                                "e.g. https://api.example.com/v1"
                                        )
                                    }
                            }
                        }
                    }
                    item(key = "ai_advanced_toggle", contentType = "settings_subsection") {
                        Column {
                            Spacer(modifier = Modifier.height(8.dp))
                            val advancedRotation by animateFloatAsState(targetValue = if (showAdvancedAiSettings) 180f else 0f)
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { showAdvancedAiSettings = !showAdvancedAiSettings },
                                color = MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Generation and usage",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.rotate(advancedRotation)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                    if (showAdvancedAiSettings) {
                        item(key = "ai_generation", contentType = "settings_subsection") {
                            Column {
                                // Generation Parameters Section
                                SettingsSubsection(title = "Generation Parameters") {
                                    Text(
                                        text = stringResource(R.string.settings_claude_generation_note),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                                    )
                                    SliderSettingsItem(
                                        label = "Temperature",
                                        value = settingsViewModel.aiTemperature.collectAsStateWithLifecycle().value,
                                        valueRange = 0.0f..2.0f,
                                        steps = 20,
                                        onValueChange = { settingsViewModel.onAiTemperatureChange(it) },
                                        valueText = { String.format(Locale.US, "%.2f", it) }
                                    )
                                    Text(
                                        text = "Controls randomness. Lower = more deterministic, higher = more creative.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                                    )
                                    if (isCloudAssistantOn) {
                                    SliderSettingsItem(
                                        label = "Top P",
                                        value = settingsViewModel.aiTopP.collectAsStateWithLifecycle().value,
                                        valueRange = 0.0f..1.0f,
                                        steps = 20,
                                        onValueChange = { settingsViewModel.onAiTopPChange(it) },
                                        valueText = { String.format(Locale.US, "%.2f", it) }
                                    )
                                    Text(
                                        text = "Nucleus sampling. Higher = more diverse tokens considered.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                                    )
                                    SliderSettingsItem(
                                        label = "Top K",
                                        value = settingsViewModel.aiTopK.collectAsStateWithLifecycle().value.toFloat(),
                                        valueRange = 1f..100f,
                                        steps = 99,
                                        onValueChange = { settingsViewModel.onAiTopKChange(it.toInt()) },
                                        valueText = { it.toInt().toString() }
                                    )
                                    Text(
                                        text = "Limits token selection to the K most likely candidates.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                                    )
                                    SliderSettingsItem(
                                        label = "Max Output Tokens",
                                        value = settingsViewModel.aiMaxTokens.collectAsStateWithLifecycle().value.toFloat(),
                                        valueRange = 128f..8192f,
                                        steps = 63,
                                        onValueChange = { settingsViewModel.onAiMaxTokensChange(it.toInt()) },
                                        valueText = { it.toInt().toString() }
                                    )
                                    Text(
                                        text = "Maximum length of the AI response. Higher = longer but more expensive.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                                    )
                                    SliderSettingsItem(
                                        label = "Presence Penalty",
                                        value = settingsViewModel.aiPresencePenalty.collectAsStateWithLifecycle().value,
                                        valueRange = -2.0f..2.0f,
                                        steps = 40,
                                        onValueChange = { settingsViewModel.onAiPresencePenaltyChange(it) },
                                        valueText = { String.format(Locale.US, "%.1f", it) }
                                    )
                                    Text(
                                        text = "Penalizes repeated topics. Positive = more diverse topics.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                                    )
                                    SliderSettingsItem(
                                        label = "Frequency Penalty",
                                        value = settingsViewModel.aiFrequencyPenalty.collectAsStateWithLifecycle().value,
                                        valueRange = -2.0f..2.0f,
                                        steps = 40,
                                        onValueChange = { settingsViewModel.onAiFrequencyPenaltyChange(it) },
                                        valueText = { String.format(Locale.US, "%.1f", it) }
                                    )
                                    Text(
                                        text = "Penalizes repeated phrases. Positive = more natural language.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                                    )
                                    }
                                }
                            }
                        }
                        if (isCloudAssistantOn) {
                        item(key = "ai_song_data", contentType = "settings_subsection") {
                            Column {
                                // Song Data Configuration Section
                                SettingsSubsection(title = "Song Data Configuration") {
                                    val aiSampleSize by settingsViewModel.aiSampleSize.collectAsStateWithLifecycle()
                                    SliderSettingsItem(
                                        label = "Sample Size",
                                        value = aiSampleSize.toFloat(),
                                        valueRange = 10f..120f,
                                        steps = 11,
                                        onValueChange = { settingsViewModel.onAiSampleSizeChange(it.toInt()) },
                                        valueText = { "${it.toInt()} songs" }
                                    )
                                    Text(
                                        text = "Number of songs sent to the AI for playlist generation. More = better context but higher cost.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                                    )
                                    ThemeSelectorItem(
                                        label = "Digest Detail",
                                        description = "Controls how much listening history data is included",
                                        options = mapOf("safe" to "Concise (faster)", "full" to "Full (better quality)"),
                                        selectedKey = settingsViewModel.aiDigestMode.collectAsStateWithLifecycle().value,
                                        onSelectionChanged = { settingsViewModel.onAiDigestModeChange(it) },
                                        leadingIcon = {
                                            Icon(
                                                painterResource(R.drawable.rounded_monitoring_24),
                                                null,
                                                tint = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    )
                                    SwitchSettingItem(
                                        title = "Extended Song Fields",
                                        subtitle = "Include album, year, and genre info in song data sent to AI",
                                        checked = settingsViewModel.aiIncludeExtendedFields.collectAsStateWithLifecycle().value,
                                        onCheckedChange = { settingsViewModel.onAiIncludeExtendedFieldsChange(it) },
                                        leadingIcon = {
                                            Icon(
                                                painterResource(R.drawable.rounded_music_note_24),
                                                null,
                                                tint = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    )
                                }
                            }
                        }
                        item(key = "ai_usage", contentType = "settings_subsection") {
                            Column {
                                Spacer(modifier = Modifier.height(16.dp))

                                SettingsSubsection(title = stringResource(R.string.settings_ai_usage_report_section)) {
                                    val recentAiUsage by settingsViewModel.recentAiUsage.collectAsStateWithLifecycle()
                                    val totalPromptTokens by settingsViewModel.totalPromptTokens.collectAsStateWithLifecycle()
                                    val totalOutputTokens by settingsViewModel.totalOutputTokens.collectAsStateWithLifecycle()
                                    val totalThoughtTokens by settingsViewModel.totalThoughtTokens.collectAsStateWithLifecycle()

                                    val totalTokens = totalPromptTokens + totalOutputTokens + totalThoughtTokens
                                    val totalTokStr = String.format(Locale.US, "%,d", totalTokens)
                                    val promptTokStr = String.format(Locale.US, "%,d", totalPromptTokens)
                                    val outputTokStr = String.format(Locale.US, "%,d", totalOutputTokens)
                                    val thoughtTokStr = String.format(Locale.US, "%,d", totalThoughtTokens)

                                    ActionSettingsItem(
                                        title = stringResource(R.string.settings_total_consumption_title),
                                        subtitle = stringResource(
                                            R.string.settings_ai_usage_tokens_subtitle,
                                            totalTokStr,
                                            promptTokStr,
                                            outputTokStr,
                                            thoughtTokStr
                                        ),
                                        icon = {
                                            Icon(
                                                painter = painterResource(R.drawable.rounded_monitoring_24),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.tertiary
                                            )
                                        },
                                        primaryActionLabel = stringResource(R.string.settings_ai_clear_logs),
                                        onPrimaryAction = { settingsViewModel.clearAiUsageData() }
                                    )

                                    if (recentAiUsage.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(12.dp))
                                        var expanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                                        val rotation by animateFloatAsState(targetValue = if (expanded) 180f else 0f)
                                        
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { expanded = !expanded },
                                            color = Color.Transparent
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.rounded_monitoring_24),
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(12.dp))
                                                    Text(
                                                        text = stringResource(R.string.settings_ai_activity_log_title, recentAiUsage.size),
                                                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = GoogleSansRounded),
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Rounded.ExpandMore,
                                                    contentDescription = if (expanded) stringResource(R.string.settings_ai_hide_logs) else stringResource(R.string.settings_ai_show_logs),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.rotate(rotation)
                                                )
                                            }
                                        }

                                        AnimatedVisibility(
                                            visible = expanded,
                                            enter = expandVertically() + fadeIn(),
                                            exit = shrinkVertically() + fadeOut()
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 8.dp, bottom = 8.dp)
                                            ) {
                                                val dateFormat = SimpleDateFormat("MMMM d, yyyy", Locale.getDefault())
                                                val groupedUsage = recentAiUsage.groupBy { 
                                                    dateFormat.format(Date(it.timestamp)) 
                                                }

                                                groupedUsage.forEach { (date, items) ->
                                                    AiUsageDateHeader(date = date)
                                                    items.forEach { usage ->
                                                        AiUsageLogItem(usage = usage)
                                                    }
                                                    Spacer(modifier = Modifier.height(8.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }
                }
                SettingsCategory.BACKUP_RESTORE -> {
                    if (!uiState.backupInfoDismissed) {
                        item(key = "backup_info", contentType = "settings_subsection") {
                            Column {
                                    BackupInfoNoticeCard(
                                        onDismiss = { settingsViewModel.setBackupInfoDismissed(true) }
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                            }
                        }
                    }
                    item(key = "backup_create", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(title = stringResource(R.string.settings_create_backup_section)) {
                                ActionSettingsItem(
                                    title = stringResource(R.string.settings_export_backup_title),
                                    subtitle = stringResource(
                                        R.string.settings_export_backup_subtitle,
                                        buildBackupSelectionSummary(context, exportSections, developerMode)
                                    ),
                                    icon = {
                                        Icon(
                                            painter = painterResource(R.drawable.outline_save_24),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    },
                                    primaryActionLabel = stringResource(R.string.settings_action_select_export),
                                    onPrimaryAction = { showExportDataDialog = true },
                                    enabled = !uiState.isDataTransferInProgress
                                )
                            }
                        }
                    }
                    item(key = "backup_restore", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(
                                title = stringResource(R.string.settings_restore_backup_section),
                                addBottomSpace = false
                            ) {
                                ActionSettingsItem(
                                    title = stringResource(R.string.settings_import_backup_title),
                                    subtitle = stringResource(R.string.settings_import_backup_subtitle),
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Restore,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    },
                                    primaryActionLabel = stringResource(R.string.settings_action_select_restore),
                                    onPrimaryAction = { showImportFlow = true },
                                    enabled = !uiState.isDataTransferInProgress
                                )
                            }
                        }
                    }
                }
                SettingsCategory.DEVELOPER -> {
                    item(key = "developer_experiments", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(title = stringResource(R.string.settings_experiments_section)) {
                                SettingsItem(
                                    title = stringResource(R.string.settings_experimental_title),
                                    subtitle = stringResource(R.string.settings_experimental_subtitle),
                                    leadingIcon = { Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.settings_cd_open), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    onClick = { navController.navigateSafely(Screen.Experimental.route) }
                                )
                                SettingsItem(
                                    title = stringResource(R.string.settings_test_setup_title),
                                    subtitle = stringResource(R.string.settings_test_setup_subtitle),
                                    leadingIcon = { Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.tertiary) },
                                    onClick = {
                                        settingsViewModel.resetSetupFlow()
                                    }
                                )
                            }
                        }
                    }
                    item(key = "developer_maintenance", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(title = stringResource(R.string.settings_maintenance_section)) {
                                val brainEngine by settingsViewModel.brainEngine.collectAsStateWithLifecycle()
                                val brainRefreshEnabled by settingsViewModel.brainRefreshEnabled.collectAsStateWithLifecycle()
                                SwitchSettingItem(
                                    title = stringResource(R.string.brain_engine_title),
                                    subtitle = stringResource(R.string.brain_engine_subtitle),
                                    checked = brainEngine == com.theveloper.pixelplay.data.brain.BrainEngineChoice.BRAIN,
                                    onCheckedChange = { settingsViewModel.setBrainEngine(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_instant_mix_24), null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.brain_refresh_title),
                                    subtitle = stringResource(R.string.brain_refresh_subtitle),
                                    checked = brainRefreshEnabled,
                                    onCheckedChange = { settingsViewModel.setBrainRefreshEnabled(it) },
                                    leadingIcon = { Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                SettingsItem(
                                    title = stringResource(R.string.brain_data_row_title),
                                    subtitle = stringResource(R.string.brain_data_row_subtitle),
                                    leadingIcon = { Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.settings_cd_open), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    onClick = { navController.navigateSafely(Screen.BrainData.route) }
                                )
                                // Stage 5: what the phone measured from the song that is playing.
                                BrainMeasureRow(brainSession = playerViewModel.brainSession)
                                // Animated cover of the song that is playing: source, found / none / error, cache hit.
                                AnimatedCoverDiagnosticsRow(holder = playerViewModel.animatedCover)
                                val brainSpotifyShapes by settingsViewModel.brainSpotifyShapesPicks.collectAsStateWithLifecycle()
                                SwitchSettingItem(
                                    title = stringResource(R.string.brain_spotify_shapes_title),
                                    subtitle = stringResource(R.string.brain_spotify_shapes_subtitle),
                                    checked = brainSpotifyShapes,
                                    onCheckedChange = { settingsViewModel.setBrainSpotifyShapesPicks(it) },
                                    leadingIcon = { Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.secondary) }
                                )
                                val exportContext = LocalContext.current
                                ActionSettingsItem(
                                    title = stringResource(R.string.brain_export_title),
                                    subtitle = stringResource(R.string.brain_export_subtitle),
                                    icon = { Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.secondary) },
                                    primaryActionLabel = stringResource(R.string.brain_export_action),
                                    onPrimaryAction = {
                                        playerViewModel.brainSession.exportPlayEvents { path ->
                                            val message = if (path != null) exportContext.getString(R.string.brain_export_done, path)
                                            else exportContext.getString(R.string.brain_export_failed)
                                            Toast.makeText(exportContext, message, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                )
                                ActionSettingsItem(
                                    title = stringResource(R.string.settings_force_daily_mix_title),
                                    subtitle = stringResource(R.string.settings_force_daily_mix_subtitle),
                                    icon = { Icon(painterResource(R.drawable.rounded_instant_mix_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    primaryActionLabel = stringResource(R.string.settings_action_regenerate_daily_mix),
                                    onPrimaryAction = { showRegenerateDailyMixDialog = true }
                                )
                                ActionSettingsItem(
                                    title = stringResource(R.string.settings_force_stats_title),
                                    subtitle = stringResource(R.string.settings_force_stats_subtitle),
                                    icon = { Icon(painterResource(R.drawable.rounded_monitoring_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    primaryActionLabel = stringResource(R.string.settings_action_regenerate_stats),
                                    onPrimaryAction = { showRegenerateStatsDialog = true }
                                )
                                ActionSettingsItem(
                                    title = stringResource(R.string.settings_force_palette_title),
                                    subtitle = if (paletteRegenerateTargets.isEmpty()) {
                                        stringResource(R.string.settings_force_palette_empty)
                                    } else {
                                        stringResource(R.string.settings_force_palette_subtitle)
                                    },
                                    icon = { Icon(Icons.Outlined.Style, null, tint = MaterialTheme.colorScheme.secondary) },
                                    primaryActionLabel = if (isPaletteBulkRegenerateRunning) stringResource(R.string.settings_regenerating) else stringResource(R.string.settings_action_regenerate_all),
                                    onPrimaryAction = { showRegenerateAllPalettesDialog = true },
                                    secondaryActionLabel = stringResource(R.string.settings_action_choose_song),
                                    onSecondaryAction = { showPaletteRegenerateSheet = true },
                                    enabled = paletteRegenerateTargets.isNotEmpty() && !isAnyPaletteRegenerateRunning
                                )
                            }
                        }
                    }
                    item(key = "developer_diagnostics", contentType = "settings_subsection") {
                        Column {
                            SettingsSubsection(
                                title = stringResource(R.string.settings_diagnostics_section),
                                addBottomSpace = false
                            ) {
                                SettingsItem(
                                    title = stringResource(R.string.about_diagnostics_card_title),
                                    subtitle = stringResource(R.string.about_diagnostics_card_subtitle),
                                    leadingIcon = { Icon(Icons.Rounded.BugReport, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.settings_cd_open), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    onClick = { navController.navigateSafely(Screen.Diagnostics.route) }
                                )
                                SettingsItem(
                                    title = stringResource(R.string.settings_trigger_crash_title),
                                    subtitle = stringResource(R.string.settings_trigger_crash_subtitle),
                                    leadingIcon = { Icon(Icons.Outlined.Warning, null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = { settingsViewModel.triggerTestCrash() }
                                )
                            }
                        }
                    }
                }
                SettingsCategory.ABOUT -> {
                    // About has its own screen
                }
                SettingsCategory.EQUALIZER -> {
                    // Equalizer has its own screen, so this block is unreachable via standard navigation
                    // but required for exhaustiveness.
                }
                SettingsCategory.DEVICE_CAPABILITIES -> {
                    // Device Capabilities has its own screen
                }
            }

            item {
                // Spacer handled by contentPadding
                Spacer(Modifier.height(1.dp))
            }
        }

        ScreenChrome {
            CollapsibleCommonTopBar(
                collapseFraction = collapseFraction,
                headerHeight = with(density) { topBarHeight.value.toDp() },
                onBackClick = onBackClick,
                title = categoryTitle,
                maxLines = titleMaxLines
            )
        }

    }

    SettingsBackupTransferProgressHost(settingsViewModel)

    // Dialogs
    if (showPaletteRegenerateSheet) {
        AdaptiveModalBottomSheet(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            onDismissRequest = {
                if (!isAnyPaletteRegenerateRunning) {
                    showPaletteRegenerateSheet = false
                    paletteSongSearchQuery = ""
                }
            },
            sheetState = paletteRegenerateSheetState
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
            PaletteRegenerateSongSheetContent(
                songs = filteredPaletteSongs,
                isRunning = isPaletteRegenerateRunning,
                searchQuery = paletteSongSearchQuery,
                onSearchQueryChange = { paletteSongSearchQuery = it },
                onClearSearch = { paletteSongSearchQuery = "" },
                onSongClick = { song ->
                    if (isAnyPaletteRegenerateRunning) return@PaletteRegenerateSongSheetContent
                    isPaletteRegenerateRunning = true
                    coroutineScope.launch {
                        val success = playerViewModel.forceRegenerateAlbumPaletteForSong(song)
                        isPaletteRegenerateRunning = false
                        if (success) {
                            showPaletteRegenerateSheet = false
                            paletteSongSearchQuery = ""
                            Toast.makeText(
                                context,
                                dialogPaletteRegeneratedFormat.format(song.title),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            Toast.makeText(
                                context,
                                dialogPaletteRegenerateFailedFormat.format(song.title),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            )
            }
        }
    }

    if (showRegenerateAllPalettesDialog) {
        AdaptiveAlertDialog(
            icon = {
                Icon(
                    Icons.Outlined.Style,
                    null,
                    tint = if (isPaletteBulkRegenerateRunning) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                )
            },
            title = {
                Text(
                    if (isPaletteBulkRegenerateRunning) {
                        stringResource(R.string.settings_dialog_regenerating_palettes_title)
                    } else {
                        stringResource(R.string.settings_dialog_regenerate_palettes_title)
                    }
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (isPaletteBulkRegenerateRunning) {
                            stringResource(R.string.settings_dialog_regenerating_palettes_body, paletteBulkTotalCount)
                        } else {
                            stringResource(R.string.settings_dialog_regenerate_palettes_body, paletteRegenerateTargets.size)
                        }
                    )

                    if (isPaletteBulkRegenerateRunning) {
                        val progress = if (paletteBulkTotalCount > 0) {
                            paletteBulkCompletedCount.toFloat() / paletteBulkTotalCount.toFloat()
                        } else {
                            0f
                        }

                        LinearWavyProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(50)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )

                        Text(
                            text = stringResource(R.string.settings_dialog_palette_progress_format, paletteBulkCompletedCount, paletteBulkTotalCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            onDismissRequest = {
                if (!isPaletteBulkRegenerateRunning) {
                    showRegenerateAllPalettesDialog = false
                }
            },
            confirmButton = {
                if (isPaletteBulkRegenerateRunning) {
                    TextButton(
                        onClick = {},
                        enabled = false
                    ) {
                        Text(stringResource(R.string.settings_working_label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    TextButton(
                        onClick = {
                            isPaletteBulkRegenerateRunning = true
                            paletteBulkCompletedCount = 0
                            paletteBulkTotalCount = paletteRegenerateTargets.size

                            coroutineScope.launch {
                                var successCount = 0
                                paletteRegenerateTargets.forEachIndexed { index, song ->
                                    if (playerViewModel.forceRegenerateAlbumPaletteForSong(song)) {
                                        successCount++
                                    }
                                    paletteBulkCompletedCount = index + 1
                                }

                                isPaletteBulkRegenerateRunning = false
                                showRegenerateAllPalettesDialog = false

                                val totalCount = paletteRegenerateTargets.size
                                Toast.makeText(
                                    context,
                                    if (successCount == totalCount) {
                                        toastRegeneratedPalettesAllFormat.format(successCount)
                                    } else {
                                        toastRegeneratedPalettesPartialFormat.format(successCount, totalCount)
                                    },
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    ) {
                        Text(stringResource(R.string.settings_action_regenerate))
                    }
                }
            },
            dismissButton = {
                if (!isPaletteBulkRegenerateRunning) {
                    TextButton(
                        onClick = { showRegenerateAllPalettesDialog = false }
                    ) {
                        Text(stringResource(R.string.common_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        )
    }
    
     // Dialogs logic (copied)
    if (showTapTimingDialog) {
        LyricsTapTimingDialog(settingsViewModel = settingsViewModel, onDismiss = { showTapTimingDialog = false })
    }

    if (showClearLyricsDialog) {
        AdaptiveAlertDialog(
            icon = { Icon(Icons.Outlined.Warning, null) },
            title = { Text(stringResource(R.string.settings_dialog_reset_imported_lyrics_title)) },
            text = { Text(stringResource(R.string.settings_dialog_reset_imported_lyrics_body)) },
            onDismissRequest = { showClearLyricsDialog = false },
            confirmButton = { TextButton(onClick = { showClearLyricsDialog = false; playerViewModel.resetAllLyrics() }) { Text(stringResource(R.string.common_confirm), maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            dismissButton = { TextButton(onClick = { showClearLyricsDialog = false }) { Text(stringResource(R.string.common_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        )
    }

    if (showRegenerateDailyMixDialog) {
        val toastDailyMixRegenerationStarted = stringResource(R.string.settings_toast_daily_mix_regeneration_started)
        AdaptiveAlertDialog(
            icon = { Icon(painterResource(R.drawable.rounded_instant_mix_24), null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(stringResource(R.string.settings_dialog_regenerate_daily_mix_title)) },
            text = { Text(stringResource(R.string.settings_dialog_regenerate_daily_mix_body)) },
            onDismissRequest = { showRegenerateDailyMixDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRegenerateDailyMixDialog = false
                        playerViewModel.forceUpdateDailyMix()
                        Toast.makeText(context, toastDailyMixRegenerationStarted, Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text(stringResource(R.string.settings_action_regenerate), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = { TextButton(onClick = { showRegenerateDailyMixDialog = false }) { Text(stringResource(R.string.common_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        )
    }

    if (showRegenerateStatsDialog) {
        val toastStatsRegenerationStarted = stringResource(R.string.settings_toast_stats_regeneration_started)
        AdaptiveAlertDialog(
            icon = { Icon(painterResource(R.drawable.rounded_monitoring_24), null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(stringResource(R.string.settings_dialog_regenerate_stats_title)) },
            text = { Text(stringResource(R.string.settings_dialog_regenerate_stats_body)) },
            onDismissRequest = { showRegenerateStatsDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRegenerateStatsDialog = false
                        // Not a StatsViewModel: building one here loaded the whole library and computed
                        // the listening stats on every Settings category, for this one button.
                        settingsViewModel.requestStatsRefresh()
                        Toast.makeText(context, toastStatsRegenerationStarted, Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text(stringResource(R.string.settings_action_regenerate), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = { TextButton(onClick = { showRegenerateStatsDialog = false }) { Text(stringResource(R.string.common_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        )
    }

    if (showExportDataDialog) {
        val backupFileNameFormat = stringResource(R.string.settings_backup_file_name_format)
        BackupSectionSelectionDialog(
            operation = BackupOperationType.EXPORT,
            title = stringResource(R.string.settings_export_backup_title),
            supportingText = stringResource(R.string.settings_export_backup_hint),
            selectedSections = exportSections,
            confirmLabel = stringResource(R.string.settings_action_export_pxpl),
            inProgress = uiState.isDataTransferInProgress,
            onDismiss = { showExportDataDialog = false },
            onSelectionChanged = { exportSections = it },
            onConfirm = {
                showExportDataDialog = false
                val fileName = backupFileNameFormat.format(System.currentTimeMillis())
                exportLauncher.launch(fileName)
            }
        )
    }

    if (showImportFlow) {
        val restorePlan = uiState.restorePlan
        if (restorePlan != null && importFileUri != null) {
            // Step 2: Module selection from inspected backup
            ImportModuleSelectionDialog(
                plan = restorePlan,
                inProgress = uiState.isDataTransferInProgress,
                onDismiss = {
                    showImportFlow = false
                    importFileUri = null
                    settingsViewModel.clearRestorePlan()
                },
                onBack = {
                    importFileUri = null
                    settingsViewModel.clearRestorePlan()
                },
                onSelectionChanged = { settingsViewModel.updateRestorePlanSelection(it) },
                onConfirm = {
                    settingsViewModel.restoreFromPlan(importFileUri!!)
                    showImportFlow = false
                    importFileUri = null
                }
            )
        } else {
            // Step 1: File selection with backup history
            ImportFileSelectionDialog(
                backupHistory = uiState.backupHistory,
                isInspecting = uiState.isInspectingBackup,
                onDismiss = {
                    showImportFlow = false
                    importFileUri = null
                    settingsViewModel.clearRestorePlan()
                },
                onBrowseFile = { importFilePicker.launch("*/*") },
                onHistoryItemSelected = { entry ->
                    val uri = entry.uri.toUri()
                    importFileUri = uri
                    settingsViewModel.inspectBackupFile(uri)
                },
                onRemoveHistoryEntry = { settingsViewModel.removeBackupHistoryEntry(it) }
            )
        }
    }
}

private fun buildBackupSelectionSummary(
    context: Context,
    selected: Set<BackupSection>,
    developerMode: Boolean
): String {
    // Counted over the sections the picker lists (the technical ones show in Developer mode only).
    val listed = visibleBackupSections(BackupSection.entries, developerMode)
    val count = listed.count { it in selected }
    if (count == 0) return context.getString(R.string.settings_export_backup_none)
    return if (count == listed.size) {
        context.getString(R.string.settings_export_backup_all)
    } else {
        context.getString(R.string.settings_export_backup_partial, count, listed.size)
    }
}

private fun backupSectionIconRes(section: BackupSection): Int {
    return section.iconRes
}

@Composable
private fun BackupInfoNoticeCard(
    onDismiss: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                painter = painterResource(R.drawable.rounded_upload_file_24),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_backup_how_dialog_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.settings_backup_how_dialog_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
                )
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.rounded_close_24),
                    contentDescription = stringResource(R.string.settings_cd_close_notice),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BackupSectionSelectionDialog(
    operation: BackupOperationType,
    title: String,
    supportingText: String,
    selectedSections: Set<BackupSection>,
    confirmLabel: String,
    inProgress: Boolean,
    onDismiss: () -> Unit,
    onSelectionChanged: (Set<BackupSection>) -> Unit,
    onConfirm: () -> Unit
) {
    val listState = rememberLazyListState()
    // Technical sections (transition rules, engagement stats, ...) are listed in Developer mode
    // only; whether they are selected is left as it is.
    val developerMode = LocalDeveloperMode.current
    val listedSections = remember(developerMode) {
        visibleBackupSections(BackupSection.entries, developerMode)
    }
    val selectedCount = listedSections.count { it in selectedSections }
    val totalCount = listedSections.size
    val transitionState = remember { MutableTransitionState(false) }
    var shouldShowDialog by remember { mutableStateOf(true) }
    var onDialogHiddenAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    transitionState.targetState = shouldShowDialog

    fun closeDialog(afterClose: () -> Unit) {
        if (!shouldShowDialog) return
        onDialogHiddenAction = afterClose
        shouldShowDialog = false
    }

    LaunchedEffect(transitionState.currentState, transitionState.targetState) {
        if (!transitionState.currentState && !transitionState.targetState) {
            onDialogHiddenAction?.let { action ->
                onDialogHiddenAction = null
                action()
            }
        }
    }

    if (transitionState.currentState || transitionState.targetState) {
        AdaptiveFullScreenDialog(
            onDismissRequest = { closeDialog(onDismiss) },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            AnimatedVisibility(
                visibleState = transitionState,
                enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(animationSpec = tween(220)),
                exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut(animationSpec = tween(200)),
                label = "backup_section_dialog"
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentWindowInsets = WindowInsets.systemBars,
                        topBar = {
                            CenterAlignedTopAppBar(
                                title = {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontSize = 24.sp,
                                            textGeometricTransform = TextGeometricTransform(scaleX = 1.2f),
                                        ),
                                        fontFamily = GoogleSansRounded,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                navigationIcon = {
                                    FilledIconButton(
                                        modifier = Modifier.padding(start = 6.dp),
                                        onClick = { closeDialog(onDismiss) },
                                        colors = IconButtonDefaults.filledIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                            contentColor = MaterialTheme.colorScheme.onSurface
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.common_close)
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                                )
                            )
                        },
                        bottomBar = {
                            BottomAppBar(
                                windowInsets = WindowInsets.navigationBars,
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Absolute.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        FilledIconButton(
                                            onClick = { onSelectionChanged(BackupSection.entries.toSet()) },
                                            enabled = !inProgress,
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.round_select_all_24),
                                                contentDescription = stringResource(R.string.settings_cd_select_all)
                                            )
                                        }
                                        FilledIconButton(
                                            onClick = { onSelectionChanged(emptySet()) },
                                            enabled = !inProgress,
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                contentColor = MaterialTheme.colorScheme.onSurface
                                            )
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.baseline_deselect_24),
                                                contentDescription = stringResource(R.string.settings_cd_clear_selection)
                                            )
                                        }
                                    }

                                    ExtendedFloatingActionButton(
                                        onClick = { closeDialog(onConfirm) },
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .height(48.dp),
                                        shape = RoundedCornerShape(16.dp),
                                        containerColor = if (operation == BackupOperationType.EXPORT) {
                                            MaterialTheme.colorScheme.tertiaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer
                                        },
                                        contentColor = if (operation == BackupOperationType.EXPORT) {
                                            MaterialTheme.colorScheme.onTertiaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                    ) {
                                        if (inProgress) {
                                            LoadingIndicator(modifier = Modifier.height(20.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = if (operation == BackupOperationType.EXPORT) stringResource(R.string.settings_backup_exporting) else stringResource(R.string.settings_backup_importing),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        } else {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    painter = painterResource(
                                                        if (operation == BackupOperationType.EXPORT) {
                                                            R.drawable.outline_save_24
                                                        } else {
                                                            R.drawable.rounded_upload_file_24
                                                        }
                                                    ),
                                                    contentDescription = confirmLabel
                                                )

                                                Text(
                                                    text = if (operation == BackupOperationType.EXPORT) {
                                                        stringResource(R.string.settings_export_backup_title)
                                                    } else {
                                                        stringResource(R.string.settings_import_backup_title)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Column(
                            modifier = Modifier
                                .padding(innerPadding)
                                .fillMaxSize()
                                .padding(horizontal = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.62f),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = supportingText,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_backup_sections_selected, selectedCount, totalCount),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (inProgress) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            LoadingIndicator(modifier = Modifier.height(24.dp))
                                            Text(
                                                text = stringResource(R.string.settings_backup_transfer_in_progress),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(listedSections, key = { it.key }) { section ->
                                    val isSelected = section in selectedSections
                                    BackupSectionSelectableCard(
                                        section = section,
                                        selected = isSelected,
                                        enabled = !inProgress,
                                        onToggle = {
                                            onSelectionChanged(
                                                if (isSelected) selectedSections - section else selectedSections + section
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun BackupSectionSelectableCard(
    section: BackupSection,
    selected: Boolean,
    enabled: Boolean,
    detail: ModuleRestoreDetail? = null,
    onToggle: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
        } else {
            Color.Transparent
        },
        label = "backup_section_border"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (selected) 2.5.dp else 1.dp,
        label = "backup_section_border_width"
    )
    val iconContainerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        label = "backup_section_icon_bg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "backup_section_icon_tint"
    )

    AdaptivePressSurface(
        onClick = onToggle,
        enabled = enabled,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(width = borderWidth, color = borderColor),
        tonalElevation = if (selected) 2.dp else 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = iconContainerColor,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(backupSectionIconRes(section)),
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = section.label,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = GoogleSansRounded
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = section.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (detail != null && detail.entryCount > 0) {
                        Text(
                            text = stringResource(R.string.settings_import_backup_entries, detail.entryCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }

                Switch(
                    checked = selected,
                    onCheckedChange = { onToggle() },
                    enabled = enabled,
                    thumbContent = {
                        AnimatedContent(
                            targetState = selected,
                            transitionSpec = { fadeIn(tween(100)) togetherWith fadeOut(tween(100)) },
                            label = "switch_thumb_icon"
                        ) { isSelected ->
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.Check else Icons.Rounded.Close,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize)
                            )
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        checkedIconColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                        uncheckedIconColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            }
        }
    }
}

private const val BackupTransferDialogMinimumVisibilityMs = 1500L

@Composable
private fun SettingsBackupTransferProgressHost(settingsViewModel: SettingsViewModel) {
    val progress by settingsViewModel.dataTransferProgress.collectAsStateWithLifecycle()
    BackupTransferProgressDialogHost(progress = progress)
}

@Composable
private fun BackupTransferProgressDialogHost(progress: BackupTransferProgressUpdate?) {
    var visibleProgress by remember { mutableStateOf<BackupTransferProgressUpdate?>(null) }
    var visibleSinceMs by remember { mutableStateOf(0L) }
    var isHoldingForMinimumTime by remember { mutableStateOf(false) }

    LaunchedEffect(progress) {
        if (progress != null) {
            if (visibleProgress == null || isHoldingForMinimumTime) {
                visibleSinceMs = SystemClock.elapsedRealtime()
            }
            isHoldingForMinimumTime = false
            visibleProgress = progress
            return@LaunchedEffect
        }

        val currentVisibleProgress = visibleProgress ?: return@LaunchedEffect
        isHoldingForMinimumTime = true
        val elapsed = SystemClock.elapsedRealtime() - visibleSinceMs
        val remaining = BackupTransferDialogMinimumVisibilityMs - elapsed
        if (remaining > 0) {
            delay(remaining)
        }
        if (visibleProgress == currentVisibleProgress) {
            visibleProgress = null
            visibleSinceMs = 0L
        }
        isHoldingForMinimumTime = false
    }

    visibleProgress?.let { currentProgress ->
        BackupTransferProgressDialog(progress = currentProgress)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BackupTransferProgressDialog(progress: BackupTransferProgressUpdate) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 300),
        label = "BackupTransferProgress"
    )
    val progressPercent = (animatedProgress * 100f).roundToInt().coerceIn(0, 100)
    val statusText = when (progress.operation) {
        BackupOperationType.EXPORT -> stringResource(R.string.settings_backup_exporting)
        else -> stringResource(R.string.settings_backup_importing)
    }
    val stepText = stringResource(
        R.string.settings_backup_step_format,
        progress.step.coerceAtLeast(1),
        progress.totalSteps
    )

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        AdaptiveDialogSurface(
            shape = RoundedCornerShape(28.dp),
            tonalElevation = 6.dp,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (progress.operation == BackupOperationType.EXPORT) {
                        stringResource(R.string.settings_dialog_creating_backup)
                    } else {
                        stringResource(R.string.settings_dialog_restoring_backup)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold
                )

                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    LoadingIndicator(
                        modifier = Modifier
                            .fillMaxSize()
                            .scale(1.84f),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.settings_dialog_progress_percent, progressPercent),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = MaterialTheme.typography.labelLarge.fontSize * 1.4f
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }

                LinearWavyProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )

                Text(
                    text = progress.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = stringResource(R.string.settings_dialog_bullet_step, statusText, stepText),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                AnimatedContent(
                    targetState = progress.detail,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "BackupStepDetail"
                ) { animatedDetail ->
                    Text(
                        text = animatedDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                progress.section?.let { section ->
                    Text(
                        text = section.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ImportFileSelectionDialog(
    backupHistory: List<BackupHistoryEntry>,
    isInspecting: Boolean,
    onDismiss: () -> Unit,
    onBrowseFile: () -> Unit,
    onHistoryItemSelected: (BackupHistoryEntry) -> Unit,
    onRemoveHistoryEntry: (BackupHistoryEntry) -> Unit
) {
    val context = LocalContext.current
    val transitionState = remember { MutableTransitionState(false) }
    var shouldShowDialog by remember { mutableStateOf(true) }
    var onDialogHiddenAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    transitionState.targetState = shouldShowDialog

    fun closeDialog(afterClose: () -> Unit) {
        if (!shouldShowDialog) return
        onDialogHiddenAction = afterClose
        shouldShowDialog = false
    }

    LaunchedEffect(transitionState.currentState, transitionState.targetState) {
        if (!transitionState.currentState && !transitionState.targetState) {
            onDialogHiddenAction?.let { action ->
                onDialogHiddenAction = null
                action()
            }
        }
    }

    if (transitionState.currentState || transitionState.targetState) {
        AdaptiveFullScreenDialog(
            onDismissRequest = { closeDialog(onDismiss) },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            AnimatedVisibility(
                visibleState = transitionState,
                enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(animationSpec = tween(220)),
                exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut(animationSpec = tween(200)),
                label = "import_file_selection_dialog"
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentWindowInsets = WindowInsets.systemBars,
                        topBar = {
                            CenterAlignedTopAppBar(
                                title = {
                                    Text(
                                        text = stringResource(R.string.settings_import_backup_title),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontSize = 24.sp,
                                            textGeometricTransform = TextGeometricTransform(scaleX = 1.2f),
                                        ),
                                        fontFamily = GoogleSansRounded,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                navigationIcon = {
                                    FilledIconButton(
                                        modifier = Modifier.padding(start = 6.dp),
                                        onClick = { closeDialog(onDismiss) },
                                        colors = IconButtonDefaults.filledIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                            contentColor = MaterialTheme.colorScheme.onSurface
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.common_close)
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                                )
                            )
                        },
                        bottomBar = {
                            BottomAppBar(
                                windowInsets = WindowInsets.navigationBars,
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ExtendedFloatingActionButton(
                                        onClick = onBrowseFile,
                                        modifier = Modifier.height(48.dp),
                                        shape = RoundedCornerShape(16.dp),
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ) {
                                        if (isInspecting) {
                                            LoadingIndicator(modifier = Modifier.height(20.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(R.string.settings_backup_inspecting),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        } else {
                                            Icon(
                                                painter = painterResource(R.drawable.rounded_upload_file_24),
                                                contentDescription = null
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(R.string.settings_backup_browse_file),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Column(
                            modifier = Modifier
                                .padding(innerPadding)
                                .fillMaxSize()
                                .padding(horizontal = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.62f),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_import_backup_hint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (backupHistory.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.settings_import_recent_backups_section),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                                )
                            }

                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (backupHistory.isEmpty()) {
                                    item {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            shape = RoundedCornerShape(18.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(24.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Restore,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(36.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                                )
                                                Text(
                                                    text = stringResource(R.string.settings_import_no_recent_title),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = stringResource(R.string.settings_import_no_recent_subtitle),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    items(backupHistory, key = { it.uri }) { entry ->
                                        BackupHistoryCard(
                                            entry = entry,
                                            context = context,
                                            onSelect = { onHistoryItemSelected(entry) },
                                            onRemove = { onRemoveHistoryEntry(entry) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupHistoryCard(
    entry: BackupHistoryEntry,
    context: Context,
    onSelect: () -> Unit,
    onRemove: () -> Unit
) {
    val unknownShort = stringResource(R.string.settings_backup_history_modules_unknown)
    val dateText = remember(entry.createdAt) {
        val sdf = java.text.SimpleDateFormat("MMM d, yyyy 'at' h:mm a", java.util.Locale.getDefault())
        sdf.format(java.util.Date(entry.createdAt))
    }
    val sizeText = remember(entry.sizeBytes) {
        if (entry.sizeBytes > 0) Formatter.formatShortFileSize(context, entry.sizeBytes) else ""
    }
    val moduleCount = entry.modules.size

    AdaptivePressSurface(
        onClick = onSelect,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.rounded_upload_file_24),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = entry.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = GoogleSansRounded
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = dateText +
                            if (sizeText.isNotEmpty()) {
                                stringResource(R.string.settings_backup_history_dot_suffix, sizeText)
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }

                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.settings_remove_from_history),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // "N modules · vX · schema vN" is detail for the curious: Developer mode only.
            if (LocalDeveloperMode.current) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.settings_backup_history_modules_line,
                            moduleCount,
                            entry.appVersion.ifEmpty { unknownShort },
                            entry.schemaVersion
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ImportModuleSelectionDialog(
    plan: RestorePlan,
    inProgress: Boolean,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onSelectionChanged: (Set<BackupSection>) -> Unit,
    onConfirm: () -> Unit
) {
    BackupModuleSelectionDialog(
        plan = plan,
        inProgress = inProgress,
        onDismiss = onDismiss,
        onBack = onBack,
        onSelectionChanged = onSelectionChanged,
        onConfirm = onConfirm
    )
}
@Composable
private fun PaletteRegenerateSongSheetContent(
    songs: List<Song>,
    isRunning: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSongClick: (Song) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_force_palette_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.settings_force_palette_partial_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            enabled = !isRunning,
            placeholder = { Text(stringResource(R.string.settings_search_title_artist_album_placeholder)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotBlank()) {
                    IconButton(
                        onClick = onClearSearch,
                        enabled = !isRunning
                    ) {
                        Icon(Icons.Outlined.ClearAll, contentDescription = stringResource(R.string.common_clear_search))
                    }
                }
            },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer
            )
        )

        if (isRunning) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Text(
                    text = stringResource(R.string.settings_palette_regenerating_progress),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = 460.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (songs.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.settings_search_no_songs_match),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(songs, key = { it.id }) { song ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !isRunning) { onSongClick(song) }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = song.displayArtist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (song.album.isNotBlank()) {
                                Text(
                                    text = song.album,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "Low (256px) - Better performance" and friends: the Album art resolution picker's option labels. */
@StringRes
private fun albumArtQualityLineRes(quality: AlbumArtQuality): Int =
    when (quality) {
        AlbumArtQuality.LOW -> R.string.settings_exp_album_art_quality_low_line
        AlbumArtQuality.MEDIUM -> R.string.settings_exp_album_art_quality_medium_line
        AlbumArtQuality.HIGH -> R.string.settings_exp_album_art_quality_high_line
        AlbumArtQuality.ORIGINAL -> R.string.settings_exp_album_art_quality_original_line
    }

/** Tamaños en el formato del sistema, para que respeten idioma y unidades del dispositivo. */
private fun formatOfflineBytes(context: android.content.Context, bytes: Long): String =
    android.text.format.Formatter.formatShortFileSize(context, bytes.coerceAtLeast(0L))

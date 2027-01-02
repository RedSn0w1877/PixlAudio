package com.theveloper.pixelplay.presentation.components.player
import com.theveloper.pixelplay.presentation.components.newlook.PageGroundFill
import com.theveloper.pixelplay.presentation.components.newlook.rememberPageGround
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowFrame
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerWindows
import com.theveloper.pixelplay.presentation.lyrics.background.ArtworkSpriteBaker
import kotlinx.coroutines.flow.distinctUntilChanged
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import com.theveloper.pixelplay.data.model.Lyrics
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.res.stringResource
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.diagnostics.AdvancedPerformanceDiagnostics
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AlbumArtQuality
import com.theveloper.pixelplay.data.preferences.CarouselStyle
import com.theveloper.pixelplay.data.preferences.FullPlayerLoadingTweaks
import com.theveloper.pixelplay.presentation.components.AlbumCarouselSection
import com.theveloper.pixelplay.presentation.components.LocalMaterialTheme
import com.theveloper.pixelplay.presentation.components.LyricsSheet
import com.theveloper.pixelplay.data.service.player.PlayerTransport
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnectReducer
import com.theveloper.pixelplay.presentation.components.PlayerSchemeMaterialTheme
import com.theveloper.pixelplay.presentation.components.ProvidePlayerScheme
import com.theveloper.pixelplay.presentation.components.player.newlook.GroundLook
import com.theveloper.pixelplay.presentation.components.player.newlook.PageScheme
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGate
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGround
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageActions
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageLandscape
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPagePlaces
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPagePortrait
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageSizes
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageSong
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPart
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerSideGround
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerStatusBarIcons
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerTools
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerTurn
import com.theveloper.pixelplay.presentation.components.player.newlook.RollDefaults
import com.theveloper.pixelplay.presentation.components.player.newlook.RollSong
import com.theveloper.pixelplay.presentation.components.player.newlook.SkipPrediction
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberPageScheme
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberPlayerPageActions
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberPlayerProgressState
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberRollState
import com.theveloper.pixelplay.ui.theme.LocalPixelPlayDarkTheme
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import com.theveloper.pixelplay.presentation.components.subcomps.FetchLyricsDialog
import com.theveloper.pixelplay.presentation.model.LocalDeveloperMode
import com.theveloper.pixelplay.presentation.spatial.SpatialAudioSheet
import com.theveloper.pixelplay.presentation.viewmodel.LyricsSearchUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerSheetState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.utils.LyricsImportFailureReason
import com.theveloper.pixelplay.utils.LyricsImportSecurity
import com.theveloper.pixelplay.utils.LyricsImportValidationResult
import com.theveloper.pixelplay.utils.ValidatedLyricsImport
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.State
import androidx.compose.animation.core.animate
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.lyricsPageScheme
import com.theveloper.pixelplay.presentation.utils.LocalPlayerGestureHost
import com.theveloper.pixelplay.presentation.utils.PlayerMenuRequest
import com.theveloper.pixelplay.presentation.utils.horizontalIntentSwipe
import kotlinx.coroutines.Job

/** The sync editor fades in over ~280 ms; the player underneath stops drawing after this. */
private const val EDITOR_COVER_DELAY_MS = 450L
private const val SKIP_COMMAND_GUARD_MS = 96L
/** While paused, how often the seek bar checks for a seek made outside the app. */
private const val PAUSED_PROGRESS_CHECK_MS = 250L
private const val LYRICS_GROUND_AHEAD_MS = 900L

/** So far up the queue lies under the clock. */
private const val QUEUE_AT_TOP = 0.96f

private enum class SkipDirection { PREVIOUS, NEXT }

private suspend fun validateLyricsImport(
    context: Context,
    uri: Uri
): LyricsImportValidationResult = withContext(Dispatchers.IO) {
    val contentResolver = context.contentResolver

    var fileName = ""
    var fileSize: Long? = null
    contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
        if (cursor.moveToFirst()) {
            fileName = if (nameIndex != -1) cursor.getString(nameIndex) else ""
            fileSize = if (sizeIndex != -1 && !cursor.isNull(sizeIndex)) {
                cursor.getLong(sizeIndex)
            } else {
                null
            }
        }
    }

    contentResolver.openInputStream(uri)?.use { inputStream ->
        LyricsImportSecurity.validateImportedLyricsFile(
            fileName = fileName,
            mimeType = contentResolver.getType(uri),
            inputStream = inputStream,
            reportedSizeBytes = fileSize
        )
    } ?: LyricsImportValidationResult.Invalid(LyricsImportFailureReason.EMPTY_CONTENT)
}

@androidx.annotation.OptIn(UnstableApi::class)
@SuppressLint("StateFlowValueCalledInComposition")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FullPlayerContent(
    currentSong: Song?,
    currentPlaybackQueue: ImmutableList<Song>,
    currentQueueSourceName: String,
    currentMediaItemIndex: Int = -1,
    isShuffleEnabled: Boolean,
    repeatMode: Int,
    allowRealtimeUpdates: Boolean = true,
    expansionFractionProvider: () -> Float,
    currentSheetState: PlayerSheetState,
    carouselStyle: String,
    loadingTweaks: FullPlayerLoadingTweaks,
    isSheetDragGestureActive: Boolean = false,
    playerViewModel: PlayerViewModel, // For stable state like totalDuration and lyrics
    // State Providers
    currentPositionProvider: () -> Long,
    isPlayingProvider: () -> Boolean,
    playWhenReadyProvider: () -> Boolean,
    // What the transport buttons show: playing, or asked to play and still loading.
    transportPlayingProvider: (() -> Boolean)? = null,
    isFavoriteProvider: () -> Boolean,
    totalDurationProvider: () -> Long,
    lyricsProvider: () -> Lyrics? = { null }, 
    // State
    isCastConnecting: Boolean = false,
    // Event Handlers
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onCollapse: () -> Unit,
    onShowQueueClicked: () -> Unit,
    onQueueDragStart: () -> Unit,
    onQueueDrag: (Float) -> Unit,
    onQueueRelease: (Float, Float) -> Unit,
    onShowCastClicked: () -> Unit,
    onShuffleToggle: () -> Unit,
    onRepeatToggle: () -> Unit,
    onFavoriteToggle: () -> Unit,
    /** Opens the equalizer screen; the player goes down first. */
    onOpenEqualizer: () -> Unit,
    /** What the buttons of this page become. */
    windows: PlayerWindows,
    /** The song's colours, without any fade: the page fades by itself, together with the cover. */
    targetSchemeProvider: () -> ColorScheme,
    /** What the lyrics and their editor wear: the calmer scheme they always had. */
    lyricsSchemeProvider: () -> ColorScheme,
    /** The page stands on the cover's own colours. False = on the scheme's plain surface. */
    coverGround: Boolean,
    /** Composed ahead of time and never seen: it must not touch the status bar. */
    isPrewarm: Boolean = false,
) {
    var retainedSong by remember { mutableStateOf(currentSong) }
    LaunchedEffect(currentSong?.id) {
        if (currentSong != null) {
            retainedSong = currentSong
        }
    }

    val song = currentSong ?: retainedSong ?: return // Keep the player visible while transitioning
    var showArtistPicker by rememberSaveable { mutableStateOf(false) }
    var showTaizoSheet by remember { mutableStateOf(false) }
    val taizoSheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val lyricsSearchUiState by playerViewModel.lyricsSearchUiState.collectAsStateWithLifecycle()
    val syncChipDismissedIds by playerViewModel.lyricsSyncEditor.chipDismissedSongIds
        .collectAsStateWithLifecycle(initialValue = emptySet())
    // While the sync editor covers the screen the lyrics sheet leaves composition, so its
    // karaoke frame loop and animated artwork don't keep running underneath.
    val lyricsSyncEditorOpen by remember(playerViewModel) {
        playerViewModel.lyricsSyncEditor.phase.map {
            it != com.theveloper.pixelplay.presentation.viewmodel.SyncPhase.Closed
        }
    }.collectAsStateWithLifecycle(initialValue = false)

    // The lyrics and the sync editor are opaque and full-screen. Once one of them covers it all, the
    // player underneath stops drawing (HWUI does no occlusion culling, so its blurred cover and
    // per-frame wavy progress would otherwise be replayed and overdrawn on every frame) and its
    // progress wave stops animating.
    val lyrics = windows.lyrics
    var editorCovering by remember { mutableStateOf(false) }
    LaunchedEffect(lyricsSyncEditorOpen) {
        if (lyricsSyncEditorOpen) {
            kotlinx.coroutines.delay(EDITOR_COVER_DELAY_MS)
            editorCovering = true
        } else {
            editorCovering = false
        }
    }
    val playerCovered by remember(lyrics) { derivedStateOf { editorCovering || lyrics.fills } }

    // Single subscription — replaces 11 independent collectAsStateWithLifecycle calls.
    // distinctUntilChanged in the ViewModel ensures this only emits when something
    // actually changed, batching multiple rapid updates into one recomposition.
    val fullPlayerSlice by playerViewModel.fullPlayerSlice.collectAsStateWithLifecycle()
    val currentSongArtists = fullPlayerSlice.currentSongArtists
    val lyricsSyncOffset = fullPlayerSlice.lyricsSyncOffset
    val albumArtQuality = fullPlayerSlice.albumArtQuality
    val playbackAudioMetadata = fullPlayerSlice.audioMetadata
    val showPlayerFileInfo = fullPlayerSlice.showPlayerFileInfo
    val immersiveLyricsEnabled = fullPlayerSlice.immersiveLyricsEnabled
    val immersiveLyricsTimeout = fullPlayerSlice.immersiveLyricsTimeout
    val isImmersiveTemporarilyDisabled = fullPlayerSlice.isImmersiveTemporarilyDisabled
    val isRemotePlaybackActive = fullPlayerSlice.isRemotePlaybackActive
    // The output button (route, Bluetooth, Spotify Connect) collects its own state in PlayerTools,
    // so output changes don't recompose this body.
    val navigationBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val queueGestureBottomExclusion = maxOf(20.dp, navigationBarBottomInset + 8.dp)
    val queueGestureBottomExclusionPx = with(LocalDensity.current) {
        queueGestureBottomExclusion.toPx()
    }

    var showFetchLyricsDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val fileImportScope = rememberCoroutineScope()
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri: Uri? ->
            uri?.let {
                fileImportScope.launch {
                    try {
                        val validation = validateLyricsImport(context, it)
                        val validatedImport: ValidatedLyricsImport = when (validation) {
                            is LyricsImportValidationResult.Valid -> validation.value
                            is LyricsImportValidationResult.Invalid -> {
                                playerViewModel.sendToast(
                                    LyricsImportSecurity.messageFor(validation.reason)
                                )
                                return@launch
                            }
                        }

                        val currentSongId = currentSong?.id?.toLongOrNull()
                        if (currentSongId == null) {
                            playerViewModel.sendToast("No song selected for lyrics import.")
                            return@launch
                        }

                        playerViewModel.importLyricsFromFile(currentSongId, validatedImport)
                        showFetchLyricsDialog = false
                        lyrics.open()
                    } catch (e: Exception) {
                        Timber.e(e, "Error reading imported lyrics file")
                        playerViewModel.sendToast("Error reading file.")
                    }
                }
            }
        }
    )

    // The duration is read by the progress section only (totalDurationProvider is backed by a
    // per-field derived state), so a duration emission doesn't re-run this whole body.
    // One frame-accurate position source for the seek bar: the same speed-aware, extrapolated
    // controller position the lyrics clock reads (no IPC, no boxing).
    val progressPositionSource = remember(playerViewModel) {
        com.theveloper.pixelplay.presentation.lyrics.LongSource { playerViewModel.currentPositionForLyrics() }
    }

    val isLandscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val darkTheme = LocalPixelPlayDarkTheme.current
    val reduceMotion = rememberReduceMotion()

    // Lógica para el botón de Lyrics en el reproductor expandido
    val onLyricsClick = {
        // Missing lyric text must not hide instrumental rendering or offline playback.
        lyrics.open()
    }

    // Spatial audio, Sing and Ask Taizo are rows of the song options sheet (3-dot button). That
    // sheet sits in the overlay layer; it asks, and the player opens the Spatial or the Taizo sheet
    // or toggles Sing (which then shows the lyrics it is for).
    val playerGestureHost = LocalPlayerGestureHost.current
    val latestSheetState by rememberUpdatedState(currentSheetState)
    LaunchedEffect(playerGestureHost, playerViewModel) {
        playerGestureHost?.playerMenuRequests?.collect { request ->
            when (request) {
                PlayerMenuRequest.SPATIAL_AUDIO -> windows.sound.open()
                PlayerMenuRequest.ASK_TAIZO -> showTaizoSheet = true
                PlayerMenuRequest.SING -> {
                    val sing = playerViewModel.singUi.value
                    val turningOn = !sing.active && sing.enabled
                    playerViewModel.toggleSing()
                    if (turningOn && latestSheetState == PlayerSheetState.EXPANDED) lyrics.open()
                }
            }
        }
    }

    if (showTaizoSheet) {
        com.theveloper.pixelplay.presentation.components.taizo.AskTaizoSheet(
            playerViewModel = playerViewModel,
            onDismissRequest = { showTaizoSheet = false },
            sheetState = taizoSheetState
        )
    }

    if (showFetchLyricsDialog) {
        MaterialTheme(
            colorScheme = LocalMaterialTheme.current,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes
        ) {
            FetchLyricsDialog(
                uiState = lyricsSearchUiState,
                currentSong = song, // Use 'song' which is derived from args/retained
                onConfirm = { forcePick ->
                    // El usuario confirma, iniciamos la búsqueda
                    playerViewModel.fetchLyricsForCurrentSong(forcePick)
                },
                onPickResult = { result ->
                    playerViewModel.acceptLyricsSearchResultForCurrentSong(result)
                },
                onManualSearch = { title, artist ->
                    playerViewModel.searchLyricsManually(title, artist)
                },
                onDismiss = {
                    // El usuario cancela o cierra el diálogo
                    showFetchLyricsDialog = false
                    playerViewModel.resetLyricsSearchState()
                },
                onImport = {
                    filePickerLauncher.launch(com.theveloper.pixelplay.utils.LyricsImportSecurity.pickerMimeTypes())
                }
            )
        }
    }

    // Observador para reaccionar al resultado de la búsqueda de letras
    LaunchedEffect(lyricsSearchUiState) {
        when (val state = lyricsSearchUiState) {
            is LyricsSearchUiState.Success -> {
                if (showFetchLyricsDialog) {
                    showFetchLyricsDialog = false
                    lyrics.open()
                    playerViewModel.resetLyricsSearchState()
                }
            }
            is LyricsSearchUiState.Error -> {
            }
            else -> Unit
        }
    }

    val onAlbumSongSelected: (Song, Int) -> Unit = { newSong, index ->
        playerViewModel.showAndPlaySong(
            song = newSong,
            contextSongs = currentPlaybackQueue,
            queueName = currentQueueSourceName,
            indexInQueue = index
        )
    }

    val openFirstArtist = {
        playerViewModel.triggerArtistNavigationFromPlayer(
            currentSongArtists.firstOrNull { it.id != 0L && it.id != -1L }?.id ?: song.artistId
        )
    }
    val onArtistClick = {
        if (currentSongArtists.size > 1) showArtistPicker = true else openFirstArtist()
    }

    // The song a skip is heading for, before the player gets there.
    var pendingSkip by remember { mutableStateOf<PendingSkip?>(null) }
    val currentQueueIndex = remember(song.id, currentMediaItemIndex, currentPlaybackQueue) {
        resolveQueueIndex(
            queue = currentPlaybackQueue,
            songId = song.id,
            currentMediaItemIndex = currentMediaItemIndex
        )
    }
    val skipRequests = remember {
        MutableSharedFlow<SkipDirection>(
            extraBufferCapacity = 16
        )
    }
    val latestQueue by rememberUpdatedState(currentPlaybackQueue)
    val latestSongId by rememberUpdatedState(song.id)
    val latestCurrentQueueIndex by rememberUpdatedState(currentQueueIndex)
    val latestRepeatMode by rememberUpdatedState(repeatMode)
    val latestIsRemotePlaybackActive by rememberUpdatedState(isRemotePlaybackActive)
    val latestCurrentPositionProvider by rememberUpdatedState(currentPositionProvider)
    val latestOnNext by rememberUpdatedState(onNext)
    val latestOnPrevious by rememberUpdatedState(onPrevious)

    LaunchedEffect(currentQueueIndex, pendingSkip) {
        if (pendingSkip?.index == currentQueueIndex) {
            pendingSkip = null
        }
    }

    // A skip that never arrives (a blocked song, a lost connection): back to what really plays.
    LaunchedEffect(pendingSkip, currentQueueIndex) {
        val target = pendingSkip ?: return@LaunchedEffect
        kotlinx.coroutines.delay(900)
        if (pendingSkip == target && currentQueueIndex != target.index) {
            pendingSkip = null
        }
    }

    LaunchedEffect(skipRequests) {
        skipRequests.collect { direction ->
            when (direction) {
                SkipDirection.NEXT -> latestOnNext()
                SkipDirection.PREVIOUS -> latestOnPrevious()
            }

            kotlinx.coroutines.delay(SKIP_COMMAND_GUARD_MS)
        }
    }

    fun predictSkipCarouselIndex(direction: SkipDirection): Int? {
        val queueSnapshot = latestQueue
        val baseIndex = pendingSkip?.index
            ?: latestCurrentQueueIndex
            ?: queueSnapshot.indexOfFirst { it.id == latestSongId }.takeIf { it >= 0 }

        // A cast device keeps its own queue: nothing to guess there.
        if (latestIsRemotePlaybackActive) return null
        val repeatAll = latestRepeatMode == Player.REPEAT_MODE_ALL
        return when (direction) {
            SkipDirection.NEXT -> SkipPrediction.next(baseIndex, queueSnapshot.size, repeatAll)
            SkipDirection.PREVIOUS -> SkipPrediction.previous(
                index = baseIndex,
                count = queueSnapshot.size,
                repeatAll = repeatAll,
                positionMs = latestCurrentPositionProvider(),
                // A Spotify Connect device starts the song again sooner than the player here.
                restartAfterMs = if (playerViewModel.spotifyConnect.playingOnName.value != null) {
                    SpotifyConnectReducer.RESTART_THRESHOLD_MS
                } else {
                    PlayerTransport.RESTART_THRESHOLD_MS
                }
            )
        }
    }

    fun requestSkip(direction: SkipDirection) {
        val predictedTargetIndex = predictSkipCarouselIndex(direction)
        if (skipRequests.tryEmit(direction) && predictedTargetIndex != null) {
            pendingSkip = PendingSkip(
                index = predictedTargetIndex,
                songId = latestQueue[predictedTargetIndex].id,
                way = if (direction == SkipDirection.NEXT) 1 else -1,
            )
        }
    }

    // What the page shows: the song a skip is heading for as soon as the button is pressed, else the
    // one that plays. The queue may have changed under a prediction, then it is void.
    val skipTarget = pendingSkip?.takeIf { currentPlaybackQueue.getOrNull(it.index)?.id == it.songId }
    val shownIndex = skipTarget?.index ?: currentQueueIndex
    val shownSong = skipTarget?.let { currentPlaybackQueue[it.index] } ?: song
    val turn = remember { PlayerTurn<Song> { it.id } }
    turn.moveTo(currentPlaybackQueue, shownIndex, shownSong.id, hint = skipTarget?.way ?: 0)

    // Open, in full view and nothing on top: only then a new song rolls in and TalkBack hears of it.
    val awake = allowRealtimeUpdates && !playerCovered
    val songChange = { PlayerGroundMath.changeOf(live = awake, reduceMotion = reduceMotion) }
    // The buttons' colours change with the tap, as cover and title do, where the song's colours are
    // made already (the next and the previous song's are). Else they follow when the player has them.
    val themes = playerViewModel.themeStateHolder
    val pageScheme = rememberPageScheme(
        key = Triple(shownSong.albumArtUriString, darkTheme, coverGround),
        target = {
            // Read in any case, so whatever changes there is noticed.
            val following = targetSchemeProvider()
            val ready = if (coverGround) themes.peekPlayerSchemes(shownSong.albumArtUriString) else null
            if (ready == null) following else if (darkTheme) ready.dark else ready.light
        },
        change = songChange
    )
    // Changes on every frame of a fade: read it while drawing, or it recomposes the whole player.
    val scheme = pageScheme.now

    // Spatial audio (cloud-audio-spec §6.5) and the way to the equalizer: the sound button and the
    // song options sheet's row open it; it wears the album-art colours.
    val sound = windows.sound
    if (sound.isMade) {
        PlayerSchemeMaterialTheme(scheme = scheme) {
            SpatialAudioSheet(
                onDismissRequest = { sound.close() },
                onEqualizerClick = {
                    // The player goes down, and the button with it.
                    sound.close(fades = true)
                    onOpenEqualizer()
                },
                window = sound
            )
        }
    }

    val albumCoverSection: @Composable (Modifier) -> Unit = { modifier ->
        FullPlayerAlbumCoverSection(
            song = song,
            currentPlaybackQueue = currentPlaybackQueue,
            currentMediaItemIndex = currentQueueIndex ?: currentMediaItemIndex,
            carouselStyle = carouselStyle,
            loadingTweaks = loadingTweaks,
            isSheetDragGestureActive = isSheetDragGestureActive,
            expansionFractionProvider = expansionFractionProvider,
            currentSheetState = currentSheetState,
            isPlayingProvider = isPlayingProvider,
            playWhenReadyProvider = playWhenReadyProvider,
            albumArtQuality = albumArtQuality,
            requestedScrollIndex = pendingSkip?.index,
            onSongSelected = onAlbumSongSelected,
            onAlbumClick = { albumSong ->
                playerViewModel.triggerAlbumNavigationFromPlayer(albumSong.albumId)
            },
            modifier = modifier
        )
    }

    // ---- The page's state. All of it lives above the parts that wait while the player opens
    // (DelayedContent drops its content on every close), so nothing starts over.
    val audioQuality by playerViewModel.audioQuality.collectAsStateWithLifecycle()
    val isAutoMixing by playerViewModel.isAutoMixing.collectAsStateWithLifecycle()
    val quality = rememberNowPlayingAudioBadge(
        song = song,
        metadata = playbackAudioMetadata,
        // Codec, bitrate and sample rate are jargon: only shown when the setting is on AND
        // Developer mode is on (the setting itself is in Appearance › Advanced).
        showAudioFileInfo = showPlayerFileInfo && LocalDeveloperMode.current,
        fallbackTierLabel = audioQuality.youTubeLabel
    )
    val badge = if (isAutoMixing) stringResource(R.string.player_mixing) else quality
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val pageSizes = PlayerPageSizes.of(windowHeight.value, isLandscape)
    val latestLiveUpdates by rememberUpdatedState(allowRealtimeUpdates)
    val progressState = rememberPlayerProgressState(
        songId = song.id,
        positionSource = progressPositionSource,
        reportedDurationMs = totalDurationProvider(),
        songDurationMs = song.duration,
        isPlaying = isPlayingProvider,
        isVisible = { expansionFractionProvider() > 0.01f && !playerCovered },
        isLive = { latestLiveUpdates },
        reduceMotion = reduceMotion
    )
    val shownLengthMs = if (shownSong.id == song.id) progressState.durationMs else shownSong.duration
    val rollState = rememberRollState(
        song = RollSong(
            key = turn.key,
            title = shownSong.title,
            artist = shownSong.displayArtist,
            length = RollDefaults.clock((shownLengthMs / 1000L).toInt())
        ),
        awake = awake,
        titleScale = pageSizes.title,
        direction = { turn.direction }
    )
    val neighbours = remember(currentPlaybackQueue, shownIndex) {
        if (shownIndex == null) emptyList() else listOfNotNull(
            currentPlaybackQueue.getOrNull(shownIndex + 1)?.title,
            currentPlaybackQueue.getOrNull(shownIndex - 1)?.title
        )
    }
    // Only the buffering flag: the whole StablePlayerState emits several times per skip.
    val isBuffering = remember(playerViewModel) {
        playerViewModel.stablePlayerState.map { it.isBuffering }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = playerViewModel.stablePlayerState.value.isBuffering)

    // Both kept while nothing in them changes: this body runs several times per skip, and new
    // objects would take the whole page through composition with it, in the middle of the roll.
    val transportPlaying = transportPlayingProvider ?: isPlayingProvider
    val pageSong = remember(rollState, progressState, neighbours, badge, isFavoriteProvider, transportPlaying, isBuffering) {
        PlayerPageSong(
            roll = rollState,
            progress = progressState,
            neighbours = neighbours,
            badge = badge,
            isFavorite = isFavoriteProvider,
            isPlaying = transportPlaying,
            isLoading = { isBuffering.value }
        )
    }
    val pageActions = rememberPlayerPageActions(PlayerPageActions(
        onClose = onCollapse,
        onMore = { windows.menu.open() },
        onArtist = onArtistClick,
        onArtistLongPress = openFirstArtist,
        onLike = onFavoriteToggle,
        onSeek = { targetMs ->
            AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                type = AdvancedPerformanceDiagnostics.EventTypes.UI,
                name = "player_seek_commit"
            ) {
                mapOf(
                    "targetMs" to targetMs.toString(),
                    "durationMs" to progressState.durationMs.toString()
                )
            }
            onSeek(targetMs)
        },
        onPrevious = { requestSkip(SkipDirection.PREVIOUS) },
        onPlayPause = onPlayPause,
        onNext = { requestSkip(SkipDirection.NEXT) },
        onLyrics = onLyricsClick
    ))
    val groundLook = remember(coverGround, darkTheme, scheme) {
        GroundLook(colorful = coverGround, darkTheme = darkTheme, surface = { scheme().surface })
    }
    val tools: @Composable () -> Unit = {
        PlayerTools(
            playerViewModel = playerViewModel,
            isCastConnecting = isCastConnecting,
            isExpanded = currentSheetState == PlayerSheetState.EXPANDED,
            scheme = scheme,
            onSound = { sound.open() },
            onOutput = onShowCastClicked,
            onQueue = onShowQueueClicked,
            windows = windows
        )
    }
    val gate: PlayerGate = { part, placeholder, content ->
        DelayedContent(
            shouldDelay = loadingTweaks.delayAll || when (part) {
                PlayerPart.SONG -> loadingTweaks.delaySongMetadata
                PlayerPart.PROGRESS -> loadingTweaks.delayProgressBar
                PlayerPart.CONTROLS -> loadingTweaks.delayControls
            },
            showPlaceholders = loadingTweaks.showPlaceholders,
            applyPlaceholderDelayOnClose = loadingTweaks.applyPlaceholdersOnClose,
            switchOnDragRelease = loadingTweaks.switchOnDragRelease,
            isSheetDragGestureActive = isSheetDragGestureActive,
            sharedBoundsModifier = Modifier.fillMaxSize(),
            expansionFractionProvider = expansionFractionProvider,
            isExpandedOverride = currentSheetState == PlayerSheetState.EXPANDED,
            normalStartThreshold = when (part) {
                PlayerPart.SONG -> 0.20f
                PlayerPart.PROGRESS -> 0.08f
                PlayerPart.CONTROLS -> 0.42f
            },
            delayAppearThreshold = loadingTweaks.contentAppearThresholdPercent / 100f,
            delayCloseThreshold = 1f - (loadingTweaks.contentCloseThresholdPercent / 100f),
            placeholder = { if (!loadingTweaks.transparentPlaceholders) placeholder() },
            content = content
        )
    }

    // White status bar icons over the cover, and over the lyrics, which are dark in both themes. Not in
    // landscape, where the cover isn't under them, and not once the queue has come up to them: it has its
    // own background there.
    val darkAtTop by remember(currentSheetState, expansionFractionProvider, windows, isLandscape) {
        derivedStateOf {
            val queue = windows.queue
            currentSheetState == PlayerSheetState.EXPANDED && expansionFractionProvider() > 0.9f && !editorCovering &&
                !(queue.isSeen && !queue.isPulledAside() && queue.motion.high > QUEUE_AT_TOP) && (!isLandscape || lyrics.fills)
        }
    }
    PlayerStatusBarIcons(open = darkAtTop && !isPrewarm)

    PlayerGroundBehind(shownSong.albumArtUriString, windows, groundLook, songChange)
    Box(
        modifier = Modifier
            .fillMaxSize()
            // Read in the layer only: it never recomposes or re-lays out the player. While the lyrics or the
            // queue open it gets smaller and fainter, and it is not drawn at all once one covers it.
            .then(remember(windows) { windows.over.behind(hidden = { editorCovering }) })
            .pointerInput(currentSheetState, queueGestureBottomExclusionPx) {
            val queueDragActivationThresholdPx = 4.dp.toPx()
            val quickFlickVelocityThreshold = -520f

            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                // Check condition AFTER the down event occurs
                val isFullyExpanded = currentSheetState == PlayerSheetState.EXPANDED && expansionFractionProvider() >= 0.99f

                if (!isFullyExpanded) {
                    return@awaitEachGesture
                }

                val bottomGestureBoundaryY =
                    (size.height.toFloat() - queueGestureBottomExclusionPx).coerceAtLeast(0f)
                if (down.position.y >= bottomGestureBoundaryY) {
                    // Let the system Home/back gesture win near the bottom edge.
                    return@awaitEachGesture
                }

                // Proceed with gesture logic
                var dragConsumedByQueue = false
                val velocityTracker = VelocityTracker()
                var totalDrag = 0f
                velocityTracker.addPosition(down.uptimeMillis, down.position)

                drag(down.id) { change ->
                    val dragAmount = change.positionChange().y
                    totalDrag += dragAmount
                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                    val isDraggingUp = totalDrag < -queueDragActivationThresholdPx

                    if (isDraggingUp && !dragConsumedByQueue) {
                        dragConsumedByQueue = true
                        onQueueDragStart()
                    }

                    if (dragConsumedByQueue) {
                        change.consume()
                        onQueueDrag(dragAmount)
                    }
                }

                val velocity = velocityTracker.calculateVelocity().y
                if (dragConsumedByQueue) {
                    onQueueRelease(totalDrag, velocity)
                } else if (
                    totalDrag < -(queueDragActivationThresholdPx * 2f) &&
                    velocity < quickFlickVelocityThreshold
                ) {
                    // Treat short/fast upward flick as queue-open intent.
                    onQueueRelease(totalDrag, velocity)
                }
            }
        }
    ) {
        val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
        // MD3: 方向变化时先 alpha=0 再淡入新布局，避免双布局同时测量导致错位
        var contentVisible by remember(isLandscape) { mutableStateOf(false) }
        LaunchedEffect(isLandscape) { contentVisible = true }
        val contentAlpha by animateFloatAsState(
            targetValue = if (contentVisible) 1f else 0f,
            animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
            label = "orientationAlpha"
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = contentAlpha }
        ) {
            if (isLandscape) {
                PlayerPageLandscape(
                    song = pageSong,
                    actions = pageActions,
                    scheme = scheme,
                    darkTheme = darkTheme,
                    reduceMotion = reduceMotion,
                    sizes = pageSizes,
                    insets = insets,
                    // Portrait draws no ambient background: there the cover fills the whole player
                    // (owner 2026-12-04, 2026-12-09). Landscape keeps the picked ambient style.
                    ground = {
                        FullPlayerSideGround(playerViewModel, shownSong.albumArtUriString, groundLook, pageScheme, songChange, isPlayingProvider)
                    },
                    cover = { albumCoverSection(Modifier) },
                    tools = tools,
                    appear = expansionFractionProvider,
                    gate = gate,
                    windows = windows
                )
            } else {
                // The cover and its ground fill the whole player (PlayerGround); the swipe / tap /
                // double-tap / long-press of the old carousel live on the picture between the top
                // buttons and the title. Its animated cover plays only while expanded and not
                // covered by the lyrics page or the sync editor.
                PrefetchHeroNeighbors(
                    queue = currentPlaybackQueue,
                    currentIndex = shownIndex,
                    albumArtQuality = albumArtQuality,
                    prepareColors = themes::prepareSkipColors
                )
                val heroDrag = remember { mutableFloatStateOf(0f) }
                val places = remember { PlayerPagePlaces() }
                PlayerPagePortrait(
                    song = pageSong,
                    actions = pageActions,
                    scheme = scheme,
                    darkTheme = darkTheme,
                    reduceMotion = reduceMotion,
                    sizes = pageSizes,
                    insets = insets,
                    places = places,
                    ground = {
                        PlayerGround(
                            song = shownSong,
                            albumArtQuality = albumArtQuality,
                            animatedCover = playerViewModel.animatedCover,
                            videoActive = currentSheetState == PlayerSheetState.EXPANDED && !playerCovered,
                            look = groundLook,
                            titleTopPx = { places.titleTop },
                            direction = { turn.direction },
                            change = songChange,
                            dragOffsetPx = { heroDrag.floatValue },
                            artistTopPx = { places.artistTop }
                        )
                    },
                    coverGestures = {
                        FullPlayerHeroGestureArea(
                            song = song,
                            dragState = heroDrag,
                            onSwipeCommit = { direction ->
                                // Swipe left = next, right = previous (as the mini player).
                                requestSkip(if (direction < 0) SkipDirection.NEXT else SkipDirection.PREVIOUS)
                            },
                            onAlbumClick = { albumSong ->
                                playerViewModel.triggerAlbumNavigationFromPlayer(albumSong.albumId)
                            }
                        )
                    },
                    tools = tools,
                    appear = expansionFractionProvider,
                    gate = gate,
                    windows = windows
                )
            }
        }
    }
    LyricsGroundAhead(song.albumArtUriString, isWanted = awake)
    // Made when the finger comes down on the button, so the lines stand in their places before the window
    // begins to grow. Under the open editor it leaves composition: neither its frame loop nor its moving
    // artwork goes on in there.
    LyricsWindow(
        window = lyrics,
        isHidden = editorCovering,
        // The full player stays composed after it collapses: then the back gesture is not for the lyrics.
        takesBack = currentSheetState == PlayerSheetState.EXPANDED && !lyricsSyncEditorOpen
    ) {
        // A remembered lambda, not `playerViewModel::currentPositionForLyrics`: that reference is a
        // `Function0<Long>` behind a SAM wrapper (boxing every frame's position) and a new wrapper
        // on each run of this block, so LyricsSheet could never skip.
        val lyricsPositionSource = remember(playerViewModel) {
            com.theveloper.pixelplay.presentation.lyrics.LongSource { playerViewModel.currentPositionForLyrics() }
        }
        // The buttons around the lyrics wear the song's own dark colours, in both themes.
        val lyricsPage = rememberPageScheme(
            key = Pair(song.albumArtUriString, coverGround),
            target = {
                // Read in any case, so whatever changes there is noticed.
                val following = targetSchemeProvider()
                (if (coverGround) themes.peekPlayerSchemes(song.albumArtUriString)?.dark else null) ?: lyricsPageScheme(following)
            },
            change = { PlayerGroundMath.changeOf(live = lyrics.isSeen, reduceMotion = reduceMotion) }
        )
        ProvidePlayerScheme(lyricsSchemeProvider) {
            LyricsSheet(
                page = lyricsPage,
                stablePlayerStateFlow = playerViewModel.stablePlayerState,
                playbackPositionFlow = playerViewModel.currentPlaybackPosition,
                positionProvider = lyricsPositionSource,
                preparedLyricsFlow = playerViewModel.preparedLyrics,
                studioInstrumentalActiveFlow = playerViewModel.studioInstrumentalActive,
                onPlayInstrumental = playerViewModel::switchToStudioInstrumental,
                // The no-lyrics card's "Play original" and the toolbar's Sing share one path.
                onToggleStudioInstrumental = playerViewModel::toggleSing,
                translationStateFlow = playerViewModel.lyricsTranslationState,
                singUiFlow = playerViewModel.singUi,
                onSing = playerViewModel::toggleSing,
                onHoldSing = playerViewModel::holdSing,
                // The full player stays composed after it collapses: lyrics left open must not keep
                // the screen on over the library.
                screenAwake = currentSheetState == PlayerSheetState.EXPANDED,
                lyricsSearchUiState = lyricsSearchUiState,
                resetLyricsForCurrentSong = {
                    lyrics.close()
                    playerViewModel.resetLyricsForCurrentSong()
                },
                onSearchLyrics = { forcePick -> playerViewModel.fetchLyricsForCurrentSong(forcePick) },
                onPickResult = { playerViewModel.acceptLyricsSearchResultForCurrentSong(it) },
                onManualSearch = { title, artist -> playerViewModel.searchLyricsManually(title, artist) },
                onImportLyrics = { filePickerLauncher.launch(com.theveloper.pixelplay.utils.LyricsImportSecurity.pickerMimeTypes()) },
                onDismissLyricsSearch = { playerViewModel.resetLyricsSearchState() },
                lyricsSyncOffset = lyricsSyncOffset,
                onLyricsSyncOffsetChange = { currentSong?.id?.let { songId -> playerViewModel.setLyricsSyncOffset(songId, it) } },
                // Use the platform default font (fontFamily = null) for lyrics so extended
                // Unicode glyphs (e.g. Icelandic æ ð þ) render instead of tofu. The bundled
                // Google Sans Rounded variable font drops these codepoints at runtime. (#2427)
                lyricsTextStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = null),
                colorScheme = LocalMaterialTheme.current,
                onBackClick = { lyrics.close() },
                onSaveLyricsToFile = playerViewModel::saveLyricsToFile,
                onTranslateViaAi = { playerViewModel.translateLyricsViaAi() },
                onSeekTo = { playerViewModel.seekTo(it) },
                onPlayPause = {
                    playerViewModel.playPause()
                },
                onNext = onNext,
                onPrev = onPrevious,
                immersiveLyricsEnabled = immersiveLyricsEnabled,
                immersiveLyricsTimeout = immersiveLyricsTimeout,
                isImmersiveTemporarilyDisabled = isImmersiveTemporarilyDisabled,
                onSetImmersiveTemporarilyDisabled = { playerViewModel.setImmersiveTemporarilyDisabled(it) },
                isShuffleEnabled = isShuffleEnabled,
                repeatMode = repeatMode,
                isFavoriteProvider = isFavoriteProvider,
                onShuffleToggle = onShuffleToggle,
                onRepeatToggle = onRepeatToggle,
                onFavoriteToggle = onFavoriteToggle,
                onRetryLyrics = playerViewModel::retryLyricsForCurrentSong,
                onSyncYourself = if (isRemotePlaybackActive || isCastConnecting) null else {
                    { playerViewModel.openLyricsSyncEditor() }
                },
                syncChipDismissed = currentSong?.id?.let { it in syncChipDismissedIds } ?: true,
                onDismissSyncChip = { currentSong?.id?.let(playerViewModel.lyricsSyncEditor::dismissChip) }
            )
        }
    }

    // "Sync it yourself" editor: drawn above the lyrics sheet, closed unless a session is open.
    FullPlayerSyncEditor(playerViewModel, lyricsSchemeProvider)

    val artistPickerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    if (showArtistPicker && currentSongArtists.isNotEmpty()) {
        PlayerArtistPickerBottomSheet(
            song = song,
            artists = currentSongArtists,
            sheetState = artistPickerSheetState,
            onDismiss = { showArtistPicker = false },
            onArtistClick = { artist ->
                playerViewModel.triggerArtistNavigationFromPlayer(artist.id)
                showArtistPicker = false
            }
        )
    }
}

/** A skip on its way: where it leads in the queue, and whether it was next (1) or previous (-1). */
private data class PendingSkip(val index: Int, val songId: String, val way: Int)

/**
 * The background of the lyrics, made once per cover and off the main thread while the player stands open,
 * as it is made when they open. Without it they begin on a plain grey and fade for most of a second.
 */
@Composable
private fun LyricsGroundAhead(albumArtUri: String?, isWanted: Boolean) {
    val context = LocalContext.current.applicationContext
    val configuration = LocalConfiguration.current
    val shape = ArtworkSpriteBaker.aspectBucket(configuration.screenWidthDp, configuration.screenHeightDp)
    LaunchedEffect(albumArtUri, isWanted, shape) {
        if (!isWanted || albumArtUri.isNullOrBlank()) return@LaunchedEffect
        // Past the skip's own movement, and not for songs that are only skipped over.
        kotlinx.coroutines.delay(LYRICS_GROUND_AHEAD_MS)
        if (ArtworkSpriteBaker.peek(albumArtUri, shape) == null) ArtworkSpriteBaker.bake(context, albumArtUri, shape)
    }
}

/** In a scope of its own: a finger on the button makes the lyrics, and composes nothing of the player again. */
@Composable
private fun LyricsWindow(window: ButtonWindow, isHidden: Boolean, takesBack: Boolean, page: @Composable () -> Unit) {
    if (!window.isMade || isHidden) return
    WindowFrame(window, onDismiss = { window.close() }, takesBack = takesBack, page = page)
}

/** What is seen around the player while it is a little smaller: the same ground, at its full size. */
@Composable
private fun PlayerGroundBehind(albumArtUri: String?, windows: PlayerWindows, look: GroundLook, songChange: () -> PlayerGroundMath.Change) {
    val isSeen by remember(windows) { derivedStateOf { windows.over.part > 0f && !windows.over.covered } }
    if (isSeen) PageGroundFill(rememberPageGround(albumArtUri, look, songChange), Modifier.fillMaxSize())
}

/** In a scope of its own: it reads the album colours, which change on every frame of their fade. */
@Composable
private fun FullPlayerSyncEditor(playerViewModel: PlayerViewModel, scheme: () -> ColorScheme) {
    com.theveloper.pixelplay.presentation.lyrics.sync.LyricsSyncEditorOverlay(
        holder = playerViewModel.lyricsSyncEditor,
        colorScheme = scheme()
    )
}

/**
 * Behind the player on its side: the cover's colours, and over them the background picked in the
 * settings. (Upright the cover fills the whole player and no such background is drawn.)
 */
@Composable
private fun FullPlayerSideGround(
    playerViewModel: PlayerViewModel,
    albumArtUri: String?,
    look: GroundLook,
    scheme: PageScheme,
    songChange: () -> PlayerGroundMath.Change,
    isPlayingProvider: () -> Boolean
) {
    val style by playerViewModel.playerAmbientStyle.collectAsStateWithLifecycle()
    PlayerSideGround(albumArtUri, look, scheme, songChange, style) { modifier ->
        val audioSessionId by playerViewModel.audioSessionId.collectAsStateWithLifecycle()
        PlayerAmbientBackground(
            style = style,
            albumArtUri = albumArtUri,
            colorScheme = scheme.now,
            audioSessionIdProvider = { audioSessionId },
            isPlayingProvider = isPlayingProvider,
            modifier = modifier
        )
    }
}

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
private fun FullPlayerAlbumCoverSection(
    song: Song,
    currentPlaybackQueue: ImmutableList<Song>,
    currentMediaItemIndex: Int,
    carouselStyle: String,
    loadingTweaks: FullPlayerLoadingTweaks,
    isSheetDragGestureActive: Boolean,
    expansionFractionProvider: () -> Float,
    currentSheetState: PlayerSheetState,
    isPlayingProvider: () -> Boolean,
    playWhenReadyProvider: () -> Boolean,
    albumArtQuality: AlbumArtQuality,
    requestedScrollIndex: Int?,
    onSongSelected: (Song, Int) -> Unit,
    onAlbumClick: (Song) -> Unit,
    modifier: Modifier = Modifier
) {
    val shouldDelay = loadingTweaks.delayAll || loadingTweaks.delayAlbumCarousel
    val shouldApplyPausedScale = !isPlayingProvider() && !playWhenReadyProvider()
    // Use a short deterministic tween instead of spring(StiffnessLow). The original
    // spring took ~1s to settle, producing ~60 frames of graphicsLayer invalidations
    // that overlapped with any subsequent sheet-collapse gesture. A 260 ms tween
    // finishes well before the user can start the next gesture, keeping the album
    // art's "pause squish" visible but removing the long tail of frame work.
    val albumArtScale by animateFloatAsState(
        targetValue = if (shouldApplyPausedScale) 0.95f else 1f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "AlbumArtScale"
    )
    val artworkGestures = com.theveloper.pixelplay.presentation.utils.LocalPlayerGestures.current
    val gestureHost = com.theveloper.pixelplay.presentation.utils.LocalPlayerGestureHost.current
    val artworkHaptics = LocalHapticFeedback.current
    var heartTrigger by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val labelNext = stringResource(R.string.player_gesture_action_next)
    val labelPrevious = stringResource(R.string.player_gesture_action_previous)
    val labelLike = stringResource(R.string.player_gesture_action_like)
    val labelMore = stringResource(R.string.player_gesture_action_more)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .semantics {
                val actions = mutableListOf<androidx.compose.ui.semantics.CustomAccessibilityAction>()
                if (gestureHost != null) {
                    actions += androidx.compose.ui.semantics.CustomAccessibilityAction(labelNext) { gestureHost.skipNext(); true }
                    actions += androidx.compose.ui.semantics.CustomAccessibilityAction(labelPrevious) { gestureHost.skipPrevious(); true }
                    if (artworkGestures.playerDoubleTapLike) {
                        actions += androidx.compose.ui.semantics.CustomAccessibilityAction(labelLike) { gestureHost.toggleFavoriteCurrent(); true }
                    }
                    if (artworkGestures.playerLongPressActions) {
                        actions += androidx.compose.ui.semantics.CustomAccessibilityAction(labelMore) { gestureHost.requestSongOptions(song); true }
                    }
                }
                customActions = actions
            }
    ) {
        val carouselHeight = when (carouselStyle) {
            CarouselStyle.NO_PEEK -> maxWidth
            CarouselStyle.ONE_PEEK -> maxWidth * 0.8f
            CarouselStyle.TWO_PEEK -> maxWidth * 0.6f
            else -> maxWidth * 0.8f
        }

        DelayedContent(
            shouldDelay = shouldDelay,
            showPlaceholders = loadingTweaks.showPlaceholders,
            applyPlaceholderDelayOnClose = loadingTweaks.applyPlaceholdersOnClose,
            switchOnDragRelease = loadingTweaks.switchOnDragRelease,
            isSheetDragGestureActive = isSheetDragGestureActive,
            sharedBoundsModifier = Modifier.fillMaxWidth().height(carouselHeight),
            expansionFractionProvider = expansionFractionProvider,
            isExpandedOverride = currentSheetState == PlayerSheetState.EXPANDED,
            normalStartThreshold = 0.08f,
            delayAppearThreshold = loadingTweaks.contentAppearThresholdPercent / 100f,
            delayCloseThreshold = 1f - (loadingTweaks.contentCloseThresholdPercent / 100f),
            placeholder = {
                if (loadingTweaks.transparentPlaceholders) {
                    Box(
                        Modifier
                            .height(carouselHeight)
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleX = albumArtScale
                                scaleY = albumArtScale
                            }
                    )
                } else {
                    AlbumPlaceholder(
                        height = carouselHeight,
                        color = LocalMaterialTheme.current.onSurface.copy(alpha = 0.1f),
                        onColor = LocalMaterialTheme.current.onSurface.copy(alpha = 0.2f),
                        modifier = Modifier.graphicsLayer {
                            scaleX = albumArtScale
                            scaleY = albumArtScale
                        }
                    )
                }
            }
        ) {
            AlbumCarouselSection(
                currentSong = song,
                queue = currentPlaybackQueue,
                expansionFraction = 1f,
                currentMediaItemIndex = currentMediaItemIndex,
                requestedScrollIndex = requestedScrollIndex,
                onSongSelected = { newSong, index ->
                    if (newSong.id != song.id || index != currentMediaItemIndex) {
                        onSongSelected(newSong, index)
                    }
                },
                onAlbumClick = onAlbumClick,
                carouselStyle = carouselStyle,
                animateProgrammaticScroll = { expansionFractionProvider() > 0.01f },
                modifier = Modifier
                    .height(carouselHeight)
                    .graphicsLayer {
                        scaleX = albumArtScale
                        scaleY = albumArtScale
                    },
                albumArtQuality = albumArtQuality,
                itemCornerRadius = 18.dp,
                swipeEnabled = artworkGestures.playerSwipeSkip,
                onDoubleTap = if (artworkGestures.playerDoubleTapLike && gestureHost != null) {
                    {
                        gestureHost.toggleFavoriteCurrent()
                        heartTrigger++
                        artworkHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                } else null,
                onLongPress = if (artworkGestures.playerLongPressActions && gestureHost != null) {
                    { pressedSong ->
                        artworkHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        gestureHost.requestSongOptions(pressedSong)
                    }
                } else null
            )
        }
        com.theveloper.pixelplay.presentation.utils.HeartBurst(
            trigger = heartTrigger,
            modifier = Modifier.align(Alignment.Center)
        )
    }
}

private fun resolveQueueIndex(
    queue: ImmutableList<Song>,
    songId: String,
    currentMediaItemIndex: Int
): Int? {
    if (currentMediaItemIndex in queue.indices && queue[currentMediaItemIndex].id == songId) {
        return currentMediaItemIndex
    }
    return queue.indexOfFirst { it.id == songId }.takeIf { it >= 0 }
}

/**
 * What the old artwork carousel did, on the hero's free area: swipe sideways to skip (the cover
 * follows the finger, rubber-banded, in the layer only), tap for the album, double-tap to like
 * (with the heart burst), long-press for the song's options, and the same TalkBack actions.
 * Vertical drags are left alone for the sheet and the queue.
 */
@Composable
private fun FullPlayerHeroGestureArea(
    song: Song,
    dragState: MutableFloatState,
    onSwipeCommit: (direction: Int) -> Unit,
    onAlbumClick: (Song) -> Unit
) {
    val artworkGestures = com.theveloper.pixelplay.presentation.utils.LocalPlayerGestures.current
    val gestureHost = LocalPlayerGestureHost.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latestSong by rememberUpdatedState(song)
    val latestOnAlbumClick by rememberUpdatedState(onAlbumClick)
    val latestOnSwipeCommit by rememberUpdatedState(onSwipeCommit)
    var heartTrigger by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val settleJob = remember { arrayOfNulls<Job>(1) }
    val settleSpec = remember { MotionScheme.expressive().defaultSpatialSpec<Float>() }
    val labelNext = stringResource(R.string.player_gesture_action_next)
    val labelPrevious = stringResource(R.string.player_gesture_action_previous)
    val labelLike = stringResource(R.string.player_gesture_action_like)
    val labelMore = stringResource(R.string.player_gesture_action_more)

    fun settle() {
        settleJob[0]?.cancel()
        settleJob[0] = scope.launch {
            animate(dragState.floatValue, 0f, animationSpec = settleSpec) { value, _ ->
                dragState.floatValue = value
            }
        }
    }

    val doubleTapEnabled = artworkGestures.playerDoubleTapLike && gestureHost != null
    val longPressEnabled = artworkGestures.playerLongPressActions && gestureHost != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics {
                val actions = mutableListOf<androidx.compose.ui.semantics.CustomAccessibilityAction>()
                if (gestureHost != null) {
                    actions += androidx.compose.ui.semantics.CustomAccessibilityAction(labelNext) { gestureHost.skipNext(); true }
                    actions += androidx.compose.ui.semantics.CustomAccessibilityAction(labelPrevious) { gestureHost.skipPrevious(); true }
                    if (artworkGestures.playerDoubleTapLike) {
                        actions += androidx.compose.ui.semantics.CustomAccessibilityAction(labelLike) { gestureHost.toggleFavoriteCurrent(); true }
                    }
                    if (artworkGestures.playerLongPressActions) {
                        actions += androidx.compose.ui.semantics.CustomAccessibilityAction(labelMore) { gestureHost.requestSongOptions(latestSong); true }
                    }
                }
                customActions = actions
            }
            .horizontalIntentSwipe(
                enabled = artworkGestures.playerSwipeSkip,
                threshold = 64.dp,
                onDrag = { dx ->
                    settleJob[0]?.cancel()
                    dragState.floatValue = dx
                },
                onCancel = { settle() },
                onCommit = { direction ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    latestOnSwipeCommit(direction)
                    settle()
                }
            )
            .pointerInput(doubleTapEnabled, longPressEnabled) {
                detectTapGestures(
                    onTap = {
                        val current = latestSong
                        if (current.albumId != -1L) latestOnAlbumClick(current)
                    },
                    onDoubleTap = if (doubleTapEnabled) {
                        {
                            gestureHost?.toggleFavoriteCurrent()
                            heartTrigger++
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    } else null,
                    onLongPress = if (longPressEnabled) {
                        {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            gestureHost?.requestSongOptions(latestSong)
                        }
                    } else null
                )
            }
    ) {
        com.theveloper.pixelplay.presentation.utils.HeartBurst(
            trigger = heartTrigger,
            modifier = Modifier.align(Alignment.Center)
        )
    }
}

@Composable
private fun AlbumPlaceholder(
    height: Dp,
    color: Color,
    onColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        shape = RoundedCornerShape(18.dp),
        color = color,
        tonalElevation = 0.dp
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Icon(
                modifier = Modifier.size(86.dp),
                painter = painterResource(R.drawable.pixelplay_base_monochrome),
                contentDescription = null,
                tint = onColor
            )
        }
    }
}

package com.theveloper.pixelplay.presentation.components

import android.util.Log
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.theveloper.pixelplay.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowFrame
import com.theveloper.pixelplay.presentation.components.player.PlayerMenuListenRows
import com.theveloper.pixelplay.presentation.components.player.listenEntries
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerMenu
import com.theveloper.pixelplay.presentation.utils.PlayerMenuRequest
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.QueueSpot
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerMenuModes
import com.theveloper.pixelplay.presentation.components.scoped.PlayerSheetFieldStates
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.map
import kotlin.math.min

/** SheetOverlayState's queue scrim alpha at full open. */
private const val QUEUE_SCRIM_MAX_ALPHA = 0.45f


internal data class SaveQueueOverlayData(
    val songs: List<Song>,
    val defaultName: String,
    val onConfirm: (String, Set<String>) -> Unit
)

@Composable
internal fun UnifiedPlayerQueueLayer(
    shouldRenderLayer: Boolean,
    keepQueueSheetWarm: Boolean,
    targetScheme: () -> ColorScheme,
    coverGround: Boolean,
    queueScrimAlphaState: State<Float>,
    showQueueSheet: Boolean,
    queueHiddenOffsetPx: Float,
    queueSheetOffset: Animatable<Float, AnimationVector1D>,
    queueWindow: ButtonWindow,
    queueTakesBack: Boolean,
    queueSheetHeightPx: Float,
    onQueueSheetHeightPxChange: (Float) -> Unit,
    currentPlaybackQueue: ImmutableList<Song>,
    currentQueueSourceName: String,
    currentMediaItemIndex: Int,
    currentSong: Song?,
    isPlaying: Boolean,
    repeatMode: Int,
    isShuffleEnabled: Boolean,
    isShuffleLocked: Boolean,
    activeTimerValueDisplay: State<String?>,
    activeTimerDurationMinutes: State<Int?>,
    playCount: State<Float>,
    isEndOfTrackTimerActive: State<Boolean>,
    onDismissQueue: () -> Unit,
    onSongInfoClick: (Song) -> Unit,
    onPlaySong: (Song, Int) -> Unit,
    onRemoveSongs: (List<QueueSpot>) -> Unit,
    onReorder: (Int, Int) -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit,
    onClearQueue: () -> Unit,
    onSetPredefinedTimer: (Int) -> Unit,
    onSetEndOfTrackTimer: (Boolean) -> Unit,
    onOpenCustomTimePicker: () -> Unit,
    onCancelTimer: () -> Unit,
    onCancelCountedPlay: () -> Unit,
    onPlayCounter: (Int) -> Unit,
    onRequestSaveAsPlaylist: (List<Song>, String, (String, Set<String>) -> Unit) -> Unit,
    onQueueDragStart: () -> Unit,
    onQueueDrag: (Float) -> Unit,
    onQueueRelease: (Float, Float) -> Unit
) {
    if (!shouldRenderLayer) return

    Box(modifier = Modifier.fillMaxSize()) {
        // The scrim alpha follows every frame of a queue drag: it is read in the layer only,
        // and the Box is composed only while it is above zero (a threshold, not a per-frame read).
        val showQueueScrim by remember(queueScrimAlphaState) {
            derivedStateOf { queueScrimAlphaState.value > 0f }
        }
        if (showQueueScrim) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(0f)
                    .graphicsLayer { alpha = queueScrimAlphaState.value }
                    .background(MaterialTheme.colorScheme.scrim)
            )
        }

        val shouldRenderQueueSheet = remember(showQueueSheet, keepQueueSheetWarm, queueSheetHeightPx) {
            showQueueSheet || keepQueueSheetWarm || queueSheetHeightPx == 0f
        }

        // The window grows out of the queue button; a finger moves all of it down and up.
        if (shouldRenderQueueSheet) WindowFrame(
            window = queueWindow,
            onDismiss = onDismissQueue,
            shiftedBy = { queueSheetOffset.value },
            takesBack = queueTakesBack,
            modifier = Modifier.onSizeChanged { size ->
                val measuredHeight = size.height.toFloat()
                if (queueSheetHeightPx != measuredHeight) {
                    onQueueSheetHeightPxChange(measuredHeight)
                }
            },
        ) {
            QueueBottomSheet(
                modifier = Modifier.fillMaxSize(),
                queue = currentPlaybackQueue,
                currentQueueSourceName = currentQueueSourceName,
                currentSong = currentSong,
                currentMediaItemIndex = currentMediaItemIndex,
                isVisible = showQueueSheet,
                isPlaying = isPlaying,
                onDismiss = onDismissQueue,
                onSongInfoClick = onSongInfoClick,
                onPlaySong = onPlaySong,
                onRemoveSongs = onRemoveSongs,
                onReorder = onReorder,
                repeatMode = repeatMode,
                isShuffleOn = isShuffleEnabled,
                isShuffleLocked = isShuffleLocked,
                targetScheme = targetScheme,
                coverGround = coverGround,
                onToggleRepeat = onToggleRepeat,
                onToggleShuffle = onToggleShuffle,
                onClearQueue = onClearQueue,
                activeTimerValueDisplay = activeTimerValueDisplay,
                activeTimerDurationMinutes = activeTimerDurationMinutes,
                playCount = playCount,
                isEndOfTrackTimerActive = isEndOfTrackTimerActive,
                onSetPredefinedTimer = onSetPredefinedTimer,
                onSetEndOfTrackTimer = onSetEndOfTrackTimer,
                onOpenCustomTimePicker = onOpenCustomTimePicker,
                onCancelTimer = onCancelTimer,
                onCancelCountedPlay = onCancelCountedPlay,
                onPlayCounter = onPlayCounter,
                onRequestSaveAsPlaylist = onRequestSaveAsPlaylist,
                onQueueDragStart = onQueueDragStart,
                onQueueDrag = onQueueDrag,
                onQueueRelease = onQueueRelease,
                queueSheetOffset = queueSheetOffset
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun UnifiedPlayerSongInfoLayer(
    selectedSongForInfo: Song?,
    colorScheme: () -> ColorScheme,
    playerViewModel: PlayerViewModel,
    currentPlaybackQueueProvider: () -> ImmutableList<Song>,
    currentQueueSourceNameProvider: () -> String,
    onDismissSongInfo: () -> Unit,
    onNavigateToAlbum: (Song) -> Unit,
    onNavigateToArtist: (Song) -> Unit,
    onNavigateToGenre: (Song) -> Unit,
    fieldStates: PlayerSheetFieldStates,
    startPage: Int = 0,
    /** The player's three dots: they become the menu. Null = a sheet comes up. */
    menuWindow: ButtonWindow? = null,
    /** Something the menu has opened is still there. */
    onLinger: (Boolean) -> Unit = {},
    onShowSongInfo: (Song) -> Unit = {},
    onOpenSongTap: () -> Unit = {},
    onOpenListenParty: () -> Unit = {}
) {
    selectedSongForInfo?.let { staticSong ->
        val context = LocalContext.current
        val toastAddedToQueue = stringResource(R.string.library_toast_added_to_queue)
        val toastPlayingNext = stringResource(R.string.library_toast_playing_next)
        var showPlaylistBottomSheet by remember(staticSong.id) { mutableStateOf(false) }
        val playlistViewModel: PlaylistViewModel = hiltViewModel()
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
        val liveSongState by remember(playerViewModel, staticSong.id) {
            playerViewModel.observeSong(staticSong.id).map { it ?: staticSong }
        }.collectAsStateWithLifecycle(initialValue = staticSong)

        val liveSong = liveSongState
        // The player's own rows (shuffle, repeat, Spatial audio, Sing...) only for the song that is playing: they act
        // on the player, so the full player opens what they ask for (PlayerGestureHost).
        val gestureHost = com.theveloper.pixelplay.presentation.utils.LocalPlayerGestureHost.current
        val isPlayingSong = remember(liveSong.id) {
            playerViewModel.stablePlayerState.value.currentSong?.id == liveSong.id
        }
        // Endless Listening plays in this player: while it is the queue's station, "Ask the host" is one more row of the group.
        val endlessActive = rememberEndlessActive(playerViewModel)
        val listen = if (!isPlayingSong || gestureHost == null) null else listenEntries(
            singUiFlow = playerViewModel.singUi,
            onSpatialClick = {
                onDismissSongInfo()
                gestureHost.requestPlayerMenuAction(PlayerMenuRequest.SPATIAL_AUDIO)
            },
            onSingClick = {
                onDismissSongInfo()
                gestureHost.requestPlayerMenuAction(PlayerMenuRequest.SING)
            },
            onAskTaizoClick = {
                onDismissSongInfo()
                gestureHost.requestPlayerMenuAction(PlayerMenuRequest.ASK_TAIZO)
            },
            onSongTapClick = {
                onDismissSongInfo()
                onOpenSongTap()
            },
            onListenPartyClick = {
                onDismissSongInfo()
                onOpenListenParty()
            },
            onAskHostClick = if (endlessActive) {
                {
                    onDismissSongInfo()
                    playerViewModel.brainSession.endless.openHostSheet()
                }
            } else null
        )
        val onShuffle = { playerViewModel.toggleShuffle() }
        val onRepeat = { playerViewModel.cycleRepeatMode() }
        val playerExtras: (@Composable () -> Unit)? = if (listen == null) null else {
            {
                // Not on the player's page any more, so they are first here and at the top of the queue.
                PlayerMenuModes(
                    isShuffleOn = fieldStates.isShuffleEnabled.value,
                    shuffleLocked = fieldStates.isShuffleTransitionInProgress.value,
                    repeatMode = fieldStates.repeatMode.value,
                    onShuffle = onShuffle,
                    onRepeat = onRepeat
                )
                PlayerMenuListenRows(listen)
            }
        }
        var showTimer by remember(staticSong.id) { mutableStateOf(false) }
        var sheetLingers by remember(staticSong.id) { mutableStateOf(false) }
        // Read out here and not in the effect, or this would not be composed again when one of them changes.
        val lingers = sheetLingers || showTimer || showPlaylistBottomSheet
        if (menuWindow != null) SideEffect { onLinger(lingers) }
        val playerMenu = if (menuWindow == null) null else {
            val timer = playerViewModel.activeTimerValueDisplay.collectAsStateWithLifecycle()
            PlayerMenu(
                window = menuWindow,
                shuffle = fieldStates.isShuffleEnabled.value,
                shuffleLocked = fieldStates.isShuffleTransitionInProgress.value,
                repeatMode = fieldStates.repeatMode.value,
                onShuffle = onShuffle,
                onRepeat = onRepeat,
                timer = { timer.value },
                onTimer = { showTimer = true },
                listen = listen.orEmpty(),
                onInfo = { onShowSongInfo(liveSong) },
                onLinger = { sheetLingers = it }
            )
        }

        PlayerSchemeMaterialTheme(scheme = colorScheme) {
            SongInfoBottomSheet(
                song = liveSong,
                isFavorite = liveSong.isFavorite,
                onToggleFavorite = { playerViewModel.toggleFavoriteSpecificSong(liveSong) },
                onDismiss = {
                    showPlaylistBottomSheet = false
                    onDismissSongInfo()
                },
                onPlaySong = {
                    playerViewModel.showAndPlaySong(
                        song = liveSong,
                        contextSongs = currentPlaybackQueueProvider(),
                        queueName = currentQueueSourceNameProvider()
                    )
                },
                onAddToQueue = {
                    playerViewModel.addSongToQueue(liveSong)
                    Toast.makeText(context, toastAddedToQueue, Toast.LENGTH_SHORT).show()
                },
                onAddNextToQueue = {
                    playerViewModel.addSongNextToQueue(liveSong)
                    Toast.makeText(context, toastPlayingNext, Toast.LENGTH_SHORT).show()
                },
                onAddToPlayList = {
                    showPlaylistBottomSheet = true
                },
                onDeleteFromDevice = { activity, songToDelete, onResult ->
                    playerViewModel.deleteFromDevice(activity, songToDelete, onResult)
                    onDismissSongInfo()
                },
                onNavigateToAlbum = { onNavigateToAlbum(liveSong) },
                onNavigateToArtist = { onNavigateToArtist(liveSong) },
                onNavigateToGenre = { onNavigateToGenre(liveSong) },
                onEditSong = { title, artist, album, albumArtist, composer, genre, lyrics, trackNumber, discNumber, replayGainTrackGainDb, replayGainAlbumGainDb, coverArtUpdate ->
                    playerViewModel.editSongMetadata(
                        liveSong,
                        title,
                        artist,
                        album,
                        albumArtist,
                        composer,
                        genre,
                        lyrics,
                        trackNumber,
                        discNumber,
                        replayGainTrackGainDb,
                        replayGainAlbumGainDb,
                        coverArtUpdate
                    )
                    onDismissSongInfo()
                },
                removeFromListTrigger = {
                    playerViewModel.removeSongFromQueue(liveSong.id)
                    onDismissSongInfo()
                },
                playerExtras = playerExtras,
                startPage = startPage,
                playerMenu = playerMenu
            )

            if (showTimer) SleepTimerSheet(playerViewModel, onDismiss = { showTimer = false })

            if (showPlaylistBottomSheet) {
                PlaylistBottomSheet(
                    playlistUiState = playlistUiState,
                    songs = listOf(liveSong),
                    onDismiss = { showPlaylistBottomSheet = false },
                    bottomBarHeight = 0.dp,
                    playerViewModel = playerViewModel,
                )
            }
        }
    }
}

/** The queue's sleep timer, opened with the player's menu. */
@Composable
private fun SleepTimerSheet(playerViewModel: PlayerViewModel, onDismiss: () -> Unit) {
    val value by playerViewModel.activeTimerValueDisplay.collectAsStateWithLifecycle()
    val minutes by playerViewModel.activeTimerDurationMinutes.collectAsStateWithLifecycle()
    val count by playerViewModel.playCount.collectAsStateWithLifecycle()
    val endsWithSong by playerViewModel.isEndOfTrackTimerActive.collectAsStateWithLifecycle()
    TimerOptionsBottomSheet(
        onPlayCounter = playerViewModel::playCounted,
        activeTimerValueDisplay = value,
        activeTimerDurationMinutes = minutes,
        playCount = count,
        isEndOfTrackTimerActive = endsWithSong,
        onDismiss = onDismiss,
        onSetPredefinedTimer = { playerViewModel.setSleepTimer(it) },
        onSetEndOfTrackTimer = { playerViewModel.setEndOfTrackTimer(it) },
        onOpenCustomTimePicker = {},
        onCancelCountedPlay = playerViewModel::cancelCountedPlay,
        onCancelTimer = { playerViewModel.cancelSleepTimer() }
    )
}

/** The menu of the song that is playing, as the card the player's three dots become. */
@Composable
private fun PlayerMenuLayer(
    window: ButtonWindow,
    fieldStates: PlayerSheetFieldStates,
    menu: @Composable (song: Song, onLinger: (Boolean) -> Unit) -> Unit
) {
    var lingers by remember { mutableStateOf(false) }
    val song = remember { arrayOfNulls<Song>(1) }
    if (!window.isMade && !lingers) {
        song[0] = null
        return
    }
    // The one it was opened for: the next song does not change a menu that is open.
    val shown = song[0] ?: fieldStates.currentSong.value.also { song[0] = it } ?: return
    menu(shown) { lingers = it }
}

@OptIn(UnstableApi::class)
@Composable
internal fun UnifiedPlayerQueueAndSongInfoHost(
    shouldRenderHost: Boolean,
    keepQueueSheetWarm: Boolean,
    isQueueTelemetryActive: Boolean,
    albumSchemeState: State<ColorScheme>,
    targetSchemeState: State<ColorScheme>,
    coverGround: Boolean,
    queueScrimAlphaState: State<Float>,
    showQueueSheet: Boolean,
    queueHiddenOffsetPx: Float,
    queueSheetOffset: Animatable<Float, AnimationVector1D>,
    queueWindow: ButtonWindow,
    queueTakesBack: Boolean,
    queueSheetHeightPx: Float,
    onQueueSheetHeightPxChange: (Float) -> Unit,
    currentQueueSourceName: String,
    fieldStates: PlayerSheetFieldStates,
    playerViewModel: PlayerViewModel,
    selectedSongForInfo: Song?,
    onSelectedSongForInfoChange: (Song?) -> Unit,
    onAnimateQueueSheet: (Boolean) -> Unit,
    onBeginQueueDrag: () -> Unit,
    onDragQueueBy: (Float) -> Unit,
    onEndQueueDrag: (Float, Float) -> Unit,
    onLaunchSaveQueueOverlay: (List<Song>, String, (String, Set<String>) -> Unit) -> Unit,
    onNavigateToAlbum: (Song) -> Unit,
    onNavigateToArtist: (Song) -> Unit,
    onNavigateToGenre: (Song) -> Unit,
    menuWindow: ButtonWindow,
    infoStartPage: Int,
    onShowSongInfo: (Song) -> Unit,
    onOpenSongTap: () -> Unit = {},
    onOpenListenParty: () -> Unit = {}
) {
    if (!shouldRenderHost) return

    // Scoped queue collection: only the queue sheet / song-info host observes
    // the queue. The outer player sheet no longer recomposes on queue changes.
    val currentPlaybackQueue by playerViewModel.queueFlow.collectAsStateWithLifecycle()
    val latestPlaybackQueue = rememberUpdatedState(currentPlaybackQueue)
    val latestQueueSourceName = rememberUpdatedState(currentQueueSourceName)
    val inactiveTimerValueDisplayState = rememberUpdatedState<String?>(null)
    val inactiveTimerDurationMinutesState = rememberUpdatedState<Int?>(null)
    val inactivePlayCountState = rememberUpdatedState(0f)
    val inactiveEndOfTrackTimerActiveState = rememberUpdatedState(false)
    val activeTimerValueDisplay: State<String?> =
        if (isQueueTelemetryActive) {
            playerViewModel.activeTimerValueDisplay.collectAsStateWithLifecycle()
        } else {
            inactiveTimerValueDisplayState
        }
    val activeTimerDurationMinutes: State<Int?> =
        if (isQueueTelemetryActive) {
            playerViewModel.activeTimerDurationMinutes.collectAsStateWithLifecycle()
        } else {
            inactiveTimerDurationMinutesState
        }
    val playCount: State<Float> =
        if (isQueueTelemetryActive) {
            playerViewModel.playCount.collectAsStateWithLifecycle()
        } else {
            inactivePlayCountState
        }
    val isEndOfTrackTimerActive: State<Boolean> =
        if (isQueueTelemetryActive) {
            playerViewModel.isEndOfTrackTimerActive.collectAsStateWithLifecycle()
        } else {
            inactiveEndOfTrackTimerActiveState
        }

    // The queue stays composed (hidden) whenever the player is expanded, so it only gets the scheme a
    // fade is heading for, which changes once per song. It draws the fade itself (PageColors).
    val songInfoOpen = selectedSongForInfo != null
    val queueScheme = remember(targetSchemeState) { { targetSchemeState.value } }
    val songInfoScheme = remember(albumSchemeState) { { albumSchemeState.value } }
    val hostScheme = remember(albumSchemeState, targetSchemeState, songInfoOpen) {
        { if (songInfoOpen) albumSchemeState.value else targetSchemeState.value }
    }

    ProvidePlayerScheme(scheme = hostScheme) {
        Box(modifier = Modifier.fillMaxSize()) {
            val onDismissQueueRequest = remember(onAnimateQueueSheet) { { onAnimateQueueSheet(false) } }
            val onQueueSongInfoClick = remember(onSelectedSongForInfoChange) {
                { song: Song -> onSelectedSongForInfoChange(song) }
            }
            val onPlayQueueSong = remember(playerViewModel) {
                { song: Song, index: Int ->
                    playerViewModel.showAndPlaySong(
                        song = song,
                        contextSongs = latestPlaybackQueue.value,
                        queueName = latestQueueSourceName.value,
                        indexInQueue = index
                    )
                }
            }
            val onRemoveQueueSongs = remember(playerViewModel) {
                { spots: List<QueueSpot> -> playerViewModel.removeFromQueue(spots) }
            }
            val onReorderQueue = remember(playerViewModel) {
                { from: Int, to: Int -> playerViewModel.reorderQueueItem(from, to) }
            }
            val onToggleRepeat = remember(playerViewModel) { { playerViewModel.cycleRepeatMode() } }
            val onToggleShuffle = remember(playerViewModel) { { playerViewModel.toggleShuffle() } }
            val onClearQueue = remember(playerViewModel) { { playerViewModel.clearQueueExceptCurrent() } }
            val onSetPredefinedTimer = remember(playerViewModel) {
                { minutes: Int -> playerViewModel.setSleepTimer(minutes) }
            }
            val onSetEndOfTrackTimer = remember(playerViewModel) {
                { enable: Boolean -> playerViewModel.setEndOfTrackTimer(enable) }
            }
            val onOpenCustomTimePicker: () -> Unit = remember {
                { Log.d("TimerOptions", "OpenCustomTimePicker clicked") }
            }
            val onCancelTimer = remember(playerViewModel) { { playerViewModel.cancelSleepTimer() } }
            val onCancelCountedPlay = remember(playerViewModel) { playerViewModel::cancelCountedPlay }
            val onPlayCounter = remember(playerViewModel) { playerViewModel::playCounted }
            val onRequestSavePlaylist = remember(onLaunchSaveQueueOverlay) {
                { songs: List<Song>, defName: String, onConf: (String, Set<String>) -> Unit ->
                    onLaunchSaveQueueOverlay(songs, defName, onConf)
                }
            }
            val onQueueStartDrag = remember(onBeginQueueDrag) { { onBeginQueueDrag() } }
            val onQueueDrag = remember(onDragQueueBy) { { drag: Float -> onDragQueueBy(drag) } }
            val onQueueRelease = remember(onEndQueueDrag) {
                { drag: Float, vel: Float -> onEndQueueDrag(drag, vel) }
            }
            val playbackQueueProvider = remember {
                { latestPlaybackQueue.value }
            }
            val queueSourceNameProvider = remember {
                { latestQueueSourceName.value }
            }

            UnifiedPlayerQueueLayer(
                shouldRenderLayer = true,
                keepQueueSheetWarm = keepQueueSheetWarm,
                targetScheme = queueScheme,
                coverGround = coverGround,
                queueScrimAlphaState = queueScrimAlphaState,
                showQueueSheet = showQueueSheet,
                queueHiddenOffsetPx = queueHiddenOffsetPx,
                queueSheetOffset = queueSheetOffset,
                queueWindow = queueWindow,
                queueTakesBack = queueTakesBack,
                queueSheetHeightPx = queueSheetHeightPx,
                onQueueSheetHeightPxChange = onQueueSheetHeightPxChange,
                currentPlaybackQueue = currentPlaybackQueue,
                currentQueueSourceName = currentQueueSourceName,
                currentMediaItemIndex = fieldStates.currentMediaItemIndex.value,
                currentSong = fieldStates.currentSong.value,
                isPlaying = fieldStates.isPlaying.value,
                repeatMode = fieldStates.repeatMode.value,
                isShuffleEnabled = fieldStates.isShuffleEnabled.value,
                isShuffleLocked = fieldStates.isShuffleTransitionInProgress.value,
                activeTimerValueDisplay = activeTimerValueDisplay,
                activeTimerDurationMinutes = activeTimerDurationMinutes,
                playCount = playCount,
                isEndOfTrackTimerActive = isEndOfTrackTimerActive,
                onDismissQueue = onDismissQueueRequest,
                onSongInfoClick = onQueueSongInfoClick,
                onPlaySong = onPlayQueueSong,
                onRemoveSongs = onRemoveQueueSongs,
                onReorder = onReorderQueue,
                onToggleRepeat = onToggleRepeat,
                onToggleShuffle = onToggleShuffle,
                onClearQueue = onClearQueue,
                onSetPredefinedTimer = onSetPredefinedTimer,
                onSetEndOfTrackTimer = onSetEndOfTrackTimer,
                onOpenCustomTimePicker = onOpenCustomTimePicker,
                onCancelTimer = onCancelTimer,
                onCancelCountedPlay = onCancelCountedPlay,
                onPlayCounter = onPlayCounter,
                onRequestSaveAsPlaylist = onRequestSavePlaylist,
                onQueueDragStart = onQueueStartDrag,
                onQueueDrag = onQueueDrag,
                onQueueRelease = onQueueRelease
            )

            UnifiedPlayerSongInfoLayer(
                selectedSongForInfo = selectedSongForInfo,
                colorScheme = songInfoScheme,
                playerViewModel = playerViewModel,
                currentPlaybackQueueProvider = playbackQueueProvider,
                currentQueueSourceNameProvider = queueSourceNameProvider,
                onDismissSongInfo = { onSelectedSongForInfoChange(null) },
                onNavigateToAlbum = onNavigateToAlbum,
                onNavigateToArtist = onNavigateToArtist,
                onNavigateToGenre = onNavigateToGenre,
                fieldStates = fieldStates,
                startPage = infoStartPage,
                onOpenSongTap = onOpenSongTap,
                onOpenListenParty = onOpenListenParty
            )

            PlayerMenuLayer(menuWindow, fieldStates) { song, onLinger ->
                UnifiedPlayerSongInfoLayer(
                    selectedSongForInfo = song,
                    // The three dots wear these colours too.
                    colorScheme = queueScheme,
                    playerViewModel = playerViewModel,
                    currentPlaybackQueueProvider = playbackQueueProvider,
                    currentQueueSourceNameProvider = queueSourceNameProvider,
                    onDismissSongInfo = { menuWindow.close() },
                    onNavigateToAlbum = onNavigateToAlbum,
                    onNavigateToArtist = onNavigateToArtist,
                    onNavigateToGenre = onNavigateToGenre,
                    fieldStates = fieldStates,
                    menuWindow = menuWindow,
                    onLinger = onLinger,
                    onShowSongInfo = onShowSongInfo,
                    onOpenSongTap = onOpenSongTap,
                    onOpenListenParty = onOpenListenParty
                )
            }
        }
    }
}

@Composable
internal fun UnifiedPlayerSaveQueueLayer(
    pendingOverlay: SaveQueueOverlayData?,
    onDismissOverlay: () -> Unit
) {
    pendingOverlay?.let { overlay ->
        SaveQueueAsPlaylistSheet(
            songs = overlay.songs,
            defaultName = overlay.defaultName,
            onDismiss = onDismissOverlay,
            onConfirm = { name, selectedIds ->
                overlay.onConfirm(name, selectedIds)
                onDismissOverlay()
            }
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun UnifiedPlayerCastLayer(
    window: ButtonWindow,
    internalIsKeyboardVisible: Boolean,
    albumSchemeState: State<ColorScheme>,
    playerViewModel: PlayerViewModel
) {
    if (!window.isMade || internalIsKeyboardVisible) return

    val castScheme = remember(albumSchemeState) { { albumSchemeState.value } }
    ProvidePlayerScheme(scheme = castScheme) {
        PlayerSchemeMaterialTheme(scheme = castScheme) {
            CastBottomSheet(playerViewModel = playerViewModel, window = window)
        }
    }
}

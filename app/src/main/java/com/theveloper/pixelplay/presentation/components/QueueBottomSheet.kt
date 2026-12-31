package com.theveloper.pixelplay.presentation.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import coil.size.Size
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.rememberPageColors
import com.theveloper.pixelplay.presentation.components.newlook.rememberPageGround
import com.theveloper.pixelplay.presentation.components.newlook.goTo
import com.theveloper.pixelplay.presentation.components.player.newlook.GroundLook
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberPageScheme
import com.theveloper.pixelplay.presentation.components.queue.QueueActions
import com.theveloper.pixelplay.presentation.components.queue.QueueChosenSheet
import com.theveloper.pixelplay.presentation.components.queue.QueueHead
import com.theveloper.pixelplay.presentation.components.queue.QueueOrder
import com.theveloper.pixelplay.presentation.components.queue.QueuePage
import com.theveloper.pixelplay.presentation.components.queue.QueuePicks
import com.theveloper.pixelplay.presentation.components.queue.QueueRemoved
import com.theveloper.pixelplay.presentation.components.queue.QueueSelection
import com.theveloper.pixelplay.presentation.components.queue.QueueSheetPull
import com.theveloper.pixelplay.presentation.components.queue.QueueUndoBar
import com.theveloper.pixelplay.presentation.components.queue.rememberQueueActions
import com.theveloper.pixelplay.presentation.components.subcomps.PlayingEqIcon
import com.theveloper.pixelplay.presentation.utils.LocalBlockedArtistsUi
import com.theveloper.pixelplay.presentation.utils.LocalBrainUi
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.QueueSpot
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import com.theveloper.pixelplay.ui.theme.LocalPixelPlayDarkTheme
import com.theveloper.pixelplay.ui.theme.QuantizedCornerShapeCache
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/** How long the hidden queue waits after a song change before following it (past the skip animations). */
private const val HIDDEN_QUEUE_FOLLOW_DELAY_MS = 600L

/**
 * The queue as a sheet over the player: it wires the app to [QueuePage], which draws everything, and
 * holds the sheets and dialogs the queue opens.
 *
 * It stays composed (hidden) while the player is open, so nothing in here may follow the clock or a
 * colour fade: [targetScheme] changes once per song, the fade itself is drawn by [PageColors].
 *
 * @param coverGround false = a plain surface instead of the cover's colours (high contrast text, or a
 *   player that does not take the cover's colours).
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun QueueBottomSheet(
    viewModel: PlayerViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    queue: List<Song>,
    currentQueueSourceName: String,
    currentSong: Song?,
    currentMediaItemIndex: Int = -1,
    isVisible: Boolean,
    isPlaying: Boolean,
    repeatMode: Int,
    isShuffleOn: Boolean,
    isShuffleLocked: Boolean = false,
    targetScheme: () -> ColorScheme,
    coverGround: Boolean,
    onDismiss: () -> Unit,
    onSongInfoClick: (Song) -> Unit,
    onPlaySong: (Song, Int) -> Unit,
    onRemoveSongs: (List<QueueSpot>) -> Unit,
    onReorder: (from: Int, to: Int) -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit,
    onClearQueue: () -> Unit,
    activeTimerValueDisplay: State<String?>,
    activeTimerDurationMinutes: State<Int?>,
    playCount: State<Float>,
    isEndOfTrackTimerActive: State<Boolean>,
    onSetPredefinedTimer: (minutes: Int) -> Unit,
    onSetEndOfTrackTimer: (enable: Boolean) -> Unit,
    onOpenCustomTimePicker: () -> Unit,
    onCancelTimer: () -> Unit,
    onCancelCountedPlay: () -> Unit,
    onPlayCounter: (count: Int) -> Unit,
    onRequestSaveAsPlaylist: (
        songs: List<Song>,
        defaultName: String,
        onConfirm: (String, Set<String>) -> Unit
    ) -> Unit,
    onQueueDragStart: () -> Unit,
    onQueueDrag: (Float) -> Unit,
    onQueueRelease: (Float, Float) -> Unit,
    predictiveBackProgress: Animatable<Float, AnimationVector1D>,
    queueSheetOffset: Animatable<Float, AnimationVector1D>,
    modifier: Modifier = Modifier,
) {
    var showTimerOptions by rememberSaveable { mutableStateOf(false) }
    var showClearQueueDialog by remember { mutableStateOf(false) }
    var showChosenSheet by remember { mutableStateOf(false) }
    val selection = remember { QueueSelection() }
    LaunchedEffect(isVisible) {
        if (!isVisible) {
            showTimerOptions = false
            showClearQueueDialog = false
            showChosenSheet = false
            selection.stop()
        }
    }
    BackHandler(enabled = isVisible && selection.isActive) { selection.stop() }

    // The real player index resolves a song that is in the queue twice; the id only stands in for it.
    val playing = remember(queue, currentSong?.id, currentMediaItemIndex) {
        if (queue.getOrNull(currentMediaItemIndex)?.id == currentSong?.id && currentMediaItemIndex in queue.indices) currentMediaItemIndex
        else queue.indexOfFirst { it.id == currentSong?.id }
    }
    val order = remember { QueueOrder() }
    // During composition on purpose: an effect would show the old rows for a frame.
    remember(queue) {
        Snapshot.withoutReadObservation {
            order.follow(queue)
            selection.follow(order.rows)
        }
    }

    // ---- What the app itself put in (music brain): the picks under the Autoplay line, why each is
    // there, and the notes about the next few songs.
    val showQueueHistory by viewModel.showQueueHistory.collectAsStateWithLifecycle()
    val engineQueueIds by viewModel.brainSession.engineQueueIds.collectAsStateWithLifecycle()
    val queueWhy by viewModel.brainSession.queueWhy.collectAsStateWithLifecycle()
    val brainUi = LocalBrainUi.current
    val blockedArtists = LocalBlockedArtistsUi.current
    val endlessActive = rememberEndlessActive(viewModel)
    // Set notes (docs/brain-spec.md, 9.3): made from the queue itself with no model call.
    val heardSongIds by produceState<Set<String>?>(null, queue, playing) {
        value = viewModel.brainSession.setNoteHistory.heardSongIds(SetNoteLines.window(queue, playing))
    }
    val hostFacts = rememberHostFacts(viewModel, queue, playing)
    val hostNotesOff = rememberHostNotesOff(viewModel)
    val setNotes = remember(queue, playing, heardSongIds, hostFacts, hostNotesOff) {
        SetNoteLines.forQueue(queue, playing, heardSongIds, hostFacts, hostNotesOff).byIndex
    }
    val picks = remember(engineQueueIds, queueWhy, setNotes, endlessActive) { QueuePicks(engineQueueIds, queueWhy, setNotes, endlessActive) }

    // ---- Colours. The player's own spring, and from the same moment on where they are made already.
    val darkTheme = LocalPixelPlayDarkTheme.current
    val reduceMotion = rememberReduceMotion()
    val visibleNow = rememberUpdatedState(isVisible)
    val change = remember(reduceMotion) { { PlayerGroundMath.changeOf(live = visibleNow.value, reduceMotion = reduceMotion) } }
    val coverUri = currentSong?.albumArtUriString
    val pageScheme = rememberPageScheme(
        key = Triple(coverUri, darkTheme, coverGround),
        target = {
            val following = targetScheme()
            val ready = if (coverGround) viewModel.themeStateHolder.peekPlayerSchemes(coverUri) else null
            if (ready == null) following else if (darkTheme) ready.dark else ready.light
        },
        change = change,
    )
    val colors = rememberPageColors(pageScheme, darkTheme)
    val look = remember(colors, coverGround) {
        GroundLook(colorful = coverGround, darkTheme = colors.dark, surface = { colors.scheme().surface })
    }
    val ground = rememberPageGround(coverUri, look, change)

    // ---- What it does.
    val namedTemplate = stringResource(R.string.queue_save_playlist_named)
    val currentLabel = stringResource(R.string.queue_save_playlist_current)
    val actions = rememberQueueActions(QueueActions(
        onClose = onDismiss,
        onPlay = onPlaySong,
        onPlayingTap = { song, index -> if (isPlaying) viewModel.playPause() else onPlaySong(song, index) },
        onOptions = onSongInfoClick,
        onRemove = { song, spot ->
            onRemoveSongs(listOf(spot))
            // A pick swiped away unheard is a weak negative (8.4).
            if (song.id in engineQueueIds) brainUi?.swiped?.invoke(song)
        },
        onMove = { from, to -> if (from in queue.indices && to in queue.indices && from != to) onReorder(from, to) },
        onWhy = { song, why -> brainUi?.showWhy?.invoke(song, why.key, why.arg, why.servedX, why.model) },
        onPlayBlocked = { song, index ->
            blockedArtists?.allowOnce?.invoke(song.id)
            onPlaySong(song, index)
        },
        onShuffle = onToggleShuffle,
        onRepeat = onToggleRepeat,
        onTimer = { showTimerOptions = true },
        onSave = {
            val name = if (currentQueueSourceName.isNotBlank()) namedTemplate.format(currentQueueSourceName) else currentLabel
            onRequestSaveAsPlaylist(queue, name) { chosenName, chosenIds ->
                val songIds = queue.filter { it.id in chosenIds }.map { it.id }
                if (songIds.isNotEmpty()) playlistViewModel.createPlaylist(name = chosenName, songIds = songIds, isQueueGenerated = true)
            }
        },
        onClear = { showClearQueueDialog = true },
        onRemoveChosen = {
            val rows = order.rows
            val chosen = selection.rowsIn(rows)
            onRemoveSongs(chosen.map { QueueSpot(it, rows.song(it).id) })
            chosen.map(rows::song).filter { it.id in engineQueueIds }.forEach { brainUi?.swiped?.invoke(it) }
            selection.stop()
        },
        onMoreForChosen = { showChosenSheet = true },
    ))
    val listState = rememberLazyListState()
    FollowPlayingSong(currentSong?.id, playing - if (showQueueHistory || playing < 0) 0 else playing, visibleNow, { order.isCarrying }, listState)

    // Keyed: while the queue is hidden it is given another, empty state.
    val isTimerOn by remember(activeTimerValueDisplay) { derivedStateOf { activeTimerValueDisplay.value != null } }
    val pullStart by rememberUpdatedState(onQueueDragStart)
    val pullBy by rememberUpdatedState(onQueueDrag)
    val pullEnd by rememberUpdatedState(onQueueRelease)
    val pull = remember { QueueSheetPull({ pullStart() }, { pullBy(it) }, { total, velocity -> pullEnd(total, velocity) }) }
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    QueuePage(
        order = order,
        playing = playing,
        showPlayed = showQueueHistory,
        head = QueueHead(
            source = currentQueueSourceName,
            upcoming = (queue.size - playing - 1).coerceAtLeast(0),
            isEmpty = queue.isEmpty(),
            shuffle = isShuffleOn,
            shuffleLocked = isShuffleLocked,
            repeatMode = repeatMode,
            timer = isTimerOn,
            hasPlaying = playing >= 0,
        ),
        moving = isPlaying && isVisible,
        picks = picks,
        selection = selection,
        colors = colors,
        ground = ground,
        actions = actions,
        listState = listState,
        insets = bars,
        pull = pull,
        sheetOffset = { queueSheetOffset.value },
        onAskHost = if (endlessActive) ({ viewModel.brainSession.endless.openHostSheet() }) else null,
        autoplayLine = { withSuggestions -> QueueAutoplayLine(viewModel, withSuggestions, colors) },
        onTop = { UndoBar(viewModel, colors, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 20.dp)) },
        modifier = modifier.queueSheetShape(predictiveBackProgress, queueSheetOffset, remember { QuantizedCornerShapeCache() }),
    )

    if (showTimerOptions || showClearQueueDialog || showChosenSheet) PageTheme(colors) {
        if (showTimerOptions) {
            TimerOptionsBottomSheet(
                onPlayCounter = onPlayCounter,
                activeTimerValueDisplay = activeTimerValueDisplay.value,
                activeTimerDurationMinutes = activeTimerDurationMinutes.value,
                playCount = playCount.value,
                isEndOfTrackTimerActive = isEndOfTrackTimerActive.value,
                onDismiss = { showTimerOptions = false },
                onSetPredefinedTimer = onSetPredefinedTimer,
                onSetEndOfTrackTimer = onSetEndOfTrackTimer,
                onOpenCustomTimePicker = onOpenCustomTimePicker,
                onCancelCountedPlay = onCancelCountedPlay,
                onCancelTimer = onCancelTimer
            )
        }
        if (showClearQueueDialog) {
            ClearQueueDialog(
                onClear = {
                    onClearQueue()
                    showClearQueueDialog = false
                },
                onDismiss = { showClearQueueDialog = false },
            )
        }
        if (showChosenSheet) {
            QueueChosenSheet(
                songs = remember { selection.songsIn(order.rows) },
                viewModel = viewModel,
                onDismiss = { showChosenSheet = false },
                onDone = {
                    showChosenSheet = false
                    selection.stop()
                },
            )
        }
    }
}

/**
 * The list goes along when the song changes, and only then: adding or removing other songs must not
 * make it jump. Hidden, it waits until the skip's own animations are over, or until it is opened.
 */
@Composable
private fun FollowPlayingSong(songId: String?, row: Int, isVisible: State<Boolean>, isBusy: () -> Boolean, listState: LazyListState) {
    val currentRow by rememberUpdatedState(row)
    LaunchedEffect(songId) {
        if (!isVisible.value) {
            withTimeoutOrNull(HIDDEN_QUEUE_FOLLOW_DELAY_MS) { snapshotFlow { isVisible.value }.first { it } }
        }
        val seen = listState.layoutInfo.visibleItemsInfo
        if (currentRow < 0 || isBusy() || seen.any { it.index == currentRow }) return@LaunchedEffect
        if (isVisible.value) listState.goTo(currentRow) else listState.scrollToItem(currentRow)
    }
}

/** Follows the player's state itself, so only this line is composed again when a pick is being looked for. */
@Composable
private fun QueueAutoplayLine(viewModel: PlayerViewModel, withSuggestions: Boolean, colors: PageColors) {
    val session = viewModel.brainSession
    val state by session.autoplayUiState.collectAsStateWithLifecycle()
    val brainUi = LocalBrainUi.current
    PageTheme(colors) {
        AutoplayDivider(
            state = state,
            onToggle = { session.setAutoplayEnabled(it) },
            onNoveltyChange = { session.setNovelty(it) },
            onHowPicksWork = brainUi?.showHowPicksWork,
            onRefreshPicks = if (withSuggestions) brainUi?.refreshPicks else null,
        )
    }
}

@Composable
private fun UndoBar(viewModel: PlayerViewModel, colors: PageColors, modifier: Modifier) {
    val removed by remember(viewModel) {
        viewModel.playerUiState
            .map { QueueRemoved(it.showQueueItemUndoBar, it.removedQueueSongs.firstOrNull()?.song?.title.orEmpty(), it.removedQueueSongs.size) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = QueueRemoved())
    QueueUndoBar(removed, onUndo = { viewModel.undoRemoveSongFromQueue() }, colors = colors, modifier = modifier)
}

@Composable
private fun ClearQueueDialog(onClear: () -> Unit, onDismiss: () -> Unit) {
    AdaptiveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.queue_dialog_clear_queue_title)) },
        text = { Text(stringResource(R.string.queue_dialog_clear_queue_message)) },
        confirmButton = {
            TextButton(onClick = onClear) { Text(stringResource(R.string.common_clear), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    )
}

/**
 * Open, the queue fills the screen. On its way it is a sheet with round corners; the back gesture makes
 * it smaller, and a spring that runs too far stretches it instead of showing a gap. Drawing only.
 */
private fun Modifier.queueSheetShape(
    back: Animatable<Float, AnimationVector1D>,
    offset: Animatable<Float, AnimationVector1D>,
    shapes: QuantizedCornerShapeCache,
): Modifier = graphicsLayer {
    val down = offset.value
    val going = back.value
    val corner = lerp(minOf(down.toDp(), 28.dp).coerceAtLeast(0.dp), 48.dp, going.coerceIn(0f, 1f))
    clip = true
    shape = shapes.get(top = corner, bottom = 0.dp)
    transformOrigin = TransformOrigin(0.5f, 1f)
    if (going > 0f) {
        scaleX = 1f - going * 0.1f
        scaleY = scaleX
        translationY = going * 80.dp.toPx()
    } else if (down < 0f && size.height > 0f) {
        scaleY = (size.height - down) / size.height
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveQueueAsPlaylistSheet(
    songs: List<Song>,
    defaultName: String,
    onDismiss: () -> Unit,
    onConfirm: (String, Set<String>) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val animatedAlbumCornerRadius = 60.dp
    val albumShape = remember(animatedAlbumCornerRadius) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTL = animatedAlbumCornerRadius,
            smoothnessAsPercentTR = 60,
            cornerRadiusTR = animatedAlbumCornerRadius,
            smoothnessAsPercentBR = 60,
            cornerRadiusBL = animatedAlbumCornerRadius,
            smoothnessAsPercentBL = 60,
            cornerRadiusBR = animatedAlbumCornerRadius,
            smoothnessAsPercentTL = 60
        )
    }

    var playlistName by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(defaultName, selection = TextRange(defaultName.length)))
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val selectedSongIds = remember(songs) {
        mutableStateMapOf<String, Boolean>().apply {
            songs.forEach { put(it.id, true) }
        }
    }

    val filteredSongs = remember(searchQuery, songs) {
        if (searchQuery.isBlank()) songs
        else songs.filter {
            it.title.contains(searchQuery, true) || it.artist.contains(searchQuery, true)
        }
    }

    val hasSelection by remember {
        derivedStateOf { selectedSongIds.any { it.value } }
    }
    val allSelected by remember {
        derivedStateOf { selectedSongIds.isNotEmpty() && selectedSongIds.all { it.value } }
    }
    // One save action for both bars.
    val saveSelection: () -> Unit = {
        if (hasSelection) {
            val finalName =
                playlistName.text.ifBlank { defaultName }
            val chosenIds = selectedSongIds
                .filterValues { it }
                .keys
            onConfirm(finalName, chosenIds)
            onDismiss()
        }
    }
    val latestSaveSelection = rememberUpdatedState(saveSelection)
    val onSavePill = remember { { latestSaveSelection.value() } }

    LaunchedEffect(Unit) {
        delay(250)
        focusRequester.requestFocus()
    }

    BackHandler(onBack = { onDismiss() })

    AdaptiveFullScreenDialog(
        onDismissRequest = { onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false
        )
    ) {
        Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.surface,
                contentWindowInsets = WindowInsets.safeDrawing,
                topBar = {
                    Column {
                        MediumTopAppBar(
                            title = {
                                Text(
                                    modifier = Modifier.padding(start = 4.dp),
                                    text = stringResource(R.string.queue_save_as_playlist_sheet_title),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontFamily = GoogleSansRounded,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            navigationIcon = {
                                FilledTonalIconButton(
                                    modifier = Modifier.padding(start = 8.dp),
                                    onClick = { onDismiss() },
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    )
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close))
                                }
                            },
                            actions = {
                                val animatedContainerColor by animateColorAsState(
                                    targetValue = if (allSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    label = "selectBtnContainer"
                                )
                                val animatedContentColor by animateColorAsState(
                                    targetValue = if (allSelected) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurface,
                                    label = "selectBtnContent"
                                )
                                val animatedCornerPercent by animateIntAsState(
                                    targetValue = if (allSelected) 50 else 15,
                                    label = "selectBtnShape"
                                )

                                Surface(
                                    modifier = Modifier
                                        .padding(end = 12.dp)
                                        .height(40.dp)
                                        .clickable {
                                            if (allSelected) {
                                                selectedSongIds.keys.forEach {
                                                    selectedSongIds[it] = false
                                                }
                                            } else {
                                                selectedSongIds.keys.forEach {
                                                    selectedSongIds[it] = true
                                                }
                                            }
                                        },
                                    shape = RoundedCornerShape(animatedCornerPercent),
                                    color = animatedContainerColor,
                                    contentColor = animatedContentColor
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (allSelected) Icons.Rounded.RemoveDone else Icons.Rounded.DoneAll,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = if (allSelected) {
                                                stringResource(R.string.queue_save_as_playlist_deselect_all)
                                            } else {
                                                stringResource(R.string.common_select_all)
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                scrolledContainerColor = MaterialTheme.colorScheme.surface
                            )
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = playlistName,
                                onValueChange = { playlistName = it },
                                label = { Text(stringResource(R.string.queue_save_as_playlist_name_label)) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester),
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                                    unfocusedIndicatorColor = Color.Transparent,
                                )
                            )

                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text(stringResource(R.string.queue_save_as_playlist_search_placeholder)) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Search,
                                        contentDescription = null
                                    )
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(
                                                Icons.Filled.Clear,
                                                contentDescription = stringResource(R.string.common_clear_search)
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = CircleShape,
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                )
                            )
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                    }
                },
                bottomBar = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.ime)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(16.dp)
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            tonalElevation = 6.dp,
                            shadowElevation = 4.dp,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(12.dp)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = 12.dp)
                                ) {
                                    Text(
                                        text = pluralStringResource(
                                            R.plurals.queue_save_as_playlist_n_songs_selected,
                                            selectedSongIds.count { it.value },
                                            selectedSongIds.count { it.value }
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = if (playlistName.text.isNotBlank()) {
                                            stringResource(
                                                R.string.queue_save_as_playlist_format,
                                                playlistName.text
                                            )
                                        } else {
                                            stringResource(R.string.queue_save_as_playlist_name_placeholder)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(
                                            alpha = 0.8f
                                        )
                                    )
                                }

                                Button(
                                    onClick = saveSelection,
                                    enabled = hasSelection,
                                    modifier = Modifier.height(48.dp),
                                    shape = CircleShape,
                                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 20.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.common_save))
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = innerPadding.calculateTopPadding(),
                            bottom = innerPadding.calculateBottomPadding()
                        )
                        .consumeWindowInsets(innerPadding)
                        .imePadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (filteredSongs.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = stringResource(
                                        R.string.queue_save_as_playlist_search_no_match,
                                        searchQuery
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(filteredSongs, key = { it.id }) { song ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(CircleShape)
                                    .clickable {
                                        val currentSelection = selectedSongIds[song.id] ?: false
                                        selectedSongIds[song.id] = !currentSelection
                                    }
                                    .background(
                                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        shape = CircleShape
                                    )
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = selectedSongIds[song.id] ?: false,
                                    onCheckedChange = { isChecked ->
                                        selectedSongIds[song.id] = isChecked
                                    }
                                )
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(
                                            MaterialTheme.colorScheme.surfaceVariant,
                                            CircleShape
                                        )
                                ) {
                                    SmartImage(
                                        model = song.albumArtUriString,
                                        contentDescription = song.title,
                                        shape = albumShape,
                                        targetSize = Size(168, 168),
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Spacer(Modifier.width(16.dp))
                                Column {
                                    Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        song.displayArtist,
                                        style = MaterialTheme.typography.bodySmall,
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

/** A song row of the playlist page in its old look, until that page gets its new one. */
@Composable
fun QueuePlaylistSongItem(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    song: Song,
    isCurrentSong: Boolean,
    isPlaying: Boolean? = null,
    isDragging: Boolean,
    onRemoveClick: () -> Unit,
    dragHandle: @Composable () -> Unit,
    isReorderModeEnabled: Boolean,
    onMoreOptionsClick: (song: Song) -> Unit,
    isDragHandleVisible: Boolean,
    isRemoveButtonVisible: Boolean,
    isFromPlaylist: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    // Blocked artist: dimmed with a badge; a tap offers "Play anyway".
    val blockedUi = LocalBlockedArtistsUi.current
    val isBlockedSong = remember(song.id, song.artist, song.artistId, blockedUi?.index) {
        blockedUi?.index?.isBlocked(song) == true
    }
    var showPlayAnywayDialog by remember { mutableStateOf(false) }
    if (showPlayAnywayDialog) {
        PlayBlockedSongDialog(
            song = song,
            onPlayAnyway = {
                showPlayAnywayDialog = false
                blockedUi?.allowOnce?.invoke(song.id)
                onClick()
            },
            onDismiss = { showPlayAnywayDialog = false }
        )
    }

    val cornerRadius by animateDpAsState(
        targetValue = if (isCurrentSong) 60.dp else 22.dp,
        label = "cornerRadiusAnimation"
    )

    val itemShape = RoundedCornerShape(cornerRadius)

    val albumCornerRadius by animateDpAsState(
        targetValue = if (isCurrentSong) 60.dp else 8.dp,
        label = "cornerRadiusAnimation"
    )

    val albumShape = RoundedCornerShape(albumCornerRadius)

    val elevation by animateDpAsState(
        targetValue = if (isDragging) 4.dp else 1.dp,
        label = "elevationAnimation"
    )

    val backgroundColor = colors.surfaceContainerLowest
    val mvContainerColor = if (isCurrentSong) colors.tertiaryContainer else colors.surfaceContainerHigh
    val mvContentColor = if (isCurrentSong) colors.onTertiaryContainer else colors.onSurface

    Box(modifier = modifier.fillMaxWidth()) {
        val rowInteraction = remember { MutableInteractionSource() }
        Surface(
            modifier = Modifier
                .then(if (isBlockedSong) Modifier.graphicsLayer { alpha = 0.5f } else Modifier)
                .padding(horizontal = 12.dp)
                .clip(itemShape)
                .clickable(
                    interactionSource = rowInteraction,
                    indication = LocalIndication.current
                ) {
                    if (isBlockedSong) showPlayAnywayDialog = true else onClick()
                },
            shape = itemShape,
            color = backgroundColor,
            tonalElevation = elevation,
            shadowElevation = elevation
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedVisibility(visible = isDragHandleVisible) {
                    dragHandle()
                }

                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val albumArtPadding by animateDpAsState(
                        targetValue = if (isDragHandleVisible) 6.dp else 12.dp,
                        label = "albumArtPadding"
                    )
                    Spacer(Modifier.width(albumArtPadding))

                    SmartImage(
                        model = song.albumArtUriString,
                        shape = albumShape,
                        contentDescription = stringResource(R.string.common_album_art_for_title, song.title),
                        modifier = Modifier
                            .size(42.dp)
                            .clip(albumShape),
                        contentScale = ContentScale.Crop,
                        targetSize = SmartImageCompactListTargetSize
                    )

                    Spacer(Modifier.width(16.dp))

                    Column(Modifier.weight(1f)) {
                        Text(
                            song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (isCurrentSong) colors.primary else colors.onSurface,
                            fontWeight = if (isCurrentSong) FontWeight.Bold else FontWeight.Normal,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                            // Not a paler primary: on this row that would fall under 4.5:1.
                            color = colors.onSurfaceVariant
                        )
                        if (isBlockedSong) {
                            BlockedBadge(modifier = Modifier.padding(top = 2.dp))
                        }
                    }

                    if (isCurrentSong) {
                        if (isPlaying != null) {
                            PlayingEqIcon(
                                modifier = Modifier
                                    .padding(start = 8.dp)
                                    .size(width = 18.dp, height = 16.dp),
                                color = colors.secondary,
                                isPlaying = isPlaying
                            )
                            Spacer(Modifier.width(4.dp))
                            if (!isRemoveButtonVisible) {
                                Spacer(Modifier.width(8.dp))
                            }
                        }
                    } else {
                        Spacer(Modifier.width(8.dp))
                    }

                    if (isFromPlaylist) {
                        FilledIconButton(
                            onClick = { onMoreOptionsClick(song) },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = mvContainerColor,
                                contentColor = mvContentColor
                            ),
                            modifier = Modifier
                                .size(36.dp)
                                .padding(end = 14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(
                                    R.string.queue_more_options_for_song,
                                    song.title
                                ),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    AnimatedVisibility(visible = isRemoveButtonVisible) {
                        FilledIconButton(
                            onClick = onRemoveClick,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = colors.surfaceContainer,
                                contentColor = colors.onSurface
                            ),
                            modifier = Modifier
                                .width(40.dp)
                                .height(40.dp)
                                .padding(start = 4.dp, end = 8.dp)
                        ) {
                            Icon(
                                modifier = Modifier.size(18.dp),
                                painter = painterResource(R.drawable.rounded_close_24),
                                contentDescription = stringResource(R.string.queue_cd_remove_from_playlist),
                            )
                        }
                    }
                }
            }
        }
    }
}

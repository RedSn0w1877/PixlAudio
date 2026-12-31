package com.theveloper.pixelplay.presentation.components

import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import android.widget.Toast
import com.theveloper.pixelplay.presentation.components.ExpressiveOfflineDialog
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import com.theveloper.pixelplay.presentation.utils.horizontalIntentSwipe
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.theveloper.pixelplay.data.diagnostics.AdvancedPerformanceDiagnostics
import com.theveloper.pixelplay.data.preferences.sanitizeNavBarCornerRadius
import com.theveloper.pixelplay.presentation.components.scoped.PlayerAlbumNavigationEffect
import com.theveloper.pixelplay.presentation.components.scoped.PlayerArtistNavigationEffect
import com.theveloper.pixelplay.presentation.components.scoped.PlayerSheetPredictiveBackHandler
import com.theveloper.pixelplay.presentation.components.scoped.QueueSheetRuntimeEffects
import com.theveloper.pixelplay.presentation.components.scoped.SheetMotionController
import com.theveloper.pixelplay.presentation.components.scoped.miniPlayerDismissHorizontalGesture
import com.theveloper.pixelplay.presentation.components.scoped.playerSheetVerticalDragGesture
import com.theveloper.pixelplay.presentation.components.scoped.rememberFullPlayerCompositionPolicy
import com.theveloper.pixelplay.presentation.components.scoped.rememberCastSheetState
import com.theveloper.pixelplay.presentation.components.scoped.rememberFullPlayerVisualState
import com.theveloper.pixelplay.presentation.components.scoped.rememberMiniPlayerDismissGestureHandler
import com.theveloper.pixelplay.presentation.components.scoped.rememberPlayerSheetFieldStates
import com.theveloper.pixelplay.presentation.components.scoped.rememberPrewarmFullPlayer
import com.theveloper.pixelplay.presentation.components.scoped.rememberQueueSheetState
import com.theveloper.pixelplay.presentation.components.scoped.rememberSheetActionHandlers
import com.theveloper.pixelplay.presentation.components.scoped.rememberSheetBackAndDragState
import com.theveloper.pixelplay.presentation.components.scoped.rememberSheetInteractionState
import com.theveloper.pixelplay.presentation.components.scoped.rememberSheetModalOverlayController
import com.theveloper.pixelplay.presentation.components.scoped.rememberSheetOverlayState
import com.theveloper.pixelplay.presentation.components.scoped.rememberSheetThemeState
import com.theveloper.pixelplay.presentation.components.scoped.rememberSheetVisualState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerSheetState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.StablePlayerState
import com.theveloper.pixelplay.presentation.viewmodel.SyncPhase
import com.theveloper.pixelplay.ui.theme.LocalPixelPlayDarkTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Subscribes to [positionFlow] (keeping its producer running) without reading the value. */
@Composable
private fun KeepPlaybackPositionPollAlive(positionFlow: kotlinx.coroutines.flow.StateFlow<Long>) {
    positionFlow.collectAsStateWithLifecycle()
}

private data class PlayerUiSheetSliceV2(
    val currentQueueSourceName: String = "",
    val preparingSongId: String? = null
)

/**
 * V2 real host: no longer delegates to the legacy `UnifiedPlayerSheet`.
 *
 * This path keeps behavior parity, but now owns its own runtime wiring so we can
 * profile and optimize V2 independently while preserving the Experimental switch.
 */
@androidx.annotation.OptIn(UnstableApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UnifiedPlayerSheetV2(
    playerViewModel: PlayerViewModel,
    /**
     * The mini player's resting Y. It follows the nav bar's show/hide animation frame by frame,
     * so it is only ever read in effects, gesture handlers and layout/draw lambdas, never in
     * composition — reading it here would recompose the whole sheet for every frame of it.
     */
    sheetCollapsedTargetYProvider: () -> Float,
    containerHeight: Dp,
    collapsedStateHorizontalPadding: Dp = 12.dp,
    navController: NavHostController,
    hideMiniPlayer: Boolean = false,
    isNavBarHidden: Boolean = false
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestContext by rememberUpdatedState(context)
    var showNoInternetDialog by remember { mutableStateOf(false) }

    // MediaStore write-permission launcher (for metadata editing without MANAGE_EXTERNAL_STORAGE)
    val writePermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        playerViewModel.onWritePermissionResult(result.resultCode == android.app.Activity.RESULT_OK)
    }

    // MediaStore delete-permission launcher (system delete confirmation dialog)
    val deletePermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        playerViewModel.onDeletePermissionResult(result.resultCode == android.app.Activity.RESULT_OK)
    }

    LaunchedEffect(playerViewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                playerViewModel.toastEvents.collect { message ->
                    Toast.makeText(latestContext, message, Toast.LENGTH_SHORT).show()
                }
            }
            launch {
                playerViewModel.showNoInternetDialog.collect {
                    showNoInternetDialog = true
                }
            }
            launch {
                playerViewModel.writePermissionRequest.collect { intentSender ->
                    writePermissionLauncher.launch(
                        androidx.activity.result.IntentSenderRequest.Builder(intentSender).build()
                    )
                }
            }
            launch {
                playerViewModel.deletePermissionRequest.collect { intentSender ->
                    deletePermissionLauncher.launch(
                        androidx.activity.result.IntentSenderRequest.Builder(intentSender).build()
                    )
                }
            }
        }
    }

    if (showNoInternetDialog) {
        ExpressiveOfflineDialog(
            onDismiss = { showNoInternetDialog = false },
            onRetry = {
                 playerViewModel.refreshLocalConnectionInfo()
                 showNoInternetDialog = false
            }
        )
    }

    // Never read the whole StablePlayerState here: it emits 3-5 times per skip (lyrics,
    // duration, buffering...) and this body is ~700 lines. Each field is its own derived state.
    val infrequentPlayerStateReference = playerViewModel.stablePlayerState.collectAsStateWithLifecycle()
    val playerFieldStates = rememberPlayerSheetFieldStates(infrequentPlayerStateReference)
    val currentSong = playerFieldStates.currentSong.value
    val currentBackStackEntry by navController.currentBackStackEntryAsState()

    // The full player reads the frame-accurate position (the lyrics clock's source, which
    // already covers casting) only when it needs it, so this sheet no longer subscribes to the
    // polled position: with only the mini player showing, nothing polls it at all.
    val positionToDisplayProvider = remember(playerViewModel) {
        { playerViewModel.currentPositionForLyrics() }
    }
    val isRemotePlaybackActive by playerViewModel.isRemotePlaybackActive.collectAsStateWithLifecycle()

    // The heart goes down as a provider and is read only by the toggle rows, so a tap redraws
    // those rows instead of recomposing this sheet and its layers (player-controls plan).
    val isFavoriteState = playerViewModel.isCurrentSongFavorite.collectAsStateWithLifecycle()
    val isFavoriteProvider = remember(isFavoriteState) { { isFavoriteState.value } }

    val playerUiSheetSlice by remember {
        playerViewModel.playerUiState
            .map { state ->
                PlayerUiSheetSliceV2(
                    currentQueueSourceName = state.currentQueueSourceName,
                    preparingSongId = state.preparingSongId
                )
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = PlayerUiSheetSliceV2())
    val currentQueueSourceName = playerUiSheetSlice.currentQueueSourceName
    val preparingSongId = playerUiSheetSlice.preparingSongId

    val currentSheetContentState by playerViewModel.sheetState.collectAsStateWithLifecycle()
    // Changes on every frame of a back gesture: kept as a State and read only inside the
    // layout/draw providers of rememberSheetVisualState, never in this body.
    val predictiveBackCollapseProgressState =
        playerViewModel.predictiveBackCollapseFraction.collectAsStateWithLifecycle()
    val predictiveBackSwipeEdge by playerViewModel.predictiveBackSwipeEdge.collectAsStateWithLifecycle()
    val prewarmFullPlayer = rememberPrewarmFullPlayer(hasCurrentSong = currentSong != null)

    val playerConfig by playerViewModel.playerConfigSlice.collectAsStateWithLifecycle()
    val carouselStyle = playerConfig.carouselStyle
    val fullPlayerLoadingTweaks = playerConfig.fullPlayerLoadingTweaks
    val tapBackgroundClosesPlayer = playerConfig.tapBackgroundClosesPlayer
    val useSmoothCorners = playerConfig.useSmoothCorners
    val playerThemePreference = playerConfig.playerThemePreference

    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()

    val offsetAnimatable = remember { Animatable(0f) }
    val screenWidthPx = remember(configuration, density) {
        with(density) { configuration.screenWidthDp.dp.toPx() }
    }
    val dismissThresholdPx = remember(screenWidthPx) { screenWidthPx * 0.4f }

    val screenHeightPx = remember(configuration, density) {
        with(density) { configuration.screenHeightDp.dp.toPx() }
    }
    val miniPlayerContentHeightPx = remember { with(density) { MiniPlayerHeight.toPx() } }

    val isCastConnecting by playerViewModel.isCastConnecting.collectAsStateWithLifecycle()
    if (isRemotePlaybackActive || isCastConnecting) {
        // While casting, the position poll also mirrors the remote play/buffering state into
        // StablePlayerState, so it must keep running whenever the player UI is up.
        KeepPlaybackPositionPollAlive(playerViewModel.currentPlaybackPosition)
    }
    val showPlayerContentArea = currentSong != null || isCastConnecting
    val showPlayerContentAreaState = rememberUpdatedState(showPlayerContentArea)

    val playerContentExpansionFraction = playerViewModel.playerContentExpansionFraction
    val isPlayerFullyExpanded by remember(playerContentExpansionFraction, currentSheetContentState) {
        derivedStateOf {
            playerContentExpansionFraction.value >= 0.99f &&
                currentSheetContentState == PlayerSheetState.EXPANDED
        }
    }
    val visualOvershootScaleY = remember { Animatable(1f) }
    val initialFullPlayerOffsetY = remember(density) { with(density) { 24.dp.toPx() } }
    val motionScheme = remember { MotionScheme.expressive() }
    val sheetAnimationSpec = remember { motionScheme.defaultSpatialSpec<Float>() }
    val sheetAnimationMutex = remember { MutatorMutex() }
    val sheetExpandedTargetY = 0f
    val currentSheetTranslationY = remember {
        // Only the first value matters; read without subscribing this composition to it.
        val initialY =
            if (currentSheetContentState == PlayerSheetState.COLLAPSED) {
                Snapshot.withoutReadObservation { sheetCollapsedTargetYProvider() }
            } else {
                sheetExpandedTargetY
            }
        Animatable(initialY)
    }
    val sheetMotionController = remember(
        currentSheetTranslationY,
        playerContentExpansionFraction,
        sheetAnimationMutex,
        sheetAnimationSpec
    ) {
        SheetMotionController(
            translationY = currentSheetTranslationY,
            expansionFraction = playerContentExpansionFraction,
            mutex = sheetAnimationMutex,
            defaultAnimationSpec = sheetAnimationSpec,
            expandedY = sheetExpandedTargetY
        )
    }

    PlayerArtistNavigationEffect(
        navController = navController,
        sheetCollapsedTargetYProvider = sheetCollapsedTargetYProvider,
        sheetMotionController = sheetMotionController,
        playerViewModel = playerViewModel
    )
    PlayerAlbumNavigationEffect(
        navController = navController,
        sheetCollapsedTargetYProvider = sheetCollapsedTargetYProvider,
        sheetMotionController = sheetMotionController,
        playerViewModel = playerViewModel
    )

    // FullPlayerVisualState now holds lazy getters that read from the Animatable
    // inside graphicsLayer (draw-phase), avoiding per-frame recomposition.
    val fullPlayerVisualState = rememberFullPlayerVisualState(
        expansionFraction = playerContentExpansionFraction,
        initialOffsetY = initialFullPlayerOffsetY
    )
    val fullPlayerCompositionPolicy = rememberFullPlayerCompositionPolicy(
        hasCurrentSong = currentSong != null,
        currentSheetState = currentSheetContentState,
        expansionFraction = playerContentExpansionFraction
    )
    val shouldRenderFullPlayer = fullPlayerCompositionPolicy.shouldRenderFullPlayer

    // Battery: tell the PlaybackStateHolder when the slider-bearing UI is
    // actually rendered. When it isn't (mini-player only), the position
    // ticker drops from 250 ms to 1 s — slider precision isn't needed.
    DisposableEffect(shouldRenderFullPlayer) {
        playerViewModel.setSliderUiMounted(shouldRenderFullPlayer)
        onDispose { playerViewModel.setSliderUiMounted(false) }
    }

    suspend fun animatePlayerSheet(
        targetExpanded: Boolean,
        animationSpec: androidx.compose.animation.core.AnimationSpec<Float> = sheetAnimationSpec,
        initialVelocity: Float = 0f
    ) {
        sheetMotionController.animateTo(
            targetExpanded = targetExpanded,
            canExpand = showPlayerContentAreaState.value,
            collapsedY = sheetCollapsedTargetYProvider(),
            animationSpec = animationSpec,
            initialVelocity = initialVelocity
        )
    }

    LaunchedEffect(sheetCollapsedTargetYProvider, sheetMotionController) {
        // Keep the mini player anchored to the latest collapsed target whenever
        // the navbar height/visibility changes under it. collectLatest keeps the old
        // restart-per-value semantics: a newer target cancels a sync still in flight.
        snapshotFlow { sheetCollapsedTargetYProvider() }.collectLatest { collapsedY ->
            sheetMotionController.syncToExpansion(collapsedY)
        }
    }

    var previousSheetState by remember { mutableStateOf(currentSheetContentState) }
    LaunchedEffect(showPlayerContentArea, currentSheetContentState) {
        val targetExpanded = showPlayerContentArea && currentSheetContentState == PlayerSheetState.EXPANDED
        val shouldBounceCollapse =
            showPlayerContentArea &&
                previousSheetState == PlayerSheetState.EXPANDED &&
                currentSheetContentState == PlayerSheetState.COLLAPSED
        if (previousSheetState != currentSheetContentState) {
            val fromState = previousSheetState
            val toState = currentSheetContentState
            AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                type = AdvancedPerformanceDiagnostics.EventTypes.UI,
                name = "player_sheet_state_changed"
            ) {
                mapOf(
                    "from" to fromState.name,
                    "to" to toState.name,
                    "showPlayerContentArea" to showPlayerContentArea.toString()
                )
            }
        }
        previousSheetState = currentSheetContentState
        scope.launch {
            animatePlayerSheet(targetExpanded = targetExpanded)
        }
 
        if (showPlayerContentArea) {
            scope.launch {
                if (targetExpanded) {
                    visualOvershootScaleY.snapTo(1f)
                    visualOvershootScaleY.animateTo(
                        targetValue = 1f,
                        animationSpec = keyframes {
                            durationMillis = 250
                            1.0f at 0
                            1.05f at 125
                            1.0f at 250
                        }
                    )
                } else if (shouldBounceCollapse) {
                    visualOvershootScaleY.snapTo(0.96f)
                    visualOvershootScaleY.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessLow
                        )
                    )
                } else {
                    visualOvershootScaleY.snapTo(1f)
                }
            }
        } else {
            scope.launch { visualOvershootScaleY.snapTo(1f) }
        }
    }

    val sheetVisualState = rememberSheetVisualState(
        showPlayerContentArea = showPlayerContentArea,
        collapsedStateHorizontalPadding = collapsedStateHorizontalPadding,
        predictiveBackCollapseProgressState = predictiveBackCollapseProgressState,
        predictiveBackSwipeEdge = predictiveBackSwipeEdge,
        currentSheetContentState = currentSheetContentState,
        playerContentExpansionFraction = playerContentExpansionFraction,
        containerHeight = containerHeight,
        currentSheetTranslationY = currentSheetTranslationY,
        sheetCollapsedTargetYProvider = sheetCollapsedTargetYProvider,
    )
    val currentBottomPadding = sheetVisualState.currentBottomPadding
    val playerContentAreaHeightPxProvider = sheetVisualState.playerContentAreaHeightPxProvider
    val visualSheetTranslationYProvider = sheetVisualState.visualSheetTranslationYProvider
    val overallSheetTopCornerRadiusProvider = sheetVisualState.overallSheetTopCornerRadiusProvider
    val playerContentActualBottomRadiusProvider = sheetVisualState.playerContentActualBottomRadiusProvider
    val currentHorizontalPaddingStartPxProvider = sheetVisualState.currentHorizontalPaddingStartPxProvider
    val currentHorizontalPaddingEndPxProvider = sheetVisualState.currentHorizontalPaddingEndPxProvider

    val queueSheetState = rememberQueueSheetState(
        scope = scope,
        screenHeightPx = screenHeightPx,
        density = density,
        currentBottomPadding = currentBottomPadding,
        showPlayerContentArea = showPlayerContentArea,
        isPlayerFullyExpanded = isPlayerFullyExpanded
    )
    val showQueueSheet = queueSheetState.showQueueSheet
    val allowQueueSheetInteraction = queueSheetState.allowQueueSheetInteraction
    val queueSheetOffset = queueSheetState.queueSheetOffset
    val queueSheetHeightPx = queueSheetState.queueSheetHeightPx
    val queueHiddenOffsetPx = queueSheetState.queueHiddenOffsetPx
    val queueSheetController = queueSheetState.queueSheetController
    val onQueueSheetHeightPxChange = queueSheetState.onQueueSheetHeightPxChange

    val castSheetState = rememberCastSheetState()
    val sheetBackAndDragState = rememberSheetBackAndDragState(
        showPlayerContentArea = showPlayerContentArea,
        currentSheetContentState = currentSheetContentState
    )
    val canHandlePlayerBack by remember(
        sheetBackAndDragState.predictiveBackEnabled,
        showQueueSheet,
        castSheetState.showCastSheet
    ) {
        derivedStateOf {
            sheetBackAndDragState.predictiveBackEnabled &&
                !showQueueSheet &&
                !castSheetState.showCastSheet
        }
    }
    val velocityTracker = remember { VelocityTracker() }
    val sheetModalOverlayController = rememberSheetModalOverlayController(
        scope = scope,
        queueSheetController = queueSheetController,
        animationDurationMs = ANIMATION_DURATION_MS,
        onCollapsePlayerSheet = { playerViewModel.collapsePlayerSheet() }
    )
    val pendingSaveQueueOverlay = sheetModalOverlayController.pendingSaveQueueOverlay
    val selectedSongForInfo = sheetModalOverlayController.selectedSongForInfo
    val sheetActionHandlers = rememberSheetActionHandlers(
        scope = scope,
        navController = navController,
        playerViewModel = playerViewModel,
        sheetMotionController = sheetMotionController,
        queueSheetController = queueSheetController,
        sheetModalOverlayController = sheetModalOverlayController,
        sheetCollapsedTargetYProvider = sheetCollapsedTargetYProvider
    )

    val hapticFeedback = LocalHapticFeedback.current
    val miniGestures = com.theveloper.pixelplay.presentation.utils.LocalPlayerGestures.current
    val gestureHost = com.theveloper.pixelplay.presentation.utils.LocalPlayerGestureHost.current
    val miniLabelNext = androidx.compose.ui.res.stringResource(com.theveloper.pixelplay.R.string.player_gesture_action_next)
    val miniLabelPrevious = androidx.compose.ui.res.stringResource(com.theveloper.pixelplay.R.string.player_gesture_action_previous)
    val miniLabelMore = androidx.compose.ui.res.stringResource(com.theveloper.pixelplay.R.string.player_gesture_action_more)
    val miniDismissGestureHandler = rememberMiniPlayerDismissGestureHandler(
        scope = scope,
        density = density,
        hapticFeedback = hapticFeedback,
        offsetAnimatable = offsetAnimatable,
        screenWidthPx = screenWidthPx,
        onDismissPlaylistAndShowUndo = { playerViewModel.dismissPlaylistAndShowUndo() },
        onDismissStarted = { playerViewModel.setMiniPlayerDismissing(true) }
    )

    // Long-press on the artwork or the mini player asks for the song's options (share, add to
    // playlist, go to artist, block artist): the sheet that already holds those actions.
    LaunchedEffect(gestureHost) {
        gestureHost?.songOptionsRequests?.collect { sheetActionHandlers.onSelectedSongForInfoChange(it) }
    }

    QueueSheetRuntimeEffects(
        queueSheetController = queueSheetController,
        queueSheetOffset = queueSheetOffset,
        queueHiddenOffsetPx = queueHiddenOffsetPx,
        showQueueSheet = showQueueSheet,
        allowQueueSheetInteraction = allowQueueSheetInteraction,
        onTopEdgeReached = {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    )

    PlayerSheetPredictiveBackHandler(
        enabled = canHandlePlayerBack,
        playerViewModel = playerViewModel,
        sheetCollapsedTargetYProvider = sheetCollapsedTargetYProvider,
        sheetExpandedTargetY = sheetExpandedTargetY,
        sheetMotionController = sheetMotionController,
        animationDurationMs = ANIMATION_DURATION_MS,
        onSwipeEdgeChanged = { playerViewModel.updatePredictiveBackSwipeEdge(it) },
        registrationKey = currentBackStackEntry?.id
    )

    val queuePredictiveBackProgress = remember { Animatable(0f) }
    var queuePredictiveBackSwipeEdge by remember { mutableStateOf<Int?>(null) }

    val sheetOverlayState = rememberSheetOverlayState(
        density = density,
        showPlayerContentArea = showPlayerContentArea,
        hideMiniPlayer = hideMiniPlayer,
        showQueueSheet = showQueueSheet,
        isQueueCollapsing = queueSheetState.isCollapsing,
        queueHiddenOffsetPx = queueHiddenOffsetPx,
        screenHeightPx = screenHeightPx,
        castSheetOpenFractionState = castSheetState.castSheetOpenFractionState,
        queueSheetOffset = queueSheetOffset,
        queuePredictiveBackProgress = queuePredictiveBackProgress
    )
    val internalIsKeyboardVisible = sheetOverlayState.internalIsKeyboardVisible
    val actuallyShowSheetContent = sheetOverlayState.actuallyShowSheetContent
    val isQueueVisible = sheetOverlayState.isQueueVisible
    val bottomSheetOpenFractionState = sheetOverlayState.bottomSheetOpenFractionState
    val queueScrimAlphaState = sheetOverlayState.queueScrimAlphaState
    val shouldRenderQueueHost by remember(internalIsKeyboardVisible, selectedSongForInfo) {
        derivedStateOf {
            !internalIsKeyboardVisible || selectedSongForInfo != null
        }
    }
    val isQueueTelemetryActive = showQueueSheet

    LaunchedEffect(showQueueSheet) {
        playerViewModel.updateQueueSheetVisibility(showQueueSheet)
    }
    // The tap-sync editor is drawn inside the full player, under the queue sheet: opening it
    // from the queue (row ⋮ → song info → Edit song → Fix timing) would start it unseen, with the
    // music jumping behind the queue. Take the queue down when it opens.
    val lyricsSyncEditorOpen by remember(playerViewModel) {
        playerViewModel.lyricsSyncEditor.phase.map { it != SyncPhase.Closed }
    }.collectAsStateWithLifecycle(initialValue = false)
    LaunchedEffect(lyricsSyncEditorOpen) {
        if (lyricsSyncEditorOpen && showQueueSheet) sheetActionHandlers.animateQueueSheet(false)
    }
    LaunchedEffect(castSheetState.showCastSheet) {
        playerViewModel.updateCastSheetVisibility(castSheetState.showCastSheet)
    }
    DisposableEffect(Unit) {
        onDispose {
            playerViewModel.updateQueueSheetVisibility(false)
            playerViewModel.updateCastSheetVisibility(false)
        }
    }

    val activePlayerSchemePair by playerViewModel.activePlayerColorSchemePair.collectAsStateWithLifecycle()
    val themedAlbumArtUri by playerViewModel.currentThemedAlbumArtUri.collectAsStateWithLifecycle()
    val isDarkTheme = LocalPixelPlayDarkTheme.current
    val sheetThemeState = rememberSheetThemeState(
        activePlayerSchemePair = activePlayerSchemePair,
        isDarkTheme = isDarkTheme,
        playerThemePreference = playerThemePreference,
        currentSong = currentSong,
        themedAlbumArtUri = themedAlbumArtUri,
        preparingSongId = preparingSongId,
        systemColorScheme = MaterialTheme.colorScheme
    )
    // Both are States: reading `.value` here would recompose this whole sheet on every frame
    // of the colour fade (skip) and of the mini-player appear animation.
    val albumSchemeState = sheetThemeState.albumSchemeState
    val targetSchemeState = sheetThemeState.targetSchemeState
    val lyricsSchemeState = sheetThemeState.lyricsSchemeState
    val lyricsTargetSchemeState = sheetThemeState.lyricsTargetSchemeState
    val isPreparingPlayback = sheetThemeState.isPreparingPlayback
    val miniAppearProgress = sheetThemeState.miniAppearProgress
    val playerAreaBackgroundProvider = remember(albumSchemeState) {
        { albumSchemeState.value.primaryContainer }
    }

    // Elevation is only visible in the mini/collapsed state (expansion < 0.18).
    // miniAppearProgress fades the shadow in during the initial song-appear animation.
    val isDragging = sheetBackAndDragState.isDragging
    // Read in the card's layer only: it animates with the mini-player appear (and crosses
    // thresholds during drags), so reading it here would recompose the whole sheet per frame.
    val visualCardShadowElevationState = remember(showQueueSheet, miniAppearProgress, isDragging) {
        derivedStateOf {
            if (
                showQueueSheet ||
                isDragging ||
                playerContentExpansionFraction.isRunning ||
                playerContentExpansionFraction.value > 0.18f
            ) {
                0.dp
            } else {
                (3f * miniAppearProgress.value).dp
            }
        }
    }

    // Mini player press source.
    val miniPressSource = remember { MutableInteractionSource() }

    // Sideways lean of the mini player's cover during a swipe-to-skip (read in its layer only).
    val miniArtDrag = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val miniArtSettle = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val settleMiniArt: () -> Unit = remember(scope) {
        {
            miniArtSettle[0]?.cancel()
            miniArtSettle[0] = scope.launch {
                androidx.compose.animation.core.animate(
                    initialValue = miniArtDrag.floatValue,
                    targetValue = 0f,
                    animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 500f),
                ) { value, _ -> miniArtDrag.floatValue = value }
            }
        }
    }

    val sheetInteractionState = rememberSheetInteractionState(
        scope = scope,
        velocityTracker = velocityTracker,
        sheetMotionController = sheetMotionController,
        playerContentExpansionFraction = playerContentExpansionFraction,
        currentSheetTranslationY = currentSheetTranslationY,
        visualOvershootScaleY = visualOvershootScaleY,
        sheetCollapsedTargetYProvider = sheetCollapsedTargetYProvider,
        sheetExpandedTargetY = sheetExpandedTargetY,
        miniPlayerContentHeightPx = miniPlayerContentHeightPx,
        currentSheetContentState = currentSheetContentState,
        showPlayerContentArea = showPlayerContentArea,
        overallSheetTopCornerRadiusProvider = overallSheetTopCornerRadiusProvider,
        playerContentActualBottomRadiusProvider = playerContentActualBottomRadiusProvider,
        useSmoothCorners = useSmoothCorners,
        isDragging = sheetBackAndDragState.isDragging,
        onAnimateSheet = { targetExpanded, animationSpec, initialVelocity ->
            if (animationSpec == null) {
                animatePlayerSheet(targetExpanded = targetExpanded)
            } else {
                animatePlayerSheet(
                    targetExpanded = targetExpanded,
                    animationSpec = animationSpec,
                    initialVelocity = initialVelocity
                )
            }
        },
        onExpandSheetState = { playerViewModel.expandPlayerSheet() },
        onCollapseSheetState = { playerViewModel.collapsePlayerSheet() },
        onDraggingChange = sheetBackAndDragState.onDraggingChange,
        onDraggingPlayerAreaChange = sheetBackAndDragState.onDraggingPlayerAreaChange
    )

    if (!actuallyShowSheetContent) return

    val playerSheetSemanticsDescription = remember(
        currentSheetContentState,
        currentSong?.title
    ) {
        "PixelPlay player sheet ${currentSheetContentState.name.lowercase()} " +
            (currentSong?.title ?: "")
    }

    // Vertical motion blur while the sheet is flung open / closed (Android 13+): only past
    // 1800 dp/s, at most 6 dp, zero once it slows; a slow drag never blurs.
    val sheetBlur = com.theveloper.pixelplay.presentation.components.motion.rememberMotionBlur(
        horizontal = false,
        positionPx = visualSheetTranslationYProvider,
        minSpeedDpPerS = com.theveloper.pixelplay.presentation.components.motion.MotionBlurMath.SHEET_MIN_SPEED_DP_PER_S,
        fullSpeedDpPerS = com.theveloper.pixelplay.presentation.components.motion.MotionBlurMath.SHEET_FULL_SPEED_DP_PER_S,
        maxBucket = com.theveloper.pixelplay.presentation.components.motion.MotionBlurMath.SHEET_MAX_BUCKET,
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val translationY = visualSheetTranslationYProvider().roundToInt()
                val overshoot = if (currentSheetContentState == PlayerSheetState.EXPANDED && !isDragging) {
                    -translationY
                } else {
                    if (translationY < 0) -translationY else 0
                }
                val targetHeight = constraints.maxHeight + overshoot
                val placeable = measurable.measure(
                    constraints.copy(
                        minHeight = targetHeight,
                        maxHeight = targetHeight
                    )
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeRelative(0, translationY)
                }
            },
        shadowElevation = 0.dp,
        color = Color.Transparent
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = currentBottomPadding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (showPlayerContentArea) {
                    val cardCollapsed = currentSheetContentState == PlayerSheetState.COLLAPSED
                    val cardOuterModifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val appear = miniAppearProgress.value
                                val miniAppearScale = androidx.compose.ui.util.lerp(0.985f, 1f, appear)
                                translationX = offsetAnimatable.value
                                scaleX = miniAppearScale
                                scaleY = visualOvershootScaleY.value * miniAppearScale
                                alpha = appear
                                transformOrigin = TransformOrigin(0.5f, 1f)
                                renderEffect = sheetBlur.effect()
                            }
                            // outerLayout:
                            // Measures downstream chain with innerWidth and targetHeightPx.
                            // Places child at startPaddingPx to center it horizontally.
                            // Reports full screen width to parent to satisfy fillMaxWidth() constraints.
                            .layout { measurable, constraints ->
                                val targetHeightPx = playerContentAreaHeightPxProvider()
                                    .toInt().coerceAtLeast(0)
                                val startPaddingPx = currentHorizontalPaddingStartPxProvider()
                                    .toInt().coerceAtLeast(0)
                                val endPaddingPx = currentHorizontalPaddingEndPxProvider()
                                    .toInt().coerceAtLeast(0)
                                val innerWidth = (constraints.maxWidth - startPaddingPx - endPaddingPx)
                                    .coerceAtLeast(0)
                                
                                val placeable = measurable.measure(
                                    constraints.copy(
                                        minWidth = innerWidth,
                                        maxWidth = innerWidth,
                                        minHeight = targetHeightPx,
                                        maxHeight = targetHeightPx
                                    )
                                )
                                layout(constraints.maxWidth, targetHeightPx) {
                                    placeable.placeRelative(startPaddingPx, 0)
                                }
                            }
                            // Modifier.shadow's layer, with the elevation read at draw time
                            // (0 renders nothing). The layer is always present, so the chain
                            // never restructures when the elevation crosses 0 during
                            // expand/collapse or right after play/pause.
                            .graphicsLayer {
                                shadowElevation = visualCardShadowElevationState.value.toPx()
                                shape = sheetInteractionState.playerShadowShape
                                clip = false
                            }
                    val cardInnerModifier = Modifier
                            .clip(sheetInteractionState.playerShadowShape)
                            // innerLayout:
                            // Measures the actual player content with full screen height targetContentHeightPx
                            // so that it can render correctly, while reporting targetHeightPx to the outer
                            // clip/background/shadow so that they are perfectly constrained to the miniplayer card bounds.
                            // During drag/animation, we measure at stable full-screen constraints to prevent jank.
                            .layout { measurable, constraints ->
                                val targetContentHeightPx = containerHeight.roundToPx()
                                val fraction = playerContentExpansionFraction.value
                                val startPaddingPx = currentHorizontalPaddingStartPxProvider().toInt()
                                val measureWidth = if (fraction > 0f) {
                                    screenWidthPx.roundToInt()
                                } else {
                                    constraints.maxWidth
                                }
                                val placeable = measurable.measure(
                                    constraints.copy(
                                        minWidth = measureWidth,
                                        maxWidth = measureWidth,
                                        minHeight = targetContentHeightPx,
                                        maxHeight = targetContentHeightPx
                                    )
                                )
                                layout(constraints.maxWidth, constraints.maxHeight) {
                                    val xOffset = if (fraction > 0f) -startPaddingPx else 0
                                    placeable.placeRelative(xOffset, 0)
                                }
                            }
                            .horizontalIntentSwipe(
                                enabled = currentSheetContentState == PlayerSheetState.COLLAPSED && miniGestures.miniSwipeSkip && gestureHost != null,
                                threshold = 56.dp,
                                // The cover leans with the finger (rubber-banded, blurred when
                                // fast) and springs back as the next song's cover arrives.
                                onDrag = { dx ->
                                    miniArtSettle[0]?.cancel()
                                    miniArtDrag.floatValue = dx
                                },
                                onCancel = { settleMiniArt() },
                                onCommit = { direction ->
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                    // Swipe left = next, right = previous; both go through PlayerTransport.
                                    if (direction < 0) playerViewModel.nextSong() else playerViewModel.previousSong()
                                    settleMiniArt()
                                }
                            )
                            .miniPlayerDismissHorizontalGesture(
                                enabled = currentSheetContentState == PlayerSheetState.COLLAPSED && !miniGestures.miniSwipeSkip,
                                handler = miniDismissGestureHandler
                            )
                            .playerSheetVerticalDragGesture(
                                enabled = sheetInteractionState.canDragSheet,
                                handler = sheetInteractionState.sheetVerticalDragGestureHandler
                            )
                            .combinedClickable(
                                enabled = tapBackgroundClosesPlayer || currentSheetContentState == PlayerSheetState.COLLAPSED,
                                interactionSource = miniPressSource,
                                indication = null,
                                onLongClick = if (currentSheetContentState == PlayerSheetState.COLLAPSED && miniGestures.miniLongPressActions && gestureHost != null && currentSong != null) {
                                    {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                        gestureHost.requestSongOptions(currentSong)
                                    }
                                } else null
                            ) {
                                playerViewModel.togglePlayerSheetState()
                            }
                            .semantics {
                                contentDescription = playerSheetSemanticsDescription
                                if (currentSheetContentState == PlayerSheetState.COLLAPSED && gestureHost != null) {
                                    customActions = listOf(
                                        CustomAccessibilityAction(miniLabelNext) { gestureHost.skipNext(); true },
                                        CustomAccessibilityAction(miniLabelPrevious) { gestureHost.skipPrevious(); true },
                                        CustomAccessibilityAction(miniLabelMore) {
                                            currentSong?.let { gestureHost.requestSongOptions(it) }
                                            true
                                        }
                                    )
                                }
                            }
                    val cardContent: @Composable BoxScope.() -> Unit = {
                        androidx.compose.runtime.CompositionLocalProvider(LocalMiniArtDrag provides miniArtDrag) {
                        UnifiedPlayerMiniAndFullLayers(
                            fieldStates = playerFieldStates,
                            albumSchemeState = albumSchemeState,
                            targetSchemeState = targetSchemeState,
                            lyricsSchemeState = lyricsSchemeState,
                            lyricsTargetSchemeState = lyricsTargetSchemeState,
                            coverGround = sheetThemeState.coverGround,
                            isCastConnecting = isCastConnecting,
                            isPreparingPlayback = isPreparingPlayback,
                            playerContentExpansionFraction = playerContentExpansionFraction,
                            bottomSheetOpenFractionState = bottomSheetOpenFractionState,
                            fullPlayerVisualState = fullPlayerVisualState,
                            containerHeight = containerHeight,
                            currentQueueSourceName = currentQueueSourceName,
                            currentSheetContentState = currentSheetContentState,
                            carouselStyle = carouselStyle,
                            fullPlayerLoadingTweaks = fullPlayerLoadingTweaks,
                            isSheetDragGestureActive = sheetBackAndDragState.isDraggingPlayerArea,
                            playerViewModel = playerViewModel,
                            currentPositionProvider = positionToDisplayProvider,
                            isFavoriteProvider = isFavoriteProvider,
                            shouldRenderFullPlayer = shouldRenderFullPlayer,
                            currentHorizontalPaddingStartPxProvider = currentHorizontalPaddingStartPxProvider,
                            currentHorizontalPaddingEndPxProvider = currentHorizontalPaddingEndPxProvider,
                            onShowQueueClicked = sheetActionHandlers.openQueueSheet,
                            onQueueDragStart = sheetActionHandlers.beginQueueDrag,
                            onQueueDrag = sheetActionHandlers.dragQueueBy,
                            onQueueRelease = sheetActionHandlers.endQueueDrag,
                            onShowCastClicked = castSheetState.openCastSheet,
                            onOpenEqualizer = sheetActionHandlers.onOpenEqualizer,
                        )
                        }
                    }
                        Box(
                            modifier = cardOuterModifier
                                // Same pixels as .background(color, shape); the colour is read at
                                // draw time so the album colour fade only redraws the card.
                                .drawBackgroundOutline(
                                    shape = sheetInteractionState.playerShadowShape,
                                    color = playerAreaBackgroundProvider
                                )
                                .then(cardInnerModifier)
                        ) {
                            cardContent()
                        }
                }

                UnifiedPlayerPrewarmLayer(
                    prewarmFullPlayer = prewarmFullPlayer && !shouldRenderFullPlayer,
                    fieldStates = playerFieldStates,
                    containerHeight = containerHeight,
                    targetSchemeState = targetSchemeState,
                    lyricsTargetSchemeState = lyricsTargetSchemeState,
                    coverGround = sheetThemeState.coverGround,
                    currentQueueSourceName = currentQueueSourceName,
                    carouselStyle = carouselStyle,
                    fullPlayerLoadingTweaks = fullPlayerLoadingTweaks,
                    playerViewModel = playerViewModel,
                    currentPositionProvider = positionToDisplayProvider,
                    isCastConnecting = isCastConnecting,
                    isFavoriteProvider = isFavoriteProvider,
                    onShowQueueClicked = sheetActionHandlers.openQueueSheet,
                    onQueueDragStart = sheetActionHandlers.beginQueueDrag,
                    onQueueDrag = sheetActionHandlers.dragQueueBy,
                    onQueueRelease = sheetActionHandlers.endQueueDrag
                )
            }

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                PredictiveBackHandler(enabled = isQueueVisible && !internalIsKeyboardVisible) { progressFlow ->
                    try {
                        progressFlow.collect { backEvent ->
                            queuePredictiveBackSwipeEdge = backEvent.swipeEdge
                            queuePredictiveBackProgress.snapTo(backEvent.progress)
                        }
                        scope.launch {
                            launch {
                                sheetActionHandlers.animateQueueSheet(false)
                            }
                            launch {
                                queuePredictiveBackProgress.animateTo(
                                    targetValue = 0f,
                                    animationSpec = tween(ANIMATION_DURATION_MS)
                                )
                                queuePredictiveBackSwipeEdge = null
                            }
                        }
                    } catch (_: kotlin.coroutines.cancellation.CancellationException) {
                        scope.launch {
                            queuePredictiveBackProgress.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(ANIMATION_DURATION_MS)
                            )
                            queuePredictiveBackSwipeEdge = null
                        }
                    }
                }
            } else {
                BackHandler(enabled = isQueueVisible && !internalIsKeyboardVisible) {
                    sheetActionHandlers.animateQueueSheet(false)
                }
            }

            val queuePredictiveBackSwipeEdgeState = rememberUpdatedState(queuePredictiveBackSwipeEdge)

            UnifiedPlayerQueueAndSongInfoHost(
                shouldRenderHost = shouldRenderQueueHost,
                keepQueueSheetWarm = currentSheetContentState == PlayerSheetState.EXPANDED &&
                    !internalIsKeyboardVisible,
                isQueueTelemetryActive = isQueueTelemetryActive,
                albumSchemeState = albumSchemeState,
                targetSchemeState = targetSchemeState,
                queueScrimAlphaState = queueScrimAlphaState,
                showQueueSheet = showQueueSheet,
                isQueueCollapsing = queueSheetState.isCollapsing,
                queueHiddenOffsetPx = queueHiddenOffsetPx,
                queueSheetOffset = queueSheetOffset,
                queueSheetHeightPx = queueSheetHeightPx,
                onQueueSheetHeightPxChange = onQueueSheetHeightPxChange,
                configurationResetKey = configuration,
                currentQueueSourceName = currentQueueSourceName,
                fieldStates = playerFieldStates,
                playerViewModel = playerViewModel,
                selectedSongForInfo = selectedSongForInfo,
                onSelectedSongForInfoChange = sheetActionHandlers.onSelectedSongForInfoChange,
                onAnimateQueueSheet = sheetActionHandlers.animateQueueSheet,
                onBeginQueueDrag = sheetActionHandlers.beginQueueDrag,
                onDragQueueBy = sheetActionHandlers.dragQueueBy,
                onEndQueueDrag = sheetActionHandlers.endQueueDrag,
                onLaunchSaveQueueOverlay = sheetActionHandlers.onLaunchSaveQueueOverlay,
                onNavigateToAlbum = sheetActionHandlers.onNavigateToAlbum,
                onNavigateToArtist = sheetActionHandlers.onNavigateToArtist,
                onNavigateToGenre = sheetActionHandlers.onNavigateToGenre,
                queuePredictiveBackProgress = queuePredictiveBackProgress,
                queuePredictiveBackSwipeEdge = queuePredictiveBackSwipeEdgeState,
                onOpenSongTap = sheetActionHandlers.onOpenSongTap,
                onOpenListenParty = sheetActionHandlers.onOpenListenParty
            )
        }
    }

    UnifiedPlayerCastLayer(
        showCastSheet = castSheetState.showCastSheet,
        internalIsKeyboardVisible = internalIsKeyboardVisible,
        albumSchemeState = albumSchemeState,
        playerViewModel = playerViewModel,
        onDismiss = castSheetState.dismissCastSheet,
        onExpansionChanged = castSheetState.onCastExpansionChanged
    )

    UnifiedPlayerSaveQueueLayer(
        pendingOverlay = pendingSaveQueueOverlay,
        onDismissOverlay = { sheetModalOverlayController.dismissSaveQueueOverlay() }
    )
}

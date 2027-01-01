package com.theveloper.pixelplay.presentation.components

import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerWindows
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberPlayerWindows
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import com.theveloper.pixelplay.data.preferences.FullPlayerLoadingTweaks
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.newlook.BarFold
import com.theveloper.pixelplay.presentation.components.newlook.MiniPlayer
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.player.FullPlayerContent
import com.theveloper.pixelplay.presentation.components.scoped.FullPlayerVisualState
import com.theveloper.pixelplay.presentation.components.scoped.PlayerSheetFieldStates
import com.theveloper.pixelplay.presentation.components.scoped.rememberFullPlayerRuntimePolicy
import com.theveloper.pixelplay.presentation.viewmodel.PlayerSheetState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel

/** How often the mini player's line re-reads the position while playing (about a pixel per step). */
private const val MINI_PROGRESS_SAMPLE_MS = 250L

/**
 * While paused: slow enough to cost nothing, quick enough that a seek made elsewhere (notification,
 * lock screen, Wear, a cast or Connect device) shows on the line. Same value, no new frame.
 */
private const val MINI_PROGRESS_PAUSED_SAMPLE_MS = 1_000L

@OptIn(UnstableApi::class)
@Composable
internal fun BoxScope.UnifiedPlayerMiniAndFullLayers(
    fieldStates: PlayerSheetFieldStates,
    /** What the mini player wears: the colours of the page under it. */
    barColors: PageColors,
    albumSchemeState: State<ColorScheme>,
    targetSchemeState: State<ColorScheme>,
    /** The calmer pair the lyrics keep; see `SheetThemeState`. */
    lyricsSchemeState: State<ColorScheme>,
    lyricsTargetSchemeState: State<ColorScheme>,
    coverGround: Boolean,
    isCastConnecting: Boolean,
    isPreparingPlayback: Boolean,
    playerContentExpansionFraction: Animatable<Float, AnimationVector1D>,
    bottomSheetOpenFractionState: State<Float>,
    /** How far a finger has pulled the queue up. */
    queuePullFractionState: State<Float>,
    fullPlayerVisualState: FullPlayerVisualState,
    containerHeight: Dp,
    currentQueueSourceName: String,
    currentSheetContentState: PlayerSheetState,
    carouselStyle: String,
    fullPlayerLoadingTweaks: FullPlayerLoadingTweaks,
    isSheetDragGestureActive: Boolean = false,
    playerViewModel: PlayerViewModel,
    currentPositionProvider: () -> Long,
    isFavoriteProvider: () -> Boolean,
    shouldRenderFullPlayer: Boolean = true,
    currentHorizontalPaddingStartPxProvider: () -> Float,
    currentHorizontalPaddingEndPxProvider: () -> Float,
    onShowQueueClicked: () -> Unit,
    onQueueDragStart: () -> Unit,
    onQueueDrag: (Float) -> Unit,
    onQueueRelease: (Float, Float) -> Unit,
    onShowCastClicked: () -> Unit,
    onOpenEqualizer: () -> Unit,
    windows: PlayerWindows,
    fold: BarFold? = null,
    /** True while something opaque covers the whole player; the player is then hidden. */
    isFullPlayerCoveredProvider: () -> Boolean = { false }
) {
    val currentSongNonNull = fieldStates.currentSong.value ?: return

    MiniPlayerLayer(
        song = currentSongNonNull,
        fieldStates = fieldStates,
        colors = barColors,
        isCastConnecting = isCastConnecting,
        isPreparingPlayback = isPreparingPlayback,
        expansion = playerContentExpansionFraction,
        startPx = currentHorizontalPaddingStartPxProvider,
        endPx = currentHorizontalPaddingEndPxProvider,
        playerViewModel = playerViewModel,
        fold = fold,
    )

    // A hidden player gets the target scheme instead of the animated one: it isn't on
    // screen, so nothing visible changes, and it doesn't recompose for every frame of the
    // colour fade. It switches to the animated scheme before it becomes visible (from 0.25 on).
    if (shouldRenderFullPlayer) {
        val isFullPlayerOnScreen = remember {
            derivedStateOf { playerContentExpansionFraction.value > 0.01f }
        }
        val fullPlayerScheme = remember(albumSchemeState, targetSchemeState) {
            { if (isFullPlayerOnScreen.value) albumSchemeState.value else targetSchemeState.value }
        }
        // The page itself fades with its cover, so it asks for the goal only.
        val fullPlayerTarget = remember(targetSchemeState) { { targetSchemeState.value } }
        val lyricsScheme = remember(lyricsSchemeState, lyricsTargetSchemeState) {
            { if (isFullPlayerOnScreen.value) lyricsSchemeState.value else lyricsTargetSchemeState.value }
        }
        ProvidePlayerScheme(scheme = fullPlayerScheme) {
            val fullPlayerZIndex by remember {
                derivedStateOf {
                    if (playerContentExpansionFraction.value >= 0.5f) 1f else 0f
                }
            }
            val fullPlayerOffset by remember {
                derivedStateOf {
                    if (playerContentExpansionFraction.value <= 0.01f) IntOffset(0, 10000)
                    else IntOffset.Zero
                }
            }
            val fullPlayerRuntimePolicy = rememberFullPlayerRuntimePolicy(
                currentSheetState = currentSheetContentState,
                expansionFraction = playerContentExpansionFraction,
                bottomSheetOpenFractionState = bottomSheetOpenFractionState,
                isCovered = remember(windows) { { windows.over.covered } }
            )

            // Scoped queue collection: only the FullPlayer subtree observes
            // the queue. Sibling MiniPlayer composable and the whole
            // UnifiedPlayerSheetV2 caller are insulated from queue churn.
            val currentPlaybackQueue by playerViewModel.queueFlow
                .collectAsStateWithLifecycle()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .requiredHeight(containerHeight)
                    .graphicsLayer {
                        // Read from FullPlayerVisualState lazy getters in the draw phase;
                        // these read Animatable.value internally → re-draw only, no recomposition.
                        alpha = if (isFullPlayerCoveredProvider()) 0f else fullPlayerVisualState.contentAlpha
                        translationY = fullPlayerVisualState.translationY
                        // Depth effect under a queue that is pulled up, read at draw time. What its button opens
                        // has an effect of its own (WindowsOver).
                        val fullPlayerScale = lerp(1f, 0.972f, queuePullFractionState.value)
                        scaleX = fullPlayerScale
                        scaleY = fullPlayerScale
                    }
                    .zIndex(fullPlayerZIndex)
                    .offset { fullPlayerOffset }
            ) {
                val expansionFractionProvider = remember(playerContentExpansionFraction) {
                    { playerContentExpansionFraction.value }
                }
                val onPlayPause = remember(playerViewModel) { playerViewModel::playPause }
                val onSeek = remember(playerViewModel) { playerViewModel::seekTo }
                val onNext = remember(playerViewModel) { playerViewModel::nextSong }
                val onPrevious = remember(playerViewModel) { playerViewModel::previousSong }
                val onCollapse = remember(playerViewModel) {
                    { playerViewModel.collapsePlayerSheet() }
                }
                val onShuffleToggle = remember(playerViewModel) {
                    { playerViewModel.toggleShuffle() }
                }
                val onRepeatToggle = remember(playerViewModel) { playerViewModel::cycleRepeatMode }
                val onFavoriteToggle = remember(playerViewModel) { playerViewModel::toggleFavorite }

                FullPlayerContent(
                    currentSong = currentSongNonNull,
                    currentPlaybackQueue = currentPlaybackQueue,
                    currentQueueSourceName = currentQueueSourceName,
                    currentMediaItemIndex = fieldStates.currentMediaItemIndex.value,
                    isShuffleEnabled = fieldStates.isShuffleEnabled.value,
                    repeatMode = fieldStates.repeatMode.value,
                    allowRealtimeUpdates = fullPlayerRuntimePolicy.allowRealtimeUpdates,
                    expansionFractionProvider = expansionFractionProvider,
                    currentSheetState = currentSheetContentState,
                    carouselStyle = carouselStyle,
                    loadingTweaks = fullPlayerLoadingTweaks,
                    isSheetDragGestureActive = isSheetDragGestureActive,
                    playerViewModel = playerViewModel,
                    currentPositionProvider = currentPositionProvider,
                    isPlayingProvider = fieldStates.isPlayingProvider,
                    playWhenReadyProvider = fieldStates.playWhenReadyProvider,
                    transportPlayingProvider = fieldStates.isTransportPlayingProvider,
                    totalDurationProvider = fieldStates.totalDurationProvider,
                    lyricsProvider = fieldStates.lyricsProvider,
                    isCastConnecting = isCastConnecting,
                    isFavoriteProvider = isFavoriteProvider,
                    onPlayPause = onPlayPause,
                    onSeek = onSeek,
                    onNext = onNext,
                    onPrevious = onPrevious,
                    onCollapse = onCollapse,
                    onShowQueueClicked = onShowQueueClicked,
                    onQueueDragStart = onQueueDragStart,
                    onQueueDrag = onQueueDrag,
                    onQueueRelease = onQueueRelease,
                    onShowCastClicked = onShowCastClicked,
                    onShuffleToggle = onShuffleToggle,
                    onRepeatToggle = onRepeatToggle,
                    onFavoriteToggle = onFavoriteToggle,
                    onOpenEqualizer = onOpenEqualizer,
                    windows = windows,
                    targetSchemeProvider = fullPlayerTarget,
                    lyricsSchemeProvider = lyricsScheme,
                    coverGround = coverGround
                )
            }
        }
    }
}

/**
 * The mini player in the card that grows into the player. It fades out over the first half of the way;
 * from then on the player lies over it. In a scope of its own: play and pause do not compose the player.
 */
@Composable
private fun BoxScope.MiniPlayerLayer(
    song: Song,
    fieldStates: PlayerSheetFieldStates,
    colors: PageColors,
    isCastConnecting: Boolean,
    isPreparingPlayback: Boolean,
    expansion: Animatable<Float, AnimationVector1D>,
    startPx: () -> Float,
    endPx: () -> Float,
    playerViewModel: PlayerViewModel,
    fold: BarFold?,
) {
    val isInFront by remember { derivedStateOf { expansion.value < 0.5f } }
    val isAlone by remember { derivedStateOf { expansion.value < 0.01f } }
    val isPlaying = fieldStates.isPlaying.value
    val connectDeviceName by playerViewModel.spotifyConnect.playingOnName.collectAsStateWithLifecycle()
    val progress = rememberMiniProgress(song, isAlone, isPlaying, fieldStates, playerViewModel)
    MiniPlayer(
        song = song,
        isPlaying = fieldStates.isTransportPlaying.value,
        isCastConnecting = isCastConnecting,
        isPreparingPlayback = isPreparingPlayback,
        onPlayPause = { playerViewModel.playPause() },
        onNext = { playerViewModel.nextSong() },
        colors = colors,
        progress = progress,
        canScroll = isAlone && isPlaying,
        remoteDeviceName = connectDeviceName,
        lineAlpha = { 1f - expansion.value * 16f },
        fold = fold,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .zIndex(if (isInFront) 1f else 0f)
            .graphicsLayer { alpha = (1f - expansion.value * 2f).coerceIn(0f, 1f) }
            // The page in the card is as wide as the screen as soon as the card grows
            // (playerCardPage); the mini player keeps to the card.
            .layout { measurable, constraints ->
                val grows = expansion.value > 0f
                val start = if (grows) startPx().toInt().coerceAtLeast(0) else 0
                val end = if (grows) endPx().toInt().coerceAtLeast(0) else 0
                val width = (constraints.maxWidth - start - end).coerceAtLeast(0)
                val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(start, 0) }
            },
    )
}

/**
 * How far the song is, 0 to 1: sampled a few times a second while the mini player is on screen and
 * playing, once a second while paused (an outside seek still shows), and not at all while the app is in
 * the background (the loop follows the lifecycle: a LaunchedEffect alone keeps delaying after onStop).
 * Written to one float that only the layer of the line reads: nothing is composed or drawn again for it,
 * and there is no frame loop.
 */
@Composable
private fun rememberMiniProgress(
    song: Song,
    isSeen: Boolean,
    isPlaying: Boolean,
    fieldStates: PlayerSheetFieldStates,
    playerViewModel: PlayerViewModel,
): () -> Float {
    val share = remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(isSeen, isPlaying, song.id, lifecycleOwner) {
        if (!isSeen) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val duration = fieldStates.totalDurationProvider().takeIf { it > 0L } ?: song.duration
                share.floatValue = if (duration > 0L) {
                    (playerViewModel.currentPositionForLyrics().toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                } else 0f
                delay(if (isPlaying) MINI_PROGRESS_SAMPLE_MS else MINI_PROGRESS_PAUSED_SAMPLE_MS)
            }
        }
    }
    return remember(share) { { share.floatValue } }
}

@OptIn(UnstableApi::class)
@Composable
internal fun UnifiedPlayerPrewarmLayer(
    prewarmFullPlayer: Boolean,
    fieldStates: PlayerSheetFieldStates,
    containerHeight: Dp,
    targetSchemeState: State<ColorScheme>,
    lyricsTargetSchemeState: State<ColorScheme>,
    coverGround: Boolean,
    currentQueueSourceName: String,
    carouselStyle: String,
    fullPlayerLoadingTweaks: FullPlayerLoadingTweaks,
    playerViewModel: PlayerViewModel,
    currentPositionProvider: () -> Long,
    isCastConnecting: Boolean,
    isFavoriteProvider: () -> Boolean,
    onShowQueueClicked: () -> Unit,
    onQueueDragStart: () -> Unit,
    onQueueDrag: (Float) -> Unit,
    onQueueRelease: (Float, Float) -> Unit
) {
    if (!prewarmFullPlayer) return
    val currentSong = fieldStates.currentSong.value ?: return
    // Scoped queue collection: the prewarmed FullPlayer owns its own
    // subscription, keeping the queue out of the outer sheet's state.
    val currentPlaybackQueue by playerViewModel.queueFlow
        .collectAsStateWithLifecycle()
    // Invisible (alpha 0): always the target scheme, never the per-frame fade.
    val prewarmScheme = remember(targetSchemeState) { { targetSchemeState.value } }
    val prewarmLyricsScheme = remember(lyricsTargetSchemeState) { { lyricsTargetSchemeState.value } }
    ProvidePlayerScheme(scheme = prewarmScheme) {
        Box(
            modifier = Modifier
                .height(containerHeight)
                .fillMaxWidth()
                .alpha(0f)
                .clipToBounds()
        ) {
            // Memoize closures the same way the main layer does to avoid creating
            // new lambda instances on every recomposition.
            val onPlayPause = remember(playerViewModel) { playerViewModel::playPause }
            val onSeek = remember(playerViewModel) { playerViewModel::seekTo }
            val onNext = remember(playerViewModel) { playerViewModel::nextSong }
            val onPrevious = remember(playerViewModel) { playerViewModel::previousSong }
            val onShuffleToggle = remember(playerViewModel) { { playerViewModel.toggleShuffle() } }
            val onRepeatToggle = remember(playerViewModel) { playerViewModel::cycleRepeatMode }
            val onFavoriteToggle = remember(playerViewModel) { playerViewModel::toggleFavorite }

            FullPlayerContent(
                currentSong = currentSong,
                currentPlaybackQueue = currentPlaybackQueue,
                currentQueueSourceName = currentQueueSourceName,
                currentMediaItemIndex = fieldStates.currentMediaItemIndex.value,
                isShuffleEnabled = fieldStates.isShuffleEnabled.value,
                repeatMode = fieldStates.repeatMode.value,
                allowRealtimeUpdates = false,
                expansionFractionProvider = { 1f },
                currentSheetState = PlayerSheetState.EXPANDED,
                carouselStyle = carouselStyle,
                loadingTweaks = fullPlayerLoadingTweaks,
                playerViewModel = playerViewModel,
                currentPositionProvider = currentPositionProvider,
                isPlayingProvider = fieldStates.isPlayingProvider,
                playWhenReadyProvider = fieldStates.playWhenReadyProvider,
                transportPlayingProvider = fieldStates.isTransportPlayingProvider,
                totalDurationProvider = fieldStates.totalDurationProvider,
                lyricsProvider = fieldStates.lyricsProvider,
                isCastConnecting = isCastConnecting,
                isFavoriteProvider = isFavoriteProvider,
                onShowQueueClicked = onShowQueueClicked,
                onQueueDragStart = onQueueDragStart,
                onQueueDrag = onQueueDrag,
                onQueueRelease = onQueueRelease,
                onPlayPause = onPlayPause,
                onSeek = onSeek,
                onNext = onNext,
                onPrevious = onPrevious,
                onCollapse = {},
                onShowCastClicked = {},
                onShuffleToggle = onShuffleToggle,
                onRepeatToggle = onRepeatToggle,
                onFavoriteToggle = onFavoriteToggle,
                onOpenEqualizer = {},
                // Its buttons are never on screen: nothing opens from here.
                windows = rememberPlayerWindows(),
                targetSchemeProvider = prewarmScheme,
                lyricsSchemeProvider = prewarmLyricsScheme,
                coverGround = coverGround,
                isPrewarm = true
            )
        }
    }
}

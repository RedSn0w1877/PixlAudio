package com.theveloper.pixelplay.presentation.components.player

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import com.theveloper.pixelplay.data.canvas.AnimatedCoversMode
import com.theveloper.pixelplay.data.canvas.CanvasShape
import com.theveloper.pixelplay.data.canvas.CanvasVideoCache
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AlbumArtQuality
import com.theveloper.pixelplay.presentation.components.OptimizedAlbumArt
import com.theveloper.pixelplay.presentation.components.motion.rememberMotionBlur
import com.theveloper.pixelplay.presentation.viewmodel.AnimatedCoverStateHolder
import com.theveloper.pixelplay.ui.theme.readReduceMotion
import com.theveloper.pixelplay.ui.theme.rememberPowerSaveMode
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The video fades in over the still once its first frame is drawn. */
private const val VIDEO_FADE_IN_MS = 450

/** A paused cover player is released after this long (collapsed player, lyrics open, backgrounded). */
private const val RELEASE_AFTER_MS = 15_000L

/** No first frame this long after the video was asked to play: Developer mode says so. */
private const val FIRST_FRAME_WATCHDOG_MS = 8_000L

/**
 * The portrait player's cover, full bleed ([PlayerFullBleed]): the still cover fills the whole
 * player (centre-cropped) and, on top of it, the song's animated cover when there is one and it may
 * play, cropped the same way. A sideways drag in progress ([dragOffsetPx]) moves it in its layer only.
 *
 * One image layer (Coil, `ContentScale.Crop`) and, once its first frame is drawn, the video layer
 * over it. Nothing else: the scrims are separate, fixed siblings ([PlayerFullBleedScrim]).
 *
 * Swipe motion blur (handoff/2026-12-03-library-motion.md, "Full player cover swipe"): sideways,
 * 0 below 900 dp/s, buckets up to 8 dp from 5000 dp/s, Android 13+ only, zero at rest, off with
 * Remove animations. It is set on this layer, so the still and the video blur together: the video
 * is a TextureView, which Compose draws into this layer's display list (unlike a SurfaceView).
 */
@Composable
internal fun PlayerFullBleedCover(
    song: Song,
    albumArtQuality: AlbumArtQuality,
    animatedCover: AnimatedCoverStateHolder?,
    videoActive: Boolean,
    dragOffsetPx: () -> Float,
    modifier: Modifier = Modifier,
) {
    // Screen-sized (at most 2048 px): the crispest cover the player can show, never more.
    val screenLongestPx = rememberScreenLongestPx()
    val targetSize = remember(albumArtQuality, screenLongestPx) { heroArtTargetSize(albumArtQuality, screenLongestPx) }
    // Reads the raw drag offset (its spring back included); the defaults are the cover's thresholds.
    val swipeBlur = rememberMotionBlur(horizontal = true, positionPx = dragOffsetPx)
    Box(
        modifier = modifier.graphicsLayer {
            val w = size.width
            val d = PlayerHeroMath.dragOffset(dragOffsetPx(), w)
            translationX = d
            alpha = if (w > 0f) 1f - (abs(d) / w) * 0.6f else 1f
            renderEffect = swipeBlur.effect()
            clip = true
        }
    ) {
        OptimizedAlbumArt(
            uri = song.albumArtUriString,
            title = song.title,
            modifier = Modifier.fillMaxSize(),
            targetSize = targetSize
        )
        if (animatedCover != null) {
            AnimatedCoverVideo(
                songId = song.id,
                holder = animatedCover,
                active = videoActive,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * A neutral dark scrim over the cover, for legibility only. [top] = the one under the header buttons
 * (opaque-ish at the top edge, clear at the bottom), else the one behind the song block (clear at
 * its top, [PlayerFullBleed.ScrimAlphas.title] at the title row, darkest at the bottom). The brush
 * is built once per size and theme; a frame draws one rect.
 */
@Composable
internal fun PlayerFullBleedScrim(top: Boolean, darkTheme: Boolean, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val alphas = PlayerFullBleed.scrimAlphas(darkTheme)
            val stops = if (top) {
                PlayerFullBleed.topScrimStops(alphas)
            } else {
                PlayerFullBleed.bottomScrimStops(size.height, PlayerFullBleed.BOTTOM_SCRIM_LEAD_DP * density, alphas)
            }
            val brush = Brush.verticalGradient(
                *Array(stops.size) { i -> stops[i].first to Color.Black.copy(alpha = stops[i].second) },
                startY = 0f,
                endY = size.height,
            )
            onDrawBehind { drawRect(brush, topLeft = Offset.Zero, size = size) }
        }
    )
}

/**
 * The muted, looping cover video for [songId], drawn over the still. It plays only while [active]
 * (player expanded and visible), the app is started (not backgrounded, screen on), the setting
 * isn't Off, and neither battery saver nor "remove animations" is on. It is invisible until its
 * first frame renders, then fades in; on any error it disappears and the still stays. Each reason
 * it doesn't play is reported to the holder, so Developer mode can name it.
 */
@OptIn(UnstableApi::class)
@Composable
private fun AnimatedCoverVideo(
    songId: String,
    holder: AnimatedCoverStateHolder,
    active: Boolean,
    modifier: Modifier,
) {
    val playable by holder.playable.collectAsStateWithLifecycle()
    val mode by holder.mode.collectAsStateWithLifecycle()
    val batterySaver by rememberPowerSaveMode()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val started = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    // Read again whenever the app comes back to the front (the setting can change meanwhile).
    val reduceMotion = remember(started) { readReduceMotion(context) }

    val environmentOk = mode != AnimatedCoversMode.OFF && !batterySaver && !reduceMotion
    val current = playable?.takeIf { it.songId == songId && it.mayStream }
    val shouldPlay = environmentOk && active && started && current != null

    // Developer mode: a found cover that this device won't play says why (only on a change).
    val deviceBlock = when {
        current == null -> null
        batterySaver -> AnimatedCoverStateHolder.DeviceBlock.BATTERY_SAVER
        reduceMotion -> AnimatedCoverStateHolder.DeviceBlock.REMOVE_ANIMATIONS
        else -> null
    }
    LaunchedEffect(songId, deviceBlock) { holder.onDeviceBlock(songId, deviceBlock) }

    var keepPlayer by remember { mutableStateOf(false) }
    LaunchedEffect(shouldPlay, environmentOk) {
        when {
            shouldPlay -> keepPlayer = true
            !environmentOk -> keepPlayer = false
            else -> {
                delay(RELEASE_AFTER_MS)
                keepPlayer = false
            }
        }
    }
    if (!keepPlayer) return

    CoverVideoSurface(
        songId = songId,
        variantUrl = current?.variantUrl,
        shape = current?.shape ?: CanvasShape.SQUARE,
        playing = shouldPlay,
        videoCache = holder.videoCache,
        holder = holder,
        modifier = modifier,
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun CoverVideoSurface(
    songId: String,
    variantUrl: String?,
    shape: CanvasShape,
    playing: Boolean,
    videoCache: CanvasVideoCache,
    holder: AnimatedCoverStateHolder,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val alpha = remember { Animatable(0f) }
    val player = remember {
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(HlsMediaSource.Factory(videoCache.dataSourceFactory))
            .setLoadControl(
                DefaultLoadControl.Builder()
                    // A short loop from cache or a small rendition: small buffers, quick start.
                    .setBufferDurationsMs(2_500, 10_000, 500, 1_000)
                    .build()
            )
            .setHandleAudioBecomingNoisy(false)
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
    }
    val latestSongId by rememberUpdatedState(songId)
    // The first frame of the current item: the watchdog below only fires without one.
    val firstFrameFor = remember { arrayOfNulls<String>(1) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrameFor[0] = latestSongId
                holder.onFirstFrame(latestSongId)
                scope.launch { alpha.animateTo(1f, tween(VIDEO_FADE_IN_MS)) }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) holder.onLooped(latestSongId)
            }

            override fun onPlayerError(error: PlaybackException) {
                scope.launch { alpha.snapTo(0f) }
                val code = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                val detail = if (code != null) "${error.errorCodeName} HTTP $code" else error.errorCodeName
                holder.onPlaybackError(latestSongId, sourceGone = code != null && code in 400..499, detail = detail)
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(variantUrl) {
        alpha.snapTo(0f)
        firstFrameFor[0] = null
        if (variantUrl == null) {
            player.stop()
            player.clearMediaItems()
        } else {
            player.setMediaItem(MediaItem.fromUri(variantUrl))
            player.prepare()
        }
    }
    LaunchedEffect(playing) { player.playWhenReady = playing }
    // Developer mode: asked to play, prepared, and still no picture after a while.
    LaunchedEffect(variantUrl, playing) {
        if (variantUrl == null || !playing) return@LaunchedEffect
        delay(FIRST_FRAME_WATCHDOG_MS)
        if (firstFrameFor[0] != latestSongId) holder.onNoFirstFrame(latestSongId, playerStateName(player.playbackState))
    }

    val aspect = shape.aspect
    AndroidView(
        factory = { ctx -> TextureView(ctx).also { player.setVideoTextureView(it) } },
        onRelease = { view -> player.clearVideoTextureView(view) },
        modifier = modifier
            // Aspect-fill, centred, like the still under it (a tall video on a phone loses a little
            // of each side). Measured once per size, never per frame.
            .layout { measurable, constraints ->
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                val fill = PlayerFullBleed.aspectFill(w, h, aspect)
                val placeable = measurable.measure(Constraints.fixed(fill.width, fill.height))
                layout(w, h) { placeable.place(fill.x, fill.y) }
            }
            .graphicsLayer { this.alpha = alpha.value }
    )
}

private fun playerStateName(state: Int): String = when (state) {
    Player.STATE_IDLE -> "idle"
    Player.STATE_BUFFERING -> "buffering"
    Player.STATE_READY -> "ready"
    Player.STATE_ENDED -> "ended"
    else -> state.toString()
}

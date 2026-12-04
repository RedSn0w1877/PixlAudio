package com.theveloper.pixelplay.presentation.components.player

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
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
import com.theveloper.pixelplay.presentation.components.LocalMaterialTheme
import com.theveloper.pixelplay.presentation.components.OptimizedAlbumArt
import com.theveloper.pixelplay.presentation.components.motion.rememberMotionBlur
import com.theveloper.pixelplay.presentation.viewmodel.AnimatedCoverStateHolder
import com.theveloper.pixelplay.ui.theme.readReduceMotion
import com.theveloper.pixelplay.ui.theme.rememberPowerSaveMode
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One shape instance for every card (no allocation per recomposition). */
private val CoverCardShape = RoundedCornerShape(PlayerCoverLayout.CORNER_DP.dp)

/** The video fades in over the still once its first frame is drawn. */
private const val VIDEO_FADE_IN_MS = 450

/** A paused cover player is released after this long (collapsed player, lyrics open, backgrounded). */
private const val RELEASE_AFTER_MS = 15_000L

/**
 * The portrait player's cover: a large rounded card ([PlayerCoverLayout]) showing the still cover
 * and, on top of it, the song's animated cover when there is one and it may play. A sideways drag
 * in progress ([dragOffsetPx]) moves the card in its layer only.
 *
 * Swipe motion blur (handoff/2026-12-03-library-motion.md, "Full player cover swipe"): sideways,
 * 0 below 900 dp/s, buckets up to 8 dp from 5000 dp/s, Android 13+ only, zero at rest, off with
 * Remove animations. It is set on the card's own layer, so the still and the video blur together
 * as one picture: the video is a TextureView, which Compose draws into this layer's display list
 * (unlike a SurfaceView), so the layer's RenderEffect covers it without touching any video frame.
 */
@Composable
internal fun PlayerCoverCard(
    song: Song,
    albumArtQuality: AlbumArtQuality,
    animatedCover: AnimatedCoverStateHolder?,
    videoActive: Boolean,
    dragOffsetPx: () -> Float,
    modifier: Modifier = Modifier,
) {
    val targetSize = remember(albumArtQuality) { heroArtTargetSize(albumArtQuality) }
    // Reads the raw drag offset (its spring back included); the defaults are the cover's thresholds.
    val swipeBlur = rememberMotionBlur(horizontal = true, positionPx = dragOffsetPx)
    Box(
        modifier = modifier
            .graphicsLayer {
                val w = size.width
                val d = PlayerHeroMath.dragOffset(dragOffsetPx(), w)
                translationX = d
                alpha = if (w > 0f) 1f - (abs(d) / w) * 0.6f else 1f
                renderEffect = swipeBlur.effect()
                shape = CoverCardShape
                clip = true
            }
            .background(LocalMaterialTheme.current.surfaceContainerHigh)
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
 * The muted, looping cover video for [songId], drawn over the still. It plays only while [active]
 * (player expanded and visible), the app is started (not backgrounded, screen on), the setting
 * isn't Off, and neither battery saver nor "remove animations" is on. It is invisible until its
 * first frame renders, then fades in; on any error it disappears and the still stays.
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
        onFirstFrame = holder::onFirstFrame,
        onLooped = holder::onLooped,
        onError = holder::onPlaybackError,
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
    onFirstFrame: (String) -> Unit,
    onLooped: (String) -> Unit,
    onError: (String, Boolean) -> Unit,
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
    val latestOnFirstFrame by rememberUpdatedState(onFirstFrame)
    val latestOnLooped by rememberUpdatedState(onLooped)
    val latestOnError by rememberUpdatedState(onError)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                latestOnFirstFrame(latestSongId)
                scope.launch { alpha.animateTo(1f, tween(VIDEO_FADE_IN_MS)) }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) latestOnLooped(latestSongId)
            }

            override fun onPlayerError(error: PlaybackException) {
                scope.launch { alpha.snapTo(0f) }
                val code = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                latestOnError(latestSongId, code != null && code in 400..499)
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
        if (variantUrl == null) {
            player.stop()
            player.clearMediaItems()
        } else {
            player.setMediaItem(MediaItem.fromUri(variantUrl))
            player.prepare()
        }
    }
    LaunchedEffect(playing) { player.playWhenReady = playing }

    val aspect = shape.aspect
    AndroidView(
        factory = { ctx -> TextureView(ctx).also { player.setVideoTextureView(it) } },
        onRelease = { view -> player.clearVideoTextureView(view) },
        modifier = modifier
            // Centre-crop: the video covers the square card (a tall 3:4 video loses its top and bottom eighths).
            .layout { measurable, constraints ->
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                val childW: Int
                val childH: Int
                if (aspect < 1f) {
                    childW = w
                    childH = (w / aspect).roundToInt().coerceAtLeast(h)
                } else {
                    childH = h
                    childW = (h * aspect).roundToInt().coerceAtLeast(w)
                }
                val placeable = measurable.measure(Constraints.fixed(childW, childH))
                layout(w, h) { placeable.place((w - childW) / 2, (h - childH) / 2) }
            }
            .graphicsLayer { this.alpha = alpha.value }
    )
}

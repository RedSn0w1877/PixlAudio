package com.theveloper.pixelplay.presentation.components.player

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The video fades in over the still once its first frame is drawn. */
private const val VIDEO_FADE_IN_MS = 450

/** A paused cover player is released after this long (collapsed player, lyrics open, backgrounded). */
private const val RELEASE_AFTER_MS = 15_000L

/** With the app off screen it goes almost at once: Android allows a hidden process far less memory. */
private const val RELEASE_HIDDEN_AFTER_MS = 500L

/** No first frame this long after the video was asked to play: Developer mode says so. */
private const val FIRST_FRAME_WATCHDOG_MS = 8_000L

/** A frame is grabbed for the continuation this long after the first one (past any fade from black). */
private const val FRAME_GRAB_DELAY_MS = 600L

/**
 * The portrait player's cover, extended ([PlayerFullBleed]): the still cover as a full-width square
 * at the top, its blurred continuation down to the bottom edge ([PlayerCoverContinuation]) and, on
 * top of both, the song's animated cover when there is one and it may play: the video full width
 * at its natural aspect, with its own continuation (from a frame of the video once one is grabbed,
 * the cover's until then). A sideways drag in progress ([dragOffsetPx]) moves it all in its layer only.
 *
 * Once the video layer is fully opaque the still layer under it is skipped (alpha 0 layer), so a
 * playing video costs the video, two textured rects and the scrims, no hidden overdraw.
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
    // Drawn at the screen width (at most 2048 px): the crispest cover the player can show, never more.
    val coverSidePx = rememberPlayerCoverSidePx()
    val targetSize = remember(albumArtQuality, coverSidePx) { heroArtTargetSize(albumArtQuality, coverSidePx) }
    // Reads the raw drag offset (its spring back included); the defaults are the cover's thresholds.
    val swipeBlur = rememberMotionBlur(horizontal = true, positionPx = dragOffsetPx)
    val coverBlur by rememberPlayerCoverBlur(song.albumArtUriString)
    val stillFade = rememberPlayerCoverBlurFade(coverBlur)
    // The video layer's opacity (0 until its first frame, then a 450 ms fade), read while drawing.
    val videoAlpha = remember { mutableFloatStateOf(0f) }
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
        PlayerExtendedCover(
            fade = stillFade,
            areaAspect = 1f,
            ramps = PlayerFullBleed.STILL,
            // Under an opaque video nothing of this layer shows: an alpha 0 layer isn't drawn at all.
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (videoAlpha.floatValue >= 1f) 0f else 1f },
        ) { pictureModifier ->
            OptimizedAlbumArt(
                uri = song.albumArtUriString,
                title = song.title,
                modifier = pictureModifier,
                targetSize = targetSize
            )
        }
        if (animatedCover != null) {
            AnimatedCoverVideo(
                songId = song.id,
                holder = animatedCover,
                active = videoActive,
                coverBlur = coverBlur,
                videoAlpha = videoAlpha,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * One layer of the extended cover: [picture] full width at the top at [areaAspect] (width / height),
 * and the blurred continuation ([PlayerCoverContinuation]) over the whole of this composable.
 */
@Composable
internal fun PlayerExtendedCover(
    fade: PlayerCoverBlurFade,
    areaAspect: Float,
    ramps: PlayerFullBleed.Continuation,
    modifier: Modifier = Modifier,
    picture: @Composable (Modifier) -> Unit,
) {
    Box(modifier = modifier) {
        picture(Modifier.fillMaxWidth().aspectRatio(areaAspect))
        PlayerCoverContinuation(
            fade = fade,
            areaAspect = areaAspect,
            ramps = ramps,
            modifier = Modifier.fillMaxSize(),
        )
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
 * first frame renders, then fades in ([videoAlpha]); on any error it disappears and the still stays.
 * Each reason it doesn't play is reported to the holder, so Developer mode can name it.
 */
@OptIn(UnstableApi::class)
@Composable
private fun AnimatedCoverVideo(
    songId: String,
    holder: AnimatedCoverStateHolder,
    active: Boolean,
    coverBlur: PlayerCoverBlur?,
    videoAlpha: MutableFloatState,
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
    LaunchedEffect(shouldPlay, environmentOk, started) {
        when {
            shouldPlay -> keepPlayer = true
            !environmentOk -> keepPlayer = false
            else -> {
                delay(if (started) RELEASE_AFTER_MS else RELEASE_HIDDEN_AFTER_MS)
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
        coverBlur = coverBlur,
        videoAlpha = videoAlpha,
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
    coverBlur: PlayerCoverBlur?,
    videoAlpha: MutableFloatState,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fadeJob = remember { arrayOfNulls<Job>(1) }
    fun hideVideo() {
        fadeJob[0]?.cancel()
        videoAlpha.floatValue = 0f
    }
    fun fadeInVideo() {
        fadeJob[0]?.cancel()
        fadeJob[0] = scope.launch {
            animate(videoAlpha.floatValue, 1f, animationSpec = tween(VIDEO_FADE_IN_MS)) { value, _ ->
                videoAlpha.floatValue = value
            }
        }
    }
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
    val textureView = remember { arrayOfNulls<TextureView>(1) }
    // The continuation under the video: blurred from a frame of it once grabbed, the cover's until then.
    // One state for the whole surface (the listener below outlives a song change); a grab only
    // counts for the song it was taken from.
    val grabbedBlur = remember { mutableStateOf<PlayerCoverBlur?>(null) }
    val frameKey = frameBlurKey(songId)
    val frameBlur = grabbedBlur.value?.takeIf { it.key == frameKey } ?: PlayerCoverBlurBaker.peek(frameKey)
    val videoFade = rememberPlayerCoverBlurFade(frameBlur ?: coverBlur)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                val id = latestSongId
                firstFrameFor[0] = id
                holder.onFirstFrame(id)
                fadeInVideo()
                // Once per song: one small frame grab (GPU read-back at 128 px), blurred off the main thread.
                if (PlayerCoverBlurBaker.peek(frameBlurKey(id)) == null) {
                    scope.launch {
                        delay(FRAME_GRAB_DELAY_MS)
                        val view = textureView[0] ?: return@launch
                        if (id != latestSongId) return@launch
                        val baked = grabFrameBlur(view, frameBlurKey(id))
                        if (baked != null && id == latestSongId) grabbedBlur.value = baked
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) holder.onLooped(latestSongId)
            }

            override fun onPlayerError(error: PlaybackException) {
                hideVideo()
                val code = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                val detail = if (code != null) "${error.errorCodeName} HTTP $code" else error.errorCodeName
                holder.onPlaybackError(latestSongId, sourceGone = code != null && code in 400..499, detail = detail)
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
            hideVideo()
        }
    }

    LaunchedEffect(variantUrl) {
        hideVideo()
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

    // Full width at its natural aspect (a tall video is W x 4W/3), the continuation below it; the
    // whole layer fades in over the still one.
    PlayerExtendedCover(
        fade = videoFade,
        areaAspect = shape.aspect,
        ramps = PlayerFullBleed.VIDEO,
        modifier = modifier.graphicsLayer { alpha = videoAlpha.floatValue },
    ) { pictureModifier ->
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).also {
                    textureView[0] = it
                    player.setVideoTextureView(it)
                }
            },
            onRelease = { view ->
                if (textureView[0] === view) textureView[0] = null
                player.clearVideoTextureView(view)
            },
            modifier = pictureModifier,
        )
    }
}

private fun frameBlurKey(songId: String): String = "canvas-frame:$songId"

/**
 * Reads the frame on screen at [PlayerFullBleed.BLUR_TEXELS]² (squashed to a square; the
 * continuation stretches it back over the video's area) and bakes its blurred copies.
 */
private suspend fun grabFrameBlur(view: TextureView, key: String): PlayerCoverBlur? {
    if (!view.isAvailable) return null
    val n = PlayerFullBleed.BLUR_TEXELS
    val frame = try {
        view.getBitmap(n, n)
    } catch (e: RuntimeException) {
        null
    } ?: return null
    val pixels = IntArray(n * n)
    try {
        frame.getPixels(pixels, 0, n, 0, 0, n, n)
    } finally {
        frame.recycle()
    }
    return PlayerCoverBlurBaker.bake(key, pixels, n)
}

private fun playerStateName(state: Int): String = when (state) {
    Player.STATE_IDLE -> "idle"
    Player.STATE_BUFFERING -> "buffering"
    Player.STATE_READY -> "ready"
    Player.STATE_ENDED -> "ended"
    else -> state.toString()
}

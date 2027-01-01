package com.theveloper.pixelplay.presentation.components.player

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.theveloper.pixelplay.presentation.viewmodel.AnimatedCoverStateHolder
import com.theveloper.pixelplay.ui.theme.readReduceMotion
import com.theveloper.pixelplay.ui.theme.rememberPowerSaveMode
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

/** A frame is grabbed for the blurred copy this long after the first one (past any fade from black). */
private const val FRAME_GRAB_DELAY_MS = 600L

/** Whose moving cover is on screen, and how much of it. One per player. */
@Stable
internal class PlayerVideoFade {
    private val opacity = mutableFloatStateOf(0f)
    private var songId by mutableStateOf<String?>(null)

    /** How visible the video of [songId] is. Read it while drawing. */
    fun of(songId: String): Float = if (songId == this.songId) opacity.floatValue else 0f

    internal val current: Float get() = opacity.floatValue

    internal fun set(songId: String, opacity: Float) {
        this.songId = songId
        this.opacity.floatValue = opacity
    }

    internal fun hide() {
        opacity.floatValue = 0f
    }
}

/**
 * Puts the video where it belongs: `picture` at its natural `aspect` (width / height), with `blur`,
 * a blurred frame of it once there is one.
 */
internal typealias PlayerVideoPlace =
    @Composable (aspect: Float, blur: PlayerCoverBlur?, picture: @Composable (Modifier) -> Unit) -> Unit

/**
 * The muted, looping cover video for [songId], drawn over the still. It plays only while [active]
 * (player expanded and visible), the app is started (not backgrounded, screen on), the setting
 * isn't Off, and neither battery saver nor "remove animations" is on. It is invisible until its
 * first frame renders, then fades in ([fade]); on any error it disappears and the still stays.
 * Each reason it doesn't play is reported to the holder, so Developer mode can name it.
 *
 * [leaving]: another song is coming in over it. The video plays on until it is out of sight, though
 * the holder may know the next song's cover already.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun AnimatedCoverVideo(
    songId: String,
    leaving: Boolean,
    holder: AnimatedCoverStateHolder,
    active: Boolean,
    fade: PlayerVideoFade,
    place: PlayerVideoPlace,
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
    val last = remember { arrayOfNulls<AnimatedCoverStateHolder.Playable>(1) }
    val current = if (leaving) {
        last[0]?.takeIf { it.songId == songId }
    } else {
        playable?.takeIf { it.songId == songId && it.mayStream }.also { last[0] = it }
    }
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
        fade = fade,
        place = place,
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
    fade: PlayerVideoFade,
    place: PlayerVideoPlace,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fadeJob = remember { arrayOfNulls<Job>(1) }
    fun hideVideo() {
        fadeJob[0]?.cancel()
        fade.hide()
    }
    fun fadeInVideo(id: String) {
        fadeJob[0]?.cancel()
        fadeJob[0] = scope.launch {
            animate(fade.current, 1f, animationSpec = tween(VIDEO_FADE_IN_MS)) { value, _ -> fade.set(id, value) }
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
    // The blurred copy it leaves through, from a frame of it. One state for the whole surface (the
    // listener below outlives a song change); a grab only counts for the song it was taken from.
    val grabbedBlur = remember { mutableStateOf<PlayerCoverBlur?>(null) }
    val frameKey = frameBlurKey(songId)
    val frameBlur = grabbedBlur.value?.takeIf { it.key == frameKey } ?: PlayerCoverBlurBaker.peek(frameKey)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                val id = latestSongId
                firstFrameFor[0] = id
                holder.onFirstFrame(id)
                fadeInVideo(id)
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

    val loadedUrl = remember { arrayOfNulls<String>(1) }
    LaunchedEffect(variantUrl) {
        hideVideo()
        firstFrameFor[0] = null
        loadedUrl[0] = variantUrl
        if (variantUrl == null) {
            player.stop()
            player.clearMediaItems()
        } else {
            player.setMediaItem(MediaItem.fromUri(variantUrl))
            player.prepare()
        }
    }
    // The next song has the same moving cover: it plays on, and comes in for the new song.
    LaunchedEffect(songId) {
        val shownFor = firstFrameFor[0] ?: return@LaunchedEffect
        if (shownFor == songId || variantUrl == null || variantUrl != loadedUrl[0]) return@LaunchedEffect
        firstFrameFor[0] = songId
        hideVideo()
        fadeInVideo(songId)
    }
    LaunchedEffect(playing) { player.playWhenReady = playing }
    // Developer mode: asked to play, prepared, and still no picture after a while.
    LaunchedEffect(variantUrl, playing) {
        if (variantUrl == null || !playing) return@LaunchedEffect
        delay(FIRST_FRAME_WATCHDOG_MS)
        if (firstFrameFor[0] != latestSongId) holder.onNoFirstFrame(latestSongId, playerStateName(player.playbackState))
    }

    // Full width at its natural aspect: a tall video is W x 4W/3.
    place(shape.aspect, frameBlur) { pictureModifier ->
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
 * Reads the frame on screen at [PlayerFullBleed.BLUR_TEXELS]² (squashed to a square; it is
 * stretched back over the video's area when drawn) and bakes its blurred copy.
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

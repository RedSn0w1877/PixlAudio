package com.theveloper.pixelplay.data.service.player

import android.app.ActivityManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioOffloadSupportProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.theveloper.pixelplay.data.spotiflac.AudioFileFacts
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.flac.FlacExtractor
import com.theveloper.pixelplay.data.diagnostics.PerformanceMetrics
import com.theveloper.pixelplay.data.diagnostics.StreamStartTimings
import com.theveloper.pixelplay.data.model.TransitionSettings
import com.theveloper.pixelplay.utils.envelope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

import androidx.core.net.toUri
import com.theveloper.pixelplay.data.diagnostics.AdvancedPerformanceDiagnostics

data class ActiveDecoderInfo(
    val name: String,
    val isHardware: Boolean
)

internal fun shouldResumeAfterTransientAudioFocusLoss(
    masterPlayWhenReady: Boolean,
    masterIsPlaying: Boolean,
    transitionRunning: Boolean,
    auxiliaryPlayWhenReady: Boolean,
    auxiliaryIsPlaying: Boolean
): Boolean {
    return masterPlayWhenReady ||
        masterIsPlaying ||
        (transitionRunning && (auxiliaryPlayWhenReady || auxiliaryIsPlaying))
}

/** URI schemes whose bytes arrive over the network, so playback needs the Wi-Fi lock as well as the CPU. */
private val NETWORK_WAKE_SCHEMES = setOf("http", "https", "spotify")

/**
 * ExoPlayer wake mode for a media item's URI scheme. A `spotify://` song is resolved at play time
 * to a YouTube stream read through the loopback proxy, so it is a network stream: with only
 * [C.WAKE_MODE_LOCAL] the Wi-Fi radio may power-save with the screen off and the buffer runs dry,
 * and while audio offload sleeps the renderer the CPU wake lock was dropped altogether.
 */
internal fun wakeModeForScheme(scheme: String?): Int {
    val normalized = scheme?.lowercase()
    return if (normalized != null && normalized in NETWORK_WAKE_SCHEMES) {
        C.WAKE_MODE_NETWORK
    } else {
        C.WAKE_MODE_LOCAL
    }
}

internal fun shouldDisableAudioOffloadByDefaultForDevice(
    manufacturer: String,
    brand: String,
    model: String,
    hardware: String,
    sdkInt: Int
): Boolean {
    val manufacturerName = manufacturer.trim().lowercase()
    val brandName = brand.trim().lowercase()
    val modelName = model.trim().lowercase()
    val hardwareName = hardware.trim().lowercase()

    val isXiaomiFamilyDevice = manufacturerName == "xiaomi" ||
        brandName == "xiaomi" ||
        brandName == "redmi" ||
        brandName == "poco"
    if (isXiaomiFamilyDevice && sdkInt >= 36) return true

    // Google Pixel devices on SDK 37+ (Android 16 QPR / 17 preview) exhibit an audio
    // offload HAL bug where the Opus position counter jumps ~49 seconds at a time,
    // causing audible skips and incorrect position restoration on player rebuild.
    val isGooglePixelDevice = manufacturerName == "google" || brandName == "google"
    if (isGooglePixelDevice && sdkInt >= 37) return true

    val isLavaDevice =
        manufacturerName == "lava" ||
            brandName == "lava"
    val looksLikeMtkHardware =
        hardwareName.startsWith("mt") ||
            hardwareName.contains("mediatek") ||
            hardwareName.contains("mtk")
    val isReportedLxxFamily = modelName.startsWith("lxx") && isLavaDevice
    val isMtkLavaVariant = isLavaDevice && looksLikeMtkHardware

    return sdkInt >= 35 && (isReportedLxxFamily || isMtkLavaVariant)
}

internal fun shouldTriggerAudioOffloadStallFallback(
    audioOffloadEnabled: Boolean,
    transitionRunning: Boolean,
    isCurrentMasterPlayer: Boolean,
    mediaIdMatches: Boolean,
    playbackState: Int,
    isPlaying: Boolean,
    playWhenReady: Boolean,
    playbackSuppressionReason: Int
): Boolean {
    return audioOffloadEnabled &&
        !transitionRunning &&
        isCurrentMasterPlayer &&
        mediaIdMatches &&
        playWhenReady &&
        !isPlaying &&
        playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
        playbackState != Player.STATE_IDLE &&
        playbackState != Player.STATE_ENDED
}

/**
 * Decides whether an early STATE_BUFFERING (within ~500ms of audio playing) should be read
 * as a HAL offload reset and trigger disabling offload for the session.
 *
 * The buffering is NOT treated as a HAL reset when it is explained by a recent user seek
 * ([isPostSeekBuffering]) or by a just-finished crossfade ([isPostTransitionBuffering]) —
 * in those cases the buffering is expected, and disabling offload would needlessly drop the
 * battery saving and rebuild the player (an audible glitch).
 */
internal fun shouldDisableAudioOffloadOnEarlyBuffering(
    audioOffloadEnabled: Boolean,
    transitionRunning: Boolean,
    lastPlayingAtMs: Long,
    timeSincePlayingMs: Long,
    isPostSeekBuffering: Boolean,
    isPostTransitionBuffering: Boolean,
    isPostMediaItemTransition: Boolean
): Boolean {
    return audioOffloadEnabled &&
        !transitionRunning &&
        lastPlayingAtMs > 0L &&
        timeSincePlayingMs < 500L &&
        !isPostSeekBuffering &&
        !isPostTransitionBuffering &&
        !isPostMediaItemTransition
}

/**
 * ExoPlayer [DefaultLoadControl] buffer durations (ms) for a build of the player.
 *
 * [bufferForPlaybackMs] applies to streams (anything whose MediaItem URI is not a local
 * scheme, so `spotify://` songs, cached or not); [localBufferForPlaybackMs] to local files.
 */
internal data class LoadControlBufferProfile(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val localBufferForPlaybackMs: Int = bufferForPlaybackMs
)

/**
 * Picks the buffer profile for the player. On memory-constrained devices the maximum
 * prefetch depth is reduced to cap peak RAM — with time-based buffering the buffered RAM is
 * bitrate × seconds, so a 60 s window on a hi-res lossless track (plus a second buffered
 * player during a crossfade) can be tens of MB. Shrinking the *time* window (not switching
 * to a byte threshold) keeps start latency and cross-format uniformity identical to the
 * normal profile; only how far ahead we prefetch changes, which is free for local files and
 * still ample for remote streams. Normal-RAM devices are unchanged.
 */
internal fun loadControlBufferProfileFor(isLowRamDevice: Boolean): LoadControlBufferProfile {
    // Streams start after 1 s of audio, Media3's own default since 1.5.0
    // (DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS): waiting for 2.5 s of a streamed song
    // only delayed its first sound. Local files keep 2.5 s, which costs nothing there. A
    // rebuffer still waits for 5 s, so a slow link doesn't stutter on and off.
    return if (isLowRamDevice) {
        LoadControlBufferProfile(
            minBufferMs = 15_000,
            maxBufferMs = 30_000,
            bufferForPlaybackMs = 1_000,
            bufferForPlaybackAfterRebufferMs = 5_000,
            localBufferForPlaybackMs = 2_500
        )
    } else {
        LoadControlBufferProfile(
            minBufferMs = 30_000,
            maxBufferMs = 60_000,
            bufferForPlaybackMs = 1_000,
            bufferForPlaybackAfterRebufferMs = 5_000,
            localBufferForPlaybackMs = 2_500
        )
    }
}

/**
 * [DualPlayerEngine.resolveMediaItem]'s rule: an item resolved ahead of its player (the crossfade player, a restored
 * queue, the watch) gets its stream's URI baked in ([streamUri]: the complete local copy or the loopback proxy), but
 * never a Spatial audio render's ([startsOnRender], cloud-audio-spec §6.3).
 *
 * A baked render outlived the decision it came from: the queue snapshot persisted it, so after a restart it played as
 * a plain file (spatialized a second time, or spatial with Spatial audio off, with no status or request) and failed
 * once the render was removed; within a run a repeat or a previous replayed it whatever the settings were by then.
 * Left `spotify://`, the item's data source decides at its first open and records the render for the stage.
 */
internal suspend fun withBakedStream(
    mediaItem: MediaItem,
    uri: Uri,
    startsOnRender: suspend () -> Boolean,
    streamUri: suspend () -> Uri,
): MediaItem {
    if (startsOnRender()) return mediaItem
    val resolved = streamUri()
    return if (resolved == uri) mediaItem else mediaItem.buildUpon().setUri(resolved).build()
}

/**
 * Manages two ExoPlayer instances (A and B) to enable seamless transitions.
 *
 * Player A is the designated "master" player. During a crossfade the MediaSession can
 * expose Player B early for UI continuity, while Player A remains alive to fade out.
 * Player B is the auxiliary player used to pre-buffer and fade in the next track.
 * After a transition, Player A adopts the state of Player B, ensuring continuity.
 */
@OptIn(UnstableApi::class)
@Singleton
class DualPlayerEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val spotifyStreamProxy: com.theveloper.pixelplay.data.spotify.SpotifyStreamProxy,
    private val audioCacheManager: com.theveloper.pixelplay.data.cache.AudioCacheManager,
    private val losslessStreamCache: com.theveloper.pixelplay.data.cache.LosslessStreamCache,
    private val musicHaptics: com.theveloper.pixelplay.data.haptics.MusicHapticsEngine,
    // Spatial audio (cloud-audio-spec §6.3, §7): the on-device stage in every sink, and the render a song starts on.
    private val spatialStage: com.theveloper.pixelplay.data.spatial.playback.SpatialStage,
    private val spatialStartResolver: javax.inject.Provider<com.theveloper.pixelplay.data.spatial.playback.SpatialStartResolver>,
) {
    private companion object {
        private const val AUDIO_OFFLOAD_STALL_FALLBACK_MS = 4_000L
        // Grace window after a crossfade/transition during which the STATE_BUFFERING
        // "HAL offload reset" heuristic is suppressed. Right after the player swap the new
        // master (the former auxiliary) has just started, so a brief buffering blip there
        // must NOT be mistaken for a HAL underflow — doing so would disable audio offload
        // for the whole session (losing the battery saving) and rebuild the player (an
        // audible glitch right after the fade). This keeps offload enabled across crossfades.
        private const val POST_TRANSITION_OFFLOAD_GUARD_MS = 2_000L
        private const val MAX_AUXILIARY_TIMELINE_ITEMS = 200
        private val LOCAL_MEDIA_SCHEMES = setOf("content", "file", "android.resource")
        private val REMOTE_MEDIA_SCHEMES = setOf("http", "https")
        // Subconjunto de REMOTE_MEDIA_SCHEMES: esquemas que necesitan resolverse por proxy.
        // http/https se reproducen directos y no pasan por resolveCloudUri.
        private val CLOUD_PROXY_SCHEMES = setOf("spotify")

        // Margen para resolver un stream desde el hilo de carga: consultar YouTube,
        // comprobar el enlace y levantar el proxy si aún no estaba en marcha.
        private const val CLOUD_RESOLVE_TIMEOUT_MS = 25_000L

        // How long a song may buffer on its lossless source before YouTube takes over. The source must have had
        // STREAM_STALL_MIN_AGE_MS of that for itself: a slow lookup is not its host's fault.
        private const val STREAM_STALL_MS = 12_000L
        private const val STREAM_STALL_MIN_AGE_MS = 8_000L
        private const val STREAM_STALL_RECHECK_MS = 2_000L
        // Media3 tells of a song's old failure in the same moment it moves on to that song.
        private const val FAILED_AHEAD_MS = 1_000L
        // Longer than any lookup with all its fallbacks.
        private const val STUCK_BUFFERING_MS = 30_000
        // SpotifyStreamProxy's route prefix as seen in the resolved loopback URL.
        private const val PROXY_SPOTIFY_PATH = "/spotify/"
        // How much of the next item the master preloads: 10 s of audio. ProgressiveMediaPeriod
        // checks whether to keep loading only every 1 MiB, so expect up to about 1 MiB per
        // prepared song in practice (the stream-start lines show it as "preload: yes (N KiB)").
        private const val NEXT_ITEM_PRELOAD_US = 10_000_000L
    }

    data class TransitionTarget(
        val mediaItem: MediaItem,
        val absoluteIndex: Int,
        val queueSize: Int
    )

    private var scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    var hiFiModeEnabled: Boolean = true
        private set
    // TAIS Engine 2 DSP fallback — read by every MidSideVocalProcessor instance on the audio
    // thread, so this must stay a plain @Volatile field rather than a StateFlow/Compose state.
    @Volatile
    private var vocalAttenuation: Float = 0f
    private var audioOffloadEnabled = !shouldDisableAudioOffloadByDefault()
    private var transitionJob: Job? = null
    private var bufferingFallbackJob: Job? = null
    private var transitionRunning = false
    private var preResolutionJob: Job? = null
    private var queueSnapshot: List<MediaItem> = emptyList()
    private var activeWindowStartIndex = 0
    private var activePlayerUsesWindowedQueue = false
    private var preparedWindowStartIndex = 0
    private var preparedPlayerUsesWindowedQueue = false

    private lateinit var playerA: ExoPlayer
    private var playerB: ExoPlayer? = null

    private val onPlayerSwappedListeners = mutableListOf<(Player) -> Unit>()
    private val onTransitionDisplayPlayerListeners = mutableListOf<(Player) -> Unit>()
    private val onTransitionFinishedListeners = mutableListOf<() -> Unit>()

    private var onPlayerAboutToBeReleasedListener: ((Player) -> Unit)? = null

    fun setOnPlayerAboutToBeReleasedListener(listener: (Player) -> Unit) {
        onPlayerAboutToBeReleasedListener = listener
    }
    
    // Active Audio Session ID Flow
    private val _activeAudioSessionId = MutableStateFlow(0)
    val activeAudioSessionId: StateFlow<Int> = _activeAudioSessionId.asStateFlow()

    private val _activeDecoderInfo = MutableStateFlow<ActiveDecoderInfo?>(null)
    val activeDecoderInfo: StateFlow<ActiveDecoderInfo?> = _activeDecoderInfo.asStateFlow()

    private val _activeAudioFormat = MutableStateFlow<AudioFormatSnapshot?>(null)
    val activeAudioFormat: StateFlow<AudioFormatSnapshot?> = _activeAudioFormat.asStateFlow()

    private val _preferredUsbDacName = MutableStateFlow<String?>(null)
    val preferredUsbDacName: StateFlow<String?> = _preferredUsbDacName.asStateFlow()

    /**
     * True while the active track is native Dolby Atmos (`audio/eac3-joc` or `audio/ac4`) and the
     * device exposes a hardware/vendor Atmos decoder. When active, custom stereo HRTF/spatial DSP
     * and surround downmix are bypassed so Media3's built-in Atmos renderer plays unmodified.
     */
    @Volatile
    private var nativeDolbyAtmosActive: Boolean = false
    private val _nativeDolbyAtmosActive = MutableStateFlow(false)
    val nativeDolbyAtmosActiveFlow: StateFlow<Boolean> = _nativeDolbyAtmosActive.asStateFlow()
    private val hardwareAtmosDecoderCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private var usbAudioDeviceCallback: AudioDeviceCallback? = null

    // Audio Focus Management
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var isFocusLossPause = false
    private var lastPlayWhenReadyAtMs: Long = 0L
    private var lastPlayingAtMs: Long = 0L
    // Used to distinguish a STATE_BUFFERING caused by a user seek from a real HAL offload
    // reset (where audio underflows mid-playback). Without this, seeking shortly after
    // playback starts re-enters BUFFERING within the HAL-reset window and triggers a full
    // player rebuild, which leaves the MediaSession briefly pointing at the released player
    // and silently drops any subsequent seeks.
    private var lastSeekAtMs: Long = 0L
    // Used to distinguish a STATE_BUFFERING caused by a song transition from a real HAL offload reset.
    private var lastMediaItemTransitionAtMs: Long = 0L
    // Diagnostics: timestamp when the master player entered STATE_BUFFERING, used to
    // measure buffering->ready (playback prepare) durations for the performance report.
    private var bufferingStartedAtMs: Long = 0L
    // Diagnostics: timestamp when the most recent crossfade/transition started.
    private var transitionStartedAtMs: Long = 0L
    // Timestamp when the most recent crossfade/transition finished. Used to give the new
    // master a grace window before the HAL-offload-reset heuristic can fire, so a crossfade
    // can never spuriously disable audio offload (battery) or trigger a player rebuild.
    private var lastTransitionFinishedAtMs: Long = 0L

    /**
     * Whether ExoPlayer audio offload is currently enabled for this session. Exposed
     * read-only for the diagnostic performance report. Offload is disabled at runtime
     * when a HAL stall/reset is detected (see [disableAudioOffloadForSession]).
     */
    val isAudioOffloadEnabled: Boolean
        get() = audioOffloadEnabled

    /** Lightweight, allocation-cheap snapshot of the live audio format, for diagnostics and the Now Playing badge. */
    data class AudioFormatSnapshot(
        val sampleMimeType: String?,
        val sampleRate: Int,
        val channelCount: Int,
        val pcmEncoding: Int,
        val bitrate: Int,
        val mediaId: String? = null,
        val bitDepth: Int? = null,
    )

    /** Returns the current master-player audio format, or null when nothing is decoding. */
    fun currentAudioFormatSnapshot(): AudioFormatSnapshot? {
        if (!::playerA.isInitialized) return null
        val format = playerA.audioFormat ?: return null
        return buildAudioFormatSnapshot(format, playerA.currentMediaItem?.mediaId)
    }

    /** Sniffed/broker FLAC facts for a streamed `spotify://` item, if any. */
    fun activeStreamFactsForMedia(mediaItem: MediaItem?): AudioFileFacts? {
        val uri = mediaItem?.localConfiguration?.uri ?: return null
        val id = spotifyIdOf(uri) ?: proxySpotifyIdOf(uri) ?: return null
        return spotifyStreamProxy.activeStreamFactsFor(id)
    }

    private fun buildAudioFormatSnapshot(format: Format, mediaId: String?): AudioFormatSnapshot {
        fun Int.orZero() = if (this == Format.NO_VALUE) 0 else this
        val flacFacts = format.initializationData.firstNotNullOfOrNull { AudioFileFacts.parseFlacStreamInfo(it) }
        val bitrate = when {
            format.averageBitrate != Format.NO_VALUE -> format.averageBitrate
            format.peakBitrate != Format.NO_VALUE -> format.peakBitrate
            format.bitrate != Format.NO_VALUE -> format.bitrate
            else -> 0
        }
        val sampleRate = flacFacts?.sampleRateHz ?: format.sampleRate.orZero()
        val channelCount = flacFacts?.channels ?: format.channelCount.orZero()
        val bitDepth = flacFacts?.bitDepth ?: extractBitDepthFromPcmEncoding(format.pcmEncoding)
        return AudioFormatSnapshot(
            sampleMimeType = format.sampleMimeType ?: format.containerMimeType,
            sampleRate = sampleRate,
            channelCount = channelCount,
            pcmEncoding = format.pcmEncoding.orZero(),
            bitrate = bitrate,
            mediaId = mediaId,
            bitDepth = bitDepth,
        )
    }

    private fun extractBitDepthFromPcmEncoding(pcmEncoding: Int): Int? = when (pcmEncoding) {
        C.ENCODING_PCM_8BIT -> 8
        C.ENCODING_PCM_16BIT -> 16
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
        else -> null
    }

    /**
     * Set by MusicService once ReplayGain for the incoming track is known.
     * The crossfade loop reads this at the end instead of hard-coding 1f,
     * so the incoming track reaches its correct RG volume without a jump.
     * Reset to null after each transition.
     */
    var incomingTrackReplayGainVolume: Float? = null

    /**
     * Brings the music down while the host of Endless Listening speaks (see [HostDuck]). Whoever is about to read or write the master
     * volume aborts it first: a transition, [cancelNext], a rebuilt player, a focus loss, [release].
     */
    val hostDuck = HostDuck(scope = { scope }, player = { masterPlayerIfAlive })

    /** Set by the service: true while Sing's instrumental or a Spatial audio render owns the master volume (the host must not touch it then). */
    var hostDuckBlocked: () -> Boolean = { false }

    /**
     * True when the host may duck the music right now: playing, no transition, focus held, nobody else owning the volume, no duck running.
     * A moment later this can change; [HostDuck] lets go when it does.
     */
    fun canDuckForHost(): Boolean =
        !isReleased && ::playerA.isInitialized && !transitionRunning && !isFocusLossPause && !hostDuck.isActive &&
            playerA.isPlaying && !hostDuckBlocked()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) hostDuck.abort("focus")
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                Timber.tag("TransitionDebug").d("AudioFocus LOSS. Pausing.")
                isFocusLossPause = false
                playerA.playWhenReady = false
                playerB?.playWhenReady = false
                abandonAudioFocus()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                Timber.tag("TransitionDebug").d("AudioFocus LOSS_TRANSIENT. Pausing.")
                val auxiliaryPlayer = playerB
                isFocusLossPause = shouldResumeAfterTransientAudioFocusLoss(
                    masterPlayWhenReady = playerA.playWhenReady,
                    masterIsPlaying = playerA.isPlaying,
                    transitionRunning = transitionRunning,
                    auxiliaryPlayWhenReady = auxiliaryPlayer?.playWhenReady == true,
                    auxiliaryIsPlaying = auxiliaryPlayer?.isPlaying == true
                )
                playerA.playWhenReady = false
                auxiliaryPlayer?.playWhenReady = false
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                Timber.tag("TransitionDebug").d("AudioFocus GAIN. Resuming if paused by loss.")
                if (isFocusLossPause) {
                    isFocusLossPause = false
                    playerA.playWhenReady = true
                    if (transitionRunning) playerB?.playWhenReady = true
                }
            }
        }
    }

    // Listener to attach to the active master player (playerA)
    private val masterPlayerListener = object : Player.Listener, AnalyticsListener, ExoPlayer.AudioOffloadListener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                lastPlayWhenReadyAtMs = SystemClock.elapsedRealtime()
                StreamStartTimings.playRequested()
                requestAudioFocus()
                scheduleAudioOffloadFallbackIfNeeded(playerA)
            }
            watchForStall()
            if (!playWhenReady) {
                cancelAudioOffloadFallback()
                // Keep focus across user pauses so a quick resume doesn't have to re-acquire it.
                // Focus is abandoned explicitly on AUDIOFOCUS_LOSS and on release(); anything in
                // between (user pause/play) keeps the request alive to avoid contention races
                // that occasionally caused press-play to auto-pause after a short wait.
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                lastPlayingAtMs = SystemClock.elapsedRealtime()
                cancelAudioOffloadFallback()
                StreamStartTimings.playing()
                playerA.currentMediaItem?.localConfiguration?.uri
                    ?.let { spotifyIdOf(it) ?: proxySpotifyIdOf(it) }
                    ?.let(spotifyStreamProxy::onSongPlays)
            }
        }

        override fun onLoadError(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
            mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
            error: java.io.IOException,
            wasCanceled: Boolean
        ) {
            if (wasCanceled) return
            // Media3 retries in silence. The host and the kind of failure are all that is kept: addresses are signed.
            val causes = generateSequence<Throwable>(error) { it.cause }.take(4).joinToString(" < ") { it.javaClass.simpleName }
            val status = (error as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
            com.theveloper.pixelplay.data.diagnostics.DiagnosticsLog.event(
                "Stream",
                "load failed at ${loadEventInfo.uri.host ?: loadEventInfo.uri.scheme} after ${loadEventInfo.loadDurationMs}ms: " +
                    causes + (status?.let { " (HTTP $it)" } ?: "")
            )
        }

        /**
         * Fires when ExoPlayer believes the audio HAL is producing output via
         * offload and the renderer thread can stop polling — at that point the
         * CPU genuinely doesn't need a wake lock to keep playing audio. When
         * [sleepingForOffload] flips back to false (track change, format
         * mismatch, fallback path), restore [C.WAKE_MODE_LOCAL] so the
         * non-offload PCM path keeps the CPU awake correctly.
         *
         * Battery: this is what actually lets the SoC race-to-sleep during
         * music playback. The static [C.WAKE_MODE_LOCAL] we set at build time
         * is the safe default; this callback is the dynamic optimisation.
         */
        @Suppress("UnsafeOptInUsageError")
        override fun onSleepingForOffloadChanged(sleepingForOffload: Boolean) {
            if (!::playerA.isInitialized) return
            // Only override the wake mode for local media. Remote schemes need
            // C.WAKE_MODE_NETWORK to keep the wifi lock; we never want to drop
            // that to NONE.
            val baseMode = wakeModeFor(playerA.currentMediaItem)
            val desiredMode = if (sleepingForOffload && baseMode == C.WAKE_MODE_LOCAL) {
                C.WAKE_MODE_NONE
            } else {
                baseMode
            }
            if (currentWakeMode == desiredMode) return

            try {
                playerA.setWakeMode(desiredMode)
                playerB?.setWakeMode(desiredMode)
                currentWakeMode = desiredMode
                Timber.tag("DualPlayerEngine").d(
                    "Wake mode -> %d (sleepingForOffload=%b)",
                    desiredMode,
                    sleepingForOffload
                )
            } catch (e: Exception) {
                Timber.tag("DualPlayerEngine").w(e, "Failed to apply offload-aware wake mode")
            }
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            val isHardware = AudioDecoderPolicy.isLikelyHardwareDecoder(decoderName)
            _activeDecoderInfo.value = ActiveDecoderInfo(decoderName, isHardware)
            PerformanceMetrics.recordTiming(
                PerformanceMetrics.Timings.AUDIO_DECODER_INIT,
                initializationDurationMs
            )
            AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
                name = "audio_decoder_initialized"
            ) {
                mapOf(
                    "decoderName" to decoderName,
                    "isHardware" to isHardware.toString(),
                    "initializationDurationMs" to initializationDurationMs.toString()
                )
            }
            Timber.tag("DualPlayerEngine").d("Audio decoder initialized: %s (Hardware: %b)", decoderName, isHardware)
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
        ) {
            val mediaId = if (::playerA.isInitialized) playerA.currentMediaItem?.mediaId else null
            _activeAudioFormat.value = buildAudioFormatSnapshot(format, mediaId)
            updateNativeDolbyAtmosRouting(
                mimeType = format.sampleMimeType ?: format.containerMimeType,
                codecs = format.codecs,
                reason = "onAudioInputFormatChanged",
            )
            // Record the live format (channels, sample rate, bit depth) as the report's
            // source of multichannel / bit-depth data — these aren't stored in the library DB.
            PerformanceMetrics.recordPlaybackFormat(
                channelCount = if (format.channelCount == Format.NO_VALUE) 0 else format.channelCount,
                sampleRate = if (format.sampleRate == Format.NO_VALUE) 0 else format.sampleRate,
                pcmEncoding = if (format.pcmEncoding == Format.NO_VALUE) 0 else format.pcmEncoding
            )
            AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
                name = "audio_format_changed"
            ) {
                mapOf(
                    "mime" to (format.sampleMimeType ?: "unknown"),
                    "sampleRate" to format.sampleRate.toString(),
                    "channels" to format.channelCount.toString(),
                    "pcmEncoding" to format.pcmEncoding.toString(),
                    "bitrate" to format.bitrate.toString()
                )
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (audioSessionId != 0 && _activeAudioSessionId.value != audioSessionId) {
                _activeAudioSessionId.value = audioSessionId
                AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                    type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
                    name = "audio_session_changed"
                ) {
                    mapOf("audioSessionId" to audioSessionId.toString())
                }
                Timber.tag("TransitionDebug").d("Master audio session changed: %d", audioSessionId)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            lastMediaItemTransitionAtMs = SystemClock.elapsedRealtime()
            val liveAudioFormat = if (::playerA.isInitialized) playerA.audioFormat else null
            _activeAudioFormat.value = liveAudioFormat?.let { buildAudioFormatSnapshot(it, mediaItem?.mediaId) }
            val transitionUri = mediaItem?.localConfiguration?.uri
            val transitionSpotifyId = transitionUri?.let { spotifyIdOf(it) ?: proxySpotifyIdOf(it) }
            val resolvedCodec = transitionSpotifyId?.let { spotifyStreamProxy.activeStreamCodecFor(it) }
            updateNativeDolbyAtmosRouting(
                mimeType = liveAudioFormat?.sampleMimeType
                    ?: resolvedCodec?.first
                    ?: mediaItem?.localConfiguration?.mimeType,
                codecs = liveAudioFormat?.codecs ?: resolvedCodec?.second,
                reason = "onMediaItemTransition",
            )
            cancelAudioOffloadFallback()
            AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
                name = "media_item_transition",
                elapsedRealtimeMs = lastMediaItemTransitionAtMs
            ) {
                mapOf(
                    "reason" to reason.toString(),
                    "scheme" to (mediaItem?.localConfiguration?.uri?.scheme ?: "unknown")
                )
            }
            
            // R12: time this start when the song is streamed. A seamless hand-over (gapless,
            // or a preloaded item that is already audible) finishes the start right away.
            val streamedId = mediaItem?.localConfiguration?.uri
                ?.takeIf { it.scheme in CLOUD_PROXY_SCHEMES }
                ?.let { spotifyIdOf(it) }
            if (streamedId != null) {
                StreamStartTimings.begin(
                    id = streamedId,
                    kind = streamStartKindFor(reason),
                    alreadyPlaying = playerA.isPlaying && playerA.playbackState == Player.STATE_READY
                )
            } else {
                StreamStartTimings.cancel()
            }

            // If the transition was not automatic (e.g. user skip or playlist change),
            // immediately cancel any background crossfade logic to ensure responsiveness.
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                cancelNext()
            }

            applyWakeModeForCurrentItem()
            watchForStall()
            // A preloaded song goes on without a change of state.
            if (playerA.isPlaying) transitionSpotifyId?.let(spotifyStreamProxy::onSongPlays)

            // --- Pre-resolve the next track with a debounce to prevent flooding ---
            // Cheap since the streaming-speed batch: resolveCloudUri is now a local-copy lookup
            // plus the proxy start (the full-song listening cache moved to MusicService, which
            // gates it on playback time and Data Saver). Only the next song in skip order
            // (shuffle included); the previous one no longer gets anything.
            preResolutionJob?.cancel()
            preResolutionJob = scope.launch {
                delay(600) // Wait for user to stop skipping/navigating
                try {
                    val nextIndex = playerA.nextMediaItemIndex
                    if (nextIndex != C.INDEX_UNSET && nextIndex < playerA.mediaItemCount) {
                        playerA.getMediaItemAt(nextIndex).localConfiguration?.uri
                            ?.takeIf { it.scheme in CLOUD_PROXY_SCHEMES }
                            ?.let { resolveCloudUri(it) }
                    }
                } catch (e: Exception) {
                    Timber.tag("DualPlayerEngine").w(e, "Pre-resolution error")
                }
            }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (transitionRunning) return
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED || queueSnapshot.isEmpty()) {
                // An append made through appendToQueueEnd on a windowed player: the full queue is the
                // old full queue plus the new items, not the 200-item window the player holds.
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED && applyPendingWindowedAppend()) return
                refreshQueueSnapshotFromMaster(windowStartIndex = 0, usesWindowedQueue = false)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            watchForStall()
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    val now = SystemClock.elapsedRealtime()
                    if (bufferingStartedAtMs == 0L) bufferingStartedAtMs = now
                    AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                        type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
                        name = "playback_buffering",
                        elapsedRealtimeMs = now
                    )
                    val timeSincePlayingMs = now - lastPlayingAtMs
                    val timeSinceSeekMs = now - lastSeekAtMs
                    val timeSinceTransitionMs = now - lastTransitionFinishedAtMs
                    val timeSinceMediaItemTransitionMs = now - lastMediaItemTransitionAtMs
                    val isPostSeekBuffering = lastSeekAtMs > 0L && timeSinceSeekMs < 1_500L
                    val isPostTransitionBuffering = lastTransitionFinishedAtMs > 0L &&
                        timeSinceTransitionMs < POST_TRANSITION_OFFLOAD_GUARD_MS
                    val isPostMediaItemTransition = lastMediaItemTransitionAtMs > 0L &&
                        timeSinceMediaItemTransitionMs < 2_000L
                    StreamStartTimings.buffering(postSeek = isPostSeekBuffering)
                    if (shouldDisableAudioOffloadOnEarlyBuffering(
                            audioOffloadEnabled = audioOffloadEnabled,
                            transitionRunning = transitionRunning,
                            lastPlayingAtMs = lastPlayingAtMs,
                            timeSincePlayingMs = timeSincePlayingMs,
                            isPostSeekBuffering = isPostSeekBuffering,
                            isPostTransitionBuffering = isPostTransitionBuffering,
                            isPostMediaItemTransition = isPostMediaItemTransition
                        )
                    ) {
                        disableAudioOffloadForSession(
                            reason = "HAL offload reset detected: STATE_BUFFERING after ${timeSincePlayingMs}ms of playback"
                        )
                    } else {
                        scheduleAudioOffloadFallbackIfNeeded(playerA)
                    }
                }
                Player.STATE_READY -> {
                    StreamStartTimings.ready()
                    if (bufferingStartedAtMs > 0L) {
                        val prepareDurationMs = SystemClock.elapsedRealtime() - bufferingStartedAtMs
                        PerformanceMetrics.recordTiming(
                            PerformanceMetrics.Timings.PLAYBACK_PREPARE,
                            prepareDurationMs
                        )
                        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                            type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
                            name = "playback_ready_after_buffering"
                        ) {
                            mapOf("prepareDurationMs" to prepareDurationMs.toString())
                        }
                        bufferingStartedAtMs = 0L
                    }
                    scheduleAudioOffloadFallbackIfNeeded(playerA)
                }
                Player.STATE_IDLE, Player.STATE_ENDED -> {
                    bufferingStartedAtMs = 0L
                    cancelAudioOffloadFallback()
                }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
            ) {
                lastSeekAtMs = SystemClock.elapsedRealtime()
                watchForStall()
            }
        }
    }

    private fun addMasterPlayerListeners(player: ExoPlayer) {
        player.addListener(masterPlayerListener)
        player.addAnalyticsListener(masterPlayerListener)
        player.addAudioOffloadListener(masterPlayerListener)
    }

    private fun removeMasterPlayerListeners(player: ExoPlayer) {
        player.removeListener(masterPlayerListener)
        player.removeAnalyticsListener(masterPlayerListener)
        player.removeAudioOffloadListener(masterPlayerListener)
    }

    fun addPlayerSwapListener(listener: (Player) -> Unit) {
        onPlayerSwappedListeners.add(listener)
    }

    fun removePlayerSwapListener(listener: (Player) -> Unit) {
        onPlayerSwappedListeners.remove(listener)
    }

    fun addTransitionDisplayPlayerListener(listener: (Player) -> Unit) {
        onTransitionDisplayPlayerListeners.add(listener)
    }

    fun removeTransitionDisplayPlayerListener(listener: (Player) -> Unit) {
        onTransitionDisplayPlayerListeners.remove(listener)
    }

    fun addTransitionFinishedListener(listener: () -> Unit) {
        onTransitionFinishedListeners.add(listener)
    }

    /**
     * Notifies the engine that an external caller (UI seek, etc.) is about to issue a
     * seek through the MediaController. Used to mark the upcoming STATE_BUFFERING as
     * seek-driven so the HAL-reset heuristic does not trigger a player rebuild that
     * would race with the in-flight seek command.
     *
     * Setting this here (synchronously, before the seek dispatches) is more reliable
     * than waiting for onPositionDiscontinuity, which is delivered on the next event
     * batch and can race with onPlaybackStateChanged on some Media3 versions.
     */
    fun notifyExternalSeekInitiated() {
        lastSeekAtMs = SystemClock.elapsedRealtime()
    }

    fun removeTransitionFinishedListener(listener: () -> Unit) {
        onTransitionFinishedListeners.remove(listener)
    }

    val masterPlayer: Player
        get() {
            initialize()
            return playerA
        }

    /**
     * The master player only if it is alive — never rebuilds a released engine the way
     * [masterPlayer] does. For per-frame UI reads (e.g. the lyrics sync editor's clock), which
     * must not resurrect an ExoPlayer outside the MediaSession after the service went away.
     */
    val masterPlayerIfAlive: Player?
        get() = if (!isReleased && ::playerA.isInitialized) playerA else null

    fun isTransitionRunning(): Boolean = transitionRunning

    fun isUsingWindowedQueue(): Boolean = activePlayerUsesWindowedQueue

    fun getFullQueue(): List<MediaItem> = ensureQueueSnapshot()

    /**
     * Appends [items] to the end of the queue with ONE timeline change (Autoplay's top-up). Main thread.
     *
     * After a crossfade the active player can hold only a window of a longer queue. A plain
     * `addMediaItems` there makes the timeline listener rebuild the full-queue snapshot from the
     * player, which would cut a 200-plus queue down to that window. When the window reaches the end of
     * the full queue (the only case in which the appended items really are the queue's tail), the
     * snapshot is extended instead and the player stays windowed. Not reproduced on a device yet: see
     * handoff/2026-11-17-music-brain-stage1.md.
     *
     * Callers must not append while [isTransitionRunning]; they wait for the transition-finished listener.
     */
    fun appendToQueueEnd(items: List<MediaItem>) {
        if (items.isEmpty() || !::playerA.isInitialized) return
        val snapshot = queueSnapshot
        pendingWindowedAppend = if (activePlayerUsesWindowedQueue && snapshot.isNotEmpty() &&
            activeWindowStartIndex + playerA.mediaItemCount == snapshot.size
        ) {
            ArrayList<MediaItem>(snapshot.size + items.size).apply {
                addAll(snapshot)
                addAll(items)
            }
        } else {
            null
        }
        playerA.addMediaItems(items)
    }

    /**
     * Replaces everything from [fromAbsoluteIndex] to the end of the queue with [items], in ONE player
     * edit (every timeline change republishes the whole queue to the media session). The index is into
     * the FULL queue. Refused (false) when it is not after the current item, or when the active player
     * holds a window that does not reach the end of the queue. Never call it during a transition.
     */
    fun replaceQueueTail(fromAbsoluteIndex: Int, items: List<MediaItem>): Boolean {
        if (!::playerA.isInitialized) return false
        val snapshot = queueSnapshot
        val windowed = activePlayerUsesWindowedQueue
        val windowStart = if (windowed) activeWindowStartIndex else 0
        val count = playerA.mediaItemCount
        val from = fromAbsoluteIndex - windowStart
        if (from <= playerA.currentMediaItemIndex || from > count) return false
        if (from == count && items.isEmpty()) return false
        if (windowed) {
            if (snapshot.isEmpty() || windowStart + count != snapshot.size || fromAbsoluteIndex > snapshot.size) return false
            pendingWindowedAppend = ArrayList<MediaItem>(fromAbsoluteIndex + items.size).apply {
                addAll(snapshot.subList(0, fromAbsoluteIndex))
                addAll(items)
            }
        } else {
            pendingWindowedAppend = null
        }
        if (items.isEmpty()) playerA.removeMediaItems(from, count) else playerA.replaceMediaItems(from, count, items)
        return true
    }

    /** The full queue [appendToQueueEnd] expects once its timeline change arrives; null otherwise. */
    private var pendingWindowedAppend: List<MediaItem>? = null

    /**
     * Adopts [pendingWindowedAppend] as the full-queue snapshot when it still describes the player: the
     * window must end exactly where the expected queue ends, on the same last item. Anything else (a
     * different edit got in first) falls back to the normal rebuild.
     */
    private fun applyPendingWindowedAppend(): Boolean {
        val expected = pendingWindowedAppend ?: return false
        pendingWindowedAppend = null
        if (!activePlayerUsesWindowedQueue) return false
        val count = playerA.mediaItemCount
        if (count <= 0 || activeWindowStartIndex + count != expected.size) return false
        if (playerA.getMediaItemAt(count - 1).mediaId != expected[expected.size - 1].mediaId) return false
        queueSnapshot = expected
        return true
    }

    fun getCurrentAbsoluteIndex(): Int {
        if (!::playerA.isInitialized) return 0
        val mediaItem = playerA.currentMediaItem ?: return playerA.currentMediaItemIndex.coerceAtLeast(0)
        val snapshot = ensureQueueSnapshot()
        val index = resolveCurrentAbsoluteIndex(mediaItem, snapshot)
        return if (index == C.INDEX_UNSET) {
            if (activePlayerUsesWindowedQueue) {
                (activeWindowStartIndex + playerA.currentMediaItemIndex).coerceIn(0, (snapshot.size - 1).coerceAtLeast(0))
            } else {
                playerA.currentMediaItemIndex.coerceAtLeast(0)
            }
        } else {
            index
        }
    }

    fun triggerAdjacentPreResolution() {
        if (!::playerA.isInitialized) return
        preResolutionJob?.cancel()
        val currentIndex = playerA.currentMediaItemIndex
        if (currentIndex != C.INDEX_UNSET) {
            val adjacentCloudUris = mutableListOf<Uri>()
            if (currentIndex + 1 < playerA.mediaItemCount) {
                playerA.getMediaItemAt(currentIndex + 1).localConfiguration?.uri?.let { uri ->
                    if (uri.scheme in REMOTE_MEDIA_SCHEMES) adjacentCloudUris.add(uri)
                }
            }
            if (currentIndex - 1 >= 0) {
                playerA.getMediaItemAt(currentIndex - 1).localConfiguration?.uri?.let { uri ->
                    if (uri.scheme in REMOTE_MEDIA_SCHEMES) adjacentCloudUris.add(uri)
                }
            }

            if (adjacentCloudUris.isNotEmpty()) {
                preResolutionJob = scope.launch {
                    delay(600) // Wait for user to stop skipping/navigating
                    try {
                        for (uriToResolve in adjacentCloudUris) {
                            resolveCloudUri(uriToResolve)
                        }
                    } catch (e: Exception) {
                        Timber.tag("DualPlayerEngine").w(e, "Error during pre-resolution triggered manually")
                    }
                }
            }
        }
    }

    fun getAudioSessionId(): Int = if (::playerA.isInitialized) playerA.audioSessionId else 0

    // ── Next-item preload (streaming speed R3 bytes + R7) ────────────────────────────────────
    // ExoPlayer's playlist preloading: while the current song's buffer is full, the master
    // player loads the first seconds of the next item (skip order, shuffle included). A skip or
    // auto-advance to it then reuses that loaded period (MediaPeriodQueue reuses a matching
    // preloaded holder), so it starts from memory with no new proxy request. MusicService turns
    // it on only while playing locally on an allowed network, and off on pause: ExoPlayer keeps
    // buffering while paused, and the owner's rule is "only while playing".
    private var nextItemPreloadEnabled = false

    /** Main thread. Survives player rebuilds and crossfade swaps (re-applied to the new master). */
    fun setNextItemPreload(enabled: Boolean) {
        nextItemPreloadEnabled = enabled
        if (!isReleased && ::playerA.isInitialized) applyNextItemPreload(playerA, enabled)
    }

    private fun applyNextItemPreload(player: ExoPlayer, enabled: Boolean) {
        val target = if (enabled) NEXT_ITEM_PRELOAD_US else C.TIME_UNSET
        if (player.preloadConfiguration.targetPreloadDurationUs == target) return
        player.preloadConfiguration = if (enabled) {
            ExoPlayer.PreloadConfiguration(NEXT_ITEM_PRELOAD_US)
        } else {
            ExoPlayer.PreloadConfiguration.DEFAULT
        }
    }

    private var isReleased = false

    // Whether the OS classifies this as a low-RAM device. Used to cap the player's max
    // prefetch depth so hi-res/lossless buffering (and the second player during a crossfade)
    // can't balloon peak memory on constrained hardware. Cached: it never changes at runtime.
    private val isLowRamDevice: Boolean by lazy {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
    }

    fun initialize() {
        if (!isReleased && ::playerA.isInitialized && playerA.applicationLooper.thread.isAlive) return
        if (scope.coroutineContext[Job]?.isActive != true) {
            scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        }

        if (::playerA.isInitialized) {
            removeMasterPlayerListeners(playerA)
            onPlayerAboutToBeReleasedListener?.invoke(playerA)
            try { playerA.release() } catch (e: Exception) { /* Ignore */ }
        }
        playerB?.let { try { it.release() } catch (e: Exception) { /* Ignore */ } }
        playerB = null

        playerA = buildPlayer()
        applyNextItemPreload(playerA, nextItemPreloadEnabled)
        registerUsbDacMonitor()
        applyPreferredUsbDacRouting()

        addMasterPlayerListeners(playerA)

        _activeAudioSessionId.value = playerA.audioSessionId
        isReleased = false
        queueSnapshot = emptyList()
        activeWindowStartIndex = 0
        activePlayerUsesWindowedQueue = false
        resetPreparedWindowState()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun requestAudioFocus() {
        if (audioFocusRequest != null) return

        val attributes = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(focusChangeListener)
            // Let the system queue our request behind a transient holder instead of failing.
            // Pairs with the AUDIOFOCUS_GAIN handler below: on DELAYED we pause and mark the
            // pause as focus-driven so the eventual GAIN callback resumes playback.
            .setAcceptsDelayedFocusGain(true)
            .build()

        val result = audioManager.requestAudioFocus(request)
        when (result) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                audioFocusRequest = request
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                audioFocusRequest = request
                isFocusLossPause = true
                playerA.playWhenReady = false
                if (transitionRunning) playerB?.playWhenReady = false
            }
            else -> {
                Timber.tag("TransitionDebug").w("AudioFocus Request Failed: $result")
                playerA.playWhenReady = false
            }
        }
    }

    private fun abandonAudioFocus() {
        audioFocusRequest?.let {
            audioManager.abandonAudioFocusRequest(it)
            audioFocusRequest = null
        }
    }

    private fun scheduleAudioOffloadFallbackIfNeeded(player: ExoPlayer) {
        cancelAudioOffloadFallback()
        if (!offloadAllowed || transitionRunning || !player.playWhenReady || player.isPlaying) return
        if (!isLikelyLocalMedia(player.currentMediaItem)) return

        val watchedMediaId = player.currentMediaItem?.mediaId ?: return
        if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) return
        bufferingFallbackJob = scope.launch {
            delay(AUDIO_OFFLOAD_STALL_FALLBACK_MS)

            val currentMediaId = player.currentMediaItem?.mediaId
            val shouldFallback = shouldTriggerAudioOffloadStallFallback(
                audioOffloadEnabled = audioOffloadEnabled,
                transitionRunning = transitionRunning,
                isCurrentMasterPlayer = player === playerA,
                mediaIdMatches = currentMediaId == watchedMediaId,
                playbackState = player.playbackState,
                isPlaying = player.isPlaying,
                playWhenReady = player.playWhenReady,
                playbackSuppressionReason = player.playbackSuppressionReason
            )
            if (!shouldFallback) return@launch

            disableAudioOffloadForSession(
                reason = "Local media did not produce audio for " +
                    "${AUDIO_OFFLOAD_STALL_FALLBACK_MS}ms (state=${player.playbackState})"
            )
        }
    }

    private fun cancelAudioOffloadFallback() {
        bufferingFallbackJob?.cancel()
        bufferingFallbackJob = null
    }

    private fun isLikelyLocalMedia(mediaItem: MediaItem?): Boolean {
        val scheme = mediaItem?.localConfiguration?.uri?.scheme?.lowercase()
        return scheme == null || scheme in LOCAL_MEDIA_SCHEMES
    }

    private fun wakeModeFor(mediaItem: MediaItem?): Int =
        wakeModeForScheme(mediaItem?.localConfiguration?.uri?.scheme)

    private var currentWakeMode: Int = C.WAKE_MODE_LOCAL

    private fun applyWakeModeForCurrentItem() {
        if (!::playerA.isInitialized) return
        val mode = wakeModeFor(playerA.currentMediaItem)
        if (currentWakeMode == mode) return
        
        try {
            playerA.setWakeMode(mode)
            playerB?.setWakeMode(mode)
            currentWakeMode = mode
            Timber.tag("DualPlayerEngine").d("Wake mode updated to %d", mode)
        } catch (e: Exception) {
            Timber.tag("DualPlayerEngine").w(e, "Failed to update wake mode")
        }
    }

    private fun shouldDisableAudioOffloadByDefault(): Boolean {
        return shouldDisableAudioOffloadByDefaultForDevice(
            manufacturer = Build.MANUFACTURER,
            brand = Build.BRAND,
            model = Build.MODEL,
            hardware = Build.HARDWARE,
            sdkInt = Build.VERSION.SDK_INT
        )
    }

    private fun disableAudioOffloadForSession(reason: String) {
        if (!audioOffloadEnabled) return
        // Offload is already off during an exact-timing session; a rebuild would drop its state.
        if (exactTimingSessions > 0) return
        // Offload is not in use while a Spatial audio profile is selected (unless native hardware
        // Dolby Atmos is bypassing custom spatial DSP): a stall then is not the HAL's.
        if (spatialProfileSelected && !nativeDolbyAtmosActive) return
        if (transitionRunning) {
            Timber.tag("DualPlayerEngine").w("Skipping offload fallback during active transition. %s", reason)
            return
        }

        audioOffloadEnabled = false
        PerformanceMetrics.recordOffloadFallback(reason, SystemClock.elapsedRealtime())
        rebuildPlayersPreservingMasterState(
            logMessage = "Audio offload disabled for current session. $reason"
        )
    }

    private fun rebuildPlayersPreservingMasterState(logMessage: String) {
        // A ducked volume must not be copied to the new player as if it were the level.
        hostDuck.abort("rebuild")
        cancelAudioOffloadFallback()
        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
            type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
            name = "player_rebuild_start"
        ) {
            mapOf("reason" to logMessage)
        }

        // A crossfade in flight holds the players this rebuild is about to release: left running,
        // its job would promote the released incoming player to master when the fade ends. Its
        // outgoing volume is mid-ramp and pauseAtEnd was forced on for it, and nothing re-arms
        // either once the new player is in place, so both are reset instead of copied.
        val interruptedTransition = transitionRunning
        if (interruptedTransition) {
            transitionJob?.cancel()
            transitionJob = null
            transitionRunning = false
            resetPreparedWindowState()
            incomingTrackReplayGainVolume = null
        }

        val desiredPlayWhenReady = playerA.playWhenReady
        // Guard against snapshotting a position that landed during a bad early-startup seek
        // (e.g. an offload stall rebuild firing while the player is at a spurious offset).
        // Positions under 5s on first playback are more likely noise than intent.
        val positionMs = if (playerA.currentPosition > 5_000L) playerA.currentPosition else 0L
        val currentIndex = playerA.currentMediaItemIndex.coerceAtLeast(0)
        // Pre-sized ArrayList avoids the IntRange object and the extra copy produced by .map.
        val mediaItemCount = playerA.mediaItemCount
        val mediaItems = ArrayList<MediaItem>(mediaItemCount)
        for (i in 0 until mediaItemCount) mediaItems.add(playerA.getMediaItemAt(i))
        val repeatMode = playerA.repeatMode
        val shuffleMode = playerA.shuffleModeEnabled
        val volume = if (interruptedTransition) 1f else playerA.volume
        val pauseAtEnd = if (interruptedTransition) {
            exactTimingSessions > 0
        } else {
            playerA.pauseAtEndOfMediaItems
        }
        val playbackParameters: PlaybackParameters = playerA.playbackParameters

        removeMasterPlayerListeners(playerA)
        onPlayerAboutToBeReleasedListener?.invoke(playerA)
        playerA.release()
        playerB?.release()
        playerB = null

        playerA = buildPlayer()
        applyNextItemPreload(playerA, nextItemPreloadEnabled)
        registerUsbDacMonitor()
        applyPreferredUsbDacRouting()

        addMasterPlayerListeners(playerA)
        playerA.volume = volume
        playerA.pauseAtEndOfMediaItems = pauseAtEnd
        playerA.playbackParameters = playbackParameters

        if (mediaItems.isNotEmpty()) {
            playerA.setMediaItems(mediaItems, currentIndex, positionMs)
            playerA.repeatMode = repeatMode
            playerA.shuffleModeEnabled = shuffleMode
            playerA.prepare()
            playerA.playWhenReady = desiredPlayWhenReady
            applyWakeModeForCurrentItem()
        }

        _activeAudioSessionId.value = playerA.audioSessionId
        onPlayerSwappedListeners.forEach { it(playerA) }

        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
            type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
            name = "player_rebuild_end"
        ) {
            mapOf("audioSessionId" to playerA.audioSessionId.toString())
        }
        Timber.tag("DualPlayerEngine").d(logMessage)
    }

    /**
     * Returns a [DefaultLoadControl] tuned to the device's RAM tier ([loadControlBufferProfileFor]).
     *
     * Low-RAM devices ([ActivityManager.isLowRamDevice]) receive halved buffer ceilings
     * to prevent memory pressure when both players co-exist during a crossfade.
     * Streams start after 1 s of buffered audio and local files after 2.5 s. Media3 tells the
     * two apart by the MediaItem URI scheme (file/content/asset… are local), so `spotify://`
     * songs always use the streaming values, even when the resolver serves a cached file.
     */
    private fun buildAdaptiveLoadControl(): DefaultLoadControl {
        val profile = loadControlBufferProfileFor(isLowRamDevice)
        // setPrioritizeTimeOverSizeThresholds(true): instructs ExoPlayer to use buffered
        // *duration* (not buffered *bytes*) as the criterion for deciding when to start
        // playback and when to stop buffering. This is required for correct behaviour with
        // high-bitrate and lossless formats (FLAC, hi-res ALAC, WAV) where a short byte
        // window would be exhausted almost immediately, causing repeated rebuffering.
        // Without this flag ExoPlayer falls back to a default byte threshold that was
        // designed for typical compressed audio (~128–320 kbps) and will underperform on
        // files with bitrates above ~1 Mbps.
        return DefaultLoadControl.Builder()
            .setBufferDurationsMsForStreaming(
                profile.minBufferMs,
                profile.maxBufferMs,
                profile.bufferForPlaybackMs,
                profile.bufferForPlaybackAfterRebufferMs
            )
            .setBufferDurationsMsForLocalPlayback(
                profile.minBufferMs,
                profile.maxBufferMs,
                profile.localBufferForPlaybackMs,
                profile.bufferForPlaybackAfterRebufferMs
            )
            .setPrioritizeTimeOverSizeThresholdsForStreaming(true)
            .setPrioritizeTimeOverSizeThresholdsForLocalPlayback(true)
            .build()
    }

    private fun buildPlayer(): ExoPlayer {
        val mediaCodecSelector = MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            val decoderInfos = MediaCodecSelector.DEFAULT.getDecoderInfos(
                mimeType,
                requiresSecureDecoder,
                requiresTunnelingDecoder
            )

            AudioDecoderPolicy.selectPlatformDecoders(mimeType, decoderInfos)
        }
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean
            ): AudioSink {
                val sink = DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                    .setAudioOffloadSupportProvider(DefaultAudioOffloadSupportProvider(context))
                    .setAudioProcessorChain(
                        DefaultAudioSink.DefaultAudioProcessorChain(
                            HiResSampleRateCapAudioProcessor(),
                            SurroundDownmixProcessor { nativeDolbyAtmosActive },
                            MidSideVocalProcessor { vocalAttenuation },
                            // Analysis only (music haptics): passes the audio through unchanged.
                            androidx.media3.exoplayer.audio.TeeAudioProcessor(musicHaptics.createPcmSink()),
                            // Spatial audio's on-device stage (§7), last so haptics analyse the dry signal. A plain
                            // copy until a profile is first selected; bypasses items that are already renders or native hardware Atmos.
                            spatialStage.newProcessor()
                        )
                    )
                    .build()
                UsbAudioRoutingPolicy.findPreferredUsbDac(audioManager)?.let { usbDac ->
                    sink.setPreferredDevice(usbDac)
                }
                return sink
            }

            override fun buildVideoRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
                allowedVideoJoiningTimeMs: Long,
                out: ArrayList<Renderer>
            ) {
                // Audio-only player: skip video renderers to save memory and "renderers" count.
            }

            override fun buildTextRenderers(
                context: Context,
                eventListener: androidx.media3.exoplayer.text.TextOutput,
                outputLooper: android.os.Looper,
                extensionRendererMode: Int,
                out: ArrayList<Renderer>
            ) {
                // Audio-only player: skip text renderers.
            }

            override fun buildCameraMotionRenderers(
                context: Context,
                extensionRendererMode: Int,
                out: ArrayList<Renderer>
            ) {
                // Audio-only player: skip camera motion renderers.
            }
        }.setEnableAudioFloatOutput(floatOutputEnabled)
         .setMediaCodecSelector(mediaCodecSelector)
         .setEnableDecoderFallback(true)
         .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)

        val audioAttributes = Media3AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()
            
        // One resolver per data source, and so per media period (ProgressiveMediaSource makes one data source for a
        // period and reuses it for every load of it). The item's first open decides between a Spatial audio render
        // and the stream (§6.3), and every later open of that item (a seek outside the buffer, a retry) keeps that
        // answer: the extractor picked for the first bytes must keep getting the same file (integration map 2.6,
        // trap 1). A render that arrives later is the mid-song swap's business, not this one's.
        fun newItemResolver() = object : ResolvingDataSource.Resolver {
            private var pinnedRender: Uri? = null

            /** The copy on this phone the item began with: a stream's bytes in the middle of it would be another file's. */
            private var pinnedCopy: Uri? = null
            private var decided = false

            override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                val uri = dataSpec.uri
                if (uri.scheme !in CLOUD_PROXY_SCHEMES) {
                    // The manifest is read afresh every time: the signed addresses in it lapse.
                    val proxyId = if (dataSpec.key == null && !isManifestUri(uri)) proxySpotifyIdOf(uri) else null
                    if (proxyId != null) {
                        val key = com.theveloper.pixelplay.data.cache.LosslessStreamCache.losslessKeyFor(proxyId)
                        // All of it is on this phone: nobody is asked, as in [localTarget].
                        if (losslessStreamCache.isFullyCached(key)) {
                            if (dataSpec.position == 0L) spotifyStreamProxy.forgetBeginning(proxyId)
                            return dataSpec.buildUpon().setKey(key).build()
                        }
                        // Baked in earlier (a restored queue, a crossfade). By now the song may come in segments, see [resolvePlaybackTarget].
                        if (dataSpec.position == 0L && comesInSegments(proxyId)) {
                            throw com.theveloper.pixelplay.data.cache.SourceChangedException("The song now comes in segments")
                        }
                        if (spotifyStreamProxy.isLosslessStreamCached(proxyId)) {
                            spotifyStreamProxy.cachedSourceTag(proxyId)?.let { losslessStreamCache.claim(key, it) }
                            return dataSpec.buildUpon().setKey(key).build()
                        }
                    }
                    // Media3 gives a segment its own address as key, signature and all; ours outlives the signature.
                    spotifyStreamProxy.segmentCacheKey(uri.toString())?.let { return dataSpec.buildUpon().setKey(it).build() }
                    return dataSpec
                }
                pinnedRender?.let { return dataSpec.buildUpon().setUri(it).build() }
                pinnedCopy?.let { copy ->
                    // Downloaded or cleared while it played. Prepared again, the song is read from where it is now ([canRecoverSource]).
                    if (copy.path?.let { java.io.File(it).exists() } != true) {
                        throw com.theveloper.pixelplay.data.cache.SourceChangedException("The copy on this phone has moved")
                    }
                    return dataSpec.buildUpon().setUri(copy).setKey(null).build()
                }
                val firstOpen = !decided
                decided = true

                val originalUri = uri.toString()

                // Sin consultar resolvedUriCache: guardaba la URL con su puerto y el
                // servidor local elige uno nuevo en cada arranque, así que una entrada
                // vieja apunta a un puerto cerrado.
                //
                // Un fallo de caché no puede saldarse devolviendo la URI original: ningún
                // DataSource sabe abrir "spotify://", así que el reproductor falla con un
                // error de origen.
                //
                // Y el fallo está garantizado. La MediaSession no transporta la URI entre
                // el controlador y el servicio: reconstruye cada MediaItem a partir de su
                // id, tirando lo que la interfaz hubiera resuelto. Este es además el único
                // punto por el que pasan *todos* los caminos — avanzar de canción, Android
                // Auto, el reloj, restaurar la cola — así que es aquí donde hay que
                // resolver.
                //
                // Bloquear es correcto: resolveDataSpec corre en el hilo de carga de
                // ExoPlayer, no en el principal, y ocurre antes de abrir la conexión, así
                // que no consume el timeout HTTP.
                val resolveStartedAtMs = SystemClock.elapsedRealtime()
                val resolvedTarget = runBlocking {
                    withTimeoutOrNull(CLOUD_RESOLVE_TIMEOUT_MS) {
                        val spotifyId = spotifyIdOf(uri)
                        if (firstOpen && spotifyId != null) {
                            // The registry the stage reads at this item's first sample: render (bypass) or stream.
                            val render = spatialStartResolver.get().renderAtStart(spotifyId)
                            spatialStage.recordItem(spotifyId, render?.second)
                            if (render != null) {
                                pinnedRender = render.first
                                return@withTimeoutOrNull ResolvedDataSpecTarget(render.first, cacheKey = null)
                            }
                        }
                        // Asked for its very first byte again: the stream brought nothing. The copy on this phone beats silence.
                        if (!firstOpen && dataSpec.position == 0L && spotifyId != null) {
                            audioCacheManager.getPlayableFileEntry(spotifyId)?.let {
                                return@withTimeoutOrNull ResolvedDataSpecTarget(Uri.fromFile(it.file))
                            }
                        }
                        resolvePlaybackTarget(uri, starts = firstOpen)
                    }
                }
                val resolved = resolvedTarget?.uri
                if ((firstOpen || dataSpec.position == 0L) && resolved?.scheme == "file") pinnedCopy = resolved
                spotifyIdOf(uri)?.let { id ->
                    StreamStartTimings.dataSpecResolved(
                        id = id,
                        durationMs = SystemClock.elapsedRealtime() - resolveStartedAtMs,
                        localCopy = resolved?.scheme == "file" || resolvedTarget?.servedFromStreamCache == true
                    )
                }

                if (resolved == null || resolved == uri) {
                    Timber.tag("DualPlayerEngine").w("No se pudo resolver %s", originalUri)
                    throw StreamNotFoundException("No source answered for $originalUri")
                }
                return dataSpec.buildUpon()
                    .setUri(resolved)
                    .setKey(resolvedTarget.cacheKey)
                    .build()
            }
        }
        
        // El proxy local de audio en la nube (Spotify→YouTube) puede tardar varios segundos
        // reales en responder al primer byte: resuelve contra YouTube (varias peticiones
        // más el poToken) antes de poder servir nada. Los 8 s por defecto de
        // DefaultHttpDataSource bastan de sobra para servidores remotos normales pero no
        // para esto, y agotarlos aquí se ve como "Socket timeout" aunque el proxy esté
        // avanzando con normalidad. Un timeout más largo solo afecta a esta conexión local;
        // una descarga remota real que de verdad esté colgada sigue fallando igual, solo
        // que más tarde.
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(30_000)
            .setReadTimeoutMs(30_000)
            .setTransferListener(streamTransferListener)
        // Only for this app's own proxy. A song's segments come straight from their host, which has no reason to be slow.
        val streamDataSourceFactory = DataSource.Factory {
            ByHostDataSource(
                own = httpDataSourceFactory.createDataSource(),
                remote = RemoteAudioDataSource(
                    calls = { spotifyStreamProxy.audioHostClient },
                    userAgent = com.theveloper.pixelplay.data.lossless.ResolvedLosslessAudio.DEFAULT_USER_AGENT,
                ).apply { addTransferListener(streamTransferListener) },
            )
        }
        val baseDataSourceFactory = DefaultDataSource.Factory(context, streamDataSourceFactory)
        // Streamed lossless tracks (tagged with `lossless:` DataSpec.key) read/write through the
        // dedicated Media3 SimpleCache + LeastRecentlyUsedCacheEvictor; permanent offline downloads
        // (`file://`) and local library files bypass the LRU stream cache completely.
        val dataSourceFactory = losslessStreamCache.createRoutingDataSourceFactory(
            defaultDataSourceFactory = baseDataSourceFactory,
            httpUpstreamFactory = streamDataSourceFactory,
        )
        val resolvingFactory = DataSource.Factory {
            ResolvingDataSource(dataSourceFactory.createDataSource(), newItemResolver())
        }
        val extractorsFactory = DefaultExtractorsFactory()
            // FLAG_WORKAROUND_IGNORE_EDIT_LISTS intentionally removed: it breaks Opus files
            // by discarding the edit list that encodes the pre-skip (encoder delay), causing
            // ExoPlayer to seek ~44-52s into the track on first playback.
            // FLAG_ENABLE_CONSTANT_BITRATE_SEEKING (not _ALWAYS): fallback-only CBR seeking
            // so VBR MP3s with proper Xing/VBRI headers still use their seek table and land
            // on the exact frame instead of jumping ±30 s on a VBR file.
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING)
            .setFlacExtractorFlags(FlacExtractor.FLAG_DISABLE_ID3_METADATA)

        val loadControl = buildAdaptiveLoadControl()
        val defaultMediaSourceFactory = DefaultMediaSourceFactory(resolvingFactory, extractorsFactory)
            .setLoadErrorHandlingPolicy(StreamLoadErrorPolicy(::hasNetwork))
        val dashAwareMediaSourceFactory = object : androidx.media3.exoplayer.source.MediaSource.Factory {
            override fun setDrmSessionManagerProvider(
                drmSessionManagerProvider: androidx.media3.exoplayer.drm.DrmSessionManagerProvider
            ) = apply { defaultMediaSourceFactory.setDrmSessionManagerProvider(drmSessionManagerProvider) }

            override fun setLoadErrorHandlingPolicy(
                loadErrorHandlingPolicy: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
            ) = apply { defaultMediaSourceFactory.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy) }

            override fun getSupportedTypes(): IntArray = defaultMediaSourceFactory.supportedTypes

            override fun createMediaSource(mediaItem: MediaItem): androidx.media3.exoplayer.source.MediaSource {
                val uri = mediaItem.localConfiguration?.uri
                val streamed = uri != null && (spotifyIdOf(uri) ?: proxySpotifyIdOf(uri)) != null
                if (!streamed) return defaultMediaSourceFactory.createMediaSource(mediaItem)
                return LateDecidedMediaSource(
                    item = mediaItem,
                    decide = { segmentedItemFor(it) ?: it },
                    sourceFor = defaultMediaSourceFactory::createMediaSource,
                )
            }
        }

        return ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(dashAwareMediaSourceFactory)
            .setLoadControl(loadControl)
            // Media3 waits ten minutes before it calls a player that buffers nothing stuck.
            .setStuckBufferingDetectionTimeoutMs(STUCK_BUFFERING_MS)
            // Media3 starts the song again from 3 s on. The app's own limit, which the page rolls by,
            // is later; the controllers (player, lock screen, Wear, widget) take it over from here.
            .setMaxSeekToPreviousPositionMs(PlayerTransport.RESTART_THRESHOLD_MS)
            .build().apply {
            setAudioAttributes(audioAttributes, false)
            val offloadPreferences = TrackSelectionParameters.AudioOffloadPreferences.Builder()
                .setAudioOffloadMode(
                    if (offloadAllowed) {
                        TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                    } else {
                        TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
                    }
                )
                .build()
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                // A music video may be the only complete fallback stream. Decode its
                // audio without starting an invisible video decoder or consuming GPU work.
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .setAudioOffloadPreferences(offloadPreferences)
                .build()
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            UsbAudioRoutingPolicy.findPreferredUsbDac(audioManager)?.let { usbDac ->
                runCatching { setPreferredAudioDevice(usbDac) }
            }
            playWhenReady = false
        }
    }

    private fun registerUsbDacMonitor() {
        if (usbAudioDeviceCallback != null) return
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                applyPreferredUsbDacRouting()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                applyPreferredUsbDacRouting()
            }
        }
        runCatching {
            audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
            usbAudioDeviceCallback = callback
        }.onFailure { Timber.tag("DualPlayerEngine").w(it, "Could not register USB DAC routing monitor") }
    }

    private fun unregisterUsbDacMonitor() {
        val callback = usbAudioDeviceCallback ?: return
        usbAudioDeviceCallback = null
        runCatching { audioManager.unregisterAudioDeviceCallback(callback) }
    }

    private fun applyPreferredUsbDacRouting() {
        val usbDac = UsbAudioRoutingPolicy.findPreferredUsbDac(audioManager)
        _preferredUsbDacName.value = usbDac?.productName?.toString()?.takeIf { it.isNotBlank() }
        runCatching {
            if (::playerA.isInitialized) playerA.setPreferredAudioDevice(usbDac)
            playerB?.setPreferredAudioDevice(usbDac)
        }.onFailure { Timber.tag("DualPlayerEngine").w(it, "Failed to update preferred USB DAC routing") }
    }

    private fun getOrCreateAuxiliaryPlayer(): ExoPlayer {
        playerB?.let { return it }
        return buildPlayer().also { player ->
            player.setWakeMode(currentWakeMode)
            playerB = player
        }
    }

    fun setPauseAtEndOfMediaItems(shouldPause: Boolean) {
        if (::playerA.isInitialized) {
            // An exact-timing session always pauses at the end of the item.
            playerA.pauseAtEndOfMediaItems = shouldPause || exactTimingSessions > 0
        }
    }

    // ── Exact-timing sessions (the "sync it yourself" lyrics editor) ─────────────────────────
    // Offload reports a coarse position and may ignore speed changes, so a tap-sync session turns
    // it off through the track-selection parameters (no player rebuild) and pauses at the end of
    // the item. Reference-counted and idempotent per begin/end pair.
    private var exactTimingSessions = 0
    private var pauseAtEndBeforeExactTiming = false

    /** Music haptics needs the decoded PCM, which a compressed offload path never exposes. */
    private var pcmAnalysisActive = false

    /**
     * A Spatial audio profile is selected (§6.3): its on-device stage is a PCM processor, which runs neither under
     * offload nor with float output. Offload goes off once when a profile is picked (one short gap if the song was
     * offloaded; accepted) and comes back with Off. Not tied to the route: headphones in or out never cost a gap.
     */
    private var spatialProfileSelected = false

    /** This phone hosts a Listen Party: other phones follow the reported position, which offload makes too coarse. */
    private var partyHosting = false

    private val offloadAllowed: Boolean
        get() = audioOffloadEnabled && exactTimingSessions == 0 && !pcmAnalysisActive && !partyHosting && !autoMixOn &&
            (!spatialProfileSelected || nativeDolbyAtmosActive)

    private fun hasHardwareAtmosDecoderFor(mimeType: String?, codecs: String?): Boolean {
        val atmosMime = DolbyAtmosRoutingPolicy.canonicalAtmosMimeType(mimeType, codecs) ?: return false
        return hardwareAtmosDecoderCache.getOrPut(atmosMime) {
            DolbyAtmosRoutingPolicy.hasHardwareAtmosDecoder(atmosMime)
        }
    }

    private fun shouldBypassSpatialForFormat(mimeType: String?, codecs: String?): Boolean =
        DolbyAtmosRoutingPolicy.shouldBypassCustomSpatialDsp(
            mimeType = mimeType,
            codecs = codecs,
            hasHardwareAtmosDecoder = hasHardwareAtmosDecoderFor(mimeType, codecs),
        )

    private fun updateNativeDolbyAtmosRouting(
        mimeType: String?,
        codecs: String?,
        reason: String,
    ) {
        val bypass = shouldBypassSpatialForFormat(mimeType, codecs)
        val changed = nativeDolbyAtmosActive != bypass
        nativeDolbyAtmosActive = bypass
        if (_nativeDolbyAtmosActive.value != bypass) {
            _nativeDolbyAtmosActive.value = bypass
        }
        spatialStage.setNativeAtmosBypass(bypass)
        if (!changed) return
        Timber.tag("DualPlayerEngine").d(
            "Native Dolby Atmos routing updated: bypassCustomSpatial=%b (mime=%s, codecs=%s, reason=%s)",
            bypass,
            mimeType,
            codecs,
            reason,
        )
        val applyOffload = {
            if (!isReleased && ::playerA.isInitialized && exactTimingSessions == 0) {
                applyOffloadMode(playerA, enabled = offloadAllowed)
                playerB?.let { applyOffloadMode(it, enabled = offloadAllowed) }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyOffload()
        } else {
            mainHandler.post(applyOffload)
        }
    }

    /** Hi-Fi float output (24-bit lossless in 32-bit float), unless Spatial audio needs the processor chain (§6.3). */
    private val floatOutputEnabled: Boolean
        get() = hiFiModeEnabled && !spatialProfileSelected && HiFiCapabilityChecker.isSupported()

    /** Main thread. A profile was selected or Spatial audio switched off (the service follows the setting). */
    fun setSpatialProfileSelected(selected: Boolean) {
        if (spatialProfileSelected == selected) return
        val floatBefore = floatOutputEnabled
        spatialProfileSelected = selected
        if (isReleased || !::playerA.isInitialized) return
        if (floatOutputEnabled != floatBefore) {
            // Float output leaves the custom processors out of the pipeline: rebuild with it off (or back on).
            rebuildPlayersPreservingMasterState("Float output ${if (floatOutputEnabled) "on" else "off"} for Spatial audio")
            return
        }
        if (exactTimingSessions > 0) return
        applyOffloadMode(playerA, enabled = offloadAllowed)
        playerB?.let { applyOffloadMode(it, enabled = offloadAllowed) }
    }

    fun setPcmAnalysisActive(active: Boolean) {
        if (pcmAnalysisActive == active) return
        pcmAnalysisActive = active
        if (!::playerA.isInitialized) return
        applyOffloadMode(playerA, enabled = offloadAllowed)
        playerB?.let { applyOffloadMode(it, enabled = offloadAllowed) }
    }

    /** Main thread. A Listen Party starts or ends on this phone (the crossfade is `TransitionController.suspend`'s business). */
    fun setPartyHosting(hosting: Boolean) {
        if (partyHosting == hosting) return
        partyHosting = hosting
        if (isReleased || !::playerA.isInitialized || exactTimingSessions > 0) return
        if (hosting) cancelAudioOffloadFallback()
        applyOffloadMode(playerA, enabled = offloadAllowed)
        playerB?.let { applyOffloadMode(it, enabled = offloadAllowed) }
    }

    private fun applyOffloadMode(player: ExoPlayer, enabled: Boolean) {
        val preferences = TrackSelectionParameters.AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(
                if (enabled) TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                else TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
            )
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setAudioOffloadPreferences(preferences)
            .build()
    }

    fun beginExactTimingSession() {
        initialize()
        exactTimingSessions++
        if (exactTimingSessions > 1) return
        pauseAtEndBeforeExactTiming = playerA.pauseAtEndOfMediaItems
        cancelAudioOffloadFallback()
        applyOffloadMode(playerA, enabled = false)
        playerB?.let { applyOffloadMode(it, enabled = false) }
        playerA.pauseAtEndOfMediaItems = true
    }

    fun endExactTimingSession() {
        if (exactTimingSessions == 0) return
        exactTimingSessions--
        if (exactTimingSessions > 0 || !::playerA.isInitialized) return
        applyOffloadMode(playerA, enabled = offloadAllowed)
        playerB?.let { applyOffloadMode(it, enabled = offloadAllowed) }
        playerA.pauseAtEndOfMediaItems = pauseAtEndBeforeExactTiming
    }

    fun getNextTransitionTarget(currentMediaItem: MediaItem, repeatMode: Int): TransitionTarget? {
        val snapshot = ensureQueueSnapshot()
        if (snapshot.isEmpty()) return null

        val currentAbsoluteIndex = resolveCurrentAbsoluteIndex(currentMediaItem, snapshot)
        if (currentAbsoluteIndex == C.INDEX_UNSET) return null

        val targetIndex = when (repeatMode) {
            Player.REPEAT_MODE_ONE -> currentAbsoluteIndex
            else -> currentAbsoluteIndex + 1
        }

        val targetItem = snapshot.getOrNull(targetIndex) ?: return null
        return TransitionTarget(
            mediaItem = targetItem,
            absoluteIndex = targetIndex,
            queueSize = snapshot.size
        )
    }

    fun setHiFiMode(enabled: Boolean) {
        if (hiFiModeEnabled == enabled) return
        if (enabled && !HiFiCapabilityChecker.isSupported()) {
            Timber.tag("DualPlayerEngine").w("Hi-Fi mode requested but device does not support PCM_FLOAT")
            return
        }
        val floatBefore = floatOutputEnabled
        hiFiModeEnabled = enabled
        // With a Spatial audio profile selected float output stays off, so the players need no rebuild.
        if (!isReleased && ::playerA.isInitialized && floatOutputEnabled != floatBefore) {
            rebuildPlayersPreservingMasterState("Hi-Fi mode set to $enabled")
        }
    }

    /**
     * TAIS Engine 2 DSP fallback slider: 0f = untouched audio, 1f = maximum mid-channel
     * (vocal) attenuation. No rebuild needed — [MidSideVocalProcessor] reads this live on the
     * audio thread on every buffer, so it responds within one buffer's worth of latency.
     */
    fun setVocalAttenuation(amount: Float) {
        vocalAttenuation = amount.coerceIn(0f, 1f)
    }

    /** R12: the bytes ExoPlayer reads from the local proxy, per song (first byte, preloads). */
    private val streamTransferListener = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

        // The last read's URI and the Spotify id in it (null: not a proxy read). A load reads
        // through the same DataSpec many times, so a read costs one reference check and no
        // allocation; the id is parsed again only when another load starts reading. Shared by
        // both players' loader threads, hence one volatile immutable pair.
        @Volatile
        private var lastRead: ProxyRead? = null

        // Loader thread, once per read: one short lock in StreamStartTimings for proxy reads.
        override fun onBytesTransferred(
            source: DataSource,
            dataSpec: DataSpec,
            isNetwork: Boolean,
            bytesTransferred: Int
        ) {
            val uri = dataSpec.uri
            val read = lastRead?.takeIf { it.uri === uri }
                ?: ProxyRead(uri, proxySpotifyIdOf(uri)).also { lastRead = it }
            read.spotifyId?.let { StreamStartTimings.playerBytes(it, bytesTransferred) }
        }
    }

    private class ProxyRead(val uri: Uri, val spotifyId: String?)

    /** `http://127.0.0.1:<port>/spotify/<id>` → `<id>`; null for anything else. */
    private fun proxySpotifyIdOf(uri: Uri): String? {
        if (uri.host != "127.0.0.1") return null
        val path = uri.path ?: return null
        if (!path.startsWith(PROXY_SPOTIFY_PATH)) return null
        return path.substring(PROXY_SPOTIFY_PATH.length).substringBefore('/').takeIf { it.isNotEmpty() }
    }

    private fun streamStartKindFor(reason: Int): StreamStartTimings.Kind = when (reason) {
        Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> StreamStartTimings.Kind.SKIP
        Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> StreamStartTimings.Kind.AUTO
        Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> StreamStartTimings.Kind.REPEAT
        else -> StreamStartTimings.Kind.TAP
    }

    /** `spotify://<id>` → `<id>` (case-sensitive base62, so not via Uri.host). */
    private fun spotifyIdOf(uri: Uri): String? {
        if (uri.scheme != "spotify") return null
        return uri.toString().removePrefix("spotify://").substringBefore('/').substringBefore('?')
            .takeIf { it.isNotBlank() }
    }

    /**
     * What a `spotify://` item plays: with Spatial audio active, the song's local render when there is one (§6.3), else
     * the stream ([resolveStreamUri]). Only warms things up: no item is ever given a render's URI ([resolveMediaItem]);
     * an item's data source makes that choice at its first open ([newItemResolver]).
     */
    suspend fun resolveCloudUri(uri: Uri): Uri = withContext(Dispatchers.IO) {
        if (uri.scheme == "spotify") {
            spotifyIdOf(uri)?.let { id ->
                spatialStartResolver.get().renderAtStart(id)?.let { return@withContext it.first }
            }
        }
        resolveStreamUri(uri)
    }

    private fun isManifestUri(uri: Uri): Boolean = uri.path?.endsWith("/manifest.mpd") == true

    /**
     * What to read for [mediaItem] when its song comes in segments (Tidal's Atmos and largest editions): the manifest,
     * so that seeking works from the first tap. Null when it is read as one file: a render, a copy on this phone, or
     * any other stream.
     */
    private suspend fun segmentedItemFor(mediaItem: MediaItem): MediaItem? {
        val uri = mediaItem.localConfiguration?.uri ?: return null
        val spotifyId = spotifyIdOf(uri) ?: proxySpotifyIdOf(uri) ?: return null
        if (!spotifyStreamProxy.mayComeInSegments(spotifyId)) return null
        if (uri.scheme == "spotify") {
            if (spatialStartResolver.get().renderAtStart(spotifyId) != null) return null
            if (localTarget(spotifyId) != null) return null
        } else if (losslessStreamCache.isFullyCached(com.theveloper.pixelplay.data.cache.LosslessStreamCache.losslessKeyFor(spotifyId))) {
            // All of it is on this phone: nobody is asked, as in the item's own reading.
            return null
        }
        val prepared = withTimeoutOrNull(CLOUD_RESOLVE_TIMEOUT_MS) {
            spotifyStreamProxy.prepareStreamForPlayback(spotifyId, newStart = true)
        }
        val manifestUrl = prepared?.dashManifestUrl ?: return null
        // The stage must not take this for the render the song may have started on earlier.
        spatialStage.recordItem(spotifyId, null)
        noteAtmosRouting(spotifyId, prepared)
        return mediaItem.buildUpon()
            .setUri(Uri.parse(manifestUrl))
            .setMimeType(MimeTypes.APPLICATION_MPD)
            .setCustomCacheKey(null)
            .build()
    }

    /** Asked on a loader thread, right before the song is read as one file. Its lookup is normally at hand by then. */
    private fun comesInSegments(spotifyId: String): Boolean = runBlocking {
        spotifyStreamProxy.mayComeInSegments(spotifyId) &&
            withTimeoutOrNull(CLOUD_RESOLVE_TIMEOUT_MS) { spotifyStreamProxy.prepareStreamForPlayback(spotifyId) }?.dashManifestUrl != null
    }

    /** Tells the Spatial stage and, for the song playing now, the routing whether [prepared] is native Dolby Atmos. */
    private fun noteAtmosRouting(spotifyId: String, prepared: com.theveloper.pixelplay.data.spotify.SpotifyStreamProxy.PreparedPlaybackStream) {
        val atmosBypass = shouldBypassSpatialForFormat(prepared.audioCodecMimeType, prepared.codecs)
        spatialStage.recordNativeAtmos(spotifyId, atmosBypass)
        spatialStage.recordNativeAtmosUri(prepared.proxyUrl, atmosBypass)
        prepared.dashManifestUrl?.let { spatialStage.recordNativeAtmosUri(it, atmosBypass) }
        // If this track is already the active item on masterPlayer, apply live bypass immediately
        // without disturbing the currently playing track when preloading the next item in the queue.
        mainHandler.post {
            if (!isReleased && ::playerA.isInitialized) {
                val activeUri = playerA.currentMediaItem?.localConfiguration?.uri
                val activeId = activeUri?.let { spotifyIdOf(it) ?: proxySpotifyIdOf(it) }
                if (activeId == spotifyId) {
                    updateNativeDolbyAtmosRouting(
                        mimeType = prepared.audioCodecMimeType,
                        codecs = prepared.codecs,
                        reason = "stream resolved",
                    )
                }
            }
        }
    }

    /**
     * After a player error: true when the song's address is what failed and another one can be had, so preparing the
     * same song again is worth it. Segments are read straight from the source, so only this error tells of a refusal.
     */
    fun canRecoverSource(error: Throwable): Boolean {
        // A song that failed while it was loaded ahead says so only now that its turn has come. By now it may well be there.
        val failedAhead = SystemClock.elapsedRealtime() - lastMediaItemTransitionAtMs < FAILED_AHEAD_MS && hasNetwork()
        val causes = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
        if (causes.any { it is com.theveloper.pixelplay.data.cache.SourceChangedException }) return true
        val failed = causes.firstNotNullOfOrNull { it as? androidx.media3.datasource.HttpDataSource.HttpDataSourceException }
            ?: return failedAhead
        val status = (failed as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
        // Without a network no source can be blamed for its silence.
        if (status == null && !hasNetwork()) return false
        val uri = failed.dataSpec.uri
        if (status != null) {
            if (spotifyStreamProxy.onSegmentRefused(uri.toString())) return true
        } else if (spotifyStreamProxy.onSegmentUnreachable(uri.toString())) {
            return true
        }
        val proxyId = proxySpotifyIdOf(uri) ?: return false
        if (isManifestUri(uri)) {
            spotifyStreamProxy.onManifestRefused(proxyId)
            return true
        }
        return failedAhead || status in StreamLoadErrorPolicy.MOVED_ON
    }

    /**
     * Asked of the system at that moment. What the app's UI knows about the network is only current while it is open, and
     * songs also start from the car, a headset or a tile. "Validated" is not asked for: a VPN may keep Android's own probe from getting through.
     */
    fun hasNetwork(): Boolean {
        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        return connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    /**
     * For a song that is on the phone anyway: only a network known to lead somewhere is worth asking for something better.
     * On the Wi-Fi of a hotel or a plane before the sign-in every question takes its full time.
     */
    private fun hasWorkingNetwork(): Boolean {
        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        return connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    init {
        spotifyStreamProxy.hasNetwork = ::hasNetwork
    }

    private var stallWatchJob: Job? = null

    /**
     * A song that keeps buffering while its lossless source is up but silent, or too slow to be listened to, moves to
     * YouTube, from the same spot. Errors take care of the sources that say no; this is for those that say nothing.
     */
    private fun watchForStall() {
        stallWatchJob?.cancel()
        stallWatchJob = null
        if (stalledStreamId() == null) return
        val watched = playerA.currentMediaItem?.mediaId
        stallWatchJob = scope.launch {
            delay(STREAM_STALL_MS)
            while (true) {
                val id = stalledStreamId() ?: return@launch
                if (playerA.currentMediaItem?.mediaId != watched) return@launch
                if (hasNetwork() && spotifyStreamProxy.giveUpOnLossless(id, STREAM_STALL_MIN_AGE_MS)) {
                    com.theveloper.pixelplay.data.diagnostics.DiagnosticsLog.event("Stream", "no audio in time; the song moves to its next source")
                    // stop() keeps the queue and the position; prepare() asks for the source anew.
                    playerA.stop()
                    playerA.prepare()
                    return@launch
                }
                delay(STREAM_STALL_RECHECK_MS)
            }
        }
    }

    /** The streamed song the listener is waiting for right now, or null when nobody waits. */
    private fun stalledStreamId(): String? {
        if (isReleased || !::playerA.isInitialized || transitionRunning) return null
        if (!playerA.playWhenReady || playerA.playbackState != Player.STATE_BUFFERING) return null
        val uri = playerA.currentMediaItem?.localConfiguration?.uri ?: return null
        return spotifyIdOf(uri) ?: proxySpotifyIdOf(uri)
    }

    private data class ResolvedDataSpecTarget(
        val uri: Uri,
        val cacheKey: String? = null,
        val servedFromStreamCache: Boolean = false,
    )

    /**
     * Resolves a `spotify://<id>` URI into the exact target + optional Media3 LRU stream cache key:
     * 1. Explicit permanent Offline Downloads (`filesDir/downloads`) always win and bypass LRU cache.
     * 2. Fully cached lossless streams in Media3 `SimpleCache` play directly off disk (even offline).
     * 3. Live lossless streams route through the loopback proxy with `lossless:<id>` cache key so
     *    Media3 caches chunks bounded by the user's configured LRU storage cap (default 3 GB).
     * 4. Non-lossless fallback streams play through the proxy without entering the lossless LRU cache.
     * 5. When nobody has the song right now, a kept copy beats silence.
     *
     * [starts]: nothing of the song has been read yet, so it may come from any file.
     */
    private suspend fun resolvePlaybackTarget(uri: Uri, starts: Boolean): ResolvedDataSpecTarget = withContext(Dispatchers.IO) {
        if (uri.scheme != "spotify") return@withContext ResolvedDataSpecTarget(uri)

        val spotifyId = uri.toString().removePrefix("spotify://").substringBefore('/')
        localTarget(spotifyId, starts)?.let { return@withContext it }

        val prepared = spotifyStreamProxy.prepareStreamForPlayback(spotifyId, goesOn = !starts)
        if (starts && prepared?.hasSource != true) {
            audioCacheManager.getPlayableFileEntry(spotifyId)?.let {
                return@withContext ResolvedDataSpecTarget(Uri.fromFile(it.file))
            }
        }
        if (prepared == null) {
            Timber.tag("DualPlayerEngine").w("El proxy de Spotify no arrancó a tiempo")
            return@withContext ResolvedDataSpecTarget(uri)
        }
        // Read as one file when the queue came by here before, and now it comes in segments (Tidal was signed in again, say).
        // Glued together they can't be seeked: prepared again, the song is read through its manifest ([canRecoverSource]).
        if (starts && prepared.dashManifestUrl != null) {
            throw com.theveloper.pixelplay.data.cache.SourceChangedException("The song now comes in segments")
        }
        noteAtmosRouting(spotifyId, prepared)
        val key = prepared.cacheKey
        if (key != null && prepared.sourceTag != null) losslessStreamCache.claim(key, prepared.sourceTag)

        ResolvedDataSpecTarget(
            uri = Uri.parse(prepared.proxyUrl),
            cacheKey = key,
        )
    }

    /** What plays [spotifyId] from this phone (cases 1 and 2 above, or a kept copy nothing better is worth asking for); null: stream it. */
    private suspend fun localTarget(spotifyId: String, starts: Boolean = true): ResolvedDataSpecTarget? = withContext(Dispatchers.IO) {
        // In the middle of a song only the very file it began with can go on, and from the phone it does so without a network.
        val cachedEntry = audioCacheManager.getPlayableFileEntry(spotifyId)
            ?.takeIf { starts || spotifyStreamProxy.isReadingFileOf(spotifyId, it.file.length()) }
        if (cachedEntry != null && (cachedEntry.isPermanent || !starts)) {
            return@withContext ResolvedDataSpecTarget(Uri.fromFile(cachedEntry.file))
        }

        val losslessKey = com.theveloper.pixelplay.data.cache.LosslessStreamCache.losslessKeyFor(spotifyId)
        if (losslessStreamCache.isFullyCached(losslessKey)) {
            if (starts) spotifyStreamProxy.forgetBeginning(spotifyId)
            return@withContext ResolvedDataSpecTarget(
                uri = com.theveloper.pixelplay.data.cache.LosslessStreamCache.cachedUriFor(spotifyId),
                cacheKey = losslessKey,
                servedFromStreamCache = true,
            )
        }

        if (cachedEntry != null) {
            val shouldCheckLosslessUpgrade = !cachedEntry.isFinal &&
                hasWorkingNetwork() &&
                spotifyStreamProxy.isLosslessResolverActive()
            if (!shouldCheckLosslessUpgrade) {
                return@withContext ResolvedDataSpecTarget(Uri.fromFile(cachedEntry.file))
            }
        }
        null
    }

    /** The song's stream: its complete local copy, else the loopback proxy. Never a Spatial audio render. */
    private suspend fun resolveStreamUri(uri: Uri): Uri = withContext(Dispatchers.IO) {
        val uriString = uri.toString()

        if (uri.scheme != "spotify") return@withContext uri

        val spotifyId = uriString.removePrefix("spotify://").substringBefore('/')
        val cachedEntry = audioCacheManager.getPlayableFileEntry(spotifyId)
        if (cachedEntry != null) {
            val shouldCheckLosslessUpgrade = !cachedEntry.isFinal &&
                hasWorkingNetwork() &&
                spotifyStreamProxy.isLosslessResolverActive()
            if (!shouldCheckLosslessUpgrade) {
                return@withContext Uri.fromFile(cachedEntry.file)
            }
        }

        // If the track lives in the bounded Media3 LRU lossless stream cache, keep `spotify://`
        // so `newItemResolver()` attaches the `lossless:<id>` cache key (and gracefully re-resolves
        // if LRU eviction removes it before playback starts).
        val losslessKey = com.theveloper.pixelplay.data.cache.LosslessStreamCache.losslessKeyFor(spotifyId)
        if (losslessStreamCache.isFullyCached(losslessKey)) {
            return@withContext uri
        }

        if (!spotifyStreamProxy.ensureReady()) {
            Timber.tag("DualPlayerEngine").w("El proxy de Spotify no arrancó a tiempo")
            return@withContext cachedEntry?.let { Uri.fromFile(it.file) } ?: uri
        }

        val proxyUrl = spotifyStreamProxy.resolveUri(uriString)
        if (proxyUrl.isNullOrBlank()) return@withContext cachedEntry?.let { Uri.fromFile(it.file) } ?: uri

        Uri.parse(proxyUrl)
    }

    /**
     * [mediaItem] resolved ahead of its player (the crossfade player, a restored queue, the watch): a `spotify://` item
     * gets its stream baked in, but a song that starts on a Spatial audio render keeps `spotify://` ([withBakedStream]).
     */
    suspend fun resolveMediaItem(mediaItem: MediaItem): MediaItem {
        val uri = mediaItem.localConfiguration?.uri ?: return mediaItem
        val scheme = uri.scheme
        // Use CLOUD_PROXY_SCHEMES: http/https resolve directly via ExoPlayer and never
        // reach resolveCloudUri, so checking them wastes an IO dispatch.
        if (scheme !in CLOUD_PROXY_SCHEMES) return mediaItem
        val startsOnSpatial = withContext(Dispatchers.IO) {
            spotifyIdOf(uri)?.let { id -> spatialStartResolver.get().renderAtStart(id) } != null
        }
        if (startsOnSpatial) return mediaItem

        val spotifyId = spotifyIdOf(uri)
        if (spotifyId != null) {
            // A copy on this phone stays out of the item, which may outlive it: moved or removed, the song would fail. The
            // item's data source finds it at its first open ([localTarget]), and again wherever it is by then.
            val kept = audioCacheManager.getPlayableFileEntry(spotifyId)
            if (kept?.isPermanent == true) return mediaItem
            val prepared = withContext(Dispatchers.IO) {
                spotifyStreamProxy.prepareStreamForPlayback(spotifyId, newStart = true)
            }
            // Nobody has the song right now: the copy on this phone beats silence.
            if (kept != null && prepared?.hasSource != true) return mediaItem
            // Looked up ahead, so it starts at once; how to read it is decided when it is needed ([segmentedItemFor]).
            if (prepared?.dashManifestUrl != null) return mediaItem
        }

        return withBakedStream(
            mediaItem = mediaItem,
            uri = uri,
            startsOnRender = { false },
            streamUri = { resolveStreamUri(uri).takeIf { it.scheme != "file" } ?: uri },
        )
    }

    suspend fun prepareNext(target: TransitionTarget, startPositionMs: Long = 0L) {
        prepareNext(target.mediaItem, target.absoluteIndex, startPositionMs)
    }

    suspend fun prepareNext(mediaItem: MediaItem, startPositionMs: Long = 0L) {
        val preferredIndex = findMediaItemIndex(
            items = ensureQueueSnapshot(),
            mediaId = mediaItem.mediaId,
            preferAfterExclusive = resolveCurrentAbsoluteIndex(playerA.currentMediaItem ?: mediaItem, queueSnapshot)
        )
        prepareNext(mediaItem, preferredIndex, startPositionMs)
    }

    private suspend fun prepareNext(mediaItem: MediaItem, preferredAbsoluteIndex: Int, startPositionMs: Long = 0L) {
        try {
            val snapshot = ensureQueueSnapshot()
            val currentAbsoluteIndex = resolveCurrentAbsoluteIndex(playerA.currentMediaItem ?: mediaItem, snapshot)
            val targetIndex = when {
                preferredAbsoluteIndex in snapshot.indices &&
                    snapshot[preferredAbsoluteIndex].mediaId == mediaItem.mediaId -> preferredAbsoluteIndex
                else -> findMediaItemIndex(snapshot, mediaItem.mediaId, currentAbsoluteIndex)
            }
            val resolvedItem = resolveMediaItem(mediaItem)
            val auxiliaryPlayer = getOrCreateAuxiliaryPlayer()

            auxiliaryPlayer.stop()
            auxiliaryPlayer.clearMediaItems()

            if (targetIndex != C.INDEX_UNSET && snapshot.isNotEmpty()) {
                val count = snapshot.size
                val (start, end) = auxiliaryWindowBounds(targetIndex, count)
                val windowItems = ArrayList<MediaItem>(end - start)
                for (i in start until end) {
                    val item = snapshot[i]
                    windowItems.add(if (i == targetIndex) resolvedItem else item)
                }
                preparedWindowStartIndex = start
                preparedPlayerUsesWindowedQueue = count > MAX_AUXILIARY_TIMELINE_ITEMS
                auxiliaryPlayer.setMediaItems(windowItems, targetIndex - start, startPositionMs)
            } else {
                // Fallback for single item if not found in current timeline
                resetPreparedWindowState()
                auxiliaryPlayer.setMediaItem(resolvedItem)
                auxiliaryPlayer.seekTo(startPositionMs)
            }

            auxiliaryPlayer.prepare()
            auxiliaryPlayer.volume = 0f
            auxiliaryPlayer.pause()
        } catch (e: Exception) {
            resetPreparedWindowState()
            Timber.tag("TransitionDebug").e(e, "Failed to prepare next player")
        }
    }

    fun cancelNext() {
        hostDuck.abort("transition")
        val shouldPublishMasterPlayer = transitionRunning
        transitionJob?.cancel()
        transitionRunning = false
        resetPreparedWindowState()
        playerB?.takeIf { it.mediaItemCount > 0 }?.let { auxiliaryPlayer ->
            try {
                auxiliaryPlayer.stop()
                auxiliaryPlayer.clearMediaItems()
            } catch (e: Exception) { /* Ignore */ }
        }
        if (::playerA.isInitialized) {
            playerA.volume = 1f
            if (shouldPublishMasterPlayer) {
                onPlayerSwappedListeners.forEach { it(playerA) }
            }
        }
        incomingTrackReplayGainVolume = null
        setPauseAtEndOfMediaItems(false)
    }

    fun performTransition(settings: TransitionSettings) {
        // The overlap reads the master volume as the outgoing level: the host's duck gives it back first (and stops talking).
        hostDuck.abort("transition")
        transitionJob?.cancel()
        transitionRunning = true
        transitionStartedAtMs = SystemClock.elapsedRealtime()
        transitionJob = scope.launch {
            try {
                performOverlapTransition(settings)
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    Timber.tag("TransitionDebug").e(e, "Error performing transition")
                }
                playerA.volume = 1f
                setPauseAtEndOfMediaItems(false)
                playerB?.stop()
            } finally {
                transitionRunning = false
                // The new master may be waiting already, and doesn't say so again.
                watchForStall()
                lastTransitionFinishedAtMs = SystemClock.elapsedRealtime()
                if (transitionStartedAtMs > 0L) {
                    PerformanceMetrics.recordTiming(
                        PerformanceMetrics.Timings.TRANSITION,
                        SystemClock.elapsedRealtime() - transitionStartedAtMs
                    )
                    transitionStartedAtMs = 0L
                }
                onTransitionFinishedListeners.forEach { it() }
            }
        }
    }

    /** One of AutoMix's mixes is being played: every level that is written to a player now is its own, not the person's. */
    var isMixing = false
        private set

    /** Asked before a mix begins: Sing or a Spatial audio render owns the sound right now. */
    var mixBlocked: () -> Boolean = { false }

    /** AutoMix is switched on: like a party, it follows positions that offload reports too coarsely. */
    private var autoMixOn = false

    /** Main thread. */
    fun setAutoMixOn(on: Boolean) {
        if (autoMixOn == on) return
        autoMixOn = on
        if (isReleased || !::playerA.isInitialized || exactTimingSessions > 0) return
        if (on) cancelAudioOffloadFallback()
        applyOffloadMode(playerA, enabled = offloadAllowed)
        playerB?.let { applyOffloadMode(it, enabled = offloadAllowed) }
    }

    /**
     * AutoMix: a finished piece of sound takes the place of the end of this song and the beginning of the next ([MixHandOver]). The next song must be
     * prepared ([prepareNext]). [started] says whether the mix is really heard: if not, this song plays on untouched and another change is still possible.
     */
    fun performMix(mix: com.theveloper.pixelplay.data.automix.ReadyMix, started: (Boolean) -> Unit, ended: (MixEnd) -> Unit) {
        hostDuck.abort("transition")
        transitionJob?.cancel()
        transitionRunning = true
        transitionStartedAtMs = SystemClock.elapsedRealtime()
        transitionJob = scope.launch {
            val outgoing = playerA
            val incoming = playerB
            var end = MixEnd.NOT_STARTED
            var file: ExoPlayer? = null
            var said = false
            fun say(ok: Boolean) { if (!said) { said = true; started(ok) } }
            try {
                if (incoming != null && incoming.mediaItemCount > 0 && outgoing.isPlaying) {
                    isMixing = true
                    file = ExoPlayer.Builder(context).build().apply {
                        setAudioAttributes(Media3AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(), /* handleAudioFocus = */ false)
                        setWakeMode(C.WAKE_MODE_LOCAL)
                        // The same session as the song, so that the equalizer colours both alike.
                        outgoing.audioSessionId.takeIf { it > 0 }?.let { setAudioSessionId(it) }
                        volume = 0f
                        setMediaItem(MediaItem.fromUri(Uri.fromFile(mix.file)))
                        prepare()
                    }
                    incoming.repeatMode = outgoing.repeatMode
                    incoming.shuffleModeEnabled = outgoing.shuffleModeEnabled
                    outgoing.pauseAtEndOfMediaItems = true
                    incoming.pauseAtEndOfMediaItems = false
                    end = MixHandOver(
                        outgoing, incoming, file, mix, outgoing.volume.coerceIn(0f, 1f), { incomingTrackReplayGainVolume ?: 1f },
                        onTurn = { onTransitionDisplayPlayerListeners.forEach { it(incoming) } }, onStarted = { say(true) }, clock = SystemClock::elapsedRealtime,
                    ).run(this)
                }
                if (end == MixEnd.NEW_SONG && incoming != null) takeOver(outgoing, incoming) else { incoming?.pause(); setPauseAtEndOfMediaItems(false) }
            } finally {
                isMixing = false
                file?.release()
                transitionRunning = false
                watchForStall()
                lastTransitionFinishedAtMs = SystemClock.elapsedRealtime()
                if (end != MixEnd.NOT_STARTED) PerformanceMetrics.recordTiming(PerformanceMetrics.Timings.TRANSITION, SystemClock.elapsedRealtime() - transitionStartedAtMs)
                transitionStartedAtMs = 0L
                say(false)
                if (end != MixEnd.NOT_STARTED) onTransitionFinishedListeners.forEach { it() }
                ended(end)
            }
        }
    }

    private suspend fun performOverlapTransition(settings: TransitionSettings) {
        val auxiliaryPlayer = playerB
        if (auxiliaryPlayer == null || auxiliaryPlayer.mediaItemCount == 0) {
            playerA.volume = 1f
            setPauseAtEndOfMediaItems(false)
            return
        }

        if (!playerA.playWhenReady) {
            // Paused (by the user, or by an audio-focus loss) when the fade was due, e.g. a scrub
            // into the last seconds. A crossfade must not un-pause playback: let the song end on
            // its own and advance gaplessly after the user resumes.
            playerA.volume = 1f
            setPauseAtEndOfMediaItems(false)
            return
        }

        if (auxiliaryPlayer.playbackState == Player.STATE_IDLE) auxiliaryPlayer.prepare()
        if (auxiliaryPlayer.playbackState == Player.STATE_BUFFERING) {
            // Not beyond the end of the song that plays: there it pauses itself, and nothing would go on.
            val leftMs = ((playerA.duration - playerA.currentPosition) / playerA.playbackParameters.speed).toLong() - 200L
            if (!awaitPlayerReady(auxiliaryPlayer, minOf(3000L, leftMs))) {
                playerA.volume = 1f
                setPauseAtEndOfMediaItems(false)
                return
            }
        }

        val outgoingStartVolume = playerA.volume.coerceIn(0f, 1f)
        auxiliaryPlayer.volume = 0f
        if (!playerA.isPlaying && playerA.playbackState == Player.STATE_READY) playerA.play()
        auxiliaryPlayer.playWhenReady = true
        auxiliaryPlayer.play()

        val outgoingPlayer = playerA
        val incomingPlayer = auxiliaryPlayer

        incomingPlayer.repeatMode = outgoingPlayer.repeatMode
        incomingPlayer.shuffleModeEnabled = outgoingPlayer.shuffleModeEnabled
        outgoingPlayer.pauseAtEndOfMediaItems = true
        incomingPlayer.pauseAtEndOfMediaItems = false
        onTransitionDisplayPlayerListeners.forEach { it(incomingPlayer) }

        val duration = settings.durationMs.toLong().coerceAtLeast(500L)
        val stepMs = 32L
        val startedAtMs = SystemClock.elapsedRealtime()

        while (true) {
            val elapsed = (SystemClock.elapsedRealtime() - startedAtMs).coerceAtMost(duration)
            val progress = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
            val volIn = envelope(progress, settings.curveIn)
            val volOut = 1f - envelope(progress, settings.curveOut)
            val incomingTarget = incomingTrackReplayGainVolume ?: 1f
            incomingPlayer.volume = (volIn * incomingTarget).coerceIn(0f, 1f)
            outgoingPlayer.volume = (volOut * outgoingStartVolume).coerceIn(0f, 1f)

            if (elapsed >= duration) break
            delay(stepMs)
        }

        takeOver(outgoingPlayer, incomingPlayer)
    }

    /** The incoming player is the master from here on; the outgoing one is emptied and kept for the next change. */
    private fun takeOver(outgoingPlayer: ExoPlayer, incomingPlayer: ExoPlayer) {
        outgoingPlayer.volume = 0f
        incomingPlayer.volume = incomingTrackReplayGainVolume ?: 1f
        incomingTrackReplayGainVolume = null

        removeMasterPlayerListeners(outgoingPlayer)

        playerA = incomingPlayer
        playerB = outgoingPlayer
        // Only the master preloads its next item; the auxiliary player never does.
        applyNextItemPreload(outgoingPlayer, enabled = false)
        applyNextItemPreload(incomingPlayer, nextItemPreloadEnabled)
        activeWindowStartIndex = preparedWindowStartIndex
        activePlayerUsesWindowedQueue = preparedPlayerUsesWindowedQueue
        resetPreparedWindowState()

        playerA.pauseAtEndOfMediaItems = false
        playerB?.pauseAtEndOfMediaItems = false
        addMasterPlayerListeners(playerA)
        if (playerA.playWhenReady) requestAudioFocus()

        // R12: the new master never reports a transition for the song it already plays, so
        // the timings would still think the old song is current and count the rest of this
        // one's loading as a "preload" of it. Record the hand-over (0 ms, it was audible).
        val incomingStreamId = playerA.currentMediaItem?.localConfiguration?.uri
            ?.takeIf { it.scheme in CLOUD_PROXY_SCHEMES }
            ?.let { spotifyIdOf(it) }
        if (incomingStreamId != null) {
            StreamStartTimings.begin(incomingStreamId, StreamStartTimings.Kind.CROSSFADE, alreadyPlaying = true)
        } else {
            StreamStartTimings.cancel()
        }

        onPlayerSwappedListeners.forEach { it(playerA) }
        _activeAudioSessionId.value = playerA.audioSessionId

        playerB?.pause()
        playerB?.stop()
        playerB?.clearMediaItems()

        setPauseAtEndOfMediaItems(false)
    }

    private fun ensureQueueSnapshot(): List<MediaItem> {
        // Single guard: isEmpty() short-circuits the windowed-queue size check, so
        // refreshQueueSnapshotFromMaster() is called at most once per invocation.
        if (queueSnapshot.isEmpty() ||
            (!activePlayerUsesWindowedQueue && queueSnapshot.size != playerA.mediaItemCount)
        ) {
            refreshQueueSnapshotFromMaster(windowStartIndex = 0, usesWindowedQueue = false)
        }
        return queueSnapshot
    }

    private fun refreshQueueSnapshotFromMaster(windowStartIndex: Int, usesWindowedQueue: Boolean) {
        if (!::playerA.isInitialized) return

        val count = playerA.mediaItemCount
        if (count <= 0) {
            queueSnapshot = emptyList()
            activeWindowStartIndex = 0
            activePlayerUsesWindowedQueue = false
            return
        }

        val items = ArrayList<MediaItem>(count)
        for (i in 0 until count) {
            items.add(playerA.getMediaItemAt(i))
        }

        queueSnapshot = items
        activeWindowStartIndex = windowStartIndex
        activePlayerUsesWindowedQueue = usesWindowedQueue
    }

    private fun resolveCurrentAbsoluteIndex(mediaItem: MediaItem, snapshot: List<MediaItem>): Int {
        if (snapshot.isEmpty()) return C.INDEX_UNSET

        val playerIndex = playerA.currentMediaItemIndex
        if (activePlayerUsesWindowedQueue) {
            val absoluteIndex = activeWindowStartIndex + playerIndex
            if (absoluteIndex in snapshot.indices &&
                snapshot[absoluteIndex].mediaId == mediaItem.mediaId
            ) {
                return absoluteIndex
            }
        } else if (playerIndex in snapshot.indices &&
            snapshot[playerIndex].mediaId == mediaItem.mediaId
        ) {
            return playerIndex
        }

        return findMediaItemIndex(snapshot, mediaItem.mediaId, preferAfterExclusive = C.INDEX_UNSET)
    }

    private fun findMediaItemIndex(
        items: List<MediaItem>,
        mediaId: String,
        preferAfterExclusive: Int
    ): Int {
        var fallback = C.INDEX_UNSET
        for (i in items.indices) {
            if (items[i].mediaId == mediaId) {
                if (preferAfterExclusive != C.INDEX_UNSET && i > preferAfterExclusive) return i
                if (fallback == C.INDEX_UNSET) fallback = i
            }
        }
        return fallback
    }

    private fun auxiliaryWindowBounds(targetIndex: Int, count: Int): Pair<Int, Int> {
        if (count <= MAX_AUXILIARY_TIMELINE_ITEMS) return 0 to count

        val halfWindow = MAX_AUXILIARY_TIMELINE_ITEMS / 2
        var start = (targetIndex - halfWindow).coerceAtLeast(0)
        var end = (start + MAX_AUXILIARY_TIMELINE_ITEMS).coerceAtMost(count)
        start = (end - MAX_AUXILIARY_TIMELINE_ITEMS).coerceAtLeast(0)
        return start to end
    }

    private fun resetPreparedWindowState() {
        preparedWindowStartIndex = 0
        preparedPlayerUsesWindowedQueue = false
    }

    private suspend fun awaitPlayerReady(player: ExoPlayer, timeoutMs: Long): Boolean {
        if (player.playbackState == Player.STATE_READY) return true
        return kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState != Player.STATE_BUFFERING) {
                            player.removeListener(this)
                            if (cont.isActive) cont.resume(playbackState == Player.STATE_READY)
                        }
                    }
                }
                player.addListener(listener)
                cont.invokeOnCancellation { player.removeListener(listener) }
            }
        } ?: false
    }


    fun release() {
        hostDuck.abort("release")
        unregisterUsbDacMonitor()
        _activeAudioFormat.value = null
        _preferredUsbDacName.value = null
        nativeDolbyAtmosActive = false
        _nativeDolbyAtmosActive.value = false
        spatialStage.setNativeAtmosBypass(false)
        transitionJob?.cancel()
        preResolutionJob?.cancel()
        cancelAudioOffloadFallback()
        stallWatchJob?.cancel()
        scope.coroutineContext[Job]?.cancel()
        abandonAudioFocus()
        if (::playerA.isInitialized) {
            removeMasterPlayerListeners(playerA)
            onPlayerAboutToBeReleasedListener?.invoke(playerA)
            playerA.release()
        }
        playerB?.release()
        playerB = null
        spotifyStreamProxy.stop()
        isReleased = true
    }
}

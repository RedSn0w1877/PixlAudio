package com.theveloper.pixelplay.data.service

import android.app.AlarmManager
import android.app.BackgroundServiceStartNotAllowedException
import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.graphics.Bitmap
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.theveloper.pixelplay.PixelPlayApplication
import com.theveloper.pixelplay.MainActivity
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.diagnostics.PerformanceMetrics
import com.theveloper.pixelplay.data.model.PlayerInfo
import com.theveloper.pixelplay.data.model.PlaybackQueueItemSnapshot
import com.theveloper.pixelplay.data.model.PlaybackQueueSnapshot
import com.theveloper.pixelplay.data.preferences.EqualizerPreferencesRepository
import com.theveloper.pixelplay.data.preferences.ThemePreferencesRepository
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.stream.CloudStreamUris
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.service.player.CrossfadeRequest
import com.theveloper.pixelplay.data.service.player.DualPlayerEngine
import com.theveloper.pixelplay.data.service.player.PlaybackErrorSkipPolicy
import com.theveloper.pixelplay.data.service.player.PlayerTransport
import com.theveloper.pixelplay.data.service.player.TransitionController
import com.theveloper.pixelplay.ui.glancewidget.PlayerActions
import com.theveloper.pixelplay.utils.AlbumArtUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import com.theveloper.pixelplay.data.equalizer.EqualizerManager
import com.theveloper.pixelplay.data.equalizer.EqualizerPreset
import com.theveloper.pixelplay.data.model.WidgetThemeColors
import com.theveloper.pixelplay.data.preferences.AlbumArtColorAccuracy
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemeProcessor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import com.theveloper.pixelplay.data.preferences.ThemePreference
import com.theveloper.pixelplay.data.preferences.AccentColor
import com.theveloper.pixelplay.ui.theme.AccentColorSchemes
import com.theveloper.pixelplay.data.service.auto.AutoMediaBrowseTree
import com.theveloper.pixelplay.data.service.wear.buildWearThemePalette
import com.theveloper.pixelplay.data.service.wear.WearStatePublisher
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import com.theveloper.pixelplay.shared.WearIntents
import com.theveloper.pixelplay.utils.ArtworkTransportSanitizer
import com.theveloper.pixelplay.data.diagnostics.DiagnosticsLog
import com.theveloper.pixelplay.utils.MediaItemBuilder
import com.theveloper.pixelplay.di.AppScope
import com.theveloper.pixelplay.presentation.viewmodel.ListeningStatsTracker
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision

import javax.inject.Inject
import androidx.core.net.toUri

// Acciones personalizadas para compatibilidad con el widget existente

suspend fun loadArtworkBytesViaCoil(context: Context, uri: Uri): ByteArray? {
    val appContext = context.applicationContext
    val request = ImageRequest.Builder(appContext)
        .data(uri)
        .size(
            ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx,
            ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx,
        )
        .precision(Precision.INEXACT)
        .allowHardware(false)
        .memoryCachePolicy(CachePolicy.ENABLED)
        .networkCachePolicy(CachePolicy.ENABLED)
        .build()

    return runCatching {
        val drawable = appContext.imageLoader.execute(request).drawable ?: return@runCatching null
        val fallbackSizePx = ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx
        val bitmap = drawable.toBitmap(
            width = drawable.intrinsicWidth.takeIf { it > 0 } ?: fallbackSizePx,
            height = drawable.intrinsicHeight.takeIf { it > 0 } ?: fallbackSizePx,
            config = Bitmap.Config.ARGB_8888,
        )
        val encodedBytes = ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
            output.toByteArray()
        }
        ArtworkTransportSanitizer.sanitizeEncodedBytes(
            data = encodedBytes,
            config = ArtworkTransportSanitizer.WIDGET_CONFIG,
        )
    }.getOrElse { error ->
        Timber.tag("MusicService_PixelPlay").w(error, "Artwork read failed via Coil for uri=%s", uri)
        null
    }
}

/**
 * The direction a blocked-artist song is skipped in. A queue that was just replaced (or lost its
 * current item) lands on an index unrelated to the previous one, so comparing indices would send
 * a freshly started queue backwards (and pause it at index 0): those transitions always go forward.
 */
internal fun isBlockedSkipForward(
    reason: Int?,
    shuffleEnabled: Boolean,
    lastIndex: Int,
    currentIndex: Int
): Boolean =
    reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
        reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED ||
        shuffleEnabled ||
        lastIndex < 0 ||
        currentIndex >= lastIndex

/**
 * Whether the restored queue starts playing. A play press that reached the still-empty player
 * before the restore (widget, headset button on a cold start) is the user's latest intent and
 * wins over the state the queue was saved in.
 *
 * A queue saved as playing only resumes by itself when it was saved moments ago
 * ([RESTORE_PLAYING_MAX_AGE_MS]): after a crash, an OOM kill or installing an update over a playing
 * app, opening the app hours later must not start audio on its own.
 */
internal fun shouldPlayRestoredQueue(
    snapshotWasPlaying: Boolean,
    keepPlayingInBackground: Boolean,
    playPressedBeforeRestore: Boolean,
    snapshotAgeMs: Long = 0L,
): Boolean =
    (snapshotWasPlaying && keepPlayingInBackground && snapshotAgeMs in 0L..RESTORE_PLAYING_MAX_AGE_MS) ||
        playPressedBeforeRestore

internal const val RESTORE_PLAYING_MAX_AGE_MS = 120_000L

@UnstableApi
@AndroidEntryPoint
class MusicService : MediaLibraryService() {

    @Inject
    lateinit var engine: DualPlayerEngine
    @Inject
    lateinit var controller: TransitionController
    @Inject
    lateinit var musicRepository: MusicRepository
    @Inject
    lateinit var spotifyStreamProxy: com.theveloper.pixelplay.data.spotify.SpotifyStreamProxy
    @Inject
    lateinit var poTokenProvider: dagger.Lazy<com.theveloper.pixelplay.data.youtube.potoken.PixelPlayPoTokenProvider>
    @Inject
    lateinit var audioCacheManager: com.theveloper.pixelplay.data.cache.AudioCacheManager
    @Inject
    lateinit var streamNetworkConditions: com.theveloper.pixelplay.data.stream.StreamNetworkConditions
    @Inject
    lateinit var automaticStudioManager: com.theveloper.pixelplay.data.worker.AutomaticStudioManager
    @Inject
    lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject
    lateinit var equalizerPreferencesRepository: EqualizerPreferencesRepository
    @Inject
    lateinit var themePreferencesRepository: ThemePreferencesRepository
    @Inject
    lateinit var equalizerManager: EqualizerManager
    @Inject
    lateinit var colorSchemeProcessor: ColorSchemeProcessor
    @Inject
    lateinit var autoMediaBrowseTree: AutoMediaBrowseTree
    @Inject
    lateinit var wearStatePublisher: WearStatePublisher
    @Inject
    lateinit var replayGainManager: com.theveloper.pixelplay.data.media.ReplayGainManager
    @Inject
    lateinit var listeningStatsTracker: ListeningStatsTracker
    @Inject
    @AppScope
    lateinit var appScope: CoroutineScope
    @Inject
    lateinit var spotifyConnectController: com.theveloper.pixelplay.data.spotify.connect.SpotifyConnectController
    @Inject
    lateinit var listeningShare: com.theveloper.pixelplay.presentation.viewmodel.ListeningShareStateHolder
    @Inject
    lateinit var mediaSessionTokenHolder: MediaSessionTokenHolder
    @Inject
    lateinit var blockedArtistsRepository: com.theveloper.pixelplay.data.blocking.BlockedArtistsRepository
    @Inject
    lateinit var musicHaptics: com.theveloper.pixelplay.data.haptics.MusicHapticsEngine
    @Inject
    lateinit var singClipEvents: com.theveloper.pixelplay.data.service.player.SingClipEvents
    @Inject
    lateinit var spatialSettingsRepository: com.theveloper.pixelplay.data.spatial.SpatialSettingsRepository
    @Inject
    lateinit var spatialPlayback: com.theveloper.pixelplay.data.spatial.SpatialPlayback
    // The same singleton as [spatialPlayback], with the service-side hooks (items, Sing, swaps).
    @Inject
    lateinit var realSpatialPlayback: com.theveloper.pixelplay.data.spatial.playback.RealSpatialPlayback
    // Autoplay (docs/brain-spec.md, 7.1): tops the queue up when two or fewer tracks are left.
    @Inject
    lateinit var autoplayController: com.theveloper.pixelplay.data.service.player.AutoplayController

    // Music brain stage 5: tempo and loudness measured from a window of the decoded audio (docs/brain-spec.md, 3.3).
    @Inject
    lateinit var audioMeasurer: com.theveloper.pixelplay.data.brain.AudioMeasurer

    /** The track that plays and the next one, from the FULL queue (the active player may hold a window of it). */
    private fun audioMeasureTargets(): List<MediaItem> {
        val queue = engine.getFullQueue()
        val index = engine.getCurrentAbsoluteIndex()
        if (index < 0 || index >= queue.size) return emptyList()
        return queue.subList(index, minOf(queue.size, index + com.theveloper.pixelplay.data.brain.AudioMeasurer.MAX_TARGETS)).toList()
    }

    private val autoplayHost by lazy {
        object : com.theveloper.pixelplay.data.service.player.AutoplayController.Host {
            override val scope: CoroutineScope get() = serviceScope
            override fun remoteOutput(): com.theveloper.pixelplay.data.service.player.AutoplayPolicy.RemoteOutput = when {
                castSyncCoordinator.currentRemoteMediaClient() != null ->
                    com.theveloper.pixelplay.data.service.player.AutoplayPolicy.RemoteOutput.CAST
                connectSessionPlayer != null ->
                    com.theveloper.pixelplay.data.service.player.AutoplayPolicy.RemoteOutput.CONNECT
                else -> com.theveloper.pixelplay.data.service.player.AutoplayPolicy.RemoteOutput.NONE
            }

            override suspend fun playableOnRemote(items: List<MediaItem>): BooleanArray =
                if (castSyncCoordinator.currentRemoteMediaClient() != null) castAutoplayBridge.playable(items)
                else spotifyConnectController.canPlay(items)
            override fun isRestoringQueue(): Boolean = isRestoringPlaybackSnapshot
            override fun castQueue(): com.theveloper.pixelplay.data.service.player.AutoplayController.CastQueue? =
                castAutoplayBridge.queue()
        }
    }

    /**
     * The MediaSession's player while a Spotify Connect session runs (wrapping the local player,
     * which stays paused with its queue). Null the rest of the time.
     */
    private var connectSessionPlayer: com.theveloper.pixelplay.data.service.player.SpotifyConnectSessionPlayer? = null

    // ReplayGain volume-normalization state + logic, extracted to a standalone
    // component. Lazily built so the Hilt-injected engine/replayGainManager and the
    // service scope are ready before first use (first playback event).
    private val replayGainProcessor by lazy {
        ReplayGainProcessor(
            engine = engine,
            replayGainManager = replayGainManager,
            scope = serviceScope,
            currentSessionMediaItem = { mediaSession?.player?.currentMediaItem },
            // Spatial audio's level rule (§6.3 "Level"): the normalisation gain gets the headroom back, capped at 1.
            spatialLift = { realSpatialPlayback.levelLift },
        )
    }

    // Mirrors a rendered instrumental in lockstep with the main player so the "Magic
    // Instrumentalize" toggle crossfades volume instead of hard-swapping the media item — see
    // the class doc for why it never touches audio focus or the MediaSession.
    private val instrumentalCrossfadeController by lazy {
        com.theveloper.pixelplay.data.service.player.InstrumentalCrossfadeController(
            context = this,
            scope = serviceScope,
            // Same audio session as the main player, so the equalizer and effects reach the instrumental.
            audioSessionIdProvider = { engine.getAudioSessionId() },
            // A next-song overlap fades the instrumental out with the incoming player.
            isTransitionRunning = { engine.isTransitionRunning() },
            incomingVolumeTarget = { engine.incomingTrackReplayGainVolume ?: 1f },
            // A Sing preview clip ran out (or a seek left it): the Sing button goes back to waiting for the full one.
            onClipLeft = { songId -> singClipEvents.clipLeft(songId) },
            // Spatial audio pauses while Sing's instrumental is heard (§6.3).
            onInstrumentalAudibleChanged = { realSpatialPlayback.onSingChanged() },
        )
    }

    // Spatial audio's mid-song swap to and from a cloud render (§6.3): a second silent player like Sing's, with its
    // own numbers (about 250 ms, the 20 s rule).
    private val spatialSwap by lazy {
        com.theveloper.pixelplay.data.service.player.SpatialRenditionSwap(
            context = this,
            scope = serviceScope,
            audioSessionIdProvider = { engine.getAudioSessionId() },
            isTransitionRunning = { engine.isTransitionRunning() },
            incomingVolumeTarget = { engine.incomingTrackReplayGainVolume ?: 1f },
            onAudibleChanged = { realSpatialPlayback.onSwapChanged() },
            // A level written while a render is heard became the render's: ReplayGain still learns the person's own
            // (it recognises its own writes), so the next song starts at it.
            onLevelAbsorbed = { replayGainProcessor.onPlayerVolumeChanged(it) },
        )
    }

    private val spatialHost by lazy {
        object : com.theveloper.pixelplay.data.spatial.playback.RealSpatialPlayback.Host {
            override val scope: CoroutineScope get() = serviceScope
            override val swap: com.theveloper.pixelplay.data.service.player.SpatialRenditionSwap get() = spatialSwap
            override fun mainPlayer(): Player = engine.masterPlayer
            override fun isRemote(): Boolean =
                connectSessionPlayer != null || castSyncCoordinator.currentRemoteMediaClient() != null
            override fun isSingAudible(): Boolean = instrumentalCrossfadeController.isCrossfadedToInstrumental
            override fun singOwnsVolume(): Boolean = instrumentalCrossfadeController.ownsMasterVolume
            override fun isTransitionRunning(): Boolean = engine.isTransitionRunning()
            override fun onLevelLiftChanged() {
                if (!instrumentalCrossfadeController.ownsMasterVolume) replayGainProcessor.onSpatialLiftChanged()
            }
            override fun playOriginalFromHere() {
                val player = engine.masterPlayer
                val item = player.currentMediaItem ?: return
                val index = player.currentMediaItemIndex
                val position = player.currentPosition
                // A new tag makes a new media source, so the item's data source decides its file again (the song is
                // off now: its stream, never the render). Same song, same place: not a song change for anyone.
                reopeningSongId = item.mediaId
                try {
                    player.replaceMediaItem(index, item.buildUpon().setTag(Any()).build())
                    player.seekTo(index, position)
                } finally {
                    reopeningSongId = null
                }
            }
        }
    }

    /** The song [RealSpatialPlayback.Host.playOriginalFromHere] is opening again (its transition is not a song change). */
    private var reopeningSongId: String? = null

    /** Sing or a Spatial audio render owns the main player's volume: ReplayGain must not write it. */
    private val alternateRenditionOwnsVolume: Boolean
        get() = instrumentalCrossfadeController.ownsMasterVolume || spatialSwap.ownsMasterVolume

    private var favoriteSongIds = emptySet<String>()
    private var mediaSession: MediaLibrarySession? = null
    private val controllerLastBrowsedParent = mutableMapOf<String, String>()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var keepPlayingInBackground = true
    private var isManualShuffleEnabled = false
    private var persistentShuffleEnabled = false
    // Holds the previous main-thread UncaughtExceptionHandler so we can restore it in onDestroy.
    private var previousMainThreadExceptionHandler: Thread.UncaughtExceptionHandler? = null
    // --- Counted Play State ---
    private var countedPlayActive = false
    private var countedPlayTarget = 0
    private var countedPlayCount = 0
    private var countedOriginalId: String? = null
    private var countedPlayListener: Player.Listener? = null
    private val alarmManager by lazy {
        getSystemService(Context.ALARM_SERVICE) as AlarmManager
    }
    private var endOfTrackTimerSongId: String? = null
    // Cast remote-session synchronization, extracted to a standalone coordinator.
    // Lazily built so the Hilt-injected listeningStatsTracker is ready before first use.
    private val castSyncCoordinator by lazy {
        CastSyncCoordinator(
            context = this,
            listeningStatsTracker = listeningStatsTracker,
            requestWidgetUpdate = { force -> widgetUpdateManager.requestFullUpdate(force) },
            // The phone's player is paused while casting: the receiver's status drives autoplay.
            onRemoteQueueEvent = { event ->
                when (event) {
                    com.theveloper.pixelplay.data.service.cast.CastAutoplayTrigger.Event.TRANSITION -> autoplayController.onTransition()
                    com.theveloper.pixelplay.data.service.cast.CastAutoplayTrigger.Event.QUEUE_ENDED -> autoplayController.onQueueEnded()
                    com.theveloper.pixelplay.data.service.cast.CastAutoplayTrigger.Event.NONE -> Unit
                }
            },
        )
    }

    // Autoplay on a Cast device: its queue, and which picks it can play (their stream resolves).
    private val castAutoplayBridge by lazy {
        com.theveloper.pixelplay.data.service.cast.CastAutoplayBridge(
            session = { castSyncCoordinator.currentSession() },
            contentResolver = contentResolver,
            prepareStream = { trackId -> spotifyStreamProxy.prepareForRelay(trackId) },
        )
    }
    // Glance widget + Wear OS update pipeline, extracted to a standalone manager.
    // State assembly (buildPlayerInfo / resolveCurrentMediaIdForWear) stays here and
    // is supplied as callbacks; the manager owns debounce, diffing and rendering.
    private val widgetUpdateManager by lazy {
        WidgetUpdateManager(
            context = applicationContext,
            scope = serviceScope,
            wearStatePublisher = wearStatePublisher,
            buildPlayerInfo = { includeWearState -> buildPlayerInfo(includeWearState) },
            resolveCurrentMediaIdForWear = { resolveCurrentMediaIdForWear() },
        )
    }
    private var playbackSnapshotPersistJob: Job? = null
    // The last snapshot this service wrote (savedAtEpochMs cleared), so a debounced persist that
    // would store the same queue, position and flags again is skipped. Null forces the next write.
    @Volatile
    private var lastPersistedPlaybackSnapshot: PlaybackQueueSnapshot? = null
    private var playbackSnapshotUnloadWriteJob: Job? = null
    private var isRestoringPlaybackSnapshot = false
    private var isPlaybackUnloadInProgress = false
    // What to do when a song fails to play: move on to the next one, but not through a whole
    // queue of failures (offline, YouTube blocked).
    private val playbackErrorSkipPolicy = PlaybackErrorSkipPolicy()
    private val audioManager by lazy {
        getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    private var headsetReconnectCallback: AudioDeviceCallback? = null
    private var shouldResumeAfterHeadsetReconnect = false
    private var lastNoisyPauseRealtimeMs = 0L
    private var resumeOnHeadsetReconnectEnabled = false
    private var pauseOnVolumeZeroEnabled = false
    private var temporaryForegroundStartedInOnCreate = false

    // Observes the device's media stream volume and pauses playback when it
    // reaches 0, if the user has enabled the "pause on volume zero" preference.
    private val systemVolumeObserver by lazy {
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (!pauseOnVolumeZeroEnabled) return
                val streamVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (streamVolume == 0) {
                    val player = mediaSession?.player ?: engine.masterPlayer
                    if (player.isPlaying) {
                        player.pause()
                        Timber.tag(TAG).d("pauseOnVolumeZero: paused because system media volume reached 0")
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "MusicService_PixelPlay"
        const val NOTIFICATION_ID = 101
        const val ACTION_SLEEP_TIMER_EXPIRED = "com.theveloper.pixelplay.ACTION_SLEEP_TIMER_EXPIRED"
        const val EXTRA_FORCE_FOREGROUND_ON_START =
            "com.theveloper.pixelplay.extra.FORCE_FOREGROUND_ON_START"
        // Queue/index/flags snapshot is only used for restore on process death. A full-queue
        // JSON+DataStore rewrite on every Media3 event (track transition fires 3-4 listeners
        // within ~200ms) is unnecessary work. 1500ms coalesces those without harming restore.
        private const val PLAYBACK_SNAPSHOT_DEBOUNCE_MS = 1500L
        private const val MEDIA_SESSION_BUTTON_DEBOUNCE_MS = 250L
        private const val DEFERRED_SERVICE_STARTUP_WORK_DELAY_MS = 1_000L
        private const val PAUSED_RESTORE_PREPARE_QUEUE_LIMIT = 50
        private val pendingMediaButtonForegroundStarts = AtomicInteger(0)

        private const val APP_PACKAGE_PREFIX = "com.theveloper.pixelplay"
        private val BLOCKED_WEAR_CONTROLLER_PREFIXES = listOf(
            "com.google.android.wearable",
            "com.google.android.clockwork",
            "com.google.android.apps.wearable",
            "com.google.android.apps.wear.companion",
            "com.samsung.android.app.watchmanager",
            "com.mobvoi.wear",
        )
        private val WEAR_HINT_KEY_MARKERS = listOf(
            "wear",
            "clockwork",
            "companion",
            "node",
            "remote_device",
        )
        private const val AUTO_CONTEXT_RECENT = "recent"
        private const val AUTO_CONTEXT_FAVORITES = "favorites"
        private const val AUTO_CONTEXT_ALL_SONGS = "all_songs"
        private const val AUTO_CONTEXT_ALBUM = "album"
        private const val AUTO_CONTEXT_ARTIST = "artist"
        private const val AUTO_CONTEXT_PLAYLIST = "playlist"
        private const val DEFAULT_STREAM_BUFFER_SIZE = 8 * 1024
        private const val WIDGET_ART_FAILURE_RETRY_MS = 30_000L
        private const val HEADSET_RECONNECT_RESUME_WINDOW_MS = 15_000L

        fun markPendingMediaButtonForegroundStart() {
            pendingMediaButtonForegroundStarts.incrementAndGet()
        }

        fun unmarkPendingMediaButtonForegroundStart() {
            while (true) {
                val currentCount = pendingMediaButtonForegroundStarts.get()
                if (currentCount <= 0) return
                if (pendingMediaButtonForegroundStarts.compareAndSet(currentCount, currentCount - 1)) {
                    return
                }
            }
        }

        private fun consumePendingMediaButtonForegroundStart(): Boolean {
            while (true) {
                val currentCount = pendingMediaButtonForegroundStarts.get()
                if (currentCount <= 0) return false
                if (pendingMediaButtonForegroundStarts.compareAndSet(currentCount, currentCount - 1)) {
                    return true
                }
            }
        }
    }

    private val playerSwapListener: (Player) -> Unit = { newPlayer ->
        publishMediaSessionPlayer(newPlayer, "Swapped MediaSession player to new instance.")
        // A rebuilt player (Hi-Fi toggle, offload fallback) must stay silent under a playing instrumental,
        // before ReplayGain sets its level.
        instrumentalCrossfadeController.onMainPlayerSwapped(mediaSession?.player ?: newPlayer)
        spatialSwap.onMainPlayerSwapped(newPlayer)
        replayGainProcessor.prepareForTransition(newPlayer)
    }

    private val transitionDisplayPlayerListener: (Player) -> Unit = { displayPlayer ->
        // The track the hand-over is leaving. If the hand-over is cancelled, the engine publishes its
        // player again, and that must not read as "the incoming track played out" (see below).
        val leavingId = (mediaSession?.player ?: engine.masterPlayer).currentMediaItem?.mediaId
        brainHandOverFromId = leavingId?.takeIf { it != displayPlayer.currentMediaItem?.mediaId }
        publishMediaSessionPlayer(
            displayPlayer,
            "Published incoming crossfade player to MediaSession."
        )
        replayGainProcessor.prepareForTransition(displayPlayer)
    }

    private val transitionFinishedListener: () -> Unit = {
        // The next song took over: the instrumental of the one before has played out (before ReplayGain
        // sets the new player's level, so that write is not taken for the instrumental's).
        instrumentalCrossfadeController.onTransitionFinished(mediaSession?.player ?: engine.masterPlayer)
        spatialSwap.onTransitionFinished(engine.masterPlayer)
        // Spatial audio follows the hand-over: the new master never reports a transition for the song it already
        // plays, so without this the song's rendition, request and status stayed the last song's. (Not when the
        // incoming player is published: the master, the player swaps act on, is still the outgoing one then. A
        // cancelled overlap leaves the song as it was, and this changes nothing.) Before ReplayGain, so its write
        // gets the new song's level lift.
        engine.masterPlayer.currentMediaItem.let { item ->
            realSpatialPlayback.onItemChanged(item?.mediaId, spotifyIdOf(item), item?.localConfiguration?.uri?.toString())
        }
        replayGainProcessor.onTransitionFinished()
        brainHandOverFromId = null
        // An Autoplay top-up held back during the hand-over goes in now.
        autoplayController.onTransitionFinished()
    }

    private fun publishMediaSessionPlayer(requestedPlayer: Player, logMessage: String) {
        val session = mediaSession ?: return
        val player = sessionPlayerFor(requestedPlayer)
        val oldPlayer = session.player
        if (oldPlayer !== player) {
            oldPlayer.removeListener(playerListener)
            session.player = player
            player.addListener(playerListener)
            // The new player only reports changes; what it does already has to be asked.
            PlaybackActivityTracker.setPlaybackWanted(player.hasForegroundPlaybackIntent())
            nextStreamWarmupJob?.cancel()
            nextStreamWarmupJob = null
            nextStreamWarmupKey = null
        }

        automaticStudioManager.onSongChanged(player.currentMediaItem?.mediaId)
        updateNextStreamPrefetch()
        Timber.tag("MusicService").d(logMessage)
        // A published player on another song is the crossfade hand-over: the old track played out.
        // Unless it is the track the hand-over was leaving: then the hand-over was cancelled (a queue
        // edit or a repeat toggle during the fade, a new play). The incoming track was heard for a
        // second or two and did not "finish"; it ends with no reason, which counts for nothing. The
        // old track's play was already closed as finished when the fade began, so the rest of it is
        // marked not to be counted a second time.
        val publishedId = player.currentMediaItem?.mediaId
        val cancelledHandOver = com.theveloper.pixelplay.data.brain.PlayReasons.isCancelledHandOver(
            leavingMediaId = brainHandOverFromId,
            publishedMediaId = publishedId,
        )
        if (cancelledHandOver) brainHandOverFromId = null
        syncLocalListeningStatsFromPlayer(
            player,
            reasons = if (cancelledHandOver) {
                com.theveloper.pixelplay.data.brain.PlayReasons.forCancelledHandOver()
            } else {
                com.theveloper.pixelplay.data.brain.PlayReasons.forHandOver(
                    com.theveloper.pixelplay.data.brain.BrainExtras.isEngineOwned(player.currentMediaItem?.mediaMetadata?.extras)
                )
            },
        )
        if (cancelledHandOver && publishedId != null) {
            listeningStatsTracker.markFlag(publishedId, com.theveloper.pixelplay.brain.EventFlags.LEARN_EXCLUDED)
        }
        widgetUpdateManager.requestFullUpdate(true)
        refreshMediaSessionUi(session)
    }

    /**
     * While a Spotify Connect session runs every player the engine publishes is wrapped, so a swap
     * under an active session (rare: the local player stays paused) keeps the device in control.
     */
    private fun sessionPlayerFor(player: Player): Player {
        val wrapper = connectSessionPlayer ?: return player
        if (player === wrapper) return wrapper
        wrapper.release()
        return com.theveloper.pixelplay.data.service.player.SpotifyConnectSessionPlayer(player, spotifyConnectController)
            .also { connectSessionPlayer = it }
    }

    /** Swaps the Spotify Connect session player in or out of the MediaSession. */
    private fun applySpotifyConnectPlayer(attached: Boolean) {
        if (attached) {
            if (connectSessionPlayer != null || mediaSession == null) return
            val wrapper = com.theveloper.pixelplay.data.service.player.SpotifyConnectSessionPlayer(
                engine.masterPlayer,
                spotifyConnectController
            )
            connectSessionPlayer = wrapper
            musicHaptics.setRemoteOutput(true)
            publishMediaSessionPlayer(wrapper, "Spotify Connect session player published.")
            realSpatialPlayback.onRemoteChanged()
        } else {
            val wrapper = connectSessionPlayer ?: return
            connectSessionPlayer = null
            musicHaptics.setRemoteOutput(false)
            publishMediaSessionPlayer(engine.masterPlayer, "Local player published after Spotify Connect.")
            wrapper.release()
            realSpatialPlayback.onRemoteChanged()
        }
    }

    /** The service is going away: end a Connect session (pausing the device) and put the local player back. */
    private fun endSpotifyConnectForUnload() {
        spotifyConnectController.onServiceStopping()
        applySpotifyConnectPlayer(false)
    }

    // What the music brain's event log needs and the tracker cannot know by itself (docs/brain-spec.md,
    // 4.2): where in the FULL queue the last session was (the player's own index is an index into a
    // window after a crossfade), how long that queue was, and whether the player just failed.
    private var brainLastAbsoluteIndex = -1
    private var brainLastQueueSize = 0
    private var brainPendingErrorEnd = false
    // The track a running crossfade hand-over is leaving; null when none runs.
    private var brainHandOverFromId: String? = null
    // The last jump the player reported, read by the transition that follows it in the same breath:
    // a queue rebuilt around the track that is playing keeps the track and its position.
    private var brainJumpFromId: String? = null
    private var brainJumpFromPositionMs = 0L
    private var brainJumpToPositionMs = 0L

    /** `EndReason.ERROR` once after a player error, else [reason]. */
    private fun brainEndReason(reason: Int): Int {
        if (!brainPendingErrorEnd) return reason
        brainPendingErrorEnd = false
        return com.theveloper.pixelplay.brain.EndReason.ERROR
    }

    /** Where this phone's audio goes, as a `Route` code. Remote sessions are named by their own code. */
    private fun brainRoute(): Int {
        if (connectSessionPlayer != null) return com.theveloper.pixelplay.brain.Route.CONNECT
        // Asked on every player event; the system is asked at most twice a minute.
        val now = SystemClock.elapsedRealtime()
        if (brainRouteReadAtMs != 0L && now - brainRouteReadAtMs < 30_000L) return brainRouteCached
        brainRouteReadAtMs = now
        brainRouteCached = readBrainRoute()
        return brainRouteCached
    }

    private var brainRouteCached = com.theveloper.pixelplay.brain.Route.UNKNOWN
    private var brainRouteReadAtMs = 0L

    private fun readBrainRoute(): Int {
        return try {
            var route = com.theveloper.pixelplay.brain.Route.SPEAKER
            for (device in audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                when (device.type) {
                    android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,
                    android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER,
                    android.media.AudioDeviceInfo.TYPE_HEARING_AID -> return com.theveloper.pixelplay.brain.Route.BLUETOOTH
                    android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    android.media.AudioDeviceInfo.TYPE_USB_HEADSET,
                    android.media.AudioDeviceInfo.TYPE_USB_DEVICE,
                    android.media.AudioDeviceInfo.TYPE_LINE_ANALOG -> route = com.theveloper.pixelplay.brain.Route.WIRED
                }
            }
            route
        } catch (e: Exception) {
            com.theveloper.pixelplay.brain.Route.UNKNOWN
        }
    }

    /**
     * What the event log records about [item] as a play starts. Null while a Spotify Connect device
     * plays: that listening arrives later through the recently-played sync, not from this phone.
     */
    private fun brainPlayContext(item: MediaItem, player: Player, startReason: Int): com.theveloper.pixelplay.data.brain.PlayContext? {
        if (connectSessionPlayer != null) return null
        val extras = item.mediaMetadata.extras
        return com.theveloper.pixelplay.data.brain.PlayContext(
            title = item.mediaMetadata.title?.toString().orEmpty(),
            artistDisplay = item.mediaMetadata.artist?.toString().orEmpty(),
            primaryArtist = extras?.getString(com.theveloper.pixelplay.data.brain.BrainExtras.PRIMARY_ARTIST),
            spotifyId = spotifyIdOf(item),
            startReason = startReason,
            tag = com.theveloper.pixelplay.data.brain.BrainExtras.read(extras),
            retrQ = extras?.getInt(com.theveloper.pixelplay.data.brain.BrainExtras.RETR_Q, -1) ?: -1,
            radioRank = extras?.getInt(com.theveloper.pixelplay.data.brain.BrainExtras.RADIO_RANK, -1) ?: -1,
            // The app shuffles the queue itself and leaves the player's own shuffle off.
            shuffle = isManualShuffleEnabled || player.shuffleModeEnabled,
            repeatOne = player.repeatMode == Player.REPEAT_MODE_ONE,
            route = brainRoute(),
        )
    }

    /**
     * Keeps the listening tracker on the player's current item. [reasons] says why the last play ended
     * and how this one started, when the caller knows (a transition, a crossfade hand-over); without
     * it a change of song is recorded with unknown reasons, which is never counted as a skip.
     */
    private fun syncLocalListeningStatsFromPlayer(
        player: Player = engine.masterPlayer,
        forceNewSession: Boolean = false,
        reasons: com.theveloper.pixelplay.data.brain.PlayReasons.Reasons? = null,
    ) {
        // Friends: the silent Spotify player and the status follow the same events as the stats.
        listeningShare.onPlayer(player)
        val mediaItem = player.currentMediaItem
        val songId = mediaItem?.mediaId?.takeIf { it.isNotBlank() }
        if (songId == null) {
            if (
                player.mediaItemCount == 0 ||
                player.playbackState == Player.STATE_IDLE ||
                player.playbackState == Player.STATE_ENDED
            ) {
                listeningStatsTracker.onPlaybackStopped(brainEndReason(com.theveloper.pixelplay.brain.EndReason.STOPPED))
            }
            return
        }
        val endReason = brainEndReason(reasons?.end ?: com.theveloper.pixelplay.brain.EndReason.UNKNOWN)
        val startReason = reasons?.start
            ?: if (isRestoringPlaybackSnapshot) com.theveloper.pixelplay.brain.StartReason.RESTORE
            else com.theveloper.pixelplay.brain.StartReason.UNKNOWN
        val playContext = brainPlayContext(mediaItem, player, startReason)
        brainLastAbsoluteIndex = engine.getCurrentAbsoluteIndex()
        brainLastQueueSize = engine.getFullQueue().size

        val positionMs = player.currentPosition.coerceAtLeast(0L)
        val durationMs = player.duration
        val fallbackDurationMs = mediaItem.mediaMetadata.extras
            ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, 0L)
            ?: 0L

        if (forceNewSession) {
            listeningStatsTracker.onTrackChanged(
                songId = songId,
                positionMs = positionMs,
                durationMs = durationMs,
                fallbackDurationMs = fallbackDurationMs,
                isPlaying = player.isPlaying,
                context = playContext,
                endReason = endReason,
            )
        } else {
            listeningStatsTracker.ensureSession(
                songId = songId,
                positionMs = positionMs,
                durationMs = durationMs,
                fallbackDurationMs = fallbackDurationMs,
                isPlaying = player.isPlaying,
                context = playContext,
                endReason = endReason,
            )
        }
    }

    override fun onCreate() {
        // Media3's Cast SDK callback path (MediaSessionImpl$$ExternalSyntheticLambda →
        // Util.postOrRun → MediaNotificationManager.updateNotificationInternal) calls
        // Service.startForeground() directly, bypassing onUpdateNotification() entirely.
        // Since startForeground() is final we cannot override it. Instead we intercept
        // ForegroundServiceStartNotAllowedException on the main thread before it reaches
        // ActivityThread and crashes the process.
        val existingHandler = Thread.currentThread().uncaughtExceptionHandler
        previousMainThreadExceptionHandler = existingHandler
        Thread.currentThread().setUncaughtExceptionHandler { thread, throwable ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                throwable is ForegroundServiceStartNotAllowedException
            ) {
                Timber.tag(TAG).w(throwable, "Suppressed ForegroundServiceStartNotAllowedException from Media3/Cast internal path")
            } else {
                existingHandler?.uncaughtException(thread, throwable)
            }
        }

        // A media-button startForegroundService() can reach MusicService directly (not always
        // through PixelPlayMediaButtonReceiver), so the pending counter is only a hint. Promote
        // immediately on cold start before super.onCreate(): Hilt injection and MediaLibraryService
        // startup can otherwise consume Android's 5-second FGS deadline before onStartCommand()
        // receives the media-button intent.
        temporaryForegroundStartedInOnCreate =
            consumePendingMediaButtonForegroundStart() || Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        if (temporaryForegroundStartedInOnCreate) {
            startTemporaryForegroundForCommand()
        }

        super.onCreate()
        listeningStatsTracker.initialize(appScope)
        listeningShare.start()
        
        // Ensure engine is ready (re-initialize if service was restarted)
        engine.initialize()
        // The host never ducks the music while Sing or a Spatial audio render owns the volume.
        engine.hostDuckBlocked = { alternateRenditionOwnsVolume }
        engine.mixBlocked = { alternateRenditionOwnsVolume }
        replayGainProcessor.captureUserVolume(engine.masterPlayer.volume)
        syncLocalListeningStatsFromPlayer(engine.masterPlayer)

        engine.masterPlayer.addListener(playerListener)
        registerSystemVolumeObserver()
        // Music haptics: listens to the PCM the player decodes; the player keeps PCM output only while it is on.
        musicHaptics.attach(serviceScope) { wantsPcm -> engine.setPcmAnalysisActive(wantsPcm) }
        serviceScope.launch { engine.activeAudioSessionId.collect { musicHaptics.onAudioSessionChanged(it) } }

        // Handle player swaps (crossfade) to keep MediaSession in sync
        engine.setOnPlayerAboutToBeReleasedListener { oldPlayer ->
            oldPlayer.removeListener(playerListener)
        }
        engine.addPlayerSwapListener(playerSwapListener)
        engine.addTransitionDisplayPlayerListener(transitionDisplayPlayerListener)
        engine.addTransitionFinishedListener(transitionFinishedListener)
        autoplayController.attach(autoplayHost)
        // Spatial audio (cloud-audio-spec §6.3): items, stage reports, Sing and library events reach the player side.
        realSpatialPlayback.attach(spatialHost)

        controller.initialize()
        // Fetch speed: the anonymous visitorData every InnerTube call needs is fetched now, off the
        // start path, instead of by the first song of the process (handoff/2026-12-09-fetch-speed.md).
        serviceScope.launch(Dispatchers.IO) {
            delay(DEFERRED_SERVICE_STARTUP_WORK_DELAY_MS)
            runCatching { poTokenProvider.get().warmUp() }
        }
        serviceScope.launch {
            delay(DEFERRED_SERVICE_STARTUP_WORK_DELAY_MS)
            if (!isPlaybackUnloadInProgress && mediaSession != null) {
                castSyncCoordinator.start()
            }
        }
        registerHeadsetReconnectMonitor()

        // Restore equalizer state from preferences and only attach audio effects when
        // the user actually has at least one effect enabled for the current session.
        serviceScope.launch {
            val eqEnabled = equalizerPreferencesRepository.equalizerEnabledFlow.first()
            val presetName = equalizerPreferencesRepository.equalizerPresetFlow.first()
            val customBands = equalizerPreferencesRepository.equalizerCustomBandsFlow.first()
            val preset = EqualizerPreset.resolve(presetName, customBands, equalizerPreferencesRepository.customPresetsFlow.first())
            val bassBoostEnabled = equalizerPreferencesRepository.bassBoostEnabledFlow.first()
            val bassBoostStrength = equalizerPreferencesRepository.bassBoostStrengthFlow.first()
            val virtualizerEnabled = equalizerPreferencesRepository.virtualizerEnabledFlow.first()
            val virtualizerStrength = equalizerPreferencesRepository.virtualizerStrengthFlow.first()
            val loudnessEnabled = equalizerPreferencesRepository.loudnessEnhancerEnabledFlow.first()
            val loudnessStrength = equalizerPreferencesRepository.loudnessEnhancerStrengthFlow.first()

            equalizerManager.restoreState(
                eqEnabled, preset,
                bassBoostEnabled, bassBoostStrength,
                virtualizerEnabled, virtualizerStrength,
                loudnessEnabled, loudnessStrength
            )

            val sessionId = engine.getAudioSessionId()
            if (sessionId != 0) {
                equalizerManager.attachToAudioSessionIfNeeded(sessionId)
            }

            // Re-attach equalizer whenever the active audio session changes (e.g. crossfade)
            engine.activeAudioSessionId.collect { newSessionId ->
                if (newSessionId != 0) {
                    equalizerManager.attachToAudioSessionIfNeeded(newSessionId)
                }
            }
        }

        serviceScope.launch {
            userPreferencesRepository.keepPlayingInBackgroundFlow.collect { enabled ->
                keepPlayingInBackground = enabled
            }
        }

        // Widgets and the watch follow Player Theme and the app accent (Settings › Appearance ›
        // Accent Color) right away instead of on the next track change. The first value is the
        // one the service started with, so it doesn't trigger an update; the manager's diff skips
        // the render when the colours didn't actually change.
        serviceScope.launch {
            combine(
                themePreferencesRepository.playerThemePreferenceFlow,
                themePreferencesRepository.accentColorFlow
            ) { playerTheme, accent -> playerTheme to accent }
                .distinctUntilChanged()
                .drop(1)
                .collect { widgetUpdateManager.requestFullUpdate(force = true) }
        }

        serviceScope.launch {
            userPreferencesRepository.hiFiModeEnabledFlow.collect { enabled ->
                engine.setHiFiMode(enabled)
            }
        }

        serviceScope.launch {
            userPreferencesRepository.taisVocalAttenuationFlow.collect { amount ->
                engine.setVocalAttenuation(amount)
            }
        }

        // Spatial audio (handoff/2026-11-10-plans/cloud-audio-spec.md §6.1, §6.3): the stored settings reach the
        // player here, like Hi-Fi mode above, so they apply with or without the app's UI. The first value arrives
        // as soon as the store is read; applying the same settings again changes nothing.
        serviceScope.launch {
            spatialSettingsRepository.settings.collect { settings ->
                // Offload off and float output off while a profile is selected (§6.3), before the stage needs them.
                engine.setSpatialProfileSelected(settings.profile != null)
                spatialPlayback.apply(settings)
            }
        }

        serviceScope.launch {
            userPreferencesRepository.resumeOnHeadsetReconnectFlow.collect { enabled ->
                resumeOnHeadsetReconnectEnabled = enabled
                if (!enabled) {
                    clearHeadsetReconnectResume()
                }
            }
        }

        serviceScope.launch {
            userPreferencesRepository.pauseOnVolumeZeroFlow.collect { enabled ->
                pauseOnVolumeZeroEnabled = enabled
            }
        }

        serviceScope.launch {
            userPreferencesRepository.persistentShuffleEnabledFlow.collect { enabled ->
                persistentShuffleEnabled = enabled
            }
        }

        // ReplayGain preference collectors
        serviceScope.launch {
            userPreferencesRepository.replayGainEnabledFlow.collect { enabled ->
                replayGainProcessor.setEnabled(enabled)
                // Re-apply to current track when toggled
                replayGainProcessor.apply(mediaSession?.player?.currentMediaItem)
            }
        }
        serviceScope.launch {
            userPreferencesRepository.replayGainUseAlbumGainFlow.collect { useAlbum ->
                replayGainProcessor.setUseAlbumGain(useAlbum)
                // Re-apply to current track when mode changes
                replayGainProcessor.apply(mediaSession?.player?.currentMediaItem)
            }
        }

        // Initialize shuffle state from preferences
        serviceScope.launch {
            val persistent = userPreferencesRepository.persistentShuffleEnabledFlow.first()
            if (persistent) {
                isManualShuffleEnabled = userPreferencesRepository.isShuffleOnFlow.first()
                mediaSession?.let { refreshMediaSessionUi(it) }
            }
        }

        val callback = object : MediaLibrarySession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val controllerPackage = controller.packageName
                val hintKeys = controller.connectionHints.keySet().joinToString(",")
                Timber.tag(TAG).d(
                    "onConnect from package=%s uid=%s trusted=%s version=%s hints=[%s]",
                    controllerPackage,
                    controller.uid,
                    controller.isTrusted,
                    controller.controllerVersion,
                    hintKeys
                )
                if (shouldRejectWearController(controller)) {
                    Timber.tag(TAG).i(
                        "Rejecting Wear system controller connection from package=%s",
                        controllerPackage
                    )
                    return MediaSession.ConnectionResult.reject()
                }

                // Not super.onConnect(): since Media3 1.11 that default is a placeholder granting no
                // session and no player commands at all (the real defaults moved to onConnectAsync).
                // Built on it, every controller - the app's own, the notification, the lock screen,
                // Bluetooth, Wear - was connected with zero player commands and every button did
                // nothing. These are the defaults 1.10 returned.
                val defaultSessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                val defaultPlayerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                val customCommands = listOf(
                    MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER,
                    MusicNotificationProvider.CUSTOM_COMMAND_LIKE,
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_FAVORITE_STATE,
                    MusicNotificationProvider.CUSTOM_COMMAND_TOGGLE_SHUFFLE,
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON,
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF,
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE,
                    MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE,
                    MusicNotificationProvider.CUSTOM_COMMAND_COUNTED_PLAY,
                    // Sent by SleepTimerStateHolder.cancelCountedPlay(); a command that is not
                    // offered here is answered with ERROR_PERMISSION_DENIED and never arrives.
                    MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_COUNTED_PLAY,
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_DURATION,
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_END_OF_TRACK,
                    MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_SLEEP_TIMER,
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_STUDIO_AUDIO_OVERRIDE,
                ).map { SessionCommand(it, Bundle.EMPTY) }

                val sessionCommandsBuilder = SessionCommands.Builder()
                    .addSessionCommands(defaultSessionCommands.commands)
                customCommands.forEach { sessionCommandsBuilder.add(it) }
                grantArtworkUriPermissions(
                    controller.packageName,
                    listOfNotNull(session.player.currentMediaItem)
                )

                // Diagnostics: record external controllers (Android Auto, Wear, other apps)
                // so the performance report can correlate lag with their artwork/queue demands.
                if (!controllerPackage.startsWith(APP_PACKAGE_PREFIX)) {
                    val isAuto = controllerPackage.startsWith("com.google.android.projection.gearhead") ||
                        controllerPackage.startsWith("com.google.android.gms.car") ||
                        controllerPackage.startsWith("com.google.android.apps.automotive") ||
                        controller.connectionHints.keySet().any { it.contains("automotive", ignoreCase = true) }
                    val isWear = BLOCKED_WEAR_CONTROLLER_PREFIXES.any { controllerPackage.startsWith(it) } ||
                        controller.connectionHints.keySet().any { key ->
                            WEAR_HINT_KEY_MARKERS.any { key.contains(it, ignoreCase = true) }
                        }
                    PerformanceMetrics.recordControllerConnected(
                        packageName = controllerPackage,
                        isAndroidAuto = isAuto,
                        isWear = isWear,
                        elapsedRealtimeMs = SystemClock.elapsedRealtime()
                    )
                }

                return MediaSession.ConnectionResult.accept(
                    sessionCommandsBuilder.build(),
                    defaultPlayerCommands
                )
            }

            override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
                clearLastBrowsedParent(controller)
                super.onDisconnected(session, controller)
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                Timber.tag("MusicService")
                    .d("onCustomCommand received: ${customCommand.customAction}")
                when (customCommand.customAction) {
                    MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER -> {
                        closeNotificationPlayer()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_COUNTED_PLAY -> {
                        val count = args.getInt("count", 1)
                        startCountedPlay(count)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_COUNTED_PLAY -> {
                        stopCountedPlay()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_DURATION -> {
                        val minutes = args.getInt(
                            MusicNotificationProvider.EXTRA_SLEEP_TIMER_MINUTES,
                            0
                        )
                        setDurationSleepTimer(minutes)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_END_OF_TRACK -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_END_OF_TRACK_ENABLED,
                            true
                        )
                        setEndOfTrackSleepTimer(enabled)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_SLEEP_TIMER -> {
                        cancelSleepTimers()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_TOGGLE_SHUFFLE -> {
                        val enabled = !isManualShuffleEnabled
                        updateManualShuffleState(session, enabled = enabled, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON -> {
                        Timber.tag("MusicService")
                            .d("Executing SHUFFLE_ON. Current shuffleMode: ${session.player.shuffleModeEnabled}")
                        updateManualShuffleState(session, enabled = true, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF -> {
                        Timber.tag("MusicService")
                            .d("Executing SHUFFLE_OFF. Current shuffleMode: ${session.player.shuffleModeEnabled}")
                        updateManualShuffleState(session, enabled = false, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED,
                            false
                        )
                        updateManualShuffleState(session, enabled = enabled, broadcast = false)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE -> {
                        val currentMode = session.player.repeatMode
                        val newMode = when (currentMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                            else -> Player.REPEAT_MODE_OFF
                        }
                        session.player.repeatMode = newMode
                        refreshMediaSessionUi(session)
                        widgetUpdateManager.requestFullUpdate(true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_LIKE -> {
                        val songId = session.player.currentMediaItem?.mediaId
                            ?: return@onCustomCommand Futures.immediateFuture(
                                SessionResult(SessionError.ERROR_UNKNOWN)
                            )
                        val targetFavoriteState = !favoriteSongIds.contains(songId)
                        return setCurrentSongFavoriteState(
                            session = session,
                            targetFavoriteState = targetFavoriteState
                        )
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_FAVORITE_STATE -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_FAVORITE_ENABLED,
                            false
                        )
                        return setCurrentSongFavoriteState(
                            session = session,
                            targetFavoriteState = enabled
                        )
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_STUDIO_AUDIO_OVERRIDE -> {
                        val path = args.getString(MusicNotificationProvider.EXTRA_STUDIO_AUDIO_PATH)
                        val request = CrossfadeRequest(
                            startAtPositionMs = if (args.containsKey(MusicNotificationProvider.EXTRA_STUDIO_CROSSFADE_AT_MS)) {
                                args.getLong(MusicNotificationProvider.EXTRA_STUDIO_CROSSFADE_AT_MS)
                            } else {
                                null
                            },
                            fadeMs = args.getLong(
                                MusicNotificationProvider.EXTRA_STUDIO_CROSSFADE_MS,
                                CrossfadeRequest().fadeMs
                            ),
                        )
                        val clip = studioClipRequest(args)
                        return serviceScope.future {
                            // The result says whether the switch really happened, so the Sing button only shows
                            // "Vocals off" when it did.
                            val switched = applyStudioAudioOverride(session, path, request, clip)
                            SessionResult(
                                if (switched) SessionResult.RESULT_SUCCESS else SessionResult.RESULT_ERROR_UNKNOWN,
                                Bundle().apply { putBoolean(MusicNotificationProvider.EXTRA_STUDIO_CROSSFADED, switched) }
                            )
                        }
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }

            // --- Android Auto: Media Library Browsing ---

            override fun onGetLibraryRoot(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<MediaItem>> {
                val rootItem = MediaItem.Builder()
                    .setMediaId(AutoMediaBrowseTree.ROOT_ID)
                    .setMediaMetadata(
                        androidx.media3.common.MediaMetadata.Builder()
                            .setTitle("PixelPlay")
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .setMediaType(androidx.media3.common.MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                            .build()
                    )
                    .build()
                return Futures.immediateFuture(LibraryResult.ofItem(rootItem, params))
            }

            override fun onGetChildren(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String,
                page: Int,
                pageSize: Int,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<com.google.common.collect.ImmutableList<MediaItem>>> {
                return serviceScope.future {
                    try {
                        rememberLastBrowsedParent(browser, parentId)
                        val children = autoMediaBrowseTree.getChildren(parentId, page, pageSize)
                        grantArtworkUriPermissions(browser.packageName, children)
                        LibraryResult.ofItemList(children, params)
                    } catch (e: Exception) {
                        Timber.tag(TAG).e(e, "onGetChildren failed for parentId=$parentId")
                        LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }
                }
            }

            override fun onGetItem(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                mediaId: String
            ): ListenableFuture<LibraryResult<MediaItem>> {
                return serviceScope.future {
                    try {
                        val item = autoMediaBrowseTree.getItem(mediaId)
                        if (item != null) {
                            grantArtworkUriPermissions(browser.packageName, listOf(item))
                            LibraryResult.ofItem(item, null)
                        } else {
                            LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                        }
                    } catch (e: Exception) {
                        Timber.tag(TAG).e(e, "onGetItem failed for mediaId=$mediaId")
                        LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }
                }
            }

            override fun onSearch(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                query: String,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<Void>> {
                // Signal that search is supported; results delivered via onGetSearchResult
                return Futures.immediateFuture(LibraryResult.ofVoid())
            }

            override fun onGetSearchResult(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                query: String,
                page: Int,
                pageSize: Int,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<com.google.common.collect.ImmutableList<MediaItem>>> {
                return serviceScope.future {
                    try {
                        val allResults = autoMediaBrowseTree.search(query)
                        val effectivePage = page.coerceAtLeast(0)
                        val effectivePageSize = if (pageSize > 0) pageSize else Int.MAX_VALUE
                        val offset = (effectivePage.toLong() * effectivePageSize.toLong())
                            .coerceAtMost(Int.MAX_VALUE.toLong())
                            .toInt()
                        val pagedResults = allResults
                            .drop(offset)
                            .take(effectivePageSize)

                        grantArtworkUriPermissions(browser.packageName, pagedResults)
                        LibraryResult.ofItemList(pagedResults, params)
                    } catch (e: Exception) {
                        Timber.tag(TAG).e(e, "onGetSearchResult failed for query=$query")
                        LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }
                }
            }

            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>
            ): ListenableFuture<MutableList<MediaItem>> {
                return serviceScope.future {
                    if (mediaItems.size == 1 && !controller.packageName.startsWith(APP_PACKAGE_PREFIX)) {
                        resolveContextQueueForRequestedItem(mediaItems.first(), controller)?.let { queue ->
                            grantArtworkUriPermissions(controller.packageName, queue.mediaItems)
                            return@future queue.mediaItems
                        }
                    }
                    resolveMediaItemsByIds(mediaItems).also { resolvedItems ->
                        grantArtworkUriPermissions(
                            controller.packageName,
                            resolvedItems.trustedArtworkGrantItems
                        )
                    }.mediaItems
                }
            }

            override fun onSetMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
                startIndex: Int,
                startPositionMs: Long
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                return serviceScope.future {
                    val requestedIndex = startIndex.coerceIn(0, (mediaItems.size - 1).coerceAtLeast(0))
                    val requestedItem = mediaItems.getOrNull(requestedIndex)

                    val contextQueue = if (requestedItem != null && !controller.packageName.startsWith(APP_PACKAGE_PREFIX)) {
                        resolveContextQueueForRequestedItem(requestedItem, controller)
                    } else {
                        null
                    }
                    if (contextQueue != null) {
                        grantArtworkUriPermissions(controller.packageName, contextQueue.mediaItems)
                        return@future MediaSession.MediaItemsWithStartPosition(
                            contextQueue.mediaItems,
                            contextQueue.startIndex,
                            startPositionMs
                        )
                    }

                    val resolvedItems = resolveMediaItemsByIds(mediaItems)
                    grantArtworkUriPermissions(
                        controller.packageName,
                        resolvedItems.trustedArtworkGrantItems
                    )
                    val safeStartIndex = requestedIndex.coerceIn(
                        0,
                        (resolvedItems.mediaItems.size - 1).coerceAtLeast(0)
                    )
                    MediaSession.MediaItemsWithStartPosition(
                        resolvedItems.mediaItems,
                        safeStartIndex,
                        startPositionMs
                    )
                }
            }
        }

        mediaSession = MediaLibrarySession.Builder(this, engine.masterPlayer, callback)
            .setSessionActivity(getOpenAppPendingIntent())
            .setBitmapLoader(CoilBitmapLoader(this, serviceScope))
            .build()
        // MainActivity pins its window's volume keys to this session during Spotify Connect.
        mediaSessionTokenHolder.publish(mediaSession?.platformToken)

        val localOnlyProvider = LocalOnlyMediaNotificationProvider(this).also {
            it.setSmallIcon(R.drawable.monochrome_player)
        }
        setMediaNotificationProvider(localOnlyProvider)
        if (temporaryForegroundStartedInOnCreate) {
            serviceScope.launch {
                delay(2_000L)
                if (mediaSession?.player?.shouldKeepServiceForPlayback() != true) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                }
            }
        }
        serviceScope.launch {
            spotifyConnectController.isAttached.collect { attached -> applySpotifyConnectPlayer(attached) }
        }

        serviceScope.launch {
            try {
                restorePlaybackQueueSnapshotIfNeeded()
            } finally {
                playbackRestorePending = false
            }
            // A play press that arrived before the restore kept this service alive (see
            // onStartCommand); with nothing to restore there is nothing to play, so let it go.
            val restoredPlayer = engine.masterPlayerIfAlive
            if (restoredPlayer != null && restoredPlayer.mediaItemCount == 0 && restoredPlayer.playWhenReady) {
                restoredPlayer.playWhenReady = false
                if (mediaSession?.player?.hasForegroundPlaybackIntent() != true) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            mediaSession?.let { refreshMediaSessionUi(it) }
            widgetUpdateManager.requestFullUpdate(true)
        }

        serviceScope.launch {
            musicRepository.getFavoriteSongIdsFlow().collect { ids ->
                Timber.tag("MusicService")
                    .d("favoriteSongIdsFlow(Room) collected. New ids size: ${ids.size}")
                val oldIds = favoriteSongIds
                favoriteSongIds = ids
                val currentSongId = mediaSession?.player?.currentMediaItem?.mediaId
                if (currentSongId != null) {
                    val wasFavorite = oldIds.contains(currentSongId)
                    val isFavorite = ids.contains(currentSongId)
                    if (wasFavorite != isFavorite) {
                        Timber.tag("MusicService")
                            .d("Favorite status changed for current song. Updating notification.")
                        mediaSession?.let { refreshMediaSessionUi(it) }
                        widgetUpdateManager.requestFullUpdate(true)
                    }
                }
            }
        }
    }

    private fun shouldRejectWearController(controller: MediaSession.ControllerInfo): Boolean {
        val controllerPackage = controller.packageName
        if (controllerPackage.startsWith(APP_PACKAGE_PREFIX)) {
            return false
        }
        val blockedByPackage = BLOCKED_WEAR_CONTROLLER_PREFIXES.any { prefix ->
            controllerPackage.startsWith(prefix)
        }
        if (blockedByPackage) {
            return true
        }

        val hasWearHints = controller.connectionHints.keySet().any { key ->
            WEAR_HINT_KEY_MARKERS.any { marker ->
                key.contains(marker, ignoreCase = true)
            }
        }
        return hasWearHints
    }

    private fun createSleepTimerPendingIntent(): PendingIntent {
        val intent = Intent(this, SleepTimerReceiver::class.java).apply {
            action = ACTION_SLEEP_TIMER_EXPIRED
            setPackage(packageName)
        }
        return PendingIntent.getBroadcast(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun cancelDurationSleepTimerInternal() {
        alarmManager.cancel(createSleepTimerPendingIntent())
    }

    private fun setDurationSleepTimer(minutes: Int) {
        if (minutes <= 0) {
            cancelSleepTimers()
            return
        }
        endOfTrackTimerSongId = null
        val triggerAtMillis = System.currentTimeMillis() + (minutes * 60_000L)
        val pendingIntent = createSleepTimerPendingIntent()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent,
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent,
                    )
                }
            } else
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent,
                )
            Timber.tag(TAG).d("Sleep timer set from Wear for %d minutes", minutes)
        } catch (e: SecurityException) {
            Timber.tag(TAG).w(e, "Exact alarm denied; using inexact sleep timer")
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    private fun setEndOfTrackSleepTimer(enabled: Boolean) {
        if (!enabled) {
            endOfTrackTimerSongId = null
            Timber.tag(TAG).d("End-of-track timer disabled from Wear")
            return
        }
        cancelDurationSleepTimerInternal()
        val currentSongId = mediaSession?.player?.currentMediaItem?.mediaId
        if (currentSongId.isNullOrBlank()) {
            endOfTrackTimerSongId = null
            Timber.tag(TAG).d("End-of-track timer ignored: no active song")
            return
        }
        endOfTrackTimerSongId = currentSongId
        Timber.tag(TAG).d("End-of-track timer set from Wear for mediaId=%s", currentSongId)
    }

    private fun cancelSleepTimers() {
        cancelDurationSleepTimerInternal()
        endOfTrackTimerSongId = null
        Timber.tag(TAG).d("Sleep timers cancelled from Wear")
    }

    private fun startTemporaryForegroundForCommand() {
        val notification = NotificationCompat.Builder(
            this,
            PixelPlayApplication.NOTIFICATION_CHANNEL_ID
        )
            .setSmallIcon(R.drawable.monochrome_player)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.service_processing_action))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(getOpenAppPendingIntent())
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .build()
        // Pass mediaPlayback explicitly. On API 34+ a missing/mismatched type can throw
        // MissingForegroundServiceTypeException; ServiceCompat picks the right overload
        // per API level and matches the manifest-declared foregroundServiceType.
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to promote service to foreground for external command")
        }
    }

    private fun isServiceAlreadyForeground(): Boolean {
        val player = mediaSession?.player ?: return false
        return player.hasForegroundPlaybackIntent()
    }

    private fun Player.hasForegroundPlaybackIntent(): Boolean {
        return playWhenReady &&
            mediaItemCount > 0 &&
            playbackState != Player.STATE_IDLE &&
            playbackState != Player.STATE_ENDED
    }

    // True until the saved queue has been put back (or found absent). A play press that reaches the
    // still-empty player in that window (widget, headset button on a cold start) has no queue to
    // play yet: the service must stay up until the restore starts it, not stop itself for lack of
    // "playback intent" and take the restore down with it.
    private var playbackRestorePending = true

    private fun Player.isWaitingForRestoreToPlay(): Boolean =
        playbackRestorePending && playWhenReady && mediaItemCount == 0

    private fun Player.shouldKeepServiceForPlayback(): Boolean =
        hasForegroundPlaybackIntent() || isWaitingForRestoreToPlay()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startedTemporaryForegroundInOnCreate = temporaryForegroundStartedInOnCreate
        temporaryForegroundStartedInOnCreate = false
        val pendingMediaButtonForegroundStart = consumePendingMediaButtonForegroundStart()
        val forcedForegroundStart =
            intent?.getBooleanExtra(EXTRA_FORCE_FOREGROUND_ON_START, false) == true
        val isMediaButtonIntent = intent?.action == Intent.ACTION_MEDIA_BUTTON
        val needsTemporaryForeground = forcedForegroundStart ||
            pendingMediaButtonForegroundStart ||
            (isMediaButtonIntent &&
                !startedTemporaryForegroundInOnCreate &&
                !isServiceAlreadyForeground()) ||
            when (intent?.action) {
                PlayerActions.PLAY_PAUSE,
                PlayerActions.NEXT,
                PlayerActions.PREVIOUS,
                PlayerActions.FAVORITE,
                PlayerActions.PLAY_FROM_QUEUE,
                PlayerActions.SHUFFLE,
                PlayerActions.REPEAT -> true
                else -> false
            }
        if (needsTemporaryForeground && !startedTemporaryForegroundInOnCreate) {
            startTemporaryForegroundForCommand()
        }

        intent?.action?.let { action ->
            Timber.tag(TAG).d("onStartCommand widget action: %s", action)
            val player = mediaSession?.player ?: engine.masterPlayer
            when (action) {
                PlayerActions.PLAY_PAUSE -> {
                    if (player.playbackState == Player.STATE_IDLE) {
                        player.prepare()
                    }
                    player.playWhenReady = !player.playWhenReady
                    widgetUpdateManager.requestFullUpdate(true)
                }
                PlayerActions.NEXT -> {
                    player.seekToNext()
                    widgetUpdateManager.requestFullUpdate(true)
                }
                PlayerActions.PREVIOUS -> {
                    player.seekToPrevious()
                    widgetUpdateManager.requestFullUpdate(true)
                }
                PlayerActions.FAVORITE -> {
                    val songId = player.currentMediaItem?.mediaId
                    if (!songId.isNullOrBlank()) {
                        serviceScope.launch {
                            val updatedFavorite = musicRepository.toggleFavoriteStatus(songId)
                            favoriteSongIds = if (updatedFavorite) {
                                favoriteSongIds + songId
                            } else {
                                favoriteSongIds - songId
                            }
                            mediaSession?.let { refreshMediaSessionUi(it) }
                            widgetUpdateManager.requestFullUpdate(true)
                        }
                    }
                }
                PlayerActions.PLAY_FROM_QUEUE -> {
                    val songId = intent.getLongExtra("song_id", -1L)
                    if (songId != -1L) {
                        val timeline = player.currentTimeline
                        if (!timeline.isEmpty) {
                            val window = Timeline.Window()
                            for (i in 0 until timeline.windowCount) {
                                timeline.getWindow(i, window)
                                if (window.mediaItem.mediaId.toLongOrNull() == songId) {
                                    player.seekTo(i, C.TIME_UNSET)
                                    player.prepare()
                                    player.play()
                                    break
                                }
                            }
                        }
                    }
                }
                PlayerActions.SHUFFLE -> {
                    val newState = !isManualShuffleEnabled
                    mediaSession?.let { session ->
                        updateManualShuffleState(session, enabled = newState, broadcast = true)
                    } ?: run {
                        // Fallback if session not ready
                        isManualShuffleEnabled = newState
                        widgetUpdateManager.requestFullUpdate(true)
                    }
                }
                PlayerActions.REPEAT -> {
                    val newMode = when (player.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                        Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                        else -> Player.REPEAT_MODE_OFF
                    }
                    player.repeatMode = newMode
                    widgetUpdateManager.requestFullUpdate(true)
                }
                ACTION_SLEEP_TIMER_EXPIRED -> {
                    Timber.tag(TAG).d("Sleep timer expired action received. Pausing player.")
                    cancelDurationSleepTimerInternal()
                    player.pause()
                }
            }
        }
        val startCommandResult = super.onStartCommand(intent, flags, startId)
        if (needsTemporaryForeground || startedTemporaryForegroundInOnCreate) {
            if (mediaSession?.player?.shouldKeepServiceForPlayback() != true) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                if (needsTemporaryForeground) {
                    stopSelfResult(startId)
                }
            }
        }
        return startCommandResult
    }

    private var nextStreamWarmupJob: Job? = null
    // The current song plus the next MAX_DEPTH entries (Spotify id, or null for a local song).
    private var nextStreamWarmupKey: List<String?>? = null
    private var listeningCacheJob: Job? = null
    private val listeningCacheGate = com.theveloper.pixelplay.data.stream.ListeningCacheGate()

    private fun spotifyIdOf(item: MediaItem?): String? =
        item?.mediaMetadata?.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_SPOTIFY_ID)
            ?: item?.localConfiguration?.uri?.takeIf { it.scheme == "spotify" }?.let { uri ->
                uri.toString().removePrefix("spotify://").substringBefore('?').trim('/')
            }?.takeIf { it.isNotBlank() }

    /**
     * Streaming speed R3: prepare the upcoming songs while music plays on THIS phone.
     *
     * Rules (owner decisions, StreamPrefetchPolicy): the next 1 song on cellular, the next 2 on
     * Wi-Fi, nothing under Data Saver, offline, while paused or while a Spotify Connect device
     * plays. Preparing = matching + resolving the stream URL for those songs, and ExoPlayer's
     * own preload of the next song's first seconds (DualPlayerEngine.setNextItemPreload), which
     * lets a skip or auto-advance start from memory. Also drives the listening cache.
     *
     * Reads the LOCAL player (engine.masterPlayer), never the session player: during Connect the
     * session player reports the remote device, which used to warm local streams while the
     * Echo played. Cheap on the main thread (two timeline steps); network facts are read on IO.
     */
    private fun updateNextStreamPrefetch() {
        val local = engine.masterPlayer
        val isConnectSession = connectSessionPlayer != null
        val wantsToPlay = !isConnectSession && local.playWhenReady &&
            local.playbackState != Player.STATE_IDLE && local.playbackState != Player.STATE_ENDED
        val currentId = spotifyIdOf(local.currentMediaItem)
        if (!wantsToPlay) {
            stopStreamPreparation()
            updateListeningCache(currentId = null, nextId = null, isPlaying = false)
            return
        }

        val timeline = local.currentTimeline
        val upcoming: List<String?> = if (timeline.isEmpty) {
            emptyList()
        } else {
            // A skip from a repeat-one song goes to the next entry, like Player.nextMediaItemIndex.
            val repeatMode = local.repeatMode.takeIf { it != Player.REPEAT_MODE_ONE } ?: Player.REPEAT_MODE_OFF
            val shuffle = local.shuffleModeEnabled
            com.theveloper.pixelplay.data.stream.StreamPrefetchPolicy.upcomingIndices(
                current = local.currentMediaItemIndex,
                depth = com.theveloper.pixelplay.data.stream.StreamPrefetchPolicy.MAX_DEPTH
            ) { index -> timeline.getNextWindowIndex(index, repeatMode, shuffle) }
                .map { index -> spotifyIdOf(runCatching { local.getMediaItemAt(index) }.getOrNull()) }
        }
        updateListeningCache(currentId, nextId = upcoming.firstOrNull(), isPlaying = local.isPlaying)

        val key = listOf(currentId) + upcoming
        if (key == nextStreamWarmupKey && nextStreamWarmupJob?.isActive == true) return
        if (!local.isPlaying) {
            // Starting (or rebuffering) a song: never compete with its first bytes. A changed
            // queue drops the stale warm-up; the work starts once audio flows.
            if (key != nextStreamWarmupKey) {
                nextStreamWarmupJob?.cancel()
                nextStreamWarmupKey = key
                spotifyStreamProxy.prefetchStreamUrl(null)
            }
            return
        }
        nextStreamWarmupJob?.cancel()
        nextStreamWarmupKey = key
        nextStreamWarmupJob = serviceScope.launch {
            delay(com.theveloper.pixelplay.data.stream.StreamPrefetchPolicy.SETTLE_DELAY_MS)
            while (true) {
                val conditions = withContext(Dispatchers.IO) { streamNetworkConditions.current() }
                // playWhenReady, not isPlaying: a mid-song rebuffer must not switch the preload
                // off (that would drop the next song's loaded seconds). Pause cancels this job.
                val depth = com.theveloper.pixelplay.data.stream.StreamPrefetchPolicy.depth(
                    conditions,
                    isPlaying = engine.masterPlayer.playWhenReady,
                    isConnectSession = connectSessionPlayer != null
                )
                engine.setNextItemPreload(depth >= 1)
                val candidates = upcoming.take(depth).filterNotNull().filter { id ->
                    // A kept copy only spares the lookup when it is what will play.
                    val copy = audioCacheManager.getPlayableFileEntry(id)
                    copy == null || (!copy.isFinal && spotifyStreamProxy.isLosslessResolverActive())
                }
                spotifyStreamProxy.prefetchStreamUrls(candidates)
                // Re-check during long songs: the network may change, and an expired URL is
                // resolved again before the actual transition; cache hits do no network IO.
                delay(60_000)
            }
        }
    }

    private fun stopStreamPreparation() {
        nextStreamWarmupJob?.cancel()
        nextStreamWarmupJob = null
        nextStreamWarmupKey = null
        spotifyStreamProxy.prefetchStreamUrl(null)
        engine.setNextItemPreload(false)
    }

    /**
     * The listening cache (full-song download for offline replays), owner decision 2026-10-07:
     * only the song actually playing, once it has played 5 s, never under Data Saver; the next
     * song too only on an unmetered Wi-Fi. It used to start at the tap for the song AND both
     * neighbours on any network, competing with the first bytes.
     */
    private fun updateListeningCache(currentId: String?, nextId: String?, isPlaying: Boolean) {
        // The gate drops a wait whose song is no longer the one playing (pause, local song, a
        // skip even while the next song still buffers) and starts one once audio flows.
        val decision = listeningCacheGate.update(currentId, isPlaying)
        if (decision.cancelPending) {
            listeningCacheJob?.cancel()
            listeningCacheJob = null
        }
        val songId = decision.startFor ?: return
        listeningCacheJob?.cancel()
        listeningCacheJob = serviceScope.launch {
            delay(com.theveloper.pixelplay.data.stream.StreamPrefetchPolicy.LISTENING_CACHE_DELAY_MS)
            listeningCacheGate.waitFinished(songId)
            // Belt and braces: still this phone's song, still meant to play.
            val local = engine.masterPlayerIfAlive
            if (local == null || !local.playWhenReady || connectSessionPlayer != null ||
                spotifyIdOf(local.currentMediaItem) != songId
            ) {
                return@launch
            }
            val conditions = withContext(Dispatchers.IO) { streamNetworkConditions.current() }
            if (!com.theveloper.pixelplay.data.stream.StreamPrefetchPolicy.allowsListeningCache(conditions)) return@launch
            // Lossless streams are cached automatically in the bounded Media3 LRU LosslessStreamCache;
            // skip duplicating them into the legacy AudioCacheManager auto-cache folder.
            if (!spotifyStreamProxy.isLosslessStreamCached(songId)) {
                audioCacheManager.maybeAutoCache(songId)
            }
            if (nextId != null &&
                !spotifyStreamProxy.isLosslessStreamCached(nextId) &&
                com.theveloper.pixelplay.data.stream.StreamPrefetchPolicy.allowsFullNextSongCache(conditions)
            ) {
                audioCacheManager.maybeAutoCache(nextId)
            }
        }
    }

    /**
     * A skip or a seek on a player that stopped (after a failed song, or a queue restored paused)
     * moves the index but leaves it IDLE, so nothing plays and the controller drops further seeks.
     * Prepare it whichever surface asked: the app, the notification, the lock screen, Wear or Auto.
     */
    private fun reviveIdlePlayerAfterNavigation() {
        if (isRestoringPlaybackSnapshot || isPlaybackUnloadInProgress || connectSessionPlayer != null) return
        PlayerTransport.ensurePrepared(engine.masterPlayer)
    }

    /**
     * A song failed: prepare it again when that can help, move on to the next one (a few times at most), or stop with
     * the player pausable. Null when this phone's player isn't what plays.
     */
    private fun recoverFromPlaybackError(error: PlaybackException): PlaybackErrorSkipPolicy.Decision? {
        // Asked first and always: a refused address must be forgotten whatever happens next.
        val newSource = engine.canRecoverSource(error)
        if (isPlaybackUnloadInProgress || connectSessionPlayer != null) return null
        val player = engine.masterPlayer
        val decision = playbackErrorSkipPolicy.onError(
            nowMs = SystemClock.elapsedRealtime(),
            hasNext = player.hasNextMediaItem(),
            mediaId = player.currentMediaItem?.mediaId,
            positionMs = player.currentPosition,
            newSource = newSource,
            index = player.currentMediaItemIndex,
            wanted = player.playWhenReady,
            // A file on the phone doesn't need one.
            online = engine.hasNetwork() || spotifyIdOf(player.currentMediaItem) == null,
        )
        when (decision) {
            PlaybackErrorSkipPolicy.Decision.RETRY_CURRENT -> {
                // Lost the stream: prepare again, playback resumes from the same spot.
                Timber.tag(TAG).w("Playback error: retrying in place (new source: %s)", newSource)
                player.prepare()
            }
            PlaybackErrorSkipPolicy.Decision.SKIP_TO_NEXT -> {
                Timber.tag(TAG).w("Playback error: skipping to the next song")
                player.seekToNextMediaItem()
                player.prepare()
                playbackErrorSkipPolicy.onSkipped(player.currentMediaItem?.mediaId)
            }
            PlaybackErrorSkipPolicy.Decision.STOP -> {
                Timber.tag(TAG).w("Playback error: stopping; the play button retries")
                // Not "wants to play" any more, so play in the app, the notification or on a
                // watch is a real state change that re-prepares the song.
                player.playWhenReady = false
                // The queue ran on because of the failures, not because anybody wanted it to.
                playbackErrorSkipPolicy.takeWayBack()?.let { spot ->
                    if (spot.index in 0 until player.mediaItemCount && player.getMediaItemAt(spot.index).mediaId == spot.mediaId) {
                        player.seekTo(spot.index, spot.positionMs)
                    }
                }
            }
            PlaybackErrorSkipPolicy.Decision.LEAVE -> Timber.tag(TAG).w("Playback error while nobody waits; the play button retries")
        }
        return decision
    }

    private val blockedSkipGuard = com.theveloper.pixelplay.data.blocking.BlockedSkipGuard()
    private var blockedGuardLastIndex = -1

    /**
     * The single enforcement point for blocked artists. Every way an item can become current (auto
     * advance, skip, a saved queue, Android Auto, Wear, the lock screen) ends in this player, so the
     * check lives here instead of in each caller. A blocked song is skipped in the direction the
     * queue was moving; a song the owner chose with "Play anyway" is let through.
     */
    private fun enforceBlockedArtists(reason: Int?) {
        if (isRestoringPlaybackSnapshot) return
        val index = blockedArtistsRepository.current
        if (index.isEmpty) {
            blockedSkipGuard.reset()
            return
        }
        val player = mediaSession?.player ?: engine.masterPlayer
        val item = player.currentMediaItem ?: return
        val allowedId = blockedArtistsRepository.allowedMediaId
        if (allowedId != null && allowedId != item.mediaId) blockedArtistsRepository.clearAllowance()
        val blocked = index.isBlockedItem(
            item.mediaMetadata.extras?.getLongArray(MediaItemBuilder.EXTRA_ARTIST_IDS),
            item.mediaMetadata.artist?.toString()
        )
        val currentIndex = player.currentMediaItemIndex
        val forward = isBlockedSkipForward(
            reason = reason,
            shuffleEnabled = player.shuffleModeEnabled,
            lastIndex = blockedGuardLastIndex,
            currentIndex = currentIndex
        )
        val action = blockedSkipGuard.decide(
            blocked = blocked,
            allowedByUser = allowedId != null && allowedId == item.mediaId,
            forward = forward,
            hasNeighbour = if (forward) player.hasNextMediaItem() else player.hasPreviousMediaItem(),
            queueSize = player.mediaItemCount
        )
        when (action) {
            com.theveloper.pixelplay.data.blocking.BlockedSkipGuard.Action.NONE -> blockedGuardLastIndex = currentIndex
            com.theveloper.pixelplay.data.blocking.BlockedSkipGuard.Action.SKIP_FORWARD -> {
                DiagnosticsLog.event("BlockedArtists", "skipped a blocked-artist song (forward)")
                player.seekToNextMediaItem()
            }
            com.theveloper.pixelplay.data.blocking.BlockedSkipGuard.Action.SKIP_BACKWARD -> {
                DiagnosticsLog.event("BlockedArtists", "skipped a blocked-artist song (back)")
                player.seekToPreviousMediaItem()
            }
            com.theveloper.pixelplay.data.blocking.BlockedSkipGuard.Action.PAUSE -> {
                DiagnosticsLog.event("BlockedArtists", "nothing left to play that is not blocked; paused")
                blockedGuardLastIndex = currentIndex
                player.pause()
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onVolumeChanged(volume: Float) {
            // The host of Endless Listening brings the music down while it speaks: its own writes are not a volume the person chose.
            if (engine.hostDuck.onMainVolumeChanged(volume)) return
            // AutoMix silences the song while its mix is heard, and brings the next one in.
            if (engine.isMixing) return
            // Sing silences the main player on purpose while the instrumental plays: its fades, and any
            // write it absorbs, are neither the user's gestures nor "volume reached 0".
            if (instrumentalCrossfadeController.onMainVolumeChanged(mediaSession?.player ?: engine.masterPlayer, volume)) return
            // A Spatial audio render on the second player owns the volume the same way.
            if (spatialSwap.onMainVolumeChanged(mediaSession?.player ?: engine.masterPlayer, volume)) return
            replayGainProcessor.onPlayerVolumeChanged(volume)
            if (pauseOnVolumeZeroEnabled && volume == 0f) {
                val player = mediaSession?.player ?: engine.masterPlayer
                if (player.isPlaying) {
                    player.pause()
                    Timber.tag(TAG).d("pauseOnVolumeZero: paused playback because volume reached 0")
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = mediaSession?.player ?: engine.masterPlayer
            Timber.tag(TAG).d("onIsPlayingChanged: $isPlaying. Duration: ${player.duration}, Seekable: ${player.isCurrentMediaItemSeekable}")
            if (!isPlaying) musicHaptics.stopNow()
            // Sing's instrumental (a local file) holds while the song buffers or is held by a focus loss, so the two
            // never drift apart.
            instrumentalCrossfadeController.onMainIsPlayingChanged()
            // Surface playback state to background workers so they can defer
            // non-urgent work (AI generation, incremental sync) while audio
            // is producing — keeps thermal headroom and battery for playback.
            PlaybackActivityTracker.setPlaybackActive(isPlaying)
            if (isPlaying) {
                automaticStudioManager.onSongChanged(player.currentMediaItem?.mediaId)
                playbackErrorSkipPolicy.onPlaybackStarted(SystemClock.elapsedRealtime())
            }
            updateNextStreamPrefetch()
            syncLocalListeningStatsFromPlayer(player)
            autoplayController.onPlayingChanged(isPlaying)

            // Re-apply the last known RG volume immediately when resuming playback.
            // After a pause, ExoPlayer may reset the audio track volume internally,
            // causing a brief full-volume spike before the IO coroutine finishes.
            // (Not while Sing's instrumental is audible: that would bring the vocals back over it.)
            if (isPlaying && !alternateRenditionOwnsVolume) {
                replayGainProcessor.reapplyLastAppliedVolume(player)
            }
            // Cast takes over with the local player paused: the route of Spatial audio follows.
            realSpatialPlayback.onRemoteChanged()
            // Push state immediately so the watch can foreground PixelPlay before
            // system media surfaces take over.
            widgetUpdateManager.requestFullUpdate(true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
            instrumentalCrossfadeController.onPlaybackParametersChanged(playbackParameters)
            spatialSwap.onPlaybackParametersChanged(playbackParameters)
            listeningShare.onPlayer(mediaSession?.player ?: engine.masterPlayer)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Also while the saved queue is still being read: whoever holds a lot of memory lets go now.
            PlaybackActivityTracker.setPlaybackWanted((mediaSession?.player ?: engine.masterPlayer).shouldKeepServiceForPlayback())
            // While a Spotify Connect device plays, the reported playWhenReady is the device's: the
            // local instrumental shadow must not start playing on the phone.
            instrumentalCrossfadeController.onPlayWhenReadyChanged(playWhenReady && connectSessionPlayer == null)
            spatialSwap.onPlayWhenReadyChanged(playWhenReady && connectSessionPlayer == null)
            if (playWhenReady) enforceBlockedArtists(null)
            // Play pressed (notification, lock screen, Wear, headset) on a player that stopped after
            // a failed song or was restored paused: prepare it, or the press would do nothing.
            if (playWhenReady && !isRestoringPlaybackSnapshot && connectSessionPlayer == null) {
                PlayerTransport.ensurePrepared(engine.masterPlayer)
            }
            // A pause while the song still buffers changes neither isPlaying nor the state, so
            // only this callback stops the preparation (and a pending listening-cache wait) then.
            updateNextStreamPrefetch()
            when {
                playWhenReady -> clearHeadsetReconnectResume()
                !resumeOnHeadsetReconnectEnabled -> clearHeadsetReconnectResume()
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> {
                    shouldResumeAfterHeadsetReconnect = true
                    lastNoisyPauseRealtimeMs = SystemClock.elapsedRealtime()
                    Timber.tag(TAG).d("Marked playback for headset reconnect resume")
                }
                else -> clearHeadsetReconnectResume()
            }
            widgetUpdateManager.requestFullUpdate(true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            val canSeek = availableCommands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            val player = engine.masterPlayer
            Timber.tag(TAG).w("onAvailableCommandsChanged. Can Seek Command? $canSeek. IsSeekable? ${player.isCurrentMediaItemSeekable}. Duration: ${player.duration}")
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            PlaybackActivityTracker.setPlaybackWanted((mediaSession?.player ?: engine.masterPlayer).hasForegroundPlaybackIntent())
            updateNextStreamPrefetch()
            // Stage 5: the audio measurement never competes with a stall of the listener's playback.
            audioMeasurer.onStall(playbackState == Player.STATE_BUFFERING && (mediaSession?.player ?: engine.masterPlayer).playWhenReady)
            Timber.tag(TAG).d("Playback state changed: $playbackState")
            if (playbackState == Player.STATE_ENDED) {
                listeningStatsTracker.finalizeCurrentSession(
                    endReason = brainEndReason(com.theveloper.pixelplay.brain.EndReason.TRACK_DONE)
                )
                // "Stop after this track" was set for the track that just ended: the listener asked for
                // silence, so Autoplay's backstop must not start anything.
                val stopAfterThisTrack = endOfTrackTimerSongId != null
                endOfTrackTimerSongId = null
                // Backstop only: Autoplay normally tops the queue up long before it ends.
                if (!stopAfterThisTrack) autoplayController.onQueueEnded()
            } else {
                syncLocalListeningStatsFromPlayer(mediaSession?.player ?: engine.masterPlayer)
            }
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist(immediate = playbackState == Player.STATE_IDLE)
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            // "Close" (or a task removal) unloads the queue and calls stopSelf(), but a bound
            // controller (the app's UI) keeps this instance alive. A queue that arrives afterwards
            // is a new playback: without this the snapshot writes, error recovery and idle-player
            // revival stayed switched off for the rest of the instance's life.
            if (isPlaybackUnloadInProgress && !timeline.isEmpty) {
                isPlaybackUnloadInProgress = false
            }
            updateNextStreamPrefetch()
            widgetUpdateManager.requestFullUpdate(true)
            schedulePlaybackSnapshotPersist(immediate = timeline.isEmpty)
            // Pre-fetch RG for the next track so the cache is warm before playback starts
            val player = engine.masterPlayer
            val nextIndex = player.nextMediaItemIndex
            if (nextIndex != androidx.media3.common.C.INDEX_UNSET) {
                runCatching { replayGainProcessor.prefetch(player.getMediaItemAt(nextIndex)) }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            brainJumpFromId = oldPosition.mediaItem?.mediaId
            brainJumpFromPositionMs = oldPosition.positionMs
            brainJumpToPositionMs = newPosition.positionMs
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                // A seek inside one track: back to the start is a replay, back by ten seconds a seek-back.
                if (oldPosition.mediaItemIndex == newPosition.mediaItemIndex &&
                    oldPosition.mediaItem?.mediaId == newPosition.mediaItem?.mediaId
                ) {
                    listeningStatsTracker.onSeek(oldPosition.positionMs, newPosition.positionMs)
                }
                reviveIdlePlayerAfterNavigation()
                musicHaptics.stopNow()
                instrumentalCrossfadeController.onMainSeek(newPosition.positionMs)
                spatialSwap.onMainSeek(newPosition.positionMs)
                realSpatialPlayback.onSeek()
                listeningShare.onPlayer(mediaSession?.player ?: engine.masterPlayer)
            }
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
                reason == Player.DISCONTINUITY_REASON_SEEK
            ) {
                val currentItem = mediaSession?.player?.currentMediaItem
                val oldMediaId = oldPosition.mediaItem?.mediaId
                val newMediaId = newPosition.mediaItem?.mediaId
                if (oldMediaId != null && oldMediaId == newMediaId) {
                    // Same track (e.g. repeat, seek) — no IO needed, apply last known RG volume
                    // immediately to avoid a spike while the coroutine reads tags again. (Not while Sing's
                    // instrumental is audible: that would bring the vocals back over it.)
                    if (!alternateRenditionOwnsVolume) {
                        replayGainProcessor.reapplyLastAppliedVolume(engine.masterPlayer)
                    }
                    // A repeat starts the song over without a seek: the instrumental goes back with it.
                    if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                        instrumentalCrossfadeController.onMainSeek(newPosition.positionMs)
                        spatialSwap.onMainSeek(newPosition.positionMs)
                    }
                } else {
                    // Different track — full recompute needed
                    replayGainProcessor.apply(currentItem)
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reopeningSongId != null && mediaItem?.mediaId == reopeningSongId) {
                // The same song opened again for its original (Spatial audio turned off for it): only the stream changed.
                realSpatialPlayback.onItemChanged(
                    mediaItem?.mediaId,
                    spotifyIdOf(mediaItem),
                    mediaItem?.localConfiguration?.uri?.toString()
                )
                return
            }
            enforceBlockedArtists(reason)
            autoplayController.onTransition()
            audioMeasurer.onTrackChanged(audioMeasureTargets())
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) reviveIdlePlayerAfterNavigation()
            automaticStudioManager.onSongChanged(mediaItem?.mediaId)
            updateNextStreamPrefetch()
            instrumentalCrossfadeController.onSongChanged(
                mediaItem?.mediaId,
                mediaSession?.player ?: engine.masterPlayer
            )
            // Spatial audio: the new song's rendition, request and status (§6.3); a render of the last one goes.
            realSpatialPlayback.onItemChanged(
                mediaItem?.mediaId,
                spotifyIdOf(mediaItem),
                mediaItem?.localConfiguration?.uri?.toString()
            )
            spatialSwap.onSongChanged(mediaItem?.mediaId, engine.masterPlayer)
            // Why the last play ended and how this one starts (docs/brain-spec.md, 4.2), read against the
            // FULL queue before the tracker's indices move on.
            val brainReasons = com.theveloper.pixelplay.data.brain.PlayReasons.forTransition(
                reason = reason,
                oldIndex = brainLastAbsoluteIndex,
                newIndex = engine.getCurrentAbsoluteIndex(),
                oldQueueSize = brainLastQueueSize,
                newQueueSize = engine.getFullQueue().size,
                newItemIsEnginePick = com.theveloper.pixelplay.data.brain.BrainExtras.isEngineOwned(mediaItem?.mediaMetadata?.extras),
                isRestoring = isRestoringPlaybackSnapshot,
            )
            // The queue was rebuilt around the track that is playing (shuffle switched off, a queue
            // replaced in one go): the same track at the same position is the same play going on, not
            // a skip followed by a new play.
            val samePlayGoesOn = com.theveloper.pixelplay.data.brain.PlayReasons.continuesSamePlay(
                reason = reason,
                oldMediaId = brainJumpFromId,
                newMediaId = mediaItem?.mediaId,
                oldPositionMs = brainJumpFromPositionMs,
                newPositionMs = brainJumpToPositionMs,
            )
            brainJumpFromId = null
            syncLocalListeningStatsFromPlayer(
                mediaSession?.player ?: engine.masterPlayer,
                forceNewSession = !samePlayGoesOn,
                reasons = if (samePlayGoesOn) null else brainReasons,
            )

            val eotTargetSongId = endOfTrackTimerSongId
            if (!eotTargetSongId.isNullOrBlank()) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    val previousSongId = engine.masterPlayer.run {
                        if (previousMediaItemIndex != C.INDEX_UNSET) {
                            runCatching { getMediaItemAt(previousMediaItemIndex).mediaId }.getOrNull()
                        } else {
                            null
                        }
                    }
                    if (previousSongId == eotTargetSongId) {
                        endOfTrackTimerSongId = null
                        engine.masterPlayer.seekTo(0L)
                        engine.masterPlayer.pause()
                        Timber.tag(TAG).d("Paused playback at end of track from Wear timer")
                    }
                } else if (mediaItem?.mediaId != eotTargetSongId) {
                    endOfTrackTimerSongId = null
                    Timber.tag(TAG).d("Cleared end-of-track timer after manual track change")
                }
            }
            replayGainProcessor.apply(mediaSession?.player?.currentMediaItem)
            // Pre-fetch RG for the track after this one so it's cached when needed
            val player = engine.masterPlayer
            val nextIndex = player.nextMediaItemIndex
            if (nextIndex != androidx.media3.common.C.INDEX_UNSET) {
                runCatching { replayGainProcessor.prefetch(player.getMediaItemAt(nextIndex)) }
            }
            // Optimization: Don't force-update widgets on every rapid skip.
            // Let the debounced updater handle it to prevent UI freezes.
            widgetUpdateManager.requestFullUpdate(false)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            // Some devices/apps deliver title/artist/art after transition callback.
            // Force an immediate publish for real-time watch metadata.
            widgetUpdateManager.requestFullUpdate(true)
            mediaSession?.let { refreshMediaSessionUiWithFollowUp(it) }
            // Only recompute RG if the track actually changed — onMediaMetadataChanged
            // also fires on queue edits (add/remove) without a track change, which would
            // launch a redundant IO coroutine and cause a brief volume spike.
            replayGainProcessor.onMediaMetadataChanged(mediaSession?.player?.currentMediaItem)
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            updateNextStreamPrefetch()
            Timber.tag("MusicService")
                .d("playerListener.onShuffleModeEnabledChanged: $shuffleModeEnabled")
            widgetUpdateManager.requestFullUpdate(true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            updateNextStreamPrefetch()
            widgetUpdateManager.requestFullUpdate(true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onPlayerError(error: PlaybackException) {
            Timber.tag(TAG).e(error, "Error en el reproductor: ")
            // The play that failed ends with "error" in the event log, whatever moves the queue on.
            brainPendingErrorEnd = true
            // The failed song, read before the recovery moves the index to the next one.
            val currentMediaItem = mediaSession?.player?.currentMediaItem
            // A pick of the engine that fails is not offered again for a while (docs/brain-spec.md, 12.3).
            val failedEnginePick =
                com.theveloper.pixelplay.data.brain.BrainExtras.isEngineOwned(currentMediaItem?.mediaMetadata?.extras)
            if (failedEnginePick) currentMediaItem?.mediaId?.let(autoplayController::onItemFailed)
            // A failed stream used to leave a silent IDLE player behind (and a mini player with
            // dead buttons). Move on to the next song, or stop in a state the play button restarts.
            val recovery = recoverFromPlaybackError(error)
            val skippedToNext = recovery == PlaybackErrorSkipPolicy.Decision.SKIP_TO_NEXT
            // Still the same play.
            if (recovery == PlaybackErrorSkipPolicy.Decision.RETRY_CURRENT) brainPendingErrorEnd = false
            val isGeneralTrouble = playbackErrorSkipPolicy.isGeneralTrouble
            val isOnline = engine.hasNetwork()
            serviceScope.launch {
                val trackTitle = currentMediaItem?.mediaMetadata?.title?.toString()
                    ?: currentMediaItem?.mediaId
                    ?: getString(R.string.common_unknown_track)

                // `error.message` es solo la categoría ("Source error"). La causa concreta
                // vive en la cadena de excepciones: un 403, un formato irreconocible y un
                // esquema sin resolver salen todos con el mismo texto y necesitan arreglos
                // distintos.
                PlaybackErrorReporter.report(
                    PlaybackErrorInfo(
                        trackTitle = trackTitle,
                        errorCodeName = error.errorCodeName,
                        causeChain = describeCauseChain(error),
                        failingUri = currentMediaItem?.localConfiguration?.uri?.toString()
                    )
                )

                // The listener did not ask for this track: when the engine's pick fails and the next one
                // plays, nothing is said. A player that stopped still says why.
                if (failedEnginePick && skippedToNext) return@launch
                // The same song is being fetched again; should that fail too, it is said then.
                if (recovery == PlaybackErrorSkipPolicy.Decision.RETRY_CURRENT) return@launch
                // Nobody was waiting for sound.
                if (recovery == PlaybackErrorSkipPolicy.Decision.LEAVE) return@launch
                // On the way to a song that is on the phone: said once, if there is none.
                if (skippedToNext && !isOnline) return@launch
                val toastMessage = when {
                    skippedToNext -> getString(R.string.player_playback_error_skipping, trackTitle)
                    !isOnline -> getString(R.string.player_playback_error_offline)
                    isGeneralTrouble -> getString(R.string.player_playback_error_general)
                    else -> getString(R.string.player_playback_error_stopped, trackTitle)
                }
                android.widget.Toast.makeText(this@MusicService, toastMessage, android.widget.Toast.LENGTH_LONG).show()
            }
        }

        /** Aplana la cadena de causas; la más profunda suele ser la real. */
        private fun describeCauseChain(error: Throwable): String {
            val parts = mutableListOf<String>()
            var current: Throwable? = error
            var depth = 0
            while (current != null && depth < 6) {
                val message = current.message?.take(180).orEmpty()
                parts += buildString {
                    append(current!!.javaClass.simpleName)
                    if (message.isNotBlank()) append(": $message")
                }
                current = current.cause.takeIf { it !== current }
                depth++
            }
            return parts.joinToString("\n↳ ")
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        val allowBackground = keepPlayingInBackground

        if (!allowBackground) {
            stopPlaybackAndUnload(
                reason = "task_removed_background_disabled"
            )
            return
        }

        if (player?.hasForegroundPlaybackIntent() != true) {
            stopPlaybackAndUnload(
                reason = "task_removed_not_playing"
            )
            return
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

    override fun onDestroy() {
        endSpotifyConnectForUnload()
        listeningShare.shutdown()
        // Also switches the engine's next-item preload off: the engine is a singleton, so a stale
        // "on" would carry over to the next service instance before anything plays.
        stopStreamPreparation()
        listeningCacheJob?.cancel()
        PlaybackActivityTracker.setPlaybackActive(false)
        PlaybackActivityTracker.setPlaybackWanted(false)
        musicHaptics.release()
        // release() drops the haptics callback without telling the engine, which is a singleton:
        // a stale "PCM wanted" would keep audio offload off in the next service instance even
        // after haptics were switched off in between (attach() only reports changes).
        engine.setPcmAnalysisActive(false)
        listeningStatsTracker.finalizeCurrentSession(
            forceSynchronousPersistence = true,
            endReason = com.theveloper.pixelplay.brain.EndReason.STOPPED,
        )
        playbackSnapshotPersistJob?.cancel()
        mediaSessionButtonRefreshJob?.cancel()
        followUpMediaSessionUiRefreshJob?.cancel()
        widgetUpdateManager.release()
        castSyncCoordinator.stop()
        unregisterHeadsetReconnectMonitor()
        unregisterSystemVolumeObserver()
        wearStatePublisher.clearState()
        replayGainProcessor.cancel()
        instrumentalCrossfadeController.teardown()
        realSpatialPlayback.detach()
        spatialSwap.teardown()

        engine.removePlayerSwapListener(playerSwapListener)
        engine.removeTransitionDisplayPlayerListener(transitionDisplayPlayerListener)
        engine.removeTransitionFinishedListener(transitionFinishedListener)
        autoplayController.detach()
        engine.setOnPlayerAboutToBeReleasedListener {}
        mediaSession?.player?.removeListener(playerListener)
        engine.masterPlayer.removeListener(playerListener)

        mediaSessionTokenHolder.publish(null)
        mediaSession?.run {
            release()
            mediaSession = null
        }
        engine.release()
        controller.release()
        serviceScope.cancel()
        Thread.currentThread().setUncaughtExceptionHandler(previousMainThreadExceptionHandler)
        previousMainThreadExceptionHandler = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Wallpaper colour changes (Material You) arrive as a configuration change: the cached
        // dynamic scheme for the widgets/watch must be rebuilt.
        cachedDynamicSchemePair = null
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Release in-process bitmap caches when the system signals memory pressure.
        // MusicService holds up to ~220 KB in cachedWidgetArtBytes and another copy
        // inside lastWidgetPlayerInfo.albumArtBitmapData. Under moderate-to-critical
        // pressure these are safe to drop — the next widget update cycle will reload them.
        //
        // Raw int value used instead of deprecated ComponentCallbacks2 constant:
        //   TRIM_MEMORY_RUNNING_LOW = 10
        // This single threshold covers all higher-severity levels too
        // (TRIM_MEMORY_BACKGROUND = 40, TRIM_MEMORY_COMPLETE = 80, etc.).
        if (level >= 10 /* TRIM_MEMORY_RUNNING_LOW */) {
            Timber.tag(TAG).d("onTrimMemory(level=%d): releasing widget bitmap caches", level)
            invalidateCachedWidgetArtwork()
            // Drop the stale PlayerInfo copy so its embedded ByteArray is GC-eligible.
            // The next widget update cycle will rebuild it from scratch.
            widgetUpdateManager.clearCachedState()
        }
    }

    private fun registerHeadsetReconnectMonitor() {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (!addedDevices.any(::isReconnectableHeadsetOutput)) return
                maybeResumeAfterHeadsetReconnect()
            }
        }

        audioManager.registerAudioDeviceCallback(callback, null)
        headsetReconnectCallback = callback
    }

    private fun unregisterHeadsetReconnectMonitor() {
        headsetReconnectCallback?.let { callback ->
            runCatching { audioManager.unregisterAudioDeviceCallback(callback) }
        }
        headsetReconnectCallback = null
        clearHeadsetReconnectResume()
    }

    private fun registerSystemVolumeObserver() {
        contentResolver.registerContentObserver(
            Settings.System.CONTENT_URI,
            true,
            systemVolumeObserver
        )
    }

    private fun unregisterSystemVolumeObserver() {
        runCatching { contentResolver.unregisterContentObserver(systemVolumeObserver) }
    }

    private fun maybeResumeAfterHeadsetReconnect() {
        if (!resumeOnHeadsetReconnectEnabled || !shouldResumeAfterHeadsetReconnect) return

        val elapsedSinceNoisyPause = SystemClock.elapsedRealtime() - lastNoisyPauseRealtimeMs
        if (elapsedSinceNoisyPause > HEADSET_RECONNECT_RESUME_WINDOW_MS) {
            clearHeadsetReconnectResume()
            return
        }

        if (!hasReconnectableHeadsetOutput()) {
            return
        }

        val player = engine.masterPlayer
        if (
            player.currentMediaItem == null ||
            player.playWhenReady ||
            player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED
        ) {
            clearHeadsetReconnectResume()
            return
        }

        Timber.tag(TAG).d("Resuming playback after headset reconnect")
        clearHeadsetReconnectResume()
        player.play()
    }

    private fun hasReconnectableHeadsetOutput(): Boolean {
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any(::isReconnectableHeadsetOutput)
    }

    private fun isReconnectableHeadsetOutput(device: AudioDeviceInfo): Boolean {
        return when (device.type) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> true
            else -> false
        }
    }

    private fun clearHeadsetReconnectResume() {
        shouldResumeAfterHeadsetReconnect = false
        lastNoisyPauseRealtimeMs = 0L
    }

    private fun schedulePlaybackSnapshotPersist(immediate: Boolean = false) {
        if (isPlaybackUnloadInProgress) {
            return
        }
        playbackSnapshotPersistJob?.cancel()
        playbackSnapshotPersistJob = serviceScope.launch {
            if (!immediate) {
                delay(PLAYBACK_SNAPSHOT_DEBOUNCE_MS)
            }
            persistPlaybackSnapshot()
        }
    }

    private suspend fun persistPlaybackSnapshot(playWhenReadyOverride: Boolean? = null) {
        if (isRestoringPlaybackSnapshot) return
        val snapshot = capturePlaybackSnapshot(playWhenReadyOverride)
        // Comparison and write both run off the main thread (the write's JSON encoding happens
        // inside DataStore's own IO dispatcher).
        val comparable = withContext(Dispatchers.Default) { snapshot?.copy(savedAtEpochMs = 0L) }
        if (comparable != null && comparable == lastPersistedPlaybackSnapshot) return
        runCatching {
            userPreferencesRepository.setPlaybackQueueSnapshot(snapshot)
            lastPersistedPlaybackSnapshot = comparable
        }.onFailure { e ->
            Timber.tag(TAG).w(e, "Failed to persist playback snapshot")
        }
    }

    /**
     * Only the player reads happen on the main thread (the player requires it); turning the
     * queue into snapshot items (URI canonicalisation, metadata lookups, one object per queue
     * entry) runs on [Dispatchers.Default]. A long queue used to be walked on main about 1.5 s
     * after every skip, often during the next skip's animation.
     */
    private suspend fun capturePlaybackSnapshot(playWhenReadyOverride: Boolean? = null): PlaybackQueueSnapshot? {
        val capture = withContext(Dispatchers.Main.immediate) {
            capturePlayerQueue(playWhenReadyOverride)
        } ?: return null
        return withContext(Dispatchers.Default) { buildPlaybackSnapshot(capture) }
    }

    private fun capturePlaybackSnapshotFromPlayer(
        playWhenReadyOverride: Boolean? = null
    ): PlaybackQueueSnapshot? = capturePlayerQueue(playWhenReadyOverride)?.let(::buildPlaybackSnapshot)

    /** The raw player state a snapshot is built from. MediaItems are immutable. */
    private class PlayerQueueCapture(
        val mediaItems: List<MediaItem>,
        val currentMediaId: String?,
        val currentMediaItemIndex: Int,
        val currentPositionMs: Long,
        val playWhenReady: Boolean,
        val repeatMode: Int,
        val shuffleEnabled: Boolean,
    )

    /** Main thread only. */
    private fun capturePlayerQueue(playWhenReadyOverride: Boolean?): PlayerQueueCapture? {
        val player = engine.masterPlayer
        val mediaItemCount = player.mediaItemCount
        if (mediaItemCount <= 0) {
            return null
        }
        val mediaItems = ArrayList<MediaItem>(mediaItemCount)
        for (index in 0 until mediaItemCount) {
            mediaItems.add(player.getMediaItemAt(index))
        }
        return PlayerQueueCapture(
            mediaItems = mediaItems,
            currentMediaId = player.currentMediaItem?.mediaId,
            currentMediaItemIndex = player.currentMediaItemIndex,
            currentPositionMs = player.currentPosition,
            playWhenReady = playWhenReadyOverride ?: player.playWhenReady,
            repeatMode = player.repeatMode,
            shuffleEnabled = isManualShuffleEnabled,
        )
    }

    /** Pure: safe on any thread. */
    private fun buildPlaybackSnapshot(capture: PlayerQueueCapture): PlaybackQueueSnapshot? {
        val snapshotItems = ArrayList<PlaybackQueueItemSnapshot>(capture.mediaItems.size)
        for (mediaItem in capture.mediaItems) {
            val metadata = mediaItem.mediaMetadata
            val uri = mediaItem.localConfiguration?.uri?.toString()
                ?: metadata.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)

            if (mediaItem.mediaId.isBlank() || uri.isNullOrBlank()) {
                continue
            }

            val durationMs = metadata.extras
                ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION)
                ?.takeIf { it > 0L }

            snapshotItems.add(
                PlaybackQueueItemSnapshot(
                    mediaId = mediaItem.mediaId,
                    // Se guarda la URI canónica, nunca la URL del proxy local: esa lleva
                    // dentro un puerto que solo existe en el arranque actual del servidor.
                    // Persistirla dejaba la cola envenenada para la sesión siguiente.
                    uri = CloudStreamUris.canonicalize(uri),
                    title = metadata.title?.toString(),
                    artist = metadata.artist?.toString(),
                    albumTitle = metadata.albumTitle?.toString(),
                    artworkUri = resolveStoredArtworkUriString(metadata),
                    durationMs = durationMs,
                // The brain's context survives a restart: the Autoplay line is drawn from it, and an
                // engine item must come back as an engine item or it would be taken for an anchor.
                ).withBrainTag(com.theveloper.pixelplay.data.brain.BrainExtras.read(metadata.extras))
            )
        }

        if (snapshotItems.isEmpty()) {
            return null
        }

        val currentMediaId = capture.currentMediaId
        val indexFromMediaId = currentMediaId
            ?.let { id -> snapshotItems.indexOfFirst { it.mediaId == id } }
            ?.takeIf { it >= 0 }

        val safeCurrentIndex = when {
            indexFromMediaId != null -> indexFromMediaId
            capture.currentMediaItemIndex in snapshotItems.indices -> capture.currentMediaItemIndex
            else -> 0
        }

        val safeRepeatMode = when (capture.repeatMode) {
            Player.REPEAT_MODE_OFF,
            Player.REPEAT_MODE_ONE,
            Player.REPEAT_MODE_ALL -> capture.repeatMode
            else -> Player.REPEAT_MODE_OFF
        }

        return PlaybackQueueSnapshot(
            items = snapshotItems,
            currentMediaId = currentMediaId,
            currentIndex = safeCurrentIndex,
            currentPositionMs = capture.currentPositionMs.coerceAtLeast(0L),
            playWhenReady = capture.playWhenReady,
            repeatMode = safeRepeatMode,
            shuffleEnabled = capture.shuffleEnabled,
        )
    }

    private suspend fun restorePlaybackQueueSnapshotIfNeeded() {
        val alreadyHasQueue = withContext(Dispatchers.Main.immediate) {
            engine.masterPlayer.mediaItemCount > 0
        }
        if (alreadyHasQueue) return

        val snapshot = runCatching {
            userPreferencesRepository.getPlaybackQueueSnapshotOnce()
        }.getOrNull() ?: return

        if (snapshot.items.isEmpty()) {
            return
        }

        val allowBackgroundPlayback = runCatching {
            userPreferencesRepository.keepPlayingInBackgroundFlow.first()
        }.getOrDefault(keepPlayingInBackground)
        val shouldRestorePlaying = snapshot.playWhenReady && allowBackgroundPlayback

        val restoredItems = snapshot.items.mapNotNull(::buildMediaItemFromSnapshot)
        if (restoredItems.isEmpty()) {
            lastPersistedPlaybackSnapshot = null
            userPreferencesRepository.setPlaybackQueueSnapshot(null)
            return
        }

        val resolvedIndex = when {
            snapshot.currentIndex in restoredItems.indices -> snapshot.currentIndex
            !snapshot.currentMediaId.isNullOrBlank() -> {
                restoredItems.indexOfFirst { it.mediaId == snapshot.currentMediaId }
                    .takeIf { it >= 0 } ?: 0
            }
            else -> 0
        }

        val preparedItems = restoredItems.toMutableList()
        preparedItems.getOrNull(resolvedIndex)?.let { currentItem ->
            val resolvedCurrentItem = runCatching { engine.resolveMediaItem(currentItem) }.getOrNull()
            if (resolvedCurrentItem != null && resolvedCurrentItem != currentItem) {
                preparedItems[resolvedIndex] = resolvedCurrentItem
            }
        }

        var restoredPlaying = shouldRestorePlaying
        withContext(Dispatchers.Main.immediate) {
            val player = engine.masterPlayer
            if (player.mediaItemCount > 0) {
                return@withContext
            }

            val safeRepeatMode = when (snapshot.repeatMode) {
                Player.REPEAT_MODE_OFF,
                Player.REPEAT_MODE_ONE,
                Player.REPEAT_MODE_ALL -> snapshot.repeatMode
                else -> Player.REPEAT_MODE_OFF
            }

            // A fresh player is never "playing": a true here is a play press (widget, headset)
            // that arrived while the queue was still being read, and the restore must not undo it.
            val playNow = shouldPlayRestoredQueue(
                snapshotWasPlaying = snapshot.playWhenReady,
                keepPlayingInBackground = allowBackgroundPlayback,
                playPressedBeforeRestore = player.playWhenReady,
                snapshotAgeMs = System.currentTimeMillis() - snapshot.savedAtEpochMs,
            )
            restoredPlaying = playNow

            isRestoringPlaybackSnapshot = true
            try {
                player.setMediaItems(
                    preparedItems,
                    resolvedIndex,
                    snapshot.currentPositionMs.coerceAtLeast(0L)
                )
                if (playNow || preparedItems.size <= PAUSED_RESTORE_PREPARE_QUEUE_LIMIT) {
                    player.prepare()
                }
                player.repeatMode = safeRepeatMode
                player.shuffleModeEnabled = false
                isManualShuffleEnabled = snapshot.shuffleEnabled
                player.playWhenReady = playNow
            } finally {
                isRestoringPlaybackSnapshot = false
            }
            // The restore flag keeps enforcement out of the listener callbacks above, so a saved
            // queue that resumes on a song whose artist was blocked since would otherwise play it.
            if (playNow) enforceBlockedArtists(Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        }

        Timber.tag(TAG).i(
            "Restored playback snapshot: items=%d index=%d playWhenReady=%s",
            restoredItems.size,
            snapshot.currentIndex,
            restoredPlaying
        )
        schedulePlaybackSnapshotPersist(immediate = true)
    }

    private fun buildMediaItemFromSnapshot(snapshotItem: PlaybackQueueItemSnapshot): MediaItem? {
        if (snapshotItem.mediaId.isBlank() || snapshotItem.uri.isBlank()) {
            return null
        }

        // Repara colas guardadas por versiones anteriores, que sí escribieron la URL del
        // proxy con su puerto. Sin esto, quien ya tuviera una cola envenenada seguiría
        // chocando contra un puerto cerrado por mucho que se arregle el guardado.
        val item = snapshotItem.copy(uri = CloudStreamUris.canonicalize(snapshotItem.uri))

        val metadataBuilder = MediaMetadata.Builder()
        snapshotItem.title?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setTitle(it) }
        snapshotItem.artist?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setArtist(it) }
        snapshotItem.albumTitle?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setAlbumTitle(it) }
        MediaItemBuilder.externalControllerArtworkUri(this, snapshotItem.artworkUri)
            ?.let { metadataBuilder.setArtworkUri(it) }

        val extras = Bundle().apply {
            putBoolean(
                MediaItemBuilder.EXTERNAL_EXTRA_FLAG,
                snapshotItem.mediaId.startsWith("external:")
            )
            putString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI, item.uri)
            if (item.uri.startsWith("spotify://")) {
                item.uri.removePrefix("spotify://").substringBefore('?').trim('/').takeIf { it.isNotBlank() }?.let {
                    putString(MediaItemBuilder.EXTERNAL_EXTRA_SPOTIFY_ID, it)
                }
            }
            snapshotItem.albumTitle?.takeIf { it.isNotBlank() }?.let {
                putString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM, it)
            }
            snapshotItem.artworkUri?.takeIf { it.isNotBlank() }?.let {
                putString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART, it)
            }
            snapshotItem.durationMs?.takeIf { it > 0L }?.let {
                putLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, it)
            }
            com.theveloper.pixelplay.data.brain.BrainExtras.write(this, snapshotItem.brainTag())
        }
        metadataBuilder.setExtras(extras)

        return MediaItem.Builder()
            .setMediaId(snapshotItem.mediaId)
            .setUri(MediaItemBuilder.playbackUri(item.uri))
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun getOpenAppPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            setPackage(packageName)
            action = WearIntents.ACTION_OPEN_PLAYER
            addCategory(Intent.CATEGORY_DEFAULT)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("ACTION_SHOW_PLAYER", true) // Signal to MainActivity to show the player
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    // --- LÓGICA PARA ACTUALIZACIÓN DE WIDGETS Y DATOS ---
    private var followUpMediaSessionUiRefreshJob: Job? = null
    private var mediaSessionButtonRefreshJob: Job? = null
    private var lastAppliedMediaButtonSignature: String? = null

    // Called off the main thread by WidgetUpdateManager: the Cast SDK and the player are read on Main.
    private suspend fun resolveCurrentMediaIdForWear(): String? = withContext(Dispatchers.Main) {
        val remoteSongId = castSyncCoordinator.resolveRemoteSnapshot()?.songId
        if (!remoteSongId.isNullOrBlank()) {
            remoteSongId
        } else {
            engine.masterPlayer.currentMediaItem?.mediaId
        }
    }

    /** The cast queue's revision inputs, read on the main thread (the Cast SDK requires it). */
    private class RemoteQueueRevisionInput(val tokens: List<String>, val currentItemId: Int)

    private fun readRemoteQueueRevisionInput(): RemoteQueueRevisionInput? {
        val remoteClient = castSyncCoordinator.currentRemoteMediaClient()
        val remoteStatus = remoteClient?.mediaStatus
        val remoteQueueItems = remoteStatus?.queueItems.orEmpty()
        if (remoteQueueItems.isEmpty()) return null
        val remoteTokens = remoteQueueItems.map { item ->
            item.customData
                ?.optString("songId")
                ?.takeIf { it.isNotBlank() }
                ?: item.media?.contentId
                ?: item.itemId.toString()
        }
        return RemoteQueueRevisionInput(remoteTokens, remoteStatus?.currentItemId ?: 0)
    }

    // The local queue revision walks the whole timeline; it only changes with the timeline
    // (an immutable snapshot, so identity is enough) or the current index.
    private var cachedWearQueueRevisionTimeline: Timeline? = null
    private var cachedWearQueueRevisionIndex = -1
    private var cachedWearQueueRevision = ""

    /**
     * Off the main thread: [timeline] is an immutable snapshot and [remoteInput] was read on Main.
     */
    private fun buildWearQueueRevision(
        timeline: Timeline,
        currentIndex: Int,
        currentMediaId: String?,
        remoteInput: RemoteQueueRevisionInput?,
    ): String {
        if (remoteInput != null) {
            return encodeWearQueueRevision(remoteInput.tokens, remoteInput.currentItemId)
        }

        if (timeline.isEmpty) {
            return currentMediaId.orEmpty()
        }
        if (timeline === cachedWearQueueRevisionTimeline && currentIndex == cachedWearQueueRevisionIndex) {
            return cachedWearQueueRevision
        }

        val window = Timeline.Window()
        val tokens = buildList(timeline.windowCount) {
            for (index in 0 until timeline.windowCount) {
                timeline.getWindow(index, window)
                val mediaItem = window.mediaItem
                add(
                    mediaItem.mediaId.ifBlank {
                        mediaItem.localConfiguration?.uri?.toString()
                            ?: mediaItem.mediaMetadata.title?.toString()
                            ?: index.toString()
                    }
                )
            }
        }
        val safeCurrentIndex = currentIndex.coerceIn(0, (timeline.windowCount - 1).coerceAtLeast(0))
        return encodeWearQueueRevision(tokens, safeCurrentIndex).also {
            cachedWearQueueRevisionTimeline = timeline
            cachedWearQueueRevisionIndex = currentIndex
            cachedWearQueueRevision = it
        }
    }

    private fun encodeWearQueueRevision(queueTokens: List<String>, currentIndex: Int): String {
        if (queueTokens.isEmpty()) return ""
        return buildString {
            append(currentIndex)
            append('|')
            queueTokens.forEachIndexed { index, token ->
                if (index > 0) append(',')
                append(token)
            }
        }.hashCode().toString()
    }

    /**
     * Runs off the main thread (WidgetUpdateManager calls it on Default). Everything that must be
     * read on Main (the player, the Cast SDK, service fields written on Main) is read in the one
     * `withContext(Dispatchers.Main)` block below. [includeWearState] is false when no watch is
     * reachable: the Wear-only parts (lyrics, queue revision, watch palette) are then skipped.
     */
    private suspend fun buildPlayerInfo(includeWearState: Boolean): PlayerInfo {
        // Batch all main-thread reads into a single context switch (was 7 separate hops → 1)
        var currentItem: MediaItem? = null
        var isPlaying = false
        var repeatMode = Player.REPEAT_MODE_OFF
        var currentPosition = 0L
        var totalDuration = 0L
        var snapshotWindowIndex = 0
        var snapshotTimeline: Timeline = Timeline.EMPTY
        var remoteSnapshot: RemotePlaybackSnapshot? = null
        var remoteQueueRevisionInput: RemoteQueueRevisionInput? = null
        var favoriteIdsSnapshot: Set<String> = emptySet()
        var manualShuffleSnapshot = false

        withContext(Dispatchers.Main) {
            // The Connect session player reports the device's play state and position.
            val player = connectSessionPlayer ?: engine.masterPlayer
            currentItem = player.currentMediaItem
            isPlaying = player.isPlaying
            repeatMode = player.repeatMode
            currentPosition = player.currentPosition
            totalDuration = player.duration.coerceAtLeast(0)
            snapshotWindowIndex = player.currentMediaItemIndex
            snapshotTimeline = player.currentTimeline
            remoteSnapshot = castSyncCoordinator.resolveRemoteSnapshot()
            if (includeWearState) {
                remoteQueueRevisionInput = readRemoteQueueRevisionInput()
            }
            favoriteIdsSnapshot = favoriteSongIds
            manualShuffleSnapshot = isManualShuffleEnabled
        }

        var shuffleEnabled = manualShuffleSnapshot // Manual shuffle for sync with PlayerViewModel

        var title = currentItem?.mediaMetadata?.title?.toString().orEmpty()
        var artist = currentItem?.mediaMetadata?.artist?.toString().orEmpty()
        var mediaId = currentItem?.mediaId
        var artworkUri = resolveWidgetArtworkUriCandidates(currentItem?.mediaMetadata).firstOrNull()
        var artworkData = currentItem?.mediaMetadata?.artworkData

        remoteSnapshot?.let { remote ->
            if (remote.title.isNotBlank()) {
                title = remote.title
            }
            if (remote.artist.isNotBlank()) {
                artist = remote.artist
            }
            if (!remote.songId.isNullOrBlank()) {
                mediaId = remote.songId
            }
            if (remote.artworkUri != null) {
                artworkUri = remote.artworkUri
            }
            isPlaying = remote.isPlaying
            currentPosition = remote.currentPositionMs
            if (remote.totalDurationMs > 0L) {
                totalDuration = remote.totalDurationMs
            }
            repeatMode = remote.repeatMode
            shuffleEnabled = remote.isShuffleEnabled
        }

        val artworkCandidates = resolveWidgetArtworkUriCandidates(
            metadata = currentItem?.mediaMetadata,
            preferredArtworkUri = artworkUri,
        )
        val (artBytes, artUriString) = getAlbumArtForWidget(
            mediaId = mediaId,
            embeddedArt = artworkData,
            artUris = artworkCandidates,
        )

        // Merge theme preference reads into a single context switch
        val themeInputs = withContext(Dispatchers.IO) {
            WidgetThemeInputs(
                playerTheme = themePreferencesRepository.playerThemePreferenceFlow.first(),
                paletteStyle = AlbumArtPaletteStyle.fromStorageKey(themePreferencesRepository.albumArtPaletteStyleFlow.first().storageKey),
                colorAccuracyLevel = AlbumArtColorAccuracy.clamp(themePreferencesRepository.albumArtColorAccuracyFlow.first()),
                accentSeed = AccentColor.seedOrNull(themePreferencesRepository.accentColorFlow.first())
            )
        }
        val playerTheme = themeInputs.playerTheme
        val paletteStyle = themeInputs.paletteStyle
        val colorAccuracyLevel = themeInputs.colorAccuracyLevel
        val accentSeed = themeInputs.accentSeed

        val schemePair: ColorSchemePair? = when {
            // Player Theme › Accent Color with a chosen accent: the app's accent scheme (memoised,
            // and this runs off the main thread). With the default accent, Material You below.
            playerTheme == ThemePreference.DYNAMIC && accentSeed != null ->
                AccentColorSchemes.pairFor(accentSeed)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && playerTheme == ThemePreference.DYNAMIC ->
                // Only changes with the wallpaper colours (a configuration change, which clears it).
                cachedDynamicSchemePair ?: ColorSchemePair(
                    light = dynamicLightColorScheme(applicationContext),
                    dark = dynamicDarkColorScheme(applicationContext)
                ).also { cachedDynamicSchemePair = it }
            artUriString != null ->
                // Skip heavy palette recomputation when art, style, and accuracy haven't changed
                if (
                    artUriString == cachedSchemeArtUri &&
                    paletteStyle == cachedSchemePaletteStyle &&
                    colorAccuracyLevel == cachedSchemeColorAccuracy
                ) {
                    cachedColorSchemePair
                } else {
                    colorSchemeProcessor.getOrGenerateColorScheme(
                        albumArtUri = artUriString,
                        paletteStyle = paletteStyle,
                        colorAccuracyLevel = colorAccuracyLevel
                    ).also {
                        cachedSchemeArtUri = artUriString
                        cachedSchemePaletteStyle = paletteStyle
                        cachedSchemeColorAccuracy = colorAccuracyLevel
                        cachedColorSchemePair = it
                    }
                }
            else -> null
        }

        val widgetColors = schemePair?.let {
            WidgetThemeColors(
                lightSurfaceContainer = it.light.surfaceContainer.toArgb(),
                lightSurfaceContainerLowest = it.light.surfaceContainerLowest.toArgb(),
                lightSurfaceContainerLow = it.light.surfaceContainerLow.toArgb(),
                lightSurfaceContainerHigh = it.light.surfaceContainerHigh.toArgb(),
                lightSurfaceContainerHighest = it.light.surfaceContainerHighest.toArgb(),
                lightTitle = it.light.onSurface.toArgb(),
                lightArtist = it.light.onSurfaceVariant.toArgb(),
                lightPlayPauseBackground = it.light.primary.toArgb(),
                lightPlayPauseIcon = it.light.onPrimary.toArgb(),
                lightPrevNextBackground = it.light.onPrimary.toArgb(),
                lightPrevNextIcon = it.light.primary.toArgb(),
                
                darkSurfaceContainer = it.dark.surfaceContainer.toArgb(),
                darkSurfaceContainerLowest = it.dark.surfaceContainerLowest.toArgb(),
                darkSurfaceContainerLow = it.dark.surfaceContainerLow.toArgb(),
                darkSurfaceContainerHigh = it.dark.surfaceContainerHigh.toArgb(),
                darkSurfaceContainerHighest = it.dark.surfaceContainerHighest.toArgb(),
                darkTitle = it.dark.onSurface.toArgb(),
                darkArtist = it.dark.onSurfaceVariant.toArgb(),
                darkPlayPauseBackground = it.dark.primary.toArgb(),
                darkPlayPauseIcon = it.dark.onPrimary.toArgb(),
                darkPrevNextBackground = it.dark.onPrimary.toArgb(),
                darkPrevNextIcon = it.dark.primary.toArgb()
            )
        }
        val wearThemePalette = if (includeWearState) schemePair?.let { buildWearThemePalette(it.dark) } else null

        val isFavorite = mediaId != null && favoriteIdsSnapshot.contains(mediaId)
        val lyrics = if (includeWearState) resolveWearLyrics(mediaId) else null
        val wearQueueRevision = if (includeWearState) {
            buildWearQueueRevision(
                timeline = snapshotTimeline,
                currentIndex = snapshotWindowIndex,
                currentMediaId = mediaId,
                remoteInput = remoteQueueRevisionInput,
            )
        } else {
            ""
        }

        val queueItems = mutableListOf<com.theveloper.pixelplay.data.model.QueueItem>()
        // Reuse snapshotTimeline / snapshotWindowIndex captured at the top — no extra main-thread hop
        if (!snapshotTimeline.isEmpty) {
            val window = Timeline.Window()

            // Empezar desde la siguiente canción en la cola
            val startIndex = if (snapshotWindowIndex + 1 < snapshotTimeline.windowCount) snapshotWindowIndex + 1 else 0

            // Limitar el número de elementos de la cola a 4
            val endIndex = (startIndex + 4).coerceAtMost(snapshotTimeline.windowCount)
            for (i in startIndex until endIndex) {
                snapshotTimeline.getWindow(i, window)
                val mediaItem = window.mediaItem
                val songId = mediaItem.mediaId.toLongOrNull()
                if (songId != null) {
                    val initialQueueArtworkUri = resolveWidgetArtworkUriCandidates(mediaItem.mediaMetadata)
                        .firstOrNull()
                    val queueArtworkUri = when {
                        initialQueueArtworkUri == null -> resolveRepositoryArtworkUri(mediaItem.mediaId)
                        initialQueueArtworkUri.scheme?.lowercase() == "content" &&
                            initialQueueArtworkUri.authority == "$packageName.provider" ->
                            resolveRepositoryArtworkUri(mediaItem.mediaId) ?: initialQueueArtworkUri
                        else -> initialQueueArtworkUri
                    }
                    queueItems.add(
                        com.theveloper.pixelplay.data.model.QueueItem(
                            id = songId,
                            albumArtUri = queueArtworkUri?.toString()
                        )
                    )
                }
            }
        }

        return PlayerInfo(
            songTitle = title,
            artistName = artist,
            isPlaying = isPlaying,
            albumArtUri = artUriString,
            albumArtBitmapData = artBytes,
            currentPositionMs = currentPosition,
            totalDurationMs = totalDuration,
            isFavorite = isFavorite,
            lyrics = lyrics,
            queue = queueItems,
            themeColors = widgetColors,
            isShuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
            wearThemePalette = wearThemePalette,
            wearQueueRevision = wearQueueRevision,
        )
    }

    private suspend fun resolveWearLyrics(mediaId: String?): com.theveloper.pixelplay.data.model.Lyrics? {
        val songId = mediaId?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            withContext(Dispatchers.IO) {
                val song = musicRepository.getSong(songId).first() ?: return@withContext null
                musicRepository.getStoredLyrics(song)?.first
            }
        }.getOrElse { error ->
            Timber.tag(TAG).d(error, "Unable to resolve Wear lyrics for mediaId=%s", songId)
            null
        }
    }

    // Color scheme cache: skip recomputation when art URI, palette style, and accuracy haven't changed
    private var cachedSchemeArtUri: String? = null
    private var cachedSchemePaletteStyle: AlbumArtPaletteStyle? = null
    private var cachedSchemeColorAccuracy: Int = AlbumArtColorAccuracy.DEFAULT
    private var cachedColorSchemePair: ColorSchemePair? = null
    @Volatile
    private var cachedDynamicSchemePair: ColorSchemePair? = null

    /** The theme preferences [buildPlayerInfo] reads in one IO hop. */
    private data class WidgetThemeInputs(
        val playerTheme: String,
        val paletteStyle: AlbumArtPaletteStyle,
        val colorAccuracyLevel: Int,
        val accentSeed: Int?
    )

    private var cachedWidgetArtFromEmbedded = false
    private var cachedWidgetArtSourceKey: String? = null
    private var cachedWidgetArtResolvedUri: String? = null
    private var cachedWidgetArtBytes: ByteArray? = null
    private var cachedWidgetArtLoadFailureKey: String? = null
    private var cachedWidgetArtLoadFailureAtMs: Long = 0L

    private fun invalidateCachedWidgetArtwork() {
        cachedWidgetArtFromEmbedded = false
        cachedWidgetArtSourceKey = null
        cachedWidgetArtResolvedUri = null
        cachedWidgetArtBytes = null
        cachedWidgetArtLoadFailureKey = null
        cachedWidgetArtLoadFailureAtMs = 0L
    }

    private suspend fun getAlbumArtForWidget(
        mediaId: String?,
        embeddedArt: ByteArray?,
        artUris: List<Uri>,
    ): Pair<ByteArray?, String?> = withContext(Dispatchers.IO) {
        val candidateUriStrings = LinkedHashSet<String>().apply {
            artUris.forEach { candidate ->
                candidate.toString()
                    .takeIf { it.isNotBlank() }
                    ?.let(::add)
            }
        }.toList()
        val preferredUriString = candidateUriStrings.firstOrNull()
        val sourceKey = buildWidgetArtworkSourceKey(
            mediaId = mediaId,
            candidateUriStrings = candidateUriStrings,
        )

        // Same song, same art sources: reuse the bytes we already produced. This check used to
        // run after re-encoding the embedded art, so every play/pause decoded and re-encoded it.
        // Embedded art still wins over bytes that were loaded from a URI.
        val hasEmbeddedArt = embeddedArt != null && embeddedArt.isNotEmpty()
        if (
            sourceKey != null &&
            sourceKey == cachedWidgetArtSourceKey &&
            cachedWidgetArtBytes != null &&
            (cachedWidgetArtFromEmbedded || !hasEmbeddedArt)
        ) {
            return@withContext cachedWidgetArtBytes to (cachedWidgetArtResolvedUri ?: preferredUriString)
        }

        // Try embedded art first — but fall through to URI loading if sanitization fails
        val sanitizedFromEmbedded = embeddedArt?.takeIf { it.isNotEmpty() }?.let { bytes ->
            runCatching {
                ArtworkTransportSanitizer.sanitizeEncodedBytes(
                    data = bytes,
                    config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                )
            }.getOrNull()
        }

        if (sanitizedFromEmbedded != null) {
            cachedWidgetArtFromEmbedded = true
            cachedWidgetArtSourceKey = sourceKey
            cachedWidgetArtResolvedUri = preferredUriString
            cachedWidgetArtBytes = sanitizedFromEmbedded
            cachedWidgetArtLoadFailureKey = null
            cachedWidgetArtLoadFailureAtMs = 0L
            return@withContext sanitizedFromEmbedded to preferredUriString
        }
        if (sourceKey != null && sourceKey == cachedWidgetArtLoadFailureKey) {
            val failureAgeMs = SystemClock.elapsedRealtime() - cachedWidgetArtLoadFailureAtMs
            if (failureAgeMs < WIDGET_ART_FAILURE_RETRY_MS) {
                return@withContext null to preferredUriString
            }
        }

        val repositoryArtUriString = if (mediaId.isNullOrBlank()) {
            null
        } else {
            resolveRepositoryArtworkUri(mediaId)?.toString()
        }
        val resolvedUriStrings = LinkedHashSet<String>().apply {
            addAll(candidateUriStrings)
            repositoryArtUriString
                ?.takeIf { it.isNotBlank() }
                ?.let(::add)
        }

        for (candidateUriString in resolvedUriStrings) {
            val candidateUri = parseArtworkUriString(candidateUriString) ?: continue
            val loadedBytes = loadArtworkBytesForWidget(candidateUri)
            if (loadedBytes != null) {
                cachedWidgetArtFromEmbedded = false
                cachedWidgetArtSourceKey = sourceKey
                cachedWidgetArtResolvedUri = candidateUriString
                cachedWidgetArtBytes = loadedBytes
                cachedWidgetArtLoadFailureKey = null
                cachedWidgetArtLoadFailureAtMs = 0L
                return@withContext loadedBytes to candidateUriString
            }
        }

        cachedWidgetArtLoadFailureKey = sourceKey
        cachedWidgetArtLoadFailureAtMs = SystemClock.elapsedRealtime()
        return@withContext null to (repositoryArtUriString ?: preferredUriString)
    }

    private fun resolveStoredArtworkUriString(metadata: MediaMetadata?): String? {
        metadata ?: return null
        return metadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART)
            ?.takeIf { it.isNotBlank() }
            ?: metadata.artworkUri
                ?.toString()
                ?.takeIf { it.isNotBlank() }
    }

    private fun resolveWidgetArtworkUriCandidates(
        metadata: MediaMetadata?,
        preferredArtworkUri: Uri? = null,
    ): List<Uri> {
        val candidates = LinkedHashSet<String>()
        preferredArtworkUri
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let(candidates::add)
        resolveStoredArtworkUriString(metadata)?.let(candidates::add)
        metadata?.artworkUri
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let(candidates::add)
        return candidates.mapNotNull(::parseArtworkUriString)
    }

    private fun parseArtworkUriString(rawArtworkUri: String?): Uri? {
        if (rawArtworkUri.isNullOrBlank()) {
            return null
        }

        return MediaItemBuilder.artworkUri(rawArtworkUri)
            ?: if (rawArtworkUri.startsWith("/")) {
                Uri.fromFile(java.io.File(rawArtworkUri))
            } else {
                runCatching { rawArtworkUri.toUri() }.getOrNull()
            }
    }

    private fun buildWidgetArtworkSourceKey(
        mediaId: String?,
        candidateUriStrings: List<String>,
    ): String? {
        val normalizedMediaId = mediaId?.takeIf { it.isNotBlank() }
        if (normalizedMediaId == null && candidateUriStrings.isEmpty()) {
            return null
        }
        return buildString {
            normalizedMediaId?.let {
                append("mediaId=")
                append(it)
            }
            if (candidateUriStrings.isNotEmpty()) {
                if (isNotEmpty()) append('|')
                append(candidateUriStrings.joinToString(separator = ","))
            }
        }
    }

    private fun resolveArtworkUri(metadata: MediaMetadata?): Uri? {
        metadata ?: return null
        metadata.artworkUri?.let { return it }
        val extrasUri = metadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return parseArtworkUriString(extrasUri)
    }

    private suspend fun resolveRepositoryArtworkUri(mediaId: String?): Uri? {
        val songId = mediaId?.takeIf { it.isNotBlank() } ?: return null
        val song = withContext(Dispatchers.IO) {
            musicRepository.getSong(songId).first()
        } ?: return null

        return MediaItemBuilder.artworkUri(song.albumArtUriString)
            ?: song.albumArtUriString
                ?.takeIf { it.isNotBlank() }
                ?.let { raw ->
                    if (raw.startsWith("/")) Uri.fromFile(java.io.File(raw))
                    else runCatching { Uri.parse(raw) }.getOrNull()
                }
    }

    public suspend fun loadArtworkBytesForWidget(uri: Uri): ByteArray? {
        val uriString = uri.toString()
        val scheme = uri.scheme?.lowercase()
        val isLocalArtworkUri = com.theveloper.pixelplay.utils.LocalArtworkUri.isLocalArtworkUri(uriString)
        return when {
            isLocalArtworkUri || scheme == "content" || scheme == "file" || scheme == "android.resource" -> {
                runCatching {
                    AlbumArtUtils.openArtworkInputStream(applicationContext, uri)?.use { input ->
                        readBytesCapped(input, ArtworkTransportSanitizer.WIDGET_CONFIG.sourceBytesLimit)
                            ?.let { bytes ->
                                ArtworkTransportSanitizer.sanitizeEncodedBytes(
                                    data = bytes,
                                    config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                                )
                            }
                    }
                }.getOrElse { error ->
                    Timber.tag(TAG).w(error, "Widget artwork read failed for local uri=%s", uri)
                    null
                }
            }
            scheme == "http" || scheme == "https" -> {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL(uriString).openConnection() as? HttpURLConnection)
                        ?: return null
                    connection.connectTimeout = 4_000
                    connection.readTimeout = 6_000
                    connection.instanceFollowRedirects = true
                    connection.doInput = true
                    connection.inputStream.use { input ->
                        readBytesCapped(input, ArtworkTransportSanitizer.WIDGET_CONFIG.sourceBytesLimit)
                            ?.let { bytes ->
                                ArtworkTransportSanitizer.sanitizeEncodedBytes(
                                    data = bytes,
                                    config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                                )
                            }
                    }
                } catch (error: Exception) {
                    Timber.tag(TAG).w(error, "Widget artwork read failed for remote uri=%s", uri)
                    null
                } finally {
                    connection?.disconnect()
                }
            }
            else -> loadArtworkBytesViaCoil(applicationContext, uri)
        }
    }

    private fun readBytesCapped(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        // Pre-size to 4× the read-buffer to reduce reallocation churn on typical album art
        // (50–300 KB). Still far below the maxBytes cap enforced in the loop below.
        val output = ByteArrayOutputStream(DEFAULT_STREAM_BUFFER_SIZE * 4)
        val buffer = ByteArray(DEFAULT_STREAM_BUFFER_SIZE)
        var totalRead = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            totalRead += read
            if (totalRead > maxBytes) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray().takeIf { it.isNotEmpty() }
    }

    fun isSongFavorite(songId: String?): Boolean {
        return songId != null && favoriteSongIds.contains(songId)
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val hasPlaybackIntent = session.player.hasForegroundPlaybackIntent()

        // Android 12+ (API 31+): keep the service foreground while playback is intended,
        // even if an OEM offload path reports READY/BUFFERING without audio for a moment.
        // That gives the generic offload fallback time to rebuild the player instead of
        // letting task removal/backgrounding tear the session down first.
        val shouldStartInForeground = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            startInForegroundRequired || hasPlaybackIntent
        } else {
            startInForegroundRequired
        }

        try {
            super.onUpdateNotification(session, shouldStartInForeground)
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "onUpdateNotification suppressed: ${e.message}")
        }
    }

    override fun startForegroundService(serviceIntent: Intent?): ComponentName? {
        // Android 12+ (API 31+): Media3 calls startForegroundService asynchronously
        // (e.g. after bitmap loading or Cast SDK callbacks). By that time the app may
        // already be in the background, causing ForegroundServiceStartNotAllowedException.
        // Do not fall back to startService(): on Android 12+ that turns the original
        // foreground-service exception into BackgroundServiceStartNotAllowedException,
        // which Media3 does not handle and crashes the process. If the service is
        // already foreground, Media3's subsequent startForeground() call will simply
        // update the notification.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return try {
                super.startForegroundService(serviceIntent)
            } catch (e: ForegroundServiceStartNotAllowedException) {
                Timber.tag(TAG).w(
                    e,
                    "startForegroundService not allowed; ignoring redundant self-start request"
                )
                serviceIntent?.component ?: ComponentName(this, javaClass)
            } catch (e: BackgroundServiceStartNotAllowedException) {
                // Thrown when startForegroundService() itself is called while the app is in a
                // background-cached state (distinct from ForegroundServiceStartNotAllowedException).
                // Safe to swallow: the service is either already running or Media3 will retry.
                Timber.tag(TAG).w(
                    e,
                    "startForegroundService blocked (app in background); ignoring self-start request"
                )
                serviceIntent?.component ?: ComponentName(this, javaClass)
            }
        }
        return super.startForegroundService(serviceIntent)
    }

    private fun refreshMediaSessionUi(session: MediaSession, force: Boolean = false) {
        val pendingSignature = buildMediaButtonPreferencesSignature(session)
        if (!force && pendingSignature == lastAppliedMediaButtonSignature) {
            return
        }

        mediaSessionButtonRefreshJob?.cancel()
        mediaSessionButtonRefreshJob = serviceScope.launch {
            if (!force) {
                delay(MEDIA_SESSION_BUTTON_DEBOUNCE_MS)
            }
            if (mediaSession !== session) {
                return@launch
            }

            val latestSignature = buildMediaButtonPreferencesSignature(session)
            if (latestSignature == lastAppliedMediaButtonSignature) {
                return@launch
            }

            val buttons = buildMediaButtonPreferences(session)
            // setMediaButtonPreferences triggers a notification update internally via
            // MediaControllerListener.onMediaButtonPreferencesChanged → onUpdateNotificationInternal,
            // which correctly determines if the service should run in foreground.
            // Do NOT manually call onUpdateNotification(session, false) here — that bypasses
            // Media3's shouldRunInForeground logic and can remove foreground status, leading to
            // ForegroundServiceStartNotAllowedException when async callbacks fire later.
            session.setMediaButtonPreferences(buttons)
            lastAppliedMediaButtonSignature = latestSignature
        }
    }

    private fun closeNotificationPlayer() {
        stopPlaybackAndUnload(
            reason = "notification_close_button",
            preservePlaybackSnapshot = false
        )
    }

    private fun stopPlaybackAndUnload(
        reason: String,
        preservePlaybackSnapshot: Boolean = true,
    ) {
        Timber.tag(TAG).d(
            "Stopping playback and unloading service. reason=%s",
            reason
        )
        isPlaybackUnloadInProgress = true
        endSpotifyConnectForUnload()
        followUpMediaSessionUiRefreshJob?.cancel()
        mediaSessionButtonRefreshJob?.cancel()
        widgetUpdateManager.cancel()
        playbackSnapshotPersistJob?.cancel()

        val sessionToRelease = mediaSession
        val player = sessionToRelease?.player ?: engine.masterPlayer

        clearHeadsetReconnectResume()
        cancelDurationSleepTimerInternal()
        endOfTrackTimerSongId = null

        if (preservePlaybackSnapshot) {
            persistPlaybackSnapshotOnUnload()
        } else {
            clearPlaybackSnapshotOnUnload()
        }

        listeningStatsTracker.finalizeCurrentSession(
            forceSynchronousPersistence = true,
            endReason = com.theveloper.pixelplay.brain.EndReason.STOPPED,
        )

        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()

        widgetUpdateManager.requestFullUpdate(true)
        stopForeground(STOP_FOREGROUND_REMOVE)

        stopSelf()
    }

    private fun persistPlaybackSnapshotOnUnload() {
        val snapshot = capturePlaybackSnapshotFromPlayer(playWhenReadyOverride = false)
        writePlaybackSnapshotOnUnload(snapshot)
    }

    private fun clearPlaybackSnapshotOnUnload() {
        writePlaybackSnapshotOnUnload(null)
    }

    private fun writePlaybackSnapshotOnUnload(snapshot: PlaybackQueueSnapshot?) {
        lastPersistedPlaybackSnapshot = null
        playbackSnapshotUnloadWriteJob?.cancel()
        playbackSnapshotUnloadWriteJob = appScope.launch {
            runCatching {
                userPreferencesRepository.setPlaybackQueueSnapshot(snapshot)
            }.onFailure { e ->
                Timber.tag(TAG).w(e, "Failed to persist playback snapshot during unload")
            }
        }
    }

    private fun refreshMediaSessionUiWithFollowUp(
        session: MediaSession,
        delayMs: Long = 250L
    ) {
        refreshMediaSessionUi(session, force = true)
        followUpMediaSessionUiRefreshJob?.cancel()
        followUpMediaSessionUiRefreshJob = serviceScope.launch {
            delay(delayMs)
            if (mediaSession === session) {
                refreshMediaSessionUi(session)
            }
        }
    }

    private fun updateManualShuffleState(
        session: MediaSession,
        enabled: Boolean,
        broadcast: Boolean
    ) {
        val changed = isManualShuffleEnabled != enabled
        isManualShuffleEnabled = enabled
        session.player.shuffleModeEnabled = enabled
        
        if (persistentShuffleEnabled) {
            serviceScope.launch {
                userPreferencesRepository.setShuffleOn(enabled)
            }
        }

        if (broadcast && changed) {
            val args = Bundle().apply {
                putBoolean(MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED, enabled)
            }
            session.broadcastCustomCommand(
                SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE, Bundle.EMPTY),
                args
            )
        }
        refreshMediaSessionUi(session)
        widgetUpdateManager.requestFullUpdate(true)
    }

    private fun setCurrentSongFavoriteState(
        session: MediaSession,
        targetFavoriteState: Boolean
    ): ListenableFuture<SessionResult> {
        val songId = session.player.currentMediaItem?.mediaId
            ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_UNKNOWN))

        val isCurrentlyFavorite = favoriteSongIds.contains(songId)
        if (isCurrentlyFavorite == targetFavoriteState) {
            refreshMediaSessionUi(session)
            widgetUpdateManager.requestFullUpdate(true)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        favoriteSongIds = if (targetFavoriteState) {
            favoriteSongIds + songId
        } else {
            favoriteSongIds - songId
        }

        refreshMediaSessionUi(session)
        widgetUpdateManager.requestFullUpdate(true)

        serviceScope.launch {
            Timber.tag("MusicService")
                .d("Applying favorite=$targetFavoriteState for songId: $songId")
            musicRepository.setFavoriteStatus(songId, targetFavoriteState)
            refreshMediaSessionUi(session)
            widgetUpdateManager.requestFullUpdate(true)
        }

        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    private data class ContextQueueResolution(
        val mediaItems: MutableList<MediaItem>,
        val startIndex: Int
    )

    private fun controllerKey(controller: MediaSession.ControllerInfo): String {
        return "${controller.packageName}:${controller.uid}"
    }

    private fun rememberLastBrowsedParent(controller: MediaSession.ControllerInfo, parentId: String) {
        synchronized(controllerLastBrowsedParent) {
            controllerLastBrowsedParent[controllerKey(controller)] = parentId
        }
    }

    private fun getLastBrowsedParent(controller: MediaSession.ControllerInfo): String? {
        return synchronized(controllerLastBrowsedParent) {
            controllerLastBrowsedParent[controllerKey(controller)]
        }
    }

    private fun clearLastBrowsedParent(controller: MediaSession.ControllerInfo) {
        synchronized(controllerLastBrowsedParent) {
            controllerLastBrowsedParent.remove(controllerKey(controller))
        }
    }

    private suspend fun resolveContextQueueForRequestedItem(
        requestedItem: MediaItem,
        controller: MediaSession.ControllerInfo
    ): ContextQueueResolution? {
        var contextType = requestedItem.mediaMetadata.extras
            ?.getString(AutoMediaBrowseTree.CONTEXT_TYPE_EXTRA)
        var contextId = requestedItem.mediaMetadata.extras
            ?.getString(AutoMediaBrowseTree.CONTEXT_ID_EXTRA)

        if (contextType.isNullOrBlank()) {
            val parentId = requestedItem.mediaMetadata.extras
                ?.getString(AutoMediaBrowseTree.CONTEXT_PARENT_ID_EXTRA)
                ?: getLastBrowsedParent(controller)
            val parentContext = parentId?.let { resolveAutoContextFromParentId(it) }
            contextType = parentContext?.first
            contextId = parentContext?.second
        }

        if (contextType.isNullOrBlank()) {
            return null
        }

        val queueSongs = autoMediaBrowseTree.getSongsForContext(contextType, contextId)
        if (queueSongs.isEmpty()) {
            return null
        }

        val startIndex = queueSongs.indexOfFirst { it.id == requestedItem.mediaId }
        if (startIndex < 0) {
            return null
        }

        val queueMediaItems = withContext(Dispatchers.IO) {
            queueSongs.map { song ->
                MediaItemBuilder.buildForExternalController(this@MusicService, song)
            }
        }.toMutableList()

        return ContextQueueResolution(
            mediaItems = queueMediaItems,
            startIndex = startIndex
        )
    }

    /**
     * Toggles between the currently playing item's vocals and a TAIS Studio instrumental render.
     *
     * Used to be a hard swap via [Player.replaceMediaItem] — silence the description above still
     * applies to *why* that path can't go through [MediaLibrarySession.Callback.onSetMediaItems]
     * (it always rebuilds items from [musicRepository] by mediaId, discarding any URI a client
     * attaches). But replacing the source outright meant a re-buffer/decode gap and an audible
     * cut exactly when the vocals dropped out — the opposite of what "instrumental toggle" should
     * feel like. [instrumentalCrossfadeController] keeps a second, silent player already primed
     * on the instrumental in lockstep with this one, so toggling is just a volume ramp between
     * two players already running in sync — no swap, no gap, no re-seek.
     */
    private suspend fun applyStudioAudioOverride(
        session: MediaSession,
        overridePath: String?,
        request: CrossfadeRequest,
        clip: StudioClipRequest? = null,
    ): Boolean {
        // ExoPlayer requires main-thread access.
        return withContext(Dispatchers.Main) {
            val player = session.player
            if (overridePath == null) {
                // The vocals come back spatial when Spatial audio is on: the stage first, then Sing's fade.
                realSpatialPlayback.prepareForSingReturn()
                instrumentalCrossfadeController.crossfadeToOriginal(player).also { realSpatialPlayback.endSingReturn() }
            } else if (clip == null) {
                // One owner of the main volume at a time: a Spatial audio render gives it back before Sing fades, and
                // none starts until Sing's switch is over (done, refused or cancelled).
                try {
                    realSpatialPlayback.yieldToSing()
                    instrumentalCrossfadeController.crossfadeToInstrumental(player, request)
                } finally {
                    realSpatialPlayback.endSingSwitch()
                }
            } else {
                // A Sing preview clip: found by the song playing now and the clip's start, never by a path a caller sent.
                val songId = player.currentMediaItem?.mediaId
                val file = songId?.let { id ->
                    withContext(Dispatchers.IO) {
                        com.theveloper.pixelplay.data.tais.SingClipStore.find(
                            com.theveloper.pixelplay.data.tais.SingClipStore.directory(this@MusicService), id, clip.startMs
                        )
                    }
                }
                if (file == null) {
                    false
                } else {
                    try {
                        realSpatialPlayback.yieldToSing()
                        instrumentalCrossfadeController.crossfadeToInstrumental(
                            player,
                            request,
                            com.theveloper.pixelplay.data.service.player.SingClipSource(
                                file = file,
                                window = com.theveloper.pixelplay.data.tais.SingClipWindow(clip.startMs, clip.endMs),
                                returnAtMs = clip.returnAtMs,
                                returnFadeMs = clip.returnFadeMs ?: CrossfadeRequest().fadeMs,
                            ),
                        )
                    } finally {
                        realSpatialPlayback.endSingSwitch()
                    }
                }
            }
        }
    }

    /** The Sing preview clip a studio-audio command asks for (null: the full instrumental, or the vocals). */
    private class StudioClipRequest(val startMs: Long, val endMs: Long, val returnAtMs: Long?, val returnFadeMs: Long?)

    private fun studioClipRequest(args: Bundle): StudioClipRequest? {
        if (!args.containsKey(MusicNotificationProvider.EXTRA_STUDIO_CLIP_START_MS) ||
            !args.containsKey(MusicNotificationProvider.EXTRA_STUDIO_CLIP_END_MS)
        ) return null
        val start = args.getLong(MusicNotificationProvider.EXTRA_STUDIO_CLIP_START_MS)
        val end = args.getLong(MusicNotificationProvider.EXTRA_STUDIO_CLIP_END_MS)
        if (start < 0 || end <= start) return null
        return StudioClipRequest(
            startMs = start,
            endMs = end,
            returnAtMs = if (args.containsKey(MusicNotificationProvider.EXTRA_STUDIO_CLIP_RETURN_AT_MS)) {
                args.getLong(MusicNotificationProvider.EXTRA_STUDIO_CLIP_RETURN_AT_MS)
            } else null,
            returnFadeMs = if (args.containsKey(MusicNotificationProvider.EXTRA_STUDIO_CLIP_RETURN_FADE_MS)) {
                args.getLong(MusicNotificationProvider.EXTRA_STUDIO_CLIP_RETURN_FADE_MS)
            } else null,
        )
    }

    private suspend fun resolveMediaItemsByIds(
        requestedItems: List<MediaItem>
    ): TrustedMediaItemsResolution {
        val songIds = requestedItems.map { it.mediaId }
        val songs = musicRepository.getSongsByIds(songIds).first()
        val songMap = songs.associateBy { it.id }

        return withContext(Dispatchers.IO) {
            resolveMediaItemsWithTrustedArtworkGrants(requestedItems) { mediaId ->
                songMap[mediaId]?.let { song ->
                    MediaItemBuilder.buildForExternalController(this@MusicService, song)
                }
            }
        }
    }

    private fun grantArtworkUriPermissions(
        targetPackage: String,
        mediaItems: List<MediaItem>
    ) {
        if (targetPackage.isBlank()) return

        val providerAuthority = "$packageName.provider"
        val artworkAuthority = "$packageName.artwork"
        mediaItems.forEach { mediaItem ->
            val artworkUri = resolveArtworkUri(mediaItem.mediaMetadata) ?: return@forEach
            val authority = artworkUri.authority
            if (artworkUri.scheme?.lowercase() != "content" ||
                (authority != providerAuthority && authority != artworkAuthority)
            ) {
                return@forEach
            }

            runCatching {
                grantUriPermission(targetPackage, artworkUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.onFailure { error ->
                Timber.tag(TAG).w(
                    error,
                    "Failed to grant artwork URI permission to package=%s uri=%s",
                    targetPackage,
                    artworkUri
                )
            }
        }
    }

    private fun resolveAutoContextFromParentId(parentId: String): Pair<String, String?>? {
        return when {
            parentId == AutoMediaBrowseTree.RECENT_ID -> AUTO_CONTEXT_RECENT to null
            parentId == AutoMediaBrowseTree.FAVORITES_ID -> AUTO_CONTEXT_FAVORITES to null
            parentId == AutoMediaBrowseTree.SONGS_ID -> AUTO_CONTEXT_ALL_SONGS to null
            parentId.startsWith(AutoMediaBrowseTree.ALBUM_PREFIX) -> {
                AUTO_CONTEXT_ALBUM to parentId.removePrefix(AutoMediaBrowseTree.ALBUM_PREFIX)
            }
            parentId.startsWith(AutoMediaBrowseTree.ARTIST_PREFIX) -> {
                AUTO_CONTEXT_ARTIST to parentId.removePrefix(AutoMediaBrowseTree.ARTIST_PREFIX)
            }
            parentId.startsWith(AutoMediaBrowseTree.PLAYLIST_PREFIX) -> {
                AUTO_CONTEXT_PLAYLIST to parentId.removePrefix(AutoMediaBrowseTree.PLAYLIST_PREFIX)
            }
            else -> null
        }
    }

    private fun buildMediaButtonPreferencesSignature(session: MediaSession): String {
        val player = session.player
        return buildString {
            append(player.currentMediaItem?.mediaId.orEmpty())
            append('|')
            append(isSongFavorite(player.currentMediaItem?.mediaId))
            append('|')
            append(isManualShuffleEnabled)
            append('|')
            append(player.repeatMode)
        }
    }

    private fun buildMediaButtonPreferences(session: MediaSession): List<CommandButton> {
        val player = session.player
        val songId = player.currentMediaItem?.mediaId
        val isFavorite = isSongFavorite(songId)
        val likeButton = CommandButton.Builder(
            if (isFavorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED
        )
            .setDisplayName("Like")
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_LIKE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val shuffleOn = isManualShuffleEnabled
        val shuffleCommandAction = if (shuffleOn) {
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF
        } else {
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON
        }
        val shuffleButton = CommandButton.Builder(
            if (shuffleOn) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF
        )
            .setDisplayName("Shuffle")
            .setSessionCommand(SessionCommand(shuffleCommandAction, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val repeatButton = CommandButton.Builder(
            when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
                Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
                else -> CommandButton.ICON_REPEAT_OFF
            }
        )
            .setDisplayName("Repeat")
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val closeButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(R.drawable.rounded_close_24)
            .setDisplayName(getString(R.string.close_notification_player))
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        // Let Media3 provide the primary previous/play-next transport buttons from player
        // commands instead of advertising custom back/forward slots here. When custom
        // SLOT_BACK/SLOT_FORWARD buttons are present, Media3 strips the legacy
        // ACTION_SKIP_TO_PREVIOUS/NEXT flags from PlaybackStateCompat, which causes some
        // OEM compact system players (including ColorOS Control Center) to gray out skip.
        return listOf(likeButton, closeButton, shuffleButton, repeatButton)
    }

    // ------------------------
    // Counted Play Controls
    // ------------------------
    fun startCountedPlay(count: Int) {
        val player = engine.masterPlayer
        val currentItem = player.currentMediaItem ?: return

        stopCountedPlay()  // reset previous

        countedPlayTarget = count
        countedPlayCount = 1
        countedOriginalId = currentItem.mediaId
        countedPlayActive = true

        // Force repeat-one
        player.repeatMode = Player.REPEAT_MODE_ONE

        val listener = object : Player.Listener {

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (!countedPlayActive) return

                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    countedPlayCount++

                    if (countedPlayCount > countedPlayTarget) {
                        player.pause()
                        stopCountedPlay()
                        return
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (!countedPlayActive) return

                // If user manually changes the song -> cancel
                if (mediaItem?.mediaId != countedOriginalId) {
                    stopCountedPlay()
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                // User explicitly changed repeat mode while counted play is active:
                // cancel counted play and accept the new mode instead of fighting back.
                if (countedPlayActive && repeatMode != Player.REPEAT_MODE_ONE) {
                    stopCountedPlay(restoreRepeatMode = false)
                }
            }
        }

        countedPlayListener = listener
        player.addListener(listener)
    }

    fun stopCountedPlay(restoreRepeatMode: Boolean = true) {
        if (!countedPlayActive) return

        countedPlayActive = false
        countedPlayTarget = 0
        countedPlayCount = 0
        countedOriginalId = null

        countedPlayListener?.let {
            engine.masterPlayer.removeListener(it)
        }
        countedPlayListener = null

        // Restore normal repeat mode (OFF) only when not triggered by a user repeat-mode change
        if (restoreRepeatMode) {
            engine.masterPlayer.repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    /**
     * Bridges a suspend block into a [ListenableFuture] for Media3 callback methods.
     */
    private fun <T> CoroutineScope.future(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        launch(Dispatchers.IO) {
            try {
                future.set(block())
            } catch (e: Exception) {
                future.setException(e)
            }
        }
        return future
    }
}

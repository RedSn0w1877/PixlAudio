package com.theveloper.pixelplay.data.service.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import com.theveloper.pixelplay.data.model.TransitionMode
import com.theveloper.pixelplay.data.model.TransitionResolution
import com.theveloper.pixelplay.data.model.TransitionSource
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.repository.TransitionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orchestrates song transitions by observing the player state and
 * commanding the DualPlayerEngine.
 */
@OptIn(UnstableApi::class)
@Singleton
class TransitionController @Inject constructor(
    private val engine: DualPlayerEngine,
    private val transitionRepository: TransitionRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val autoMix: com.theveloper.pixelplay.data.automix.AutoMixConductor,
) {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var transitionListener: Player.Listener? = null
    private var transitionSchedulerJob: Job? = null
    private var currentObservedPlayer: Player? = null

    private companion object {
        /** How often a scheduler waiting out a pause checks whether playback was resumed. */
        const val PAUSED_POLL_MS = 1_000L

        /** AutoMix: how often it is asked whether the mix is ready, and how long before the usual change it is too late for one. */
        const val WAIT_FOR_MIX_MS = 1_000L
        const val LAST_CHANCE_MS = 3_000L

        /** AutoMix: so late the mix can still be brought in step before it is its turn. */
        const val LATEST_MS = 1_500L
    }

    /**
     * The engine's current master. The scheduler reads it on every step instead of holding the
     * player it started with: a rebuild (Hi-Fi toggle, offload fallback) replaces the master
     * mid-song, and a held reference points at a released player whose position never advances,
     * so the countdown would never fire while pauseAtEnd (copied onto the new player) stopped
     * playback at the end of the song.
     */
    private val livePlayer: Player
        get() = engine.masterPlayer

    private val swapListener: (Player) -> Unit = { newPlayer ->
        Timber.tag("TransitionDebug").d("Controller detected player swap. Moving listener.")
        transitionListener?.let { listener ->
            currentObservedPlayer?.removeListener(listener)
            currentObservedPlayer = newPlayer
            newPlayer.addListener(listener)

            // Delay before scheduling so the incoming track's duration has time to resolve
            // and currentPosition stabilizes. Without this, scheduleTransitionFor reads
            // C.TIME_UNSET for duration, waits, then finds currentPosition already past
            // transitionPoint and fires another crossfade immediately on the new track.
            if (newPlayer.isPlaying) {
                val item = newPlayer.currentMediaItem
                if (item != null) {
                    scope.launch {
                        delay(1_000L)
                        // Re-check both that this is still the observed player AND that the
                        // track hasn't changed during the delay. If the user skipped while
                        // we were waiting, currentMediaItem will differ from the captured
                        // item and we must not schedule a transition for the stale track.
                        // onMediaItemTransition will have already fired for the new track,
                        // so we can safely drop this work.
                        if (currentObservedPlayer === newPlayer &&
                            newPlayer.currentMediaItem?.mediaId == item.mediaId
                        ) {
                            scheduleTransitionFor(item)
                        }
                    }
                }
            }
        }
    }

    /**
     * Attaches the controller to the player engine to start listening for state changes.
     */
    fun initialize() {
        if (transitionListener != null) return // Already initialized

        Timber.tag("TransitionDebug").d("Initializing TransitionController...")

        transitionListener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                Timber.tag("TransitionDebug").d("onMediaItemTransition: %s (reason=%d)", mediaItem?.mediaId, reason)
                // When we naturally move to a new song, ensure pauseAtEnd is OFF by default.
                engine.setPauseAtEndOfMediaItems(shouldPause = false)

                mediaItem?.let { scheduleTransitionFor(it) }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val job = transitionSchedulerJob
                if (isPlaying && (job == null || job.isCompleted)) {
                    // If playback resumes and no transition is scheduled, schedule one.
                    Timber.tag("TransitionDebug").d("Playback resumed. Checking if transition needs scheduling.")
                    engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) }
                }
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                    // The queue has changed (e.g., reordered, item removed).
                    Timber.tag("TransitionDebug").d("Timeline changed (reason=%d). Cancelling pending transition.", reason)
                    transitionSchedulerJob?.cancel()
                    engine.cancelNext()

                    // Try to reschedule for the current item
                     engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) }
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                // A seek moves the transition point closer or further: wake the countdown so it
                // re-measures instead of sleeping through the new target.
                if (reason == Player.DISCONTINUITY_REASON_SEEK) countdownWakeups.trySend(Unit)
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                // The countdown's sleep is scaled by the playback speed.
                countdownWakeups.trySend(Unit)
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                Timber.tag("TransitionDebug").d("Repeat mode changed to %d. Rescheduling transition.", repeatMode)
                transitionSchedulerJob?.cancel()
                engine.cancelNext()
                engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) }
            }
        }

        // Initial setup
        currentObservedPlayer = engine.masterPlayer
        currentObservedPlayer?.addListener(transitionListener!!)
        engine.addPlayerSwapListener(swapListener)
    }

    /** Wakes the crossfade countdown early (a seek or a speed change). Conflated. */
    private val countdownWakeups = Channel<Unit>(Channel.CONFLATED)

    /**
     * Owners that currently forbid transitions (e.g. the lyrics tap-sync editor, which needs the
     * song to stay on player A at its own speed until the end). Main thread only.
     */
    private val suspendedBy = mutableSetOf<String>()

    /** Stops scheduling transitions until every owner has called [resume]. */
    fun suspend(owner: String) {
        if (!suspendedBy.add(owner) || suspendedBy.size > 1) return
        Timber.tag("TransitionDebug").d("Transitions suspended by %s", owner)
        transitionSchedulerJob?.cancel()
        transitionSchedulerJob = null
        engine.cancelNext()
    }

    fun resume(owner: String) {
        if (!suspendedBy.remove(owner) || suspendedBy.isNotEmpty()) return
        Timber.tag("TransitionDebug").d("Transitions resumed by %s", owner)
        if (transitionListener == null) return
        engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) }
    }

    private fun scheduleTransitionFor(currentMediaItem: MediaItem) {
        // Cancel any existing job first and reset pauseAtEnd so a stale `true`
        // from the previous job doesn't cause an unexpected pause.
        transitionSchedulerJob?.cancel()
        engine.setPauseAtEndOfMediaItems(shouldPause = false)
        if (suspendedBy.isNotEmpty()) return

        transitionSchedulerJob = scope.launch {
            // If a transition is currently running, cancel it immediately.
            // We are on a new track (or starting fresh), so the old crossfade is stale.
            if (engine.isTransitionRunning()) {
                Timber.tag("TransitionDebug").d("Cancelling active transition to schedule next...")
                engine.cancelNext()
            }

            // Debounce preparing the next track during rapid skips
            delay(1500)

            val player = engine.masterPlayer
            val repeatMode = player.repeatMode
            val transitionTarget = engine.getNextTransitionTarget(currentMediaItem, repeatMode)

            // If there is no next track and we're not looping, cancel any pending transition and stop.
            if (transitionTarget == null) {
                Timber.tag("TransitionDebug").d(
                    "No next track (currentIndex=%d, count=%d, repeatMode=%d). No transition.",
                    player.currentMediaItemIndex,
                    player.mediaItemCount,
                    repeatMode,
                )
                engine.cancelNext()
                return@launch
            }

            val nextMediaItem = transitionTarget.mediaItem

            val playlistId = currentMediaItem.mediaMetadata.extras?.getString("playlistId")
            val fromTrackId = currentMediaItem.mediaId
            val toTrackId = nextMediaItem.mediaId

            Timber.tag("TransitionDebug").d("Resolving settings for playlistId=%s, %s -> %s", playlistId, fromTrackId, toTrackId)

            // Check global crossfade toggle first
            val isCrossfadeEnabledFlow = userPreferencesRepository.isCrossfadeEnabledFlow

            // Use collectLatest to automatically cancel and restart the logic if settings change.
            val settingsFlow = if (playlistId != null) {
                transitionRepository.resolveTransitionSettings(playlistId, fromTrackId, toTrackId)
            } else {
                Timber.tag("TransitionDebug").d("Missing playlistId. Using global settings.")
                transitionRepository.getGlobalSettings().map {
                    TransitionResolution(
                        settings = it,
                        source = TransitionSource.GLOBAL_DEFAULT
                    )
                }
            }

            combine(settingsFlow, isCrossfadeEnabledFlow, autoMix.isOn) { resolution, isEnabled, isMixed ->
                Triple(resolution, isEnabled, isMixed)
            }.distinctUntilChanged() // Crucial: prevents restarting the job if the same settings are emitted again
            .collectLatest { (resolution, isEnabled, isMixed) ->

                // A settings change while the fade is already running must not touch it: the
                // branches below cancel it or re-prepare (and so clear) the incoming player.
                if (engine.isTransitionRunning()) return@collectLatest

                val settings = resolution.settings
                engine.setAutoMixOn(isMixed)
                if (!isMixed) autoMix.stop()
                // A change the person has set up for exactly these two songs stays as it is.
                else if (resolution.source == TransitionSource.GLOBAL_DEFAULT || resolution.source == TransitionSource.PLAYLIST_DEFAULT) {
                    val fadeMs = if (isEnabled && settings.mode != TransitionMode.NONE) settings.durationMs.toLong().coerceAtLeast(500L) else 0L
                    if (mixInto(currentMediaItem, transitionTarget, repeatMode, fadeMs)) return@collectLatest
                }
                Timber.tag("TransitionDebug").d(
                    "Settings resolved: Mode=%s, Duration=%dms, GlobalEnabled=%s, Source=%s",
                    settings.mode, settings.durationMs, isEnabled, resolution.source
                )

                val isGloballyDisabled = resolution.source == TransitionSource.GLOBAL_DEFAULT && !isEnabled

                // If globally disabled and we are using the global defaults, use no transition.
                if (isGloballyDisabled) {
                    Timber.tag("TransitionDebug").d("Crossfade globally disabled. Using default gap.")
                    engine.cancelNext()
                    engine.setPauseAtEndOfMediaItems(shouldPause = false)
                    return@collectLatest
                }

                // If transition is disabled or has no duration, do nothing.
                if (settings.mode == TransitionMode.NONE || settings.durationMs <= 0) {
                    Timber.tag("TransitionDebug").d("Transition disabled or zero duration.")
                    engine.cancelNext()
                    engine.setPauseAtEndOfMediaItems(shouldPause = false)
                    return@collectLatest
                }

                Timber.tag("TransitionDebug").d("Preparing next track for overlap: %s", nextMediaItem.mediaId)
                engine.prepareNext(transitionTarget)

                // Wait for the player to report a valid duration.
                var duration = livePlayer.duration
                while ((duration == C.TIME_UNSET || duration <= 0) && isActive) {
                    delay(500)
                    duration = livePlayer.duration
                    Timber.tag("TransitionDebug").v("Waiting for duration... (%d)", duration)
                }

                if (!isActive) return@collectLatest

                val minFade = 500L
                val guardWindow = 150L

                if (duration < minFade + guardWindow) {
                    Timber.tag("TransitionDebug").w("Track too short for crossfade (duration=%d).", duration)
                    engine.cancelNext()
                    engine.setPauseAtEndOfMediaItems(false)
                    return@collectLatest
                }

                val maxFadeDuration = (duration - guardWindow).coerceAtLeast(minFade)
                val effectiveDuration = settings.durationMs.toLong()
                    .coerceAtLeast(minFade)
                    .coerceAtMost(maxFadeDuration)

                val transitionPoint = duration - effectiveDuration

                Timber.tag("TransitionDebug").d(
                    "Scheduled %s at %d ms (SongDur: %d). Fade duration: %d ms",
                    settings.mode, transitionPoint, duration, effectiveDuration
                )

                // --- CRITICAL FIX: Enable Pause At End ---
                // We want to control the transition manually, so we prevent auto-advance.
                engine.setPauseAtEndOfMediaItems(shouldPause = true)
                Timber.tag("TransitionDebug").d("Enabled pauseAtEndOfMediaItems to prevent auto-skip.")

                if (transitionPoint <= livePlayer.currentPosition) {
                    // Paused inside the fade window (a scrub, a restored queue): wait for play
                    // instead of un-pausing the user's playback.
                    awaitPlayIntent()
                    if (!isActive) return@collectLatest
                    val remaining = (duration - livePlayer.currentPosition).coerceAtLeast(0L)
                    if (remaining > 0L) {
                        val adjustedDuration = remaining.coerceAtMost(effectiveDuration)
                        Timber.tag("TransitionDebug").w("Already past transition point! Triggering immediately.")
                        engine.performTransition(settings.copy(durationMs = adjustedDuration.toInt()))
                    } else {
                        Timber.tag("TransitionDebug").w("Too close to end (%d ms left). Skipping to avoid glitch.", remaining)
                        engine.cancelNext()
                        engine.setPauseAtEndOfMediaItems(shouldPause = false)
                    }
                    return@collectLatest
                }

                // Wait loop with adaptive sleep. Far from the target it sleeps in one go until ~4 s
                // before it (scaled by the playback speed) instead of waking every second for the
                // whole song; a seek or a speed change wakes it early to re-measure. 250ms
                // near-end cadence still lands the crossfade within ±125ms of the target —
                // imperceptible for a multi-second overlap.
                countdownWakeups.tryReceive() // drop a wake-up left over from before this song
                while (livePlayer.currentPosition < transitionPoint && isActive) {
                    val remaining = transitionPoint - livePlayer.currentPosition
                    val speed = livePlayer.playbackParameters.speed.coerceAtLeast(0.1f)
                    val sleep = when {
                        remaining > 5000 -> ((remaining - 4000) / speed).toLong()
                        remaining > 1000 -> 250L
                        else -> 50L
                    }.coerceAtMost(remaining).coerceAtLeast(1L)
                    if (remaining < 2000 && remaining % 500 < 50) {
                        Timber.tag("TransitionDebug").v("Countdown: %d ms to transition", remaining)
                    }
                    withTimeoutOrNull(sleep) { countdownWakeups.receive() }
                }

                // A seek into the window while paused ends the countdown too: wait for play.
                awaitPlayIntent()

                // Final check to ensure the job wasn't cancelled while waiting.
                if (isActive) {
                    val remaining = (duration - livePlayer.currentPosition).coerceAtLeast(0L)
                    if (remaining > 0L) {
                        val adjustedDuration = remaining.coerceAtMost(effectiveDuration)
                        Timber.tag("TransitionDebug").d("FIRING TRANSITION NOW!")
                        engine.performTransition(settings.copy(durationMs = adjustedDuration.toInt()))
                    } else {
                        Timber.tag("TransitionDebug").w("Too close to end (%d ms left). Skipping to avoid glitch.", remaining)
                        engine.cancelNext()
                        engine.setPauseAtEndOfMediaItems(shouldPause = false)
                    }
                } else {
                    Timber.tag("TransitionDebug").d("Job cancelled before firing.")
                    engine.setPauseAtEndOfMediaItems(shouldPause = false)
                }
            }
        }
    }

    /**
     * AutoMix: waits until the mix into the next song lies ready and its place has come, and plays it. False when it will not happen (no good way
     * between these two songs, not ready before the usual change is due, another speed, Sing or a Spatial render is heard): then the usual change follows.
     */
    private suspend fun mixInto(current: MediaItem, target: DualPlayerEngine.TransitionTarget, repeatMode: Int, fadeMs: Long): Boolean {
        if (repeatMode == Player.REPEAT_MODE_ONE || target.mediaItem.mediaId == current.mediaId) return false
        autoMix.prepare(current, target.mediaItem)
        var mix = autoMix.ready(current, target.mediaItem)
        while (mix == null) {
            if (autoMix.isHopeless(current, target.mediaItem)) return false
            val duration = livePlayer.duration
            if (duration > 0 && duration - livePlayer.currentPosition < fadeMs + LAST_CHANCE_MS) return false
            delay(WAIT_FOR_MIX_MS)
            mix = autoMix.ready(current, target.mediaItem)
        }
        val fromMs = (mix.fromA * 1000).toLong()
        // From here on this song must not run into the next one by itself.
        engine.prepareNext(target, startPositionMs = (mix.inB(mix.turns) * 1000).toLong().let { (it - MixHandOver.LEAD_MS).coerceAtLeast(0L) })
        engine.setPauseAtEndOfMediaItems(shouldPause = true)
        countdownWakeups.tryReceive()
        while (livePlayer.currentPosition < fromMs) {
            val remaining = fromMs - livePlayer.currentPosition
            val speed = livePlayer.playbackParameters.speed.coerceAtLeast(0.1f)
            withTimeoutOrNull((if (remaining > 5_000) (remaining - 4_000) / speed else 50f).toLong().coerceIn(1L, 60_000L)) { countdownWakeups.receive() }
            if (!mix.file.isFile) return false
        }
        awaitPlayIntent()
        // Gone past its place (a jump into the last seconds), or something a mix can't go together with.
        if (livePlayer.currentPosition > fromMs + LATEST_MS || livePlayer.playbackParameters != PlaybackParameters.DEFAULT || engine.mixBlocked()) return false
        val started = kotlinx.coroutines.CompletableDeferred<Boolean>()
        engine.performMix(
            mix,
            started = { ok -> if (ok) autoMix.onMixStarted(mix, current, target.mediaItem, android.os.SystemClock.elapsedRealtime()); started.complete(ok) },
            ended = { end ->
                if (end != MixEnd.NOT_STARTED) autoMix.onMixEnded(mix)
                // The person went on in the old song: its change has to be thought out again.
                if (end == MixEnd.BACK_TO_OLD) scope.launch { engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) } }
            },
        )
        return started.await()
    }

    /** Suspends while the master is paused (playWhenReady off); returns at once when it is playing. */
    private suspend fun awaitPlayIntent() {
        while (!livePlayer.playWhenReady && currentCoroutineContext().isActive) {
            delay(PAUSED_POLL_MS)
        }
    }

    /**
     * Cleans up resources and listeners.
     */
    fun release() {
        Timber.tag("TransitionDebug").d("Releasing controller.")
        transitionSchedulerJob?.cancel()
        engine.removePlayerSwapListener(swapListener)
        transitionListener?.let { currentObservedPlayer?.removeListener(it) }
        transitionListener = null
        currentObservedPlayer = null
        scope.cancel()
    }
}

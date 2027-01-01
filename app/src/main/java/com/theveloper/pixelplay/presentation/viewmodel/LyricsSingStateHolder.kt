package com.theveloper.pixelplay.presentation.viewmodel

import android.content.Context
import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.cloudstudio.CloudSingStart
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.service.player.SingClipEvents
import com.theveloper.pixelplay.data.service.player.SingClipTimeline
import com.theveloper.pixelplay.data.tais.SingClipWindow
import com.theveloper.pixelplay.data.worker.CloudPhase
import com.theveloper.pixelplay.data.worker.InstrumentalRenderJob
import com.theveloper.pixelplay.data.worker.InstrumentalRenderJobs
import com.theveloper.pixelplay.data.worker.RenderJobState
import com.theveloper.pixelplay.data.worker.RenderSource
import com.theveloper.pixelplay.presentation.lyrics.model.PreparedLyrics
import com.theveloper.pixelplay.presentation.lyrics.sing.SingOnlineProbe
import com.theveloper.pixelplay.presentation.lyrics.sing.SingRoute
import com.theveloper.pixelplay.presentation.lyrics.sing.VocalGapFinder
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** Which words the Sing button shows while it works. */
enum class SingPhase {
    IDLE,

    /** The instrumental is being rendered on this phone ("Removing vocals 40%"). */
    ON_DEVICE,

    /** The cloud is preparing it ("Preparing…"). */
    CLOUD,

    /** The cloud job waits for Wi-Fi ("Waiting for Wi-Fi"). */
    CLOUD_WIFI,

    /** The instrumental is ready and the player is switching to it; the button still says "Sing". */
    SWITCHING,
}

/** The lyrics toolbar's Sing button. */
@Immutable
data class SingUi(
    /** Vocals are off: the song plays through its studio instrumental. */
    val active: Boolean = false,
    /** False while Cast or a Spotify Connect speaker plays: the instrumental swap is local only. */
    val enabled: Boolean = true,
    /** The instrumental is being prepared (the person's job, or quiet automatic work while it runs). */
    val rendering: Boolean = false,
    /** 0..1 while the render runs; null while it is queued (or not rendering). */
    val progress: Float? = null,
    /** Which words go with [rendering]. */
    val phase: SingPhase = SingPhase.IDLE,
    /** It is there and waits for the tap that starts it, see [LyricsSingStateHolder.hold]. */
    val ready: Boolean = false,
)

/** What the person is waiting for after a Sing tap. */
enum class SingWait {
    NONE,

    /** The tap started (or joined) a cloud job; the song switches when its instrumental lands. */
    CLOUD,

    /** The instrumental was already on this phone (or just rendered here): the player is switching to it. */
    SWITCHING,

    /** The cloud's instrumental landed; the player waits for a gap between sung words, then fades. */
    SWITCHING_AFTER_CLOUD,
}

/** Pure: what the Sing button shows for this state. */
fun singUi(
    available: Boolean,
    active: Boolean,
    job: InstrumentalRenderJob?,
    remoteActive: Boolean,
    wait: SingWait = SingWait.NONE,
): SingUi {
    val enabled = !remoteActive
    if (active) return SingUi(active = true, enabled = enabled)
    when (wait) {
        SingWait.SWITCHING_AFTER_CLOUD ->
            return SingUi(enabled = enabled, rendering = true, progress = 1f, phase = SingPhase.CLOUD)
        SingWait.SWITCHING -> return SingUi(enabled = enabled, phase = SingPhase.SWITCHING)
        SingWait.CLOUD -> if (!available) {
            // The person asked for the cloud's version: show its steps, with the job's fill once it exists.
            val cloudJob = job?.takeIf { it.source == RenderSource.CLOUD && !it.state.isFinished }
            return SingUi(
                enabled = enabled,
                rendering = true,
                progress = cloudJob?.percent?.coerceIn(0, 100)?.div(100f),
                phase = if (cloudJob?.phase == CloudPhase.WAITING_FOR_WIFI) SingPhase.CLOUD_WIFI else SingPhase.CLOUD,
            )
        }
        SingWait.NONE -> Unit
    }
    // Quiet automatic work only counts once it actually runs: Automatic Studio queues songs that
    // wait for idle playback and a charged battery, and "Removing vocals…" on every queued song
    // would claim work that isn't happening (a tap starts the person's own render instead).
    // A cloud job only shows while the person waits for it (above): it is not a render on this phone.
    val rendering = job != null && job.source == RenderSource.ON_DEVICE && !job.state.isFinished &&
        !available && (!job.automatic || job.state == RenderJobState.RUNNING)
    return SingUi(
        active = false,
        enabled = enabled,
        rendering = rendering,
        progress = if (rendering && job?.state == RenderJobState.RUNNING) job.percent.coerceIn(0, 100) / 100f else null,
        phase = if (rendering) SingPhase.ON_DEVICE else SingPhase.IDLE,
    )
}

/** How the player places the fade to a cloud instrumental: start at this position, fade this long. */
data class CrossfadePlan(val startAtPositionMs: Long?, val fadeMs: Int)

/** What the player should do for a Sing tap; [PlayerViewModel] sends it to MusicService. */
sealed interface SingRequest {
    /** Switch to the song's instrumental; [plan] places the fade at a word gap (null: at once, at the current position). */
    data class Instrumental(val path: String, val plan: CrossfadePlan? = null) : SingRequest

    /**
     * Switch to the cloud's preview clip of the song while its full instrumental is still on its way: the clip holds
     * [window] of the song. [plan] places the fade in at a word gap, [returnPlan] the fade back to the vocals at a gap
     * just before the clip runs out (the player does that on its own if the full instrumental hasn't landed by then).
     */
    data class Clip(
        val path: String,
        val window: SingClipWindow,
        val plan: CrossfadePlan,
        val returnPlan: CrossfadePlan,
    ) : SingRequest

    data object Original : SingRequest
}

/**
 * Sing on the lyrics page: vocals off / on through the song's studio instrumental. It replaces the old
 * floating instrumental pill and owns the instrumental state that used to sit in [PlayerViewModel]
 * (`studioInstrumentalActive` / `Available`).
 *
 * A tap on Sing, in order:
 * 1. An instrumental is already on this phone: the song switches to it now, at the same position.
 * 2. Else, if the cloud can take the song ([SingRoute]): a Sing job starts there (or the song's job
 *    already on its way is joined). The original keeps playing with its karaoke lyrics, the button
 *    shows the cloud's progress, and when the instrumental lands the song fades to it at the next gap
 *    between sung words ([VocalGapFinder]), if it is still the song playing on this phone.
 * 3. Else the instrumental is rendered on this phone, and a toast says why the cloud was not used.
 *
 * The pending "switch when ready" lives here, not in a screen, so it survives closing the lyrics page.
 * It is per song: a new song starts with vocals and no pending switch. A second tap while it waits
 * cancels only the switch (the job keeps running and the file is kept for next time).
 * A cloud job that fails sends the next tap for that song to this phone. Cast and Spotify Connect play
 * elsewhere, where the local audio swap can't reach: Sing is off.
 *
 * Preview clips: a cloud Sing sends a short clip from the playhead ahead of the full song. When the clip lands
 * first (the song still current, the wish still pending) the song fades to it at a word gap, and the button says
 * "Vocals off"; the wish stays pending. Before the clip runs out the player brings the vocals back at a gap on its
 * own ([SingClipEvents]) and the button says "Preparing…" again; when the full instrumental lands it takes over
 * (from the clip at once, or from the vocals at a gap).
 */
@Singleton
class LyricsSingStateHolder @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val playbackStateHolder: PlaybackStateHolder,
    private val castStateHolder: CastStateHolder,
    private val spotifyConnect: SpotifyConnectStateHolder,
    private val renderJobs: InstrumentalRenderJobs,
    private val lyricsState: LyricsStateHolder,
    private val onlineProbe: SingOnlineProbe,
    private val clipEvents: SingClipEvents,
) {
    private val _active = MutableStateFlow(false)
    /** True while the current song plays through its instrumental (vocals off). */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _available = MutableStateFlow(false)
    /** True when a rendered instrumental exists on disk for the current song. */
    val available: StateFlow<Boolean> = _available.asStateFlow()

    private val currentJob = MutableStateFlow<InstrumentalRenderJob?>(null)
    private val remoteActive = MutableStateFlow(false)
    private val wait = MutableStateFlow(SingWait.NONE)

    /** Something to sing to has landed, and waits for [hold] to end. */
    private val ready = MutableStateFlow(false)
    private var holds = false
    private var heldJobs: List<InstrumentalRenderJob> = emptyList()

    private val _ui = MutableStateFlow(SingUi())
    val ui: StateFlow<SingUi> = _ui.asStateFlow()

    private val _requests = MutableSharedFlow<SingRequest>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val requests: SharedFlow<SingRequest> = _requests.asSharedFlow()

    private val _messages = MutableSharedFlow<String>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var scope: CoroutineScope? = null
    private val jobs = ArrayList<Job>(3)

    /** The song whose Sing tap waits for its render. */
    private val _waitsFor = MutableStateFlow<String?>(null)
    private var pendingSongId: String? by _waitsFor::value

    /** That song, for the parts of the app that say so elsewhere. */
    val waitsFor: StateFlow<String?> = _waitsFor.asStateFlow()

    /** Render jobs already answered (switched to, or reported failed), so each answers once. */
    private val answeredJobIds = HashSet<String>()
    /** Jobs the person stopped waiting for (a second tap): they keep running, but the button no longer shows them. */
    private val dismissedJobIds = HashSet<String>()
    /** The current song's jobs as WorkManager and Cloud Studio last reported them. */
    private var lastJobs: List<InstrumentalRenderJob> = emptyList()
    /** Songs whose cloud job failed: their next tap renders on this phone. */
    private val cloudFailedSongIds = HashSet<String>()
    /** A tap is choosing its route: further taps wait for it. */
    private var routing = false
    /** Counts switches and song changes, so a switch being planned can tell it was overtaken. */
    private var switchToken = 0
    /** The preview clip that plays now (vocals off, the full instrumental still awaited). */
    private var onClip: SingClipWindow? = null
    /** The preview clip the player was asked to switch to, until it answers. */
    private var clipInFlight: SingClipWindow? = null
    /** The song [followSong] follows, so the one left behind can take its preview clips with it. */
    private var followedSongId: String? = null

    fun initialize(coroutineScope: CoroutineScope) {
        scope = coroutineScope
        jobs.forEach { it.cancel() }
        jobs.clear()
        jobs += coroutineScope.launch {
            remoteFlow().collect { remoteActive.value = it }
        }
        jobs += coroutineScope.launch {
            clipEvents.left.collect { onClipLeft(it) }
        }
        jobs += coroutineScope.launch {
            combine(_available, _active, currentJob, remoteActive, wait) { available, active, job, remote, waiting ->
                singUi(available, active, job, remote, waiting)
            }
                .combine(ready) { ui, isReady -> if (isReady && !ui.active) ui.copy(rendering = true, progress = 1f, phase = SingPhase.CLOUD, ready = true) else ui }
                .distinctUntilChanged()
                .collect { _ui.value = it }
        }
        jobs += coroutineScope.launch {
            playbackStateHolder.stablePlayerState
                .map { it.currentSong?.id }
                .distinctUntilChanged()
                .collectLatest { songId -> followSong(songId) }
        }
    }

    private fun remoteFlow(): Flow<Boolean> = combine(
        castStateHolder.isRemotePlaybackActive,
        castStateHolder.isCastConnecting,
        spotifyConnect.playingOnName,
    ) { casting, connecting, connectDevice -> casting || connecting || connectDevice != null }

    private suspend fun followSong(songId: String?) {
        // Vocals come back with every new song, and a pending tap stays with its own song.
        _active.value = false
        _available.value = false
        currentJob.value = null
        answeredJobIds.clear()
        dismissedJobIds.clear()
        lastJobs = emptyList()
        switchToken++
        wait.value = SingWait.NONE
        onClip = null
        clipInFlight = null
        ready.value = false
        heldJobs = emptyList()
        if (pendingSongId != songId) pendingSongId = null
        val previous = followedSongId
        followedSongId = songId
        // The song left behind takes its preview clips with it (one still playing goes once the player lets go).
        if (previous != null && previous != songId) discardClipsOf(previous)
        if (songId == null) return
        _available.value = renderJobs.bestAvailablePath(songId) != null
        renderJobs.jobsFor(songId).collect { list -> onJobs(songId, list) }
    }

    private suspend fun discardClipsOf(songId: String) {
        try {
            renderJobs.discardClips(songId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // App start clears whatever is left.
            Timber.w(e, "Could not remove the Sing preview clips")
        }
    }

    /**
     * The lyrics page shows that the song is being made ready, and ends with a button. As long as that is there,
     * nothing changes by itself: what lands only makes it [SingUi.ready]. When it is gone, by the button or
     * because the listener went back to the words, the song changes over as it always did.
     */
    fun hold(on: Boolean) {
        if (holds == on) return
        holds = on
        if (on) return
        ready.value = false
        val songId = followedSongId ?: return
        if (pendingSongId == songId) onJobs(songId, heldJobs)
    }

    internal fun onJobs(songId: String, list: List<InstrumentalRenderJob>) {
        heldJobs = list
        // A preview clip is never the song's instrumental: the full jobs drive the button and the switch as before,
        // and a clip only bridges the wait for them.
        val (clips, full) = list.partition { it.isClip }
        lastJobs = full
        val job = pickJob(full)
        currentJob.value = job?.takeUnless { it.id in dismissedJobIds }
        if (job != null) onFullJob(songId, job)
        onClipJobs(songId, clips, fullReady = job?.state == RenderJobState.SUCCEEDED && job.instrumentalPath != null)
    }

    private fun onFullJob(songId: String, job: InstrumentalRenderJob) {
        val path = job.instrumentalPath
        when {
            job.state == RenderJobState.SUCCEEDED && path != null -> {
                // Already switched to, or finished before the latest tap (which found its file
                // gone from disk): nothing new.
                if (job.id in answeredJobIds) return
                _available.value = true
                if (pendingSongId == songId && holds && !remoteActive.value) {
                    ready.value = true
                } else if (pendingSongId == songId) {
                    answeredJobIds += job.id
                    pendingSongId = null
                    // A render landing while a Cast or Connect speaker plays doesn't touch this phone's player.
                    if (remoteActive.value) {
                        wait.value = SingWait.NONE
                    } else {
                        // From a playing preview clip the player swaps instrumentals at once (no gap to wait for).
                        switchTo(songId, path, afterCloud = job.source == RenderSource.CLOUD && onClip == null)
                    }
                }
            }
            // A person's render that failed or was stopped. Quiet automatic work that our own
            // enqueue cancelled is ignored, or the tap that cancelled it would answer itself.
            job.state.isFinished && !job.automatic -> {
                if (pendingSongId == songId && answeredJobIds.add(job.id)) {
                    pendingSongId = null
                    if (wait.value == SingWait.CLOUD) wait.value = SingWait.NONE
                    if (job.state == RenderJobState.CANCELLED) return
                    if (job.source == RenderSource.CLOUD) {
                        // The next tap for this song renders on this phone, instead of waiting on the cloud again.
                        cloudFailedSongIds += songId
                        _messages.tryEmit(context.getString(R.string.lyrics_sing_cloud_failed))
                    } else {
                        val reason = job.failureReason
                        if (reason != null) _messages.tryEmit(context.getString(R.string.lyrics_sing_failed, reason))
                    }
                }
            }
        }
    }

    /**
     * A preview clip that landed before the full instrumental, for the song the person is waiting on: the song switches
     * to it (each clip once). Never over an instrumental already playing, never for a song no longer waited on, never on
     * a Cast or Connect speaker, and not once the full instrumental is here. A failed clip says nothing: the full job
     * still comes.
     */
    private fun onClipJobs(songId: String, clips: List<InstrumentalRenderJob>, fullReady: Boolean) {
        val landed = clips.filter { it.state == RenderJobState.SUCCEEDED && it.instrumentalPath != null && it.id !in answeredJobIds }
            .maxByOrNull { it.createdAtMs } ?: return
        val window = landed.clip ?: return
        val path = landed.instrumentalPath ?: return
        val waitedOn = pendingSongId == songId && wait.value == SingWait.CLOUD
        if (!waitedOn || fullReady || _active.value || remoteActive.value) return
        if (holds) {
            // Only if it still holds what comes next: else it is the whole song that is waited for.
            if (SingClipTimeline.canSwitchAt(window, playbackStateHolder.exactPositionMs() + CROSSFADE_PREPARE_LEAD_MS)) ready.value = true
            return
        }
        answeredJobIds += landed.id
        switchToClip(songId, path, window)
    }

    /**
     * Asks the player to switch to a preview clip at the next gap between sung words, with the way back planned too (a
     * gap just before the clip runs out). The wish stays pending: the full instrumental takes over when it lands. A song
     * already past the clip keeps waiting for the full one.
     */
    private fun switchToClip(songId: String, path: String, window: SingClipWindow) {
        val scope = scope ?: return
        val token = ++switchToken
        wait.value = SingWait.SWITCHING_AFTER_CLOUD
        scope.launch {
            val prepared = settledLyrics()
            val offsetMs = lyricsState.currentSongSyncOffset.value.toLong()
            val nowPlayerMs = playbackStateHolder.exactPositionMs()
            val plan = planFrom(prepared, offsetMs, nowPlayerMs + CROSSFADE_PREPARE_LEAD_MS)
            val returnPlan = planFrom(prepared, offsetMs, SingClipTimeline.returnTriggerMs(window))
            val overtaken = token != switchToken || pendingSongId != songId ||
                playbackStateHolder.stablePlayerState.value.currentSong?.id != songId || remoteActive.value
            if (overtaken) {
                if (token == switchToken) wait.value = if (pendingSongId == songId) SingWait.CLOUD else SingWait.NONE
                return@launch
            }
            if (!SingClipTimeline.canSwitchAt(window, plan.startAtPositionMs ?: nowPlayerMs)) {
                wait.value = SingWait.CLOUD
                return@launch
            }
            clipInFlight = window
            _requests.tryEmit(SingRequest.Clip(path, window, plan, returnPlan))
            // The player answers through onInstrumentalPlaying / onSwitchFailed; if it never does, keep waiting.
            delay(SWITCH_ANSWER_TIMEOUT_MS)
            if (token == switchToken && wait.value == SingWait.SWITCHING_AFTER_CLOUD) {
                clipInFlight = null
                wait.value = if (pendingSongId == songId) SingWait.CLOUD else SingWait.NONE
            }
        }
    }

    /**
     * The player left the preview clip on its own (it was running out before the full instrumental landed, or a seek
     * left it): the vocals are back, and the button says "Preparing…" again while the wish is pending.
     */
    internal fun onClipLeft(songId: String) {
        if (onClip == null) return
        if (playbackStateHolder.stablePlayerState.value.currentSong?.id != songId) return
        onClip = null
        _active.value = false
        if (pendingSongId == songId) wait.value = SingWait.CLOUD
    }

    /** The tap on Sing. */
    fun onSingTapped() {
        val scope = scope ?: return
        val song = playbackStateHolder.stablePlayerState.value.currentSong ?: return
        if (remoteActive.value) {
            _messages.tryEmit(context.getString(R.string.lyrics_sing_remote_only))
            return
        }
        if (_active.value) {
            // Back to the original is final: nothing is pending any more.
            pendingSongId = null
            wait.value = SingWait.NONE
            switchToken++
            _requests.tryEmit(SingRequest.Original)
            return
        }
        // The player is already moving to the instrumental, or this tap's own route is still being chosen.
        if (wait.value == SingWait.SWITCHING || wait.value == SingWait.SWITCHING_AFTER_CLOUD || routing) return
        if (pendingSongId == song.id) {
            cancelPendingSwitch()
            return
        }
        routing = true
        scope.launch {
            try {
                route(song)
            } finally {
                routing = false
            }
        }
    }

    private suspend fun route(song: Song) {
        val path = renderJobs.bestAvailablePath(song.id)
        if (playbackStateHolder.stablePlayerState.value.currentSong?.id != song.id) return
        if (path != null) {
            // An instrumental is on this phone: switch now, at the same position.
            _available.value = true
            switchTo(song.id, path, afterCloud = false)
            return
        }
        // Nothing on disk, whatever an old finished job says (its file can be gone), so the
        // new render shows its progress.
        _available.value = false
        // Jobs that finished before this tap (yesterday's failure, a render whose file was
        // since deleted) belong to earlier taps: WorkManager can report them again before the
        // new job shows up, and they must not answer this one with a stale failure or a
        // switch to a missing file.
        lastJobs.forEach { if (it.state.isFinished) answeredJobIds += it.id }
        val running = pickJob(lastJobs)?.takeIf { !it.state.isFinished }
        when {
            // The person's render is already on its way (started here or from Song info): the
            // song switches when it lands.
            running != null && running.source == RenderSource.ON_DEVICE && !running.automatic -> {
                dismissedJobIds -= running.id
                currentJob.value = running
                pendingSongId = song.id
            }
            // A cloud job for this song is on its way (the person's, or the quiet automatic one, which a
            // Sing tap takes over): join it, whatever the cloud would say about a new job.
            running != null && running.source == RenderSource.CLOUD -> startCloud(song)
            else -> {
                val failedBefore = cloudFailedSongIds.remove(song.id)
                when (
                    val decision = SingRoute.choose(
                        existingPath = null,
                        cloud = renderJobs.cloudAvailability(song),
                        online = onlineProbe.isOnline(),
                        durationMs = song.duration,
                        cloudFailedForThisSong = failedBefore,
                    )
                ) {
                    SingRoute.Route.Cloud -> startCloud(song)
                    is SingRoute.Route.OnDevice -> renderOnDevice(song, decision.reason)
                    // Nothing on disk was already handled above.
                    SingRoute.Route.Instant -> Unit
                }
            }
        }
    }

    private suspend fun startCloud(song: Song) {
        pendingSongId = song.id
        wait.value = SingWait.CLOUD
        val start = try {
            // Where the song is now: the cloud makes a preview clip from here first.
            renderJobs.startCloud(song, playbackStateHolder.exactPositionMs())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Sing could not start a cloud job")
            null
        }
        // The person tapped again (or the song changed) while the job was being set up: only the switch is off.
        if (pendingSongId != song.id) return
        when (start) {
            is CloudSingStart.Unavailable -> renderOnDevice(song, SingRoute.reasonFor(start.reason))
            null -> renderOnDevice(song, SingRoute.OnDeviceReason.OTHER)
            // Started, or joined the job already on its way: the original keeps playing meanwhile.
            else -> _messages.tryEmit(context.getString(R.string.lyrics_sing_cloud_queued))
        }
    }

    private fun renderOnDevice(song: Song, reason: SingRoute.OnDeviceReason?) {
        wait.value = SingWait.NONE
        pendingSongId = song.id
        renderJobs.enqueue(song)
        _messages.tryEmit(context.getString(fallbackMessage(reason)))
    }

    /** A second tap while the switch waits: stay on the original. The job keeps running and its file is kept for next time. */
    private fun cancelPendingSwitch() {
        pendingSongId = null
        wait.value = SingWait.NONE
        pickJob(lastJobs)?.takeIf { !it.state.isFinished }?.let { running ->
            dismissedJobIds += running.id
            currentJob.value = null
        }
        _messages.tryEmit(context.getString(R.string.lyrics_sing_switch_cancelled))
    }

    /**
     * Asks the player to switch to the instrumental. From the cloud the fade is placed at a gap between sung
     * words; anything already on this phone switches at once.
     */
    private fun switchTo(songId: String, path: String, afterCloud: Boolean) {
        val scope = scope ?: return
        val token = ++switchToken
        wait.value = if (afterCloud) SingWait.SWITCHING_AFTER_CLOUD else SingWait.SWITCHING
        scope.launch {
            val plan = if (afterCloud) planCrossfade() else null
            val overtaken = token != switchToken ||
                playbackStateHolder.stablePlayerState.value.currentSong?.id != songId || remoteActive.value
            if (overtaken) {
                if (token == switchToken) wait.value = SingWait.NONE
                return@launch
            }
            _requests.tryEmit(SingRequest.Instrumental(path, plan))
            // The player answers through onInstrumentalPlaying / onSwitchFailed; if it never does (the
            // service is gone), the button must not wait for ever.
            delay(SWITCH_ANSWER_TIMEOUT_MS)
            if (token == switchToken && (wait.value == SingWait.SWITCHING || wait.value == SingWait.SWITCHING_AFTER_CLOUD)) {
                wait.value = SingWait.NONE
            }
        }
    }

    /** Where to start the fade: the next gap between sung words, in player time, from the lyrics at this moment. */
    private suspend fun planCrossfade(): CrossfadePlan {
        // The cloud's lyrics import runs before the instrumental's: its word timing may have just arrived.
        val prepared = settledLyrics()
        val offsetMs = lyricsState.currentSongSyncOffset.value.toLong()
        val nowPlayerMs = playbackStateHolder.exactPositionMs()
        // The instrumental player needs a moment to get in step before it can fade: plan from then.
        return planFrom(prepared, offsetMs, nowPlayerMs + CROSSFADE_PREPARE_LEAD_MS)
    }

    /** The fade placed at the first gap between sung words from player position [fromPlayerMs], in player time. */
    private fun planFrom(prepared: PreparedLyrics?, offsetMs: Long, fromPlayerMs: Long): CrossfadePlan {
        val plan = VocalGapFinder.plan(prepared, fromPlayerMs + offsetMs)
        // The lyrics clock is the player position plus the sync offset, so take the offset back off.
        return CrossfadePlan(startAtPositionMs = plan.startAtLyricsMs - offsetMs, fadeMs = plan.fadeMs)
    }

    private suspend fun settledLyrics(): PreparedLyrics? {
        lyricsState.preparedLyrics.value?.let { return it }
        if (!hasTimedLyrics(playbackStateHolder.stablePlayerState.value.lyrics)) return null
        // The synced lyrics are there but their render model is still being built.
        return withTimeoutOrNull(LYRICS_SETTLE_MS) { lyricsState.preparedLyrics.filterNotNull().first() }
    }

    private fun hasTimedLyrics(lyrics: Lyrics?): Boolean =
        lyrics != null && (!lyrics.synced.isNullOrEmpty() || lyrics.document?.lines?.any { it.text.isNotBlank() } == true)

    /**
     * MusicService now plays the instrumental (set by [PlayerViewModel.switchToStudioInstrumental]). A preview clip
     * leaves the wish pending (the full instrumental takes over when it lands) and doesn't make the song's
     * instrumental "available".
     */
    fun onInstrumentalPlaying() {
        onClip = clipInFlight
        clipInFlight = null
        _active.value = true
        if (onClip == null) _available.value = true
        wait.value = SingWait.NONE
    }

    /** MusicService could not switch (no instrumental to play, or the song changed meanwhile). */
    fun onSwitchFailed() {
        if (clipInFlight != null) {
            // A preview clip that couldn't start (the song moved, the file went): quietly keep waiting for the full one.
            clipInFlight = null
            wait.value = if (pendingSongId != null) SingWait.CLOUD else SingWait.NONE
            return
        }
        wait.value = SingWait.NONE
        _messages.tryEmit(context.getString(R.string.lyrics_sing_switch_failed))
    }

    /** MusicService is back on the original audio. */
    fun onOriginalPlaying() {
        _active.value = false
        onClip = null
    }

    private fun pickJob(list: List<InstrumentalRenderJob>): InstrumentalRenderJob? =
        list.firstOrNull { !it.state.isFinished } ?: list.maxByOrNull { it.createdAtMs }

    private fun fallbackMessage(reason: SingRoute.OnDeviceReason?): Int = when (reason) {
        null -> R.string.lyrics_sing_queued
        SingRoute.OnDeviceReason.CLOUD_OFF -> R.string.lyrics_sing_fallback_off
        SingRoute.OnDeviceReason.CLOUD_NOT_SET_UP -> R.string.lyrics_sing_fallback_not_set_up
        SingRoute.OnDeviceReason.OFFLINE -> R.string.lyrics_sing_fallback_offline
        SingRoute.OnDeviceReason.NOT_ON_WIFI -> R.string.lyrics_sing_fallback_wifi
        SingRoute.OnDeviceReason.BUDGET_USED -> R.string.lyrics_sing_fallback_budget
        SingRoute.OnDeviceReason.TOO_LONG -> R.string.lyrics_sing_fallback_too_long
        SingRoute.OnDeviceReason.OTHER -> R.string.lyrics_sing_fallback_other
    }

    private companion object {
        /** The instrumental player needs about this long to start and line up before its fade can begin. */
        const val CROSSFADE_PREPARE_LEAD_MS = 300L

        /** The longest to wait for the lyrics' render model to finish building before planning without it. */
        const val LYRICS_SETTLE_MS = 300L

        /** How long the button waits for the player to say whether the switch happened. */
        const val SWITCH_ANSWER_TIMEOUT_MS = 8_000L
    }
}

package com.theveloper.pixelplay.data.spotify.mirror

import kotlin.math.abs

/** What the silent Spotify player must do next. Produced by [SpotifyMirrorController], run by [SpotifyMirror]. */
sealed interface MirrorCommand {
    /** Find the Spotify URI of the PixlAudio song [songId] (cache, then search). */
    data class Resolve(val songId: String) : MirrorCommand

    /** `PUT /me/player/play?device_id=<mirror>` with this one URI, from [positionMs]. */
    data class Play(val songId: String, val uri: String, val positionMs: Long) : MirrorCommand

    /** The SDK player's own pause (no Web API call). */
    data object Pause : MirrorCommand

    /** The SDK player's own resume (no Web API call). */
    data object Resume : MirrorCommand

    /** The SDK player's own seek (no Web API call). */
    data class Seek(val positionMs: Long) : MirrorCommand
}

/**
 * The rules of "Show what I play on Spotify": a muted Spotify player inside PixlAudio follows
 * what PixlAudio plays, so Spotify records a genuine play while the listener hears PixlAudio's
 * own audio (EQ, crossfade and the rest untouched).
 *
 * Pure and single-threaded (the caller serialises every call, on the main thread): inputs are
 * the local player, the mirror device and the SDK's state reports; the output is a list of
 * [MirrorCommand]s. Rules, in order of priority:
 *
 * 1. Never audible: a silence violation ([onSilenceViolation]) pauses and switches the mirror
 *    off for the rest of the process (fail closed).
 * 2. Only this controller starts playback: a state report showing the mirror playing something
 *    it did not ask for is paused at once.
 * 3. Never fight the listener: if Spotify moves away from the mirror, or the mirror is paused
 *    by someone else, or Spotify already plays on another device, the mirror yields until the
 *    next PixlAudio song.
 * 4. Follow PixlAudio: play the same song from the same position (after [startDelayMs] on the
 *    song, so fast skipping sends nothing), pause and resume with it, seek with it, and correct
 *    drift beyond [driftToleranceMs].
 */
class SpotifyMirrorController(
    private val startDelayMs: Long = START_DELAY_MS,
    private val driftToleranceMs: Long = DRIFT_TOLERANCE_MS,
    private val seekCooldownMs: Long = SEEK_COOLDOWN_MS,
    private val playGraceMs: Long = PLAY_GRACE_MS,
    private val retryBackoffMs: Long = RETRY_BACKOFF_MS,
) {
    // ─── Inputs ────────────────────────────────────────────────────────────────────────────

    private var allowed = false
    private var deviceId: String? = null

    /** Set once a silence check failed: nothing plays again in this process. */
    var failedClosed = false
        private set

    private var localSongId: String? = null
    private var localPlaying = false
    private var localPosMs = 0L
    private var localAtMs = 0L
    /** When the current song last started (or resumed) playing: the start debounce counts from here. */
    private var playingSinceMs = 0L
    private var seekPending = false

    /** songId → URI, or [NO_MATCH]. Bounded: only the recent songs matter. */
    private val resolution = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > MAX_RESOLUTIONS
    }
    private val pendingResolve = HashSet<String>()

    // ─── What the mirror was told ──────────────────────────────────────────────────────────

    private var mirrorSongId: String? = null
    private var mirrorUri: String? = null
    /** Market-relinked track URI reported by the SDK for [mirrorUri], so polls without `linked_from` still match. */
    private var adoptedRemoteUri: String? = null
    /** URIs from the previous track, so a delayed report from it during a skip's grace is never adopted as the new track. */
    private var previousMirrorUri: String? = null
    private var previousAdoptedRemoteUri: String? = null
    private var expectPlaying = false
    private var lastPlaySentAtMs = Long.MIN_VALUE / 2
    private var lastSeekAtMs = Long.MIN_VALUE / 2
    private var retryAfterMs = 0L
    /** The song the mirror stays out of (takeover, busy elsewhere, paused by someone else). */
    private var yieldSongId: String? = null

    // ─── What the SDK reported ─────────────────────────────────────────────────────────────

    private var remoteUri: String? = null
    private var remotePaused = true
    private var remotePosMs = 0L
    private var remoteAtMs = 0L

    /** True while the mirror is (or was just told to be) playing. */
    val isMirroring: Boolean get() = expectPlaying

    /** True when the controller currently expects [songId] to be playing on the mirror. */
    fun isExpecting(songId: String): Boolean = expectPlaying && mirrorSongId == songId

    /** The local player's estimated position at [nowMs]. */
    fun expectedPositionMs(nowMs: Long): Long = expectedLocalPos(nowMs)

    // ─── Events ────────────────────────────────────────────────────────────────────────────

    /** Whether mirroring may run at all (setting on, signed in, network allowed, no Connect/Cast, not private). */
    fun setAllowed(value: Boolean, nowMs: Long): List<MirrorCommand> {
        allowed = value
        return decide(nowMs)
    }

    fun onDeviceReady(id: String, nowMs: Long): List<MirrorCommand> {
        if (id != deviceId) {
            deviceId = id
            // A new device knows nothing of what the old one played.
            mirrorSongId = null
            mirrorUri = null
            adoptedRemoteUri = null
            expectPlaying = false
            // Don't hold a stale failure backoff once a fresh device connects.
            retryAfterMs = 0L
        }
        return decide(nowMs)
    }

    fun onDeviceGone(nowMs: Long): List<MirrorCommand> {
        deviceId = null
        mirrorSongId = null
        mirrorUri = null
        adoptedRemoteUri = null
        expectPlaying = false
        return decide(nowMs)
    }

    /** Called once `PUT /me/player/play` actually succeeded, so [playGraceMs] excludes network/transfer latency. */
    fun onPlayDispatched(songId: String, nowMs: Long) {
        if (mirrorSongId == songId && expectPlaying) {
            lastPlaySentAtMs = nowMs
            lastSeekAtMs = nowMs
        }
    }

    /** The local player's state: called on every play/pause, track change and seek, and periodically. */
    fun onLocal(songId: String?, isPlaying: Boolean, positionMs: Long, nowMs: Long): List<MirrorCommand> {
        val pos = positionMs.coerceAtLeast(0L)
        if (songId != localSongId) {
            seekPending = false
            if (yieldSongId != null && yieldSongId != songId) yieldSongId = null
            playingSinceMs = nowMs
        } else {
            if (isPlaying && !localPlaying) playingSinceMs = nowMs
            if (abs(pos - expectedLocalPos(nowMs)) > SEEK_DETECT_MS) seekPending = true
        }
        localSongId = songId
        localPlaying = isPlaying
        localPosMs = pos
        localAtMs = nowMs
        return decide(nowMs)
    }

    /** [uri] is null when the song has no Spotify match (it is then never mirrored). */
    fun onResolved(songId: String, uri: String?, nowMs: Long): List<MirrorCommand> {
        pendingResolve.remove(songId)
        resolution[songId] = uri ?: NO_MATCH
        return decide(nowMs)
    }

    /** The resolution failed for a transient reason (network, 429): try again on a later event. */
    fun onResolveFailed(songId: String, nowMs: Long): List<MirrorCommand> {
        pendingResolve.remove(songId)
        retryAfterMs = nowMs + retryBackoffMs
        return emptyList()
    }

    /** The SDK's `player_state_changed` with a state: the mirror device is the active one. */
    fun onRemoteState(
        uri: String?,
        paused: Boolean,
        positionMs: Long,
        nowMs: Long,
        linkedUri: String? = null,
    ): List<MirrorCommand> {
        remoteUri = uri
        remotePaused = paused
        remotePosMs = positionMs.coerceAtLeast(0L)
        remoteAtMs = nowMs
        val inGrace = nowMs - lastPlaySentAtMs < playGraceMs
        if (!paused) {
            val matchesTrack = matchesMirrorTrack(uri, linkedUri)
            val isStalePrevious = uri != null && uri != mirrorUri &&
                (uri == previousMirrorUri || uri == previousAdoptedRemoteUri)
            if (!failedClosed && expectPlaying && uri != null &&
                (linkedUri == mirrorUri || (inGrace && adoptedRemoteUri == null && linkedUri == null && !isStalePrevious))
            ) {
                adoptedRemoteUri = uri
            }
            val ours = !failedClosed && expectPlaying && (matchesTrack || inGrace)
            // Rule 2: something else started the mirror (a Spotify client picked it, a stale resume).
            if (!ours) return listOf(MirrorCommand.Pause)
        } else if (expectPlaying && !inGrace && nowMs - lastSeekAtMs >= playGraceMs) {
            // Rule 3: paused by someone else (another Spotify client controlling this device).
            yieldSongId = localSongId
            expectPlaying = false
        }
        return decide(nowMs)
    }

    private fun matchesMirrorTrack(uri: String?, linkedUri: String?): Boolean {
        val target = mirrorUri ?: return false
        return uri == target ||
            (linkedUri != null && linkedUri == target) ||
            (adoptedRemoteUri != null && uri == adoptedRemoteUri)
    }

    /** The SDK's `player_state_changed` with no state: Spotify moved playback away from the mirror. */
    fun onRemoteGone(nowMs: Long): List<MirrorCommand> {
        remoteUri = null
        remotePaused = true
        remoteAtMs = 0L
        if (expectPlaying && nowMs - lastPlaySentAtMs >= playGraceMs) {
            yieldSongId = localSongId
        }
        expectPlaying = false
        mirrorSongId = null
        mirrorUri = null
        adoptedRemoteUri = null
        return decide(nowMs)
    }

    /**
     * The `play` call did not start the mirror. [busyElsewhere]: Spotify already plays on another
     * device of this account, so the mirror stays out of this song instead of stealing it.
     */
    fun onPlayFailed(songId: String, busyElsewhere: Boolean, nowMs: Long): List<MirrorCommand> {
        if (mirrorSongId == songId) {
            mirrorSongId = null
            mirrorUri = null
            adoptedRemoteUri = null
            expectPlaying = false
        }
        if (busyElsewhere) yieldSongId = songId else retryAfterMs = nowMs + retryBackoffMs
        return decide(nowMs)
    }

    /** A media element in the page was found audible. Rule 1: pause, and never play again. */
    fun onSilenceViolation(): List<MirrorCommand> {
        failedClosed = true
        expectPlaying = false
        mirrorSongId = null
        mirrorUri = null
        adoptedRemoteUri = null
        return listOf(MirrorCommand.Pause)
    }

    /** Periodic: lets the start debounce expire and checks drift. */
    fun tick(nowMs: Long): List<MirrorCommand> = decide(nowMs)

    // ─── Decision ──────────────────────────────────────────────────────────────────────────

    private fun expectedLocalPos(nowMs: Long): Long =
        if (localPlaying) localPosMs + (nowMs - localAtMs).coerceAtLeast(0L) else localPosMs

    private fun decide(nowMs: Long): List<MirrorCommand> {
        val out = ArrayList<MirrorCommand>(2)
        fun stop() {
            if (expectPlaying) {
                out += MirrorCommand.Pause
                expectPlaying = false
            }
        }

        if (!allowed || failedClosed || deviceId == null) { stop(); return out }
        val song = localSongId
        if (song == null || !localPlaying) { stop(); return out }
        if (yieldSongId == song) { stop(); return out }

        val uri = resolution[song]
        if (uri == null) {
            stop()
            if (song !in pendingResolve && nowMs >= retryAfterMs) {
                pendingResolve += song
                out += MirrorCommand.Resolve(song)
            }
            return out
        }
        if (uri == NO_MATCH) { stop(); return out }

        val pos = expectedLocalPos(nowMs)
        if (mirrorSongId != song) {
            stop()
            if (nowMs < retryAfterMs) return out
            if (nowMs - playingSinceMs < startDelayMs) return out
            out += MirrorCommand.Play(song, uri, pos)
            previousMirrorUri = mirrorUri
            previousAdoptedRemoteUri = adoptedRemoteUri
            mirrorSongId = song
            mirrorUri = uri
            adoptedRemoteUri = null
            expectPlaying = true
            lastPlaySentAtMs = nowMs
            lastSeekAtMs = nowMs
            seekPending = false
            return out
        }
        if (!expectPlaying) {
            out += MirrorCommand.Resume
            out += MirrorCommand.Seek(pos)
            expectPlaying = true
            // Refresh the grace window on resume too: if Spotify deactivated the mirror while
            // paused, `resume()` emits `gone` at once and we must re-send `Play`, not yield.
            lastPlaySentAtMs = nowMs
            lastSeekAtMs = nowMs
            seekPending = false
            return out
        }
        if (seekPending) {
            out += MirrorCommand.Seek(pos)
            lastSeekAtMs = nowMs
            seekPending = false
            return out
        }
        val settled = nowMs - lastPlaySentAtMs >= playGraceMs && nowMs - lastSeekAtMs >= seekCooldownMs
        if (settled && remoteAtMs > 0L && !remotePaused && matchesMirrorTrack(remoteUri, null)) {
            val remotePos = remotePosMs + (nowMs - remoteAtMs).coerceAtLeast(0L)
            if (abs(remotePos - pos) > driftToleranceMs) {
                out += MirrorCommand.Seek(pos)
                lastSeekAtMs = nowMs
            }
        }
        return out
    }

    companion object {
        const val START_DELAY_MS = 3_000L
        const val DRIFT_TOLERANCE_MS = 4_000L
        const val SEEK_COOLDOWN_MS = 10_000L
        const val PLAY_GRACE_MS = 12_000L
        const val RETRY_BACKOFF_MS = 10_000L
        /** A local position this far from where it should be is a seek. */
        const val SEEK_DETECT_MS = 2_500L
        private const val MAX_RESOLUTIONS = 64
        private const val NO_MATCH = "\u0000none"
    }
}

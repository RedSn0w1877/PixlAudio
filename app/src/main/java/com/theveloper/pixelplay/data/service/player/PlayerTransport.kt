package com.theveloper.pixelplay.data.service.player

import androidx.media3.common.C
import androidx.media3.common.Player

/**
 * The transport commands (play/pause, previous, next, seek) in one place, so the mini player, the
 * full player, the lock screen and Wear all behave the same on a player that is not "playing" yet.
 *
 * Why this exists: every song is a Spotify stream now. Between a tap and the first audio the
 * player sits in BUFFERING for as long as the song takes to be matched and resolved, and after a
 * failed resolve it sits in IDLE. The old handlers decided on `isPlaying`, which is false in both
 * states, so a pause during loading turned into a no-op `play()`, and a skip, a rewind or a play
 * on the IDLE player was either dropped by the controller (the commands are unavailable until the
 * item is prepared and seekable) or moved the index without ever preparing it.
 */
object PlayerTransport {

    /** How far into a song "previous" restarts it instead of going back a song. The engine is set to it. */
    const val RESTART_THRESHOLD_MS = 10_000L

    /**
     * True when the player is set to play and is not stopped: a song that is still loading counts,
     * because the user already asked for it. This is what the play/pause button should show and act on.
     */
    fun isPlayIntent(player: Player): Boolean =
        player.playWhenReady && (
            player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY
            )

    /** An IDLE player that holds songs (after an error, or a queue restored paused) is prepared. */
    fun ensurePrepared(player: Player): Boolean {
        if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
            player.prepare()
            return true
        }
        return false
    }

    /** Pauses when the user asked for playback (even while it loads), otherwise starts it. */
    fun togglePlayPause(player: Player): Boolean {
        if (isPlayIntent(player)) {
            player.pause()
            return false
        }
        play(player)
        return true
    }

    fun play(player: Player) {
        ensurePrepared(player)
        if (player.playbackState == Player.STATE_ENDED && player.mediaItemCount > 0) {
            player.seekToDefaultPosition()
        }
        player.play()
    }

    fun skipNext(player: Player) {
        ensurePrepared(player)
        player.seekToNext()
    }

    fun skipPrevious(player: Player, pending: PendingSeek? = null) {
        ensurePrepared(player)
        if (player.currentPosition > RESTART_THRESHOLD_MS) {
            seekInCurrent(player, 0L, pending)
        } else {
            player.seekToPrevious()
        }
    }

    /**
     * Seeks inside the current song. A song that is still loading is not seekable yet and the
     * controller silently drops the command, so the target is held in [pending] and applied by
     * [PendingSeek.applyIfReady] once the player can take it. Returns true when it was applied now.
     */
    fun seekInCurrent(player: Player, positionMs: Long, pending: PendingSeek? = null): Boolean {
        val target = positionMs.coerceAtLeast(0L)
        ensurePrepared(player)
        if (player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)) {
            pending?.clear()
            player.seekTo(target)
            return true
        }
        pending?.hold(player.currentMediaItem?.mediaId, target)
        return false
    }
}

/** A seek asked for before the song was seekable, applied as soon as it is. */
class PendingSeek {
    private var mediaId: String? = null
    private var positionMs: Long = C.TIME_UNSET

    val isHeld: Boolean get() = positionMs != C.TIME_UNSET

    fun hold(mediaId: String?, positionMs: Long) {
        this.mediaId = mediaId
        this.positionMs = positionMs
    }

    fun clear() {
        mediaId = null
        positionMs = C.TIME_UNSET
    }

    /** Applies the held seek when the same song is ready and seekable; drops it when the song changed. */
    fun applyIfReady(player: Player): Boolean {
        if (!isHeld) return false
        if (player.currentMediaItem?.mediaId != mediaId) {
            clear()
            return false
        }
        if (player.playbackState != Player.STATE_READY ||
            !player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        ) {
            return false
        }
        val target = positionMs
        clear()
        player.seekTo(target)
        return true
    }
}

/**
 * Decides what to do when the player fails on a song.
 *
 * - A song that played and then lost its stream is prepared again where it stopped, once. So is one whose address
 *   failed while another can be had.
 * - One song that can't be had is skipped.
 * - When the next one can't be had either, it isn't about the songs (a source that is down). Playback stops then, back
 *   on the song the trouble began with, instead of running through the queue.
 * - Offline a song that was playing waits where it is. One that can't start makes room for the next few, since some of
 *   the queue may be on the phone.
 */
class PlaybackErrorSkipPolicy(
    private val maxConsecutiveSkips: Int = 1,
    // A song that isn't on the phone fails in no time there.
    private val maxSkipsOffline: Int = 5,
    // Longer than several failures in a row can take.
    private val windowMs: Long = 10 * 60_000L,
    private val retryInPlaceFromMs: Long = 5_000L,
    // Songs that each break off after a minute are trouble as well: only one that plays on ends the count.
    private val playsWellAfterMs: Long = 90_000L,
) {
    enum class Decision {
        RETRY_CURRENT,
        SKIP_TO_NEXT,
        STOP,

        /** Nobody asked for sound, so nobody waits: the song stays where it is, and the play button tries again. */
        LEAVE,
    }

    /** A place in the queue, the song there and how far it had got. */
    data class Spot(val mediaId: String, val index: Int, val positionMs: Long)

    /** Which song, and when. */
    private val failures = ArrayDeque<Pair<String?, Long>>()
    private var retriedMediaId: String? = null
    private var newSourceFor: String? = null
    private var newSourceAtMs = 0L
    private var playingSinceMs: Long? = null
    private var cameFrom: Spot? = null
    private var skippedTo: String? = null

    /** More than one song in a row couldn't be had. */
    val isGeneralTrouble: Boolean get() = failures.distinctBy { it.first }.size > 1

    fun onError(
        nowMs: Long,
        hasNext: Boolean,
        mediaId: String? = null,
        positionMs: Long = 0L,
        newSource: Boolean = false,
        index: Int = -1,
        wanted: Boolean = true,
        online: Boolean = true,
    ): Decision {
        if (!wanted) return Decision.LEAVE
        val playedWell = playingSinceMs?.let { nowMs - it >= playsWellAfterMs } == true
        playingSinceMs = null
        if (playedWell) {
            failures.clear()
            retriedMediaId = null
            cameFrom = null
        }
        // The listener went somewhere else meanwhile: that is where they want to be now.
        if (mediaId != skippedTo) cameFrom = null

        if (newSource && mediaId != null && (newSourceFor != mediaId || nowMs - newSourceAtMs > windowMs)) {
            newSourceFor = mediaId
            newSourceAtMs = nowMs
            return Decision.RETRY_CURRENT
        }
        if (online && mediaId != null && positionMs >= retryInPlaceFromMs && retriedMediaId != mediaId) {
            retriedMediaId = mediaId
            return Decision.RETRY_CURRENT
        }
        while (failures.isNotEmpty() && nowMs - failures.first().second > windowMs) failures.removeFirst()
        failures.addLast(mediaId to nowMs)
        if (!online && positionMs >= retryInPlaceFromMs) {
            // It waits here, not at a song skipped before it.
            cameFrom = null
            return Decision.STOP
        }
        if (!hasNext || failures.size > (if (online) maxConsecutiveSkips else maxSkipsOffline)) return Decision.STOP
        if (cameFrom == null && mediaId != null) cameFrom = Spot(mediaId, index, positionMs)
        return Decision.SKIP_TO_NEXT
    }

    /** The song that plays instead of a skipped one. */
    fun onSkipped(toMediaId: String?) {
        skippedTo = toMediaId
    }

    /** After a [Decision.STOP]: the song to go back to, when it was this policy that left it. */
    fun takeWayBack(): Spot? = cameFrom.also { cameFrom = null }

    /** Audio is playing. A song that goes on for a while ends the count of failures. */
    fun onPlaybackStarted(nowMs: Long) {
        if (playingSinceMs == null) playingSinceMs = nowMs
    }
}

/**
 * Holds skips tapped in the moment between a song starting and the rest of its queue being
 * attached (the player then has one song, so "next" has nothing to go to), and replays them once
 * the queue is there. Tokens keep a superseded attach from clearing a newer one.
 */
class QueueAttachGate(private val maxDeferred: Int = 5) {
    enum class Skip { NEXT, PREVIOUS }

    private var token = 0
    private var attaching = false
    private val deferred = ArrayDeque<Skip>()

    val isAttaching: Boolean get() = attaching

    fun begin(): Int {
        token++
        attaching = true
        deferred.clear()
        return token
    }

    /** True when [skip] was held back and will be replayed by [end]. */
    fun deferIfAttaching(skip: Skip): Boolean {
        if (!attaching) return false
        if (deferred.size < maxDeferred) deferred.addLast(skip)
        return true
    }

    /** The queue is attached: returns the skips to replay, in order. A stale token returns nothing. */
    fun end(token: Int): List<Skip> {
        if (token != this.token) return emptyList()
        attaching = false
        return deferred.toList().also { deferred.clear() }
    }

    /** The attach was cancelled or superseded: forget the held skips. */
    fun abandon(token: Int) {
        if (token != this.token) return
        attaching = false
        deferred.clear()
    }
}

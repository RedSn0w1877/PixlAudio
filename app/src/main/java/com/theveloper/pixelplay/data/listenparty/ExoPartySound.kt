package com.theveloper.pixelplay.data.listenparty

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.flac.FlacExtractor
import androidx.media3.extractor.mp3.Mp3Extractor
import com.theveloper.pixelplay.listenparty.LocalLine
import com.theveloper.pixelplay.listenparty.PartyTimeline
import com.theveloper.pixelplay.listenparty.PlayerCommand
import com.theveloper.pixelplay.listenparty.PlayerSnapshot
import kotlin.math.roundToLong

/** The clock a party runs on here: it goes on while the phone sleeps, and it is the one ExoPlayer extrapolates positions with. */
internal fun partyClockUs(): Long = SystemClock.elapsedRealtimeNanos() / 1_000

/**
 * A guest's player: an ExoPlayer of its own, apart from the app's queue, which stays as it was. Its playlist is the party's
 * current song and, once known, the next one, so the change between them has no gap.
 *
 * A start is timed: the player is told where the party will be a moment from now, gets ready there, and goes at that moment.
 * How late the sound itself comes out after that is what [com.theveloper.pixelplay.listenparty.SyncController] learns.
 */
@OptIn(UnstableApi::class)
class ExoPartySound(context: Context, private val onHeld: () -> Unit) : PartySound {
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    /** The host's own speed at the last start. */
    private var hostPpm = PartyTimeline.NORMAL_PPM

    private val player: ExoPlayer = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                // The host answers while it is still fetching the song itself: the first byte can take a while.
                DefaultHttpDataSource.Factory().setConnectTimeoutMs(5_000).setReadTimeoutMs(30_000),
                // The same reading of a file as the host's player (DualPlayerEngine), or the two would count time differently.
                DefaultExtractorsFactory()
                    .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING)
                    .setFlacExtractorFlags(FlacExtractor.FLAG_DISABLE_ID3_METADATA),
            ),
        )
        .build()
        .apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                // Offload reports coarse positions and may ignore small changes of speed.
                .setAudioOffloadPreferences(
                    TrackSelectionParameters.AudioOffloadPreferences.Builder()
                        .setAudioOffloadMode(TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED).build(),
                )
                .build()
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_NETWORK)
            playWhenReady = false
            addListener(object : Player.Listener {
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    // Another app took the sound for good, or the headphones came out: not on again unasked.
                    if (!playWhenReady && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                            reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
                    ) onHeld()
                }
            })
        }

    override fun snapshot(): Pair<PlayerSnapshot, Long> {
        val at = player.currentMediaItemIndex
        val next = if (at + 1 < player.mediaItemCount) player.getMediaItemAt(at + 1).mediaId else null
        val state = player.playbackState
        val before = partyClockUs()
        val posUs = player.currentPosition * 1_000
        val after = partyClockUs()
        return PlayerSnapshot(
            key = player.currentMediaItem?.mediaId,
            nextKey = next,
            ready = state == Player.STATE_READY || state == Player.STATE_ENDED,
            playing = player.isPlaying,
            posUs = posUs,
            failed = player.playerError != null,
        ) to (before + after) / 2
    }

    override fun carryOut(command: PlayerCommand, urlOf: (String) -> String?) {
        when (command) {
            is PlayerCommand.Load -> {
                cancelStart()
                val url = urlOf(command.key) ?: return
                player.playWhenReady = false
                player.setMediaItems(listOf(item(command.key, url)), 0, command.posUs / 1_000)
                player.prepare()
            }
            is PlayerCommand.Start -> begin(command.key, command.line, FIRST_LEAD_US)
            is PlayerCommand.Pause -> {
                cancelStart()
                player.playWhenReady = false
                indexOf(command.key)?.let { player.seekTo(it, command.posUs / 1_000) }
            }
            is PlayerCommand.Rate -> speed(command.ratePpm)
            is PlayerCommand.Audible -> player.volume = if (command.on) 1f else 0f
        }
    }

    /** Gets ready where [line] will be in [leadUs], and goes when it is there. Not ready by then: again, a moment further on. */
    private fun begin(key: String, line: LocalLine, leadUs: Long) {
        cancelStart()
        val index = indexOf(key) ?: return
        val goUs = partyClockUs() + leadUs
        player.playWhenReady = false
        hostPpm = line.ratePpm
        speed(line.ratePpm)
        player.seekTo(index, maxOf(line.posAt(goUs), 0L) / 1_000)
        whenDue(goUs) {
            if (player.playbackState == Player.STATE_READY) player.play() else awaitReady(key, line)
        }
    }

    /** For as long as it takes: a slow start is not a failed one, and another command ends the wait. */
    private fun awaitReady(key: String, line: LocalLine) {
        whenDue(partyClockUs() + POLL_US) {
            if (player.playbackState == Player.STATE_READY) begin(key, line, NEXT_LEAD_US) else awaitReady(key, line)
        }
    }

    private fun whenDue(atUs: Long, block: () -> Unit) {
        val task = Runnable {
            pending = null
            block()
        }
        pending = task
        handler.postDelayed(task, maxOf(0L, ((atUs - partyClockUs()) / 1_000.0).roundToLong()))
    }

    private fun cancelStart() {
        pending?.let(handler::removeCallbacks)
        pending = null
    }

    /**
     * The small corrections move speed and pitch together, like a turntable: at one percent nobody hears it, and nothing is cut
     * or stretched. A speed the host itself plays at keeps its pitch, as it does there.
     */
    private fun speed(ratePpm: Long) {
        val wanted = PlaybackParameters(ratePpm.toFloat() / PartyTimeline.NORMAL_PPM, ratePpm.toFloat() / hostPpm)
        if (player.playbackParameters != wanted) player.playbackParameters = wanted
    }

    override fun setNext(key: String?, urlOf: (String) -> String?) {
        val at = player.currentMediaItemIndex
        if (at > 0) player.removeMediaItems(0, at)
        val now = player.currentMediaItemIndex
        val queued = if (now + 1 < player.mediaItemCount) player.getMediaItemAt(now + 1).mediaId else null
        if (queued == key) return
        if (queued != null) player.removeMediaItems(now + 1, player.mediaItemCount)
        val url = key?.let(urlOf) ?: return
        // The very end of the last song is no moment to add one: the party's word about it is coming.
        player.addMediaItem(item(key, url))
    }

    override fun hold() {
        cancelStart()
        player.playWhenReady = false
        // The rules start over from here and take it that nothing was muted.
        player.volume = 1f
    }

    override val facts: SoundFacts
        get() {
            val format = player.audioFormat
            return SoundFacts(
                kind = (format?.sampleMimeType ?: "nothing") + if (format == null || format.sampleRate <= 0) "" else " ${format.sampleRate} Hz",
                fetchedPercent = player.bufferedPercentage,
                aheadMs = player.totalBufferedDuration,
            )
        }

    override fun release() {
        cancelStart()
        player.release()
    }

    private fun indexOf(key: String): Int? = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == key }

    private fun item(key: String, url: String) = MediaItem.Builder().setMediaId(key).setUri(url).build()

    private companion object {
        const val FIRST_LEAD_US = 300_000L
        const val NEXT_LEAD_US = 200_000L
        const val POLL_US = 20_000L
    }
}

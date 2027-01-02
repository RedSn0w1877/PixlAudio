package com.theveloper.pixelplay.data.service.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.theveloper.pixelplay.data.automix.ReadyMix
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/** How a [MixHandOver] ended. */
enum class MixEnd {
    /** It never began: the old song plays on as if nothing had been. */
    NOT_STARTED,

    /** The person did something else meanwhile, or it broke: the old song is heard again where it is. */
    BACK_TO_OLD,

    /** The new song plays. */
    NEW_SONG,
}

/**
 * Plays one of AutoMix's finished mixes between two songs.
 *
 * The mix is a file that begins with some seconds of the old song as it is, and ends with some seconds of the new one as it is. A third player
 * starts it silently, in step with the old song ([StepKeeper]). While both are the same, one takes over from the other within a twentieth of a
 * second, which cannot be heard. The old song runs on in silence. Before the landing the new song's own player starts, silent too and in step with the mix;
 * at the landing it is the one the app shows, and some seconds later, when the mix is nothing but the new song any more, it takes over.
 *
 * Whoever is shown decides: a pause holds all of them, a jump or a skip ends the mix at once. Main thread only.
 */
internal class MixHandOver(
    private val old: Player, private val new: Player, private val mix: Player, private val plan: ReadyMix,
    private val oldVolume: Float, private val newVolume: () -> Float,
    /** The new song takes over on screen. */
    private val onTurn: () -> Unit,
    /** The mix is heard now. */
    private val onStarted: () -> Unit,
    clock: () -> Long,
) {
    private val steps = StepKeeper(clock); private val newSteps = StepKeeper(clock); private var shown: Player = old; private var broken = false; private var left = false; private var linedUp = false; private var running = false; private var heard = false; private var done = false
    private val runIn = ms(plan.runIn); private val turns = ms(plan.turns); private val clear = ms(plan.clear); private val length = ms(plan.seconds)
    private fun ms(s: Double) = Math.round(s * 1000)
    private fun fromOld(at: Long) = at - ms(plan.fromA)
    private fun toNew(at: Long) = at + ms(plan.atB) - turns
    private val fine: Boolean get() = !broken && !left

    private val mixListener = object : Player.Listener { override fun onPlayerError(error: PlaybackException) { Timber.tag(TAG).w(error, "The mix could not be played"); broken = true } }
    private val oldListener = watch(old) { true }
    // The small jumps that bring it in step are not the person's.
    private val newListener = watch(new) { to -> to.mediaItemIndex != newIndex || abs(to.positionMs - toNew(mix.currentPosition)) > STEP_MS }
    private var newIndex = 0
    private fun watch(p: Player, counts: (Player.PositionInfo) -> Boolean) = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { if (shown === p && !done) follow(playWhenReady && p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE, reason) }
        // A phone call, for example: the song is held although nobody has pressed pause.
        override fun onPlaybackSuppressionReasonChanged(reason: Int) { if (shown === p && !done) follow(p.playWhenReady && reason == Player.PLAYBACK_SUPPRESSION_REASON_NONE, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) }
        override fun onPositionDiscontinuity(from: Player.PositionInfo, to: Player.PositionInfo, reason: Int) { if (shown === p && reason == Player.DISCONTINUITY_REASON_SEEK && counts(to)) left = true }
    }
    private fun follow(play: Boolean, reason: Int) {
        // The old song may come to its end in silence. That is no pause.
        if (!play && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) return
        mix.playWhenReady = play; if (shown === new) old.playWhenReady = false else if (running) new.playWhenReady = play
    }

    suspend fun run(scope: CoroutineScope): MixEnd {
        mix.addListener(mixListener); old.addListener(oldListener); new.addListener(newListener); var job: Job? = null; var end = MixEnd.NOT_STARTED
        try {
            // In step with the old song, unheard.
            if (!ready(mix)) return end; mix.volume = 0f; mix.seekTo(fromOld(old.currentPosition + steps.ahead(old)).coerceAtLeast(0)); steps.hasJumped(mix); mix.play()
            val off = steps.lineUp(old, mix, ::fromOld, { fine }, runIn - fromOld(old.currentPosition) - GUARD_MS); if (off == null || abs(off) > StepKeeper.APART_MS || !fine) { Timber.tag(TAG).w("Not in step (%s ms): no mix this time", off); return end }
            waitFor(runIn); if (!fine || mix.currentPosition > runIn + LATE_MS || steps.areApart(old, mix, ::fromOld)) return end
            heard = true; end = MixEnd.BACK_TO_OLD; cross(old, oldVolume, mix, oldVolume); onStarted(); Timber.tag(TAG).i("The mix is heard, %d ms off", off)

            // It is shown at the landing, or earlier if the old song would be over before.
            val turn = minOf(turns, fromOld(old.duration) - ENDS_MS); val first = turns - ms(plan.atB)
            // Its player starts a few seconds ahead, if it has that much music before the landing.
            val start = minOf(turns - LEAD_MS, turn - ENDS_MS).coerceAtLeast(maxOf(first, runIn + CROSS_MS)); glide(start); if (!fine) return end
            new.volume = 0f; if (abs(new.currentPosition - toNew(start)) > 300) new.seekTo(toNew(start).coerceAtLeast(0)); newSteps.hasJumped(new); newIndex = new.currentMediaItemIndex; running = true; new.play(); job = scope.launch { stayInStep() }
            glide(turn); if (!fine) return end
            shown = new; onTurn(); end = MixEnd.NEW_SONG
            // The old one must not reach its end and stop on its own before the other one has really taken over.
            if (old.duration - old.currentPosition < length - turn + 1000) old.seekTo((old.currentPosition - 2 * (length - turn)).coerceAtLeast(0))
            glide(clear); while (fine && !linedUp && mix.currentPosition < length - GUARD_MS) delay(LOOK_MS)
            cross(mix, mix.volume, new, newVolume()); return end
        } finally {
            done = true; job?.cancel(); mix.removeListener(mixListener); old.removeListener(oldListener); new.removeListener(newListener)
            // Whatever happened: exactly one song is heard, at its own level.
            if (end == MixEnd.NEW_SONG) new.volume = newVolume() else if (heard) old.volume = oldVolume
            mix.volume = 0f
        }
    }

    /** Brings the new song in step with the mix, and again after every pause. */
    private suspend fun stayInStep() {
        while (fine) {
            while (fine && !mix.isPlaying) delay(LOOK_MS)
            val off = newSteps.lineUp(mix, new, ::toNew, { fine }, (length - mix.currentPosition - 2 * GUARD_MS).coerceAtLeast(0)); linedUp = off != null
            while (fine && linedUp && mix.isPlaying) delay(LOOK_MS)
            linedUp = false
        }
    }

    private suspend fun ready(p: Player): Boolean { var n = 0; while (p.playbackState != Player.STATE_READY) { if (broken || n++ > 150) return false; delay(20) }; return true }
    private suspend fun waitFor(at: Long) { while (fine && mix.currentPosition < at) delay((at - mix.currentPosition).coerceIn(1, LOOK_MS)) }

    /** Until the mix has come to [at]. Meanwhile its level goes slowly from the old song's to the new one's. */
    private suspend fun glide(at: Long) { while (fine && mix.currentPosition < at) { val u = ((mix.currentPosition - runIn).toFloat() / (turns - runIn).coerceAtLeast(1)).coerceIn(0f, 1f); mix.volume = oldVolume + (newVolume() - oldVolume) * u; delay((at - mix.currentPosition).coerceIn(1, GLIDE_MS)) } }

    /** From one player to the other while both play the same. */
    private suspend fun cross(from: Player, level: Float, to: Player, want: Float) { for (i in 1..CROSS_STEPS) { val u = i.toFloat() / CROSS_STEPS; to.volume = want * u; from.volume = level * (1 - u); delay(CROSS_MS / CROSS_STEPS) }; to.volume = want; from.volume = 0f }

    companion object {
        private const val TAG = "AutoMix"; private const val LOOK_MS = 10L; private const val GLIDE_MS = 60L; private const val CROSS_MS = 48L; private const val CROSS_STEPS = 6
        /** So long before its place the mix has to be in step. */
        private const val GUARD_MS = 250L
        private const val LATE_MS = 400L
        /** What the new song jumps at most to get in step. Further is a person's jump. */
        private const val STEP_MS = 2_500L
        private const val ENDS_MS = 800L
        /** The new song runs along so long before it is shown. */
        const val LEAD_MS = 6_000L
    }
}

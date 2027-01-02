package com.theveloper.pixelplay.data.service.player

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.theveloper.pixelplay.data.automix.ReadyMix
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Old song, mix and new song as three players whose jumps take a while to be heard, as on a phone. */
@OptIn(ExperimentalCoroutinesApi::class)
class MixHandOverTest {

    private class Deck(private val scope: TestScope, start: Long, private val length: Long, var plays: Boolean, var vol: Float, private val jumpTakes: Long = 120) {
        private var from = start.toDouble(); private var since = scope.currentTime; private var silentUntil = 0L; private var pace = 1.0; private val listeners = mutableListOf<Player.Listener>()
        private fun place(): Double { val now = scope.currentTime; return if (!plays) from else (from + (now - maxOf(since, silentUntil)).coerceAtLeast(0) * pace).coerceAtMost(length.toDouble()) }
        private fun settle() { from = place(); since = scope.currentTime }
        val position: Long get() = place().toLong()
        fun set(play: Boolean, reason: Int = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) { if (play == plays) return; settle(); plays = play; if (play) silentUntil = scope.currentTime + 30; listeners.toList().forEach { it.onPlayWhenReadyChanged(play, reason) } }
        fun jump(to: Long) { val was = info(position); settle(); from = to.toDouble(); since = scope.currentTime; silentUntil = scope.currentTime + jumpTakes; listeners.toList().forEach { it.onPositionDiscontinuity(was, info(to), Player.DISCONTINUITY_REASON_SEEK) } }
        private fun info(at: Long) = Player.PositionInfo(null, 0, null, null, 0, at, at, -1, -1)
        val player: Player = mockk(relaxed = true) {
            every { playbackState } returns Player.STATE_READY
            every { playbackSuppressionReason } returns Player.PLAYBACK_SUPPRESSION_REASON_NONE
            every { currentMediaItemIndex } returns 0
            every { duration } returns length
            every { isPlaying } answers { plays }
            every { playWhenReady } answers { plays }
            every { setPlayWhenReady(any()) } answers { set(firstArg()) }
            every { play() } answers { set(true) }
            every { pause() } answers { set(false) }
            every { currentPosition } answers { position }
            every { volume } answers { vol }
            every { setVolume(any()) } answers { vol = firstArg() }
            every { playbackParameters } answers { PlaybackParameters(pace.toFloat()) }
            every { setPlaybackParameters(any()) } answers { settle(); pace = firstArg<PlaybackParameters>().speed.toDouble() }
            every { seekTo(any<Long>()) } answers { jump(firstArg()) }
            every { addListener(any()) } answers { listeners += firstArg<Player.Listener>() }
            every { removeListener(any()) } answers { listeners -= firstArg<Player.Listener>() }
        }
    }

    // The mix begins at 100 s of the old song, is heard from 106 s on, lands at 30 s with the new song's 20th second, and is the new song alone from 34 s on.
    private val plan = ReadyMix("a", "b", File("x.wav"), runIn = 6.0, fromA = 100.0, turns = 30.0, atB = 20.0, clear = 34.0, seconds = 40.0, style = "", shape = "", effects = emptyList(), machines = emptyList(), story = emptyList())

    private class Night(val scope: TestScope, val plan: ReadyMix, oldLength: Long = 200_000) {
        val old = Deck(scope, 100_200, oldLength, plays = true, vol = 0.8f); val new = Deck(scope, 0, 180_000, plays = false, vol = 0f); val mix = Deck(scope, 0, 40_000, plays = false, vol = 0f)
        var turnedAt: Long? = null; var started = false; var most = 0f; var silence = 0L; var end: MixEnd? = null
        suspend fun run(during: suspend CoroutineScope.() -> Unit = {}): MixEnd {
            val hand = MixHandOver(old.player, new.player, mix.player, plan, 0.8f, { 0.6f }, onTurn = { turnedAt = mix.position }, onStarted = { started = true }, clock = { scope.currentTime })
            val job = scope.async { hand.run(this) }; val other = scope.launch { during() }
            val ear = scope.launch { while (true) { val heard = listOf(old, new, mix).filter { it.plays }.sumOf { it.vol.toDouble() }.toFloat(); most = maxOf(most, heard); if (listOf(old, new, mix).any { it.plays } && heard < 0.3f) silence++; delay(1) } }
            val e = job.await(); end = e; other.cancel(); ear.cancel(); return e
        }
    }

    @Test
    fun `from one song into the other without a gap, and in step`() = runTest {
        val n = Night(this, plan)
        assertEquals(MixEnd.NEW_SONG, n.run()); assertTrue(n.started)
        assertTrue(abs(n.turnedAt!! - 30_000) < 80, "shown at ${n.turnedAt}")
        assertEquals(0L, n.silence, "ms of silence"); assertTrue(n.most < 1.0f, "two at once: ${n.most}")
        assertEquals(0.6f, n.new.vol); assertEquals(0f, n.old.vol); assertEquals(0f, n.mix.vol)
        assertTrue(abs(n.new.position - (n.mix.position - 10_000)) <= StepKeeper.APART_MS, "${n.new.position} and ${n.mix.position}")
    }

    @Test
    fun `a jump in the old song ends the mix and the song is heard where the person wants it`() = runTest {
        val n = Night(this, plan)
        assertEquals(MixEnd.BACK_TO_OLD, n.run { delay(12_000); n.old.jump(40_000) })
        assertEquals(0.8f, n.old.vol); assertEquals(0f, n.mix.vol); assertEquals(null, n.turnedAt)
    }

    @Test
    fun `a pause holds everything, also while the new song is brought in step`() = runTest {
        // The new song starts at 24 s of the mix.
        for (at in listOf(3_000L, 12_000L, 24_050L - 200, 24_400L, 28_000L)) {
            val n = Night(this, plan)
            val end = n.run { delay(at); n.old.set(false); delay(20); val p = n.mix.position; val q = n.new.position; delay(5_000); assertEquals(p, n.mix.position); assertEquals(q, n.new.position, "the new song ran on, paused at $at"); n.old.set(true) }
            assertEquals(MixEnd.NEW_SONG, end, "paused at $at")
            assertTrue(abs(n.new.position - (n.mix.position - 10_000)) <= StepKeeper.APART_MS, "paused at $at: ${n.new.position} and ${n.mix.position}")
        }
    }

    @Test
    fun `a pause after the landing comes from the new song`() = runTest {
        val n = Night(this, plan)
        assertEquals(MixEnd.NEW_SONG, n.run { while (n.turnedAt == null) delay(5); delay(1_000); n.new.set(false); delay(50); val p = n.mix.position; delay(3_000); assertEquals(p, n.mix.position); n.new.set(true) })
        assertEquals(0.6f, n.new.vol)
    }

    @Test
    fun `a jump in the new song after the landing leaves it alone at its level`() = runTest {
        val n = Night(this, plan)
        assertEquals(MixEnd.NEW_SONG, n.run { while (n.turnedAt == null) delay(5); delay(1_500); n.new.jump(90_000) })
        assertEquals(0.6f, n.new.vol); assertEquals(0f, n.mix.vol); assertTrue(n.new.position >= 90_000, "${n.new.position}")
    }

    @Test
    fun `an old song that is over before the landing hands over earlier`() = runTest {
        val n = Night(this, plan, oldLength = 127_000)
        assertEquals(MixEnd.NEW_SONG, n.run()); assertTrue(n.turnedAt!! in 25_800L..26_400L, "${n.turnedAt}")
        assertEquals(0L, n.silence)
    }

    @Test
    fun `too late for its place nothing happens`() = runTest {
        val n = Night(this, plan); n.old.jump(107_000)
        assertEquals(MixEnd.NOT_STARTED, n.run()); assertEquals(0.8f, n.old.vol); assertTrue(!n.started)
    }
}

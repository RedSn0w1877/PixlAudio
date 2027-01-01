package com.theveloper.pixelplay.data.service.player

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import kotlin.math.abs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A song and a second player as on a real phone: a jump is heard only after a while, and a new pace too. */
@OptIn(ExperimentalCoroutinesApi::class)
class StepKeeperTest {

    private class Song(private val scope: TestScope) {
        var playing = true
        val player: Player = mockk(relaxed = true) {
            every { isPlaying } answers { playing }
            every { currentPosition } answers { 60_000L + scope.currentTime }
            every { playbackParameters } returns PlaybackParameters.DEFAULT
        }
    }

    /** @param jumpTakes how long a seek takes until its sound comes. */
    private class Second(private val scope: TestScope, private val jumpTakes: () -> Long, off: Long) {
        private var from = 60_000.0 + off + scope.currentTime
        private var since = scope.currentTime
        private var pace = 1.0
        private val coming = ArrayDeque<Pair<Long, Double>>()
        var silentUntil = 0L
        var vol = 1f
        val jumps = mutableListOf<Long>()
        val jumpsHeard get() = jumpVolumes.count { it > 0.01f }
        private val jumpVolumes = mutableListOf<Float>()
        val paces = mutableListOf<Float>()

        private fun settle(now: Long) {
            while (coming.isNotEmpty() && coming.first().first <= now) {
                val (at, next) = coming.removeFirst()
                from = place(at)
                since = at
                pace = next
            }
        }

        private fun place(now: Long) = from + (now - maxOf(since, silentUntil)).coerceAtLeast(0) * pace

        fun position(): Long {
            settle(scope.currentTime)
            return place(scope.currentTime).toLong()
        }

        val player: Player = mockk(relaxed = true) {
            every { isPlaying } returns true
            every { currentPosition } answers { position() }
            every { volume } answers { vol }
            every { setVolume(any()) } answers { vol = firstArg() }
            every { seekTo(any<Long>()) } answers {
                settle(scope.currentTime)
                coming.clear()
                from = firstArg<Long>().toDouble()
                since = scope.currentTime
                silentUntil = scope.currentTime + jumpTakes()
                jumps += scope.currentTime
                jumpVolumes += vol
            }
            every { setPlaybackParameters(any()) } answers {
                paces += firstArg<PlaybackParameters>().speed
                coming += (scope.currentTime + BUFFER) to firstArg<PlaybackParameters>().speed.toDouble()
            }
        }
    }

    private val same: (Long) -> Long = { it }
    private val always = { true }

    private fun TestScope.off(song: Song, second: Second) = second.position() - song.player.currentPosition

    @Test
    fun `a phone whose jumps take half a second is in step after one look, and the next time at once`() = runTest {
        val song = Song(this)
        val steps = StepKeeper { currentTime }
        val first = Second(this, { 480L }, off = -480)
        steps.hasJumped(first.player)
        val left = steps.lineUp(song.player, first.player, same, always, 3_000)
        assertNotNull(left)
        assertTrue(abs(left!!) <= StepKeeper.IN_STEP_MS, "$left ms off")
        assertEquals(off(song, first).toFloat(), left.toFloat(), 2f)
        assertTrue(steps.jumpMs in 470..490, "a jump takes ${steps.jumpMs}")

        // The next song's instrumental is made ahead by what a jump takes here.
        val second = Second(this, { 480L }, off = 0)
        second.player.seekTo(song.player.currentPosition + steps.ahead(song.player))
        steps.hasJumped(second.player)
        assertTrue(abs(steps.lineUp(song.player, second.player, same, always, 3_000)!!) <= StepKeeper.IN_STEP_MS)
        assertEquals(1, second.jumps.size, "no second jump")
    }

    @Test
    fun `a few hundredths of a second are walked off, at the same pitch`() = runTest {
        val song = Song(this)
        val second = Second(this, { 480L }, off = -45)
        val left = StepKeeper { currentTime }.lineUp(song.player, second.player, same, always, 3_000)
        assertTrue(abs(left!!) <= StepKeeper.IN_STEP_MS, "$left ms off")
        assertEquals(0, second.jumps.size)
        assertEquals(1f, second.paces.last())
    }

    /** What it did before: one audible restart after the other, every four seconds. */
    @Test
    fun `while it is heard it never jumps for being a little behind`() = runTest {
        val song = Song(this)
        val second = Second(this, { 480L }, off = -430)
        val steps = StepKeeper { currentTime }
        repeat(12) {
            steps.catchUp(song.player, second.player, same, always) { 0.8f }
            kotlinx.coroutines.delay(4_000)
        }
        assertEquals(0, second.jumps.size)
        assertTrue(abs(off(song, second)) <= StepKeeper.CLOSE_MS + 5, "${off(song, second)} ms off")
        assertTrue(second.paces.all { it in 0.96f..1.04f }, "${second.paces}")
        assertEquals(1f, second.paces.last())
    }

    @Test
    fun `far off it jumps once, in silence, and comes back at its level`() = runTest {
        val song = Song(this)
        // A phone that gets nowhere: every jump ends just as far behind.
        val second = Second(this, { 9_000L }, off = -9_000)
        second.vol = 0.8f
        val steps = StepKeeper { currentTime }
        repeat(4) {
            steps.catchUp(song.player, second.player, same, always) { 0.8f }
            kotlinx.coroutines.delay(4_000)
        }
        assertEquals(1, second.jumps.size, "and not again soon")
        assertEquals(0, second.jumpsHeard)
        assertEquals(0.8f, second.vol, 0.01f)
    }

    @Test
    fun `a song that stops ends it, and the pace is the song's again`() = runTest {
        val song = Song(this)
        val second = Second(this, { 480L }, off = -80)
        val steps = StepKeeper { currentTime }
        var looks = 0
        val left = steps.lineUp(song.player, second.player, same, { if (++looks > 12) song.playing = false; true }, 3_000)
        assertNull(left)
        assertEquals(1f, second.paces.last())
        assertEquals(0L, steps.ahead(song.player), "nothing to aim ahead of while it stands")
    }

    private companion object {
        /** How much sound a phone has taken already when the pace changes. */
        const val BUFFER = 450L
    }
}

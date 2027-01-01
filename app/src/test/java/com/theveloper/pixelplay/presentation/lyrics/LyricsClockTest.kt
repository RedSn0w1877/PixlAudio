package com.theveloper.pixelplay.presentation.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsClockTest {

    private val frame = 8_333_333L

    @Test
    fun resumeAfterIdle_isNotASeek_whenRebased() {
        var pos = 10_000L
        val clock = LyricsClock(positionProvider = { pos })
        clock.tick(0L)
        // Paused and idle for 30 s of wall-clock time, then play resumes from the same spot.
        clock.rebase()
        clock.isPlaying = true
        assertFalse(clock.tick(30_000_000_000L))
        assertFalse(clock.consumeSeek())
        pos += 8
        assertFalse(clock.tick(30_000_000_000L + frame))
        assertEquals(10_008L, clock.currentMs)
    }

    @Test
    fun resumeAfterIdle_withoutRebase_readsAsASeek() {
        val clock = LyricsClock(positionProvider = { 10_000L })
        clock.tick(0L)
        clock.isPlaying = true
        assertTrue(clock.tick(30_000_000_000L))
    }

    /** Plays [ms] at [hz] with the player's steps [corrections] (at ms to ms) and returns the lyrics time after each frame. */
    private fun play(hz: Int, ms: Int, corrections: Map<Int, Long>, speed: Double = 1.0, seeks: Int = 0, onFrame: (LyricsClock, Double) -> Unit = { _, _ -> }): Pair<LongArray, Long> {
        var pos = 10_000L
        val clock = LyricsClock(positionProvider = { pos })
        clock.tick(0L)
        clock.isPlaying = true
        val frameMs = 1_000.0 / hz
        val times = LongArray((ms / frameMs).toInt()) { k ->
            val wall = (k + 1) * frameMs
            pos = 10_000L + (wall * speed).toLong() + corrections.filterKeys { it <= wall }.values.sum()
            clock.tick((wall * 1e6).toLong())
            onFrame(clock, wall)
            clock.currentMs
        }
        assertEquals(seeks, clock.seekCount)
        return times to pos
    }

    /**
     * What the player really did on the Pixel (2026-11-11): 2.5 % too fast between its reports, 3 s apart, then
     * 250 ms back. Eased within a third of a second the light stood still for 0.12 to 0.18 s and ran up to 1.6 times
     * too fast in between.
     */
    @Test
    fun corrections_neverStopTheLight_norMakeItRun() {
        val measured = mapOf(3_000 to 75L, 6_000 to 75L, 9_000 to 75L, 10_000 to -250L)
        for (hz in listOf(60, 90, 120)) {
            val (times, end) = play(hz, 14_000, measured)
            val perTenth = hz / 10
            for (k in perTenth until times.size) {
                val run = (times[k] - times[k - perTenth]) / (perTenth * 1_000.0 / hz)
                assertTrue("pace $run at frame $k, $hz Hz", run in 0.87..1.13)
                assertTrue("stood still at frame $k, $hz Hz", times[k] > times[k - 1])
            }
            // Four seconds after the last correction the lyrics are exactly with the player again.
            assertTrue("${times.last()} against $end", kotlin.math.abs(times.last() - end) <= 1)
        }
    }

    @Test
    fun withoutCorrections_theClockIsThePlayersTime() {
        for (hz in listOf(60, 90, 120, 144)) {
            val (times, end) = play(hz, 5_000, emptyMap())
            assertTrue("${times.last()} against $end", kotlin.math.abs(times.last() - end) <= 1)
        }
    }

    @Test
    fun anotherSpeed_isFollowed() {
        for (speed in listOf(0.5, 1.25, 2.0)) {
            val (times, end) = play(120, 5_000, emptyMap(), speed)
            assertTrue("$speed: ${times.last()} against $end", kotlin.math.abs(times.last() - end) <= 75)
        }
    }

    @Test
    fun aTappedLineCloseBy_isReachedAtOnce() {
        // The player lands 300 ms ahead: a listener's jump, not a correction.
        fun offBy(tapped: Boolean): Long {
            var off = 0L
            play(120, 2_400, mapOf(1_000 to 300L), seeks = if (tapped) 1 else 0) { clock, wall ->
                if (tapped && wall in 950.0..958.0) clock.expectJump()
                if (wall in 1_495.0..1_503.0) off = kotlin.math.abs(clock.currentMs - (10_000L + wall.toLong() + 300L))
            }
            return off
        }
        assertTrue("tapped: ${offBy(true)}", offBy(true) <= 3)
        assertTrue("not tapped: ${offBy(false)}", offBy(false) > 200)
    }

    @Test
    fun aFingerOnTheSeekBar_isFollowed() {
        // Many small steps close together, then still: the lyrics end up under the finger.
        val steps = (1_000..2_000 step 50).associateWith { 40L }
        val (times, end) = play(120, 2_600, steps)
        assertTrue("${times.last()} against $end", kotlin.math.abs(times.last() - end) <= 5)
    }

    // ---- pausing, tapping and several corrections, frame by frame --------------------------------

    /** A player whose position can step, and the lyrics clock on it, at 120 Hz. */
    private inner class Stage {
        private var wall = 0.0
        private var exactPos = 10_000.0
        var playerRuns = true
        val pos: Long get() = exactPos.toLong()
        val clock = LyricsClock(positionProvider = { exactPos.toLong() })

        init {
            clock.tick(0L)
            clock.isPlaying = true
        }

        /** The player's position steps by [ms]; the clock sees it with the next frame. */
        fun step(ms: Long) {
            exactPos += ms
        }

        fun pause() {
            playerRuns = false
            clock.isPlaying = false
        }

        fun resume() {
            playerRuns = true
            clock.isPlaying = true
        }

        fun frame(): Boolean {
            wall += 1_000.0 / 120
            if (playerRuns) exactPos += 1_000.0 / 120
            return clock.tick((wall * 1e6).toLong())
        }

        /** No frames for [ms] (paused and settled). */
        fun idle(ms: Int) {
            clock.rebase()
            wall += ms
        }

        /** Runs [ms] and returns the lyrics time after each frame, the time before the first one included. */
        fun run(ms: Int): LongArray {
            val before = clock.currentMs
            return longArrayOf(before) + LongArray(ms * 120 / 1_000) { frame(); clock.currentMs }
        }
    }

    /** The light moves on in every frame, and over a tenth of a second never much faster or slower than the music. */
    private fun assertCalm(what: String, times: LongArray) {
        for (k in 1 until times.size) assertTrue("$what: stood still or went back at frame $k", times[k] > times[k - 1])
        for (k in 12 until times.size) {
            val pace = (times[k] - times[k - 12]) / 100.0
            assertTrue("$what: pace $pace at frame $k", pace in 0.87..1.13)
        }
    }

    @Test
    fun aPauseInsideACorrection_keepsTheShownTime_andPaysTheRestLater() {
        for (step in listOf(-250L, 250L, 120L)) {
            val s = Stage()
            s.run(2_000)
            s.step(step)
            assertCalm("$step", s.run(300))
            val shown = s.clock.currentMs
            assertTrue("$step: ${shown - s.pos} left", kotlin.math.abs(shown - s.pos) > kotlin.math.abs(step) - 40)

            s.pause()
            assertTrue("$step", s.run(1_000).all { it == shown })
            // Nothing for the frame loop to wake up for, however long the pause is.
            assertEquals(shown, s.clock.peekMs())
            s.idle(20_000)
            assertEquals(shown, s.clock.peekMs())
            s.frame()
            assertEquals(shown, s.clock.currentMs)

            s.resume()
            assertCalm("$step, resumed", s.run(3_500))
            assertTrue("$step: ${s.clock.currentMs} against ${s.pos}", kotlin.math.abs(s.clock.currentMs - s.pos) <= 1)
            assertEquals(0, s.clock.seekCount)
        }
    }

    @Test
    fun theCorrectionThatAnswersAPause_doesNotMoveTheLight() {
        // Until it is asked to pause the player's position is only estimated; the real one comes a moment later.
        for (step in listOf(-75L, -250L, 75L)) {
            val s = Stage()
            s.run(2_000)
            s.pause()
            val shown = s.run(50).last()
            s.step(step)
            assertTrue("$step", s.run(1_000).all { it == shown })
            assertEquals(shown, s.clock.peekMs())
            s.resume()
            assertCalm("$step", s.run(3_500))
            assertTrue("$step", kotlin.math.abs(s.clock.currentMs - s.pos) <= 1)
        }
    }

    @Test
    fun aJumpWhilePaused_isTakenAtOnce() {
        for (jump in listOf(-300L, -60L, 300L, 5_000L)) {
            val s = Stage()
            s.run(2_000)
            s.step(-250)
            s.run(300)
            s.pause()
            s.run(1_000)
            s.idle(3_000)
            s.step(jump)
            assertEquals("$jump", s.pos, s.clock.peekMs())
            s.frame()
            assertEquals("$jump", s.pos, s.clock.currentMs)
        }
    }

    @Test
    fun whenThePlayerRunsBeforeTheClockIsTold_theRestIsKept() {
        val s = Stage()
        s.run(2_000)
        s.step(-250)
        s.run(300)
        s.pause()
        s.run(1_000)
        // Playing again, but the screen hears of it three frames later.
        s.playerRuns = true
        val late = s.run(25)
        s.resume()
        assertCalm("resumed", late + s.run(3_500).drop(1))
        assertTrue(kotlin.math.abs(s.clock.currentMs - s.pos) <= 1)
    }

    @Test
    fun aTappedLine_isASeek_inBothDirections() {
        for (jump in listOf(-600L, -100L, 100L, 600L)) for (paused in listOf(false, true)) {
            val s = Stage()
            s.run(2_000)
            if (paused) s.pause()
            s.run(1_000)
            s.clock.consumeSeek()
            s.clock.expectJump()
            // The player needs a moment to get there.
            s.run(200)
            assertFalse(s.clock.consumeSeek())
            s.step(jump)
            assertTrue("$jump, paused $paused", s.frame())
            assertEquals("$jump, paused $paused", s.pos, s.clock.currentMs)
            assertTrue(s.clock.consumeSeek())
        }
    }

    @Test
    fun onlyTheFirstStepAfterATap_andOnlySoon_isAJump() {
        // The player lands on the line, then says where it really is.
        val landed = Stage()
        landed.run(2_000)
        landed.clock.expectJump()
        landed.step(-600)
        landed.frame()
        landed.run(100)
        landed.step(-150)
        assertCalm("after landing", landed.run(2_500))
        assertEquals(1, landed.clock.seekCount)

        // The tapped line is the one being sung: nothing moves, and the next correction is one again.
        val late = Stage()
        late.run(2_000)
        late.clock.expectJump()
        late.run(700)
        late.step(-200)
        assertCalm("much later", late.run(2_500))
        assertEquals(0, late.clock.seekCount)
    }

    @Test
    fun twoCorrectionsCloseTogether_addUp() {
        for ((first, second) in listOf(-250L to -250L, 75L to -250L, 250L to 200L, -250L to 250L)) {
            val s = Stage()
            s.run(2_000)
            s.step(first)
            val times = s.run(300)
            s.step(second)
            assertCalm("$first, then $second", times + s.run(5_500).drop(1))
            assertTrue("$first, then $second", kotlin.math.abs(s.clock.currentMs - s.pos) <= 1)
            assertEquals(0, s.clock.seekCount)
        }
    }

    @Test
    fun adjustingOffsetImmediatelyMovesLyricsInBothDirections() {
        var offset = 0L
        val clock = LyricsClock(positionProvider = { 5000L }, offsetMsProvider = { offset })
        clock.isPlaying = true
        clock.tick(0L)

        offset = -100L
        assertTrue(clock.tick(frame))
        assertEquals(4900L, clock.currentMs)
        assertTrue(clock.consumeSeek())

        offset = 400L
        assertTrue(clock.tick(frame * 2))
        assertEquals(5400L, clock.currentMs)
        assertTrue(clock.consumeSeek())

        clock.isPlaying = false
        offset = 0L
        assertTrue(clock.tick(frame * 3))
        assertEquals(5000L, clock.currentMs)
    }

    @Test
    fun peek_readsPositionPlusOffset_withoutPublishing() {
        var pos = 5_000L
        val clock = LyricsClock(positionProvider = { pos }, offsetMsProvider = { 250L })
        clock.tick(0L)
        pos = 9_000L
        assertEquals(9_250L, clock.peekMs())
        assertEquals(5_250L, clock.currentMs)
    }
}

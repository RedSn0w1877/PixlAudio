package com.theveloper.pixelplay.presentation.components.player.newlook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sign

class RollPhysicsTest {
    private val pose = DrumPose()
    private val places = List(RollPhysics.BEADS) { it / (RollPhysics.BEADS - 1f) }

    /** Runs [roll] frame by frame until it is still and returns the seconds it took. */
    private fun run(roll: RollPhysics, frame: Float = FRAME, onFrame: (Float) -> Unit = {}): Float {
        var time = 0f
        while (roll.moving) {
            roll.advance(frame)
            time += frame
            onFrame(time)
            assertTrue("never stops", time < 5f)
        }
        return time
    }

    private fun visible(roll: RollPhysics, position: Int, at: Float, late: Boolean): Boolean =
        position in roll.first..roll.last &&
            RollDrum.place(roll.offset(position, at, late), roll.speed(at, late), 0f, 38f, RollDrum.TITLE_BLUR, pose)

    @Test
    fun swingsPastTheTargetButNotTooFar() {
        for (direction in listOf(1, -1)) {
            val roll = RollPhysics()
            roll.turn(direction)
            var swing = 0f
            run(roll) { for (at in places) swing = maxOf(swing, direction * roll.offset(roll.target, at)) }
            assertTrue("swing $swing", swing in 0.08f..0.16f)
        }
    }

    @Test
    fun isAtRestWithinOneSecond() {
        for (frame in listOf(1 / 60f, 1 / 90f, 1 / 120f)) {
            val roll = RollPhysics()
            roll.turn(1)
            val time = run(roll, frame)
            assertTrue("took $time s", time in 0.5f..1f)
            assertStill(roll, 1)
        }
    }

    @Test
    fun theWaveComesFromTheSideOfTheButton() {
        for (direction in listOf(1, -1)) {
            val roll = RollPhysics()
            roll.turn(direction)
            repeat(9) { roll.advance(FRAME) }
            val left = abs(roll.offset(0, 0f))
            val right = abs(roll.offset(0, 1f))
            if (direction > 0) assertTrue(right > left + 0.2f) else assertTrue(left > right + 0.2f)
            assertEquals("next rolls up, previous down", direction, roll.offset(0, 0.5f).sign.toInt())
        }
    }

    @Test
    fun threeQuickSkipsAddUp() {
        val roll = RollPhysics()
        roll.turn(1)
        repeat(6) { roll.advance(FRAME) }
        roll.turn(1)
        repeat(6) { roll.advance(FRAME) }
        roll.turn(1)
        assertEquals(3, roll.target)
        var before = roll.offset(0, 1f)
        var time = 0f
        // It keeps spinning: no stop at the songs in between.
        while (roll.offset(0, 1f) < 2.8f) {
            roll.advance(FRAME)
            time += FRAME
            assertTrue("stands still at $before", roll.offset(0, 1f) > before + 0.01f)
            before = roll.offset(0, 1f)
        }
        assertTrue("too slow: $time", time < 0.6f)
        assertTrue(run(roll) <= 1f)
        assertStill(roll, 3)
    }

    @Test
    fun backBringsTheFirstSongBack() {
        val roll = RollPhysics()
        roll.turn(1)
        run(roll)
        roll.turn(-1)
        run(roll) { assertTrue("only the two songs", roll.first >= 0 && roll.last <= 1) }
        assertStill(roll, 0)
    }

    @Test
    fun turnedBackOnTheWayReturnsWithoutAJump() {
        val roll = RollPhysics()
        roll.turn(1)
        repeat(10) { roll.advance(FRAME) }
        val before = places.map { roll.offset(0, it) }
        roll.turn(-1)
        assertEquals(before, places.map { roll.offset(0, it) })
        assertEquals("the song that is half in view stays", 0..1, roll.first..roll.last)
        assertTrue(run(roll) <= 1f)
        assertStill(roll, 0)
    }

    @Test
    fun noSongAfterTheTargetIsEverVisible() {
        val skips = listOf(listOf(1), listOf(-1), listOf(1, 1, 1), listOf(-1, -1, -1), listOf(1, 1, 1, 1, 1, 1))
        for (turns in skips) for (gap in listOf(1, 6, 13, 25)) {
            val roll = RollPhysics()
            for (direction in turns) {
                roll.turn(direction)
                repeat(gap) {
                    roll.advance(FRAME)
                    assertNothingBeyond(roll, direction)
                }
            }
            run(roll) { assertNothingBeyond(roll, turns.last()) }
            assertStill(roll, turns.sum())
        }
    }

    private fun assertNothingBeyond(roll: RollPhysics, direction: Int) {
        for (beyond in 1..3) for (at in places) for (late in listOf(false, true)) {
            assertFalse("song $beyond after the target", visible(roll, roll.target + beyond * direction, at, late))
        }
    }

    @Test
    fun aSongThatLeftDoesNotShowUpAgain() {
        // The range drops a song once it is behind the drum. Without the range it must be gone as well.
        for (gap in listOf(1, 6, 13)) {
            val roll = RollPhysics()
            repeat(3) {
                roll.turn(1)
                repeat(gap) { roll.advance(FRAME) }
            }
            run(roll) {
                val gone = roll.first - 1
                if (gone >= 0) for (at in places) {
                    RollDrum.place(roll.offset(gone, at), 0f, 0f, 38f, 0f, pose.apply { alpha = 0f })
                    assertTrue("alpha ${pose.alpha}", pose.alpha < 0.05f)
                }
            }
        }
    }

    @Test
    fun theUpperLineFollowsFourHundredthsLater() {
        val roll = RollPhysics()
        roll.turn(1)
        repeat(60) { roll.advance(1f / 480f) }
        val soon = roll.offset(0, 0.5f)
        repeat(19) { roll.advance(1f / 480f) }
        assertEquals(soon, roll.offset(0, 0.5f, late = true), 1e-4f)
        assertTrue(roll.offset(0, 0.5f) > soon)
    }

    @Test
    fun theSameOnEveryScreenAndAfterASlowFrame() {
        fun after(vararg frames: Float) = RollPhysics().let { roll ->
            roll.turn(1)
            for (frame in frames) roll.advance(frame)
            places.map { roll.offset(0, it) }
        }
        val smooth = after(*FloatArray(24) { 0.0125f })
        for (other in listOf(after(0.3f), after(0.05f, 0.2f, 0.05f), after(*FloatArray(36) { 0.3f / 36 }))) {
            for (i in smooth.indices) assertEquals(smooth[i], other[i], 0.01f)
        }
        // Back from the background after a minute: it is simply there.
        val roll = RollPhysics()
        roll.turn(1)
        roll.advance(60f)
        assertStill(roll, 1)
    }

    @Test
    fun stopEndsItAtOnce() {
        val roll = RollPhysics()
        roll.turn(-1)
        repeat(8) { roll.advance(FRAME) }
        roll.stop()
        assertStill(roll, -1)
        roll.advance(1f)
        assertStill(roll, -1)
    }

    private fun assertStill(roll: RollPhysics, position: Int) {
        assertFalse(roll.moving)
        assertEquals(position, roll.target)
        assertEquals(position..position, roll.first..roll.last)
        for (at in places) for (late in listOf(false, true)) {
            assertEquals(0f, roll.offset(position, at, late), 0f)
            assertEquals(0f, roll.speed(at, late), 0f)
        }
    }

    // --- The drum ---------------------------------------------------------------------------

    @Test
    fun aLetterAtRestIsUntouched() {
        assertTrue(RollDrum.place(0f, 0f, 0f, 38.4f, RollDrum.TITLE_BLUR, pose))
        assertEquals(0f, pose.y, 0f)
        assertEquals(1f, pose.scaleY, 0f)
        assertEquals(0f, pose.tilt, 0f)
        assertEquals(1f, pose.alpha, 0f)
        assertEquals(0f, pose.blur, 0f)
    }

    @Test
    fun lettersTurnUpAndAwayOnTheDrum() {
        assertTrue(RollDrum.place(0.5f, 0f, 0f, 40f, RollDrum.TITLE_BLUR, pose))
        assertEquals("up", -28.28f, pose.y, 0.01f)
        assertEquals(0.7071f, pose.scaleY, 0.001f)
        assertEquals(0.637f, pose.alpha, 0.001f)
        assertTrue(RollDrum.place(-0.5f, 0f, 0f, 40f, RollDrum.TITLE_BLUR, pose))
        assertEquals("the next one waits below", 28.28f, pose.y, 0.01f)
        assertFalse(RollDrum.place(0.96f, 0f, 0f, 40f, RollDrum.TITLE_BLUR, pose))
        assertFalse(RollDrum.place(-1f, 0f, 0f, 40f, RollDrum.TITLE_BLUR, pose))
    }

    @Test
    fun speedStretchesAndBlursWithinLimits() {
        RollDrum.place(0f, 5f, 0f, 38.4f, RollDrum.TITLE_BLUR, pose)
        assertEquals(3.1f, pose.blur, 0.001f)
        assertEquals(1.08f, pose.scaleY, 0.001f)
        RollDrum.place(0f, -400f, 8f, 38.4f, RollDrum.TITLE_BLUR, pose)
        assertEquals(RollDrum.MAX_BLUR, pose.blur, 0f)
        assertEquals(1.22f, pose.scaleY, 0.001f)
        assertEquals(-RollDrum.MAX_TILT, pose.tilt, 0f)
        RollDrum.place(0f, 0f, -8f, 38.4f, RollDrum.TITLE_BLUR, pose)
        assertEquals(RollDrum.MAX_TILT, pose.tilt, 0f)
    }

    @Test
    fun blurStepsAreCloseToTheRealBlur() {
        assertEquals(0, RollDrum.blurStep(0f))
        assertEquals(0, RollDrum.blurStep(0.2f))
        assertEquals(RollDrum.blurStepCount - 1, RollDrum.blurStep(99f))
        var sigma = 0f
        while (sigma <= RollDrum.MAX_BLUR) {
            val drawn = RollDrum.blurOfStep(RollDrum.blurStep(sigma))
            assertTrue("$sigma drawn as $drawn", abs(drawn - sigma) <= 0.71f + sigma * 0.2f)
            sigma += 0.1f
        }
        assertEquals(1f, RollDrum.fadeInsteadOfBlur(0f), 0f)
        assertEquals(0.4f, RollDrum.fadeInsteadOfBlur(12f), 0.001f)
    }

    /**
     * As DrumPainter groups them: all letters of the title with the same step share a layer, and so
     * do the two texts of an artist or a time. RollLayersTest counts what it really makes.
     */
    private fun blurredLayers(roll: RollPhysics, letters: Int, lines: Int): Int {
        val steps = BooleanArray(RollDrum.blurStepCount)
        val radius = 48f * if (lines > 1) RollDrum.RADIUS_TWO_LINES else RollDrum.RADIUS
        for (position in roll.first..roll.last) for (line in 0 until lines) for (i in 0 until letters) {
            val at = (i + 0.5f) / letters
            val late = line < lines - 1
            if (!RollDrum.place(roll.offset(position, at, late), roll.speed(at, late), 0f, radius, RollDrum.TITLE_BLUR, pose)) continue
            steps[RollDrum.blurStep(pose.blur)] = true
        }
        val title = steps.drop(1).count { it }
        val small = listOf(RollDefaults.ARTIST_AT, RollDefaults.ELAPSED_AT, RollDefaults.LENGTH_AT).count { at ->
            (roll.first..roll.last).any {
                RollDrum.place(roll.offset(it, at), roll.speed(at), 0f, 17f, RollDrum.SMALL_BLUR, pose) && RollDrum.blurStep(pose.blur) > 0
            }
        }
        return title + small
    }

    /** Everything that rolls: one or two lines, the artist, both times; one skip and three quick ones. */
    @Test
    fun aRollNeedsAHandfulOfBlurredLayers() {
        for (direction in listOf(1, -1)) for (letters in listOf(9, 16, 24)) for (lines in 1..2) for (skips in listOf(1, 3)) {
            val roll = RollPhysics()
            var most = 0
            var sum = 0
            var frames = 0
            fun count() {
                val now = blurredLayers(roll, letters, lines)
                most = maxOf(most, now)
                sum += now
                frames++
            }
            repeat(skips) {
                roll.turn(direction)
                repeat(6) {
                    roll.advance(FRAME)
                    count()
                }
            }
            run(roll) { count() }
            val what = "$letters letters, $lines lines, $skips skips"
            assertTrue("$what: $most layers", most <= 7)
            assertTrue("$what: ${sum / frames.toFloat()} on average", sum / frames.toFloat() <= 4.5f)
        }
    }

    // --- Remove animations, and which way ---------------------------------------------------

    @Test
    fun reducedMotionFadesInTwoTenths() {
        val fade = RollFade()
        fade.start(1)
        assertEquals(1f, fade.alpha(0), 0f)
        fade.advance(0.1f)
        assertEquals(0.5f, fade.alpha(0), 0.001f)
        assertEquals(0.5f, fade.alpha(1), 0.001f)
        fade.advance(0.101f)
        assertFalse(fade.moving)
        assertEquals(0f, fade.alpha(0), 0f)
        assertEquals(1f, fade.alpha(1), 0f)
    }

    @Test
    fun aTapDuringTheFadeGoesOnFromTheSongInView() {
        val fade = RollFade()
        fade.start(1)
        fade.advance(0.15f)
        fade.start(2)
        assertEquals(0.75f, fade.alpha(1), 0.001f)
        assertEquals(0.25f, fade.alpha(2), 0.001f)
        fade.advance(0.02f)
        fade.start(1)
        assertEquals("back again: nothing left to fade", 1f, fade.alpha(1), 0f)
    }

    @Test
    fun directionKnowsTheEndsOfTheQueue() {
        assertEquals(1, rollDirection(3, 4, 10))
        assertEquals(-1, rollDirection(4, 3, 10))
        assertEquals("a tap far down the queue", 1, rollDirection(0, 7, 10))
        assertEquals("repeat all", 1, rollDirection(9, 0, 10))
        assertEquals(-1, rollDirection(0, 9, 10))
        assertEquals("two songs", -1, rollDirection(1, 0, 2))
        assertEquals(0, rollDirection(5, 5, 10))
    }

    private companion object {
        const val FRAME = 1f / 60f
    }
}

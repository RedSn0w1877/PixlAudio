package com.theveloper.pixelplay.presentation.components.player.newlook

import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayerProgressMathTest {

    private val frame = 1f / 60f

    @Test
    fun `the wave sits on the line at both ends and never leaves its height`() {
        assertEquals(0f, PlayerProgressMath.wave(3f, 3f, 120f, phase = 7f))
        assertEquals(0f, PlayerProgressMath.wave(120f, 3f, 120f, phase = 7f))
        var highest = 0f
        for (i in 0..1000) {
            val y = abs(PlayerProgressMath.wave(3f + i * 0.117f, 3f, 120f, phase = 7f))
            assertTrue(y <= 1f)
            highest = maxOf(highest, y)
        }
        assertTrue(highest > 0.95f)
        // One wave length later it is the same wave, so the phase may wrap.
        assertEquals(
            PlayerProgressMath.wave(60f, 3f, 120f, phase = 0f),
            PlayerProgressMath.wave(60f, 3f, 120f, phase = PlayerProgressMath.WAVE_LENGTH),
            1e-4f,
        )
    }

    @Test
    fun `length - the player's value while it agrees with the library's, else the shorter one`() {
        assertEquals(0L, PlayerProgressMath.duration(0L, 0L))
        assertEquals(180_000L, PlayerProgressMath.duration(0L, 180_000L))
        assertEquals(180_000L, PlayerProgressMath.duration(180_000L, -1L))
        assertEquals(181_000L, PlayerProgressMath.duration(181_000L, 180_000L))
        assertEquals(180_000L, PlayerProgressMath.duration(600_000L, 180_000L))
    }

    @Test
    fun `an unknown length keeps the thumb at the start`() {
        assertEquals(0f, PlayerProgressMath.fraction(5_000L, 0L))
        assertEquals(0.5f, PlayerProgressMath.fraction(90_000L, 180_000L))
        assertEquals(1f, PlayerProgressMath.fraction(181_000L, 180_000L))
        assertEquals(0f, PlayerProgressMath.fraction(-5L, 180_000L))
    }

    @Test
    fun `times are written as in the approved picture`() {
        assertEquals("0:00", PlayerProgressMath.time(-1L))
        assertEquals("0:59", PlayerProgressMath.time(59_999L))
        assertEquals("2:33", PlayerProgressMath.time(153_000L))
        assertEquals("12:03", PlayerProgressMath.time(723_000L))
        assertEquals("1:02:03", PlayerProgressMath.time(3_723_000L))
    }

    @Test
    fun `a new song - the thumb runs back to the start and settles there within a second`() {
        val run = PlayerProgressMath.Run()
        run.jump(0.8f)
        run.follow(0f, frame)
        // It has only just begun: no jump.
        assertTrue(run.running && run.shown > 0.7f, "${run.shown}")
        var time = 0f
        while (run.running && time < 2f) {
            run.follow(0f, frame)
            assertTrue(run.shown in 0f..1f)
            time += frame
        }
        assertTrue(time < 1f, "took $time s")
        assertEquals(0f, run.shown)
    }

    @Test
    fun `playback itself is followed exactly`() {
        val run = PlayerProgressMath.Run()
        var goal = 0.2f
        run.jump(goal)
        repeat(600) {
            goal += frame / 180f
            run.follow(goal, frame)
            assertEquals(goal, run.shown)
        }
        assertFalse(run.running)
    }

    @Test
    fun `a second song change in the middle runs on from where the thumb is`() {
        val run = PlayerProgressMath.Run()
        run.jump(0.9f)
        repeat(8) { run.follow(0f, frame) }
        val before = run.shown
        run.follow(0.3f, frame)
        assertTrue(abs(run.shown - before) < 0.1f, "$before -> ${run.shown}")
    }

    @Test
    fun `after a seek the thumb waits for the player`() {
        assertTrue(PlayerProgressMath.seekArrived(0.001f, waitedMs = 0L))
        // A short seek: the old position is close, the player has not moved yet.
        assertFalse(PlayerProgressMath.seekArrived(0.02f, waitedMs = 100L))
        assertTrue(PlayerProgressMath.seekArrived(0.02f, waitedMs = 700L))
        assertFalse(PlayerProgressMath.seekArrived(0.5f, waitedMs = 4_000L))
        assertTrue(PlayerProgressMath.seekArrived(0.5f, waitedMs = 5_001L))
    }

    @Test
    fun `TalkBack steps are about ten seconds long`() {
        // The system divides the range by steps + 1.
        assertEquals(17, PlayerProgressMath.seekSteps(180_000L))
        assertEquals(359, PlayerProgressMath.seekSteps(3_600_000L))
        assertEquals(0, PlayerProgressMath.seekSteps(8_000L))
        assertEquals(0, PlayerProgressMath.seekSteps(0L))
    }
}

package com.theveloper.pixelplay.presentation.screens.coverflow

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class CoverFlowMathTest {

    @Test
    fun `the centre cover is flat, full size and on top`() {
        assertEquals(0f, CoverFlowMath.rotationY(0f), 1e-5f)
        assertEquals(0f, CoverFlowMath.offsetX(0f), 1e-5f)
        assertEquals(1f, CoverFlowMath.scale(0f), 1e-5f)
        assertEquals(1f, CoverFlowMath.alpha(0f), 1e-5f)
        assertEquals(0f, CoverFlowMath.zIndex(5, 5), 0f)
        assertTrue(CoverFlowMath.zIndex(6, 5) < CoverFlowMath.zIndex(5, 5))
    }

    @Test
    fun `neighbours turn towards the centre, recede and stack`() {
        assertEquals(CoverFlowMath.SIDE_ANGLE, CoverFlowMath.rotationY(1f), 1e-4f)
        assertEquals(-CoverFlowMath.SIDE_ANGLE, CoverFlowMath.rotationY(-1f), 1e-4f)
        assertEquals(CoverFlowMath.SIDE_ANGLE, CoverFlowMath.rotationY(3f), 1e-4f)
        assertEquals(CoverFlowMath.FIRST_OFFSET, CoverFlowMath.offsetX(1f), 1e-4f)
        assertEquals(CoverFlowMath.FIRST_OFFSET + 2 * CoverFlowMath.STACK_STEP, CoverFlowMath.offsetX(3f), 1e-4f)
        assertEquals(-CoverFlowMath.offsetX(2f), CoverFlowMath.offsetX(-2f), 1e-5f)
        assertEquals(CoverFlowMath.SIDE_SCALE, CoverFlowMath.scale(1f), 1e-4f)
        assertTrue(CoverFlowMath.scale(3f) < CoverFlowMath.scale(1f))
        // Monotonic while leaving the centre.
        var last = -1f
        var d = 0f
        while (d <= 4f) {
            val x = CoverFlowMath.offsetX(d)
            assertTrue(x >= last)
            last = x
            d += 0.05f
        }
    }

    @Test
    fun `covers fade out at the window edge`() {
        assertEquals(1f, CoverFlowMath.alpha(3f), 0f)
        assertEquals(0.5f, CoverFlowMath.alpha(4f), 1e-5f)
        assertEquals(0f, CoverFlowMath.alpha(4.5f), 0f)
    }

    @Test
    fun `reduce motion lays the covers flat side by side`() {
        assertEquals(0f, CoverFlowMath.rotationY(1f, flat = true), 0f)
        assertEquals(CoverFlowMath.FLAT_STEP * 2, CoverFlowMath.offsetX(2f, flat = true), 1e-5f)
        assertEquals(CoverFlowMath.FLAT_SIDE_SCALE, CoverFlowMath.scale(2f, flat = true), 1e-5f)
    }

    @Test
    fun `centre index and window`() {
        assertEquals(2, CoverFlowMath.centreIndex(2.49f, 10))
        assertEquals(3, CoverFlowMath.centreIndex(2.5f, 10))
        assertEquals(0, CoverFlowMath.centreIndex(-0.4f, 10))
        assertEquals(9, CoverFlowMath.centreIndex(9.4f, 10))
        assertEquals(0, CoverFlowMath.windowStart(2))
        assertEquals(6, CoverFlowMath.windowEnd(2, 100))
        assertEquals(9, CoverFlowMath.windowEnd(8, 10))
        // At most 9 composed.
        assertEquals(9, CoverFlowMath.windowEnd(50, 100) - CoverFlowMath.windowStart(50) + 1)
    }

    @Test
    fun `taps land on the centre inside its width, else on the nearest side cover`() {
        assertEquals(5, CoverFlowMath.hitIndex(0.4f, 5f, 20))
        assertEquals(6, CoverFlowMath.hitIndex(0.7f, 5f, 20))
        assertEquals(4, CoverFlowMath.hitIndex(-0.7f, 5f, 20))
        assertEquals(8, CoverFlowMath.hitIndex(CoverFlowMath.offsetX(3f), 5f, 20))
        assertEquals(-1, CoverFlowMath.hitIndex(0f, 0f, 0))
    }

    @Test
    fun `dragging resists past the ends`() {
        assertEquals(3.5f, CoverFlowMath.dragTo(3f, 0.5f, 10), 1e-5f)
        val past = CoverFlowMath.dragTo(-0.1f, -0.2f, 10)
        assertEquals(-0.1f - 0.2f * CoverFlowMath.EDGE_RESISTANCE, past, 1e-5f)
        assertEquals(-CoverFlowMath.EDGE_LIMIT, CoverFlowMath.dragTo(-0.4f, -5f, 10), 1e-5f)
        assertEquals(9f + CoverFlowMath.EDGE_LIMIT, CoverFlowMath.dragTo(9.4f, 5f, 10), 1e-5f)
    }

    @Test
    fun `a fling lands on a whole cover in its direction`() {
        // Slow: nearest.
        assertEquals(3, CoverFlowMath.snapTarget(3.3f, 0.5f, 20))
        // A flick moves at least one cover the way it was thrown.
        assertEquals(4, CoverFlowMath.snapTarget(3.1f, 1.5f, 20))
        assertEquals(2, CoverFlowMath.snapTarget(2.9f, -1.5f, 20))
        // Fast: velocity x tau.
        assertEquals(Math.round(3f + 30f * CoverFlowMath.FLING_TAU), CoverFlowMath.snapTarget(3f, 30f, 100))
        // Clamped to the ends.
        assertEquals(9, CoverFlowMath.snapTarget(8f, 100f, 10))
        assertEquals(0, CoverFlowMath.snapTarget(1f, -100f, 10))
    }

    @Test
    fun `the decay glides exactly onto its target and hands over close to it`() {
        val start = 3f
        val v = 30f
        val target = CoverFlowMath.snapTarget(start, v, 100).toFloat()
        val tau = CoverFlowMath.decayTau(start, v, target)
        assertTrue(!tau.isNaN())
        // Asymptote = target.
        assertEquals(target, CoverFlowMath.decayPosition(start, v, tau, 100f), 1e-3f)
        val th = CoverFlowMath.decayHandoffTime(start, v, tau)
        val atHandoff = CoverFlowMath.decayPosition(start, v, tau, th)
        assertEquals(CoverFlowMath.FLING_HANDOFF, target - atHandoff, 1e-3f)
        assertEquals(v, CoverFlowMath.decayVelocity(v, tau, 0f), 1e-5f)
        assertTrue(CoverFlowMath.decayVelocity(v, tau, th) < v)
        // No decay when the target is behind or too close.
        assertTrue(CoverFlowMath.decayTau(5f, 3f, 4f).isNaN())
        assertTrue(CoverFlowMath.decayTau(5f, 3f, 5.1f).isNaN())
    }

    @Test
    fun `a short spin winds up so it always travels far`() {
        // Far enough: straight there.
        assertEquals(0f, CoverFlowMath.spinVia(0f, 40, 100), 0f)
        // Close: starts its run SPIN_MIN_TRAVEL before the target.
        val via = CoverFlowMath.spinVia(20f, 23, 100)
        assertEquals(23f - CoverFlowMath.SPIN_MIN_TRAVEL, via, 1e-5f)
        // No room on the left: from the right.
        val right = CoverFlowMath.spinVia(2f, 5, 100)
        assertEquals(5f + CoverFlowMath.SPIN_MIN_TRAVEL, right, 1e-5f)
        // A tiny library: the far end.
        val tiny = CoverFlowMath.spinVia(1f, 2, 6)
        assertTrue(tiny == 0f || tiny == 5f)
        assertTrue(abs(tiny - 2f) >= 2f)
        assertEquals(3f, CoverFlowMath.spinVia(3f, 0, 1), 0f)
    }

    @Test
    fun `the spin is a quartic ease-out that hands over to the landing spring`() {
        val from = 0f
        val to = 50f
        val duration = CoverFlowMath.spinDuration(to - from)
        assertTrue(duration in CoverFlowMath.SPIN_MIN_S..CoverFlowMath.SPIN_MAX_S)
        assertEquals(from, CoverFlowMath.spinPosition(from, to, duration, 0f), 0f)
        assertEquals(to, CoverFlowMath.spinPosition(from, to, duration, duration), 1e-4f)
        assertEquals(0f, CoverFlowMath.spinVelocity(from, to, duration, duration), 1e-4f)
        // Fastest at the start.
        assertTrue(CoverFlowMath.spinVelocity(from, to, duration, 0f) > CoverFlowMath.spinVelocity(from, to, duration, duration / 2))
        val th = CoverFlowMath.spinHandoffTime(from, to, duration)
        assertEquals(CoverFlowMath.SPIN_HANDOFF, to - CoverFlowMath.spinPosition(from, to, duration, th), 1e-3f)
        assertEquals(0f, CoverFlowMath.spinHandoffTime(0f, 0.3f, 1f), 0f)
        // Longer runs take longer, within bounds.
        assertTrue(CoverFlowMath.spinDuration(300f) >= CoverFlowMath.spinDuration(14f))
        assertEquals(CoverFlowMath.WINDUP_MAX_MS, CoverFlowMath.windupMs(1000f))
    }

    @Test
    fun `scrubber maps touches to covers and the position back`() {
        assertEquals(0, CoverFlowMath.scrubberIndex(-10f, 300f, 100))
        assertEquals(99, CoverFlowMath.scrubberIndex(400f, 300f, 100))
        assertEquals(50, CoverFlowMath.scrubberIndex(151.5f, 300f, 100))
        assertEquals(0, CoverFlowMath.scrubberIndex(100f, 300f, 1))
        assertEquals(0.5f, CoverFlowMath.scrubberFraction(49.5f, 100), 1e-5f)
        assertEquals(1f, CoverFlowMath.scrubberFraction(120f, 100), 0f)
        assertEquals(0f, CoverFlowMath.scrubberFraction(3f, 1), 0f)
    }

    @Test
    fun `sorting drops leading articles and the letter is upper case or a hash`() {
        assertEquals("beatles", CoverFlowMath.sortKey("The Beatles"))
        assertEquals("the", CoverFlowMath.sortKey("The"))
        assertEquals("moon safari", CoverFlowMath.sortKey("  Moon Safari "))
        assertEquals("B", CoverFlowMath.indexLetter("the Beatles"))
        assertEquals("#", CoverFlowMath.indexLetter("1989"))
        assertEquals("#", CoverFlowMath.indexLetter(""))
        assertEquals("É", CoverFlowMath.indexLetter("été"))
    }
}

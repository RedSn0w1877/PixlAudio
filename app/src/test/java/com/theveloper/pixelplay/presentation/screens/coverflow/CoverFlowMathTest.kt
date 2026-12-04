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
        assertEquals(0f, CoverFlowMath.zIndex(0f), 0f)
        assertTrue(CoverFlowMath.zIndex(1f) < CoverFlowMath.zIndex(0f))
        assertTrue(CoverFlowMath.zIndex(-1f) < CoverFlowMath.zIndex(0f))
    }

    @Test
    fun `stack covers face the middle - the right stack turns negative, the left positive (Compose sign)`() {
        // Compose rotationY > 0 pushes a layer's right edge away; a right-hand cover faces the middle when its
        // left edge recedes, so it turns negative. CoverFlowFacingTest checks this on rendered pixels.
        assertEquals(-CoverFlowMath.SIDE_ANGLE, CoverFlowMath.rotationY(1f), 1e-4f)
        assertEquals(CoverFlowMath.SIDE_ANGLE, CoverFlowMath.rotationY(-1f), 1e-4f)
        assertEquals(-CoverFlowMath.SIDE_ANGLE, CoverFlowMath.rotationY(3f), 1e-4f)
        assertEquals(CoverFlowMath.SIDE_ANGLE, CoverFlowMath.rotationY(-4.2f), 1e-4f)
    }

    @Test
    fun `a cover only turns within the last slot before the middle, easing in and out`() {
        assertEquals(0f, CoverFlowMath.turn(0f), 0f)
        assertEquals(0.5f, CoverFlowMath.turn(0.5f), 1e-5f)
        assertEquals(1f, CoverFlowMath.turn(1f), 0f)
        assertEquals(1f, CoverFlowMath.turn(2.5f), 0f)
        // Smoothstep: flat-ish at both ends of the slot.
        assertTrue(CoverFlowMath.turn(0.1f) < 0.05f)
        assertTrue(CoverFlowMath.turn(0.9f) > 0.95f)
        var last = -1f
        var a = 0f
        while (a <= 1.5f) {
            val t = CoverFlowMath.turn(a)
            assertTrue(t >= last)
            last = t
            a += 0.02f
        }
        // Beyond one slot every stack cover holds the same angle and depth.
        assertEquals(CoverFlowMath.rotationY(1f), CoverFlowMath.rotationY(2.6f), 1e-5f)
        assertEquals(CoverFlowMath.SIDE_SCALE, CoverFlowMath.scale(1f), 1e-4f)
        assertEquals(CoverFlowMath.SIDE_SCALE, CoverFlowMath.scale(3.7f), 1e-4f)
    }

    @Test
    fun `a wide centre gap, then tight stacks`() {
        assertEquals(CoverFlowMath.FIRST_OFFSET, CoverFlowMath.offsetX(1f), 1e-4f)
        assertEquals(CoverFlowMath.FIRST_OFFSET + 2 * CoverFlowMath.STACK_STEP, CoverFlowMath.offsetX(3f), 1e-4f)
        assertEquals(-CoverFlowMath.offsetX(2f), CoverFlowMath.offsetX(-2f), 1e-5f)
        // Side spacing 22-30 % of a cover; the centre gap at least twice that.
        assertTrue(CoverFlowMath.STACK_STEP in 0.22f..0.30f)
        assertTrue(CoverFlowMath.FIRST_OFFSET >= 2f * CoverFlowMath.STACK_STEP)
        // The first neighbour clears the middle cover (its half, plus a little).
        assertTrue(CoverFlowMath.FIRST_OFFSET > 0.5f + 0.1f)
        // Linear (an even glide) across the gap, monotonic everywhere.
        assertEquals(CoverFlowMath.FIRST_OFFSET * 0.5f, CoverFlowMath.offsetX(0.5f), 1e-5f)
        var last = -1f
        var d = 0f
        while (d <= 5f) {
            val x = CoverFlowMath.offsetX(d)
            assertTrue(x >= last)
            last = x
            d += 0.05f
        }
    }

    @Test
    fun `nearer the middle draws in front, in both stacks`() {
        assertTrue(CoverFlowMath.zIndex(1f) > CoverFlowMath.zIndex(2f))
        assertTrue(CoverFlowMath.zIndex(-1f) > CoverFlowMath.zIndex(-2f))
        assertTrue(CoverFlowMath.zIndex(-2.25f) > CoverFlowMath.zIndex(-3.25f))
        // A cover passing the middle: the one arriving goes on top at the halfway point.
        assertTrue(CoverFlowMath.zIndex(0.4f) > CoverFlowMath.zIndex(-0.6f))
        assertTrue(CoverFlowMath.zIndex(0.6f) < CoverFlowMath.zIndex(-0.4f))
    }

    @Test
    fun `the camera scales with the cover`() {
        assertEquals(2f * CoverFlowMath.cameraDistance(300f), CoverFlowMath.cameraDistance(600f), 1e-4f)
        assertEquals(CoverFlowMath.CAMERA_COVERS * 720f / 72f, CoverFlowMath.cameraDistance(720f), 1e-4f)
    }

    @Test
    fun `covers fade out at the window edge`() {
        assertEquals(1f, CoverFlowMath.alpha(4f), 0f)
        assertEquals(0.5f, CoverFlowMath.alpha(5f), 1e-5f)
        assertEquals(0f, CoverFlowMath.alpha(5.5f), 0f)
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
        assertEquals(7, CoverFlowMath.windowEnd(2, 100))
        assertEquals(9, CoverFlowMath.windowEnd(8, 10))
        // At most 11 composed.
        assertEquals(11, CoverFlowMath.windowEnd(50, 100) - CoverFlowMath.windowStart(50) + 1)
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

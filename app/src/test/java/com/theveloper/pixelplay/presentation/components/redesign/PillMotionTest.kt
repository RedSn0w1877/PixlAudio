package com.theveloper.pixelplay.presentation.components.redesign

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class PillMotionTest {

    private val lefts = floatArrayOf(4f, 104f, 254f)
    private val widths = floatArrayOf(100f, 150f, 80f)
    private val out = FloatArray(2)

    @Test
    fun `pill sits on a tab at whole positions and blends between them`() {
        PillMotion.interpolateSlot(1f, lefts, widths, 3, out)
        assertEquals(104f, out[0], 1e-4f)
        assertEquals(150f, out[1], 1e-4f)
        PillMotion.interpolateSlot(0.5f, lefts, widths, 3, out)
        assertEquals(54f, out[0], 1e-4f)
        assertEquals(125f, out[1], 1e-4f)
        // Clamped outside the row.
        PillMotion.interpolateSlot(7f, lefts, widths, 3, out)
        assertEquals(254f, out[0], 1e-4f)
        PillMotion.interpolateSlot(-1f, lefts, widths, 3, out)
        assertEquals(4f, out[0], 1e-4f)
    }

    @Test
    fun `right to left slots interpolate the same way`() {
        val rtlLefts = floatArrayOf(300f, 150f, 0f)
        val w = floatArrayOf(100f, 100f, 100f)
        PillMotion.interpolateSlot(1.5f, rtlLefts, w, 3, out)
        assertEquals(75f, out[0], 1e-4f)
    }

    @Test
    fun `stretch grows with speed and caps`() {
        assertEquals(0f, PillMotion.stretchFraction(0f), 1e-6f)
        val slow = PillMotion.stretchFraction(300f)
        val fast = PillMotion.stretchFraction(1800f)
        assertTrue(slow > 0f && slow < fast)
        assertEquals(PillMotion.STRETCH_MAX, PillMotion.stretchFraction(10_000f), 1e-6f)
        assertEquals(PillMotion.stretchFraction(-900f), PillMotion.stretchFraction(900f), 1e-6f)
    }

    @Test
    fun `stretch widens and flattens, squash flattens more`() {
        val s = PillMotion.STRETCH_MAX
        assertEquals(1f + s, PillMotion.widthScale(s, 0f), 1e-6f)
        assertEquals(1f - s * PillMotion.HEIGHT_PER_STRETCH, PillMotion.heightScale(s, 0f), 1e-6f)
        assertTrue(PillMotion.heightScale(0f, 0.1f) < 1f)
        assertTrue(PillMotion.widthScale(0f, 0.1f) > 1f)
        assertEquals(1f, PillMotion.heightScale(0f, 0f), 1e-6f)
    }

    @Test
    fun `slow release goes to the nearest tab`() {
        assertEquals(2, PillMotion.snapTarget(2.4f, 0f, 5))
        assertEquals(3, PillMotion.snapTarget(2.6f, 1f, 5))
        assertEquals(2, PillMotion.snapTarget(2.4f, -2f, 5))
    }

    @Test
    fun `fling goes one tab in its direction`() {
        assertEquals(3, PillMotion.snapTarget(2.0f, 6f, 5))
        assertEquals(3, PillMotion.snapTarget(2.9f, 6f, 5))
        assertEquals(3, PillMotion.snapTarget(2.1f, 6f, 5))
        assertEquals(1, PillMotion.snapTarget(2.0f, -6f, 5))
        assertEquals(2, PillMotion.snapTarget(2.9f, -6f, 5))
        // Clamped at the ends.
        assertEquals(4, PillMotion.snapTarget(4f, 20f, 5))
        assertEquals(0, PillMotion.snapTarget(0f, -20f, 5))
        assertEquals(0, PillMotion.snapTarget(0.3f, 9f, 1))
    }

    @Test
    fun `finger x maps to a fractional tab in both directions`() {
        val ltr = floatArrayOf(50f, 150f, 250f)
        assertEquals(0f, PillMotion.indexAtX(10f, ltr, 3), 1e-5f)
        assertEquals(0.5f, PillMotion.indexAtX(100f, ltr, 3), 1e-5f)
        assertEquals(1.75f, PillMotion.indexAtX(225f, ltr, 3), 1e-5f)
        assertEquals(2f, PillMotion.indexAtX(900f, ltr, 3), 1e-5f)
        val rtl = floatArrayOf(250f, 150f, 50f)
        assertEquals(0.5f, PillMotion.indexAtX(200f, rtl, 3), 1e-5f)
        assertEquals(2f, PillMotion.indexAtX(0f, rtl, 3), 1e-5f)
        assertEquals(0f, PillMotion.indexAtX(400f, rtl, 3), 1e-5f)
    }

    @Test
    fun `coverage is one on the tab and fades to zero a tab away`() {
        assertEquals(1f, PillMotion.coverage(2f, 2), 1e-6f)
        assertEquals(0.5f, PillMotion.coverage(2.5f, 2), 1e-6f)
        assertEquals(0f, PillMotion.coverage(3.5f, 2), 1e-6f)
    }

    @Test
    fun `arrival is the crossing of the landing tab`() {
        assertTrue(PillMotion.arrived(1.8f, 2.05f, 2))
        assertTrue(PillMotion.arrived(2.3f, 1.95f, 2))
        assertFalse(PillMotion.arrived(1.2f, 1.5f, 2))
        assertTrue(PillMotion.arrived(1.99f, 1.999f, 2))
    }

    @Test
    fun `squash kick grows with arrival speed and caps`() {
        assertEquals(0f, PillMotion.arrivalSquashKick(0f), 1e-6f)
        assertTrue(PillMotion.arrivalSquashKick(500f) < PillMotion.arrivalSquashKick(1000f))
        assertEquals(PillMotion.SQUASH_KICK_MAX, PillMotion.arrivalSquashKick(1e6f), 1e-6f)
    }

    @Test
    fun `follower settles on its target with a small overshoot`() {
        val f = SpringFollower()
        f.snapTo(0f)
        var maxPos = 0f
        var t = 0f
        while (t < 1f) {
            f.step(1f, 1f / 120f)
            maxPos = maxOf(maxPos, f.position)
            t += 1f / 120f
        }
        assertTrue(f.isSettled(1f), "settled after 1 s, at ${f.position}")
        assertTrue(maxPos > 1f, "overshoots a touch")
        assertTrue(maxPos < 1.08f, "but only a touch: $maxPos")
    }

    @Test
    fun `follower is frame rate independent and survives a dropped frame`() {
        val a = SpringFollower().apply { snapTo(0f) }
        val b = SpringFollower().apply { snapTo(0f) }
        repeat(12) { a.step(3f, 1f / 120f) }
        repeat(6) { b.step(3f, 1f / 60f) }
        assertTrue(abs(a.position - b.position) < 0.01f)
        val c = SpringFollower().apply { snapTo(0f) }
        c.step(3f, 2f) // a 2 s hitch is capped, so it cannot explode
        assertTrue(c.position in -1f..4f)
    }
}

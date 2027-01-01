package com.theveloper.pixelplay.presentation.components.newlook.window

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The way of a window, frame by frame: it can be turned round anywhere, and it comes to an end. */
class WindowMotionTest {
    private val frame = 1f / 120f

    /** Frames until it stands still. */
    private fun WindowMotion.settle(): Int {
        var frames = 1
        while (advance(frame)) check(++frames < 1_000)
        return frames
    }

    @Test
    fun `it opens, arrives and needs no more frames`() {
        for (kind in WindowKind.entries) {
            val motion = WindowMotion(kind)
            motion.turn(opens = true, fades = false)
            val frames = motion.settle()
            assertTrue("$kind takes $frames frames", frames in 50..140)
            assertEquals(1f, motion.wide, 0f)
            assertEquals(1f, motion.high, 0f)
            assertEquals(1f, motion.page, 0f)
            assertEquals(0f, motion.face, 0f)
            assertTrue(motion.fills)
            assertFalse(motion.advance(frame))
        }
    }

    @Test
    fun `the button's words are gone in a tenth of a second and the page is there after a fifth`() {
        val motion = WindowMotion(WindowKind.PAGE)
        motion.turn(opens = true, fades = false)
        repeat(14) { motion.advance(frame) }
        assertEquals(0f, motion.face, 0.001f)
        assertTrue(motion.page in 0.3f..0.8f)
        repeat(11) { motion.advance(frame) }
        assertEquals(1f, motion.page, 0.001f)
        assertFalse(motion.fills)
    }

    @Test
    fun `turned round on its way it goes on from where it is`() {
        for (kind in WindowKind.entries) for (turnAt in listOf(3, 10, 20, 35)) {
            val motion = WindowMotion(kind)
            motion.turn(opens = true, fades = false)
            var before = FloatArray(5)
            fun now() = floatArrayOf(motion.wide, motion.high, motion.page, motion.face, motion.square)
            var longest = 0f
            repeat(turnAt) {
                motion.advance(frame)
                before = now()
            }
            motion.turn(opens = false, fades = false)
            for ((then, now) in before.zip(now())) assertEquals("$kind at $turnAt", then, now, 0.0001f)
            motion.advance(frame)
            for ((then, now) in before.zip(now())) longest = maxOf(longest, abs(then - now))
            assertTrue("$kind at $turnAt jumps by $longest", longest < 0.12f)
            motion.settle()
            assertEquals(0f, motion.wide, 0f)
            assertEquals(1f, motion.face, 0f)
            assertEquals(0f, motion.page, 0f)
        }
    }

    @Test
    fun `and back again, as often as one likes`() {
        val motion = WindowMotion(WindowKind.CARD)
        var opens = true
        repeat(9) {
            motion.turn(opens, fades = false)
            repeat(7) { motion.advance(frame) }
            opens = !opens
            assertTrue(motion.wide in -0.2f..1.2f)
        }
        motion.turn(opens = true, fades = false)
        motion.settle()
        assertEquals(1f, motion.high, 0f)
    }

    @Test
    fun `without a button or without animations it fades in a fifth of a second`() {
        val motion = WindowMotion(WindowKind.PAGE)
        motion.turn(opens = true, fades = true)
        assertEquals(0f, motion.alpha, 0f)
        assertEquals(1f, motion.wide, 0f)
        assertEquals(1f, motion.page, 0f)
        // What lies behind it stays as it is.
        assertEquals(0f, motion.part, 0f)
        assertEquals(24f, motion.settle().toFloat(), 1f)
        assertTrue(motion.fills)
        motion.turn(opens = false, fades = true)
        repeat(12) { motion.advance(frame) }
        assertEquals(0.5f, motion.alpha, 0.05f)
        assertEquals(1f, motion.wide, 0f)
        // Opened again half way, it comes back the same way.
        motion.turn(opens = true, fades = false)
        assertEquals(0.5f, motion.alpha, 0.05f)
        motion.settle()
        assertTrue(motion.fills)
    }

    @Test
    fun `a page that was opened from its button can fade away too`() {
        val motion = WindowMotion(WindowKind.CARD)
        motion.turn(opens = true, fades = false)
        motion.settle()
        motion.turn(opens = false, fades = true)
        motion.settle()
        assertEquals(0f, motion.alpha, 0f)
        motion.rest()
        motion.turn(opens = true, fades = false)
        assertEquals(1f, motion.alpha, 0f)
        assertEquals(0f, motion.wide, 0f)
    }

    @Test
    fun `a back gesture that is given up lets the page come back`() {
        val motion = WindowMotion(WindowKind.PAGE).apply { stand() }
        assertTrue(motion.fills)
        motion.follow(0.6f, side = -1f)
        assertFalse(motion.fills)
        assertEquals(1f, motion.part, 0f)
        // Holding still takes no frames.
        assertFalse(motion.advance(frame))
        assertEquals(0.6f, motion.back, 0f)
        motion.letGo()
        motion.settle()
        assertEquals(0f, motion.back, 0f)
        assertTrue(motion.fills)
    }

    @Test
    fun `a back gesture that is meant goes on into the button without a jump`() {
        val motion = WindowMotion(WindowKind.PAGE).apply { stand() }
        motion.follow(0.8f, side = 1f)
        motion.turn(opens = false, fades = false)
        assertEquals(0.8f, motion.back, 0f)
        motion.advance(frame)
        assertTrue(motion.back in 0.75f..0.8f)
        assertTrue(motion.wide > 0.95f)
        motion.settle()
        assertEquals(0f, motion.back, 0f)
    }

    @Test
    fun `a sheet follows the finger down, and not up`() {
        val motion = WindowMotion(WindowKind.SHEET).apply { stand() }
        motion.pull(-40f)
        assertEquals(0f, motion.pulled, 0f)
        motion.pull(120f)
        motion.pull(-20f)
        assertEquals(100f, motion.pulled, 0f)
        motion.letGo()
        motion.settle()
        assertEquals(0f, motion.pulled, 0f)
    }

    @Test
    fun `a late frame moves on by a short step`() {
        val motion = WindowMotion(WindowKind.PAGE)
        motion.turn(opens = true, fades = false)
        motion.advance(0.5f)
        assertTrue("${motion.wide}", motion.wide < 0.3f)
    }
}

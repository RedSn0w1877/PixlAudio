package com.theveloper.pixelplay.presentation.components.player.newlook

import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.Change
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.Cover
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.CoverTrack
import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The grounds are plain numbers here: 0 is one colour, 1 another. */
class FadeTrackTest {

    private val frame = 1f / 60f

    /** What the eye gets, painted as PassingGroundFill does it: one over the other. */
    private fun FadeTrack<Float>.seen(): Float {
        val from = stops.indexOfLast { alpha(it.step) >= 1f }.coerceAtLeast(0)
        var color = Float.NaN
        for (i in from until stops.size) {
            val alpha = alpha(stops[i].step)
            if (alpha <= 0f) continue
            color = if (i == from) stops[i].value else color + (stops[i].value - color) * alpha
        }
        return color
    }

    private fun FadeTrack<Float>.mixed(): Float = between { a, b, share -> a + (b - a) * share }

    @Test
    fun `two quick skips never jump, on to a third song or back to the first`() {
        for (change in listOf(Change.ROLL, Change.FADE)) for (third in listOf(0f, 0.5f, 2f)) for (gap in 0..45) {
            val track = FadeTrack(0f)
            track.show(1f, change)
            repeat(gap) { track.advance(frame) }
            val before = track.seen()
            track.show(third, change)
            assertEquals(before, track.seen(), 1e-5f, "$change to $third after $gap frames")
            var last = before
            var frames = 0
            while (track.advance(frame)) {
                val now = track.seen()
                // The fastest a fade ever gets: a whole song in 200 ms, and two songs at once.
                assertTrue(abs(now - last) <= 0.17f, "$change to $third after $gap frames: $last to $now")
                last = now
                assertTrue(frames++ < 120, "never ends")
            }
            assertEquals(third, track.seen())
            assertTrue(abs(third - last) <= 0.17f, "at the end")
        }
    }

    @Test
    fun `text and buttons get exactly the mixture the ground has`() {
        val track = FadeTrack(0f)
        for (next in listOf(1f, 3f, 0.2f)) {
            track.show(next, Change.ROLL)
            repeat(9) {
                track.advance(frame)
                assertEquals(track.seen(), track.mixed(), 1e-5f)
            }
        }
        while (track.advance(frame)) assertEquals(track.seen(), track.mixed(), 1e-5f)
        assertEquals(0.2f, track.mixed())
    }

    /** The finding: at .37 / .78 / .94 of the buttons' way the cover had .16 / .46 / .69 of its own. */
    @Test
    fun `it keeps pace with the cover in every frame`() {
        val cover = CoverTrack(Cover("a", null, "a"))
        val buttons = FadeTrack("a")
        for ((id, frames) in listOf("b" to 8, "c" to 5, "d" to 200)) {
            cover.show(Cover(id, null, id), 1, Change.ROLL)
            buttons.show(id, Change.ROLL)
            repeat(frames) {
                assertEquals(cover.advance(frame), buttons.advance(frame))
                assertEquals(cover.position, buttons.position, 1e-6f)
            }
        }
        assertEquals("d", buttons.current)
    }

    @Test
    fun `hammering keeps few of them and ends at the last one`() {
        val track = FadeTrack(0f)
        for (i in 1..30) {
            val before = track.seen()
            track.show(i.toFloat(), Change.ROLL)
            assertEquals(before, track.seen(), 1e-5f)
            track.advance(frame)
            assertTrue(track.stops.size <= 4, "${track.stops.size}")
        }
        while (track.advance(frame)) assertFalse(track.seen().isNaN())
        assertEquals(30f, track.seen())
        assertEquals(1, track.stops.size)
    }

    @Test
    fun `closed - it is simply there, also in the middle of a fade`() {
        val track = FadeTrack(0f)
        track.show(1f, Change.ROLL)
        repeat(5) { track.advance(frame) }
        track.show(2f, Change.CUT)
        assertEquals(2f, track.seen())
        assertFalse(track.advance(frame))
    }

    @Test
    fun `remove animations - 200 ms, also for the second of two`() {
        val track = FadeTrack(0f)
        track.show(1f, Change.FADE)
        repeat(5) { assertTrue(track.advance(0.02f)) }
        track.show(2f, Change.FADE)
        repeat(9) { assertTrue(track.advance(0.02f)) }
        assertFalse(track.advance(0.021f))
        assertEquals(2f, track.seen())
    }
}

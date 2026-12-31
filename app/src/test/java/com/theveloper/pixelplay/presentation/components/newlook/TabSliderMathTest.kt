package com.theveloper.pixelplay.presentation.components.newlook

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The slider against the approved drawing (`mockups/library_calm.py`): 358 wide, six tabs, 48 and 110. */
class TabSliderMathTest {

    private fun approved(wish: Float = 100f) = SliderPlaces.fit(room = 350f, inset = 4f, count = 6, wish = wish, leastWide = 110f, leastNarrow = 44f)

    @Test
    fun `six tabs stand as drawn`() {
        val places = approved()
        assertEquals(48f, places.narrow, 0.001f)
        assertEquals(110f, places.wide, 0.001f)
        // The third one is chosen.
        assertEquals(listOf(4f, 52f, 100f, 210f, 258f, 306f), (0 until 6).map { places.start(it, 2f) })
        assertEquals(100f, places.pillStart(2f), 0.001f)
        assertEquals(210f, places.pillEnd(2f), 0.001f)
    }

    @Test
    fun `the row is as long as its track all the way`() {
        for (places in listOf(approved(), approved(wish = 126f), SliderPlaces.fit(320f, 4f, 5, 158f, 110f, 44f))) {
            for (step in 0..100) {
                val at = step / 100f * (places.count - 1)
                var x = 4f
                for (i in 0 until places.count) {
                    assertEquals("tab $i at $at", x, places.start(i, at), 0.01f)
                    x += places.width(i, at)
                }
                assertEquals(4f + places.narrow * (places.count - 1) + places.wide, x, 0.01f)
            }
        }
    }

    @Test
    fun `longer names take their room from the icons, but not all of it`() {
        assertEquals(126f, approved(wish = 126f).wide, 0.001f)
        val greedy = approved(wish = 300f)
        assertEquals(44f, greedy.narrow, 0.001f)
        assertEquals(130f, greedy.wide, 0.001f)
        // Too many tabs for the least width: they share what there is.
        val tight = SliderPlaces.fit(240f, 4f, 6, 300f, 110f, 44f)
        assertEquals(240f, tight.narrow * 5 + tight.wide, 0.01f)
        assertTrue(tight.wide >= tight.narrow)
        assertEquals(350f, SliderPlaces.fit(350f, 4f, 1, 100f, 110f, 44f).wide, 0.001f)
    }

    private fun travel(pill: SliderPill, goal: Float, held: Boolean = false, seconds: Float = 2f, frame: Float = 1f / 120f, seen: (SliderPill) -> Unit = {}): Float {
        var time = 0f
        while (time < seconds) {
            time += frame
            val moves = pill.step(goal, frame, held)
            seen(pill)
            if (!moves) return time
        }
        return time
    }

    @Test
    fun `the end in front runs ahead, both ways`() {
        for ((from, to) in listOf(0f to 3f, 3f to 1f)) {
            val pill = SliderPill(from)
            var longest = 0f
            val time = travel(pill, to) { longest = maxOf(longest, abs(it.end - it.start)) }
            // It stretches over most of a tab, and is itself again on arrival.
            assertTrue("$longest", longest in 0.5f..1.6f)
            assertEquals(to, pill.start, 0f)
            assertEquals(to, pill.end, 0f)
            assertTrue("$time", time in 0.3f..0.9f)
        }
        val right = SliderPill(0f)
        repeat(8) { right.step(3f, 1f / 120f, held = false) }
        assertTrue(right.end > right.start)
        val left = SliderPill(3f)
        repeat(8) { left.step(0f, 1f / 120f, held = false) }
        assertTrue(left.start < left.end)
    }

    /** Start and end of the pill, some moments after the tap at 0.7 s of the approved film (`mockups/library_calm.py`, SIM). */
    @Test
    fun `it moves as in the approved film`() {
        val film = mapOf(48 to (0.200f to 0.446f), 96 to (0.515f to 0.848f), 160 to (0.823f to 1.003f), 240 to (0.981f to 1.007f), 400 to (1.001f to 0.999f))
        val pill = SliderPill(0f)
        for (ms in 8..400 step 8) {
            pill.step(1f, 0.008f, held = false)
            val (start, end) = film[ms] ?: continue
            assertEquals("start after $ms ms", start, pill.start, 0.025f)
            assertEquals("end after $ms ms", end, pill.end, 0.025f)
        }
    }

    @Test
    fun `it swings only a hair over`() {
        val pill = SliderPill(0f)
        var furthest = 0f
        travel(pill, 2f) { furthest = maxOf(furthest, it.end, it.start) }
        assertTrue("$furthest", furthest < 2.06f)
        // And the drawing cuts even that at the ends of the track.
        val places = approved()
        assertEquals(places.pillEnd(5.04f), places.pillEnd(5.3f), 0f)
        assertEquals(places.pillStart(-0.04f), places.pillStart(-1f), 0f)
    }

    @Test
    fun `under a finger both ends keep up with it`() {
        val pill = SliderPill(0f)
        var at = 0f
        repeat(120) {
            at = (at + 0.02f).coerceAtMost(2f)
            pill.step(at, 1f / 120f, held = true)
            assertEquals(pill.start, pill.end, 0f)
            assertTrue(abs(pill.start - at) < 0.14f)
        }
    }

    @Test
    fun `the same way at 60 and at 120 frames`() {
        fun at(frame: Float): Pair<Float, Float> = SliderPill(0f).let { pill ->
            repeat((0.1f / frame).toInt()) { pill.step(3f, frame, held = false) }
            pill.start to pill.end
        }
        val slow = at(1f / 60f)
        val fast = at(1f / 120f)
        assertEquals(slow.first, fast.first, 0.03f)
        assertEquals(slow.second, fast.second, 0.03f)
    }

    @Test
    fun `it sleeps when it has arrived`() {
        val pill = SliderPill(1f)
        assertFalse(pill.step(1f, 1f / 60f, held = false))
    }
}

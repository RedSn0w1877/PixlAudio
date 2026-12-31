package com.theveloper.pixelplay.presentation.components.newlook.icons

import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IconMathTest {

    @Test
    fun `a spring starts at rest and ends at one`() {
        for ((damping, stiffness) in listOf(0.62f to 230f, 0.86f to 42f, 0.72f to 420f, 0.5f to 380f, 1f to 170f)) {
            assertEquals(0f, IconMath.spring(-1f, damping, stiffness))
            assertEquals(0f, IconMath.spring(0f, damping, stiffness))
            assertTrue(IconMath.spring(0.001f, damping, stiffness) < 0.001f, "no jump at the start")
            assertEquals(1f, IconMath.spring(3f, damping, stiffness), 0.001f)
            assertEquals(1f, IconMath.spring(Float.MAX_VALUE, damping, stiffness))
        }
        // The one of the drawing: 1 - e^(-9.4 t) (cos 11.9 t + ..), a little past the end.
        assertTrue((0..100).maxOf { IconMath.spring(it / 100f, 0.62f, 230f) } in 1.05f..1.12f)
    }

    @Test
    fun `a wobble begins and ends at nothing`() {
        assertEquals(0f, IconMath.wobble(-0.2f, 30f, 4.2f, 10f))
        assertEquals(0f, IconMath.wobble(0f, 30f, 4.2f, 10f))
        assertEquals(0f, IconMath.wobble(2f, 30f, 4.2f, 10f), 0.01f)
        assertTrue((0..100).maxOf { IconMath.wobble(it / 100f, 30f, 4.2f, 10f) } > 14f)
    }

    // ---- What an icon turned into

    private fun IconTurns.heart(now: Float) = share(ON, now, { u, _ -> IconMath.ease(u / 0.2f) }, { IconMath.ease(it / 0.2f) })

    @Test
    fun `a heart fills, and empties from where it is`() {
        val turns = IconTurns(OFF)
        assertEquals(0f, turns.heart(0f))
        turns.add(ON, 1f)
        assertEquals(ON, turns.current)
        assertEquals(0f, turns.heart(1f))
        assertEquals(0.5f, turns.heart(1.1f), 1e-4f)
        // Tapped again half way.
        turns.add(OFF, 1.1f)
        assertEquals(0.5f, turns.heart(1.1f), 1e-4f)
        assertTrue(turns.heart(1.12f) > 0.5f, "it still has its speed")
        assertEquals(0f, turns.heart(1.4f), 1e-4f)
    }

    @Test
    fun `however often it turns, it shows what is there in the end`() {
        val turns = IconTurns(OFF)
        for (i in 1..25) {
            turns.add(if (i % 2 == 1) ON else OFF, i * 0.05f)
            assertTrue(turns.heart(i * 0.05f + 0.01f) in -0.05f..1.05f)
        }
        assertEquals(1f, turns.heart(5f), 1e-4f)
        turns.rest(OFF)
        assertEquals(0f, turns.heart(5f), 1e-4f)
    }

    @Test
    fun `old taps give way to new ones`() {
        val taps = IconTaps()
        for (i in 0 until 20) taps.add(i.toFloat())
        assertEquals(8, taps.count)
        assertEquals(19f, taps[7])
        assertTrue((1 until taps.count).all { abs(taps[it] - taps[it - 1] - 1f) < 1e-4f })
    }

    private companion object {
        const val OFF = 1
        const val ON = 2
    }
}

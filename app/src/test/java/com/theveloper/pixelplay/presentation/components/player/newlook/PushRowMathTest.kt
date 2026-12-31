package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

class PushRowMathTest {

    private val rest = FloatArray(3).also { PushRowMath.transportWidths(326f, 48f, it) }

    private fun widths(previous: Float = 0f, play: Float = 0f, next: Float = 0f): FloatArray =
        FloatArray(3).also { out ->
            PushRowMath.pushed(rest, floatArrayOf(previous, play, next), out) { PushRowMath.transportPush(it) }
        }

    private fun assertWidths(previous: Float, play: Float, next: Float, actual: FloatArray) {
        assertEquals(previous, actual[0], 0.01f)
        assertEquals(play, actual[1], 0.01f)
        assertEquals(next, actual[2], 0.01f)
    }

    @Test
    fun `at rest the row is the approved 80, 166, 80`() {
        assertWidths(80f, 166f, 80f, rest)
        assertWidths(80f, 166f, 80f, widths())
    }

    @Test
    fun `pressed play grows 15 percent and takes half from each side`() {
        assertWidths(80f - 12.45f, 166f + 24.9f, 80f - 12.45f, widths(play = 1f))
    }

    @Test
    fun `a pressed skip grows 27 percent, all from play, and the other skip stays`() {
        assertWidths(80f + 21.6f, 166f - 21.6f, 80f, widths(previous = 1f))
        assertWidths(80f, 166f - 21.6f, 80f + 21.6f, widths(next = 1f))
    }

    @Test
    fun `the sum never changes, with several fingers and past both ends of the spring`() {
        val amounts = listOf(-0.1f, 0f, 0.3f, 1f, 1.1f)
        for (a in amounts) for (b in amounts) for (c in amounts) {
            val w = widths(a, b, c)
            assertEquals(326f, w.sum(), 0.01f, "$a $b $c")
            assertTrue(w.all { it >= 48f }, "$a $b $c: ${w.toList()}")
        }
    }

    @Test
    fun `other row lengths - two buttons share, a single one has nobody to push`() {
        val two = FloatArray(2)
        PushRowMath.pushed(floatArrayOf(100f, 60f), floatArrayOf(1f, 0f), two) { 0.2f }
        assertEquals(120f, two[0], 0.001f)
        assertEquals(40f, two[1], 0.001f)
        val one = FloatArray(1)
        PushRowMath.pushed(floatArrayOf(100f), floatArrayOf(1f), one) { 0.2f }
        assertEquals(100f, one[0], 0.001f)
    }

    @Test
    fun `whole-pixel edges start at 0, never step back and end exactly at the row's end`() {
        val edges = IntArray(4)
        for (total in listOf(0, 1, 326, 855, 1141, 2283)) {
            val at = FloatArray(3).also { PushRowMath.transportWidths(total.toFloat(), 0f, it) }
            val out = FloatArray(3)
            for (step in -2..22) {
                PushRowMath.pushed(at, floatArrayOf(0f, step / 20f, 0f), out) { PushRowMath.transportPush(it) }
                PushRowMath.edges(out, total, edges)
                assertEquals(0, edges.first())
                assertEquals(total, edges.last())
                assertTrue(edges.toList().zipWithNext().all { (a, b) -> b >= a }, "$total $step ${edges.toList()}")
            }
        }
    }

    @Test
    fun `a narrow row keeps the skips at 48 and shares evenly when even that does not fit`() {
        val out = FloatArray(3)
        PushRowMath.transportWidths(180f, 48f, out)
        assertWidths(48f, 84f, 48f, out)
        PushRowMath.transportWidths(120f, 48f, out)
        assertWidths(40f, 40f, 40f, out)
    }

    @Test
    fun `corners - skips and paused play are pills, playing 28, pressed 16`() {
        assertEquals(48f, PushRowMath.skipCorner(96f, 0f), 0.001f)
        assertEquals(16f, PushRowMath.skipCorner(96f, 1f), 0.001f)
        assertEquals(48f, PushRowMath.playCorner(96f, playing = 0f, pressed = 0f), 0.001f)
        assertEquals(28f, PushRowMath.playCorner(96f, playing = 1f, pressed = 0f), 0.001f)
        assertEquals(16f, PushRowMath.playCorner(96f, playing = 0f, pressed = 1f), 0.001f)
        assertEquals(16f, PushRowMath.playCorner(96f, playing = 1f, pressed = 1f), 0.001f)
        // The spring's way back past 0 must not open the corner further than its rest.
        assertEquals(28f, PushRowMath.playCorner(96f, playing = 1f, pressed = -0.1f), 0.001f)
    }

    @Test
    fun `in a low row playing still looks different from paused`() {
        assertEquals(32f, PushRowMath.playCorner(64f, playing = 0f, pressed = 0f), 0.001f)
        assertEquals(18.667f, PushRowMath.playCorner(64f, playing = 1f, pressed = 0f), 0.001f)
    }

    @Test
    fun `the kick spring draws 9 e^(-9t) sin(27t)`() {
        val kick = TargetBasedAnimation(
            animationSpec = spring(PushRowMath.KICK_DAMPING, PushRowMath.KICK_STIFFNESS, visibilityThreshold = 0.001f),
            typeConverter = Float.VectorConverter,
            initialValue = 0f,
            targetValue = 0f,
            initialVelocity = PushRowMath.KICK_VELOCITY,
        )
        var peak = 0f
        for (ms in 0..600 step 10) {
            val t = ms / 1000f
            val expected = 9f * exp(-9f * t) * sin(27f * t)
            val actual = kick.getValueFromNanos(ms * 1_000_000L)
            assertEquals(expected, actual, 0.02f, "at $ms ms")
            peak = maxOf(peak, abs(actual))
        }
        assertTrue(peak in 5f..6f, "peak $peak")
    }

    @Test
    fun `the pill hugs its word, then tightens, then drops the icon, then cuts the word`() {
        fun fit(max: Int, word: Int) = PushRowMath.fitPill(max, word, icon = 30, side = 24, tightSide = 12)
        // "Lyrics" as drawn in the mockup: 122 wide.
        assertEquals(PushRowMath.PillFit(122, 44, true), fit(max = 144, word = 44))
        assertEquals(PushRowMath.PillFit(122, 44, true), fit(max = Int.MAX_VALUE, word = 44))
        assertEquals(PushRowMath.PillFit(144, 88, true), fit(max = 144, word = 88))
        assertEquals(PushRowMath.PillFit(116, 88, false), fit(max = 116, word = 88))
        val cut = fit(max = 116, word = 200)
        assertEquals(116, cut.width)
        assertEquals(92, cut.word)
        assertFalse(cut.showIcon)
        assertEquals(0, fit(max = 10, word = 44).word)
    }

    @Test
    fun `the group of three gives way to a long word but keeps 48 wide buttons`() {
        fun group(room: Int, pill: Int) = PushRowMath.groupWidth(room, pill, gap = 8, wanted = 190, least = 148)
        assertEquals(190, group(room = 342, pill = 122))
        assertEquals(168, group(room = 342, pill = 166))
        assertEquals(148, group(room = 342, pill = 260))
        assertEquals(148, group(room = 272, pill = 122))
        // Less room than the group's least: it never gets wider than the row.
        assertEquals(100, group(room = 100, pill = 122))
    }
}

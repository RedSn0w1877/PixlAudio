package com.theveloper.pixelplay.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitPillMathTest {

    private val total = 1000
    private val gap = 30
    private val small = 200

    @Test
    fun bigPill_takesWhatSmallAndGapLeave() {
        assertEquals(770, SplitPillMath.bigPillWidth(total, gap, small))
        // Never narrower than the small pill, even on an absurdly narrow window.
        assertEquals(200, SplitPillMath.bigPillWidth(300, gap, small))
    }

    @Test
    fun leftPill_isBigAtRestAndSmallOnSearch() {
        assertEquals(770, SplitPillMath.leftPillWidth(total, gap, small, 0f))
        assertEquals(200, SplitPillMath.leftPillWidth(total, gap, small, 1f))
        assertEquals(485, SplitPillMath.leftPillWidth(total, gap, small, 0.5f))
    }

    @Test
    fun pills_alwaysFillTheRowExactly() {
        for (step in 0..20) {
            val p = step / 20f
            val left = SplitPillMath.leftPillWidth(total, gap, small, p)
            val right = SplitPillMath.rightPillWidth(total, gap, left)
            assertEquals(total, left + gap + right)
        }
    }

    @Test
    fun springOvershoot_neverCrushesEitherPill() {
        val minSmall = (small * 0.8f).toInt()
        val overshootPast = SplitPillMath.leftPillWidth(total, gap, small, 1.6f)
        assertEquals(minSmall, overshootPast)
        val overshootBack = SplitPillMath.leftPillWidth(total, gap, small, -0.6f)
        assertEquals(total - gap - minSmall, overshootBack)
        assertTrue(SplitPillMath.rightPillWidth(total, gap, overshootBack) >= minSmall)
    }

    @Test
    fun crossfade_handsOverWithoutAGap() {
        assertEquals(1f, SplitPillMath.fadeOut(0f), 0f)
        assertEquals(0f, SplitPillMath.fadeOut(0.45f), 0f)
        assertEquals(0f, SplitPillMath.fadeIn(0.35f), 0f)
        assertEquals(1f, SplitPillMath.fadeIn(1f), 0f)
        // Overshoot beyond 1 or below 0 stays a valid alpha.
        assertEquals(1f, SplitPillMath.fadeIn(1.2f), 0f)
        assertEquals(1f, SplitPillMath.fadeOut(-0.2f), 0f)
    }

    @Test
    fun imeLift_putsThePillAboveTheKeyboard() {
        assertEquals(0f, SplitPillMath.imeLift(0f, 100f, 20f), 0f)
        // Keyboard shorter than where the pill already sits: nothing to do.
        assertEquals(0f, SplitPillMath.imeLift(60f, 100f, 20f), 0f)
        assertEquals(820f, SplitPillMath.imeLift(900f, 100f, 20f), 0f)
    }

    @Test
    fun cornerRadius_isCappedAtAFullPill() {
        assertEquals(32f, SplitPillMath.pillCornerRadius(32f, 68f), 0f)
        assertEquals(34f, SplitPillMath.pillCornerRadius(60f, 68f), 0f)
        assertEquals(0f, SplitPillMath.pillCornerRadius(-4f, 68f), 0f)
    }
}

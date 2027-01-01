package com.theveloper.pixelplay.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Test

class SplitPillMathTest {

    @Test
    fun cornerRadius_isCappedAtAFullPill() {
        assertEquals(32f, SplitPillMath.pillCornerRadius(32f, 68f), 0f)
        assertEquals(34f, SplitPillMath.pillCornerRadius(60f, 68f), 0f)
        assertEquals(0f, SplitPillMath.pillCornerRadius(-4f, 68f), 0f)
    }
}

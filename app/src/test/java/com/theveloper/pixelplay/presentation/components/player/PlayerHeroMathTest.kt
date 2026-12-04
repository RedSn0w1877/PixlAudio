package com.theveloper.pixelplay.presentation.components.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerHeroMathTest {

    @Test
    fun dragIsRubberBandedAndCapped() {
        assertEquals(30f, PlayerHeroMath.dragOffset(90f, 1000f), 0.0001f)
        assertEquals(-250f, PlayerHeroMath.dragOffset(-5000f, 1000f), 0.0001f)
        assertEquals(0f, PlayerHeroMath.dragOffset(100f, 0f), 0f)
    }
}

package com.theveloper.pixelplay.presentation.components.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayerCoverLayoutTest {

    @Test
    fun `the card fills the width minus the gutters and is centred in the free space`() {
        // 1080 px wide, free space from 300 (under the top bar) to 1500 (the title).
        val p = PlayerCoverLayout.place(width = 1080, top = 300, bottom = 1500, gutterPx = 66, minGapPx = 44)
        assertEquals(1080 - 2 * 66, p.size)
        assertEquals(66, p.x)
        val above = p.y - 300
        val below = 1500 - (p.y + p.size)
        assertTrue(kotlin.math.abs(above - below) <= 1, "above $above, below $below")
    }

    @Test
    fun `it no longer touches the top edge`() {
        val p = PlayerCoverLayout.place(width = 1080, top = 300, bottom = 1500, gutterPx = 66, minGapPx = 44)
        assertTrue(p.y >= 300 + 44)
    }

    @Test
    fun `a short free space shrinks the card and keeps the gaps`() {
        val p = PlayerCoverLayout.place(width = 1080, top = 200, bottom = 900, gutterPx = 66, minGapPx = 40)
        assertEquals(900 - 200 - 80, p.size)
        assertEquals(240, p.y)
        assertEquals((1080 - p.size) / 2, p.x)
    }

    @Test
    fun `the bias moves the card between the top bar and the title`() {
        val top = PlayerCoverLayout.place(1080, 300, 1500, 66, 44, bias = 0f)
        val bottom = PlayerCoverLayout.place(1080, 300, 1500, 66, 44, bias = 1f)
        assertEquals(344, top.y)
        assertEquals(1500 - 44 - bottom.size, bottom.y)
        assertEquals(0.5f, PlayerCoverLayout.VERTICAL_BIAS)
    }

    @Test
    fun `no room gives an empty card, never a negative one`() {
        val p = PlayerCoverLayout.place(width = 1080, top = 900, bottom = 800, gutterPx = 66, minGapPx = 44)
        assertEquals(0, p.size)
    }
}

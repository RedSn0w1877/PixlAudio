package com.theveloper.pixelplay.data.image

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ArtworkSizingTest {

    @Test
    fun `original asks for the screen's longest side`() {
        assertEquals(1600, ArtworkSizing.playerRequestPx(qualityMaxPx = 0, screenLongestPx = 1600))
        assertEquals(1080, ArtworkSizing.playerRequestPx(qualityMaxPx = 0, screenLongestPx = 1080))
    }

    @Test
    fun `never more than the safe cap`() {
        assertEquals(2048, ArtworkSizing.playerRequestPx(qualityMaxPx = 0, screenLongestPx = 3200))
        assertEquals(2048, ArtworkSizing.playerRequestPx(qualityMaxPx = 4000, screenLongestPx = 3200))
    }

    @Test
    fun `a picked cap wins when smaller than the screen`() {
        assertEquals(800, ArtworkSizing.playerRequestPx(qualityMaxPx = 800, screenLongestPx = 2400))
        assertEquals(256, ArtworkSizing.playerRequestPx(qualityMaxPx = 256, screenLongestPx = 2400))
        assertEquals(700, ArtworkSizing.playerRequestPx(qualityMaxPx = 800, screenLongestPx = 700))
    }

    @Test
    fun `unknown screen uses the fallback`() {
        assertEquals(ArtworkSizing.FALLBACK_PLAYER_PX, ArtworkSizing.playerRequestPx(qualityMaxPx = 0, screenLongestPx = 0))
        assertEquals(512, ArtworkSizing.playerRequestPx(qualityMaxPx = 512, screenLongestPx = -1))
    }

    @Test
    fun `collage cells are half the view minus the gap`() {
        assertEquals(203, ArtworkSizing.collageCellPx(viewPx = 412, cells = 2, gapPx = 6))
        assertEquals(412, ArtworkSizing.collageCellPx(viewPx = 412, cells = 1, gapPx = 6))
        assertEquals(1, ArtworkSizing.collageCellPx(viewPx = 4, cells = 2, gapPx = 6))
        assertEquals(2048, ArtworkSizing.collageCellPx(viewPx = 9000, cells = 1, gapPx = 0))
    }
}

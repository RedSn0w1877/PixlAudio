package com.theveloper.pixelplay.presentation.components.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayerFullBleedTest {

    @Test
    fun `a square is full width and a tall video is full width at 3 by 4`() {
        assertEquals(1080, PlayerFullBleed.topAreaHeight(1080, 1f))
        assertEquals(1440, PlayerFullBleed.topAreaHeight(1080, 3f / 4f))
        // A bad aspect falls back to the square; no width, no area.
        assertEquals(1080, PlayerFullBleed.topAreaHeight(1080, 0f))
        assertEquals(1080, PlayerFullBleed.topAreaHeight(1080, Float.NaN))
        assertEquals(0, PlayerFullBleed.topAreaHeight(0, 1f))
    }

    @Test
    fun `the still cover reaches the title on a phone and stays whole where a square does already`() {
        // The approved picture, and today's tall phones.
        assertEquals(390f / 470f, PlayerFullBleed.stillAspect(390, 844))
        assertEquals(390f / 470f, PlayerFullBleed.stillAspect(411, 914))
        // An old short phone, a tablet, an unfolded phone.
        assertEquals(1f, PlayerFullBleed.stillAspect(360, 640))
        assertEquals(1f, PlayerFullBleed.stillAspect(800, 1280))
        assertEquals(1f, PlayerFullBleed.stillAspect(673, 841))
        assertEquals(1f, PlayerFullBleed.stillAspect(0, 0))
    }

    @Test
    fun `the rendition only needs the drawn short side - the screen width`() {
        assertEquals(1080, PlayerFullBleed.videoShortSidePx(1080, 2400, 0.75f))
        assertEquals(1080, PlayerFullBleed.videoShortSidePx(1080, 2400, 1f))
        assertEquals(1, PlayerFullBleed.videoShortSidePx(0, 0, 1f))
    }

    @Test
    fun `gestures cover the picture between the top bar and the title`() {
        assertEquals(200 until 1500, PlayerFullBleed.gestureBand(200, 1500))
        assertTrue(PlayerFullBleed.gestureBand(900, 800).isEmpty())
    }
}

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
    fun `the copies reflect for 30 percent of the picture, then run straight down`() {
        assertEquals(38, PlayerFullBleed.reflectRows(128))
        assertEquals(1, PlayerFullBleed.reflectRows(1))
        assertEquals(1, PlayerFullBleed.reflectRows(0))
        // The deep copy is opaque before the reflection runs out, so the straight run is all deep blur.
        assertTrue(PlayerFullBleed.STILL.deepEnd <= 1f + PlayerFullBleed.REFLECT_FRACTION)
        assertTrue(PlayerFullBleed.VIDEO.deepEnd <= 1f + PlayerFullBleed.REFLECT_FRACTION)
    }

    @Test
    fun `the rendition only needs the drawn short side - the screen width`() {
        assertEquals(1080, PlayerFullBleed.videoShortSidePx(1080, 2400, 0.75f))
        assertEquals(1080, PlayerFullBleed.videoShortSidePx(1080, 2400, 1f))
        assertEquals(1, PlayerFullBleed.videoShortSidePx(0, 0, 1f))
    }

    @Test
    fun `the continuation melts the picture's lower part, then the deep blur takes over below it`() {
        for (c in listOf(PlayerFullBleed.STILL, PlayerFullBleed.VIDEO)) {
            assertTrue(c.softStart < c.softEnd && c.deepStart < c.deepEnd, "$c")
            // The soft copy starts on the picture and is opaque by its bottom edge.
            assertTrue(c.softStart in 0.5f..1f && c.softEnd <= 1f, "$c")
            // The deep one starts after the soft one and finishes below the picture.
            assertTrue(c.deepStart > c.softStart && c.deepEnd > 1f, "$c")
        }
        // A moving video melts over less of its height than the still.
        assertTrue(PlayerFullBleed.VIDEO.softStart > PlayerFullBleed.STILL.softStart)
        assertTrue(PlayerFullBleed.SOFT_SIGMA_FRACTION < PlayerFullBleed.DEEP_SIGMA_FRACTION)
    }

    @Test
    fun `top scrim fades from its top alpha to clear`() {
        val stops = PlayerFullBleed.topScrimStops(0.4f)
        assertEquals(0f to 0.4f, stops.first())
        assertEquals(1f, stops.last().first)
        assertEquals(0f, stops.last().second, 1e-6f)
        stops.zipWithNext().forEach { (a, b) -> assertTrue(b.first > a.first && b.second <= a.second) }
    }

    @Test
    fun `gestures cover the picture between the top bar and the title`() {
        assertEquals(200 until 1500, PlayerFullBleed.gestureBand(200, 1500))
        assertTrue(PlayerFullBleed.gestureBand(900, 800).isEmpty())
    }
}

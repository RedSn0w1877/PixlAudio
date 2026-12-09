package com.theveloper.pixelplay.presentation.components.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayerFullBleedTest {

    @Test
    fun `the cover is a full-width square and a tall video is full width at 3 by 4`() {
        assertEquals(1080, PlayerFullBleed.topAreaHeight(1080, 1f))
        assertEquals(1440, PlayerFullBleed.topAreaHeight(1080, 3f / 4f))
        // A bad aspect falls back to the square; no width, no area.
        assertEquals(1080, PlayerFullBleed.topAreaHeight(1080, 0f))
        assertEquals(1080, PlayerFullBleed.topAreaHeight(1080, Float.NaN))
        assertEquals(0, PlayerFullBleed.topAreaHeight(0, 1f))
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
    fun `bottom scrim - clear at its top, title alpha at the title row, darkest at the bottom`() {
        val alphas = PlayerFullBleed.DARK
        val stops = PlayerFullBleed.bottomScrimStops(heightPx = 1000f, leadPx = 300f, alphas = alphas)
        assertEquals(0f to 0f, stops.first())
        val atTitle = stops.first { it.first == 0.3f }
        assertEquals(alphas.title, atTitle.second, 1e-6f)
        assertEquals(1f to alphas.end, stops.last())
        // Fractions and alphas both rise, so the gradient never steps back.
        stops.zipWithNext().forEach { (a, b) ->
            assertTrue(b.first >= a.first && b.second >= a.second, "$a -> $b")
        }
    }

    @Test
    fun `bottom scrim with no room below the title ends at the title alpha`() {
        val stops = PlayerFullBleed.bottomScrimStops(heightPx = 100f, leadPx = 300f, alphas = PlayerFullBleed.LIGHT)
        assertEquals(1f, stops.last().first)
        assertEquals(PlayerFullBleed.LIGHT.title, stops.last().second, 1e-6f)
    }

    @Test
    fun `top scrim fades from its top alpha to clear`() {
        val stops = PlayerFullBleed.topScrimStops(PlayerFullBleed.DARK)
        assertEquals(0f to PlayerFullBleed.DARK.top, stops.first())
        assertEquals(1f, stops.last().first)
        assertEquals(0f, stops.last().second, 1e-6f)
        stops.zipWithNext().forEach { (a, b) -> assertTrue(b.first > a.first && b.second <= a.second) }
    }

    @Test
    fun `the scrim is black at low alpha and a bit deeper in dark theme`() {
        val dark = PlayerFullBleed.scrimAlphas(darkTheme = true)
        val light = PlayerFullBleed.scrimAlphas(darkTheme = false)
        assertTrue(dark.title >= light.title && dark.end >= light.end && dark.top >= light.top)
        listOf(dark, light).forEach { a ->
            // Mild: the continuation is real colours, the darkening only carries the light text.
            assertTrue(a.top <= 0.3f && a.title <= 0.4f && a.end <= 0.6f, "$a")
        }
    }

    @Test
    fun `gestures cover the picture between the top bar and the title`() {
        assertEquals(200 until 1500, PlayerFullBleed.gestureBand(200, 1500))
        assertTrue(PlayerFullBleed.gestureBand(900, 800).isEmpty())
    }
}

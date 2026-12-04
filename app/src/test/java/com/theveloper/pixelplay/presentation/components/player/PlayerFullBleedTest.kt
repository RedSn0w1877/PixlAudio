package com.theveloper.pixelplay.presentation.components.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayerFullBleedTest {

    @Test
    fun `a tall 3 by 4 video fills a portrait phone by its height and loses a little of each side`() {
        // 1080 x 2400 player, 3:4 video: 1800 x 2400, 360 px cut off each side.
        val f = PlayerFullBleed.aspectFill(1080, 2400, 3f / 4f)
        assertEquals(2400, f.height)
        assertEquals(1800, f.width)
        assertEquals(-360, f.x)
        assertEquals(0, f.y)
    }

    @Test
    fun `a square still is scaled to the height and centre cropped`() {
        val f = PlayerFullBleed.aspectFill(1080, 2400, 1f)
        assertEquals(2400, f.width)
        assertEquals(2400, f.height)
        assertEquals((1080 - 2400) / 2, f.x)
        assertEquals(0, f.y)
    }

    @Test
    fun `a box wider than the picture fits the width and crops top and bottom`() {
        // Landscape-ish box, square picture.
        val f = PlayerFullBleed.aspectFill(2400, 1080, 1f)
        assertEquals(2400, f.width)
        assertEquals(2400, f.height)
        assertEquals(0, f.x)
        assertEquals((1080 - 2400) / 2, f.y)
    }

    @Test
    fun `the fill always covers the box`() {
        for (w in intArrayOf(1, 7, 360, 1080, 1440)) for (h in intArrayOf(1, 9, 800, 2400, 3120)) {
            for (a in floatArrayOf(0.5f, 0.75f, 1f, 1.7778f)) {
                val f = PlayerFullBleed.aspectFill(w, h, a)
                assertTrue(f.width >= w && f.height >= h, "$w x $h @ $a -> $f")
                assertTrue(f.x <= 0 && f.y <= 0 && f.x + f.width >= w && f.y + f.height >= h, "$w x $h @ $a -> $f")
            }
        }
    }

    @Test
    fun `bad input gives the box itself`() {
        assertEquals(PlayerFullBleed.Fill(0, 0, 0, 0), PlayerFullBleed.aspectFill(0, 0, 1f))
        assertEquals(PlayerFullBleed.Fill(0, 0, 100, 200), PlayerFullBleed.aspectFill(100, 200, 0f))
        assertEquals(PlayerFullBleed.Fill(0, 0, 100, 200), PlayerFullBleed.aspectFill(100, 200, Float.NaN))
    }

    @Test
    fun `the rendition only needs the drawn short side`() {
        assertEquals(1800, PlayerFullBleed.videoShortSidePx(1080, 2400, 0.75f))
        assertEquals(2400, PlayerFullBleed.videoShortSidePx(1080, 2400, 1f))
        assertEquals(1, PlayerFullBleed.videoShortSidePx(0, 0, 1f))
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
            assertTrue(a.top < 0.5f && a.title < 0.6f && a.end <= 0.8f, "$a")
        }
    }

    @Test
    fun `gestures cover the picture between the top bar and the title`() {
        assertEquals(200 until 1500, PlayerFullBleed.gestureBand(200, 1500))
        assertTrue(PlayerFullBleed.gestureBand(900, 800).isEmpty())
    }
}

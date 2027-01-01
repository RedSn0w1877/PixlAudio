package com.theveloper.pixelplay.presentation.screens.home

import com.theveloper.pixelplay.presentation.components.newlook.HeadShape
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HomeHeadMathTest {

    private fun sizes(width: Float, height: Float, top: Float = 24f, bars: Float = 174f): HomeHeadMath.Sizes {
        val shape = if (height >= 480f) HeadShape.TALL else if (width >= 600f) HeadShape.LINE else HeadShape.CLOSE
        return HomeHeadMath.sizes(shape, width, height, width - 48f, top, bars)
    }

    @Test
    fun `the approved picture`() {
        val s = sizes(390f, 844f, top = 46f, bars = 168f)
        assertEquals(350f, s.cover, 0.01f)
        assertEquals(342f, s.name)
        assertEquals(342f, s.buttons)
        assertFalse(s.besides)
        // The name from 300 to 348, the line at 356, the buttons from 392 to 456.
        val stands = s.cover - HomeHeadMath.NAME_ABOVE_END
        assertEquals(348f, stands, 0.01f)
        assertEquals(392f, stands + HomeHeadMath.TO_LINE + HomeHeadMath.LINE + s.toButtons, 0.01f)
    }

    @Test
    fun `on every window the name keeps clear of the greeting, and its buttons of the mini player`() {
        for (width in listOf(320f, 360f, 411f, 600f, 640f, 844f, 1280f)) for (height in listOf(360f, 411f, 480f, 640f, 740f, 915f, 1280f)) {
            val s = sizes(width, height)
            assertTrue(s.nameRoom >= 48f, "$width x $height: $s")
            assertTrue(s.cover <= width * 0.9f + 0.01f || s.cover <= 24f + 56f + 54f + 0.01f, "$width x $height: $s")
            val stands = s.cover - HomeHeadMath.NAME_ABOVE_END
            val end = if (s.besides) stands + 30f else stands + 30f + s.toButtons + 64f
            if (height >= 480f) assertTrue(end <= height - 174f, "$width x $height: $s")
            assertTrue(s.name + (if (s.besides) s.buttons else 0f) <= width - 48f + 0.01f, "$width x $height: $s")
        }
    }

    @Test
    fun `two tiles on a phone, more where there is room`() {
        assertEquals(2, HomeHeadMath.columns(342f))
        assertEquals(167f, HomeHeadMath.tileWidth(342f, 2))
        assertEquals(2, HomeHeadMath.columns(272f))
        assertEquals(2, HomeHeadMath.columns(411f - 48f))
        assertEquals(4, HomeHeadMath.columns(800f - 48f))
        assertEquals(6, HomeHeadMath.columns(2_000f))
        for (columns in 2..6) assertTrue(HomeHeadMath.firstMixes(columns) in 4..6, "$columns")
    }

    @Test
    fun `nothing measured yet`() {
        assertEquals(0f, sizes(0f, 0f).cover)
        assertEquals(2, HomeHeadMath.columns(-48f))
        assertEquals(0f, HomeHeadMath.tileWidth(-48f, 2))
    }
}

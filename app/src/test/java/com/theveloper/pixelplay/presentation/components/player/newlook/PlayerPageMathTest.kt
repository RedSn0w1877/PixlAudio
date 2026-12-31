package com.theveloper.pixelplay.presentation.components.player.newlook

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayerPageMathTest {

    /** Artist line, progress and bottom row have the same height in every window. */
    private fun height(sizes: PlayerPageSizes, titleLines: Int): Float = with(sizes) {
        titleLines * 48f * title + artistGap + 26f + progressGap + 56f + transportGap + transport + bottomRowGap + 48f
    }

    @Test
    fun `a phone gets the approved picture`() {
        val sizes = PlayerPageSizes.of(windowHeightDp = 844f, landscape = false)
        assertEquals(PlayerPageSizes.Full, sizes)
        // The title starts at 474 and the last row ends at 804 of 844.
        assertEquals(804f - 474f, height(sizes, titleLines = 1))
        assertEquals(40f, PlayerPageMath.bottomPadding(24f))
    }

    @Test
    fun `a small phone on its side keeps every button, also under a title of two lines`() {
        val sizes = PlayerPageSizes.of(windowHeightDp = 360f, landscape = true)
        // 360 less the status bar and the gesture bar, 24 each.
        assertTrue(height(sizes, titleLines = 2) <= 312f, "${height(sizes, 2)}")
        assertTrue(sizes.transport >= 48f)
    }

    @Test
    fun `a tablet on its side has room for the full sizes`() {
        assertEquals(PlayerPageSizes.Full, PlayerPageSizes.of(windowHeightDp = 800f, landscape = true))
        assertEquals(PlayerPageSizes.Tight, PlayerPageSizes.of(windowHeightDp = 420f, landscape = false))
    }

    @Test
    fun `the song block fills a phone and stands in the middle of a tablet`() {
        assertEquals(0 until 390, PlayerPageMath.block(width = 390, maxWidth = 468))
        assertEquals(166 until 634, PlayerPageMath.block(width = 800, maxWidth = 468))
    }

    @Test
    fun `the last row never touches the edge of the screen`() {
        assertEquals(24f, PlayerPageMath.bottomPadding(0f))
        assertEquals(64f, PlayerPageMath.bottomPadding(48f))
    }
}

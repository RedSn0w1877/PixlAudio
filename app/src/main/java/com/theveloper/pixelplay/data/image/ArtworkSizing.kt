package com.theveloper.pixelplay.data.image

/**
 * How many pixels a cover is asked for (pure, unit-tested in ArtworkSizingTest).
 *
 * Coil decodes at the requested size, so asking for less than the view shows makes a blurry
 * cover and asking for more only costs memory. The rules:
 *  - The full-screen player: the side the cover is drawn at (since 2026-12-09 the screen's
 *    shortest side: a full-width square in portrait), never more than [MAX_SAFE_PX]
 *    (2048 x 2048 ARGB is 16 MB, as a hardware bitmap), and never more than the user's Album art
 *    quality setting when they picked a cap (0 = Original = no cap of its own).
 *  - Everything else: the view's own size in pixels (a cell of a collage is half the card).
 */
object ArtworkSizing {

    /** Largest square the app ever decodes a cover at. */
    const val MAX_SAFE_PX = 2048

    /** Used when the screen size is not known yet. */
    const val FALLBACK_PLAYER_PX = 1440

    /**
     * Square size for the full-screen player's cover: [qualityMaxPx] is the setting's cap
     * (0 = Original), [screenLongestPx] the side the cover is drawn at, the screen's shortest side
     * since 2026-12-09 (<= 0 = unknown; the name is from when the cover filled the whole player).
     */
    fun playerRequestPx(qualityMaxPx: Int, screenLongestPx: Int): Int {
        val screen = if (screenLongestPx > 0) screenLongestPx else FALLBACK_PLAYER_PX
        val cap = minOf(screen, MAX_SAFE_PX)
        return if (qualityMaxPx > 0) minOf(qualityMaxPx, cap) else cap
    }

    /**
     * Pixel size of one cell of an [cells] x [cells] collage drawn [viewPx] wide with [gapPx]
     * between cells, at least 1. A single cover is `cells = 1`.
     */
    fun collageCellPx(viewPx: Int, cells: Int, gapPx: Int): Int {
        if (cells <= 1) return viewPx.coerceIn(1, MAX_SAFE_PX)
        val cell = (viewPx - gapPx * (cells - 1)) / cells
        return cell.coerceIn(1, MAX_SAFE_PX)
    }
}

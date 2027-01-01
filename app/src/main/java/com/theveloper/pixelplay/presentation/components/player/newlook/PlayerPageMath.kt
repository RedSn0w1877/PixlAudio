package com.theveloper.pixelplay.presentation.components.player.newlook

/**
 * The heights and gaps of the song block, in dp. The first set is the approved picture; a low
 * window (a phone on its side, split screen) gets the tight one, so that even a title of two lines
 * keeps every button on screen.
 */
internal data class PlayerPageSizes(
    val transport: Float,
    /** Size of the title letters, as a share of the full 48 sp. */
    val title: Float,
    val artistGap: Float,
    val progressGap: Float,
    val transportGap: Float,
    val bottomRowGap: Float,
) {
    companion object {
        val Full = PlayerPageSizes(
            transport = 96f,
            title = 1f,
            artistGap = 8f,
            progressGap = 14f,
            transportGap = 14f,
            bottomRowGap = 20f,
        )
        val Tight = PlayerPageSizes(
            transport = 64f,
            title = 0.75f,
            artistGap = 6f,
            progressGap = 8f,
            transportGap = 10f,
            bottomRowGap = 12f,
        )

        /** In portrait the cover needs room above the block as well. */
        private const val LOW_PORTRAIT_DP = 560f
        private const val LOW_LANDSCAPE_DP = 520f

        fun of(windowHeightDp: Float, landscape: Boolean): PlayerPageSizes =
            if (windowHeightDp < if (landscape) LOW_LANDSCAPE_DP else LOW_PORTRAIT_DP) Tight else Full
    }
}

internal object PlayerPageMath {
    /** Side padding of the song block. */
    const val SIDE_DP = 24f

    /**
     * The widest song block, padding included. The title fills its width, so without a limit a
     * tablet would pull "Kill Bill" to four times its shape.
     */
    const val MAX_BLOCK_DP = 468f

    /** From the system's bottom bar to the last row, and the least from the edge of the screen. */
    private const val BOTTOM_GAP_DP = 16f
    private const val MIN_BOTTOM_DP = 24f

    /** From the status bar to the buttons over the cover. */
    const val TOP_GAP_DP = 8f

    fun bottomPadding(systemBarDp: Float): Float = maxOf(systemBarDp + BOTTOM_GAP_DP, MIN_BOTTOM_DP)

    /** Width of the song block and its left edge in a page [width] px wide. */
    fun block(width: Int, maxWidth: Int): IntRange {
        val block = minOf(width, maxWidth)
        val left = (width - block) / 2
        return left until left + block
    }
}

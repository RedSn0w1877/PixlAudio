package com.theveloper.pixelplay.presentation.components.scoped

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt

/**
 * How the player's card lies on the screen, in whole pixels: the mini player's pill, which grows to
 * the whole page. The page inside is laid out at its full size all the time and only cut by the
 * card, so opening the player lays nothing out again.
 *
 * All sizes come from the room there is. The screen's width in dp (Configuration) is a whole number,
 * so 1080 px at 420 dpi came back as 411 dp = 1079 px, and the last column of pixels stayed empty.
 */
internal object SheetCardLayout {

    /** The gap beside the card. Cut off, as it always was: the pill never gets narrower than it should. */
    fun gap(px: Float): Int = px.toInt().coerceAtLeast(0)

    fun cardWidth(available: Int, startPx: Float, endPx: Float): Int =
        (available - gap(startPx) - gap(endPx)).coerceAtLeast(0)

    /** The page in a card [cardWidth] wide: always as wide as card and gaps together. */
    fun pageWidth(cardWidth: Int, startPx: Float, endPx: Float): Int = cardWidth + gap(startPx) + gap(endPx)

    /** Rounded, not cut: a height that went through dp and back can end a hair below its pixel. */
    fun cardHeight(px: Float): Int = px.roundToInt().coerceAtLeast(0)
}

/** The card itself. It reports the whole width, so its parent need not know about the gaps. */
internal fun Modifier.playerCard(heightPx: () -> Float, startPx: () -> Float, endPx: () -> Float): Modifier =
    layout { measurable, constraints ->
        val height = SheetCardLayout.cardHeight(heightPx())
        val start = startPx()
        val width = SheetCardLayout.cardWidth(constraints.maxWidth, start, endPx())
        val placeable = measurable.measure(
            constraints.copy(minWidth = width, maxWidth = width, minHeight = height, maxHeight = height)
        )
        layout(constraints.maxWidth, height) { placeable.placeRelative(SheetCardLayout.gap(start), 0) }
    }

/**
 * The content of the card, [pageHeightPx] high. While [expansion] is above 0 it is as wide as the
 * whole screen and stands still while the card grows around it; at 0 only the mini player is left,
 * and that is as wide as the card.
 */
internal fun Modifier.playerCardPage(
    pageHeightPx: Int,
    expansion: () -> Float,
    startPx: () -> Float,
    endPx: () -> Float,
): Modifier = layout { measurable, constraints ->
    val whole = expansion() > 0f
    val start = startPx()
    val width = if (whole) SheetCardLayout.pageWidth(constraints.maxWidth, start, endPx()) else constraints.maxWidth
    val placeable = measurable.measure(
        constraints.copy(minWidth = width, maxWidth = width, minHeight = pageHeightPx, maxHeight = pageHeightPx)
    )
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.placeRelative(if (whole) -SheetCardLayout.gap(start) else 0, 0)
    }
}

/**
 * What fills the card behind its content. The mini player wears the [page] it stands on, the open player
 * its [song]: it passes from one to the other while the mini player's words fade out.
 */
internal fun playerCardColor(expansion: Float, page: Color, song: Color): Color = lerp(page, song, (expansion * 2f).coerceIn(0f, 1f))

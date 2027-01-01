package com.theveloper.pixelplay.presentation.components.newlook

import android.graphics.LinearGradient
import android.graphics.Shader
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.player.newlook.FadeTrack
import com.theveloper.pixelplay.presentation.components.player.newlook.GroundLook
import com.theveloper.pixelplay.presentation.components.player.newlook.GroundStrips
import com.theveloper.pixelplay.presentation.components.player.newlook.PassingGroundFill
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.player.newlook.groundThrough
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberPassingGrounds
import com.theveloper.pixelplay.ui.theme.CoverColors

/** What a page stands on: the blurred colours of a cover. It keeps its place while the page scrolls. */
@Stable
internal class PageGround(val grounds: FadeTrack<CoverColors?>, val look: GroundLook)

/**
 * @param coverUri the cover the colours come from; another one fades in over the old.
 * @param change how it comes in: cut while the page is hidden.
 */
@Composable
internal fun rememberPageGround(coverUri: String?, look: GroundLook, change: () -> PlayerGroundMath.Change): PageGround {
    val grounds = rememberPassingGrounds(coverUri, change)
    return remember(grounds, look) { PageGround(grounds, look) }
}

/** The ground itself. First on the page, over all of it. */
@Composable
internal fun PageGroundFill(ground: PageGround, modifier: Modifier = Modifier) = PassingGroundFill(ground.grounds, ground.look, modifier)

/**
 * Lets a list fade out at both ends: the ground is painted over it once more, in two strips that get
 * more and more opaque. That is the same picture as a fading list, but needs no off-screen layer, so
 * scrolling costs two rectangles. Lay it over the list, as big as the [PageGroundFill] under it, and
 * under everything that must not fade.
 *
 * @param listTopPx where the list begins, from the top of the page. Read while drawing.
 * @param top how far below that line a row is all there. The first [ClearOfHead] of it stay empty, or a
 *   row on its way out would stand right under the last words of the head.
 * @param bottom how far it fades out above the lower edge of the page, the system bar included.
 * @param gone the lowest part of that, where nothing of the list is left: behind buttons that float over
 *   the page. Without it the list runs out exactly at the edge of the page, the last bit quickly.
 * @param fold bars that make room while the list is scrolled: then it is seen further down.
 */
@Composable
internal fun PageEdges(
    ground: PageGround,
    listTopPx: () -> Int,
    top: Dp,
    bottom: Dp,
    modifier: Modifier = Modifier,
    gone: Dp? = null,
    fold: BarFold? = null,
) {
    Spacer(
        modifier.groundThrough(ground.grounds, ground.look) {
            val from = listTopPx().toFloat().coerceIn(0f, size.height)
            val topEnd = (from + top.toPx()).coerceAtMost(size.height)
            val lower = fold?.roomMade()?.toPx() ?: 0f
            val bottomStart = (size.height - bottom.toPx() + lower).coerceIn(topEnd, size.height)
            val length = (size.height - from).coerceAtLeast(1f)
            fun at(y: Float) = ((y - from) / length).coerceIn(0f, 1f)
            val clearEnd = from + (topEnd - from).coerceAtMost(ClearOfHead.toPx())
            val goneFrom = if (gone == null) null else (size.height - gone.toPx() + lower * GONE_FOLLOWS).coerceIn(bottomStart, size.height)
            GroundStrips(
                mask = LinearGradient(
                    0f, from, 0f, from + length,
                    intArrayOf(OPAQUE, OPAQUE, 0, 0, if (goneFrom == null) (0.85f * 255f).toInt() shl 24 else OPAQUE, OPAQUE),
                    floatArrayOf(0f, at(clearEnd), at(topEnd), at(bottomStart), at(goneFrom ?: (bottomStart + (size.height - bottomStart) * 0.62f)), 1f),
                    Shader.TileMode.CLAMP,
                ),
                strips = listOf(
                    Rect(0f, from, size.width, topEnd),
                    Rect(0f, bottomStart, size.width, size.height),
                ).filter { it.height > 0f },
            )
        }
    )
}

private val ClearOfHead = 7.dp

/** Beside bars that made room there are gaps, and no piece of a row is to be seen in them. */
private const val GONE_FOLLOWS = 0.45f

/** The list ends this far above the mini player on, and is gone this far below its top. */
private val FadeAboveBars = 26.dp
private val GoneBelowBars = 59.dp

/** What a list needs below its last row, so that this one can be scrolled out of the fade. */
internal fun listBottom(bars: Dp): Dp = bars + FadeAboveBars + 8.dp

/**
 * [PageEdges] for a page with the menu bar and the mini player: together they take [bars] from the lower
 * edge of the page, the system bar included.
 */
@Composable
internal fun PageEdgesOverBars(ground: PageGround, listTopPx: () -> Int, top: Dp, bars: Dp, modifier: Modifier = Modifier) =
    PageEdges(ground, listTopPx, top, bars + FadeAboveBars, modifier, gone = (bars - GoneBelowBars).coerceAtLeast(0.dp), fold = LocalBarFold.current)

/**
 * The upper edge of a page that scrolls as a whole: nothing is left of it down to [solid], and it is all
 * there again from [end] on. For pages that begin with a cover, where [share] says how far that is gone.
 */
@Composable
internal fun PageTopFade(ground: PageGround, share: () -> Float, solid: Dp, end: Dp, modifier: Modifier = Modifier) {
    Spacer(
        modifier.groundThrough(ground.grounds, ground.look, share) {
            val to = end.toPx().coerceIn(1f, size.height)
            GroundStrips(
                mask = LinearGradient(
                    0f, 0f, 0f, to,
                    intArrayOf(OPAQUE, OPAQUE, 0),
                    floatArrayOf(0f, (solid.toPx() / to).coerceIn(0f, 1f), 1f),
                    Shader.TileMode.CLAMP,
                ),
                strips = listOf(Rect(0f, 0f, size.width, to)),
            )
        }
    )
}

private const val OPAQUE = 0xFF shl 24

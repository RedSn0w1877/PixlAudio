package com.theveloper.pixelplay.presentation.components.newlook.soft

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp

/**
 * Fills [shape] like a plain background, but its upper edge is a little soft, with a few fine points in it: a
 * bar that floats over a list. Nothing moves by itself, so at rest it costs what a plain one does.
 *
 * @param corner that of the shape, for the softness follows it.
 * @param soft how much of that there is, 0 to 1. At 0, and on phones that cannot paint it, the edge is plain.
 * @param accent what the points and the edge are tinted with.
 * @param edge from [rememberEdgePaint].
 */
internal fun Modifier.softTopGround(
    shape: Shape,
    color: () -> Color,
    corner: () -> Dp,
    soft: () -> Float,
    accent: () -> Color,
    dark: Boolean,
    edge: EdgePaint?,
): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    onDrawBehind {
        val core = color()
        val share = soft()
        if (edge == null || share < 0.02f || !canPaintSoftly) {
            drawOutline(outline, color = core)
            return@onDrawBehind
        }
        val tint = accent()
        with(edge) {
            paint(
                size = size,
                corner = corner().toPx(),
                core = core,
                rim = lerp(core, tint, if (dark) 0.22f else 0f),
                point = lerp(core, tint, if (dark) 0.5f else 0.35f),
                top = share,
            )
        }
    }
}

/** One for each thing with a soft edge: it holds what was painted last. Null where it cannot be painted. */
@Composable
internal fun rememberEdgePaint(): EdgePaint? = remember { if (canPaintSoftly) EdgePaint() else null }

/** What is left of a button while it jolts: its edge lets go where the finger is, and it gives in a little. */
internal fun Modifier.jolting(jolt: Jolt?): Modifier = if (jolt == null) this else graphicsLayer {
    val push = jolt.push
    scaleX = 1f - 0.054f * push
    scaleY = 1f - 0.064f * push
}

/** Behind the button itself, and out of its shape: the button must not fill itself meanwhile. */
internal fun Modifier.looseEdge(jolt: Jolt?, edge: EdgePaint?, shape: () -> Shape, color: () -> Color): Modifier =
    if (jolt == null || edge == null) this else drawBehind {
        if (!jolt.isOn || !canPaintSoftly) return@drawBehind
        val corner = when (val outline = shape().createOutline(size, layoutDirection, this)) {
            is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
            else -> size.minDimension / 2f
        }
        val core = color()
        val light = core.neighbour(0f)
        with(edge) {
            paint(
                size = size,
                corner = corner,
                core = core,
                rim = lerp(core, light, 0.5f),
                point = lerp(core, if (core.luminance() > 0.4f) Color.White else light, if (core.luminance() > 0.4f) 0.3f else 0.75f),
                finger = jolt.finger,
                loose = jolt.loose,
                reach = 8.5f,
                grow = 1f,
                dots = 0.85f,
            )
        }
    }

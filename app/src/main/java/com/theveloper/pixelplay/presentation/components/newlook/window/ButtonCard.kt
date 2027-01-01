package com.theveloper.pixelplay.presentation.components.newlook.window

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMotion
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.icons.rememberIconMotion
import kotlin.math.roundToInt

/** Exactly as drawn. */
internal val CardWidth = 306.dp
private val CardCorner = 30.dp
private val CardSide = 10.dp
private val CardEnds = 12.dp
private val RowHeight = 48.dp

/** So far from the edges of the screen a card keeps. */
private val CardMargin = 16.dp

/**
 * The menu a button becomes: a card over the place of the button, in its colour. As high as its rows, and
 * when there is no room for that they scroll. Belongs into a theme whose second fill is the button's colour.
 *
 * @param name what TalkBack calls it.
 */
@Composable
internal fun ButtonCard(
    window: ButtonWindow,
    name: String,
    onDismiss: () -> Unit = { window.close() },
    width: Dp = CardWidth,
    side: Dp = CardSide,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    rows: @Composable () -> Unit,
) {
    if (!window.isMade) return
    OverTheApp {
        val fill by rememberUpdatedState(container)
        val insets = WindowInsets.safeDrawing
        val direction = LocalLayoutDirection.current
        val place = remember(window, width, insets, direction) {
            var anchor: Rect? = null
            var anchored = IntSize.Zero
            WindowPlace { page, area ->
                val margin = CardMargin.toPx()
                val room = Rect(
                    left = insets.getLeft(this, direction) + margin,
                    top = insets.getTop(this) + CardTop.toPx(),
                    right = area.maxWidth - insets.getRight(this, direction) - margin,
                    bottom = area.maxHeight - insets.getBottom(this) - margin,
                )
                val across = width.roundToPx().coerceAtMost(room.width.roundToInt().coerceAtLeast(0))
                val placeable = page.measure(Constraints(across, across, 0, room.height.roundToInt().coerceAtLeast(0)))
                layout(area.maxWidth, area.maxHeight) {
                    val screen = IntSize(area.maxWidth, area.maxHeight)
                    // It keeps its place when its rows change, and looks for its button again on a screen that was turned.
                    if (anchor == null || anchored != screen) {
                        anchored = screen
                        anchor = coordinates?.takeIf { it.isAttached }?.let { window.button?.shapeIn(it, window.behind) }?.run { Rect(left, top, right, bottom) }
                    }
                    val at = WindowMath.cardPlace(anchor, Size(placeable.width.toFloat(), placeable.height.toFloat()), room)
                    window.page = at
                    window.corner = CardCorner.toPx()
                    placeable.place(at.left.roundToInt(), at.top.roundToInt())
                }
            }
        }
        WindowFrame(window, onDismiss, name = name, place = place, container = { fill }, closeName = stringResource(R.string.common_close)) {
            Box(Modifier.verticalScroll(rememberScrollState())) {
                RisingRows(window, Modifier.padding(horizontal = side, vertical = CardEnds), rows)
            }
        }
    }
}

/** The buttons at the top of a page stand this far under the status bar, and so may a card. */
private val CardTop = 8.dp

/** One thing under the other. While the menu opens they come up one after the other: drawing only. */
@Composable
internal fun RisingRows(window: ButtonWindow, modifier: Modifier = Modifier, rows: @Composable () -> Unit) {
    val policy = remember(window) {
        MeasurePolicy { parts, constraints ->
            val placeables = parts.map { it.measure(constraints.copy(minHeight = 0)) }
            val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeables.maxOfOrNull { it.width } ?: 0
            layout(width, placeables.sumOf { it.height }) {
                var y = 0
                placeables.forEachIndexed { row, placeable ->
                    placeable.placeWithLayer(0, y) {
                        val seconds = window.motion.openFor
                        translationY = WindowMath.rowRise(row, seconds) * density
                        alpha = WindowMath.rowAlpha(row, seconds)
                    }
                    y += placeable.height
                }
            }
        }
    }
    Layout(rows, modifier.fillMaxWidth(), policy)
}

/** Something to do, as a row of a [ButtonCard]. */
@Composable
internal fun CardRow(
    icon: @Composable (IconMotion) -> Painter,
    words: String,
    onClick: () -> Unit,
    second: String? = null,
    enabled: Boolean = true,
) {
    val ink = MaterialTheme.colorScheme.onSecondaryContainer
    // The app's own letters, in the size of the drawing.
    val base = MaterialTheme.typography.bodyLarge
    val style = remember(base) { base.copy(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp) }
    val motion = rememberIconMotion()
    val click by rememberUpdatedState(onClick)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, role = Role.Button) {
                motion.play()
                click()
            }
            .heightIn(min = RowHeight)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val strength = if (enabled) 1f else 0.5f
        Icon(icon(motion), contentDescription = null, tint = ink.copy(alpha = strength), modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(words, style = style, color = ink.copy(alpha = strength), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (second != null) {
                Text(second, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.85f * strength), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun CardRow(@DrawableRes icon: Int, words: String, onClick: () -> Unit, second: String? = null, enabled: Boolean = true) =
    CardRow({ movingIcon(icon, it) }, words, onClick, second, enabled)

package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.scoped.QueueItemDismissGestureHandler
import com.theveloper.pixelplay.presentation.utils.LocalAppHapticsConfig
import kotlin.math.min

/**
 * A row that can be swiped to the left and out of its list. A red pill with a bin grows behind it, 8
 * away from the row's edge. The first 60 dp resist, so scrolling with a slanted finger removes
 * nothing; past 40 % of the width letting go removes ([QueueItemDismissGestureHandler]).
 *
 * The distance is read while drawing: a swipe composes the row once at its start and once at its end.
 *
 * @param itemKey the row's own key, so a recycled row starts at rest.
 * @param enabled do not change it while a finger is on the row: whatever is touched inside [content]
 *   (a handle to drag) would lose the finger.
 */
@Composable
internal fun SwipeToRemove(
    itemKey: Any,
    enabled: Boolean,
    onRemove: () -> Unit,
    colors: PageColors,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val offset = remember(itemKey) { Animatable(0f) }
    val moved by remember(offset) { derivedStateOf { offset.value != 0f } }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val haptics = LocalAppHapticsConfig.current
    val currentRemove by rememberUpdatedState(onRemove)
    Box(modifier) {
        if (moved) RemovePill({ -offset.value }, colors, Modifier.matchParentSize())
        if (moved && !enabled) LaunchedEffect(offset) { offset.animateTo(0f) }
        Box(
            Modifier
                .graphicsLayer { translationX = offset.value }
                .then(
                    if (!enabled) Modifier else Modifier.pointerInput(offset, haptics) {
                        val swipe = QueueItemDismissGestureHandler(
                            scope = scope,
                            density = this,
                            hapticView = view,
                            appHapticsConfig = haptics,
                            offsetAnimatable = offset,
                            itemWidthPx = size.width.toFloat(),
                            onDismiss = { currentRemove() },
                        )
                        detectHorizontalDragGestures(
                            onDragStart = { swipe.onDragStart() },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                swipe.onHorizontalDrag(amount)
                            },
                            onDragEnd = { swipe.onDragEnd() },
                            onDragCancel = { swipe.onDragCancel() },
                        )
                    }
                )
        ) { content() }
    }
}

/** @param revealed how far the row has moved, in px. */
@Composable
private fun RemovePill(revealed: () -> Float, colors: PageColors, modifier: Modifier) {
    val bin = painterResource(R.drawable.symbol_delete_filled_24)
    val ink = remember(colors) { ColorFilter.tint(colors.onRemove) }
    Spacer(
        modifier.drawBehind {
            val width = revealed() - 8.dp.toPx()
            if (width <= 0f) return@drawBehind
            drawRoundRect(
                color = colors.remove,
                topLeft = Offset(size.width - width, 0f),
                size = Size(width, size.height),
                cornerRadius = CornerRadius(min(width, size.height) / 2f),
            )
            val side = 26.dp.toPx()
            val seen = ((width - side) / 24.dp.toPx()).coerceIn(0f, 1f)
            if (seen > 0f) translate(size.width - width / 2f - side / 2f, (size.height - side) / 2f) {
                with(bin) { draw(Size(side, side), alpha = seen, colorFilter = ink) }
            }
        }
    )
}

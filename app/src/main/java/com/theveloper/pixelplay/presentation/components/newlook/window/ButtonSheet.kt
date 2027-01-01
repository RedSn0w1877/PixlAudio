package com.theveloper.pixelplay.presentation.components.newlook.window

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R

private val SheetCorner = 28.dp

/** A second. */
private val FastPull = 400.dp

/**
 * The sheet a button becomes: as Material's own, at the lower edge, with its handle and a shade over
 * everything else. It can be pulled down with the finger, also by its list once that is at its top. However
 * it is closed, it goes into its button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ButtonSheet(
    window: ButtonWindow,
    name: String,
    container: Color,
    onDismiss: () -> Unit = { window.close() },
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!window.isMade) return
    OverTheApp {
        val dismiss by rememberUpdatedState(onDismiss)
        val fill by rememberUpdatedState(container)
        val insets = WindowInsets.safeDrawing
        val place = remember(window, insets) {
            WindowPlace { page, area ->
                val width = area.maxWidth.coerceAtMost(BottomSheetDefaults.SheetMaxWidth.roundToPx())
                val placeable = page.measure(Constraints(width, width, 0, (area.maxHeight - insets.getTop(this) - 8.dp.roundToPx()).coerceAtLeast(0)))
                layout(area.maxWidth, area.maxHeight) {
                    val left = (area.maxWidth - width) / 2
                    val top = area.maxHeight - placeable.height
                    window.corner = SheetCorner.toPx()
                    // Its lower corners are under the edge of the screen, so all four of them are the same.
                    window.page = Rect(left.toFloat(), top.toFloat(), (left + width).toFloat(), area.maxHeight + window.corner)
                    placeable.place(left, top)
                }
            }
        }
        val fast = with(LocalDensity.current) { FastPull.toPx() }
        val pull = remember(window, fast) { SheetPull(window, fast) { dismiss() } }
        WindowFrame(
            window, onDismiss,
            name = name,
            place = place,
            container = { fill },
            scrim = BottomSheetDefaults.ScrimColor,
            closeName = stringResource(R.string.common_close),
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColorFor(container)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .draggable(rememberDraggableState(window::pull), Orientation.Vertical, onDragStopped = { pull.release(it) })
                        .nestedScroll(pull)
                        .windowInsetsPadding(insets.only(WindowInsetsSides.Bottom)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BottomSheetDefaults.DragHandle()
                    content()
                }
            }
        }
    }
}

/** Pulls the sheet by the list in it: down once the list is at its top, and first of all back up again. */
private class SheetPull(private val window: ButtonWindow, private val fast: Float, private val onDismiss: () -> Unit) : NestedScrollConnection {

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val pulled = window.motion.pulled
        if (source != NestedScrollSource.UserInput || available.y >= 0f || pulled <= 0f) return Offset.Zero
        val back = maxOf(available.y, -pulled)
        window.pull(back)
        return Offset(0f, back)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
        window.pull(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (window.motion.pulled <= 0f) return Velocity.Zero
        release(available.y)
        return available
    }

    /** Far or fast enough it goes, else it comes back up. */
    fun release(speed: Float) {
        val pulled = window.motion.pulled
        if (pulled <= 0f && speed <= 0f) return
        val high = window.page.height.coerceAtLeast(1f)
        if (speed > fast || pulled > high * FAR && speed > -fast) onDismiss() else window.letGo()
    }

    private companion object {
        /** Of the height of the sheet. */
        const val FAR = 0.3f
    }
}

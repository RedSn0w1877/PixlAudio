package com.theveloper.pixelplay.presentation.components.queue

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Velocity

/** The three things a finger tells the sheet the queue lies on. */
@Stable
internal class QueueSheetPull(
    val onStart: () -> Unit,
    val onDrag: (Float) -> Unit,
    /** How far it went in all, and how fast it was at the end. */
    val onRelease: (Float, Float) -> Unit,
)

/** Pulls the queue down by the part it is put on (the header). */
internal fun Modifier.pullsQueue(pull: QueueSheetPull): Modifier = pointerInput(pull) {
    var total = 0f
    val velocity = VelocityTracker()
    detectVerticalDragGestures(
        onDragStart = {
            total = 0f
            velocity.resetTracking()
            pull.onStart()
        },
        onVerticalDrag = { change, amount ->
            change.consume()
            total += amount
            velocity.addPosition(change.uptimeMillis, change.position)
            pull.onDrag(amount)
        },
        onDragEnd = { pull.onRelease(total, velocity.calculateVelocity().y) },
        onDragCancel = { pull.onRelease(total, velocity.calculateVelocity().y) },
    )
}

/**
 * Pulls the queue down by its list, once the list is at its top. While the finger stays down it can go
 * back up and take the pull back; only when the sheet is fully open again the list scrolls.
 *
 * @param isAtTop whether the list is at its top right now.
 * @param isBlocked true while a row is carried.
 * @param sheetOffset how far down the sheet is, in px.
 */
@Composable
internal fun rememberQueueListPull(
    pull: QueueSheetPull,
    isAtTop: () -> Boolean,
    isBlocked: () -> Boolean,
    sheetOffset: () -> Float,
): NestedScrollConnection {
    val atTop by rememberUpdatedState(isAtTop)
    val blocked by rememberUpdatedState(isBlocked)
    val offset by rememberUpdatedState(sheetOffset)
    return remember(pull) { QueueListPull(pull, { atTop() }, { blocked() }, { offset() }) }
}

private class QueueListPull(
    private val pull: QueueSheetPull,
    private val isAtTop: () -> Boolean,
    private val isBlocked: () -> Boolean,
    private val sheetOffset: () -> Float,
) : NestedScrollConnection {
    private var pulling = false
    private var total = 0f

    private fun begin() {
        if (pulling) return
        pulling = true
        total = 0f
        pull.onStart()
    }

    private fun drag(amount: Float) {
        total += amount
        pull.onDrag(amount)
    }

    private fun end(velocity: Float) {
        if (!pulling) return
        pull.onRelease(total, velocity)
        pulling = false
        total = 0f
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (isBlocked()) return Offset.Zero
        if (pulling) {
            if (available.y < 0f && sheetOffset() <= 0.5f) {
                end(velocity = 0f)
                return Offset.Zero
            }
            drag(available.y)
            return available
        }
        if (available.y <= 0f || !isAtTop()) return Offset.Zero
        begin()
        drag(available.y)
        return Offset(0f, available.y)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (isBlocked() || !pulling || source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
        drag(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (isBlocked()) return Velocity.Zero
        if (pulling && available.y < 0f) {
            end(available.y)
            return Velocity.Zero
        }
        if (available.y > 0f && isAtTop()) {
            begin()
            end(available.y)
            return available
        }
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (isBlocked() || !pulling) return Velocity.Zero
        end(available.y)
        return available
    }
}

package com.theveloper.pixelplay.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.coroutines.coroutineContext

/**
 * Opens and closes the queue, in two ways. By its button, the arrow and the back gesture it is a [window]
 * that grows out of the button and falls back into it. By a finger that pulls it up or down it is a sheet
 * that stands [queueSheetOffset] px below its place. One of the two is always at rest.
 */
internal class QueueSheetController(
    private val scope: CoroutineScope,
    private val queueSheetOffset: Animatable<Float, AnimationVector1D>,
    private val window: ButtonWindow,
    private val hiddenOffsetProvider: () -> Float,
    private val allowInteractionProvider: () -> Boolean,
    private val minFlingTravelPxProvider: () -> Float,
    private val dragThresholdPxProvider: () -> Float,
    private val showQueueSheetProvider: () -> Boolean,
    private val onShowQueueSheetChange: (Boolean) -> Unit,
    private val onIsCollapsingChange: (Boolean) -> Unit,
    private val animationSpec: androidx.compose.animation.core.AnimationSpec<Float>
) {
    private var dragOffsetCache: Float? = null
    private var pendingDragTarget: Float? = null
    private var dragSnapJob: Job? = null
    private var slideJob: Job? = null
    private var isCollapsing = false

    init {
        window.isPulledAside = { queueSheetOffset.value > AT_TOP_PX }
        window.onGone = {
            collapsing(false)
            put(hiddenOffsetProvider())
        }
    }

    /** At once, and not with the next frame. */
    private fun put(offset: Float) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { queueSheetOffset.snapTo(offset) }
    }

    private fun collapsing(now: Boolean) {
        isCollapsing = now
        onIsCollapsingChange(now)
    }

    private fun resetDragPipeline() {
        dragOffsetCache = null
        pendingDragTarget = null
        dragSnapJob?.cancel()
        dragSnapJob = null
    }

    private fun launchDragSnapLoopIfNeeded() {
        if (dragSnapJob?.isActive == true) return

        dragSnapJob = scope.launch {
            while (isActive) {
                val target = pendingDragTarget ?: break
                pendingDragTarget = null
                queueSheetOffset.snapTo(target)

                // Coalesce high-frequency deltas into frame-paced updates.
                if (coroutineContext[MonotonicFrameClock] != null) {
                    withFrameNanos { }
                } else {
                    yield()
                }
            }
        }
    }

    suspend fun syncOffsetToVisibility() {
        val hiddenOffset = hiddenOffsetProvider()
        if (hiddenOffset <= 0f) return
        val targetOffset = if (showQueueSheetProvider()) {
            // It is open and nobody pulls it: that is its place, also on a screen that was turned.
            if (slideJob?.isActive != true && dragOffsetCache == null) 0f
            else queueSheetOffset.value.coerceIn(0f, hiddenOffset)
        } else {
            hiddenOffset
        }
        if (!isCollapsing) {
            queueSheetOffset.snapTo(targetOffset)
        }
    }

    suspend fun syncCollapsedWhenHidden() {
        val hiddenOffset = hiddenOffsetProvider()
        if (!showQueueSheetProvider() && !isCollapsing && hiddenOffset > 0f && queueSheetOffset.value != hiddenOffset) {
            queueSheetOffset.snapTo(hiddenOffset)
        }
    }

    suspend fun forceCollapseIfInteractionDisabled() {
        if (allowInteractionProvider()) return
        onShowQueueSheetChange(false)
        window.vanish()
        val hiddenOffset = hiddenOffsetProvider()
        if (hiddenOffset > 0f) {
            queueSheetOffset.snapTo(hiddenOffset)
        }
    }

    /** The queue grows out of its button. */
    fun open() {
        if (!allowInteractionProvider()) return
        resetDragPipeline()
        onShowQueueSheetChange(true)
        if (window.isOpen && queueSheetOffset.value > AT_TOP_PX) {
            slide(up = true)
            return
        }
        slideJob?.cancel()
        collapsing(false)
        put(0f)
        window.open()
    }

    /** It falls back into its button. One that a finger has pulled down goes on that way. */
    fun close() {
        resetDragPipeline()
        if (!window.isOpen) return
        onShowQueueSheetChange(false)
        if (queueSheetOffset.value > AT_TOP_PX) {
            slide(up = false)
            return
        }
        slideJob?.cancel()
        collapsing(true)
        window.close()
    }

    /** [close], and back when nothing is left of it. */
    suspend fun closeAndWait() {
        close()
        snapshotFlow { window.isSeen }.first { !it }
    }

    fun animate(targetExpanded: Boolean) = if (targetExpanded) open() else close()

    private fun slide(up: Boolean) {
        slideJob?.cancel()
        collapsing(!up)
        slideJob = scope.launch {
            queueSheetOffset.animateTo(if (up) 0f else hiddenOffsetProvider(), animationSpec)
            if (!up) window.vanish()
        }
    }

    fun beginDrag() {
        val hiddenOffset = hiddenOffsetProvider()
        if (hiddenOffset == 0f || !allowInteractionProvider()) return
        resetDragPipeline()
        slideJob?.cancel()
        collapsing(false)
        if (window.isOpen) {
            dragOffsetCache = queueSheetOffset.value
            scope.launch { queueSheetOffset.stop() }
        } else {
            // From below the screen. One that is still falling into its button is taken from there.
            dragOffsetCache = hiddenOffset
            put(hiddenOffset)
            window.stand()
        }
        onShowQueueSheetChange(true)
    }

    fun dragBy(dragAmount: Float) {
        val hiddenOffset = hiddenOffsetProvider()
        if (hiddenOffset == 0f || !allowInteractionProvider()) return
        val baseOffset = dragOffsetCache ?: queueSheetOffset.value
        val newOffset = (baseOffset + dragAmount).coerceIn(0f, hiddenOffset)
        dragOffsetCache = newOffset
        pendingDragTarget = newOffset
        launchDragSnapLoopIfNeeded()
    }

    fun endDrag(totalDrag: Float, velocity: Float) {
        val hiddenOffset = hiddenOffsetProvider()
        if (hiddenOffset == 0f || !allowInteractionProvider()) return

        // Freeze pending deltas before deciding snap target.
        val settledOffset = pendingDragTarget ?: dragOffsetCache ?: queueSheetOffset.value
        resetDragPipeline()

        val isFastUpward = velocity < -520f
        val isFastDownward = velocity > 450f
        val minFlingTravelPx = minFlingTravelPxProvider()
        val hasMeaningfulUpwardTravel = totalDrag < -minFlingTravelPx
        // Quick upward flicks on full player can be short in travel but high in intent.
        val hasQuickUpwardTravel = totalDrag < -(minFlingTravelPx * 0.35f)
        val shouldExpandFromQuickFling = isFastUpward && hasQuickUpwardTravel
        val dragThresholdPx = dragThresholdPxProvider()

        // Directional intent: a clear drag past the threshold in either direction
        // commits to that direction. This makes dismissing from the header reliable
        // (downward drag past threshold → close) while still letting upward drags
        // from the closed state open the sheet.
        val hasCommittedDownwardDrag = totalDrag > dragThresholdPx
        val hasCommittedUpwardDrag = totalDrag < -dragThresholdPx

        val shouldExpand = when {
            shouldExpandFromQuickFling -> true
            isFastUpward && hasMeaningfulUpwardTravel -> true
            isFastDownward -> false
            hasCommittedDownwardDrag -> false
            hasCommittedUpwardDrag -> true
            // Tiny residual drag: snap to whichever half the sheet ended in.
            else -> settledOffset < hiddenOffset * 0.5f
        }

        if (!window.isOpen) {
            // A flick that was too short to pull anything: it still means up.
            if (!shouldExpand) return
            window.stand()
        }
        put(settledOffset)
        onShowQueueSheetChange(shouldExpand)
        slide(up = shouldExpand)
    }

    private companion object {
        /** Closer to its place than this it is not pulled. */
        const val AT_TOP_PX = 0.5f
    }
}

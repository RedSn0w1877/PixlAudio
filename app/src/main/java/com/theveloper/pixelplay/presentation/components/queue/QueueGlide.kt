package com.theveloper.pixelplay.presentation.components.queue

import android.os.SystemClock
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntOffset
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath
import com.theveloper.pixelplay.presentation.components.player.newlook.everyFrame
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * How the songs find their new places when the queue is shuffled by a tap: each a moment after the one
 * above it, those that rise in front, those that sink fading while the others pass.
 *
 * The list itself moves the rows ([QueuePlacement]); this only knows whose turn it is. Any other change of
 * the queue, and a shuffle by someone else, moves them as ever.
 */
@Stable
internal class QueueGlide(private val reduceMotion: () -> Boolean) {
    /** @param turn how many rows go before this one. */
    private class Way(val turn: Int, val rises: Boolean)

    private val ways = HashMap<Long, Way>()
    private var askedAt = NEVER
    private var seen: QueueRows? = null
    private var seenFrom = 0
    private val started = Channel<Unit>(Channel.CONFLATED)

    /** Read where the rows are placed. */
    var isRunning by mutableStateOf(false)
        private set
    private val clock = mutableFloatStateOf(0f)

    /** Shuffle was tapped. The player needs a moment to do it. */
    fun ask() {
        askedAt = if (reduceMotion()) NEVER else SystemClock.uptimeMillis()
    }

    /**
     * The list is about to show [rows], the first of them being number [from]. Call it while composing,
     * before the list is laid out with them: what [listState] says is still the old order.
     */
    fun follow(rows: QueueRows, from: Int, listState: LazyListState) {
        val before = seen
        val beforeFrom = seenFrom
        seen = rows
        seenFrom = from
        if (before == null || before === rows || askedAt == NEVER) return
        if (SystemClock.uptimeMillis() - askedAt > ANSWER_MS) {
            askedAt = NEVER
            return
        }
        val visible = listState.layoutInfo.visibleItemsInfo
        val found = HashMap<Long, Way>()
        visible.forEachIndexed { turn, item ->
            val key = item.key as? Long ?: return@forEachIndexed
            val to = rows.indexOf(key) - from
            if (to >= 0 && to != item.index) found[key] = Way(turn, rises = to < item.index)
        }
        // One song more or less is no shuffle.
        if (found.size < 2) return
        askedAt = NEVER
        // Those that come from beyond the edges.
        for ((turn, index) in (visible.first().index..visible.last().index).withIndex()) {
            val key = if (from + index < rows.size) rows.key(from + index) else break
            val was = before.indexOf(key) - beforeFrom
            if (key !in found && was >= 0 && was != index) found[key] = Way(turn, rises = index < was)
        }
        ways.clear()
        ways.putAll(found)
        started.trySend(Unit)
        // The page stays where it is and does not run after the song that was at its top.
        listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
    }

    /** The one frame loop, asleep while nothing glides. */
    suspend fun run() {
        isRunning = false
        // A second shuffle on the way starts it anew. The rows go on from where they are.
        started.receiveAsFlow().collectLatest {
            clock.floatValue = 0f
            isRunning = true
            everyFrame { seconds ->
                clock.floatValue += seconds
                clock.floatValue < LONGEST
            }
            isRunning = false
            ways.clear()
        }
    }

    /** How many seconds the row with [key] waits, null while it is not on its way through a shuffle. */
    fun waitOf(key: Long): Float? = ways[key]?.let { it.turn * APART }

    fun rises(key: Long): Boolean = ways[key]?.rises == true

    /** 0 at both ends of the row's way, 1 in the middle. Changes every frame. */
    fun between(key: Long): Float {
        val way = ways[key] ?: return 0f
        val part = IconMath.spring(clock.floatValue - way.turn * APART, 1f, STIFFNESS)
        return 4f * part * (1f - part)
    }

    companion object {
        /** Seconds from one row to the next. */
        const val APART = 0.022f
        const val DAMPING = 0.78f
        const val STIFFNESS = 170f

        private const val NEVER = Long.MIN_VALUE
        private const val ANSWER_MS = 2_500L
        private const val LONGEST = 1.1f
    }
}

/** Rows that rise lie in front and are a little larger half way, those that sink are fainter there. */
internal fun Modifier.glides(glide: QueueGlide, key: Long): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        if (!glide.isRunning) {
            placeable.place(0, 0)
        } else {
            val rises = glide.rises(key)
            placeable.placeWithLayer(0, 0, zIndex = if (rises) 1f else 0f) {
                val between = glide.between(key)
                if (rises) {
                    scaleX = 1f + 0.03f * between
                    scaleY = scaleX
                } else {
                    alpha = 1f - 0.75f * between
                }
            }
        }
    }
}

/** How the list moves the row with [key]. It is asked when the row starts, so no row has to be composed again for it. */
internal class QueuePlacement(private val glide: QueueGlide, private val key: Long) : FiniteAnimationSpec<IntOffset> {
    override fun <V : AnimationVector> vectorize(converter: TwoWayConverter<IntOffset, V>): VectorizedFiniteAnimationSpec<V> {
        val wait = glide.waitOf(key) ?: return Usual.vectorize(converter)
        return Waiting(Glide.vectorize(converter), (wait * 1e9f).toLong())
    }

    private companion object {
        val Usual = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow, IntOffset(1, 1))
        val Glide = spring(QueueGlide.DAMPING, QueueGlide.STIFFNESS, IntOffset(1, 1))
    }
}

/** [spec], but only after [waitNanos]. */
private class Waiting<V : AnimationVector>(
    private val spec: VectorizedFiniteAnimationSpec<V>,
    private val waitNanos: Long,
) : VectorizedFiniteAnimationSpec<V> {
    private fun played(playTimeNanos: Long) = (playTimeNanos - waitNanos).coerceAtLeast(0L)

    override fun getValueFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V =
        spec.getValueFromNanos(played(playTimeNanos), initialValue, targetValue, initialVelocity)

    override fun getVelocityFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V =
        if (playTimeNanos < waitNanos) initialVelocity else spec.getVelocityFromNanos(played(playTimeNanos), initialValue, targetValue, initialVelocity)

    override fun getDurationNanos(initialValue: V, targetValue: V, initialVelocity: V): Long =
        waitNanos + spec.getDurationNanos(initialValue, targetValue, initialVelocity)
}

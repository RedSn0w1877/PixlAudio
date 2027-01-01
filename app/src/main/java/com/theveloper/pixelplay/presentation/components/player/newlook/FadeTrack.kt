package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.Change
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Things that fade into one another on the same spot: the grounds of a page that keeps its place,
 * the colours of its buttons. It runs on the spring of the cover ([PlayerGroundMath.CoverTrack]),
 * so cover, ground and buttons change as one.
 *
 * [position] counts them, each fades in over the one before. A change in the middle of another one
 * only moves the goal: what is on screen stays and goes on from there. Two are seen at most.
 */
@Stable
internal class FadeTrack<T>(first: T) {

    class Stop<T>(val step: Int, val value: T)

    /** The ones on screen or passed by, lowest first, and at the end [current]. One alone at rest. */
    var stops by mutableStateOf(listOf(Stop(0, first)))
        private set

    /** Where it is heading, at once. */
    val current: T get() = stops.last().value

    /** Goes up with every change, so the frame loop starts again. */
    var run by mutableIntStateOf(0)
        private set

    private val spring = PlayerGroundMath.Spring(PlayerGroundMath.COVER_STIFFNESS, damping = 1f)
    private val positionState = mutableFloatStateOf(0f)

    /** Changes every frame of a change: read it while drawing only. */
    val position: Float get() = positionState.floatValue

    /** Songs per second of a plain fade, 0 = on the spring. */
    private var plainSpeed = 0f

    fun show(next: T, change: Change) {
        val last = stops.last()
        if (change == Change.CUT) {
            settle(Stop(last.step, next))
        } else {
            // Skipped so fast that the last one was never seen: it gives up its place.
            val unseen = stops.size > MAX_PASSING && position <= last.step - 1
            stops = if (unseen) {
                stops.dropLast(1) + Stop(last.step, next)
            } else {
                stops.filter { it.step >= floor(position) } + Stop(last.step + 1, next)
            }
            plainSpeed = if (change == Change.FADE) (stops.last().step - position) / PlayerGroundMath.FADE_SECONDS else 0f
        }
        run++
    }

    /** One frame of [seconds]. False once everything stands still. */
    fun advance(seconds: Float): Boolean {
        val goal = stops.last().step.toFloat()
        if (stops.size == 1 && position == goal) return false
        val moving = if (plainSpeed > 0f) {
            spring.rest(min(goal, position + max(0f, seconds) * plainSpeed))
            spring.value < goal
        } else {
            spring.advance(goal, seconds)
            !spring.isAt(goal, distance = 0.002f, speed = 0.03f)
        }
        if (moving) positionState.floatValue = min(goal, spring.value) else settle(stops.last())
        return moving
    }

    private fun settle(at: Stop<T>) {
        stops = listOf(at)
        plainSpeed = 0f
        spring.rest(at.step.toFloat())
        positionState.floatValue = at.step.toFloat()
    }

    /** How opaque the thing at [step] lies over the ones before it. */
    fun alpha(step: Int): Float = PlayerGroundMath.coverAlpha(position - step)

    /** What two values make together where the fade stands: [mix] gets both and the share of the upper. */
    inline fun between(mix: (T, T, Float) -> T): T {
        val all = stops
        val at = position
        val upper = all.indexOfFirst { it.step >= at }
        if (upper <= 0) return if (upper == 0) all[0].value else all.last().value
        val share = at - all[upper - 1].step
        return if (share >= 1f) all[upper].value else mix(all[upper - 1].value, all[upper].value, share)
    }

    private companion object {
        /** As many as the cover keeps, or quick taps would drop the one that comes next. */
        const val MAX_PASSING = 3
    }
}

/** Calls [advance] with the seconds since the last frame, for as long as it says it still moves. */
internal suspend fun everyFrame(advance: (Float) -> Boolean) {
    var last = withFrameNanos { it }
    do {
        val moving = withFrameNanos { now -> advance((now - last) / 1e9f).also { last = now } }
    } while (moving)
}

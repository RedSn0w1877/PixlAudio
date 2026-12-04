package com.theveloper.pixelplay.presentation.screens.coverflow

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.theveloper.pixelplay.data.diagnostics.PerformanceMetrics
import com.theveloper.pixelplay.presentation.components.motion.FrameCheck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * The carousel's one float of state ([position], in covers) and the motions that move it: drag, fling (an
 * exponential decay that lands exactly on a cover, then a spring), tap / scrub / settle springs and the shuffle
 * spin. Every number is in [CoverFlowMath]. Only one motion runs at a time; a new one (or a touch) cancels the
 * old. Layers read [position] in their graphicsLayer blocks, so a frame costs no recomposition.
 */
@Stable
internal class CoverFlowController(
    private val scope: CoroutineScope,
    private val refreshHz: Float,
    /** Remove animations: plain slides, no spin, no bounce. */
    val reduceMotion: Boolean,
) {
    var position by mutableFloatStateOf(0f)
        private set

    var count by mutableIntStateOf(0)

    /** True while the shuffle spin runs (a touch cancels it). */
    var spinning by mutableStateOf(false)
        private set

    /** Last known velocity (covers/s) of the running motion. */
    private var velocity = 0f
    private var job: Job? = null

    val isAnimating: Boolean get() = job?.isActive == true

    fun stop() {
        job?.cancel()
        job = null
        velocity = 0f
    }

    fun snapTo(index: Int) {
        stop()
        position = index.coerceIn(0, (count - 1).coerceAtLeast(0)).toFloat()
    }

    fun dragBy(deltaCovers: Float) {
        position = CoverFlowMath.dragTo(position, deltaCovers, count)
    }

    fun settleNearest() = settleTo(CoverFlowMath.centreIndex(position, count))

    /** Springs to [target] (a tap on a side cover, TalkBack, the settle after a touch). */
    fun settleTo(target: Int, initialVelocity: Float = velocity) = launchMotion {
        springTo(target.toFloat(), initialVelocity, CoverFlowMath.SNAP_DAMPING, CoverFlowMath.SNAP_STIFFNESS)
    }

    /** Scrubber: chase [index] with a stiff spring; repeated calls keep the velocity. */
    fun scrubTo(index: Int) = launchMotion {
        springTo(index.toFloat(), velocity, CoverFlowMath.SCRUB_DAMPING, CoverFlowMath.SCRUB_STIFFNESS)
    }

    /** A release moving [releaseVelocity] covers/s. */
    fun fling(releaseVelocity: Float) = launchMotion {
        val start = position
        val target = CoverFlowMath.snapTarget(start, releaseVelocity, count)
        val tau = CoverFlowMath.decayTau(start, releaseVelocity, target.toFloat())
        if (reduceMotion || tau.isNaN()) {
            springTo(target.toFloat(), if (reduceMotion) 0f else releaseVelocity, CoverFlowMath.SNAP_DAMPING, CoverFlowMath.SNAP_STIFFNESS)
            return@launchMotion
        }
        val handoff = CoverFlowMath.decayHandoffTime(start, releaseVelocity, tau)
        val t = frames(handoff) { t ->
            position = CoverFlowMath.decayPosition(start, releaseVelocity, tau, t)
            velocity = CoverFlowMath.decayVelocity(releaseVelocity, tau, t)
        }
        velocity = CoverFlowMath.decayVelocity(releaseVelocity, tau, t)
        springTo(target.toFloat(), velocity, CoverFlowMath.SNAP_DAMPING, CoverFlowMath.SNAP_STIFFNESS)
    }

    /**
     * The shuffle: a wind-up when [target] is close, a fast quartic ease-out run, then a bouncy landing spring.
     * [onLand] runs once, the first time the carousel reaches the target (the bounce's first touch).
     */
    fun spinTo(target: Int, onLand: () -> Unit) = launchMotion {
        spinning = true
        try {
            spin(target, onLand)
        } finally {
            spinning = false
        }
    }

    private suspend fun spin(target: Int, onLand: () -> Unit) {
        var landed = false
        val land = { if (!landed) { landed = true; onLand() } }
        val goal = target.toFloat()
        if (reduceMotion) {
            animate(position, goal, 0f, tween(320, easing = FastOutSlowInEasing)) { v, _ -> position = v }
            land()
            return
        }
        val via = CoverFlowMath.spinVia(position, target, count)
        if (abs(via - position) > 0.01f) {
            animate(position, via, 0f, tween(CoverFlowMath.windupMs(via - position), easing = FastOutSlowInEasing)) { v, vel ->
                position = v
                velocity = vel
            }
        }
        val from = position
        val duration = CoverFlowMath.spinDuration(goal - from)
        val handoff = CoverFlowMath.spinHandoffTime(from, goal, duration)
        val t = frames(handoff) { t ->
            position = CoverFlowMath.spinPosition(from, goal, duration, t)
        }
        velocity = CoverFlowMath.spinVelocity(from, goal, duration, t)
        val side = sign(goal - position)
        animate(
            position, goal, velocity,
            spring(dampingRatio = CoverFlowMath.LAND_DAMPING, stiffness = CoverFlowMath.LAND_STIFFNESS),
        ) { v, vel ->
            position = v
            velocity = vel
            if (side == 0f || sign(goal - v) != side) land()
        }
        land()
    }

    private fun launchMotion(block: suspend CoroutineScope.() -> Unit) {
        job?.cancel()
        job = scope.launch(block = block)
    }

    private suspend fun springTo(target: Float, initialVelocity: Float, damping: Float, stiffness: Float) {
        val spec = if (reduceMotion) tween<Float>(260, easing = FastOutSlowInEasing) else spring(damping, stiffness)
        animate(position, target, if (reduceMotion) 0f else initialVelocity, spec) { v, vel ->
            position = v
            velocity = vel
        }
        velocity = 0f
    }

    /** Runs [step] once per frame with the seconds since the first frame, until [seconds] have passed; returns the last time. */
    private suspend inline fun frames(seconds: Float, crossinline step: (Float) -> Unit): Float {
        if (seconds <= 0f) return 0f
        val start = withFrameNanos { it }
        var last = start
        var frames = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (FrameCheck.isLongFrame(now - last, refreshHz)) {
                PerformanceMetrics.recordTiming(PerformanceMetrics.Timings.MOTION_LONG_FRAME, (now - last) / 1_000_000)
            }
            last = now
            frames++
            val t = ((now - start) / 1e9f).coerceAtMost(seconds)
            step(t)
            if (t >= seconds) break
        }
        PerformanceMetrics.increment(PerformanceMetrics.Counters.MOTION_FRAMES, frames)
        return seconds
    }
}

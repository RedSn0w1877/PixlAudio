package com.theveloper.pixelplay.presentation.components.motion

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.diagnostics.PerformanceMetrics
import com.theveloper.pixelplay.ui.theme.readReduceMotion
import kotlinx.coroutines.flow.first
import kotlin.math.abs

/*
 * Motion blur (owner item 3), the Compose side.
 *
 *  - Directional: RenderEffect blur on one axis only (BlurEffect(r, 0) / (0, r)), a true
 *    horizontal or vertical Gaussian. Android 13+ (API 33) only; on API 30-32 it is skipped.
 *  - Proportional to speed and zero at rest: a sampler reads a position (px) every frame while it
 *    moves, smooths the velocity and maps it to a bucket ([MotionBlurMath.bucketFor]). Below the
 *    minimum speed, and two frames after movement stops, the bucket is 0 (no effect at all).
 *  - Cheap: the effects are built once per bucket; the layer reads only the bucket state, so the
 *    effect changes a handful of times per fling and nothing is allocated per frame. The sampler
 *    sleeps (no frame callbacks) until the position changes again.
 *  - Remove animations (animator scale 0) turns it off.
 */

/** True on Android 13+, where the blur is used at all. */
val MotionBlurSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** One directional blur: the current bucket and its prebuilt effects. */
@Stable
class MotionBlurState internal constructor(private val effects: Array<RenderEffect?>) {
    var bucket by mutableIntStateOf(0)
        internal set

    /** The effect for the current bucket (null at rest). Read it in a graphicsLayer block. */
    fun effect(): RenderEffect? = effects.getOrNull(bucket)

    companion object {
        /** A state that never blurs (unsupported API, reduce motion). */
        val None = MotionBlurState(arrayOf(null))
    }
}

/**
 * Remembers a [MotionBlurState] driven by [positionPx] (read per frame while moving, so pass a
 * lambda over snapshot state: pager offset, drag offset, sheet translation).
 */
@Composable
fun rememberMotionBlur(
    horizontal: Boolean,
    positionPx: () -> Float,
    enabled: Boolean = true,
    minSpeedDpPerS: Float = MotionBlurMath.MIN_SPEED_DP_PER_S,
    fullSpeedDpPerS: Float = MotionBlurMath.FULL_SPEED_DP_PER_S,
    maxBucket: Int = MotionBlurMath.BUCKETS,
): MotionBlurState {
    val context = LocalContext.current
    val density = LocalDensity.current
    val reduceMotion = remember(context) { readReduceMotion(context) }
    val active = enabled && MotionBlurSupported && !reduceMotion
    val state = remember(active, horizontal, density.density, maxBucket) {
        if (!active) MotionBlurState.None
        else MotionBlurState(
            Array(maxBucket + 1) { b ->
                if (b == 0) null else {
                    val r = with(density) { MotionBlurMath.radiusDp(b).dp.toPx() }
                    if (horizontal) BlurEffect(r, 0f, TileMode.Decal) else BlurEffect(0f, r, TileMode.Decal)
                }
            }
        )
    }
    if (state === MotionBlurState.None) return state
    val sample = rememberUpdatedState(positionPx)
    val view = LocalView.current
    LaunchedEffect(state, minSpeedDpPerS, fullSpeedDpPerS) {
        val dpPerPx = 1f / density.density
        val refresh = view.display?.refreshRate ?: 60f
        var last = sample.value()
        while (true) {
            // Asleep until the position moves.
            last = snapshotFlow { sample.value() }.first { abs(it - last) > MotionBlurMath.STILL_PX }
            var lastTime = withFrameNanos { it }
            var velocity = 0f
            var still = 0
            var frames = 0L
            while (true) {
                val now = withFrameNanos { it }
                val interval = now - lastTime
                lastTime = now
                frames++
                if (FrameCheck.isLongFrame(interval, refresh)) {
                    PerformanceMetrics.recordTiming(PerformanceMetrics.Timings.MOTION_LONG_FRAME, interval / 1_000_000)
                }
                val p = sample.value()
                val dt = (interval / 1e9f).coerceAtLeast(1e-3f)
                val delta = p - last
                last = p
                velocity = MotionBlurMath.smooth(velocity, delta / dt)
                still = if (abs(delta) < MotionBlurMath.STILL_PX) still + 1 else 0
                if (still >= MotionBlurMath.STILL_FRAMES) {
                    state.bucket = 0
                    break
                }
                state.bucket = MotionBlurMath.bucketFor(velocity * dpPerPx, minSpeedDpPerS, fullSpeedDpPerS, maxBucket)
            }
            PerformanceMetrics.increment(PerformanceMetrics.Counters.MOTION_FRAMES, frames)
        }
    }
    return state
}

/** Applies [state]'s blur in its own layer (the bucket is the only state read). */
fun Modifier.motionBlur(state: MotionBlurState): Modifier =
    if (state === MotionBlurState.None) this
    else this.graphicsLayer { renderEffect = state.effect() }

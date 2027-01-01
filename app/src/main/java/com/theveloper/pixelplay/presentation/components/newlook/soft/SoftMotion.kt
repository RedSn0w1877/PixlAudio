package com.theveloper.pixelplay.presentation.components.newlook.soft

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.theveloper.pixelplay.presentation.components.player.newlook.everyFrame
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import kotlin.math.cos
import kotlin.math.exp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal fun smooth(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal object JoltMath {
    /** After this it is solid again. In seconds. */
    const val LASTS = 0.62f

    /** How far the edge has let go. */
    fun loose(t: Float): Float = smooth(0f, 0.07f, t) * exp(-(t - 0.07f).coerceAtLeast(0f) * 8.5f)

    /** How far it is pushed in; below 0 on its way back out. */
    fun push(t: Float): Float = if (t < 0.09f) smooth(0f, 0.09f, t) else exp(-(t - 0.09f) * 9f) * cos((t - 0.09f) * 17f)
}

/** One short jolt of a button: in, out, and still again. Read its values while drawing. */
@Stable
internal class Jolt(private val scope: CoroutineScope) {
    private val time = mutableFloatStateOf(JoltMath.LASTS)
    private var run: Job? = null

    /** Where the finger came down, in px from the middle of the button. */
    var finger: Offset = Offset.Zero

    val isOn: Boolean get() = time.floatValue < JoltMath.LASTS
    val loose: Float get() = if (isOn) JoltMath.loose(time.floatValue) else 0f
    val push: Float get() = if (isOn) JoltMath.push(time.floatValue) else 0f

    fun go() {
        run?.cancel()
        run = scope.launch {
            time.floatValue = 0f
            everyFrame { seconds ->
                time.floatValue = (time.floatValue + seconds).coerceAtMost(JoltMath.LASTS)
                time.floatValue < JoltMath.LASTS
            }
        }
    }
}

/** Null where things are to keep still. */
@Composable
internal fun rememberJolt(): Jolt? {
    val scope = rememberCoroutineScope()
    val jolt = remember(scope) { Jolt(scope) }
    return if (rememberReduceMotion()) null else jolt
}

/**
 * Seconds that only pass while [runs], and never while the app is away. At most sixty steps a second, also on
 * a screen that is twice as fast: these are slow movements, and every step is a new picture to paint.
 */
@Composable
internal fun rememberSoftTime(runs: Boolean): () -> Float {
    val time = remember { mutableFloatStateOf(0f) }
    val owner = LocalLifecycleOwner.current
    val currentRuns by rememberUpdatedState(runs)
    LaunchedEffect(runs, owner) {
        if (!runs) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = withFrameNanos { it }
            while (currentRuns) withFrameNanos { now ->
                val passed = now - last
                if (passed >= LEAST_STEP_NANOS) {
                    time.floatValue += (passed / 1e9f).coerceAtMost(0.05f)
                    last = now
                }
            }
        }
    }
    return remember(time) { { time.floatValue } }
}

private const val LEAST_STEP_NANOS = 15_000_000L

package com.theveloper.pixelplay.presentation.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.ui.theme.readReduceMotion

/*
 * Library rows entering (owner item 3): the first rows of a tab rise 20 dp and fade in, 32 ms
 * apart, 280 ms each, the first time the tab shows content (saved across page disposal and
 * navigation, so coming back never replays it). One clock per tab, read in each row's layer:
 * no per-row animation objects, nothing recomposes. Remove animations = no entrance.
 */

/** Whether the rows of a page enter at all. A page that is pulled in by a finger has to be there already. */
val LocalStaggers = staticCompositionLocalOf { true }

object StaggerMotion {
    const val MAX_ITEMS = 12
    const val STEP_MS = 32f
    const val DURATION_MS = 280f
    const val OFFSET_DP = 20f

    /** Length of the whole entrance (the last staggered row finishing). */
    const val TOTAL_MS = (MAX_ITEMS - 1) * STEP_MS + DURATION_MS

    /** Eased progress (0..1, cubic ease-out) of row [index] at [clockMs]. */
    fun progress(clockMs: Float, index: Int): Float {
        val t = ((clockMs - index * STEP_MS) / DURATION_MS).coerceIn(0f, 1f)
        val inv = 1f - t
        return 1f - inv * inv * inv
    }
}

@Stable
class FirstAppearanceStagger internal constructor(
    internal val clock: Animatable<Float, AnimationVector1D>,
    /** False once played (or with reduced motion): rows then add no layer at all. */
    val active: Boolean,
)

/** One per tab; [hasContent] = the real rows are showing (not the skeleton). */
@Composable
fun rememberFirstAppearanceStagger(hasContent: Boolean): FirstAppearanceStagger {
    val context = LocalContext.current
    val played = rememberSaveable { mutableStateOf(false) }
    val reduceMotion = remember(context) { readReduceMotion(context) }
    val enters = LocalStaggers.current
    val stagger = remember {
        val skip = played.value || reduceMotion || !enters
        FirstAppearanceStagger(Animatable(if (skip) StaggerMotion.TOTAL_MS else 0f), active = !skip)
    }
    LaunchedEffect(stagger, hasContent) {
        // Seen without an entrance is seen: it does not make up for it later.
        if (hasContent && !stagger.active) played.value = true
        if (!hasContent || !stagger.active || stagger.clock.value >= StaggerMotion.TOTAL_MS) return@LaunchedEffect
        stagger.clock.animateTo(
            StaggerMotion.TOTAL_MS,
            tween(durationMillis = StaggerMotion.TOTAL_MS.toInt(), easing = LinearEasing),
        )
        played.value = true
    }
    return stagger
}

/** The same object every time, or the row would be composed again whenever its list is. */
@Composable
fun rememberStaggerIn(stagger: FirstAppearanceStagger, index: Int): Modifier =
    remember(stagger, index) { Modifier.staggerIn(stagger, index) }

/** Row [index]'s entrance; a no-op past the first [StaggerMotion.MAX_ITEMS] rows or once played. */
fun Modifier.staggerIn(stagger: FirstAppearanceStagger, index: Int): Modifier =
    if (!stagger.active || index >= StaggerMotion.MAX_ITEMS) this
    else this.graphicsLayer {
        val e = StaggerMotion.progress(stagger.clock.value, index)
        alpha = e
        translationY = (1f - e) * StaggerMotion.OFFSET_DP.dp.toPx()
    }

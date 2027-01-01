package com.theveloper.pixelplay.presentation.screens.search

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.theveloper.pixelplay.presentation.components.newlook.SliderPages
import com.theveloper.pixelplay.presentation.components.newlook.SliderPill
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Moves the slider over the filters. There are no pages that follow the finger: what is found changes once,
 * when it lets go, so nothing is searched on the way.
 */
@Stable
internal class FilterSlide(
    start: Int,
    private val scope: CoroutineScope,
    private val onChoose: (Int) -> Unit,
    private val reduceMotion: () -> Boolean,
) : SliderPages {
    private val at = mutableFloatStateOf(start.toFloat())
    private val target = mutableFloatStateOf(start.toFloat())
    private var job: Job? = null

    override var held by mutableStateOf(false)
        private set
    override val position: Float get() = at.floatValue
    override val goal: Float get() = if (held) at.floatValue else target.floatValue

    override fun goTo(index: Int) {
        move(index)
        onChoose(index)
    }

    /** Somebody else has changed the filter. */
    fun follow(index: Int) {
        if (!held && target.floatValue != index.toFloat()) move(index)
    }

    private fun move(index: Int) {
        held = false
        target.floatValue = index.toFloat()
        job?.cancel()
        job = scope.launch {
            if (reduceMotion()) at.floatValue = index.toFloat()
            else animate(at.floatValue, index.toFloat(), animationSpec = spring(dampingRatio = 1f, stiffness = SliderPill.PAGES)) { value, _ -> at.floatValue = value }
        }
    }

    override fun grab() {
        job?.cancel()
        held = true
    }

    override fun drag(position: Float) {
        at.floatValue = position
    }

    override fun letGo(index: Int) = goTo(index)
}

@Composable
internal fun rememberFilterSlide(selected: Int, onChoose: (Int) -> Unit, reduceMotion: Boolean): FilterSlide {
    val scope = rememberCoroutineScope()
    val choose by rememberUpdatedState(onChoose)
    val reduces by rememberUpdatedState(reduceMotion)
    val slide = remember(scope) { FilterSlide(selected, scope, { choose(it) }, { reduces }) }
    LaunchedEffect(slide, selected) { slide.follow(selected) }
    return slide
}

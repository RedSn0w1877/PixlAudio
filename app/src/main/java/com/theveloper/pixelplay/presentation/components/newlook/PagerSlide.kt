package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.theveloper.pixelplay.presentation.components.player.newlook.everyFrame
import com.theveloper.pixelplay.presentation.components.redesign.SpringFollower
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Ties a [TabSlider] to a pager: the pages travel to a tapped tab, follow the finger on the slider, and
 * take the pill along when they are swiped themselves.
 */
@Stable
internal class PagerSlide(
    private val pager: PagerState,
    private val scope: CoroutineScope,
    private val reduceMotion: () -> Boolean,
) : SliderPages {
    private enum class Lead { PAGES, TARGET, FINGER }

    /** Who says where the pill goes. */
    private var lead by mutableStateOf(Lead.PAGES)
    private var target by mutableIntStateOf(pager.currentPage)
    private val finger = mutableFloatStateOf(0f)
    private var job: Job? = null

    override val position: Float get() = pager.currentPage + pager.currentPageOffsetFraction

    override val goal: Float
        get() = when (lead) {
            Lead.PAGES -> position
            Lead.TARGET -> target.toFloat()
            Lead.FINGER -> finger.floatValue
        }

    override val held: Boolean get() = lead != Lead.TARGET

    override fun goTo(index: Int) {
        // Before anything else: a job that ends says that the pages lead.
        job?.cancel()
        lead = Lead.TARGET
        target = index
        val mine = scope.launch {
            if (reduceMotion()) pager.scrollToPage(index)
            else pager.animateScrollToPage(index, animationSpec = spring(dampingRatio = 1f, stiffness = SliderPill.PAGES))
            // The pill may still be on its way: it goes on to its target until somebody moves the pages.
            snapshotFlow { pager.isScrollInProgress }.first { it }
        }
        job = mine
        // Also when a finger on the pages has taken over in the middle of the way.
        mine.invokeOnCompletion { if (job === mine) lead = Lead.PAGES }
    }

    override fun grab() {
        job?.cancel()
        finger.floatValue = position
        lead = Lead.FINGER
        job = scope.launch {
            pager.scroll(MutatePriority.UserInput) {
                val spring = SpringFollower(SliderPill.HELD, 1f).apply { snapTo(position) }
                while (true) {
                    snapshotFlow { finger.floatValue }.first { abs(it - spring.position) > PAGE_STEP }
                    everyFrame { seconds ->
                        spring.step(finger.floatValue, seconds)
                        val page = pager.layoutInfo.run { pageSize + pageSpacing }
                        if (page > 0) scrollBy((spring.position - position) * page)
                        !spring.isSettled(finger.floatValue)
                    }
                }
            }
        }
    }

    override fun drag(position: Float) {
        finger.floatValue = position
    }

    override fun letGo(index: Int) = goTo(index)

    /**
     * The tabs have another order, or others are shown. The pager takes its tab along to the new place
     * by itself; the target from before is only a number and would now be another tab.
     */
    suspend fun tabsChanged() {
        job?.cancel()
        lead = Lead.PAGES
        // The pager finds its tab when it is measured.
        withFrameNanos { }
        if (pager.currentPageOffsetFraction != 0f) pager.scrollToPage(pager.currentPage)
    }

    private companion object {
        /** A thousandth of a page: less than a pixel. */
        const val PAGE_STEP = 0.0015f
    }
}

/** @param tabs what the pages of [pager] are, in their order. */
@Composable
internal fun rememberPagerSlide(pager: PagerState, tabs: List<Any>, reduceMotion: () -> Boolean): PagerSlide {
    val scope = rememberCoroutineScope()
    val slide = remember(pager, scope) { PagerSlide(pager, scope, reduceMotion) }
    OnChange(tabs) { slide.tabsChanged() }
    return slide
}

/** Runs [action] when [value] is another one than before, and not for the first one. */
@Composable
internal fun <T> OnChange(value: T, action: suspend () -> Unit) {
    var before by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (value == before) return@LaunchedEffect
        before = value
        action()
    }
}

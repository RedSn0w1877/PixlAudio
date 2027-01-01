package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.MiniPlayerBottomSpacer
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.components.NavPillGap
import com.theveloper.pixelplay.presentation.components.NavPillHeight
import com.theveloper.pixelplay.presentation.components.NavPillSideMargin
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * When the bars make room: somebody reads on down a list, and when they come back: on the way up, and at the
 * top of it. Small moves of the finger change nothing.
 */
internal class ScrollWish(private val down: Float, private val up: Float) {
    private var way = 0f

    /**
     * @param moved how far the page went with the finger, in px: below 0 further into the list.
     * @param left what was left of the move when nothing was there to scroll any more.
     * @return true to make room, false to come back, null for neither.
     */
    fun after(moved: Float, left: Float): Boolean? {
        if (left > 0.5f) {
            way = 0f
            return false
        }
        if (moved == 0f) return null
        way = if (way != 0f && (way > 0f) != (moved > 0f)) moved else way + moved
        return when {
            way <= -down -> true
            way >= up -> false
            else -> null
        }
    }

    fun forget() {
        way = 0f
    }
}

/**
 * The menu bar and the mini player make room while a list is scrolled: the menu curls up into a ball with the
 * sign of the page that is open, and the mini player drops into the place beside it, without its button for
 * the next song. The ball, or scrolling back, opens it all again.
 *
 * Both parts are read while laying out and drawing only. Nothing is composed for the way, and no frame is
 * asked for while it rests.
 */
@Stable
internal class BarFold(private val scope: CoroutineScope, density: Density) {
    private val menuWay = Animatable(0f, visibilityThreshold = 0.001f)
    private val playerWay = Animatable(0f, visibilityThreshold = 0.001f)
    private var run: Job? = null

    /** Where it is going. */
    var isFolded by mutableStateOf(false)
        private set

    /** 0 open, 1 curled up; a little past both on the way. */
    val menu: Float get() = menuWay.value

    /** The same for the mini player. It comes a moment later, and goes first. */
    val player: Float get() = playerWay.value

    /** The mini player is on its way between its two places. */
    val isMoving: Boolean get() = playerWay.isRunning

    /** How high the menu bar is: as high the mini player becomes beside it. */
    var rowHeight by mutableStateOf(NavPillHeight)

    /** Without a mini player, without the menu bar, or with a screen reader everything keeps its place. */
    var mayFold = false
        set(value) {
            field = value
            if (!value) open()
        }
    var reduceMotion = false

    private val wish = with(density) { ScrollWish(down = 28.dp.toPx(), up = 32.dp.toPx()) }

    val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (abs(consumed.x) > abs(consumed.y)) return Offset.Zero
            when (wish.after(consumed.y, if (source == NestedScrollSource.UserInput) available.y else 0f)) {
                true -> if (mayFold) go(true)
                false -> go(false)
                null -> Unit
            }
            return Offset.Zero
        }
    }

    fun open() {
        wish.forget()
        go(false)
    }

    private fun go(folded: Boolean) {
        if (folded == isFolded) return
        isFolded = folded
        run?.cancel()
        run = scope.launch {
            val goal = if (folded) 1f else 0f
            if (reduceMotion) {
                menuWay.snapTo(goal)
                playerWay.snapTo(goal)
                return@launch
            }
            // The ball is out of the way before the mini player lands beside it, and the other way round.
            launch {
                if (!folded) delay(AFTER_MS)
                menuWay.animateTo(goal, MenuSpring)
            }
            launch {
                if (folded) delay(AFTER_MS)
                playerWay.animateTo(goal, PlayerSpring)
            }
        }
    }

    /** What the mini player measures on its way, in px. */
    fun playerHeight(density: Density): Float = with(density) { mix(MiniPlayerHeight.toPx(), rowHeight.toPx(), player) }

    /** From the side of the screen to the mini player: beside it stand the ball and the search button. */
    fun playerSide(density: Density): Float =
        with(density) { mix(NavPillSideMargin.toPx(), (NavPillSideMargin + rowHeight + NavPillGap).toPx(), player) }

    /** How much lower the bars reach than when they are open. */
    fun roomMade(): Dp = (MiniPlayerHeight + MiniPlayerBottomSpacer) * player.coerceIn(0f, 1f)

    companion object {
        private const val AFTER_MS = 60L
        private val MenuSpring = spring(dampingRatio = 0.74f, stiffness = 400f, visibilityThreshold = 0.001f)
        private val PlayerSpring = spring(dampingRatio = 0.74f, stiffness = 260f, visibilityThreshold = 0.001f)

        fun mix(from: Float, to: Float, share: Float): Float = from + (to - from) * share
    }
}

/** Pages with a list let more of it be seen while the bars are out of the way. */
internal val LocalBarFold = staticCompositionLocalOf<BarFold?> { null }

/**
 * @param mayFold there is a mini player, and the menu bar is there.
 * @param page the page in front. Another one begins with everything in its place.
 */
@Composable
internal fun rememberBarFold(mayFold: Boolean, rowHeight: Dp, page: () -> String?): BarFold {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val fold = remember(scope, density) { BarFold(scope, density) }
    val reduceMotion = rememberReduceMotion()
    SideEffect {
        fold.rowHeight = rowHeight
        fold.reduceMotion = reduceMotion
        if (fold.mayFold != mayFold) fold.mayFold = mayFold
    }
    val currentPage by rememberUpdatedState(page)
    LaunchedEffect(fold) { snapshotFlow { currentPage() }.drop(1).collect { fold.open() } }
    return fold
}

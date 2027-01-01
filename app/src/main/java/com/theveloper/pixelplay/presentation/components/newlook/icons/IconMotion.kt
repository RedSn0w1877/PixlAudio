package com.theveloper.pixelplay.presentation.components.newlook.icons

import android.content.res.Resources
import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.LayoutDirection
import com.theveloper.pixelplay.presentation.components.player.newlook.everyFrame
import com.theveloper.pixelplay.ui.theme.readReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * What lets the icon of one button move: [play] on every tap, from the finger's release. It never moves on
 * its own, and a tap never waits for it.
 *
 * One clock runs from a tap until the icon stands still again, and is read while drawing only: nothing is
 * composed or laid out for a frame, and at rest nothing runs.
 */
@Stable
internal class IconMotion(private val scope: CoroutineScope, private val reduceMotion: () -> Boolean = { false }) {
    private val clock = mutableFloatStateOf(0f)

    /** Seconds since it began to move. Changes every frame: read it while drawing. */
    val now: Float get() = clock.floatValue

    var isMoving by mutableStateOf(false)
        private set

    /** Which movement this is: moments kept from an earlier one count no longer. */
    var run = 0
        private set
    val taps = IconTaps()

    private var until = 0f
    private var job: Job? = null

    /** How long the icons that hang on it take after a tap. 0 = a tap alone moves none of them. */
    private var longest = 0f

    /** Taps that no change has answered yet. */
    private var unanswered = 0
    private var tappedAt = 0L

    fun takes(seconds: Float) {
        longest = maxOf(longest, seconds)
    }

    fun play() {
        if (reduceMotion()) return
        unanswered++
        tappedAt = SystemClock.uptimeMillis()
        begin()
    }

    /** Once more without a tap: the page the button became has just fallen back into it. */
    fun again() {
        if (!reduceMotion()) begin()
    }

    private fun begin() {
        if (longest <= 0f) return
        move(longest)
        taps.add(now)
    }

    /**
     * An icon has just become another one. True when that is what a tap has asked for: then it may be seen
     * how. What a friend, the notification or the watch has done is simply there.
     */
    fun wasAsked(): Boolean {
        if (unanswered == 0) return false
        if (SystemClock.uptimeMillis() - tappedAt > ANSWER_MS) {
            unanswered = 0
            return false
        }
        unanswered--
        return true
    }

    /** Runs for [seconds] more at least. */
    fun move(seconds: Float) {
        until = maxOf(until, now + seconds)
        if (isMoving) return
        run++
        isMoving = true
        job?.cancel()
        job = scope.launch { everyFrame(::advance) }
    }

    /** One frame. False once everything stands still. */
    fun advance(seconds: Float): Boolean {
        // A late frame moves on by a short step instead of skipping the motion.
        clock.floatValue += seconds.coerceIn(0f, LONGEST_FRAME)
        if (now < until) return true
        isMoving = false
        taps.clear()
        clock.floatValue = 0f
        until = 0f
        return false
    }

    private companion object {
        /** The player answers a tap within a frame or two, a song from the internet may take longer. */
        const val ANSWER_MS = 1_500L
        const val LONGEST_FRAME = 0.064f
    }
}

@Composable
internal fun rememberIconMotion(): IconMotion {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    return remember(scope, context) { IconMotion(scope) { readReduceMotion(context) } }
}

/** The motion of the button or row around an icon. Whoever provides it calls [IconMotion.play] on a tap. */
internal val LocalIconMotion = staticCompositionLocalOf<IconMotion?> { null }

/** Hands [motion] to the icons in [content], where a row does not know which ones they are. */
@Composable
internal fun MovedBy(motion: IconMotion, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalIconMotion provides motion, content = content)

/**
 * The app's icon [icon], and with a tap it moves, if it is one of [IconMoves]. At rest it is drawn from
 * its drawable like any other. When [icon] becomes another picture of the same thing (a filled heart), a
 * tap shows how, and any other change just shows the new one.
 */
@Composable
internal fun movingIcon(@DrawableRes icon: Int, motion: IconMotion? = LocalIconMotion.current): Painter {
    val still = painterResource(icon)
    val move = IconMoves.of(icon)
    if (move == null || motion == null) return still
    val resources = LocalContext.current.resources
    val painter = remember(move, motion, resources) { MovingIconPainter(move, motion, resources, icon, still) }
    SideEffect { painter.show(icon, still) }
    return painter
}

/** Draws the drawable while nothing moves, and the parts of it while it does. */
@Stable
internal class MovingIconPainter(
    private val move: IconMove,
    private val motion: IconMotion,
    resources: Resources,
    icon: Int,
    still: Painter,
) : Painter() {
    private var still by mutableStateOf(still)
    private val turns = IconTurns(icon)
    private val pen = IconPen(motion.taps, turns) { IconGlyph.of(resources, it) }

    /** The [IconMotion.run] that [turns] belongs to. */
    private var run = 0

    /** It has begun something that ends later, like a download. */
    private var hasBegun = false
    private var alpha = 1f
    private var tint: ColorFilter? = null

    init {
        if (move.movesByTap) motion.takes(move.seconds)
    }

    override val intrinsicSize: Size get() = still.intrinsicSize

    override fun applyAlpha(alpha: Float): Boolean {
        this.alpha = alpha
        return true
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        tint = colorFilter
        return true
    }

    fun show(icon: Int, still: Painter) {
        this.still = still
        val before = turns.current
        if (icon == before) return
        val asked = motion.wasAsked()
        if (asked || hasBegun && move.isEnd(before, icon)) {
            motion.move(move.seconds)
            forgetOldTurns()
            turns.add(icon, motion.now)
        } else {
            turns.rest(icon)
        }
        hasBegun = asked
    }

    private fun forgetOldTurns() {
        if (run == motion.run) return
        run = motion.run
        turns.rest(turns.current)
    }

    override fun DrawScope.onDraw() {
        if (!motion.isMoving) {
            with(still) { draw(size, this@MovingIconPainter.alpha, tint) }
            return
        }
        forgetOldTurns()
        val mirrored = layoutDirection == LayoutDirection.Rtl && pen.glyph(turns.current).mirrored
        val share = size.minDimension / IconGlyph.FIELD
        scale(if (mirrored) -1f else 1f, 1f) {
            scale(share, share, pivot = Offset.Zero) {
                pen.begin(this, motion.now, this@MovingIconPainter.alpha, tint)
                with(move) { pen.draw() }
            }
        }
    }
}

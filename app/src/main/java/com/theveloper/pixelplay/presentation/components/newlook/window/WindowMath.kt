package com.theveloper.pixelplay.presentation.components.newlook.window

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.ease
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.mix
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.spring
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** What a button becomes. */
internal enum class WindowKind {
    /** A page: it fills the screen. */
    PAGE,

    /** A menu, over the place of its button. */
    CARD,

    /** A sheet at the lower edge of the screen. */
    SHEET,
}

/**
 * The shapes a window has on its way from a button to a page and back, in px. Exact numbers: function
 * `win` in the drawing (`mockups/motion.py`). No Compose clock and no state in here, tested in
 * WindowMathTest.
 */
internal object WindowMath {
    class Spring(val damping: Float, val stiffness: Float)

    /** Width and height run on springs of their own: it first gets wide, and then rises. */
    fun wideSpring(kind: WindowKind, opens: Boolean): Spring = when {
        kind == WindowKind.PAGE -> if (opens) PageWide else PageWideBack
        else -> if (opens) CardWide else CardWideBack
    }

    fun highSpring(kind: WindowKind, opens: Boolean): Spring = when {
        kind == WindowKind.PAGE -> if (opens) PageHigh else PageHighBack
        else -> if (opens) CardHigh else CardHighBack
    }

    private val PageWide = Spring(0.92f, 330f)
    private val PageHigh = Spring(0.88f, 200f)
    private val PageWideBack = Spring(1f, 330f)
    private val PageHighBack = Spring(1f, 250f)
    private val CardWide = Spring(0.8f, 430f)
    private val CardHigh = Spring(0.8f, 330f)
    private val CardWideBack = Spring(1f, 520f)
    private val CardHighBack = Spring(1f, 460f)

    /** The corners of a page that is on its way or follows a finger, in dp. */
    const val PAGE_CORNER = 34f

    /** How far a page comes up while it opens, in dp. */
    const val PAGE_RISE = 26f
    const val CARD_RISE = 10f

    /** Under a finger that goes back a window gets this much smaller, and goes this far (dp) along with it. */
    const val BACK_SHRINK = 0.1f
    const val BACK_SHIFT = 14f

    /** What lies behind an open page is this much smaller and fainter. */
    const val BEHIND_SHRINK = 0.05f
    const val BEHIND_FADE = 0.45f

    /** Four different corners become one within the first bit of the way: only those can be cut without a mask. */
    private const val ONE_CORNER_AT = 0.15f

    /**
     * The window.
     *
     * @param button where it comes from.
     * @param page where it ends, [corner] being the corners it has there.
     * @param wide how far its two sides are, 0 = the button and 1 = the page. It may run past 1.
     * @param high the same for its upper and lower edge.
     * @param square 1 = a page has no corners any more when it has arrived, 0 = it keeps the ones it travels with.
     * @param back how far a back gesture is, [side] being 1 from the left edge of the screen and -1 from the right.
     * @param pulled how far a finger has pulled a sheet down.
     */
    fun window(
        kind: WindowKind,
        button: RoundRect,
        page: Rect,
        corner: Float,
        wide: Float,
        high: Float,
        square: Float,
        back: Float,
        side: Float,
        pulled: Float,
        density: Float,
    ): RoundRect {
        val x = wide.coerceAtLeast(0f)
        val y = high.coerceAtLeast(0f)
        var left = mix(button.left, page.left, x)
        var right = mix(button.right, page.right, x)
        var top = mix(button.top, page.top, y) + pulled
        var bottom = mix(button.bottom, page.bottom, y) + pulled
        if (back > 0f) {
            val across = (right - left) * BACK_SHRINK / 2f * back
            val shift = BACK_SHIFT * density * side * back
            val down = (bottom - top) * BACK_SHRINK * back
            left += across + shift
            right += -across + shift
            // A sheet keeps to the lower edge.
            top += if (kind == WindowKind.SHEET) down else down / 2f
            if (kind != WindowKind.SHEET) bottom -= down / 2f
        }
        val part = min(x, y).coerceIn(0f, 1f)
        val room = min((bottom - top) / 2f, (right - left) / 2f)
        val widest = max(max(button.topLeftCornerRadius.x, button.topRightCornerRadius.x), max(button.bottomLeftCornerRadius.x, button.bottomRightCornerRadius.x))
        fun at(own: CornerRadius): CornerRadius {
            val start = mix(own.x, widest, (part / ONE_CORNER_AT).coerceAtMost(1f))
            val now = if (kind == WindowKind.PAGE) {
                val travels = mix(start, PAGE_CORNER * density, (part * 1.6f).coerceAtMost(1f)) * (1f - ease((part - 0.9f) / 0.1f) * square)
                if (back > 0f) max(travels, PAGE_CORNER * density * min(1f, back * 3f)) else travels
            } else {
                mix(start, corner, part)
            }
            return CornerRadius(now.coerceIn(0f, room.coerceAtLeast(0f)))
        }
        return RoundRect(
            left, top, right, bottom,
            topLeftCornerRadius = at(button.topLeftCornerRadius),
            topRightCornerRadius = at(button.topRightCornerRadius),
            bottomRightCornerRadius = at(button.bottomRightCornerRadius),
            bottomLeftCornerRadius = at(button.bottomLeftCornerRadius),
        )
    }

    /**
     * Where a card of [size] lies: over its [button], from the corner of it that is nearer to the side of
     * the screen, and as far as it has to be moved to stay within [room].
     */
    fun cardPlace(button: Rect?, size: Size, room: Rect): Rect {
        // Opened without its button: where the menu of a page would be.
        val from = button ?: Rect(room.right, room.top, room.right, room.top)
        val left = if (from.center.x > room.center.x) from.right - size.width else from.left
        val top = if (from.center.y > room.center.y) from.bottom - size.height else from.top
        val x = left.coerceIn(room.left, max(room.left, room.right - size.width))
        val y = top.coerceIn(room.top, max(room.top, room.bottom - size.height))
        return Rect(x, y, x + size.width, y + size.height)
    }

    /** The rows of a menu come up one after the other, [seconds] after it began to open. */
    fun rowRise(row: Int, seconds: Float): Float = ROW_RISE * (1f - spring(seconds - rowLate(row), 0.86f, 260f))

    fun rowAlpha(row: Int, seconds: Float): Float = ease((seconds - rowLate(row)) / 0.16f)

    private const val ROW_RISE = 14f

    /** Rows further down are not on screen while it opens. */
    private const val LAST_LATE_ROW = 12

    private fun rowLate(row: Int): Float = 0.05f + 0.022f * min(row, LAST_LATE_ROW)
}

/** One value on a spring, a frame at a time. Its speed survives a new target, so it can turn round on its way. */
internal class SpringMove {
    var at = 0f
        private set
    var speed = 0f
        private set

    fun rest(at: Float) {
        this.at = at
        speed = 0f
    }

    /** The exact place after [seconds], however long a frame was. */
    fun step(seconds: Float, to: Float, spring: WindowMath.Spring) {
        val pace = sqrt(spring.stiffness)
        val from = at - to
        if (spring.damping >= 1f) {
            val gone = exp(-pace * seconds)
            val push = speed + pace * from
            at = to + gone * (from + push * seconds)
            speed = gone * (push - pace * (from + push * seconds))
        } else {
            val swing = pace * sqrt(1f - spring.damping * spring.damping)
            val gone = exp(-spring.damping * pace * seconds)
            val push = (speed + spring.damping * pace * from) / swing
            val c = cos(swing * seconds)
            val s = sin(swing * seconds)
            val away = gone * (from * c + push * s)
            at = to + away
            speed = -spring.damping * pace * away + gone * swing * (push * c - from * s)
        }
    }

    fun isAt(to: Float): Boolean = kotlin.math.abs(at - to) < 0.0003f && kotlin.math.abs(speed) < 0.02f
}

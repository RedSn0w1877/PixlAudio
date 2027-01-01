package com.theveloper.pixelplay.presentation.components.newlook.window

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.ease
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.mix
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.spring
import kotlin.math.abs
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The window against the approved film: function `win` of `mockups/motion.py`, on the same 390 x 844 screen. */
class WindowMathTest {
    private val screen = Rect(0f, 0f, 390f, 844f)
    private val lyrics = pill(24f, 756f, 122f, 48f)
    private val queue = RoundRect(Rect(304f, 756f, 366f, 804f), CornerRadius(8f), CornerRadius(24f), CornerRadius(24f), CornerRadius(8f))
    private val more = pill(326f, 54f, 48f, 48f)
    private val menu = Rect(68f, 54f, 374f, 440f)

    private fun pill(x: Float, y: Float, w: Float, h: Float) = RoundRect(Rect(x, y, x + w, y + h), CornerRadius(24f))

    /** How the film draws it: opened at 0, turned back at [back] seconds, [t] seconds after the tap. */
    private fun drawn(kind: WindowKind, from: RoundRect, to: Rect, corner: Float, t: Float, back: Float): FloatArray {
        val page = kind == WindowKind.PAGE
        val since = t - back
        var x = if (page) spring(t, 0.92f, 330f) else spring(t, 0.8f, 430f)
        var y = if (page) spring(t, 0.88f, 200f) else spring(t, 0.8f, 330f)
        if (since > 0f) {
            x *= 1f - spring(since, 1f, if (page) 330f else 520f)
            y *= 1f - spring(since, 1f, if (page) 250f else 460f)
        }
        val m = min(x, y)
        val left = mix(from.left, to.left, x)
        val right = mix(from.right, to.right, x)
        val top = mix(from.top, to.top, y)
        val bottom = mix(from.bottom, to.bottom, y)
        var r = if (page) mix(24f, 34f, (m * 1.6f).coerceIn(0f, 1f)) * (1f - if (since > 0f) 0f else ease((m - 0.9f) / 0.1f)) else mix(24f, corner, m.coerceIn(0f, 1f))
        r = min(r, min((bottom - top) / 2f, (right - left) / 2f + 1f))
        return floatArrayOf(left, top, right, bottom, r)
    }

    private fun WindowMotion.window(kind: WindowKind, from: RoundRect, to: Rect, corner: Float) =
        WindowMath.window(kind, from, to, corner, wide, high, square, back, side, pulled, density = 1f)

    private fun follow(kind: WindowKind, from: RoundRect, to: Rect, corner: Float) {
        val motion = WindowMotion(kind)
        motion.turn(opens = true, fades = false)
        val back = 0.9f
        var frame = 0
        while (frame < 90) {
            frame++
            val t = frame / 60f
            if (frame == 54) motion.turn(opens = false, fades = false)
            motion.advance(1f / 60f)
            // The film's clock stands at the moment of the turn when the first frame back begins.
            val at = if (frame >= 54) t - 0f else t
            val ours = motion.window(kind, from, to, corner)
            val film = drawn(kind, from, to, corner, at, back = 53f / 60f)
            for ((i, value) in listOf(ours.left, ours.top, ours.right, ours.bottom).withIndex()) {
                assertTrue("$kind, frame $frame: ${film.toList()} drawn, $ours", abs(value - film[i]) < 1.5f)
            }
            // The corners of the film jump when a page that fills the screen turns back; here they come in 90 ms.
            if (frame !in 54..60) assertEquals("$kind, frame $frame", film[4], ours.bottomRightCornerRadius.x, 1.2f)
        }
        assertTrue("$back", back > 0f)
    }

    @Test fun `a page opens and closes as in the film`() = follow(WindowKind.PAGE, lyrics, screen, 0f)
    @Test fun `a menu opens and closes as in the film`() = follow(WindowKind.CARD, more, menu, 30f)

    @Test
    fun `it begins as its button, corner by corner, and ends as the page`() {
        val motion = WindowMotion(WindowKind.PAGE)
        assertEquals(queue, motion.window(WindowKind.PAGE, queue, screen, 0f))
        motion.turn(opens = true, fades = false)
        repeat(120) { motion.advance(1f / 60f) }
        val end = motion.window(WindowKind.PAGE, queue, screen, 0f)
        assertEquals(screen, Rect(end.left, end.top, end.right, end.bottom))
        assertEquals(0f, end.topLeftCornerRadius.x, 0.001f)
        motion.turn(opens = false, fades = false)
        repeat(120) { motion.advance(1f / 60f) }
        assertEquals(queue, motion.window(WindowKind.PAGE, queue, screen, 0f))
    }

    @Test
    fun `its four corners are one after the first bit of the way`() {
        val motion = WindowMotion(WindowKind.PAGE)
        motion.turn(opens = true, fades = false)
        var frames = 0
        do {
            motion.advance(1f / 60f)
            frames++
            val now = motion.window(WindowKind.PAGE, queue, screen, 0f)
        } while (now.topLeftCornerRadius != now.topRightCornerRadius)
        assertTrue("$frames frames", frames <= 4)
    }

    @Test
    fun `it gets wide before it gets high`() {
        val motion = WindowMotion(WindowKind.PAGE)
        motion.turn(opens = true, fades = false)
        repeat(6) {
            motion.advance(1f / 60f)
            assertTrue(motion.wide > motion.high)
        }
    }

    @Test
    fun `a back gesture makes it a tenth smaller and takes it along`() {
        val motion = WindowMotion(WindowKind.PAGE).apply { stand() }
        motion.follow(1f, side = 1f)
        val left = motion.window(WindowKind.PAGE, lyrics, screen, 0f)
        assertEquals(0.9f, left.width / 390f, 0.001f)
        assertEquals(0.9f, left.height / 844f, 0.001f)
        assertEquals(14f, (left.left + left.right) / 2f - 195f, 0.01f)
        assertEquals(34f, left.topLeftCornerRadius.x, 0.01f)
        motion.follow(1f, side = -1f)
        val right = motion.window(WindowKind.PAGE, lyrics, screen, 0f)
        assertEquals(-14f, (right.left + right.right) / 2f - 195f, 0.01f)
    }

    @Test
    fun `a card lies over its button, from the corner that is nearer to the side`() {
        val room = Rect(16f, 54f, 374f, 804f)
        assertEquals(menu, WindowMath.cardPlace(Rect(326f, 54f, 374f, 102f), Size(306f, 386f), room))
        // The words of the Library begin at the left side.
        assertEquals(Rect(16f, 190f, 374f, 690f), WindowMath.cardPlace(Rect(16f, 190f, 220f, 238f), Size(358f, 500f), room))
        // Too low for it: it goes up as far as it has to.
        assertEquals(804f, WindowMath.cardPlace(Rect(16f, 396f, 220f, 444f), Size(306f, 450f), room).bottom)
        // A button in the lower half opens upwards.
        assertEquals(780f, WindowMath.cardPlace(Rect(300f, 732f, 360f, 780f), Size(306f, 200f), room).bottom)
        // Without a button, or with too little room, it still stays on the screen.
        assertEquals(374f, WindowMath.cardPlace(null, Size(306f, 200f), room).right)
        assertEquals(16f, WindowMath.cardPlace(Rect(0f, 0f, 48f, 48f), Size(500f, 200f), room).left)
    }

    @Test
    fun `the rows of a menu come up one after the other`() {
        assertEquals(14f, WindowMath.rowRise(0, 0f), 0f)
        assertEquals(0f, WindowMath.rowAlpha(0, 0.05f), 0f)
        assertTrue(WindowMath.rowAlpha(0, 0.12f) > WindowMath.rowAlpha(3, 0.12f))
        assertTrue(WindowMath.rowRise(5, 0.2f) > WindowMath.rowRise(0, 0.2f))
        // However long the menu is, none comes later than the last one on the screen.
        assertEquals(WindowMath.rowAlpha(12, 0.35f), WindowMath.rowAlpha(30, 0.35f), 0f)
        assertEquals(0f, WindowMath.rowRise(30, 0.95f), 0.05f)
    }
}

package com.theveloper.pixelplay.presentation.components.newlook.window

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.ease
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.mix
import kotlin.math.max
import kotlin.math.min

/**
 * Where a window is between its button and its page. [turn] sends it one way or the other, from wherever it
 * is, and [advance] is one frame. Every value here changes with each of them: read them while drawing.
 */
@Stable
internal class WindowMotion(private val kind: WindowKind) {
    private val frame = mutableIntStateOf(0)
    private val wideMove = SpringMove()
    private val highMove = SpringMove()

    private var opens = false

    /** No button to go to or to come from, or no animations wanted: it only fades. */
    private var fades = false

    /** Seconds since it was sent the way it goes, and what it looked like at that moment. */
    private var since = 0f
    private var pageThen = 0f
    private var faceThen = 1f
    private var squareThen = 0f
    private var solidThen = 0f
    private var fadeThen = 1f

    /** Seconds since the finger let go, and how far it had come. */
    private var sinceLetGo = 0f
    private var backThen = 0f
    private var pulledThen = 0f
    private var held = false

    private var opened = 0f

    /** 0 = as wide as the button, 1 = as wide as the page. */
    val wide: Float get() = read(wideMove.at)
    val high: Float get() = read(highMove.at)

    /** How much of the page is seen through the button's colour. */
    val page: Float
        get() = read(
            when {
                fades -> pageThen
                opens -> mix(pageThen, 1f, ease((since - 0.03f) / 0.17f))
                else -> pageThen * (1f - ease((since - 0.1f) / 0.18f))
            }
        )

    /** How much of the button's icon and word is seen. */
    val face: Float
        get() = read(
            when {
                fades -> faceThen
                opens -> faceThen * (1f - ease(since / 0.11f))
                else -> mix(faceThen, 1f, ease((since - 0.2f) / 0.2f))
            }
        )

    /** 1 = the corners go when it has arrived. */
    val square: Float
        get() = read(
            when {
                fades -> squareThen
                opens -> mix(squareThen, 1f, ease(since / CORNERS_S))
                else -> squareThen * (1f - ease(since / CORNERS_S))
            }
        )

    /** 0 = the button's colour shines through as much as the button does, 1 = not at all. */
    val solid: Float
        get() = read(
            when {
                fades -> solidThen
                opens -> mix(solidThen, 1f, ease(since / 0.03f))
                // The page is gone by then.
                else -> solidThen * (1f - ease((since - 0.28f) / 0.12f))
            }
        )

    /** The whole window, when it only fades. */
    val alpha: Float
        get() = read(
            when {
                opens -> mix(fadeThen, 1f, ease(since / FADE_S))
                fades -> fadeThen * (1f - ease(since / FADE_S))
                else -> fadeThen
            }
        )

    /** How far a back gesture has made it smaller. */
    val back: Float get() = read(if (held) backThen else backThen * (1f - ease(sinceLetGo / 0.2f)))

    /** The page comes back to its size a little later than the window around it. */
    val backOfPage: Float get() = read(if (held) backThen else backThen * (1f - ease(sinceLetGo / 0.3f)))

    /** 1 = the gesture came from the left edge, -1 = from the right one. */
    var side = 1f
        private set

    /** How far a sheet is pulled down, in px. */
    val pulled: Float get() = read(if (held) pulledThen else pulledThen * (1f - ease(sinceLetGo / 0.25f)))

    /** Seconds it has been opening, for the rows of a menu. */
    val openFor: Float get() = read(opened)

    /** Seconds since it turned back to its button; 0 when it only fades. */
    val closingFor: Float get() = read(if (opens || fades) 0f else since)

    /** What is behind it goes back this far: 1 = the page is there. */
    val part: Float get() = read(if (fades) 0f else arrived)

    /** How far it has come, whichever way it does it. */
    val share: Float get() = arrived * alpha

    /** Nothing is seen beside it. */
    val fills: Boolean get() = read(opens && alpha >= 0.999f && back <= 0f && pulled <= 0f && arrived >= 0.998f)

    private val arrived: Float get() = min(wideMove.at, highMove.at).coerceIn(0f, 1f)

    /** In any case, whatever the value depends on: who reads it has to hear of the next frame. */
    private fun read(value: Float): Float {
        frame.intValue
        return value
    }

    private fun read(value: Boolean): Boolean {
        frame.intValue
        return value
    }

    /** A new way, from where it is. */
    fun turn(opens: Boolean, fades: Boolean) {
        val wasGone = !this.opens && wideMove.at == 0f && highMove.at == 0f
        // One that was fading away comes back the same way.
        val onlyFades = fades || opens && this.fades && !wasGone
        pageThen = page
        faceThen = face
        squareThen = square
        solidThen = solid
        fadeThen = if (wasGone && fades) 0f else alpha
        this.opens = opens
        this.fades = onlyFades
        since = 0f
        if (wasGone) opened = 0f
        // It is there at once, and only gets visible.
        if (opens && fades) arrive()
        letGo()
        frame.intValue++
    }

    /** It is there without having come: a finger pulls the page up. */
    fun stand() {
        opens = true
        fades = false
        since = LONG_AGO
        fadeThen = 1f
        arrive()
        frame.intValue++
    }

    private fun arrive() {
        wideMove.rest(1f)
        highMove.rest(1f)
        pageThen = 1f
        faceThen = 0f
        squareThen = 1f
        solidThen = 1f
        opened = LONG_AGO
    }

    /** It is gone. */
    fun rest() {
        wideMove.rest(0f)
        highMove.rest(0f)
        opens = false
        fades = false
        since = 0f
        pageThen = 0f
        faceThen = 1f
        squareThen = 0f
        solidThen = 0f
        fadeThen = 1f
        backThen = 0f
        pulledThen = 0f
        held = false
        opened = 0f
        frame.intValue++
    }

    /** A back gesture: 0 = it just began, 1 = the finger can go no further. It needs no frames of its own. */
    fun follow(back: Float, side: Float) {
        held = true
        backThen = back.coerceIn(0f, 1f)
        this.side = side
        frame.intValue++
    }

    /** A sheet follows the finger down, and no further up than it stands. */
    fun pull(by: Float) {
        pulledThen = max(0f, pulled + by)
        held = true
        frame.intValue++
    }

    /** The finger is gone: what it did goes back to nothing, from here. */
    fun letGo() {
        if (!held) return
        held = false
        sinceLetGo = 0f
        frame.intValue++
    }

    /** One frame. False once it has arrived. */
    fun advance(seconds: Float): Boolean {
        // A late frame moves on by a short step instead of skipping the motion.
        val time = seconds.coerceIn(0f, LONGEST_FRAME)
        since += time
        sinceLetGo += time
        if (opens) opened += time
        val to = if (opens) 1f else 0f
        if (!fades) {
            wideMove.step(time, to, WindowMath.wideSpring(kind, opens))
            highMove.step(time, to, WindowMath.highSpring(kind, opens))
        }
        frame.intValue++
        if (!held && sinceLetGo < 0.3f && (backThen > 0f || pulledThen > 0f)) return true
        if (fades) {
            if (since < FADE_S) return true
        } else {
            if (!wideMove.isAt(to) || !highMove.isAt(to)) return true
            if (since < TURN_S) return true
            if (opens && kind != WindowKind.PAGE && opened < ROWS_S) return true
        }
        if (!fades) {
            wideMove.rest(to)
            highMove.rest(to)
        }
        return false
    }

    private companion object {
        const val FADE_S = 0.2f
        const val CORNERS_S = 0.09f

        /** What fades is through with it after this long, both ways. */
        const val TURN_S = 0.4f

        /** The last row of a menu has come up. */
        const val ROWS_S = 0.95f
        const val LONG_AGO = 20f
        const val LONGEST_FRAME = 0.04f
    }
}

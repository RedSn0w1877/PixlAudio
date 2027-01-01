package com.theveloper.pixelplay.presentation.components.newlook.icons

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The curves the icons move on, over the seconds since a tap. All of them stand still before the tap and
 * come to rest after it, so what several taps do can simply be added up: a second tap goes on from where
 * the icon is, at the speed it has. No Android, tested in IconMathTest.
 */
internal object IconMath {
    /** After this long everything has come to rest. */
    private const val LONG_AGO = 20f

    /** From 0 to 1 on a spring. */
    fun spring(seconds: Float, damping: Float, stiffness: Float): Float {
        if (seconds <= 0f) return 0f
        if (seconds > LONG_AGO) return 1f
        val speed = sqrt(stiffness)
        if (damping >= 1f) return 1f - exp(-speed * seconds) * (1f + speed * seconds)
        val swing = speed * sqrt(1f - damping * damping)
        return 1f - exp(-damping * speed * seconds) * (cos(swing * seconds) + damping * speed / swing * sin(swing * seconds))
    }

    /** Swings around 0 and dies away. */
    fun wobble(seconds: Float, size: Float, decay: Float, speed: Float): Float =
        if (seconds <= 0f || seconds > LONG_AGO) 0f else size * exp(-decay * seconds) * sin(speed * seconds)

    /** From 0 to 1 and no further, soft at both ends. */
    fun ease(part: Float): Float {
        val t = part.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun mix(from: Float, to: Float, part: Float): Float = from + (to - from) * part
}

/** The moments of the last few taps, on the clock of an [IconMotion]. */
internal class IconTaps {
    private val at = FloatArray(KEPT)
    var count = 0
        private set

    fun add(time: Float) {
        if (count == KEPT) {
            at.copyInto(at, 0, 1)
            count--
        }
        at[count++] = time
    }

    fun clear() {
        count = 0
    }

    operator fun get(i: Int): Float = at[i]

    private companion object {
        /** More taps than fit into the time an icon moves. */
        const val KEPT = 8
    }
}

/**
 * Which of its pictures an icon shows, and when it turned from one into another: a heart that was filled,
 * "Play" that became "Pause".
 */
internal class IconTurns(first: Int) {
    private val at = FloatArray(KEPT)
    private val from = IntArray(KEPT)
    private val to = IntArray(KEPT)
    private var count = 0

    /** What was there before the first turn that is still kept. */
    private var before = first
    var current = first
        private set

    /** It is there, without having turned into it. */
    fun rest(icon: Int) {
        before = icon
        current = icon
        count = 0
    }

    fun add(icon: Int, time: Float) {
        if (count == KEPT) {
            before = to[0]
            at.copyInto(at, 0, 1)
            from.copyInto(from, 0, 1)
            to.copyInto(to, 0, 1)
            count--
        }
        at[count] = time
        from[count] = current
        to[count] = icon
        count++
        current = icon
    }

    /**
     * How much of [icon] is there at [now], 0 to 1: it comes on the curve [comes] and goes on [goes], both
     * over the seconds since the turn. [comes] is also told what it turned from.
     */
    fun share(icon: Int, now: Float, comes: (Float, Int) -> Float, goes: (Float) -> Float): Float {
        var share = if (before == icon) 1f else 0f
        for (i in 0 until count) {
            if (to[i] == icon) share += comes(now - at[i], from[i])
            if (from[i] == icon) share -= goes(now - at[i])
        }
        return share
    }

    private companion object {
        const val KEPT = 6
    }
}

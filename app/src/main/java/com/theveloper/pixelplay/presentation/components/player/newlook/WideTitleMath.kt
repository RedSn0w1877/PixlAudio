package com.theveloper.pixelplay.presentation.components.player.newlook

import com.theveloper.pixelplay.ui.theme.FlexAxis
import com.theveloper.pixelplay.ui.theme.FlexMath
import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sqrt

/** One line of the player's title, ready to be set. */
internal data class WideLine(
    val text: String,
    val sizeSp: Float,
    /** The font's width axis, whole units. */
    val axis: Float,
    /** The font's weight axis. */
    val weight: Float,
    /** Sideways scale on top of the axis, so the line ends exactly at the edge. */
    val stretch: Float,
    /** Too short for the width even so: it stands at the start edge, above the artist. */
    val short: Boolean = false,
    /** Too long even at the smallest size: the end fades out. */
    val overflows: Boolean = false,
)

/** Measures one line without any [WideLine.stretch], in the same unit as the width to fill. */
internal fun interface LineRuler {
    fun width(text: String, sizeSp: Float, axis: Float, weight: Float): Float
}

/**
 * The title of the new player: every song gets the same letter height, and as good as all of them the
 * same full width, only the letters get wider or narrower. Pure, so the rules can be tested without a font.
 *
 * 1. The widest cut that still fits one line.
 * 2. The widest cut is too short: scaled sideways, and lighter, so the stems do not get fat. Not beyond
 *    [MAX_STRETCH]: "505" or "Ivy" would only look funny, so they end before the edge.
 * 3. The narrowest cut is too long: two lines at a word gap, each filling the width.
 * 4. A line is still too long: smaller, but never under [MIN_SIZE_SP]. After that its end fades.
 */
internal object WideTitleMath {
    const val SIZE_SP = 48f
    const val MIN_SIZE_SP = 26f
    const val WEIGHT = 830f

    /** "Kill Bill" (1.59) is as far as letters are pulled. */
    const val MAX_STRETCH = 1.6f

    private const val WEIGHT_ROUNDS = 7
    private val Gaps = Regex("[\\s\\p{Z}]+")

    fun fit(title: String, available: Float, ruler: LineRuler): List<WideLine> {
        val text = title.replace(Gaps, " ").trim()
        if (text.isEmpty() || available <= 0f) {
            return listOf(WideLine(text, SIZE_SP, FlexAxis.WDTH_DEFAULT, WEIGHT, 1f))
        }
        val narrow = ruler.width(text, SIZE_SP, FlexAxis.WDTH_MIN, WEIGHT)
        val halves = if (narrow > available) split(text) else null
        return halves?.map { half ->
            fitLine(half, available, ruler.width(half, SIZE_SP, FlexAxis.WDTH_MIN, WEIGHT), ruler)
        } ?: listOf(fitLine(text, available, narrow, ruler))
    }

    /** Wide letters look heavier than they are, so the weight goes down as the line is stretched. */
    fun weightFor(stretch: Float): Float =
        FlexMath.snap(WEIGHT / sqrt(stretch.coerceIn(1f, MAX_STRETCH)), FlexAxis.WGHT_STEP, FlexAxis.WGHT_STEP, WEIGHT)

    /** The two halves with the most equal letter counts, or null when there is no place to break. */
    fun split(text: String): List<String>? {
        var best = -1
        for (i in text.indices) {
            if (text[i] == ' ' && (best < 0 || abs(text.length - 1 - 2 * i) < abs(text.length - 1 - 2 * best))) best = i
        }
        if (best >= 0) return listOf(text.substring(0, best), text.substring(best + 1))
        // Japanese or Chinese has no word gaps, but may break between most signs.
        val breaks = BreakIterator.getLineInstance()
        breaks.setText(text)
        var at = breaks.next()
        while (at != BreakIterator.DONE && at < text.length) {
            if (best < 0 || abs(text.length - 2 * at) < abs(text.length - 2 * best)) best = at
            at = breaks.next()
        }
        return if (best > 0) listOf(text.substring(0, best), text.substring(best)) else null
    }

    private fun fitLine(text: String, available: Float, narrow: Float, ruler: LineRuler): WideLine {
        if (narrow > available) return shrink(text, available, narrow, ruler)
        val wide = ruler.width(text, SIZE_SP, FlexAxis.WDTH_MAX, WEIGHT)
        if (wide <= available) return stretch(text, available, wide, ruler)

        // The widest whole unit that fits. The width grows almost evenly with the axis, so a guess on
        // the straight line between the two known ends lands next to the answer.
        var lo = FlexAxis.WDTH_MIN
        var loWidth = narrow
        var hi = FlexAxis.WDTH_MAX
        var hiWidth = wide
        while (hi - lo > 1f) {
            val guess = floor(lo + (available - loWidth) * (hi - lo) / (hiWidth - loWidth)).coerceIn(lo + 1f, hi - 1f)
            val width = ruler.width(text, SIZE_SP, guess, WEIGHT)
            if (width <= available) {
                lo = guess
                loWidth = width
            } else {
                hi = guess
                hiWidth = width
            }
        }
        return WideLine(text, SIZE_SP, lo, WEIGHT, available / loWidth)
    }

    private fun stretch(text: String, available: Float, wide: Float, ruler: LineRuler): WideLine {
        if (wide <= 0f) return WideLine(text, SIZE_SP, FlexAxis.WDTH_MAX, WEIGHT, 1f)
        // A lighter cut is a little narrower, which needs more stretch, which wants a lighter cut.
        var weight = WEIGHT
        var width = wide
        for (round in 0 until WEIGHT_ROUNDS) {
            val next = weightFor(available / width)
            if (next == weight) break
            weight = next
            width = ruler.width(text, SIZE_SP, FlexAxis.WDTH_MAX, weight)
        }
        val needed = available / width
        return WideLine(text, SIZE_SP, FlexAxis.WDTH_MAX, weight, min(needed, MAX_STRETCH), short = needed > MAX_STRETCH)
    }

    private fun shrink(text: String, available: Float, narrow: Float, ruler: LineRuler): WideLine {
        var size = SIZE_SP
        var width = narrow
        // Measured again each time: with large system text a smaller size shrinks by less than it says.
        while (width > available && size > MIN_SIZE_SP) {
            size = floor(size * available / width).coerceIn(MIN_SIZE_SP, size - 1f)
            width = ruler.width(text, size, FlexAxis.WDTH_MIN, WEIGHT)
        }
        val overflows = width > available
        return WideLine(text, size, FlexAxis.WDTH_MIN, WEIGHT, if (overflows) 1f else available / width, overflows = overflows)
    }
}

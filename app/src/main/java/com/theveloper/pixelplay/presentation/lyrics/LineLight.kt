package com.theveloper.pixelplay.presentation.lyrics

import kotlin.math.max

/**
 * One timed piece of a line on one visible row, in reading order. [left] and [right] are the edges of
 * its letters in px. A syllable that wraps gives one span per row, each with its share of the time.
 */
internal class LightSpan(
    val row: Int,
    val startMs: Long,
    val endMs: Long,
    val left: Float,
    val right: Float,
    val rtl: Boolean,
    /** Letters of the piece, and of the word it belongs to (see [LineLight.letterCount]). */
    val letters: Int,
    val wordLetters: Int,
    val endsWord: Boolean,
)

/**
 * The light that fills a word-synced line: **one** soft edge per visible row. Its front (the first light)
 * runs evenly through each syllable and hands over to the next one without stopping, so it is never faster
 * than the singing asks for. The text [edgePx] behind the front is fully lit.
 *
 * With one edge per syllable the edge had to come in and leave inside every syllable, which made it run up
 * to 2.4 times too fast and wait at each end (Hoa, 2026-12-30: "very skippy/jumpy").
 *
 * A row is one run, except that a pause longer than [MAX_PAUSE_MS] (or a change of reading direction) starts
 * a new one: the word before the pause is finished as at the end of a row, and the next word starts dark.
 * Each letter belongs to one run only.
 *
 * Built once per line; [update] and everything after it work on primitive arrays and allocate nothing.
 */
internal class LineLight private constructor(
    /** Anchors of run `r`: `firstAnchor[r]` until `firstAnchor[r + 1]`. */
    private val firstAnchor: IntArray,
    private val times: LongArray,
    /** Where the front is at each anchor, in reading direction: x, or -x right to left. */
    private val marks: FloatArray,
    private val rtl: BooleanArray,
    /** The run of each span. */
    val runOf: IntArray,
    val edgePx: Float,
) {
    val runCount: Int get() = rtl.size
    private val fronts = FloatArray(rtl.size)

    /** Moves every front to [tMs]. Call once per draw, before the reads below. */
    fun update(tMs: Long) {
        for (r in fronts.indices) fronts[r] = markAt(r, tMs)
    }

    /** Where the first light of run [r] is, in px. */
    fun frontPx(r: Int): Float = if (rtl[r]) -fronts[r] else fronts[r]

    /** Left end of the soft edge of run [r] in px; the edge is [edgePx] wide. */
    fun edgeLeftPx(r: Int): Float = if (rtl[r]) -fronts[r] else fronts[r] - edgePx

    /** How far letters between [left] and [right] px are lit by run [r]: [DARK], [EDGE] or [LIT]. */
    fun phase(r: Int, left: Float, right: Float): Int {
        val front = fronts[r]
        val start = if (rtl[r]) -right else left
        val end = if (rtl[r]) -left else right
        return when {
            front <= start -> DARK
            front - edgePx >= end -> LIT
            else -> EDGE
        }
    }

    /** Light at [xPx] in run [r], 0 (unsung) to 1 (sung): what the gradient draws. */
    fun brightness(r: Int, xPx: Float): Float {
        val x = if (rtl[r]) -xPx else xPx
        return ((fronts[r] - x) / edgePx).coerceIn(0f, 1f)
    }

    private fun markAt(r: Int, tMs: Long): Float {
        var low = firstAnchor[r]
        var high = firstAnchor[r + 1] - 1
        if (tMs <= times[low]) return marks[low]
        if (tMs >= times[high]) return marks[high]
        while (high - low > 1) {
            val mid = (low + high) ushr 1
            if (times[mid] <= tMs) low = mid else high = mid
        }
        val part = (tMs - times[low]).toFloat() / (times[high] - times[low]).toFloat()
        return marks[low] + (marks[high] - marks[low]) * part
    }

    companion object {
        const val DARK = 0
        const val LIT = 1
        const val EDGE = 2

        /** The light, the lift and the glow run this far ahead of the sound, as in the original. */
        const val HEAD_START_MS = 100L

        /** A longer silence inside a row ends the run. */
        const val MAX_PAUSE_MS = 120L

        /** Syllables that overlap by up to this much meet in the middle; more than that starts a new run. */
        const val MAX_OVERLAP_MS = 40L

        // How much of the edge lies past the end of a syllable when it has been sung.
        const val LEAD_RUN_END = 1f
        const val LEAD_SHORT_WORD = 0.5f
        const val LEAD_SHORT_SYLLABLE = 0.25f
        const val LEAD = 0.12f

        /** Words and syllables of up to this many letters count as short. */
        const val SHORT_LETTERS = 2

        fun lead(endsRun: Boolean, letters: Int, wordLetters: Int, endsWord: Boolean): Float = when {
            endsRun -> LEAD_RUN_END
            wordLetters <= SHORT_LETTERS -> LEAD_SHORT_WORD
            !endsWord && letters <= SHORT_LETTERS -> LEAD_SHORT_SYLLABLE
            else -> LEAD
        }

        /** Letters in `text[from, to)`: marks that sit on a letter count with it, a pair of surrogates is one. */
        fun letterCount(text: CharSequence, from: Int, to: Int): Int {
            var n = 0
            var i = from
            while (i < to) {
                val code = Character.codePointAt(text, i)
                when (Character.getType(code)) {
                    Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(),
                    Character.ENCLOSING_MARK.toInt(), Character.FORMAT.toInt() -> Unit
                    else -> if (!Character.isWhitespace(code)) n++
                }
                i += Character.charCount(code)
            }
            return n
        }

        fun build(spans: List<LightSpan>, edgePx: Float): LineLight {
            val n = spans.size
            var inOrder = true
            for (i in 1 until n) {
                if (spans[i].startMs < spans[i - 1].startMs || spans[i].endMs < spans[i - 1].endMs) inOrder = false
            }
            fun start(s: LightSpan) = if (s.rtl) -s.right else s.left
            fun end(s: LightSpan) = if (s.rtl) -s.left else s.right

            /** Whether span [i] goes on with the run of the span before it. */
            fun continues(i: Int): Boolean {
                if (i <= 0 || i >= n || !inOrder) return false
                val before = spans[i - 1]
                val span = spans[i]
                return span.row == before.row && span.rtl == before.rtl &&
                    span.startMs - before.endMs in -MAX_OVERLAP_MS..MAX_PAUSE_MS &&
                    // Two numbers in an Arabic line read left to right, but the second stands left of the first.
                    start(span) >= start(before)
            }

            val firstAnchor = IntArray(n + 1)
            val rtl = BooleanArray(n)
            val runOf = IntArray(n)
            val times = LongArray(2 * n)
            val marks = FloatArray(2 * n)
            var runs = 0
            var a = 0 // anchors so far
            for (i in 0 until n) {
                val span = spans[i]
                if (!continues(i)) {
                    firstAnchor[runs] = a
                    rtl[runs] = span.rtl
                    runs++
                    times[a] = span.startMs
                    marks[a] = start(span)
                    a++
                } else if (span.startMs > times[a - 1]) {
                    // The light waits for the next syllable.
                    times[a] = span.startMs
                    marks[a] = marks[a - 1]
                    a++
                } else if (span.startMs < spans[i - 1].endMs) {
                    times[a - 1] = max((spans[i - 1].endMs + span.startMs) / 2, times[a - 2] + 1L)
                }
                runOf[i] = runs - 1
                val endsRun = !continues(i + 1)
                // The gap between two words is filled with the word before it.
                val target = if (span.endsWord && !endsRun) max(end(span), start(spans[i + 1])) else end(span)
                times[a] = max(span.endMs, times[a - 1] + 1L)
                marks[a] = max(marks[a - 1], target + edgePx * lead(endsRun, span.letters, span.wordLetters, span.endsWord))
                a++
            }
            firstAnchor[runs] = a
            return LineLight(
                firstAnchor.copyOf(runs + 1), times.copyOf(a), marks.copyOf(a), rtl.copyOf(runs), runOf, edgePx.coerceAtLeast(1f),
            )
        }
    }
}

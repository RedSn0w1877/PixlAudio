package com.theveloper.pixelplay.presentation.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one light of a row: how fast it runs, where it waits, and that no letter ever flickers. */
class LineLightTest {

    private val edge = 28.7f

    /** One timed piece; a trailing space ends the word. */
    private class Sung(val text: String, val ms: Long, val row: Int = 0, val pauseBefore: Long = 0L)

    /** Letters 17 px wide, 8 px between words, 390 px wide rows starting at 24. */
    private fun spans(vararg pieces: Sung, startMs: Long = 1_000L): List<LightSpan> {
        val out = ArrayList<LightSpan>()
        var t = startMs
        var x = 24f
        var row = 0
        var i = 0
        while (i < pieces.size) {
            var end = i
            while (!pieces[end].text.endsWith(" ") && end + 1 < pieces.size) end++
            val word = (i..end).sumOf { pieces[it].text.trim().length }
            for (k in i..end) {
                val p = pieces[k]
                if (p.row != row) {
                    row = p.row
                    x = 24f
                }
                t += p.pauseBefore
                val letters = p.text.trim().length
                out += LightSpan(row, t, t + p.ms, x, x + 17f * letters, false, letters, word, endsWord = k == end)
                x += 17f * letters + if (k == end) 8f else 0f
                t += p.ms
            }
            i = end + 1
        }
        return out
    }

    private fun mirrored(spans: List<LightSpan>) = spans.map {
        LightSpan(it.row, it.startMs, it.endMs, 390f - it.right, 390f - it.left, true, it.letters, it.wordLetters, it.endsWord)
    }

    private fun light(spans: List<LightSpan>) = LineLight.build(spans, edge)

    private fun LineLight.frontAt(tMs: Long, run: Int = 0): Float {
        update(tMs)
        return frontPx(run)
    }

    /** "Paper lanterns / drifting over the bay" with the times of the film. */
    private val film = spans(
        Sung("Pa", 200), Sung("per ", 190), Sung("lan", 270), Sung("terns ", 360),
        Sung("drif", 220, row = 1), Sung("ting ", 250, row = 1), Sung("o", 180, row = 1), Sung("ver ", 270, row = 1),
        Sung("the ", 170, row = 1), Sung("bay", 1_900, row = 1),
    )

    /** "I love wearing colors the way it makes / me feel": short words, long and short pieces next to each other. */
    private val colors = spans(
        Sung("I ", 180), Sung("love ", 260), Sung("wear", 220), Sung("ing ", 170), Sung("co", 200), Sung("lors ", 620),
        Sung("the ", 170, row = 1, pauseBefore = 250), Sung("way ", 500, row = 1), Sung("it ", 160, row = 1),
        Sung("makes ", 520, row = 1), Sung("me ", 200, row = 2), Sung("feel", 850, row = 2),
    )

    // ---- one light per row -----------------------------------------------------------------------

    @Test
    fun everyRowHasOneLight_thatStartsAtItsFirstLetter() {
        val l = light(film)
        assertEquals(2, l.runCount)
        assertEquals(listOf(0, 0, 0, 0, 1, 1, 1, 1, 1, 1), l.runOf.toList())
        assertEquals(24f, l.frontAt(0, run = 0), 1e-4f)
        assertEquals(24f, l.frontAt(film[0].startMs, run = 0), 1e-4f)
        // The second row stays dark until its own first syllable.
        assertEquals(24f, l.frontAt(film[4].startMs, run = 1), 1e-4f)
        // At the end of a row the whole edge has left the last letter.
        assertEquals(film[3].right + edge, l.frontAt(film[3].endMs, run = 0), 1e-3f)
        assertEquals(film[9].right + edge, l.frontAt(1_000_000L, run = 1), 1e-3f)
    }

    @Test
    fun howFarTheEdgeRunsAhead_dependsOnThePiece() {
        assertEquals(1f, LineLight.lead(endsRun = true, letters = 1, wordLetters = 1, endsWord = true), 0f)
        assertEquals(0.5f, LineLight.lead(endsRun = false, letters = 2, wordLetters = 2, endsWord = true), 0f)
        assertEquals(0.5f, LineLight.lead(endsRun = false, letters = 1, wordLetters = 2, endsWord = false), 0f)
        assertEquals(0.25f, LineLight.lead(endsRun = false, letters = 2, wordLetters = 6, endsWord = false), 0f)
        assertEquals(0.12f, LineLight.lead(endsRun = false, letters = 2, wordLetters = 6, endsWord = true), 0f)
        assertEquals(0.12f, LineLight.lead(endsRun = false, letters = 3, wordLetters = 6, endsWord = false), 0f)

        val l = light(film)
        // "Pa": inside its word, so its own end counts. "per": the gap to "lanterns" belongs to it.
        assertEquals(film[0].right + 0.25f * edge, l.frontAt(film[0].endMs), 1e-3f)
        assertEquals(film[2].left + 0.12f * edge, l.frontAt(film[1].endMs), 1e-3f)
        val c = light(colors)
        assertEquals(colors[1].left + 0.5f * edge, c.frontAt(colors[0].endMs), 1e-3f)
        assertEquals(colors[5].right + edge, c.frontAt(colors[5].endMs), 1e-3f)
    }

    // ---- speed and calm --------------------------------------------------------------------------

    @Test
    fun theLightIsNeverFasterThanTheSyllableNeeds() {
        for (song in listOf(film, colors)) {
            val l = light(song)
            for ((i, s) in song.withIndex()) {
                val next = song.getOrNull(i + 1)?.takeIf { it.row == s.row }
                val firstOfRow = i == 0 || song[i - 1].row != s.row
                if (next == null) continue // the row has to be finished here
                val way = (if (s.endsWord) next.left else s.right) - s.left
                // Only a row that opens with a word of one or two letters needs a little more: there is no light before it.
                val ahead = if (firstOfRow && s.wordLetters <= 2) 0.5f else 0.38f
                val most = (way + ahead * edge) / (s.endMs - s.startMs)
                var before = l.frontAt(s.startMs, l.runOf[i])
                for (t in s.startMs + 1..s.endMs) {
                    val now = l.frontAt(t, l.runOf[i])
                    assertTrue("piece $i at $t: ${now - before} > $most", now - before <= most + 1e-3f)
                    before = now
                }
            }
        }
    }

    @Test
    fun theLightRunsEvenly_whereItUsedToRaceAndWait() {
        // Four syllables of 40 px in 250 ms each: one edge per syllable ran (40 + 28.7) / 40 = 1.7 times too fast.
        val even = List(4) { LightSpan(0, 250L * it, 250L * (it + 1), 40f * it, 40f * (it + 1), false, 3, 12, endsWord = it == 3) }
        val l = light(even)
        val pace = 40f / 250f
        for (t in 251L..749L) {
            val step = l.frontAt(t + 1) - l.frontAt(t)
            assertEquals("at $t", pace, step, pace * 0.01f)
        }
    }

    @Test
    fun noPixelEverDims_orJumps() {
        for (song in listOf(film, colors, mirrored(film), mirrored(colors))) {
            val l = light(song)
            val columns = song.flatMapIndexed { i, s ->
                (0..((s.right - s.left).toInt())).map { l.runOf[i] to s.left + it }
            }
            val before = FloatArray(columns.size)
            // Fastest row end of these songs: a word and its whole edge within its own time.
            val most = song.maxOf { (it.right - it.left + 8f + edge) / (it.endMs - it.startMs) } / edge
            for (t in song.first().startMs - 50..song.last().endMs + 50) {
                l.update(t)
                columns.forEachIndexed { c, (run, x) ->
                    val now = l.brightness(run, x)
                    assertTrue("dimmed at $t", now >= before[c])
                    assertTrue("jumped by ${now - before[c]} at $t", now - before[c] <= most + 1e-4f)
                    before[c] = now
                }
            }
            assertTrue("something stayed dark", before.all { it > 0.9999f })
        }
    }

    @Test
    fun solidAndSoftLettersMeetWithoutAStep() {
        val l = light(colors)
        for (t in 900L..5_500L) {
            l.update(t)
            colors.forEachIndexed { i, s ->
                val run = l.runOf[i]
                when (l.phase(run, s.left, s.right)) {
                    LineLight.DARK -> assertEquals(0f, maxOf(l.brightness(run, s.left), l.brightness(run, s.right)), 0f)
                    LineLight.LIT -> assertEquals(1f, minOf(l.brightness(run, s.left), l.brightness(run, s.right)), 1e-5f)
                }
            }
        }
    }

    // ---- pauses, overlaps, disorder --------------------------------------------------------------

    @Test
    fun aShortPauseOnlyHoldsTheLight() {
        val s = spans(Sung("hold ", 300), Sung("on ", 300, pauseBefore = 120), Sung("tight", 400))
        val l = light(s)
        assertEquals(1, l.runCount)
        assertEquals(l.frontAt(s[0].endMs), l.frontAt(s[1].startMs), 0f)
        assertTrue(l.frontAt(s[1].startMs + 20) > l.frontAt(s[1].startMs))
    }

    @Test
    fun aLongPauseFinishesTheWord_andTheNextStartsDark() {
        val s = spans(Sung("hold ", 300), Sung("on ", 300, pauseBefore = 121), Sung("tight", 400))
        val l = light(s)
        assertEquals(listOf(0, 1, 1), l.runOf.toList())
        l.update(s[0].endMs)
        assertEquals(1f, l.brightness(0, s[0].right), 1e-5f)
        l.update(s[1].startMs)
        assertEquals(LineLight.LIT, l.phase(0, s[0].left, s[0].right))
        assertEquals(LineLight.DARK, l.phase(1, s[1].left, s[1].right))
        l.update(s[1].startMs + 40)
        assertEquals(LineLight.EDGE, l.phase(1, s[1].left, s[1].right))
    }

    @Test
    fun aSmallOverlapMeetsInTheMiddle_aLargerOneRunsOnItsOwn() {
        val a = LightSpan(0, 1_000, 1_300, 0f, 60f, false, 4, 4, true)
        fun b(start: Long) = LightSpan(0, start, 1_700, 68f, 130f, false, 4, 4, true)

        val joined = light(listOf(a, b(1_260)))
        assertEquals(1, joined.runCount)
        assertEquals(68f + 0.12f * edge, joined.frontAt(1_280), 1e-3f)
        assertTrue(joined.frontAt(1_281) > joined.frontAt(1_280))

        assertEquals(2, light(listOf(a, b(1_259))).runCount)
    }

    @Test
    fun timesOutOfOrder_giveEverySyllableItsOwnLight() {
        val s = listOf(
            LightSpan(0, 1_000, 1_300, 0f, 60f, false, 4, 4, true),
            LightSpan(0, 1_600, 1_900, 68f, 130f, false, 4, 4, true),
            LightSpan(0, 1_300, 1_600, 138f, 200f, false, 4, 4, true),
        )
        val l = light(s)
        assertEquals(listOf(0, 1, 2), l.runOf.toList())
        l.update(1_600)
        assertEquals(LineLight.LIT, l.phase(2, 138f, 200f))
        assertEquals(LineLight.DARK, l.phase(1, 68f, 130f))
    }

    @Test
    fun syllablesWithTheSameTime_neverStopTheLight() {
        val s = List(4) { LightSpan(0, 1_000, 1_020, 30f * it, 30f * it + 24f, false, 2, 2, true) }
        val l = light(s)
        var before = l.frontAt(990)
        for (t in 991L..1_100L) {
            val now = l.frontAt(t)
            assertTrue(now.isFinite() && now >= before)
            before = now
        }
        assertEquals(114f + edge, before, 1e-3f)
    }

    // ---- direction -------------------------------------------------------------------------------

    @Test
    fun rightToLeft_isTheMirrorImage() {
        val ltr = light(colors)
        val rtl = light(mirrored(colors))
        for (t in 900L..5_500L step 7) {
            ltr.update(t)
            rtl.update(t)
            for (run in 0 until ltr.runCount) {
                assertEquals(390f - ltr.frontPx(run), rtl.frontPx(run), 1e-2f)
                // The lit side is the other one, so the edge starts at the front instead of ending there.
                assertEquals(ltr.frontPx(run) - edge, ltr.edgeLeftPx(run), 1e-3f)
                assertEquals(rtl.frontPx(run), rtl.edgeLeftPx(run), 1e-3f)
            }
        }
    }

    @Test
    fun aChangeOfDirection_startsANewLight() {
        val mixed = listOf(
            LightSpan(0, 0, 300, 200f, 300f, true, 4, 4, true),
            LightSpan(0, 300, 600, 60f, 120f, false, 2, 2, true),
            LightSpan(0, 600, 900, 128f, 190f, false, 4, 4, true),
            LightSpan(0, 900, 1_200, 0f, 50f, true, 3, 3, true),
        )
        assertEquals(listOf(0, 1, 1, 2), light(mixed).runOf.toList())
        // Two numbers in an Arabic line: each reads left to right, the second stands left of the first.
        val numbers = listOf(
            LightSpan(0, 0, 300, 200f, 240f, false, 2, 2, true),
            LightSpan(0, 300, 600, 150f, 190f, false, 2, 2, true),
        )
        assertEquals(2, light(numbers).runCount)
    }

    // ---- letters and cost ------------------------------------------------------------------------

    @Test
    fun letters_countMarksWithTheirLetter() {
        fun count(text: String) = LineLight.letterCount(text, 0, text.length)
        assertEquals(2, count("oh"))
        assertEquals(3, count("oh,"))
        assertEquals(1, count("e\u0301"))
        assertEquals(1, count("\uD83C\uDFB5"))
        assertEquals(2, count(" me "))
        assertEquals(0, count(""))
        assertEquals(2, LineLight.letterCount("colors", 0, 2))
    }

    @Test
    fun aFrameOfLightAllocatesNothing() {
        val l = light(film)
        val threads = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val me = Thread.currentThread().threadId()
        var sum = 0f
        fun frames() {
            for (t in 1_000L..6_000L) {
                l.update(t)
                for (i in film.indices) {
                    val run = l.runOf[i]
                    sum += l.phase(run, film[i].left, film[i].right) + l.edgeLeftPx(run)
                    sum += EmphasisMath.glowLevel((t - film[i].startMs).toFloat(), 500f, EmphasisMath.PUMP_PERIOD_MS)
                }
            }
        }
        frames()
        threads.getThreadAllocatedBytes(me)
        val before = threads.getThreadAllocatedBytes(me)
        frames()
        val used = threads.getThreadAllocatedBytes(me) - before
        assertTrue("5001 frames used $used bytes ($sum)", used < 5_000L)
    }
}

package com.theveloper.pixelplay.presentation.lyrics.model

import com.theveloper.pixelplay.data.lyrics.sync.LyricsTapSync
import com.theveloper.pixelplay.data.lyrics.sync.SyncDraft
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.LyricsDoc
import com.theveloper.pixelplay.data.model.SyncedLine
import com.theveloper.pixelplay.data.model.SyncedWord
import com.theveloper.pixelplay.data.model.TimedLine
import com.theveloper.pixelplay.data.model.TimedSyllable
import com.theveloper.pixelplay.data.network.lyrics.WordSyncTranspilers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which syllables get the small pump of light, and how strong it is. */
class SungPumpTest {

    private fun line(startMs: Long, vararg pieces: Pair<String, Long>): TimedLine {
        var t = startMs
        val syllables = pieces.map { (text, ms) -> TimedSyllable(t, ms, text).also { t += ms } }
        return TimedLine(startMs, t, syllables.joinToString("") { it.text }, syllables = syllables)
    }

    /** The owner's two examples in the middle of a song that is mostly sung quickly. */
    private fun song(): List<TimedLine> {
        val out = ArrayList<TimedLine>()
        val plain = longArrayOf(190, 170, 230, 160, 280, 210, 240, 150, 310, 200)
        for (k in 0 until 10) {
            out += line(k * 3_000L, *Array(plain.size) { "la " to plain[(it + k) % plain.size] + 3 * k })
        }
        out += line(30_000, "I " to 180, "love " to 260, "wear" to 220, "ing " to 170, "co" to 200, "lors" to 620)
        out += line(33_000, "the " to 170, "way " to 500, "it " to 160, "makes " to 520, "me " to 200, "feel" to 850)
        return out
    }

    private fun pumps(lines: List<TimedLine>): Map<String, Float> {
        val prepared = PreparedLyricsBuilder.build(LyricsDoc(lines = lines))!!
        return prepared.lines.flatMap { l -> l.syllables.orEmpty().filter { it.pump > 0f }.map { l.text.substring(it.charStart, it.charEnd) to it.pump } }
            .toMap()
    }

    @Test
    fun theOwnersExamples_andNothingElse() {
        val p = pumps(song())
        assertEquals(setOf("lors", "way", "makes", "feel"), p.keys)
        assertTrue(p.values.all { it in 0.12f..0.17f })
        // The longer it is held, the more light.
        assertTrue(p.getValue("feel") > p.getValue("lors") && p.getValue("lors") > p.getValue("makes"))
    }

    @Test
    fun withWordTimes_theWholeWordGetsIt() {
        val lines = song().map { l ->
            if (!l.text.startsWith("I love")) l
            else line(l.startMs, "I " to 180, "love " to 260, "wearing " to 390, "colors" to 820)
        }
        assertTrue("colors" in pumps(lines).keys)
    }

    @Test
    fun strengthGrowsSoftly_from12To17HundredthsAndNoFurther() {
        assertEquals(0.12f, SungPump.strength(1.6f), 1e-5f)
        assertEquals(0.145f, SungPump.strength(2.3f), 1e-5f)
        assertEquals(0.17f, SungPump.strength(3f), 1e-5f)
        assertEquals(0.17f, SungPump.strength(20f), 1e-5f)
        var before = 0f
        for (k in 160..320) {
            val now = SungPump.strength(k / 100f)
            assertTrue(now >= before)
            before = now
        }
    }

    @Test
    fun aPieceMustBeLongForItsSong() {
        fun strengths(vararg extra: Long) = SungPump.strengths(LongArray(40) { 200L + it % 5 } + extra).takeLast(extra.size)
        // 202 ms is usual here: 1.6 times that is 323 ms.
        assertEquals(listOf(true, true), strengths(324, 700).map { it > 0f })
        assertEquals(listOf(false), strengths(322).map { it > 0f })
        // Never under 0.30 s, however quick the song is.
        assertEquals(0f, SungPump.strengths(LongArray(40) { 100L } + 299L).last(), 0f)
        assertTrue(SungPump.strengths(LongArray(40) { 100L } + 300L).last() > 0f)
    }

    @Test
    fun atMostOnePieceInTwenty() {
        // A third of the song is held three times as long as the rest: that is its normal way of singing.
        val third = SungPump.strengths(LongArray(90) { if (it % 3 == 0) 600L else 200L })
        assertTrue(third.all { it == 0f })
        // Different lengths: only the longest twentieth.
        val many = SungPump.strengths(LongArray(100) { if (it < 60) 200L else 400L + it })
        assertEquals(5, many.count { it > 0f })
        assertTrue(many.drop(95).all { it > 0f })
    }

    /** Real timings with syllables: the pump is rare ("BARELY"), and every song has a few. */
    @Test
    fun inRealSongs_mostLinesHaveNone() {
        val counts = listOf("netease-featured-punctuation", "netease-punctuation", "netease-yrc-structure").map { name ->
            val raw = javaClass.getResourceAsStream("/lyrics/$name.yrc")!!.bufferedReader().use { it.readText() }
            val lines = PreparedLyricsBuilder.build(WordSyncTranspilers.yrc(raw)!!)!!.lines
            val with = lines.count { l -> l.syllables.orEmpty().any { it.pump > 0f } }
            assertTrue("$name: $with of ${lines.size} lines", with >= 3 && with <= 0.41f * lines.size)
            with to lines.size
        }
        assertTrue("$counts", counts.sumOf { it.first } <= 0.25f * counts.sumOf { it.second })
    }

    @Test
    fun shortOrEvenSongsHaveNone() {
        assertTrue(SungPump.strengths(LongArray(0)).isEmpty())
        assertTrue(SungPump.strengths(longArrayOf(200, 200, 200, 900)).all { it == 0f })
        assertTrue(SungPump.strengths(LongArray(200) { 380L + it % 20 }).all { it == 0f })
    }

    @Test
    fun anEndThatIsOnlyGuessed_getsNone() {
        // Without ends a word lasts until the next one starts, so the word before a breath would look long.
        val words = List(30) { SyncedWord(time = 1_000 + 250 * it + if (it > 20) 900 else 0, word = "w$it") }
        val prepared = PreparedLyricsBuilder.build(Lyrics(synced = listOf(SyncedLine(1_000, words.joinToString(" ") { it.word }, words))))!!
        assertTrue(prepared.lines.single().syllables!!.all { it.pump == 0f })
    }

    // ---- lyrics timed by tapping in the app ------------------------------------------------------

    /** Sixteen lines of five words, tapped about every 400 ms as a hand does it; [heldMs] holds a word down. */
    private fun tapped(heldMs: (Int) -> Long? = { null }): LyricsDoc {
        var draft: SyncDraft = LyricsTapSync.buildDraft(
            "song", "Title", "Artist", "Album", 240_000L, null, List(16) { "one two three four five" }.joinToString("\n"),
        ).draft!!
        var t = 1_000L
        for (word in 0 until 80) {
            draft = LyricsTapSync.tap(draft, t, 1f, 0).draft
            val held = heldMs(word)
            if (held != null) draft = LyricsTapSync.release(draft, word, t + held, 1f, 0)
            t += maxOf(380L + word * 37 % 60, (held ?: 0L) + 100)
        }
        return LyricsTapSync.toLyricsDoc(draft, 0).getOrThrow()
    }

    private fun pumpedWords(doc: LyricsDoc): List<Int> =
        PreparedLyricsBuilder.build(doc)!!.lines.flatMap { it.syllables.orEmpty() }.withIndex().filter { it.value.pump > 0f }.map { it.index }

    @Test
    fun anEvenlyTappedSong_getsNone() {
        val doc = tapped()
        assertEquals(emptyList<Int>(), pumpedWords(doc))
        // The same lengths from a source that heard them would pump the ends of lines, which are only guessed here.
        val heard = pumpedWords(doc.copy(metadata = doc.metadata.copy(source = "studio")))
        assertTrue("$heard", heard.isNotEmpty() && heard.all { it % 5 == 4 })
    }

    @Test
    fun aWordHeldWhileTapping_canGetIt() {
        // Two words of every line are held, three of them clearly longer; so is the end of a line, whose length never counts.
        val long = mapOf(6 to 900L, 38 to 950L, 61 to 1_000L)
        val doc = tapped { word -> long[word] ?: if (word % 5 == 1 || word % 5 == 3) 360L + word % 7 else if (word == 44) 1_500L else null }
        val pumped = pumpedWords(doc)
        assertTrue("$pumped", pumped.isNotEmpty() && pumped.all { it in long.keys })
    }
}

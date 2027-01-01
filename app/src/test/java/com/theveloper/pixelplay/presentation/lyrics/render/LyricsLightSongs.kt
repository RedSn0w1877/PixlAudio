package com.theveloper.pixelplay.presentation.lyrics.render

import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.LyricsDoc
import com.theveloper.pixelplay.data.model.TimedLine
import com.theveloper.pixelplay.data.model.TimedSyllable
import com.theveloper.pixelplay.data.model.Voice

/**
 * The two example songs of the films about the light in the lyrics (31 December 2026), with the films' own
 * syllable times, so a picture of the app can be put next to the same moment of a film. All text is made up.
 */
object LyricsLightSongs {

    /** Moments of the first film (even flow and the held word "bay"), in ms. */
    val FLOW_MOMENTS = longArrayOf(800, 1_000, 1_200, 1_500, 2_000, 2_600, 3_200, 3_800, 4_500)

    /** Moments of the second film (the small pump), in ms. */
    val PUMP_MOMENTS = longArrayOf(800, 1_500, 1_900, 2_100, 2_600, 2_800, 3_200, 3_400, 4_200, 4_500)

    /** @param parts text and length in ms; a leading `~` waits that long without singing. */
    private fun line(startMs: Long, vararg parts: Pair<String, Long>): TimedLine {
        var t = startMs
        val syllables = ArrayList<TimedSyllable>()
        for ((text, ms) in parts) {
            if (text != "~") syllables += TimedSyllable(t, ms, text)
            t += ms
        }
        return TimedLine(startMs, t, syllables.joinToString("") { it.text }, syllables = syllables)
    }

    val flow: Lyrics
        get() = LyricsDoc(
            lines = listOf(
                line(
                    700,
                    "Pa" to 200, "per " to 190, "lan" to 270, "terns " to 360,
                    "drif" to 220, "ting " to 250, "o" to 180, "ver " to 270, "the " to 170, "bay" to 1_900,
                ),
                line(5_400, "Ca" to 200, "rry " to 200, "the " to 180, "night" to 400),
            ),
        ).toLyrics()

    /** "We walk on the sand of the sea": 2.3 s, right to left, letters that change shape. */
    fun arabic(startMs: Long): TimedLine = line(startMs, "نمشي " to 600, "على " to 300, "رمل " to 500, "البحر" to 900)

    /** "A kite in the slow wind": 2.0 s, letters that stand together in clusters. */
    fun hindi(startMs: Long): TimedLine = line(startMs, "धीमी " to 500, "हवा " to 400, "में " to 300, "पतंग" to 800)

    /** One of each special case: Hebrew with a held word, Arabic and Hindi (drawn as one shaped line), a held background vocal. */
    val special: Lyrics
        get() = LyricsDoc(
            voices = listOf(Voice(), Voice("bg", "background")),
            lines = listOf(
                line(1_000, "שלום " to 500, "לכל " to 400, "העולם" to 1_800),
                arabic(5_000),
                line(9_000, "Stay " to 500, "a " to 200, "while" to 500, "~" to 1_800),
                line(9_600, "(oh " to 400, "stay)" to 1_600).copy(voiceId = "bg"),
                hindi(13_000),
            ),
        ).toLyrics()

    /**
     * The owner's two examples, then plain singing: a piece only counts as long when it is long for its song,
     * so the examples need a song around them.
     */
    val pump: Lyrics
        get() {
            val lines = arrayListOf(
                line(700, "I " to 180, "love " to 260, "wear" to 220, "ing " to 170, "co" to 200, "lors" to 620),
                line(2_600, "the " to 170, "way " to 500, "it " to 160, "makes " to 520, "me " to 200, "feel" to 850),
            )
            for (k in 0 until 8) {
                lines += line(
                    5_400L + k * 2_400,
                    "Ca" to 200, "rry " to 190, "the " to 170, "night " to 280, "in " to 160, "a " to 150,
                    "fol" to 220, "ded " to 200, "hand" to 300,
                )
            }
            return LyricsDoc(lines = lines).toLyrics()
        }
}

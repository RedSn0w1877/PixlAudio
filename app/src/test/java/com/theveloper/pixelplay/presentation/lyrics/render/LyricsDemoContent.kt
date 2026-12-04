package com.theveloper.pixelplay.presentation.lyrics.render

import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.SyncedLine
import com.theveloper.pixelplay.data.model.SyncedWord

/**
 * The iOS app's screenshot lyrics (`App/Features/Lyrics/LyricsDemoContent.swift`), line for line, so the
 * render tests of both apps draw the same songs at the same frozen times. All text is made up.
 *
 * - [words] / [duet] / [lines]: the iOS demo (mid-line 42 300, emphasis peak 47 600, interlude 61 000).
 * - [stress]: long wrapped lines, very long single words, accented Latin and Vietnamese, translation rows.
 *   Covered by the lyrics face, so it is drawn in Google Sans Flex.
 * - [scripts]: Japanese, Korean, Arabic, Chinese, Vietnamese and Cyrillic lines with romanization and
 *   translation rows. Not covered by the lyrics face, so the whole song uses the system font.
 */
object LyricsDemoContent {

    const val MID_LINE_MS = 42_300L
    const val EMPHASIS_PEAK_MS = 47_600L
    const val INTERLUDE_MS = 61_000L

    private const val WORD_MS = 380

    private val verses = listOf(
        "Under the glow of a paper moon",
        "We traced our names in the morning dew",
        "Every street was singing back to us",
        "Every window held a different blue",
        "Carry the night in a folded hand",
        "Over the rooftops and into the sand",
        "Nobody told us the colours would stay",
        "Running in circles to find our way",
        "Count every heartbeat and let it go",
        "Follow the river wherever it flows",
        "Paper lanterns drifting over the bay",
    )

    private val after = listOf(
        "Light up the harbour and call my name",
        "Nothing between us will be the same",
        "Golden and gentle the morning came",
        "Hold me forever and fan the flame",
        "We were the echo inside the rain",
    )

    /**
     * @param chars one timed word per character (CJK lines have no spaces).
     */
    private fun line(
        text: String,
        at: Int,
        role: String = "lead",
        longLast: Int? = null,
        translation: String? = null,
        romanization: String? = null,
        chars: Boolean = false,
    ): SyncedLine {
        val parts = if (chars) text.filterNot { it == ' ' }.map { it.toString() } else text.split(" ")
        var t = at
        val words = parts.mapIndexed { i, part ->
            val duration = (if (i == parts.size - 1) longLast else null) ?: WORD_MS
            SyncedWord(time = t, word = part, startsNewWord = true, endTime = t + duration).also { t += duration }
        }
        return SyncedLine(
            time = at, line = text, words = words, translation = translation, romanization = romanization,
            endTime = t, voiceRole = role,
        )
    }

    private fun wordSyncedLines(duet: Boolean): List<SyncedLine> {
        val out = ArrayList<SyncedLine>()
        verses.forEachIndexed { k, text ->
            out += line(text, 1_000 + 4_000 * k, role = if (duet && k % 2 == 1) "duet" else "lead")
        }
        if (duet) {
            // Background vocals answering lines 9 and 10.
            out += line("(let it go)", 38_400, role = "background")
            out += line("(over the bay)", 41_900, role = "background")
        }
        out += line("Take me higher", 45_000, role = if (duet) "duet" else "lead", longLast = 2_400)
        out += line(
            "Say it again in the softest way", 49_000,
            translation = if (duet) null else "Dilo otra vez de la forma más suave",
        )
        out += line("Stay till the stars run out of light", 53_000, role = if (duet) "duet" else "lead")
        // Instrumental gap 56 000 … 67 000.
        after.forEachIndexed { k, text ->
            out += line(text, 67_000 + 4_000 * k, role = if (duet && k % 2 == 1) "duet" else "lead")
        }
        return out.sortedBy { it.time }
    }

    val words: Lyrics get() = Lyrics(synced = wordSyncedLines(duet = false))
    val duet: Lyrics get() = Lyrics(synced = wordSyncedLines(duet = true))
    val lines: Lyrics
        get() {
            val synced = wordSyncedLines(duet = false).map { it.copy(words = null, endTime = null) }
            return Lyrics(plain = synced.map { it.line }, synced = synced)
        }

    // ---- stress: long lines and words, accents (drawn in the lyrics face) ----------------------

    /** Inside the 19-word line that wraps over three rows. */
    const val STRESS_LONG_LINE_MS = 8_000L
    /** "Supercalifragilisticexpialidocious": one word wider than the screen, emphasised (long last word). */
    const val STRESS_LONG_WORD_MS = 14_200L
    /** The 58-letter place name, broken inside the word. */
    const val STRESS_PLACE_NAME_MS = 17_000L
    /** Vietnamese line with its translation row. */
    const val STRESS_VIETNAMESE_MS = 21_000L
    /** Upper-case Vietnamese: stacked marks above the capitals. */
    const val STRESS_CAPS_MS = 29_000L
    /** Emphasis peak on "higher". */
    const val STRESS_EMPHASIS_MS = 34_600L

    val stress: Lyrics
        get() = Lyrics(
            synced = listOf(
                line("Under the glow of a paper moon", 1_000),
                line(
                    "We were dancing in the kitchen with the radio playing loud and every window open to the summer night",
                    5_000,
                ),
                line("Supercalifragilisticexpialidocious", 13_000, longLast = 2_400),
                line("Llanfairpwllgwyngyllgogerychwyrndrobwllllantysiliogogogoch", 16_000),
                line("Người ơi người ở đừng về", 20_000, translation = "Darling, stay, don't go home"),
                line("Señorita, ¿bailamos otra vez?", 24_000, translation = "Miss, shall we dance again?"),
                line("ẨN MÌNH TRONG NHỮNG GIẤC MƠ", 28_000, translation = "Hiding inside our dreams"),
                line("Take me higher", 32_000, longLast = 2_400),
                line("Café au lait, déjà vu, naïve façade", 36_000),
                line("Stay till the stars run out of light", 40_000),
            ),
        )

    // ---- scripts: CJK, Arabic, Cyrillic (system font for the whole song) -----------------------

    const val SCRIPTS_JAPANESE_MS = 2_500L
    const val SCRIPTS_KOREAN_MS = 7_000L
    const val SCRIPTS_ARABIC_MS = 12_000L
    const val SCRIPTS_CHINESE_MS = 19_000L
    const val SCRIPTS_EMPHASIS_MS = 29_600L

    val scripts: Lyrics
        get() = Lyrics(
            synced = listOf(
                line(
                    "夜空に光る星を数えて", 1_000, chars = true,
                    romanization = "Yozora ni hikaru hoshi wo kazoete",
                    translation = "Counting the stars that shine in the night sky",
                ),
                line(
                    "사랑해 my love, 오늘 밤만은", 6_000,
                    romanization = "Saranghae my love, oneul bammaneun",
                    translation = "I love you, my love, just for tonight",
                ),
                line("حبيبي يا نور العين", 11_000, translation = "My love, light of my eyes"),
                line(
                    "我们一起走过的那些日子永远不会忘记", 16_000, chars = true,
                    romanization = "Wǒmen yīqǐ zǒuguò de nàxiē rìzi yǒngyuǎn bú huì wàngjì",
                    translation = "The days we walked together, I will never forget",
                ),
                line("Người ơi người ở đừng về", 23_000, translation = "Darling, stay, don't go home"),
                line("Take me higher", 27_000, longLast = 2_400),
                line("Сердце бьётся в такт", 31_000, translation = "My heart beats in time"),
            ),
        )
}

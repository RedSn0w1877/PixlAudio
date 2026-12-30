package com.theveloper.pixelplay.data.spotiflac

/**
 * Whether two titles name the same recording, for matches made without an ISRC. Pure.
 *
 * Whatever a catalogue adds in brackets or after a dash is either harmless (a featured artist,
 * "Remastered 2011", "Album Version", the film a song is from) and is left out, or it names another
 * recording ("Taylor's Version", "Radio Edit", "Live at ...") and must then be on both sides.
 */
internal object RecordingTitle {
    private val BRACKETS = Regex("""[(\[{]([^()\[\]{}]*)[)\]}]""")
    private val DASH = Regex("""\s+[-–—]\s+""")
    private val FEATURING = Regex("""\s(feat|ft|featuring)\s.*$""")
    private val CREDIT = Regex("""^(feat|ft|featuring|with|prod|produced by)\b.*""")
    private val REMASTER = Regex("""^(\d{4} )?(digital |digitally )?remaster(ed)?( version)?( \d{4})?( version)?$""")
    private val HARMLESS = setOf(
        "", "album version", "original version", "original album version", "lp version", "original mix", "original",
        "explicit", "explicit version", "explicit album version", "clean", "clean version",
        "stereo", "stereo version", "bonus", "bonus track", "deluxe", "deluxe edition",
        "dolby atmos", "dolby atmos version", "official audio", "official video",
    )

    /** Words that make a recording another one wherever they stand, also inside a credit ("from the live album"). */
    private val VARIANT_WORDS = setOf(
        "live", "remix", "karaoke", "instrumental", "acoustic", "sped", "slowed", "nightcore", "demo", "commentary",
        "version", "recorded", "rerecorded", "edit", "mix", "cover", "reprise", "part", "tribute",
    )
    private val SPELLINGS = mapOf("pt" to "part", "vol" to "volume", "n" to "and")

    fun sameRecording(a: String, b: String): Boolean {
        val first = identity(a)
        return first.isNotEmpty() && first == identity(b)
    }

    /** The title without its harmless additions, spelled so that small differences in writing vanish. */
    internal fun identity(title: String): String {
        val kept = ArrayList<String>()
        fun addition(text: String) {
            val cleaned = SpotiFLACMatcher.cleanString(text)
            if (!isHarmless(cleaned)) kept += cleaned
        }
        var rest = title
        while (true) {
            val found = BRACKETS.find(rest) ?: break
            addition(found.groupValues[1])
            rest = rest.removeRange(found.range)
        }
        val pieces = rest.split(DASH)
        pieces.drop(1).forEach(::addition)
        // "Song feat. Someone" without brackets.
        val main = " ${SpotiFLACMatcher.cleanString(pieces.first())} ".replace(FEATURING, "").trim()
        // A title that is nothing but an addition ("(Interlude)") is compared as it stands.
        val words = if (main.isEmpty() && kept.isEmpty()) SpotiFLACMatcher.cleanString(title) else (listOf(main) + kept).joinToString(" ")
        return words.split(' ')
            .map { SPELLINGS[it] ?: it }
            .filter { it.isNotEmpty() && it != "and" }
            .joinToString("")
    }

    private fun isHarmless(addition: String): Boolean {
        if (addition in HARMLESS || REMASTER.matches(addition)) return true
        val credit = CREDIT.matches(addition) || addition.startsWith("from ")
        return credit && addition.split(' ').none { it in VARIANT_WORDS }
    }
}

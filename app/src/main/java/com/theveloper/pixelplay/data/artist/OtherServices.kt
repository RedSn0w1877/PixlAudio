package com.theveloper.pixelplay.data.artist

/** Texts and albums that name another music service have no place on a page of this app. */
internal object OtherServices {
    private val InTitles = Regex(
        """apple\s+music|\bitunes\b|\bspotify\b|\bdeezer\b|\bsoundcloud\b|\bqobuz\b|\bnapster\b|\byoutube\b|\bvevo\b|""" +
            """\btidal\s+(x|live|session|sessions|original|rising)\b|\bamazon\s+(music|original)|\bpandora\s+(live|session|sessions|sounds)""",
        RegexOption.IGNORE_CASE,
    )

    /** What the catalogue calls the recordings it makes itself. */
    private val OwnRecordings = setOf("sessions", "live session", "home session", "up next session")

    /** In running text a capital "Tidal" is the service, and a tide is not. */
    private val InTexts = Regex("""\b(TIDAL|Tidal|Pandora|Bandcamp|Shazam|Beats 1|Amazon Music)\b""")

    fun names(title: String): Boolean = InTitles.containsMatchIn(title) || title.trim().lowercase() in OwnRecordings

    private val Tags = Regex("<[^>]*>")
    private val Spaces = Regex("[ \\t\\u00A0]+")
    private val SentenceEnd = Regex("""(?<=[.!?…]["”’)\]]?)\s+(?=["“‘(\[]?[\p{Lu}\p{N}])""")

    /**
     * [text] without its marks, and without the sentences that name a service. One that is quoted may run over
     * several: if its quotation marks do not add up without them, the whole paragraph goes.
     */
    fun cleaned(text: String): String = text
        .replace(Regex("(?i)<br\\s*/?>|</p>|</li>"), "\n")
        .replace(Tags, "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
        .lines()
        .mapNotNull { paragraph(it.replace(Spaces, " ").trim().trimStart('•', '·', '*', '-', ' ')) }
        .joinToString("\n\n")

    private fun paragraph(line: String): String? {
        if (line.isEmpty()) return null
        val sentences = line.split(SentenceEnd)
        val kept = sentences.filterNot { names(it) || InTexts.containsMatchIn(it) }
        val rest = kept.joinToString(" ")
        // Headings like "Fun facts" say nothing without what follows.
        if (rest.length < 24) return null
        val isWhole = rest.count { it == '“' } == rest.count { it == '”' } && rest.count { it == '"' } % 2 == 0
        return rest.takeIf { kept.size == sentences.size || isWhole }
    }
}

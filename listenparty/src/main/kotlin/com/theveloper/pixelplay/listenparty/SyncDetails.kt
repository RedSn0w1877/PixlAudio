package com.theveloper.pixelplay.listenparty

/**
 * How a guest keeps time, as text: for the "Sync details" a listener can open and copy when phones drift apart. The iOS app
 * writes the same lines, so that two reports can be laid side by side. No name, no address and no song title.
 */
data class SyncDetails(
    val nowUs: Long,
    /** "Android 0.9.1" and the like. */
    val app: String,
    val status: GuestStatus,
    val driftUs: Long?,
    val startCompensationUs: Long,
    val starts: Int,
    val gaps: Int,
    val clockBoundUs: Long?,
    val bestRttUs: Long?,
    val lastRttUs: Long?,
    /** What plays the song: its type and player. */
    val player: String,
    /** How much of the song is on this phone, -1 when that is not known. */
    val fetchedPercent: Int,
    /** Music ready after the moment that is heard now. */
    val aheadMs: Long,
    /** What the phone says its own output needs, null when it is part of the player's position already. */
    val latencyUs: Long?,
    val nudgeMs: Int,
    val notes: List<SyncNote>,
) {
    fun lines(): List<String> = listOf(
        "Now: ${status.wire}, ${if (driftUs == null) "finding its place" else "off by ${ms(driftUs)} ms"}",
        if (clockBoundUs == null) "Host clock: not known yet"
        else "Host clock: within ${ms(clockBoundUs)} ms, ping ${ms(bestRttUs ?: 0)} ms at best, ${ms(lastRttUs ?: 0)} ms last",
        "Song: $player, ${if (fetchedPercent < 0) "" else "$fetchedPercent % here, "}${aheadMs / 1_000} s ahead",
        "Starts: $starts, gaps: $gaps, start delay ${ms(startCompensationUs)} ms" +
            (if (latencyUs == null) "" else ", output ${ms(latencyUs)} ms") + (if (nudgeMs == 0) "" else ", slider $nudgeMs ms"),
    )

    /** Everything, the last things it did included, newest first. */
    fun report(): String {
        val out = StringBuilder("Listen Party sync, ").append(app).append('\n')
        for (line in lines()) out.append(line).append('\n')
        for (note in notes.asReversed()) {
            val ago = (nowUs - note.atUs) / 100_000
            out.append(ago / 10).append('.').append(ago % 10).append(" s ago: ").append(note.what)
            if (note.driftUs != 0L) out.append(", ").append(ms(note.driftUs)).append(" ms")
            out.append('\n')
        }
        return out.toString()
    }

    /** Whole milliseconds, a half away from zero. */
    private fun ms(us: Long): Long = (if (us < 0) us - 500 else us + 500) / 1_000
}

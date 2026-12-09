package com.theveloper.pixelplay.data.social

/**
 * This week's listening minutes for the leaderboard: PixlAudio's own plays plus plays Spotify
 * recorded (the Spotify app on any device, and the silent "Show what I play on Spotify" player),
 * each moment counted once.
 *
 * A Spotify play is dropped when it overlaps a PixlAudio play (with [slackMs] either side): the
 * silent player plays at the same time as PixlAudio, so those are the same listening. Spotify's
 * recently-played gives a track's end time and length, not how much of it was heard, so a
 * Spotify play counts its whole length.
 */
object WeeklyMinutes {
    /** One PixlAudio play: when it sounded, and how much of that was listened. */
    data class LocalPlay(val startMs: Long, val endMs: Long, val listenedMs: Long)

    /** One play Spotify recorded: `played_at` and the track's length. */
    data class SpotifyPlay(val playedAtMs: Long, val durationMs: Long)

    const val SLACK_MS = 2 * 60_000L

    fun totalMs(
        local: List<LocalPlay>,
        spotify: List<SpotifyPlay>,
        weekStartMs: Long,
        nowMs: Long,
        slackMs: Long = SLACK_MS
    ): Long {
        var total = 0L
        val spans = ArrayList<LongArray>(local.size)
        for (play in local) {
            if (play.endMs < weekStartMs || play.startMs > nowMs) continue
            val inWeek = (play.endMs.coerceAtMost(nowMs) - play.startMs.coerceAtLeast(weekStartMs)).coerceAtLeast(0L)
            total += minOf(play.listenedMs.coerceAtLeast(0L), inWeek)
            spans += longArrayOf(play.startMs - slackMs, play.endMs + slackMs)
        }
        spans.sortBy { it[0] }
        for (play in spotify) {
            val duration = play.durationMs.coerceAtLeast(0L)
            val end = play.playedAtMs
            val start = end - duration
            if (end < weekStartMs || start > nowMs) continue
            if (overlapsAny(spans, start, end)) continue
            total += (end.coerceAtMost(nowMs) - start.coerceAtLeast(weekStartMs)).coerceAtLeast(0L)
        }
        return total
    }

    fun minutes(totalMs: Long): Int = (totalMs / 60_000L).toInt()

    private fun overlapsAny(sortedSpans: List<LongArray>, start: Long, end: Long): Boolean {
        for (span in sortedSpans) {
            if (span[0] > end) return false
            if (span[1] >= start) return true
        }
        return false
    }
}

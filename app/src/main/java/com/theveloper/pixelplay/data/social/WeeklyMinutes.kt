package com.theveloper.pixelplay.data.social

/**
 * This week's listening minutes for the leaderboard: PixlAudio's own plays plus plays Spotify
 * recorded (the Spotify app on any device, and the silent "Show what I play on Spotify" player),
 * each moment counted once.
 *
 * Spotify's recently-played says when a track ended and how long the track is, not how much of it
 * was heard. So:
 * - A Spotify play that ended during a PixlAudio play (with [SLACK_MS] either side) is the silent
 *   player following along: the same listening, dropped.
 * - Any other Spotify play counts from its end back to its length, but never past the end of
 *   whatever was playing before it: ten songs skipped through in five minutes are five minutes.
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
        var previousEnd = Long.MIN_VALUE
        for (play in spotify.sortedBy { it.playedAtMs }) {
            val end = play.playedAtMs
            val before = previousEnd
            previousEnd = end
            if (end < weekStartMs) continue
            if (overlapsAny(spans, end, end)) continue
            val localEnd = local.maxOfOrNull { if (it.endMs <= end) it.endMs else Long.MIN_VALUE } ?: Long.MIN_VALUE
            val start = maxOf(end - play.durationMs.coerceAtLeast(0L), before, localEnd, weekStartMs)
            total += (end.coerceAtMost(nowMs) - start).coerceAtLeast(0L)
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

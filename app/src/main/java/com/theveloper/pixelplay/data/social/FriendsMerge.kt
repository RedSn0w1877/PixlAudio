package com.theveloper.pixelplay.data.social

import com.theveloper.pixelplay.data.social.web.SpotifyBuddy

/** One friend as the Friends screen shows them: whatever both feeds know, merged. */
data class FriendRow(
    /** Spotify user id, or `pl:<playlistId>` before a PixlAudio friend's owner is known. Unique in a list. */
    val key: String,
    val name: String,
    val imageUrl: String?,
    /** Shares a PixlAudio status (so has minutes). */
    val onPixlAudio: Boolean,
    val playlistId: String?,
    /** Null while a song's details aren't known: the friend is listening to something all the same. */
    val title: String?,
    val artist: String?,
    val trackId: String?,
    val artUrl: String?,
    /** When the shown song was last reported. */
    val activeAtMs: Long?,
    val isLive: Boolean,
    /** This week's minutes; null for a friend who only shows up in Spotify's feed. */
    val weekMinutes: Int?,
    /** There is something to show for them in "listening now", with or without a title. */
    val hasPlayed: Boolean = title != null,
)

data class LeaderboardEntry(val key: String, val name: String, val imageUrl: String?, val minutes: Int, val isMe: Boolean)

/**
 * Merges Spotify's friend feed with PixlAudio friends' statuses by Spotify user id. Pure.
 *
 * - Someone playing right now wins over a finished song, unless Spotify has since said that this very
 *   song stopped; otherwise the newer report wins.
 * - Live: Spotify says the friend is playing and said so in the last [FEED_CONFIRMED_MS] (an
 *   answer from before the app was closed proves nothing), or a PixlAudio status that says
 *   playing and was written in the last [STATUS_LIVE_MS] (statuses are refreshed every 5 minutes
 *   while playing).
 * - Minutes count only for the current week; an older status reads as 0.
 */
object FriendsMerge {
    /** Longer than the slowest poll while Friends is on screen, with room for a failed one. */
    const val FEED_CONFIRMED_MS = 5 * 60_000L
    /** A "playing" that began this long ago is a device somebody forgot, whatever Spotify says. */
    const val FEED_LONGEST_MS = 12 * 60 * 60_000L
    const val STATUS_LIVE_MS = 12 * 60_000L
    /** Tolerate minor device-vs-Spotify clock skew so a play stamped slightly ahead still shows Live. */
    private const val CLOCK_SKEW_MS = 60_000L

    /** What one of the two feeds says a friend plays. */
    private class Report(
        val title: String?, val artist: String?, val trackId: String?, val artUrl: String?, val atMs: Long, val live: Boolean,
        /** The feed itself says this song has stopped (rather than nothing being known about now). */
        val stopped: Boolean = false,
    )

    fun merge(buddies: List<SpotifyBuddy>, pixl: List<PixlFriend>, nowMs: Long, weekKey: String, myUserId: String?): List<FriendRow> {
        val statuses = onePerPerson(pixl).filterNot { sameUser(it.userId, myUserId) }
        val byUser = statuses.filter { it.userId != null }.associateBy { userKey(it.userId!!) }
        val used = HashSet<String>()
        val rows = ArrayList<FriendRow>()

        for (buddy in buddies.distinctBy { userKey(it.userId) }) {
            if (sameUser(buddy.userId, myUserId)) continue
            val friend = byUser[userKey(buddy.userId)]
            if (friend != null) used += friend.playlistId
            rows += row(
                key = buddy.userId,
                name = if (buddy.nameKnown) buddy.name else friend?.name ?: buddy.name,
                imageUrl = buddy.imageUrl ?: friend?.imageUrl,
                friend = friend,
                report = pick(spotifyReport(buddy, nowMs), friend?.status?.let { statusReport(it, nowMs) }),
                weekKey = weekKey,
            )
        }
        for (friend in statuses) {
            if (friend.playlistId in used) continue
            rows += row(
                key = friend.userId ?: "pl:${friend.playlistId}",
                name = friend.name ?: "PixlAudio friend",
                imageUrl = friend.imageUrl,
                friend = friend,
                report = friend.status?.let { statusReport(it, nowMs) },
                weekKey = weekKey,
            )
        }
        return rows.sortedWith(compareByDescending<FriendRow> { it.isLive }.thenByDescending { it.activeAtMs ?: 0L })
    }

    fun leaderboard(rows: List<FriendRow>, me: LeaderboardEntry?): List<LeaderboardEntry> {
        val entries = rows.filter { it.weekMinutes != null }
            .map { LeaderboardEntry(it.key, it.name, it.imageUrl, it.weekMinutes!!, isMe = false) }
            .toMutableList()
        if (me != null) entries += me
        return entries.sortedWith(compareByDescending<LeaderboardEntry> { it.minutes }.thenBy { it.name.lowercase() })
    }

    private fun row(key: String, name: String, imageUrl: String?, friend: PixlFriend?, report: Report?, weekKey: String) = FriendRow(
        key = key,
        name = name,
        imageUrl = imageUrl,
        onPixlAudio = friend != null,
        playlistId = friend?.playlistId,
        title = report?.title,
        artist = report?.artist,
        trackId = report?.trackId,
        artUrl = report?.artUrl,
        activeAtMs = report?.atMs?.takeIf { it > 0L },
        isLive = report?.live == true,
        weekMinutes = friend?.let { it.status?.let { status -> minutesFor(status, weekKey) } ?: 0 },
        hasPlayed = report != null,
    )

    private fun spotifyReport(buddy: SpotifyBuddy, nowMs: Long) = Report(
        title = buddy.trackName, artist = buddy.artistName, trackId = buddy.trackId, artUrl = buddy.artUrl, atMs = buddy.timestampMs,
        live = buddy.isPlaying &&
            nowMs - buddy.confirmedAtMs in -CLOCK_SKEW_MS..FEED_CONFIRMED_MS &&
            (buddy.timestampMs <= 0L || nowMs - buddy.timestampMs in -CLOCK_SKEW_MS..FEED_LONGEST_MS),
        stopped = !buddy.isPlaying,
    )

    /** Null for a status that names no song (minutes only). */
    private fun statusReport(status: ListeningStatus, nowMs: Long): Report? {
        if (status.title == null) return null
        return Report(status.title, status.artist, status.trackId, artUrl = null, atMs = status.updatedAtSec * 1000L, live = statusLive(status, nowMs))
    }

    private fun pick(spotify: Report, status: Report?): Report {
        if (status == null) return spotify
        val sameSong = if (status.trackId != null && spotify.trackId != null) status.trackId == spotify.trackId
            else spotify.title != null && status.title.equals(spotify.title, ignoreCase = true)
        val overSince = sameSong && spotify.stopped && spotify.atMs > status.atMs
        val statusWins = if (status.live != spotify.live) status.live && !overSince else status.atMs > spotify.atMs
        if (!statusWins) return spotify
        // A status carries no cover; when both mean the same song, Spotify's details fill it in.
        return if (sameSong) {
            Report(spotify.title ?: status.title, spotify.artist ?: status.artist, spotify.trackId ?: status.trackId, spotify.artUrl, status.atMs, status.live)
        } else status
    }

    /** A friend who reinstalled may have shared two status playlists: the one still being written counts. */
    private fun onePerPerson(pixl: List<PixlFriend>): List<PixlFriend> = pixl
        .groupBy { friend -> friend.userId?.let(::userKey) ?: "pl:${friend.playlistId}" }
        .map { (_, same) -> same.maxBy { it.status?.updatedAtSec ?: -1L } }

    private fun userKey(userId: String): String = userId.lowercase()

    private fun sameUser(a: String?, b: String?): Boolean = a != null && b != null && userKey(a) == userKey(b)

    private fun statusLive(status: ListeningStatus, nowMs: Long): Boolean =
        status.isPlaying && nowMs - status.updatedAtSec * 1000L in -CLOCK_SKEW_MS..STATUS_LIVE_MS

    private fun minutesFor(status: ListeningStatus, weekKey: String): Int =
        if (status.weekKey == weekKey) status.weekMinutes else 0
}

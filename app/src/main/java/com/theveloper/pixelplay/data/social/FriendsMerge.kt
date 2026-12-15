package com.theveloper.pixelplay.data.social

import com.theveloper.pixelplay.data.social.web.SpotifyBuddy

/** One friend as the Friends screen shows them: whatever both feeds know, merged. */
data class FriendRow(
    /** Spotify user id, or `pl:<playlistId>` before a PixlAudio friend's owner is known. */
    val key: String,
    val name: String,
    val imageUrl: String?,
    /** Shares a PixlAudio status (so has minutes). */
    val onPixlAudio: Boolean,
    val playlistId: String?,
    val title: String?,
    val artist: String?,
    val trackId: String?,
    val artUrl: String?,
    /** When the shown song was last reported. */
    val activeAtMs: Long?,
    val isLive: Boolean,
    /** This week's minutes; null for a friend who only shows up in Spotify's feed. */
    val weekMinutes: Int?,
)

data class LeaderboardEntry(val key: String, val name: String, val imageUrl: String?, val minutes: Int, val isMe: Boolean)

/**
 * Merges Spotify's friend feed with PixlAudio friends' statuses by Spotify user id. Pure.
 *
 * - The newer report wins for "now playing".
 * - Live: a Spotify feed entry from the last [FEED_LIVE_MS] (the feed reports when a song
 *   starts), or a PixlAudio status that says playing and was written in the last
 *   [STATUS_LIVE_MS] (statuses are refreshed every 5 minutes while playing).
 * - Minutes count only for the current week; an older status reads as 0.
 */
object FriendsMerge {
    const val FEED_LIVE_MS = 5 * 60_000L
    const val STATUS_LIVE_MS = 12 * 60_000L
    /** Tolerate minor device-vs-Spotify clock skew so a play stamped slightly ahead still shows Live. */
    private const val CLOCK_SKEW_MS = 60_000L

    fun merge(buddies: List<SpotifyBuddy>, pixl: List<PixlFriend>, nowMs: Long, weekKey: String, myUserId: String?): List<FriendRow> {
        val byUser = pixl.filter { it.userId != null }.associateBy { it.userId!! }
        val used = HashSet<String>()
        val rows = ArrayList<FriendRow>()

        for (buddy in buddies) {
            if (buddy.userId == myUserId) continue
            val friend = byUser[buddy.userId]
            if (friend != null) used += friend.playlistId
            val status = friend?.status
            val statusAt = status?.let { it.updatedAtSec * 1000L } ?: Long.MIN_VALUE
            val statusNewer = status?.title != null && statusAt > buddy.timestampMs
            rows += FriendRow(
                key = buddy.userId,
                name = buddy.name,
                imageUrl = buddy.imageUrl ?: friend?.imageUrl,
                onPixlAudio = friend != null,
                playlistId = friend?.playlistId,
                title = if (statusNewer) status!!.title else buddy.trackName,
                artist = if (statusNewer) status!!.artist else buddy.artistName,
                trackId = if (statusNewer) status!!.trackId else buddy.trackId,
                artUrl = if (statusNewer) null else buddy.artUrl,
                activeAtMs = if (statusNewer) statusAt else buddy.timestampMs,
                isLive = nowMs - buddy.timestampMs in -CLOCK_SKEW_MS..FEED_LIVE_MS || (status != null && statusLive(status, nowMs)),
                weekMinutes = status?.let { minutesFor(it, weekKey) },
            )
        }
        for (friend in pixl) {
            if (friend.playlistId in used) continue
            if (friend.userId != null && friend.userId == myUserId) continue
            val status = friend.status
            rows += FriendRow(
                key = friend.userId ?: "pl:${friend.playlistId}",
                name = friend.name ?: "PixlAudio friend",
                imageUrl = friend.imageUrl,
                onPixlAudio = true,
                playlistId = friend.playlistId,
                title = status?.title,
                artist = status?.artist,
                trackId = status?.trackId,
                artUrl = null,
                activeAtMs = status?.let { it.updatedAtSec * 1000L },
                isLive = status != null && statusLive(status, nowMs),
                weekMinutes = status?.let { minutesFor(it, weekKey) } ?: 0,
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

    private fun statusLive(status: ListeningStatus, nowMs: Long): Boolean =
        status.isPlaying && nowMs - status.updatedAtSec * 1000L in -CLOCK_SKEW_MS..STATUS_LIVE_MS

    private fun minutesFor(status: ListeningStatus, weekKey: String): Int =
        if (status.weekKey == weekKey) status.weekMinutes else 0
}

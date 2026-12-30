package com.theveloper.pixelplay.presentation.social

/** Small, pure wording helpers for the Friends screen. */
object FriendsFormat {
    fun minutes(total: Int): String {
        val m = total.coerceAtLeast(0)
        if (m < 60) return "$m min"
        val h = m / 60
        val rest = m % 60
        return if (rest == 0) "$h h" else "$h h $rest min"
    }

    fun ago(nowMs: Long, atMs: Long?): String {
        if (atMs == null || atMs <= 0L) return ""
        val diff = (nowMs - atMs).coerceAtLeast(0L) / 60_000L
        return when {
            diff < 1 -> "now"
            diff < 60 -> "$diff min ago"
            diff < 24 * 60 -> "${diff / 60} h ago"
            else -> "${diff / (24 * 60)} d ago"
        }
    }

    /** The line under a friend's name: the song, or that there is one while its details are on the way. */
    fun song(title: String?, artist: String?, isLive: Boolean): String = when {
        !title.isNullOrBlank() -> listOfNotNull(title, artist?.takeIf { it.isNotBlank() }).joinToString(" · ")
        isLive -> "Listening on Spotify"
        else -> "Listened on Spotify"
    }

    /** "Updated 5 min ago"; empty while it is as good as new. */
    fun updated(nowMs: Long, atMs: Long): String =
        if (atMs <= 0L || nowMs - atMs < 3 * 60_000L) "" else "Updated ${ago(nowMs, atMs)}"

    fun initial(name: String): String = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
}

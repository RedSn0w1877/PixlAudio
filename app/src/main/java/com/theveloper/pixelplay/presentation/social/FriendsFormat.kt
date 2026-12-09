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

    fun initial(name: String): String = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
}

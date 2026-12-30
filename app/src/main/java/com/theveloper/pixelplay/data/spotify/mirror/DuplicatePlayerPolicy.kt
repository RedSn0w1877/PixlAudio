package com.theveloper.pixelplay.data.spotify.mirror

/**
 * When Spotify's own media card is only the echo of the silent player, and may be hidden. Pure.
 *
 * The Spotify app shows a card for whatever its account plays on any device. While the silent
 * player shares a song, that card repeats PixlAudio's. It is hidden only when both of this holds:
 * the mirror holds Spotify's playback, so the account plays nothing else, and the card shows
 * the song the mirror plays (Spotify's own title for it, as the player reported it) or one it
 * played a moment ago (the card lags behind). Anything else means the listener uses Spotify, and
 * the card stays or comes back.
 *
 * Whether the card is for another device is no question to ask: the Spotify app of December 2026
 * calls the silent player's playback its own.
 */
class DuplicatePlayerPolicy(private val mismatchGraceMs: Long = MISMATCH_GRACE_MS) {
    private val titles = ArrayDeque<String>()
    private var mirroring = false
    private var mismatchSinceMs: Long? = null

    /** [title] null: the mirror no longer holds Spotify's playback. */
    fun onMirror(title: String?) {
        mirroring = title != null
        if (title == null) {
            titles.clear()
            mismatchSinceMs = null
            return
        }
        val key = normalize(title)
        titles.remove(key)
        titles.addLast(key)
        while (titles.size > REMEMBERED) titles.removeFirst()
    }

    /** May the card with this [title] be hidden now? For one that is showing. */
    fun mayHide(title: String?): Boolean = mirroring && isOurs(title)

    /** Must the hidden card, with this [title] by now, come back? A different one is given a moment: the card may be changing songs. */
    fun mustRestore(title: String?, nowMs: Long): Boolean {
        if (!mirroring) return true
        if (title.isNullOrBlank() || isOurs(title)) {
            mismatchSinceMs = null
            return false
        }
        val since = mismatchSinceMs ?: nowMs.also { mismatchSinceMs = it }
        return nowMs - since >= mismatchGraceMs
    }

    fun onRestored() {
        mismatchSinceMs = null
    }

    private fun isOurs(title: String?): Boolean = title?.let { normalize(it) in titles } == true

    private fun normalize(title: String): String = title.trim().lowercase()

    companion object {
        const val MISMATCH_GRACE_MS = 8_000L
        private const val REMEMBERED = 3
    }
}

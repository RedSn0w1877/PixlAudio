package com.theveloper.pixelplay.data.canvas

/** The "Animated covers" setting. Stored by [storageKey]; default [WIFI_ONLY]. */
enum class AnimatedCoversMode(val storageKey: String) {
    ALWAYS("always"),
    WIFI_ONLY("wifi_only"),
    OFF("off");

    companion object {
        val DEFAULT = WIFI_ONLY

        fun fromStorageKey(key: String?): AnimatedCoversMode = entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }
}

/**
 * When animated covers may use the network and when they may play. Pure, so the rules are tested.
 *
 * - Off: nothing at all (no lookups, no video).
 * - Wi-Fi only: lookups and video downloads only on an unmetered network; a cover whose video is
 *   already cached (or whose answer is cached) still works anywhere.
 * - Always: any network, except that prefetching the *next* song's video still waits for an
 *   unmetered network unless it is cached, and Data Saver counts as metered.
 * - Playback also stops for battery saver and the system "remove animations" setting.
 */
object CanvasGate {

    data class Conditions(
        val unmetered: Boolean,
        val online: Boolean,
        val dataSaver: Boolean = false,
        val batterySaver: Boolean = false,
        val reduceMotion: Boolean = false,
    )

    /** May the app ask a source about the current song (a network lookup)? */
    fun mayLookUp(mode: AnimatedCoversMode, c: Conditions): Boolean = when (mode) {
        AnimatedCoversMode.OFF -> false
        AnimatedCoversMode.WIFI_ONLY -> c.online && c.unmetered
        AnimatedCoversMode.ALWAYS -> c.online
    }

    /** May the full player play a found cover's video now? [videoCached]: its segments are on disk. */
    fun mayPlay(mode: AnimatedCoversMode, c: Conditions, videoCached: Boolean): Boolean {
        if (mode == AnimatedCoversMode.OFF || c.batterySaver || c.reduceMotion) return false
        if (videoCached) return true
        return when (mode) {
            AnimatedCoversMode.WIFI_ONLY -> c.online && c.unmetered
            AnimatedCoversMode.ALWAYS -> c.online && !(c.dataSaver && !c.unmetered)
            AnimatedCoversMode.OFF -> false
        }
    }

    /** May the app download the next song's video ahead of time? Only on an unmetered network. */
    fun mayPrefetchVideo(mode: AnimatedCoversMode, c: Conditions, videoCached: Boolean): Boolean {
        if (mode == AnimatedCoversMode.OFF || videoCached || c.batterySaver) return false
        return c.online && c.unmetered
    }

    /** May the app look the next song up ahead of time (a few KB)? Same as a lookup, never with Data Saver. */
    fun mayPrefetchLookup(mode: AnimatedCoversMode, c: Conditions): Boolean =
        mayLookUp(mode, c) && !(c.dataSaver && !c.unmetered)
}

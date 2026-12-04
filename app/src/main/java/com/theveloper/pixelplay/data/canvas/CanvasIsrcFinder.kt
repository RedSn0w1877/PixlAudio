package com.theveloper.pixelplay.data.canvas

import com.theveloper.pixelplay.data.model.Song
import java.util.LinkedHashMap
import kotlinx.coroutines.CancellationException

/**
 * Where a song's ISRC comes from for animated covers: the library first (the Spotify row's
 * `external_ids.isrc`, or the file's tag), else a strict catalog search ([CatalogIsrcSearch]).
 *
 * Found on 2026-12-04 chasing "no album cover movement": many library songs carry no ISRC at all
 * (tracks imported from an album page, whose Spotify objects have no `external_ids`; YouTube Music
 * picks; local files without the tag), and without one there was never a lookup. Search answers
 * are remembered for the process (hits and misses), and a hit is handed to [remember] (which
 * stores it on the Spotify row, so lyrics and the brain get it too).
 */
class CanvasIsrcFinder(
    private val fromLibrary: suspend (Song) -> String?,
    private val search: CatalogIsrcSearch,
    private val remember: suspend (Song, String) -> Unit = { _, _ -> },
) {
    enum class Origin { LIBRARY, SEARCH }

    sealed interface Answer {
        data class Found(val isrc: String, val origin: Origin) : Answer

        /**
         * No ISRC: [why] says which step said no. [waitingForNetwork]: the library has none and the
         * search was not allowed to run (the network rule), so it may still turn up later.
         */
        data class Missing(val why: String, val waitingForNetwork: Boolean = false) : Answer

        /** The search couldn't run (token, network); try again later. */
        data class Failed(val why: String) : Answer
    }

    private val searched = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > MAX_REMEMBERED
    }

    /** From the library only (no network). */
    suspend fun local(song: Song): String? = try {
        fromLibrary(song)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    /** The song's ISRC; searches the catalog only when [mayUseNetwork] and the library has none. */
    suspend fun find(song: Song, mayUseNetwork: Boolean): Answer {
        local(song)?.let { return Answer.Found(it, Origin.LIBRARY) }
        val key = keyOf(song) ?: return Answer.Missing("no title or artist to search")
        synchronized(searched) { searched[key] }?.let { known ->
            return if (known == MISS) Answer.Missing("search: no strict match") else Answer.Found(known, Origin.SEARCH)
        }
        if (!mayUseNetwork) return Answer.Missing("none in library, search not allowed now", waitingForNetwork = true)
        return when (val result = search.find(song.title, song.displayArtist, song.duration)) {
            is CatalogIsrcSearch.Result.Found -> {
                synchronized(searched) { searched[key] = result.isrc }
                runCatching { remember(song, result.isrc) }
                Answer.Found(result.isrc, Origin.SEARCH)
            }
            is CatalogIsrcSearch.Result.NoMatch -> {
                synchronized(searched) { searched[key] = MISS }
                Answer.Missing("search: no strict match in ${result.candidates}")
            }
            is CatalogIsrcSearch.Result.Failed -> Answer.Failed(result.message)
        }
    }

    private fun keyOf(song: Song): String? {
        val title = CatalogIsrcSearch.normalizedTitle(song.title).ifEmpty { return null }
        val artist = CatalogIsrcSearch.mainArtist(song.displayArtist)?.let(CatalogIsrcSearch::normalize) ?: return null
        return "$artist\u0000$title\u0000${song.duration / 1000L}"
    }

    private companion object {
        const val MISS = ""
        const val MAX_REMEMBERED = 512
    }
}

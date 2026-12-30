package com.theveloper.pixelplay.data.lossless

import com.theveloper.pixelplay.data.cache.LosslessStreamCache
import java.security.MessageDigest

/**
 * Songs that arrive as a manifest and many signed segment addresses, by Spotify id. Pure.
 *
 * An answer is only handed out while its signatures are surely good ([fresh]). The addresses of an older one still
 * lead back to their song ([ownerOf]): it may be playing, and a refused segment must be recognised as its.
 */
internal class SegmentedStreams(
    private val now: () -> Long = System::currentTimeMillis,
    private val maxAgeMs: Long = MAX_AGE_MS,
) {
    private class Entry(val audio: ResolvedLosslessAudio, val atMs: Long)
    private class Segment(val songId: String, val cacheKey: String)

    private val entries = object : LinkedHashMap<String, Entry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>): Boolean {
            if (size <= MAX_SONGS) return false
            forgetSegments(eldest.key, eldest.value)
            return true
        }
    }
    private val segments = HashMap<String, Segment>()

    @Synchronized
    fun put(songId: String, audio: ResolvedLosslessAudio) {
        remove(songId)
        audio.dashSegmentUrls.forEachIndexed { index, url ->
            segments[url] = Segment(songId, LosslessStreamCache.segmentKeyFor(songId, "${audio.sourceTag}/$index/${pathDigest(url)}"))
        }
        entries[songId] = Entry(audio, audio.resolvedAtMs.takeIf { it > 0L } ?: now())
    }

    @Synchronized
    fun fresh(songId: String): ResolvedLosslessAudio? =
        entries[songId]?.takeIf { now() - it.atMs in 0 until maxAgeMs && !it.audio.dashManifestXml.isNullOrBlank() }?.audio

    @Synchronized
    fun ownerOf(segmentUrl: String): String? = segments[segmentUrl]?.songId

    /** Where a segment is kept on the phone: the same for every signature of the same file. */
    @Synchronized
    fun cacheKeyOf(segmentUrl: String): String? = segments[segmentUrl]?.cacheKey

    @Synchronized
    fun remove(songId: String) {
        entries.remove(songId)?.let { forgetSegments(songId, it) }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        segments.clear()
    }

    private fun forgetSegments(songId: String, entry: Entry) {
        entry.audio.dashSegmentUrls.forEach { url -> if (segments[url]?.songId == songId) segments.remove(url) }
    }

    /** The address without its host and signature. */
    private fun pathDigest(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').substringAfter("://").substringAfter('/', "")
        return MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))
            .take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** As long as the resolver trusts its own answer ([KtorOnDeviceLosslessResolver]). */
        const val MAX_AGE_MS = 30 * 60_000L
        private const val MAX_SONGS = 64
    }
}

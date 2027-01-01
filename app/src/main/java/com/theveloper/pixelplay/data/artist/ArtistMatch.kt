package com.theveloper.pixelplay.data.artist

import com.theveloper.pixelplay.brain.BrainText
import com.theveloper.pixelplay.data.canvas.CatalogIsrcSearch

/**
 * Which artist of the catalogue is meant. Many share a name (there are nine called MONO), so the name alone never
 * decides: it has to be the same name, and the same artist has to be credited on a song the listener knows from
 * them. When that leaves a doubt, the answer is "nobody": a page without lettering is better than another
 * artist's.
 */
internal object ArtistMatch {
    /** So many songs are asked for: more would hardly tell more. */
    const val SONGS_BY_ISRC = 3
    const val SONGS_BY_NAME = 3

    private const val SAME_SONG_MS = 4_000L

    /** Every other album has one of these, by anybody. */
    private val Everywhere = setOf("intro", "outro", "interlude", "untitled", "skit", "prelude", "home", "track 1")

    /** Names are the same without case, accents and signs. One of nothing but signs has to be the very same. */
    fun sameName(a: String, b: String): Boolean {
        val one = CatalogIsrcSearch.normalize(a)
        val other = CatalogIsrcSearch.normalize(b)
        return if (one.isEmpty() || other.isEmpty()) a.trim().equals(b.trim(), ignoreCase = true) else one == other
    }

    /** Title and kind of recording, as one key: a live take is another song. */
    fun songKey(title: String): String = BrainText.cleanTitle(title).let { "${it.title}|${it.versionFlags}" }

    /** The songs worth asking for by name, the ones that say most first. */
    fun tellingSongs(artist: KnownArtist): List<KnownSong> = artist.songs
        .filter { it.title.isNotBlank() && BrainText.cleanTitle(it.title).title !in Everywhere }
        .distinctBy { songKey(it.title) }
        .sortedByDescending { it.title.length.coerceAtMost(24) }

    /**
     * The id of [artist], from songs the catalogue found for it. Null when nobody fits, or two do about equally.
     */
    fun idOf(artist: KnownArtist, credits: List<SongCredit>): String? {
        val isrcs = artist.songs.mapNotNullTo(HashSet()) { it.isrc }
        val titles = tellingSongs(artist).associateBy { songKey(it.title) }
        // The same song on ten samplers is one song.
        val shared = HashMap<String, HashSet<String>>()
        for (credit in credits) {
            val key = songKey(credit.title)
            // Two of one name may even have a song of one name. Then its length tells them apart.
            val isKnown = titles[key]?.let { lengthsAgree(it.durationMs, credit.durationMs, SAME_SONG_MS) } == true
            if (credit.isrc !in isrcs && !isKnown) continue
            for (ref in credit.artists) if (sameName(ref.name, artist.name)) shared.getOrPut(ref.id) { HashSet() }.add(key)
        }
        val order = shared.entries.sortedByDescending { it.value.size }
        val first = order.firstOrNull() ?: return null
        val second = order.getOrNull(1)?.value?.size ?: 0
        return first.key.takeIf { first.value.size >= second * 3 }
    }
}

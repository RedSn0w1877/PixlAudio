package com.theveloper.pixelplay.data.artist

import com.theveloper.pixelplay.data.canvas.CatalogIsrcSearch
import com.theveloper.pixelplay.data.model.Song
import kotlin.math.abs

/**
 * The catalogue lists a song once for every album, sampler and country it came out on. Here it is one row, the
 * first one: that is the order of how much they are heard. Live takes, remixes and the like stay rows of their own.
 */
internal class SongMerger {
    private val isrcs = HashSet<String>()
    private val byKey = HashMap<String, MutableList<OnlineTrack>>()
    private val rows = ArrayList<OnlineTrack>()

    val songs: List<OnlineTrack> get() = rows.toList()

    fun add(tracks: List<OnlineTrack>) {
        for (track in tracks) {
            if (track.isrc != null && !isrcs.add(track.isrc)) continue
            val same = byKey.getOrPut(ArtistMatch.songKey(track.title) + "|" + mainArtist(track)) { ArrayList(1) }
            if (same.any { lengthsAgree(it.durationMs, track.durationMs, SAME_MS) }) continue
            same += track
            rows += track
        }
    }

    private fun mainArtist(track: OnlineTrack) = CatalogIsrcSearch.normalize(track.artists.firstOrNull() ?: track.artist)

    private companion object {
        const val SAME_MS = 3_000L
    }
}

/** Also when one of them is not known. */
internal fun lengthsAgree(a: Long, b: Long, within: Long) = a <= 0L || b <= 0L || abs(a - b) <= within

/** The listener's own songs by one artist. A row of the catalogue that is among them plays from there. */
internal class OwnedSongs(songs: List<Song>) {
    private val byKey = songs.groupBy { ArtistMatch.songKey(it.title) }

    fun of(track: OnlineTrack): Song? =
        byKey[ArtistMatch.songKey(track.title)]?.firstOrNull { lengthsAgree(it.duration, track.durationMs, CLOSE_MS) }

    private companion object {
        /** The same recording is a little longer on one album than on another. */
        const val CLOSE_MS = 6_000L
    }
}

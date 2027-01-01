package com.theveloper.pixelplay.presentation.components.newlook

import androidx.collection.LruCache
import androidx.compose.runtime.Immutable

/** What the tile of an album, a playlist or a mix showed: enough for the first frame of its page. */
@Immutable
internal data class PageHint(val name: String, val coverUri: String?)

/** Left here by whoever opens a page, so that it begins with its cover and name and not with an empty screen. */
internal object PageHints {
    private val hints = LruCache<String, PageHint>(100)

    fun ofAlbum(id: String): PageHint? = hints.get("album $id")
    fun ofPlaylist(id: String): PageHint? = hints.get("playlist $id")

    fun ofMix(id: String): PageHint? = hints.get("mix $id")

    /** @param id of the library, or [online]: two artists of one name have one id in the library. */
    fun ofArtist(id: String): PageHint? = hints.get("artist $id")

    fun online(catalogId: String) = "online $catalogId"

    /** The list of every song by an artist wears the photo of their page. */
    fun ofArtistSongs(id: Long): PageHint? = hints.get("artist songs $id")

    fun putArtistSongs(id: Long, hint: PageHint) {
        hints.put("artist songs $id", hint)
    }

    fun putArtist(id: String, hint: PageHint) {
        hints.put("artist $id", hint)
    }

    fun putAlbum(id: String, hint: PageHint) {
        hints.put("album $id", hint)
    }

    fun putPlaylist(id: String, hint: PageHint) {
        hints.put("playlist $id", hint)
    }

    fun putMix(id: String, hint: PageHint) {
        hints.put("mix $id", hint)
    }
}

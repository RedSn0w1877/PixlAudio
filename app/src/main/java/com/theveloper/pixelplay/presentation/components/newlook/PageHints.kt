package com.theveloper.pixelplay.presentation.components.newlook

import android.util.LruCache
import androidx.compose.runtime.Immutable

/** What the tile of an album or a playlist showed: enough for the first frame of its page. */
@Immutable
internal data class PageHint(val name: String, val coverUri: String?)

/** Left here by whoever opens a page, so that it begins with its cover and name and not with an empty screen. */
internal object PageHints {
    private val hints = LruCache<String, PageHint>(100)

    fun ofAlbum(id: String): PageHint? = hints.get("album $id")
    fun ofPlaylist(id: String): PageHint? = hints.get("playlist $id")

    fun putAlbum(id: String, hint: PageHint) {
        hints.put("album $id", hint)
    }

    fun putPlaylist(id: String, hint: PageHint) {
        hints.put("playlist $id", hint)
    }
}

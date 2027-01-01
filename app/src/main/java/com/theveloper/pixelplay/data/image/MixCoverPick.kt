package com.theveloper.pixelplay.data.image

/**
 * Which album covers a mix card or mix page shows (owner 2026-12-09: "the daily mix covers need to
 * have album covers"). Pure, unit-tested in MixCoverPickTest; the same rule runs on iOS.
 *
 * Rules:
 *  - Walk the mix in order and keep the first [COLLAGE_SIZE] covers that are new by album AND by
 *    artwork URI (two songs of one album, or two albums sharing one image, give one cover).
 *  - A song without artwork (null / blank URI) is skipped. An unknown album id ([UNKNOWN_ALBUM_IDS])
 *    only counts by its URI.
 *  - A tile shows the first one, which is also the cover of the mix's own page.
 */
object MixCoverPick {

    /** So many covers a saved plan keeps of a mix. */
    const val COLLAGE_SIZE = 4

    /** Album ids that mean "not known" (MediaStore's 0, the app's -1 sentinel). */
    private val UNKNOWN_ALBUM_IDS = longArrayOf(0L, -1L)

    /** Up to [max] artwork URIs from [items], distinct by album and by URI, in the mix's order. */
    inline fun <T> pick(
        items: List<T>,
        max: Int = COLLAGE_SIZE,
        albumId: (T) -> Long,
        artUri: (T) -> String?,
    ): List<String> {
        if (max <= 0 || items.isEmpty()) return emptyList()
        val out = ArrayList<String>(max)
        val seenAlbums = HashSet<Long>(max * 2)
        val seenUris = HashSet<String>(max * 2)
        for (item in items) {
            val uri = artUri(item)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            if (uri in seenUris) continue
            val album = albumId(item)
            if (isKnownAlbum(album) && album in seenAlbums) continue
            seenUris.add(uri)
            if (isKnownAlbum(album)) seenAlbums.add(album)
            out.add(uri)
            if (out.size >= max) break
        }
        return out
    }

    fun isKnownAlbum(albumId: Long): Boolean {
        for (unknown in UNKNOWN_ALBUM_IDS) if (albumId == unknown) return false
        return true
    }
}

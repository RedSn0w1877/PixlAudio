package com.theveloper.pixelplay.data.network.spotify

/**
 * The URL of the largest image in a Spotify `images` list (by width x height), so a cover is
 * imported at the best resolution Spotify lists instead of whichever entry happens to come first.
 * Entries without a size count as 0 x 0; on a tie (or when no entry has a size) the earlier entry
 * wins, which keeps Spotify's own largest-first order. Null when no entry has a URL.
 */
fun List<SpotifyImage>?.largestImageUrl(): String? {
    if (this.isNullOrEmpty()) return null
    var best: String? = null
    var bestArea = -1L
    for (image in this) {
        val url = image.url?.takeIf { it.isNotBlank() } ?: continue
        val w = (image.width ?: 0).coerceAtLeast(0).toLong()
        val h = (image.height ?: 0).coerceAtLeast(0).toLong()
        val area = w * h
        if (area > bestArea) {
            bestArea = area
            best = url
        }
    }
    return best
}

package com.theveloper.pixelplay.data.stream

/**
 * How [CloudStreamProxy] cuts one response into upstream byte ranges. The player gets what the
 * subclass asks for (YouTube: 512 KB pieces one after another, which keeps the first byte early and
 * the CDN happy; the FLAC source: 1 MB, three at a time). A whole-song download (the offline worker,
 * the listening cache) has no first byte to protect and only wants the file soon, so it takes at least
 * [DOWNLOAD_PIECE_BYTES] pieces, [DOWNLOAD_PARALLELISM] at a time: the live check measured a YouTube
 * download at about one round trip per 512 KB piece before (handoff/2026-12-09-fetch-speed.md).
 */
internal object UpstreamPiecePolicy {

    const val MIN_PIECE_BYTES = 64_000L
    const val MAX_PIECE_BYTES = 4_000_000L
    const val MAX_PARALLELISM = 4

    const val DOWNLOAD_PIECE_BYTES = 1_048_576L
    const val DOWNLOAD_PARALLELISM = 4

    fun pieceBytes(requested: Long, isDownload: Boolean): Long =
        (if (isDownload) maxOf(requested, DOWNLOAD_PIECE_BYTES) else requested)
            .coerceIn(MIN_PIECE_BYTES, MAX_PIECE_BYTES)

    fun parallelism(requested: Int, isDownload: Boolean): Int =
        (if (isDownload) maxOf(requested, DOWNLOAD_PARALLELISM) else requested)
            .coerceIn(1, MAX_PARALLELISM)
}

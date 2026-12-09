package com.theveloper.pixelplay.data.stream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class UpstreamPiecePolicyTest {

    @Test
    fun `the player gets what the source asks for`() {
        assertEquals(512_000L, UpstreamPiecePolicy.pieceBytes(512_000L, isDownload = false))
        assertEquals(1, UpstreamPiecePolicy.parallelism(1, isDownload = false))
        assertEquals(1_048_576L, UpstreamPiecePolicy.pieceBytes(1_048_576L, isDownload = false))
        assertEquals(3, UpstreamPiecePolicy.parallelism(3, isDownload = false))
    }

    @Test
    fun `a download takes bigger pieces several at a time`() {
        assertEquals(UpstreamPiecePolicy.DOWNLOAD_PIECE_BYTES, UpstreamPiecePolicy.pieceBytes(512_000L, isDownload = true))
        assertEquals(UpstreamPiecePolicy.DOWNLOAD_PARALLELISM, UpstreamPiecePolicy.parallelism(1, isDownload = true))
        // A source that already asks for more keeps it.
        assertEquals(2_000_000L, UpstreamPiecePolicy.pieceBytes(2_000_000L, isDownload = true))
    }

    @Test
    fun `requests stay within the memory bounds`() {
        assertEquals(UpstreamPiecePolicy.MIN_PIECE_BYTES, UpstreamPiecePolicy.pieceBytes(10L, isDownload = false))
        assertEquals(UpstreamPiecePolicy.MAX_PIECE_BYTES, UpstreamPiecePolicy.pieceBytes(50_000_000L, isDownload = true))
        assertEquals(UpstreamPiecePolicy.MAX_PARALLELISM, UpstreamPiecePolicy.parallelism(99, isDownload = false))
        assertEquals(1, UpstreamPiecePolicy.parallelism(0, isDownload = false))
    }
}

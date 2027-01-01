package com.theveloper.pixelplay.data.image

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MixCoverPickTest {

    private data class Row(val album: Long, val art: String?)

    private fun pick(vararg rows: Row, max: Int = MixCoverPick.COLLAGE_SIZE) =
        MixCoverPick.pick(rows.toList(), max, albumId = { it.album }, artUri = { it.art })

    @Test
    fun `first four distinct albums in mix order`() {
        val covers = pick(
            Row(1, "a1"), Row(1, "a1"), Row(2, "b"), Row(1, "a1-other-track"), Row(3, "c"), Row(4, "d"), Row(5, "e"),
        )
        assertEquals(listOf("a1", "b", "c", "d"), covers)
    }

    @Test
    fun `same image under two album ids counts once`() {
        assertEquals(listOf("x", "y"), pick(Row(1, "x"), Row(2, "x"), Row(3, "y")))
    }

    @Test
    fun `songs without artwork are skipped`() {
        assertEquals(listOf("a", "b"), pick(Row(1, null), Row(2, ""), Row(3, "  "), Row(4, "a"), Row(5, "b")))
    }

    @Test
    fun `unknown album ids only count by uri`() {
        assertEquals(listOf("a", "b", "c"), pick(Row(0, "a"), Row(0, "b"), Row(-1, "c"), Row(0, "a")))
    }

    @Test
    fun `negative unified library album ids are real albums`() {
        val album = -4_000_000_000_123L
        assertEquals(listOf("a"), pick(Row(album, "a"), Row(album, "a-again")))
    }

    @Test
    fun `edge cases`() {
        assertTrue(pick().isEmpty())
        assertTrue(pick(Row(1, "a"), max = 0).isEmpty())
        assertEquals(listOf("a"), pick(Row(1, "a"), Row(2, "b"), max = 1))
    }
}

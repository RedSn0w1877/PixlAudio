package com.theveloper.pixelplay.data.network.spotify

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SpotifyImagesTest {

    @Test
    fun `largest by area whatever the order`() {
        val images = listOf(
            SpotifyImage("small", 64, 64),
            SpotifyImage("big", 640, 640),
            SpotifyImage("medium", 300, 300),
        )
        assertEquals("big", images.largestImageUrl())
    }

    @Test
    fun `area not width decides`() {
        val images = listOf(SpotifyImage("wide", 1000, 100), SpotifyImage("square", 500, 500))
        assertEquals("square", images.largestImageUrl())
    }

    @Test
    fun `no sizes keeps the first usable entry`() {
        val images = listOf(SpotifyImage(null, 900, 900), SpotifyImage("", 800, 800), SpotifyImage("first"), SpotifyImage("second"))
        assertEquals("first", images.largestImageUrl())
    }

    @Test
    fun `ties keep the earlier entry and sized beats unsized`() {
        assertEquals("a", listOf(SpotifyImage("a", 640, 640), SpotifyImage("b", 640, 640)).largestImageUrl())
        assertEquals("sized", listOf(SpotifyImage("unsized"), SpotifyImage("sized", 64, 64)).largestImageUrl())
    }

    @Test
    fun `empty or null`() {
        assertNull(emptyList<SpotifyImage>().largestImageUrl())
        assertNull((null as List<SpotifyImage>?).largestImageUrl())
    }
}

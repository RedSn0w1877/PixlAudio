package com.theveloper.pixelplay.data.canvas

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Variant choice on the recorded tall master playlist (2026-12-03). */
class HlsVariantPickerTest {

    private val variants = HlsVariantPicker.parse(
        CanvasFixtures.text("hls_tall_master.m3u8"),
        CanvasFixtures.FOUND_TALL_VIDEO,
    )

    @Test
    fun `reads every stream rendition and skips the i-frame playlists`() {
        assertEquals(28, variants.size)
        assertTrue(variants.all { it.url.startsWith("https://mvod.itunes.apple.com/") && it.url.endsWith(".m3u8") })
        assertTrue(variants.none { it.url.contains("iframes") })
        assertEquals(12, variants.count { it.isAvc })
    }

    @Test
    fun `the cheapest h264 rendition at least as wide as the card`() {
        val pick = HlsVariantPicker.pick(variants, targetShortSidePx = 1000)!!
        assertEquals(1078 to 1438, pick.width to pick.height)
        assertEquals(4016538L, pick.bandwidth)
        assertTrue(pick.isAvc)

        val small = HlsVariantPicker.pick(variants, targetShortSidePx = 600)!!
        assertEquals(664 to 886, small.width to small.height)
        assertTrue(small.isAvc)
    }

    @Test
    fun `the largest there is when nothing is as wide as the card`() {
        val pick = HlsVariantPicker.pick(variants, targetShortSidePx = 4000)!!
        assertEquals(1078, pick.width)
        assertEquals(4016538L, pick.bandwidth)
    }

    @Test
    fun `full-bleed size - a 2 px larger rendition at 3x the bitrate doesn't win`() {
        // Seen live on 2026-12-04: 1078x1438 at 4 Mbps and 1080x1440 at 14 Mbps, nothing near 1800 px.
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=14244543,CODECS="avc1.640028",RESOLUTION=1080x1440
            big.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4016538,CODECS="avc1.640028",RESOLUTION=1078x1438
            same.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2812386,CODECS="avc1.640028",RESOLUTION=830x1106
            small.m3u8
        """.trimIndent()
        val parsed = HlsVariantPicker.parse(master, "https://mvod.itunes.apple.com/a/master.m3u8")
        val pick = HlsVariantPicker.pick(parsed, targetShortSidePx = 1800)!!
        assertEquals(1078 to 4016538L, pick.width to pick.bandwidth)
        // The extended player (2026-12-09) draws it 1080 px wide: 1078 is sharp enough, and cheaper.
        val fullWidth = HlsVariantPicker.pick(parsed, targetShortSidePx = 1080)!!
        assertEquals(1078 to 4016538L, fullWidth.width to fullWidth.bandwidth)
    }

    @Test
    fun `hevc only when there is no h264, and relative uris resolve against the master`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=100,CODECS="hvc1.2.4.L123.B0",RESOLUTION=486x648
            v/low.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=200,CODECS="hvc1.2.4.L123.B0",RESOLUTION=1080x1440
            /abs/high.m3u8
        """.trimIndent()
        val parsed = HlsVariantPicker.parse(master, "https://mvod.itunes.apple.com/a/b/master.m3u8")
        assertEquals("https://mvod.itunes.apple.com/a/b/v/low.m3u8", parsed[0].url)
        assertEquals("https://mvod.itunes.apple.com/abs/high.m3u8", parsed[1].url)
        assertEquals(1080, HlsVariantPicker.pick(parsed, 900)!!.width)
        assertNull(HlsVariantPicker.pick(emptyList(), 900))
    }
}

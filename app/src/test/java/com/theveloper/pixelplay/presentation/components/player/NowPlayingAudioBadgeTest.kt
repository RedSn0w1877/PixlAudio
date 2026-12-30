package com.theveloper.pixelplay.presentation.components.player

import com.theveloper.pixelplay.data.spotiflac.AudioFileFacts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class NowPlayingAudioBadgeTest {

    @Test
    fun `formats bit depth and sample rate cleanly for Hi-Res and CD-quality FLAC`() {
        assertEquals("24-bit/192 kHz", formatBitDepthAndSampleRate(24, 192_000))
        assertEquals("24-bit/96 kHz", formatBitDepthAndSampleRate(24, 96_000))
        assertEquals("24-bit/88.2 kHz", formatBitDepthAndSampleRate(24, 88_200))
        assertEquals("16-bit/44.1 kHz", formatBitDepthAndSampleRate(16, 44_100))
        assertEquals("48 kHz", formatBitDepthAndSampleRate(null, 48_000))
    }

    @Test
    fun `Now Playing badge shows active bit depth and sample rate in both normal and developer modes`() {
        assertEquals(
            "Studio Pro \u2022 24-bit/192 kHz",
            formatNowPlayingAudioBadge(
                showAudioFileInfo = false,
                mimeType = "audio/flac",
                bitrate = null,
                sampleRate = 192_000,
                bitDepth = 24,
                fallbackTierLabel = "High",
            )
        )
        assertEquals(
            "24-bit/192 kHz \u2022 Studio Pro \u2022 FLAC",
            formatNowPlayingAudioBadge(
                showAudioFileInfo = true,
                mimeType = "audio/flac",
                bitrate = null,
                sampleRate = 192_000,
                bitDepth = 24,
                fallbackTierLabel = "High",
            )
        )
        assertEquals(
            "Pro \u2022 16-bit/44.1 kHz",
            formatNowPlayingAudioBadge(
                showAudioFileInfo = false,
                mimeType = "audio/flac",
                bitrate = null,
                sampleRate = 44_100,
                bitDepth = 16,
                fallbackTierLabel = "High",
            )
        )
        assertEquals(
            "High \u2022 48 kHz",
            formatNowPlayingAudioBadge(
                showAudioFileInfo = false,
                mimeType = "audio/opus",
                bitrate = 256_000,
                sampleRate = 48_000,
                bitDepth = null,
                fallbackTierLabel = "High",
            )
        )
        assertEquals(
            "24-bit/192 kHz \u2022 Studio Pro \u2022 FLAC \u2022 Spatial",
            formatNowPlayingAudioBadge(
                showAudioFileInfo = true,
                mimeType = "audio/flac",
                bitrate = null,
                sampleRate = 192_000,
                bitDepth = 24,
                fallbackTierLabel = "High",
                spatialFileInfo = "Spatial",
            )
        )
    }

    @Test
    fun `AudioFileFacts parses raw 34-byte STREAMINFO initializationData for 24-bit 192 kHz`() {
        val streamInfo = ByteArray(34)
        // Byte 10..13: 20 bits sampleRate (192000 = 0x2EE00), 3 bits channels-1 (1), 5 bits bps-1 (23 = 0x17)
        val sr = 192_000
        val chMinus1 = 1
        val bpsMinus1 = 23
        streamInfo[10] = ((sr ushr 12) and 0xFF).toByte()
        streamInfo[11] = ((sr ushr 4) and 0xFF).toByte()
        streamInfo[12] = (((sr and 0x0F) shl 4) or (chMinus1 shl 1) or (bpsMinus1 ushr 4)).toByte()
        streamInfo[13] = ((bpsMinus1 and 0x0F) shl 4).toByte()

        val facts = AudioFileFacts.parseFlacStreamInfo(streamInfo)
        assertNotNull(facts)
        assertEquals(192_000, facts!!.sampleRateHz)
        assertEquals(24, facts.bitDepth)
        assertEquals(2, facts.channels)
    }
}

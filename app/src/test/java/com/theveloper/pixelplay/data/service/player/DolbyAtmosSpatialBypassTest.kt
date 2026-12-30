package com.theveloper.pixelplay.data.service.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import com.theveloper.pixelplay.data.spatial.SpatialFixtures
import com.theveloper.pixelplay.data.spatial.SpatialProfile
import com.theveloper.pixelplay.data.spatial.SpatialRender
import com.theveloper.pixelplay.data.spatial.playback.SpatialPreviewTables
import com.theveloper.pixelplay.data.spatial.playback.SpatialStageLink
import com.theveloper.pixelplay.data.spatial.playback.SpatialStageProcessor
import com.theveloper.pixelplay.data.spatial.playback.SpatialStageState
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

@OptIn(UnstableApi::class)
class DolbyAtmosSpatialBypassTest {

    private val tables = SpatialPreviewTables.parse(SpatialFixtures.previewTable())

    @Test
    fun `hardware Dolby Atmos bypasses custom stereo spatial DSP while stereo FLAC and software-only Atmos do not`() {
        val hardwareDecoders: (String) -> List<DolbyAtmosRoutingPolicy.DecoderCandidate> = { mime ->
            when (mime) {
                MimeTypes.AUDIO_E_AC3_JOC -> listOf(
                    DolbyAtmosRoutingPolicy.DecoderCandidate("c2.dolby.eac3.decoder", hardwareAccelerated = true)
                )
                MimeTypes.AUDIO_AC4 -> listOf(
                    DolbyAtmosRoutingPolicy.DecoderCandidate("OMX.dolby.ac4.decoder", hardwareAccelerated = false)
                )
                else -> emptyList()
            }
        }
        val softwareOnlyDecoders: (String) -> List<DolbyAtmosRoutingPolicy.DecoderCandidate> = { _ ->
            listOf(
                DolbyAtmosRoutingPolicy.DecoderCandidate("c2.android.eac3.decoder", hardwareAccelerated = false),
                DolbyAtmosRoutingPolicy.DecoderCandidate("OMX.google.eac3.decoder", hardwareAccelerated = false),
                DolbyAtmosRoutingPolicy.DecoderCandidate("ffmpeg", hardwareAccelerated = false),
            )
        }

        // Native Dolby Atmos (E-AC-3 JOC & AC-4) WITH hardware decoder -> BYPASS custom stereo HRTF.
        assertTrue(
            DolbyAtmosRoutingPolicy.shouldBypassCustomSpatialDsp(
                mimeType = MimeTypes.AUDIO_E_AC3_JOC,
                decoderLookup = hardwareDecoders,
            )
        )
        assertTrue(
            DolbyAtmosRoutingPolicy.shouldBypassCustomSpatialDsp(
                mimeType = MimeTypes.AUDIO_AC4,
                decoderLookup = hardwareDecoders,
            )
        )
        assertTrue(
            DolbyAtmosRoutingPolicy.shouldBypassCustomSpatialDsp(
                mimeType = MimeTypes.AUDIO_MP4,
                codecs = "ac-4.02.01.00",
                decoderLookup = hardwareDecoders,
            )
        )

        // Native Dolby Atmos WITHOUT hardware decoder (software decoders only) -> do NOT bypass.
        assertFalse(
            DolbyAtmosRoutingPolicy.shouldBypassCustomSpatialDsp(
                mimeType = MimeTypes.AUDIO_E_AC3_JOC,
                decoderLookup = softwareOnlyDecoders,
            )
        )
        assertFalse(
            DolbyAtmosRoutingPolicy.shouldBypassCustomSpatialDsp(
                mimeType = MimeTypes.AUDIO_AC4,
                decoderLookup = softwareOnlyDecoders,
            )
        )

        // Standard stereo FLAC / PCM / Opus -> NEVER bypass custom spatial audio / HRTF!
        assertFalse(
            DolbyAtmosRoutingPolicy.shouldBypassCustomSpatialDsp(
                mimeType = MimeTypes.AUDIO_FLAC,
                decoderLookup = hardwareDecoders,
            )
        )
        assertFalse(
            DolbyAtmosRoutingPolicy.shouldBypassCustomSpatialDsp(
                mimeType = MimeTypes.AUDIO_RAW,
                decoderLookup = hardwareDecoders,
            )
        )
        assertFalse(
            DolbyAtmosRoutingPolicy.shouldBypassCustomSpatialDsp(
                mimeType = MimeTypes.AUDIO_OPUS,
                decoderLookup = hardwareDecoders,
            )
        )
    }

    @Test
    fun `SpatialStageProcessor passes hardware Atmos PCM untouched and resumes HRTF processing on stereo FLAC`() {
        val link = object : SpatialStageLink {
            override var state: SpatialStageState = SpatialStageState(
                tables = tables,
                profile = SpatialProfile.SURROUND,
                wet = true,
                nativeAtmosBypass = false,
            )
            val atmosUris = mutableSetOf("spotify://atmosTrack1")

            override fun renditionOf(uri: String?): SpatialRender? = null
            override fun isNativeAtmosBypassed(uri: String?): Boolean = uri in atmosUris
            override fun onStreamStarted(mediaId: String?, render: SpatialRender?, formatSupported: Boolean) = Unit
        }

        val processor = SpatialStageProcessor(link)
        val stereo48k = AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        val inputSamples = ShortArray(4_800 * 2).also { arr ->
            val rnd = Random(42)
            for (i in arr.indices) arr[i] = rnd.nextInt(-10_000, 10_000).toShort()
        }

        fun runSamples(samples: ShortArray): ShortArray {
            val out = ShortArray(samples.size)
            var done = 0
            while (done < samples.size) {
                val count = minOf(960 * 2, samples.size - done)
                val buf = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.nativeOrder())
                for (i in 0 until count) buf.putShort(samples[done + i])
                buf.flip()
                processor.queueInput(buf)
                val output = processor.output
                for (i in 0 until count) out[done + i] = output.short
                done += count
            }
            return out
        }

        // 1. Hardware Dolby Atmos item on first stream -> SpatialStageProcessor stays idle (bit-identical PCM).
        link.state = SpatialStageState(
            tables = tables,
            profile = SpatialProfile.SURROUND,
            wet = true,
            nativeAtmosBypass = true,
        )
        processor.configure(stereo48k)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        processor.onStreamStarting(
            newStream = true,
            identified = true,
            mediaId = "atmosTrack1",
            uri = "spotify://atmosTrack1",
        )
        val atmosOutput = runSamples(inputSamples)
        assertArrayEquals(inputSamples, atmosOutput, "Native hardware Atmos must bypass custom stereo HRTF bit-for-bit")

        // 2. Next item is standard stereo FLAC -> custom spatial audio / HRTF engages normally and alters PCM!
        link.state = SpatialStageState(
            tables = tables,
            profile = SpatialProfile.SURROUND,
            wet = true,
            nativeAtmosBypass = false,
        )
        processor.configure(stereo48k)
        processor.onStreamStarting(
            newStream = true,
            identified = true,
            mediaId = "stereoFlacTrack2",
            uri = "spotify://stereoFlacTrack2",
        )
        val stereoOutput = runSamples(inputSamples)
        assertFalse(
            inputSamples.contentEquals(stereoOutput),
            "Standard stereo FLAC must continue routing through custom spatial / HRTF DSP",
        )

        // 3. Per-item Atmos URI bypass (even when global nativeAtmosBypass is false) stays completely transparent on fresh stream.
        processor.reset()
        processor.configure(stereo48k)
        // Simulate fresh stream where SpatialStageLink reports isNativeAtmosBypassed(uri) == true on sample 0.
        link.state = SpatialStageState(
            tables = tables,
            profile = SpatialProfile.SURROUND,
            wet = false,
            nativeAtmosBypass = false,
        )
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        link.state = SpatialStageState(
            tables = tables,
            profile = SpatialProfile.SURROUND,
            wet = true,
            nativeAtmosBypass = false,
        )
        processor.onStreamStarting(
            newStream = true,
            identified = true,
            mediaId = "atmosTrack1",
            uri = "spotify://atmosTrack1",
        )
        val perItemAtmosOutput = runSamples(inputSamples)
        assertArrayEquals(inputSamples, perItemAtmosOutput, "Per-item Atmos URI bypass must pass audio through unmodified")
    }

    @Test
    fun `SurroundDownmixProcessor passes 5_1 and 7_1 PCM through unmodified when native hardware Atmos bypass is active`() {
        var atmosBypass = true
        val processor = SurroundDownmixProcessor { atmosBypass }

        val format51 = AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT)
        val format71 = AudioFormat(48_000, 8, C.ENCODING_PCM_FLOAT)

        // Bypass active (native hardware Atmos): multichannel format stays intact and processor is inactive.
        assertEquals(format51, processor.configure(format51))
        assertFalse(processor.isActive())
        assertEquals(format71, processor.configure(format71))
        assertFalse(processor.isActive())

        // Bypass inactive (non-Atmos surround): downmixes 5.1 -> stereo (2 channels) as normal.
        atmosBypass = false
        val downmixed = processor.configure(format51)
        assertEquals(2, downmixed.channelCount)
        assertTrue(processor.isActive())
    }
}

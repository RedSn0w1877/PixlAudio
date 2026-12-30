package com.theveloper.pixelplay.data.cloudstudio

import java.io.File
import java.nio.file.Path
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class FlacEncoderTest {
    @TempDir lateinit var directory: Path

    private fun encode(samples: ShortArray, channels: Int, rate: Int, chunk: Int = 1000): Pair<File, Long> {
        val file = directory.resolve("out.flac").toFile()
        val encoder = FlacEncoder(file, rate, channels)
        var offset = 0
        val frames = samples.size / channels
        while (offset < frames) {
            val take = minOf(chunk, frames - offset)
            encoder.write(samples.copyOfRange(offset * channels, (offset + take) * channels), take)
            offset += take
        }
        return file to encoder.finish()
    }

    private fun music(frames: Int, rate: Int, seed: Int = 7): ShortArray {
        val random = Random(seed)
        val out = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val t = i.toDouble() / rate
            val tone = 9000 * sin(2 * PI * 220 * t) + 4000 * sin(2 * PI * 331 * t + 0.3)
            val l = tone + random.nextInt(-300, 300)
            val r = tone * 0.8 + 2500 * sin(2 * PI * 440 * t) + random.nextInt(-300, 300)
            out[2 * i] = l.toInt().coerceIn(-32768, 32767).toShort()
            out[2 * i + 1] = r.toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    @Test fun `stereo music round-trips bit for bit with every CRC and the MD5 intact`() {
        // 3 s plus a partial last block, written in odd-sized chunks.
        val frames = 44_100 * 3 + 1_234
        val pcm = music(frames, 44_100)
        val (file, total) = encode(pcm, 2, 44_100, chunk = 777)
        assertEquals(frames.toLong(), total)
        val decoded = FlacTestDecoder(file.readBytes()).decode()
        assertEquals(44_100, decoded.sampleRate)
        assertEquals(2, decoded.channels)
        assertEquals(16, decoded.bitsPerSample)
        assertEquals(frames.toLong(), decoded.totalSamples)
        assertEquals(4096, decoded.maxBlockSize)
        assertTrue(decoded.minFrameSize in 1..decoded.maxFrameSize)
        assertArrayEquals(pcm, decoded.samples)
        // Real compression: well under 16-bit PCM.
        assertTrue(file.length() < frames * 4L * 9 / 10, "FLAC should be smaller than PCM (${file.length()} bytes)")
    }

    @Test fun `extremes, silence, full-scale noise and 48 kHz round-trip`() {
        val rate = 48_000
        val frames = 4096 * 2 + 17
        val random = Random(3)
        val pcm = ShortArray(frames * 2) { i ->
            when {
                i < 4096 * 2 -> 0 // digital silence: CONSTANT subframes
                i < 4096 * 4 -> random.nextInt(-32768, 32768).toShort().toInt() // noise: VERBATIM
                i % 4 == 0 -> Short.MAX_VALUE.toInt()
                else -> Short.MIN_VALUE.toInt()
            }.toShort()
        }
        val (file, total) = encode(pcm, 2, rate)
        assertEquals(frames.toLong(), total)
        val decoded = FlacTestDecoder(file.readBytes()).decode()
        assertEquals(rate, decoded.sampleRate)
        assertArrayEquals(pcm, decoded.samples)
    }

    @Test fun `mono, an unusual rate and a song shorter than one block`() {
        val rate = 37_800 // no frame code: "from STREAMINFO"
        val frames = 300
        val pcm = ShortArray(frames) { (sin(it / 5.0) * 20_000).toInt().toShort() }
        val (file, total) = encode(pcm, 1, rate)
        assertEquals(frames.toLong(), total)
        val decoded = FlacTestDecoder(file.readBytes()).decode()
        assertEquals(1, decoded.channels)
        assertEquals(rate, decoded.sampleRate)
        assertEquals(1, decoded.frameCount)
        assertArrayEquals(pcm, decoded.samples)
    }

    @Test fun `many frames exercise the multi-byte frame numbers`() {
        // > 128 frames needs the two-byte coded number; a short block size keeps the test fast.
        val frames = 4096 * 130 + 5
        val pcm = ShortArray(frames * 2) { ((it * 37) % 2000 - 1000).toShort() }
        val (file, _) = encode(pcm, 2, 44_100, chunk = 65_536)
        val decoded = FlacTestDecoder(file.readBytes()).decode()
        assertEquals(131, decoded.frameCount)
        assertArrayEquals(pcm, decoded.samples)
    }

    @Test fun `CRC helpers match the published check values`() {
        val check = "123456789".toByteArray()
        // CRC-8/SMBUS (poly 0x07, init 0) check value 0xF4; CRC-16/UMTS (poly 0x8005, init 0) check value 0xFEE8.
        assertEquals(0xF4, FlacEncoder.crc8(check, check.size))
        assertEquals(0xFEE8, FlacEncoder.crc16(check, check.size))
    }

    @Test fun `24-bit 192 kHz stereo music round-trips bit for bit with RICE2, CRCs and 3-byte MD5 intact`() {
        val rate = 192_000
        val frames = 4096 * 3 + 777
        val random = Random(19)
        val pcm = IntArray(frames * 2)
        for (i in 0 until frames) {
            val t = i.toDouble() / rate
            val tone = 3_500_000.0 * sin(2 * PI * 440 * t) + 1_200_000.0 * sin(2 * PI * 1320 * t + 0.4)
            val l = (tone + random.nextInt(-25_000, 25_000)).toInt().coerceIn(-8_388_608, 8_388_607)
            val r = (tone * 0.85 + 900_000.0 * sin(2 * PI * 880 * t) + random.nextInt(-25_000, 25_000))
                .toInt().coerceIn(-8_388_608, 8_388_607)
            pcm[2 * i] = l
            pcm[2 * i + 1] = r
        }
        val file = directory.resolve("hires24_192.flac").toFile()
        val encoder = FlacEncoder(file, sampleRate = rate, channels = 2, bitsPerSample = 24)
        var offset = 0
        while (offset < frames) {
            val take = minOf(1_333, frames - offset)
            encoder.write(pcm.copyOfRange(offset * 2, (offset + take) * 2), take)
            offset += take
        }
        assertEquals(frames.toLong(), encoder.finish())

        val bytes = file.readBytes()
        val decoded = FlacTestDecoder(bytes).decode()
        assertEquals(192_000, decoded.sampleRate)
        assertEquals(2, decoded.channels)
        assertEquals(24, decoded.bitsPerSample)
        assertEquals(frames.toLong(), decoded.totalSamples)
        assertTrue(decoded.usedRice2, "24-bit audio with wide residuals should use 5-bit RICE2 coding")
        assertArrayEquals(pcm, decoded.intSamples)
        assertTrue(file.length() < frames * 6L * 9 / 10, "24-bit FLAC should compress smaller than raw 24-bit PCM")

        val facts = com.theveloper.pixelplay.data.spotiflac.AudioFileFacts.parse(bytes)
        assertEquals(com.theveloper.pixelplay.data.spotiflac.AudioFileFacts.Format.FLAC, facts.format)
        assertEquals(192_000, facts.sampleRateHz)
        assertEquals(24, facts.bitDepth)
        assertEquals(2, facts.channels)
    }

    @Test fun `24-bit extremes, silence, full-scale noise and 96 kHz round-trip`() {
        val rate = 96_000
        val frames = 4096 * 2 + 29
        val random = Random(42)
        val pcm = IntArray(frames * 2) { i ->
            when {
                i < 4096 * 2 -> 0 // digital silence: CONSTANT
                i < 4096 * 4 -> random.nextInt(-8_388_608, 8_388_608) // full-scale 24-bit noise: VERBATIM / 25-bit side
                i % 4 == 0 -> 8_388_607
                i % 4 == 1 -> -8_388_608
                i % 4 == 2 -> -8_388_608
                else -> 8_388_607
            }
        }
        val file = directory.resolve("hires24_extremes.flac").toFile()
        val encoder = FlacEncoder(file, sampleRate = rate, channels = 2, bitsPerSample = 24)
        encoder.write(pcm, frames)
        assertEquals(frames.toLong(), encoder.finish())

        val decoded = FlacTestDecoder(file.readBytes()).decode()
        assertEquals(rate, decoded.sampleRate)
        assertEquals(24, decoded.bitsPerSample)
        assertArrayEquals(pcm, decoded.intSamples)
    }

    @Test fun `packed 24-bit PCM and float PCM keep low 8 bits intact without 16-bit truncation`() {
        // Odd LSB values (e.g. +1, -1, +127, -255, +8388607, -8388608) would be destroyed by 16-bit truncation.
        val expected = intArrayOf(
            1, -1,
            127, -128,
            255, -255,
            65_537, -65_537,
            8_388_607, -8_388_608,
            3_141_593, -2_718_281,
        )
        val frames = expected.size / 2

        // 1. Packed 24-bit little-endian PCM
        val leBytes = ByteArray(expected.size * 3)
        expected.forEachIndexed { i, s ->
            leBytes[3 * i] = s.toByte()
            leBytes[3 * i + 1] = (s shr 8).toByte()
            leBytes[3 * i + 2] = (s shr 16).toByte()
        }
        val leFile = directory.resolve("packed24_le.flac").toFile()
        FlacEncoder(leFile, sampleRate = 96_000, channels = 2, bitsPerSample = 24).use { enc ->
            enc.writePcm24(leBytes, frames)
            assertEquals(frames.toLong(), enc.finish())
        }
        assertArrayEquals(expected, FlacTestDecoder(leFile.readBytes()).decode().intSamples)

        // 2. IEEE 754 float PCM (bit-exact for all 24-bit integers scaled by 2^23)
        val floats = FloatArray(expected.size) { expected[it] / 8_388_608.0f }
        val floatFile = directory.resolve("float24.flac").toFile()
        FlacEncoder(floatFile, sampleRate = 192_000, channels = 2, bitsPerSample = 24).use { enc ->
            enc.writeFloat(floats, frames)
            assertEquals(frames.toLong(), enc.finish())
        }
        val decodedFloat = FlacTestDecoder(floatFile.readBytes()).decode()
        assertEquals(24, decodedFloat.bitsPerSample)
        assertArrayEquals(expected, decodedFloat.intSamples)
    }
}

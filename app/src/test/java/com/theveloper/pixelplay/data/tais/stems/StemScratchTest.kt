package com.theveloper.pixelplay.data.tais.stems

import com.theveloper.pixelplay.data.tais.TaisInstrumentalIndex
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** A song on disk instead of in memory must read back as the same song. */
class StemScratchTest {
    @TempDir
    lateinit var dir: File

    private fun tone(size: Int, step: Double) = FloatArray(size) { (0.7 * sin(it * step)).toFloat() }

    private fun written(left: FloatArray, right: FloatArray, sourceRate: Int = RATE) =
        StemScratch(File(dir, "song.pcm"), sourceRate, RATE).apply {
            for (i in left.indices) add(left[i], right[i])
            finish()
        }

    /** What it stands in for: the whole song in an array, resampled into another one. */
    private fun resampled(source: FloatArray, sourceRate: Int): FloatArray {
        val ratio = RATE.toDouble() / sourceRate
        return FloatArray((source.size * ratio).toInt()) { i ->
            val position = i / ratio
            val before = position.toInt().coerceIn(0, source.size - 1)
            val after = (before + 1).coerceIn(0, source.size - 1)
            val fraction = (position - before).toFloat()
            source[before] * (1 - fraction) + source[after] * fraction
        }
    }

    @Test
    fun `every rate and length comes back as if the song had been resampled in memory`() {
        for (rate in listOf(22_050, 32_000, RATE, 48_000, 96_000)) for (size in listOf(1, 2, 1_000, 2 * rate + 13)) {
            val left = tone(size, 0.031)
            val right = tone(size, 0.017)
            written(left, right, rate).use { song ->
                val expected = resampled(left, rate)
                assertEquals(expected.size, song.frames, "$size samples at $rate Hz")
                val readLeft = FloatArray(song.frames)
                val readRight = FloatArray(song.frames)
                song.read(0, song.frames, readLeft, readRight)
                assertArrayEquals(expected, readLeft, 1e-6f, "$size samples at $rate Hz")
                assertArrayEquals(resampled(right, rate), readRight, 1e-6f)
            }
        }
    }

    @Test
    fun `before its start and after its end the song is mirrored`() {
        for (size in listOf(1, 2, 700, 40_000)) {
            val left = tone(size, 0.01)
            written(left, left).use { song ->
                val pad = 512
                val around = FloatArray(size + 2 * pad)
                song.readMirrored(-pad, around, FloatArray(around.size))
                val expected = FloatArray(around.size) { i ->
                    val sample = i - pad
                    left[(if (sample < 0) -sample else if (sample < size) sample else 2 * size - 2 - sample).coerceIn(0, size - 1)]
                }
                assertArrayEquals(expected, around, 0f, "$size samples")
            }
        }
        // A piece from the middle, longer than one block on disk.
        val left = tone(60_000, 0.01)
        written(left, left).use { song ->
            val piece = FloatArray(20_000)
            song.readMirrored(25_000, piece, FloatArray(piece.size))
            assertArrayEquals(left.copyOfRange(25_000, 45_000), piece, 0f)
        }
    }

    @Test
    fun `the WAV is complete and holds the samples`() {
        val file = File(dir, "out.wav")
        val left = tone(30_000, 0.02)
        StemWavWriter(file, left.size, RATE).use { wav -> for (sample in left) wav.add(sample, 3 * sample) }
        assertTrue(TaisInstrumentalIndex.isCompleteStem(file))
        assertEquals(44L + left.size * 4, file.length())
        val bytes = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(left.size * 4, bytes.getInt(40))
        assertEquals(RATE, bytes.getInt(24))
        for (i in listOf(0, 1, 16_372, 16_373, 16_374, left.size - 1)) {
            assertEquals((left[i] * Short.MAX_VALUE).toInt().toShort(), bytes.getShort(44 + i * 4), "sample $i")
            assertEquals(((3 * left[i]).coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort(), bytes.getShort(46 + i * 4))
        }
    }

    private companion object {
        const val RATE = 44_100
    }
}

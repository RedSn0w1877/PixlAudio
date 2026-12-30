package com.theveloper.pixelplay.data.tais.stems

import com.theveloper.pixelplay.data.tais.TaisAiEngine
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** A song that is separated piece by piece must not show where the pieces meet. */
class TaisStemSeparatorChunksTest {
    @TempDir
    lateinit var dir: File

    /** The model hears a voice in nothing: every sample belongs to the instrumental. */
    private val separator = TaisStemSeparator(
        mockk<TaisAiEngine> {
            coEvery { runInference(any(), any(), any()) } answers {
                thirdArg<ByteBuffer>().let { while (it.remaining() >= 4) it.putFloat(0f) }
            }
        },
        mockk(),
    )

    @Test
    fun `without a voice in it, the instrumental is the song itself`() = runBlocking {
        // Shorter than a piece, up to the first seam and past it, and several pieces.
        for (size in listOf(900, 262_144, 262_145, 700_000)) {
            val left = FloatArray(size) { (0.4 * sin(it * 0.05) + 0.3 * sin(it * 0.6)).toFloat() }
            val right = FloatArray(size) { (0.5 * sin(it * 0.011)).toFloat() }
            val vocalsFile = File(dir, "vocals.wav")
            var steps = 0
            StemScratch(File(dir, "mix.pcm"), RATE, RATE).use { mix ->
                for (i in 0 until size) mix.add(left[i], right[i])
                mix.finish()
                StemScratch(File(dir, "instrumental.pcm"), RATE, RATE).use { instrumental ->
                    val levels = StemWavWriter(vocalsFile, size, RATE).use { vocals ->
                        separator.separateChunks(mix, instrumental, vocals) { done, total ->
                            steps++
                            assertTrue(done in 1..total)
                        }
                    }
                    assertEquals(size, instrumental.frames)
                    val readLeft = FloatArray(size)
                    val readRight = FloatArray(size)
                    instrumental.read(0, size, readLeft, readRight)
                    assertArrayEquals(left, readLeft, 1e-3f, "$size samples")
                    assertArrayEquals(right, readRight, 1e-3f, "$size samples")
                    assertEquals(1f, levels.rmsMatchGain(size), 1e-3f)
                    assertEquals(maxOf(left.maxOf { abs(it) }, right.maxOf { abs(it) }), levels.peak, 1e-3f)
                }
            }
            assertTrue(steps >= if (size > 262_144) 2 else 1, "$steps pieces")
            // And the voice is silence.
            val samples = ByteBuffer.wrap(vocalsFile.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(44 + size * 4, samples.capacity())
            for (at in 44 until samples.capacity() step 2) assertTrue(abs(samples.getShort(at).toInt()) < 40, "byte $at")
        }
    }

    private companion object {
        const val RATE = 44_100
    }
}

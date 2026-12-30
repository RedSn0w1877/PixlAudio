package com.theveloper.pixelplay.data.cache

import com.theveloper.pixelplay.data.spotiflac.AudioFileFacts
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** The pieces are ffmpeg's: `-f dash` for the song, one fragment per frame for the silence. */
class FlacInMp4Test {
    @TempDir lateinit var directory: Path

    private val target get() = directory.resolve("song.flac").toFile()

    private fun fixture(name: String) = checkNotNull(javaClass.classLoader!!.getResourceAsStream("dash/$name")) { name }.use { it.readBytes() }
    private fun pieces(vararg names: String) = names.map(::fixture).reduce(ByteArray::plus)
    private fun file(bytes: ByteArray): File = directory.resolve("song.part").toFile().apply { writeBytes(bytes) }

    /** What is in the `mdat` boxes of [mp4], which has no box inside another that matters here. */
    private fun music(mp4: ByteArray): ByteArray {
        var at = 0
        var found = ByteArray(0)
        while (at < mp4.size) {
            val size = ByteBuffer.wrap(mp4).getInt(at)
            if (String(mp4, at + 4, 4) == "mdat") found += mp4.copyOfRange(at + 8, at + size)
            at += size
        }
        return found
    }

    private fun samplesIn(flac: ByteArray) =
        ((flac[21].toLong() and 0xF) shl 32) or (ByteBuffer.wrap(flac).getInt(22).toLong() and 0xFFFFFFFFL)

    @Test
    fun `the frames of all pieces, in order, behind a header that knows how many samples there are`() {
        val song = pieces("init.mp4", "1.mp4", "2.mp4", "3.mp4")
        assertTrue(FlacInMp4.extract(file(song), target))
        val flac = target.readBytes()
        assertArrayEquals(music(song), flac.copyOfRange(42, flac.size))
        assertEquals("fLaC", String(flac, 0, 4))
        // STREAMINFO is the only block, and the last one.
        assertArrayEquals(byteArrayOf(0x80.toByte(), 0, 0, 34), flac.copyOfRange(4, 8))
        assertEquals(AudioFileFacts(AudioFileFacts.Format.FLAC, 44_100, 16, 2), AudioFileFacts.parse(flac))
        // 12 seconds, as ffmpeg decodes them; their own header says 0, for "unknown".
        assertEquals(12 * 44_100L, samplesIn(flac))
    }

    /** Media3 looks for the end of the song too far back when it knows the longest frame, and gives up. */
    @Test
    fun `the longest frame is left open, everything else in the header stays`() {
        val song = pieces("init.mp4", "1.mp4", "2.mp4", "3.mp4")
        val info = String(song, Charsets.ISO_8859_1).indexOf("dfLa") + 12
        byteArrayOf(0, 0, 14, 0, 4, 0xE2.toByte()).copyInto(song, info + 4)
        assertTrue(FlacInMp4.extract(file(song), target))
        val written = target.readBytes().copyOfRange(8, 42)
        assertArrayEquals(song.copyOfRange(info, info + 7), written.copyOf(7))
        assertArrayEquals(ByteArray(3), written.copyOfRange(7, 10))
        assertArrayEquals(song.copyOfRange(info + 10, info + 13), written.copyOfRange(10, 13))
    }

    @Test
    fun `frames that are all as long as each other have their size elsewhere`() {
        val silence = fixture("silence.mp4")
        assertTrue(FlacInMp4.extract(file(silence), target))
        val flac = target.readBytes()
        assertArrayEquals(music(silence), flac.copyOfRange(42, flac.size))
        assertEquals(3 * 44_100L, samplesIn(flac))
    }

    @Test
    fun `a number of samples that was wrong takes the checksum with it, a right one keeps it`() {
        val song = pieces("init.mp4", "1.mp4", "2.mp4", "3.mp4")
        val info = String(song, Charsets.ISO_8859_1).indexOf("dfLa") + 12
        fun written(total: Int): ByteArray {
            val bytes = song.copyOf()
            ByteBuffer.wrap(bytes).putInt(info + 14, total)
            bytes.fill(5, info + 18, info + 34)
            assertTrue(FlacInMp4.extract(file(bytes), target))
            return target.readBytes()
        }
        val right = written(529_200)
        assertEquals(529_200L, samplesIn(right))
        assertTrue(right.copyOfRange(26, 42).all { it == 5.toByte() })
        val wrong = written(1_000)
        assertEquals(529_200L, samplesIn(wrong))
        assertTrue(wrong.copyOfRange(26, 42).all { it == 0.toByte() })
    }

    @Test
    fun `anything else is left alone`() {
        val others = mapOf(
            "AAC in pieces" to fixture("aac.m4a"),
            "a FLAC file" to fixture("other.flac"),
            "WebM" to byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(100),
            "an MP4 header alone" to fixture("init.mp4").copyOf(28),
            "pieces without their header" to fixture("1.mp4"),
            "nothing" to ByteArray(0),
            "next to nothing" to ByteArray(5),
        )
        for ((what, bytes) in others) {
            assertFalse(FlacInMp4.extract(file(bytes), target), what)
            assertFalse(target.exists(), what)
        }
    }

    @Test
    fun `a song that isn't whole or not in order is no file`() {
        val song = pieces("init.mp4", "1.mp4", "2.mp4", "3.mp4")
        val noise = song.copyOf().also { bytes ->
            val at = String(bytes, Charsets.ISO_8859_1).indexOf("mdat") + 4
            bytes.fill(7, at, at + 100)
        }
        val broken = mapOf(
            "cut off" to song.copyOf(song.size - 1),
            "cut off between a piece's index and its music" to song.copyOf(String(song, Charsets.ISO_8859_1).lastIndexOf("mdat") + 2),
            "a piece missing" to pieces("init.mp4", "1.mp4", "3.mp4"),
            "the last piece missing, where the header knows how long it should be" to pieces("init.mp4", "1.mp4", "2.mp4").also { bytes ->
                ByteBuffer.wrap(bytes).putInt(String(bytes, Charsets.ISO_8859_1).indexOf("dfLa") + 26, 529_200)
            },
            "a piece twice" to pieces("init.mp4", "1.mp4", "1.mp4", "2.mp4"),
            "noise for music" to noise,
            "no music" to fixture("init.mp4"),
        )
        for ((what, bytes) in broken) {
            assertThrows(IOException::class.java, { FlacInMp4.extract(file(bytes), target) }, what)
            assertFalse(target.exists(), what)
        }
    }

    /** Whatever a byte turns into, the answer is a file, "no" or an [IOException], never anything that would end the app. */
    @Test
    fun `damage anywhere in the indexes is an error like any other`() {
        val song = fixture("silence.mp4")
        val indexes = String(song, Charsets.ISO_8859_1).indexOf("mdat") + 4
        for (at in 0 until indexes) {
            val damaged = song.copyOf().also { it[at] = it[at].toInt().inv().toByte() }
            val written = try {
                FlacInMp4.extract(file(damaged), target)
            } catch (_: IOException) {
                false
            }
            assertEquals(written, target.exists(), "byte $at")
        }
    }
}

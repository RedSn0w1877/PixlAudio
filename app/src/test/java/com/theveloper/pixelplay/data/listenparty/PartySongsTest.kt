package com.theveloper.pixelplay.data.listenparty

import com.theveloper.pixelplay.listenparty.PartyMime
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** What the host hands out: one download per song, whatever the source does. */
class PartySongsTest {
    private val dir: File = Files.createTempDirectory("songs").toFile()
    private val nowMs = AtomicLong(1_000)
    private val flac = ByteArray(200_000) { i -> if (i < 4) "fLaC"[i].code.toByte() else i.toByte() }

    @AfterEach
    fun clean() {
        dir.deleteRecursively()
    }

    /** Gives [count] bytes, then breaks like a lost connection. */
    private class Cut(private val bytes: ByteArray, from: Int, private val until: Int) : InputStream() {
        private var at = from
        override fun read(): Int = if (at >= until) throw IOException("cut") else bytes[at++].toInt() and 0xFF
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (at >= until) throw IOException("cut")
            val n = minOf(len, until - at)
            bytes.copyInto(b, off, at, at + n)
            at += n
            return n
        }
    }

    private fun waitFor(until: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (!until()) {
            assertTrue(System.nanoTime() < end, "waited in vain")
            Thread.sleep(5)
        }
    }

    private fun PartySongs.all(id: String): ByteArray {
        val file = fileOf(id)!!
        val total = file.awaitInfo(2_000)!!.first.toInt()
        val out = ByteArray(total)
        var at = 0
        val part = ByteArray(10_000)
        while (at < total) {
            val n = file.read(at.toLong(), part, part.size, 2_000)
            part.copyInto(out, at, 0, n)
            at += n
        }
        return out
    }

    @Test
    fun `a stream that breaks goes on where it stopped`() {
        val asked = ArrayList<Long>()
        val songs = PartySongs(dir, { _, from ->
            synchronized(asked) { asked.add(from) }
            if (from == 0L) SongBytes(Cut(flac, 0, 90_000), flac.size.toLong(), "audio/mpeg")
            else SongBytes(ByteArrayInputStream(flac, from.toInt(), flac.size), flac.size.toLong(), null)
        }, nowMs::get)
        songs.want(listOf("a"))
        waitFor { songs.mimeOf("a") != null }
        assertEquals(PartyMime.FLAC, songs.mimeOf("a"), "the bytes say what it is, not the label")
        assertArrayEquals(flac, songs.all("a"))
        assertEquals(listOf(0L, 90_000L), asked)
        songs.close()
    }

    @Test
    fun `the rest of another version is not joined on`() {
        val songs = PartySongs(dir, { _, from ->
            if (from == 0L) SongBytes(Cut(flac, 0, 90_000), flac.size.toLong(), null)
            else SongBytes(ByteArrayInputStream(flac, from.toInt(), flac.size), 123_456, null)
        }, nowMs::get)
        songs.want(listOf("a"))
        waitFor { songs.fileOf("a")!!.hasFailed }
        assertNull(songs.mimeOf("a"))
        songs.close()
    }

    @Test
    fun `a song that cannot be had is asked for again after a while, not all the time`() {
        val asked = AtomicInteger()
        val songs = PartySongs(dir, { _, _ -> if (asked.incrementAndGet() == 1) null else SongBytes(ByteArrayInputStream(flac), flac.size.toLong(), null) }, nowMs::get)
        songs.want(listOf("a"))
        waitFor { songs.fileOf("a")?.hasFailed == true }
        repeat(20) { songs.want(listOf("a")) }
        assertEquals(1, asked.get())
        nowMs.addAndGet(10_001)
        songs.want(listOf("a"))
        waitFor { songs.mimeOf("a") != null }
        assertArrayEquals(flac, songs.all("a"))
        songs.close()
    }

    @Test
    fun `without a length the song is handed out once it is whole`() {
        val songs = PartySongs(dir, { _, _ -> SongBytes(ByteArrayInputStream(flac), -1, "audio/flac") }, nowMs::get)
        songs.want(listOf("a"))
        waitFor { songs.mimeOf("a") != null }
        assertArrayEquals(flac, songs.all("a"))
        songs.close()
    }

    @Test
    fun `only the current, the next and the last song are kept`() {
        val songs = PartySongs(dir, { _, _ -> SongBytes(ByteArrayInputStream(flac), flac.size.toLong(), null) }, nowMs::get)
        songs.want(listOf("a", "b"))
        songs.want(listOf("b", "c"))
        assertNotNull(songs.fileOf("a"))
        songs.want(listOf("c", "d"))
        assertNull(songs.fileOf("a"))
        assertNotNull(songs.fileOf("b"))
        waitFor { listOf("b", "c", "d").all { songs.fileOf(it)!!.isComplete } }
        assertEquals(3, dir.listFiles()!!.size)
        songs.close()
        assertEquals(0, dir.listFiles()!!.size)
    }
}

package com.theveloper.pixelplay.data.listenparty

import com.theveloper.pixelplay.listenparty.PartyMime
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** What the guests of a party get of a song that reaches the host in pieces. */
class SongFromPiecesTest {
    @TempDir lateinit var directory: Path

    private fun fixture(name: String) = checkNotNull(javaClass.classLoader!!.getResourceAsStream("dash/$name")) { name }.use { it.readBytes() }
    private val dir: File get() = directory.resolve("pieces").toFile()

    @Test
    fun `the pieces become one plain file whose length is known`() {
        val pieces = listOf("init.mp4", "1.mp4", "2.mp4", "3.mp4").map(::fixture).reduce(ByteArray::plus)
        songFromPieces(pieces.inputStream(), dir).use { song ->
            val bytes = song.stream.readBytes()
            assertEquals(PartyMime.FLAC, PartyMime.sniff(bytes))
            assertEquals(song.total, bytes.size.toLong())
            assertTrue(bytes.size > 60_000, "${bytes.size}")
        }
        assertEquals(emptyList<String>(), dir.list()!!.toList(), "nothing of it stays")
    }

    @Test
    fun `any other song goes on as it came`() {
        val plain = fixture("aac.m4a")
        songFromPieces(plain.inputStream(), dir).use { song ->
            assertEquals(plain.size.toLong(), song.total)
            assertArrayEquals(plain, song.stream.readBytes())
        }
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }

    @Test
    fun `a song that breaks off is no song and leaves nothing behind`() {
        val broken = object : InputStream() {
            private var left = 5_000
            override fun read(): Int = if (left-- > 0) 7 else throw IOException("gone")
        }
        assertThrows(IOException::class.java) { songFromPieces(broken, dir) }
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }
}

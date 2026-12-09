package com.theveloper.pixelplay.data.cache

import com.theveloper.pixelplay.data.cache.AudioDownloadTransfer.PartInfo
import com.theveloper.pixelplay.data.cache.AudioDownloadTransfer.ResumeDecision
import java.io.File
import java.net.ServerSocket
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** A download that failed halfway asks only for the missing bytes next time, and only appends the same file. */
class AudioDownloadResumeTest {
    @TempDir lateinit var directory: Path

    private val part = PartInfo(totalBytes = 1_000L, contentType = "audio/webm")

    @Test
    fun `the exact missing range of the same file is appended`() {
        assertEquals(
            ResumeDecision.Append(400L),
            AudioDownloadTransfer.decide(part, 400L, 206, "bytes 400-999/1000", "audio/webm")
        )
    }

    @Test
    fun `a whole-file answer starts over`() {
        assertEquals(ResumeDecision.Restart, AudioDownloadTransfer.decide(part, 400L, 200, null, "audio/webm"))
    }

    @Test
    fun `another file or another range is never spliced in`() {
        // Another length: the song now resolves to another source (FLAC instead of YouTube, another itag).
        assertEquals(ResumeDecision.Mismatch, AudioDownloadTransfer.decide(part, 400L, 206, "bytes 400-29999/30000", "audio/webm"))
        // Another type.
        assertEquals(ResumeDecision.Mismatch, AudioDownloadTransfer.decide(part, 400L, 206, "bytes 400-999/1000", "audio/flac"))
        // Not the range asked for.
        assertEquals(ResumeDecision.Mismatch, AudioDownloadTransfer.decide(part, 400L, 206, "bytes 0-999/1000", "audio/webm"))
        assertEquals(ResumeDecision.Mismatch, AudioDownloadTransfer.decide(part, 400L, 206, "bytes 400-499/1000", "audio/webm"))
        assertEquals(ResumeDecision.Mismatch, AudioDownloadTransfer.decide(part, 400L, 206, null, "audio/webm"))
    }

    @Test
    fun `the remembered facts survive a round trip`() {
        assertEquals(part, PartInfo.decode(part.encode()))
        assertEquals(PartInfo(5L, null), PartInfo.decode(PartInfo(5L, null).encode()))
        assertEquals(null, PartInfo.decode("garbage"))
    }

    /**
     * A tiny server: the first connection sends half the body and drops; later ones honour `Range`.
     * Records each request's Range header.
     */
    private fun flakyServer(body: ByteArray, contentType: String = "audio/webm"): Pair<ServerSocket, MutableList<String?>> {
        val server = ServerSocket(0)
        val ranges = Collections.synchronizedList(mutableListOf<String?>())
        Thread {
            var connection = 0
            while (!server.isClosed) {
                try {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        var range: String? = null
                        while (true) {
                            val line = reader.readLine()
                            if (line.isNullOrEmpty()) break
                            if (line.startsWith("Range:", ignoreCase = true)) range = line.substringAfter(':').trim()
                        }
                        ranges += range
                        val out = socket.getOutputStream()
                        val from = range?.removePrefix("bytes=")?.substringBefore('-')?.toIntOrNull()
                        if (connection++ == 0) {
                            out.write("HTTP/1.1 200 OK\r\nContent-Type: $contentType\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body, 0, body.size / 2)
                            out.flush()
                            // Dropped mid-body.
                        } else if (from != null) {
                            val headers = "HTTP/1.1 206 Partial Content\r\nContent-Type: $contentType\r\n" +
                                "Content-Range: bytes $from-${body.size - 1}/${body.size}\r\nContent-Length: ${body.size - from}\r\n\r\n"
                            out.write(headers.toByteArray())
                            out.write(body, from, body.size - from)
                            out.flush()
                        } else {
                            out.write("HTTP/1.1 200 OK\r\nContent-Type: $contentType\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body)
                            out.flush()
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }.apply { isDaemon = true; start() }
        return server to ranges
    }

    @Test
    fun `a dropped download resumes from where it stopped`() = runBlocking {
        val body = ByteArray(300 * 1024) { (it * 7).toByte() }
        val (server, ranges) = flakyServer(body)
        val client = OkHttpClient.Builder().readTimeout(10, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
        val pending = directory.resolve("song.part").toFile()
        try {
            val url = "http://127.0.0.1:${server.localPort}/audio"
            val first = withContext(Dispatchers.IO) { runCatching { AudioDownloadTransfer.fetch(client, url, pending, resumable = true) } }
            assertTrue(first.isFailure, "the first attempt was cut off")
            assertTrue(pending.isFile && pending.length() in 1 until body.size.toLong(), "the bytes received are kept")
            val kept = pending.length()

            val type = withContext(Dispatchers.IO) { AudioDownloadTransfer.fetch(client, url, pending, resumable = true) }
            assertEquals("audio/webm", type)
            assertEquals("bytes=$kept-", ranges.last())
            assertArrayEquals(body, pending.readBytes())
            assertFalse(File(pending.path + ".info").exists(), "a finished download leaves no notes behind")
        } finally {
            server.close()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdownNow()
        }
    }

    @Test
    fun `without resume a failure leaves nothing behind`() = runBlocking {
        val body = ByteArray(300 * 1024) { it.toByte() }
        val (server, _) = flakyServer(body)
        val client = OkHttpClient.Builder().readTimeout(10, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
        val pending = directory.resolve("plain.part").toFile()
        try {
            val url = "http://127.0.0.1:${server.localPort}/audio"
            val first = withContext(Dispatchers.IO) { runCatching { AudioDownloadTransfer.fetch(client, url, pending) } }
            assertTrue(first.isFailure)
            assertFalse(pending.exists())
        } finally {
            server.close()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdownNow()
        }
    }
}

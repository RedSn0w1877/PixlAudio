package com.theveloper.pixelplay.data.spotiflac

import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A source that refuses its audio to everyone is skipped for a while: no lookup, no request. */
class SpotiFLACAudioRefusedTest {

    @Test
    fun `a refused source is not asked again`() = runBlocking {
        val requests = AtomicInteger()
        val server = ServerSocket(0)
        Thread {
            while (!server.isClosed) {
                try {
                    server.accept().use { socket ->
                        requests.incrementAndGet()
                        val reader = socket.getInputStream().bufferedReader()
                        while (!reader.readLine().isNullOrEmpty()) { }
                        socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\n{}".toByteArray())
                    }
                } catch (_: Exception) {
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            val client = SpotiFLACClient(OkHttpClient()).apply {
                monochromeBaseUrl = "http://127.0.0.1:${server.localPort}"
            }
            val query = SpotiFLACTrackQuery("abc", "Song", "Artist", durationMs = 200_000L, isrc = "USUG11904206")
            assertFalse(client.isAudioRefused)
            client.markAudioRefused()
            assertTrue(client.isAudioRefused)
            assertNull(client.resolve(query))
            assertTrue(requests.get() == 0, "no request while the source refuses its audio")
        } finally {
            server.close()
        }
    }
}

package com.theveloper.pixelplay.listenparty.net

import com.theveloper.pixelplay.listenparty.GuestStage
import com.theveloper.pixelplay.listenparty.GuestStatus
import com.theveloper.pixelplay.listenparty.PartyEnd
import com.theveloper.pixelplay.listenparty.PartyGuest
import com.theveloper.pixelplay.listenparty.PartyHost
import com.theveloper.pixelplay.listenparty.PartyMime
import com.theveloper.pixelplay.listenparty.PartyTimeline
import com.theveloper.pixelplay.listenparty.PartyTrack
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A whole party over real sockets on this machine: the door, the clock, the audio, and phones that vanish. */
class LoopbackPartyTest {
    private val folder: File = Files.createTempDirectory("party").toFile()
    private val tokens = AtomicInteger()
    private val songs = HashMap<String, GrowingFile>()
    private val host = PartyHost("p", "Host", "android", "OPEN") { "token${tokens.incrementAndGet()}" }
    private val hostClock = { System.nanoTime() / 1_000 + 4_000_000_000L }
    private val server = PartyServer(host, hostClock, { synchronized(songs) { songs[it] } }, {})
    private val clients = CopyOnWriteArrayList<PartyClient>()

    @AfterEach
    fun close() {
        clients.forEach { it.close() }
        server.close()
        folder.deleteRecursively()
    }

    private fun guest(id: String, code: String = "OPEN", port: Int = server.port, clock: () -> Long = { System.nanoTime() / 1_000 }): PartyClient {
        val client = PartyClient(
            InetSocketAddress(InetAddress.getLoopbackAddress(), port), PartyGuest(id, id, "ios", code), clock,
            { GuestStatus.IN_SYNC to 0L }, {},
        )
        clients.add(client)
        client.start()
        return client
    }

    private fun eventually(what: String, seconds: Int = 8, check: () -> Boolean) {
        val until = System.nanoTime() + seconds * 1_000_000_000L
        while (System.nanoTime() < until) {
            if (check()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $what")
    }

    private fun open(url: String) = URI(url).toURL().openConnection(Proxy.NO_PROXY) as HttpURLConnection

    private val song = PartyTrack("s1", "Song", "Artist", "", "", 200_000, PartyMime.MP4)

    @Test
    fun `three guests share one song while it is still arriving`() {
        server.start()
        val bytes = ByteArray(3_000_000) { (it * 31 + it / 255).toByte() }
        val file = GrowingFile(File(folder, "s1"))
        synchronized(songs) { songs["s1"] = file }
        server.run { it.setTracks(song, null) }
        server.run { it.setTimeline(PartyTimeline(1, "s1", true, 1_000_000, hostClock(), 1_000_000)) }
        val guests = (1..3).map { guest("g$it") }
        guests.forEach { client -> eventually("${client.guest} in") { client.guest.stage == GuestStage.IN && client.guest.playable() != null } }
        eventually("all four listed") { guests.all { it.guest.members.size == 4 } }

        val got = arrayOfNulls<ByteArray>(3)
        val readers = guests.mapIndexed { i, client ->
            thread {
                val connection = open(client.url(song))
                // One from the start, one from the middle, one from near the end.
                connection.setRequestProperty("Range", "bytes=${i * 1_400_000}-")
                assertEquals(206, connection.responseCode)
                assertEquals("audio/mp4", connection.contentType)
                got[i] = connection.inputStream.readBytes()
            }
        }
        Thread.sleep(100)
        file.begin(bytes.size.toLong(), PartyMime.MP4)
        for (at in bytes.indices step 100_000) {
            file.write(bytes.copyOfRange(at, at + 100_000), 100_000)
            Thread.sleep(5)
        }
        readers.forEach { it.join(15_000) }
        for (i in 0..2) assertArrayEquals(bytes.copyOfRange(i * 1_400_000, bytes.size), got[i])
        assertTrue(file.isComplete)
    }

    @Test
    fun `the clocks agree over a real socket`() {
        server.start()
        // A phone that was started at another time.
        val client = guest("g1", clock = { System.nanoTime() / 1_000 - 777_000_000L })
        eventually("clock") { client.guest.stage == GuestStage.IN && client.guest.clock.offsetUs() != null }
        Thread.sleep(800)
        val error = abs(client.guest.clock.offsetUs()!! - 4_777_000_000L)
        assertTrue(error < 2_000, "clock error $error us")
    }

    @Test
    fun `the audio is only for guests`() {
        server.start()
        val file = GrowingFile(File(folder, "s1")).apply { begin(4, PartyMime.FLAC); write("fLaC".encodeToByteArray(), 4) }
        synchronized(songs) { songs["s1"] = file }
        server.run { it.setTracks(song, null) }
        val base = "http://127.0.0.1:${server.port}"
        assertEquals(403, open("$base/t/s1.m4a?k=guess").responseCode)
        assertEquals(400, open("$base/anything").responseCode)
        val client = guest("g1")
        eventually("in") { client.guest.stage == GuestStage.IN }
        val mine = open(client.url(song))
        assertEquals("audio/flac", mine.contentType)
        assertEquals("fLaC", mine.inputStream.readBytes().decodeToString())
        val probe = open(client.url(song)).apply { requestMethod = "HEAD" }
        assertEquals(200, probe.responseCode)
        assertEquals(4, probe.contentLength)
        assertEquals(403, open(client.url(song.copy(key = "s9"))).responseCode)
        server.run { it.remove("g1", 0) }
        eventually("shown out") { client.guest.end == PartyEnd.REMOVED }
        assertEquals(403, open(client.url(song)).responseCode)
    }

    @Test
    fun `asking at the door`() {
        server.start()
        val client = guest("g1", code = "")
        eventually("asked") { client.guest.stage == GuestStage.WAITING }
        server.run { host -> host.requests().flatMap { host.approve(it.conn) } }
        eventually("let in") { client.guest.stage == GuestStage.IN }
        val other = guest("g2", code = "")
        eventually("asked") { other.guest.stage == GuestStage.WAITING }
        server.run { host -> host.requests().flatMap { host.deny(it.conn, hostClock()) } }
        eventually("turned away") { other.guest.end == PartyEnd.DENIED }
    }

    @Test
    fun `a cut connection heals by itself`() {
        server.start()
        // The guest reaches the host through a wire this test can cut.
        val wire = Wire(server.port)
        val client = guest("g1", port = wire.port)
        eventually("in") { client.guest.stage == GuestStage.IN }
        wire.cut()
        eventually("noticed") { client.guest.stage == GuestStage.RECONNECTING }
        eventually("back") { client.guest.stage == GuestStage.IN && client.guest.members.size == 2 }
        wire.close()
    }

    @Test
    fun `the host leaves and everyone knows`() {
        server.start()
        val guests = (1..3).map { guest("g$it") }
        eventually("in") { guests.all { it.guest.stage == GuestStage.IN } }
        server.close()
        eventually("over") { guests.all { it.guest.end == PartyEnd.OVER } }
        eventually("port closed") { runCatching { Socket("127.0.0.1", server.port).close() }.isFailure }
    }

    @Test
    fun `a guest that leaves makes room`() {
        server.start()
        val guests = (1..3).map { guest("g$it") }
        eventually("in") { guests.all { it.guest.stage == GuestStage.IN } }
        val late = guest("g4")
        eventually("full") { late.guest.end == PartyEnd.FULL }
        guests[0].close()
        eventually("gone") { guests[1].guest.members.size == 3 }
        val again = guest("g5")
        eventually("in") { again.guest.stage == GuestStage.IN }
        assertFalse(guests[1].guest.members.any { it.id == "g1" })
    }

    @Test
    fun `a song that never arrives does not hold a guest for ever`() {
        val file = GrowingFile(File(folder, "x"))
        assertEquals(null, file.awaitInfo(30))
        file.begin(10, PartyMime.MP4)
        file.write(ByteArray(4), 4)
        val buffer = ByteArray(10)
        assertEquals(4, file.read(0, buffer, 10, 30))
        assertTrue(runCatching { file.read(4, buffer, 10, 30) }.isFailure)
        file.fail("no stream")
        assertTrue(runCatching { file.read(4, buffer, 10, 5_000) }.isFailure)
        file.close()
        assertFalse(File(folder, "x").exists())
    }

    /** Forwards bytes both ways until told to stop. */
    private class Wire(private val target: Int) {
        private val server = java.net.ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        private val sockets = CopyOnWriteArrayList<Socket>()
        val port: Int get() = server.localPort

        init {
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val near = server.accept()
                        val far = Socket(InetAddress.getLoopbackAddress(), target)
                        sockets.add(near)
                        sockets.add(far)
                        thread(isDaemon = true) { runCatching { near.getInputStream().copyTo(far.getOutputStream(), 1) } }
                        thread(isDaemon = true) { runCatching { far.getInputStream().copyTo(near.getOutputStream(), 1) } }
                    }
                }
            }
        }

        fun cut() = sockets.forEach { runCatching { it.close() } }.also { sockets.clear() }
        fun close() { server.close(); cut() }
    }
}

package com.theveloper.pixelplay.data.cache

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import com.theveloper.pixelplay.data.database.SongCacheDao
import com.theveloper.pixelplay.data.database.SongCacheEntity
import com.theveloper.pixelplay.data.spotify.SpotifyStreamProxy
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import java.net.ServerSocket
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** What stays on the phone of a song that came in segments. */
class SegmentedCopyTest {
    @TempDir lateinit var directory: Path

    private val rows = ConcurrentHashMap<String, SongCacheEntity>()
    private val work = mockk<WorkManager>(relaxed = true)
    @Volatile private var online = true
    private val servers = mutableListOf<ServerSocket>()

    private fun fixture(name: String) = checkNotNull(javaClass.classLoader!!.getResourceAsStream("dash/$name")) { name }.use { it.readBytes() }
    private fun pieces(vararg names: String) = names.map(::fixture).reduce(ByteArray::plus)
    private val song = pieces("init.mp4", "1.mp4", "2.mp4", "3.mp4")

    /** The app as it starts, with [rows] in its database. */
    private fun manager(states: () -> Unit = {}, entries: () -> List<SongCacheEntity> = { rows.values.toList() }): AudioCacheManager {
        val context = mockk<Context>(relaxed = true)
        every { context.getSystemService(ConnectivityManager::class.java) } returns mockk(relaxed = true) {
            every { activeNetwork } answers { if (online) mockk<Network>() else null }
            every { getNetworkCapabilities(any()) } returns mockk(relaxed = true) { every { hasCapability(any()) } returns true }
        }
        every { context.filesDir } returns directory.resolve("files").toFile().apply { mkdirs() }
        every { context.cacheDir } returns directory.resolve("cache").toFile().apply { mkdirs() }
        val dao = mockk<SongCacheDao>(relaxed = true)
        val looked = CountDownLatch(1)
        coEvery { dao.getAllEntries() } answers { looked.countDown(); entries() }
        every { dao.getAllCacheStatesFlow() } answers { states(); emptyFlow() }
        coEvery { dao.getAutoCacheEntriesOldestFirst() } answers { rows.values.filter { !it.isPermanent && it.isComplete } }
        coEvery { dao.get(any()) } answers { rows[firstArg()] }
        coEvery { dao.upsert(any()) } answers { firstArg<SongCacheEntity>().let { rows[it.songId] = it }; Unit }
        coEvery { dao.delete(any()) } answers { rows.remove(firstArg<String>()); Unit }
        // What it finds at its start is what was there before, never what a test saves afterwards.
        return AudioCacheManager(context, dao, work).also { assertTrue(looked.await(10, TimeUnit.SECONDS)) }
    }

    /** The app's own server, which can't say how long a song in segments will be. */
    private fun proxy(body: ByteArray): SpotifyStreamProxy {
        val server = ServerSocket(0).also { servers += it }
        Thread {
            runCatching {
                while (true) server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) { /* the request */ }
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: audio/mp4\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n".toByteArray())
                        body.toList().chunked(50_000).forEach { part ->
                            write("${part.size.toString(16)}\r\n".toByteArray() + part.toByteArray() + "\r\n".toByteArray())
                        }
                        write("0\r\n\r\n".toByteArray())
                        flush()
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        return mockk {
            coEvery { getProxyUrl(any()) } returns "http://127.0.0.1:${server.localPort}/song"
            coEvery { ensureReady() } returns true
        }
    }

    private fun until(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            assertTrue(System.nanoTime() < deadline, what)
            Thread.sleep(10)
        }
    }

    @AfterEach
    fun stop() = servers.forEach { it.close() }

    @Test
    fun `it is one FLAC file, whoever asked for it`() = runBlocking {
        for (asked in listOf(true, false)) {
            rows.clear()
            val manager = manager()
            val copy = manager.downloadAndCache(proxy(song), "track", isPermanent = asked)!!
            val folder = if (asked) manager.downloadsDir else manager.cacheDir
            assertEquals(File(folder, "track.flac").canonicalFile, copy.canonicalFile)
            assertEquals("fLaC", String(copy.readBytes(), 0, 4))
            val entry = manager.getPlayableFileEntry("track")!!
            assertTrue(entry.isFinal)
            assertEquals(asked, entry.isPermanent)
            // Nothing of the way there is left behind.
            assertEquals(if (asked) listOf("track.flac") else emptyList<String>(), manager.downloadsDir.list()!!.toList())
            copy.delete()
        }
    }

    @Test
    fun `what can't be made into one file stays as it came`() = runBlocking {
        val manager = manager()
        for (body in listOf(pieces("init.mp4", "1.mp4", "3.mp4"), fixture("aac.m4a"))) {
            rows.clear()
            val copy = manager.downloadAndCache(proxy(body), "track", isPermanent = true)!!
            assertEquals("track.m4a", copy.name)
            assertArrayEquals(body, copy.readBytes())
            assertEquals(listOf("track.m4a"), manager.downloadsDir.list()!!.toList())
        }
    }

    @Test
    fun `copies an earlier version saved in segments become one file, and the old ones go a start later`() = runBlocking {
        val downloads = directory.resolve("files/downloads").toFile().apply { mkdirs() }
        val automatic = directory.resolve("cache/audio_cache").toFile().apply { mkdirs() }
        fun put(id: String, folder: File, bytes: ByteArray) = File(folder, "$id.m4a").apply {
            writeBytes(bytes)
            rows[id] = SongCacheEntity(id, path, length(), folder == downloads, true, 1L, 2L)
        }
        val asked = put("asked", downloads, song)
        val own = put("own", automatic, song)
        val aac = put("aac", downloads, fixture("aac.m4a"))

        val manager = manager()
        until("one file each") { listOf("asked", "own").all { rows.getValue(it).filePath.endsWith(".flac") } }
        for (id in listOf("asked", "own")) {
            val entry = manager.getPlayableFileEntry(id)!!
            assertEquals("fLaC", String(entry.file.readBytes(), 0, 4))
            assertEquals(id == "asked", entry.isPermanent)
            assertEquals(2L, rows.getValue(id).lastAccessedAt)
        }
        assertTrue(asked.exists() && own.exists())

        manager()
        until("the old ones gone") { !asked.exists() && !own.exists() }
        assertEquals(setOf("asked.flac", "aac.m4a"), downloads.list()!!.toSet())
        assertEquals(setOf("own.flac"), automatic.list()!!.toSet())
        assertEquals(aac.path, rows.getValue("aac").filePath)
        assertTrue(manager.getPlayableFileEntry("own")!!.isFinal)
    }

    /** Between the two starts a song can go in every way a song goes. */
    @Test
    fun `whatever becomes of a song, nothing of it is left behind`() = runBlocking {
        val downloads = directory.resolve("files/downloads").toFile().apply { mkdirs() }
        val automatic = directory.resolve("cache/audio_cache").toFile().apply { mkdirs() }
        for ((id, folder) in listOf("removed" to downloads, "cleared" to automatic, "promoted" to automatic)) File(folder, "$id.m4a").apply {
            writeBytes(song)
            rows[id] = SongCacheEntity(id, path, length(), folder == downloads, true, 1L, 2L)
        }
        val manager = manager()
        until("one file each") { rows.values.all { it.filePath.endsWith(".flac") } }

        manager.removeDownload("removed")
        until("removed") { !rows.containsKey("removed") }
        assertEquals("promoted.flac", manager.downloadAndCache(mockk(), "promoted", isPermanent = true)!!.name)
        manager.clearAutoCache()
        assertEquals(setOf("promoted"), rows.keys.toSet())
        assertEquals(listOf("promoted.flac"), downloads.list()!!.toList())
        assertEquals(emptyList<String>(), automatic.list()!!.toList())
    }

    @Test
    fun `the app's own FLAC copies go when a higher quality is chosen, nothing else does`() = runBlocking {
        val manager = manager()
        manager.downloadAndCache(proxy(song), "own", isPermanent = false)
        manager.downloadAndCache(proxy(song), "asked", isPermanent = true)
        manager.downloadAndCache(proxy(fixture("aac.m4a")), "aac", isPermanent = false)
        assertTrue(manager.getPlayableFileEntry("own")!!.isFinal)
        assertFalse(manager.getPlayableFileEntry("aac")!!.isFinal)
        manager.forgetOwnFlacCopies()
        assertEquals(setOf("asked", "aac"), rows.keys.toSet())
        assertEquals(listOf("aac.m4a"), manager.cacheDir.list()!!.toList())
        assertEquals(listOf("asked.flac"), manager.downloadsDir.list()!!.toList())
    }

    /** Songs heard before Tidal was there lie on the phone as YouTube had them. */
    @Test
    fun `a download is fetched afresh where the app's own copy is no FLAC, unless there is no network`() = runBlocking {
        val manager = manager()
        fun own(id: String, extension: String) = File(manager.cacheDir, "$id.$extension").apply {
            writeBytes(ByteArray(100) { 1 })
            rows[id] = SongCacheEntity(id, path, 100L, false, true, 1L, 2L)
        }
        val heard = own("heard", "webm")
        own("best", "flac")
        own("away", "webm")
        manager.requestDownload("heard")
        manager.requestDownload("best")
        until("both asked for") { rows.getValue("heard").isPermanent && rows.getValue("best").isPermanent }
        assertFalse(rows.getValue("heard").isComplete)
        assertFalse(heard.exists())
        assertTrue(rows.getValue("best").isComplete)

        online = false
        manager.requestDownload("away")
        until("kept") { rows.getValue("away").isPermanent }
        assertTrue(rows.getValue("away").isComplete)
        assertEquals(setOf("best.flac", "away.webm"), manager.downloadsDir.list()!!.toSet())
        verify(timeout = 5_000, exactly = 1) { work.enqueueUniqueWork(any<String>(), any<ExistingWorkPolicy>(), any<OneTimeWorkRequest>()) }
    }

    /** The marks in the song lists. Making whole files of old copies can take a while. */
    @Test
    fun `what is saved shows at once, whatever there is to repair`() {
        val shown = CountDownLatch(1)
        val repairing = CountDownLatch(1)
        manager(states = { shown.countDown() }, entries = { repairing.await(10, TimeUnit.SECONDS); emptyList() })
        assertTrue(shown.await(5, TimeUnit.SECONDS))
        repairing.countDown()
    }
}

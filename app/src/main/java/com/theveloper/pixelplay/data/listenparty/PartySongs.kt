package com.theveloper.pixelplay.data.listenparty

import com.theveloper.pixelplay.listenparty.PartyMime
import com.theveloper.pixelplay.listenparty.PartyText
import com.theveloper.pixelplay.listenparty.net.GrowingFile
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * The songs the host hands out: the one that plays and the one after it. Each is fetched once, from the same place this phone's
 * own player gets it, into a file every guest reads while it still grows.
 *
 * [want] and [mimeOf] are called on the main thread, [fileOf] from the connections' threads.
 */
class PartySongs(
    private val dir: File,
    private val source: PartySongSource,
    private val nowMs: () -> Long,
) : Closeable {
    private class Song(val file: GrowingFile)

    private val lock = Any()
    private val songs = LinkedHashMap<String, Song>()
    private val failedAtMs = HashMap<String, Long>()
    private val counter = AtomicInteger()
    private var closed = false

    init {
        dir.mkdirs()
        // Whatever a party that ended with the process left behind.
        dir.listFiles()?.forEach { it.delete() }
    }

    /** These songs are needed, the current one first. The one before stays a while: a guest may still be reading its end. */
    fun want(ids: List<String>) {
        synchronized(lock) {
            if (closed) return
            for (id in ids) {
                if (!PartyText.isKey(id)) continue
                val have = songs[id]
                if (have != null && !have.file.hasFailed) {
                    // The most recently wanted ones are the last to go.
                    songs.remove(id)
                    songs[id] = have
                    continue
                }
                if (have != null) {
                    songs.remove(id)
                    have.file.close()
                    failedAtMs[id] = nowMs()
                }
                val failed = failedAtMs[id]
                if (failed != null && nowMs() - failed < RETRY_AFTER_MS) continue
                failedAtMs.remove(id)
                val song = Song(GrowingFile(File(dir, "song-${counter.incrementAndGet()}")))
                songs[id] = song
                Thread({ fetch(id, song.file) }, "party-song").apply { isDaemon = true }.start()
            }
            val old = songs.keys.filter { it !in ids }
            for (id in old.dropLast(KEEP_OLD)) songs.remove(id)?.file?.close()
        }
    }

    /** What [id]'s audio is, once its first bytes are here; null until then. */
    fun mimeOf(id: String): String? = synchronized(lock) { songs[id] }?.file?.takeIf { !it.hasFailed }?.mime

    fun fileOf(id: String): GrowingFile? = synchronized(lock) { songs[id] }?.file

    private fun fetch(id: String, file: GrowingFile) {
        try {
            var at = 0L
            var total = -1L
            var mime: String? = null
            var tries = 0
            while (true) {
                val bytes = source.open(id, at) ?: throw IOException("no source")
                bytes.use {
                    // The rest of another version of the song would be noise.
                    if (at > 0 && it.total != total) throw IOException("the source changed")
                    total = it.total
                    val buffer = ByteArray(65_536)
                    var filled = 0
                    if (mime == null) {
                        while (filled < HEAD_BYTES) {
                            val n = it.stream.read(buffer, filled, buffer.size - filled)
                            if (n < 0) break
                            filled += n
                        }
                        if (filled == 0) throw IOException("empty")
                        val seen = PartyMime.sniff(buffer, filled)
                        val type = if (seen != PartyMime.UNKNOWN) seen else PartyMime.clean(it.contentType)
                        mime = type
                        if (total > 0) file.begin(total, type)
                    }
                    try {
                        while (true) {
                            if (filled > 0) {
                                file.write(buffer, filled)
                                at += filled
                            }
                            filled = it.stream.read(buffer)
                            if (filled < 0) break
                        }
                    } catch (e: IOException) {
                        // Cut off half way: worth asking for the rest, if the length says there is one.
                        if (total <= 0 || synchronized(lock) { songs[id]?.file !== file }) throw e
                    }
                }
                if (total <= 0) {
                    file.begin(at, mime ?: PartyMime.UNKNOWN)
                    return
                }
                if (at >= total) return
                if (++tries > MAX_TRIES) throw IOException("cut off at $at of $total")
            }
        } catch (e: Exception) {
            file.fail(e.message ?: "failed")
        }
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            songs.values.forEach { it.file.close() }
            songs.clear()
        }
    }

    private companion object {
        const val RETRY_AFTER_MS = 10_000L
        const val KEEP_OLD = 1
        const val HEAD_BYTES = 64
        const val MAX_TRIES = 4
    }
}

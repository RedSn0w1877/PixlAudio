package com.theveloper.pixelplay.listenparty.net

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * One song of the party on its way to disk: written once from its source, read by every guest at the same time, each
 * wherever it is. A reader that gets ahead of the download waits for it.
 */
class GrowingFile(private val file: File) : Closeable {
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val lock = Object()
    private var written = 0L
    private var total = -1L
    private var mimeType: String? = null
    private var failure: String? = null
    private var closed = false
    private val out = RandomAccessFile(file, "rw").apply { setLength(0) }

    /** Called once the source has said how long and what it is, before any byte is asked for. */
    fun begin(totalBytes: Long, mime: String) = synchronized(lock) {
        require(totalBytes > 0)
        total = totalBytes
        mimeType = mime
        lock.notifyAll()
    }

    fun write(buffer: ByteArray, count: Int) = synchronized(lock) {
        if (closed) throw IOException("closed")
        out.seek(written)
        out.write(buffer, 0, count)
        written += count
        lock.notifyAll()
    }

    fun fail(reason: String) = synchronized(lock) {
        if (failure == null) failure = reason
        lock.notifyAll()
    }

    val isComplete: Boolean get() = synchronized(lock) { total in 1..written }
    val hasFailed: Boolean get() = synchronized(lock) { failure != null }
    val mime: String? get() = synchronized(lock) { mimeType }

    /** The length and type, waiting for them at most [timeoutMs]; null when they never came. */
    fun awaitInfo(timeoutMs: Long): Pair<Long, String>? = synchronized(lock) {
        val until = System.nanoTime() + timeoutMs * 1_000_000
        while (total < 0 && failure == null && !closed) {
            val left = (until - System.nanoTime()) / 1_000_000
            if (left <= 0) return null
            lock.wait(left)
        }
        val type = mimeType
        if (total < 0 || type == null) null else total to type
    }

    /** Bytes from [position] into [buffer], waiting for at least one at most [timeoutMs]. Throws when they will not come. */
    fun read(position: Long, buffer: ByteArray, max: Int, timeoutMs: Long): Int = synchronized(lock) {
        val until = System.nanoTime() + timeoutMs * 1_000_000
        while (written <= position) {
            if (closed) throw IOException("closed")
            failure?.let { throw IOException(it) }
            if (total in 0..position) return -1
            val left = (until - System.nanoTime()) / 1_000_000
            if (left <= 0) throw IOException("the song is not arriving")
            lock.wait(left)
        }
        if (closed) throw IOException("closed")
        val count = minOf(max.toLong(), written - position).toInt()
        out.seek(position)
        out.readFully(buffer, 0, count)
        count
    }

    /** Wakes every reader and removes the file. */
    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            lock.notifyAll()
            runCatching { out.close() }
        }
        file.delete()
    }
}

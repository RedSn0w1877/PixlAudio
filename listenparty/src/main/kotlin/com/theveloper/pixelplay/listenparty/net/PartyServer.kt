package com.theveloper.pixelplay.listenparty.net

import com.theveloper.pixelplay.listenparty.HostEffect
import com.theveloper.pixelplay.listenparty.PartyHost
import com.theveloper.pixelplay.listenparty.PartyHttp
import com.theveloper.pixelplay.listenparty.PartyMessage
import com.theveloper.pixelplay.listenparty.PartyPing
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The host's one port: control lines and the audio itself share it. The first line of a connection says which it is.
 *
 * All decisions are [PartyHost]'s and run on one thread ([run]); each connection only reads, and answers pings by itself so
 * that nothing the party does can make a round trip look long.
 *
 * @param clockUs this phone's monotonic clock in microseconds, the same one the playback positions are stamped with
 * @param audio the song for a key, or null when the party does not have it
 * @param onChanged the party changed; called on the party's thread
 */
class PartyServer(
    private val host: PartyHost,
    private val clockUs: () -> Long,
    private val audio: (key: String) -> GrowingFile?,
    private val onChanged: (PartyHost) -> Unit,
) : Closeable {

    /** What waits to be written to one connection; a line is made at the moment it goes out. */
    private class Control(val socket: Socket) {
        val outbox = LinkedBlockingQueue<() -> String?>()
        @Volatile var closing = false
    }

    private val server = ServerSocket()
    private val party = Executors.newSingleThreadScheduledExecutor { Thread(it, "party-host").apply { isDaemon = true } }
    private val controls = ConcurrentHashMap<Int, Control>()
    private val open = ConcurrentHashMap.newKeySet<Socket>()
    private val nextConn = AtomicInteger(1)

    val port: Int get() = server.localPort

    fun start(port: Int = 0) {
        server.reuseAddress = true
        server.bind(InetSocketAddress(port), 16)
        thread("party-accept") {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                if (!isNearby(socket.inetAddress) || open.size >= MAX_CONNECTIONS) {
                    runCatching { socket.close() }
                    continue
                }
                open.add(socket)
                thread("party-conn") {
                    try {
                        serve(socket)
                    } catch (_: IOException) {
                        // The phone went away; the party hears about it from the control connection's own end.
                    } finally {
                        open.remove(socket)
                        runCatching { socket.close() }
                    }
                }
            }
        }
        party.scheduleWithFixedDelay({ guarded { carryOut(host.tick(clockUs())) } }, 1, 1, TimeUnit.SECONDS)
    }

    /** Runs [block] on the party's thread and carries out what it asks for. */
    fun run(block: (PartyHost) -> List<HostEffect>) {
        try {
            party.execute { guarded { carryOut(block(host)) } }
        } catch (_: RejectedExecutionException) {
            // The party is over.
        }
    }

    private inline fun guarded(block: () -> Unit) {
        // An exception would silently end the scheduled tick.
        try {
            block()
        } catch (_: RuntimeException) {
        }
    }

    private fun carryOut(effects: List<HostEffect>) {
        var changed = false
        for (effect in effects) when (effect) {
            is HostEffect.Send -> controls[effect.conn]?.outbox?.add { effect.line }
            is HostEffect.Close -> controls.remove(effect.conn)?.let { it.closing = true; it.outbox.add { null } }
            HostEffect.Changed -> changed = true
        }
        if (changed) onChanged(host)
    }

    private fun serve(socket: Socket) {
        socket.tcpNoDelay = true
        socket.soTimeout = FIRST_LINE_MS
        val input = BufferedInputStream(socket.getInputStream(), 8_192)
        val first = readLine(input, PartyMessage.MAX_LINE_BYTES) ?: return
        if (PartyHttp.isHttp(first)) serveMedia(socket, input, first) else serveControl(socket, input, first)
    }

    private fun serveControl(socket: Socket, input: InputStream, first: String) {
        // Longer than a guest may stay silent: the party's own tick is what drops it.
        socket.soTimeout = 30_000
        val conn = nextConn.getAndIncrement()
        val control = Control(socket)
        controls[conn] = control
        thread("party-send") {
            val out = socket.getOutputStream()
            try {
                while (true) {
                    val line = control.outbox.take()() ?: break
                    out.write((line + "\n").encodeToByteArray())
                    if (control.outbox.isEmpty()) out.flush()
                }
            } catch (_: IOException) {
            } finally {
                runCatching { socket.shutdownOutput() }
                runCatching { socket.close() }
            }
        }
        try {
            run { it.connected(conn, clockUs()); emptyList() }
            var line: String? = first
            while (line != null) {
                val text = line
                val receivedUs = clockUs()
                if (text.startsWith("ping ")) {
                    control.outbox.add { PartyPing.answer(text, receivedUs, clockUs()) ?: "" }
                    run { it.alive(conn, receivedUs); emptyList() }
                } else {
                    run { it.line(conn, text, receivedUs) }
                }
                line = readLine(input, PartyMessage.MAX_LINE_BYTES)
            }
        } finally {
            controls.remove(conn)
            control.outbox.add { null }
            run { it.closed(conn) }
        }
    }

    private fun serveMedia(socket: Socket, input: InputStream, first: String) {
        val lines = arrayListOf(first)
        var bytes = first.length
        while (true) {
            val line = readLine(input, PartyHttp.MAX_HEAD_BYTES) ?: return
            if (line.isEmpty()) break
            bytes += line.length
            if (bytes > PartyHttp.MAX_HEAD_BYTES) return
            lines.add(line)
        }
        val out = socket.getOutputStream()
        val request = PartyHttp.parse(lines) ?: return out.answer(PartyHttp.error(400, "Bad Request"))
        if (!allowed(request.token, request.key)) return out.answer(PartyHttp.error(403, "Forbidden"))
        val song = audio(request.key) ?: return out.answer(PartyHttp.error(404, "Not Found"))
        val (total, mime) = song.awaitInfo(INFO_MS) ?: return out.answer(PartyHttp.error(503, "Not Ready"))
        val slice = PartyHttp.slice(request.range, total)
        out.answer(PartyHttp.head(slice, total, mime))
        if (request.headOnly || slice.status == 416) return
        val buffer = ByteArray(65_536)
        var at = slice.start
        while (at <= slice.endInclusive) {
            val want = minOf(buffer.size.toLong(), slice.endInclusive - at + 1).toInt()
            val got = song.read(at, buffer, want, STALL_MS)
            if (got <= 0) break
            out.write(buffer, 0, got)
            at += got
        }
        out.flush()
    }

    private fun allowed(token: String, key: String): Boolean = try {
        party.submit<Boolean> { host.mayFetch(token, key) }.get(5, TimeUnit.SECONDS)
    } catch (_: Exception) {
        false
    }

    private fun OutputStream.answer(head: String) {
        write(head.encodeToByteArray())
        flush()
    }

    /** Tells every guest that it is over, then lets go of the port. Does not wait. */
    override fun close() {
        run { it.end() }
        try {
            party.execute {
                runCatching { server.close() }
                // The goodbyes are written by each connection's own thread; what is still open a moment later is cut.
                party.schedule({ open.forEach { runCatching { it.close() } }; party.shutdown() }, 500, TimeUnit.MILLISECONDS)
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    companion object {
        const val MAX_CONNECTIONS = 32
        private const val FIRST_LINE_MS = 10_000
        private const val INFO_MS = 25_000L
        private const val STALL_MS = 25_000L

        internal fun thread(name: String, block: () -> Unit) {
            Thread(block, name).apply { isDaemon = true }.start()
        }

        /** A phone on this network, never one from the internet. */
        fun isNearby(address: InetAddress): Boolean {
            if (address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress) return true
            val bytes = address.address
            if (address is Inet4Address) return (bytes[0].toInt() and 0xFF) == 100 && (bytes[1].toInt() and 0xC0) == 64
            return (bytes[0].toInt() and 0xFE) == 0xFC
        }

        /** One line without its end; null at the end of the stream or when it is longer than [max]. */
        internal fun readLine(input: InputStream, max: Int): String? {
            val bytes = java.io.ByteArrayOutputStream(128)
            while (true) {
                val c = input.read()
                if (c < 0) return null
                if (c == '\n'.code) break
                if (bytes.size() >= max) return null
                bytes.write(c)
            }
            val all = bytes.toByteArray()
            val n = if (all.isNotEmpty() && all.last() == '\r'.code.toByte()) all.size - 1 else all.size
            return all.decodeToString(0, n)
        }
    }
}

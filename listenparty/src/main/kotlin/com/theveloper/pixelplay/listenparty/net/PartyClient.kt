package com.theveloper.pixelplay.listenparty.net

import com.theveloper.pixelplay.listenparty.GuestEffect
import com.theveloper.pixelplay.listenparty.GuestStage
import com.theveloper.pixelplay.listenparty.GuestStatus
import com.theveloper.pixelplay.listenparty.PartyGuest
import com.theveloper.pixelplay.listenparty.PartyHttp
import com.theveloper.pixelplay.listenparty.PartyMessage
import com.theveloper.pixelplay.listenparty.PartyTrack
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * A guest's connection to the host. [PartyGuest] decides, on one thread; this class opens the socket, stamps every answered
 * ping the moment it arrives, and tries again when the connection drops.
 *
 * @param clockUs this phone's monotonic clock in microseconds, the one its player's positions are read against
 * @param report how the guest's player is doing, told to the host
 * @param onChanged called on the party's thread
 */
class PartyClient(
    private val address: InetSocketAddress,
    val guest: PartyGuest,
    private val clockUs: () -> Long,
    private val report: () -> Pair<GuestStatus, Long?>,
    private val onChanged: (PartyGuest) -> Unit,
) : Closeable {
    private val party = Executors.newSingleThreadScheduledExecutor { Thread(it, "party-guest").apply { isDaemon = true } }

    /** Counts connections: what an old one still has to say is ignored. Only touched on [party]. */
    private var attempt = 0
    private var socket: Socket? = null

    fun start() {
        run { listOf(GuestEffect.Connect) }
        party.scheduleWithFixedDelay({
            try {
                val (status, drift) = report()
                carryOut(guest.tick(clockUs(), status, drift))
            } catch (_: RuntimeException) {
            }
        }, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS)
    }

    fun run(block: (PartyGuest) -> List<GuestEffect>) {
        try {
            party.execute { carryOut(block(guest)) }
        } catch (_: RejectedExecutionException) {
        }
    }

    /** Where the host serves [track]. */
    fun url(track: PartyTrack): String =
        "http://${address.address?.hostAddress ?: address.hostString}:${address.port}" +
            PartyHttp.path(track.key, track.mime, guest.token)

    private fun carryOut(effects: List<GuestEffect>) {
        var changed = false
        for (effect in effects) when (effect) {
            is GuestEffect.Send -> send(effect.line)
            GuestEffect.Connect -> connect()
            GuestEffect.Close -> hangUp()
            GuestEffect.Changed -> changed = true
        }
        if (changed) onChanged(guest)
        if (guest.stage == GuestStage.ENDED) party.shutdown()
    }

    private fun send(line: String) {
        try {
            socket?.getOutputStream()?.write((line + "\n").encodeToByteArray())
        } catch (_: IOException) {
            runCatching { socket?.close() }
        }
    }

    private fun hangUp() {
        attempt++
        socket?.let { old ->
            // Lets a last line out before the connection goes.
            runCatching { old.shutdownOutput() }
            runCatching { old.close() }
        }
        socket = null
    }

    private fun connect() {
        hangUp()
        val mine = attempt
        PartyServer.thread("party-read") {
            val fresh = Socket()
            try {
                fresh.tcpNoDelay = true
                fresh.connect(address, CONNECT_MS)
                run {
                    if (mine != attempt) {
                        runCatching { fresh.close() }
                        emptyList()
                    } else {
                        socket = fresh
                        it.connected(clockUs())
                    }
                }
                val input = BufferedInputStream(fresh.getInputStream(), 8_192)
                while (true) {
                    val line = PartyServer.readLine(input, PartyMessage.MAX_LINE_BYTES) ?: break
                    val atUs = clockUs()
                    run { if (mine == attempt) it.line(line, atUs) else emptyList() }
                }
            } catch (_: IOException) {
            } finally {
                runCatching { fresh.close() }
                run {
                    if (mine != attempt) emptyList() else {
                        socket = null
                        it.closed(clockUs())
                    }
                }
            }
        }
    }

    override fun close() = run { it.leave() }

    companion object {
        const val TICK_MS = 50L
        private const val CONNECT_MS = 5_000
    }
}

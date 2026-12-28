package com.theveloper.pixelplay.data.listenparty

import com.theveloper.pixelplay.listenparty.PlayerCommand
import com.theveloper.pixelplay.listenparty.PlayerSnapshot
import java.io.Closeable
import java.io.InputStream
import java.net.InetSocketAddress
import kotlinx.coroutines.flow.Flow

/**
 * What a party needs from the phone, so that [ListenPartyController] can be run in a plain JVM test with two phones made of
 * fakes and real sockets between them (`ListenPartyControllerTest`). The real ones are in `AndroidPartyParts.kt`.
 */

/** A song of this phone's own queue. [id] names its audio (the Spotify track id); null when a party cannot carry it. */
data class DeckSong(
    val id: String?,
    val title: String,
    val artist: String,
    val album: String,
    val artUrl: String?,
    val durationMs: Long,
)

/** What this phone's own player is doing right now. */
data class DeckReading(
    val current: DeckSong?,
    val next: DeckSong?,
    /** Sound is moving, not merely asked to. */
    val playing: Boolean,
    val positionMs: Long,
    val speed: Float,
)

/** This phone's own player: the host's music, and what a guest puts aside. Main thread. */
interface PartyDeck {
    fun read(): DeckReading

    /** The music plays on another device (Cast, Spotify Connect), where a party cannot follow it. */
    val isRemote: Boolean
    fun pause()

    /** While hosting: no crossfade (guests follow one song) and no audio offload (its positions are too coarse). */
    fun setHosting(on: Boolean)
}

/** The bytes of one song, from [from] on. [total] is the whole length, -1 when the source does not say. */
class SongBytes(val stream: InputStream, val total: Long, val contentType: String?, private val also: Closeable? = null) : Closeable {
    override fun close() {
        runCatching { stream.close() }
        runCatching { also?.close() }
    }
}

/** Where the host's songs come from. Blocking; throws or returns null when a song cannot be had. */
fun interface PartySongSource {
    fun open(id: String, from: Long): SongBytes?
}

/** An open party on this network. */
data class NearbyParty(val id: String, val name: String, val address: InetSocketAddress)

/** Announcing and finding parties, and this phone's address. */
interface PartyRadio {
    fun announce(name: String, partyId: String, port: Int)
    fun stopAnnouncing()

    /** The parties around, for as long as it is collected. */
    fun nearby(): Flow<List<NearbyParty>>

    /** This phone's IPv4 address on the Wi-Fi (or on its own hotspot), null without one. */
    fun address(): String?
}

/** The guest's player as the sync details name it: its kind of audio, how much of the song is here, how far ahead of the ear. */
data class SoundFacts(val kind: String = "nothing", val fetchedPercent: Int = -1, val aheadMs: Long = 0)

/** The guest's player. Main thread. */
interface PartySound {
    /** What it is doing, and the moment (µs, the party's clock) that is true of. */
    fun snapshot(): Pair<PlayerSnapshot, Long>
    fun carryOut(command: PlayerCommand, urlOf: (String) -> String?)

    /** What follows the current song by itself; null for nothing. */
    fun setNext(key: String?, urlOf: (String) -> String?)

    /** Silent and paused, on this phone only. */
    fun hold()

    /** What the sync details say about it. */
    val facts: SoundFacts
    fun release()
}

/** Keeps the app running while a party is on (the notification, the Wi-Fi and CPU locks). */
interface PartyForeground {
    fun start()
}

interface PartyPrefs {
    suspend fun name(): String
    suspend fun nudgeMs(): Int
    suspend fun setNudgeMs(ms: Int)
}

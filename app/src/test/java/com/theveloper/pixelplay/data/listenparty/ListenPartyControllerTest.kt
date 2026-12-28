package com.theveloper.pixelplay.data.listenparty

import com.theveloper.pixelplay.listenparty.GuestStage
import com.theveloper.pixelplay.listenparty.GuestStatus
import com.theveloper.pixelplay.listenparty.LocalLine
import com.theveloper.pixelplay.listenparty.PartyInvite
import com.theveloper.pixelplay.listenparty.PlayerCommand
import com.theveloper.pixelplay.listenparty.PlayerSnapshot
import java.io.ByteArrayInputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Two or more whole phones in one process: the real controllers, the real party server and client over 127.0.0.1 and the real song
 * files, in real time. What is not real is each phone's player, its clock (every phone's is somewhere else) and the search on
 * the Wi-Fi.
 */
class ListenPartyControllerTest {

    /** The songs of the host's queue: a different sort of file each, long enough to arrive in pieces. */
    private val audio = mapOf(
        "songA" to song("OggS".encodeToByteArray(), 700_000, 1),
        "songB" to song(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), 400_000, 2),
        "songC" to song("fLaC".encodeToByteArray(), 300_000, 3),
    )

    private fun song(head: ByteArray, size: Int, seed: Int) = ByteArray(size) { i -> if (i < head.size) head[i] else (i * 31 + seed * 7).toByte() }

    private val phones = ArrayList<Phone>()

    @AfterEach
    fun allOff() {
        phones.forEach { it.off() }
    }

    private inner class FakeDeck(private val clockUs: () -> Long) : PartyDeck {
        var queue: List<DeckSong> = emptyList()
        var index = 0
        var playing = false
        private var baseUs = 0L
        private var sinceUs = 0L
        var remote = false
        var toldToHost = false

        fun positionUs(): Long = if (playing) baseUs + clockUs() - sinceUs else baseUs

        fun play() {
            sinceUs = clockUs()
            playing = true
        }

        fun seek(toMs: Long) {
            baseUs = toMs * 1_000
            sinceUs = clockUs()
        }

        fun skip() {
            index++
            seek(0)
        }

        override fun read() = DeckReading(queue.getOrNull(index), queue.getOrNull(index + 1), playing, positionUs() / 1_000, 1f)
        override val isRemote get() = remote
        override fun pause() {
            baseUs = positionUs()
            playing = false
        }

        override fun setHosting(on: Boolean) {
            toldToHost = on
        }
    }

    /** A guest's player: fetches the song from the host for real, and starts 70 ms later than it is told to. */
    private inner class FakeSound(private val clockUs: () -> Long, val onHeld: () -> Unit) : PartySound {
        private inner class Item(val key: String, url: String?) {
            @Volatile var bytes: ByteArray? = null
            @Volatile var failed = url == null

            init {
                if (url != null) Thread {
                    try {
                        bytes = URI(url).toURL().openStream().use { it.readBytes() }
                        fetched[key] = bytes!!
                    } catch (_: Exception) {
                        failed = true
                    }
                }.apply { isDaemon = true }.start()
            }
        }

        val fetched = ConcurrentHashMap<String, ByteArray>()
        private val items = ArrayList<Item>()
        private var line: LocalLine? = null
        private var goUs = 0L
        private var pausedUs = 0L
        private var ratePpm = 1_000_000L
        @Volatile var audible = true
        var released = false

        fun isPlaying() = line != null && clockUs() >= goUs + LATE_US
        fun positionUs(): Long {
            val going = line ?: return pausedUs
            val now = clockUs()
            return if (now < goUs + LATE_US) going.posUs else going.posUs + (now - goUs - LATE_US) * ratePpm / 1_000_000
        }

        override val facts get() = SoundFacts("fake", if (items.firstOrNull()?.bytes != null) 100 else 0, 0)

        override fun snapshot() = PlayerSnapshot(
            key = items.firstOrNull()?.key, nextKey = items.getOrNull(1)?.key, ready = items.firstOrNull()?.bytes != null,
            playing = isPlaying(), posUs = positionUs(), failed = items.firstOrNull()?.failed == true,
        ) to clockUs()

        override fun carryOut(command: PlayerCommand, urlOf: (String) -> String?) {
            when (command) {
                is PlayerCommand.Load -> {
                    items.clear()
                    items.add(Item(command.key, urlOf(command.key)))
                    line = null
                    pausedUs = command.posUs
                }
                is PlayerCommand.Start -> {
                    while (items.isNotEmpty() && items[0].key != command.key) items.removeAt(0)
                    goUs = clockUs() + 100_000
                    ratePpm = command.line.ratePpm
                    line = LocalLine(command.line.posAt(goUs), goUs, ratePpm)
                }
                is PlayerCommand.Pause -> {
                    while (items.size > 1 && items[0].key != command.key) items.removeAt(0)
                    line = null
                    pausedUs = command.posUs
                }
                is PlayerCommand.Rate -> {
                    line = LocalLine(positionUs(), clockUs() - LATE_US, command.ratePpm)
                    goUs = clockUs() - LATE_US
                    ratePpm = command.ratePpm
                }
                is PlayerCommand.Audible -> audible = command.on
            }
        }

        override fun setNext(key: String?, urlOf: (String) -> String?) {
            if (items.getOrNull(1)?.key == key) return
            if (items.size > 1) items.removeAt(1)
            if (key != null) items.add(Item(key, urlOf(key)))
        }

        override fun hold() {
            pausedUs = positionUs()
            line = null
            audible = true
        }

        override fun release() {
            released = true
        }
    }

    private class FakeRadio : PartyRadio {
        val around = MutableStateFlow<List<NearbyParty>>(emptyList())
        @Volatile var announced: Triple<String, String, Int>? = null
        override fun announce(name: String, partyId: String, port: Int) {
            announced = Triple(name, partyId, port)
        }

        override fun stopAnnouncing() {
            announced = null
        }

        override fun nearby(): Flow<List<NearbyParty>> = around
        override fun address(): String? = "127.0.0.1"
    }

    private inner class Phone(val name: String, aheadUs: Long) {
        val clock: () -> Long = { System.nanoTime() / 1_000 + aheadUs }
        val deck = FakeDeck(clock)
        val radio = FakeRadio()
        val presence = ListenPartyPresence()
        @Volatile var sound: FakeSound? = null
        var saved = 0
        private val dir: File = Files.createTempDirectory("party").toFile()
        val main: ExecutorCoroutineDispatcher = Executors.newSingleThreadExecutor { Thread(it, "main-$name").apply { isDaemon = true } }.asCoroutineDispatcher()
        val party = ListenPartyController(
            deck = deck,
            newSongs = {
                PartySongs(dir, { id, from -> audio[id]?.let { SongBytes(ByteArrayInputStream(it, from.toInt(), it.size), it.size.toLong(), null) } }) {
                    clock() / 1_000
                }
            },
            radio = radio,
            newSound = { held -> FakeSound(clock, held).also { sound = it } },
            foreground = object : PartyForeground {
                override fun start() = Unit
            },
            prefs = object : PartyPrefs {
                override suspend fun name() = name
                override suspend fun nudgeMs() = saved
                override suspend fun setNudgeMs(ms: Int) {
                    saved = ms
                }
            },
            clockUs = clock,
            presence = presence,
            main = main,
        )
        val ui get() = party.ui.value

        init {
            phones.add(this)
        }

        /** As a tap would: on the phone's main thread. */
        fun <T> tap(block: Phone.() -> T): T = runBlocking { withContext(main) { block() } }

        fun off() {
            tap { party.end(); party.leave() }
            Thread.sleep(20)
            main.close()
            dir.deleteRecursively()
        }
    }

    private fun waitFor(what: String, seconds: Int = 12, until: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!until()) {
            assertTrue(System.nanoTime() < end, "waited in vain: $what")
            Thread.sleep(20)
        }
    }

    private fun deckSong(id: String?, minutes: Int = 3) = DeckSong(id, "Title $id", "Artist", "Album", "https://i.example/$id.jpg", minutes * 60_000L)

    private fun host(): Phone = Phone("Pixel", 5_000_000_000L).apply {
        tap {
            deck.queue = listOf(deckSong("songA"), deckSong("songB"), deckSong("songC"))
            deck.seek(30_000)
            deck.play()
            party.startHosting()
        }
        waitFor("the party opens") { radio.announced != null }
    }

    private fun Phone.address() = InetSocketAddress("127.0.0.1", radio.announced!!.third)

    /** Lets [guest] in as the host's listener would. */
    private fun Phone.joinedBy(guest: Phone) {
        guest.tap { party.join(NearbyParty("p", "Pixel", this@joinedBy.address())) }
        waitFor("the host is asked") { ui.requests.isNotEmpty() }
        assertEquals(guest.name, ui.requests[0].name)
        waitFor("the guest waits") { guest.ui.stage == GuestStage.WAITING }
        tap { party.letIn(ui.requests[0].conn) }
        waitFor("the guest is in") { guest.ui.stage == GuestStage.IN }
    }

    /** What a listener between the two phones would hear apart, the median of a second. */
    private fun apartMs(host: Phone, guest: Phone): Long {
        val seen = (0 until 21).map {
            Thread.sleep(50)
            val a = host.tap { System.nanoTime() / 1_000 to deck.positionUs() }
            val b = guest.tap { System.nanoTime() / 1_000 to sound!!.positionUs() }
            // Read one after the other: the second one is that much further on.
            (b.second - a.second) - (b.first - a.first)
        }
        return seen.sorted()[10] / 1_000
    }

    @Test
    fun `a guest joins mid-song, follows a pause, a seek and a skip, and hears of the end`() {
        val host = host()
        val guest = Phone("iPhone", -300_000_000L)
        host.joinedBy(guest)
        assertTrue(host.deck.toldToHost)
        waitFor("in sync") { guest.ui.status == GuestStatus.IN_SYNC }
        assertEquals("Title songA", guest.ui.song?.title)
        assertEquals("https://i.example/songA.jpg", guest.ui.song?.artUrl)
        assertTrue(guest.sound!!.audible)
        assertTrue(abs(apartMs(host, guest)) <= 25, "apart: ${apartMs(host, guest)} ms")
        waitFor("the host sees it") { host.ui.members.any { it.name == "iPhone" && it.status == GuestStatus.IN_SYNC } }
        assertEquals(PartyMode.HOSTING, host.presence.now.value.mode)
        assertEquals(2, host.presence.now.value.phones)

        host.tap { deck.pause() }
        waitFor("paused with it") { guest.ui.status == GuestStatus.PAUSED && guest.tap { !sound!!.isPlaying() } }
        assertTrue(abs(host.tap { deck.positionUs() } - guest.tap { sound!!.positionUs() }) < 40_000, "paused in the same place")

        host.tap { deck.seek(100_000); deck.play() }
        waitFor("in sync after a seek") { guest.ui.status == GuestStatus.IN_SYNC && guest.tap { sound!!.positionUs() } > 99_000_000 }
        assertTrue(abs(apartMs(host, guest)) <= 25)

        waitFor("the next song is on the guest already") { guest.sound!!.fetched.containsKey("songB") }
        host.tap { deck.skip() }
        waitFor("the next song") { guest.ui.song?.key == "songB" && guest.ui.status == GuestStatus.IN_SYNC && guest.tap { sound!!.snapshot().first.key } == "songB" }
        assertTrue(abs(apartMs(host, guest)) <= 25)
        // The very bytes the host has.
        assertArrayEquals(audio["songA"], guest.sound!!.fetched["songA"])
        assertArrayEquals(audio["songB"], guest.sound!!.fetched["songB"])

        host.tap { party.end() }
        waitFor("over") { guest.ui.mode == PartyMode.IDLE }
        assertEquals(PartyNotice(PartyNotice.Kind.OVER, "Pixel"), guest.ui.notice)
        assertTrue(guest.sound!!.released)
        assertFalse(host.deck.toldToHost)
        assertNull(host.radio.announced)
        assertEquals(PartyMode.IDLE, host.presence.now.value.mode)
        assertTrue(host.deck.playing, "the host's own music goes on")
    }

    @Test
    fun `the code on the screen lets three phones in, a fifth device is told the party is full`() {
        val host = host()
        waitFor("a code") { host.ui.invite != null }
        val invite = host.ui.invite!!
        assertNotNull(PartyInvite.parse(invite))
        val guests = (1..3).map { Phone("Guest $it", it * 1_000_000L) }
        for (guest in guests) assertTrue(guest.tap { party.joinScanned(invite) })
        for (guest in guests) waitFor("${guest.name} in sync", 20) { guest.ui.status == GuestStatus.IN_SYNC }
        assertTrue(host.ui.requests.isEmpty())
        assertEquals(listOf("Pixel", "Guest 1", "Guest 2", "Guest 3"), host.ui.members.map { it.name }.sortedBy { if (it == "Pixel") "" else it })
        for (guest in guests) assertTrue(abs(apartMs(host, guest)) <= 25)

        val late = Phone("Late", 0)
        late.tap { party.joinScanned(invite) }
        waitFor("full") { late.ui.mode == PartyMode.IDLE }
        assertEquals(PartyNotice.Kind.FULL, late.ui.notice?.kind)

        // Shown out: that phone hears why, the others play on.
        host.tap { party.remove(ui.members.first { it.name == "Guest 2" }) }
        waitFor("removed") { guests[1].ui.mode == PartyMode.IDLE }
        assertEquals(PartyNotice(PartyNotice.Kind.REMOVED, "Pixel"), guests[1].ui.notice)
        assertEquals(PartyMode.GUEST, guests[0].ui.mode)
    }

    @Test
    fun `not now, own music, holding on this phone and a wrong code`() {
        val host = host()
        val guest = Phone("Sam", 77_000_000L)
        guest.tap { party.join(NearbyParty("p", "Pixel", host.address())) }
        waitFor("asked") { host.ui.requests.isNotEmpty() }
        host.tap { party.notNow(ui.requests[0].conn) }
        waitFor("turned away") { guest.ui.mode == PartyMode.IDLE }
        assertEquals(PartyNotice(PartyNotice.Kind.DENIED, "Pixel"), guest.ui.notice)

        assertFalse(guest.tap { party.joinScanned("https://example.com") })
        assertEquals(PartyMode.IDLE, guest.ui.mode)

        waitFor("a code") { host.ui.invite != null }
        guest.tap { deck.queue = listOf(deckSong("own")); deck.play(); party.joinScanned(host.ui.invite!!) }
        assertFalse(guest.deck.playing, "its own music stops for the party")
        waitFor("in sync") { guest.ui.status == GuestStatus.IN_SYNC }

        // Headphones pulled out, or the lock screen's pause: this phone only.
        guest.tap { sound!!.onHeld() }
        assertTrue(guest.ui.held)
        waitFor("the host sees the pause") { host.ui.members.any { it.name == "Sam" && it.status == GuestStatus.PAUSED } }
        assertTrue(host.deck.playing)
        guest.tap { party.setHeld(false) }
        waitFor("back in sync") { guest.ui.status == GuestStatus.IN_SYNC }

        guest.tap { deck.play() }
        waitFor("left for its own music") { guest.ui.mode == PartyMode.IDLE }
        assertEquals(PartyNotice.Kind.LEFT_FOR_OWN_MUSIC, guest.ui.notice?.kind)
        waitFor("the host sees it go") { host.ui.members.size == 1 }
    }

    @Test
    fun `the timing slider moves this phone and is kept`() {
        val host = host()
        waitFor("a code") { host.ui.invite != null }
        val guest = Phone("Speaker", 0)
        guest.tap { party.setNudgeMs(9_999); party.setNudgeMs(200); party.saveNudge(); party.joinScanned(host.ui.invite!!) }
        waitFor("in sync") { guest.ui.status == GuestStatus.IN_SYNC }
        assertTrue(abs(apartMs(host, guest) - 200) <= 25, "200 ms earlier")
        assertEquals(200, guest.saved)
    }

    @Test
    fun `music that plays elsewhere, or a song that cannot be shared`() {
        val phone = Phone("Pixel", 0)
        phone.tap { deck.remote = true; party.startHosting() }
        assertEquals(PartyMode.IDLE, phone.ui.mode)
        assertEquals(PartyNotice.Kind.REMOTE_FIRST, phone.ui.notice?.kind)

        phone.tap { party.clearNotice(); deck.remote = false; deck.queue = listOf(deckSong(null)); deck.play(); party.startHosting() }
        waitFor("hosting") { phone.ui.song != null && phone.ui.invite != null }
        val guest = Phone("Sam", 0)
        guest.tap { party.joinScanned(phone.ui.invite!!) }
        waitFor("in, with nothing to play") { guest.ui.stage == GuestStage.IN }
        assertNull(guest.ui.song)

        phone.tap { deck.remote = true }
        waitFor("closed when the music moves to a speaker") { phone.ui.mode == PartyMode.IDLE }
        assertEquals(PartyNotice.Kind.REMOTE_FIRST, phone.ui.notice?.kind)
    }

    @Test
    fun `parties nearby are looked for only while asked`() {
        val phone = Phone("Pixel", 0)
        val open = NearbyParty("x", "Kitchen", InetSocketAddress("127.0.0.1", 1))
        phone.radio.around.value = listOf(open)
        phone.tap { party.look(true) }
        waitFor("found") { phone.ui.nearby.toList() == listOf(open) }
        phone.tap { party.look(false) }
        waitFor("forgotten") { phone.ui.nearby.isEmpty() }

        // Nobody answers there.
        phone.tap { party.join(open) }
        waitFor("not reachable") { phone.ui.mode == PartyMode.IDLE }
        assertEquals(PartyNotice.Kind.UNREACHABLE, phone.ui.notice?.kind)
    }

    private companion object {
        /** How late this pretend phone's sound is, always. */
        const val LATE_US = 70_000L
    }
}

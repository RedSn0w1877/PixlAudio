package com.theveloper.pixelplay.listenparty

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class PartyCoreTest {
    private val second = 1_000_000L

    // Wire

    @Test
    fun `any text survives the wire`() {
        for (text in listOf("", "a b", "50% = half\nof it", "Xin chào, Hoa", "🎧 & ü", "~-_.", "=&=")) {
            val line = PartyMessage("track", listOf("title" to text, "n" to "1")).encode()
            assertFalse(line.contains('\n'))
            assertEquals(text, PartyMessage.parse(line)?.get("title"))
        }
    }

    @Test
    fun `broken lines are refused, not guessed at`() {
        for (bad in listOf("", " ", "Hello", "time seq", "time =1", "a b=%", "a b=%4", "a b=%zz", "a b=%ff", "a b=é", "a  b=1", "x".repeat(9_000))) {
            assertNull(PartyMessage.parse(bad), bad.take(20))
        }
        assertNull(PartyMessage.parse("a " + (1..41).joinToString(" ") { "k$it=1" }))
        assertNull(PartyMessage.parseLong("1".repeat(19)))
        assertEquals(-12L, PartyMessage.parseLong("-12"))
    }

    @Test
    fun `names from another phone are cleaned`() {
        assertEquals("Hoa's Pixel", PartyText.clean("  Hoa's\u0007 Pixel\u202E ", 40))
        assertEquals("🎧🎧", PartyText.clean("🎧🎧🎧", 2))
        assertEquals("", PartyText.artUrl("http://10.0.0.1/a.png"))
        assertEquals("https://i.scdn.co/image/ab", PartyText.artUrl("https://i.scdn.co/image/ab"))
        assertFalse(PartyText.isKey("../etc"))
    }

    @Test
    fun `the first bytes tell the format`() {
        assertEquals(PartyMime.WEBM, PartyMime.sniff(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())))
        assertEquals(PartyMime.MP4, PartyMime.sniff("\u0000\u0000\u0000\u0018ftypdash".encodeToByteArray()))
        assertEquals(PartyMime.FLAC, PartyMime.sniff("fLaC".encodeToByteArray()))
        assertEquals(PartyMime.UNKNOWN, PartyMime.sniff(ByteArray(0)))
        assertEquals(PartyMime.MP4, PartyMime.clean("video/mp4; codecs=\"mp4a\""))
    }

    // Clock

    @Test
    fun `the clock is right to the millisecond on a busy network`() {
        for (seed in 1L..20L) {
            val dice = Dice(seed)
            val clock = ClockSync()
            val offset = dice.around(5_000_000_000)
            var now = 10_000_000L
            repeat(30) {
                // 1.5 ms each way at best; one in three waits for a sleeping radio, on one side only.
                val there = 1_500 + dice.next(600) + if (dice.next(3) == 0L) dice.next(90_000) else 0
                val back = 1_500 + dice.next(600) + if (dice.next(3) == 0L) dice.next(90_000) else 0
                val t1 = now + there + offset
                clock.add(now, t1, t1 + 100, now + there + 100 + back)
                now += 200_000
            }
            val error = abs(clock.offsetUs()!! - offset)
            assertTrue(error < 1_000, "seed $seed: $error us")
        }
    }

    @Test
    fun `impossible pings are not counted`() {
        val clock = ClockSync()
        assertFalse(clock.add(100, 5, 4, 200))
        assertFalse(clock.add(100, 0, 500, 200))
        assertFalse(clock.add(200, 0, 0, 100))
        assertFalse(clock.add(0, 0, 0, 3 * second))
        assertNull(clock.offsetUs())
    }

    // The host's line

    @Test
    fun `steady music costs one line every two seconds, a seek goes out with the second reading that shows it`() {
        val dice = Dice(3)
        val tracker = AnchorTracker()
        var now = 0L
        var sent = 0
        repeat(200) {
            if (tracker.sample("a", true, now + 5_000 + dice.around(3_000), now, 1_000_000) != null) sent++
            now += 100_000
        }
        assertTrue(sent in 6..14, "$sent lines in 20 s")
        assertTrue(abs(tracker.current!!.posAt(now) - now - 5_000) < 3_000)
        assertNull(tracker.sample("a", true, 90 * second - 100_000, now - 100_000, 1_000_000), "one odd reading is not a seek")
        val seek = tracker.sample("a", true, 90 * second, now, 1_000_000)
        assertEquals(90 * second, seek?.posUs)
        // A tenth of a second away: a player that wanders after a start, unless it stays there.
        for (i in 1L..7L) assertNull(tracker.sample("a", true, 90 * second + (i + 1) * 100_000, now + i * 100_000, 1_000_000))
        assertNotNull(tracker.sample("a", true, 90 * second + 900_000, now + 800_000, 1_000_000))
        now += 800_000
        assertEquals(false, tracker.sample("a", false, 91 * second, now + 300_000, 1_000_000)?.playing)
        assertNull(tracker.sample("a", false, 91 * second, now + 400_000, 1_000_000))
        val next = tracker.sample("b", true, 0, now + 500_000, 1_000_000)!!
        assertEquals("b", next.key)
        assertTrue(next.seq > seek!!.seq)
    }

    // The report

    @Test
    fun `the sync details say it in the same words on both phones`() {
        val details = SyncDetails(
            nowUs = 60 * second, app = "Test 1", status = GuestStatus.IN_SYNC, driftUs = -3_600, startCompensationUs = 71_200, starts = 2, gaps = 1,
            clockBoundUs = 2_400, bestRttUs = 4_100, lastRttUs = 87_900, player = "FLAC", fetchedPercent = 62, aheadMs = 35_400, latencyUs = 12_300,
            nudgeMs = 0, notes = listOf(SyncNote(10 * second, "place", 0), SyncNote(47 * second + 550_000, "rate 3000", -12_400)),
        )
        assertEquals(
            "Listen Party sync, Test 1\nNow: synced, off by -4 ms\nHost clock: within 2 ms, ping 4 ms at best, 88 ms last\n" +
                "Song: FLAC, 62 % here, 35 s ahead\nStarts: 2, gaps: 1, start delay 71 ms, output 12 ms\n" +
                "12.4 s ago: rate 3000, -12 ms\n50.0 s ago: place\n",
            details.report(),
        )
        val early = details.copy(driftUs = null, clockBoundUs = null, fetchedPercent = -1, latencyUs = null, nudgeMs = 40)
        assertEquals("Now: synced, finding its place", early.lines()[0])
        assertEquals("Host clock: not known yet", early.lines()[1])
        assertEquals("Song: FLAC, 35 s ahead", early.lines()[2])
        assertEquals("Starts: 2, gaps: 1, start delay 71 ms, slider 40 ms", early.lines()[3])
    }

    // The door

    private var tokens = 0
    private fun host(code: String = "LETMEIN") =
        PartyHost("p1", "Hoa's Pixel", "android", code) { "token${++tokens}" }

    private fun hello(id: String, more: String = "") = "hello v=1 id=$id name=Phone%20$id os=ios$more"
    private fun List<HostEffect>.sentTo(conn: Int) =
        filterIsInstance<HostEffect.Send>().filter { it.conn == conn }.map { PartyMessage.parse(it.line)!! }

    private fun PartyHost.join(conn: Int, id: String): String {
        connected(conn, 0)
        line(conn, hello(id), 0)
        return approve(conn).sentTo(conn).first { it.type == "welcome" }["token"]!!
    }

    private val song = PartyTrack("a", "Song", "Artist", "", "", 200_000, PartyMime.MP4)

    @Test
    fun `nobody is in before the host says so`() {
        val host = host()
        host.setTracks(song, null)
        host.connected(1, 0)
        val asked = host.line(1, hello("g1"), 0)
        assertEquals(listOf("wait"), asked.sentTo(1).map { it.type })
        assertEquals(1, host.members().size)
        assertEquals("Phone g1", host.requests().single().name)
        assertFalse(host.mayFetch("", "a"))
        val token = host.approve(1).sentTo(1).first()["token"]!!
        assertTrue(host.mayFetch(token, "a"))
        assertFalse(host.mayFetch(token, "other"))
        assertEquals(2, host.members().size)
    }

    @Test
    fun `a late guest is told the song, the time and what follows, in that order`() {
        val host = host()
        host.setTracks(song, song.copy(key = "b"))
        host.setTimeline(PartyTimeline(4, "a", true, 9, 10, 1_000_000))
        host.connected(1, 0)
        host.line(1, hello("g1"), 0)
        assertEquals(listOf("welcome", "track", "time", "next", "roster"), host.approve(1).sentTo(1).map { it.type })
    }

    @Test
    fun `four phones and no more`() {
        val host = host()
        for (i in 1..3) host.join(i, "g$i")
        assertEquals(4, host.members().size)
        host.connected(4, 0)
        assertEquals("full", host.line(4, hello("g4"), 0).sentTo(4).single()["reason"])
        // One leaves, the next one fits.
        host.line(2, "bye", 0)
        host.connected(5, 0)
        assertEquals("wait", host.line(5, hello("g4"), 0).sentTo(5).single().type)
    }

    @Test
    fun `a fourth guest approved too late is told it is full`() {
        val host = host()
        for (i in 1..4) { host.connected(i, 0); host.line(i, hello("g$i"), 0) }
        for (i in 1..3) host.approve(i)
        assertEquals("full", host.approve(4).sentTo(4).single()["reason"])
        assertEquals(4, host.members().size)
    }

    @Test
    fun `the code from the invite opens the door, a wrong one does not`() {
        val host = host()
        host.connected(1, 0)
        assertEquals("welcome", host.line(1, hello("g1", " code=LETMEIN"), 0).sentTo(1).first().type)
        host.connected(2, 0)
        assertEquals("wait", host.line(2, hello("g2", " code=letmein"), 0).sentTo(2).first().type)
        val closed = host("")
        closed.connected(1, 0)
        assertEquals("wait", closed.line(1, hello("g1", " code="), 0).sentTo(1).first().type)
    }

    @Test
    fun `a guest that dropped off comes back without asking, on its own token only`() {
        val host = host()
        val token = host.join(1, "g1")
        host.closed(1)
        assertEquals(1, host.members().size)
        host.connected(2, 0)
        assertEquals("welcome", host.line(2, hello("g1", " token=$token"), 0).sentTo(2).first().type)
        // While the old connection still looks alive too.
        host.connected(3, 0)
        val fresh = host.members().size
        val again = host.line(3, hello("g1", " token=token${tokens}"), 0)
        assertTrue(again.contains(HostEffect.Close(2)))
        assertEquals(fresh, host.members().size)
        host.connected(4, 0)
        assertEquals("refuse", host.line(4, hello("g1", " token=guess"), 0).sentTo(4).first().type)
    }

    @Test
    fun `not now, shown out, silent and unanswered`() {
        val host = host()
        host.connected(1, 0)
        host.line(1, hello("g1"), 0)
        assertEquals("denied", host.deny(1, 0).sentTo(1).single()["reason"])
        host.connected(2, 0)
        assertEquals("denied", host.line(2, hello("g1"), second).sentTo(2).single()["reason"])
        host.connected(3, 0)
        assertEquals("wait", host.line(3, hello("g1"), 61 * second).sentTo(3).single().type)
        for (at in 62L..120L) host.alive(3, at * second)
        assertEquals("timeout", host.tick(122 * second).sentTo(3).single()["reason"])

        val token = host.join(4, "g2")
        assertEquals("removed", host.remove("g2", 0).sentTo(4).single()["reason"])
        assertFalse(host.mayFetch(token, "a"))
        host.join(5, "g3")
        host.alive(5, 5 * second)
        assertTrue(host.tick(14 * second).none { it is HostEffect.Close })
        assertTrue(host.tick(16 * second).contains(HostEffect.Close(5)))
        assertEquals(1, host.members().size)
    }

    @Test
    fun `a phone with another version, a strange id or garbage is sent away`() {
        val host = host()
        host.connected(1, 0)
        assertEquals("version", host.line(1, "hello v=2 id=g name=x os=ios", 0).sentTo(1).single()["reason"])
        host.connected(2, 0)
        assertEquals("bad", host.line(2, "hello v=1 id=host name=x os=ios", 0).sentTo(2).single()["reason"])
        host.connected(3, 0)
        assertEquals(listOf(HostEffect.Close(3)), host.line(3, "SSH-2.0-x", 0))
        // Nothing works before the door.
        host.connected(4, 0)
        assertTrue(host.line(4, "state st=synced drift=0", 0).isEmpty())
        assertTrue(host.approve(4).isEmpty())
    }

    @Test
    fun `the end reaches everyone and closes the audio`() {
        val host = host()
        host.setTracks(song, null)
        val token = host.join(1, "g1")
        host.connected(2, 0)
        host.line(2, hello("g2"), 0)
        val end = host.end()
        assertEquals("over", end.sentTo(1).single()["reason"])
        assertEquals("over", end.sentTo(2).single()["reason"])
        assertFalse(host.mayFetch(token, "a"))
    }

    // The guest

    @Test
    fun `a guest's way through a party`() {
        val guest = PartyGuest("g1", "Phone", "ios")
        assertEquals("hello v=1 id=g1 name=Phone os=ios", (guest.connected(0).single() as GuestEffect.Send).line)
        guest.line("wait host=Hoa", 0)
        assertEquals(GuestStage.WAITING, guest.stage)
        guest.line("welcome v=1 party=p host=Hoa token=t1", 0)
        guest.line("track key=a title=Song artist=Me album= art= dur=1000 mime=audio%2Fmp4", 0)
        guest.line("time seq=1 key=a play=1 pos=0 at=0 rate=1000000", 0)
        guest.line("roster n=2 id0=host name0=Hoa os0=android st0=synced id1=g1 name1=Phone os1=ios st1=loading", 0)
        assertEquals(GuestStage.IN, guest.stage)
        assertEquals(2, guest.members.size)
        assertEquals("a", guest.playable()?.key)
        // The line of the next song before its track: not playable yet.
        guest.line("time seq=2 key=b play=1 pos=0 at=0 rate=1000000", 0)
        assertNull(guest.playable())
        // Ten quick pings, then three every two seconds, and a report now and then.
        var pings = 0
        for (t in 0..100) pings += guest.tick(t * 50_000L, GuestStatus.IN_SYNC, 0).count { it is GuestEffect.Send && it.line.startsWith("ping") }
        assertTrue(pings in 13..19, "$pings pings in 5 s")
        assertEquals(PartyEnd.OVER, guest.run { line("end reason=over", 0); end })
    }

    @Test
    fun `a dropped guest tries again for half a minute`() {
        val guest = PartyGuest("g1", "Phone", "ios")
        guest.connected(0)
        guest.line("welcome v=1 party=p host=Hoa token=t1", 0)
        guest.closed(second)
        assertEquals(GuestStage.RECONNECTING, guest.stage)
        assertEquals(listOf(GuestEffect.Connect), guest.tick(second, GuestStatus.LOADING, null))
        guest.closed(2 * second)
        assertTrue(guest.tick(3 * second, GuestStatus.LOADING, null).isEmpty())
        assertEquals(listOf(GuestEffect.Connect), guest.tick(4 * second, GuestStatus.LOADING, null))
        assertTrue((guest.connected(4 * second).single() as GuestEffect.Send).line.endsWith("token=t1"))
        guest.line("welcome v=1 party=p host=Hoa token=t2", 4 * second)
        assertEquals(GuestStage.IN, guest.stage)
        guest.closed(5 * second)
        guest.tick(5 * second, GuestStatus.LOADING, null)
        guest.closed(6 * second)
        guest.tick(36 * second, GuestStatus.LOADING, null)
        assertEquals(PartyEnd.LOST, guest.end)
    }

    @Test
    fun `a host that goes silent is let go of`() {
        val guest = PartyGuest("g1", "Phone", "ios")
        guest.connected(0)
        guest.line("welcome v=1 party=p host=Hoa token=t1", 0)
        assertTrue(guest.tick(7 * second, GuestStatus.IN_SYNC, 0).contains(GuestEffect.Close))
        assertEquals(GuestStage.RECONNECTING, guest.stage)
        val nobody = PartyGuest("g2", "Phone", "ios")
        nobody.closed(0)
        assertEquals(PartyEnd.UNREACHABLE, nobody.end)
    }

    // Audio route and invite

    @Test
    fun `the media route`() {
        val path = PartyHttp.path("abc", PartyMime.FLAC, "t1")
        assertEquals("/t/abc.flac?k=t1", path)
        val request = PartyHttp.parse(listOf("GET $path HTTP/1.1", "Host: x", "rANGE:  bytes=5-9"))!!
        assertEquals("abc", request.key)
        assertEquals("t1", request.token)
        assertEquals("bytes=5-9", request.range)
        for (bad in listOf("GET /t/a.b HTTP/1.1", "GET /t/../x?k=t HTTP/1.1", "POST $path HTTP/1.1", "GET /x?k=t HTTP/1.1", "GET $path")) {
            assertNull(PartyHttp.parse(listOf(bad)), bad)
        }
        assertEquals(MediaSlice(200, 0, 99), PartyHttp.slice(null, 100))
        assertEquals(MediaSlice(206, 0, 1), PartyHttp.slice("bytes=0-1", 100))
        assertEquals(MediaSlice(206, 90, 99), PartyHttp.slice("bytes=90-", 100))
        assertEquals(MediaSlice(206, 90, 99), PartyHttp.slice("bytes=-10", 100))
        assertEquals(MediaSlice(206, 90, 99), PartyHttp.slice("bytes=90-500", 100))
        assertEquals(416, PartyHttp.slice("bytes=100-", 100).status)
        assertEquals(200, PartyHttp.slice("bytes=0-1,4-5", 100).status)
        assertTrue(PartyHttp.head(MediaSlice(206, 0, 1), 100, "audio/mp4").contains("Content-Range: bytes 0-1/100\r\n"))
    }

    @Test
    fun `an invite only ever leads to a phone on this network`() {
        val invite = PartyInvite("192.168.1.20", 40_123, "ABC123")
        assertEquals(invite, PartyInvite.parse(invite.encode()))
        for (bad in listOf("pixlaudio://party?h=8.8.8.8&p=80&c=a", "pixlaudio://party?h=evil.com&p=80&c=a", "https://x", "pixlaudio://party?h=10.0.0.1&p=0&c=a", "pixlaudio://party?h=10.0.0.1&p=80&c=")) {
            assertNull(PartyInvite.parse(bad), bad)
        }
    }
}

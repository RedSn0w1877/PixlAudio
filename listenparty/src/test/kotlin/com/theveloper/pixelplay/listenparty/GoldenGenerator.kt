package com.theveloper.pixelplay.listenparty

import java.io.File

/** `./gradlew :listenparty:generateGolden`: writes the vectors both platforms are held to. */
object GoldenGenerator {
    private const val SECOND = 1_000_000L

    @JvmStatic
    fun main(args: Array<String>) {
        val folder = File(args[0], "src/test/resources/listenparty-golden")
        folder.mkdirs()
        for ((name, text) in files()) File(folder, name).writeText(text)
    }

    fun files(): Map<String, String> = mapOf(
        "text.txt" to answered(text()),
        "clock.txt" to answered(clock()),
        "anchor.txt" to answered(anchor()),
        "sync.txt" to answered(sync()),
        "host.txt" to answered(host()),
        "guest.txt" to answered(guest()),
    )

    private fun answered(inputs: List<String>): String {
        val script = GoldenScript()
        return inputs.joinToString("") { "$it\t${script.run(it)}\n" }
    }

    private fun op(type: String, vararg fields: Pair<String, Any?>): String =
        PartyMessage(type, fields.filter { it.second != null }.map { it.first to it.second.toString() }).encode()

    private fun flag(on: Boolean) = if (on) 1 else 0

    private fun text(): List<String> {
        val out = ArrayList<String>()
        val lines = listOf(
            "bye", "time seq=1 key=a play=1", "track title=50%25%20off%0A", "track title=Xin%20ch%C3%A0o", "track title=%F0%9F%8E%A7",
            "a b=", "a b=%c3", "a b=%C3", "a b=%", "a =1", "A b=1", "a b", "", " ", "a  b=1", "a b=1 b=2", "a b=c=d", "a_1 z9=~-_.",
            "toolongatypenameforthis b=1", "a b=" + "x".repeat(300),
        )
        lines.mapTo(out) { op("wire", "line" to it) }
        val names = listOf("  Hoa's Pixel ", "a\u0007b\u202Ec", "🎧🎧🎧🎧", "é̀", "\u200Fabc", "Tab\there", "👩‍👩‍👧")
        for (name in names) for (max in listOf(2, 40)) out.add(op("clean", "t" to name, "max" to max))
        listOf("https://i.scdn.co/image/ab", "http://x/a", "https://a b", "https://é", "").mapTo(out) { op("art", "u" to it) }
        listOf("audio/mp4", "video/mp4; codecs=\"mp4a\"", "audio/webm", "audio/flac", "audio/mpeg", "text/html", "audio/ogg", "").mapTo(out) { op("mime", "t" to it) }
        out.add(op("track", "key" to "abc", "title" to " A\u0000 ", "artist" to "B", "album" to "", "art" to "http://x", "dur" to -5, "mime" to "audio/aac"))
        out.add(op("track", "key" to "a/b", "title" to "A"))
        listOf(
            "pixlaudio://party?h=192.168.1.20&p=40123&c=ABC", "pixlaudio://party?c=ABC&p=1&h=10.0.0.1", "pixlaudio://party?h=8.8.8.8&p=80&c=a",
            "pixlaudio://party?h=172.32.0.1&p=80&c=a", "pixlaudio://party?h=172.16.0.1&p=65536&c=a", "pixlaudio://party", "pixlaudio://party?h=192.168.1&p=1&c=a",
            "pixlaudio://party?h=192.168.1.256&p=1&c=a", "pixlaudio://party?h=192.168.1.2&p=1&c=a%20b", "https://party?h=192.168.1.2&p=1&c=a",
        ).mapTo(out) { op("invite", "t" to it) }
        for (r in listOf(null, "bytes=0-1", "bytes=0-", "bytes=10-", "bytes=99-", "bytes=100-", "bytes=-5", "bytes=-500", "bytes=-0", "bytes=5-2", "bytes=5-900", "bytes=0-1,3-4", "items=0-1", "bytes=a-b")) {
            out.add(op("slice", "r" to r, "total" to 100))
            out.add(op("head", "r" to r, "total" to 100, "mime" to "audio/flac"))
        }
        listOf(
            "GET /t/abc.flac?k=tok HTTP/1.1|Host: x|Range: bytes=0-1", "HEAD /t/abc.m4a?a=1&k=tok HTTP/1.1|rAnGe:bytes=5-", "GET /t/abc?k=tok HTTP/1.0",
            "GET /t/abc.flac HTTP/1.1", "GET /t/../a?k=t HTTP/1.1", "PUT /t/abc?k=tok HTTP/1.1", "GET /u/abc?k=tok HTTP/1.1", "GET /t/abc?k=tok",
        ).mapTo(out) { op("request", "t" to it) }
        return out
    }

    private fun clock(): List<String> {
        val out = ArrayList<String>()
        for (seed in 1L..4L) {
            val dice = Dice(seed)
            out.add(op("clock_new"))
            val offset = dice.around(9_000_000_000)
            var now = 5 * SECOND
            repeat(60) {
                val there = 1_200 + dice.next(900) + if (dice.next(4) == 0L) dice.next(80_000) else 0
                val back = 1_200 + dice.next(900) + if (dice.next(4) == 0L) dice.next(80_000) else 0
                val t1 = now + there + offset
                out.add(op("clock", "t0" to now, "t1" to t1, "t2" to t1 + 60, "t3" to now + there + 60 + back))
                now += if (it % 3 == 2) 2 * SECOND else 50_000
            }
            out.add(op("clock", "t0" to now, "t1" to 0, "t2" to 0, "t3" to now - 1))
        }
        return out
    }

    private fun anchor(): List<String> {
        val dice = Dice(11)
        val out = arrayListOf(op("anchor_new"))
        var now = 1_000_000L
        var pos = 0L
        fun play(key: String, readings: Int, rate: Long, wobble: Long) = repeat(readings) {
            out.add(op("anchor", "key" to key, "play" to 1, "pos" to pos + dice.around(wobble), "now" to now, "rate" to rate))
            now += 100_000
            pos += 100_000 * rate / 1_000_000
        }
        fun hold(key: String, readings: Int) = repeat(readings) {
            out.add(op("anchor", "key" to key, "play" to 0, "pos" to pos, "now" to now, "rate" to 1_000_000))
            now += 100_000
        }
        play("a", 60, 1_000_000, 2_500)
        pos += 45_000; play("a", 30, 1_000_000, 2_500)
        pos += 100_000; play("a", 20, 1_000_000, 1_000)
        pos = 90 * SECOND; play("a", 20, 1_000_000, 2_500)
        hold("a", 25)
        pos += 5 * SECOND; hold("a", 3)
        play("a", 15, 1_250_000, 2_000)
        pos = 0; play("b", 30, 1_000_000, 4_000)
        return out
    }

    private fun sync(): List<String> {
        val out = ArrayList<String>()
        for (seed in 1L..6L) {
            val dice = Dice(seed * 7)
            val seamless = seed % 2 == 0L
            val controller = SyncController(seamless)
            out.add(op("sync_new", "seamless" to flag(seamless)))
            val player = SimulatedPlayer(dice, startLatencyUs = dice.around(180_000), crystalPpm = dice.around(80))
            player.failNext = seed == 6L
            val offset = dice.around(3_000_000_000)
            var now = 100 * SECOND
            var line: PartyTimeline? = null
            var nudge = 0L
            var seq = 0L
            fun hosts(key: String, playing: Boolean, pos: Long) { line = PartyTimeline(++seq, key, playing, pos, now + offset, 1_000_000) }
            for (step in 0 until 420) {
                when (step) {
                    5 -> hosts("a", true, 40 * SECOND)
                    110 -> hosts("a", false, line!!.posAt(now + offset))
                    125 -> hosts("a", true, line!!.posUs)
                    180 -> hosts("a", true, 100 * SECOND)
                    230 -> player.queued = "b"
                    240 -> { player.failNext = false; hosts("b", true, 0) }
                    300 -> player.stall(now)
                    350 -> nudge = 50_000
                    375 -> line = line!!.let { it.copy(seq = ++seq, posUs = it.posUs + 120_000) }
                    400 -> hosts("c", true, 0)
                }
                val said = line
                val at = player.snapshot(now)
                val off = if (step < 3) null else offset + dice.around(400)
                out.add(
                    op(
                        "sync", "now" to now, "off" to off, "seq" to said?.seq, "key" to said?.key, "play" to said?.let { flag(it.playing) },
                        "pos" to said?.posUs, "at" to said?.atUs, "rate" to said?.ratePpm, "dur" to 180_000, "nudge" to nudge,
                        "pkey" to at.key, "pnext" to at.nextKey, "pready" to flag(at.ready), "pplay" to flag(at.playing),
                        "ppos" to at.posUs, "pfail" to flag(at.failed),
                    ),
                )
                for (command in controller.tick(now, off, said, 180_000, nudge, at)) player.carryOut(command, now)
                now += 100_000
            }
        }
        return out
    }

    private fun hello(id: String, vararg more: Pair<String, Any?>) =
        op("hello", "v" to 1, "id" to id, "name" to "Phone $id", "os" to "android", *more)

    private fun host(): List<String> = buildList {
        fun line(c: Int, line: String, now: Long = 0) = add(op("host_line", "c" to c, "line" to line, "now" to now))
        fun connect(c: Int, now: Long = 0) = add(op("host_connected", "c" to c, "now" to now))
        add(op("host_new"))
        add(op("host_tracks", "a" to "s1", "b" to "s2"))
        add(op("host_time", "seq" to 1, "key" to "s1", "play" to 1, "pos" to 5, "at" to 10, "rate" to 1_000_000))
        connect(1); line(1, hello("g1")); add(op("host_approve", "c" to 1))
        add(op("host_fetch", "token" to "tok1", "key" to "s1")); add(op("host_fetch", "token" to "tok1", "key" to "s3")); add(op("host_fetch", "token" to "x", "key" to "s1"))
        line(1, "ping t0=77", 123); line(1, "state st=synced drift=-120"); line(1, "state st=synced drift=3"); line(1, "dance a=1")
        connect(2); line(2, hello("g2", "code" to "CODE42"))
        connect(3); line(3, hello("g3", "code" to "NOPE")); connect(4); line(4, hello("g4"))
        add(op("host_approve", "c" to 3)); add(op("host_approve", "c" to 4))
        connect(5); line(5, hello("g5"))
        add(op("host_tracks", "a" to "s2")); add(op("host_tracks", "a" to "s2")); add(op("host_tracks", "a" to "s2", "b" to "s3"))
        add(op("host_time", "seq" to 2, "key" to "s2", "play" to 0, "pos" to 0, "at" to 20, "rate" to 1_000_000))
        add(op("host_closed", "c" to 1)); connect(6); line(6, hello("g1", "token" to "tok1"))
        connect(7); line(7, hello("g1", "token" to "tok4"))
        connect(8); line(8, hello("g1", "token" to "wrong"))
        line(2, "bye"); add(op("host_remove", "id" to "g3", "now" to 5)); add(op("host_remove", "id" to "g9", "now" to 5))
        connect(9, 6); line(9, hello("g3"), 6)
        connect(10, 6); line(10, hello("g6"), 6); add(op("host_deny", "c" to 10, "now" to 7))
        connect(11, 8); line(11, hello("g6"), 8)
        connect(12, 8); line(12, op("hello", "v" to 2, "id" to "x")); connect(13, 8); line(13, "Garbage"); connect(14, 8); line(14, op("hello", "v" to 1, "id" to "a b"))
        for (c in 20..24) { connect(c, 9); line(c, hello("p$c"), 9) }
        add(op("host_alive", "c" to 7, "now" to 9 * SECOND)); add(op("host_tick", "now" to 5 * SECOND)); add(op("host_tick", "now" to 12 * SECOND))
        connect(30, 12 * SECOND); line(30, hello("late"), 12 * SECOND)
        add(op("host_end")); connect(31, 0); line(31, hello("after"))
    }

    private fun guest(): List<String> = buildList {
        fun line(line: String, now: Long) = add(op("guest_line", "line" to line, "now" to now))
        add(op("guest_new", "code" to ""))
        add(op("guest_connected", "now" to 0))
        line("wait host=Hoa", 10); add(op("guest_tick", "now" to 20, "st" to "loading")); add(op("guest_tick", "now" to 30, "st" to "loading"))
        line("track key=early", 40)
        line("welcome v=1 party=p host=Hoa token=t1", 50)
        line("track key=a title=A artist=B album= art= dur=1000 mime=audio%2Fflac", 60)
        line("time seq=1 key=a play=1 pos=0 at=0 rate=1000000", 70); line("next key=b title=C", 80); line("next", 90)
        line("roster n=2 id0=host name0=Hoa os0=ios st0=synced id1=g1 name1=Pixel os1=android st1=loading", 100)
        line("time seq=2 key=b play=1 pos=0 at=0 rate=1000000", 110); line("time seq=3 key=b play=1 pos=0 at=0 rate=5", 120); line("nonsense", 130); line("???", 140)
        var now = 1_000L
        for (i in 0 until 90) { add(op("guest_tick", "now" to now, "st" to if (i < 40) "catching" else "synced", "drift" to i)); now += 50_000 }
        line("pong t0=1 t1=2 t2=3", now)
        add(op("guest_tick", "now" to now + 7 * SECOND, "st" to "synced"))
        now += 7 * SECOND
        add(op("guest_tick", "now" to now, "st" to "loading")); add(op("guest_closed", "now" to now + SECOND)); add(op("guest_tick", "now" to now + 2 * SECOND, "st" to "loading"))
        add(op("guest_tick", "now" to now + 3 * SECOND, "st" to "loading")); add(op("guest_connected", "now" to now + 3 * SECOND)); line("welcome v=1 party=p host=Hoa token=t2", now + 3 * SECOND)
        add(op("guest_leave")); add(op("guest_leave")); add(op("guest_closed", "now" to now + 4 * SECOND))
        for (reason in listOf("full", "denied", "timeout", "version", "whatever")) {
            add(op("guest_new", "code" to "CODE42")); add(op("guest_connected", "now" to 0)); line("refuse reason=$reason", 5)
        }
        add(op("guest_new", "code" to "")); add(op("guest_closed", "now" to 5))
        add(op("guest_new", "code" to "")); add(op("guest_connected", "now" to 5)); line("welcome v=2 token=a", 6)
        add(op("guest_new", "code" to "")); add(op("guest_connected", "now" to 5)); line("welcome v=1 party=p host=Hoa token=a", 6); add(op("guest_closed", "now" to 7))
        add(op("guest_tick", "now" to 8, "st" to "loading")); add(op("guest_tick", "now" to 31 * SECOND, "st" to "loading"))
    }
}

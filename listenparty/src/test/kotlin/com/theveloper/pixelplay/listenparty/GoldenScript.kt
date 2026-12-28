package com.theveloper.pixelplay.listenparty

/**
 * Runs one golden file: every line is `input<TAB>output`, the input a [PartyMessage] naming what to do, the output what the
 * core answered. The iOS repo has the same interpreter in Swift (`ListenPartyGoldenTests`) and must give the same outputs.
 */
class GoldenScript {
    private var clock = ClockSync()
    private var anchor = AnchorTracker()
    private var sync = SyncController()
    private var host = newHost()
    private var tokens = 0
    private var guest = PartyGuest("g1", "Pixel", "android")

    private fun newHost(): PartyHost {
        tokens = 0
        return PartyHost("p1", "Hoa's iPhone", "ios", "CODE42") { "tok${++tokens}" }
    }

    fun run(input: String): String {
        val m = PartyMessage.parse(input) ?: return "unreadable"
        fun l(key: String): Long = m.long(key) ?: 0L
        fun s(key: String): String = m[key] ?: ""
        return when (m.type) {
            "wire" -> PartyMessage.parse(s("line"))?.encode() ?: "-"
            "clean" -> PartyMessage("out", listOf("t" to PartyText.clean(s("t"), l("max").toInt()))).encode()
            "art" -> PartyText.artUrl(s("u"))
            "mime" -> PartyMime.clean(s("t")).let { "$it ${PartyMime.extension(it)}" }
            "track" -> PartyTrack.of(m)?.let { PartyMessage("track", it.fields()).encode() } ?: "-"
            "invite" -> PartyInvite.parse(s("t"))?.encode() ?: "-"
            "slice" -> PartyHttp.slice(m["r"], l("total")).let { "${it.status} ${it.start} ${it.endInclusive} ${it.length}" }
            "head" -> PartyHttp.head(PartyHttp.slice(m["r"], l("total")), l("total"), s("mime")).replace("\r\n", "|")
            "request" -> PartyHttp.parse(s("t").split('|'))?.let { "${it.key} ${it.token} ${it.headOnly} ${it.range ?: "-"}" } ?: "-"

            "clock_new" -> { clock = ClockSync(); "ok" }
            "clock" -> "${clock.add(l("t0"), l("t1"), l("t2"), l("t3"))} ${clock.offsetUs() ?: "-"} ${clock.boundUs() ?: "-"} ${clock.bestRttUs() ?: "-"}"

            "anchor_new" -> { anchor = AnchorTracker(); "ok" }
            "anchor" -> anchor.sample(s("key"), m.flag("play"), l("pos"), l("now"), l("rate"))?.message()?.encode() ?: "-"

            "sync_new" -> { sync = SyncController(seamless = m.flag("seamless")); "ok" }
            "sync" -> {
                val line = if (m["seq"] == null) null else PartyTimeline(l("seq"), s("key"), m.flag("play"), l("pos"), l("at"), l("rate"))
                val player = PlayerSnapshot(m["pkey"], m["pnext"], m.flag("pready"), m.flag("pplay"), l("ppos"), m.flag("pfail"))
                val commands = sync.tick(l("now"), m.long("off"), line, l("dur"), l("nudge"), player)
                (commands.map(::show) + "${sync.status.wire} ${sync.driftUs ?: "-"} ${sync.startCompensationUs} ${sync.starts} ${sync.notes.lastOrNull()?.what ?: "-"}").joinToString("; ")
            }

            "host_new" -> { host = newHost(); "ok" }
            "host_connected" -> { host.connected(l("c").toInt(), l("now")); "ok" }
            "host_alive" -> { host.alive(l("c").toInt(), l("now")); "ok" }
            "host_closed" -> show(host.closed(l("c").toInt()))
            "host_line" -> show(host.line(l("c").toInt(), s("line"), l("now")))
            "host_approve" -> show(host.approve(l("c").toInt()))
            "host_deny" -> show(host.deny(l("c").toInt(), l("now")))
            "host_remove" -> show(host.remove(s("id"), l("now")))
            "host_tick" -> show(host.tick(l("now")))
            "host_end" -> show(host.end())
            "host_tracks" -> show(host.setTracks(track(m, "a"), track(m, "b")))
            "host_time" -> show(host.setTimeline(PartyTimeline(l("seq"), s("key"), m.flag("play"), l("pos"), l("at"), l("rate"))))
            "host_fetch" -> "${host.mayFetch(s("token"), s("key"))}"

            "guest_new" -> { guest = PartyGuest("g1", "Pixel", "android", s("code")); "ok" }
            "guest_connected" -> show(guest, guest.connected(l("now")))
            "guest_closed" -> show(guest, guest.closed(l("now")))
            "guest_line" -> show(guest, guest.line(s("line"), l("now")))
            "guest_tick" -> show(guest, guest.tick(l("now"), GuestStatus.of(m["st"]), m.long("drift")))
            "guest_leave" -> show(guest, guest.leave())
            else -> "unknown"
        }
    }

    private fun track(m: PartyMessage, prefix: String): PartyTrack? =
        m[prefix]?.let { PartyTrack(it, "Song $it", "Artist", "", "", 180_000, PartyMime.MP4) }

    private fun show(command: PlayerCommand): String = when (command) {
        is PlayerCommand.Load -> "load ${command.key} ${command.posUs}"
        is PlayerCommand.Start -> "start ${command.key} ${command.line.posUs} ${command.line.atUs} ${command.line.ratePpm}"
        is PlayerCommand.Pause -> "pause ${command.key} ${command.posUs}"
        is PlayerCommand.Rate -> "rate ${command.ratePpm}"
        is PlayerCommand.Audible -> if (command.on) "loud" else "quiet"
    }

    private fun show(effects: List<HostEffect>): String = if (effects.isEmpty()) "-" else effects.joinToString("; ") {
        when (it) {
            is HostEffect.Send -> "to ${it.conn} ${it.line}"
            is HostEffect.Close -> "close ${it.conn}"
            HostEffect.Changed -> "changed"
        }
    }

    private fun show(guest: PartyGuest, effects: List<GuestEffect>): String {
        val did = effects.joinToString("; ") {
            when (it) {
                is GuestEffect.Send -> "send ${it.line}"
                GuestEffect.Connect -> "connect"
                GuestEffect.Close -> "close"
                GuestEffect.Changed -> "changed"
            }
        }
        return "${guest.stage.name.lowercase()} ${guest.end?.wire ?: "-"} ${guest.members.size} " +
            "${guest.track?.key ?: "-"} ${guest.next?.key ?: "-"} ${guest.playable()?.seq ?: "-"} | $did"
    }
}

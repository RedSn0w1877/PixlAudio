package com.theveloper.pixelplay.listenparty

/** What the host's sockets and screen must do; the caller carries them out in order. */
sealed class HostEffect {
    data class Send(val conn: Int, val line: String) : HostEffect()
    data class Close(val conn: Int) : HostEffect()

    /** The list of phones or of requests changed. */
    data object Changed : HostEffect()
}

/** Someone at the door. */
data class JoinRequest(val conn: Int, val name: String, val platform: String)

/**
 * The host's side of the control channel: who is in, who is asking, and what everyone is told. No sockets, no clock.
 *
 * Nobody gets in on their own: the host answers each request, unless the phone shows the code from the invite the host
 * put on its screen, or the token of a guest that only lost its connection. The token is also the key to the audio.
 *
 * @param newToken a fresh unguessable string (letters and digits), 16 characters or more
 */
class PartyHost(
    val partyId: String,
    private val hostName: String,
    private val hostPlatform: String,
    val inviteCode: String,
    private val newToken: () -> String,
) {
    private enum class Stage { NEW, ASKING, IN }

    private class Peer(val conn: Int, var seenUs: Long) {
        var stage = Stage.NEW
        var id = ""
        var name = ""
        var platform = ""
        var token = ""
        var askedUs = 0L
        var status = GuestStatus.LOADING
        var driftUs = 0L
    }

    private val peers = LinkedHashMap<Int, Peer>()

    /** Tokens given out, by guest id: how a dropped guest comes back without asking again. */
    private val tokens = LinkedHashMap<String, String>()
    private val deniedUntilUs = HashMap<String, Long>()
    private var track: PartyTrack? = null
    private var next: PartyTrack? = null
    private var timeline: PartyTimeline? = null
    private var ended = false

    val guestCount: Int get() = peers.values.count { it.stage == Stage.IN }

    /** Everyone in the party, the host first. */
    fun members(): List<PartyMember> {
        val hostStatus = if (timeline?.playing == true) GuestStatus.IN_SYNC else GuestStatus.PAUSED
        return listOf(PartyMember(HOST_ID, hostName, hostPlatform, hostStatus)) +
            peers.values.filter { it.stage == Stage.IN }.map { PartyMember(it.id, it.name, it.platform, it.status) }
    }

    fun requests(): List<JoinRequest> =
        peers.values.filter { it.stage == Stage.ASKING }.map { JoinRequest(it.conn, it.name, it.platform) }

    /** Whether the holder of [token] may fetch the audio [key]: a guest that is (or just was) in, and only what plays now or next. */
    fun mayFetch(token: String?, key: String): Boolean =
        !ended && token != null && tokens.containsValue(token) && (track?.key == key || next?.key == key)

    fun connected(conn: Int, nowUs: Long) {
        if (!ended) peers[conn] = Peer(conn, nowUs)
    }

    fun closed(conn: Int): List<HostEffect> {
        val peer = peers.remove(conn) ?: return emptyList()
        return if (peer.stage == Stage.NEW) emptyList() else changed(peer.stage == Stage.IN)
    }

    /** A ping was answered on the socket's own thread. */
    fun alive(conn: Int, nowUs: Long) {
        peers[conn]?.seenUs = nowUs
    }

    fun line(conn: Int, text: String, nowUs: Long): List<HostEffect> {
        val peer = peers[conn] ?: return emptyList()
        val message = PartyMessage.parse(text) ?: return drop(peer)
        peer.seenUs = nowUs
        return when (message.type) {
            "hello" -> hello(peer, message, nowUs)
            "ping" -> PartyPing.answer(text, nowUs, nowUs)?.let { listOf(HostEffect.Send(conn, it)) } ?: emptyList()
            "state" -> {
                if (peer.stage != Stage.IN) return emptyList()
                val status = GuestStatus.of(message["st"])
                peer.driftUs = message.long("drift") ?: 0L
                if (status == peer.status) return emptyList()
                peer.status = status
                changed(true)
            }
            "bye" -> {
                tokens.remove(peer.id)
                drop(peer)
            }
            else -> emptyList()
        }
    }

    private fun hello(peer: Peer, message: PartyMessage, nowUs: Long): List<HostEffect> {
        if (peer.stage != Stage.NEW) return emptyList()
        if (message.int("v") != PartyRules.VERSION) return refuse(peer, "version")
        val id = message["id"]
        if (id == null || !PartyText.isKey(id) || id == HOST_ID) return refuse(peer, "bad")
        peer.id = id
        peer.name = PartyText.clean(message["name"], PartyRules.MAX_NAME).ifEmpty { "Phone" }
        peer.platform = if (message["os"] == "ios") "ios" else "android"

        val out = ArrayList<HostEffect>()
        val token = message["token"]
        val known = token != null && token.isNotEmpty() && tokens[id] == token
        // The same phone again: its old connection is dead even if nobody noticed yet.
        for (old in peers.values.filter { it !== peer && it.id == id && it.stage != Stage.NEW }) {
            if (old.stage == Stage.IN && !known) return refuse(peer, "bad")
            peers.remove(old.conn)
            out.add(HostEffect.Close(old.conn))
        }
        if (known || (inviteCode.isNotEmpty() && message["code"] == inviteCode)) {
            return out + admit(peer, if (known) token else null)
        }
        if (guestCount >= PartyRules.MAX_DEVICES - 1) return out + refuse(peer, "full")
        val until = deniedUntilUs[id]
        if (until != null && nowUs < until) return out + refuse(peer, "denied")
        if (requests().size >= PartyRules.MAX_PENDING) return out + refuse(peer, "busy")
        peer.stage = Stage.ASKING
        peer.askedUs = nowUs
        out.add(HostEffect.Send(peer.conn, PartyMessage("wait", listOf("host" to hostName)).encode()))
        out.add(HostEffect.Changed)
        return out
    }

    fun approve(conn: Int): List<HostEffect> {
        val peer = peers[conn]?.takeIf { it.stage == Stage.ASKING } ?: return emptyList()
        return admit(peer)
    }

    fun deny(conn: Int, nowUs: Long): List<HostEffect> {
        val peer = peers[conn]?.takeIf { it.stage == Stage.ASKING } ?: return emptyList()
        deniedUntilUs[peer.id] = nowUs + PartyRules.DENIED_FOR_US
        return refuse(peer, "denied") + HostEffect.Changed
    }

    /** The host shows a guest out. It has to ask again to come back. */
    fun remove(guestId: String, nowUs: Long): List<HostEffect> {
        val peer = peers.values.firstOrNull { it.id == guestId && it.stage == Stage.IN } ?: return emptyList()
        tokens.remove(guestId)
        deniedUntilUs[guestId] = nowUs + PartyRules.DENIED_FOR_US
        peers.remove(peer.conn)
        return listOf(
            HostEffect.Send(peer.conn, PartyMessage("end", listOf("reason" to "removed")).encode()),
            HostEffect.Close(peer.conn),
        ) + changed(true)
    }

    /** @param kept the token of a guest that comes back: what its player is still fetching keeps working */
    private fun admit(peer: Peer, kept: String? = null): List<HostEffect> {
        if (guestCount >= PartyRules.MAX_DEVICES - 1) return refuse(peer, "full") + HostEffect.Changed
        peer.stage = Stage.IN
        peer.token = kept ?: newToken()
        tokens[peer.id] = peer.token
        deniedUntilUs.remove(peer.id)
        val out = ArrayList<HostEffect>()
        out.add(
            HostEffect.Send(
                peer.conn,
                PartyMessage(
                    "welcome",
                    listOf("v" to PartyRules.VERSION.toString(), "party" to partyId, "host" to hostName, "token" to peer.token),
                ).encode(),
            ),
        )
        track?.let { out.add(HostEffect.Send(peer.conn, trackLine("track", it))) }
        timeline?.let { out.add(HostEffect.Send(peer.conn, it.message().encode())) }
        if (track != null) out.add(HostEffect.Send(peer.conn, trackLine("next", next)))
        out.addAll(changed(true))
        return out
    }

    private fun refuse(peer: Peer, reason: String): List<HostEffect> {
        peers.remove(peer.conn)
        return listOf(
            HostEffect.Send(peer.conn, PartyMessage("refuse", listOf("reason" to reason)).encode()),
            HostEffect.Close(peer.conn),
        )
    }

    private fun drop(peer: Peer): List<HostEffect> {
        peers.remove(peer.conn)
        val out = listOf<HostEffect>(HostEffect.Close(peer.conn))
        return if (peer.stage == Stage.NEW) out else out + changed(peer.stage == Stage.IN)
    }

    /** The current song (null when nothing is loaded) and the one that follows it (null when nothing does). */
    fun setTracks(current: PartyTrack?, following: PartyTrack?): List<HostEffect> {
        val out = ArrayList<HostEffect>()
        val newTrack = current != track
        if (newTrack) {
            track = current
            out.addAll(toGuests(trackLine("track", current)))
        }
        if (newTrack || following != next) {
            next = following
            out.addAll(toGuests(trackLine("next", following)))
        }
        return out
    }

    fun setTimeline(line: PartyTimeline?): List<HostEffect> {
        val wasPlaying = timeline?.playing == true
        timeline = line
        val out = ArrayList<HostEffect>()
        if (line != null) out.addAll(toGuests(line.message().encode()))
        if ((line?.playing == true) != wasPlaying) out.add(HostEffect.Changed)
        return out
    }

    /** Once a second or so: guests that went quiet, requests nobody answered. */
    fun tick(nowUs: Long): List<HostEffect> {
        val out = ArrayList<HostEffect>()
        var left = false
        for (peer in peers.values.toList()) {
            if (peer.stage == Stage.ASKING && nowUs - peer.askedUs > PartyRules.ASK_FOR_US) {
                out.addAll(refuse(peer, "timeout"))
                out.add(HostEffect.Changed)
            } else if (nowUs - peer.seenUs > PartyRules.GUEST_SILENT_US) {
                peers.remove(peer.conn)
                out.add(HostEffect.Close(peer.conn))
                if (peer.stage == Stage.IN) left = true
                if (peer.stage == Stage.ASKING) out.add(HostEffect.Changed)
            }
        }
        if (left) out.addAll(changed(true))
        return out
    }

    /** The host ends the party for everyone. */
    fun end(): List<HostEffect> {
        ended = true
        val bye = PartyMessage("end", listOf("reason" to "over")).encode()
        val out = ArrayList<HostEffect>()
        for (peer in peers.values) {
            out.add(HostEffect.Send(peer.conn, bye))
            out.add(HostEffect.Close(peer.conn))
        }
        peers.clear()
        tokens.clear()
        out.add(HostEffect.Changed)
        return out
    }

    private fun trackLine(type: String, track: PartyTrack?): String =
        PartyMessage(type, track?.fields() ?: emptyList()).encode()

    private fun toGuests(line: String): List<HostEffect> =
        peers.values.filter { it.stage == Stage.IN }.map { HostEffect.Send(it.conn, line) }

    /** Tells the screen and, when the party itself changed, every guest who is in. */
    private fun changed(roster: Boolean): List<HostEffect> {
        if (!roster) return listOf(HostEffect.Changed)
        val fields = ArrayList<Pair<String, String>>()
        val all = members()
        fields.add("n" to all.size.toString())
        for ((i, member) in all.withIndex()) {
            fields.add("id$i" to member.id)
            fields.add("name$i" to member.name)
            fields.add("os$i" to member.platform)
            fields.add("st$i" to member.status.wire)
        }
        return toGuests(PartyMessage("roster", fields).encode()) + HostEffect.Changed
    }

    companion object {
        const val HOST_ID = "host"
    }
}

/** Ping and pong, answered where the line is read so nothing waits in between. */
object PartyPing {
    fun ask(nowUs: Long): String = PartyMessage("ping", listOf("t0" to nowUs.toString())).encode()

    /** The answer to a ping line received at [t1] and answered at [t2]; null when [line] is not a ping. */
    fun answer(line: String, t1: Long, t2: Long): String? {
        if (!line.startsWith("ping ")) return null
        val t0 = PartyMessage.parse(line)?.long("t0") ?: return null
        return PartyMessage("pong", listOf("t0" to t0.toString(), "t1" to t1.toString(), "t2" to t2.toString())).encode()
    }
}

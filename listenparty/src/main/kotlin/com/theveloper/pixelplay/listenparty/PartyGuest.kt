package com.theveloper.pixelplay.listenparty

/** What the guest's socket must do; the caller carries them out in order. */
sealed class GuestEffect {
    data class Send(val line: String) : GuestEffect()
    data object Connect : GuestEffect()
    data object Close : GuestEffect()

    /** Something the screen or the player reads changed. */
    data object Changed : GuestEffect()
}

enum class GuestStage {
    CONNECTING,

    /** The host was asked and has not answered. */
    WAITING,
    IN,

    /** Was in; the connection dropped and is being tried again. */
    RECONNECTING,
    ENDED,
}

/** Why a party ended for a guest. */
enum class PartyEnd(val wire: String) {
    LEFT("left"),
    OVER("over"),
    REMOVED("removed"),
    FULL("full"),
    DENIED("denied"),
    TIMEOUT("timeout"),
    BUSY("busy"),
    VERSION("version"),
    UNREACHABLE("unreachable"),
    LOST("lost"),
    BAD("bad");

    companion object {
        fun of(wire: String?): PartyEnd = entries.firstOrNull { it.wire == wire } ?: BAD
    }
}

/** The guest's side of the control channel. No sockets, no clock: [tick] is called about twenty times a second. */
class PartyGuest(
    private val guestId: String,
    private val name: String,
    private val platform: String,
    private val inviteCode: String = "",
) {
    var stage = GuestStage.CONNECTING
        private set
    var end: PartyEnd? = null
        private set
    var hostName = ""
        private set
    var members: List<PartyMember> = emptyList()
        private set
    var track: PartyTrack? = null
        private set
    var next: PartyTrack? = null
        private set
    var timeline: PartyTimeline? = null
        private set

    /** Opens the host's media route. */
    var token = ""
        private set

    val clock = ClockSync()

    private var connected = false
    private var pingsLeft = 0
    private var nextPingUs = 0L
    private var heardUs = 0L
    private var lostUs = 0L
    private var retryUs = 0L
    private var reportUs = 0L
    private var reported: GuestStatus? = null

    fun connected(nowUs: Long): List<GuestEffect> {
        if (stage == GuestStage.ENDED) return listOf(GuestEffect.Close)
        connected = true
        heardUs = nowUs
        val fields = arrayListOf("v" to PartyRules.VERSION.toString(), "id" to guestId, "name" to name, "os" to platform)
        if (token.isNotEmpty()) fields.add("token" to token)
        if (inviteCode.isNotEmpty()) fields.add("code" to inviteCode)
        return listOf(GuestEffect.Send(PartyMessage("hello", fields).encode()))
    }

    /** The connection closed, or could not be made. */
    fun closed(nowUs: Long): List<GuestEffect> {
        connected = false
        return when (stage) {
            GuestStage.ENDED -> emptyList()
            GuestStage.IN -> {
                stage = GuestStage.RECONNECTING
                lostUs = nowUs
                retryUs = nowUs
                listOf(GuestEffect.Changed)
            }
            GuestStage.RECONNECTING -> {
                retryUs = nowUs + PartyRules.RECONNECT_EVERY_US
                emptyList()
            }
            GuestStage.CONNECTING -> finish(PartyEnd.UNREACHABLE)
            GuestStage.WAITING -> finish(PartyEnd.LOST)
        }
    }

    fun line(text: String, nowUs: Long): List<GuestEffect> {
        if (stage == GuestStage.ENDED) return emptyList()
        val message = PartyMessage.parse(text) ?: return emptyList()
        heardUs = nowUs
        when (message.type) {
            "pong" -> {
                val t0 = message.long("t0") ?: return emptyList()
                val t1 = message.long("t1") ?: return emptyList()
                val t2 = message.long("t2") ?: return emptyList()
                clock.add(t0, t1, t2, nowUs)
                return emptyList()
            }
            "wait" -> {
                hostName = PartyText.clean(message["host"], PartyRules.MAX_NAME)
                if (stage == GuestStage.CONNECTING || stage == GuestStage.RECONNECTING) stage = GuestStage.WAITING
            }
            "welcome" -> {
                val given = message["token"]
                if (message.int("v") != PartyRules.VERSION) return finish(PartyEnd.VERSION)
                if (given == null || !PartyText.isKey(given)) return finish(PartyEnd.BAD)
                token = given
                hostName = PartyText.clean(message["host"], PartyRules.MAX_NAME)
                stage = GuestStage.IN
                // The host's phone may have restarted its clock with the app: measure from nothing.
                clock.reset()
                pingsLeft = PartyRules.FIRST_PINGS
                nextPingUs = nowUs
                reported = null
            }
            "refuse" -> return finish(PartyEnd.of(message["reason"]))
            "end" -> return finish(PartyEnd.of(message["reason"]))
            "track" -> {
                if (stage != GuestStage.IN) return emptyList()
                track = PartyTrack.of(message)
                if (track == null) timeline = null
            }
            "next" -> {
                if (stage != GuestStage.IN) return emptyList()
                next = PartyTrack.of(message)
            }
            "time" -> {
                if (stage != GuestStage.IN) return emptyList()
                timeline = PartyTimeline.of(message) ?: return emptyList()
            }
            "roster" -> {
                val count = (message.int("n") ?: 0).coerceIn(0, PartyRules.MAX_DEVICES)
                members = (0 until count).mapNotNull { i ->
                    val id = message["id$i"]
                    if (id == null || !PartyText.isKey(id)) null
                    else PartyMember(
                        id = id,
                        name = PartyText.clean(message["name$i"], PartyRules.MAX_NAME),
                        platform = if (message["os$i"] == "ios") "ios" else "android",
                        status = GuestStatus.of(message["st$i"]),
                    )
                }
            }
            else -> return emptyList()
        }
        return listOf(GuestEffect.Changed)
    }

    /** The timeline to play by: only once the track it speaks of is known. */
    fun playable(): PartyTimeline? = timeline?.takeIf { it.key == track?.key }

    fun tick(nowUs: Long, status: GuestStatus, driftUs: Long?): List<GuestEffect> {
        when (stage) {
            GuestStage.RECONNECTING -> {
                if (nowUs - lostUs > PartyRules.RECONNECT_FOR_US) return finish(PartyEnd.LOST)
                if (!connected && nowUs >= retryUs) {
                    retryUs = nowUs + PartyRules.RECONNECT_FOR_US
                    return listOf(GuestEffect.Connect)
                }
                return emptyList()
            }
            GuestStage.WAITING -> {
                // Keeps the line open while the host decides.
                if (nowUs >= nextPingUs) {
                    nextPingUs = nowUs + PartyRules.PING_EVERY_US
                    return listOf(GuestEffect.Send(PartyPing.ask(nowUs)))
                }
                return emptyList()
            }
            GuestStage.IN -> Unit
            else -> return emptyList()
        }
        if (nowUs - heardUs > PartyRules.HOST_SILENT_US) {
            return listOf(GuestEffect.Close) + closed(nowUs)
        }
        val out = ArrayList<GuestEffect>()
        if (nowUs >= nextPingUs) {
            if (pingsLeft == 0) pingsLeft = PartyRules.PINGS_PER_BURST
            pingsLeft--
            nextPingUs = nowUs + if (pingsLeft == 0) PartyRules.PING_EVERY_US else PartyRules.PING_GAP_US
            out.add(GuestEffect.Send(PartyPing.ask(nowUs)))
        }
        if (status != reported || nowUs - reportUs >= PartyRules.REPORT_EVERY_US) {
            reported = status
            reportUs = nowUs
            out.add(
                GuestEffect.Send(
                    PartyMessage("state", listOf("st" to status.wire, "drift" to (driftUs ?: 0L).toString())).encode(),
                ),
            )
        }
        return out
    }

    fun leave(): List<GuestEffect> {
        if (stage == GuestStage.ENDED) return emptyList()
        val bye = if (connected) listOf(GuestEffect.Send(PartyMessage("bye").encode())) else emptyList()
        return bye + finish(PartyEnd.LEFT)
    }

    private fun finish(reason: PartyEnd): List<GuestEffect> {
        stage = GuestStage.ENDED
        end = reason
        timeline = null
        return listOf(GuestEffect.Close, GuestEffect.Changed)
    }
}

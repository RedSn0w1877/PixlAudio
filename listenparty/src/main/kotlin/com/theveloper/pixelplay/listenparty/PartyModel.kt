package com.theveloper.pixelplay.listenparty

/** The numbers both platforms share. Times are microseconds of a phone's own monotonic clock unless a name says otherwise. */
object PartyRules {
    const val VERSION = 1

    /** The Bonjour / DNS-SD service a host announces while its party is open. */
    const val SERVICE_TYPE = "_pixlparty._tcp"

    /** Phones in one party, the host included. */
    const val MAX_DEVICES = 4

    /** People waiting for an answer at once; more are turned away. */
    const val MAX_PENDING = 4

    /** A guest that says nothing for this long has left the room. It pings every [PING_EVERY_US]. */
    const val GUEST_SILENT_US = 10_000_000L

    /** A guest that hears nothing for this long looks for the host again. */
    const val HOST_SILENT_US = 6_000_000L

    /** How long a guest keeps trying to come back before the party counts as over for it. */
    const val RECONNECT_FOR_US = 30_000_000L
    const val RECONNECT_EVERY_US = 1_500_000L

    /** A request the host leaves unanswered. */
    const val ASK_FOR_US = 60_000_000L

    /** After "Not now" the same phone is turned away without asking again for this long. */
    const val DENIED_FOR_US = 60_000_000L

    /** Right after joining a guest measures the host's clock quickly, then keeps it fresh in short bursts. */
    const val FIRST_PINGS = 10
    const val PINGS_PER_BURST = 3
    const val PING_GAP_US = 50_000L
    const val PING_EVERY_US = 2_000_000L

    /** How often a guest tells the host how it is doing. */
    const val REPORT_EVERY_US = 2_000_000L

    /** The timing slider: a phone that sounds late can be told to play up to this much earlier (or later). */
    const val MAX_NUDGE_MS = 500

    const val MAX_NAME = 40
    const val MAX_TEXT = 200
    const val MAX_URL = 600
}

/** Text that came from another phone: control characters out, trimmed, capped (in Unicode scalars). */
object PartyText {
    fun clean(text: String?, max: Int): String {
        if (text == null) return ""
        val out = StringBuilder()
        var count = 0
        var i = 0
        while (i < text.length && count < max) {
            val c = text[i]
            val pair = c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()
            if (pair) {
                out.append(c).append(text[i + 1])
                count++
                i += 2
                continue
            }
            i++
            if (c.isSurrogate() || c.code < 0x20 || c.code in 0x7F..0x9F || isDirectionMark(c.code)) continue
            out.append(c)
            count++
        }
        var start = 0
        var end = out.length
        while (start < end && out[start] == ' ') start++
        while (end > start && out[end - 1] == ' ') end--
        return out.substring(start, end)
    }

    /** Marks that turn text around: a name must not be able to rewrite the sentence it is shown in. */
    private fun isDirectionMark(code: Int): Boolean =
        code == 0x200E || code == 0x200F || code in 0x202A..0x202E || code in 0x2066..0x2069

    /** Track keys, tokens and ids travel in a URL path: letters, digits, `-` and `_` only. */
    fun isKey(text: String?): Boolean =
        text != null && text.length in 1..64 &&
            text.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }

    /** Cover art is loaded from the web by each phone itself, never from an address the host makes up on the network. */
    fun artUrl(text: String?): String {
        if (text == null || text.length > PartyRules.MAX_URL || !text.startsWith("https://")) return ""
        if (text.any { it.code <= 0x20 || it.code >= 0x7F }) return ""
        return text
    }
}

/** What is playing, as the guests see it. [key] names the audio on the host's media route. */
data class PartyTrack(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val artUrl: String,
    val durationMs: Long,
    val mime: String,
) {
    fun fields(): List<Pair<String, String>> = listOf(
        "key" to key,
        "title" to title,
        "artist" to artist,
        "album" to album,
        "art" to artUrl,
        "dur" to durationMs.toString(),
        "mime" to mime,
    )

    companion object {
        fun of(message: PartyMessage): PartyTrack? {
            val key = message["key"]
            if (key == null || !PartyText.isKey(key)) return null
            return PartyTrack(
                key = key,
                title = PartyText.clean(message["title"], PartyRules.MAX_TEXT),
                artist = PartyText.clean(message["artist"], PartyRules.MAX_TEXT),
                album = PartyText.clean(message["album"], PartyRules.MAX_TEXT),
                artUrl = PartyText.artUrl(message["art"]),
                durationMs = (message.long("dur") ?: 0L).coerceIn(0L, 86_400_000L),
                mime = PartyMime.clean(message["mime"]),
            )
        }
    }
}

/**
 * Where the host's playback is: at host time [atUs] the listener of the host's phone hears [posUs] of [key], moving at
 * [ratePpm] (1 000 000 = normal speed). Everything a guest does follows from this one line.
 */
data class PartyTimeline(
    val seq: Long,
    val key: String,
    val playing: Boolean,
    val posUs: Long,
    val atUs: Long,
    val ratePpm: Long,
) {
    fun posAt(hostUs: Long): Long = if (!playing) posUs else posUs + (hostUs - atUs) * ratePpm / NORMAL_PPM

    fun message(): PartyMessage = PartyMessage(
        "time",
        listOf(
            "seq" to seq.toString(),
            "key" to key,
            "play" to if (playing) "1" else "0",
            "pos" to posUs.toString(),
            "at" to atUs.toString(),
            "rate" to ratePpm.toString(),
        ),
    )

    companion object {
        const val NORMAL_PPM = 1_000_000L

        fun of(message: PartyMessage): PartyTimeline? {
            val key = message["key"]
            if (key == null || !PartyText.isKey(key)) return null
            val seq = message.long("seq") ?: return null
            val pos = message.long("pos") ?: return null
            val at = message.long("at") ?: return null
            val rate = message.long("rate") ?: return null
            if (pos < 0 || pos > 86_400_000_000L || rate !in 250_000L..4_000_000L) return null
            return PartyTimeline(seq, key, message.flag("play"), pos, at, rate)
        }
    }
}

/** How a guest is doing, in the words the host's list shows. */
enum class GuestStatus(val wire: String) {
    LOADING("loading"),
    CATCHING_UP("catching"),
    IN_SYNC("synced"),
    PAUSED("paused"),
    CANNOT_PLAY("failed");

    companion object {
        fun of(wire: String?): GuestStatus = entries.firstOrNull { it.wire == wire } ?: LOADING
    }
}

/** A phone in the party. The host is the first one and has [id] "host". */
data class PartyMember(val id: String, val name: String, val platform: String, val status: GuestStatus)

object PartyMime {
    const val WEBM = "audio/webm"
    const val MP4 = "audio/mp4"
    const val FLAC = "audio/flac"
    const val MPEG = "audio/mpeg"
    const val UNKNOWN = "application/octet-stream"

    /** The audio types a party carries; anything else is unknown (the guest's player looks at the bytes). */
    fun clean(type: String?): String {
        val plain = type?.substringBefore(';')?.trim() ?: return UNKNOWN
        return when (plain) {
            WEBM, "video/webm", "audio/ogg" -> if (plain == "audio/ogg") UNKNOWN else WEBM
            MP4, "video/mp4", "audio/x-m4a", "audio/m4a", "audio/aac" -> MP4
            FLAC, "audio/x-flac" -> FLAC
            MPEG, "audio/mp3" -> MPEG
            else -> UNKNOWN
        }
    }

    /** What a file is, from its first bytes. */
    fun sniff(head: ByteArray, size: Int = head.size): String {
        fun at(i: Int): Int = if (i < size) head[i].toInt() and 0xFF else -1
        return when {
            at(0) == 0x1A && at(1) == 0x45 && at(2) == 0xDF && at(3) == 0xA3 -> WEBM
            at(4) == 0x66 && at(5) == 0x74 && at(6) == 0x79 && at(7) == 0x70 -> MP4
            at(0) == 0x66 && at(1) == 0x4C && at(2) == 0x61 && at(3) == 0x43 -> FLAC
            at(0) == 0x49 && at(1) == 0x44 && at(2) == 0x33 -> MPEG
            at(0) == 0xFF && (at(1) and 0xE0) == 0xE0 -> MPEG
            else -> UNKNOWN
        }
    }

    /** The extension the media address ends in: iOS decides how to open a stream partly from it. */
    fun extension(mime: String): String = when (mime) {
        WEBM -> "webm"
        MP4 -> "m4a"
        FLAC -> "flac"
        MPEG -> "mp3"
        else -> "bin"
    }
}

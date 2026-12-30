package com.theveloper.pixelplay.listenparty

/** The media route: `GET /t/<key>.<ext>?k=<token>` with an optional single byte range. Just enough HTTP/1.1 for two players. */
class MediaRequest(val key: String, val token: String, val headOnly: Boolean, val range: String?)

/** The bytes to answer with: `status` 200, 206 or 416 (then the bounds mean nothing). */
data class MediaSlice(val status: Int, val start: Long, val endInclusive: Long) {
    val length: Long get() = if (status == 416) 0 else endInclusive - start + 1
}

object PartyHttp {
    const val MAX_HEAD_BYTES = 16_384

    fun isHttp(firstLine: String): Boolean = firstLine.startsWith("GET ") || firstLine.startsWith("HEAD ")

    fun path(key: String, mime: String, token: String): String = "/t/$key.${PartyMime.extension(mime)}?k=$token"

    /** Null for anything but the one route. [lines] are the request line and the headers, without line ends. */
    fun parse(lines: List<String>): MediaRequest? {
        if (lines.isEmpty()) return null
        val parts = lines[0].split(' ')
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) return null
        val headOnly = when (parts[0]) {
            "GET" -> false
            "HEAD" -> true
            else -> return null
        }
        val target = parts[1]
        if (!target.startsWith("/t/")) return null
        val key = target.substring(3).substringBefore('?').substringBefore('.')
        val query = target.substringAfter('?', "")
        val token = query.split('&').firstOrNull { it.startsWith("k=") }?.substring(2) ?: return null
        if (!PartyText.isKey(key) || !PartyText.isKey(token)) return null
        var range: String? = null
        for (i in 1 until lines.size) {
            val at = lines[i].indexOf(':')
            if (at > 0 && isRangeName(lines[i].substring(0, at))) range = lines[i].substring(at + 1).trim()
        }
        return MediaRequest(key, token, headOnly, range)
    }

    private fun isRangeName(name: String): Boolean =
        name.length == 5 && name.indices.all { (name[it].code or 0x20) == "range"[it].code }

    /** Which bytes of a file of [total] bytes [range] asks for. Something that is not a single byte range means the whole file. */
    fun slice(range: String?, total: Long): MediaSlice {
        val whole = MediaSlice(200, 0, total - 1)
        if (range == null || !range.startsWith("bytes=") || range.contains(',')) return whole
        val spec = range.substring(6).trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return whole
        val first = spec.substring(0, dash)
        val last = spec.substring(dash + 1)
        if (first.isEmpty()) {
            val count = PartyMessage.parseLong(last) ?: return whole
            if (count <= 0) return MediaSlice(416, 0, 0)
            return MediaSlice(206, maxOf(0L, total - count), total - 1)
        }
        val start = PartyMessage.parseLong(first)?.takeIf { it >= 0 } ?: return whole
        val end = if (last.isEmpty()) total - 1 else PartyMessage.parseLong(last)?.takeIf { it >= 0 } ?: return whole
        if (start >= total || end < start) return MediaSlice(416, 0, 0)
        return MediaSlice(206, start, minOf(end, total - 1))
    }

    /** The whole head of the answer, blank line included. */
    fun head(slice: MediaSlice, total: Long, mime: String): String {
        val out = StringBuilder()
        out.append("HTTP/1.1 ").append(slice.status).append(
            when (slice.status) {
                200 -> " OK"
                206 -> " Partial Content"
                else -> " Range Not Satisfiable"
            },
        ).append("\r\n")
        if (slice.status == 416) {
            out.append("Content-Range: bytes */").append(total).append("\r\n")
        } else {
            out.append("Content-Type: ").append(mime).append("\r\n")
            if (slice.status == 206) {
                out.append("Content-Range: bytes ").append(slice.start).append('-').append(slice.endInclusive)
                    .append('/').append(total).append("\r\n")
            }
        }
        out.append("Accept-Ranges: bytes\r\n")
        out.append("Content-Length: ").append(slice.length).append("\r\n")
        out.append("Cache-Control: no-store\r\n")
        out.append("Connection: close\r\n\r\n")
        return out.toString()
    }

    fun error(status: Int, reason: String): String =
        "HTTP/1.1 $status $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
}

/** The code on the host's screen: where the party is and the word that opens the door. */
data class PartyInvite(val host: String, val port: Int, val code: String) {
    fun encode(): String = "$PREFIX?h=$host&p=$port&c=$code"

    companion object {
        const val PREFIX = "pixlaudio://party"

        /** Only a private IPv4 address: an invite never sends a phone out to the internet. */
        fun parse(text: String): PartyInvite? {
            if (text.length > 200 || !text.startsWith("$PREFIX?")) return null
            var host = ""
            var port = 0
            var code = ""
            for (part in text.substring(PREFIX.length + 1).split('&')) {
                when {
                    part.startsWith("h=") -> host = part.substring(2)
                    part.startsWith("p=") -> port = PartyMessage.parseLong(part.substring(2))?.takeIf { it in 1..65_535 }?.toInt() ?: 0
                    part.startsWith("c=") -> code = part.substring(2)
                }
            }
            if (!isPrivateIpv4(host) || port == 0 || !PartyText.isKey(code)) return null
            return PartyInvite(host, port, code)
        }

        fun isPrivateIpv4(text: String): Boolean {
            val parts = text.split('.')
            if (parts.size != 4) return false
            val n = parts.map { part ->
                if (part.isEmpty() || part.length > 3 || part.any { it !in '0'..'9' }) return false
                part.toInt().also { if (it > 255) return false }
            }
            return n[0] == 10 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168) ||
                (n[0] == 169 && n[1] == 254) || (n[0] == 100 && n[1] in 64..127) || n[0] == 127
        }
    }
}

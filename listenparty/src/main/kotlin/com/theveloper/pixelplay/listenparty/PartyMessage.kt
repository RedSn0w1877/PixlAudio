package com.theveloper.pixelplay.listenparty

/**
 * One line of the control channel: `type key=value key=value`, ending in a line feed on the wire.
 *
 * Values are percent-encoded UTF-8 (everything but `A-Z a-z 0-9 - _ . ~` becomes `%XX`), so a line never holds a
 * space or a line feed of its own. Unknown types and unknown keys are ignored by whoever reads them, which is what
 * lets a later version add fields. Both platforms write the fields in the order of the spec: the golden vectors
 * compare whole lines.
 */
class PartyMessage(val type: String, val fields: List<Pair<String, String>> = emptyList()) {

    operator fun get(key: String): String? {
        for ((name, value) in fields) if (name == key) return value
        return null
    }

    fun long(key: String): Long? = get(key)?.let(::parseLong)

    fun int(key: String): Int? = long(key)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()

    fun flag(key: String): Boolean = get(key) == "1"

    /** The line without its line feed. */
    fun encode(): String {
        val out = StringBuilder(type)
        for ((name, value) in fields) {
            out.append(' ').append(name).append('=')
            escape(value, out)
        }
        return out.toString()
    }

    companion object {
        /** Longest line accepted, in bytes. A track with long names stays well below it. */
        const val MAX_LINE_BYTES = 8_192
        const val MAX_FIELDS = 40
        private const val HEX = "0123456789ABCDEF"

        /** Null for anything that is not a well-formed line. Never throws. */
        fun parse(line: String): PartyMessage? {
            if (line.isEmpty() || line.length > MAX_LINE_BYTES) return null
            val parts = line.split(' ')
            if (parts.size > MAX_FIELDS + 1 || !isName(parts[0])) return null
            val fields = ArrayList<Pair<String, String>>(parts.size - 1)
            for (i in 1 until parts.size) {
                val at = parts[i].indexOf('=')
                if (at <= 0) return null
                val name = parts[i].substring(0, at)
                if (!isName(name)) return null
                val value = unescape(parts[i].substring(at + 1)) ?: return null
                fields.add(name to value)
            }
            return PartyMessage(parts[0], fields)
        }

        private fun isName(text: String): Boolean =
            text.isNotEmpty() && text.length <= 16 && text.all { it in 'a'..'z' || it in '0'..'9' || it == '_' }

        private fun isPlain(c: Int): Boolean =
            c in 0x30..0x39 || c in 0x41..0x5A || c in 0x61..0x7A || c == 0x2D || c == 0x5F || c == 0x2E || c == 0x7E

        private fun escape(value: String, out: StringBuilder) {
            for (byte in value.encodeToByteArray()) {
                val c = byte.toInt() and 0xFF
                if (isPlain(c)) out.append(c.toChar()) else out.append('%').append(HEX[c shr 4]).append(HEX[c and 15])
            }
        }

        private fun unescape(text: String): String? {
            val bytes = ByteArray(text.length)
            var n = 0
            var i = 0
            while (i < text.length) {
                val c = text[i].code
                if (c == 0x25) {
                    if (i + 2 >= text.length) return null
                    val high = HEX.indexOf(text[i + 1])
                    val low = HEX.indexOf(text[i + 2])
                    if (high < 0 || low < 0) return null
                    bytes[n++] = (high * 16 + low).toByte()
                    i += 3
                } else {
                    if (!isPlain(c)) return null
                    bytes[n++] = c.toByte()
                    i++
                }
            }
            return try {
                bytes.decodeToString(0, n, throwOnInvalidSequence = true)
            } catch (_: CharacterCodingException) {
                null
            }
        }

        /** A plain decimal of at most 18 digits, with an optional minus sign. */
        fun parseLong(text: String): Long? {
            val negative = text.startsWith('-')
            val digits = if (negative) text.substring(1) else text
            if (digits.isEmpty() || digits.length > 18 || digits.any { it !in '0'..'9' }) return null
            var value = 0L
            for (c in digits) value = value * 10 + (c - '0')
            return if (negative) -value else value
        }
    }
}

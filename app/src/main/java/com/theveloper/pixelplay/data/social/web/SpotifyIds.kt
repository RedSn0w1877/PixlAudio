package com.theveloper.pixelplay.data.social.web

import java.math.BigInteger
import java.net.URLDecoder

/** Spotify ids and URIs as the web player's own endpoints want them. Pure. */
object SpotifyIds {
    private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val ID_LENGTH = 22
    private const val GID_LENGTH = 32
    private val BASE = BigInteger.valueOf(62)

    /** The 32-digit hex form (`gid`) of a 22-character base62 id; null when it isn't one. */
    fun gid(id: String): String? {
        if (id.length != ID_LENGTH) return null
        var value = BigInteger.ZERO
        for (c in id) {
            val digit = ALPHABET.indexOf(c)
            if (digit < 0) return null
            value = value.multiply(BASE).add(BigInteger.valueOf(digit.toLong()))
        }
        val hex = value.toString(16)
        return if (hex.length > GID_LENGTH) null else hex.padStart(GID_LENGTH, '0')
    }

    /** `spotify:track:<id>` → `<id>`; null for anything else (an episode, a local file, an ad). */
    fun trackId(uri: String?): String? =
        uri?.takeIf { it.startsWith(TRACK) }?.removePrefix(TRACK)?.takeIf { gid(it) != null }

    /** `spotify:user:<name>` → `<name>`, percent-escapes undone; null for anything else. */
    fun username(uri: String?): String? {
        val raw = uri?.takeIf { it.startsWith(USER) }?.removePrefix(USER)?.takeIf { it.isNotBlank() && ':' !in it } ?: return null
        // URLDecoder reads '+' as a space; in a URI it is a plus.
        return runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrDefault(raw).takeIf { it.isNotBlank() }
    }

    private const val TRACK = "spotify:track:"
    private const val USER = "spotify:user:"
}

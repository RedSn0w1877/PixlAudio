package com.theveloper.pixelplay.data.social.web

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The TOTP Spotify's web player sends with `GET open.spotify.com/api/token` (`totp`,
 * `totpServer`, `totpVer`). Community-documented (spotify-buddylist forks): the secret string
 * from the player bundle is turned into a key by XOR-ing each character with `(i % 33) + 9`,
 * writing the results as decimal numbers one after another, and taking that digit string's
 * UTF-8 bytes. Then plain RFC 6238: HMAC-SHA1, 30 s steps, 6 digits.
 *
 * Spotify rotates the secret (and its version) every few months; see [WebPlayerSecrets].
 */
object WebPlayerTotp {
    const val PERIOD_SECONDS = 30L
    const val DIGITS = 6

    fun keyFromSecret(secret: String): ByteArray {
        val digits = StringBuilder()
        secret.forEachIndexed { i, c -> digits.append(c.code xor ((i % 33) + 9)) }
        return digits.toString().toByteArray(Charsets.UTF_8)
    }

    fun code(key: ByteArray, timestampMs: Long, digits: Int = DIGITS): String {
        val counter = Math.floorDiv(timestampMs / 1000L, PERIOD_SECONDS)
        val message = ByteArray(8) { i -> (counter ushr (8 * (7 - i))).toByte() }
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key, "HmacSHA1")) }
        val hash = mac.doFinal(message)
        val offset = hash[hash.size - 1].toInt() and 0x0f
        val binary = ((hash[offset].toInt() and 0x7f) shl 24) or
            ((hash[offset + 1].toInt() and 0xff) shl 16) or
            ((hash[offset + 2].toInt() and 0xff) shl 8) or
            (hash[offset + 3].toInt() and 0xff)
        var mod = 1
        repeat(digits) { mod *= 10 }
        return (binary % mod).toString().padStart(digits, '0')
    }
}

/** One web-player secret and the `totpVer` it goes with. */
data class WebPlayerSecret(val version: Int, val secret: String) {
    companion object {
        /** The secret in Spotify's web player as of November 2026 (spotify-buddy-v2). */
        val BUNDLED = WebPlayerSecret(61, ",7/*F(\"rLJ2oxaKL^f+E1xvP@N")
    }
}

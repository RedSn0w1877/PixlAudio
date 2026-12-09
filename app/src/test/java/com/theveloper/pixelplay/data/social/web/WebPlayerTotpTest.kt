package com.theveloper.pixelplay.data.social.web

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class WebPlayerTotpTest {

    /** RFC 6238 appendix B, SHA-1, secret "12345678901234567890"; the 8-digit values cut to 6. */
    @Test
    fun `RFC 6238 SHA-1 vectors`() {
        val key = "12345678901234567890".toByteArray(Charsets.US_ASCII)
        assertThat(WebPlayerTotp.code(key, 59_000L, digits = 8)).isEqualTo("94287082")
        assertThat(WebPlayerTotp.code(key, 1_111_111_109_000L, digits = 8)).isEqualTo("07081804")
        assertThat(WebPlayerTotp.code(key, 1_234_567_890_000L, digits = 8)).isEqualTo("89005924")
        assertThat(WebPlayerTotp.code(key, 2_000_000_000_000L, digits = 8)).isEqualTo("69279037")
        assertThat(WebPlayerTotp.code(key, 59_000L)).isEqualTo("287082")
    }

    @Test
    fun `secret transform matches the community implementation`() {
        // ',' (44) ^ 9 = 37, '7' (55) ^ 10 = 61, '/' (47) ^ 11 = 36 -> "376136"...
        val key = WebPlayerTotp.keyFromSecret(",7/")
        assertThat(String(key, Charsets.UTF_8)).isEqualTo("376136")
    }

    @Test
    fun `the index wraps every 33 characters`() {
        val secret = "a".repeat(34)
        val digits = String(WebPlayerTotp.keyFromSecret(secret), Charsets.UTF_8)
        // char 0 and char 33 are both XOR-ed with 9: 'a' (97) ^ 9 = 104.
        assertThat(digits).startsWith("104")
        assertThat(digits).endsWith("104")
    }

    @Test
    fun `codes are six digits and change every 30 seconds`() {
        val key = WebPlayerTotp.keyFromSecret(WebPlayerSecret.BUNDLED.secret)
        val a = WebPlayerTotp.code(key, 1_765_300_000_000L)
        val b = WebPlayerTotp.code(key, 1_765_300_010_000L)
        val c = WebPlayerTotp.code(key, 1_765_300_040_000L)
        assertThat(a).matches("\\d{6}")
        assertThat(a).isEqualTo(b)
        assertThat(a).isNotEqualTo(c)
    }
}

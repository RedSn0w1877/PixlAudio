package com.theveloper.pixelplay.data.lossless

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TidalWebLoginTest {

    // The example of RFC 7636, appendix B.
    private val login = TidalWebLogin("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk", "0123456789abcdef", "nb")

    @Test
    fun `the page is Tidal's own, and what it is told gives nothing away`() {
        val page = login.pageUrl.toHttpUrl()
        assertTrue(page.isHttps)
        assertEquals("login.tidal.com", page.host)
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", page.queryParameter("code_challenge"))
        assertEquals("S256", page.queryParameter("code_challenge_method"))
        assertEquals(TidalWebLogin.REDIRECT, page.queryParameter("redirect_uri"))
        assertEquals("NB", page.queryParameter("lang"))
        assertFalse(login.verifier in login.pageUrl)
    }

    @Test
    fun `every sign-in has its own secret`() {
        val one = TidalWebLogin()
        val other = TidalWebLogin()
        assertNotEquals(one.verifier, other.verifier)
        assertNotEquals(one.uniqueKey, other.uniqueKey)
        // RFC 7636, 4.1.
        assertTrue(Regex("[A-Za-z0-9_-]{43,128}").matches(one.verifier), one.verifier)
    }

    @Test
    fun `only Tidal's own last address ends it`() {
        assertEquals("abc", (login.endOf("https://tidal.com/android/login/auth?code=abc&state=na&lang=en") as TidalWebLogin.End.Code).value)
        assertEquals(TidalWebLogin.End.Declined("access_denied"), login.endOf("https://tidal.com/android/login/auth?error=access_denied"))
        assertEquals(TidalWebLogin.End.Declined(""), login.endOf("https://tidal.com/android/login/auth"))
        for (other in listOf(
            login.pageUrl,
            "https://login.tidal.com/email?code=abc",
            "https://tidal.com/android/login/auth/more?code=abc",
            "https://tidal.com.example.net/android/login/auth?code=abc",
            "https://example.net/?next=https://tidal.com/android/login/auth?code=abc",
            "http://tidal.com/android/login/auth?code=abc",
            "about:blank",
        )) assertNull(login.endOf(other), other)
    }
}

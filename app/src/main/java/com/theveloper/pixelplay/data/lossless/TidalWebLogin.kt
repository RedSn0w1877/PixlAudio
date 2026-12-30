package com.theveloper.pixelplay.data.lossless

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * One sign-in on Tidal's own page (OAuth 2.0 with PKCE, RFC 7636). Tidal renews such a login for an app that holds no secret of
 * its own, and gives it the whole song. It does neither for one made with a code for a TV (seen on 24 December 2026).
 *
 * [verifier] stays on the phone until the code is swapped for the login, so a code somebody else gets to see is worth nothing.
 */
class TidalWebLogin internal constructor(
    internal val verifier: String,
    /** Tells this sign-in from others of the same account. */
    internal val uniqueKey: String,
    language: String,
) {
    constructor() : this(
        verifier = base64(random(32)),
        uniqueKey = random(8).joinToString("") { "%02x".format(it.toInt() and 0xff) },
        language = Locale.getDefault().language,
    )

    /** What the page ended with. */
    sealed interface End {
        class Code(val value: String) : End
        data class Declined(val detail: String) : End
    }

    /** Where the listener signs in. */
    val pageUrl: String = PAGE.toHttpUrl().newBuilder()
        .addQueryParameter("response_type", "code")
        .addQueryParameter("redirect_uri", REDIRECT)
        .addQueryParameter("client_id", CLIENT_ID)
        .addQueryParameter("lang", language.uppercase(Locale.ROOT))
        .addQueryParameter("appMode", "android")
        .addQueryParameter("client_unique_key", uniqueKey)
        .addQueryParameter("code_challenge", base64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))))
        .addQueryParameter("code_challenge_method", "S256")
        .addQueryParameter("restrict_signup", "true")
        .build().toString()

    /** What the sign-in ended with when the page wants to go to [url]; null while the listener is still busy there. */
    fun endOf(url: String): End? {
        val target = url.toHttpUrlOrNull() ?: return null
        if (target.newBuilder().query(null).fragment(null).build().toString() != REDIRECT) return null
        val code = target.queryParameter("code")
        return if (code.isNullOrBlank()) End.Declined(target.queryParameter("error").orEmpty()) else End.Code(code)
    }

    companion object {
        /** Known to everybody who opens Tidal's sign-in page on a phone; no secret goes with it. */
        internal const val CLIENT_ID = "6BDSRdpK9hqEBTgU"
        internal const val REDIRECT = "https://tidal.com/android/login/auth"
        private const val PAGE = "https://login.tidal.com/authorize"

        private fun random(bytes: Int) = ByteArray(bytes).also(SecureRandom()::nextBytes)
        private fun base64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}

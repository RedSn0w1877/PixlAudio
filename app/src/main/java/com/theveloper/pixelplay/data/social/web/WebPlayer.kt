package com.theveloper.pixelplay.data.social.web

import java.util.Base64

/** Who Spotify's web player says it is, and the state its page carries. Pure. */
object WebPlayer {
    const val ORIGIN = "https://open.spotify.com"
    const val PAGE_URL = "$ORIGIN/"
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36"

    /** The web player of 22 December 2026; replaced by the live one as soon as its page is read. */
    const val BUNDLED_CLIENT_VERSION = "1.3.16.1942.g3918cbfbd49a"

    val BROWSER_HEADERS: Map<String, String> = mapOf(
        "User-Agent" to USER_AGENT,
        "Accept" to "application/json",
        "Origin" to ORIGIN,
        "Referer" to PAGE_URL,
        "app-platform" to "WebPlayer",
    )

    private val CONFIG = Regex("""<script[^>]*id="appServerConfig"[^>]*>([^<]+)<""")
    private val VERSION = Regex("""^\d+(\.[0-9A-Za-z]+)+$""")

    /** `clientVersion` from the page's `appServerConfig` (base64 JSON); null when it isn't there. */
    fun clientVersion(html: String): String? {
        val encoded = CONFIG.find(html)?.groupValues?.get(1)?.trim() ?: return null
        val json = runCatching { String(Base64.getDecoder().decode(encoded), Charsets.UTF_8) }.getOrNull() ?: return null
        return objectOf(json)?.text("clientVersion")?.takeIf { VERSION.matches(it) }
    }

    /** The value of [name] in a `Cookie` header, skipping empty ones and [ignored] values. */
    fun cookieValue(header: String?, name: String, ignored: Set<String> = emptySet()): String? =
        header?.split(';')
            ?.map { it.trim() }
            ?.filter { it.startsWith("$name=") }
            ?.map { it.removePrefix("$name=").trim().trim('"') }
            ?.firstOrNull { it.isNotBlank() && it !in ignored }
}

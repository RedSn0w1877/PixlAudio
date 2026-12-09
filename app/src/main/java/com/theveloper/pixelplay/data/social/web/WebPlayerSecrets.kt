package com.theveloper.pixelplay.data.social.web

/**
 * Finds the TOTP secrets in Spotify's web-player JavaScript. The bundle carries them as an array
 * of `{secret:"…",version:NN}` objects (the variable name changes with every build, the shape
 * has not); the highest version is the one in use.
 *
 * Pure text parsing, so a new bundle is picked up automatically when Spotify rotates the
 * secret. A manual override (diagnostics) and [WebPlayerSecret.BUNDLED] cover a bundle this
 * can't read.
 */
object WebPlayerSecrets {
    private val ENTRY = Regex("""\{\s*secret\s*:\s*(["'`])((?:\\.|(?!\1).)*?)\1\s*,\s*version\s*:\s*(\d+)\s*\}""")
    private val SCRIPT_SRC = Regex("""<script[^>]+src="([^"]+\.js)"""")

    /** Every `{secret, version}` found in [javascript], newest first. */
    fun parse(javascript: String): List<WebPlayerSecret> =
        ENTRY.findAll(javascript)
            .mapNotNull { m ->
                val version = m.groupValues[3].toIntOrNull() ?: return@mapNotNull null
                WebPlayerSecret(version, unescapeJs(m.groupValues[2])).takeIf { it.secret.isNotEmpty() }
            }
            .distinctBy { it.version }
            .sortedByDescending { it.version }
            .toList()

    /** The web player's script URLs worth searching (its own bundles first). */
    fun scriptUrls(html: String, baseUrl: String = "https://open.spotify.com"): List<String> =
        SCRIPT_SRC.findAll(html)
            .map { it.groupValues[1] }
            .map { src -> if (src.startsWith("//")) "https:$src" else if (src.startsWith("/")) baseUrl + src else src }
            .filter { it.startsWith("https://") }
            .distinct()
            .sortedByDescending { it.contains("web-player") }
            .toList()

    internal fun unescapeJs(value: String): String {
        if ('\\' !in value) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                val n = value[i + 1]
                when (n) {
                    'n' -> out.append('\n')
                    't' -> out.append('\t')
                    'u' -> if (i + 5 < value.length) {
                        value.substring(i + 2, i + 6).toIntOrNull(16)?.let { out.append(it.toChar()) }
                        i += 6
                        continue
                    }
                    'x' -> if (i + 3 < value.length) {
                        value.substring(i + 2, i + 4).toIntOrNull(16)?.let { out.append(it.toChar()) }
                        i += 4
                        continue
                    }
                    else -> out.append(n)
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}

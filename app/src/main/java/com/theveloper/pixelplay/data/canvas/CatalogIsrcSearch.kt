package com.theveloper.pixelplay.data.canvas

import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/**
 * The ISRC of a song that has none in the library (a track imported from an album page, a
 * YouTube Music pick, a local file without the tag), found by a strict catalog search on its
 * title, artist and length:
 *
 * `GET /v1/catalog/us/search?term=<artist> <title>&types=songs&limit=10` (same host, token and
 * Origin as [CatalogCanvasSource]; checked live on 2026-12-04, each song carries `attributes.isrc`).
 *
 * Strict means: the normalized titles are equal (featured credits and "remastered" tags aside, so
 * a live / remix / instrumental take never stands in for the studio one), the song's main artist
 * is one of the candidate's artists, and the lengths agree within [DURATION_TOLERANCE_MS] when
 * both are known. Nothing about the listener is sent; the term is the song's own title and artist.
 */
class CatalogIsrcSearch(
    private val http: CanvasHttp,
    private val tokens: CatalogTokenProvider,
    private val storefront: String = CatalogCanvasSource.DEFAULT_STOREFRONT,
) {
    sealed interface Result {
        data class Found(val isrc: String) : Result

        /** The catalog answered, nothing matched strictly. [candidates]: how many songs it offered. */
        data class NoMatch(val candidates: Int) : Result

        data class Failed(val message: String) : Result
    }

    /** One catalog song from a search reply. */
    data class Candidate(val title: String, val artist: String, val durationMs: Long, val isrc: String)

    suspend fun find(title: String, artist: String, durationMs: Long): Result {
        val term = searchTerm(title, artist) ?: return Result.NoMatch(0)
        val first = tokens.token() ?: return noToken()
        val answer = ask(first, term)
        if (answer != UNAUTHORIZED) return answer.toResult(title, artist, durationMs)
        tokens.invalidate(first)
        val fresh = tokens.token(preferWeb = true) ?: return noToken()
        val retry = ask(fresh, term)
        if (retry == UNAUTHORIZED) {
            tokens.invalidate(fresh)
            return Result.Failed(CatalogCanvasSource.TOKEN_PREFIX + "refused twice")
        }
        return retry.toResult(title, artist, durationMs)
    }

    private fun noToken() = Result.Failed(CatalogCanvasSource.TOKEN_PREFIX + (tokens.lastFailure ?: "none"))

    /** A reply: the parsed candidates, a failure, or [UNAUTHORIZED]. */
    private suspend fun ask(token: CatalogToken, term: String): Any {
        val headers = buildMap {
            put("Authorization", "Bearer ${token.value}")
            put("Accept", "application/json")
            if (token.kind == CatalogToken.Kind.WEB) put("Origin", CatalogTokenProvider.WEB_PLAYER_ORIGIN)
        }
        val response = try {
            http.get(searchUrl(token.kind, storefront, term), headers)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            return Result.Failed("search: " + t.javaClass.simpleName)
        }
        return when (response.code) {
            in 200..299 -> parseCandidates(response.body) ?: Result.Failed("search: unreadable reply")
            401, 403 -> UNAUTHORIZED
            404 -> emptyList<Candidate>()
            else -> Result.Failed("search: HTTP ${response.code}")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun Any.toResult(title: String, artist: String, durationMs: Long): Result = when (this) {
        is Result -> this
        is List<*> -> {
            val candidates = this as List<Candidate>
            bestMatch(title, artist, durationMs, candidates)?.let { Result.Found(it.isrc) }
                ?: Result.NoMatch(candidates.size)
        }
        else -> Result.Failed("search: unexpected")
    }

    companion object {
        /** Lengths must agree this closely (ms) when both are known: a radio edit or a remaster differs more. */
        const val DURATION_TOLERANCE_MS = 3_000L

        private const val LIMIT = 10
        private const val MAX_TERM_CHARS = 120
        private val UNAUTHORIZED = Any()
        private val json = Json { ignoreUnknownKeys = true }

        private val ISRC = Regex("^[A-Z0-9]{12}$")
        private val DIACRITICS = Regex("\\p{Mn}+")
        private val BRACKETED = Regex("""\s*[(\[]([^)\]]*)[)\]]""")
        private val FEATURING_TAIL = Regex("""\s+(feat\.|ft\.|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
        private val DASH_TAIL = Regex("""\s+-\s+(.*)$""")
        private val NOT_WORD = Regex("""[^\p{L}\p{Nd}]+""")
        private val ARTIST_SPLIT = Regex("""\s*(?:,|;|/|&|\+|\bx\b|\bfeat\.|\bft\.|\bfeaturing\b)\s*""", RegexOption.IGNORE_CASE)
        private val UNKNOWN_ARTISTS = setOf("unknown artist", "<unknown>", "various artists", "")

        /** Bracketed or dashed tags that don't change which recording it is. */
        private fun isNeutralTag(tag: String): Boolean {
            val t = tag.lowercase(Locale.ROOT)
            return t.startsWith("feat") || t.startsWith("ft.") || t.startsWith("ft ") || t.startsWith("with ") ||
                t.contains("remaster") || t == "explicit" || t == "clean" || t.contains("bonus track") ||
                t == "single version" || t == "album version" || t == "original mix"
        }

        fun searchUrl(kind: CatalogToken.Kind, storefront: String, term: String): String {
            val host = if (kind == CatalogToken.Kind.WEB) CatalogCanvasSource.WEB_HOST else CatalogCanvasSource.OFFICIAL_HOST
            val encoded = URLEncoder.encode(term, Charsets.UTF_8.name()).replace("+", "%20")
            return "$host/v1/catalog/$storefront/search?term=$encoded&types=songs&limit=$LIMIT"
        }

        /** "<main artist> <title>" without tags, or null when the song can't be searched for. */
        fun searchTerm(title: String, artist: String): String? {
            val main = mainArtist(artist) ?: return null
            val cleanTitle = stripTags(title).trim().ifEmpty { return null }
            return "$main $cleanTitle".take(MAX_TERM_CHARS)
        }

        /** The first credited artist, or null for an unknown one. */
        fun mainArtist(artist: String): String? =
            splitArtists(artist).firstOrNull()?.takeIf { normalize(it) !in UNKNOWN_ARTISTS }

        internal fun splitArtists(artist: String): List<String> =
            artist.split(ARTIST_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }

        /** The title without featured credits and remaster tags; other tags (live, remix...) stay. */
        internal fun stripTags(title: String): String {
            var t = BRACKETED.replace(title) { m -> if (isNeutralTag(m.groupValues[1].trim())) "" else m.value }
            DASH_TAIL.find(t)?.let { m -> if (isNeutralTag(m.groupValues[1].trim())) t = t.removeRange(m.range) }
            t = FEATURING_TAIL.replace(t, "")
            return t.trim()
        }

        /** Lower case, no accents, words separated by one space, "&" read as "and". */
        fun normalize(text: String): String {
            val decomposed = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            return DIACRITICS.replace(decomposed, "")
                .replace("&", " and ")
                .replace(NOT_WORD, " ")
                .trim()
        }

        fun normalizedTitle(title: String): String = normalize(stripTags(title))

        /** Every candidate in a search reply that has an ISRC; null when the reply can't be read. */
        fun parseCandidates(body: String): List<Candidate>? {
            val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
            val results = root["results"] as? JsonObject ?: return emptyList()
            val data = (results["songs"] as? JsonObject)?.get("data") as? JsonArray ?: return emptyList()
            return data.mapNotNull { item ->
                val attributes = (item as? JsonObject)?.get("attributes") as? JsonObject ?: return@mapNotNull null
                val isrc = attributes.str("isrc")?.uppercase(Locale.ROOT)?.takeIf { ISRC.matches(it) } ?: return@mapNotNull null
                Candidate(
                    title = attributes.str("name") ?: return@mapNotNull null,
                    artist = attributes.str("artistName").orEmpty(),
                    durationMs = (attributes["durationInMillis"] as? JsonPrimitive)?.longOrNull ?: 0L,
                    isrc = isrc,
                )
            }
        }

        /** The strict match among [candidates] (the closest in length if several), or null. */
        fun bestMatch(title: String, artist: String, durationMs: Long, candidates: List<Candidate>): Candidate? {
            val wantTitle = normalizedTitle(title).ifEmpty { return null }
            val wantArtist = mainArtist(artist)?.let(::normalize)?.ifEmpty { null } ?: return null
            return candidates
                .filter { c ->
                    normalizedTitle(c.title) == wantTitle &&
                        artistMatches(wantArtist, c.artist) &&
                        (durationMs <= 0L || c.durationMs <= 0L || abs(c.durationMs - durationMs) <= DURATION_TOLERANCE_MS)
                }
                .minByOrNull { c -> if (durationMs > 0L && c.durationMs > 0L) abs(c.durationMs - durationMs) else Long.MAX_VALUE / 2 }
        }

        /** The song's main artist is one of the candidate's credited artists (whole names, not parts of words). */
        internal fun artistMatches(wantNormalized: String, candidateArtist: String): Boolean {
            if (splitArtists(candidateArtist).any { normalize(it) == wantNormalized }) return true
            val whole = " ${normalize(candidateArtist)} "
            return whole.contains(" $wantNormalized ")
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}

package com.theveloper.pixelplay.data.canvas

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Source A: the Apple Music catalog's album motion art (`editorialVideo`), found by ISRC.
 *
 * One request per ISRC, checked against a live reply on 2026-12-03 (fixtures under
 * `src/test/resources/canvas/`):
 *
 * `GET /v1/catalog/us/songs?filter[isrc]=…&include=albums&extend[albums]=editorialVideo`
 *
 * - `data[]` = every catalog song with that ISRC (the original album, singles, label compilations);
 *   an unknown ISRC gives `data: []`.
 * - `data[].relationships.albums.data[].attributes.editorialVideo` = the album's motion art, keyed
 *   `motionDetailTall` / `motionTallVideo3x4` (3:4) and `motionDetailSquare` / `motionSquareVideo1x1`
 *   (1:1), each `{ video: <HLS master .m3u8>, previewFrame: { url, width, height, bgColor, … } }`.
 *   Only albums that have motion art carry the key.
 * - The web token is only accepted with `Origin: https://music.apple.com` (401 without it).
 *
 * Album choice: a non-compilation album first (the artist's own release), then the order given.
 * Within it, tall before square, as the brief asks. Video URLs must be https on an Apple host.
 *
 * The storefront is fixed to `us`: nothing about the listener (not even their country) is sent.
 */
class CatalogCanvasSource(
    private val http: CanvasHttp,
    private val tokens: CatalogTokenProvider,
    private val storefront: String = DEFAULT_STOREFRONT,
) : CanvasSource {

    override val id: String = ID

    override suspend fun lookup(isrc: String): CanvasLookup {
        val first = tokens.token() ?: return noToken()
        val firstResult = lookupWith(isrc, first)
        // The official host may leave motion art out; ask the web host before calling it "none".
        if (first.kind == CatalogToken.Kind.CONFIGURED &&
            (firstResult == UNAUTHORIZED || firstResult == NOT_FOUND_NO_MOTION)
        ) {
            if (firstResult == UNAUTHORIZED) tokens.invalidate(first)
            val web = tokens.token(preferWeb = true) ?: return noToken()
            return retryOnce(isrc, web)
        }
        if (firstResult == UNAUTHORIZED) {
            tokens.invalidate(first)
            val fresh = tokens.token(preferWeb = true) ?: return noToken()
            return retryOnce(isrc, fresh)
        }
        return firstResult
    }

    private suspend fun retryOnce(isrc: String, token: CatalogToken): CanvasLookup {
        val result = lookupWith(isrc, token)
        if (result == UNAUTHORIZED) {
            tokens.invalidate(token)
            return CanvasLookup.Failed(TOKEN_PREFIX + "refused twice")
        }
        return result
    }

    private fun noToken() = CanvasLookup.Failed(TOKEN_PREFIX + (tokens.lastFailure ?: "none"))

    private suspend fun lookupWith(isrc: String, token: CatalogToken): CanvasLookup {
        val url = songsByIsrcUrl(token.kind, storefront, isrc)
        val headers = buildMap {
            put("Authorization", "Bearer ${token.value}")
            put("Accept", "application/json")
            if (token.kind == CatalogToken.Kind.WEB) put("Origin", CatalogTokenProvider.WEB_PLAYER_ORIGIN)
        }
        val response = try {
            http.get(url, headers)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            return CanvasLookup.Failed(t.javaClass.simpleName)
        }
        return when (response.code) {
            in 200..299 -> parseSongsResponse(response.body)
            401, 403 -> UNAUTHORIZED
            404 -> CanvasLookup.NotFound(CanvasLookup.Reason.NO_MATCH)
            else -> CanvasLookup.Failed("HTTP ${response.code}")
        }
    }

    companion object {
        const val ID = "catalog"
        const val DEFAULT_STOREFRONT = "us"

        /** Failures about the token start with this, so Developer mode can name the step. */
        const val TOKEN_PREFIX = "token: "
        internal const val WEB_HOST = "https://amp-api.music.apple.com"
        internal const val OFFICIAL_HOST = "https://api.music.apple.com"

        /** Sentinels compared by identity in [lookup]. */
        private val UNAUTHORIZED = CanvasLookup.Failed("unauthorized")
        private val NOT_FOUND_NO_MOTION = CanvasLookup.NotFound(CanvasLookup.Reason.NO_MOTION_ART)

        private val TALL_KEYS = listOf("motionDetailTall", "motionTallVideo3x4")
        private val SQUARE_KEYS = listOf("motionDetailSquare", "motionSquareVideo1x1")
        private val ISRC_SAFE = Regex("^[A-Z0-9]{12}$")
        private val json = Json { ignoreUnknownKeys = true }

        fun songsByIsrcUrl(kind: CatalogToken.Kind, storefront: String, isrc: String): String {
            val host = if (kind == CatalogToken.Kind.WEB) WEB_HOST else OFFICIAL_HOST
            return "$host/v1/catalog/$storefront/songs?filter%5Bisrc%5D=$isrc" +
                "&include=albums&extend%5Balbums%5D=editorialVideo"
        }

        fun isValidIsrc(isrc: String): Boolean = ISRC_SAFE.matches(isrc)

        /** Turns a `songs?filter[isrc]` reply into a lookup result. Pure; tested on recorded replies. */
        fun parseSongsResponse(body: String): CanvasLookup {
            val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return CanvasLookup.Failed("unreadable reply")
            val songs = root["data"] as? JsonArray ?: return CanvasLookup.Failed("no data")
            if (songs.isEmpty()) return CanvasLookup.NotFound(CanvasLookup.Reason.NO_MATCH)

            val albums = ArrayList<JsonObject>()
            for (song in songs) {
                val related = (song as? JsonObject)?.obj("relationships")?.obj("albums")?.get("data") as? JsonArray ?: continue
                related.forEach { (it as? JsonObject)?.let(albums::add) }
            }
            val ranked = albums.sortedBy { album ->
                if (album.obj("attributes")?.bool("isCompilation") == true) 1 else 0
            }
            for (album in ranked) {
                val video = album.obj("attributes")?.obj("editorialVideo") ?: continue
                pickVideo(video)?.let { return CanvasLookup.Found(it) }
            }
            return NOT_FOUND_NO_MOTION
        }

        private fun pickVideo(editorialVideo: JsonObject): AnimatedCover? {
            for (key in TALL_KEYS) entry(editorialVideo, key, CanvasShape.TALL)?.let { return it }
            for (key in SQUARE_KEYS) entry(editorialVideo, key, CanvasShape.SQUARE)?.let { return it }
            // Keys change over the years: anything else with a video, its shape from its name.
            for ((key, _) in editorialVideo) {
                val shape = if (key.contains("Tall", ignoreCase = true)) CanvasShape.TALL else CanvasShape.SQUARE
                if (key.contains("Artist", ignoreCase = true)) continue
                entry(editorialVideo, key, shape)?.let { return it }
            }
            return null
        }

        private fun entry(editorialVideo: JsonObject, key: String, shape: CanvasShape): AnimatedCover? {
            val item = editorialVideo.obj(key) ?: return null
            val video = item.str("video")?.takeIf(::isAllowedMediaUrl) ?: return null
            val frame = item.obj("previewFrame")
            return AnimatedCover(
                sourceId = ID,
                videoUrl = video,
                shape = shape,
                previewFrameUrl = frame?.str("url")?.takeIf(::isAllowedMediaUrl),
                backgroundHex = frame?.str("bgColor")?.takeIf { it.length == 6 && it.all(Char::isLetterOrDigit) },
            )
        }

        /** Only https URLs on Apple's media hosts are ever handed to a player or image loader. */
        fun isAllowedMediaUrl(url: String): Boolean {
            if (!url.startsWith("https://")) return false
            val host = url.removePrefix("https://").substringBefore('/').substringBefore(':').lowercase()
            return host.endsWith(".apple.com") || host.endsWith(".mzstatic.com")
        }

        private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    }
}

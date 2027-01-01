package com.theveloper.pixelplay.data.artist

import com.theveloper.pixelplay.data.canvas.CatalogCanvasSource
import com.theveloper.pixelplay.data.canvas.CatalogClient
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** The questions about artists the online catalogue is asked. All of them without anything about the listener. */
internal object ArtistQuestions {
    private const val STORE = CatalogClient.ROOT + CatalogCanvasSource.DEFAULT_STOREFRONT

    /** More songs on one page are refused. */
    const val SONGS_A_PAGE = 20

    fun page(id: String) = "$STORE/artists/$id?extend=editorialArtwork,artistBio,origin" +
        "&views=top-songs,latest-release,full-albums,singles,similar-artists&include%5Bsongs%5D=artists"

    private const val NAMES_ONLY = "&include=artists&fields%5Bartists%5D=name&fields%5Bsongs%5D=name,albumName,isrc,durationInMillis"

    fun songs(id: String, offset: Int) = "$STORE/artists/$id/songs?limit=$SONGS_A_PAGE&offset=$offset" +
        "$NAMES_ONLY,artistName,releaseDate,artwork,trackNumber,discNumber"

    fun album(id: String) = "$STORE/albums/$id?include=tracks"

    fun byIsrc(isrcs: List<String>) = "$STORE/songs?filter%5Bisrc%5D=${isrcs.joinToString(",")}$NAMES_ONLY"

    fun bySong(artist: String, title: String): String {
        val words = URLEncoder.encode("$artist $title".take(120), "UTF-8").replace("+", "%20")
        return "$STORE/search?types=songs&limit=10&include%5Bsongs%5D=artists&term=$words"
    }

    private val Id = Regex("\\d{1,20}")
    fun isId(id: String?): Boolean = id != null && Id.matches(id)
}

/** A song of the catalogue and who is credited on it, by id: what tells artists of the same name apart. */
internal class SongCredit(val title: String, val isrc: String?, val durationMs: Long, val artists: List<OnlineArtistRef>)

/** What the catalogue answers, read into [OnlineArtist] and the like. Pure: an answer that looks different gives null, never an error. */
internal object ArtistAnswers {
    private val json = Json { ignoreUnknownKeys = true }
    private val Isrc = Regex("[A-Z0-9]{12}")
    private val KindAtTheEnd = Regex("""\s+-\s+(Single|EP)$""")

    /** @param today `2027-01-01`: what comes out later cannot be played yet. */
    fun artist(body: String, today: String): OnlineArtist? {
        val data = root(body)?.list("data")?.firstOrNull() ?: return null
        val about = data.obj("attributes") ?: return null
        val views = data.obj("views")
        fun view(name: String) = views?.obj(name)?.list("data").orEmpty()
        val albums = view("full-albums").mapNotNull(::release).filter { it.isOut(today) }.distinctBy { it.title.lowercase() to it.tracks }
        return OnlineArtist(
            id = data.text("id") ?: return null,
            name = about.text("name") ?: return null,
            picture = picture(about.obj("artwork"), 1200),
            genre = about.strings("genreNames").firstOrNull { it != "Music" }.orEmpty(),
            from = about.text("origin").orEmpty().substringBefore(',').trim(),
            about = OtherServices.cleaned(about.text("artistBio").orEmpty()),
            lettering = lettering(about.obj("editorialArtwork")?.obj("musicContentColorLogoTrimmed")),
            latest = view("latest-release").mapNotNull(::release).firstOrNull { it.isOut(today) },
            topSongs = view("top-songs").mapNotNull(::track).filter { it.isOut(today) },
            albums = albums,
            singles = view("singles").mapNotNull(::release).filter { it.isOut(today) }.distinctBy { it.id },
            similar = view("similar-artists").mapNotNull(::ref).distinctBy { it.id },
        )
    }

    /** One page of everything an artist is on, and whether there are more. */
    class Songs(val tracks: List<OnlineTrack>, val hasMore: Boolean)

    fun songs(body: String, today: String): Songs? {
        val root = root(body) ?: return null
        val data = root["data"] as? JsonArray ?: return null
        return Songs(data.mapNotNull { (it as? JsonObject)?.let(::track) }.filter { it.isOut(today) }, root.text("next") != null)
    }

    fun album(body: String, today: String): Pair<OnlineRelease, List<OnlineTrack>>? {
        val data = root(body)?.list("data")?.firstOrNull() ?: return null
        val release = release(data) ?: return null
        val tracks = data.obj("relationships")?.obj("tracks")?.list("data").orEmpty().mapNotNull(::track).filter { it.isOut(today) }
        return release to tracks
    }

    /** From a question by ISRC or from a search for a song. */
    fun credits(body: String): List<SongCredit>? {
        val root = root(body) ?: return null
        val songs = root.obj("results")?.let { it.obj("songs")?.list("data").orEmpty() } ?: root.list("data")
        return songs.mapNotNull { song ->
            val about = song.obj("attributes") ?: return@mapNotNull null
            SongCredit(
                title = about.text("name") ?: return@mapNotNull null,
                isrc = isrc(about),
                durationMs = about.number("durationInMillis") ?: 0L,
                artists = credited(song),
            )
        }
    }

    private fun track(song: JsonObject): OnlineTrack? {
        val about = song.obj("attributes") ?: return null
        val title = about.text("name") ?: return null
        val album = about.text("albumName").orEmpty()
        if (song.text("type") == "music-videos" || OtherServices.names(title) || OtherServices.names(album)) return null
        return OnlineTrack(
            id = song.text("id") ?: return null,
            title = title,
            artist = about.text("artistName") ?: return null,
            artists = credited(song).map { it.name },
            album = album.replace(KindAtTheEnd, ""),
            date = about.text("releaseDate").orEmpty(),
            durationMs = about.number("durationInMillis") ?: 0L,
            isrc = isrc(about),
            cover = picture(about.obj("artwork"), COVER_PX),
            number = about.number("trackNumber")?.toInt() ?: 0,
            disc = about.number("discNumber")?.toInt() ?: 1,
        )
    }

    private fun release(album: JsonObject): OnlineRelease? {
        val about = album.obj("attributes") ?: return null
        val name = about.text("name") ?: return null
        if (OtherServices.names(name.replace(KindAtTheEnd, ""))) return null
        return OnlineRelease(
            id = album.text("id") ?: return null,
            title = name.replace(KindAtTheEnd, ""),
            artist = about.text("artistName").orEmpty(),
            date = about.text("releaseDate").orEmpty(),
            cover = picture(about.obj("artwork"), COVER_PX),
            tracks = about.number("trackCount")?.toInt() ?: 0,
            kind = when {
                name.endsWith("- EP") -> ReleaseKind.EP
                name.endsWith("- Single") || (about["isSingle"] as? JsonPrimitive)?.booleanOrNull == true -> ReleaseKind.SINGLE
                else -> ReleaseKind.ALBUM
            },
        )
    }

    private fun ref(artist: JsonObject): OnlineArtistRef? {
        val about = artist.obj("attributes") ?: return null
        return OnlineArtistRef(artist.text("id") ?: return null, about.text("name") ?: return null, picture(about.obj("artwork"), 300))
    }

    private fun credited(song: JsonObject): List<OnlineArtistRef> =
        song.obj("relationships")?.obj("artists")?.list("data").orEmpty().mapNotNull(::ref)

    private fun isrc(about: JsonObject): String? = about.text("isrc")?.uppercase()?.takeIf(Isrc::matches)

    private fun OnlineTrack.isOut(today: String) = date.isEmpty() || date.take(10) <= today
    private fun OnlineRelease.isOut(today: String) = date.isEmpty() || date.take(10) <= today

    private const val COVER_PX = 600

    /** The address of a picture in one size. Only https addresses of the catalogue's own hosts are ever loaded. */
    private fun picture(artwork: JsonObject?, px: Int): String? {
        val width = artwork?.number("width")?.toInt() ?: return null
        val side = minOf(px, if (width > 0) width else px)
        return artwork.text("url")?.sized(side, side, "jpg")
    }

    private fun lettering(artwork: JsonObject?): OnlinePicture? {
        val width = artwork?.number("width")?.toInt()?.takeIf { it > 0 } ?: return null
        val height = artwork.number("height")?.toInt()?.takeIf { it > 0 } ?: return null
        val wide = minOf(LETTERING_PX, width)
        val high = (wide.toLong() * height / width).toInt().coerceAtLeast(1)
        // Only as a PNG is there nothing between the letters.
        return OnlinePicture(artwork.text("url")?.sized(wide, high, "png") ?: return null, wide, high)
    }

    const val LETTERING_PX = 1200

    private fun String.sized(width: Int, height: Int, format: String): String? =
        replace("{w}", "$width").replace("{h}", "$height").replace("{c}", "bb").replace("{f}", format)
            .let { if (format == "png") it.replace(Regex("\\.(jpg|webp)$"), ".png") else it }
            .takeIf { CatalogCanvasSource.isAllowedMediaUrl(it) && '{' !in it }

    private fun root(body: String): JsonObject? = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.list(key: String): List<JsonObject> = (this[key] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
    private fun JsonObject.strings(key: String): List<String> = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
    private fun JsonObject.number(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
}

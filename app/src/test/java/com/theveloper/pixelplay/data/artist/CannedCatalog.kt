package com.theveloper.pixelplay.data.artist

import com.theveloper.pixelplay.data.canvas.CanvasFixtures
import com.theveloper.pixelplay.data.canvas.CanvasHttp
import com.theveloper.pixelplay.data.canvas.CanvasTokenStore
import com.theveloper.pixelplay.data.canvas.CatalogClient
import com.theveloper.pixelplay.data.canvas.CatalogTokenProvider
import com.theveloper.pixelplay.data.canvas.MemoryTokenStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay

/**
 * An online catalogue made of a few invented artists, in the shape of the real answers. Two of them are called
 * Mira Vale: 11 sings, 22 is a band.
 */
internal class CannedCatalog(folder: File, var nowMs: Long = CanvasFixtures.NOW_SEC * 1000) {
    val asked = ArrayList<String>()
    val fetched = ArrayList<String>()
    var isOffline = false

    /** So long each answer takes, in real time. */
    var slowMs = 0L

    /** By the part of the question it has to contain. The last one that fits answers. */
    private val answers = LinkedHashMap<String, String>()
    val files = HashMap<String, ByteArray>()

    fun answer(question: String, body: String) {
        answers[question] = body
    }

    private val http = object : CanvasHttp {
        override suspend fun get(url: String, headers: Map<String, String>): CanvasHttp.Response {
            synchronized(asked) { asked += url }
            if (slowMs > 0) delay(slowMs)
            if (isOffline) throw IOException("offline")
            val body = answers.entries.lastOrNull { it.key in url }?.value
            return if (body == null) CanvasHttp.Response(404, "{}") else CanvasHttp.Response(200, body)
        }
    }
    private val tokens = CatalogTokenProvider(http, MemoryTokenStore(CanvasTokenStore.Stored("canned", Long.MAX_VALUE / 2)), configuredToken = "")

    /** Pictures are their own pixels: the first letters of the bytes say which. */
    private val pictures = object : PictureWork {
        override fun read(bytes: ByteArray): Pixels? = picturesByName[bytes.toString(Charsets.UTF_8)]
        override fun png(pixels: IntArray, width: Int, height: Int) = "png $width x $height".toByteArray()
    }
    val picturesByName = HashMap<String, Pixels>()

    val store = ArtistStore(folder)

    fun pages() = ArtistPages(
        catalog = CatalogClient(http, tokens),
        files = { url, _ ->
            fetched += url
            if (isOffline) null else files[url]
        },
        pictures = pictures,
        store = store,
        io = Dispatchers.Unconfined,
        nowMs = { nowMs },
    )

    companion object {
        /** For an artist of the library: its songs tell who it is. */
        suspend fun ArtistPages.idOf(artist: KnownArtist): String? = idOf(artist.name) { artist.songs }

        fun song(id: String, title: String, by: List<Pair<String, String>>, isrc: String? = null, album: String = "Album", date: String = "2020-01-01", ms: Long = 200_000, number: Int = 1) = """
            {"id":"$id","type":"songs","attributes":{"name":"$title","albumName":"$album","artistName":"${by.joinToString(" & ") { it.second }}",
            ${if (isrc == null) "" else "\"isrc\":\"$isrc\","}"durationInMillis":$ms,"releaseDate":"$date","trackNumber":$number,"discNumber":1,
            "artwork":{"url":"https://a.mzstatic.com/$id/{w}x{h}{c}.{f}","width":3000,"height":3000}},
            "relationships":{"artists":{"data":[${by.joinToString(",") { """{"id":"${it.first}","type":"artists","attributes":{"name":"${it.second}"}}""" }}]}}}"""

        fun album(id: String, name: String, date: String, tracks: Int = 10) =
            """{"id":"$id","type":"albums","attributes":{"name":"$name","artistName":"Mira Vale","releaseDate":"$date","trackCount":$tracks,"artwork":{"url":"https://a.mzstatic.com/$id/{w}x{h}bb.jpg","width":3000,"height":3000}}}"""

        fun data(vararg rows: String, next: String? = null) = """{"data":[${rows.joinToString(",")}]${if (next == null) "" else ",\"next\":\"$next\""}}"""
        fun found(vararg songs: String) = """{"results":{"songs":{"data":[${songs.joinToString(",")}]}}}"""

        /** @param lettering width and height. */
        fun artist(
            id: String, name: String, lettering: Pair<Int, Int>? = null, bio: String = "", songs: List<String> = emptyList(),
            albums: List<String> = emptyList(), singles: List<String> = emptyList(), latest: String? = null, similar: List<Pair<String, String>> = emptyList(),
        ) = """
            {"data":[{"id":"$id","type":"artists","attributes":{"name":"$name","genreNames":["Pop","Music"],"origin":"Lund, Sweden","artistBio":"${bio.replace("\"", "\\\"")}",
            "artwork":{"url":"https://a.mzstatic.com/$id/{w}x{h}{c}.{f}","width":2000,"height":2000}
            ${if (lettering == null) "" else ""","editorialArtwork":{"musicContentColorLogoTrimmed":{"url":"https://a.mzstatic.com/$id-logo/{w}x{h}bb.jpg","width":${lettering.first},"height":${lettering.second}}}"""}},
            "views":{"top-songs":{"data":[${songs.joinToString(",")}]},"full-albums":{"data":[${albums.joinToString(",")}]},"singles":{"data":[${singles.joinToString(",")}]},
            "latest-release":{"data":[${latest.orEmpty()}]},
            "similar-artists":{"data":[${similar.joinToString(",") { """{"id":"${it.first}","type":"artists","attributes":{"name":"${it.second}"}}""" }}]}}}]}"""

        const val LOGO_11 = "https://a.mzstatic.com/11-logo/1200x300bb.png"

        /** [width] x [height] with a border of nothing and letters that fill about half of the rest. */
        fun letters(width: Int = 400, height: Int = 120, border: Int = 10, color: Int = 0xFFEEEEEE.toInt(), every: Int = 2) = Pixels(
            IntArray(width * height) { i ->
                val x = i % width
                val y = i / width
                if (x < border || y < border || x >= width - border || y >= height - border || (x / 10) % every != 0) 0 else color
            },
            width, height,
        )
    }
}

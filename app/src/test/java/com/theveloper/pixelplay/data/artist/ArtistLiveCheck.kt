package com.theveloper.pixelplay.data.artist

import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.idOf
import com.theveloper.pixelplay.data.canvas.CatalogClient
import com.theveloper.pixelplay.data.canvas.CatalogTokenProvider
import com.theveloper.pixelplay.data.canvas.MemoryTokenStore
import com.theveloper.pixelplay.data.canvas.OkHttpCanvasHttp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The same classes the app runs against the live catalogue and our own folder, from a PC. Off by default: run it by
 * hand with `PIXL_LIVE_ARTIST=1 ./gradlew :app:testDebugUnitTest --tests "*ArtistLiveCheck"`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ArtistLiveCheck {
    @Test
    fun `a few artists end to end`() {
        assumeTrue(System.getenv("PIXL_LIVE_ARTIST") == "1")
        val folder = File.createTempFile("artists", null).apply { delete() }
        val client = OkHttpClient()
        val http = OkHttpCanvasHttp(client)
        val pages = ArtistPages(CatalogClient(http, CatalogTokenProvider(http, MemoryTokenStore(), "")), OkHttpSmallFiles(client), AndroidPictureWork, ArtistStore(folder), Dispatchers.IO)
        runBlocking {
            for ((name, song) in listOf("Zara Larsson" to "Lush Life", "Billie Eilish" to "WILDFLOWER", "MONO" to "Waiting For You", "MONO" to "Ashes in the Snow", "Clairo" to "Bags", "Nobody At All Like This" to "Bags")) {
                // Two of one name are one name in the app: each gets a store of its own here.
                File(folder, "who").deleteRecursively()
                var at = System.currentTimeMillis()
                fun took() = (System.currentTimeMillis() - at).also { at = System.currentTimeMillis() }
                val id = pages.idOf(KnownArtist(name, listOf(KnownSong(song))))
                print("LIVE $name / $song -> $id (${took()} ms)")
                val page = id?.let { pages.page(it) }
                if (page == null) {
                    println()
                    continue
                }
                print(" page ${took()} ms: ${page.genre}, ${page.from}, latest ${page.latest?.date} ${page.latest?.kind}, ${page.topSongs.size} songs, ${page.albums.size} albums, ${page.singles.size} singles, about ${page.about.length} letters, ${page.similar.size} similar")
                val lettering = pages.lettering(page.id, page.lettering)
                println(" lettering ${took()} ms: theirs ${page.lettering != null}, ${lettering?.width} x ${lettering?.height}, ${lettering?.ink}")
                check(!OtherServices.names(page.about))
            }
            val at = System.currentTimeMillis()
            val every = pages.everySong("570372593").toList()
            println("LIVE every song: ${every.last().songs.size} rows, whole ${every.last().isWhole}, ${every.size} steps, ${System.currentTimeMillis() - at} ms; first ${every.last().songs.take(5).map { it.title }}")
        }
        folder.deleteRecursively()
    }
}

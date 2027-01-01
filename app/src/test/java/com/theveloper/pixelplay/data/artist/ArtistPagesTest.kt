package com.theveloper.pixelplay.data.artist

import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.LOGO_11
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.album
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.artist
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.data
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.found
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.idOf
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.letters
import com.theveloper.pixelplay.data.artist.CannedCatalog.Companion.song
import java.io.File
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Who an artist is, their page, lettering and songs, over canned answers. Nothing here needs the internet. */
class ArtistPagesTest {
    @TempDir
    lateinit var folder: File
    private lateinit var catalog: CannedCatalog

    private val singer = "11" to "Mira Vale"
    private val band = "22" to "MIRA VALE"
    private val day = 24L * 60 * 60 * 1000

    @BeforeEach
    fun setUp() {
        catalog = CannedCatalog(folder)
    }

    private fun known(vararg songs: KnownSong, name: String = "Mira Vale") = KnownArtist(name, songs.toList())

    // ---- Who it is

    @Test
    fun `a song with its ISRC says which of two artists of one name it is`() = runTest {
        catalog.answer("filter%5Bisrc%5D=SE0000000001", data(song("1", "Paper Boats", listOf(singer), "SE0000000001")))
        assertEquals("11", catalog.pages().idOf(known(KnownSong("Paper Boats", isrc = "SE0000000001"))))
    }

    @Test
    fun `without an ISRC the title decides, and a song of the other one does not`() = runTest {
        catalog.answer("term=Mira%20Vale%20Paper%20Boats", found(song("1", "Paper Boats", listOf(singer)), song("2", "Loud Engines", listOf(band))))
        assertEquals("11", catalog.pages().idOf(known(KnownSong("Paper Boats"))))
    }

    @Test
    fun `the same name alone is nobody`() = runTest {
        catalog.answer("search?types=songs", found(song("2", "Loud Engines", listOf(band)), song("3", "Iron", listOf(band))))
        assertNull(catalog.pages().idOf(known(KnownSong("Paper Boats"))))
    }

    @Test
    fun `a song both have sung leaves a doubt, and a doubt is nobody`() = runTest {
        catalog.answer("search?types=songs", found(song("1", "Paper Boats", listOf(singer)), song("2", "Paper Boats", listOf(band))))
        assertNull(catalog.pages().idOf(known(KnownSong("Paper Boats"))))
    }

    @Test
    fun `unless one of them is as long as the one the listener has`() = runTest {
        catalog.answer("search?types=songs", found(song("1", "Paper Boats", listOf(singer), ms = 201_000), song("2", "Paper Boats", listOf(band), ms = 254_000)))
        assertEquals("11", catalog.pages().idOf(known(KnownSong("Paper Boats", durationMs = 200_000))))
    }

    @Test
    fun `a live take is not the song, and a title everybody has tells nothing`() = runTest {
        catalog.answer("search?types=songs", found(song("2", "Paper Boats (Live)", listOf(band)), song("3", "Intro", listOf(band))))
        assertNull(catalog.pages().idOf(known(KnownSong("Paper Boats"), KnownSong("Intro"))))
    }

    @Test
    fun `another artist on the same song is not meant`() = runTest {
        catalog.answer("search?types=songs", found(song("1", "Paper Boats", listOf("33" to "Somebody Else", singer))))
        assertEquals("11", catalog.pages().idOf(known(KnownSong("Paper Boats"))))
        catalog.answer("search?types=songs", found(song("1", "Paper Boats", listOf("33" to "Mira Valentine"))))
        assertNull(catalog.pages().idOf(known(KnownSong("Paper Boats"), name = "Mira")))
    }

    @Test
    fun `names are the same without accents, and signs alone have to be the very same`() {
        assertTrue(ArtistMatch.sameName("Beyoncé", "BEYONCE"))
        assertTrue(ArtistMatch.sameName("Florence + the Machine", "Florence + The Machine"))
        assertFalse(ArtistMatch.sameName("!!!", "???"))
        assertTrue(ArtistMatch.sameName("!!!", "!!!"))
        assertFalse(ArtistMatch.sameName("Mira", "Mira Vale"))
    }

    @Test
    fun `it is asked once, a nobody again after three days, and never forgotten without a connection`() = runTest {
        val pages = catalog.pages()
        assertNull(pages.idOf(known(KnownSong("Paper Boats"))))
        val once = catalog.asked.size
        pages.idOf(known(KnownSong("Paper Boats")))
        assertEquals(once, catalog.asked.size)
        catalog.nowMs += 4 * day
        catalog.answer("search?types=songs", found(song("1", "Paper Boats", listOf(singer))))
        assertEquals("11", pages.idOf(known(KnownSong("Paper Boats"))))
        catalog.nowMs += 200 * day
        catalog.isOffline = true
        assertEquals("11", catalog.pages().idOf(known(KnownSong("Paper Boats"))))
    }

    @Test
    fun `without a connection nobody is remembered as nobody`() = runTest {
        catalog.isOffline = true
        assertNull(catalog.pages().idOf(known(KnownSong("Paper Boats"))))
        catalog.isOffline = false
        catalog.answer("search?types=songs", found(song("1", "Paper Boats", listOf(singer))))
        assertEquals("11", catalog.pages().idOf(known(KnownSong("Paper Boats"))))
    }

    private suspend fun ArtistPages.by(song: String) = idOf("Mira Vale", song) { listOf(KnownSong(song)) }

    @Test
    fun `two artists of one name, each opened by a song of their own`() = runTest {
        catalog.answer("term=Mira%20Vale%20Paper%20Boats", found(song("1", "Paper Boats", listOf(singer))))
        catalog.answer("term=Mira%20Vale%20Loud%20Engines", found(song("2", "Loud Engines", listOf(band))))
        val pages = catalog.pages()
        assertEquals("11", pages.by("Paper Boats"))
        assertEquals("22", pages.by("Loud Engines"))
        assertEquals("11", pages.by("Paper Boats"))
        assertEquals("11" to "22", pages.who("Mira Vale", "Paper Boats")?.id to pages.who("Mira Vale", "Loud Engines")?.id)
        // The name alone is the library's own artist, and nobody has asked about that one.
        assertNull(pages.who("Mira Vale"))
    }

    @Test
    fun `nobody by one song does not stand in the way of the next, which tells`() = runTest {
        catalog.answer("term=Mira%20Vale%20Paper%20Boats", found(song("1", "Paper Boats", listOf(singer))))
        val pages = catalog.pages()
        assertNull(pages.by("A Song Nobody Has"))
        assertEquals(null, pages.who("Mira Vale", "A Song Nobody Has")!!.id)
        assertEquals("11", pages.by("Paper Boats"))
    }

    @Test
    fun `somebody who was here before is known by another of their songs without a question`() = runTest {
        catalog.answer("search?types=songs", found(song("1", "Paper Boats", listOf(singer))))
        catalog.answer("/artists/11?", page)
        val pages = catalog.pages()
        pages.by("Paper Boats")
        pages.page("11")
        val asked = catalog.asked.size
        // "Later" is not out yet, so it is on no page.
        assertNull(pages.who("Mira Vale", "Later"))
        catalog.answer("/artists/11/songs", data(song("5", "Low Tide", listOf(singer))))
        pages.everySong("11").toList()
        assertEquals("11", pages.who("Mira Vale", "Low Tide")?.id)
        assertEquals(1, catalog.asked.drop(asked).count { "/artists/11/songs" in it && "offset=0&" in it })
        assertTrue(catalog.asked.drop(asked).none { "search" in it })
    }

    @Test
    fun `songs are not looked into for somebody who is known to be nobody`() = runTest {
        val pages = catalog.pages()
        var opened = 0
        suspend fun ask() = pages.idOf("Mira Vale") {
            opened++
            listOf(KnownSong("Paper Boats"))
        }
        assertNull(ask())
        assertNull(ask())
        assertEquals(1, opened)
        assertEquals(null, pages.who("Mira Vale")!!.id)
        catalog.nowMs += 4 * day
        assertNull(pages.who("Mira Vale"))
        ask()
        assertEquals(2, opened)
    }

    @Test
    fun `codes and names are asked for side by side, and the first that tells is enough`() = runTest {
        catalog.answer("filter%5Bisrc%5D=SE0000000001", data(song("1", "Paper Boats", listOf(singer), "SE0000000001")))
        assertEquals("11", catalog.pages().idOf(known(KnownSong("Paper Boats", isrc = "SE0000000001"), KnownSong("Anchor"), KnownSong("Rare"))))
        // Never more than the two that go together.
        assertTrue(catalog.asked.size <= 2, "${catalog.asked}")
    }

    @Test
    fun `an album is asked for once a day, and opens without a connection`() = runTest {
        catalog.answer("/albums/77?", """{"data":[{"id":"77","type":"albums","attributes":{"name":"Boat House","artistName":"Mira Vale","releaseDate":"2025-03-01","trackCount":1},
            "relationships":{"tracks":{"data":[${song("1", "Paper Boats", listOf(singer))}]}}}]}""")
        val pages = catalog.pages()
        assertEquals(listOf("Paper Boats"), pages.album("77")!!.tracks.map { it.title })
        pages.album("77")
        assertEquals(1, catalog.asked.size)
        catalog.nowMs += 2 * day
        catalog.isOffline = true
        assertEquals("Boat House", catalog.pages().album("77")!!.release.title)
        assertEquals(2, catalog.asked.size)
        assertNull(catalog.pages().album("78"))
    }

    // ---- The page

    private val page = artist(
        "11", "Mira Vale",
        bio = "<b>Mira Vale</b> grew up by the sea. “I sing to the waves,” she told Apple Music. Her second album was recorded in a boat house.<br>She tours every summer &amp; paints.",
        songs = listOf(song("1", "Paper Boats", listOf(singer)), song("2", "Harbour (Spotify Singles)", listOf(singer)), song("3", "Later", listOf(singer), date = "2099-01-01")),
        albums = listOf(album("a1", "Boat House", "2025-03-01"), album("a2", "iTunes Session", "2024-01-01"), album("a3", "Tidal", "2023-01-01"), album("a4", "Not Yet", "2099-01-01")),
        singles = listOf(album("s1", "Paper Boats - Single", "2024-11-02", 1), album("s2", "Four Tides - EP", "2022-06-01", 4)),
        latest = album("a1", "Boat House", "2025-03-01"),
        similar = listOf("44" to "Nils Ahlin"),
    )

    @Test
    fun `texts and albums that name another service are left out, and what is not out yet`() = runTest {
        catalog.answer("/artists/11?", page)
        val read = catalog.pages().page("11")!!
        assertEquals("Lund", read.from)
        assertEquals("Pop", read.genre)
        assertEquals(listOf("Paper Boats"), read.topSongs.map { it.title })
        // A tide is no service.
        assertEquals(listOf("Boat House", "Tidal"), read.albums.map { it.title })
        assertEquals(listOf("Paper Boats" to ReleaseKind.SINGLE, "Four Tides" to ReleaseKind.EP), read.singles.map { it.title to it.kind })
        assertEquals("Mira Vale grew up by the sea. Her second album was recorded in a boat house.\n\nShe tours every summer & paints.", read.about)
        assertEquals("https://a.mzstatic.com/1/600x600bb.jpg", read.topSongs[0].cover)
        assertEquals(listOf("Nils Ahlin"), read.similar.map { it.name })
    }

    @Test
    fun `a quotation that runs over the sentence that goes takes its paragraph with it`() {
        assertEquals("", OtherServices.cleaned("“I wanted it loud. That is all,” he told Apple Music in spring."))
        assertEquals("", OtherServices.cleaned("Fun facts"))
    }

    @Test
    fun `a page is asked for once a day, and is there without a connection`() = runTest {
        catalog.answer("/artists/11?", page)
        val pages = catalog.pages()
        pages.page("11")
        pages.page("11")
        assertEquals(1, catalog.asked.size)
        catalog.nowMs += 2 * day
        catalog.isOffline = true
        assertEquals("Mira Vale", catalog.pages().page("11")?.name)
        assertEquals("Mira Vale", catalog.pages().kept("11")?.name)
        assertEquals(2, catalog.asked.size)
    }

    @Test
    fun `an answer about somebody else, or none that can be read, is no page`() = runTest {
        catalog.answer("/artists/11?", artist("22", "MIRA VALE"))
        assertNull(catalog.pages().page("11"))
        catalog.answer("/artists/11?", "<html>")
        assertNull(catalog.pages().page("11"))
        assertNull(catalog.pages().page("../11"))
    }

    // ---- The lettering

    private fun index(id: String, name: String, bytes: ByteArray, image: String = "v1/mira.webp", sum: String = OwnLooks.sha256(bytes)) =
        """{"version":1,"artists":[{"name":"$name","catalogId":"$id","image":"$image","sha256":"$sum"}]}"""

    private fun ours(id: String = "11", sum: String? = null, image: String = "v1/mira.webp") {
        val bytes = "ours".toByteArray()
        catalog.picturesByName["ours"] = letters(600, 200)
        catalog.files[OwnLooks.INDEX] = index(id, "Mira Vale", bytes, image, sum ?: OwnLooks.sha256(bytes)).toByteArray()
        catalog.files[OwnLooks.FOLDER + image] = bytes
    }

    private fun theirs(picture: Pixels = letters()) {
        catalog.picturesByName["theirs"] = picture
        catalog.files[LOGO_11] = "theirs".toByteArray()
    }

    private val theirPicture = OnlinePicture(LOGO_11, 1200, 300)

    @Test
    fun `the artist's own lettering comes first, cut to its letters`() = runTest {
        ours()
        theirs()
        val lettering = catalog.pages().lettering("11", theirPicture)!!
        // Without the border of ten, and without the last gap.
        assertEquals(370 to 100, lettering.width to lettering.height)
        assertEquals("png 370 x 100", lettering.file.readText())
        assertTrue(lettering.ink.lightness > 0.9f)
    }

    @Test
    fun `then ours, and then none`() = runTest {
        ours()
        assertEquals(570, catalog.pages().lettering("11", null)!!.width)
        assertNull(catalog.pages().lettering("22", null))
        assertTrue(catalog.pages().knowsLettering("22"))
        assertFalse(catalog.pages().knowsLettering("33"))
    }

    @Test
    fun `one that is no lettering gives way to ours`() = runTest {
        ours()
        // A plain box without anything clear in it, and a hairline.
        for (picture in listOf(letters(border = 0, every = 1), letters(every = 40), letters(60, 20, 2))) {
            theirs(picture)
            folder.resolve("look").deleteRecursively()
            assertEquals(570, catalog.pages().lettering("11", theirPicture)!!.width)
        }
    }

    @Test
    fun `a picture with another sum is not shown, nor one from outside the folder`() = runTest {
        ours(sum = "0".repeat(64))
        assertNull(catalog.pages().lettering("11", null))
        assertFalse(catalog.pages().knowsLettering("11"))
        assertEquals(emptyList<OwnLooks.Look>(), OwnLooks.read(index("11", "Mira Vale", ByteArray(0), image = "../secret.png")))
        assertEquals(emptyList<OwnLooks.Look>(), OwnLooks.read(index("11", "Mira Vale", ByteArray(0), image = "https://elsewhere/v1/a.png")))
        assertNull(OwnLooks.read("no index"))
        assertNull(OwnLooks.read("""{"version":2,"artists":[]}"""))
    }

    @Test
    fun `the index is read at most once a day, and without a connection once an hour`() = runTest {
        ours()
        val pages = catalog.pages()
        repeat(3) { pages.lettering("1$it", null) }
        assertEquals(1, catalog.fetched.count { it == OwnLooks.INDEX })
        // The next start of the app reads the one on the disk.
        catalog.pages().lettering("15", null)
        assertEquals(1, catalog.fetched.count { it == OwnLooks.INDEX })
        catalog.nowMs += 2 * day
        catalog.isOffline = true
        repeat(3) { pages.lettering("2$it", null) }
        assertEquals(2, catalog.fetched.count { it == OwnLooks.INDEX })
        catalog.nowMs += 2 * 60 * 60 * 1000
        pages.lettering("29", null)
        assertEquals(3, catalog.fetched.count { it == OwnLooks.INDEX })
    }

    @Test
    fun `a lettering is made once, stays without a connection, and a new one takes its place`() = runTest {
        theirs()
        val pages = catalog.pages()
        pages.lettering("11", theirPicture)
        pages.lettering("11", theirPicture)
        assertEquals(1, catalog.fetched.count { it == LOGO_11 })
        catalog.isOffline = true
        assertEquals(370, catalog.pages().keptLettering("11")!!.width)
        val newer = theirPicture.copy(url = "https://a.mzstatic.com/newer/1200x300bb.png")
        assertEquals(370, catalog.pages().lettering("11", newer)!!.width)
        catalog.isOffline = false
        catalog.picturesByName["newer"] = letters(800, 200)
        catalog.files[newer.url] = "newer".toByteArray()
        assertEquals(770, catalog.pages().lettering("11", newer)!!.width)
    }

    // ---- Every song

    private fun pageOfSongs(from: Int) = (from until from + 20).map { song("$it", "Song ${'a' + it / 26}${'a' + it % 26}", listOf(singer), "SE%010d".format(it)) }.toTypedArray()

    @Test
    fun `every song comes page by page, each one once, and the whole list is kept`() = runTest {
        catalog.answer("offset=0&", data(*pageOfSongs(0), next = "more"))
        catalog.answer("offset=20&", data(*pageOfSongs(20), next = "more"))
        // The same recording on a sampler, the same song a second longer, a remix, and a live take.
        catalog.answer("offset=40&", data(
            song("100", "Song aa", listOf(singer), "SE0000000000", album = "Sampler"),
            song("101", "Song aa", listOf(singer), "US0000000001", ms = 201_000),
            song("102", "Song aa (Remix)", listOf(singer), "US0000000002"),
            song("103", "Song aa (Live)", listOf(singer), "US0000000003"),
        ))
        val seen = catalog.pages().everySong("11").toList()
        assertEquals(42, seen.last().songs.size)
        assertTrue(seen.last().isWhole)
        assertEquals("Song aa", seen.last().songs.first().title)
        val questions = catalog.asked.size
        catalog.isOffline = true
        val again = catalog.pages().everySong("11").toList()
        assertEquals(42, again.single().songs.size)
        assertEquals(questions, catalog.asked.size)
    }

    @Test
    fun `a list with a hole is shown but not kept`() = runTest {
        catalog.answer("offset=0&", data(*pageOfSongs(0), next = "more"))
        catalog.answer("offset=20&", "no answer")
        val seen = catalog.pages().everySong("11").toList()
        assertEquals(20, seen.last().songs.size)
        assertFalse(seen.last().isWhole)
        assertTrue(seen.last().isStopped)
        assertNull(catalog.pages().keptSongs("11"))
        catalog.isOffline = true
        assertEquals(listOf(0 to true), catalog.pages().everySong("11").toList().map { it.songs.size to it.isStopped })
    }

    @Test
    fun `an old list is shown at once and then the new one`() = runTest {
        catalog.answer("offset=0&", data(*pageOfSongs(0)))
        catalog.pages().everySong("11").toList()
        catalog.nowMs += 5 * day
        catalog.answer("offset=0&", data(*pageOfSongs(0), song("99", "Brand New", listOf(singer))))
        assertEquals(listOf(20, 21), catalog.pages().everySong("11").toList().map { it.songs.size })
    }

    @Test
    fun `a broken file is as good as none`() = runTest {
        catalog.answer("/artists/11?", page)
        catalog.pages().page("11")
        folder.resolve("page/11.json").writeText("{ half")
        assertNull(catalog.pages().kept("11"))
        assertNotNull(catalog.pages().page("11"))
    }
}

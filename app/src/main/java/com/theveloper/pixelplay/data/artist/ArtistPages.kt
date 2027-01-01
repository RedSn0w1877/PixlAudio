package com.theveloper.pixelplay.data.artist

import com.theveloper.pixelplay.data.canvas.CatalogClient
import com.theveloper.pixelplay.data.canvas.CatalogClient.Answer
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Turns files into pixels and back. */
interface PictureWork {
    /** Null when it is no picture, or a larger one than anybody needs. */
    fun read(bytes: ByteArray): Pixels?
    fun png(pixels: IntArray, width: Int, height: Int): ByteArray
}

/**
 * Every song by an artist, as far as they have arrived.
 *
 * @param isStopped the rest could not be had: nothing more comes until somebody asks again.
 */
class EverySong(val songs: List<OnlineTrack>, val isWhole: Boolean, val isStopped: Boolean = false)

/** An album of the catalogue and what is on it. */
@Serializable
class OnlineAlbum(val release: OnlineRelease, val tracks: List<OnlineTrack>)

/** Who somebody is in the catalogue: an [id], or null for "nobody there, as far as can be told". */
class Who(val id: String?)

/**
 * What the app knows about artists beyond its own library: who they are in the online catalogue, their page there,
 * their lettering, and all their songs. Kept on disk ([ArtistStore]), so the second visit needs no internet.
 *
 * Nothing here throws for a missing connection, and nobody has to wait: whoever asks shows what there is and
 * gets the rest when it comes.
 */
class ArtistPages internal constructor(
    private val catalog: CatalogClient,
    private val files: SmallFiles,
    private val pictures: PictureWork,
    private val store: ArtistStore,
    private val io: CoroutineDispatcher,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    /** One at a time for each artist: the page, the list and the search may all ask at once. */
    private val locks = Array(16) { Mutex() }
    private val indexLock = Mutex()
    private var looks: Kept<List<OwnLooks.Look>>? = null
    private var indexAskedMs = Long.MIN_VALUE

    private val today: String get() = Instant.ofEpochMilli(nowMs()).atZone(ZoneOffset.UTC).toLocalDate().toString()

    private suspend fun <T> alone(key: String, work: suspend () -> T): T =
        withContext(io) { locks[(key.hashCode() and Int.MAX_VALUE) % locks.size].withLock { work() } }

    private fun isYounger(atMs: Long, than: Long): Boolean = nowMs() - atMs in 0 until than

    // ---- Who it is

    /**
     * The id of an artist in the catalogue, if that is beyond doubt. See [ArtistMatch].
     *
     * Two artists may share a name. So the name alone stands for the library's own artist, and whoever was opened
     * by a [song] the library does not have is kept under both.
     *
     * @param known songs of theirs. Only read when somebody has to be asked: that may open files.
     */
    suspend fun idOf(name: String, song: String? = null, known: suspend () -> List<KnownSong>): String? {
        val key = keyOf(name, song)
        return alone("who " + key.lowercase()) {
            val kept = store.id(key)
            if (kept != null && isYounger(kept.atMs, if (kept.value == null) NOBODY_MS else SOMEBODY_MS)) return@alone kept.value
            val artist = KnownArtist(name, known())
            val answer = (if (artist.songs.isEmpty()) null else ask(artist)) ?: return@alone kept?.value
            keep(name, song, answer.id)
            answer.id
        }
    }

    /** The same without asking anybody: null when it is not known, or so old a "nobody" that it has to be asked again. */
    suspend fun who(name: String, song: String? = null): Who? = withContext(io) {
        val kept = store.id(keyOf(name, song))
        when {
            kept != null && (kept.value != null || isYounger(kept.atMs, NOBODY_MS)) -> Who(kept.value)
            song.isNullOrBlank() -> null
            // By another song of somebody who was here before. What is kept about them says so.
            else -> listOf(name, keyOf(name, LAST)).mapNotNull { store.id(it)?.value }.distinct().firstOrNull { sings(it, name, song) }?.let {
                keep(name, song, it)
                Who(it)
            }
        }
    }

    suspend fun keptId(name: String): String? = who(name)?.id

    private fun keyOf(name: String, song: String?) = if (song.isNullOrBlank()) name else "$name\n${ArtistMatch.songKey(song)}"

    private fun keep(name: String, song: String?, id: String?) {
        store.putId(keyOf(name, song), id, nowMs())
        if (!song.isNullOrBlank() && id != null) store.putId(keyOf(name, LAST), id, nowMs())
    }

    private fun sings(id: String, name: String, song: String): Boolean {
        if (ArtistMatch.tellingSongs(KnownArtist(name, listOf(KnownSong(song)))).isEmpty()) return false
        val key = ArtistMatch.songKey(song)
        fun List<OnlineTrack>.haveIt() = any { ArtistMatch.songKey(it.title) == key }
        return store.artist(id)?.value?.topSongs?.haveIt() == true || store.songs(id)?.value?.haveIt() == true
    }

    /** Null when the catalogue could not be asked. */
    private suspend fun ask(artist: KnownArtist): Who? {
        val credits = ArrayList<SongCredit>()
        val isrcs = artist.songs.mapNotNull { it.isrc }.distinct().take(ArtistMatch.SONGS_BY_ISRC)
        val questions = buildList {
            if (isrcs.isNotEmpty()) add(ArtistQuestions.byIsrc(isrcs))
            ArtistMatch.tellingSongs(artist).take(ArtistMatch.SONGS_BY_NAME).forEach { add(ArtistQuestions.bySong(artist.name, it.title)) }
        }
        // Two at a time: mostly the first one tells, and then the other is not waited for.
        for (pair in questions.chunked(2)) {
            val (isDone, who) = coroutineScope {
                val answers = pair.map { async { catalog.ask(it) } }
                var found: Pair<Boolean, Who?> = false to null
                for (answer in answers) {
                    val read = when (val said = answer.await()) {
                        is Answer.Ok -> ArtistAnswers.credits(said.body)
                        Answer.Nothing -> emptyList()
                        is Answer.Failed -> null
                    }
                    if (read != null) credits += read
                    val id = if (read == null) null else ArtistMatch.idOf(artist, credits)
                    if (read == null || id != null) {
                        found = true to id?.let(::Who)
                        break
                    }
                }
                coroutineContext.cancelChildren()
                found
            }
            if (isDone) return who
        }
        return Who(null)
    }

    // ---- The page

    /** The page as it was kept, however old. */
    suspend fun kept(id: String): OnlineArtist? = withContext(io) { store.artist(id)?.value }

    /** The page, asked for again once a day. The kept one when the catalogue cannot be asked. */
    suspend fun page(id: String): OnlineArtist? {
        if (!ArtistQuestions.isId(id)) return null
        return alone("page $id") {
            val kept = store.artist(id)
            if (kept != null && isYounger(kept.atMs, PAGE_MS)) return@alone kept.value
            val answer = catalog.ask(ArtistQuestions.page(id)) as? Answer.Ok
            val artist = answer?.let { ArtistAnswers.artist(it.body, today) }?.takeIf { it.id == id }
            if (artist != null) store.putArtist(artist, nowMs())
            artist ?: kept?.value
        }
    }

    /** An album, asked for again once a day like a page. The one that plays it and the one that opens it share the question. */
    suspend fun album(id: String): OnlineAlbum? {
        if (!ArtistQuestions.isId(id)) return null
        return alone("album $id") {
            val kept = store.album(id)
            if (kept != null && isYounger(kept.atMs, PAGE_MS)) return@alone kept.value
            val answer = catalog.ask(ArtistQuestions.album(id)) as? Answer.Ok
            val album = answer?.let { ArtistAnswers.album(it.body, today) }?.let { (release, tracks) -> OnlineAlbum(release, tracks) }
            if (album != null) store.putAlbum(id, album, nowMs())
            album ?: kept?.value
        }
    }

    // ---- The lettering

    /** What is kept, without asking anybody. */
    suspend fun keptLettering(id: String): Lettering? = withContext(io) { store.lettering(id) }

    /** Whether it has been looked for: then no lettering means that there is none. */
    suspend fun knowsLettering(id: String): Boolean = withContext(io) { store.letteringNote(id) != null }

    /**
     * The artist's own lettering, else the one we have drawn, else null.
     *
     * @param theirs from their page.
     */
    suspend fun lettering(id: String, theirs: OnlinePicture?): Lettering? = alone("look $id") {
        val ours = OwnLooks.of(ourLooks(), id)
        val from = "${theirs?.url}|${ours?.sha256}"
        val note = store.letteringNote(id)
        if (note?.value?.from == from && (note.value.ink == null || store.lettering(id) != null)) return@alone store.lettering(id)
        if (theirs != null) {
            val bytes = files.get(theirs.url, THEIRS_BYTES) ?: return@alone store.lettering(id)
            set(id, from, bytes)?.let { return@alone it }
        }
        if (ours != null) {
            val bytes = files.get(OwnLooks.FOLDER + ours.image, OwnLooks.PICTURE_BYTES) ?: return@alone store.lettering(id)
            // Not the picture that was meant: as if it could not be had.
            if (!OwnLooks.isWhole(ours, bytes)) return@alone store.lettering(id)
            set(id, from, bytes)?.let { return@alone it }
        }
        store.putLettering(id, ArtistStore.LetteringNote(from), null, nowMs())
    }

    /** Null when it is no lettering anybody could read. */
    private fun set(id: String, from: String, bytes: ByteArray): Lettering? {
        val picture = pictures.read(bytes) ?: return null
        val cut = LetteringMath.cut(picture) ?: return null
        val ink = LetteringMath.ink(picture, cut) ?: return null
        val pixels = IntArray(cut.width * cut.height)
        for (row in 0 until cut.height) {
            picture.argb.copyInto(pixels, row * cut.width, (cut.top + row) * picture.width + cut.left, (cut.top + row) * picture.width + cut.left + cut.width)
        }
        return store.putLettering(id, ArtistStore.LetteringNote(from, cut.width, cut.height, ink), pictures.png(pixels, cut.width, cut.height), nowMs())
    }

    /** The index of our folder, read again once a day at most. */
    private suspend fun ourLooks(): List<OwnLooks.Look> = indexLock.withLock {
        val kept = looks ?: store.index()?.let { kept -> OwnLooks.read(kept.value)?.let { Kept(kept.atMs, it) } }.also { looks = it }
        if (kept != null && isYounger(kept.atMs, INDEX_MS)) return@withLock kept.value
        // Without a connection not for every artist again.
        if (indexAskedMs != Long.MIN_VALUE && isYounger(indexAskedMs, INDEX_AGAIN_MS)) return@withLock kept?.value.orEmpty()
        indexAskedMs = nowMs()
        val text = files.get(OwnLooks.INDEX, OwnLooks.INDEX_BYTES)?.toString(Charsets.UTF_8)
        val read = text?.let(OwnLooks::read) ?: return@withLock kept?.value.orEmpty()
        store.putIndex(text, nowMs())
        Kept(nowMs(), read).also { looks = it }.value
    }

    // ---- Every song

    /** The list that is kept, if one is. */
    suspend fun keptSongs(id: String): List<OnlineTrack>? = withContext(io) { store.songs(id)?.value }

    /**
     * Every song by an artist. A kept list comes at once and whole, and when it is old it is followed by a new
     * one; the first time the songs come as they arrive, in the order of how much they are heard. Without a
     * connection it ends early, and says so.
     */
    fun everySong(id: String): Flow<EverySong> = flow {
        if (!ArtistQuestions.isId(id)) return@flow emit(EverySong(emptyList(), isWhole = true))
        val kept = store.songs(id)
        if (kept != null) {
            emit(EverySong(kept.value, isWhole = true))
            if (isYounger(kept.atMs, SONGS_MS)) return@flow
        }
        val merger = SongMerger()
        var page = 0
        while (page < MOST_PAGES) {
            val answers = coroutineScope {
                (page until page + AT_ONCE).map { async { catalog.ask(ArtistQuestions.songs(id, it * ArtistQuestions.SONGS_A_PAGE)) } }.awaitAll()
            }
            var isEnd = false
            for (answer in answers) {
                val songs = when (answer) {
                    is Answer.Ok -> ArtistAnswers.songs(answer.body, today)
                    Answer.Nothing -> ArtistAnswers.Songs(emptyList(), hasMore = false)
                    is Answer.Failed -> null
                }
                if (songs == null) {
                    // A list with a hole is not kept as the whole one.
                    if (kept == null) emit(EverySong(merger.songs, isWhole = false, isStopped = true))
                    return@flow
                }
                merger.add(songs.tracks)
                if (!songs.hasMore) {
                    isEnd = true
                    break
                }
            }
            if (isEnd) break
            page += AT_ONCE
            if (kept == null) emit(EverySong(merger.songs, isWhole = false))
        }
        val all = merger.songs
        if (all.isEmpty() && kept != null) return@flow
        store.putSongs(id, all, nowMs())
        emit(EverySong(all, isWhole = true))
    }.flowOn(io)

    private companion object {
        const val HOUR = 60L * 60 * 1000
        const val DAY = 24 * HOUR
        const val SOMEBODY_MS = 90 * DAY

        /** Not found with the songs the listener had then. By now there may be others. */
        const val NOBODY_MS = 3 * DAY
        const val PAGE_MS = DAY
        const val INDEX_MS = DAY
        const val INDEX_AGAIN_MS = HOUR
        const val SONGS_MS = 3 * DAY

        /** In place of a song: whoever was opened last under a name. No title is written like this. */
        const val LAST = "*"

        const val THEIRS_BYTES = 4 * 1024 * 1024

        /** 20 songs each. Nobody has sung more than that, but some samplers say so. */
        const val MOST_PAGES = 200
        const val AT_ONCE = 4
    }
}

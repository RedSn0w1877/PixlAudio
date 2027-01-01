package com.theveloper.pixelplay.data.artist

import java.io.File
import java.io.IOException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Something kept, and since when. */
@Serializable
class Kept<T>(val atMs: Long, val value: T)

/**
 * What is known about artists, on disk: a page opens at once the second time, and without the internet. Small
 * files in one folder that may be lost at any time. Blocking; nothing here knows the network.
 */
internal class ArtistStore(private val folder: File) {
    private val json = Json { ignoreUnknownKeys = true }

    /** What is kept about the lettering of an artist: where it came from, or that there is none. */
    @Serializable
    class LetteringNote(
        /** What there was to choose from when it was made: another choice makes it anew. */
        val from: String,
        val width: Int = 0,
        val height: Int = 0,
        /** Null: there is none that can be used. */
        val ink: Ink? = null,
    )

    // ---- Who is who: the name in this app (and a song, see [ArtistPages.idOf]), and the id in the catalogue or null for "nobody, surely"

    fun id(name: String): Kept<String?>? = read("who/${fileName(name)}", IdOfName)
    fun putId(name: String, id: String?, nowMs: Long) = write("who/${fileName(name)}", IdOfName, Kept(nowMs, id))

    // ---- Pages and lists

    fun artist(id: String): Kept<OnlineArtist>? = read("page/$id", Kept.serializer(OnlineArtist.serializer()))

    fun putArtist(artist: OnlineArtist, nowMs: Long) {
        write("page/${artist.id}", Kept.serializer(OnlineArtist.serializer()), Kept(nowMs, artist))
        prune("page", MOST_ARTISTS)
        // One for each song somebody was opened by.
        prune("who", MOST_ARTISTS * 10)
    }

    fun songs(id: String): Kept<List<OnlineTrack>>? = read("songs/$id", SongsKept)

    fun putSongs(id: String, songs: List<OnlineTrack>, nowMs: Long) {
        write("songs/$id", SongsKept, Kept(nowMs, songs))
        prune("songs", MOST_LISTS)
    }

    fun album(id: String): Kept<OnlineAlbum>? = read("album/$id", AlbumKept)

    fun putAlbum(id: String, album: OnlineAlbum, nowMs: Long) {
        write("album/$id", AlbumKept, Kept(nowMs, album))
        prune("album", MOST_LISTS)
    }

    // ---- Our own lettering

    fun index(): Kept<String>? = read("index", IndexKept)
    fun putIndex(index: String, nowMs: Long) = write("index", IndexKept, Kept(nowMs, index))

    fun letteringNote(id: String): Kept<LetteringNote>? = read("look/$id", NoteKept)

    /** Null also when its picture is gone. */
    fun lettering(id: String): Lettering? {
        val note = letteringNote(id)?.value ?: return null
        val file = pictureOf(id)
        return if (note.ink == null || !file.isFile) null else Lettering(file, note.width, note.height, note.ink)
    }

    /** @param png the picture, cut to its letters. Null when there is none. */
    fun putLettering(id: String, note: LetteringNote, png: ByteArray?, nowMs: Long): Lettering? {
        val file = pictureOf(id)
        if (png == null) file.delete() else replace(file, png)
        write("look/$id", NoteKept, Kept(nowMs, note))
        prune("look", MOST_ARTISTS * 2)
        return lettering(id)
    }

    private fun pictureOf(id: String) = File(folder, "look/$id.png")

    // ---- Files

    private fun <T> read(name: String, kind: KSerializer<T>): T? = try {
        File(folder, "$name.json").takeIf { it.isFile }?.let { json.decodeFromString(kind, it.readText()) }
    } catch (_: Exception) {
        // Half written, or from another version: as if it were not there.
        null
    }

    private fun <T> write(name: String, kind: KSerializer<T>, value: T) =
        replace(File(folder, "$name.json"), json.encodeToString(kind, value).toByteArray())

    /** Never half a file: written beside it, then put in its place. */
    private fun replace(file: File, bytes: ByteArray) {
        try {
            file.parentFile?.mkdirs()
            val next = File.createTempFile("new", null, file.parentFile)
            next.writeBytes(bytes)
            if (!next.renameTo(file)) {
                file.delete()
                if (!next.renameTo(file)) next.delete()
            }
        } catch (_: IOException) {
            // A full disk: then it is asked for again next time.
        }
    }

    /** The ones that were not written for the longest time go. */
    private fun prune(part: String, most: Int) {
        val files = File(folder, part).listFiles() ?: return
        if (files.size <= most + most / 10) return
        files.sortedBy { it.lastModified() }.take(files.size - most).forEach { it.delete() }
    }

    private companion object {
        const val MOST_ARTISTS = 200
        const val MOST_LISTS = 40

        val IdOfName = Kept.serializer(String.serializer().nullable)
        val SongsKept = Kept.serializer(ListSerializer(OnlineTrack.serializer()))
        val AlbumKept = Kept.serializer(OnlineAlbum.serializer())
        val IndexKept = Kept.serializer(String.serializer())
        val NoteKept = Kept.serializer(LetteringNote.serializer())

        /** A name may hold anything. Its sum is always a good name for a file. */
        fun fileName(name: String): String = OwnLooks.sha256(name.trim().lowercase().toByteArray()).take(32)
    }
}

package com.theveloper.pixelplay.data.artist

import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.network.lyrics.SongIsrcResolver
import com.theveloper.pixelplay.data.repository.MusicRepository
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import timber.log.Timber

/** Who the artists of the library are in the online catalogue, told by the listener's own songs of them. */
@Singleton
class LibraryArtists @Inject constructor(
    private val pages: ArtistPages,
    private val music: MusicRepository,
    private val isrcs: SongIsrcResolver,
) {
    private val drawn = ConcurrentHashMap<String, Lettering>()

    /** What tells an artist of these [songs] apart from others of the same name. It may open files: only when somebody is asked. */
    suspend fun telling(songs: List<Song>): List<KnownSong> =
        songs.take(SONGS_TO_TELL).map { KnownSong(it.title, it.album, isrcs.isrcFor(it), it.duration) }

    /** The lettering if it was asked for before; fine on the main thread. */
    fun peek(artist: Artist): Lettering? = drawn[artist.name.lowercase()]

    /** The one that is kept, without asking anybody. */
    suspend fun kept(artist: Artist): Lettering? = pages.keptId(artist.name)?.let { pages.keptLettering(it) }?.also { drawn[artist.name.lowercase()] = it }

    /** Null when there is none, when it is not sure whose it would be, and without a connection. */
    suspend fun lettering(artist: Artist): Lettering? = try {
        val id = pages.keptId(artist.name) ?: pages.idOf(artist.name) { telling(music.getSongsForArtist(artist.id).first()) }
        val page = id?.let { pages.page(it) }
        page?.let { pages.lettering(it.id, it.lettering) }?.also { drawn[artist.name.lowercase()] = it }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "no lettering for an artist")
        null
    }

    private companion object {
        const val SONGS_TO_TELL = 6
    }
}

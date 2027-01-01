package com.theveloper.pixelplay.data.artist

import com.theveloper.pixelplay.brain.Ids
import com.theveloper.pixelplay.data.brain.EngineTrack
import com.theveloper.pixelplay.data.brain.PlayableStore
import com.theveloper.pixelplay.data.brain.TrackRequest
import com.theveloper.pixelplay.data.brain.TrackResolver
import com.theveloper.pixelplay.data.model.Song
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/**
 * Songs of the online catalogue as songs of this app. They can be played, queued, liked and put into playlists
 * like those of Endless Listening: outside the library until the listener keeps one.
 */
@Singleton
class CatalogSongs @Inject constructor(
    private val playable: PlayableStore,
    private val identity: TrackResolver,
) {
    /** They have to be known before they are shown: every menu of a song may put it into the queue at once. */
    suspend fun register(tracks: List<OnlineTrack>) {
        if (tracks.isEmpty()) return
        try {
            val requests = tracks.map { track ->
                val artist = track.artists.firstOrNull() ?: track.artist
                TrackRequest(Ids.TrackKeys(isrc = track.isrc, nameKey = Ids.nameKey(artist, track.title)), track.durationMs.toInt())
            }
            val ids = identity.resolveTracks(requests)
            playable.register(tracks.mapIndexed { i, track -> EngineTrack.ofCatalog(track, ids[i]) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "songs of the catalogue could not be registered")
        }
    }

    companion object {
        fun songOf(track: OnlineTrack): Song =
            EngineTrack.ofCatalog(track).toSong().copy(year = track.year, trackNumber = track.number, discNumber = track.disc)
    }
}

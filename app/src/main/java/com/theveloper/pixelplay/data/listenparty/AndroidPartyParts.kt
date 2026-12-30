package com.theveloper.pixelplay.data.listenparty

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.media3.common.MediaItem
import com.theveloper.pixelplay.data.cache.AudioCacheManager
import com.theveloper.pixelplay.data.cache.FlacInMp4
import com.theveloper.pixelplay.data.service.http.CastStreamRelay
import com.theveloper.pixelplay.data.service.player.DualPlayerEngine
import com.theveloper.pixelplay.data.service.player.TransitionController
import com.theveloper.pixelplay.data.songtap.SongTapSettings
import com.theveloper.pixelplay.data.spotify.SpotifyStreamProxy
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnectController
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_HEADER
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_PARTY
import com.theveloper.pixelplay.listenparty.PartyRules
import com.theveloper.pixelplay.listenparty.PartyText
import com.theveloper.pixelplay.presentation.viewmodel.CastStateHolder
import com.theveloper.pixelplay.utils.MediaItemBuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

/** This phone's own player, as a party sees it. */
@Singleton
class EnginePartyDeck @Inject constructor(
    private val engine: DualPlayerEngine,
    private val transitions: TransitionController,
    private val connect: SpotifyConnectController,
    private val cast: CastStateHolder,
) : PartyDeck {

    override fun read(): DeckReading {
        val player = engine.masterPlayerIfAlive ?: return NOTHING
        val item = player.currentMediaItem ?: return NOTHING
        val following = engine.getNextTransitionTarget(item, player.repeatMode)?.mediaItem
        val playing = player.isPlaying
        val speed = player.playbackParameters.speed
        val length = player.duration
        return DeckReading(
            current = songOf(item, length),
            next = following?.let { songOf(it, 0L) },
            playing = playing,
            positionMs = player.currentPosition,
            speed = speed,
        )
    }

    override val isRemote: Boolean get() = connect.isAttached.value || cast.isRemotePlaybackActive.value

    override fun pause() {
        engine.masterPlayerIfAlive?.pause()
    }

    override fun setHosting(on: Boolean) {
        if (on) transitions.suspend(OWNER) else transitions.resume(OWNER)
        engine.setPartyHosting(on)
    }

    private fun songOf(item: MediaItem, playerLengthMs: Long): DeckSong {
        val about = item.mediaMetadata
        val extras = about.extras
        // One length for a song, from its first word about it: a second one would look like another song to the guests.
        val length = extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION)?.takeIf { it > 0 } ?: maxOf(playerLengthMs, 0L)
        return DeckSong(
            id = trackIdOf(item),
            title = about.title?.toString().orEmpty(),
            artist = about.artist?.toString().orEmpty(),
            album = about.albumTitle?.toString().orEmpty(),
            artUrl = extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART) ?: about.artworkUri?.toString(),
            durationMs = length,
        )
    }

    private fun trackIdOf(item: MediaItem): String? =
        CastStreamRelay.trackIdOf(item.localConfiguration?.uri?.toString())
            ?: item.mediaMetadata.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_SPOTIFY_ID)?.takeIf(PartyText::isKey)

    private companion object {
        const val OWNER = "listenParty"
        val NOTHING = DeckReading(null, null, playing = false, positionMs = 0, speed = 1f)
    }
}

/**
 * The song itself, from where this phone's player gets it: the copy on the phone, else the app's own stream proxy. Never a Sing
 * or Spatial audio render, which are this phone's own.
 */
@Singleton
class CatalogPartySongSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cache: AudioCacheManager,
    private val proxy: SpotifyStreamProxy,
) : PartySongSource {

    // The proxy may need a while to find a song before its first byte, as it does for the player.
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).retryOnConnectionFailure(true).build()
    }

    override fun open(id: String, from: Long): SongBytes? {
        val (file, url) = runBlocking {
            val copy = cache.getPlayableFile(id)
            copy to if (copy == null && proxy.ensureReady()) proxy.getProxyUrl(id) else ""
        }
        if (file != null) {
            val stream = file.inputStream()
            if (from > 0) stream.channel.position(from)
            return SongBytes(stream, file.length(), null)
        }
        if (url.isEmpty()) return null
        val request = Request.Builder().url(url).header(PROXY_PURPOSE_HEADER, PROXY_PURPOSE_PARTY)
        if (from > 0) request.header("Range", "bytes=$from-")
        val response = client.newCall(request.build()).execute()
        if (response.code != (if (from > 0) 206 else 200)) {
            response.close()
            throw IOException("the stream answered ${response.code}")
        }
        val total = if (from > 0) response.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1L else response.body.contentLength()
        if (total <= 0 && from == 0L) return response.use { songFromPieces(it.body.byteStream(), File(context.cacheDir, "listen_party_pieces")) }
        return SongBytes(response.body.byteStream(), total, response.header("Content-Type"), response)
    }
}

/**
 * A song that arrives in pieces (Tidal) has no length until the last one is here, and a guest can only begin a file whose length
 * it knows. So the host gathers it first and hands on the plain FLAC file the pieces are made of, which every guest can play
 * while it still arrives; anything else goes on as it came.
 */
internal fun songFromPieces(pieces: InputStream, dir: File): SongBytes {
    dir.mkdirs()
    // What a party that ended with the process left behind; a song is gathered within a minute or two.
    dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > LEFT_BEHIND_MS }?.forEach { it.delete() }
    val gathered = File.createTempFile("song", ".mp4", dir)
    val plain = File(dir, gathered.name + ".flac")
    val leftovers = java.io.Closeable {
        gathered.delete()
        plain.delete()
    }
    try {
        gathered.outputStream().use { pieces.copyTo(it) }
        val whole = if (FlacInMp4.extract(gathered, plain)) plain else gathered
        return SongBytes(whole.inputStream(), whole.length(), null, leftovers)
    } catch (e: Exception) {
        leftovers.close()
        throw e
    }
}

private const val LEFT_BEHIND_MS = 3_600_000L

/** Starts [ListenPartyService], which stays for as long as the party does. */
@Singleton
class ServicePartyForeground @Inject constructor(@ApplicationContext private val context: Context) : PartyForeground {
    override fun start() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, ListenPartyService::class.java))
        } catch (e: IllegalStateException) {
            // Not in front (cannot happen from the screen's buttons). The party works while the app is open.
            Timber.w(e, "listen party: no foreground service")
        }
    }
}

private val Context.listenPartyStore by preferencesDataStore("listen_party")

/** The name is Song Tap's (Settings > Song Tap > Your name); the timing is this phone's. */
@Singleton
class StoredPartyPrefs @Inject constructor(
    @ApplicationContext private val context: Context,
    private val songTap: SongTapSettings,
) : PartyPrefs {
    private val nudgeKey = intPreferencesKey("nudge_ms")

    override suspend fun name(): String = songTap.nameNow()

    override suspend fun nudgeMs(): Int =
        context.listenPartyStore.data.map { it[nudgeKey] ?: 0 }.first().coerceIn(-PartyRules.MAX_NUDGE_MS, PartyRules.MAX_NUDGE_MS)

    override suspend fun setNudgeMs(ms: Int) {
        context.listenPartyStore.edit { it[nudgeKey] = ms }
    }
}

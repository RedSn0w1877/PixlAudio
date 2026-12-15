package com.theveloper.pixelplay.data.social

import androidx.media3.common.MediaItem
import com.theveloper.pixelplay.data.spotify.SpotifyAuthManager
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.spotify.SpotifyResult
import com.theveloper.pixelplay.data.spotify.connect.ConnectTrack
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnect
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * Keeps the listener's status playlist current, so PixlAudio friends see what they play and
 * this week's minutes (no server: the playlist's description is the status, see [StatusCodec]).
 *
 * When it writes (never more than one request in flight, nothing when the text is unchanged):
 * - a new song, once it has played [SONG_SETTLE_MS] (fast skipping writes nothing);
 * - a pause that lasts [PAUSE_SETTLE_MS] (the status turns into "Last played");
 * - every [REFRESH_MS] while playing, for the minutes.
 *
 * Nothing is written while sharing is off, Spotify is signed out, or a private session runs.
 * Failures are silent and retried on the next trigger.
 */
@Singleton
class StatusPublisher @Inject constructor(
    private val spotify: SpotifyRepository,
    private val auth: SpotifyAuthManager,
    private val settings: ListeningShareSettings,
    private val myWeek: MyWeekRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writeMutex = Mutex()

    private data class Now(val songId: String, val title: String, val artist: String, val trackId: String?)

    private var allowed = false
    private var current: Now? = null
    private var isPlaying = false
    private var pending: Job? = null
    private var refresher: Job? = null
    private var lastWritten: String? = null

    private val _myMinutes = MutableStateFlow<Int?>(null)
    /** This week's minutes as last computed (the Friends screen's own row). */
    val myMinutes: StateFlow<Int?> = _myMinutes.asStateFlow()

    /** The link friends open (or paste into PixlAudio) to follow this listener. */
    val shareLink: StateFlow<String?> get() = _shareLink
    private val _shareLink = MutableStateFlow(settings.statusPlaylistId.value?.let(::linkFor))

    /** Sharing switch on, signed in, not private. */
    fun setAllowed(value: Boolean) {
        if (allowed == value) return
        allowed = value
        if (value) schedule(0L) else { pending?.cancel(); refresher?.cancel() }
    }

    /** The local player, on every play/pause, track change and seek (main thread). */
    fun onPlayback(item: MediaItem?, playing: Boolean) {
        val next = item?.takeIf { it.mediaId.isNotBlank() }?.let { mi ->
            val track = ConnectTrack.from(mi)
            Now(mi.mediaId, track.title, track.artist, SpotifyConnect.directUri(track.spotifyId)?.let { track.spotifyId })
        }
        val songChanged = next?.songId != current?.songId
        val playChanged = playing != isPlaying
        if (next != null) current = next
        isPlaying = playing && next != null
        if (!allowed) return
        when {
            songChanged && isPlaying -> schedule(SONG_SETTLE_MS)
            playChanged && !isPlaying -> schedule(PAUSE_SETTLE_MS)
            playChanged && isPlaying -> schedule(SONG_SETTLE_MS)
        }
        if (isPlaying) startRefresher() else refresher?.cancel()
    }

    private fun schedule(delayMs: Long) {
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            publish()
        }
    }

    private fun startRefresher() {
        if (refresher?.isActive == true) return
        refresher = scope.launch {
            while (isActive) {
                delay(REFRESH_MS)
                if (isPlaying && allowed) publish()
            }
        }
    }

    /** Creates the status playlist if needed and returns its share link (Friends: "Invite a friend"). */
    suspend fun ensureCreated(): String? {
        settings.statusPlaylistId.value?.let { return linkFor(it) }
        if (!auth.isLoggedIn.value) return null
        publish(force = true)
        return settings.statusPlaylistId.value?.let(::linkFor)
    }

    /** Writes the status now (also refreshes [myMinutes]). */
    suspend fun publish(force: Boolean = false) {
        if ((!allowed && !force) || !auth.isLoggedIn.value) return
        if (auth.missingScopes(SpotifyAuthManager.STATUS_SCOPES)?.isNotEmpty() == true) return
        writeMutex.withLock {
            val now = System.currentTimeMillis()
            val minutes = myWeek.minutesThisWeek(now)
            _myMinutes.value = minutes
            val song = current
            val text = StatusCodec.encode(
                ListeningStatus(
                    weekKey = WeekKey.of(now),
                    weekMinutes = minutes,
                    title = song?.title?.ifBlank { null },
                    artist = song?.artist?.ifBlank { null },
                    trackId = song?.trackId,
                    updatedAtSec = now / 1000L,
                    isPlaying = isPlaying
                )
            )
            val id = settings.statusPlaylistId.value
            if (id == null) {
                when (val created = spotify.createStatusPlaylist(StatusCodec.STATUS_PLAYLIST_NAME, text)) {
                    is SpotifyResult.Ok -> created.body.id?.let { newId ->
                        settings.setStatusPlaylistId(newId)
                        _shareLink.value = linkFor(newId)
                        lastWritten = text
                    }
                    else -> Timber.tag(TAG).w("status playlist not created: %s", created)
                }
                return
            }
            // Only the timestamp changed: not worth a request unless the refresh is due.
            if (!force && lastWritten != null && sameExceptTime(lastWritten!!, text)) return
            when (val result = spotify.updatePlaylistDescription(id, text)) {
                is SpotifyResult.Ok -> lastWritten = text
                is SpotifyResult.NotFound, is SpotifyResult.Forbidden -> {
                    // Deleted in Spotify, or another account signed in: make a new one next time.
                    settings.setStatusPlaylistId(null)
                    _shareLink.value = null
                    lastWritten = null
                }
                else -> Timber.tag(TAG).w("status not written: %s", result)
            }
        }
    }

    /** This week's minutes for the listener's own eyes (Home, Friends), whether or not sharing is on. Writes nothing. */
    suspend fun refreshMyMinutes() {
        if (!auth.isLoggedIn.value) return
        runCatching { myWeek.minutesThisWeek(System.currentTimeMillis()) }
            .onSuccess { _myMinutes.value = it }
            .onFailure { Timber.tag(TAG).w(it, "week minutes not read") }
    }

    /** Signed out of Spotify. */
    fun onSignedOut() {
        pending?.cancel()
        refresher?.cancel()
        lastWritten = null
        _shareLink.value = null
        _myMinutes.value = null
    }

    private fun sameExceptTime(a: String, b: String): Boolean =
        a.replace(TIME_FIELD, "") == b.replace(TIME_FIELD, "")

    companion object {
        private const val TAG = "StatusPublisher"
        const val SONG_SETTLE_MS = 10_000L
        const val PAUSE_SETTLE_MS = 60_000L
        const val REFRESH_MS = 5 * 60_000L
        private val TIME_FIELD = Regex(" s=\\d+")

        fun linkFor(playlistId: String): String = "https://open.spotify.com/playlist/$playlistId"
    }
}

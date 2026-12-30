package com.theveloper.pixelplay.data.social

import androidx.media3.common.MediaItem
import com.theveloper.pixelplay.data.social.web.Backoff
import com.theveloper.pixelplay.data.spotify.SpotifyAuthManager
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.spotify.SpotifyResult
import com.theveloper.pixelplay.data.spotify.connect.ConnectTrack
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnect
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Keeps the listener's status playlist current, so PixlAudio friends see what they play and
 * this week's minutes (no server: the playlist's description is the status, see [StatusCodec]).
 *
 * When it writes (never more than one request in flight, nothing when the text is unchanged):
 * - a new song, once it has played [SONG_SETTLE_MS] (fast skipping writes nothing);
 * - a pause that lasts [PAUSE_SETTLE_MS] (the status turns into "Last played");
 * - every [REFRESH_MS] while playing, for the minutes and to say it is still true.
 *
 * Nothing is written while sharing is off, Spotify is signed out, or a private session runs, with one
 * exception: if friends were last told that a song plays, they are told that it stopped, and nothing
 * else ([takeBackPlaying]). A write that fails is tried again with growing waits, always with what is
 * true by then.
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
    /** Requests to write; those that arrive while one is under way become a single next one. */
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val backoff = Backoff(baseMs = 20_000L, maxMs = 10 * 60_000L)

    private data class Now(val songId: String, val title: String, val artist: String, val trackId: String?)

    private var allowed = false
    /** What sounds right now, shared or not; null when nothing does. */
    private var playing: Now? = null
    /** The song friends may see, and when it was last heard. Only moves while sharing is allowed, so nothing from a private session ends up here. */
    private var shown: Now? = null
    private var shownAtMs = 0L
    private var pending: Job? = null
    private var refresher: Job? = null
    private var retry: Job? = null
    private var takeBack: Job? = null
    private var failures = 0
    /** Rounds in a row in which Spotify had nothing to write into behind the link friends hold. */
    private var refusals: Int by settings::statusPlaylistRefusals

    /** Runs from the first refusal on. Until it is over the playlist isn't given up, however many songs are skipped meanwhile. */
    private var patience: Job? = null
    private var lastWritten: String? = null
    private var lastWrittenAtMs = 0L

    private val _myMinutes = MutableStateFlow<Int?>(null)
    /** This week's minutes as last computed (the Friends screen's own row). */
    val myMinutes: StateFlow<Int?> = _myMinutes.asStateFlow()

    /** The link friends open (or paste into PixlAudio) to follow this listener. */
    val shareLink: StateFlow<String?> get() = _shareLink
    private val _shareLink = MutableStateFlow(settings.statusPlaylistId.value?.let(::linkFor))

    init {
        // What friends read last, from an earlier run: opening the app must not blank out "Last played".
        settings.lastStatus()?.let(StatusCodec::decode)?.let { last ->
            if (last.title != null) shown = Now("", last.title, last.artist.orEmpty(), last.trackId)
            shownAtMs = last.updatedAtSec * 1000L
        }
        scope.launch {
            // Outside the jobs that are cancelled on every skip: a request already sent is always finished.
            for (request in requests) {
                try {
                    publish()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.tag(TAG).w(e, "status not written")
                    settle(done = false)
                }
            }
        }
    }

    /** Sharing switch on, signed in, not private. */
    fun setAllowed(value: Boolean) {
        if (allowed == value) return
        allowed = value
        if (value) {
            show(playing)
            schedule(0L)
            if (playing != null) startRefresher()
        } else {
            stopWriting()
            takeBackPlaying()
        }
    }

    /** The playback service is going away, and the process may be frozen right after: no time to wait and see. */
    fun onPlaybackEnded() {
        if (playing != null) shownAtMs = System.currentTimeMillis()
        playing = null
        stopWriting()
        takeBackPlaying()
    }

    /**
     * Friends must not see a song "playing" that isn't any more, or that is nobody's business now. Repeats what they
     * read last with only "playing" taken out, so nothing new is told.
     */
    private fun takeBackPlaying() {
        if (takeBack?.isActive == true) return
        takeBack = scope.launch {
            for (attempt in 1..TAKE_BACK_TRIES) {
                // Behind a write that is still under way: that one may be the "playing" to take back.
                val done = writeMutex.withLock {
                    // Sharing again: the ordinary writes say what is true.
                    if (allowed && playing != null) return@withLock true
                    val text = stoppedVersionOf(lastWritten ?: settings.lastStatus(), System.currentTimeMillis()) ?: return@withLock true
                    val id = settings.statusPlaylistId.value ?: return@withLock true
                    if (!auth.isLoggedIn.value) return@withLock true
                    withContext(NonCancellable) {
                        (spotify.updatePlaylistDescription(id, text) is SpotifyResult.Ok).also {
                            if (it) {
                                written(text, System.currentTimeMillis())
                                for (other in settings.otherStatusPlaylists) spotify.updatePlaylistDescription(other, text)
                            }
                        }
                    }
                }
                if (done) break
                delay(backoff.delayMs(attempt))
            }
        }
    }

    /** The local player, on every play/pause, track change and seek (main thread). */
    fun onPlayback(item: MediaItem?, isPlaying: Boolean) {
        // A song that is only lined up hasn't been played: friends keep seeing the last one that was.
        val next = item?.takeIf { isPlaying && it.mediaId.isNotBlank() }?.let { mi ->
            val track = ConnectTrack.from(mi)
            Now(mi.mediaId, track.title, track.artist, SpotifyConnect.directUri(track.spotifyId)?.let { track.spotifyId })
        }
        val before = playing
        playing = next
        if (!allowed) return
        if (before != null && next == null) shownAtMs = System.currentTimeMillis()
        show(next)
        when {
            next != null && next.songId != before?.songId -> schedule(SONG_SETTLE_MS)
            next == null && before != null -> schedule(PAUSE_SETTLE_MS)
        }
        if (next != null) startRefresher() else refresher?.cancel()
    }

    private fun show(song: Now?) {
        shown = song ?: return
        shownAtMs = System.currentTimeMillis()
    }

    private fun schedule(delayMs: Long) {
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            requests.trySend(Unit)
        }
    }

    private fun startRefresher() {
        if (refresher?.isActive == true) return
        refresher = scope.launch {
            while (true) {
                delay(REFRESH_MS)
                if (playing != null && allowed) requests.trySend(Unit)
            }
        }
    }

    private fun stopWriting() {
        pending?.cancel()
        refresher?.cancel()
        retry?.cancel()
        requests.tryReceive()
    }

    /** Creates the status playlist if needed and returns its share link (Friends: "Invite a friend"). Null while there is none that works. */
    suspend fun ensureCreated(): String? {
        // While Spotify has nothing behind the link it is no invite: whoever pastes it is told so.
        if (refusals == 0) settings.statusPlaylistId.value?.let { return linkFor(it) }
        if (!auth.isLoggedIn.value) return null
        publish(force = true)
        return settings.statusPlaylistId.value?.takeIf { refusals == 0 }?.let(::linkFor)
    }

    /** Writes the status now (also refreshes [myMinutes]). */
    suspend fun publish(force: Boolean = false) {
        if (!mayWrite(force)) return
        withContext(Dispatchers.Main.immediate) {
            writeMutex.withLock {
                val minutes = myWeek.minutesThisWeek(System.currentTimeMillis())
                _myMinutes.value = minutes
                // Sharing may have been switched off (or a private session begun) while the minutes were counted.
                if (!mayWrite(force)) return@withLock
                // Opened before anything was ever shared: nothing to say yet.
                if (shown == null && !force && settings.statusPlaylistId.value != null) return@withLock
                val now = System.currentTimeMillis()
                val text = statusText(minutes, now)
                // Whoever asked may leave; a playlist that was made must not be forgotten.
                val done = withContext(NonCancellable) { write(text, now, force) }
                settle(done)
            }
        }
    }

    private fun mayWrite(force: Boolean): Boolean = (allowed || force) && auth.isLoggedIn.value &&
        auth.missingScopes(SpotifyAuthManager.STATUS_SCOPES)?.isNotEmpty() != true

    private fun statusText(minutes: Int, now: Long): String {
        val live = allowed && playing != null
        if (live) shownAtMs = now
        return StatusCodec.encode(
            ListeningStatus(
                weekKey = WeekKey.of(now),
                weekMinutes = minutes,
                title = shown?.title?.ifBlank { null },
                artist = shown?.artist?.ifBlank { null },
                trackId = shown?.trackId,
                updatedAtSec = shownAtMs / 1000L,
                isPlaying = live
            )
        )
    }

    /** What came of writing into one of the listener's status playlists. */
    private enum class Answer { TAKEN, REFUSED, LOCKED, NOT_OURS, NONE }

    /** True when friends can read [text] (or had it already). [tried]: playlists given up in this round. */
    private suspend fun write(text: String, now: Long, force: Boolean, tried: Set<String> = emptySet()): Boolean {
        val id = settings.statusPlaylistId.value ?: when (val own = spotify.findOwnPlaylists(StatusCodec::isStatusPlaylist)) {
            // Reinstalled, or the answer to an earlier "create" got lost: friends already follow that one. It may have been
            // deleted and restored since, so it is treated like one that was gone until the first write has gone through.
            is SpotifyResult.Ok -> own.body.firstOrNull { it !in settings.lostStatusPlaylists && it !in tried }
                ?.also { adopt(it); refusals = 1 }
            is SpotifyResult.Forbidden -> null
            else -> return false.also { Timber.tag(TAG).w("own playlists not read: %s", own) }
        } ?: return create(text, now)

        if (!force && lastWritten?.let { saysTheSame(it, text) } == true && (playing == null || now - lastWrittenAtMs < REFRESH_MS / 2)) return true
        when (writeTo(id, text)) {
            Answer.TAKEN -> {
                refusals = 0
                patience = null
                written(text, now)
                writeToOthers(text, now, lookNow = force)
                return true
            }
            Answer.NONE -> return false
            // Friends hold this one's link, and Spotify loses sight of a playlist now and then: never given up on one answer,
            // nor on a handful within a minute (skipped songs, "Invite a friend" tapped again).
            Answer.REFUSED -> {
                if (refusals < GIVE_UP_AFTER || patience?.isActive == true) return false
                letGo(id, friendsHoldIt = true)
            }
            // Back, but not for this sign-in to change: waiting wouldn't help.
            Answer.LOCKED -> letGo(id, friendsHoldIt = true)
            Answer.NOT_OURS -> letGo(id, friendsHoldIt = false)
        }
        return write(text, now, force, tried + id)
    }

    /**
     * Writes [text] into one status playlist. One that was deleted in Spotify is taken back first: the same playlist then
     * carries on, under the link friends already have.
     */
    private suspend fun writeTo(id: String, text: String): Answer {
        // Spotify gives a deleted playlist back as a private one, which no friend can open.
        val wasGone = id in settings.lostStatusPlaylists || (refusals > 0 && id == settings.statusPlaylistId.value)
        val refusal = spotify.updatePlaylistDescription(id, text, makePublic = wasGone)
        when (refusal) {
            is SpotifyResult.Ok -> return Answer.TAKEN
            is SpotifyResult.NotFound, is SpotifyResult.Forbidden -> Unit
            else -> return Answer.NONE.also { Timber.tag(TAG).w("status not written: %s", refusal) }
        }
        val meta = spotify.fetchPlaylistMeta(id)
        val owner = (meta as? SpotifyResult.Ok)?.body?.owner?.id
        val me = owner?.let { spotify.myUserId() }
        if (owner != null && me != null && owner != me) {
            Timber.tag(TAG).w("status not written: %s. The playlist is another account's", refusal)
            return Answer.NOT_OURS
        }
        // What a deleted one looks like: nobody can read it any more.
        val gone = refusal is SpotifyResult.NotFound && meta is SpotifyResult.NotFound
        if (gone && id == settings.statusPlaylistId.value) {
            // Noted before it is taken back: should the next call fail, the next round still has to make it public.
            refusals++
            if (patience == null) patience = scope.launch { delay(PATIENCE_MS) }
        }
        // Only then: anything else may be another account's, and saving that would put it into this listener's library.
        val restored = if (gone) spotify.restorePlaylist(id) else null
        val again = spotify.updatePlaylistDescription(id, text, makePublic = wasGone || restored != null)
        Timber.tag(TAG).w(
            "status not written: %s. Playlist there: %s, taken back: %s, written then: %s",
            refusal, said(meta), restored?.let(::said) ?: "not tried", said(again)
        )
        return when (again) {
            is SpotifyResult.Ok -> Answer.TAKEN
            is SpotifyResult.NotFound -> if (gone) Answer.REFUSED else Answer.NONE
            // It was gone and is back as a private one, which an older sign-in may not change: another one takes over.
            is SpotifyResult.Forbidden -> if (restored != null || (wasGone && owner != null)) Answer.LOCKED else Answer.NONE
            // Refused for another reason (the account isn't on the app's list, say): a new playlist wouldn't fare better.
            else -> Answer.NONE
        }
    }

    /** How a call ended, for the log; never what it brought (a status names a song). */
    private fun said(result: SpotifyResult<*>): String = if (result is SpotifyResult.Ok) "yes" else "no ($result)"

    /**
     * Friends may hold the link of another status playlist of the listener's: earlier builds made a new one after a single
     * refusal. They all say the same. Now and then the library is searched for them, and one that was lost is tried again: a
     * deleted playlist can also be restored on Spotify's account page.
     */
    private suspend fun writeToOthers(text: String, now: Long, lookNow: Boolean) {
        var known = settings.otherStatusPlaylists
        if (lookNow || now - settings.othersCheckedAtMs !in 0L until OTHERS_EVERY_MS) {
            // Noted first: a library that can't be read isn't asked again with every song.
            settings.othersCheckedAtMs = now
            (spotify.findOwnPlaylists(StatusCodec::isStatusPlaylist) as? SpotifyResult.Ok)?.body?.let { own ->
                val back = settings.lostStatusPlaylists.filter { writeTo(it, text) == Answer.TAKEN }
                known = known + back
                settings.lostStatusPlaylists -= back.toSet()
                if (back.isNotEmpty() && settings.lostStatusPlaylists.isEmpty()) settings.setInviteAgain(false)
                settings.otherStatusPlaylists = own - settings.lostStatusPlaylists.toSet() + back - settings.statusPlaylistId.value.orEmpty()
            }
        }
        for (id in settings.otherStatusPlaylists) {
            // One that has just turned up may have been restored by hand, and is private then.
            val isNew = id !in known
            val result = spotify.updatePlaylistDescription(id, text, makePublic = isNew)
            // Deleted by the listener since: that stays as they left it. A new one that couldn't be opened to friends (by an
            // older sign-in, say) is new again at the next search.
            if (result is SpotifyResult.NotFound || (isNew && result !is SpotifyResult.Ok)) settings.otherStatusPlaylists -= id
        }
    }

    /** Nothing can be written into [id] any more: another playlist takes over. Its id is kept when friends hold the link. */
    private fun letGo(id: String, friendsHoldIt: Boolean) {
        Timber.tag(TAG).w("status playlist lost; another one takes over")
        refusals = 0
        patience = null
        settings.setStatusPlaylistId(null)
        _shareLink.value = null
        lastWritten = null
        if (friendsHoldIt) {
            settings.lostStatusPlaylists += id
        } else {
            // Another account signed in: the first one's links are none of its business.
            settings.lostStatusPlaylists = emptyList()
            settings.otherStatusPlaylists = emptyList()
            settings.othersCheckedAtMs = 0L
        }
        settings.setInviteAgain(friendsHoldIt)
    }

    private suspend fun create(text: String, now: Long): Boolean =
        when (val created = spotify.createStatusPlaylist(StatusCodec.STATUS_PLAYLIST_NAME, text)) {
            is SpotifyResult.Ok -> created.body.id?.let { id ->
                adopt(id)
                written(text, now)
                true
            } ?: false
            else -> false.also { Timber.tag(TAG).w("status playlist not created: %s", created) }
        }

    private fun adopt(playlistId: String) {
        com.theveloper.pixelplay.data.diagnostics.DiagnosticsLog.event(TAG, "friends' link leads to another playlist from now on")
        settings.setStatusPlaylistId(playlistId)
        _shareLink.value = linkFor(playlistId)
    }

    private fun written(text: String, now: Long) {
        lastWritten = text
        lastWrittenAtMs = now
        settings.setLastStatus(text)
    }

    private fun settle(done: Boolean) {
        retry?.cancel()
        if (done) {
            failures = 0
            return
        }
        failures++
        if (!allowed) return
        retry = scope.launch {
            delay(backoff.delayMs(failures))
            requests.trySend(Unit)
        }
    }

    /** This week's minutes for the listener's own eyes (Home, Friends), whether or not sharing is on. Writes nothing. */
    suspend fun refreshMyMinutes() {
        if (!auth.isLoggedIn.value) return
        try {
            _myMinutes.value = myWeek.minutesThisWeek(System.currentTimeMillis())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "week minutes not read")
        }
    }

    /** Signed out of Spotify (also on the way to signing in again, so the playlist's id stays: see [writeTo]). */
    fun onSignedOut() {
        stopWriting()
        failures = 0
        lastWritten = null
        // The next sign-in may be allowed to change the ones that were lost to this one.
        settings.othersCheckedAtMs = 0L
        _myMinutes.value = null
    }

    companion object {
        private const val TAG = "StatusPublisher"
        const val SONG_SETTLE_MS = 10_000L
        const val PAUSE_SETTLE_MS = 60_000L
        const val REFRESH_MS = 5 * 60_000L
        private const val TAKE_BACK_TRIES = 4
        /** Refused this many rounds in a row and for [PATIENCE_MS], a status playlist counts as lost (about ten minutes). */
        private const val GIVE_UP_AFTER = 6
        private const val PATIENCE_MS = 8 * 60_000L
        private const val OTHERS_EVERY_MS = 6 * 60 * 60_000L
        private val TIME_FIELD = Regex(" s=\\d+")

        /** [lastStatus] with the song stopped at [nowMs]; null when it doesn't say that one plays. */
        internal fun stoppedVersionOf(lastStatus: String?, nowMs: Long): String? {
            val last = lastStatus?.let(StatusCodec::decode)?.takeIf { it.isPlaying } ?: return null
            return StatusCodec.encode(last.copy(isPlaying = false, updatedAtSec = nowMs / 1000L))
        }

        /** Two statuses that differ at most in their time. */
        internal fun saysTheSame(a: String, b: String): Boolean =
            a.replace(TIME_FIELD, "") == b.replace(TIME_FIELD, "")

        fun linkFor(playlistId: String): String = "https://open.spotify.com/playlist/$playlistId"
    }
}

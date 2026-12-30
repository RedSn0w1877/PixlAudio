package com.theveloper.pixelplay.data.social

import com.theveloper.pixelplay.data.social.web.FriendFeed
import com.theveloper.pixelplay.data.social.web.FriendFeedDiagnosticStage
import com.theveloper.pixelplay.data.social.web.FriendFeedDiagnostics
import com.theveloper.pixelplay.data.social.web.FriendFeedState
import com.theveloper.pixelplay.data.social.web.SpotifyFriendFeed
import com.theveloper.pixelplay.data.social.web.SpotifyWebSession
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.spotify.SpotifyResult
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What adding a friend from an invite link came to. */
enum class AddFriendResult { ADDED, ALREADY_THERE, NOT_A_LINK, NOT_PIXLAUDIO, IS_ME, OFFLINE }

/**
 * Friends: Spotify's friend feed ([SpotifyFriendFeed], which looks after itself while a surface is
 * visible) plus PixlAudio friends' status playlists ([FriendsStore], read by [refreshStatuses]
 * about every minute while visible), merged by [FriendsMerge]. Nothing runs in the background.
 */
@Singleton
class FriendsRepository @Inject constructor(
    private val spotifyFeed: SpotifyFriendFeed,
    private val webSession: SpotifyWebSession,
    private val diagnostics: Provider<FriendFeedDiagnostics>,
    private val store: FriendsStore,
    private val spotify: SpotifyRepository,
) {
    private val statusMutex = Mutex()
    private var statusesReadAtMs = 0L

    /** Spotify's friend feed: who plays what, where it stands, and how old it is. */
    val feed: StateFlow<FriendFeed> = spotifyFeed.feed

    /** Last friend-feed result for Developer Mode diagnostics only. */
    val lastFeedDiagnostic: StateFlow<String?> = spotifyFeed.lastResult

    val pixlFriends: StateFlow<List<PixlFriend>> = store.friends

    /** [surface] shows friends now (or stops): Spotify's feed is only kept fresh while one does. */
    fun setVisible(surface: Any, visible: Boolean) = spotifyFeed.setVisible(surface, visible)

    /** "Try again". */
    fun retryFeed() = spotifyFeed.kick()

    /** Runs the stage-by-stage friend-feed check (Developer Mode only). */
    suspend fun diagnoseFeed(): List<FriendFeedDiagnosticStage> = diagnostics.get().run()

    /** Reads every PixlAudio friend's status playlist, unless that was done moments ago (Home and Friends both ask). */
    suspend fun refreshStatuses(force: Boolean = false) = statusMutex.withLock {
        val startedAt = System.currentTimeMillis()
        if (!force && startedAt - statusesReadAtMs in 0 until STATUSES_FRESH_MS) return@withLock
        var serverErrors = 0
        for (friend in store.friends.value) {
            val meta = when (val result = spotify.fetchPlaylistMeta(friend.playlistId)) {
                is SpotifyResult.Ok -> result.body.also { serverErrors = 0 }
                // This one can't be read; the others may.
                is SpotifyResult.NotFound, is SpotifyResult.Forbidden, is SpotifyResult.BadRequest -> continue
                // So can a server error be about one playlist. Two in a row are about Spotify.
                is SpotifyResult.ServerError -> if (++serverErrors < 2) continue else return@withLock
                // No connection, a pause Spotify asked for, no sign-in: the rest would fail the same way.
                else -> return@withLock
            }
            val read = StatusCodec.decode(meta.description)
            store.update(
                friend.copy(
                    userId = meta.owner?.id ?: friend.userId,
                    name = meta.owner?.displayName?.takeIf { it.isNotBlank() } ?: friend.name,
                    status = newerStatus(friend.status, read),
                    readAtMs = System.currentTimeMillis()
                )
            )
        }
        statusesReadAtMs = startedAt
    }

    /** "Add friend": a pasted or shared status link. Checks it really is a PixlAudio status. */
    suspend fun addFriend(input: String): AddFriendResult {
        val id = FriendsStore.parsePlaylistId(input) ?: return AddFriendResult.NOT_A_LINK
        if (store.friends.value.any { it.playlistId == id }) return AddFriendResult.ALREADY_THERE
        val meta = when (val r = spotify.fetchPlaylistMeta(id)) {
            is SpotifyResult.Ok -> r.body
            is SpotifyResult.NotFound, is SpotifyResult.Forbidden, is SpotifyResult.BadRequest -> return AddFriendResult.NOT_PIXLAUDIO
            else -> return AddFriendResult.OFFLINE
        }
        if (!StatusCodec.isStatusPlaylist(meta.name, meta.description)) return AddFriendResult.NOT_PIXLAUDIO
        val me = spotify.myUserId()
        if (me != null && meta.owner?.id == me) return AddFriendResult.IS_ME
        val added = store.add(
            PixlFriend(
                playlistId = id,
                userId = meta.owner?.id,
                name = meta.owner?.displayName?.takeIf { it.isNotBlank() },
                status = StatusCodec.decode(meta.description),
                readAtMs = System.currentTimeMillis()
            )
        )
        return if (added) AddFriendResult.ADDED else AddFriendResult.ALREADY_THERE
    }

    fun removeFriend(playlistId: String) = store.remove(playlistId)

    suspend fun myUserId(): String? = spotify.myUserId()

    /** The sign-in for Spotify's friend feed was given up. Main thread. */
    fun disconnectFeed() {
        webSession.disconnect()
        spotifyFeed.onSignedOut()
    }

    /**
     * A completed web sign-in: kept, and used at once, so friends are there when the sign-in screen
     * closes. False only when Spotify itself refused it (an old cookie); no answer counts as fine.
     */
    suspend fun connectFeed(spDc: String): Boolean {
        webSession.signIn(spDc)
        return spotifyFeed.signedIn() != FriendFeedState.EXPIRED
    }

    internal companion object {
        const val STATUSES_FRESH_MS = 20_000L

        /** Spotify can serve a playlist's previous description for a moment after a write: never step back. */
        fun newerStatus(held: ListeningStatus?, read: ListeningStatus?): ListeningStatus? = when {
            read == null -> held
            held == null -> read
            read.weekKey < held.weekKey -> held
            read.weekKey == held.weekKey && read.updatedAtSec < held.updatedAtSec -> held
            else -> read
        }
    }
}

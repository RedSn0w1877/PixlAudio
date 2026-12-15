package com.theveloper.pixelplay.data.social

import com.theveloper.pixelplay.data.social.web.FriendFeedDiagnosticStage
import com.theveloper.pixelplay.data.social.web.FriendFeedResult
import com.theveloper.pixelplay.data.social.web.SpotifyBuddy
import com.theveloper.pixelplay.data.social.web.SpotifyBuddyListClient
import com.theveloper.pixelplay.data.social.web.SpotifyWebSession
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.spotify.SpotifyResult
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How Spotify's friend feed stands; the screen turns this into one calm line or a sign-in card. */
enum class FriendFeedState { NOT_CONNECTED, CONNECTED, EXPIRED }

/** What adding a friend from an invite link came to. */
enum class AddFriendResult { ADDED, ALREADY_THERE, NOT_A_LINK, NOT_PIXLAUDIO, IS_ME, OFFLINE }

/**
 * Friends: Spotify's friend feed ([SpotifyBuddyListClient]) plus PixlAudio friends' status
 * playlists ([FriendsStore]), merged by [FriendsMerge]. The screen polls while it is visible
 * ([refreshFeed] about every 30 s, [refreshStatuses] about every 60 s); nothing polls in the
 * background. The last good answers stay until a newer one arrives, so a failed refresh only
 * makes the "updated" time older.
 */
@Singleton
class FriendsRepository @Inject constructor(
    private val feed: SpotifyBuddyListClient,
    private val webSession: SpotifyWebSession,
    private val store: FriendsStore,
    private val spotify: SpotifyRepository,
) {
    private val statusMutex = Mutex()

    private val _buddies = MutableStateFlow<List<SpotifyBuddy>>(emptyList())
    val buddies: StateFlow<List<SpotifyBuddy>> = _buddies.asStateFlow()

    private val _feedUpdatedAtMs = MutableStateFlow(0L)
    val feedUpdatedAtMs: StateFlow<Long> = _feedUpdatedAtMs.asStateFlow()

    private val _feedConnectedRevision = MutableStateFlow(0L)
    /** Bumped each time a new web-session sign-in completes so visible screens refresh at once. */
    val feedConnectedRevision: StateFlow<Long> = _feedConnectedRevision.asStateFlow()

    private val _lastFeedDiagnostic = MutableStateFlow<String?>(null)
    /** Last friend-feed result for Developer Mode diagnostics only. */
    val lastFeedDiagnostic: StateFlow<String?> = _lastFeedDiagnostic.asStateFlow()

    val pixlFriends: StateFlow<List<PixlFriend>> = store.friends

    fun feedState(): FriendFeedState = when {
        !webSession.isConnected.value -> FriendFeedState.NOT_CONNECTED
        webSession.expired.value -> FriendFeedState.EXPIRED
        else -> FriendFeedState.CONNECTED
    }

    suspend fun refreshFeed() {
        when (val result = feed.friends()) {
            is FriendFeedResult.Ok -> {
                _buddies.value = result.friends
                _feedUpdatedAtMs.value = System.currentTimeMillis()
                _lastFeedDiagnostic.value = "OK (${result.friends.size} friends)"
            }
            FriendFeedResult.NotConnected -> {
                _buddies.value = emptyList()
                _lastFeedDiagnostic.value = "Not connected"
            }
            FriendFeedResult.Expired -> {
                _lastFeedDiagnostic.value = "Session expired"
            }
            is FriendFeedResult.Failed -> {
                _lastFeedDiagnostic.value = "Failed: ${result.detail}"
            }
        }
    }

    /** Runs the stage-by-stage friend-feed check (Developer Mode only). */
    suspend fun diagnoseFeed(): List<FriendFeedDiagnosticStage> = feed.runDiagnostics()

    /** Reads every PixlAudio friend's status playlist. */
    suspend fun refreshStatuses() = statusMutex.withLock {
        for (friend in store.friends.value) {
            val meta = (spotify.fetchPlaylistMeta(friend.playlistId) as? SpotifyResult.Ok)?.body ?: continue
            val status = StatusCodec.decode(meta.description)
            store.update(
                friend.copy(
                    userId = meta.owner?.id ?: friend.userId,
                    name = meta.owner?.displayName?.takeIf { it.isNotBlank() } ?: friend.name,
                    status = status ?: friend.status,
                    readAtMs = System.currentTimeMillis()
                )
            )
        }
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
        store.add(id)
        store.update(
            PixlFriend(
                playlistId = id,
                userId = meta.owner?.id,
                name = meta.owner?.displayName?.takeIf { it.isNotBlank() },
                status = StatusCodec.decode(meta.description),
                readAtMs = System.currentTimeMillis()
            )
        )
        return AddFriendResult.ADDED
    }

    fun removeFriend(playlistId: String) = store.remove(playlistId)

    suspend fun myUserId(): String? = spotify.myUserId()

    /** The friend feed was signed out of. */
    fun disconnectFeed() {
        webSession.disconnect()
        feed.reset()
        _buddies.value = emptyList()
    }

    /** A new sign-in for the friend feed was captured. */
    fun onFeedConnected() {
        feed.reset()
        _feedConnectedRevision.value++
    }
}

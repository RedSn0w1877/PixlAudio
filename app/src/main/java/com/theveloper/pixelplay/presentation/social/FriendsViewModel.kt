package com.theveloper.pixelplay.presentation.social

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.social.AddFriendResult
import com.theveloper.pixelplay.data.social.FriendFeedState
import com.theveloper.pixelplay.data.social.FriendRow
import com.theveloper.pixelplay.data.social.FriendsMerge
import com.theveloper.pixelplay.data.social.FriendsRepository
import com.theveloper.pixelplay.data.social.LeaderboardEntry
import com.theveloper.pixelplay.data.social.ListeningShareSettings
import com.theveloper.pixelplay.data.social.StatusPublisher
import com.theveloper.pixelplay.data.social.WeekKey
import com.theveloper.pixelplay.data.social.web.SpotifyWebSession
import com.theveloper.pixelplay.data.spotify.SpotifyAuthManager
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.spotify.mirror.MirrorStatus
import com.theveloper.pixelplay.data.spotify.mirror.SpotifyMirror
import com.theveloper.pixelplay.presentation.spotify.auth.SpotifyLoginActivity
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The "Show what I play on Spotify" switch as the listener sees it. */
enum class SpotifySharing { OFF, GETTING_READY, ON, SHARING, NEEDS_RECONNECT, UNAVAILABLE }

@Immutable
data class FriendsUiState(
    val signedIn: Boolean = false,
    val leaderboard: ImmutableList<LeaderboardEntry> = persistentListOf(),
    val friends: ImmutableList<FriendRow> = persistentListOf(),
    val feed: FriendFeedState = FriendFeedState.NOT_CONNECTED,
    val hasPixlFriends: Boolean = false,
    val myMinutes: Int? = null,
    val sharing: SpotifySharing = SpotifySharing.OFF,
    val mirrorOnMobileData: Boolean = false,
    val shareStatus: Boolean = true,
    val statusNeedsReconnect: Boolean = false,
    val loaded: Boolean = false,
)

/**
 * The Friends screen: this week's minutes, who's listening now, and the listener's own sharing
 * switches. Polls only while the screen is visible ([onVisible]/[onHidden]).
 */
@HiltViewModel
class FriendsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val friends: FriendsRepository,
    private val publisher: StatusPublisher,
    private val settings: ListeningShareSettings,
    private val mirror: SpotifyMirror,
    private val auth: SpotifyAuthManager,
    private val webSession: SpotifyWebSession,
    private val spotifyRepository: SpotifyRepository,
    private val musicRepository: MusicRepository,
) : ViewModel() {

    private val myUserId = MutableStateFlow<String?>(null)
    private val gettingReady = MutableStateFlow(false)
    private val clock = MutableStateFlow(System.currentTimeMillis())
    private var pollJob: Job? = null

    private val _messages = MutableStateFlow<String?>(null)
    /** One calm line at a time (snackbar); null when there is nothing to say. */
    val messages: StateFlow<String?> = _messages.asStateFlow()

    private val rows = combine(friends.buddies, friends.pixlFriends, myUserId, clock) { buddies, pixl, me, now ->
        FriendsMerge.merge(buddies, pixl, now, WeekKey.of(now), me)
    }

    private val sharing = combine(settings.mirrorEnabled, mirror.status, gettingReady) { on, status, ready ->
        when {
            ready -> SpotifySharing.GETTING_READY
            !on -> SpotifySharing.OFF
            status == MirrorStatus.SHARING -> SpotifySharing.SHARING
            status == MirrorStatus.NEEDS_RECONNECT -> SpotifySharing.NEEDS_RECONNECT
            status == MirrorStatus.UNAVAILABLE -> SpotifySharing.UNAVAILABLE
            else -> SpotifySharing.ON
        }
    }

    private val switches = combine(settings.mirrorOnMobileData, settings.shareStatus, auth.grantedScopes) { mobile, share, granted ->
        Triple(mobile, share, granted)
    }

    val uiState: StateFlow<FriendsUiState> = combine(
        rows,
        publisher.myMinutes,
        sharing,
        switches,
        combine(auth.isLoggedIn, webSession.isConnected, webSession.expired) { a, b, c -> Triple(a, b, c) },
    ) { rowList, mine, share, (mobile, shareStatus, granted), (signedIn, _, _) ->
        val me = mine?.let { LeaderboardEntry("me", "You", null, it, isMe = true) }
        FriendsUiState(
            signedIn = signedIn,
            leaderboard = FriendsMerge.leaderboard(rowList, me).toImmutableList(),
            friends = rowList.filter { it.title != null }.toImmutableList(),
            feed = friends.feedState(),
            hasPixlFriends = rowList.any { it.onPixlAudio },
            myMinutes = mine,
            sharing = share,
            mirrorOnMobileData = mobile,
            shareStatus = shareStatus,
            statusNeedsReconnect = granted != null && SpotifyAuthManager.STATUS_SCOPES.any { it !in granted },
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FriendsUiState())

    /**
     * The screen is on: refresh now, then keep the feed and statuses fresh. [markOpened] is the full Friends screen: the first
     * visit there turns status sharing on (a public playlist). Home's Friends section only reads, so seeing Home never
     * publishes anything the listener did not ask for; inviting a friend does (it needs the link).
     */
    fun onVisible(markOpened: Boolean = true) {
        if (markOpened) settings.onFriendsOpened()
        if (pollJob?.isActive == true) {
            // Already polling (e.g. returning from web login without ON_PAUSE): kick an immediate feed read.
            viewModelScope.launch { friends.refreshFeed() }
            return
        }
        pollJob = viewModelScope.launch {
            if (auth.isLoggedIn.value && myUserId.value == null) {
                // Do not block the initial friend-feed poll on GET /v1/me.
                launch { myUserId.value = friends.myUserId() }
            }
            launch { publisher.refreshMyMinutes(); publisher.publish(force = false) }
            launch {
                var seen = friends.feedConnectedRevision.value
                friends.feedConnectedRevision.collect { rev ->
                    if (rev != seen) {
                        seen = rev
                        friends.refreshFeed()
                    }
                }
            }
            var tick = 0
            while (isActive) {
                clock.value = System.currentTimeMillis()
                if (tick % FEED_EVERY_TICKS == 0) launch { friends.refreshFeed() }
                if (tick % STATUS_EVERY_TICKS == 0) launch { friends.refreshStatuses() }
                tick++
                delay(TICK_MS)
            }
        }
    }

    fun onHidden() {
        pollJob?.cancel()
        pollJob = null
    }

    // ─── Your sharing ────────────────────────────────────────────────────────────────────

    fun setSpotifySharing(on: Boolean) {
        if (!on) {
            settings.setMirrorEnabled(false)
            return
        }
        if (settings.mirrorVerified.value) {
            settings.setMirrorEnabled(true)
            return
        }
        // First time on this phone: prove it plays silently before switching it on.
        viewModelScope.launch {
            gettingReady.value = true
            val report = runCatching { mirror.runSelfTest() }.getOrNull()
            gettingReady.value = false
            if (report?.passed == true) {
                settings.setMirrorEnabled(true)
            } else {
                settings.setMirrorEnabled(false)
                _messages.value = when {
                    report?.stages?.any { it.name == "Permissions" && !it.ok } == true -> "Reconnect Spotify first, then try again"
                    report?.stages?.any { it.name == "Spotify free on other devices" && !it.ok } == true ->
                        "Spotify is playing somewhere else right now. Try again when it stops"
                    else -> "This phone can't share to Spotify yet"
                }
            }
        }
    }

    fun setMirrorOnMobileData(on: Boolean) = settings.setMirrorOnMobileData(on)

    fun setShareStatus(on: Boolean) {
        settings.setShareStatus(on)
        if (on) viewModelScope.launch { publisher.publish(force = true) }
    }

    fun reconnectSpotify() {
        viewModelScope.launch {
            spotifyRepository.reauthorize()
            SpotifyLoginActivity.start(context)
        }
    }

    // ─── Friends ─────────────────────────────────────────────────────────────────────────

    /** "Invite a friend": the share sheet with this listener's status link. */
    fun invite(activityContext: Context) {
        viewModelScope.launch {
            val link = publisher.ensureCreated()
            if (link == null) {
                _messages.value = "Couldn't reach Spotify. Try again in a moment"
                return@launch
            }
            val text = "Add me on PixlAudio to see what I'm listening to: $link"
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            activityContext.startActivity(Intent.createChooser(send, "Invite a friend"))
        }
    }

    fun addFriend(input: String) {
        viewModelScope.launch {
            _messages.value = when (friends.addFriend(input)) {
                AddFriendResult.ADDED -> { friends.refreshStatuses(); "Friend added" }
                AddFriendResult.ALREADY_THERE -> "Already in your friends"
                AddFriendResult.NOT_A_LINK -> "That isn't a PixlAudio invite link"
                AddFriendResult.NOT_PIXLAUDIO -> "That link isn't a PixlAudio invite"
                AddFriendResult.IS_ME -> "That's your own invite link"
                AddFriendResult.OFFLINE -> "Couldn't reach Spotify. Try again in a moment"
            }
        }
    }

    fun removeFriend(row: FriendRow) {
        row.playlistId?.let(friends::removeFriend)
    }

    fun disconnectFeed() = friends.disconnectFeed()

    fun consumeMessage() {
        _messages.value = null
    }

    /** The song in the library when it is there already (plays at once); else null (search for it). */
    suspend fun librarySongFor(row: FriendRow): Song? {
        val id = row.trackId ?: return null
        val songId = SpotifyRepository.unifiedSongId(id).toString()
        return runCatching { musicRepository.getSongsByIds(listOf(songId)).first().firstOrNull() }.getOrNull()
    }

    private companion object {
        const val TICK_MS = 15_000L
        const val FEED_EVERY_TICKS = 2 // 30 s
        const val STATUS_EVERY_TICKS = 4 // 60 s
    }
}

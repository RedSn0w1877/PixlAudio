package com.theveloper.pixelplay.presentation.social

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.social.AddFriendResult
import com.theveloper.pixelplay.data.social.FriendRow
import com.theveloper.pixelplay.data.social.FriendsMerge
import com.theveloper.pixelplay.data.social.FriendsRepository
import com.theveloper.pixelplay.data.social.LeaderboardEntry
import com.theveloper.pixelplay.data.social.ListeningShareSettings
import com.theveloper.pixelplay.data.social.StatusPublisher
import com.theveloper.pixelplay.data.social.WeekKey
import com.theveloper.pixelplay.data.social.web.Backoff
import com.theveloper.pixelplay.data.social.web.FriendFeedState
import com.theveloper.pixelplay.data.social.web.SpacedTries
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The "Show what I play on Spotify" switch as the listener sees it. */
enum class SpotifySharing { OFF, GETTING_READY, ON, SHARING, NEEDS_RECONNECT, UNAVAILABLE }

@Immutable
data class FriendsUiState(
    /** The sign-in the library uses: also what the week's race, inviting and sharing need. */
    val signedIn: Boolean = false,
    val leaderboard: ImmutableList<LeaderboardEntry> = persistentListOf(),
    val friends: ImmutableList<FriendRow> = persistentListOf(),
    val feed: FriendFeedState = FriendFeedState.NOT_CONNECTED,
    /** Spotify's last good answer; 0 when there has been none. */
    val feedUpdatedAtMs: Long = 0L,
    val feedUpdating: Boolean = false,
    val hasPixlFriends: Boolean = false,
    val myMinutes: Int? = null,
    val sharing: SpotifySharing = SpotifySharing.OFF,
    val mirrorOnMobileData: Boolean = false,
    val shareStatus: Boolean = true,
    val statusNeedsReconnect: Boolean = false,
    /** Friends were sent another invite link than today's. */
    val inviteAgain: Boolean = false,
    val loaded: Boolean = false,
) {
    /** The friend feed has a sign-in of its own, so either one is enough for friends to be there. */
    val hasFriends: Boolean get() = signedIn || feed != FriendFeedState.NOT_CONNECTED
}

/**
 * The Friends screen: this week's minutes, who's listening now, and the listener's own sharing
 * switches. Everything is kept fresh only while the screen is visible ([onVisible]/[onHidden]);
 * Spotify's friend feed runs itself then ([FriendsRepository.setVisible]).
 */
@HiltViewModel
class FriendsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val friends: FriendsRepository,
    private val publisher: StatusPublisher,
    private val settings: ListeningShareSettings,
    private val mirror: SpotifyMirror,
    private val auth: SpotifyAuthManager,
    private val spotifyRepository: SpotifyRepository,
    private val musicRepository: MusicRepository,
) : ViewModel() {

    private val myUserId = MutableStateFlow<String?>(null)
    private val gettingReady = MutableStateFlow(false)
    private val clock = MutableStateFlow(System.currentTimeMillis())
    private var pollJob: Job? = null
    private var whoAmI: Job? = null
    private val whoAmITries = SpacedTries(Backoff(baseMs = 15_000L, maxMs = 10 * 60_000L))

    private val _messages = MutableStateFlow<String?>(null)
    /** One calm line at a time (snackbar); null when there is nothing to say. */
    val messages: StateFlow<String?> = _messages.asStateFlow()

    private val rows = combine(friends.feed, friends.pixlFriends, myUserId, clock) { feed, pixl, me, tick ->
        // The tick only moves a few times a minute; an answer newer than it must not look like the future.
        val now = maxOf(tick, System.currentTimeMillis())
        feed to FriendsMerge.merge(feed.buddies, pixl, now, WeekKey.of(now), me)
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

    private class OwnSwitches(val mobileData: Boolean, val shareStatus: Boolean, val granted: Set<String>?, val inviteAgain: Boolean)

    private val switches = combine(
        settings.mirrorOnMobileData, settings.shareStatus, auth.grantedScopes, settings.inviteAgain
    ) { mobile, share, granted, again -> OwnSwitches(mobile, share, granted, again) }

    val uiState: StateFlow<FriendsUiState> = combine(
        rows,
        publisher.myMinutes,
        sharing,
        switches,
        auth.isLoggedIn,
    ) { (feed, rowList), mine, share, own, signedIn ->
        val me = mine?.let { LeaderboardEntry("me", "You", null, it, isMe = true) }
        FriendsUiState(
            signedIn = signedIn,
            leaderboard = FriendsMerge.leaderboard(rowList, me).toImmutableList(),
            friends = rowList.filter { it.hasPlayed }.toImmutableList(),
            feed = feed.state,
            feedUpdatedAtMs = feed.updatedAtMs,
            feedUpdating = feed.updating,
            hasPixlFriends = rowList.any { it.onPixlAudio },
            myMinutes = mine,
            sharing = share,
            mirrorOnMobileData = own.mobileData,
            shareStatus = own.shareStatus,
            statusNeedsReconnect = own.granted != null && SpotifyAuthManager.STATUS_SCOPES.any { it !in own.granted },
            inviteAgain = own.inviteAgain,
            loaded = feed.ready,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FriendsUiState())

    init {
        viewModelScope.launch {
            // Perhaps another account: asked again, and at once.
            auth.isLoggedIn.drop(1).collect {
                whoAmI?.cancel()
                whoAmITries.reset()
                myUserId.value = null
            }
        }
    }

    /** The first letter of the listener's own name; empty without an account, null until it is read. */
    val initial: StateFlow<String?> = auth.isLoggedIn
        .map { signedIn -> if (signedIn) auth.accountName()?.takeIf { it.isNotBlank() }?.let(FriendsFormat::initial).orEmpty() else "" }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Without it the listener would be listed among their own friends. One lookup at a time, ever less often while it fails. */
    private fun lookUpMyself() {
        if (myUserId.value != null || whoAmI?.isActive == true || !whoAmITries.isDue) return
        whoAmI = viewModelScope.launch {
            val id = friends.myUserId()
            if (id != null) myUserId.value = id else whoAmITries.failed()
        }
    }

    /**
     * The screen is on: refresh now, then keep the feed and statuses fresh. [markOpened] is the full Friends screen: the first
     * visit there turns status sharing on (a public playlist). Home's Friends section only reads, so seeing Home never
     * publishes anything the listener did not ask for; inviting a friend does (it needs the link).
     */
    fun onVisible(markOpened: Boolean = true) {
        if (markOpened) settings.onFriendsOpened()
        friends.setVisible(this, true)
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            launch { publisher.refreshMyMinutes(); publisher.publish(force = false) }
            var tick = 0
            while (isActive) {
                clock.value = System.currentTimeMillis()
                if (auth.isLoggedIn.value) {
                    lookUpMyself()
                    if (tick % STATUS_EVERY_TICKS == 0) launch { friends.refreshStatuses() }
                    if (tick > 0 && tick % MINUTES_EVERY_TICKS == 0) launch { publisher.refreshMyMinutes() }
                }
                tick++
                delay(TICK_MS)
            }
        }
    }

    fun onHidden() {
        friends.setVisible(this, false)
        pollJob?.cancel()
        pollJob = null
    }

    override fun onCleared() = friends.setVisible(this, false)

    /** "Try again" on a feed that couldn't be reached. */
    fun retryFeed() = friends.retryFeed()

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
            val report = try {
                mirror.runSelfTest()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } finally {
                gettingReady.value = false
            }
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

    /** "Invite a friend": the share sheet with this listener's status link. [again]: tapped on the row that says the link has changed. */
    fun invite(activityContext: Context, again: Boolean = false) {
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
            // An invite to somebody new says nothing to those who have the old link.
            if (again) settings.setInviteAgain(false)
        }
    }

    fun addFriend(input: String) {
        viewModelScope.launch {
            _messages.value = when (friends.addFriend(input)) {
                AddFriendResult.ADDED -> "Friend added"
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

    /** Tapped before the song's details arrived. */
    fun songNotKnownYet() {
        _messages.value = "That song's details haven't arrived yet"
    }

    fun consumeMessage() {
        _messages.value = null
    }

    /** The song in the library when it is there already (plays at once); else null (search for it). */
    suspend fun librarySongFor(row: FriendRow): Song? {
        val id = row.trackId ?: return null
        val songId = SpotifyRepository.unifiedSongId(id).toString()
        return try {
            musicRepository.getSongsByIds(listOf(songId)).first().firstOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val TICK_MS = 15_000L
        const val STATUS_EVERY_TICKS = 4 // 60 s
        const val MINUTES_EVERY_TICKS = 12 // 3 min
    }
}

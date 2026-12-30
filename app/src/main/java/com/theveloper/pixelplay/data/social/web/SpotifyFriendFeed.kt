package com.theveloper.pixelplay.data.social.web

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** What the feed needs to know about the stored sign-in. */
interface FeedSession : WebSessionStore {
    fun isExpired(): Boolean
}

/**
 * Spotify's friend feed, one for the whole app.
 *
 * - What was last known (from this run or an earlier one) is in [feed] at once, with its age.
 * - While at least one Friends surface is visible ([setVisible]) it asks Spotify at a pace that
 *   fits what is going on ([FriendFeedCadence]) and listens for pushes. Hidden, it does nothing.
 * - Names and covers arrive on their own ([FriendDirectory]) and never hold up the list.
 * - Trouble only changes [FriendFeed.state] and the age; it never empties the list and never
 *   signs anyone out.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyFriendFeed(
    private val session: FeedSession,
    private val tokens: WebPlayerTokenProvider,
    private val api: SpclientApi,
    private val directory: FriendDirectory,
    private val push: FriendPushChannel?,
    private val store: TextStore,
    /** Emits when the phone gets a working network (back). */
    private val networkBack: Flow<Unit>,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val backoff: Backoff = Backoff(baseMs = 5_000L, maxMs = 5 * 60_000L),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val model = MutableStateFlow(FriendFeedModel())
    private val updating = MutableStateFlow(false)
    private val restored = MutableStateFlow(false)
    private val restoring = CompletableDeferred<Unit>()
    private val surfaces = MutableStateFlow<Set<Any>>(emptySet())
    private val kicks = Channel<Unit>(Channel.CONFLATED)
    private val refreshing = Mutex()

    /** Moves with every sign-in and sign-out: an answer from before it is thrown away. */
    @Volatile
    private var signIn = 0
    private var retryAfterMs: Long? = null
    private var lastAnswerAtMs = 0L
    private var expiredAtMs = 0L
    /** How often in a row Spotify said the sign-in is over (this run). */
    private var expiredAnswers = 0

    /** The last attempt in one line, without anything secret (Developer Mode). */
    private val _lastResult = MutableStateFlow<String?>(null)
    val lastResult: StateFlow<String?> = _lastResult

    val feed: StateFlow<FriendFeed> = combine(model, directory.revision, updating, restored) { m, _, busy, ready ->
        FriendFeed(
            state = m.state,
            buddies = FriendFeedAssembler.buddies(m.activities, directory::profile, directory::track),
            updatedAtMs = m.updatedAtMs,
            updating = busy,
            ready = ready,
        )
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, FriendFeed())

    init {
        scope.launch {
            try {
                withContext(io) {
                    // Storage that won't open yet says nothing: friends are shown, and the sign-in is looked for again.
                    val connected = session.spDc() != null || !session.isReadable()
                    val saved = if (connected) FriendFeedCodec.decode(store.read()) else null
                    if (connected) directory.restore()
                    model.value = FriendFeedReducer.restored(saved, connected, session.isExpired())
                }
            } finally {
                restored.value = true
                restoring.complete(Unit)
            }
        }
        scope.launch {
            restoring.await()
            surfaces.map { it.isNotEmpty() }
                .distinctUntilChanged()
                // Moving from Home to Friends is one visit, not two.
                .transformLatest { visible ->
                    if (!visible) delay(LINGER_MS)
                    emit(visible)
                }
                .distinctUntilChanged()
                .collectLatest { visible -> if (visible) whileVisible() }
        }
    }

    /** [surface] (any object of the caller's) shows friends now, or no longer does. */
    fun setVisible(surface: Any, visible: Boolean) = surfaces.update { if (visible) it + surface else it - surface }

    /** "Try again": asks now when a surface is visible. */
    fun kick() {
        kicks.trySend(Unit)
    }

    /**
     * A fresh sign-in was saved: asks at once, whether or not a surface is visible yet, and returns
     * where that left the feed. The question carries on when the caller is cancelled.
     */
    suspend fun signedIn(): FriendFeedState {
        signIn++
        return scope.async {
            restoring.await()
            // Also what was thought of this very cookie before: it was just signed in with.
            tokens.reset()
            expiredAnswers = 0
            model.update(FriendFeedReducer::signedIn)
            refresh()
            // The visible loop may be waiting for exactly this.
            kicks.trySend(Unit)
            model.value.state
        }.await()
    }

    /** Signed out: friends' names and songs leave the phone too. */
    fun onSignedOut() {
        signIn++
        model.value = FriendFeedReducer.signedOut()
        _lastResult.value = null
        scope.launch {
            restoring.await()
            tokens.reset()
            withContext(io) {
                store.clear()
                directory.clear()
            }
            model.value = if (session.spDc() == null) FriendFeedReducer.signedOut() else model.value
        }
    }

    private suspend fun whileVisible() = coroutineScope {
        launch {
            networkBack.collect { if (model.value.failures > 0) kicks.trySend(Unit) }
        }
        push?.let { channel ->
            val names = model.map { m -> m.activities.mapTo(HashSet<String>()) { it.activity.username } as Set<String> }
                .stateIn(this, SharingStarted.Eagerly, emptySet())
            launch {
                // Without a working sign-in there is nothing to listen with, and asking for one only repeats the refusal.
                model.map { it.state != FriendFeedState.EXPIRED && it.state != FriendFeedState.NOT_CONNECTED }
                    .distinctUntilChanged()
                    .collectLatest { signedIn ->
                        if (!signedIn) return@collectLatest
                        try {
                            channel.run(names, ::onPush)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.tag(TAG).w(e, "live updates stopped; polling carries on")
                        }
                    }
            }
        }
        var wait = firstWaitMs()
        while (true) {
            when (val pause = wait) {
                null -> kicks.receive()
                0L -> kicks.tryReceive()
                else -> withTimeoutOrNull(pause) { kicks.receive() }
            }
            refresh()
            wait = expiredWaitMs()
                ?: FriendFeedCadence.nextDelayMs(model.value, push != null && push.isOpen && push.hasDelivered, retryAfterMs, backoff)
        }
    }

    /**
     * An ended sign-in is checked again now and then, ever less often, also while the screen stays open: Spotify may have
     * been the one that was wrong. Null when the sign-in isn't thought to be over, 0 when this run hasn't asked yet.
     */
    private fun expiredWaitMs(): Long? {
        if (model.value.state != FriendFeedState.EXPIRED) return null
        if (expiredAnswers == 0) return 0L
        val every = RECHECK_EXPIRED_MS[(expiredAnswers - 1).coerceAtMost(RECHECK_EXPIRED_MS.lastIndex)]
        return (expiredAtMs + every - now()).coerceIn(0L, every)
    }

    private fun firstWaitMs(): Long? {
        expiredWaitMs()?.let { return it }
        // Back within moments of the last answer: let it stand for the rest of its turn.
        return (lastAnswerAtMs + REVISIT_MS - now()).takeIf { model.value.failures == 0 && it in 1..REVISIT_MS } ?: 0L
    }

    private suspend fun onPush(activity: FriendActivity) {
        model.update { FriendFeedReducer.pushed(it, activity, now(), tokens.clockOffsetMs) }
        requestDetails()
        save()
    }

    /** One question to Spotify, start to end. Never throws, except when cancelled. */
    private suspend fun refresh() = refreshing.withLock {
        val asked = signIn
        updating.value = true
        try {
            val call = api.feed()
            // Reading 100 friends is quick, but not the main thread's work.
            val answer = (call as? WebCall.Ok)?.let { withContext(io) { ListeningActivityParser.parseFeed(it.body) } }
            if (asked != signIn) return@withLock
            retryAfterMs = (call as? WebCall.Unavailable)?.retryAfterMs
            when {
                answer != null -> {
                    lastAnswerAtMs = now()
                    expiredAnswers = 0
                    model.update { FriendFeedReducer.answered(it, answer, now(), tokens.clockOffsetMs) }
                    requestDetails()
                    save()
                }
                call is WebCall.NotConnected -> model.value = FriendFeedReducer.signedOut()
                call is WebCall.Expired -> {
                    expiredAtMs = now()
                    expiredAnswers++
                    model.update(FriendFeedReducer::expired)
                }
                else -> model.update(FriendFeedReducer::failed)
            }
            _lastResult.value = describe(call, answer)
            Timber.tag(TAG).d("%s", _lastResult.value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Nothing above should throw; if it does, the feed is only late, not gone.
            Timber.tag(TAG).w(e, "friend feed not refreshed")
            model.update(FriendFeedReducer::failed)
            _lastResult.value = e.javaClass.simpleName
        } finally {
            updating.value = false
        }
    }

    private fun requestDetails() {
        val activities = model.value.activities.map { it.activity }
        directory.request(activities.map { it.username }, activities.mapNotNull { it.trackId }.distinct())
    }

    private suspend fun save() {
        val asked = signIn
        val snapshot = model.value
        if (snapshot.updatedAtMs <= 0L) return
        withContext(io) { if (asked == signIn) store.write(FriendFeedCodec.encode(snapshot)) }
    }

    private fun describe(call: WebCall, answer: ParsedFeed?): String = when (call) {
        is WebCall.Ok -> if (answer == null) "Unreadable answer" else
            "OK: ${answer.activities.size} friends, ${answer.activities.count { it.isPlaying }} playing, ${answer.withoutActivity} not sharing"
        is WebCall.Http -> "HTTP ${call.code}"
        WebCall.NotConnected -> "Not connected"
        WebCall.Expired -> "Sign-in expired"
        is WebCall.Unavailable -> call.reason + (call.code?.let { " ($it)" } ?: "")
    }

    private companion object {
        const val TAG = "FriendFeed"
        const val LINGER_MS = 4_000L
        const val REVISIT_MS = 15_000L
        val RECHECK_EXPIRED_MS = longArrayOf(5 * 60_000L, 30 * 60_000L, 2 * 60 * 60_000L, 6 * 60 * 60_000L)
    }
}

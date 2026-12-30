package com.theveloper.pixelplay.data.social.web

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Spotify's push socket, for the moments a Friends surface is on screen: a friend's next song shows
 * within a second instead of at the next poll. It only ever adds to polling. If the socket can't
 * be opened or stays unstable it gives up quietly until the next visit.
 *
 * Opening it doesn't make this phone a Spotify player: nothing is registered, nothing can play.
 */
class FriendPushChannel(
    private val tokens: WebPlayerTokenProvider,
    private val api: SpclientApi,
    private val sockets: WebSocketTransport,
    private val backoff: Backoff = Backoff(baseMs = 5_000L, maxMs = 120_000L),
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** A push really arrived in this process: polling may slow down while [isOpen]. */
    @Volatile
    var hasDelivered = false
        private set

    @Volatile
    var isOpen = false
        private set

    /** Runs until cancelled, or until the socket failed [MAX_FAILURES] times in a row. */
    suspend fun run(usernames: StateFlow<Set<String>>, onActivity: suspend (FriendActivity) -> Unit) {
        var failures = 0
        var rejected: String? = null
        while (failures < MAX_FAILURES) {
            // Nobody to hear about: no socket.
            usernames.first { it.isNotEmpty() }
            val openedAt = now()
            val token = (tokens.token(rejected) as? TokenOutcome.Ok)?.token
            rejected = null
            if (token != null) {
                val refusedWith = connect(HOSTS[failures % HOSTS.size], token, usernames, onActivity)
                if (refusedWith == HTTP_UNAUTHORIZED) rejected = token.accessToken
            }
            failures = if (now() - openedAt >= STABLE_MS) 1 else failures + 1
            delay(backoff.delayMs(failures))
        }
    }

    /** One connection, start to end. Returns the HTTP code when Spotify refused to open it. */
    private suspend fun connect(
        host: String,
        token: WebToken,
        usernames: StateFlow<Set<String>>,
        onActivity: suspend (FriendActivity) -> Unit,
    ): Int? {
        val events = Channel<SocketEvent>(Channel.UNLIMITED)
        val socket = sockets.connect("wss://$host/?access_token=${token.accessToken}", events)
        var heardAt = now()
        try {
            return coroutineScope {
                launch {
                    while (true) {
                        delay(PING_EVERY_MS)
                        if (now() - heardAt > SILENCE_MS || !socket.send(DealerFrames.PING)) events.trySend(SocketEvent.Closed(null))
                    }
                }
                var refusedWith: Int? = null
                var subscribed = false
                for (event in events) {
                    if (event is SocketEvent.Closed) {
                        refusedWith = event.httpCode
                        break
                    }
                    heardAt = now()
                    when (val frame = DealerFrames.parse((event as SocketEvent.Text).text)) {
                        is DealerFrame.Connected -> if (!subscribed) {
                            subscribed = true
                            keepSubscribed(frame.connectionId, usernames, onActivity)
                        }
                        is DealerFrame.Activity -> {
                            hasDelivered = true
                            onActivity(frame.activity)
                        }
                        DealerFrame.Other -> Unit
                    }
                }
                coroutineContext.cancelChildren()
                refusedWith
            }
        } finally {
            isOpen = false
            socket.close()
            events.close()
        }
    }

    /** Subscribes to everyone, to whoever joins later, and again before Spotify lets it lapse. */
    private fun CoroutineScope.keepSubscribed(
        connectionId: String,
        usernames: StateFlow<Set<String>>,
        onActivity: suspend (FriendActivity) -> Unit,
    ) = launch {
        var subscribed = emptySet<String>()
        var renewAtMs = Long.MAX_VALUE
        while (true) {
            val everyone = usernames.value
            val wanted = if (now() >= renewAtMs) everyone else everyone - subscribed
            if (wanted.isNotEmpty()) {
                val answer = (api.subscribe(wanted, connectionId) as? WebCall.Ok)?.let { ListeningActivityParser.parseSubscription(it.body) }
                if (answer == null) {
                    delay(RESUBSCRIBE_MS)
                    continue
                }
                isOpen = true
                if (now() >= renewAtMs) renewAtMs = Long.MAX_VALUE
                subscribed = subscribed + wanted
                answer.expiresAtMs?.let { expiry ->
                    val renew = (expiry - tokens.clockOffsetMs - RENEW_EARLY_MS).coerceAtLeast(now() + MIN_RENEW_MS)
                    renewAtMs = minOf(renewAtMs, renew)
                }
                answer.activities.forEach { onActivity(it) }
            }
            val known = subscribed
            withTimeoutOrNull((renewAtMs - now()).coerceIn(1L, MAX_WAIT_MS)) {
                usernames.first { (it - known).isNotEmpty() }
            }
        }
    }

    private companion object {
        /** Both answered on 22 December 2026; the second is the one the web player is sent to. */
        val HOSTS = listOf("dealer.spotify.com", "gue1-dealer.g2.spotify.com")
        const val HTTP_UNAUTHORIZED = 401
        const val MAX_FAILURES = 6
        const val PING_EVERY_MS = 30_000L
        const val SILENCE_MS = 75_000L
        const val STABLE_MS = 60_000L
        const val RENEW_EARLY_MS = 60_000L
        const val MIN_RENEW_MS = 60_000L
        const val RESUBSCRIBE_MS = 30_000L
        const val MAX_WAIT_MS = 60 * 60_000L
    }
}

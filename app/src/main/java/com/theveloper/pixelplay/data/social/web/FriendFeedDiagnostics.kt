package com.theveloper.pixelplay.data.social.web

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/** One stage of Developer Mode's "Test friend feed" check. */
data class FriendFeedDiagnosticStage(val name: String, val ok: Boolean, val detail: String = "")

/**
 * Developer Mode's "Test friend feed": the whole way from the saved sign-in to live updates, stage
 * by stage, with HTTP codes and counts. It uses its own provider and client, so it never borrows
 * a cached token and never disturbs the feed on screen. Reports no cookie, token, name or song.
 */
class FriendFeedDiagnostics(
    private val session: FeedSession,
    private val transport: WebTransport,
    private val sockets: WebSocketTransport,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Notes every request's label and HTTP code, nothing else. */
    private class Recorder(private val real: WebTransport) : WebTransport {
        val codes = CopyOnWriteArrayList<Pair<String, String>>()

        override suspend fun execute(request: WebRequest): WebResponse = try {
            real.execute(request).also { codes += request.label to "HTTP ${it.code}" }
        } catch (e: IOException) {
            codes += request.label to "no answer (${e.javaClass.simpleName})"
            throw e
        }

        fun of(label: String): String = codes.filter { it.first == label }.joinToString(", ") { it.second }.ifEmpty { "not asked" }
    }

    suspend fun run(): List<FriendFeedDiagnosticStage> {
        val stages = ArrayList<FriendFeedDiagnosticStage>()
        fun stage(name: String, ok: Boolean, detail: String) { stages += FriendFeedDiagnosticStage(name, ok, detail) }

        if (session.spDc() == null) {
            stage("Saved sign-in", false, "none: use \"See friends' Spotify\" first")
            return stages
        }
        stage("Saved sign-in", !session.isExpired(), if (session.isExpired()) "present, refused by Spotify before" else "present")

        val recorder = Recorder(transport)
        val tokens = WebPlayerTokenProvider(session, recorder, now)
        val api = SpclientApi(tokens, recorder, now)

        val outcome = tokens.token()
        stage("Spotify's clock", recorder.codes.any { it.first == "Spotify's clock" && it.second == "HTTP 200" },
            "${recorder.of("Spotify's clock")}, phone is off by ${-tokens.clockOffsetMs / 1000} s")
        val version = session.clientVersion()
        stage("Web player version", version != null, "${version?.first ?: WebPlayer.BUNDLED_CLIENT_VERSION} (page: ${recorder.of("Web player page")})")
        val secret = session.secrets().first().version
        when (outcome) {
            is TokenOutcome.Ok -> stage("Sign-in token", true, "${recorder.of("Sign-in token")}, secret v$secret")
            TokenOutcome.NotConnected -> stage("Sign-in token", false, "signed out meanwhile")
            TokenOutcome.Expired -> stage("Sign-in token", false, "${recorder.of("Sign-in token")}: Spotify ended this sign-in, sign in again")
            is TokenOutcome.Unavailable -> stage("Sign-in token", false, "${recorder.of("Sign-in token")}, secret v$secret: ${outcome.reason}")
        }
        val token = (outcome as? TokenOutcome.Ok)?.token ?: return stages
        stage("Client token", token.clientToken != null, recorder.of("Client token") + if (token.clientToken == null) " (optional, going on without)" else "")

        val call = api.feed()
        val feed = (call as? WebCall.Ok)?.let { ListeningActivityParser.parseFeed(it.body) }
        stage(
            "Friend activity", feed != null,
            recorder.of("Friend activity") + when {
                feed != null -> ": ${feed.activities.size} friends, ${feed.activities.count { it.isPlaying }} playing now, " +
                    "${feed.withoutActivity} not sharing, ${feed.unreadable} unreadable"
                call is WebCall.Ok -> ": answer in a shape this app doesn't know"
                else -> ""
            }
        )
        if (feed == null) return stages
        if (feed.activities.isEmpty()) {
            stage("Friends sharing", false, "Spotify listed nobody: follow friends on Spotify, and they must have listening activity on")
        }

        // With nobody to look up, Spotify's own account and a known song still show whether lookups work.
        val username = feed.activities.firstOrNull()?.username ?: "spotify"
        val profile = (api.profile(username) as? WebCall.Ok)?.let { LookupParser.profile(it.body) }
        stage("Friend's name", profile?.name != null, recorder.of("Friend's name"))
        val trackId = feed.activities.firstNotNullOfOrNull { it.trackId } ?: KNOWN_TRACK
        val track = (api.track(trackId) as? WebCall.Ok)?.let { LookupParser.track(it.body) }
        stage("Song details", track != null, recorder.of("Song details") + if (track != null && track.artUrl == null) ", no cover" else "")

        val connectionId = socketId(token)
        if (connectionId == null) {
            stage("Live updates", false, "socket didn't open (polling still works)")
        } else {
            val subscribed = api.subscribe(listOf(username), connectionId) is WebCall.Ok
            stage("Live updates", subscribed, "socket open, subscribe ${recorder.of("Live updates")}")
        }
        return stages
    }

    private suspend fun socketId(token: WebToken): String? {
        val events = Channel<SocketEvent>(Channel.UNLIMITED)
        val socket = sockets.connect("wss://dealer.spotify.com/?access_token=${token.accessToken}", events)
        return try {
            withTimeoutOrNull(SOCKET_TIMEOUT_MS) {
                for (event in events) {
                    if (event !is SocketEvent.Text) return@withTimeoutOrNull null
                    (DealerFrames.parse(event.text) as? DealerFrame.Connected)?.let { return@withTimeoutOrNull it.connectionId }
                }
                null
            }
        } finally {
            socket.close()
        }
    }

    private companion object {
        const val SOCKET_TIMEOUT_MS = 8_000L
        const val KNOWN_TRACK = "4iV5W9uYEdYUVa79Axb7Rh"
    }
}

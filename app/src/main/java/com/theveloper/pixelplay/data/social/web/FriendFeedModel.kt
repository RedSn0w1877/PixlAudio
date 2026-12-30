package com.theveloper.pixelplay.data.social.web

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** Where Spotify's friend feed stands. Each one reads differently on screen. */
enum class FriendFeedState {
    /** Nobody signed in to it on this phone. */
    NOT_CONNECTED,
    /** Spotify ended that sign-in: sign in again. */
    EXPIRED,
    /** Connected, waiting for the first answer. */
    LOADING,
    /** Connected, with friends to show. */
    CONNECTED,
    /** Connected and answered, but Spotify listed nobody who shares what they play. */
    NOBODY,
    /** Connected, but Spotify can't be reached right now. Whatever was known stays, with its age. */
    UNREACHABLE,
}

/** One friend's latest Spotify play, with whatever name and details are known by now. */
data class SpotifyBuddy(
    val userId: String,
    val name: String,
    val imageUrl: String?,
    val trackId: String?,
    /** Null until its details are known; the friend shows either way. */
    val trackName: String?,
    val artistName: String?,
    val albumName: String?,
    val artUrl: String?,
    /** When Spotify says it happened (epoch ms, this phone's clock); 0 when it didn't say. */
    val timestampMs: Long,
    val isPlaying: Boolean = false,
    /** When Spotify last told us so: "playing" is only believed for a few minutes. */
    val confirmedAtMs: Long = 0L,
    /** False while [name] is only a stand-in. */
    val nameKnown: Boolean = true,
)

/** The friend feed as the app sees it. */
data class FriendFeed(
    val state: FriendFeedState = FriendFeedState.NOT_CONNECTED,
    val buddies: List<SpotifyBuddy> = emptyList(),
    /** The last good answer from Spotify; 0 when there has been none. */
    val updatedAtMs: Long = 0L,
    val updating: Boolean = false,
    /** False until what was saved on the phone has been read. */
    val ready: Boolean = false,
)

/** What is known about the feed itself, before names and song details are added. */
data class FriendFeedModel(
    val state: FriendFeedState = FriendFeedState.NOT_CONNECTED,
    /** By username, times already on this phone's clock. */
    val activities: List<ConfirmedActivity> = emptyList(),
    val updatedAtMs: Long = 0L,
    val failures: Int = 0,
    /** Spotify said "nobody" right after listing friends; believed when it says so again. */
    val doubtsEmpty: Boolean = false,
)

data class ConfirmedActivity(val activity: FriendActivity, val confirmedAtMs: Long)

/** Every way the feed can change, as plain functions of the state before. Pure. */
object FriendFeedReducer {
    /** This many tries in a row must fail before friends already on screen are called out of date. */
    const val FAILURES_WITH_FRIENDS = 2

    fun restored(saved: FriendFeedModel?, connected: Boolean, expired: Boolean): FriendFeedModel = when {
        !connected -> FriendFeedModel()
        expired -> (saved ?: FriendFeedModel()).copy(state = FriendFeedState.EXPIRED)
        saved == null || saved.updatedAtMs <= 0L -> FriendFeedModel(FriendFeedState.LOADING)
        saved.activities.isEmpty() -> saved.copy(state = FriendFeedState.LOADING)
        else -> saved.copy(state = FriendFeedState.CONNECTED)
    }

    fun signedIn(before: FriendFeedModel): FriendFeedModel = before.copy(state = FriendFeedState.LOADING, failures = 0, doubtsEmpty = false)

    fun signedOut(): FriendFeedModel = FriendFeedModel()

    fun expired(before: FriendFeedModel): FriendFeedModel = before.copy(state = FriendFeedState.EXPIRED, failures = 0)

    fun answered(before: FriendFeedModel, answer: ParsedFeed, nowMs: Long, clockOffsetMs: Long): FriendFeedModel {
        if (answer.activities.isEmpty() && before.activities.isNotEmpty() && !before.doubtsEmpty) {
            return before.copy(state = FriendFeedState.CONNECTED, failures = 0, doubtsEmpty = true)
        }
        val known = before.activities.associateBy { it.activity.username }
        val activities = answer.activities.map { incoming ->
            val local = incoming.onPhoneClock(nowMs, clockOffsetMs)
            val held = known[local.username]
            // A push can be ahead of the feed: the newer report of the two stays.
            if (held != null && held.confirmedAtMs > nowMs - PUSH_AHEAD_MS && (held.activity.timestampMs ?: 0L) > (local.timestampMs ?: 0L)) held
            else ConfirmedActivity(local, nowMs)
        }
        return FriendFeedModel(
            state = if (activities.isEmpty()) FriendFeedState.NOBODY else FriendFeedState.CONNECTED,
            activities = activities,
            updatedAtMs = nowMs,
        )
    }

    fun failed(before: FriendFeedModel): FriendFeedModel {
        val failures = before.failures + 1
        val patient = before.activities.isNotEmpty() && failures < FAILURES_WITH_FRIENDS && before.state != FriendFeedState.UNREACHABLE
        return before.copy(state = if (patient) FriendFeedState.CONNECTED else FriendFeedState.UNREACHABLE, failures = failures)
    }

    /** A push about one friend; an older one than what is known changes nothing. */
    fun pushed(before: FriendFeedModel, pushed: FriendActivity, nowMs: Long, clockOffsetMs: Long): FriendFeedModel {
        if (before.state == FriendFeedState.NOT_CONNECTED || before.state == FriendFeedState.EXPIRED) return before
        val local = pushed.onPhoneClock(nowMs, clockOffsetMs)
        val held = before.activities.firstOrNull { it.activity.username == local.username }
        val pushedAt = local.timestampMs
        if (held != null && pushedAt != null && pushedAt < (held.activity.timestampMs ?: 0L)) return before
        // A push without a time is about now; the time already known for the same song is better.
        val timed = if (pushedAt != null) local else local.copy(
            timestampMs = held?.activity?.takeIf { it.entityUri == local.entityUri }?.timestampMs ?: nowMs
        )
        return before.copy(
            state = FriendFeedState.CONNECTED,
            activities = before.activities.filterNot { it.activity.username == local.username } + ConfirmedActivity(timed, nowMs),
            doubtsEmpty = false,
        )
    }

    /** Spotify's times read on a phone whose own clock is off; small differences are left alone. */
    private fun FriendActivity.onPhoneClock(nowMs: Long, clockOffsetMs: Long): FriendActivity {
        val stamped = timestampMs ?: return this
        val local = if (clockOffsetMs in -CLOCK_TOLERANCE_MS..CLOCK_TOLERANCE_MS) stamped else stamped - clockOffsetMs
        return copy(timestampMs = local.coerceAtMost(nowMs))
    }

    private const val CLOCK_TOLERANCE_MS = 15_000L
    private const val PUSH_AHEAD_MS = 2 * 60_000L
}

/** How long to wait before asking Spotify again while Friends is on screen. Pure. */
object FriendFeedCadence {
    const val LIVE_MS = 30_000L
    const val QUIET_MS = 60_000L
    const val PUSHED_MS = 90_000L
    const val DOUBT_MS = 10_000L

    /** Null: only a new sign-in changes anything, so don't ask. */
    fun nextDelayMs(model: FriendFeedModel, pushDelivers: Boolean, retryAfterMs: Long?, backoff: Backoff): Long? = when {
        model.state == FriendFeedState.NOT_CONNECTED || model.state == FriendFeedState.EXPIRED -> null
        model.failures > 0 -> maxOf(backoff.delayMs(model.failures), retryAfterMs ?: 0L)
        model.doubtsEmpty -> DOUBT_MS
        pushDelivers -> PUSHED_MS
        model.activities.any { it.activity.isPlaying } -> LIVE_MS
        else -> QUIET_MS
    }
}

/** Adds names and song details to the feed. Pure. */
object FriendFeedAssembler {
    const val UNKNOWN_NAME = "Spotify friend"

    fun buddies(
        activities: List<ConfirmedActivity>,
        profile: (String) -> FriendProfile?,
        track: (String) -> TrackDetails?,
    ): List<SpotifyBuddy> = activities.map { (activity, confirmedAtMs) ->
        val who = profile(activity.username)
        val trackId = activity.trackId
        val song = trackId?.let(track)
        SpotifyBuddy(
            userId = activity.username,
            name = who?.name ?: standInName(activity.username),
            imageUrl = who?.imageUrl,
            trackId = trackId,
            trackName = song?.title,
            artistName = song?.artist?.takeIf { it.isNotBlank() },
            albumName = song?.album,
            artUrl = song?.artUrl,
            timestampMs = activity.timestampMs ?: 0L,
            isPlaying = activity.isPlaying,
            confirmedAtMs = confirmedAtMs,
            nameKnown = who?.name != null,
        )
    }

    /** A chosen username reads fine as a name; the generated kind (`31xk…`) doesn't. */
    internal fun standInName(username: String): String {
        val digits = username.count { it.isDigit() }
        return if (username.length > 20 || digits > username.length / 3) UNKNOWN_NAME else username
    }
}

/** The last good feed as text on disk. Pure. */
object FriendFeedCodec {
    private const val VERSION = 1L

    fun encode(model: FriendFeedModel): String {
        val friends = JsonArray()
        model.activities.forEach { (activity, confirmedAtMs) ->
            friends.add(
                jsonOf(
                    "user" to activity.username,
                    "entity" to activity.entityUri,
                    "context" to activity.contextUri,
                    "playing" to activity.isPlaying,
                    "at" to activity.timestampMs,
                    "seen" to confirmedAtMs,
                )
            )
        }
        return jsonOf("version" to VERSION, "updated" to model.updatedAtMs, "friends" to friends).toString()
    }

    fun decode(text: String?): FriendFeedModel? {
        val root = text?.let(::objectOf)?.takeIf { it.number("version") == VERSION } ?: return null
        val updatedAtMs = root.number("updated")?.takeIf { it > 0L } ?: return null
        val activities = (root.get("friends") as? JsonArray).orEmpty().mapNotNull { element ->
            val saved = element as? JsonObject ?: return@mapNotNull null
            val username = saved.text("user") ?: return@mapNotNull null
            ConfirmedActivity(
                FriendActivity(username, saved.text("entity"), saved.text("context"), saved.text("playing") == "true", saved.number("at")),
                saved.number("seen") ?: updatedAtMs,
            )
        }
        return FriendFeedModel(FriendFeedState.CONNECTED, activities.distinctBy { it.activity.username }, updatedAtMs)
    }
}

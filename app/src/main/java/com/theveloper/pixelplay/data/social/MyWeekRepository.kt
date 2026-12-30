package com.theveloper.pixelplay.data.social

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.theveloper.pixelplay.data.history.ListeningHistoryParser
import com.theveloper.pixelplay.data.social.web.FileTextStore
import com.theveloper.pixelplay.data.social.web.jsonOf
import com.theveloper.pixelplay.data.social.web.number
import com.theveloper.pixelplay.data.social.web.orEmpty
import com.theveloper.pixelplay.data.social.web.text
import com.theveloper.pixelplay.data.spotify.SpotifyAuthManager
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.spotify.SpotifyResult
import com.theveloper.pixelplay.data.stats.PlaybackStatsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * The listener's own minutes this week (Friends leaderboard): PixlAudio's plays from
 * [PlaybackStatsRepository] plus the plays Spotify recorded, de-duplicated by [WeeklyMinutes].
 *
 * Spotify's recently-played keeps only the last 50 plays, so this keeps its own small log of
 * them (8 days, a JSON file, no Room table), topped up with `after=<newest>` at most every
 * [SYNC_EVERY_MS]. The listening-history import has its own copy for learning; this one only
 * counts minutes. The log belongs to one Spotify account and starts over with another.
 */
@Singleton
class MyWeekRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val stats: PlaybackStatsRepository,
    private val spotify: SpotifyRepository,
    private val auth: SpotifyAuthManager,
) {
    private val file = FileTextStore(File(context.filesDir, "friends_spotify_plays.json"))
    private val mutex = Mutex()
    private var log: SpotifyPlayLog? = null
    private var nextSyncAtMs = 0L

    /** Minutes this week, as of [nowMs]. A failed Spotify sync only means fewer minutes. */
    suspend fun minutesThisWeek(nowMs: Long = System.currentTimeMillis(), forceSync: Boolean = false): Int =
        withContext(Dispatchers.IO) {
            val weekStart = WeekKey.startOf(nowMs)
            val remote = mutex.withLock {
                // A phone clock that was moved back must not put the next sync off for ages.
                if (forceSync || nowMs >= nextSyncAtMs || nextSyncAtMs - nowMs > SYNC_EVERY_MS) syncLocked(nowMs)
                loadLocked().plays.filter { it.playedAtMs >= weekStart }
            }
            val local = try {
                stats.eventsSince(weekStart)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Friends: own plays not read")
                emptyList()
            }.map { e ->
                val end = e.endTimestamp ?: e.timestamp
                WeeklyMinutes.LocalPlay(startMs = e.startTimestamp ?: (end - e.durationMs), endMs = end, listenedMs = e.durationMs)
            }
            WeeklyMinutes.minutes(
                WeeklyMinutes.totalMs(local, remote.map { WeeklyMinutes.SpotifyPlay(it.playedAtMs, it.durationMs) }, weekStart, nowMs)
            )
        }

    private suspend fun syncLocked(nowMs: Long) {
        if (!auth.isLoggedIn.value) return
        if (auth.missingScopes(setOf(RECENT_SCOPE))?.isNotEmpty() == true) return
        // Until it worked, try again soon rather than in ten minutes.
        nextSyncAtMs = nowMs + RETRY_EVERY_MS
        val owner = spotify.myUserId() ?: return
        var current = loadLocked()
        if (current.owner != null && current.owner != owner) current = SpotifyPlayLog(owner)
        val plays = current.plays.associateByTo(LinkedHashMap()) { it.key }
        var after = current.plays.maxOfOrNull { it.playedAtMs } ?: (nowMs - KEEP_MS)
        var complete = false
        try {
            for (pageIndex in 0 until MAX_PAGES) {
                val page = (spotify.fetchRecentlyPlayed(afterMs = after) as? SpotifyResult.Ok)?.body ?: break
                val items = page.items.orEmpty()
                for (item in items) {
                    val track = item.track ?: continue
                    val id = track.id?.takeIf { it.isNotBlank() } ?: continue
                    if (track.type != null && track.type != "track") continue
                    val at = ListeningHistoryParser.parseIso(item.playedAt) ?: continue
                    SpotifyPlayLog.Play(id, at, track.durationMs ?: 0L).let { plays.putIfAbsent(it.key, it) }
                }
                val newest = items.mapNotNull { ListeningHistoryParser.parseIso(it.playedAt) }.maxOrNull()
                complete = true
                if (items.size < PAGE_SIZE || newest == null || newest <= after) break
                after = newest
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Friends: recently-played sync failed")
            complete = false
        }
        if (complete) nextSyncAtMs = nowMs + SYNC_EVERY_MS
        val next = SpotifyPlayLog(owner, plays.values.filter { it.playedAtMs >= nowMs - KEEP_MS })
        if (next != log) {
            log = next
            file.write(next.encode())
        }
    }

    private fun loadLocked(): SpotifyPlayLog = log ?: SpotifyPlayLog.decode(file.read()).also { log = it }

    private companion object {
        const val RECENT_SCOPE = "user-read-recently-played"
        const val SYNC_EVERY_MS = 10 * 60_000L
        const val RETRY_EVERY_MS = 60_000L
        const val KEEP_MS = 8L * 24 * 60 * 60_000L
        const val MAX_PAGES = 4
        const val PAGE_SIZE = 50
    }
}

/**
 * The plays Spotify recorded for one account, as JSON with fixed field names. An older file
 * written by reflection (whose names the release shrinker had changed) is read by the shape of its
 * values. Pure.
 */
internal data class SpotifyPlayLog(val owner: String? = null, val plays: List<Play> = emptyList()) {
    data class Play(val trackId: String, val playedAtMs: Long, val durationMs: Long) {
        val key: String get() = "$trackId@$playedAtMs"
    }

    fun encode(): String {
        val list = JsonArray()
        plays.forEach { list.add(jsonOf("track" to it.trackId, "at" to it.playedAtMs, "ms" to it.durationMs)) }
        return jsonOf("owner" to owner, "plays" to list).toString()
    }

    companion object {
        fun decode(text: String?): SpotifyPlayLog = when (val root = text?.let { runCatching { JsonParser.parseString(it) }.getOrNull() }) {
            is JsonObject -> SpotifyPlayLog(
                root.text("owner"),
                (root.get("plays") as? JsonArray).orEmpty().mapNotNull { element ->
                    val play = element as? JsonObject ?: return@mapNotNull null
                    Play(play.text("track") ?: return@mapNotNull null, play.number("at") ?: return@mapNotNull null, play.number("ms") ?: 0L)
                }
            )
            is JsonArray -> SpotifyPlayLog(null, root.mapNotNull { (it as? JsonObject)?.let(::oldPlay) })
            else -> SpotifyPlayLog()
        }

        private fun oldPlay(saved: JsonObject): Play? {
            val values = saved.entrySet().mapNotNull { it.value as? JsonPrimitive }
            val id = values.firstOrNull { it.isString }?.asString ?: return null
            val numbers = values.filter { it.isNumber }.map { it.asLong }
            // The time of a play dwarfs the length of a song.
            return if (numbers.size == 2) Play(id, numbers.max(), numbers.min()) else null
        }
    }
}

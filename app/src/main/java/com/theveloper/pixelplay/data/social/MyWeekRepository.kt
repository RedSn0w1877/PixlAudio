package com.theveloper.pixelplay.data.social

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.theveloper.pixelplay.data.spotify.SpotifyAuthManager
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.spotify.SpotifyResult
import com.theveloper.pixelplay.data.history.ListeningHistoryParser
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
 * counts minutes.
 */
@Singleton
class MyWeekRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val stats: PlaybackStatsRepository,
    private val spotify: SpotifyRepository,
    private val auth: SpotifyAuthManager,
) {
    private data class Logged(val trackId: String, val playedAtMs: Long, val durationMs: Long)

    private val gson = Gson()
    private val file = AtomicFile(File(context.filesDir, "friends_spotify_plays.json"))
    private val mutex = Mutex()
    private var plays: MutableList<Logged>? = null
    private var lastSyncMs = 0L

    /** Minutes this week, as of [nowMs]. Never throws; a failed Spotify sync only means fewer minutes. */
    suspend fun minutesThisWeek(nowMs: Long = System.currentTimeMillis(), forceSync: Boolean = false): Int =
        withContext(Dispatchers.IO) {
            val weekStart = WeekKey.startOf(nowMs)
            val remote = mutex.withLock {
                if (forceSync || nowMs - lastSyncMs >= SYNC_EVERY_MS) syncLocked(nowMs)
                loadLocked().filter { it.playedAtMs >= weekStart }
            }
            val local = runCatching { stats.eventsSince(weekStart) }.getOrDefault(emptyList()).map { e ->
                val end = e.endTimestamp ?: e.timestamp
                WeeklyMinutes.LocalPlay(startMs = e.startTimestamp ?: (end - e.durationMs), endMs = end, listenedMs = e.durationMs)
            }
            WeeklyMinutes.minutes(
                WeeklyMinutes.totalMs(local, remote.map { WeeklyMinutes.SpotifyPlay(it.playedAtMs, it.durationMs) }, weekStart, nowMs)
            )
        }

    private suspend fun syncLocked(nowMs: Long) {
        lastSyncMs = nowMs
        if (!auth.isLoggedIn.value) return
        if (auth.missingScopes(setOf(RECENT_SCOPE))?.isNotEmpty() == true) return
        val log = loadLocked()
        var after = log.maxOfOrNull { it.playedAtMs } ?: (nowMs - KEEP_MS)
        var added = 0
        try {
            for (pageIndex in 0 until MAX_PAGES) {
                val page = when (val r = spotify.fetchRecentlyPlayed(afterMs = after)) {
                    is SpotifyResult.Ok -> r.body
                    else -> break
                }
                val items = page.items.orEmpty()
                val known = log.mapTo(HashSet()) { it.trackId + "@" + it.playedAtMs }
                for (item in items) {
                    val track = item.track ?: continue
                    val id = track.id?.takeIf { it.isNotBlank() } ?: continue
                    if (track.type != null && track.type != "track") continue
                    val at = ListeningHistoryParser.parseIso(item.playedAt) ?: continue
                    if (known.add("$id@$at")) {
                        log += Logged(id, at, track.durationMs ?: 0L)
                        added++
                    }
                }
                val newest = items.mapNotNull { ListeningHistoryParser.parseIso(it.playedAt) }.maxOrNull()
                if (items.size < PAGE_SIZE || newest == null || newest <= after) break
                after = newest
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Friends: recently-played sync failed")
        }
        log.removeAll { it.playedAtMs < nowMs - KEEP_MS }
        if (added > 0 || log.isNotEmpty()) saveLocked(log)
    }

    private fun loadLocked(): MutableList<Logged> {
        plays?.let { return it }
        val loaded: MutableList<Logged> = runCatching {
            val json = file.baseFile.takeIf { it.exists() }?.let { String(file.readFully(), Charsets.UTF_8) }
            json?.let { gson.fromJson<MutableList<Logged>>(it, object : TypeToken<MutableList<Logged>>() {}.type) }
        }.getOrNull() ?: mutableListOf()
        plays = loaded
        return loaded
    }

    private fun saveLocked(log: List<Logged>) {
        val stream = runCatching { file.startWrite() }.getOrNull() ?: return
        try {
            stream.write(gson.toJson(log).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
        }
    }

    /** Signed out: the log belonged to that account. */
    suspend fun clear() = mutex.withLock {
        plays = mutableListOf()
        lastSyncMs = 0L
        file.delete()
    }

    private companion object {
        const val RECENT_SCOPE = "user-read-recently-played"
        const val SYNC_EVERY_MS = 10 * 60_000L
        const val KEEP_MS = 8L * 24 * 60 * 60_000L
        const val MAX_PAGES = 4
        const val PAGE_SIZE = 50
    }
}

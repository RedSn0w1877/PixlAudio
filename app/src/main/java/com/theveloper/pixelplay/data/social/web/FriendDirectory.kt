package com.theveloper.pixelplay.data.social.web

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class FriendProfile(val name: String?, val imageUrl: String?)

data class TrackDetails(val title: String, val artist: String, val album: String?, val artUrl: String?)

/** Reads the profile and track lookups. Pure. */
object LookupParser {
    private const val IMAGE_HOST = "https://i.scdn.co/image/"
    private val SIZES = listOf("LARGE", "DEFAULT", "XLARGE", "SMALL")

    fun profile(json: String): FriendProfile? {
        val root = objectOf(json) ?: return null
        val name = root.text("name")?.trim()?.takeIf { it.isNotEmpty() }
        val image = root.text("image_url")?.let(::imageUrl)
        return if (name == null && image == null) null else FriendProfile(name, image)
    }

    fun track(json: String): TrackDetails? {
        val root = objectOf(json) ?: return null
        val title = root.text("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val album = root.child("album")
        val artists = (root.get("artist") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.text("name")?.trim()?.takeIf(String::isNotEmpty) }
        return TrackDetails(title, artists.joinToString(", "), album?.text("name")?.takeIf { it.isNotBlank() }, cover(album))
    }

    private fun cover(album: JsonObject?): String? {
        val images = (album?.child("cover_group")?.get("image") as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { image -> image.text("file_id")?.takeIf(FILE_ID::matches)?.let { (image.text("size") ?: "DEFAULT") to it } }
        val best = SIZES.firstNotNullOfOrNull { size -> images.firstOrNull { it.first == size } } ?: images.firstOrNull()
        return best?.let { IMAGE_HOST + it.second }
    }

    /** Pictures come as a link, or as `spotify:image:<file id>`. */
    private fun imageUrl(value: String): String? = when {
        value.startsWith("https://") -> value
        value.startsWith("spotify:image:") -> value.removePrefix("spotify:image:").takeIf(FILE_ID::matches)?.let { IMAGE_HOST + it }
        else -> null
    }

    private val FILE_ID = Regex("^[0-9a-fA-F]{40}$")
}

/**
 * Names, faces and song details for the feed, which only carries ids. Everything here is a bonus:
 * [request] returns at once and fills in the background, at most [parallel] lookups at a time and
 * never the same one twice; [revision] moves whenever something new is known. A lookup that fails
 * is tried again later ([RETRY_MS]), one that doesn't exist much later ([MISSING_MS]), and an old
 * answer stays in use while it is being refreshed.
 */
class FriendDirectory(
    private val api: SpclientApi,
    private val store: TextStore,
    scope: CoroutineScope,
    parallel: Int = 4,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** [value] is null for something Spotify doesn't have. */
    private class Entry<T>(val value: T?, val savedAtMs: Long)

    private val profiles = ConcurrentHashMap<String, Entry<FriendProfile>>()
    private val tracks = ConcurrentHashMap<String, Entry<TrackDetails>>()
    private val retryAtMs = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val permits = Semaphore(parallel)
    private val lookups = SupervisorJob(scope.coroutineContext[kotlinx.coroutines.Job])
    private val lookupScope = scope + lookups
    private val saves = Channel<Unit>(Channel.CONFLATED)

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    init {
        scope.launch {
            for (due in saves) {
                delay(SAVE_DELAY_MS)
                store.write(encode())
            }
        }
    }

    fun profile(username: String): FriendProfile? = profiles[username]?.value
    fun track(trackId: String): TrackDetails? = tracks[trackId]?.value

    /** Looks up whatever isn't known (or has grown old). Doesn't wait for anything. */
    fun request(usernames: Collection<String>, trackIds: Collection<String>) {
        usernames.forEach { name -> lookUp("u:$name", profiles, name, PROFILE_FRESH_MS, { api.profile(name) }, LookupParser::profile) }
        trackIds.forEach { id -> lookUp("t:$id", tracks, id, TRACK_FRESH_MS, { api.track(id) }, LookupParser::track) }
    }

    private fun <T> lookUp(
        key: String,
        into: ConcurrentHashMap<String, Entry<T>>,
        id: String,
        freshMs: Long,
        fetch: suspend () -> WebCall,
        parse: (String) -> T?,
    ) {
        val known = into[id]
        if (known != null && now() - known.savedAtMs in 0 until (if (known.value == null) MISSING_MS else freshMs)) return
        if (now() < (retryAtMs[key] ?: 0L)) return
        if (!inFlight.add(key)) return
        lookupScope.launch {
            try {
                val answer = permits.withPermit { fetch() }
                val value = (answer as? WebCall.Ok)?.let { parse(it.body) }
                when {
                    value != null -> into[id] = Entry(value, now())
                    // Gone at Spotify: an older answer is better than none.
                    answer is WebCall.Http && answer.code == 404 -> into[id] = Entry(known?.value, now())
                    else -> {
                        retryAtMs[key] = now() + RETRY_MS
                        return@launch
                    }
                }
                retryAtMs.remove(key)
                _revision.update { it + 1 }
                saves.trySend(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                retryAtMs[key] = now() + RETRY_MS
            } finally {
                inFlight.remove(key)
            }
        }
    }

    /** Loads what an earlier run learned. Blocks. */
    fun restore() {
        val root = objectOf(store.read() ?: return) ?: return
        root.child("profiles")?.entrySet()?.forEach { (name, value) ->
            val saved = value as? JsonObject ?: return@forEach
            profiles.putIfAbsent(name, Entry(FriendProfile(saved.text("name"), saved.text("image")), saved.number("at") ?: 0L))
        }
        root.child("tracks")?.entrySet()?.forEach { (id, value) ->
            val saved = value as? JsonObject ?: return@forEach
            val title = saved.text("title") ?: return@forEach
            tracks.putIfAbsent(id, Entry(TrackDetails(title, saved.text("artist").orEmpty(), saved.text("album"), saved.text("art")), saved.number("at") ?: 0L))
        }
        _revision.update { it + 1 }
    }

    /** Signed out: whose friends these are is private. Blocks. */
    fun clear() {
        lookups.cancelChildren()
        profiles.clear()
        tracks.clear()
        retryAtMs.clear()
        saves.tryReceive()
        store.clear()
        _revision.update { it + 1 }
    }

    private fun encode(): String {
        fun <T> newest(map: Map<String, Entry<T>>, toJson: (T, Long) -> JsonObject) = JsonObject().apply {
            map.entries.filter { it.value.value != null }.sortedByDescending { it.value.savedAtMs }.take(MAX_SAVED)
                .forEach { (id, entry) -> add(id, toJson(entry.value!!, entry.savedAtMs)) }
        }
        return jsonOf(
            "profiles" to newest(profiles) { p, at -> jsonOf("name" to p.name, "image" to p.imageUrl, "at" to at) },
            "tracks" to newest(tracks) { t, at -> jsonOf("title" to t.title, "artist" to t.artist, "album" to t.album, "art" to t.artUrl, "at" to at) },
        ).toString()
    }

    private companion object {
        const val PROFILE_FRESH_MS = 3L * 24 * 60 * 60_000
        const val TRACK_FRESH_MS = 90L * 24 * 60 * 60_000
        const val MISSING_MS = 12L * 60 * 60_000
        const val RETRY_MS = 60_000L
        const val SAVE_DELAY_MS = 1_500L
        const val MAX_SAVED = 400
    }
}

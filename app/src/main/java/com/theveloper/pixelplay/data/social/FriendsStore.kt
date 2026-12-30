package com.theveloper.pixelplay.data.social

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.theveloper.pixelplay.data.social.web.child
import com.theveloper.pixelplay.data.social.web.jsonOf
import com.theveloper.pixelplay.data.social.web.number
import com.theveloper.pixelplay.data.social.web.text
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A PixlAudio friend: the status playlist they shared, and what we last read from it. */
data class PixlFriend(
    val playlistId: String,
    /** Spotify user id of the playlist's owner (filled in on the first read). */
    val userId: String? = null,
    val name: String? = null,
    val imageUrl: String? = null,
    val status: ListeningStatus? = null,
    val readAtMs: Long = 0L,
)

/**
 * The listener's PixlAudio friends (status playlists), with the last status read from each, so
 * the leaderboard has something to show before the network answers. SharedPreferences JSON; no
 * Room table.
 */
@Singleton
class FriendsStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _friends = MutableStateFlow(PixlFriendsCodec.decode(prefs.getString(KEY_FRIENDS, null)))
    val friends: StateFlow<List<PixlFriend>> = _friends.asStateFlow()

    @Synchronized
    fun add(friend: PixlFriend): Boolean {
        if (_friends.value.any { it.playlistId == friend.playlistId }) return false
        save(_friends.value + friend)
        return true
    }

    /** Removes the person: also another status playlist of theirs, which would bring them straight back. */
    @Synchronized
    fun remove(playlistId: String) {
        val userId = _friends.value.firstOrNull { it.playlistId == playlistId }?.userId
        save(_friends.value.filterNot { it.playlistId == playlistId || (userId != null && it.userId == userId) })
    }

    /** What was just read of [friend]; ignored when they were removed meanwhile. */
    @Synchronized
    fun update(friend: PixlFriend) {
        val next = _friends.value.map { if (it.playlistId == friend.playlistId) friend else it }
        if (next != _friends.value) save(next)
    }

    private fun save(list: List<PixlFriend>) {
        prefs.edit().putString(KEY_FRIENDS, PixlFriendsCodec.encode(list)).apply()
        _friends.value = list
    }

    companion object {
        private const val PREFS_NAME = "friends"
        private const val KEY_FRIENDS = "status_playlists"
        internal val PLAYLIST_ID = Regex("^[0-9A-Za-z]{22}$")
        private val IN_LINK = Regex("playlist[/:]([0-9A-Za-z]{22})(?![0-9A-Za-z])")

        /** A status link, URI or bare id from a friend's invite; null if it isn't one. */
        fun parsePlaylistId(input: String): String? {
            val trimmed = input.trim()
            if (PLAYLIST_ID.matches(trimmed)) return trimmed
            return IN_LINK.find(trimmed)?.groupValues?.get(1)
        }
    }
}

/**
 * The friends list as JSON with fixed field names. It used to be written by reflection, so release
 * builds saved whatever the shrinker had renamed the fields to and the next update could no longer
 * read it: the playlist ids of such a list are still found by their shape, the rest is read again
 * from Spotify. Pure.
 */
internal object PixlFriendsCodec {
    fun encode(friends: List<PixlFriend>): String = JsonArray().apply {
        friends.forEach { friend ->
            add(
                jsonOf(
                    "playlistId" to friend.playlistId,
                    "userId" to friend.userId,
                    "name" to friend.name,
                    "imageUrl" to friend.imageUrl,
                    "readAtMs" to friend.readAtMs,
                    "status" to friend.status?.let { s ->
                        jsonOf(
                            "weekKey" to s.weekKey, "weekMinutes" to s.weekMinutes, "title" to s.title, "artist" to s.artist,
                            "trackId" to s.trackId, "updatedAtSec" to s.updatedAtSec, "isPlaying" to s.isPlaying,
                        )
                    },
                )
            )
        }
    }.toString()

    fun decode(text: String?): List<PixlFriend> {
        val list = text?.let { runCatching { JsonParser.parseString(it) as? JsonArray }.getOrNull() } ?: return emptyList()
        return list.mapNotNull { (it as? JsonObject)?.let(::friend) }.distinctBy { it.playlistId }
    }

    private fun friend(saved: JsonObject): PixlFriend? {
        val id = saved.text("playlistId")
            ?: return saved.entrySet().firstNotNullOfOrNull { (it.value as? JsonPrimitive)?.asString?.takeIf(FriendsStore.PLAYLIST_ID::matches) }
                ?.let(::PixlFriend)
        val status = saved.child("status")?.let { s ->
            ListeningStatus(
                weekKey = s.text("weekKey") ?: return@let null,
                weekMinutes = s.number("weekMinutes")?.toInt() ?: 0,
                title = s.text("title"),
                artist = s.text("artist"),
                trackId = s.text("trackId"),
                updatedAtSec = s.number("updatedAtSec") ?: 0L,
                isPlaying = s.text("isPlaying") == "true",
            )
        }
        return PixlFriend(id, saved.text("userId"), saved.text("name"), saved.text("imageUrl"), status, saved.number("readAtMs") ?: 0L)
    }
}

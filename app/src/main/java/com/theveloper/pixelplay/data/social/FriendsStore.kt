package com.theveloper.pixelplay.data.social

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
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
    private val gson = Gson()
    private val type = object : TypeToken<List<PixlFriend>>() {}.type

    private val _friends = MutableStateFlow(load())
    val friends: StateFlow<List<PixlFriend>> = _friends.asStateFlow()

    @Synchronized
    fun add(playlistId: String): Boolean {
        if (_friends.value.any { it.playlistId == playlistId }) return false
        save(_friends.value + PixlFriend(playlistId))
        return true
    }

    @Synchronized
    fun remove(playlistId: String) = save(_friends.value.filterNot { it.playlistId == playlistId })

    @Synchronized
    fun update(friend: PixlFriend) = save(_friends.value.map { if (it.playlistId == friend.playlistId) friend else it })

    private fun load(): List<PixlFriend> = runCatching {
        prefs.getString(KEY_FRIENDS, null)?.let { gson.fromJson<List<PixlFriend>>(it, type) }
    }.getOrNull().orEmpty()

    private fun save(list: List<PixlFriend>) {
        prefs.edit().putString(KEY_FRIENDS, gson.toJson(list)).apply()
        _friends.value = list
    }

    companion object {
        private const val PREFS_NAME = "friends"
        private const val KEY_FRIENDS = "status_playlists"
        private val PLAYLIST_ID = Regex("^[0-9A-Za-z]{22}$")
        private val IN_LINK = Regex("playlist[/:]([0-9A-Za-z]{22})")

        /** A status link, URI or bare id from a friend's invite; null if it isn't one. */
        fun parsePlaylistId(input: String): String? {
            val trimmed = input.trim()
            if (PLAYLIST_ID.matches(trimmed)) return trimmed
            return IN_LINK.find(trimmed)?.groupValues?.get(1)
        }
    }
}

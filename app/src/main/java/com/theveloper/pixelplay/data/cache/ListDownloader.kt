package com.theveloper.pixelplay.data.cache

import android.content.Context
import android.widget.Toast
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.database.SongCacheState
import com.theveloper.pixelplay.data.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Downloads all songs of an album or a playlist, and says what that means. Files of the phone are there
 * already. The requests run one after another ([AudioCacheManager.requestDownload]), so a long list does
 * not flood the network.
 */
class ListDownloader @Inject constructor(
    private val cache: AudioCacheManager,
    @param:ApplicationContext private val context: Context,
) {
    fun download(songs: List<Song>) {
        val ids = songs.mapNotNull { song -> song.spotifyId?.takeIf(String::isNotBlank) }.distinct()
        val missing = missing(ids, SongCacheStateCache.states.value)
        missing.forEach(cache::requestDownload)
        say(
            when {
                ids.isEmpty() -> context.getString(R.string.playlist_download_all_none)
                missing.isEmpty() -> context.getString(R.string.song_offline_downloaded)
                else -> context.resources.getQuantityString(R.plurals.playlist_download_all_queued, missing.size, missing.size)
            }
        )
    }

    private fun say(words: String) = Toast.makeText(context, words, Toast.LENGTH_SHORT).show()

    companion object {
        /** A copy the app keeps by itself may be gone tomorrow: only a download counts. */
        fun missing(ids: List<String>, states: Map<String, Int>): List<String> = ids.filter { states[it] != SongCacheState.DOWNLOADED }
    }
}

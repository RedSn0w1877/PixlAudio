package com.theveloper.pixelplay.data.artist

import android.content.Context
import com.theveloper.pixelplay.data.brain.PickedArtists
import com.theveloper.pixelplay.di.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The artists with a heart. It means the same as picking an artist at the start ("Pick three artists you love"):
 * the listener's mixes grow from them too. Those that were picked there have their heart already.
 */
@Singleton
class LovedArtists @Inject constructor(
    @ApplicationContext context: Context,
    private val picked: PickedArtists,
    @AppScope private val scope: CoroutineScope,
) {
    private val prefs by lazy { context.getSharedPreferences("loved_artists", Context.MODE_PRIVATE) }
    private val _keys = MutableStateFlow<Set<String>>(emptySet())

    /** See [keyOf]. */
    val keys: StateFlow<Set<String>> = _keys.asStateFlow()

    init {
        scope.launch {
            val kept = prefs.getStringSet(KEY, null).orEmpty()
            val atTheStart = if (prefs.contains(KEY)) emptyList() else runCatching { picked.all() }.getOrDefault(emptyList())
            _keys.update { it + kept + atTheStart.map { artist -> keyOf(artist.name) } }
        }
    }

    fun set(name: String, loved: Boolean) {
        val key = keyOf(name)
        if (key.isEmpty()) return
        _keys.update { if (loved) it + key else it - key }
        prefs.edit().putStringSet(KEY, _keys.value).apply()
        // May take a while, or fail without a connection. The heart stays as it was set.
        scope.launch { if (loved) picked.pick(listOf(name)) else picked.drop { keyOf(it) == key } }
    }

    companion object {
        private const val KEY = "names"
        fun keyOf(name: String): String = name.trim().lowercase()
    }
}

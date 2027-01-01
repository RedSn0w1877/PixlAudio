package com.theveloper.pixelplay.presentation.components.newlook

import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Speech recognizer presence, resolved once per process off the main thread. */
internal object VoiceSearchAvailability {
    @Volatile
    var cached: Boolean? = null

    fun intent(prompt: String?): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .apply { if (prompt != null) putExtra(RecognizerIntent.EXTRA_PROMPT, prompt) }

    suspend fun resolve(context: Context): Boolean {
        cached?.let { return it }
        val available = withContext(Dispatchers.IO) {
            runCatching { intent(null).resolveActivity(context.packageManager) != null }.getOrDefault(false)
        }
        cached = available
        return available
    }
}

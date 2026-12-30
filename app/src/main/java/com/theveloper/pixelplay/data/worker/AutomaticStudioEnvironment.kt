package com.theveloper.pixelplay.data.worker

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import androidx.work.Constraints
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.workDataOf
import com.theveloper.pixelplay.data.cache.AudioCacheManager
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.service.PlaybackActivityTracker
import com.theveloper.pixelplay.data.service.http.MediaFileHttpServerService
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

const val AUTO_STUDIO_WORK_TAG = "automatic_studio"
internal const val AUTO_LYRICS_TAG = "automatic_studio_lyrics"
internal const val AUTO_INSTRUMENTAL_TAG = "automatic_studio_instrumental"
internal const val AUTO_SONG_TAG_PREFIX = "automatic_studio_song_"
internal const val INPUT_AUTOMATIC_STUDIO = "automatic_studio"
internal const val OUTPUT_AUTOMATIC_DEFERRED = "automatic_studio_deferred"
/** Set (with [OUTPUT_AUTOMATIC_DEFERRED]) when a job was cut at its time budget, so it is not retried within minutes. */
internal const val OUTPUT_AUTOMATIC_TIMED_OUT = "automatic_studio_timed_out"

/** What there is to tell the listener: their own jobs, and of the app's quiet ones only what they made. */
internal fun List<WorkInfo>.worthTelling(): List<WorkInfo> = filter {
    AUTO_STUDIO_WORK_TAG !in it.tags ||
        (it.state == WorkInfo.State.SUCCEEDED && !it.outputData.getBoolean(OUTPUT_AUTOMATIC_DEFERRED, false))
}

/**
 * Constraints of every unattended job. Stem separation and forced alignment keep several cores and hundreds of MB busy for
 * minutes. Work that needs an idle phone is only ever started by the system's own scheduler: it keeps the process from being
 * frozen halfway, with all of that memory held, and stops the job when the screen goes on.
 */
internal fun automaticStudioConstraints(): Constraints = Constraints.Builder()
    .setRequiresCharging(true)
    .setRequiresDeviceIdle(true)
    .setRequiresBatteryNotLow(true)
    .setRequiresStorageNotLow(true)
    .build()

/** Shared by the coordinator and workers, so a restarted background process defaults to idle. */
@Singleton
class AutomaticStudioEnvironment @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: UserPreferencesRepository,
) {
    @Volatile private var appVisible = false
    @Volatile private var lyricsEnabled = false
    @Volatile private var instrumentalsEnabled = false

    internal fun setAppVisible(visible: Boolean) { appVisible = visible }
    internal fun setEnabled(lyrics: Boolean, instrumentals: Boolean) {
        lyricsEnabled = lyrics
        instrumentalsEnabled = instrumentals
    }

    /** [running]: what a job writes itself (up to 0.4 GB for the longest song) must not be what ends it. */
    internal fun blockedReason(kind: AutomaticStudioKind, running: Boolean = false): String? {
        // WorkManager may recreate this process while PixelPlay is not visible: until told otherwise the app counts as hidden.
        // Casting: the phone's own player is paused, but this process feeds the speaker.
        if (PlaybackActivityTracker.isPlaybackWanted || MediaFileHttpServerService.isServerRunning) return "Waiting until playback is idle"
        if (kind == AutomaticStudioKind.INSTRUMENTAL && PlaybackActivityTracker.wasPlaybackWantedLately) return "Waiting until playback is idle"
        if (kind == AutomaticStudioKind.LYRICS && !lyricsEnabled) return "Automatic lyrics are off"
        if (kind == AutomaticStudioKind.INSTRUMENTAL && !instrumentalsEnabled) return "Automatic instrumentals are off"
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val power = context.getSystemService(PowerManager::class.java)
        val networkAvailable = if (kind == AutomaticStudioKind.INSTRUMENTAL) true else {
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val capabilities = connectivity?.let { manager -> manager.activeNetwork?.let(manager::getNetworkCapabilities) }
            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        return AutomaticStudioPolicy.blockedReason(AutomaticStudioPolicy.Conditions(
            appVisible, lyricsEnabled, instrumentalsEnabled,
            if (level >= 0 && scale > 0) (level * 100 / scale) else -1,
            status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
            power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_MODERATE,
            context.filesDir.usableSpace + if (running) AutomaticStudioPolicy.MIN_FREE_BYTES / 2 else 0L,
            networkAvailable
        ), kind)
    }

    internal suspend fun runQuietly(kind: AutomaticStudioKind, block: suspend () -> ListenableWorker.Result): ListenableWorker.Result {
        return try {
            withTimeoutOrNull(AutomaticStudioPolicy.MAX_WORK_DURATION_MS) {
                coroutineScope {
                    // The system may start a job in a new process, where nobody has read the two switches yet.
                    setEnabled(preferences.automaticLyricsEnabledFlow.first(), preferences.automaticInstrumentalsEnabledFlow.first())
                    blockedReason(kind)?.let { throw Deferred(it) }
                    val task = async { block() }
                    val watchdog = launch {
                        while (isActive) {
                            // A press on play ends the wait at once: the music needs the memory and the cores.
                            withTimeoutOrNull(3_000) { PlaybackActivityTracker.awaitPlaybackWanted() }
                            blockedReason(kind, running = true)?.let { throw Deferred(it) }
                        }
                    }
                    try {
                        val result = task.await()
                        // A failed request can finish before the three-second watchdog
                        // notices lost connectivity. Do not turn that into a catalog-miss
                        // cooldown; keep a completed, persisted lyric update successful.
                        val lyricsSaved = result is ListenableWorker.Result.Success &&
                            result.outputData.getBoolean(TaisStudioWorker.OUTPUT_LYRICS_UPDATED, false)
                        if (kind == AutomaticStudioKind.LYRICS && !lyricsSaved) {
                            blockedReason(kind)?.let { throw Deferred(it) }
                        }
                        result
                    } finally { watchdog.cancel() }
                }
            } ?: deferredResult("Taking a break; automatic processing reached its time budget", timedOut = true)
        } catch (deferred: Deferred) {
            deferredResult(deferred.message.orEmpty())
        }
    }

    private class Deferred(message: String) : Exception(message)

    internal companion object {
        fun deferredResult(reason: String, timedOut: Boolean = false): ListenableWorker.Result = ListenableWorker.Result.success(workDataOf(
            OUTPUT_AUTOMATIC_DEFERRED to true,
            OUTPUT_AUTOMATIC_TIMED_OUT to timedOut,
            TaisStudioWorker.OUTPUT_DETAIL to reason
        ))

        /** No remote URL/proxy and no implicit download are permitted for unattended DSP. */
        suspend fun localAudio(song: Song, cache: AudioCacheManager): String? {
            song.spotifyId?.let { return cache.getPlayableFile(it)?.absolutePath }
            val uri = Uri.parse(song.contentUriString)
            return when (uri.scheme?.lowercase()) {
                // A document provider may download its content on read. Only MediaStore
                // audio is known to be local without contacting another app or network.
                "content" -> song.contentUriString.takeIf { uri.authority == "media" }
                "file" -> uri.path?.takeIf { File(it).isFile }
                null -> song.contentUriString.takeIf { it.isNotBlank() && File(it).isFile }
                    ?: song.path.takeIf { it.isNotBlank() && File(it).isFile }
                else -> null
            }
        }
    }
}

package com.theveloper.pixelplay.presentation.viewmodel

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.theveloper.pixelplay.data.listenparty.ListenPartyController
import com.theveloper.pixelplay.data.listenparty.ListenPartyPresence
import com.theveloper.pixelplay.data.worker.SongDownloadWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

/** What the Smart Pill says: something the app does on the side, or what came of it. */
@Immutable
sealed interface PillNews {
    /** Your Mix is drawn again. */
    data object Mixing : PillNews

    /** It is there, and can be played right from the pill. */
    data class Mixed(val songs: Int) : PillNews

    /** Songs the listener asked for are being saved: this is number [number] of [of]. */
    data class Saving(val number: Int, val of: Int) : PillNews
    data class Saved(val songs: Int, val of: Int) : PillNews

    /** Somebody stands at the door of the Listen Party. */
    data class Asks(val name: String, val conn: Int) : PillNews

    /** Sing is getting the song ready that plays now. */
    data class TakingVoice(val percent: Int?) : PillNews
    data object ReadyToSing : PillNews

    /** Still at it: the pill is alive. */
    val works: Boolean get() = this is Mixing || this is Saving || this is TakingVoice

    /** There is something to tap. */
    val acts: Boolean get() = this is Mixed || this is Asks
}

/**
 * Counts the songs that are being saved. A batch goes on for as long as one of its songs is not finished, and
 * songs that are added meanwhile belong to it.
 */
internal class SavingCount {
    class Song(val id: String, val isFinished: Boolean, val isRunning: Boolean, val failed: Boolean)

    sealed interface Now {
        /** Nothing to save, or nobody can right now: no network. */
        data object Quiet : Now
        data class Running(val number: Int, val of: Int) : Now
        data class Done(val songs: Int, val of: Int) : Now
    }

    private val batch = LinkedHashMap<String, Boolean>()

    fun after(songs: List<Song>): Now {
        val here = songs.associateBy { it.id }
        songs.forEach { if (!it.isFinished && it.id !in batch) batch[it.id] = false }
        if (batch.isEmpty()) return Now.Quiet
        // One that WorkManager has forgotten was finished long ago, or taken back.
        batch.keys.forEach { id -> here[id]?.let { if (it.failed) batch[id] = true } }
        val open = batch.keys.count { here[it]?.isFinished == false }
        val all = batch.size
        if (open == 0) {
            val saved = all - batch.values.count { it }
            batch.clear()
            return if (saved == 0) Now.Quiet else Now.Done(saved, all)
        }
        return if (songs.any { it.isRunning && it.id in batch }) Now.Running((all - open + 1).coerceAtMost(all), all) else Now.Quiet
    }
}

/**
 * Listens to what the app does on the side, and picks the one thing worth saying. Nothing here starts any work,
 * and nothing is listened to while the pill is not on the screen.
 */
@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class SmartPillStateHolder @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val mixes: DailyMixStateHolder,
    private val sing: LyricsSingStateHolder,
    private val party: ListenPartyPresence,
    private val partyController: Provider<ListenPartyController>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** In this order: a person who waits, what was asked for a moment ago, and then the long jobs. */
    val news: StateFlow<PillNews?> by lazy {
        combine(asking(), mixing(), voice(), saving()) { all -> all.firstOrNull { it != null } }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.WhileSubscribed(STAYS_MS), null)
    }

    fun letIn(guest: PillNews.Asks) = partyController.get().letIn(guest.conn)

    private fun asking(): Flow<PillNews?> =
        party.now.map { now -> now.asking?.let { PillNews.Asks(it.name, it.conn) } }.distinctUntilChanged()

    private fun mixing(): Flow<PillNews?> = flow {
        var before: Any? = null
        var since = 0L
        mixes.isRegeneratingYourMix.transformLatest { isOn ->
            if (isOn) {
                before = mixes.yourMixSongs.value
                since = System.nanoTime()
                emit(PillNews.Mixing)
                return@transformLatest
            }
            val old = before
            before = null
            if (old != null) {
                // Often it only takes a blink: it stays long enough to be read.
                delay((LEAST_MS - (System.nanoTime() - since) / 1_000_000).coerceAtLeast(0))
                val fresh = mixes.yourMixSongs.value
                if (fresh !== old && fresh.isNotEmpty()) {
                    emit(PillNews.Mixed(fresh.size))
                    delay(OFFER_MS)
                }
            }
            emit(null)
        }.collect { emit(it) }
    }

    private fun voice(): Flow<PillNews?> = flow {
        var waited = false
        combine(sing.ui, sing.waitsFor) { ui, song -> ui to song }.transformLatest { (ui, song) ->
            when {
                ui.active -> {
                    if (waited) {
                        waited = false
                        emit(PillNews.ReadyToSing)
                        delay(RESULT_MS)
                    }
                    emit(null)
                }
                song != null && ui.rendering && ui.phase != SingPhase.CLOUD_WIFI -> {
                    waited = true
                    emit(PillNews.TakingVoice(ui.progress?.let { (it * 100f).roundToInt().coerceIn(0, 100) }))
                }
                ui.phase != SingPhase.SWITCHING -> {
                    waited = false
                    emit(null)
                }
            }
        }.collect { emit(it) }
    }.startsWithNothing().distinctUntilChanged()

    private fun saving(): Flow<PillNews?> = flow {
        val count = SavingCount()
        WorkManager.getInstance(context).getWorkInfosByTagFlow(SongDownloadWorker.ASKED_FOR_TAG)
            .map { infos -> count.after(infos.map { it.asSong() }) }
            .distinctUntilChanged()
            .transformLatest { now ->
                when (now) {
                    is SavingCount.Now.Running -> emit(PillNews.Saving(now.number, now.of))
                    is SavingCount.Now.Done -> {
                        emit(PillNews.Saved(now.songs, now.of))
                        delay(RESULT_MS)
                        emit(null)
                    }
                    SavingCount.Now.Quiet -> {
                        // Between two songs nothing runs for a moment.
                        delay(PAUSE_MS)
                        emit(null)
                    }
                }
            }
            .collect { emit(it) }
    }.startsWithNothing()

    /** The others must not wait for WorkManager's first answer. */
    private fun Flow<PillNews?>.startsWithNothing(): Flow<PillNews?> = flow {
        emit(null)
        collect { emit(it) }
    }

    private fun WorkInfo.asSong() = SavingCount.Song(
        id = id.toString(),
        isFinished = state.isFinished,
        isRunning = state == WorkInfo.State.RUNNING,
        failed = state == WorkInfo.State.FAILED || state == WorkInfo.State.CANCELLED ||
            outputData.getString(SongDownloadWorker.OUTPUT_FAILURE_REASON) != null,
    )

    private companion object {
        const val STAYS_MS = 5_000L
        const val LEAST_MS = 1_500L
        const val OFFER_MS = 7_000L
        const val RESULT_MS = 3_200L
        const val PAUSE_MS = 2_500L
    }
}

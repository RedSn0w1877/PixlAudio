package com.theveloper.pixelplay.data.service.player

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MaskingMediaPeriod
import androidx.media3.exoplayer.source.MaskingMediaSource
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TimelineWithUpdatedMediaItem
import androidx.media3.exoplayer.upstream.Allocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * A song whose kind of stream (one file, or a manifest with segments) is only known once it is looked up.
 *
 * Media3 wants that decided when the item is added, long before. So this source waits: when the player really needs
 * the song it asks [decide] which item to read, off the playback thread, and then is that item's source. It asks again
 * every time the player is prepared again, so a song whose stream was refused can come back as another kind.
 *
 * Until it knows, it shows the player a song of unknown length and lets every period the player asks for wait. Left alone,
 * Media3 would do the waiting, but for one period only: a repeated song whose next round is loaded ahead is asked for twice,
 * the first of the two is forgotten, and the song never starts.
 *
 * To everyone outside, the item stays the one that was queued: `spotify://<id>`, never a local address that is gone
 * after a restart.
 */
@OptIn(UnstableApi::class)
internal class LateDecidedMediaSource(
    @Volatile private var item: MediaItem,
    /** What to read for the item. A failure means: the item as it is, whose own reading then reports the trouble. */
    private val decide: suspend (MediaItem) -> MediaItem,
    private val sourceFor: (MediaItem) -> MediaSource,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : CompositeMediaSource<Unit>() {

    // Everything below is only touched on the playback thread.
    private var scope: CoroutineScope? = null
    private var chosen: MediaSource? = null
    private var chosenReadsItemItself = false

    /** What [chosen] calls the song's period; null until it has a timeline. */
    private var chosenPeriodUid: Any? = null
    private val waiting = ArrayList<MaskingMediaPeriod>()

    /** The song as the player knows it from last time: it keeps its length while it is looked up again. */
    private var known: Timeline? = null

    override fun getMediaItem(): MediaItem = item

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
        super.prepareSourceInternal(mediaTransferListener)
        refreshSourceInfo(known?.let { TimelineWithUpdatedMediaItem.create(it, item) } ?: MaskingMediaSource.PlaceholderTimeline(item))
        val playbackThread: Handler = Util.createHandlerForCurrentLooper()
        val asking = CoroutineScope(SupervisorJob() + dispatcher)
        scope = asking
        val asked = item
        val job: Job = asking.launch {
            val answer = try {
                decide(asked)
            } catch (e: CancellationException) {
                // Only our own end is an end. Anybody else's would leave the player waiting for an answer for ever.
                ensureActive()
                asked
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Could not tell how to read %s", asked.mediaId)
                asked
            }
            playbackThread.post {
                // Released (and perhaps prepared again) meanwhile: the answer is nobody's.
                if (scope !== asking) return@post
                val source = sourceFor(answer)
                chosen = source
                chosenReadsItemItself = answer == asked
                // From here on those who wait hear of the source's trouble.
                waiting.forEach { it.setMediaSource(source) }
                prepareChildSource(Unit, source)
            }
        }
        // The player may let go before the job even started.
        job.invokeOnCompletion { if (it != null && it !is CancellationException) Timber.tag(TAG).w(it, "lookup ended early") }
    }

    override fun onChildSourceInfoRefreshed(childSourceId: Unit, mediaSource: MediaSource, newTimeline: Timeline) {
        if (newTimeline.isEmpty) return refreshSourceInfo(newTimeline)
        chosenPeriodUid = newTimeline.getUidOfPeriod(0)
        refreshSourceInfo(SameSong(TimelineWithUpdatedMediaItem.create(newTimeline, item)).also { known = it })
        val ready = waiting.toList()
        waiting.clear()
        ready.forEach(::open)
    }

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod {
        val period = MaskingMediaPeriod(id, allocator, startPositionUs)
        chosen?.let(period::setMediaSource)
        if (chosenPeriodUid == null) waiting += period else open(period)
        return period
    }

    private fun open(period: MaskingMediaPeriod) = period.createPeriod(
        if (period.id.periodUid == PERIOD_UID) period.id.copyWithPeriodUid(checkNotNull(chosenPeriodUid)) else period.id
    )

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        waiting.remove(mediaPeriod)
        (mediaPeriod as MaskingMediaPeriod).releasePeriod()
    }

    override fun getMediaPeriodIdForChildMediaPeriodId(childSourceId: Unit, mediaPeriodId: MediaSource.MediaPeriodId): MediaSource.MediaPeriodId =
        if (mediaPeriodId.periodUid == chosenPeriodUid) mediaPeriodId.copyWithPeriodUid(PERIOD_UID) else mediaPeriodId

    override fun releaseSourceInternal() {
        scope?.cancel()
        scope = null
        super.releaseSourceInternal()
        chosen = null
        chosenPeriodUid = null
        waiting.clear()
    }

    /** New texts or artwork change nothing about what is read: the song plays on. */
    override fun canUpdateMediaItem(mediaItem: MediaItem): Boolean {
        val now = item.localConfiguration
        val next = mediaItem.localConfiguration
        return now != null && next != null &&
            now.uri == next.uri && now.mimeType == next.mimeType && now.customCacheKey == next.customCacheKey &&
            now.imageDurationMs == next.imageDurationMs &&
            item.clippingConfiguration == mediaItem.clippingConfiguration &&
            item.liveConfiguration == mediaItem.liveConfiguration
    }

    override fun updateMediaItem(mediaItem: MediaItem) {
        item = mediaItem
        val source = chosen ?: return
        if (chosenReadsItemItself && source.canUpdateMediaItem(mediaItem)) source.updateMediaItem(mediaItem)
    }

    /** The chosen source's timeline, with the song's period under the name it had while its length was unknown: the same song goes on. */
    private class SameSong(timeline: Timeline) : ForwardingTimeline(timeline) {
        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period =
            super.getPeriod(periodIndex, period, setIds).also { if (setIds && periodIndex == 0) it.uid = PERIOD_UID }

        override fun getIndexOfPeriod(uid: Any): Int = if (uid == PERIOD_UID) 0 else super.getIndexOfPeriod(uid)

        override fun getUidOfPeriod(periodIndex: Int): Any = if (periodIndex == 0) PERIOD_UID else super.getUidOfPeriod(periodIndex)
    }

    private companion object {
        const val TAG = "LateDecidedSource"
        val PERIOD_UID: Any = MaskingMediaSource.PlaceholderTimeline(MediaItem.EMPTY).getUidOfPeriod(0)
    }
}

package com.theveloper.pixelplay.data.service.player

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** With Media3's own sources behind it: which kind is read is settled when the song is needed, not when it is queued. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LateDecidedMediaSourceTest {
    private val manifest = """<?xml version="1.0" encoding="UTF-8"?>
        <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" profiles="urn:mpeg:dash:profile:isoff-main:2011"
             minBufferTime="PT4S" mediaPresentationDuration="PT3M20S"><Period id="0">
        <AdaptationSet id="0" contentType="audio" mimeType="audio/mp4" segmentAlignment="true">
        <Representation id="0" codecs="flac" bandwidth="1000000" audioSamplingRate="44100">
        <SegmentTemplate timescale="44100" initialization="https://a.tidal.com/0.mp4" media="https://a.tidal.com/${'$'}Number${'$'}.mp4" startNumber="1">
        <SegmentTimeline><S d="176400" r="49"/></SegmentTimeline></SegmentTemplate>
        </Representation></AdaptationSet></Period></MPD>""".trimIndent()

    private val queued = MediaItem.Builder().setMediaId("song").setUri("spotify://abc")
        .setMediaMetadata(MediaMetadata.Builder().setTitle("Song").build()).build()
    private val segmented = queued.buildUpon().setUri("http://127.0.0.1:1/spotify/abc/manifest.mpd").setMimeType(MimeTypes.APPLICATION_MPD).build()

    private val factory = DefaultMediaSourceFactory(ApplicationProvider.getApplicationContext<Application>())
        .setDataSourceFactory(DataSource.Factory { ByteArrayDataSource(manifest.toByteArray()) })

    private class Seen : MediaSource.MediaSourceCaller {
        val timelines = ArrayList<Timeline>()
        override fun onSourceInfoRefreshed(source: MediaSource, timeline: Timeline) { timelines += timeline }
        val window: Timeline.Window get() = timelines.last().getWindow(0, Timeline.Window())

        /** The first timeline only says that there is a song. */
        val decided: Boolean get() = timelines.size > 1
    }

    private fun prepare(source: MediaSource, caller: MediaSource.MediaSourceCaller) =
        source.prepareSource(caller, PlayerId.UNSET, DefaultBandwidthMeter.getSingletonInstance(ApplicationProvider.getApplicationContext()))

    private fun until(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            assertTrue(what, System.nanoTime() < deadline)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun source(decide: suspend (MediaItem) -> MediaItem) =
        LateDecidedMediaSource(queued, decide, factory::createMediaSource, Dispatchers.IO)

    @Test
    fun `a song that turns out to come in segments can be seeked from the first tap`() {
        val seen = Seen()
        val source = source { segmented }
        prepare(source, seen)
        until("a timeline") { seen.timelines.isNotEmpty() && !seen.window.isPlaceholder && seen.window.durationMs > 0 }
        assertTrue(seen.window.isSeekable)
        assertEquals(200_000L, seen.window.durationMs)
        // Outside it is still the queued item: a local address would be dead after a restart.
        assertEquals(queued, seen.window.mediaItem)
        source.releaseSource(seen)
    }

    @Test
    fun `nothing is settled before the lookup answers, and a late answer to a released source is dropped`() {
        val lookup = CompletableDeferred<MediaItem>()
        var built = 0
        val source = LateDecidedMediaSource(queued, { lookup.await() }, { built++; factory.createMediaSource(it) }, Dispatchers.IO)
        val seen = Seen()
        prepare(source, seen)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(seen.window.isPlaceholder)
        assertFalse(seen.decided)
        source.releaseSource(seen)
        lookup.complete(segmented)
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, built)
        assertFalse(seen.decided)
    }

    private val allocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)

    private fun period(source: MediaSource, seen: Seen, number: Long): MediaPeriod =
        source.createPeriod(MediaSource.MediaPeriodId(seen.timelines.last().getUidOfPeriod(0), number), allocator, 0L)

    @Test
    fun `everyone who asks for the song before it is decided gets it`() {
        val lookup = CompletableDeferred<MediaItem>()
        val source = source { lookup.await() }
        val seen = Seen()
        prepare(source, seen)
        val ready = HashSet<MediaPeriod>()
        val callback = object : MediaPeriod.Callback {
            override fun onPrepared(mediaPeriod: MediaPeriod) { ready += mediaPeriod }
            override fun onContinueLoadingRequested(source: MediaPeriod) = Unit
        }
        // Repeat one with the next song loaded ahead: the song that starts, and the same one for its second round.
        val early = List(3) { period(source, seen, number = it.toLong()).apply { prepare(callback, 0L) } }
        source.releasePeriod(early[2])
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(ready.isEmpty())
        val nameBefore = seen.timelines.last().getUidOfPeriod(0)
        lookup.complete(segmented)
        until("both") { ready.size == 2 }
        assertEquals(early.take(2).toSet(), ready)
        // The player finds the song it already has a period of.
        assertEquals(nameBefore, seen.timelines.last().getUidOfPeriod(0))
        assertEquals(0, seen.timelines.last().getIndexOfPeriod(nameBefore))
        val late = period(source, seen, number = 3L).apply { prepare(callback, 0L) }
        until("the late one") { late in ready }
        (early.take(2) + late).forEach(source::releasePeriod)
        source.releaseSource(seen)
    }

    @Test
    fun `a manifest that can't be had is an error, not a wait`() {
        val broken = DefaultMediaSourceFactory(ApplicationProvider.getApplicationContext<Application>())
            .setDataSourceFactory(DataSource.Factory {
                ResolvingDataSource(ByteArrayDataSource(ByteArray(1)), ResolvingDataSource.Resolver { throw IOException("gone") })
            })
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0))
        val source = LateDecidedMediaSource(queued, { segmented }, broken::createMediaSource, Dispatchers.IO)
        val seen = Seen()
        prepare(source, seen)
        val waiting = period(source, seen, number = 0L)
        until("an error") { runCatching { waiting.maybeThrowPrepareError() }.isFailure }
        source.releasePeriod(waiting)
        source.releaseSource(seen)
    }

    @Test
    fun `preparing again asks again, so a refused stream can come back as another kind`() {
        val answers = ArrayDeque(listOf(segmented, queued))
        val read = ArrayList<Uri?>()
        val source = LateDecidedMediaSource(
            queued, { answers.removeFirst() }, { read += it.localConfiguration?.uri; factory.createMediaSource(it) }, Dispatchers.IO,
        )
        repeat(2) {
            val seen = Seen()
            prepare(source, seen)
            until("an answer") { seen.decided }
            source.releaseSource(seen)
        }
        assertEquals(listOf(segmented.localConfiguration?.uri, queued.localConfiguration?.uri), read)
    }

    @Test
    fun `while it is looked up again the song keeps the length it had`() {
        var lookup = CompletableDeferred(segmented)
        val source = source { lookup.await() }
        val first = Seen()
        prepare(source, first)
        until("the length") { first.window.durationMs == 200_000L }
        source.releaseSource(first)

        lookup = CompletableDeferred()
        val second = Seen()
        prepare(source, second)
        assertEquals(200_000L, second.window.durationMs)
        assertEquals(first.timelines.last().getUidOfPeriod(0), second.timelines.last().getUidOfPeriod(0))
        // Known or not, it is only read once it is decided.
        val waiting = period(source, second, number = 0L)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(second.decided)
        lookup.complete(segmented)
        until("an answer") { second.decided }
        source.releasePeriod(waiting)
        source.releaseSource(second)
    }

    @Test
    fun `a failed lookup leaves the song to its own reading`() {
        val read = ArrayList<MediaItem>()
        val source = LateDecidedMediaSource(queued, { throw IOException("offline") }, { read += it; factory.createMediaSource(it) }, Dispatchers.IO)
        val seen = Seen()
        prepare(source, seen)
        until("an answer") { seen.decided }
        assertEquals(listOf(queued), read)
        source.releaseSource(seen)
    }

    @Test
    fun `a lookup cancelled by somebody else still ends in an answer`() {
        val read = ArrayList<MediaItem>()
        val source = LateDecidedMediaSource(
            queued, { throw kotlinx.coroutines.CancellationException("not ours") }, { read += it; factory.createMediaSource(it) }, Dispatchers.IO,
        )
        val seen = Seen()
        prepare(source, seen)
        until("an answer") { seen.decided }
        assertEquals(listOf(queued), read)
        source.releaseSource(seen)
    }

    @Test
    fun `new texts don't interrupt the song, another address does`() {
        val source = source { queued }
        val retitled = queued.buildUpon().setMediaMetadata(MediaMetadata.Builder().setTitle("Song 2").build()).build()
        assertTrue(source.canUpdateMediaItem(retitled))
        assertFalse(source.canUpdateMediaItem(queued.buildUpon().setUri("spotify://other").build()))
        val seen = Seen()
        prepare(source, seen)
        until("an answer") { seen.decided }
        source.updateMediaItem(retitled)
        assertEquals(retitled, source.mediaItem)
        source.releaseSource(seen)
    }
}

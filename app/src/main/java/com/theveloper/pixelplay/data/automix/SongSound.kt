package com.theveloper.pixelplay.data.automix

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.theveloper.pixelplay.automix.SampleRate
import com.theveloper.pixelplay.data.tais.dsp.openDataSource
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A whole song as sound, 44.1 kHz, stereo. */
class SongSound(val left: FloatArray, val right: FloatArray) {
    companion object {
        const val RATE = 44_100
        private const val WAIT_US = 10_000L
        /** Longer songs are not mixed: they would not fit. */
        const val LONGEST_MS = 12 * 60_000L

        /** Reads a file or a content address. What the encoder put before the song is cut off, as the player does, so that both mean the same by "second 12". */
        fun read(context: Context, source: String, stop: () -> Boolean = { false }): SongSound {
            val extractor = MediaExtractor(); var codec: MediaCodec? = null
            try {
                openDataSource(context, extractor, source)
                val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw IOException("no sound in this file")
                extractor.selectTrack(track); val format = extractor.getTrackFormat(track); val mime = format.getString(MediaFormat.KEY_MIME)!!
                if (format.containsKey(MediaFormat.KEY_DURATION) && format.getLong(MediaFormat.KEY_DURATION) > LONGEST_MS * 1000) throw IOException("too long to mix")
                // Opus says itself how much to skip, and its decoder does it. For the others the container may know.
                var skip = if (mime == MediaFormat.MIMETYPE_AUDIO_OPUS) 0 else format.getInteger(MediaFormat.KEY_ENCODER_DELAY, 0)
                val c = MediaCodec.createDecoderByType(mime).also { codec = it }; c.configure(format, null, null, 0); c.start()
                var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE); var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var encoding = AudioFormat.ENCODING_PCM_16BIT
                val l = Growing(); val r = Growing(); val info = MediaCodec.BufferInfo(); var fed = false; var done = false; var idle = 0; var first = true
                while (!done) {
                    if (stop()) throw InterruptedException()
                    if (!fed) { val i = c.dequeueInputBuffer(WAIT_US); if (i >= 0) { val n = extractor.readSampleData(c.getInputBuffer(i)!!, 0); if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { c.queueInputBuffer(i, 0, n, extractor.sampleTime, 0); extractor.advance() } } }
                    val o = c.dequeueOutputBuffer(info, WAIT_US)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val f = c.outputFormat; rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE, rate); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT, channels); encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT); idle = 0 }
                    else if (o >= 0) {
                        idle = 0
                        if (info.size > 0) { val b = c.getOutputBuffer(o)!!; b.position(info.offset); b.limit(info.offset + info.size); b.order(ByteOrder.LITTLE_ENDIAN)
                            // A file whose sound begins later than zero is heard later by the player too.
                            if (first) { first = false; val late = (info.presentationTimeUs * rate / 1_000_000).toInt(); if (late in 1..rate * 2) { repeat(late) { l.add(0f); r.add(0f) } } }
                            val before = l.size; append(b, channels, encoding, l, r); if (skip > 0) { val n = minOf(skip, l.size - before); l.drop(before, n); r.drop(before, n); skip -= n } }
                        done = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0; c.releaseOutputBuffer(o, false)
                    } else if (++idle > 3000) throw IOException("the decoder stands still")
                }
                if (l.size < rate) throw IOException("nothing to hear")
                val a = l.take(); val x = if (rate == RATE) a else SampleRate.change(a, rate, RATE); val b = r.take(); return SongSound(x, if (rate == RATE) b else SampleRate.change(b, rate, RATE))
            } finally { codec?.let { runCatching { it.stop() }; it.release() }; extractor.release() }
        }

        private fun append(b: ByteBuffer, channels: Int, encoding: Int, l: Growing, r: Growing) {
            val size = when (encoding) { AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4; AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3; AudioFormat.ENCODING_PCM_16BIT -> 2; else -> throw IOException("unknown sound format $encoding") }
            fun one(): Float = when (encoding) { AudioFormat.ENCODING_PCM_FLOAT -> b.float; AudioFormat.ENCODING_PCM_32BIT -> b.int / 2147483648f; AudioFormat.ENCODING_PCM_24BIT_PACKED -> ((b.get().toInt() and 0xff) or ((b.get().toInt() and 0xff) shl 8) or (b.get().toInt() shl 16)) / 8388608f; else -> b.short / 32768f }
            while (b.remaining() >= size * channels) { val x = one(); val y = if (channels > 1) one() else x; repeat(channels - 2) { one() }; l.add(x); r.add(y) }
        }

        /** A list of floats that grows without boxing them. */
        private class Growing { private var x = FloatArray(RATE * 60); var size = 0; private set
            fun add(v: Float) { if (size == x.size) x = x.copyOf(x.size + RATE * 60); x[size++] = v }
            fun drop(at: Int, n: Int) { System.arraycopy(x, at + n, x, at, size - at - n); size -= n }
            fun take(): FloatArray { val o = x.copyOf(size); x = FloatArray(0); return o } }
    }
}

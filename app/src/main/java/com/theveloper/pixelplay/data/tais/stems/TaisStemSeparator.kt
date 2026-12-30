package com.theveloper.pixelplay.data.tais.stems

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.theveloper.pixelplay.data.tais.TaisAiEngine
import com.theveloper.pixelplay.data.cache.RetainedAudioFiles
import com.theveloper.pixelplay.data.tais.TaisInstrumentalIndex
import com.theveloper.pixelplay.data.tais.dsp.Fft
import com.theveloper.pixelplay.data.tais.dsp.openDataSource
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * On-device MDX-Net vocal separation using the bundled UVR-MDX-NET-Voc_FT graph.
 *
 * The float32 NCHW input/output contract is [1, 4, 3072, 256], with planes
 * [left-real, left-imaginary, right-real, right-imaginary] at 44.1 kHz. The model
 * predicts vocals from a 6144-point STFT, hop 1024, using a periodic Hann window
 * and reflect padding. Model weights are unchanged by the reconstruction improvements.
 *
 * A stereo-linked, complementary amplitude mask keeps the mix phase and stereo image.
 * A smooth 55–150 Hz crossover protects the sub-bass without a hard frequency boundary.
 * Chunks overlap by 25% and use weighted overlap-add to reduce segment-edge artifacts.
 * Instrumental gain is linear and peak-limited across the whole track; WAV writes stream
 * samples to temporary files and only publish after both complete outputs are validated.
 *
 * Inference runs through TaisAiEngine for measured backend diagnostics and runtime CPU
 * fallback. This is separation, not speech recognition, so lyric availability is irrelevant.
 */
@Singleton
class TaisStemSeparator @Inject constructor(
    private val taisAiEngine: TaisAiEngine,
    @param:ApplicationContext private val context: Context
) {
    data class StemResult(val vocalsFile: File, val instrumentalFile: File)

    // Two separations at once would need the scratch files twice: a second request waits its turn.
    private val separationMutex = Mutex()

    /**
     * Decodes the audio at [sourceAudioPath] — a `content://` URI (preferred; PixelPlayer's own
     * playback path always uses this and it works under scoped storage with zero extra
     * permissions) or a plain filesystem path, any format MediaCodec can decode — separates it
     * into vocal and instrumental stems, and writes `<cacheDir>/<songId>_vocals.wav` /
     * `<cacheDir>/<songId>_instrumental.wav`. Always on-device — the higher-quality
     * BS-RoFormer cloud render is a separate, dedicated path (see
     * [com.theveloper.pixelplay.data.worker.BsRoformerRenderWorker] /
     * [BsRoformerApiClient]), not a fallback layered into this one.
     *
     * [keepModel]: see [TaisAiEngine.runExclusive]. [onChunkProgress] reports (chunksDone, totalChunks) as the STFT/model-inference loop advances — each chunk is ~5.9s of audio through the model, the slow part of separation. */
    suspend fun separate(
        songId: String,
        sourceAudioPath: String,
        cacheDir: File,
        keepModel: Boolean = true,
        onChunkProgress: suspend (Int, Int) -> Unit = { _, _ -> }
    ): StemResult = taisAiEngine.runExclusive(keepModel) {
        separationMutex.withLock { separateLocked(songId, sourceAudioPath, cacheDir, onChunkProgress) }
    }

    private suspend fun separateLocked(
        songId: String,
        sourceAudioPath: String,
        cacheDir: File,
        onChunkProgress: suspend (Int, Int) -> Unit
    ): StemResult = withContext(Dispatchers.Default) {
        cacheDir.mkdirs()
        // One job at a time (separationMutex): unfinished files in here were left by a killed one, and nothing else removes them.
        cacheDir.listFiles { _, name -> name.endsWith(".part") && (name.startsWith("vocals_") || name.startsWith("instrumental_")) }
            ?.forEach { it.delete() }
        val vocalsFile = File(cacheDir, "${songId}_vocals.wav")
        val instrumentalFile = File(cacheDir, "${songId}_instrumental.wav")

        val pendingVocals = File.createTempFile("vocals_", ".part", cacheDir)
        val pendingInstrumental = File.createTempFile("instrumental_", ".part", cacheDir)
        try {
            separateOnDevice(songId, sourceAudioPath, pendingVocals, pendingInstrumental, onChunkProgress)
            currentCoroutineContext().ensureActive()
            check(TaisInstrumentalIndex.isCompleteStem(pendingVocals) && TaisInstrumentalIndex.isCompleteStem(pendingInstrumental)) {
                "Incomplete separation output; previous render was kept"
            }
            RetainedAudioFiles.publish(pendingVocals, vocalsFile)
            RetainedAudioFiles.publish(pendingInstrumental, instrumentalFile)
            StemResult(vocalsFile, instrumentalFile)
        } finally {
            pendingVocals.delete()
            pendingInstrumental.delete()
        }
    }

    private suspend fun separateOnDevice(
        songId: String,
        sourceAudioPath: String,
        vocalsFile: File,
        instrumentalFile: File,
        onChunkProgress: suspend (Int, Int) -> Unit
    ): StemResult {
        // One job at a time (separationMutex): whatever is in here was left by a killed one.
        val scratchDir = File(context.cacheDir, "stem_scratch").apply { deleteRecursively(); mkdirs() }
        try {
            decodeToScratch(sourceAudioPath, File(scratchDir, "mix.pcm")).use { mix ->
                // Only now: the model's half gigabyte is not held while the song is decoded.
                val model = taisAiEngine.prepareModel(STEM_SEPARATION_MODEL_ASSET)
                val expectedShape = intArrayOf(1, 4, FREQ_BINS, SEGMENT_FRAMES)
                require(model.inputShape.contentEquals(expectedShape) &&
                    model.outputShape.contentEquals(expectedShape)) {
                    "The separation model has an incompatible input/output shape"
                }
                StemScratch(File(scratchDir, "instrumental.pcm"), SAMPLE_RATE, SAMPLE_RATE).use { instrumental ->
                    val levels = StemWavWriter(vocalsFile, mix.frames, SAMPLE_RATE).use { vocals ->
                        separateChunks(mix, instrumental, vocals, onChunkProgress)
                    }
                    // Level-match the instrumental within available peak headroom: one linear gain, no distortion.
                    val flatMakeup = 10f.pow(INSTRUMENTAL_GAIN_DB / 20f)
                    val gain = StemAudioQuality.peakSafeGain(levels.peak, levels.rmsMatchGain(mix.frames) * flatMakeup)
                    StemWavWriter(instrumentalFile, instrumental.frames, SAMPLE_RATE).use { wav ->
                        val left = FloatArray(COPY_FRAMES)
                        val right = FloatArray(COPY_FRAMES)
                        var from = 0
                        while (from < instrumental.frames) {
                            currentCoroutineContext().ensureActive()
                            val count = min(COPY_FRAMES, instrumental.frames - from)
                            instrumental.read(from, count, left, right)
                            for (i in 0 until count) wav.add(left[i] * gain, right[i] * gain)
                            from += count
                        }
                    }
                }
            }
            return StemResult(vocalsFile, instrumentalFile)
        } finally {
            scratchDir.deleteRecursively()
        }
    }

    /** What the instrumental's gain needs to know about the whole song. */
    internal class Levels {
        private var mixSquares = 0.0
        private var instrumentalSquares = 0.0
        var peak = 0f
            private set

        fun add(mixLeft: Float, mixRight: Float, left: Float, right: Float) {
            check(left.isFinite() && right.isFinite()) { "Non-finite rendered audio" }
            mixSquares += mixLeft.toDouble() * mixLeft + mixRight.toDouble() * mixRight
            instrumentalSquares += left.toDouble() * left + right.toDouble() * right
            peak = maxOf(peak, abs(left), abs(right))
        }

        /** RMS of the mix over RMS of the instrumental. */
        fun rmsMatchGain(frames: Int): Float {
            val samples = (2.0 * frames).coerceAtLeast(1.0)
            val instrumentalRms = sqrt(instrumentalSquares / samples).toFloat()
            return if (instrumentalRms > 1e-6f) sqrt(mixSquares / samples).toFloat() / instrumentalRms else 1f
        }
    }

    // ---------------------------------------------------------------------------------------
    // Decode: any container/codec -> interleaved stereo float PCM, via MediaExtractor/MediaCodec
    // (same primitives as utils/AudioDecoder.kt, but this needs the sample rate and channel
    // count AudioDecoder's fixed-sample-count API doesn't expose, and a whole song must not be
    // held in memory).
    // ---------------------------------------------------------------------------------------

    private suspend fun decodeToScratch(source: String, file: File): StemScratch {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var scratch: StemScratch? = null
        var complete = false
        try {
            openDataSource(context, extractor, source)
            val trackIndex = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("No audio track found")
            extractor.selectTrack(trackIndex)
            val sourceFormat = extractor.getTrackFormat(trackIndex)
            var pcmFormat = sourceFormat
            var sampleRate = sourceFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = sourceFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val codec = MediaCodec.createDecoderByType(sourceFormat.getString(MediaFormat.KEY_MIME)!!)
            decoder = codec
            codec.configure(sourceFormat, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var outputEnded = false
            var lastProgressAt = android.os.SystemClock.elapsedRealtime()
            while (!outputEnded) {
                currentCoroutineContext().ensureActive()
                if (!inputEnded) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                        lastProgressAt = android.os.SystemClock.elapsedRealtime()
                    }
                }
                when (val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        pcmFormat = codec.outputFormat
                        val actualRate = pcmFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                        check(scratch == null || actualRate == sampleRate) { "Audio sample rate changed during decoding" }
                        sampleRate = actualRate
                        channels = pcmFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT, channels)
                        lastProgressAt = android.os.SystemClock.elapsedRealtime()
                    }
                    else -> if (index >= 0) {
                        try {
                            if (info.size > 0) {
                                val buffer = codec.getOutputBuffer(index)!!
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                // Made here: only now is the decoder's real sample rate known.
                                val sink = scratch ?: StemScratch(file, sampleRate, SAMPLE_RATE).also { scratch = it }
                                appendPcm(buffer, pcmFormat, channels, sink)
                            }
                            outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            lastProgressAt = android.os.SystemClock.elapsedRealtime()
                        } finally {
                            codec.releaseOutputBuffer(index, false)
                        }
                    }
                }
                check(android.os.SystemClock.elapsedRealtime() - lastProgressAt < 30_000L) {
                    "Audio decoder stopped making progress"
                }
            }
            val song = checkNotNull(scratch) { "The source contains no decodable audio" }
            song.finish()
            check(song.frames > 0) { "The source contains no decodable audio" }
            complete = true
            return song
        } finally {
            if (!complete) scratch?.close()
            decoder?.let { codec ->
                runCatching { codec.stop() }
                codec.release()
            }
            extractor.release()
        }
    }

    private fun appendPcm(buffer: ByteBuffer, format: MediaFormat, channelCount: Int, sink: StemScratch) {
        require(channelCount in 1..8) { "Unsupported audio channel layout: $channelCount" }
        val encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        val bytesPerSample = when (encoding) {
            AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AudioFormat.ENCODING_PCM_8BIT -> 1
            AudioFormat.ENCODING_PCM_16BIT -> 2
            else -> error("Unsupported decoded PCM format: $encoding")
        }
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        val frame = FloatArray(channelCount)
        while (buffer.remaining() >= bytesPerSample * channelCount) {
            for (channel in frame.indices) {
                frame[channel] = when (encoding) {
                    AudioFormat.ENCODING_PCM_FLOAT -> buffer.float
                    AudioFormat.ENCODING_PCM_32BIT -> buffer.int / 2147483648f
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                        val bits = (buffer.get().toInt() and 0xff) or
                            ((buffer.get().toInt() and 0xff) shl 8) or (buffer.get().toInt() shl 16)
                        bits / 8388608f
                    }
                    AudioFormat.ENCODING_PCM_8BIT -> ((buffer.get().toInt() and 0xff) - 128) / 128f
                    else -> buffer.short / 32768f
                }
                check(frame[channel].isFinite()) { "Decoded audio contains non-finite samples" }
            }
            var l = frame[0]
            var r = frame.getOrElse(1) { l }
            // Consume an entire interleaved frame. Previously surround channels were treated
            // as extra stereo frames, stretching songs and sending invalid audio to the model.
            if (channelCount >= 3 && channelCount != 4) {
                l += frame[2] * 0.7071f
                r += frame[2] * 0.7071f
            }
            when (channelCount) {
                4 -> { l += frame[2] * 0.7071f; r += frame[3] * 0.7071f }
                5 -> { l += frame[3] * 0.7071f; r += frame[4] * 0.7071f }
                6, 7, 8 -> {
                    l += frame[3] * 0.5f + frame[4] * 0.7071f
                    r += frame[3] * 0.5f + frame[5] * 0.7071f
                    if (channelCount == 7) { l += frame[6] * 0.5f; r += frame[6] * 0.5f }
                    if (channelCount == 8) { l += frame[6] * 0.7071f; r += frame[7] * 0.7071f }
                }
            }
            // Leave reconstruction's peak-safe gain to handle headroom without clipping here.
            sink.add(l, r)
        }
    }

    // ---------------------------------------------------------------------------------------
    // STFT -> model inference -> iSTFT, one model-input chunk (256 frames, ~5.9s) at a time. Chunks overlap by a quarter,
    // so once a chunk is added its first three quarters are final: they go to disk, and the part the next chunk still adds
    // to moves to the front. Memory is the same for every song length (about 31 MB).
    // ---------------------------------------------------------------------------------------

    internal suspend fun separateChunks(
        mix: StemScratch,
        instrumental: StemScratch,
        vocals: StemWavWriter,
        onChunkProgress: suspend (Int, Int) -> Unit
    ): Levels {
        val window = hannWindowPeriodic(FFT_SIZE)
        val totalFrames = 1 + mix.frames / HOP
        val chunkStride = (SEGMENT_FRAMES * (1f - CHUNK_OVERLAP)).toInt().coerceAtLeast(1)
        val chunkSamples = (SEGMENT_FRAMES - 1) * HOP + FFT_SIZE

        val mixLeft = FloatArray(chunkSamples)
        val mixRight = FloatArray(chunkSamples)
        val accumLeft = FloatArray(chunkSamples)
        val accumRight = FloatArray(chunkSamples)
        val weightSum = FloatArray(chunkSamples)
        val inputBuffer = ByteBuffer.allocateDirect(4 * 4 * FREQ_BINS * SEGMENT_FRAMES).order(ByteOrder.nativeOrder())
        val outputBuffer = ByteBuffer.allocateDirect(4 * 4 * FREQ_BINS * SEGMENT_FRAMES).order(ByteOrder.nativeOrder())
        val stereoMask = FloatArray(FREQ_BINS)
        val re = FloatArray(FFT_SIZE)
        val im = FloatArray(FFT_SIZE)
        val fft = Fft.Workspace(FFT_SIZE)
        val levels = Levels()

        var chunkStart = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val chunkLen = min(SEGMENT_FRAMES, totalFrames - chunkStart)
            val isLast = chunkStart + chunkLen >= totalFrames
            // The first STFT frame is centred on the song's first sample.
            val firstSample = chunkStart * HOP - FFT_SIZE / 2
            mix.readMirrored(firstSample, mixLeft, mixRight)

            inputBuffer.clear()
            writeChunkStft(inputBuffer, mixLeft, window, chunkLen, re, im, fft, planeOffset = 0)
            writeChunkStft(inputBuffer, mixRight, window, chunkLen, re, im, fft, planeOffset = 2)
            inputBuffer.rewind()

            outputBuffer.clear()
            taisAiEngine.runInference(STEM_SEPARATION_MODEL_ASSET, inputBuffer, outputBuffer)
            outputBuffer.rewind()

            for (t in 0 until chunkLen) {
                val w = triangularWeight(t, chunkLen)
                val sampleStart = t * HOP

                applySoftRatioMaskedSpectrum(outputBuffer, inputBuffer, t, modelPlaneOffset = 0, re, im, stereoMask)
                fft.transform(re, im, inverse = true)
                for (i in 0 until FFT_SIZE) {
                    accumLeft[sampleStart + i] += re[i] * window[i] * w
                }

                applySoftRatioMaskedSpectrum(outputBuffer, inputBuffer, t, modelPlaneOffset = 2, re, im, stereoMask)
                fft.transform(re, im, inverse = true)
                for (i in 0 until FFT_SIZE) {
                    accumRight[sampleStart + i] += re[i] * window[i] * w
                }

                for (i in 0 until FFT_SIZE) {
                    weightSum[sampleStart + i] += window[i] * window[i] * w
                }
            }

            val ready = if (isLast) chunkSamples else chunkStride * HOP
            for (i in max(0, -firstSample) until min(ready, mix.frames - firstSample)) {
                val weight = if (weightSum[i] > 1e-8f) weightSum[i] else 1f
                val left = accumLeft[i] / weight
                val right = accumRight[i] / weight
                levels.add(mixLeft[i], mixRight[i], left, right)
                instrumental.add(left, right)
                // Vocals = mix - instrumental (the complementary mask, see class doc).
                vocals.add(mixLeft[i] - left, mixRight[i] - right)
            }

            onChunkProgress(chunkStart + chunkLen, totalFrames)

            if (isLast) break
            for (buffer in arrayOf(accumLeft, accumRight, weightSum)) {
                System.arraycopy(buffer, ready, buffer, 0, chunkSamples - ready)
                buffer.fill(0f, chunkSamples - ready, chunkSamples)
            }
            chunkStart += chunkStride
        }
        instrumental.finish()
        return levels
    }

    /** Forward-STFTs the first [chunkLen] frames of [samples] straight into [buffer]'s NCHW planes. */
    private fun writeChunkStft(
        buffer: ByteBuffer,
        samples: FloatArray,
        window: FloatArray,
        chunkLen: Int,
        re: FloatArray,
        im: FloatArray,
        fft: Fft.Workspace,
        planeOffset: Int
    ) {
        val planeBytes = FREQ_BINS * SEGMENT_FRAMES * 4
        val reBase = planeOffset * planeBytes
        val imBase = (planeOffset + 1) * planeBytes

        for (t in 0 until SEGMENT_FRAMES) {
            if (t < chunkLen) {
                val start = t * HOP
                for (i in 0 until FFT_SIZE) {
                    re[i] = samples[start + i] * window[i]
                    im[i] = 0f
                }
                fft.transform(re, im, inverse = false)
            }
            for (f in 0 until FREQ_BINS) {
                val offset = f * SEGMENT_FRAMES + t
                buffer.putFloat(reBase + offset * 4, if (t < chunkLen) re[f] else 0f)
                buffer.putFloat(imBase + offset * 4, if (t < chunkLen) im[f] else 0f)
            }
        }
    }

    /**
     * Builds the masked instrumental spectrum for frame [t] directly (mirrored, ready to iFFT):
     * reads the model's raw prediction from [outputBuffer] and the original mix spectrum for the
     * exact same frame back out of [inputBuffer] (already computed once by [writeChunkStft] to
     * build the model's input — never recomputed), then applies the soft-ratio mask described in
     * the class doc. `re`/`im` are overwritten with `mask * mix`, not the raw model output.
     */
    private fun applySoftRatioMaskedSpectrum(
        outputBuffer: ByteBuffer,
        inputBuffer: ByteBuffer,
        t: Int,
        modelPlaneOffset: Int,
        re: FloatArray,
        im: FloatArray,
        stereoMask: FloatArray
    ) {
        val planeBytes = FREQ_BINS * SEGMENT_FRAMES * 4
        val reBase = modelPlaneOffset * planeBytes
        val imBase = (modelPlaneOffset + 1) * planeBytes

        for (f in 0 until FREQ_BINS) {
            val offset = f * SEGMENT_FRAMES + t
            val byteOffset = offset * 4
            val mixR = inputBuffer.getFloat(reBase + byteOffset)
            val mixI = inputBuffer.getFloat(imBase + byteOffset)

            // Link channel power before masking so a centered voice does not pull instruments
            // left/right as its level changes. Preserve each channel's original mix phase.
            if (modelPlaneOffset == 0) {
                var mixPower = 0f
                var vocalPower = 0f
                for (plane in 0 until 4) {
                    val mixed = inputBuffer.getFloat(plane * planeBytes + byteOffset)
                    val predicted = outputBuffer.getFloat(plane * planeBytes + byteOffset)
                    mixPower += mixed * mixed
                    vocalPower += predicted * predicted
                }
                stereoMask[f] = StemAudioQuality.linkedInstrumentalMask(mixPower, vocalPower, f * SAMPLE_RATE.toFloat() / FFT_SIZE)
            }
            val mask = stereoMask[f]

            val r = mixR * mask
            val i = mixI * mask
            re[f] = r
            im[f] = i
            if (f > 0) {
                re[FFT_SIZE - f] = r
                im[FFT_SIZE - f] = -i
            }
        }
        re[FREQ_BINS] = 0f // dropped Nyquist bin
        im[FREQ_BINS] = 0f
    }

    private fun triangularWeight(t: Int, chunkLen: Int): Float {
        if (chunkLen <= 1) return 1f
        val mid = (chunkLen - 1) / 2f
        return (1f - kotlin.math.abs(t - mid) / (mid + 1f)).coerceAtLeast(0.05f)
    }

    private fun hannWindowPeriodic(size: Int): FloatArray =
        FloatArray(size) { i -> (0.5 - 0.5 * cos(2.0 * Math.PI * i / size)).toFloat() }

    private companion object {
        const val TAG = "TaisStemSeparator"
        const val STEM_SEPARATION_MODEL_ASSET = "tais/stem_separation.tflite"
        const val SAMPLE_RATE = 44100
        const val FFT_SIZE = 6144
        const val FREQ_BINS = 3072 // dim_f — one-sided spectrum with the Nyquist bin dropped
        const val HOP = 1024
        const val SEGMENT_FRAMES = 256 // dim_t — ~5.9s per model-input chunk
        const val CHUNK_OVERLAP = 0.25f
        const val COPY_FRAMES = 65_536
        const val TIMEOUT_US = 10_000L
        const val INSTRUMENTAL_GAIN_DB = 1.5f
    }
}

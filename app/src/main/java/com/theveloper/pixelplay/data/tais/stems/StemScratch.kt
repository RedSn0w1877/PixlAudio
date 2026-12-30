package com.theveloper.pixelplay.data.tais.stems

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * Stereo samples in a scratch file (interleaved floats at the target rate): a song's length costs disk space, 0.35 MB a
 * second, and no memory. Written once, sample by sample, from any rate (linear interpolation: not audiophile-grade, adequate
 * for this auxiliary path). After [finish] it is read back a piece at a time.
 */
internal class StemScratch(file: File, sourceRate: Int, targetRate: Int) : Closeable {
    private val access = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val block = ByteBuffer.allocateDirect(BLOCK_FRAMES * FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    private val ratio = targetRate.toDouble() / sourceRate
    private val sameRate = sourceRate == targetRate
    private var received = 0L
    private var written = 0
    private var lastLeft = 0f
    private var lastRight = 0f

    /** Samples per channel that can be read; known after [finish]. */
    var frames = 0
        private set

    fun add(left: Float, right: Float) {
        if (sameRate) {
            put(left, right)
        } else {
            // Every output position between the last sample and this one.
            while (true) {
                val position = written / ratio
                if (position.toLong() >= received) break
                val fraction = (position - position.toLong()).toFloat()
                put(lastLeft * (1 - fraction) + left * fraction, lastRight * (1 - fraction) + right * fraction)
            }
            lastLeft = left
            lastRight = right
        }
        received++
    }

    fun finish() {
        val total = if (sameRate) received else (received * ratio).toLong()
        while (written < total) put(lastLeft, lastRight)
        flush()
        frames = total.toInt()
    }

    /** [count] samples from [from] on, into [left] and [right] from index [at] on. */
    fun read(from: Int, count: Int, left: FloatArray, right: FloatArray, at: Int = 0) {
        var done = 0
        while (done < count) {
            val step = min(BLOCK_FRAMES, count - done)
            block.clear()
            block.limit(step * FRAME_BYTES)
            val start = (from + done).toLong() * FRAME_BYTES
            while (block.hasRemaining()) {
                check(access.channel.read(block, start + block.position()) > 0) { "The scratch audio ended early" }
            }
            block.flip()
            for (i in at + done until at + done + step) {
                left[i] = block.getFloat()
                right[i] = block.getFloat()
            }
            done += step
        }
    }

    /**
     * Fills both arrays with the song from sample [from] on. Before its first and after its last sample the song is mirrored
     * (the reflect padding the model expects); what lies further out than that stays silent, nothing reads it.
     */
    fun readMirrored(from: Int, left: FloatArray, right: FloatArray) {
        val first = max(from, 0)
        val end = min(from + left.size, frames)
        read(first, end - first, left, right, at = first - from)
        fun mirror(index: Int) {
            val sample = from + index
            val source = (if (sample < 0) -sample else 2 * frames - 2 - sample).coerceIn(0, frames - 1) - from
            val known = source in left.indices
            left[index] = if (known) left[source] else 0f
            right[index] = if (known) right[source] else 0f
        }
        for (index in 0 until first - from) mirror(index)
        for (index in end - from until left.size) mirror(index)
    }

    private fun put(left: Float, right: Float) {
        block.putFloat(left)
        block.putFloat(right)
        written++
        if (!block.hasRemaining()) flush()
    }

    private fun flush() {
        block.flip()
        while (block.hasRemaining()) access.channel.write(block)
        block.clear()
    }

    override fun close() = access.close()

    private companion object {
        const val FRAME_BYTES = 8
        const val BLOCK_FRAMES = 16_384
    }
}

/** A 16-bit stereo WAV, written as its samples come. [frameCount] goes into the header, so it must be known up front. */
internal class StemWavWriter(file: File, frameCount: Int, sampleRate: Int) : Closeable {
    private val output = FileOutputStream(file)
    private val block = ByteBuffer.allocate(65_536).order(ByteOrder.LITTLE_ENDIAN)

    init {
        val dataSize = frameCount * 4
        block.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVEfmt ".toByteArray()).putInt(16)
        block.putShort(1).putShort(2) // PCM, stereo
        block.putInt(sampleRate).putInt(sampleRate * 4).putShort(4).putShort(16) // bytes a second, bytes a frame, bits
        block.put("data".toByteArray()).putInt(dataSize)
    }

    fun add(left: Float, right: Float) {
        if (block.remaining() < 4) flush()
        block.putShort((left.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort())
        block.putShort((right.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort())
    }

    private fun flush() {
        output.write(block.array(), 0, block.position())
        block.clear()
    }

    override fun close() = output.use {
        flush()
        it.fd.sync()
    }
}

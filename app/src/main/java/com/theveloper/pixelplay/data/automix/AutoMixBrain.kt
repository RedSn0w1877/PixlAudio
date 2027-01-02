package com.theveloper.pixelplay.data.automix

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.theveloper.pixelplay.automix.BeatModel
import com.theveloper.pixelplay.automix.SplitModel
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel

/**
 * The two models AutoMix listens with. They lie in the app (`assets/automix/`, not in the repository: the build that has none of them simply has
 * no AutoMix). One of them is open at a time, and only while it works: open they take 250 and 600 MB.
 */
object AutoMixBrain {
    private const val SPLIT = "automix/split.onnx"
    private const val BEAT = "automix/beat.onnx"

    /** Both models are in this build. */
    fun isHere(context: Context): Boolean = listOf(SPLIT, BEAT).all { name -> runCatching { context.assets.openFd(name).close() }.isSuccess }

    fun splitter(context: Context, threads: Int): Splitting = Splitting(Session(context, SPLIT, threads))
    fun beats(context: Context, threads: Int): Hearing = Hearing(Session(context, BEAT, threads))

    class Splitting internal constructor(private val s: Session) : SplitModel, Closeable {
        private val mix = floats(2 * 343_980); private val spec = floats(4 * 2048 * 336)
        override fun run(mix: FloatArray, spec: FloatArray, out: FloatArray, wave: FloatArray) =
            s.run(listOf(Input("mix", this.mix.fill(mix), longArrayOf(1, 2, 343_980)), Input("spec", this.spec.fill(spec), longArrayOf(1, 4, 2048, 336))), listOf(out, wave))
        override fun close() = s.close()
    }

    class Hearing internal constructor(private val s: Session) : BeatModel, Closeable {
        private val mel = floats(1500 * 128)
        override fun run(mel: FloatArray, beat: FloatArray, down: FloatArray) = s.run(listOf(Input("mel", this.mel.fill(mel), longArrayOf(1, 1500, 128))), listOf(beat, down))
        override fun close() = s.close()
    }

    internal class Input(val name: String, val data: FloatBuffer, val shape: LongArray)

    internal class Session(context: Context, asset: String, threads: Int) : Closeable {
        private val env = OrtEnvironment.getEnvironment()
        private val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            // With the plan for memory switched off it lets go of what it has used (see tools/automix: the files hide their sizes for the same reason).
            setMemoryPatternOptimization(false)
            // Threads that wait for work must not burn battery.
            addConfigEntry("session.intra_op.allow_spinning", "0")
        }
        // Read from inside the APK, without a second copy of 100 MB on the phone.
        private val session: OrtSession = context.assets.openFd(asset).use { fd -> fd.createInputStream().channel.use { c -> env.createSession(c.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length), options) } }
        private val one = OnnxTensor.createTensor(env, longArrayOf(1))

        fun run(inputs: List<Input>, outputs: List<FloatArray>) {
            val tensors = inputs.associate { it.name to OnnxTensor.createTensor(env, it.data, it.shape) }
            try { session.run(tensors + ("one" to one)).use { r -> outputs.forEachIndexed { i, o -> (r.get(i) as OnnxTensor).floatBuffer.get(o) } } } finally { tensors.values.forEach { it.close() } }
        }

        override fun close() { one.close(); session.close(); options.close() }
    }

    private fun floats(n: Int): FloatBuffer = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private fun FloatBuffer.fill(x: FloatArray): FloatBuffer { clear(); put(x); flip(); return this }
}

package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Takes music apart into drums, bass, the rest and the voice. Runs on the phone's processor; who runs it is not this module's business. */
interface SplitModel {
    /** [mix]: both channels of [Splitter.PIECE] samples, one after the other. [spec]: their spectrum. [out] gets the spectrum half, [wave] the wave half of every instrument. */
    fun run(mix: FloatArray, spec: FloatArray, out: FloatArray, wave: FloatArray)
}

/** Everything around the splitting model: the music is cut into pieces, turned into a spectrum and back, and the pieces are joined without a seam. */
class Splitter(private val model: SplitModel) {
    private val tones = Tones(N); private val window = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }; private val re = DoubleArray(N); private val im = DoubleArray(N)
    private val spec = FloatArray(4 * BINS * FRAMES); private val out = FloatArray(4 * 4 * BINS * FRAMES); private val wave = FloatArray(4 * 2 * PIECE)

    /** How many pieces [frames] samples make. */
    fun pieces(frames: Int) = if (frames <= PIECE) 1 else 1 + (frames - PIECE + HOP - 1) / HOP

    /** [l] and [r] at 44.1 kHz. [done] gets drums, bass, rest and voice one after the other: which one, its left and its right side. */
    fun split(l: FloatArray, r: FloatArray, step: (Int) -> Unit = {}, done: (Int, FloatArray, FloatArray) -> Unit) {
        val n = l.size; var mean = 0.0; for (i in 0 until n) mean += (l[i] + r[i]) * 0.5; mean /= max(1, n); var dev = 0.0; for (i in 0 until n) { val v = (l[i] + r[i]) * 0.5 - mean; dev += v * v }; val std = (sqrt(dev / max(1, n)) + 1e-8).toFloat(); val off = mean.toFloat()
        val sum = Array(8) { FloatArray(n) }; val weight = FloatArray(n); val mix = FloatArray(2 * PIECE); val count = pieces(n); val seam = PIECE - HOP
        for (p in 0 until count) {
            // The last piece ends where the music ends, so that it is a full one.
            val at = if (p == count - 1) max(0, n - PIECE) else p * HOP
            for (i in 0 until PIECE) { val q = at + i; mix[i] = if (q < n) (l[q] - off) / std else 0f; mix[PIECE + i] = if (q < n) (r[q] - off) / std else 0f }
            forward(mix); model.run(mix, spec, out, wave); backward()
            for (i in 0 until min(PIECE, n - at)) { val g = min(1f, min((i + 1f) / seam, (PIECE - i).toFloat() / seam)); weight[at + i] += g; for (c in 0..7) sum[c][at + i] += wave[c * PIECE + i] * g }
            step(p + 1)
        }
        for (k in 0..3) { val a = sum[2 * k]; val b = sum[2 * k + 1]; for (i in 0 until n) { val g = std / weight[i]; a[i] *= g; b[i] *= g }; done(k, a, b) }
    }

    /** Where sample [i] of the padded piece comes from: the piece, mirrored at both ends, twice over. */
    private fun mirror(i: Int): Int { val whole = FRAMES * JUMP + 2 * PAD; var k = i; if (k < 0) k = -k; if (k >= whole) k = 2 * whole - 2 - k; k -= PAD; if (k < 0) k = -k; if (k >= PIECE) k = 2 * PIECE - 2 - k; return k }

    private fun forward(mix: FloatArray) {
        val g = 1 / sqrt(N.toDouble())
        for (t in 0 until FRAMES) { val from = (t + 2) * JUMP - N / 2
            for (i in 0 until N) { val k = mirror(from + i); re[i] = mix[k] * window[i]; im[i] = mix[PIECE + k] * window[i] }; tones.run(re, im, false)
            for (b in 0 until BINS) { val j = (N - b) % N; spec[b * FRAMES + t] = ((re[b] + re[j]) / 2 * g).toFloat(); spec[(BINS + b) * FRAMES + t] = ((im[b] - im[j]) / 2 * g).toFloat(); spec[(2 * BINS + b) * FRAMES + t] = ((im[b] + im[j]) / 2 * g).toFloat(); spec[(3 * BINS + b) * FRAMES + t] = ((re[j] - re[b]) / 2 * g).toFloat() } }
    }

    /** Adds what the spectrum half says to the wave half. */
    private fun backward() {
        val g = sqrt(N.toDouble()) / 1.5
        for (k in 0..3) { val o = k * 4 * BINS * FRAMES; val a = 2 * k * PIECE; val b = a + PIECE
            for (t in 0 until FRAMES) { java.util.Arrays.fill(re, 0.0); java.util.Arrays.fill(im, 0.0)
                for (q in 0 until BINS) { val lr = out[o + q * FRAMES + t].toDouble(); val li = if (q == 0) 0.0 else out[o + (BINS + q) * FRAMES + t].toDouble(); val rr = out[o + (2 * BINS + q) * FRAMES + t].toDouble(); val ri = if (q == 0) 0.0 else out[o + (3 * BINS + q) * FRAMES + t].toDouble(); re[q] = lr - ri; im[q] = li + rr; if (q > 0) { re[N - q] = lr + ri; im[N - q] = -li + rr } }
                tones.run(re, im, true); val at = (t + 2) * JUMP - N / 2 - PAD; for (i in 0 until N) { val q = at + i; if (q in 0 until PIECE) { val w = window[i] * g; wave[a + q] += (re[i] * w).toFloat(); wave[b + q] += (im[i] * w).toFloat() } } } }
    }

    companion object { const val RATE = 44100; const val PIECE = 343980; const val BINS = 2048; const val FRAMES = 336; private const val N = 4096; private const val JUMP = 1024; private const val PAD = JUMP / 2 * 3; private const val HOP = PIECE * 85 / 100 }
}

/** Says for every fiftieth of a second how much it sounds like a beat, and like the first beat of a bar. */
interface BeatModel {
    /** [mel]: 1500 moments of 128 pitches each. */
    fun run(mel: FloatArray, beat: FloatArray, down: FloatArray)
}

/** Everything around the beat model. */
class BeatListener(private val model: BeatModel) {
    /** [mono] at 22.05 kHz. Returns both as shares from 0 to 1, fifty a second. */
    fun listen(mono: FloatArray, step: (Int, Int) -> Unit = { _, _ -> }): Pair<FloatArray, FloatArray> {
        val mel = spectrum(mono); val n = mel.size / BANDS; val beat = FloatArray(n) { -1000f }; val down = FloatArray(n) { -1000f }; val starts = ArrayList<Int>(); var s = -EDGE; while (s < n - EDGE) { starts += s; s += CHUNK - 2 * EDGE }; if (n > CHUNK - 2 * EDGE) starts[starts.size - 1] = n - (CHUNK - EDGE)
        val x = FloatArray(CHUNK * BANDS); val b = FloatArray(CHUNK); val d = FloatArray(CHUNK)
        // Backwards, so that an earlier piece has the last word where two meet.
        for ((i, at) in starts.withIndex().reversed()) { java.util.Arrays.fill(x, 0f); for (t in 0 until CHUNK) { val q = at + t; if (q in 0 until n) System.arraycopy(mel, q * BANDS, x, t * BANDS, BANDS) }; model.run(x, b, d); for (t in EDGE until CHUNK - EDGE) { val q = at + t; if (q in 0 until n) { beat[q] = b[t]; down[q] = d[t] } }; step(starts.size - i, starts.size) }
        fun share(v: FloatArray) = FloatArray(n) { (1 / (1 + Math.exp(-v[it].toDouble().coerceIn(-30.0, 30.0)))).toFloat() }
        return share(beat) to share(down)
    }

    companion object {
        const val RATE = 22050; const val CHUNK = 1500; const val BANDS = 128; private const val EDGE = 6; private const val N = 1024; private const val HOP = 441

        /** 128 pitches, fifty times a second, the way the model learned them. */
        internal fun spectrum(x: FloatArray): FloatArray {
            val n = x.size; val frames = n / HOP + 1; val f = Tones(N); val w = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }; val re = DoubleArray(N); val im = DoubleArray(N); val out = FloatArray(frames * BANDS); val g = 1 / sqrt(N.toDouble()); val size = DoubleArray(N / 2 + 1); val bank = bands()
            fun at(i: Int): Double { var k = if (i < 0) -i else i; if (k >= n) k = 2 * n - 2 - k; return if (k in 0 until n) x[k].toDouble() else 0.0 }
            for (t in 0 until frames) { for (i in 0 until N) { re[i] = at(t * HOP - N / 2 + i) * w[i]; im[i] = 0.0 }; f.run(re, im, false); for (b in size.indices) size[b] = sqrt(re[b] * re[b] + im[b] * im[b]) * g; for (m in 0 until BANDS) { val r = bank[m]; var v = 0.0; for (q in 1 until r.size) v += size[r[0].toInt() + q - 1] * r[q]; out[t * BANDS + m] = Math.log1p(1000 * v).toFloat() } }
            return out
        }

        /** Triangles, evenly spaced below 1 kHz and ever wider above. First entry: the first bin it uses. */
        private fun bands(): Array<DoubleArray> {
            fun mel(hz: Double) = if (hz < 1000) hz / (200 / 3.0) else 15 + Math.log(hz / 1000) / (Math.log(6.4) / 27)
            fun hz(m: Double) = if (m < 15) m * 200 / 3.0 else 1000 * Math.exp((m - 15) * Math.log(6.4) / 27)
            val lo = mel(30.0); val hi = mel(11000.0); val e = DoubleArray(BANDS + 2) { hz(lo + (hi - lo) * it / (BANDS + 1)) }; val bin = RATE / 2.0 / (N / 2)
            return Array(BANDS) { m -> val a = e[m]; val b = e[m + 1]; val c = e[m + 2]; val v = DoubleArray(N / 2 + 1) { k -> val f = k * bin; max(0.0, min((f - a) / (b - a), (c - f) / (c - b))) }; val first = v.indexOfFirst { it > 0 }.coerceAtLeast(0); val last = v.indexOfLast { it > 0 }.coerceAtLeast(first); DoubleArray(last - first + 2) { if (it == 0) first.toDouble() else v[first + it - 1] } }
        }
    }
}

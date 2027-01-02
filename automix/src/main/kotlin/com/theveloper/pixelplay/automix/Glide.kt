package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Plays one instrument of a song at another speed and in another key. Both may change while it plays, as slowly as one likes, so that two
 * songs can meet in tune and part again without anybody noticing. Made for everything that sings or rings; drums are cut instead.
 *
 * The sound is taken apart into its tones. Every tone goes on from where it was, whatever the speed, and what belongs to one tone stays
 * together, so that nothing sounds hollow. A tone that has just begun starts the way it does in the song, or plucked strings would lose their edge.
 */
internal object Glide {
    /**
     * At `to[k]` of the mix the song's sample `marks[k]` is heard, from [from] until [until]. [bend] says by how many semitones it is moved
     * at a sample of the mix. It begins as the song itself, sample for sample. With [back] it is made from its end, and ends as the song itself.
     */
    fun play(src: Pcm, marks: IntArray, to: IntArray, size: Int, from: Int, until: Int, back: Boolean, window: Int = 4096, bend: ((Int) -> Double)? = null): Bus {
        val out = Bus(size); val len = until - from; if (len <= 0) return out; val sign = if (back) -1 else 1; val n = window; val hop = n / 4; val half = n / 2
        // Which of the song's samples is heard at a moment of the mix.
        var seg = if (back) marks.size - 2 else 0
        fun place(i: Double): Double { while (seg < marks.size - 2 && i >= to[seg + 1]) seg++; while (seg > 0 && i < to[seg]) seg--; return marks[seg] + (i - to[seg]) * (marks[seg + 1] - marks[seg]) / (to[seg + 1] - to[seg]).toDouble() }
        fun mix(t: Double) = if (back) until - 1 - t else from + t
        // A higher key is a longer stretch that is then played faster. How far the faster player has come, every 64 samples.
        val way = if (bend == null) null else DoubleArray(len / 64 + 3).also { w -> for (k in 1 until w.size) w[k] = w[k - 1] + 64 * 2.0.pow(bend(mix((k - 0.5) * 64).toInt().coerceIn(from, until - 1)) / 12) }
        val total = if (way == null) len else ceil(way[len / 64 + 1]).toInt() + 16
        var step = 0; fun unwind(u: Double): Double { if (way == null || u <= 0) return u; while (step < way.size - 2 && way[step + 1] < u) step++; while (step > 0 && way[step] > u) step--; return 64 * (step + (u - way[step]) / (way[step + 1] - way[step])) }

        val yl = FloatArray(total + 2 * n); val yr = FloatArray(total + 2 * n); val f = Tones(n); val w = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }; val re = DoubleArray(n); val im = DoubleArray(n); val top = half + 1
        class Spec { val lr = DoubleArray(top); val li = DoubleArray(top); val rr = DoubleArray(top); val ri = DoubleArray(top) }
        var now = Spec(); var was = Spec(); val said = Spec(); val size2 = DoubleArray(top); val peak = IntArray(top); var last = Int.MIN_VALUE
        fun hear(c: Int, s: Spec) {
            for (j in 0 until n) { val k = c + sign * (j - half); re[j] = src.l(k) * w[j]; im[j] = src.r(k) * w[j] }; f.run(re, im, false)
            for (k in 0 until top) { val j = (n - k) % n; s.lr[k] = (re[k] + re[j]) / 2; s.li[k] = (im[k] - im[j]) / 2; s.rr[k] = (im[k] + im[j]) / 2; s.ri[k] = (re[j] - re[k]) / 2 }
        }
        var m = -2; var begun = false
        while (m * hop - half < total) {
            val c = Math.round(place(mix(unwind((m * hop).toDouble())))).toInt()
            // What the song played one step earlier, at its own speed: that is how far every tone turns in one step.
            if (last != Int.MIN_VALUE && c - sign * hop == last) { val t = was; was = now; now = t } else hear(c - sign * hop, was)
            hear(c, now); last = c
            if (!begun) { was.lr.copyInto(said.lr); was.li.copyInto(said.li); was.rr.copyInto(said.rr); was.ri.copyInto(said.ri); begun = true }
            for (k in 0 until top) size2[k] = now.lr[k] * now.lr[k] + now.li[k] * now.li[k] + now.rr[k] * now.rr[k] + now.ri[k] * now.ri[k]
            var peaks = 0; for (k in 2 until top - 2) { val v = size2[k]; if (v > 1e-9 && v >= size2[k - 1] && v > size2[k + 1] && v >= size2[k - 2] && v > size2[k + 2]) peak[peaks++] = k }
            var lo = 1
            for (q in 0 until max(1, peaks)) {
                val p = if (peaks == 0) 1 else peak[q]; val hi = if (q + 1 < peaks) { var b = p; var low = Double.MAX_VALUE; for (k in p..peak[q + 1]) if (size2[k] < low) { low = size2[k]; b = k }; b } else top - 2
                // How far this tone has been turned away from the song so far. It goes on with that.
                var zr = said.lr[p] * was.lr[p] + said.li[p] * was.li[p] + said.rr[p] * was.rr[p] + said.ri[p] * was.ri[p]; var zi = said.li[p] * was.lr[p] - said.lr[p] * was.li[p] + said.ri[p] * was.rr[p] - said.rr[p] * was.ri[p]
                val g = sqrt(zr * zr + zi * zi); val before = was.lr[p] * was.lr[p] + was.li[p] * was.li[p] + was.rr[p] * was.rr[p] + was.ri[p] * was.ri[p]
                if (g < 1e-12 || peaks == 0 || size2[p] > 9 * before) { zr = 1.0; zi = 0.0 } else { zr /= g; zi /= g }
                for (k in lo..hi) { val a = now.lr[k]; val b = now.li[k]; val x = now.rr[k]; val y = now.ri[k]; said.lr[k] = a * zr - b * zi; said.li[k] = a * zi + b * zr; said.rr[k] = x * zr - y * zi; said.ri[k] = x * zi + y * zr }; lo = hi + 1
            }
            for (k in intArrayOf(0, top - 1)) { said.lr[k] = now.lr[k]; said.li[k] = 0.0; said.rr[k] = now.rr[k]; said.ri[k] = 0.0 }
            for (k in 0 until top) { val j = (n - k) % n; re[k] = said.lr[k] - said.ri[k]; im[k] = said.li[k] + said.rr[k]; if (j != k) { re[j] = said.lr[k] + said.ri[k]; im[j] = -said.li[k] + said.rr[k] } }
            f.run(re, im, true); val o = m * hop - half + n; for (i in 0 until n) { val q = o + i; if (q in yl.indices) { val g = w[i] / 1.5; yl[q] += (re[i] * g).toFloat(); yr[q] += (im[i] * g).toFloat() } }; m++
        }
        if (way == null) { for (t in 0 until len) { val i = if (back) until - 1 - t else from + t; if (i in 0 until size) { out.l[i] = yl[t + n]; out.r[i] = yr[t + n] } }; return out }
        for (t in 0 until len) {
            val i = if (back) until - 1 - t else from + t; if (i !in 0 until size) continue; val b = t shr 6; val u = way[b] + (way[b + 1] - way[b]) * (t and 63) / 64.0; val k = floor(u).toInt(); val x = ((u - k) * FINE).toInt(); val q = x * TAPS
            if (x == 0) { out.l[i] = yl[k + n]; out.r[i] = yr[k + n]; continue }; var l = 0f; var r = 0f; for (j in 0 until TAPS) { val z = k + n + j - TAPS / 2 + 1; if (z < 0 || z >= yl.size) continue; val g = SINC[q + j]; l += yl[z] * g; r += yr[z] * g }; out.l[i] = l; out.r[i] = r
        }
        return out
    }

    /** The sound of [x] between two of its samples. */
    inline fun read(x: Pcm, q: Double, out: (Float, Float) -> Unit) {
        val k = floor(q).toInt(); val f = ((q - k) * FINE).toInt(); if (f == 0) { out(x.l(k), x.r(k)); return }; var l = 0f; var r = 0f
        for (j in 0 until TAPS) { val g = SINC[f * TAPS + j]; val z = k + j - TAPS / 2 + 1; l += x.l(z) * g; r += x.r(z) * g }; out(l, r)
    }

    const val TAPS = 16; const val FINE = 1024
    /** Reads between two samples. A little less than all highs, so that a higher key doesn't fold back. */
    val SINC = FloatArray(FINE * TAPS) { q -> val f = (q / TAPS) / FINE.toDouble(); val x = (q % TAPS - TAPS / 2 + 1) - f; val cut = 0.94; val s = if (kotlin.math.abs(x) < 1e-9) cut else sin(PI * x * cut) / (PI * x); (s * (0.5 + 0.5 * cos(PI * (x / (TAPS / 2.0)).coerceIn(-1.0, 1.0)))).toFloat() }
        .also { t -> for (f in 0 until FINE) { var s = 0f; for (j in 0 until TAPS) s += t[f * TAPS + j]; for (j in 0 until TAPS) t[f * TAPS + j] /= s } }
}

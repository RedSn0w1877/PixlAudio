package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Two-pole filters after Butterworth, as many in a row as asked for, for whole pieces of sound. Works like SciPy's `butter` with `sosfilt`. */
internal class Poles(private val rows: List<DoubleArray>) {
    fun run(x: FloatArray): FloatArray { val y = x.copyOf(); for (r in rows) pass(y, r, false, 0.0); return y }

    /** Forwards and backwards: nothing moves in time. The ends are held for a moment, or the filter would start with a bang. */
    fun both(x: FloatArray): FloatArray {
        val pad = min(3 * (2 * rows.size + 1), x.size - 1); val n = x.size; if (n < 2) return x.copyOf()
        val y = FloatArray(n + 2 * pad) { i -> val k = i - pad; if (k < 0) 2 * x[0] - x[-k] else if (k >= n) 2 * x[n - 1] - x[2 * n - 2 - k] else x[k] }
        for (r in rows) pass(y, r, false, y[0].toDouble()); for (r in rows) pass(y, r, true, y[y.size - 1].toDouble()); return y.copyOfRange(pad, pad + n)
    }

    private fun pass(y: FloatArray, r: DoubleArray, back: Boolean, first: Double) {
        // Starts as if the first value had been there forever.
        val (b0, b1, b2, a1, a2) = r; val gain = (b0 + b1 + b2) / (1 + a1 + a2); val u = first; var s1 = (gain - b0) * u; var s2 = (b2 - a2 * gain) * u
        var i = if (back) y.size - 1 else 0; val step = if (back) -1 else 1; repeat(y.size) { val v = y[i].toDouble() + 1e-20; val o = b0 * v + s1; s1 = b1 * v - a1 * o + s2; s2 = b2 * v - a2 * o; y[i] = o.toFloat(); i += step }
    }

    companion object {
        fun low(hz: Double, rate: Double, order: Int = 2) = Poles(make(hz, rate, order, false))
        fun high(hz: Double, rate: Double, order: Int = 2) = Poles(make(hz, rate, order, true))
        private fun make(hz: Double, rate: Double, order: Int, high: Boolean): List<DoubleArray> { val k = tan(PI * hz / rate); return (0 until order / 2).map { i -> val q = 1 / (2 * sin(PI * (2 * i + 1) / (2 * order))); val n = 1 / (1 + k / q + k * k); val g = if (high) n else k * k * n; doubleArrayOf(g, if (high) -2 * g else 2 * g, g, 2 * (k * k - 1) * n, (1 - k / q + k * k) * n) } }
        /** How loud it feels (the "K" curve of loudness meters). */
        fun ear(rate: Double): Poles { val w = 2 * PI * 1681; val c = 2 * rate; val b = doubleArrayOf(1.58, w * 1.2, w * w); val a = doubleArrayOf(1.0, w / .7072, w * w); fun z(p: DoubleArray) = doubleArrayOf(p[0] * c * c + p[1] * c + p[2], 2 * p[2] - 2 * p[0] * c * c, p[0] * c * c - p[1] * c + p[2])
            val bz = z(b); val az = z(a); return Poles(listOf(doubleArrayOf(bz[0] / az[0], bz[1] / az[0], bz[2] / az[0], az[1] / az[0], az[2] / az[0])) + make(38.0, rate, 2, true)) }
    }
}

internal object Signal {
    fun db(v: Double) = 10 * log10(max(v, 1e-10))

    /** The value below which [p] percent lie, between two of them if need be. */
    fun percentile(x: DoubleArray, p: Double): Double { if (x.isEmpty()) return 0.0; val s = x.sortedArray(); val k = p / 100 * (s.size - 1); val i = floor(k).toInt().coerceAtMost(s.size - 1); return if (i + 1 < s.size) s[i] + (s[i + 1] - s[i]) * (k - i) else s[i] }
    fun median(x: DoubleArray) = percentile(x, 50.0)

    /** The mean over [n] values around each one; at the ends the values are mirrored. */
    fun around(x: DoubleArray, n: Int): DoubleArray { val m = x.size; if (m == 0) return x; val l = n / 2; fun at(i: Int): Double { var k = i; if (m == 1) return x[0]; while (k < 0 || k >= m) k = if (k < 0) -k - 1 else 2 * m - 1 - k; return x[k] }
        val o = DoubleArray(m); var s = 0.0; for (i in -l until n - l) s += at(i); for (i in 0 until m) { o[i] = s / n; s += at(i - l + n) - at(i - l) }; return o }

    /** [x] at another sampling rate: every new value is made from 32 old ones. */
    fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to) return x; val n = (x.size.toLong() * to / from).toInt(); val step = from.toDouble() / to; val cut = min(1.0, to / from.toDouble()) * 0.95; val half = (16 / cut).toInt(); val fine = 512; val t = Array(fine) { f -> val u = f / fine.toDouble(); FloatArray(2 * half) { j -> val d = j - half + 1 - u; val w = d / half; val s = if (abs(d) < 1e-9) cut else sin(PI * d * cut) / (PI * d); (s * (0.42 + 0.5 * cos(PI * w) + 0.08 * cos(2 * PI * w))).toFloat() }.also { r -> val sum = r.sum(); for (j in r.indices) r[j] /= sum } }
        return FloatArray(n) { i -> val p = i * step; val k = floor(p).toInt(); val r = t[((p - k) * fine).toInt().coerceAtMost(fine - 1)]; var v = 0f; for (j in r.indices) { val q = k + j - half + 1; if (q in x.indices) v += x[q] * r[j] }; v }
    }
}

private operator fun DoubleArray.component5() = this[4]

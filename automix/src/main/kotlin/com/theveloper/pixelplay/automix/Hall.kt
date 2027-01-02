package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A hall: what goes in comes out as a long, soft, wide tail. Sixteen echoes feed each other so evenly that none can be heard on its
 * own, they wander a little so that nothing rings like metal, and the highs die first, as in a real room. As loud as what goes in.
 */
internal class Room(whole: Int, size: Double, /** Above this many Hz the tail dies quickly. */ tone: Double = 0.0) {
    var outL = 0f; var outR = 0f
    /** A tail has no highs worth keeping, so the hall works on every second sample: half the time, half the memory. */
    private val rate = whole / 2; private var odd = false; private var heldL = 0f; private var heldR = 0f; private var nowL = 0f; private var nowR = 0f; private var wasL = 0f; private var wasR = 0f
    /** How long it takes until the tail is gone, in seconds. */
    private val long = 0.9 * 11.0.pow(((size - 0.72) / 0.265).coerceIn(0.0, 1.0)); private val scale = 0.75 + 0.5 * ((size - 0.72) / 0.265).coerceIn(0.0, 1.0)
    private val lines = IntArray(16) { (MS[it] * scale * rate / 1000).toInt() }; private val mask = Integer.highestOneBit(lines.max() + 64) * 2 - 1; private val tape = Array(16) { FloatArray(mask + 1) }
    private val stay = FloatArray(16) { 10.0.pow(-3.0 * lines[it] / (long * rate)).toFloat() }; private val dark = FloatArray(16); private val low = FloatArray(16)
    private val soft = (1 - exp(-2 * PI * (if (tone > 0) tone.coerceIn(900.0, 12000.0) else 5200.0 - 1700.0 * scale) / rate)).toFloat(); private val thin = (1 - exp(-2 * PI * 120.0 / rate)).toFloat(); private val v = FloatArray(16); private val wander = FloatArray(16); private val step = FloatArray(16); private var w = 0
    private val even = sqrt(2 * (1 - stay.average().pow(2))).toFloat() * 1.9f
    private class Blur(n: Int, val g: Float) { private val b = FloatArray(n); private var i = 0; fun run(x: Float): Float { val y = b[i]; val o = y - g * x; b[i] = x + g * o; if (++i == b.size) i = 0; return o } }
    private val blurL = BLUR.map { Blur((it * rate / 44100.0).toInt(), 0.62f) }; private val blurR = BLUR.map { Blur((it * 1.07 * rate / 44100.0).toInt() + 3, 0.62f) }

    fun feed(m: Float) = feed(m * 0.5f, m * 0.5f)

    /** One sample of each side. */
    fun feed(l: Float, r: Float) {
        if (odd) { wasL = nowL; wasR = nowR; ring((l + heldL) * 0.5f, (r + heldR) * 0.5f); outL = (wasL + nowL) * 0.5f; outR = (wasR + nowR) * 0.5f } else { heldL = l; heldR = r; outL = nowL; outR = nowR }; odd = !odd
    }

    private fun ring(l: Float, r: Float) {
        if (w and 63 == 0) { val t = w.toDouble() / rate; for (k in 0 until 16) { val to = (7.0 * (1 + sin(2 * PI * (0.11 + 0.043 * k) * t + k * 1.9))).toFloat(); step[k] = (to - wander[k]) / 64 } }
        var x = l + 1e-15f; for (b in blurL) x = b.run(x); var y = r + 1e-15f; for (b in blurR) y = b.run(y)
        var a = 0f; var c = 0f
        for (k in 0 until 16) {
            wander[k] += step[k]; val back = lines[k] + wander[k]; val i = back.toInt(); val f = back - i; val t = tape[k]; val s = t[(w - i) and mask] * (1 - f) + t[(w - i - 1) and mask] * f
            dark[k] += (s - dark[k]) * soft; low[k] += (dark[k] - low[k]) * thin; val o = (dark[k] - low[k]) * stay[k]; v[k] = o; if (k and 1 == 0) a += if (k and 2 == 0) o else -o else c += if (k and 2 == 0) o else -o
        }
        // Everyone hears everyone.
        var h = 8; while (h > 0) { var k = 0; while (k < 16) { for (j in k until k + h) { val p = v[j]; val q = v[j + h]; v[j] = p + q; v[j + h] = p - q }; k += 2 * h }; h = h shr 1 }
        for (k in 0 until 16) tape[k][w and mask] = v[k] * 0.25f + (if (k and 1 == 0) x else y) * (if (k and 4 == 0) 0.3535f else -0.3535f)
        w++; nowL = a * even; nowR = c * even
    }

    fun run(inL: FloatArray, inR: FloatArray, outL: FloatArray, outR: FloatArray, from: Int, until: Int, gain: Float) { for (i in from until until) { feed(inL[i], inR[i]); outL[i] += this.outL * gain; outR[i] += this.outR * gain } }

    private companion object { val MS = doubleArrayOf(29.7, 37.1, 41.1, 43.7, 47.3, 53.9, 59.3, 61.7, 67.1, 71.9, 76.3, 79.9, 83.3, 89.1, 94.7, 99.1); val BLUR = intArrayOf(142, 107, 379, 277) }
}

/** Takes music apart into its tones and puts it together again. */
internal class Tones(private val n: Int) {
    private val cosine = DoubleArray(n / 2) { cos(2 * PI * it / n) }; private val sine = DoubleArray(n / 2) { sin(2 * PI * it / n) }; private val turn = IntArray(n).also { r -> val bits = Integer.numberOfTrailingZeros(n); for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bits) }
    fun run(re: DoubleArray, im: DoubleArray, back: Boolean) {
        for (i in 0 until n) { val j = turn[i]; if (j > i) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b } }
        var h = 1; while (h < n) { val jump = n / (2 * h); var i = 0; while (i < n) { var t = 0; for (j in i until i + h) { val c = cosine[t]; val s = if (back) sine[t] else -sine[t]; val x = re[j + h] * c - im[j + h] * s; val y = re[j + h] * s + im[j + h] * c; re[j + h] = re[j] - x; im[j + h] = im[j] - y; re[j] += x; im[j] += y; t += jump }; i += 2 * h }; h *= 2 }
        if (back) for (i in 0 until n) { re[i] /= n.toDouble(); im[i] /= n.toDouble() }
    }
}

/**
 * A pad made of the song itself: a few bars of its melody and its voice, slowed down until only a floating chord is left. No attack,
 * no beat, no speed, so it goes together with any tempo.
 */
internal object Pad {
    private const val N = 16384

    /** [n] samples of it. It walks through [src] from [from] to [to] and back again, [slow] times slower than the music. */
    fun of(src: Bus, from: Int, to: Int, n: Int, slow: Double, rate: Int, seed: Int): Bus {
        val out = Bus(n + N); val span = (to - from - N).coerceAtLeast(1); val hop = N / 4; val f = Tones(N); val dice = Dice(seed); val w = DoubleArray(N) { sin(PI * (it + 0.5) / N).pow(1.5) }
        val re = DoubleArray(N); val im = DoubleArray(N); var usual = 0.0; for (k in 0 until 24) { val p = from + span * k / 24; var i = 0; while (i < N) { val j = p + i; if (j in 0 until src.size) usual += src.l[j] * src.l[j] + src.r[j] * src.r[j]; i += 8 } }; usual = usual / 24 + 1e-9; var at = -N / 2; val low = (170.0 * N / rate).toInt(); val high = (9500.0 * N / rate).toInt()
        while (at < n) {
            val walk = (max(0, at) / slow).toInt() % (2 * span); val p = from + if (walk < span) walk else 2 * span - walk
            for (i in 0 until N) { val k = p + i; val g = w[i]; re[i] = if (k in 0 until src.size) src.l[k] * g else 0.0; im[i] = if (k in 0 until src.size) src.r[k] * g else 0.0 }
            // Steady, even where the singer takes a breath.
            var here = 1e-9; var q = 0; while (q < N) { val j = p + q; if (j in 0 until src.size) here += src.l[j] * src.l[j] + src.r[j] * src.r[j]; q += 8 }; val calm = (usual / here).pow(0.42).coerceIn(0.35, 3.0)
            f.run(re, im, false)
            // Both sides lie in one transform; every tone gets a new phase, the same left and right, so each stays where it was.
            re[0] = 0.0; im[0] = 0.0; re[N / 2] = 0.0; im[N / 2] = 0.0
            for (k in 1 until N / 2) {
                val j = N - k; val lr = (re[k] + re[j]) / 2; val li = (im[k] - im[j]) / 2; val rr = (im[k] + im[j]) / 2; val ri = (re[j] - re[k]) / 2; val a = 2 * PI * dice.next(); val c = cos(a); val s = sin(a)
                val g = calm * (if (k < low) (k / low.toDouble()).pow(3) else 1.0) * (if (k > high) (high / k.toDouble()).pow(3) else 1.0); val xr = (lr * c - li * s) * g; val xi = (lr * s + li * c) * g; val yr = (rr * c - ri * s) * g; val yi = (rr * s + ri * c) * g
                re[k] = xr - yi; im[k] = xi + yr; re[j] = xr + yi; im[j] = -xi + yr
            }
            f.run(re, im, true); for (i in 0 until N) { val o = at + i; if (o in 0 until n) { out.l[o] += (re[i] * w[i]).toFloat(); out.r[o] += (im[i] * w[i]).toFloat() } }
            at += hop
        }
        // As loud as the music it was made of.
        fun power(b: Bus, x: Int, y: Int): Double { var e = 1e-9; var i = max(0, x); while (i < min(y, b.size)) { e += b.l[i] * b.l[i] + b.r[i] * b.r[i]; i += 3 }; return e / max(1, (min(y, b.size) - max(0, x)) / 3) }
        val g = sqrt(power(src, from, to) / power(out, 0, n)).coerceAtMost(4.0).toFloat(); return Bus(FloatArray(n) { out.l[it] * g }, FloatArray(n) { out.r[it] * g })
    }
}

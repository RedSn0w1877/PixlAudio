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

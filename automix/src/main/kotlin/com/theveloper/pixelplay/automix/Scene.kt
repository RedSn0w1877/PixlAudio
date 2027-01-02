package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/** Two channels that effects work on. */
class Bus(val l: FloatArray, val r: FloatArray) {
    constructor(n: Int) : this(FloatArray(n), FloatArray(n))
    val size: Int get() = l.size
    fun copy() = Bus(l.copyOf(), r.copyOf())
    fun add(o: Bus, g: Float = 1f, from: Int = 0, until: Int = size) { for (i in from until min(until, min(size, o.size))) { l[i] += o.l[i] * g; r[i] += o.r[i] * g } }
}

/** One drum hit, cut out of a song. */
class Hit(val l: FloatArray, val r: FloatArray)

/** The new song's own kick, snare and hat, so that whatever is built with them already sounds like it. */
class Kit(val kick: Hit?, val snare: Hit?, val hat: Hit?) {
    companion object {
        /** Listens to the beats at [marks] (samples of [drums]) and keeps the clearest hit of each kind. */
        fun of(drums: Pcm, marks: IntArray): Kit {
            if (marks.size < 3) return Kit(null, null, null)
            val rate = drums.rate; val half = ArrayList<Int>(); for (k in 0 until marks.size - 1) { half += marks[k]; half += (marks[k] + marks[k + 1]) / 2 }
            class Look(val at: Int, val low: Double, val high: Double, val air: Double)
            val looks = half.map { m ->
                // Where exactly does it start? The steepest rise near the beat.
                val w = rate / 400; var was = 1e-7; var top = 0.0; var at = m
                for (q in -12..14) { var e = 1e-7; for (i in 0 until w) { val v = drums.l(m + q * w + i) + drums.r(m + q * w + i); e += v * v }; if (q > -12 && e / (was + 2e-4) > top) { top = e / (was + 2e-4); at = m + q * w }; was = e }
                val f = Filter(rate); val g = Filter(rate); val h = Filter(rate); f.set(130.0, 0.7); g.set(900.0, 0.7); h.set(6500.0, 0.7); var a = 0.0; var b = 0.0; var c = 0.0
                for (i in 0 until rate / 11) { val x = drums.l(at + i); val y = drums.r(at + i); f.feed(x, y); g.feed(x, y); h.feed(x, y); a += f.lowL * f.lowL; b += g.highL * g.highL; c += h.highL * h.highL }
                Look(at, a, b, c)
            }
            fun cut(o: Look?, seconds: Double): Hit? {
                if (o == null) return null; val n = (rate * seconds).toInt(); var most = 1e-4f
                for (i in 0 until n) most = max(most, max(kotlin.math.abs(drums.l(o.at + i)), kotlin.math.abs(drums.r(o.at + i)))); if (most < 0.02f) return null
                val g = 0.8f / most; fun side(f: (Int) -> Float) = FloatArray(n) { i -> f(o.at + i) * g * min(1f, i / 20f) * (if (i < n / 2) 1f else (0.5 + 0.5 * cos(PI * (i - n / 2) / (n / 2))).toFloat()) }
                return Hit(side(drums::l), side(drums::r))
            }
            val snare = looks.maxByOrNull { it.high / (1 + 3 * it.low / (it.high + 1e-6)) }; val kick = looks.maxByOrNull { it.low / (1 + 0.6 * it.high / (it.low + 1e-6)) }
            val hat = looks.filter { it.air > 1e-4 }.maxByOrNull { it.air / (it.low + 0.4 * it.high + 1e-5) }
            return Kit(cut(kick, 0.16), cut(snare, 0.20), cut(hat, 0.07))
        }
    }
}

/** Where an effect plays: from sample [from] to sample [to] of the mix, and where every beat of the mix is. */
class Scene(val beats: IntArray, val rate: Int, val from: Int, val to: Int, /** The note the new song rests on, 0 is C. */ val note: Int = 9, val kit: Kit? = null, val seed: Int = 1) {
    /** Which beat is playing at sample [i], with its fraction. */
    fun beat(i: Int): Double {
        if (i <= beats[0]) return (i - beats[0]).toDouble() / (beats[1] - beats[0])
        var lo = 0; var hi = beats.size - 1; if (i >= beats[hi]) return hi + (i - beats[hi]).toDouble() / (beats[hi] - beats[hi - 1])
        while (hi - lo > 1) { val m = (lo + hi) / 2; if (beats[m] <= i) lo = m else hi = m }
        return lo + (i - beats[lo]).toDouble() / (beats[lo + 1] - beats[lo])
    }

    fun at(x: Double): Int {
        val last = beats.size - 1; val k = kotlin.math.floor(x).toInt()
        return when { k < 0 -> beats[0] + (x * (beats[1] - beats[0])).toInt(); k >= last -> beats[last] + ((x - last) * (beats[last] - beats[last - 1])).toInt(); else -> beats[k] + ((x - k) * (beats[k + 1] - beats[k])).toInt() }
    }

    /** The length of a beat at sample [i]. */
    fun length(i: Int): Int { val k = beat(i).toInt().coerceIn(0, beats.size - 2); return beats[k + 1] - beats[k] }
    fun narrow(a: Int, b: Int) = Scene(beats, rate, a, b, note, kit, seed)
}

/** 12 dB an octave, all three ways at once, and it can move while it plays. */
internal class Filter(private val rate: Int) {
    private companion object { /** Silence that is not quite zero: numbers that fade out forever are a hundred times slower to work with. */ const val TINY = 1e-18 }
    var lowL = 0f; var lowR = 0f; var bandL = 0f; var bandR = 0f; var highL = 0f; var highR = 0f
    private var k = 1.4; private var a1 = 0.0; private var a2 = 0.0; private var a3 = 0.0; private val s = DoubleArray(4)
    fun set(hz: Double, q: Double) { val g = tan(PI * hz.coerceIn(10.0, rate * 0.45) / rate); k = 1 / q; a1 = 1 / (1 + g * (g + k)); a2 = g * a1; a3 = g * a2 }
    fun feed(x: Float, y: Float) {
        run { val x = x + TINY; val v3 = x - s[1]; val v1 = a1 * s[0] + a2 * v3; val v2 = s[1] + a2 * s[0] + a3 * v3; s[0] = 2 * v1 - s[0]; s[1] = 2 * v2 - s[1]; lowL = v2.toFloat(); bandL = v1.toFloat(); highL = (x - k * v1 - v2).toFloat() }
        run { val y = y + TINY; val v3 = y - s[3]; val v1 = a1 * s[2] + a2 * v3; val v2 = s[3] + a2 * s[2] + a3 * v3; s[2] = 2 * v1 - s[2]; s[3] = 2 * v2 - s[3]; lowR = v2.toFloat(); bandR = v1.toFloat(); highR = (y - k * v1 - v2).toFloat() }
    }
}

/** A tape loop that can be read anywhere behind the head. */
internal class Tape(seconds: Double, rate: Int) {
    private val l = FloatArray((seconds * rate).toInt() + 8); private val r = FloatArray(l.size); private var w = 0; var outL = 0f; var outR = 0f
    fun write(x: Float, y: Float) { l[w] = x; r[w] = y; w = (w + 1) % l.size }
    /** [back] samples ago; 1 is what was written last. */
    fun read(back: Double) { val b = back.coerceIn(1.0, l.size - 3.0); val k = b.toInt(); val f = (b - k).toFloat(); val i = (w - k + l.size) % l.size; val j = (i - 1 + l.size) % l.size; outL = l[i] * (1 - f) + l[j] * f; outR = r[i] * (1 - f) + r[j] * f }
}

/** Always the same dice: the same two songs make the same mix. */
internal class Dice(seed: Int) {
    private var x = seed * 747796405 + 1013904223
    fun next(): Double { x = x * 1664525 + 1013904223; var y = x xor (x ushr 15); y *= -2048144789; y = y xor (y ushr 13); return (y ushr 1) / 2147483648.0 }
    fun of(n: Int) = (next() * n).toInt().coerceIn(0, n - 1)
    fun <T> pick(l: List<T>, weight: (T) -> Double): T { val w = l.map { max(0.0, weight(it)) }; var t = next() * w.sum(); for (i in l.indices) { t -= w[i]; if (t <= 0) return l[i] }; return l.last() }
}

internal fun semis(n: Double) = 2.0.pow(n / 12)

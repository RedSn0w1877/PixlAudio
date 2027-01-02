package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * For two songs whose speeds don't fit. Nothing is cut out of either: bars are added between them. The old song plays to the end of
 * its part, its harmonies ring out in a big room, its drums go on alone and change their speed bar by bar until they have the new
 * song's. Meanwhile the new song's first bars come closer from behind a wall. The loop gets shorter, a breath, and it is there.
 */
internal object Bridge {
    fun render(p: MixPlan, a: Pcm, b: Pcm, pa: Parts, pb: Parts): RenderedMix {
        val rate = a.rate; val bars = p.bars; val beats = bars * 4; val eb = p.a.beatOfBar(p.exit); val from = eb - 8
        val marks = IntArray(9) { Math.round(p.a.beatTime(from + it) * rate).toInt() }
        // The grid: two bars of the old song as they are, the bridge, and the new song.
        val la = (marks[8] - marks[4]) / 4.0; val lb = p.b.beatLength(p.entry, p.entry + 4) * rate; val grid = IntArray(beats + 1); var t = (marks[8] - marks[0]).toDouble(); grid[0] = t.toInt()
        for (k in 0 until beats) { val u = ((k + 0.5) / (beats - 2)).coerceAtMost(1.0); val s = u * u * (3 - 2 * u); t += exp(ln(la) * (1 - s) + ln(lb) * s); grid[k + 1] = Math.round(t).toInt() }
        val one = grid[0]; val hit = grid.last(); val n = hit + (rate * 4.5).toInt(); val al = FloatArray(n); val ar = FloatArray(n)
        for (i in 0 until one) { al[i] = a.l(marks[0] + i); ar[i] = a.r(marks[0] + i) }

        // The harmonies and the voice end here and ring out in the room; the drums stay.
        val roomL = FloatArray(n); val roomR = FloatArray(n); val send = rate * 6 / 10
        for (i in max(0, one - send) until one) { val w = sin(PI / 2 * (i - one + send) / send); val s = marks[0] + i; roomL[i] = ((a.l(s) - pa.drums.l(s) - pa.bass.l(s)) * w).toFloat(); roomR[i] = ((a.r(s) - pa.drums.r(s) - pa.bass.r(s)) * w).toFloat() }
        val el = FloatArray(n); val er = FloatArray(n); Room(rate, 0.90).run(roomL, roomR, el, er, max(0, one - send), n, 0.55f)
        for (i in 0 until one) { val w = (1 - (one - i) / (rate * 0.15f)).coerceIn(0f, 1f); el[i] *= w; er[i] *= w }

        // The last bar of drums, over and over. Every hit is placed on the changing beat, so it never smears.
        val src = IntArray(17) { q -> val k = 4 + q / 4; if (q == 16) marks[8] else marks[k] + (marks[k + 1] - marks[k]) * (q % 4) / 4 }
        val last = p.a.bars[min(p.exit, p.a.bars.size) - 1].drums; val usual = p.a.bars.map { it.drums }.sorted().let { it[it.size * 17 / 20] }
        val lift = 10.0.pow((usual - last).coerceIn(0.0, 7.0) / 20).toFloat()
        fun place(q: Int, at: Int, until: Int) {
            val s = src[q % 16]; val have = src[q % 16 + 1] - s; val room = until - at; val m = min(room, have + rate / 40); val out = min(rate / 250, m / 3)
            for (i in 0 until m) { val o = at + i; if (o >= hit) return; val g = lift * min(1f, i / 24f) * min(1f, (m - i) / out.toFloat()); al[o] += pa.drums.l(s + i) * g; ar[o] += pa.drums.r(s + i) * g }
        }
        fun time(x: Double): Int { val k = x.toInt().coerceIn(0, beats - 1); return grid[k] + ((x - k) * (grid[k + 1] - grid[k])).toInt() }
        val tail = doubleArrayOf(1.0, 1.0, .5, .5, .25, .25, .25, .25) // the last bar: shorter and shorter
        for (q in 0 until (beats - 4) * 4) place(q, time(q / 4.0), time((q + 1) / 4.0))
        var pos = beats - 4.0
        for (len in tail) { val steps = (len * 4).toInt(); for (q in 0 until steps) place(q, time(pos + q / 4.0), time(pos + (q + 1) / 4.0)); pos += len }

        // The new song's beginning, heard through a wall that gets thinner. Its own first bars, so the key is its own.
        val near = min(bars / 2, 4); val bl = FloatArray(n); val br = FloatArray(n); val entry = p.b.beatOfBar(p.entry); val start = beats - near * 4
        run {
            val mb = IntArray(near * 4 + 1) { k -> Math.round(p.b.beatTime(entry + k) * rate).toInt() }; val to = IntArray(near * 4 + 1) { grid[start + it] }
            val whole = Pcm(FloatArray(mb.last() - mb[0] + rate) { i -> b.l(mb[0] + i) - pb.drums.l(mb[0] + i) }, FloatArray(mb.last() - mb[0] + rate) { i -> b.r(mb[0] + i) - pb.drums.r(mb[0] + i) }, rate, mb[0])
            Stretch.play(whole, mb[0], Stretch.jumps(whole, mb, to), bl, br, to[0], hit); val lp = DoubleLow(rate)
            for (i in to[0] until hit) {
                val u = (i - to[0]).toDouble() / (hit - to[0]); if ((i - to[0]) % 32 == 0) lp.set(240.0 * 22.0.pow(u.pow(1.5)))
                lp.feed(bl[i], br[i]); val g = (0.35 + 0.45 * u) * min(1.0, u * 6); bl[i] = (lp.l * g).toFloat(); br[i] = (lp.r * g).toFloat()
            }
        }
        // A breath, and there it is, from its very first bar.
        val beat = grid[beats] - grid[beats - 1]; val hush = hit - beat / 4
        for (i in hush until hit) { val q = (1 - (i - hush) / 120f).coerceAtLeast(0f); al[i] *= q; ar[i] *= q; bl[i] *= q; br[i] *= q; el[i] *= q; er[i] *= q }
        for (i in hit until min(n, hit + rate / 50)) { el[i] = 0f; er[i] = 0f }; for (i in hit until n) { el[i] = 0f; er[i] = 0f }
        Noise.rise(el, er, grid[beats - 8], hush, rate, 0.035)
        val s = Math.round(p.b.barTime(p.entry) * rate).toInt(); for (i in hit until n) { bl[i] = b.l(s + i - hit); br[i] = b.r(s + i - hit) }
        // What the song has just before its first beat belongs to it: no click where it begins.
        for (i in 1..rate / 100) { val w = 1 - i / (rate / 100f); bl[hit - i] = b.l(s - i) * w; br[hit - i] = b.r(s - i) * w }
        return MixRenderer.finish(p, al, ar, bl, br, el, er, marks[0], s + n - hit, one, hit, hit, rate, grid)
    }
}

/** A big room: what goes in comes out as a long, soft tail. */
internal class Room(private val rate: Int, private val size: Double) {
    private class Comb(n: Int) { val b = FloatArray(n); var i = 0; var z = 0f
        fun run(x: Float, g: Float): Float { val y = b[i]; z += (y - z) * 0.72f; b[i] = x + z * g; i = (i + 1) % b.size; return y } }
    private class Pass(n: Int) { val b = FloatArray(n); var i = 0
        fun run(x: Float): Float { val y = b[i]; val o = y - x; b[i] = x + y * 0.5f; i = (i + 1) % b.size; return o } }
    private fun len(n: Int) = (n * rate / 44100.0).toInt().coerceAtLeast(8)
    private val combs = Array(2) { s -> COMBS.map { Comb(len(it + s * 23)) } }; private val passes = Array(2) { s -> PASSES.map { Pass(len(it + s * 23)) } }

    var outL = 0f; var outR = 0f
    private val g1 = size.toFloat()
    /** A bigger room rings longer, not louder. */
    private val even = kotlin.math.sqrt((1 - size * size) / 0.19).toFloat().coerceAtMost(1.3f)

    /** One sample, both sides together. */
    fun feed(m: Float) {
        val x = m * 0.06f + 1e-15f
        for (s in 0..1) { var y = 0f; for (c in combs[s]) y += c.run(x, g1); for (q in passes[s]) y = q.run(y); if (s == 0) outL = y * even else outR = y * even }
    }

    fun run(inL: FloatArray, inR: FloatArray, outL: FloatArray, outR: FloatArray, from: Int, until: Int, gain: Float) {
        val g = size.toFloat()
        for (i in from until until) {
            val x = (inL[i] + inR[i]) * 0.06f
            for (s in 0..1) { var y = 0f; for (c in combs[s]) y += c.run(x, g); for (q in passes[s]) y = q.run(y); if (s == 0) outL[i] += y * gain else outR[i] += y * gain }
        }
    }

    private companion object { val COMBS = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617); val PASSES = intArrayOf(556, 441, 341, 225) }
}

/** 24 dB an octave from above, and its edge can move. */
internal class DoubleLow(private val rate: Int) {
    var l = 0f; var r = 0f
    private val s = DoubleArray(8); private val a1 = DoubleArray(2); private val a2 = DoubleArray(2); private val a3 = DoubleArray(2); private val k = doubleArrayOf(1 / 0.5411961, 1 / 1.9)
    fun set(hz: Double) { val g = kotlin.math.tan(PI * hz.coerceIn(20.0, rate * 0.45) / rate); for (q in 0..1) { a1[q] = 1 / (1 + g * (g + k[q])); a2[q] = g * a1[q]; a3[q] = g * a2[q] } }
    fun feed(x: Float, y: Float) { l = side(x, 0); r = side(y, 4) }
    private fun side(x: Float, o: Int): Float {
        var v = x.toDouble()
        for (q in 0..1) { val i = o + q * 2; val v3 = v - s[i + 1]; val v1 = a1[q] * s[i] + a2[q] * v3; val v2 = s[i + 1] + a2[q] * s[i] + a3[q] * v3; s[i] = 2 * v1 - s[i]; s[i + 1] = 2 * v2 - s[i + 1]; v = v2 }
        return v.toFloat()
    }
}

/** A soft wind that rises before something happens. Always the same wind: the same mix sounds the same twice. */
internal object Noise {
    /** White noise, always the same for the same [seed]. */
    class Wind(seed: Int) { private var x = 22222 + seed * 7919; fun next(): Float { x = x * 196314165 + 907633515; return (x shr 16) / 32768f } }

    /** For songs without a clear drum hit of their own: a clap (0), a soft kick (1) or a tick (2). */
    fun clap(rate: Int, kind: Int): Hit {
        val n = (rate * doubleArrayOf(0.14, 0.15, 0.05)[kind]).toInt(); val l = FloatArray(n); val r = FloatArray(n); val w = Wind(5); val f = Filter(rate); f.set(doubleArrayOf(1700.0, 100.0, 8000.0)[kind], 1.1); var ph = 0.0
        for (i in 0 until n) { val u = i.toDouble() / n; f.feed(w.next(), w.next()); val e = (kotlin.math.exp(-u * 6) * min(1.0, i / 30.0) * min(1.0, (1 - u) * 6)).toFloat(); ph += (50 + 110 * kotlin.math.exp(-u * 18)) / rate; val k = kotlin.math.sin(2 * PI * ph).toFloat(); l[i] = e * when (kind) { 1 -> k * 0.8f; 2 -> f.highL * 0.5f; else -> f.bandL * 0.9f }; r[i] = e * when (kind) { 1 -> k * 0.8f; 2 -> f.highR * 0.5f; else -> f.bandR * 0.9f } }
        return Hit(l, r)
    }

    fun rise(l: FloatArray, r: FloatArray, from: Int, until: Int, rate: Int, loud: Double) {
        var x = 22222; val hp = Highpass(rate, 2.2); val lp = DoubleLow(rate); val n = (until - from).toDouble()
        for (i in from until until) {
            val u = (i - from) / n; if ((i - from) % 32 == 0) { hp.set(300 * 14.0.pow(u)); lp.set(1200 * 12.0.pow(u)) }
            x = x * 196314165 + 907633515; val p = (x shr 16) / 32768f; x = x * 196314165 + 907633515; val q = (x shr 16) / 32768f
            hp.feed(p, q); lp.feed(hp.l, hp.r); val g = (loud * u * u * (0.5 - 0.5 * cos(PI * min(1.0, u * 4)))).toFloat(); l[i] += lp.l * g; r[i] += lp.r * g
        }
    }

    /** How far two speeds are apart when one of them may count double. */
    fun nearest(la: Double, lb: Double): Double = listOf(ln(la / lb), ln(la / lb) - ln(2.0), ln(la / lb) + ln(2.0)).minBy { abs(it) }
}

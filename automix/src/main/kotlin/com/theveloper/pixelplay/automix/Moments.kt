package com.theveloper.pixelplay.automix

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A bar where something good happens in a song: the beat drops, the chorus comes in. [size] goes from 0 to about 4. */
class Moment(val bar: Int, val size: Double, val why: Map<String, Double>)

object Moments {
    /** The big moments of a song, biggest first. */
    fun of(s: SongMap): List<Moment> {
        val n = s.bars.size; if (n < 9 || s.bars.count { it.known } < 5) return emptyList()
        fun top(f: (Bar) -> Double) = s.bars.filter { it.known }.map(f).sorted().let { it[it.size * 17 / 20] }
        val drums = top { it.drums }; val bass = top { it.bass }; val full = s.full
        fun mean(from: Int, to: Int, f: (Bar) -> Double): Double { val a = from.coerceIn(0, n - 1); val b = to.coerceIn(a + 1, n); var v = 0.0; for (i in a until b) v += f(s.bars[i]); return v / (b - a) }
        fun on(i: Int, f: (Bar) -> Double, top: Double) = ((f(s.bars[i]) - (top - 14)) / 12).coerceIn(0.0, 1.0)
        // How often these four bars come back later or came before: a chorus repeats.
        fun like(i: Int, j: Int): Double { var v = 0.0; for (k in 0 until 4) { val p = s.bars[i + k]; val q = s.bars[j + k]; var c = 0.0; for (x in 0 until 12) c += p.chroma[x] * q.chroma[x]; v += c - 0.03 * abs(p.lufs - q.lufs) - (if (!p.known || !q.known) 0.03 * abs(p.high - q.high) else 0.03 * (0.5 * abs(p.voice.coerceAtLeast(-45.0) - q.voice.coerceAtLeast(-45.0)) + 0.5 * abs(p.drums.coerceAtLeast(-45.0) - q.drums.coerceAtLeast(-45.0)))) }; return v / 4 }
        val again = DoubleArray(n) { i -> if (i + 4 > n) 0.0 else (0..n - 4).count { j -> abs(j - i) >= 8 && like(i, j) > 0.86 }.coerceAtMost(4) / 4.0 }
        return (0..n - 5).mapNotNull { i ->
            if (!s.evenBars(i, i + 4) || !s.known(i - 2, i + 5)) return@mapNotNull null
            val b = s.bars[i]; val why = LinkedHashMap<String, Double>(); val first = i == 0
            val db = (0 until 2).sumOf { on(i + it, Bar::drums, drums) } / 2; val da = if (first) 0.0 else (1..min(2, i)).sumOf { on(i - it, Bar::drums, drums) } / min(2, i)
            val bb = (0 until 2).sumOf { on(i + it, Bar::bass, bass) } / 2; val ba = if (first) 0.0 else (1..min(2, i)).sumOf { on(i - it, Bar::bass, bass) } / min(2, i)
            why["beat"] = (if (first) 0.5 else 1.3) * (db - da).coerceAtLeast(0.0); why["bass"] = (if (first) 0.3 else 0.8) * (bb - ba).coerceAtLeast(0.0)
            why["louder"] = if (first) 0.0 else 0.10 * (mean(i, i + 2) { it.lufs } - mean(i - 4, i) { it.lufs }).coerceIn(0.0, 7.0)
            why["full"] = 0.9 - 0.12 * (full - mean(i, i + 4) { it.lufs }).coerceIn(0.0, 12.0)
            why["new part"] = 0.5 * min(2.0, b.fresh); why["comes back"] = 0.6 * again[i]
            why["phrase"] = if (s.phrase < 0) 0.0 else if (i % 8 == s.phrase) 0.5 else if (i % 4 == s.phrase % 4) 0.2 else -0.3
            // Not one bar too early, when the drummer is only warming up.
            val next = on(i + 1, Bar::drums, drums) - on(i, Bar::drums, drums); why["not yet"] = -1.5 * (next - 0.1).coerceAtLeast(0.0)
            // A line that starts right here, or a breath before.
            val t = s.barTime(i); val beat = s.beatLength(i, i + 1); why["sings"] = if (s.voice.any { it.from > t - 1.6 * beat && it.from < t + 0.8 * beat && s.sung(it.from, it.from + 4 * beat) > 1.5 * beat }) 0.45 else 0.0
            why["no beat"] = if (db < 0.35) -1.2 else 0.0
            Moment(i, why.values.sum(), why)
        }.sortedByDescending { it.size }
    }

    private val MAJOR = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    /** The note a stretch of a song rests on, 0 is C. */
    fun note(s: SongMap, from: Int, to: Int): Int {
        val c = DoubleArray(12); for (i in max(0, from) until min(to, s.bars.size)) for (k in 0 until 12) c[k] += s.bars[i].chroma[k]; val mc = c.average(); var best = -9.0; var note = 9
        for (p in listOf(MAJOR, MINOR)) { val mp = p.average(); for (r in 0 until 12) { var a = 0.0; var x = 1e-9; var y = 1e-9; for (k in 0 until 12) { val u = c[(k + r) % 12] - mc; val v = p[k] - mp; a += u * v; x += u * u; y += v * v }; val q = a / sqrt(x * y); if (q > best) { best = q; note = r } } }
        return note
    }
}

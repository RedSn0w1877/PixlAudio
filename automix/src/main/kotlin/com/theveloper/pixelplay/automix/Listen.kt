package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/** A piece of a song that was taken apart: where it begins (sample of the song) and its drums, bass and voice. The rest is what is left. */
class Piece(val from: Int, val parts: Parts) { val until: Int get() = from + parts.drums.size }

/**
 * Listens to a whole song: where the beats and the bars are, how loud everything is, who plays and sings when, which notes there are and where
 * something new begins. What the beat model hears is made exact with the drums, and what the song does in every bar is written down in a [SongMap].
 */
object Listen {
    private const val SR = 44100; private const val MS = SR / 44.0

    /** [l] and [r]: the song at 44.1 kHz. [beat] and [down]: what the beat model says, fifty times a second. */
    fun to(name: String, l: FloatArray, r: FloatArray, beat: FloatArray, down: FloatArray, pieces: List<Piece>, flags: Set<String> = emptySet()): SongMap {
        val n = l.size; val dur = n / SR.toDouble(); val mono = FloatArray(n) { (l[it] + r[it]) / 2 }

        // ---- how loud, hundred times a second
        val cells = n / 441 + 1; val raw = DoubleArray(cells); val ear = DoubleArray(cells); val low = DoubleArray(cells); val bright = DoubleArray(cells)
        fun sum(x: FloatArray, to: DoubleArray, g: Double = 1.0) { for (i in x.indices) to[i / 441] += x[i] * x[i] * g }
        for (x in listOf(l, r)) { sum(x, raw, 0.5); sum(Poles.ear(SR.toDouble()).run(x), ear) }; sum(Poles.low(150.0, SR.toDouble(), 4).run(mono), low); sum(Poles.high(3000.0, SR.toDouble()).run(mono), bright)
        fun added(x: DoubleArray) = DoubleArray(cells + 1).also { for (i in 0 until cells) it[i + 1] = it[i] + x[i] }
        val earSum = added(ear); val lowSum = added(low); val brightSum = added(bright)
        fun mean(s: DoubleArray, a: Double, b: Double): Double { val i = (a * 100).coerceIn(0.0, cells.toDouble()); val j = (b * 100).coerceIn(0.0, cells.toDouble()); fun at(x: Double): Double { val k = floor(x).toInt().coerceAtMost(cells - 1); return s[k] + (s[k + 1] - s[k]) * (x - k) }
            return (at(j) - at(i)) / max(1.0, (j - i) * 441) }
        fun lufs(a: Double, b: Double) = if (b <= a) -70.0 else -.691 + Signal.db(mean(earSum, a, b))
        val env = Signal.around(DoubleArray(cells) { raw[it] / 441 }, 5); val loud = DoubleArray(cells) { Signal.db(env[it]) }; val top = Signal.percentile(loud, 95.0); val start = loud.indexOfFirst { it > top - 42 }.coerceAtLeast(0) / 100.0; val end = min(dur, loud.indexOfLast { it > top - 42 }.coerceAtLeast(0) / 100.0)
        val blocks = generateSequence(0.0) { it + .1 }.takeWhile { it < dur - .4 }.map { lufs(it, it + .4) }.filter { it > -70 }.toList(); fun power(x: List<Double>) = Signal.db(x.sumOf { Math.pow(10.0, it / 10) } / max(1, x.size))
        val whole = if (blocks.isEmpty()) -70.0 else power(blocks.filter { it > power(blocks) - 10 })

        // ---- who sings when
        val voice = ArrayList<Span>(); val quiet = DoubleArray(pieces.size); for ((i, p) in pieces.withIndex()) { val (s, _) = sung(p, l, r); voice += s; quiet[i] = s.sumOf { it.to - it.from } }; voice.sortBy { it.from }
        val all = flags.toMutableSet(); val heard = pieces.sumOf { it.until - it.from } / SR.toDouble()
        fun nothing() = SongMap(name, SR, n, start, end, whole, voice, DoubleArray(0), 4, emptyList(), all + "beatless", false)

        // ---- beats and bars
        val hits = attacks(pieces, n); val g = grid(beat, hits, dur) ?: return nothing(); val t = g.t; val (meter, place, sureness) = bars(t, down); val downs = t.indices.filter { place[it] == 0 }; if (downs.size < 2) return nothing()
        val step = Signal.median(DoubleArray(t.size - 1) { t[it + 1] - t[it] })
        fun piece(a: Double, b: Double) = pieces.firstOrNull { a * SR >= it.from - 441 && b * SR <= it.until + 441 }
        fun level(x: Pcm, from: Int, a: Double, b: Double): Double { var e = 0.0; val i = max(0, (a * SR).toInt() - from); val j = min(x.size, max(i + 1, (b * SR).toInt() - from)); for (k in i until j) { val u = x.l(k + x.at); val v = x.r(k + x.at); e += u * u + v * v }; return Signal.db(e / 2 / max(1, j - i)) }
        val dl = DoubleArray(t.size) { piece(t[it], t[it] + .5)?.let { p -> level(p.parts.drums, p.from, t[it], t[it] + .5) } ?: Double.NaN }; val some = dl.filter { !it.isNaN() }.toDoubleArray(); val line = max(Signal.percentile(some, 85.0) - 13, -40.0); val drummed = DoubleArray(t.size) { if (dl[it].isNaN() || dl[it] > line) 1.0 else 0.0 }
        // Where no drums play, the beat can only be trusted if the model's own beats lie on it, or if the music itself moves with it.
        val move = attacksOf(mono); fun hit(v: Double): Double { val c = (v * MS).toInt(); var m = 0.0; for (k in max(0, c - 25)..min(move.size - 1, c + 25)) m = max(m, move[k]); return m }
        val on = DoubleArray(t.size) { hit(t[it]) }; val off = DoubleArray(t.size) { hit(t[it] + step / 2) }
        fun about(x: DoubleArray, j: Int): Double { var v = 0.0; val a = max(0, j - 8); val b = min(x.size, j + 9); for (k in a until b) v += x[k]; return v / (b - a) }
        for (j in t.indices) if (about(drummed, j) < .5) g.near[j] = if (g.said[j] < .025 || about(on, j) > 1.3 * about(off, j)) .012 else .060
        val sure = DoubleArray(t.size) { top(down, t[it]) }

        // ---- notes: everything but the drums where they are known, the whole music elsewhere
        val tune = mono.copyOf(); for (p in pieces) for (i in 0 until p.parts.drums.size) { val q = p.from + i; if (q < n) tune[q] -= (p.parts.drums.l(q) + p.parts.drums.r(q)) / 2 + 0.2f * (p.parts.voice.l(q) + p.parts.voice.r(q)) }
        val (notes, frac) = notes(Signal.resample(tune, SR, SR / 4)); val edges = downs.map { t[it] } + min(dur, t[downs.last()] + meter * step); val rows = ArrayList<Bar>()
        for (q in downs.indices) { val a = edges[q]; val b = edges[q + 1]; val c = DoubleArray(12); for ((i, f) in notes.withIndex()) { val at = (2048 + i * 1024) / (SR / 4.0); if (at >= a && at < b) for (k in 0..11) c[k] += f[k] }; val size = sqrt(c.sumOf { it * it }) + 1e-9; for (k in 0..11) c[k] /= size
            val p = piece(a, b); val near = (max(0, q - 4) until min(downs.size, q + 5)).map { sure[downs[it]] }.toDoubleArray(); val rest = p?.let { rest(it, l, r) }
            rows += Bar(a, downs[q], lufs(a, b), p?.let { level(it.parts.drums, it.from, a, b) } ?: Double.NaN, p?.let { level(it.parts.bass, it.from, a, b) } ?: Double.NaN, rest?.invoke(a, b) ?: Double.NaN, p?.let { level(it.parts.voice, it.from, a, b) } ?: Double.NaN, Signal.db(mean(lowSum, a, b)), Signal.db(mean(brightSum, a, b)), 0.0, g.near[downs[q]] * 1000, Signal.median(near), c, p != null) }
        val (fresh, phrase) = parts(rows); val out = rows.mapIndexed { i, b -> Bar(b.time, b.beat, b.lufs, b.drums, b.bass, b.other, b.voice, b.low, b.high, fresh[i], b.err, b.sure, b.chroma, b.known) }

        // ---- does it fade out, and can any of this be trusted
        val tail = rows.takeLast(10).map { it.lufs }; val m = tail.size; val slope = if (m < 2) 0.0 else { val mx = (m - 1) / 2.0; val my = tail.average(); tail.indices.sumOf { (it - mx) * (tail[it] - my) } / tail.indices.sumOf { (it - mx) * (it - mx) } }; val fade = m >= 8 && slope < -1.5 && tail.zipWithNext().all { (x, y) -> y - x < 1.5 }
        if (Signal.median(g.near) > .030) all += "unsteady"; if (sureness < .35) all += "unsure bars"; if (g.missing > .25) all += "holes"; if (quiet.sum() > .6 * heard && g.drummed < .15) all += "spoken"
        return SongMap(name, SR, n, start, end, whole, voice, t, meter, out, all, fade, phrase, frac * 100)
    }

    /** The loudness of what is left when drums, bass and voice are gone. */
    private fun rest(p: Piece, l: FloatArray, r: FloatArray) = { a: Double, b: Double -> var e = 0.0; val i = max(p.from, (a * SR).toInt()); val j = min(min(p.until, l.size), (b * SR).toInt()); val q = p.parts
        for (k in i until j) { val u = l[k] - q.drums.l(k) - q.bass.l(k) - q.voice.l(k); val v = r[k] - q.drums.r(k) - q.bass.r(k) - q.voice.r(k); e += u * u + v * v }; Signal.db(e / 2 / max(1, j - i)) }

    /** When somebody sings in this piece. */
    private fun sung(p: Piece, l: FloatArray, r: FloatArray): Pair<List<Span>, Double> {
        val h = 441; val n = p.parts.voice.size / h; if (n < 12) return emptyList<Span>() to -70.0; val e = DoubleArray(n); val m = DoubleArray(n)
        for (i in 0 until n) for (k in 0 until h) { val q = p.from + i * h + k; val a = p.parts.voice.l(q); val b = p.parts.voice.r(q); e[i] += (a * a + b * b) / 2.0 / h; if (q < l.size) m[i] += (l[q] * l[q] + r[q] * r[q]) / 2.0 / h }
        val v = Signal.around(e, 5).map { Signal.db(it) }.toDoubleArray(); val w = Signal.around(m, 5).map { Signal.db(it) }; val ref = Signal.percentile(v, 96.0); val on = BooleanArray(n) { v[it] > ref - 20 && v[it] > w[it] - 17 && v[it] > -48 }
        val calm = BooleanArray(n) { i -> var c = 0; for (k in -5..5) { var q = i + k; if (q < 0) q = -q - 1; if (q >= n) q = 2 * n - 1 - q; if (on[q]) c++ }; c >= 6 }; val out = ArrayList<Span>(); val zero = p.from / SR.toDouble(); var i = 0
        while (i < n) { if (!calm[i]) { i++; continue }; var j = i; while (j < n && calm[j]) j++; val a = zero + i / 100.0; val b = zero + j / 100.0; if (out.isNotEmpty() && a - out.last().to < .30) out[out.size - 1] = Span(out.last().from, b) else out += Span(a, b); i = j }
        return out.filter { it.to - it.from >= .15 } to ref
    }

    // ---------------------------------------------------------------- beats

    /** How sharply the sound rises, once a millisecond, before it is made comparable. */
    private fun rises(mono: FloatArray): List<Pair<DoubleArray, Double>> = listOf(Poles.low(160.0, SR.toDouble()).both(mono) to 1.0, Poles.high(1500.0, SR.toDouble()).both(mono) to 0.8).map { (x, g) ->
        val s = DoubleArray(x.size + 1); for (i in x.indices) s[i + 1] = s[i] + x[i].toDouble() * x[i]; DoubleArray((x.size + 43) / 44) { val c = it * 44; val a = max(0, c - 110); val b = min(x.size, c + 110); (s[b] - s[a]) / 220 } to g }
    private fun together(bands: List<Pair<DoubleArray, Double>>, refs: List<Double>): DoubleArray { val n = bands[0].first.size; val out = DoubleArray(n); for ((b, pair) in bands.withIndex()) { val (e, g) = pair; val d = DoubleArray(n) { ln1p(200 * e[it] / refs[b]) }; for (i in 3 until n - 3) out[i] += g * max(0.0, d[i + 3] - d[i - 3]) }; return out }
    private fun attacksOf(mono: FloatArray): DoubleArray { val b = rises(mono); val o = together(b, b.map { Signal.percentile(it.first, 98.0) + 1e-12 }); val q = Signal.percentile(o, 99.5) + 1e-9; for (i in o.indices) o[i] /= q; return o }
    private fun attacks(pieces: List<Piece>, n: Int): DoubleArray {
        val out = DoubleArray(n / 44 + 2); val bands = pieces.map { p -> rises(FloatArray(p.parts.drums.size) { (p.parts.drums.l(p.from + it) + p.parts.drums.r(p.from + it)) / 2 }) }; if (bands.isEmpty()) return out
        val refs = (0..1).map { k -> Signal.percentile(bands.flatMap { it[k].first.asList() }.toDoubleArray(), 98.0) + 1e-12 }; val each = bands.map { together(it, refs) }; val q = Signal.percentile(each.flatMap { it.asList() }.toDoubleArray(), 99.5) + 1e-9
        for ((i, e) in each.withIndex()) { val at = pieces[i].from / 44; for (k in e.indices) if (at + k < out.size) out[at + k] = e[k] / q }; return out
    }

    private fun pick(p: FloatArray): DoubleArray { val out = ArrayList<Double>(); var was = -100
        for (i in 1 until p.size - 1) { if (p[i] < .35f) continue; var best = true; for (k in max(0, i - 7)..min(p.size - 1, i + 7)) if (p[k] > p[i]) { best = false; break }; if (!best || i - was < 7) continue; was = i; val a = p[i - 1].toDouble(); val b = p[i].toDouble(); val c = p[i + 1].toDouble(); val d = a - 2 * b + c; out += (i + (if (d != 0.0) 0.5 * (a - c) / d else 0.0)) / 50 }
        return out.toDoubleArray() }

    private class Grid(val t: DoubleArray, val near: DoubleArray, val said: DoubleArray, val missing: Double, val drummed: Double)

    /** A straight line through the beats [ks] of [ts], heavy ones first, strays ignored: seconds per beat and where beat 0 is. */
    private fun fit(ns: IntArray, ts: DoubleArray, ws: DoubleArray, ks: IntArray): Pair<Double, Double> {
        var a = 0.0; var b = 0.0; val w = DoubleArray(ks.size) { ws[ks[it]] }; val r = DoubleArray(ks.size)
        repeat(6) { var s = 0.0; var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0; for ((i, k) in ks.withIndex()) { val g = w[i] * w[i]; val x = ns[k].toDouble(); s += g; sx += g * x; sy += g * ts[k]; sxx += g * x * x; sxy += g * x * ts[k] }; val d = s * sxx - sx * sx; if (abs(d) < 1e-18) return a to b; a = (s * sxy - sx * sy) / d; b = (sy - a * sx) / s
            for ((i, k) in ks.withIndex()) r[i] = ts[k] - (a * ns[k] + b); val m = Signal.median(DoubleArray(r.size) { abs(r[it]) }) * 1.5 + .002; for ((i, k) in ks.withIndex()) w[i] = ws[k] * min(1.0, m / max(abs(r[i]), 1e-6)) }
        return a to b
    }

    private fun grid(beat: FloatArray, hits: DoubleArray, dur: Double): Grid? {
        val raw = pick(beat); if (raw.size < 16) return null; val iv = DoubleArray(raw.size - 1) { raw[it + 1] - raw[it] }; var per = Signal.median(iv); per = Signal.median(iv.filter { it > per * .8 && it < per * 1.2 }.toDoubleArray())
        // The beats get numbers; a hole in what the model heard becomes missing numbers.
        val num = arrayListOf(0); val keep = arrayListOf(raw[0]); var pace = per
        for (t in raw.drop(1)) { val k = (t - keep.last()) / pace; val r = Math.rint(k).toInt(); if (r < 1) continue; if (abs(k - r) > 0.3 * max(1.0, sqrt(r.toDouble())) && k <= 1.5) continue; num += num.last() + r; keep += t; if (r == 1) pace = .9 * pace + .1 * (t - keep[keep.size - 2]) }
        val ns = num.toIntArray(); val said0 = keep.toDoubleArray(); val snapped = said0.copyOf(); val w = DoubleArray(ns.size) { .15 }
        // Each one moves on to the drum hit next to it, if there is one.
        for (i in ns.indices) { val t = said0[i]; val c = (t * MS).toInt(); val a = max(0, c - 45); val b = min(hits.size, c + 46); if (b - a < 20) continue; var best = -1.0; var j = a; for (k in a until b) { val u = (k - t * MS) / 22; val v = hits[k] * exp(-.5 * u * u); if (v > best) { best = v; j = k } }; if (hits[j] > .12) { snapped[i] = j / MS; w[i] = min(1.0, hits[j] * 1.5) } }
        val every = ns.indices.toList().toIntArray(); val (a0, b0) = fit(ns, snapped, w, every); val strong = every.filter { w[it] > .3 }; val who = if (strong.size > 20) strong else every.toList(); val last = ns.last() + 1; var t = DoubleArray(last) { a0 * it + b0 }
        if (Signal.percentile(DoubleArray(who.size) { abs(snapped[who[it]] - t[ns[who[it]]]) }, 90.0) >= .012) {
            // The song doesn't keep one speed: every beat follows its neighbours.
            for (j in 0 until last) { var ks = every.filter { abs(ns[it] - j) <= 8 }; if (ks.size < 5) ks = every.sortedBy { abs(ns[it] - j) }.take(9); val (a, b) = fit(ns, snapped, w, ks.toIntArray()); t[j] = a * j + b }; for (j in 1 until last) t[j] = max(t[j], t[j - 1]) }
        val stray = DoubleArray(ns.size) { abs(snapped[it] - t[ns[it]]) }; fun close(j: Int) = every.filter { abs(ns[it] - j) <= 8 }
        val near = DoubleArray(last) { j -> close(j).let { k -> if (k.size >= 5) Signal.percentile(DoubleArray(k.size) { stray[k[it]] }, 80.0) else .1 } }; val said = DoubleArray(last) { j -> close(j).let { k -> if (k.size >= 5) Signal.median(DoubleArray(k.size) { abs(said0[k[it]] - t[ns[k[it]]]) }) else .1 } }
        // On to the very beginning and the very end.
        val q0 = min(8, last - 1); val p0 = (t[q0] - t[0]) / q0; val p1 = (t[last - 1] - t[max(0, last - 9)]) / min(8, last - 1); val pre = ArrayList<Double>(); var q = t[0] - p0; while (q > -.02) { pre += max(q, 0.0); q -= p0 }; val post = ArrayList<Double>(); q = t[last - 1] + p1; while (q < dur) { post += q; q += p1 }
        fun wide(x: DoubleArray) = DoubleArray(pre.size + last + post.size) { x[(it - pre.size).coerceIn(0, last - 1)] }
        t = DoubleArray(pre.size + last + post.size) { i -> if (i < pre.size) pre[pre.size - 1 - i] else if (i < pre.size + last) t[i - pre.size] else post[i - pre.size - last] }
        return Grid(t, wide(near), wide(said), 1 - ns.size / last.toDouble(), strong.size / ns.size.toDouble())
    }

    private fun top(p: FloatArray, t: Double): Double { val c = (t * 50).toInt(); var m = 0.0; for (k in max(0, c - 2)..min(p.size - 1, c + 2)) m = max(m, p[k].toDouble()); return m }

    /** Which beat of its bar every beat is: the way through the song that fits what the model says best, and that rarely changes its mind. */
    private fun bars(t: DoubleArray, down: FloatArray): Triple<Int, IntArray, Double> {
        val d = DoubleArray(t.size) { top(down, t[it]).coerceIn(.02, .98) }; var best = -1e18; var meter = 4; var place = IntArray(t.size)
        for ((m, prior) in listOf(4 to 0.0, 3 to -4.0)) { val n = t.size; val s = Array(n) { DoubleArray(m) { -1e9 } }; val from = Array(n) { IntArray(m) }; for (p in 0 until m) s[0][p] = if (p == 0) ln(d[0]) else ln(1 - d[0])
            for (i in 1 until n) { val was = s[i - 1]; var j = 0; for (p in 1 until m) if (was[p] > was[j]) j = p; for (p in 0 until m) { val stay = was[(p - 1 + m) % m]; val jump = was[j] - 7; from[i][p] = if (stay >= jump) (p - 1 + m) % m else j; s[i][p] = max(stay, jump) + (if (p == 0) ln(d[i]) else ln(1 - d[i])) } }
            val end = s[n - 1].indices.maxBy { s[n - 1][it] }; val v = s[n - 1][end] + prior; if (v > best) { best = v; meter = m; place = IntArray(n); place[n - 1] = end; for (i in n - 1 downTo 1) place[i - 1] = from[i][place[i]] } }
        fun mean(k: Int): Double { var v = 0.0; var c = 0; for (i in d.indices) if (place[i] == k) { v += d[i]; c++ }; return v / max(1, c) }
        return Triple(meter, place, mean(0) - (1 until meter).maxOf { mean(it) })
    }

    // ---------------------------------------------------------------- notes and parts

    /** The twelve notes, eleven times a second, and how far the song is from the usual tuning (share of a semitone). [x] at 11 kHz. */
    private fun notes(x: FloatArray): Pair<List<DoubleArray>, Double> {
        val n = 4096; val hop = 1024; val sr = SR / 4.0; val f = Tones(n); val w = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }; val re = DoubleArray(n); val im = DoubleArray(n); val lo = floor(65 * n / sr).toInt() + 1; val hi = (2100 * n / sr).toInt(); val frames = if (x.size < n) 0 else (x.size - n) / hop + 1
        val pitch = DoubleArray(hi + 1) { if (it == 0) 0.0 else 12 * ln(it * sr / n / 440) / ln(2.0) + 69 }; val peaks = Array(frames) { FloatArray(hi - lo + 1) }; val p = DoubleArray(hi + 2)
        for (t in 0 until frames) { for (i in 0 until n) { re[i] = x[t * hop + i] * w[i]; im[i] = 0.0 }; f.run(re, im, false); for (k in lo - 1..hi + 1) p[k.coerceAtMost(hi + 1)] = sqrt(re[k] * re[k] + im[k] * im[k]); for (k in lo + 1 until hi) if (p[k] > p[k - 1] && p[k] >= p[k + 1]) peaks[t][k - lo] = p[k].toFloat() }
        var c = 0.0; var s = 0.0; for (k in lo..hi) { var v = 0.0; for (t in 0 until frames) v += peaks[t][k - lo]; c += v * cos(2 * PI * pitch[k]); s += v * sin(2 * PI * pitch[k]) }; val frac = atan2(s, c) / (2 * PI)
        return peaks.map { r -> val o = DoubleArray(12); for (k in lo..hi) if (r[k - lo] > 0) o[Math.floorMod(Math.rint(pitch[k] - frac).toInt(), 12)] += sqrt(r[k - lo].toDouble()); o } to frac
    }

    /** How much a new part begins in every bar, and which of eight bars a phrase begins on. */
    private fun parts(rows: List<Bar>): Pair<DoubleArray, Int> {
        val n = rows.size; val f = rows.map { b -> DoubleArray(17) { k -> when (k) { 0 -> max(b.drums, -45.0) / 8; 1 -> max(b.bass, -45.0) / 8; 2 -> max(b.other, -45.0) / 8; 3 -> max(b.voice, -45.0) / 8; 4 -> max(b.high, -45.0) / 8; else -> b.chroma[k - 5] * 1.2 } } }; val nov = DoubleArray(n)
        for (i in 1 until n) for ((w, g) in listOf(4 to 1.0, 2 to .5, 8 to .6)) { val a = max(0, i - w) until i; val b = i until min(n, i + w); val full = a.all { rows[it].known } && b.all { rows[it].known }; var d = 0.0; for (k in (if (full) 0 else 4)..16) { val u = a.sumOf { f[it][k] } / (a.last - a.first + 1) - b.sumOf { f[it][k] } / (b.last - b.first + 1); d += u * u }; nov[i] += g * sqrt(d) / 2.1 * (if (full) 1.0 else 1.3) }
        val med = if (n > 1) Signal.median(nov.copyOfRange(1, n)) else 0.0; val s = DoubleArray(n) { max(0.0, nov[it] - med) }; val q = Signal.percentile(s, 95.0) + 1e-9; for (i in s.indices) s[i] /= q
        fun sum(k: Int): Double { var v = 0.0; var i = k; while (i < n) { v += s[i]; i += 8 }; return v }
        val eight = (0..7).maxBy { sum(it) + .3 * sum((it + 4) % 8) }; return DoubleArray(n) { min(1.5, s[it]) + (if (it % 8 == eight) .35 else if (it % 4 == eight % 4) .18 else 0.0) } to eight
    }
}

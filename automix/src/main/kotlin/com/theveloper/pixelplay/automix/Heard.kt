package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** The four voices of a song, in the order everything here counts them. */
internal const val DRUMS = 0; internal const val BASS = 1; internal const val MELODY = 2; internal const val VOICE = 3

/**
 * What every instrument of a song does in every beat from [first] on: how loud it is in eight ranges from low to high, which of the twelve
 * notes it plays (in the song's own tuning), and where in the beat the drums hit. Everything a mix is thought out with; no sound is made for it.
 */
internal class Heard(val map: SongMap, whole: Pcm, parts: Parts, val first: Int, val count: Int) {
    /** Instrument, beat, range: mean square. */
    val power = Array(4) { Array(count) { DoubleArray(8) } }
    /** Instrument, beat, note: adds up to 1 where it plays notes at all. */
    val notes = Array(4) { Array(count) { DoubleArray(12) } }
    /** How loud it feels, instrument and beat: mean square, the lowest notes count less. */
    val loud = Array(4) { DoubleArray(count) }
    /** Hits, four places in every beat: the low ones, then the bright ones. 0 to 1. */
    val low = DoubleArray(count * 4); val bright = DoubleArray(count * 4)
    /** How much of the beat is sung, 0 to 1. */
    val sung = DoubleArray(count) { k -> val a = map.beatTime(first + k); val b = map.beatTime(first + k + 1); map.sung(a, b) / (b - a) }

    init {
        val rate = whole.rate; val spec = Array(4) { DoubleArray(4096) }; val tune = map.tuning / 100
        class Look(val n: Int) { val f = Tones(n); val w = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }; val re = DoubleArray(n); val im = DoubleArray(n); val unit = 2.0 / (n.toDouble() * n * 0.375); val band = IntArray(n / 2) { var b = 0; val hz = it * rate.toDouble() / n; while (b < 7 && hz >= EDGES[b]) b++; b }
            /** All four instruments at once, as they sound around sample [c]. */
            fun at(c: Int) { for (pair in 0..1) {
                for (i in 0 until n) { val q = c - n / 2 + i; val g = w[i] / 2; val d = parts.drums.l(q) + parts.drums.r(q); val b = parts.bass.l(q) + parts.bass.r(q); if (pair == 0) { re[i] = d * g; im[i] = b * g } else { val v = parts.voice.l(q) + parts.voice.r(q); re[i] = (whole.l(q) + whole.r(q) - d - b - v) * g; im[i] = v * g } }
                f.run(re, im, false); for (i in 1 until n / 2) { val j = n - i; val ar = (re[i] + re[j]) / 2; val ai = (im[i] - im[j]) / 2; val br = (im[i] + im[j]) / 2; val bi = (re[j] - re[i]) / 2; spec[pair * 2][i] = (ar * ar + ai * ai) * unit; spec[pair * 2 + 1][i] = (br * br + bi * bi) * unit } } }
        }
        val fine = Look(2048); val sharp = Look(8192)
        for (k in 0 until count) {
            val t0 = map.beatTime(first + k) * rate; val t1 = map.beatTime(first + k + 1) * rate
            // How loud: the whole beat, without a gap, or a drum that hits between two looks would be missed.
            val looks = max(1, Math.round((t1 - t0) / 1024).toInt()); for (q in 0 until looks) { fine.at((t0 + (t1 - t0) * (q + 0.5) / looks).toInt()); for (l in 0..3) { val s = spec[l]; for (i in 1 until 1024) power[l][k][fine.band[i]] += s[i] / looks } }
            // Which notes: two long looks, or low notes could not be told apart.
            for (u in doubleArrayOf(0.28, 0.74)) { val n = sharp.n; sharp.at((t0 + (t1 - t0) * u).toInt())
                for (l in 1..3) {
                    val s = spec[l]; val lo = ((if (l == BASS) 38.0 else 80.0) * n / rate).toInt(); val hi = ((if (l == BASS) 360.0 else 2600.0) * n / rate).toInt(); var top = 1e-9; for (i in lo..hi) top = max(top, s[i])
                    for (i in lo..hi) if (s[i] > top * 1e-3 && s[i] > s[i - 1] && s[i] >= s[i + 1]) { val a = ln(s[i - 1] + 1e-15); val b = ln(s[i]); val d = ln(s[i + 1] + 1e-15); val x = i + 0.5 * (a - d) / (a - 2 * b + d); val hz = x * rate / n; val note = 12 * ln(hz / 440) / ln(2.0) + 69 - tune; notes[l][k][Math.floorMod(Math.round(note).toInt(), 12)] += sqrt(s[i]) * (if (hz > 1100) 0.5 else 1.0) }
                }
            }
            for (l in 0..3) { var v = 0.0; for (b in 0..7) v += power[l][k][b] * WEIGHT[b]; loud[l][k] = v; val t = notes[l][k].sum(); if (t > 1e-7) for (c in 0..11) notes[l][k][c] /= t }
        }
        // Where the drums hit.
        val from = (map.beatTime(first) * rate).toInt() - rate / 8; val step = rate / 200; val cells = ((map.beatTime(first + count) * rate).toInt() + rate / 8 - from) / step; val a = Filter(rate); a.set(150.0, .7); val b = Filter(rate); b.set(2000.0, .7); val el = DoubleArray(cells); val eh = DoubleArray(cells)
        for (c in 0 until cells) { var x = 1e-7; var y = 1e-7; for (i in from + c * step until from + (c + 1) * step) { val s = (parts.drums.l(i) + parts.drums.r(i)) / 2; a.feed(s, 0f); b.feed(s, 0f); x += a.lowL * a.lowL; y += b.highL * b.highL }; el[c] = 10 * log10(x / step); eh[c] = 10 * log10(y / step) }
        for ((e, to) in listOf(el to low, eh to bright)) { val top = e.max(); for (q in to.indices) { val t = map.beatTime(first + q / 4).let { s -> s + (map.beatTime(first + q / 4 + 1) - s) * (q % 4) / 4 }; val c = ((t * rate).toInt() - from) / step; fun best(x: Int, y: Int): Double { var v = -90.0; for (i in x..y) if (c + i in e.indices) v = max(v, e[c + i]); return v }; val now = best(-3, 5); val was = (-9..-4).map { best(it, it) }.sorted()[2]; to[q] = ((now - was - 3) / 11).coerceIn(0.0, 1.0) * ((now - top + 26) / 20).coerceIn(0.0, 1.0) } }
    }

    companion object {
        private val EDGES = doubleArrayOf(90.0, 180.0, 350.0, 700.0, 1400.0, 2800.0, 5600.0)
        private val WEIGHT = doubleArrayOf(0.15, 0.4, 0.75, 1.0, 1.0, 1.1, 1.1, 0.8)
        /** How much two notes this far apart rub against each other. Below zero they please each other. */
        private val RUB = doubleArrayOf(-0.60, 1.0, 0.30, -0.05, -0.05, -0.12, 0.45, -0.12, -0.05, -0.05, 0.30, 1.0)

        /** How much these notes fight when the second ones are moved up by [by] semitones. */
        fun clash(p: DoubleArray, q: DoubleArray, by: Int): Double { var v = 0.0; for (i in 0..11) if (p[i] > 0) for (j in 0..11) v += p[i] * q[j] * RUB[Math.floorMod(i - j - by, 12)]; return v }

        /** How alike two beats are over [n] beats: 1 when everything hits together. */
        fun groove(a: Heard, i: Int, b: Heard, j: Int, n: Int): Double { var ab = 0.0; var aa = 1e-6; var bb = 1e-6; for (q in 0 until n * 4) for ((x, y) in listOf(a.low to b.low, a.bright to b.bright)) { val u = x.getOrElse(i * 4 + q) { 0.0 }; val v = y.getOrElse(j * 4 + q) { 0.0 }; ab += u * v; aa += u * u; bb += v * v }; return ab / sqrt(aa * bb) }
    }
}

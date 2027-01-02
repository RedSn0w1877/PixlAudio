package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** How a climb gets from the old song's speed and key to the new one's, beat by beat: 0 is the old song's, 1 the new one's. */
internal class Ride(/** So many semitones the new song is moved to be in tune with the old one. */ val key: Double, val pace: DoubleArray, val tune: DoubleArray)

/** One way through a climb: who plays when. Bits 0 to 3 are the old song's drums, bass, melody and voice, bits 4 to 7 the new one's. */
internal class Path(val p: MixPlan, val table: Table, val states: IntArray, val grid: Int, val ride: Ride, val cost: Double, val why: Map<String, Double>) {
    private val beats = p.bars * p.a.meter
    /** The beat on which an instrument of the old song goes. Those that stay to the end go at the landing. */
    fun leaves(l: Int): Int { for (t in states.indices) if (states[t] shr l and 1 == 0) return t * grid; return beats }
    /** The beat on which an instrument of the new song comes. */
    fun comes(l: Int): Int { for (t in states.indices) if (states[t] shr (4 + l) and 1 == 1) return t * grid; return beats }
    fun hears(l: Int, old: Boolean, from: Int, to: Int): Boolean { var v = 0.0; for (k in max(0, from) until min(beats, to)) v += if (old) table.la[l][k] else table.lb[l][k]; return to > from && v / (to - from) > table.ref * 0.012 }

    /** Who can be heard in every step. What is switched on but has nothing to play doesn't count. */
    val audible: IntArray by lazy { IntArray(states.size) { t -> var s = 0; for (l in 0..3) { if (states[t] shr l and 1 == 1 && hears(l, true, t * grid, t * grid + grid)) s = s or (1 shl l); if (states[t] shr (4 + l) and 1 == 1 && hears(l, false, t * grid, t * grid + grid)) s = s or (16 shl l) }; s } }
    /** How many instruments there are at all. */
    val parts: Int get() = Integer.bitCount(audible.fold(0) { a, b -> a or b })
    fun unlike(o: Path): Double { if (o.states.size != states.size) return 9.0; return audible.indices.sumOf { Integer.bitCount(audible[it] xor o.audible[it]) } / audible.size.toDouble() }

    /** What a listener would call it. It is read off the result; nothing is chosen by this name. */
    val name: String by lazy {
        val bar = p.a.meter; fun both(x: Int, y: Int) = max(0, leaves(x) - comes(y)) / bar.toDouble()
        val sings = hears(VOICE, true, comes(MELODY), leaves(VOICE)) && min(both(VOICE, MELODY), max(both(VOICE, DRUMS), 0.0)) >= 2; val takes = hears(VOICE, false, comes(VOICE), leaves(DRUMS)) && both(DRUMS, VOICE) >= 2
        val beat = comes(DRUMS) < leaves(DRUMS) && comes(DRUMS) < comes(MELODY)
        when { sings -> "Old voice, new song"; takes -> "New voice, old beat"; both(MELODY, MELODY) >= 4 -> "Two melodies"; beat -> "New beat first"; comes(MELODY) < comes(DRUMS) -> "New melody first"; comes(MELODY) == comes(DRUMS) && comes(MELODY) < beats -> "Hand in hand"; else -> "One by one" }
    }
}

/** What happens on which beat, in words. {a} and {b} are the songs. */
internal fun Path.story(): List<Pair<Double, String>> {
    val out = ArrayList<Pair<Double, String>>(); val n = p.bars * p.a.meter; val bar = p.a.meter
    fun a(l: Int) = hears(l, true, max(0, leaves(l) - 2 * bar), leaves(l))
    fun b(l: Int) = comes(l) < n && hears(l, false, comes(l), min(n, comes(l) + 2 * bar))
    fun say(x: Int, t: String) { out += x.toDouble() to t }
    fun turn(l: Int, one: String, both: String) { val x = leaves(l); val y = comes(l); when {
        a(l) && b(l) && y < x -> { say(y, "{b}'s $one joins in"); say(x, if (x < n) "{a}'s $one is gone" else "") }
        a(l) && b(l) && x == y -> say(x, "The $both change places")
        a(l) && !b(l) && x < n -> say(x, "{a}'s $one is gone")
        a(l) && !b(l) -> say(max(bar, n - 4 * bar), "{a}'s $one stays until the landing")
        else -> { if (a(l) && x < n) say(x, "{a}'s $one is gone"); if (b(l)) say(y, "{b}'s $one comes in") } } }
    turn(DRUMS, "beat", "beats"); turn(BASS, "bass", "basses"); turn(MELODY, "melody", "melodies")
    if (a(VOICE) && leaves(VOICE) - comes(DRUMS) >= 2 * bar && b(DRUMS)) say(comes(DRUMS) + bar, "{a}'s voice sings over {b}'s beat"); if (b(VOICE)) say(comes(VOICE), if (leaves(DRUMS) - comes(VOICE) >= 2 * bar && a(DRUMS)) "{b}'s voice sings over {a}'s beat" else "{b}'s voice comes in")
    return out.filter { it.second.isNotEmpty() }.groupBy { it.first }.map { (x, l) -> x to l.joinToString(" · ") { it.second } }.sortedBy { it.first }
}

/** What both songs play in every beat of a climb, and how it goes together. */
internal class Table(val p: MixPlan, a: Heard, b: Heard) {
    private val c = p.climb!!; private val meter = p.a.meter; val beats = p.bars * meter
    /** Instrument and beat: how loud. Zero where there is nothing to play. */
    val la = Array(4) { DoubleArray(beats) }; val lb = Array(4) { DoubleArray(beats + meter) }; val pa = Array(4) { Array(beats) { NONE } }; val pb = Array(4) { Array(beats + meter) { NONE } }
    private val na = Array(4) { Array(beats) { ZERO } }; private val nb = Array(4) { Array(beats) { ZERO } }
    val sungA = DoubleArray(beats); val sungB = DoubleArray(beats); val groove = DoubleArray(beats)
    /** The usual loudness of both songs here. */
    val ref: Double; val startDb: Double; val endDb: Double; val gap: Double; val drumsRef: Double
    /** Lines, in beats of the climb. */
    val linesA: List<Span>; val linesB: List<Span>

    init {
        val b0 = p.a.beatOfBar(c.from); val o0 = b0 + c.own * meter; val w = c.loop * meter; val l0 = p.b.beatOfBar(c.land); val lead = c.lead * meter; val r = min(p.bars, 4) * meter
        fun old(k: Int) = (if (c.loop == 0 || k + b0 < o0) b0 + k else o0 - w + (k + b0 - o0) % w) - a.first
        fun new(k: Int) = (if (k >= beats || c.lead > 0) (if (k >= beats - lead) l0 + k - beats else Int.MIN_VALUE / 2) else l0 + (k - beats).mod(r)) - b.first
        for (k in 0 until beats) { val i = old(k); if (i !in 0 until a.count) continue; val round = c.loop > 0 && k + b0 >= o0; for (l in 0..3) if (l != VOICE || !round) { la[l][k] = a.loud[l][i]; pa[l][k] = a.power[l][i]; na[l][k] = a.notes[l][i] }; sungA[k] = if (round) 0.0 else a.sung[i] }
        for (k in 0 until beats + meter) { val i = new(k); if (i !in 0 until b.count) continue; val round = c.lead == 0 && k < beats; for (l in 0..3) if (l != VOICE || !round) { lb[l][k] = b.loud[l][i]; pb[l][k] = b.power[l][i]; if (k < beats) nb[l][k] = b.notes[l][i] }; if (k < beats) sungB[k] = if (round) 0.0 else b.sung[i] }
        for (k in 0 until beats) { val s = k / (2 * meter) * (2 * meter); val i = old(s); val j = new(s); groove[k] = if (i < 0 || j < 0 || i + 2 * meter > a.count || j + 2 * meter > b.count) 0.4 else Heard.groove(a, i, b, j, 2 * meter) }
        fun all(x: Array<DoubleArray>, from: Int, to: Int): Double { var v = 0.0; for (k in from until to) for (l in 0..3) v += x[l][k]; return v / (to - from) + 1e-7 }
        val ea = all(la, 0, min(beats, 2 * meter)); val eb = all(lb, beats, beats + meter); ref = sqrt(ea * eb); startDb = 10 * log10(ea); endDb = 10 * log10(eb)
        drumsRef = max((0 until 2 * meter).sumOf { la[DRUMS][it] } / (2 * meter), (beats until beats + meter).sumOf { lb[DRUMS][it] } / meter) + 1e-7
        val bed = if (c.loop > 0) c.from + c.own - c.loop else c.from; gap = ln(p.a.beatLength(bed, c.from + max(c.own, if (c.loop == 0) p.bars else 0)) / p.b.beatLength(c.land, c.land + 4))
        fun lines(m: SongMap, zero: Int, from: Double, to: Double) = m.voice.map { s -> fun at(t: Double): Double { var k = m.beats.indexOfLast { it <= t }; if (k < 0) k = 0; return k + (t - m.beatTime(k)) / (m.beatTime(k + 1) - m.beatTime(k)) - zero }; Span(at(s.from), at(s.to)) }.filter { it.to > from && it.from < to }
        linesA = lines(p.a, b0, 0.0, if (c.loop > 0) c.own * meter - 0.1 else beats.toDouble()).map { Span(it.from, if (c.loop > 0) min(it.to, c.own * meter + 1.0) else it.to) }; linesB = lines(p.b, l0 - beats, if (c.lead > 0) beats - lead - 0.1 else beats - 0.6, beats + 4.0)
    }

    private fun strong(x: Double, y: Double) = min(1.0, 2.2 * sqrt(min(x, y) / ref))

    /** How much two instruments rub against each other in beat [k], the new song moved by [by] semitones: 0 for old friends, 1 for strangers. */
    private fun rub(i: Int, j: Int, k: Int, by: Int): Double { val s = strong(la[i][k], lb[j][k]); if (s < 0.05) return 0.0; return s * ((Heard.clash(na[i][k], nb[j][k], by) - 0.09) / 0.13).coerceIn(-0.35, 1.7) }

    /** How well the two songs are in tune with each other if the new one is moved [by] semitones. Lower is better. */
    fun tuned(by: Int): Double { var v = 0.0; for (k in 0 until beats) for ((i, j) in PAIRS) v += rub(i, j, k, by); return v / beats }

    /** What every state of the eight instruments costs in every step of [grid] beats. Speed and key come on top. */
    fun states(grid: Int, by: Int, w: Weights): Array<DoubleArray> {
        val steps = beats / grid; val out = Array(steps) { DoubleArray(256) }; val unit = 1.0 / meter; val fight = Array(4) { DoubleArray(4) }
        for (k in 0 until beats) {
            val u = (k + 0.5) / beats; val row = out[k / grid]; for (i in 1..3) for (j in 1..3) fight[i][j] = rub(i, j, k, by)
            val drumsA = min(1.0, 1.5 * sqrt(la[DRUMS][k] / drumsRef)); val drumsB = min(1.0, 1.5 * sqrt(lb[DRUMS][k] / drumsRef)); val two = strong(la[DRUMS][k], lb[DRUMS][k])
            val here = (if (k < beats / 2) la[BASS][k] else 0.0) + lb[BASS][min(k, lb[BASS].size - 1)]; val needsBass = min(1.0, 3 * sqrt(max(here, la[BASS][k]) / ref)); val want = startDb + (endDb - 0.5 - startDb) * u - 1.5 * kotlin.math.sin(PI * min(1.0, u * 1.4))
            for (s in 0..255) {
                fun on(b: Int) = s shr b and 1 == 1
                var v = 0.0; val ad = on(0); val ab = on(1); val am = on(2); val av = on(3); val bd = on(4); val bb = on(5); val bm = on(6); val bv = on(7)
                // Someone has to keep the beat, and two drummers must agree.
                val beat = max(if (ad) drumsA else 0.0, if (bd) drumsB else 0.0); v += w.beat * (1 - beat); if (ad && bd) v += two * (w.drums * (1 - groove[k]) + 0.12)
                if (ab && bb) v += 1.5 * strong(la[BASS][k], lb[BASS][k]); val low = max(if (ab) sqrt(la[BASS][k] / ref) else 0.0, if (bb) sqrt(lb[BASS][k] / ref) else 0.0); v += w.bass * max(0.0, needsBass - 3 * low)
                if (am && bm) v += w.notes * fight[2][2] + 0.10 * strong(la[MELODY][k], lb[MELODY][k]); if (av && bm) v += w.notes * 0.9 * fight[3][2]; if (am && bv) v += w.notes * 0.9 * fight[2][3]
                if (ab && bm) v += 0.6 * w.notes * fight[1][2]; if (am && bb) v += 0.6 * w.notes * fight[2][1]; if (ab && bv) v += 0.5 * w.notes * fight[1][3]; if (av && bb) v += 0.5 * w.notes * fight[3][1]; if (av && bv) v += 3.2 * min(sungA[k], sungB[k]) * strong(la[VOICE][k], lb[VOICE][k]).coerceAtLeast(0.4)
                // Something has to carry the harmony, and a voice never stands there alone: one would hear where it was cut out.
                val tune = (if (am) la[MELODY][k] else 0.0) + (if (bm) lb[MELODY][k] else 0.0); val sing = (if (av) la[VOICE][k] else 0.0) + (if (bv) lb[VOICE][k] else 0.0); val floor = tune + (if (ab) la[BASS][k] else 0.0) + (if (bb) lb[BASS][k] else 0.0) + (if (ad) la[DRUMS][k] else 0.0) + (if (bd) lb[DRUMS][k] else 0.0)
                v += 0.55 * (1 - min(1.0, 2.5 * sqrt((tune + sing) / ref))); if (sing > 0.02 * ref) v += 0.8 * (1 - min(1.0, 1.6 * sqrt(floor / sing)))
                // Both songs at once, that is the whole point. It counts most when both can really be heard.
                var ea = 0.0; var eb = 0.0; for (l in 0..3) { if (on(l)) ea += la[l][k]; if (on(4 + l)) eb += lb[l][k] }; val both = min(1.0, 2.0 * sqrt(min(ea, eb) / ref)); v -= w.both * both * (0.1 + 0.9 * kotlin.math.sin(PI * u).pow(0.8))
                val dB = 10 * log10(ea + eb + 1e-7); v += w.loud * (abs(dB - want) - 2.5).coerceIn(0.0, 10.0) + 0.45 * (want - dB - 4).coerceIn(0.0, 12.0)
                // A guest joins a whole band. Nobody leaves it before it has been heard that someone new is there, and the new band is complete before it is alone.
                val early = ((0.42 - u) / 0.42).coerceIn(0.0, 1.0); val late = ((u - 0.68) / 0.32).coerceIn(0.0, 1.0); var gone = 0.0; var still = 0.0; for (l in 0..2) { if (!on(l)) gone += SHARE[l] * min(1.0, 3 * sqrt(la[l][k] / ref)); if (!on(4 + l)) still += SHARE[l] * min(1.0, 3 * sqrt(lb[l][k] / ref)) }; if (!on(3)) gone += 0.5 * sungA[k] * early; if (!on(7)) still += 0.5 * sungB[k]
                v += w.whole * (gone * sqrt(early) + 0.55 * still * late)
                // Early on it is the old song with a guest, late the new one.
                v += w.turn * (if (u < 0.5) (0.5 - u) * eb / (ea + eb + 1e-7) else (u - 0.5) * ea / (ea + eb + 1e-7))
                row[s] += v * unit
            }
        }
        // What isn't there can't come in.
        for (t in 0 until steps) for (s in 0..255) if (s shr 4 != 0 && (0 until grid).all { k -> (0..3).all { lb[it][t * grid + k] <= 0.0 } }) out[t][s] += 50.0
        return out
    }

    /** What it costs to go from one state to the next at every border between two steps, the landing included. */
    fun moves(grid: Int): Array<DoubleArray> {
        val steps = beats / grid; val band = Array(8) { l -> Array(steps + 1) { t -> val v = DoubleArray(8); val x = if (l < 4) pa[l] else pb[l - 4]; for (k in t * grid until min((t + 1) * grid, x.size)) for (b in 0..7) v[b] += x[k][b] / grid; v } }
        val heard = Array(8) { l -> BooleanArray(steps + 1) { t -> var v = 0.0; val x = if (l < 4) la[l] else lb[l - 4]; for (k in max(0, t * grid - grid) until min((t + 1) * grid, x.size)) v += x[k]; v / (2 * grid) > 0.004 * ref } }
        return Array(steps + 1) { t ->
            val out = DoubleArray(STEPS.size); if (t == 0) return@Array out; val x = t * grid; val left = beats - x; val place = if (left == 0) 0.0 else if (left % (4 * meter) == 0) 0.0 else if (left % (2 * meter) == 0) 0.10 else if (left % meter == 0) 0.24 else 0.60
            fun cut(l: List<Span>, end: Boolean): Double { val s = l.firstOrNull { it.from + 0.5 < x && it.to - 0.5 > x } ?: return 0.0; val d = if (end) min(s.to - x, x - (l.lastOrNull { it.to <= x }?.to ?: -9.0)) else min(x - s.from, (l.firstOrNull { it.from >= x }?.from ?: 99.0) - x); return if (d <= 2.5) 0.08 * d else 1.1 }
            val cutA = cut(linesA, true); val cutB = cut(linesB, false)
            val was = Array(256) { DoubleArray(8) }; val now = Array(256) { DoubleArray(8) }; for (s in 0..255) for (l in 0..7) if (s shr l and 1 == 1) for (b in 0..7) { was[s][b] += band[l][t - 1][b]; now[s][b] += band[l][t][b] }
            for (q in STEPS.indices) {
                val s = STEPS[q] shr 8; val z = STEPS[q] and 255; val d = s xor z; if (d == 0) continue; var n = 0; for (l in 0..7) if (d shr l and 1 == 1 && heard[l][t]) n++; if (n == 0) continue
                var v = place + 0.07 * n + (if (n > 4 && left > 0) 0.35 * (n - 4) else 0.0); if (d shr 3 and 1 == 1 && heard[3][t]) v += cutA; if (d shr 7 and 1 == 1 && heard[7][t]) v += cutB
                // How far the whole sound jumps. At the landing something may happen.
                var j = 0.0; for (b in 0..7) { val e = 10 * log10((now[z][b] + 1e-3 * ref) / (was[s][b] + 1e-3 * ref)) - 10 * log10((now[s][b] + 1e-3 * ref) / (was[s][b] + 1e-3 * ref)); j += max(0.0, abs(e) - 3.0) }; v += (if (left == 0) 0.010 else 0.028) * j
                // The bass may arrive with the landing, and a voice. The melody should have changed hands before, or everything is different at once.
                if (left == 0) { if (d shr 5 and 1 == 1 && heard[5][t]) v -= 0.35; if (d shr 2 and 1 == 1 && heard[2][t]) v += 0.7; if (d shr 6 and 1 == 1 && heard[6][t]) v += 0.7; if (d shr 4 and 1 == 1 && heard[4][t]) v += 0.15 }
                out[q] = v
            }
            out
        }
    }

    companion object {
        private val NONE = DoubleArray(8); private val ZERO = DoubleArray(12); private val SHARE = doubleArrayOf(1.0, 0.7, 0.8); private val PAIRS = listOf(MELODY to MELODY, VOICE to MELODY, MELODY to VOICE, BASS to MELODY, MELODY to BASS)
        /** Every step a mix may take: the old song only loses instruments, the new one only gains them. */
        val STEPS: IntArray = ArrayList<Int>().also { o -> for (s in 0..255) for (z in 0..255) if ((z and 15) or (s and 15) == (s and 15) && (z shr 4) and (s shr 4) == (s shr 4)) o += s * 256 + z }.toIntArray()
    }
}

/** What matters how much. Shaken a little for every idea, and the same two songs come together in another way. */
internal class Weights(val beat: Double = 0.95, val drums: Double = 0.65, val bass: Double = 0.16, val notes: Double = 1.5, val both: Double = 0.75, val loud: Double = 0.07, val turn: Double = 1.0, val whole: Double = 1.0) {
    fun shaken(d: Dice, much: Double): Weights { fun s() = exp(much * (d.next() + d.next() + d.next() - 1.5) * 1.6)
        return Weights(beat * s(), drums * s(), bass * s(), notes * (1 + 0.3 * (s() - 1)), both * s(), loud * s(), turn * s(), whole * s()) }
}

/**
 * Thinks up a mix from nothing. There are no shapes to choose from: it knows what all eight instruments play in every beat, what every
 * possible combination of them would cost the ear, and looks for the best of all ways from the old song into the new one: where the songs
 * meet, how far the new one is moved to be in tune, when the speed changes, and who comes and goes when.
 */
internal object Composer {
    /** Ways that cost more than this don't sound like one piece of music any more. Good ones are around zero and below. */
    const val STRANGERS = 6.0
    /** For tuning: told about everything that was thought of. */
    var said: ((String) -> Unit)? = null

    private class Start(val t: Table, val by: Int, val key: Double, val pace: DoubleArray, val moves: Array<DoubleArray>, val grid: Int, var cost: Double = 0.0)

    /** The best few ways, all of them different, best first. */
    fun paths(plans: List<MixPlan>, hear: (SongMap, Int, Int) -> Heard, memory: Memory, seed: Int, want: Int = 4): List<Path> {
        // How much of both songs has to be listened to.
        val maps = plans.flatMap { listOf(it.a, it.b) }.distinct(); val heard = maps.associateWith { m -> var lo = Int.MAX_VALUE; var hi = 0; for (p in plans) { val c = p.climb!!; if (p.a === m) { lo = min(lo, m.beatOfBar(max(0, min(c.from, c.from + c.own - c.loop)))); hi = max(hi, m.beatOfBar(if (c.loop > 0) c.from + c.own else c.from + p.bars)) }; if (p.b === m) { lo = min(lo, m.beatOfBar(max(0, c.land - c.lead))); hi = max(hi, m.beatOfBar(c.land + 4) + 1) } }; hear(m, lo, hi - lo) }
        val plain = Weights(); val starts = ArrayList<Start>()
        for (p in plans) {
            val t = Table(p, heard[p.a]!!, heard[p.b]!!); val grid = if (p.bars >= 16) p.a.meter else p.a.meter / 2; val moves = t.moves(grid); val apart = (p.a.tuning - p.b.tuning) / 100
            val keys = (-3..3).map { Triple(it, it + apart, t.tuned(it) + 0.35 * max(0.0, abs(it + apart) - 0.55)) }.sortedBy { it.third }.take(2)
            for ((by, key, _) in keys) { val cost = t.states(grid, by, plain); for (pace in paces(t)) { val s = Start(t, by, key, pace, moves, grid); s.cost = walk(s, cost, null).second / p.bars * 12 + extra(p, key); starts += s } }
        }
        val good = starts.sortedBy { it.cost }.let { l -> val top = l[0].cost; l.filter { it.cost < top + 1.2 }.take(3) }
        // Every idea is found with other ears. In the end all of them are measured with the same ones.
        val out = ArrayList<Path>(); val dice = Dice(seed)
        for (s in good) { val true0 = s.t.states(s.grid, s.by, plain)
            for (i in 0 until 14) { val w = if (i == 0) plain else plain.shaken(Dice(seed * 17 + i * 7919), 0.55); val whim = if (i == 0) null else DoubleArray(8) { (dice.next() - 0.5) * 0.45 }
                val (way, _) = walk(s, if (i == 0) true0 else s.t.states(s.grid, s.by, w), whim); val cost = measure(s, true0, way) / s.t.p.bars * 12 + extra(s.t.p, s.key); val n = s.t.beats
                out += Path(s.t.p, s.t, way, s.grid, Ride(s.key, s.pace, slow(n, s.t.p.a.meter)), cost, emptyMap()) } }
        // What was heard lately comes later; what is nearly the same comes only once.
        val sorted = out.distinctBy { it.p.climb!!.hashCode() * 31 + it.states.contentHashCode() }.sortedBy { it.cost + 1.6 * (if (memory.shapes.firstOrNull() == it.name) 1.0 else 0.0) + 0.6 * (if (it.name in memory.shapes.drop(1).take(2)) 1.0 else 0.0) }; val keep = ArrayList<Path>()
        for (q in sorted) { if (keep.size >= want) break; if (keep.isNotEmpty() && q.cost > keep[0].cost + 2.5) continue; if (keep.any { it.unlike(q) < 0.1 * q.parts }) continue; keep += q }
        said?.let { f -> for (q in keep) f("${q.name}: cost %.2f, key %+.2f, gap %.1f %%, %s".format(q.cost, q.ride.key, 100 * q.table.gap, describe(q))) }
        return keep
    }

    /** What speaks for a meeting place, and against moving a song far from its key: nobody hears half a semitone slide by in twenty seconds, but two make one seasick. */
    private fun extra(p: MixPlan, key: Double) = 2.4 * max(0.0, abs(key) - 0.55) - 0.30 * p.score - (if (p.climb!!.lead > 0) 0.6 else 0.0)

    fun describe(q: Path) = listOf("drums", "bass", "melody", "voice").mapIndexed { l, n -> "$n -${q.leaves(l) / q.p.a.meter.toDouble()} +${q.comes(l) / q.p.a.meter.toDouble()}" }.joinToString(", ") + " of ${q.p.bars}"

    /** The ways the speed could change: over the whole climb, or faster, in a place where no beat plays. */
    private fun paces(t: Table): List<DoubleArray> {
        val n = t.beats; val bar = t.p.a.meter; fun over(a: Int, z: Int): DoubleArray { var v = 0.0; val w = DoubleArray(n) { k -> if (k in a until z) 1 - cos(2 * PI * (k - a + 0.5) / (z - a)) else 0.0 }; val all = w.sum(); return DoubleArray(n) { k -> v += w[k] / all; v } }
        val out = arrayListOf(over(bar / 2, n - bar)); if (abs(t.gap) > 0.045) for (len in intArrayOf(4, 6, 8)) { var a = 2; while (a + len <= t.p.bars - 1) { out += over(a * bar, (a + len) * bar); a += 2 } }; return out
    }
    private fun slow(n: Int, bar: Int) = DoubleArray(n + 1) { k -> val u = ((k - bar / 2.0) / (n - 1.5 * bar)).coerceIn(0.0, 1.0); u * u * (3 - 2 * u) }

    /** What the change of speed costs in every step: less where no drums play, more for an instrument that is far from its own speed. */
    private fun speed(s: Start): Array<DoubleArray>? {
        val g = abs(s.t.gap); if (g < 0.012) return null; val n = s.t.beats; val out = Array(n / s.grid) { DoubleArray(256) }; val unit = 1.0 / s.t.p.a.meter
        for (k in 0 until n) { val now = s.pace[k]; val step = (now - (if (k == 0) 0.0 else s.pace[k - 1])) * g * 100; val da = min(1.0, sqrt(s.t.la[DRUMS][k] / s.t.drumsRef)); val db = min(1.0, sqrt(s.t.lb[DRUMS][k] / s.t.drumsRef)); val far = max(0.0, g * now - 0.05) * 7; val close = max(0.0, g * (1 - now) - 0.05) * 7
            for (x in 0..255) { val drums = max(if (x and 1 == 1) da else 0.0, if (x shr 4 and 1 == 1) db else 0.0); var v = 0.55 * step * step * (0.12 + 0.88 * drums); if (x and 14 != 0) v += far * Integer.bitCount(x and 14) / 2.0; if (x shr 5 != 0) v += close * Integer.bitCount(x shr 5) / 2.0; out[k / s.grid][x] += v * unit } }
        return out
    }

    /** The cheapest way from "only the old song" to "only the new one". */
    private fun walk(s: Start, cost: Array<DoubleArray>, whim: DoubleArray?): Pair<IntArray, Double> {
        val n = cost.size; val fast = speed(s); val best = Array(n) { DoubleArray(256) { 1e9 } }; val from = Array(n) { IntArray(256) }; fun at(t: Int, x: Int): Double { var v = cost[t][x] + (fast?.get(t)?.get(x) ?: 0.0); if (whim != null) for (l in 0..7) if (x shr l and 1 == 1) v += whim[l]; return v }
        best[0][15] = at(0, 15); for (t in 1 until n) { val m = s.moves[t]; val b = best[t]; val was = best[t - 1]; for (q in Table.STEPS.indices) { val x = Table.STEPS[q] shr 8; if (was[x] > 1e8) continue; val z = Table.STEPS[q] and 255; val v = was[x] + m[q]; if (v < b[z]) { b[z] = v; from[t][z] = x } }; for (z in 0..255) if (b[z] < 1e8) b[z] += at(t, z) }
        var top = 1e9; var end = 15; val m = s.moves[n]; for (q in Table.STEPS.indices) if (Table.STEPS[q] and 255 == 240) { val x = Table.STEPS[q] shr 8; val v = best[n - 1][x] + m[q]; if (v < top) { top = v; end = x } }
        val way = IntArray(n); for (t in n - 1 downTo 0) { way[t] = end; end = from[t][end] }; return way to top
    }

    private fun measure(s: Start, cost: Array<DoubleArray>, way: IntArray): Double { val fast = speed(s); var v = 0.0; for (t in way.indices) { v += cost[t][way[t]] + (fast?.get(t)?.get(way[t]) ?: 0.0); if (t > 0) v += s.moves[t][INDEX[way[t - 1] * 256 + way[t]]] }; return v + s.moves[way.size][INDEX[way.last() * 256 + 240]] }
    private val INDEX = IntArray(65536) { -1 }.also { for (q in Table.STEPS.indices) it[Table.STEPS[q]] = q }

    // ---- how it is played

    /** Everything a hand does on the desk, as numbers, not as presets. Each of them may be anything in its range. */
    class Touch(val v: DoubleArray) {
        /** How quietly a guest comes in, dB. */ val guest get() = -13 + 7 * v[0]
        /** How far the host steps back while both play, dB. */ val back get() = -1.5 - 4.5 * v[1]
        /** Up to where the old melody is thinned out, Hz. */ val thin get() = 160 * 4.0.pow(v[2])
        /** How dark the new melody is at first, Hz. */ val dark get() = 1400 * 6.0.pow(v[3])
        /** Below this the new drums are missing as long as the old ones play, Hz. */ val light get() = 250 * 5.0.pow(v[4])
        /** How long a hand-over on the "one" takes, beats. */ val hand get() = 0.25 + 1.25 * v[5] * v[5]
        /** The echo of the last word: its time in beats, how much stays, how loud. */ val echo get() = ECHOES[(v[6] * ECHOES.size).toInt().coerceAtMost(ECHOES.size - 1)]
        val stays get() = 0.40 + 0.28 * v[7]; val thrown get() = -9 + 6 * v[8]
        /** How long the old melody takes to go, beats. */ val last get() = 1 + 5 * v[9]
        /** A little of one room around both, dB. */ val room get() = -26 + 7 * v[10]
        /** Whether something special happens at all, what, and how much. */ val spice get() = v[11]; val which get() = v[12]; val much get() = v[13]
        /** Whether the next voice is heard ahead of its song, and how. */ val calls get() = v[15]
        /** How far the instruments make room for each other, dB. */ val yields get() = 2 + 4 * v[14]
        fun other(d: Dice): Touch { val x = v.copyOf(); repeat(4) { val k = d.of(x.size); x[k] = (x[k] + (d.next() - 0.5) * 0.9).coerceIn(0.0, 1.0) }; return Touch(x) }
        companion object { private val ECHOES = doubleArrayOf(0.5, 0.75, 1.0, 1.5); fun any(d: Dice) = Touch(DoubleArray(16) { d.next() }) }
    }

    private const val OFF = -60.0

    fun play(q: Path, h: Touch, taste: MixTaste, seed: Int): Recipe {
        val n = q.p.bars * q.p.a.meter.toDouble(); val bar = q.p.a.meter.toDouble(); val end = n + 16
        fun knob(m: Machine, j: Job, name: String, vararg p: Double) = Effect(-1, m, j, name, 0.1, *p)
        fun lane(vararg x: Pair<Double, Double>, slots: List<Slot> = emptyList(), hall: List<Pair<Double, Double>> = emptyList()): Lane { val l = ArrayList<Pair<Double, Double>>(); for (e in x) { val at = if (l.isEmpty()) e.first else max(e.first, l.last().first + 0.02); l += at to e.second }; return Lane(l, slots.filter { it.to - it.from >= 1 }, true, hall) }
        val none = Lane(listOf(0.0 to OFF, end to OFF)); val near = listOf(0.0 to OFF, 2.0 to h.room, n to h.room, n + 2 to OFF, end to OFF); val hand = h.hand
        fun hears(l: Int, old: Boolean) = if (old) q.hears(l, true, 0, q.leaves(l)) else q.hears(l, false, q.comes(l), n.toInt())

        // Drums. Two drummers: the guest without his low end, until the "one" on which they change places.
        // And where one beat simply follows the other, the next one is heard a little earlier, far back: nothing ever comes from nowhere.
        val da = q.leaves(DRUMS).toDouble(); val come = q.comes(DRUMS).toDouble(); val early = if (abs(da - come) < 0.5 && come < n && q.hears(DRUMS, true, 0, da.toInt())) (if (q.table.groove[(come - 1).toInt().coerceAtLeast(0)] > 0.42) 2 * bar else bar) else 0.0; val db = max(min(come, 1.0), come - early)
        val drumsA = if (da >= n) { val thin = max(bar, n - 2 * bar); lane(0.0 to 0.0, thin to 0.0, n - 0.3 to -2.5, n to OFF, end to OFF, slots = listOf(Slot(knob(Machine.SWEEP, Job.LIFT, "Gets lighter", 0.0, 24.0, h.thin, 1.3, 0.8, 0.0, 0.0), thin, n))) }
            else if (db <= da) lane(0.0 to 0.0, max(0.0, min(db, da - hand)) to 0.0, da - hand to (if (da - db > bar) -2.0 else 0.0), da + 0.12 to OFF, end to OFF) else lane(0.0 to 0.0, max(0.0, da - 1.5 * bar) to 0.0, da + 0.5 to OFF, end to OFF, slots = listOf(Slot(knob(Machine.SWEEP, Job.LIFT, "Gets lighter", 0.0, 24.0, h.thin * 1.5, 1.0, 0.8, 0.0, 0.0), max(0.0, da - 2 * bar), da + 0.5)))
        val drumsB = if (db >= n || !hears(DRUMS, false)) none else if (da > db) { val to = min(da, n); lane(0.0 to OFF, db - 0.3 to OFF, db + 0.7 to h.guest, to - hand to min(-3.0, h.guest + 6), to to 0.0, end to 0.0, slots = listOf(Slot(knob(Machine.SWEEP, Job.ARRIVE, "Without its low end", 0.0, h.light, 30.0, 3.5, 0.8, 0.0, 0.0), db, to))) }
            else if (da == db) lane(0.0 to OFF, db - 0.12 to OFF, db to 0.0, end to 0.0) else lane(0.0 to OFF, db - 0.3 to OFF, db + 0.3 to -7.0, min(n, db + 2 * bar) to 0.0, end to 0.0, slots = listOf(Slot(knob(Machine.SWEEP, Job.ARRIVE, "Opens up", 1.0, h.dark, 17000.0, 0.8, 0.8, 0.0, 0.0), db, min(n, db + 2 * bar))))

        // Bass: one at a time, handed over on the "one".
        val ba = q.leaves(BASS).toDouble(); val bb = q.comes(BASS).toDouble(); val swap = abs(ba - bb) < 0.5
        val bassA = lane(0.0 to 0.0, max(0.0, ba - (if (swap || ba >= n) 0.15 else 2.0)) to 0.0, ba + (if (swap || ba >= n) 0.12 else 0.5) to OFF, end to OFF); val bassB = if (bb >= n || !hears(BASS, false)) none else lane(0.0 to OFF, bb - (if (swap) 0.15 else 0.3) to OFF, bb + (if (swap) 0.05 else 2.0) to 0.0, end to 0.0)

        // Melodies: they pass each other slowly.
        val ma = q.leaves(MELODY).toDouble(); val mb = q.comes(MELODY).toDouble(); val wide = ma - mb
        val slotsA = ArrayList<Slot>(); val slotsB = ArrayList<Slot>()
        val restA = if (wide >= 2) { slotsA += Slot(knob(Machine.SWEEP, Job.LIFT, "Gets thinner", 0.0, 24.0, h.thin * 1.6, 1.0, 0.8, 0.0, 0.0), mb + wide * 0.3, min(n, ma + h.last * 0.5)); lane(0.0 to 0.0, mb to 0.0, max(mb + 0.5, ma - h.last) to h.back, min(n, ma + h.last * 0.5) to OFF, end to OFF) } else lane(0.0 to 0.0, max(0.0, ma - max(1.0, h.last)) to 0.0, min(n, ma + max(0.5, h.last * 0.4)) to OFF, end to OFF)
        val restB = if (mb >= n || !hears(MELODY, false)) none else if (wide >= 2) { val to = min(ma, n); slotsB += Slot(knob(Machine.SWEEP, Job.ARRIVE, "Opens up", 1.0, h.dark, 17000.0, 0.7, 0.8, 0.0, 0.0), mb, to); lane(0.0 to OFF, max(0.0, mb - 1) to OFF, mb + 1.5 to h.guest, mb + wide * 0.55 to h.guest * 0.45, to to -0.5, min(n, to + bar) to 0.0, end to 0.0) } else lane(0.0 to OFF, max(0.0, mb - 1.5) to OFF, mb + 0.5 to -3.0, min(n, mb + 2 * bar) to 0.0, end to 0.0)

        // Voices: never cut in a word. The last one is thrown into an echo, in time.
        val va = q.leaves(VOICE).toDouble(); val out = q.table.linesA.map { it.to }.filter { it < n + 0.6 }.minByOrNull { abs(it - va) + (if (it > va) 0.3 * (it - va) else 0.0) }?.takeIf { abs(it - va) <= 2.6 || va >= n } ; val sings = q.table.linesA.any { it.from < va - 1 } && hears(VOICE, true)
        val stop = (if (out != null) out + 0.1 else va).coerceAtMost(n - 0.1); val vb = q.comes(VOICE).toDouble(); val word = if (vb >= n || !hears(VOICE, false)) null else q.table.linesB.map { it.from }.filter { it < n - 0.5 && it > stop - 0.3 }.minByOrNull { abs(it - vb) }
        val room = (word ?: n) - stop
        val throwIt = sings && stop > 2 && room > 1.5; val voiceA = if (!sings) lane(0.0 to 0.0, max(0.5, min(va, n) - 1) to 0.0, min(va, n) + 0.3 to OFF, end to OFF) else lane(0.0 to 0.0, stop to 0.0, stop + (if (out != null) 0.35 else 2.0) to OFF, end to OFF, slots = if (throwIt) listOf(Slot(knob(Machine.ECHO, Job.LEAVE, "Echo of the last word", h.echo, h.stays, 1.0, 0.0, 0.0, min(1.5, h.echo)), max(0.0, stop - 1.6), stop + 0.3, h.thrown)) else emptyList(), hall = listOf(0.0 to OFF, max(0.1, stop - 2) to OFF, stop to -13.0, stop + 1 to OFF, end to OFF))
        // Its first words call ahead, if nobody else is singing then.
        val first = q.table.linesB.firstOrNull { it.from > n - 0.6 && it.from < n + 2.5 }; val calls = first != null && word == null && h.calls < 0.7 && (!sings || stop < n - 2 * bar)
        val voiceB = if (word == null) (if (calls) Lane(listOf(0.0 to OFF, end to OFF), listOf(Slot(knob(Machine.GHOST, Job.ARRIVE, "Its first words call ahead", if (h.calls < 0.35) 0.75 else 1.0, 3.0, 0.62, 5000.0), max(0.0, n - 2 * bar), n, -5.0)), true) else none) else lane(0.0 to OFF, max(0.0, word - 0.6) to OFF, max(0.1, word - 0.1) to -2.5, min(n, word + 2 * bar) to 0.0, end to 0.0)

        // Now and then something special, on one melody, only for a while and never loud.
        val often = when (taste) { MixTaste.SMOOTH -> 0.45; MixTaste.CLUB -> 0.8; MixTaste.WILD -> 1.0 }
        if (h.spice < often) { val old = h.which < 0.5 && ma >= 2 * bar; val at = if (old) max(0.0, ma - 4 * bar) else mb; val to = if (old) min(n, ma + 1) else min(n, mb + 4 * bar); val kind = (h.which * 977) % 1.0; val w = h.much
            val e = when { kind < 0.25 -> knob(Machine.PAN, Job.COLOUR, "Wanders", 8.0, 0.25 + 0.35 * w, 0.0); kind < 0.5 -> knob(Machine.PUMP, Job.COLOUR, "Breathes with the beat", 1.0, 0.18 + 0.3 * w, 1.4, 1.0); kind < 0.75 -> knob(Machine.PHASE, Job.COLOUR, "Swirls", 4.0, 16.0, 0.12 + 0.2 * w, 300.0, 3600.0, 0.0); else -> knob(Machine.REPEAT, if (old) Job.LIFT else Job.COLOUR, "Echoes in time", 0.75, 0.05 + 0.1 * w, 0.35 + 0.2 * w, 4000.0, 0.22 + 0.15 * w, 1.0) }
            if (to - at >= 2 * bar) { if (old) slotsA += Slot(e, at, to) else if (restB !== none && (to < n || e.machine != Machine.REPEAT)) slotsB += Slot(e, at, to) } }
        return Recipe(q.name, drumsA, bassA, Lane(restA.loud, slotsA, true, near), voiceA, drumsB, if (restB === none) none else Lane(restB.loud, slotsB, true, near), voiceB, emptyList(), 0.0, 1.2, seed = seed, bassB = bassB, flow = true, hall = 0.755, yields = h.yields, story = q.story(), key = q.ride.key)
    }
}

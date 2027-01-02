package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * What a DJ does with two hands: things that happen on the "one" and can be heard happening. No slow curves. An instrument is in
 * or it is out, and something announces it: the loop gets shorter, the sound rises, the last word rings on.
 */
internal object Moves {
    /** In or out, at once. 5 ms, so that it doesn't click. */
    private fun step(i: Int, at: Int, rate: Int): Float { val w = rate / 200; return ((i - at + w).toFloat() / w).coerceIn(0f, 1f) }

    /** A song on the mix's beat, its voice and its instruments apart. [keep] says what part of drums and bass stays when. */
    private class Deck(val il: FloatArray, val ir: FloatArray, val vl: FloatArray, val vr: FloatArray, val next: Int)

    private fun deck(whole: Pcm, parts: Parts, marks: IntArray, to: IntArray, at: Int, until: Int, n: Int, drums: (Int) -> Float, bass: (Int) -> Float, rest: (Int) -> Float): Deck {
        val jumps = Stretch.jumps(whole, marks, to); val il = FloatArray(n); val ir = FloatArray(n); val vl = FloatArray(n); val vr = FloatArray(n); val x = FloatArray(n); val y = FloatArray(n)
        val next = Stretch.play(whole, marks[0], jumps, il, ir, at, until); Stretch.play(parts.voice, marks[0], jumps, vl, vr, at, until)
        for (i in at until until) { il[i] -= vl[i]; ir[i] -= vr[i]; val q = rest(i); il[i] *= q; ir[i] *= q }
        for ((p, f) in listOf(parts.drums to drums, parts.bass to bass)) {
            Stretch.play(p, marks[0], jumps, x, y, at, until)
            for (i in at until until) { val d = f(i) - rest(i); if (d != 0f) { il[i] += x[i] * d; ir[i] += y[i] * d } }
        }
        return Deck(il, ir, vl, vr, next)
    }

    /** Repeats what is heard at [start] in pieces of [lengths] beats, one after the other. The first piece is the music itself. */
    private fun roll(l: FloatArray, r: FloatArray, start: Int, end: Int, beat: Double, lengths: DoubleArray, rate: Int) {
        val sl = l.copyOfRange(start, min(end, l.size)); val sr = r.copyOfRange(start, min(end, r.size)); var pos = lengths[0]; val soft = rate / 300
        for (len in lengths.drop(1)) {
            val w = start + (pos * beat).toInt(); val m = (len * beat).toInt() + 1
            for (i in 0 until soft) { val o = w - soft + i; if (o in start until end) { val g = 1 - (i + 1f) / soft; l[o] *= g; r[o] *= g } }
            for (i in 0 until m) { val o = w + i; if (o >= end) break; val g = min(1f, i / 50f); l[o] = sl[min(i, sl.size - 1)] * g; r[o] = sr[min(i, sr.size - 1)] * g }
            pos += len
        }
    }

    /** Lifts the sound off the floor between [from] and [to]: the lows go first, the edge sings a little, and it stays as loud as it was. */
    private fun rise(l: FloatArray, r: FloatArray, from: Int, to: Int, top: Double, rate: Int) {
        val hp = Highpass(rate, 3.0); val n = (to - from).toDouble(); val end = min(to, l.size); var was = 1e-6; var now = 1e-6; val slow = 1 - exp(-1.0 / (rate * 0.25)); var gain = 1.0; var most = 0f
        for (i in max(0, from - rate) until from) { was += (l[i] * l[i] + r[i] * r[i] - was) * slow }; now = was
        for (i in from until end) {
            val u = (i - from) / n; if ((i - from) % 32 == 0) hp.set(25.0 * (top / 25.0).pow(u.pow(0.9))); val x = l[i]; val y = r[i]; hp.feed(x, y)
            val into = (u * 12).coerceAtMost(1.0).toFloat(); val a = x * (1 - into) + hp.l * into; val b = y * (1 - into) + hp.r * into
            now += (a * a + b * b - now) * slow; was += (x * x + y * y - was) * slow * 0.4
            gain = sqrt(was / max(now, 1e-9)).coerceIn(1.0, 4.5).pow(0.85); l[i] = (a * gain).toFloat(); r[i] = (b * gain).toFloat(); most = max(most, max(abs(l[i]), abs(r[i])))
        }
        if (most > 0.95f) for (i in from until end) { val q = tame(l[i]); l[i] = q; r[i] = tame(r[i]) }
    }

    /** Rounds off peaks above 0.8 instead of clipping them. */
    private fun tame(x: Float): Float { val m = abs(x); return if (m <= 0.8f) x else (if (x < 0) -1 else 1) * (0.8f + 0.18f * tanh((m - 0.8f) / 0.18f)) }

    /** The last thing heard before [at] rings on in time, wandering from side to side and sinking into the distance. */
    private fun throwOut(l: FloatArray, r: FloatArray, sl: FloatArray, sr: FloatArray, at: Int, piece: Int, delay: Int, gain: Double, rate: Int, times: Int = 7) {
        val m = min(piece, delay); var g = gain; var top = 6500.0; val hp = Highpass(rate)
        for (k in 0 until times) {
            hp.set(260.0); val lp = Lowpass(rate, top); val w = at + k * delay; val side = if (k % 2 == 0) 0.45 else 1.0
            for (i in 0 until m + 1500) {
                val o = w + i; if (o >= l.size) break; val s = at - m + i
                val e = when { i >= m -> 0.0; i < 200 -> i / 200.0; i > m - 900 -> (m - i) / 900.0; else -> 1.0 }
                hp.feed(if (i < m && s >= 0) (sl[s] * e).toFloat() else 0f, if (i < m && s >= 0) (sr[s] * e).toFloat() else 0f); lp.feed(hp.l, hp.r)
                l[o] += (lp.l * g * side).toFloat(); r[o] += (lp.r * g * (1.45 - side)).toFloat()
            }
            g *= 0.66; top *= 0.80
        }
    }

    /** The breath before the drop. */
    private fun hush(l: FloatArray, r: FloatArray, from: Int, to: Int) { for (i in from - 160 until to) { val q = ((from - i) / 160f).coerceIn(0f, 1f); l[i] *= q; r[i] *= q } }

    private fun step(beat: Int, rate: Int) = if (beat > rate * 0.55) beat / 2 else beat * 3 / 4

    /** The old voice over the new beat. */
    fun mashup(p: MixPlan, a: Pcm, b: Pcm, pa: Parts, pb: Parts): RenderedMix {
        val rate = a.rate; val g = MixRenderer.Grid(p, rate, 8); val n = g.n; val one = g.meets; val off = g.leaves; val beat = g.beat
        val out = { i: Int -> 1f - step(i, one, rate) }; val inn = { i: Int -> step(i, one, rate) }
        // The voice sings its last line to the end.
        val lines = p.a.voice.map { g.place(g.marksA, g.forA, (it.from * rate).toInt()) to g.place(g.marksA, g.forA, (it.to * rate).toInt()) }.filter { it.first < off && it.second > one }
        val end = (lines.lastOrNull { it.second <= off + rate / 6 } ?: lines.lastOrNull())?.second?.coerceAtMost(off) ?: off
        val drop = if (p.dry) (0..p.bars).map { g.bar(it) }.firstOrNull { it >= end - beat / 2 } ?: off else one; val full = { i: Int -> step(i, drop, rate) }
        val da = deck(a, pa, g.marksA, g.forA, 0, off, n, out, out, out); val db = deck(b, pb, g.marksB, g.forB, one, n, n, inn, full, full)
        // One bar of build-up on the old beat, its voice untouched.
        roll(da.il, da.ir, g.at[g.lead - 4], one, (one - g.at[g.lead - 4]) / 4.0, doubleArrayOf(1.0, 1.0, .5, .5, .25, .25, .25), rate)
        rise(da.il, da.ir, g.at[g.lead - 8], one, 700.0, rate)
        hush(da.il, da.ir, one - beat / 4, one)
        // The last word rings on.
        val el = FloatArray(n); val er = FloatArray(n); throwOut(el, er, da.vl, da.vr, end, beat, step(beat, rate), 0.55, rate)
        for (i in end until n) { val q = (1 - (i - end) / (rate * 0.06f)).coerceIn(0f, 1f); da.vl[i] *= q; da.vr[i] *= q }
        for (i in 0 until n) { da.il[i] += da.vl[i]; da.ir[i] += da.vr[i]; db.il[i] += db.vl[i]; db.ir[i] += db.vr[i] }
        return MixRenderer.finish(p, da.il, da.ir, db.il, db.ir, el, er, g.marksA[0], db.next, one, one, off, rate, g.heard)
    }

    /** The new voice on the old beat, then the new beat. */
    fun takeover(p: MixPlan, a: Pcm, b: Pcm, pa: Parts, pb: Parts): RenderedMix {
        val rate = a.rate; val g = MixRenderer.Grid(p, rate, 4); val n = g.n; val one = g.meets; val off = g.leaves; val beat = g.beat
        val stays = { i: Int -> if (i < off) 1f else 0f }; val gone = { i: Int -> 1f - step(i, one, rate) }
        val da = deck(a, pa, g.marksA, g.forA, 0, off, n, stays, if (p.dry) gone else stays, gone); val late = { i: Int -> step(i, off, rate) }; val now = { i: Int -> step(i, one, rate) }
        val db = deck(b, pb, g.marksB, g.forB, one, n, n, late, late, now)
        val el = FloatArray(n); val er = FloatArray(n)
        // What was playing rings on as the new voice comes in.
        val ml = FloatArray(n); val mr = FloatArray(n); val s = g.forA; val last = g.at[g.lead - 1]
        for (i in last until one) { val k = g.marksA[g.lead - 1] + (i - last); ml[i] = a.l(k); mr[i] = a.r(k) }
        throwOut(el, er, ml, mr, one, beat, step(beat, rate), 0.42, rate, 5); check(s.isNotEmpty())
        for (i in one until n) { da.vl[i] = 0f; da.vr[i] = 0f }
        // Two bars before the drop the old beat starts to shrink and to rise.
        val two = g.bar(p.bars - 2); roll(da.il, da.ir, two, off, (off - two) / 8.0, doubleArrayOf(2.0, 2.0, 1.0, 1.0, .5, .5, .25, .25, .25, .25), rate); rise(da.il, da.ir, two, off, 900.0, rate)
        hush(da.il, da.ir, off - beat / 4, off)
        throwOut(el, er, da.il, da.ir, off - beat / 4, beat / 2, beat / 2, 0.30, rate, 5)
        for (i in 0 until n) { da.il[i] += da.vl[i]; da.ir[i] += da.vr[i]; db.il[i] += db.vl[i]; db.ir[i] += db.vr[i] }
        return MixRenderer.finish(p, da.il, da.ir, db.il, db.ir, el, er, g.marksA[0], db.next, one, one, off, rate, g.heard)
    }

    /** Four bars that get tighter and tighter, a breath, and the new song. */
    fun drop(p: MixPlan, a: Pcm, b: Pcm): RenderedMix {
        val rate = a.rate; val from = p.a.beatOfBar(p.exit - 4); val marks = IntArray(17) { Math.round(p.a.beatTime(from + it) * rate).toInt() }
        // Close speeds: the build-up already moves to the new song's tempo.
        val to = IntArray(17); var t = 0.0
        for (k in 0 until 16) { val d = (marks[k + 1] - marks[k]).toDouble(); val j = k - 3; t += if (j <= 0) d else d * exp(ln(p.stretchA) * j / 12); to[k + 1] = Math.round(t).toInt() }
        val hit = to.last(); val n = hit + (rate * 4.2).toInt(); val al = FloatArray(n); val ar = FloatArray(n); Stretch.play(a, marks[0], Stretch.jumps(a, marks, to), al, ar, 0, hit)
        // The pieces follow the beat grid, which may be getting faster.
        val sl = al.copyOf(hit); val sr = ar.copyOf(hit); var pos = 4.0; val soft = rate / 300
        fun at(x: Double): Int { val k = x.toInt().coerceIn(0, 15); return to[k] + ((x - k) * (to[k + 1] - to[k])).toInt() }
        for (len in doubleArrayOf(4.0, 2.0, 2.0, 1.0, 1.0, .5, .5, .25, .25, .25, .25)) {
            val w = at(pos); val e = if (pos + len >= 16) hit else at(pos + len)
            for (i in 1..soft) { val g = i / soft.toFloat(); al[w - i] *= 1 - (1 - g); ar[w - i] *= 1 - (1 - g) }
            for (i in 0 until e - w) { val g = min(1f, i / 50f); al[w + i] = sl[min(i, hit - 1)] * g; ar[w + i] = sr[min(i, hit - 1)] * g }
            pos += len
        }
        rise(al, ar, at(4.0), hit, 1100.0, rate); val beat = to[16] - to[15]; val hush = hit - beat / 4
        for (i in hush until hit) { val q = (1 - (i - hush) / 90f).coerceAtLeast(0f); al[i] *= q; ar[i] *= q }
        val el = FloatArray(n); val er = FloatArray(n); throwOut(el, er, al, ar, hush, beat / 2, step(beat, rate), 0.42, rate)
        return enter(p, al, ar, el, er, b, marks[0], hit, 0, to[4], n, rate)
    }

    /** A hand on the record: two beats from full speed to nothing. */
    fun brake(p: MixPlan, a: Pcm, b: Pcm): RenderedMix {
        val rate = a.rate; val eb = p.a.beatOfBar(p.exit); val from = Math.round(p.a.beatTime(eb - 4) * rate).toInt(); val x = Math.round(p.a.beatTime(eb) * rate).toInt(); val beat = (x - from) / 4
        // The hand comes down early enough that the record stands still right on the "one".
        val long = (beat * (if (beat > rate * 0.55) 1.5 else 2.0)).toInt(); val hit = x - from; val start = hit - long; val n = hit + (rate * 4.2).toInt(); val al = FloatArray(n); val ar = FloatArray(n)
        for (i in 0 until start) { al[i] = a.l(from + i); ar[i] = a.r(from + i) }
        val s0 = from + start; val lp = Lowpass(rate, 9000.0); for (i in s0 - 800 until s0) lp.feed(a.l(i), a.r(i))
        for (i in 0 until long) {
            val u = i.toDouble() / long; val q = s0 + long * (u - u.pow(1.0 + 1.6) / 2.6) * 1.0; val k = q.toInt(); val f = (q - k).toFloat(); val g = if (u > 0.85) ((1 - u) / 0.15).toFloat() else 1f
            lp.feed(a.l(k) * (1 - f) + a.l(k + 1) * f, a.r(k) * (1 - f) + a.r(k + 1) * f); val w = min(1f, i / 400f); al[start + i] = (lp.l * w + a.l(k) * (1 - w)) * g; ar[start + i] = (lp.r * w + a.r(k) * (1 - w)) * g
        }
        return enter(p, al, ar, FloatArray(n), FloatArray(n), b, from, hit, 0, start, n, rate)
    }

    /** The new song, all of it, at [hit]. What it has before its first "one" comes in just before. */
    private fun enter(p: MixPlan, al: FloatArray, ar: FloatArray, el: FloatArray, er: FloatArray, b: Pcm, fromA: Int, hit: Int, lead: Int, meets: Int, n: Int, rate: Int): RenderedMix {
        val entry = Math.round(p.b.barTime(p.entry) * rate).toInt(); val before = min(entry - (p.b.start * rate).toInt(), rate / 3).coerceAtLeast(lead); val bl = FloatArray(n); val br = FloatArray(n)
        for (i in max(0, hit - before) until n) { val g = if (i < hit) (0.5 - 0.5 * cos(PI * (i - hit + before) / before)).toFloat() else 1f; bl[i] = b.l(entry + i - hit) * g; br[i] = b.r(entry + i - hit) * g }
        return MixRenderer.finish(p, al, ar, bl, br, el, er, fromA, entry + n - hit, meets, hit, hit, rate, intArrayOf(hit))
    }
}

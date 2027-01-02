package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Plays what the [Composer] thought up, so that two songs sound like one, and listens to the result. */
internal object Blend {
    fun render(s: Stage, r: Recipe): RenderedMix {
        val n = s.n; val land = s.land; val rate = s.rate; var k = 0; val clock = s.scene(0.0, s.beats.toDouble(), 1); val mixA = Bus(n); val near = Bus(n); val send = Bus(n); val one = s.at[1] - s.at[0]

        /** One instrument with what is done to it, as loud as it should be. */
        fun hand(src: Bus, lane: Lane?, tails: Bus): Bus? {
            if (lane == null || lane.silent) return null; var x = src
            // Made from what comes after the landing, heard before it.
            for (q in lane.slots) if (q.effect.machine == Machine.GHOST) { val y = Bus(n); y.add(src, 1f, land, n); Fx.play(q.effect, y, s.scene(q.from, q.to, r.seed + k++)); tails.add(y, Climb.gain(q.level), 0, land) }
            val work = lane.slots.filter { it.effect.job != Job.LEAVE && it.effect.machine != Machine.GHOST }
            for (q in work) { val sc = s.scene(q.from, q.to, r.seed + k++); val y = if (x === src || q.effect.job == Job.COLOUR) x.copy() else x; Fx.play(q.effect, y, sc)
                // A colour comes and goes within a beat, so that it has no edge.
                if (q.effect.job == Job.COLOUR) { val a = sc.from; val z = min(sc.to, n); for (i in 0 until n) { val g = if (i < a || i >= z) 0f else (min(1f, min((i - a) / one.toFloat(), (z - i) / one.toFloat()))); y.l[i] = x.l[i] + (y.l[i] - x.l[i]) * g; y.r[i] = x.r[i] + (y.r[i] - x.r[i]) * g } }; x = y }
            val o = Bus(n); var g = lane.amp(0.0); var h = lane.send(0.0); var i = 0
            while (i < land) { val m = min(64, land - i); val b = clock.beat(i + m); val dg = (lane.amp(b) - g) / m; val dh = (lane.send(b) - h) / m; for (q in i until i + m) { g += dg; h += dh; o.l[q] = x.l[q] * g; o.r[q] = x.r[q] * g; if (h > 0f) { send.l[q] += o.l[q] * h; send.r[q] += o.r[q] * h } }; i += m }
            for (q in lane.slots) if (q.effect.job == Job.LEAVE) { val y = o.copy(); Fx.play(q.effect, y, s.scene(q.from, q.to, r.seed + k++)); val v = Climb.gain(q.level); for (j in 0 until n) { tails.l[j] += (y.l[j] - o.l[j]) * v; tails.r[j] += (y.r[j] - o.r[j]) * v } }
            return o
        }
        // Drums and bass go straight into the mix. Melodies and voices wait for each other: they make room first.
        val da = hand(s.a4.drums, r.drumsA, mixA); da?.let { mixA.add(it, 1f, 0, land) }; val ba = hand(s.a4.bass, r.bassA, mixA); ba?.let { mixA.add(it, 1f, 0, land) }; val db = hand(s.b4.drums, r.drumsB, mixA); db?.let { near.add(it, 1f, 0, land) }; val bb = hand(s.b4.bass, r.bassB, mixA); bb?.let { near.add(it, 1f, 0, land) }
        val ma = hand(s.a4.rest, r.restA, mixA); val va = hand(s.a4.voice, r.voiceA, mixA); val mb = hand(s.b4.rest, r.restB, mixA); val vb = hand(s.b4.voice, r.voiceB, mixA)
        // Whoever sings is in front; of two melodies the host's is, and in the second half it is the guest who is the host.
        if (ma != null && mb != null) { makeRoom(ma, mb, rate, 0, land) { u -> r.yields * smooth((u - 0.35) / 0.4) }; makeRoom(mb, ma, rate, 0, land) { u -> r.yields * smooth((0.65 - u) / 0.4) } }
        if (va != null && mb != null) makeRoom(mb, va, rate, 0, land) { r.yields * 0.8 }; if (vb != null && ma != null) makeRoom(ma, vb, rate, 0, land) { r.yields * 0.8 }
        for (x in listOf(ma, va)) if (x != null) mixA.add(x, 1f, 0, land); for (x in listOf(mb, vb)) if (x != null) near.add(x, 1f, 0, land)
        s.pickup?.let { near.add(it, 1f, 0, land) }; val room = Room(rate, r.hall); val f = Filter(rate); f.set(260.0, 0.7); for (i in 0 until n) { f.feed(send.l[i], send.r[i]); room.feed(f.highL, f.highR); mixA.l[i] += room.outL; mixA.r[i] += room.outR }
        val before = mixA.copy(); before.add(near); calm(s, before, listOf(before, mixA, near), r)
        val w = if (s.p.climb!!.lead > 0) rate / 4 else rate / 70; val end = (n - rate * 4.5).toInt().coerceAtLeast(land); 
        for (i in land until n) { val q = if (i <= end) 1f else (0.5 + 0.5 * cos(PI * (i - end) / (n - 1 - end))).toFloat(); before.l[i] *= q; before.r[i] *= q }
        // A quarter of a second from "almost there" to the song itself. Where its beginning went round, the music before its "one" is another one,
        // often a pause: there the round goes on right up to the landing, and only the singer's first word comes from the song.
        for (i in 1..w) { val o = land - i; if (o < 0) break; val g = (0.5 + 0.5 * cos(PI * i / w)).toFloat(); before.l[o] += (s.real.l[o] - near.l[o]) * g; before.r[o] += (s.real.r[o] - near.r[o]) * g }; before.add(s.real, 1f, land, n)
        val meets = (0 until land step 64).firstOrNull { abs(near.l[it]) + abs(near.r[it]) > 0.02f } ?: land
        return MixRenderer.whole(s.p, before.l, before.r, s.fromA, s.toB, meets, land, rate, s.at.copyOf(s.beats + 1)).also { it.recipe = r; it.hush = land; it.onlyA = mixA; it.onlyB = near; it.stage = s }
    }

    private fun smooth(u: Double): Double { val x = u.coerceIn(0.0, 1.0); return x * x * (3 - 2 * x) }

    /**
     * [who] steps aside where [front] plays, and only there: in just those ranges where both would say something, by up to [most] dB at
     * a moment of the climb (0 to 1). That is the difference between two records on top of each other and one piece of music.
     */
    fun makeRoom(who: Bus, front: Bus, rate: Int, from: Int, until: Int, most: (Double) -> Double) {
        val n = 2048; val hop = n / 2; val f = Tones(n); val w = DoubleArray(n) { kotlin.math.sin(PI * (it + 0.5) / n) }; val re = DoubleArray(n); val im = DoubleArray(n); val xr = DoubleArray(n); val xi = DoubleArray(n)
        val bands = 20; val mid = DoubleArray(bands + 2) { 90 * (11000.0 / 90).pow((it - 0.5) / bands) * n / rate }; val lo = IntArray(n / 2 + 1); val mix = DoubleArray(n / 2 + 1); for (i in 1..n / 2) { var b = 0; while (b < bands && mid[b + 1] < i) b++; lo[i] = b; mix[i] = ((i - mid[b]) / (mid[b + 1] - mid[b])).coerceIn(0.0, 1.0) }
        val gain = DoubleArray(bands + 2) { 1.0 }; val ew = DoubleArray(bands + 2); val ef = DoubleArray(bands + 2); val ol = FloatArray(until - from + 2 * n); val or = FloatArray(ol.size); val g = DoubleArray(n / 2 + 1); var at = from - hop; var any = false
        while (at < until) {
            var loudW = 0.0; var loudF = 0.0; for (i in 0 until n) { val q = at + i; val inside = q in 0 until min(until, who.size); re[i] = if (inside) who.l[q] * w[i] else 0.0; im[i] = if (inside) who.r[q] * w[i] else 0.0; xr[i] = if (inside) (front.l[q] + front.r[q]) * 0.5 * w[i] else 0.0; xi[i] = 0.0; loudW += re[i] * re[i] + im[i] * im[i]; loudF += xr[i] * xr[i] }
            if (loudW > 1e-7) {
                val deep = most((at + hop - from).toDouble() / (until - from)); f.run(re, im, false); java.util.Arrays.fill(ew, 1e-9); java.util.Arrays.fill(ef, 0.0)
                if (loudF > 1e-7 && deep > 0.05) { f.run(xr, xi, false); for (i in 1..n / 2) { val j = (n - i) % n; ew[lo[i]] += (re[i] * re[i] + im[i] * im[i] + re[j] * re[j] + im[j] * im[j]) / 4; ef[lo[i]] += xr[i] * xr[i] + xi[i] * xi[i] } }
                for (b in gain.indices) { val want = 10.0.pow(-deep * (ef[b] / (ef[b] + 0.6 * ew[b])).coerceIn(0.0, 1.0) / 20); gain[b] += (want - gain[b]) * (if (want < gain[b]) 0.45 else 0.14) }
                for (i in 1..n / 2) { g[i] = gain[lo[i]] * (1 - mix[i]) + gain[min(lo[i] + 1, bands + 1)] * mix[i] }; g[0] = 1.0
                for (i in 0..n / 2) { re[i] *= g[i]; im[i] *= g[i]; if (i in 1 until n / 2) { re[n - i] *= g[i]; im[n - i] *= g[i] } }; f.run(re, im, true); any = true
                for (i in 0 until n) { val o = at - from + i + hop; ol[o] += (re[i] * w[i]).toFloat(); or[o] += (im[i] * w[i]).toFloat() }
            }
            at += hop
        }
        if (any) for (i in from until min(until, who.size)) { who.l[i] = ol[i - from + hop]; who.r[i] = or[i - from + hop] }
    }

    /** A slow hand on the big fader. Most of the way is in the music already; this only evens out what is left. */
    private fun calm(s: Stage, mix: Bus, all: List<Bus>, r: Recipe) {
        val n = s.beats; val has = Climb.loudness(s, mix, s.land); val start = has.take(4).average(); val top = Climb.loudnessOf(s.real, s.land, min(s.at[n + s.meter * 2], s.n), s.rate) - 0.8; val low = min(start, top) - r.dip; val turn = 0.35
        val want = DoubleArray(n) { k -> val u = (k + 0.5) / n; if (u < turn) start + (low - start) * (0.5 - 0.5 * cos(PI * u / turn)) else low + (top - low) * (0.5 - 0.5 * cos(PI * (u - turn) / (1 - turn))) }
        // A short breath in the music stays a breath.
        val fix = DoubleArray(n) { k -> ((want[k] - has[k]) * 0.8).coerceIn(-6.0, 4.0) * min(1.0, k / 4.0) * min(1.0, (n - 0.5 - k) / 4.0) }; val even = DoubleArray(n + 1) { k -> var v = 0.0; var w = 0.0; for (q in -4..4) if (k + q in 0 until n) { val g = 5.0 - abs(q); v += fix[k + q] * g; w += g }; if (k == 0 || k == n) 0.0 else v / w }
        for (k in 0 until n) { val p0 = s.at[k]; val p1 = s.at[k + 1]; val h0 = 10.0.pow(even[k] / 20).toFloat(); val h1 = 10.0.pow(even[k + 1] / 20).toFloat(); for (x in all) for (i in p0 until p1) { val g = h0 + (h1 - h0) * (i - p0) / (p1 - p0); x.l[i] *= g; x.r[i] *= g } }
    }

    /**
     * Listens for what makes a change feel like one piece of music: nothing jumps, there is no hole and nothing hurries, both songs are
     * really heard together and close, the one grows as the other goes, and at the landing it already is the new song.
     */
    fun hear(s: Stage, m: RenderedMix): Ear.Verdict {
        val n = s.beats; val rate = s.rate; val land = s.land; val mix = Bus(m.left, m.right); val why = LinkedHashMap<String, Double>(); val step = rate / 10; val cells = min(mix.size, land + 4 * (s.at[n + 1] - s.at[n])) / step
        val loud = DoubleArray(cells); val low = DoubleArray(cells); val mud = DoubleArray(cells); val high = DoubleArray(cells); val hits = BooleanArray(cells * 10); val a = Filter(rate); a.set(140.0, .7); val b = Filter(rate); b.set(420.0, .7); val c = Filter(rate); c.set(2500.0, .7); var was = -60.0; var block = 1e-8; var cnt = 0; val tiny = step / 10; var rest = 0
        for (k in 0 until cells) { var e = 1e-9; var l = 1e-9; var u = 1e-9; var h = 1e-9; for (i in k * step until (k + 1) * step) { val x = (mix.l[i] + mix.r[i]) * .5f; a.feed(mix.l[i], mix.r[i]); val y = (a.highL + a.highR) * .5f; b.feed(a.highL, a.highR); c.feed(x, x); e += y * y + .2f * (x - y) * (x - y); l += (x - y) * (x - y); val lo = (b.lowL + b.lowR) * .5f; u += lo * lo; h += c.highL * c.highL; block += c.highL * c.highL
            if (++cnt == tiny) { val v = 10 * log10(block / tiny + 1e-8); val at = i / tiny; if (v - was > 7 && at - rest > 6 && v > -52 && at < hits.size) { hits[at] = true; rest = at }; was = v; block = 1e-8; cnt = 0 } }
            loud[k] = 10 * log10(e / step); low[k] = 10 * log10(l / step); mud[k] = 10 * log10(u / step); high[k] = 10 * log10(h / step) }
        fun mean(x: DoubleArray, from: Int, to: Int): Double { val p = from.coerceIn(0, cells - 1); val q = to.coerceIn(p + 1, cells); var v = 0.0; for (i in p until q) v += x[i]; return v / (q - p) }
        val one = land / step; val beat = max(3, (s.at[1] - s.at[0]) / step); val slow = DoubleArray(cells) { mean(loud, it - beat, it + beat + 1) }
        // Jumps: how much it changes within half a second, more than music does anyway.
        var jump = 0.0; for (k in 5 until cells) jump = max(jump, abs(slow[k] - slow[k - 5])); why["smooth"] = 1.4 - 0.22 * (jump - 1.0).coerceIn(0.0, 12.0)
        var hole = 0.0; for (k in beat until one + beat) hole = max(hole, mean(slow, k - 12, k + 13) - slow[k]); why["holes"] = -0.2 * (hole - 1.0).coerceAtLeast(0.0)
        val bottom = (one / 8..max(one / 8, one * 6 / 10)).minBy { slow[it] }; val rise = mean(slow, one - beat * 2, one) - slow[bottom]; why["rises"] = 0.5 * min(1.0, rise / 2.5) + 0.3 * Ear.order(DoubleArray(12) { mean(slow, bottom + (one - bottom) * it / 12, bottom + (one - bottom) * (it + 1) / 12) }, 0, 11)
        fun busy(x: Int, y: Int) = (x * 10 until min(y * 10, hits.size)).count { hits[it] } / max(0.1, (y - x) / 10.0)
        val own = busy(one, cells); val late = busy(one * 3 / 4, one); val early = busy(0, one / 2); why["hurries"] = -0.35 * (late - max(own, early) * 1.25).coerceAtLeast(0.0)
        // The landing: the same song, only whole now.
        val before = doubleArrayOf(mean(mud, one - beat * 2, one), mean(high, one - beat * 2, one), mean(slow, one - beat * 2, one)); val after = doubleArrayOf(mean(mud, one, one + beat * 2), mean(high, one, one + beat * 2), mean(slow, one + 1, one + beat * 2)); why["lands softly"] = 0.5 - 0.05 * ((abs(before[0] - after[0]) - 3).coerceAtLeast(0.0) + (abs(before[1] - after[1]) - 3).coerceAtLeast(0.0)) - 0.10 * abs(after[2] - before[2] - 1.0)
        // Both songs: heard together, and the one grows as the other goes.
        val la = Climb.loudness(s, m.onlyA!!, land); val lb = Climb.loudness(s, m.onlyB!!, land); var both = 0.0; for (k in 0 until n) both += (1 - (abs(la[k] - lb[k]) - 3).coerceIn(0.0, 12.0) / 12); why["together"] = 1.1 * min(1.0, both / (n * 0.45)); why["turns over"] = 0.4 * Ear.order(DoubleArray(8) { q -> val x = q * n / 8; val z = (q + 1) * n / 8; (x until z).sumOf { (lb[it] - la[it]).coerceIn(-25.0, 25.0) } / (z - x) }, 0, 7)
        var thick = 0.0; for (k in 0 until one) thick = max(thick, mean(mud, k - 5, k + 6) - max(mean(mud, 0, beat * 2), mean(mud, one, cells)) - 1.5); why["thick"] = -0.15 * thick; why["squeezed"] = -0.12 * (m.held - 1.0).coerceAtLeast(0.0)
        return Ear.Verdict(why.values.sum(), why, (0 until n).map { slow[min(cells - 1, (s.at[it] + s.at[it + 1]) / 2 / step)].toInt() })
    }
}

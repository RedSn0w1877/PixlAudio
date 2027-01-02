package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AutoMixTest {
    private val rate = 44100

    /** A made-up song: [bars] bars at [bpm], a click on every beat over a soft chord, quieter drums in the first bars if asked. */
    private fun song(bpm: Double, bars: Int = 64, voice: List<Span> = emptyList(), flags: Set<String> = emptySet(), note: Double = 220.0): Pair<SongMap, Pcm> {
        val beat = 60 / bpm; val n = ((bars * 4) * beat * rate).toInt(); val x = FloatArray(n) { (0.08 * sin(2 * PI * note * it / rate)).toFloat() }
        for (k in 0 until bars * 4) { val s = Math.round(k * beat * rate).toInt(); for (i in 0 until 900) if (s + i < n) x[s + i] += (0.6 * exp(-i / 160.0) * sin(2 * PI * 1900 * i / rate)).toFloat() }
        val beats = DoubleArray(bars * 4) { it * beat }; val chroma = DoubleArray(12) { if (it == 9) 1.0 else 0.0 }
        val rows = List(bars) { Bar(it * 4 * beat, it * 4, -14.0, -18.0, -20.0, -20.0, -60.0, -20.0, -30.0, if (it % 8 == 0) 1.2 else 0.0, 1.0, 1.0, chroma) }
        return SongMap("t", rate, n, 0.0, n.toDouble() / rate, -14.0, voice, beats, 4, rows, flags, false) to Pcm(x, x.copyOf(), rate)
    }

    private fun peaks(p: Pcm, at: IntArray): List<Int> = at.map { g -> ((g - 900).coerceAtLeast(0) until (g + 900).coerceAtMost(p.size)).maxByOrNull { abs(p.left[it]) }!! - g }

    @Test fun `what fits is left alone, sample for sample`() {
        val (_, s) = song(120.0, 8); val marks = IntArray(9) { it * 22050 }; val jumps = Stretch.jumps(s, marks, marks)
        assertTrue(jumps.isEmpty()); val l = FloatArray(marks.last()); val r = FloatArray(marks.last())
        assertEquals(marks.last(), Stretch.play(s, 0, jumps, l, r, 0, l.size)); assertArrayEquals(s.left.copyOf(l.size), l)
    }

    @Test fun `slower music keeps its pitch`() {
        val n = rate * 8; val s = Pcm(FloatArray(n) { (0.5 * sin(2 * PI * 440 * it / rate)).toFloat() }, FloatArray(n), rate)
        val marks = IntArray(13) { it * 22050 }; val to = IntArray(13) { Math.round(it * 22050 * 1.05).toInt() }; val l = FloatArray(to.last()); val r = FloatArray(to.last())
        Stretch.play(s, 0, Stretch.jumps(s, marks, to), l, r, 0, l.size)
        val crossings = (1 until l.size).count { l[it - 1] < 0 && l[it] >= 0 }; assertEquals(440.0, crossings * rate.toDouble() / l.size, 2.5)
        assertTrue((1 until l.size).maxOf { abs(l[it] - l[it - 1]) } < 0.05, "no click where it jumps")
    }

    // The old song may already be fading where the mix takes over, so that end is compared to 60 dB. The end with the new song is exact.
    @Test fun `both songs hit the same beat, and both ends are the songs themselves`() {
        for ((x, y) in listOf(120.0 to 122.0, 126.0 to 119.0, 100.0 to 100.0)) {
            val (am, a) = song(x); val (bm, b) = song(y); val p = MixPlanner.plans(am, bm, loopAllowed = false).first { it.style == MixStyle.BLEND }
            val m = MixRenderer.render(p, a, b)
            val mid = m.grid.copyOfRange(2, m.grid.size - 6); val pa = peaks(m.layerA, mid); val pb = peaks(m.layerB, mid)
            val apart = pa.zip(pb) { i, j -> abs(i - j) * 1000.0 / rate }.sorted()
            assertTrue(apart[apart.size / 2] < 4.0, "$x and $y are ${apart[apart.size / 2]} ms apart"); assertTrue(apart.last() < 12.0, "worst ${apart.last()} ms")
            for (i in 0 until 400) assertEquals(a.left[m.fromA + i], m.left[i], 1e-3f); for (i in 1..400) assertEquals(b.left[m.toB - i], m.left[m.left.size - i], 1e-6f)
        }
    }

    @Test fun `seventy meets a hundred and forty`() {
        val (am, _) = song(70.0, 40); val (bm, _) = song(141.0, 80); for (taste in MixTaste.entries.take(1)) {
            assertEquals(MixStyle.BLEND, MixPlanner.plans(am, bm, loopAllowed = false, taste = taste).first().style); assertEquals(MixStyle.BLEND, MixPlanner.plans(bm, am, loopAllowed = false, taste = taste).first().style)
        }
    }

    @Test fun `every way ends in the new song itself, and music without a beat gets a fade`() {
        val (am, a) = song(120.0); val (bm, b) = song(97.0); val quiet = Pcm(FloatArray(a.size), FloatArray(a.size), rate); val parts = Parts(a, quiet, quiet); val other = Parts(b, quiet, quiet)
        val all = MixPlanner.plans(am, bm, parts = true, taste = MixTaste.CLUB); assertTrue(all.map { it.style }.containsAll(listOf(MixStyle.BRIDGE, MixStyle.DROP, MixStyle.BRAKE, MixStyle.ECHO)), "${all.map { it.style }}")
        for (p in all) { val m = MixRenderer.render(p, a, b, parts, other); for (i in 1..400) assertEquals(b.left[m.toB - i], m.left[m.left.size - i], 1e-5f, "${p.style}"); assertTrue(m.left.all { abs(it) <= 1f && !it.isNaN() }) }
        val p = all.first { it.style == MixStyle.ECHO }
        val m = MixRenderer.render(p, a, b); assertEquals(b.left[m.toB - 1], m.left.last(), 1e-6f); assertEquals(a.left[m.fromA], m.left[0], 1e-6f)
        val (sm, _) = song(120.0, flags = setOf("spoken")); assertEquals(MixStyle.FADE, MixPlanner.plans(sm, bm).first().style)
    }

    @Test fun `no song is left before it was heard, and no line is cut`() {
        val end = 64 * 4 * 0.5; val (am, _) = song(120.0, voice = listOf(Span(20.0, 60.0), Span(100.0, 117.0))); val (bm, _) = song(121.0, voice = listOf(Span(15.9, 50.0)))
        for (p in MixPlanner.plans(am, bm)) if (p.style != MixStyle.FADE) { assertTrue(p.a.barTime(p.exit) >= end * MixPlanner.PLAYED); assertTrue(p.a.barTime(p.exit) >= 116.9, "leaves at ${p.a.barTime(p.exit)}") }
    }

    @Test fun `with the parts known there is one drummer at a time`() {
        val (am, a) = song(120.0); val (bm, b) = song(122.0); val none = Pcm(FloatArray(a.size), FloatArray(a.size), rate)
        fun drums(s: Pcm): Pcm { val d = FloatArray(s.size) { i -> s.left[i] - (0.08 * sin(2 * PI * 220.0 * i / rate)).toFloat() }; return Pcm(d, d.copyOf(), rate) }
        val p = MixPlanner.plans(am, bm, loopAllowed = false, parts = true).first { it.style == MixStyle.BLEND }; val m = MixRenderer.render(p, a, b, Parts(drums(a), none, none), Parts(drums(b), none, none))
        for (g in m.grid.drop(1).dropLast(1)) { val x = (g - 100 until g + 500).maxOf { abs(m.layerA.left[it]) }; val y = (g - 100 until g + 500).maxOf { abs(m.layerB.left[it]) }; assertTrue(minOf(x, y) < 0.2, "two hits at once: $x and $y") }
        for (i in 0 until 400) assertEquals(a.left[m.fromA + i], m.left[i], 1e-3f); for (i in 1..400) assertEquals(b.left[m.toB - i], m.left[m.left.size - i], 1e-5f)
    }

    @Test fun `the bridge glides from one speed to the other`() {
        val (am, a) = song(150.0); val (bm, b) = song(120.0); val quiet = Pcm(FloatArray(a.size), FloatArray(a.size), rate); val zero = Pcm(FloatArray(b.size), FloatArray(b.size), rate)
        val p = MixPlanner.plans(am, bm, parts = true, taste = MixTaste.CLUB).first { it.style == MixStyle.BRIDGE }; val m = MixRenderer.render(p, a, b, Parts(a, quiet, quiet), Parts(b, zero, zero))
        val beat = m.grid.toList().zipWithNext { x, y -> y - x }; assertEquals(0.4 * rate, beat.first().toDouble(), 250.0); assertEquals(0.5 * rate, beat.last().toDouble(), 30.0)
        assertTrue(beat.zipWithNext().all { (x, y) -> y >= x - 2 }, "never back and forth"); assertTrue(p.a.barTime(p.exit) >= am.end - 2.1, "the old song plays to its end"); assertEquals(0, p.entry)
    }

    /** Like [song], but the drums only begin at bar [drop]; before it there is just the chord. */
    private fun dropSong(bpm: Double, drop: Int, bars: Int = 64, note: Double = 220.0): Triple<SongMap, Pcm, Parts> {
        val (m, p) = song(bpm, bars, note = note); val at = Math.round(m.barTime(drop) * rate).toInt(); val x = FloatArray(p.size) { i -> val c = (0.08 * sin(2 * PI * note * i / rate)).toFloat(); if (i < at) c else p.left[i] }; val d = FloatArray(x.size) { i -> x[i] - (0.08 * sin(2 * PI * note * i / rate)).toFloat() }; val none = Pcm(FloatArray(x.size), FloatArray(x.size), rate)
        val rows = m.bars.mapIndexed { i, b -> Bar(b.time, b.beat, if (i < drop) -24.0 else -14.0, if (i < drop) -60.0 else -18.0, b.bass, b.other, b.voice, b.low, b.high, if (i == drop) 1.5 else if (i % 8 == 0) 0.4 else 0.0, 1.0, 1.0, b.chroma) }
        return Triple(SongMap("d", rate, x.size, 0.0, m.end, -14.0, emptyList(), m.beats, 4, rows, emptySet(), false, 0), Pcm(x, x.copyOf(), rate), Parts(Pcm(d, d.copyOf(), rate), none, none))
    }

    @Test fun `a climb lands on the drop, to the sample, smoothly or wildly`() {
        for (taste in listOf(MixTaste.SMOOTH, MixTaste.WILD)) for ((x, y) in listOf(120.0 to 124.0, 128.0 to 100.0, 70.0 to 138.0)) {
            val (am, a, pa) = dropSong(x, 0); val (bm, b, pb) = dropSong(y, 16); val p = MixPlanner.plans(am, bm, parts = true, taste = taste).first(); assertEquals(MixStyle.CLIMB, p.style, "$x to $y"); p.others = p.others.filter { it.entry == p.entry && it.b === p.b }.take(if (x == 120.0) 1 else 0); val c = p.climb!!
            assertEquals(bm.barTime(16), p.b.barTime(c.land), 0.02, "the drop is at bar 16"); val m = MixRenderer.render(p, a, b, pa, pb, taste, tries = 4); val it = "$taste, $x to $y, ${m.recipe!!.shape}"
            // The drop of the new song is heard exactly at the landing, and from there on it is untouched at the end.
            assertEquals(bm.barTime(16) * rate, (m.toB - (m.left.size - m.turns)).toDouble(), 2.0); assertTrue(m.left.all { v -> abs(v) <= 1f && !v.isNaN() }, it)
            for (i in 0 until 40) if (m.fromA + i < a.size) assertEquals(a.l(m.fromA + i), m.left[i], 0.002f + i * 0.001f, "start, $it"); for (i in 1..400) assertEquals(b.left[m.toB - i], m.left[m.left.size - i], 1e-5f, "$i before the end, $it")
            // No click anywhere near the landing: a step far harder than the clicks the two songs are made of.
            val hard = (1 until b.size).maxOf { i -> abs(b.left[i] - b.left[i - 1]) }; assertTrue((m.turns - rate / 2 until m.turns + rate / 50).maxOf { i -> abs(m.left[i] - m.left[i - 1]) } < hard * 1.3f, "click at the landing, $it")
            val v = m.verdict!!; if (taste == MixTaste.WILD) { assertTrue(v.why["climbs"]!! > 0.8, "$it ${v.why}"); assertTrue(v.why["holes"]!! > -0.5, "$it ${v.why}") } else { assertTrue(v.why["together"]!! > 0.5, "$it ${v.why}"); assertTrue(v.why["holes"]!! > -0.8, "$it ${v.why}"); assertEquals(m.turns, m.hush, "no silence before the landing") }
        }
    }

    @Test fun `smooth means smooth`() {
        for ((x, y) in listOf(120.0 to 97.0, 120.0 to 122.0, 150.0 to 120.0)) { val (am, _) = song(x); val (bm, _) = song(y); assertTrue(MixPlanner.plans(am, bm, parts = true).all { it.style in setOf(MixStyle.CLIMB, MixStyle.BLEND, MixStyle.ECHO, MixStyle.FADE) }) }
        // No stunt is ever used, whatever the dice say, nothing floats, and nobody starts or stops on the spot.
        val calm = setOf(Machine.SWEEP, Machine.ECHO, Machine.GHOST, Machine.PAN, Machine.PUMP, Machine.PHASE, Machine.REPEAT)
        for ((x, y) in listOf(120.0 to 124.0, 128.0 to 100.0)) { val q = paths(x, y); assertTrue(q.isNotEmpty()); val dice = Dice(5)
            for (w in q) for (seed in 1..25) { val r = Composer.play(w, Composer.Touch.any(dice), MixTaste.SMOOTH, seed); assertTrue(r.effects.all { it.machine in calm }, "${w.name}: ${r.effects}"); assertEquals(0.0, r.breath); assertTrue(r.extras.isEmpty())
                for (l in listOfNotNull(r.bassA, r.restA, r.voiceA, r.restB, r.voiceB)) for (k in 0 until w.p.bars * 16) assertTrue(l.send(k / 4.0) < 0.3f, "only a little of the room"); for (l in listOf(r.restA, r.restB)) for (k in 0 until w.p.bars * 16) assertTrue(abs(l.amp(k / 4.0 + 0.25) - l.amp(k / 4.0)) < 0.45f, "${w.name}, beat ${k / 4.0}: ${l.loud}") } }
    }

    /** A whole band: [dropSong] with a bass that comes with the drums, and a singer who sings every other two bars. */
    private fun band(bpm: Double, drop: Int): Triple<SongMap, Pcm, Parts> {
        val (m, p, q) = dropSong(bpm, drop); val lines = (0 until 64 step 4).map { Span(m.barTime(it) + 0.1, m.barTime(it + 2) - 0.1) }; val at = (m.barTime(drop) * rate).toInt(); val bass = FloatArray(p.size) { if (it < at) 0f else (0.12 * sin(2 * PI * 110 * it / rate)).toFloat() }; val voice = FloatArray(p.size); for (l in lines) for (i in (l.from * rate).toInt() until (l.to * rate).toInt()) voice[i] = (0.1 * sin(2 * PI * 440 * i / rate)).toFloat()
        val x = FloatArray(p.size) { p.left[it] + bass[it] + voice[it] }; fun both(f: FloatArray) = Pcm(f, f.copyOf(), rate)
        return Triple(SongMap(m.name, rate, m.samples, m.start, m.end, m.lufs, lines, m.beats, 4, m.bars, emptySet(), false, 0), both(x), Parts(q.drums, both(bass), both(voice)))
    }

    private fun paths(x: Double, y: Double, memory: Memory = Memory(), seed: Int = 1, note: Double = 220.0, whole: Boolean = false): List<Path> {
        val (am, a, pa) = if (whole) band(x, 0) else dropSong(x, 0); val (bm, b, pb) = if (whole) band(y, 16) else dropSong(y, 16, note = note); val p = MixPlanner.plans(am, bm, parts = true).first()
        return Composer.paths(listOf(p) + p.others, { m, first, n -> val old = m.name == "d" && m.bars[0].drums > -30; Heard(m, if (old) a else b, if (old) pa else pb, first, n) }, memory, seed)
    }

    @Test fun `it finds its own ways, and every one of them is a mix`() {
        val pairs = listOf(120.0 to 124.0, 110.0 to 104.0); val seen = HashSet<Int>(); for ((x, y) in pairs) for (seed in 1..2) for (q in paths(x, y, seed = seed, whole = true)) { seen += q.states.contentHashCode()
            for (t in 1 until q.states.size) { val s = q.states[t - 1]; val z = q.states[t]; assertEquals(z and 15, z and s and 15, "the old song only goes"); assertEquals(s shr 4, (z shr 4) and (s shr 4), "the new one only comes") }
            assertEquals(15, q.states[0], "it starts with the old song alone"); assertTrue(q.states.count { it and 17 == 0 } <= q.states.size / 3, "the beat may pause, but not for long"); assertTrue(q.states.all { it and 68 != 0 }, "there is always music"); assertTrue(q.audible.count { it and 34 == 34 } <= q.states.size / 8, "one bass at a time")
            assertEquals(1.0, q.ride.pace.last(), 1e-9); assertEquals(0.0, q.ride.tune.first()); assertEquals(1.0, q.ride.tune.last()) }
        assertTrue(seen.size > pairs.size, "more ways than pairs of songs: there is no recipe")
    }

    @Test fun `both songs are in tune with each other while they play together`() {
        fun pitch(x: FloatArray, from: Int, n: Int): Double { var best = 0.0; var hz = 0.0; var f = 190.0; while (f < 250) { var c = 0.0; var s = 0.0; for (i in 0 until n) { val w = 0.5 - 0.5 * kotlin.math.cos(2 * PI * i / n); c += x[from + i] * w * kotlin.math.cos(2 * PI * f * i / rate); s += x[from + i] * w * sin(2 * PI * f * i / rate) }; val e = c * c + s * s; if (e > best) { best = e; hz = f }; f += 0.05 }; return hz }
        // The second song is tuned 40 hundredths of a semitone higher.
        val up = 220.0 * Math.pow(2.0, 0.4 / 12); for ((x, y) in listOf(120.0 to 123.0, 120.0 to 104.0)) { val (am, a, pa) = dropSong(x, 0); val (bm0, b, pb) = dropSong(y, 16, note = up); val bm = SongMap("e", rate, bm0.samples, bm0.start, bm0.end, bm0.lufs, bm0.voice, bm0.beats, 4, bm0.bars, emptySet(), false, 0, 40.0)
            val p = MixPlanner.plans(am, bm, parts = true).first(); val q = Composer.paths(listOf(p), { m, first, n -> if (m.name == "e") Heard(m, b, pb, first, n) else Heard(m, a, pa, first, n) }, Memory(), 1).first(); assertEquals(-0.4, q.ride.key, 1e-6); val s = Stage(q.p, a, b, pa, pb, q.ride)
            for (k in listOf(0.3, 0.5, 0.7)) { val at = s.sample(s.beats * k); val u = pitch(s.a4.rest.l, at, rate / 2); val v = pitch(s.b4.rest.l, at, rate / 2); assertTrue(1200 * abs(kotlin.math.ln(u / v) / kotlin.math.ln(2.0)) < 4, "$x to $y at $k: $u and $v Hz") }
            // The old song begins as itself, and the new one arrives as itself.
            val from = s.fromA; for (i in 0 until 400) if (from + i < a.size) assertEquals(a.l(from + i), s.a4.rest.l[i] + s.a4.drums.l[i], 2e-3f); for (i in 1..2000) assertEquals(s.real.l[s.land - i], s.b4.rest.l[s.land - i] + s.b4.drums.l[s.land - i], 6e-3f, "$x to $y, $i before the landing") }
    }

    @Test fun `another key and another speed, and still the same sound`() {
        val n = rate * 6; val src = Pcm(FloatArray(n) { (0.3 * sin(2 * PI * 330 * it / rate) + 0.2 * sin(2 * PI * 495 * it / rate)).toFloat() }, FloatArray(n) { (0.3 * sin(2 * PI * 330 * it / rate)).toFloat() }, rate); val marks = IntArray(11) { it * 22050 + 5000 }; val to = IntArray(11) { it * 19000 }
        for (back in listOf(false, true)) { val o = Glide.play(src, marks, to, to.last(), 0, to.last(), back, bend = { 2.0 }); val mid = rate; val crossings = (mid until mid + rate * 2).count { o.r[it - 1] < 0 && o.r[it] >= 0 } / 2.0; assertEquals(330 * Math.pow(2.0, 2 / 12.0), crossings, 1.5, "two semitones higher")
            fun power(x: FloatArray, a: Int, z: Int): Double { var e = 0.0; for (i in a until z) e += x[i] * x[i]; return e / (z - a) }
            assertEquals(1.0, power(o.l, mid, mid * 3) / power(src.left, mid, mid * 3), 0.12, "as loud as before") }
        // Nothing to change: the song itself.
        val same = Glide.play(src, marks, IntArray(11) { it * 22050 }, 220500, 0, 220500, false); for (i in 3000 until 200000) assertEquals(src.left[i + 5000], same.l[i], 1e-3f)
        // The ear for keys.
        fun key(vararg x: Int) = DoubleArray(12) { if (it in x) 1.0 / x.size else 0.0 }
        val c = key(0, 4, 7); assertTrue(Heard.clash(c, key(0, 4, 7), 0) < Heard.clash(c, key(1, 5, 8), 0)); assertEquals(Heard.clash(c, c, 0), Heard.clash(c, key(1, 5, 8), -1), 1e-9)
    }

    @Test fun `a hall rings as long as it should`() {
        for ((size, least, most) in listOf(Triple(0.8, 0.9, 2.2), Triple(0.96, 3.0, 8.0))) { val h = Room(rate, size); val n = rate * 10; val e = DoubleArray(n); for (i in 0 until n) { h.feed(if (i == 0) 1f else 0f, 0f); e[i] = (h.outL * h.outL + h.outR * h.outR).toDouble() }; for (i in n - 2 downTo 0) e[i] += e[i + 1]
            fun at(dB: Double): Int { return e.indexOfFirst { it < e[0] * Math.pow(10.0, dB / 10) } }
            val t = (at(-35.0) - at(-5.0)) * 2.0 / rate; assertTrue(t in least..most, "$size rings $t s") }
    }

    @Test fun `the same songs make the same mix`() {
        val (am, a, pa) = dropSong(120.0, 0); val (bm, b, pb) = dropSong(122.0, 16); val p = MixPlanner.plans(am, bm, parts = true).first(); p.others = emptyList(); val m = MixRenderer.render(p, a, b, pa, pb, tries = 3); val again = MixRenderer.render(p, a, b, pa, pb, tries = 3)
        assertArrayEquals(m.left, again.left)
    }

    @Test fun `what was just heard is avoided, unless everything else is clearly worse`() {
        var turned = 0; for ((x, y) in listOf(100.0 to 130.0, 110.0 to 104.0, 120.0 to 128.0)) { val l = paths(x, y, whole = true); val other = l.firstOrNull { it.name != l[0].name } ?: continue; val next = paths(x, y, Memory(shapes = listOf(l[0].name)), whole = true)
            if (other.cost < l[0].cost + 1.5) { assertTrue(next[0].name != l[0].name, "$x to $y: ${l.map { it.name to it.cost }}"); turned++ }; assertTrue(next[0].cost < l[0].cost + 1.7, "variety is never worth a bad mix") }
        assertTrue(turned > 0, "there was something to choose from")
    }

    @Test fun `two songs that don't belong together are not forced`() {
        val (am, a, pa) = dropSong(70.0, 0, 40); val (bm, b, pb) = dropSong(99.0, 16); val p = MixPlanner.plans(am, bm, parts = true).first(); assertEquals(MixStyle.CLIMB, p.style); val m = MixRenderer.render(p, a, b, pa, pb, tries = 2)
        assertTrue(m.plan.style == MixStyle.ECHO || m.plan.style == MixStyle.FADE, "${m.plan.style}"); for (i in 1..400) assertEquals(b.left[m.toB - i], m.left[m.left.size - i], 1e-5f)
    }

    @Test fun `the same trick doesn't come twice in a row`() {
        val (am, _) = song(120.0); val (bm, _) = song(97.0); val moves = { l: List<MixStyle> -> MixPlanner.plans(am, bm, parts = true, lately = l, taste = MixTaste.CLUB).first { it.style != MixStyle.CLIMB }.style }; val first = moves(emptyList())
        assertTrue(moves(listOf(first, first)) != first)
    }
}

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
            val (am, a, pa) = dropSong(x, 0); val (bm, b, pb) = dropSong(y, 16); val p = MixPlanner.plans(am, bm, parts = true, taste = taste).first(); assertEquals(MixStyle.CLIMB, p.style, "$x to $y"); p.others = p.others.take(if (x == 120.0) 1 else 0); val c = p.climb!!
            assertEquals(bm.barTime(16), p.b.barTime(c.land), 0.02, "the drop is at bar 16"); val m = MixRenderer.render(p, a, b, pa, pb, taste, tries = 4); val it = "$taste, $x to $y, ${m.recipe!!.shape}"
            // The drop of the new song is heard exactly at the landing, and from there on it is untouched at the end.
            assertEquals(bm.barTime(16) * rate, (m.toB - (m.left.size - m.turns)).toDouble(), 2.0); assertTrue(m.left.all { v -> abs(v) <= 1f && !v.isNaN() }, it)
            for (i in 0 until 40) if (m.fromA + i < a.size) assertEquals(a.l(m.fromA + i), m.left[i], 0.002f + i * 0.001f, "start, $it"); for (i in 1..400) assertEquals(b.left[m.toB - i], m.left[m.left.size - i], 1e-5f, "$i before the end, $it")
            // No click anywhere near the landing: a step far harder than the clicks the two songs are made of.
            val hard = (1 until b.size).maxOf { i -> abs(b.left[i] - b.left[i - 1]) }; assertTrue((m.turns - rate / 2 until m.turns + rate / 50).maxOf { i -> abs(m.left[i] - m.left[i - 1]) } < hard * 1.3f, "click at the landing, $it")
            val v = m.verdict!!; if (taste == MixTaste.WILD) { assertTrue(v.why["climbs"]!! > 0.8, "$it ${v.why}"); assertTrue(v.why["holes"]!! > -0.5, "$it ${v.why}") } else { assertTrue(v.why["rises"]!! > 0.4, "$it ${v.why}"); assertEquals(m.turns, m.hush, "no silence before the landing") }
        }
    }

    @Test fun `smooth means smooth`() {
        for ((x, y) in listOf(120.0 to 97.0, 120.0 to 122.0, 150.0 to 120.0)) { val (am, _) = song(x); val (bm, _) = song(y); assertTrue(MixPlanner.plans(am, bm, parts = true).all { it.style in setOf(MixStyle.CLIMB, MixStyle.BLEND, MixStyle.ECHO, MixStyle.FADE) }) }
        // No stunt is ever used, whatever the dice say, and nothing starts or stops within less than two beats.
        val stunts = setOf(Machine.ROLL, Machine.SNARES, Machine.GATE, Machine.SYNTH, Machine.BOOM, Machine.CRASH, Machine.FALL, Machine.STOP, Machine.SPIN, Machine.BACK, Machine.CRUSH, Machine.RING, Machine.TALK, Machine.WIND, Machine.STAB)
        for ((x, y) in listOf(120.0 to 124.0, 128.0 to 100.0)) { val (am, a, pa) = dropSong(x, 0); val (bm, b, pb) = dropSong(y, 16); val p = MixPlanner.plans(am, bm, parts = true).first(); val s = Stage(p, a, b, pa, pb, true); val f = Director.Facts(s); assertEquals(y == 100.0, s.hidden, "only far speeds need to be hidden")
            for (shape in Flow.SHAPES.filter { Flow.fits(it, f, s.hidden) }) for (seed in 1..25) { val r = Flow.idea(shape, f, MixTaste.SMOOTH, Memory(), Dice(seed), seed, s.hidden); assertTrue(r.effects.none { it.machine in stunts }, "$shape: ${r.effects}"); assertEquals(0.0, r.breath); assertTrue(r.extras.all { it.to - it.from >= 2 })
                for (l in listOfNotNull(r.drumsA, r.bassA, r.restA, r.voiceA, r.drumsB, r.bassB, r.restB, r.voiceB, r.padA, r.padB)) for (k in 0 until s.beats * 4) assertTrue(abs(l.amp(k / 4.0 + 0.25) - l.amp(k / 4.0)) < 0.25f, "$shape, beat ${k / 4.0}: ${l.loud}") } }
    }

    @Test fun `a hall rings as long as it should, and a pad has no beat left`() {
        for ((size, least, most) in listOf(Triple(0.8, 0.9, 2.2), Triple(0.96, 3.0, 8.0))) { val h = Room(rate, size); val n = rate * 10; val e = DoubleArray(n); for (i in 0 until n) { h.feed(if (i == 0) 1f else 0f, 0f); e[i] = (h.outL * h.outL + h.outR * h.outR).toDouble() }; for (i in n - 2 downTo 0) e[i] += e[i + 1]
            fun at(dB: Double): Int { return e.indexOfFirst { it < e[0] * Math.pow(10.0, dB / 10) } }
            val t = (at(-35.0) - at(-5.0)) * 2.0 / rate; assertTrue(t in least..most, "$size rings $t s") }
        val (_, s) = song(120.0, 8); val b = Pad.of(Bus(s.left, s.right), 0, rate * 8, rate * 12, 5.0, rate, 1); val w = rate / 10; val l = (20 until 100).map { k -> var v = 1e-9; for (i in k * w until (k + 1) * w) v += b.l[i] * b.l[i]; 10 * kotlin.math.log10(v / w) }; assertTrue(l.zipWithNext().maxOf { (x, y) -> abs(x - y) } < 10.0, "a pad doesn't jump: ${l.zipWithNext().maxOf { (x, y) -> abs(x - y) }}")
    }

    @Test fun `the same songs make the same mix, and the next change is another idea`() {
        val (am, a, pa) = dropSong(120.0, 0); val (bm, b, pb) = dropSong(122.0, 16); val p = MixPlanner.plans(am, bm, parts = true).first(); val m = MixRenderer.render(p, a, b, pa, pb, tries = 3); val again = MixRenderer.render(p, a, b, pa, pb, tries = 3)
        assertArrayEquals(m.left, again.left); val next = MixRenderer.render(p, a, b, pa, pb, memory = Memory().plus(m.recipe!!), tries = 3)
        assertTrue(next.recipe!!.shape != m.recipe!!.shape, m.recipe!!.shape)
    }

    @Test fun `the same trick doesn't come twice in a row`() {
        val (am, _) = song(120.0); val (bm, _) = song(97.0); val moves = { l: List<MixStyle> -> MixPlanner.plans(am, bm, parts = true, lately = l, taste = MixTaste.CLUB).first { it.style != MixStyle.CLIMB }.style }; val first = moves(emptyList())
        assertTrue(moves(listOf(first, first)) != first)
    }
}

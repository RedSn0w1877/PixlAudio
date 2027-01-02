package com.theveloper.pixelplay.automix

import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** For listening on a PC: `Workbench <folder with songs/ and records/> <out folder> <a>,<b> ...`. 16-bit stereo WAV in and out. */
object Workbench {
    fun read(f: File): Pcm = RandomAccessFile(f, "r").use { r ->
        val b = ByteArray(r.length().toInt()); r.readFully(b); val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); var i = 12
        while (String(b, i, 4) != "data") i += 8 + bb.getInt(i + 4)
        val n = minOf(bb.getInt(i + 4), b.size - i - 8) / 4; val o = i + 8
        Pcm(FloatArray(n) { bb.getShort(o + it * 4) / 32768f }, FloatArray(n) { bb.getShort(o + it * 4 + 2) / 32768f }, 44100)
    }

    fun write(f: File, l: FloatArray, r: FloatArray) {
        val bb = ByteBuffer.allocate(44 + l.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()).putInt(36 + l.size * 4).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(44100).putInt(176400).putShort(4).putShort(16).put("data".toByteArray()).putInt(l.size * 4)
        for (i in l.indices) { bb.putShort((l[i].coerceIn(-1f, 1f) * 32767).toInt().toShort()); bb.putShort((r[i].coerceIn(-1f, 1f) * 32767).toInt().toShort()) }
        DataOutputStream(f.outputStream().buffered()).use { it.write(bb.array()) }
    }

    /** The separated parts next to a song: a NumPy file of drums, bass, other, voice as 16-bit stereo. */
    fun parts(f: File, gain: Float): Parts? {
        if (!f.exists()) return null
        val ch = RandomAccessFile(f, "r").channel; val head = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN); ch.read(head, 0); val o = 10L + head.getShort(8); val n = ((ch.size() - o) / 16).toInt()
        fun part(k: Int): Pcm { val bb = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN); ch.read(bb, o + k.toLong() * n * 4); return Pcm(FloatArray(n) { bb.getShort(it * 4) / 32767f * gain }, FloatArray(n) { bb.getShort(it * 4 + 2) / 32767f * gain }, 44100) }
        return Parts(part(0), part(1), part(3)).also { ch.close() }
    }

    private fun gain(m: SongMap) = 10.0.pow((-14.0 - m.lufs).coerceAtMost(3.0) / 20).toFloat()

    /** Both songs equally loud, as the app plays them. */
    fun levelled(p: Pcm, m: SongMap): Pcm { val g = gain(m); return Pcm(FloatArray(p.size) { p.left[it] * g }, FloatArray(p.size) { p.right[it] * g }, p.rate) }

    private class Song(val map: SongMap, val pcm: Pcm, val parts: Parts?)
    private fun song(home: File, n: String, whole: Boolean): Song { val m = SongMap.parse(File(home, "records/$n.json").readText())!!; return Song(m, levelled(read(File(home, "songs/$n.wav").takeIf { it.exists() } ?: File(home, "clips/$n.wav")), m), if (whole) null else parts(File(home, "stems/$n.npy"), gain(m))) }

    /** `order n=8 a b c ...`: which songs follow each other best. */
    private fun order(home: File, names: List<String>, n: Int, first: String?) {
        val maps = names.associateWith { SongMap.parse(File(home, "records/$it.json").readText())!! }; val fit = names.parallelStream().flatMap { x -> names.stream().filter { it != x }.map { y -> (x to y) to (MixPlanner.plans(maps[x]!!, maps[y]!!, parts = true).firstOrNull { it.style == MixStyle.CLIMB }?.let { it.score + (if (it.climb!!.friends) 0.8 else -0.6) } ?: -9.0) } }.toList().toMap()
        var beams = names.filter { first == null || it == first }.map { listOf(it) to 0.0 }; repeat(n - 1) { beams = beams.flatMap { (l, v) -> names.filter { it !in l }.map { (l + it) to v + min(6.0, fit[l.last() to it]!!) } }.sortedByDescending { it.second }.take(400) }
        for ((l, v) in beams.take(5)) println("${"%.2f".format(v)} " + l.joinToString(" ") + "   " + l.zipWithNext().joinToString(" ") { "%.1f".format(fit[it]!!) })
    }

    private fun q(s: String) = "\"" + s.replace("\"", "'") + "\""

    /** `set a b c ...`: one long mix, and a score of everything that happens in it. */
    private fun set(home: File, out: File, names: List<String>, taste: MixTaste, tries: Int, hold: Double, ends: Map<String, Double>) {
        val l = ArrayList<FloatArray>(); val r = ArrayList<FloatArray>(); var total = 0; fun add(p: Pcm, a: Int, z: Int) { l += FloatArray(z - a) { p.l(a + it) }; r += FloatArray(z - a) { p.r(a + it) }; total += z - a }
        var memory = Memory(); val json = ArrayList<String>(); val songs = ArrayList<String>(); var x = song(home, names[0], false); var from = ((ends[names[0]] ?: 0.0) * 44100).toInt()
        for (i in 1 until names.size) {
            val y = song(home, names[i], false); val plans = MixPlanner.plans(x.map, y.map, parts = true, taste = taste, earliest = from / 44100.0 + hold); val p0 = plans.firstOrNull { it.style == MixStyle.CLIMB }; if (p0 == null) { println("no climb ${names[i - 1]} -> ${names[i]}"); return }
            val m = MixRenderer.render(p0, x.pcm, y.pcm, x.parts, y.parts, taste, memory, tries, (names[i - 1] + names[i]).hashCode()); val p = m.plan; val u = m.recipe!!; memory = memory.plus(u); add(x.pcm, from, m.fromA); val t0 = total / 44100.0; l += m.left; r += m.right; total += m.left.size; val grid = m.grid
            fun at(b: Double): Double { val k = b.toInt().coerceIn(0, grid.size - 2); return t0 + (grid[k] + (b - k) * (grid[k + 1] - grid[k])) / 44100 }
            fun lane(who: String, e: Lane) = "{\"who\":${q(who)},\"dB\":[${(0 until (grid.size - 1) * 2).joinToString(",") { "%.1f".format(java.util.Locale.US, 20 * kotlin.math.log10(e.amp(it / 2.0 + 0.01) + 1e-3)) }}],\"fx\":[${e.slots.joinToString(",") { s -> "[${q(s.effect.name)},${at(s.from)},${at(s.to)},${q(s.effect.job.name)}]" }}]}"
            val extra = (u.extras + u.callSlots).joinToString(",") { s -> val len = if (s.effect.machine in listOf(Machine.WIND, Machine.SYNTH, Machine.SUCK)) s.effect.p[0] else 99.0; "[${q(s.effect.name)},${at(max(s.from, s.to - len))},${at(s.to)},${q(s.effect.job.name)}]" }
            json += "{\"a\":${q(names[i - 1])},\"b\":${q(names[i])},\"shape\":${q(u.shape)},\"start\":$t0,\"hush\":${t0 + m.hush / 44100.0},\"land\":${t0 + m.turns / 44100.0},\"bars\":${p.bars},\"bar\":${p.climb!!.land},\"score\":${m.verdict!!.score},\"hall\":${u.hall},\"flow\":${u.flow},\"key\":${u.key},\"story\":[${u.story.joinToString(",") { (k, t) -> "[${at(k)},${q(t)}]" }}],\"calls\":[${u.calls.joinToString(",") { at(it.first).toString() }}],\"grid\":[${(0..p.bars).joinToString(",") { at(it * 4.0).toString() }}],\"extra\":[$extra],\"lanes\":[${listOf("old drums" to u.drumsA, "old bass" to u.bassA, "old melody" to u.restA, "old voice" to u.voiceA, "new drums" to u.drumsB, "new bass" to u.bassB, "new melody" to u.restB, "new voice" to u.voiceB).filter { it.second != null }.joinToString(",") { lane(it.first, it.second!!) }}]}"
            println("${names[i - 1]} -> ${names[i]}: ${u.shape}, ${p.bars} bars${if (p.dry) ", strangers" else ""}, loop ${p.climb!!.loop} after ${p.climb!!.own}, at ${"%.1f".format(t0)} lands ${"%.1f".format(t0 + m.turns / 44100.0)} on bar ${p.climb!!.land}, ${"%.0f".format(60 / p.a.beatLength(p.climb!!.from - 1, p.climb!!.from))} to ${"%.0f".format(60 / p.b.beatLength(p.climb!!.land, p.climb!!.land + 1))}, ear ${"%.2f".format(m.verdict!!.score)}, limiter ${"%.1f".format(m.held)}: ${u.effects.joinToString("; ")}")
            songs += "{\"n\":${q(names[i])},\"t\":${t0 + m.turns / 44100.0}}"; x = y; from = m.toB
        }
        add(x.pcm, from, min(x.pcm.size, from + 14 * 44100)); val bl = FloatArray(total); val br = FloatArray(total); var o = 0; for (i in l.indices) { l[i].copyInto(bl, o); r[i].copyInto(br, o); o += l[i].size }
        for (i in 0 until 88200) { val g = i / 88200f; bl[total - 1 - i] *= g; br[total - 1 - i] *= g; if (i < 22050) { bl[i] *= i / 22050f; br[i] *= i / 22050f } }
        write(File(out, "set.wav"), bl, br); File(out, "set.json").writeText("{\"first\":${q(names[0])},\"length\":${total / 44100.0},\"songs\":[${songs.joinToString(",")}],\"mixes\":[${json.joinToString(",")}]}")
    }

    /** `think a,b`: what the composer comes up with, without a sound. One line per instrument: old, new, both. */
    private fun think(home: File, pair: String, seed: Int, into: File? = null) {
        val (x, y) = pair.split(",").map { song(home, it, false) }; val t0 = System.nanoTime(); val p = MixPlanner.plans(x.map, y.map, parts = true).firstOrNull { it.style == MixStyle.CLIMB } ?: return println("$pair: no climb"); val out = StringBuilder()
        val q = Composer.paths(listOf(p) + p.others, { m, f, n -> val s = if (m.name == x.map.name) x else y; Heard(m, s.pcm, s.parts!!, f, n) }, Memory(), seed)
        out.append("\n$pair: ${1 + p.others.size} places to meet, ${(System.nanoTime() - t0) / 1000000} ms\n")
        for (w in q) { val c = w.p.climb!!; out.append("  ${w.name}: cost %.2f, key %+.2f, speed %+.1f %%, %d bars from %d loop %d own %d, lands %d lead %d\n".format(w.cost, w.ride.key, -100 * w.table.gap, w.p.bars, c.from, c.loop, c.own, c.land, c.lead)); for ((l, n) in listOf("drums", "bass", "melody", "voice").withIndex()) out.append("    %-7s".format(n) + w.audible.joinToString("") { s -> val a = s shr l and 1 == 1; val b = s shr (4 + l) and 1 == 1; if (a && b) "X" else if (a) "-" else if (b) "=" else "." } + "\n") }
        // `stems`: what rings and sings in both songs, laid out in time and in tune, each on its own. For checks by something that isn't this program.
        if (into != null) { val w = q.first(); val s = Stage(w.p, x.pcm, y.pcm, x.parts!!, y.parts!!, w.ride); for ((n, l) in listOf("old" to s.a4, "new" to s.b4)) { val b = Bus(s.land); b.add(l.rest, 1f, 0, s.land); b.add(l.bass, 1f, 0, s.land); b.add(l.voice, 1f, 0, s.land); write(File(into, "${x.map.name}-${y.map.name}.$n.wav"), b.l, b.r) } }
        synchronized(this) { print(out) }
    }

    /** `match a,b`: in which keys two songs would go together. */
    private fun match(home: File, pair: String) {
        val (x, y) = pair.split(",").map { song(home, it, false) }; fun all(s: Song) = Heard(s.map, s.pcm, s.parts!!, 0, s.map.beats.size)
        val a = all(x); val b = all(y)
        val row = (-5..6).map { by -> var v = 0.0; var w = 0.0; for (i in 0 until a.count step 2) for (j in 0 until b.count step 2) for ((p, q) in listOf(MELODY to MELODY, MELODY to BASS, BASS to MELODY)) { val g = kotlin.math.sqrt(a.loud[p][i] * b.loud[q][j]); v += g * Heard.clash(a.notes[p][i], b.notes[q][j], by); w += g }; by to v / w }
        println("$pair: " + row.joinToString(" ") { "%+d %.3f".format(it.first, it.second) } + "  best ${row.minBy { it.second }.first}, tuned ${"%.0f".format(x.map.tuning - y.map.tuning)} cents apart, groove ${"%.2f".format(Heard.groove(a, x.map.bars[2].beat, b, y.map.bars[2].beat, 16))}")
    }

    /** `style=CLIMB taste=WILD skip=30 tries=12 whole` may come anywhere. Every pair is `old,new`. */
    @JvmStatic fun main(args: Array<String>) {
        fun opt(k: String) = args.firstOrNull { it.startsWith("$k=") }?.drop(k.length + 1)
        val home = File(args[0]); val out = File(args[1]).apply { mkdirs() }; val around = (opt("around")?.toDouble() ?: 14.0) * 44100; val taste = MixTaste.valueOf(opt("taste") ?: "SMOOTH"); val tries = opt("tries")?.toInt() ?: 12; val rest = args.drop(2).filter { "=" !in it && "," !in it && it !in setOf("order", "set", "ideas", "whole", "ways", "match", "think", "stems") }
        if ("think" in args) { val l = args.drop(2).filter { "," in it }; l.parallelStream().forEach { think(home, it, opt("seed")?.toInt() ?: 1, if ("stems" in args) out else null) }; return }
        if ("match" in args) return args.drop(2).filter { "," in it }.forEach { match(home, it) }
        if ("order" in args) return order(home, rest, opt("n")?.toInt() ?: 8, opt("first")); if ("set" in args) return set(home, out, rest, taste, tries, opt("hold")?.toDouble() ?: 5.0, rest.associateWith { opt("at_$it")?.toDouble() ?: 0.0 })
        val whole = "whole" in args; val lately = ArrayList<MixStyle>(); var memory = Memory()
        if ("ways" in args) Composer.said = { println("      $it") }
        if ("ideas" in args) Director.said = { r, v -> println("      ${"%.2f".format(v.score)} ${r.shape}: " + v.why.entries.filter { kotlin.math.abs(it.value) > 0.05 }.joinToString { "${it.key} ${"%.1f".format(it.value)}" } + " | " + v.curve.joinToString(" ")) }
        for (pair in args.drop(2).filter { "," in it }) {
            val (an, bn) = pair.split(","); val x = song(home, an, whole); val y = song(home, bn, whole); val am = x.map; val bm = y.map; val a = x.pcm; val b = y.pcm; val t0 = System.nanoTime()
            val plans = MixPlanner.plans(am, bm, parts = x.parts != null && y.parts != null, skip = opt("skip")?.toDouble() ?: MixPlanner.MOST_SKIPPED_S, taste = taste, lately = lately); val t1 = System.nanoTime()
            val p0 = opt("style")?.let { w -> plans.firstOrNull { it.style.name == w } } ?: plans.first(); val m = MixRenderer.render(p0, a, b, x.parts, y.parts, taste, memory, tries, opt("seed")?.toInt() ?: (an + bn).hashCode()); val p = m.plan; val t2 = System.nanoTime(); lately.add(0, p.style); m.recipe?.let { memory = memory.plus(it) }
            val pre = minOf(around.toInt(), m.fromA - (if (p.climb?.loop ?: 0 > 0) 0 else 0)); val post = minOf(around.toInt(), b.size - m.toB); val n = pre + m.left.size + post
            val l = FloatArray(n) { i -> when { i < pre -> a.l(m.fromA - pre + i); i < pre + m.left.size -> m.left[i - pre]; else -> b.l(m.toB + i - pre - m.left.size) } }
            val r = FloatArray(n) { i -> when { i < pre -> a.r(m.fromA - pre + i); i < pre + m.left.size -> m.right[i - pre]; else -> b.r(m.toB + i - pre - m.left.size) } }
            write(File(out, "$an-to-$bn.wav"), l, r); val c = p.climb
            println("$an -> $bn: ${p.style}${if (p.dry) " (strangers)" else ""} ${p.bars} bars, old gone at ${"%.1f".format((p.a.barTime(p.exit)))} of ${"%.1f".format(am.end)} s, " + (if (c != null) "from bar ${c.from} loop ${c.loop}, lands on bar ${c.land} (${"%.1f".format(p.b.barTime(c.land))} s) with ${c.lead} of its own, speed ${"%.0f".format(60 / p.a.beatLength(c.from - 1, c.from))} to ${"%.0f".format(60 / p.b.beatLength(c.land, c.land + 1))}" else "new from ${"%.1f".format(p.b.barTime(p.entry))}") +
                ", score ${"%.2f".format(p.score)}, limiter ${"%.1f".format(m.held)} dB, plan ${(t1 - t0) / 1000000} ms, sound ${(t2 - t1) / 1000000} ms, climb ${"%.2f".format(pre / 44100.0)} hush ${"%.2f".format((pre + m.hush) / 44100.0)} lands ${"%.2f".format((pre + m.turns) / 44100.0)} s")
            println("   plan: " + p.why.entries.joinToString { "${it.key} ${"%.2f".format(it.value)}" } + (c?.let { " | moment: " + it.moment.why.entries.joinToString { e -> "${e.key} ${"%.2f".format(e.value)}" } } ?: ""))
            m.recipe?.let { q -> println("   ${q.shape}, breath ${q.breath}, note ${q.seed}: " + q.effects.joinToString("; ")); println("   ear ${"%.2f".format(m.verdict!!.score)}: " + m.verdict!!.why.entries.joinToString { "${it.key} ${"%.2f".format(it.value)}" }) }
            println("   tries: " + plans.take(6).joinToString { "${it.style}${it.bars}@${it.exit}>${it.entry} ${"%.2f".format(it.score)}" })
        }
    }
}

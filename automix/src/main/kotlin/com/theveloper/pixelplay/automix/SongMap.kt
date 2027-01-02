package com.theveloper.pixelplay.automix

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** From [from] to [to], in seconds. */
class Span(val from: Double, val to: Double)

/**
 * One bar of a song. Levels are in dB. [fresh] says how much a new part of the song begins here (0 to about 2),
 * [err] how far the drums stray from the beat around here (ms), [sure] how certain the "one" is (0 to 1).
 */
class Bar(
    val time: Double,
    val beat: Int,
    val lufs: Double,
    val drums: Double,
    val bass: Double,
    val other: Double,
    val voice: Double,
    val low: Double,
    val high: Double,
    val fresh: Double,
    val err: Double,
    val sure: Double,
    val chroma: DoubleArray,
    /** Whether the instruments were heard one by one here. On the phone only the beginning and the end of a song are taken apart. */
    val known: Boolean = true,
)

/** What AutoMix knows about a song: made once by listening to it (cloud or phone), then only read. */
class SongMap(
    val name: String,
    val rate: Int,
    val samples: Int,
    /** First and last moment there is anything to hear, in seconds. */
    val start: Double,
    val end: Double,
    val lufs: Double,
    /** When somebody sings or speaks. */
    val voice: List<Span>,
    /** Every beat in seconds, from the first to the last moment of the file. Empty: no beat. */
    val beats: DoubleArray,
    val meter: Int,
    val bars: List<Bar>,
    val flags: Set<String>,
    val fadesOut: Boolean,
    /** Which of eight bars a phrase begins on; -1 when nobody knows. */
    val phrase: Int = -1,
    /** How far the whole song is from the usual tuning, in hundredths of a semitone. */
    val tuning: Double = 0.0,
) {
    val duration: Double get() = samples.toDouble() / rate
    val hasBeat: Boolean get() = bars.size >= 8

    /** Every bar from [from] until [to] was taken apart. */
    fun known(from: Int, to: Int): Boolean = (max(0, from) until min(to, bars.size)).all { bars[it].known }

    /** When bar [i] starts; one past the last is its end. */
    fun barTime(i: Int): Double = when {
        i < 0 -> beatTime(bars[0].beat + meter * i)
        i < bars.size -> bars[i].time
        else -> beatTime(bars.last().beat + meter * (i - bars.size + 1))
    }

    fun beatTime(i: Int): Double = when {
        i < 0 -> beats[0] + i * (beats[1] - beats[0])
        i < beats.size -> beats[i]
        else -> beats.last() + (i - beats.size + 1) * (beats.last() - beats[beats.size - 2])
    }

    fun beatOfBar(i: Int): Int = if (i < bars.size) bars[i].beat else bars.last().beat + meter * (i - bars.size + 1)

    /** Whether bars [from] until [to] are whole bars, one after the other (no skipped or extra beats). */
    fun evenBars(from: Int, to: Int): Boolean = from >= 0 && (from until to).all { beatOfBar(it + 1) - beatOfBar(it) == meter }

    /** The length of a beat around bars [from] until [to], in seconds. */
    fun beatLength(from: Int, to: Int): Double {
        val a = beatOfBar(from.coerceAtLeast(0)); val b = beatOfBar(to)
        val d = (a until b).map { beatTime(it + 1) - beatTime(it) }.sorted()
        return d[d.size / 2]
    }

    fun sung(from: Double, to: Double): Double = voice.sumOf { (minOf(it.to, to) - maxOf(it.from, from)).coerceAtLeast(0.0) }

    /** The usual loud level of this song. */
    val full: Double by lazy { bars.map { it.lufs }.sorted().let { if (it.isEmpty()) lufs else it[(it.size * 17) / 20] } }

    /** The same song counted twice as fast, so that 70 and 140 beats a minute can meet. */
    fun doubled(): SongMap {
        val b = DoubleArray(beats.size * 2) { i -> if (i % 2 == 0) beats[i / 2] else (beatTime(i / 2) + beatTime(i / 2 + 1)) / 2 }
        val out = ArrayList<Bar>(bars.size * 2)
        for (r in bars) for (half in 0..1) {
            val at = r.beat * 2 + half * meter
            out += Bar(
                if (at < b.size) b[at] else r.time + half * (beatTime(r.beat + meter) - r.time) / 2, at, r.lufs, r.drums, r.bass, r.other,
                r.voice, r.low, r.high, if (half == 0) r.fresh else 0.0, r.err, r.sure, r.chroma, r.known,
            )
        }
        return SongMap(name, rate, samples, start, end, lufs, voice, b, meter, out, flags, fadesOut, tuning = tuning)
    }

    /** The record this was made from, or one like it: [parse] reads it again. */
    fun json(): String {
        fun n(v: Double, d: Int) = if (v.isNaN()) "-99" else String.format(Locale.US, "%.${d}f", v)
        fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").filter { it >= ' ' } + "\""
        return "{\"v\":1,\"name\":${q(name)},\"rate\":$rate,\"samples\":$samples,\"start\":${n(start, 2)},\"end\":${n(end, 2)},\"lufs\":${n(lufs, 2)},\"tuning\":${n(tuning, 1)},\"meter\":$meter,\"phrase8\":$phrase,\"fade\":$fadesOut,\"clip\":${"clip" in flags},\"flags\":[${flags.filter { it != "clip" }.joinToString(",") { q(it) }}]," +
            "\"vocals\":[${voice.joinToString(",") { "[${n(it.from, 2)},${n(it.to, 2)}]" }}],\"beats\":[${beats.joinToString(",") { n(it, 4) }}],\"down\":[${bars.joinToString(",") { "${it.beat}" }}]," +
            "\"bars\":[${bars.joinToString(",") { b -> "{\"err\":${n(b.err, 1)},\"sure\":${n(b.sure, 2)},\"lufs\":${n(b.lufs, 1)},\"d\":${n(b.drums, 1)},\"b\":${n(b.bass, 1)},\"o\":${n(b.other, 1)},\"v\":${n(b.voice, 1)},\"low\":${n(b.low, 1)},\"hi\":${n(b.high, 1)},\"new\":${n(b.fresh, 2)},\"known\":${b.known},\"chroma\":[${b.chroma.joinToString(",") { n(it, 3) }}]}" }}]}"
    }

    companion object {
        /** Reads the record the analysis writes. Null when it is not one this version understands. */
        fun parse(json: String): SongMap? {
            val o = Json(json).value() as? Map<*, *> ?: return null
            if (o.num("v") != 1.0) return null
            val beats = (o["beats"] as? List<*>)?.let { l -> DoubleArray(l.size) { l[it] as Double } } ?: DoubleArray(0)
            val down = (o["down"] as? List<*>).orEmpty().map { (it as Double).toInt() }
            val rows = (o["bars"] as? List<*>).orEmpty()
            val bars = rows.mapIndexed { i, r ->
                val m = r as Map<*, *>; val c = m["chroma"] as List<*>
                Bar(
                    beats[down[i]], down[i], m.num("lufs"), m.num("d"), m.num("b"), m.num("o"), m.num("v"), m.num("low"), m.num("hi"),
                    m.num("new"), m.num("err"), m.num("sure"), DoubleArray(12) { c[it] as Double }, m["known"] != false,
                )
            }
            val voice = (o["vocals"] as? List<*>).orEmpty().map { val s = it as List<*>; Span(s[0] as Double, s[1] as Double) }
            return SongMap(
                o["name"] as? String ?: "", o.num("rate").toInt(), o.num("samples").toInt(), o.num("start"), o.num("end"), o.num("lufs"), voice, beats,
                (o["meter"] as? Double ?: 4.0).toInt(), bars, (o["flags"] as? List<*>).orEmpty().map { it.toString() }.toSet() + (if (o["clip"] == true) setOf("clip") else emptySet()), o["fade"] == true,
                (o["phrase8"] as? Double)?.toInt() ?: -1, o.num("tuning"),
            )
        }

        private fun Map<*, *>.num(k: String): Double = this[k] as? Double ?: 0.0
    }
}

/** Just enough JSON to read a record. */
internal class Json(private val s: String) {
    private var i = 0

    fun value(): Any? {
        skip()
        return when (val c = s[i]) {
            '{' -> { i++; val m = LinkedHashMap<String, Any?>(); skip(); if (s[i] == '}') { i++; return m }
                while (true) { skip(); val k = text(); skip(); i++; m[k] = value(); skip(); if (s[i++] == '}') return m } ; @Suppress("UNREACHABLE_CODE") m }
            '[' -> { i++; val l = ArrayList<Any?>(); skip(); if (s[i] == ']') { i++; return l }
                while (true) { l += value(); skip(); if (s[i++] == ']') return l } ; @Suppress("UNREACHABLE_CODE") l }
            '"' -> text()
            't' -> { i += 4; true }
            'f' -> { i += 5; false }
            'n' -> { i += 4; null }
            else -> { val a = i; while (i < s.length && s[i] in "+-.0123456789eE") i++; require(i > a) { "unexpected $c" }; s.substring(a, i).toDouble() }
        }
    }

    private fun skip() { while (s[i].isWhitespace()) i++ }

    private fun text(): String {
        val b = StringBuilder(); i++
        while (s[i] != '"') {
            if (s[i] == '\\') { i++; when (s[i]) { 'n' -> b.append('\n'); 't' -> b.append('\t'); 'u' -> { b.append(s.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 }; else -> b.append(s[i]) } } else b.append(s[i])
            i++
        }
        i++; return b.toString()
    }
}

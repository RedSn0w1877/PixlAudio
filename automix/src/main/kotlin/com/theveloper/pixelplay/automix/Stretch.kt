package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A piece of a song, stereo. Element 0 is sample [at] of the song; outside the piece there is silence. */
open class Pcm(val left: FloatArray, val right: FloatArray, val rate: Int, val at: Int = 0) {
    open val size: Int get() = left.size
    open fun l(i: Int): Float { val k = i - at; return if (k in left.indices) left[k] else 0f }
    open fun r(i: Int): Float { val k = i - at; return if (k in right.indices) right[k] else 0f }
}

/** The same in half the memory: left and right in turns, 16 bits each, as loud as [gain] says. */
class Packed(private val both: ShortArray, rate: Int, at: Int = 0, private val gain: Float = 1f / 32768) : Pcm(NOTHING, NOTHING, rate, at) {
    override val size: Int get() = both.size / 2
    override fun l(i: Int): Float { val k = (i - at) * 2; return if (k >= 0 && k < both.size) both[k] * gain else 0f }
    override fun r(i: Int): Float { val k = (i - at) * 2 + 1; return if (k >= 1 && k < both.size) both[k] * gain else 0f }
    private companion object { val NOTHING = FloatArray(0) }
}

/**
 * Makes music a little slower or faster without changing its pitch: about once a beat a few milliseconds are played twice or
 * left out, in the quiet between two hits, at a place where the sound repeats itself anyway. Between those places every
 * sample stays as it was, and where nothing has to change nothing does.
 */
object Stretch {
    private const val WINDOW = 1280
    private const val STEP = 4
    private const val WANDER = 264
    private const val PATIENCE = 120

    /** One small jump: at the song's sample [at], go on [by] samples earlier (or later, when negative). */
    class Jump(val at: Int, val by: Int)

    /** The jumps that make [src]'s sample `marks[k]` heard at `to[k]`. Found on the whole mix, so all parts of a song jump together. */
    fun jumps(src: Pcm, marks: IntArray, to: IntArray): List<Jump> {
        val out = ArrayList<Jump>()
        var shift = to[0] - marks[0]; var free = marks[0] + 8; var look: Look? = null
        for (k in 0 until marks.size - 1) {
            val len = marks[k + 1] - marks[k]; var left = (to[k + 1] - marks[k + 1]) - shift
            if (abs(left) < PATIENCE || len < WINDOW * 3) continue
            val l = look ?: Look(src, marks.first() - WANDER * 2 - WINDOW, marks.last() + WINDOW * 2 + WANDER * 2).also { look = it }
            val cuts = min(ceil(abs(left) / 1000.0).toInt(), max(1, len / (WINDOW * 3)))
            for (j in 0 until cuts) {
                val lo = marks[k] + (len * (0.10 + 0.78 * j / cuts)).toInt(); val hi = marks[k] + (len * (0.10 + 0.78 * (j + 1) / cuts)).toInt() - WINDOW
                val (p, d) = l.best(max(lo, free), max(hi, max(lo, free) + 64), left / (cuts - j))
                out += Jump(p, d); free = p - d + WINDOW + 8; left -= d; shift += d
            }
        }
        return out
    }

    /** Plays [src] from its sample [from] with these [jumps], into [l] and [r] from [at] until [until]. Returns the song's sample that would come next. */
    fun play(src: Pcm, from: Int, jumps: List<Jump>, l: FloatArray, r: FloatArray, at: Int, until: Int): Int {
        var read = from; var write = at; val end = min(until, l.size)
        fun copy(stop: Int) { while (read < stop && write < end) { l[write] = src.l(read); r[write] = src.r(read); read++; write++ } }
        for (j in jumps) {
            copy(j.at); if (write >= end) return read
            for (i in 0 until WINDOW) {
                if (write >= end) break
                val w = BEND[i]
                l[write] = src.l(j.at + i) * (1 - w) + src.l(j.at - j.by + i) * w; r[write] = src.r(j.at + i) * (1 - w) + src.r(j.at - j.by + i) * w; write++
            }
            read = j.at - j.by + WINDOW
        }
        while (write < end) { l[write] = src.l(read); r[write] = src.r(read); read++; write++ }
        return read
    }

    private val BEND = FloatArray(WINDOW) { (0.5 - 0.5 * cos(PI * (it + 0.5) / WINDOW)).toFloat() }

    /** Finds the spot where a jump is heard least. Works on a coarse mono copy, then polishes on the real samples. */
    private class Look(val src: Pcm, val from: Int, until: Int) {
        val m = FloatArray((until - from) / STEP) { i -> var v = 0f; for (q in 0 until STEP) v += src.l(from + i * STEP + q) + src.r(from + i * STEP + q); v }
        val energy = DoubleArray(m.size + 1).also { for (i in m.indices) it[i + 1] = it[i] + m[i].toDouble() * m[i] }
        /** How hard the sound rises, in blocks of 16 coarse samples, added up. */
        val rise: DoubleArray

        init {
            val n = m.size / 16; val e = DoubleArray(n) { ln(energy[(it + 1) * 16] - energy[it * 16] + 1e-5) }
            rise = DoubleArray(n + 1); for (i in 0 until n) rise[i + 1] = rise[i] + if (i < 2) 0.0 else max(0.0, e[i] - max(e[i - 1], e[i - 2]) - 0.35)
        }

        fun best(lo: Int, hi: Int, want: Int): Pair<Int, Int> {
            var top = -1e9; var bp = lo; var bd = want; val w = WINDOW / STEP
            var p = lo
            while (p <= hi) {
                val a = (p - from) / STEP; val ea = e(a, w)
                var d = want - WANDER
                while (d <= want + WANDER) {
                    val b = (p - d - from) / STEP
                    if (a >= 0 && b >= 0 && a + w < m.size && b + w < m.size && abs(d) > 24) {
                        var dot = 0.0; var i = 0; while (i < w) { dot += m[a + i] * m[b + i]; i += 2 }
                        val off = (d - want).toDouble() / WANDER; val r0 = (min(a, b) / 16).coerceIn(0, rise.size - 1); val r1 = ((max(a, b) + w) / 16 + 1).coerceIn(0, rise.size - 1)
                        val s = 2 * dot / (sqrt(ea * e(b, w)) + 1e-6) - 0.18 * off * off - 0.22 * (rise[r1] - rise[r0])
                        if (s > top) { top = s; bp = p; bd = d }
                    }
                    d += STEP
                }
                p += 192
            }
            // To the sample.
            var fine = -1e9; var fd = bd
            for (d in bd - STEP..bd + STEP) { var dot = 0.0; var i = 0; while (i < WINDOW) { dot += (src.l(bp + i) + src.r(bp + i)) * (src.l(bp - d + i) + src.r(bp - d + i)); i += 3 }; if (dot > fine) { fine = dot; fd = d } }
            return bp to fd
        }

        private fun e(i: Int, w: Int) = if (i < 0 || i + w >= energy.size) 1e9 else energy[i + w] - energy[i]
    }
}

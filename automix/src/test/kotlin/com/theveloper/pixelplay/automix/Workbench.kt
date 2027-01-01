package com.theveloper.pixelplay.automix

import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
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

    @JvmStatic fun main(args: Array<String>) {
        val home = File(args[0]); val out = File(args[1]).apply { mkdirs() }; val around = 14 * 44100
        val whole = "whole" in args; val lately = ArrayList<MixStyle>()
        for (pair in args.drop(2).filter { "," in it }) {
            val (an, bn) = pair.split(","); val am = SongMap.parse(File(home, "records/$an.json").readText())!!; val bm = SongMap.parse(File(home, "records/$bn.json").readText())!!
            val a = levelled(read(File(home, "songs/$an.wav")), am); val b = levelled(read(File(home, "songs/$bn.wav")), bm)
            val pa = if (whole) null else parts(File(home, "stems/$an.npy"), gain(am)); val pb = if (whole) null else parts(File(home, "stems/$bn.npy"), gain(bm)); val t0 = System.nanoTime(); val plans = MixPlanner.plans(am, bm, parts = pa != null && pb != null, skip = args.firstOrNull { it.startsWith("skip=") }?.drop(5)?.toDouble() ?: MixPlanner.MOST_SKIPPED_S, taste = MixTaste.valueOf(args.firstOrNull { it.startsWith("taste=") }?.drop(6) ?: "CLUB"), lately = lately); val t1 = System.nanoTime(); val p = args.firstOrNull { it.startsWith("style=") }?.let { w -> plans.firstOrNull { it.style.name == w.drop(6) } } ?: plans.first(); val m = MixRenderer.render(p, a, b, pa, pb); val t2 = System.nanoTime(); lately.add(0, p.style)
            val pre = minOf(around, m.fromA); val post = minOf(around, b.size - m.toB); val n = pre + m.left.size + post
            val l = FloatArray(n) { i -> when { i < pre -> a.l(m.fromA - pre + i); i < pre + m.left.size -> m.left[i - pre]; else -> b.l(m.toB + i - pre - m.left.size) } }
            val r = FloatArray(n) { i -> when { i < pre -> a.r(m.fromA - pre + i); i < pre + m.left.size -> m.right[i - pre]; else -> b.r(m.toB + i - pre - m.left.size) } }
            write(File(out, "$an-to-$bn-${p.style.name.lowercase()}.wav"), l, r)
            println("$an -> $bn: ${p.style}${if (p.dry) " (drums only)" else ""} ${p.bars} bars, old song gone at ${"%.1f".format((m.fromA + m.leaves) / 44100.0)} of ${"%.1f".format(am.end)} s, new from ${"%.1f".format(if (p.style == MixStyle.FADE) p.fadeFromB else p.b.barTime(p.entry))} s, " +
                "stretch ${"%.3f / %.3f".format(p.stretchA, p.stretchB)}, ease ${p.easeIn}/${p.easeOut} beats, score ${"%.2f".format(p.score)}, limiter ${"%.1f".format(m.held)} dB, plan ${(t1 - t0) / 1000000} ms, sound ${(t2 - t1) / 1000000} ms, mix at ${"%.1f".format((pre + m.meets) / 44100.0)}-${"%.1f".format((pre + m.leaves) / 44100.0)} s")
            println("   " + p.why.entries.joinToString { "${it.key} ${"%.2f".format(it.value)}" })
            println("   tries: " + plans.take(6).joinToString { "${it.style}${it.bars}@${it.exit}>${it.entry} ${"%.2f".format(it.score)}" })
        }
    }
}

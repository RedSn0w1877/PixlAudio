package com.theveloper.pixelplay.data.automix

import com.theveloper.pixelplay.automix.Ingredient
import com.theveloper.pixelplay.automix.Packed
import com.theveloper.pixelplay.automix.Pcm
import com.theveloper.pixelplay.automix.Served
import com.theveloper.pixelplay.automix.SongMap
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Where AutoMix keeps what it has worked out: what every song is like (a few dozen KB, kept for long), the beginning and the end of a song taken
 * apart (large, the oldest go first), and the finished mixes (gone once they were heard). Used by both processes; files appear whole or not at all.
 */
class AutoMixShelf(private val dir: File) {
    init { dir.mkdirs() }

    fun map(key: String) = File(dir, "${name(key)}.map")
    private fun sound(key: String, n: Int) = File(dir, "${name(key)}.$n.part")
    fun mixFile(a: String, b: String) = File(dir, "${name(a).take(16)}-${name(b).take(16)}.wav")

    /** Whether the song has been listened to and its parts are still here. */
    fun has(key: String): Boolean = map(key).isFile && sound(key, 0).isFile
    /** Heard before, and there was nothing to work with (no beat, too long, not readable): it isn't tried again and again. */
    fun isHopeless(key: String): Boolean = File(dir, "${name(key)}.no").let { it.isFile && System.currentTimeMillis() - it.lastModified() < 30L * 24 * 3600_000 }
    fun giveUp(key: String, why: String) = write(File(dir, "${name(key)}.no")) { it.writeBytes(why) }

    /** [pieces]: where each begins, and its sound as 16-bit stereo in the order music, drums, bass, voice. */
    fun put(key: String, map: SongMap, pieces: List<Pair<Int, List<ShortArray>>>) {
        for ((n, p) in pieces.withIndex()) write(sound(key, n)) { o -> o.writeInt(MAGIC); o.writeInt(p.first); o.writeInt(p.second[0].size); val b = ByteBuffer.allocate(1 shl 16).order(ByteOrder.LITTLE_ENDIAN); for (x in p.second) { var i = 0; while (i < x.size) { b.clear(); while (b.hasRemaining() && i < x.size) b.putShort(x[i++]); o.write(b.array(), 0, b.position()) } } }
        write(map(key)) { it.write(map.json().toByteArray()) }
    }

    fun song(key: String): Ingredient? {
        val text = map(key).takeIf { it.isFile }?.readText() ?: return null; val m = SongMap.parse(text) ?: return null; val pieces = (0..1).mapNotNull { piece(sound(key, it)) }; if (pieces.isEmpty()) return null
        for (f in listOf(map(key), sound(key, 0), sound(key, 1))) if (f.exists()) f.setLastModified(System.currentTimeMillis()); return Ingredient(m, pieces)
    }

    private fun piece(f: File): Ingredient.Loose? {
        if (!f.isFile) return null
        RandomAccessFile(f, "r").use { r -> if (r.readInt() != MAGIC) return null; val at = r.readInt(); val n = r.readInt(); if (r.length() != 12L + 8L * n) return null
            fun next(): Pcm { val x = ShortArray(n); val b = ByteArray(1 shl 17); var i = 0; while (i < n) { val k = minOf(b.size, (n - i) * 2); r.readFully(b, 0, k); ByteBuffer.wrap(b, 0, k).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(x, i, k / 2); i += k / 2 }; return Packed(x, SongSound.RATE, at) }
            return Ingredient.Loose(next(), next(), next(), next()) }
    }

    // ---- finished mixes

    /** Writes the sound and, next to it, when it has to be played. */
    fun put(a: String, b: String, s: Served): File {
        val f = mixFile(a, b); val n = s.left.size
        write(f) { o -> val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN); h.put("RIFF".toByteArray()).putInt(36 + n * 4).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(s.rate).putInt(s.rate * 4).putShort(4).putShort(16).put("data".toByteArray()).putInt(n * 4); o.write(h.array())
            val b1 = ByteBuffer.allocate(1 shl 16).order(ByteOrder.LITTLE_ENDIAN); var i = 0; while (i < n) { b1.clear(); while (b1.hasRemaining() && i < n) { b1.putShort(Math.round(s.left[i].coerceIn(-1f, 1f) * 32767f).toShort()); b1.putShort(Math.round(s.right[i].coerceIn(-1f, 1f) * 32767f).toShort()); i++ }; o.write(b1.array(), 0, b1.position()) } }
        val j = JSONObject().put("a", a).put("b", b).put("runIn", s.runIn).put("fromA", s.fromA).put("turns", s.turns).put("atB", s.atB).put("clear", s.clear).put("seconds", s.seconds).put("style", s.style).put("shape", s.shape).put("key", s.key).put("effects", JSONArray(s.effects)).put("machines", JSONArray(s.machines)).put("story", JSONArray(s.story.map { JSONArray(listOf(it.first, it.second)) }))
        write(File(f.path + ".json")) { it.write(j.toString().toByteArray()) }; return f
    }

    fun ready(a: String, b: String): ReadyMix? { val f = mixFile(a, b); val t = File(f.path + ".json"); if (!f.isFile || !t.isFile) return null; return runCatching { ReadyMix.of(JSONObject(t.readText()), f) }.getOrNull()?.takeIf { it.a == a && it.b == b } }
    fun noGood(a: String, b: String): Boolean = File(mixFile(a, b).path + ".no").isFile
    fun setNoGood(a: String, b: String) = write(File(mixFile(a, b).path + ".no")) { }
    fun forget(m: ReadyMix) { m.file.delete(); File(m.file.path + ".json").delete() }

    /** Keeps at most [mostBytes] of sound: what was used longest ago goes. Mixes nobody came for go after a day. */
    fun tidy(mostBytes: Long, keep: Set<String> = emptySet()) {
        val now = System.currentTimeMillis(); val all = dir.listFiles().orEmpty(); for (f in all) if (f.name.endsWith(".tmp") && now - f.lastModified() > 3600_000) f.delete() else if (f.name.contains("-") && now - f.lastModified() > 24 * 3600_000L) f.delete()
        val safe = keep.map { name(it) }; val parts = all.filter { it.name.endsWith(".part") }.sortedBy { it.lastModified() }; var sum = parts.sumOf { it.length() }; for (f in parts) { if (sum <= mostBytes) break; if (safe.any { f.name.startsWith(it) }) continue; sum -= f.length(); f.delete() }
    }
    fun bytes(): Long = dir.listFiles().orEmpty().sumOf { it.length() }
    fun clear() { dir.listFiles().orEmpty().forEach { it.delete() } }

    private fun write(f: File, body: (DataOutputStream) -> Unit) { dir.mkdirs(); val t = File(f.path + ".${android.os.Process.myPid()}.tmp"); try { DataOutputStream(t.outputStream().buffered(1 shl 17)).use(body); if (!t.renameTo(f)) { f.delete(); check(t.renameTo(f)) { "could not keep ${f.name}" } } } finally { t.delete() } }
    private fun name(key: String) = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    private companion object { const val MAGIC = 0x504D5831 }
}

/** A mix that lies ready, and when to play it. Times in seconds. */
data class ReadyMix(
    val a: String, val b: String, val file: File,
    /** The mix begins with so much of the old song as it is. */ val runIn: Double,
    /** The old song's second at the beginning of the file. */ val fromA: Double,
    /** When title and cover change, from the beginning of the file, and the new song's second then. */ val turns: Double, val atB: Double,
    /** From here on only the new song is heard, as it is. */ val clear: Double, val seconds: Double,
    val style: String, val shape: String, val effects: List<Int>, val machines: List<String>, val story: List<Pair<Double, String>>,
) {
    /** Where the two songs and the mix stand at the same moment. */
    fun inA(at: Double) = fromA + at
    fun inB(at: Double) = atB + at - turns
    /** The old song's second where the mix takes over. */
    val startsAt: Double get() = fromA + runIn

    companion object {
        fun of(j: JSONObject, file: File): ReadyMix { fun <T> list(k: String, f: (JSONArray, Int) -> T): List<T> { val x = j.optJSONArray(k) ?: return emptyList(); return (0 until x.length()).map { f(x, it) } }
            return ReadyMix(j.getString("a"), j.getString("b"), file, j.getDouble("runIn"), j.getDouble("fromA"), j.getDouble("turns"), j.getDouble("atB"), j.getDouble("clear"), j.getDouble("seconds"), j.getString("style"), j.getString("shape"), list("effects") { x, i -> x.getInt(i) }, list("machines") { x, i -> x.getString(i) }, list("story") { x, i -> x.getJSONArray(i).let { it.getDouble(0) to it.getString(1) } }) }
    }
}

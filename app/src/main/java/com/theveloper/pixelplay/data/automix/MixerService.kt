package com.theveloper.pixelplay.data.automix

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import com.theveloper.pixelplay.automix.BeatListener
import com.theveloper.pixelplay.automix.Cook
import com.theveloper.pixelplay.automix.Listen
import com.theveloper.pixelplay.automix.Machine
import com.theveloper.pixelplay.automix.Memory
import com.theveloper.pixelplay.automix.MixStyle
import com.theveloper.pixelplay.automix.MixTaste
import com.theveloper.pixelplay.automix.Parts
import com.theveloper.pixelplay.automix.Pcm
import com.theveloper.pixelplay.automix.Piece
import com.theveloper.pixelplay.automix.Packed
import com.theveloper.pixelplay.automix.SampleRate
import com.theveloper.pixelplay.automix.Splitter
import java.io.File
import timber.log.Timber

/**
 * AutoMix's kitchen, in a process of its own (`:mixer`). Listening to a song needs several hundred MB for a minute, and Android stops everything
 * in a process that takes too much: here that is only the kitchen, never the music. One job at a time, in the order they were asked for.
 * The process goes away with the service.
 */
class MixerService : Service() {
    private lateinit var thread: HandlerThread; private lateinit var work: Handler; private lateinit var door: Messenger
    @Volatile private var current: String? = null; @Volatile private var stopped: String? = null
    private val shelf by lazy { AutoMixShelf(shelfDir(this)) }

    override fun onCreate() {
        super.onCreate(); thread = HandlerThread("automix", Process.THREAD_PRIORITY_DEFAULT + Process.THREAD_PRIORITY_LESS_FAVORABLE).apply { start() }; work = Handler(thread.looper)
        door = Messenger(object : Handler(Looper.getMainLooper()) { override fun handleMessage(m: Message) { val job = Bundle(m.data); val reply = m.replyTo; val id = job.getString(ID) ?: return
            val what = m.what; when (what) { STOP -> if (id == ALL || id == current) stopped = current; LISTEN, MIX -> work.post { run(what, id, job, reply) } } } })
    }

    override fun onBind(intent: Intent): IBinder = door.binder
    // Nobody asks any more: the process goes, and with it everything the models had taken.
    override fun onDestroy() { super.onDestroy(); thread.quit(); Process.killProcess(Process.myPid()) }

    private fun run(what: Int, id: String, job: Bundle, reply: Messenger?) {
        current = id; var last = -1
        fun say(ok: Boolean?, share: Float, why: String = "") { val p = (share * 100).toInt(); if (ok == null && p == last) return; last = p; val m = Message.obtain(null, if (ok == null) PROGRESS else if (ok) DONE else FAILED); m.data = Bundle().apply { putString(ID, id); putFloat(SHARE, share); putString(WHY, why) }; try { reply?.send(m) } catch (e: RemoteException) { Timber.tag(TAG).d(e, "The app is gone") } }
        try { val t = System.nanoTime(); if (what == LISTEN) listen(job) { say(null, it) } else mix(job) { say(null, it) }; Timber.tag(TAG).i("%s took %d ms", if (what == LISTEN) "listening" else "mixing", (System.nanoTime() - t) / 1_000_000); say(true, 1f) }
        catch (e: InterruptedException) { say(false, 0f, STOPPED) }
        catch (e: NoWay) { say(false, 0f, NO_WAY) }
        catch (e: OutOfMemoryError) { Timber.tag(TAG).w("Not enough memory"); say(false, 0f, "memory") }
        catch (e: Exception) { Timber.tag(TAG).w(e, "AutoMix could not finish a job"); say(false, 0f, e.message ?: e.javaClass.simpleName) }
        finally { if (stopped == id) stopped = null; current = null }
    }
    private class NoWay : Exception()
    private fun check() { if (stopped != null && stopped == current) throw InterruptedException() }

    /** Hears one song: beats over its whole length, its instruments at the beginning and the end. */
    private fun listen(job: Bundle, step: (Float) -> Unit) {
        val key = job.getString(KEY)!!; if (shelf.has(key)) return; val x = SongSound.read(this, job.getString(SOURCE)!!) { stopped != null && stopped == current }; val n = x.left.size; step(.05f); check(); val threads = threads()
        val (beat, down) = AutoMixBrain.beats(this, threads).use { m -> BeatListener(m).listen(SampleRate.change(FloatArray(n) { (x.left[it] + x.right[it]) / 2 }, SongSound.RATE, BeatListener.RATE)) { i, of -> step(.05f + .15f * i / of); check() } }
        // Silence before and after the music is nothing to take apart.
        fun loud(i: Int) = kotlin.math.abs(x.left[i]) + kotlin.math.abs(x.right[i]) > 0.01f
        var a = 0; while (a < n - 1 && !loud(a)) a++; var z = n; while (z > a + 1 && !loud(z - 1)) z--; val w = WINDOW_S * SongSound.RATE; val spans = if (z - a <= 2 * w + SongSound.RATE) listOf(a to z) else listOf(a to a + w, z - w to z)
        val heard = ArrayList<Piece>(); val kept = ArrayList<Pair<Int, List<ShortArray>>>(); var done = 0
        AutoMixBrain.splitter(this, threads).use { m -> val s = Splitter(m); val all = spans.sumOf { (p, q) -> s.pieces(q - p) }
            for ((p, q) in spans) { val l = x.left.copyOfRange(p, q); val r = x.right.copyOfRange(p, q); val parts = arrayOfNulls<ShortArray>(4); s.split(l, r, { done++; step(.2f + .7f * done / all); check() }) { k, u, v -> if (k != REST) parts[k] = pack(u, v) }
                fun at(k: Int): Pcm = Packed(parts[k]!!, SongSound.RATE, p)
                heard += Piece(p, Parts(at(0), at(1), at(3))); kept += p to listOf(pack(l, r), parts[0]!!, parts[1]!!, parts[3]!!) } }
        val map = Listen.to(key, x.left, x.right, beat, down, heard); step(.97f); check(); shelf.put(key, map, kept); shelf.tidy(MOST_BYTES, setOf(key))
    }

    private fun mix(job: Bundle, step: (Float) -> Unit) {
        val a = job.getString(KEY)!!; val b = job.getString(OTHER)!!; if (shelf.ready(a, b) != null) return; val x = shelf.song(a) ?: throw IllegalStateException("the old song is not here"); val y = shelf.song(b) ?: throw IllegalStateException("the new song is not here"); check()
        val memory = Memory(job.getStringArrayList(SHAPES).orEmpty(), job.getIntegerArrayList(EFFECTS).orEmpty(), job.getStringArrayList(MACHINES).orEmpty().mapNotNull { m -> Machine.entries.firstOrNull { it.name == m } })
        val s = Cook.mix(x, y, MixTaste.entries.firstOrNull { it.name == job.getString(TASTE) } ?: MixTaste.SMOOTH, memory, job.getStringArrayList(STYLES).orEmpty().mapNotNull { m -> MixStyle.entries.firstOrNull { it.name == m } }, job.getDouble(EARLIEST), TRIES, 1, step) ?: run { shelf.setNoGood(a, b); throw NoWay() }
        check(); shelf.put(a, b, s)
    }

    private fun pack(l: FloatArray, r: FloatArray) = ShortArray(l.size * 2) { val v = if (it and 1 == 0) l[it shr 1] else r[it shr 1]; (v * 32767).toInt().coerceIn(-32768, 32767).toShort() }
    private fun threads() = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)

    companion object {
        private const val TAG = "AutoMix"
        const val LISTEN = 1; const val MIX = 2; const val STOP = 3; const val PROGRESS = 11; const val DONE = 12; const val FAILED = 13
        const val ID = "id"; const val KEY = "key"; const val OTHER = "other"; const val SOURCE = "source"; const val TASTE = "taste"; const val EARLIEST = "earliest"; const val SHAPES = "shapes"; const val EFFECTS = "effects"; const val MACHINES = "machines"; const val STYLES = "styles"; const val SHARE = "share"; const val WHY = "why"; const val ALL = "all"
        const val STOPPED = "stopped"; const val NO_WAY = "no way"
        private const val REST = 2; private const val TRIES = 5
        /** So much of the beginning and of the end is taken apart. */
        private const val WINDOW_S = 50
        /** About fifteen songs. What a song is like is kept for all of them; only its sound has to be made again. */
        private const val MOST_BYTES = 1_200_000_000L

        fun shelfDir(context: android.content.Context) = File(context.noBackupFilesDir, "automix")
        /** Whether this is the kitchen's process: then the rest of the app stays asleep. */
        fun isMixer() = android.app.Application.getProcessName().endsWith(":mixer")
    }
}

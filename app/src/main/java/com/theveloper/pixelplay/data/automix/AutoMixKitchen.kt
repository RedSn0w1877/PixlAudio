package com.theveloper.pixelplay.data.automix

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Talks to [MixerService]. The kitchen is opened when somebody orders something and closed a little while after the last order. */
internal class AutoMixKitchen(private val context: Context, private val scope: CoroutineScope) {
    sealed interface Answer { data object Done : Answer; data class Not(val why: String) : Answer }
    private class Order(val answer: CompletableDeferred<Answer>, val step: (Float) -> Unit)

    private val orders = HashMap<String, Order>(); private var door: CompletableDeferred<Messenger?>? = null; private var closing: Job? = null
    private val hear = Messenger(object : Handler(Looper.getMainLooper()) { override fun handleMessage(m: Message) { val d = m.data; val o = orders[d.getString(MixerService.ID)] ?: return
        when (m.what) { MixerService.PROGRESS -> o.step(d.getFloat(MixerService.SHARE)); MixerService.DONE -> o.answer.complete(Answer.Done); MixerService.FAILED -> o.answer.complete(Answer.Not(d.getString(MixerService.WHY).orEmpty())) } } })
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) { door?.complete(service?.let(::Messenger)) }
        // The kitchen was closed by Android. Whoever waits gets told, and the next order opens a new one.
        override fun onServiceDisconnected(name: ComponentName?) { lost() }
        override fun onBindingDied(name: ComponentName?) { lost() }
    }
    private fun lost() { runCatching { context.unbindService(connection) }; door?.complete(null); door = null; orders.values.toList().forEach { it.answer.complete(Answer.Not(GONE)) } }

    /** Main thread. */
    suspend fun order(what: Int, job: Bundle, step: (Float) -> Unit = {}): Answer = withContext(Dispatchers.Main.immediate) {
        closing?.cancel(); val id = UUID.randomUUID().toString(); val o = Order(CompletableDeferred(), step)
        val to = withTimeoutOrNull(OPEN_MS) { open().await() } ?: return@withContext Answer.Not(GONE)
        orders[id] = o; job.putString(MixerService.ID, id)
        try { to.send(Message.obtain(null, what).apply { data = job; replyTo = hear }); o.answer.await() }
        catch (e: RemoteException) { lost(); Answer.Not(GONE) }
        catch (e: CancellationException) { runCatching { to.send(Message.obtain(null, MixerService.STOP).apply { data = Bundle().apply { putString(MixerService.ID, id) } }) }; throw e }
        finally { orders.remove(id); if (orders.isEmpty()) closeSoon() }
    }

    private fun open(): CompletableDeferred<Messenger?> = door ?: CompletableDeferred<Messenger?>().also { d -> door = d; if (!context.bindService(Intent(context, MixerService::class.java), connection, Context.BIND_AUTO_CREATE)) { door = null; d.complete(null) } }
    private fun closeSoon() { closing?.cancel(); closing = scope.launch(Dispatchers.Main) { delay(CLOSE_MS); close() } }
    fun close() { closing?.cancel(); if (door == null) return; door = null; runCatching { context.unbindService(connection) }; orders.values.toList().forEach { it.answer.complete(Answer.Not(GONE)) } }

    companion object { const val GONE = "the kitchen was closed"; private const val OPEN_MS = 15_000L; private const val CLOSE_MS = 20_000L }
}

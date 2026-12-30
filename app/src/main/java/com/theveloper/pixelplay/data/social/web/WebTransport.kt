package com.theveloper.pixelplay.data.social.web

import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** One HTTP request of the friend feed. [label] names it in diagnostics; nothing secret goes there. */
data class WebRequest(
    val label: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    /** A JSON body makes it a POST. */
    val jsonBody: String? = null,
    val maxBytes: Long = 2L * 1024 * 1024,
) {
    /** Headers and address can hold the sign-in: they never reach a log this way. */
    override fun toString(): String = "WebRequest($label)"
}

class WebResponse(val code: Int, val body: String, private val headers: List<Pair<String, String>> = emptyList()) {
    val isSuccessful: Boolean get() = code in 200..299
    fun header(name: String): String? = headers.lastOrNull { it.first.equals(name, ignoreCase = true) }?.second
    fun headers(name: String): List<String> = headers.filter { it.first.equals(name, ignoreCase = true) }.map { it.second }
}

/** HTTP as the friend feed sees it, so everything above it is tested without a network. */
fun interface WebTransport {
    /** Any HTTP answer is returned, whatever its code; no answer at all throws [IOException]. */
    suspend fun execute(request: WebRequest): WebResponse
}

sealed interface SocketEvent {
    data class Text(val text: String) : SocketEvent
    /** Closed or failed; [httpCode] when the server refused the upgrade. */
    data class Closed(val httpCode: Int?) : SocketEvent
}

interface SocketHandle {
    fun send(text: String): Boolean
    fun close()
}

fun interface WebSocketTransport {
    fun connect(url: String, events: SendChannel<SocketEvent>): SocketHandle
}

/**
 * [WebTransport] and [WebSocketTransport] over OkHttp. Cancelling the coroutine cancels the call.
 * Redirects are handed back, not followed: one from Spotify's token endpoint means something, and
 * one from a Wi-Fi sign-in page must not carry the session cookie anywhere else.
 */
class OkHttpWebTransport(client: OkHttpClient) : WebTransport, WebSocketTransport {
    private val http = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    override suspend fun execute(request: WebRequest): WebResponse {
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (name, value) -> builder.header(name, value) }
        // As bytes: OkHttp adds "; charset=utf-8" to text, and Spotify's client-token service answers 400 to that.
        request.jsonBody?.let { builder.post(it.toByteArray(Charsets.UTF_8).toRequestBody(JSON)) }
        val call = http.newCall(builder.build())
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use { read(it, request.maxBytes) } }
                    if (!continuation.isActive) return
                    result.fold(
                        onSuccess = { continuation.resume(it) },
                        onFailure = { continuation.resumeWithException(it as? IOException ?: IOException("Unreadable answer", it)) },
                    )
                }
            })
        }
    }

    private fun read(response: Response, maxBytes: Long): WebResponse {
        val source = response.body.source()
        if (source.request(maxBytes + 1)) throw IOException("Answer larger than $maxBytes bytes")
        return WebResponse(response.code, source.readUtf8(), response.headers.toList())
    }

    override fun connect(url: String, events: SendChannel<SocketEvent>): SocketHandle {
        val request = Request.Builder().url(url)
            .header("User-Agent", WebPlayer.USER_AGENT)
            .header("Origin", WebPlayer.ORIGIN)
            .build()
        val socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                events.trySend(SocketEvent.Text(text))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(NORMAL_CLOSE, null)
                events.trySend(SocketEvent.Closed(null))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                events.trySend(SocketEvent.Closed(null))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                events.trySend(SocketEvent.Closed(response?.code))
            }
        })
        return object : SocketHandle {
            override fun send(text: String): Boolean = socket.send(text)
            override fun close() {
                // A socket that can't say goodbye any more is dropped.
                if (!socket.close(NORMAL_CLOSE, null)) socket.cancel()
            }
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        const val NORMAL_CLOSE = 1000
    }
}

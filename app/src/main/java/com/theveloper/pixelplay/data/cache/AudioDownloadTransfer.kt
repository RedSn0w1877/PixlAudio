package com.theveloper.pixelplay.data.cache

import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_ASKED
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_DOWNLOAD
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_HEADER
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Keep cancellation connected to the HTTP call until the final body byte has been written. */
internal object AudioDownloadTransfer {

    /**
     * What a resumable download remembers beside its `.part` file: the whole file's length and type,
     * as the first response gave them. A later attempt asks only for the missing bytes, and appends
     * them only when the answer is provably the same file (same length, same type, the exact range).
     */
    internal data class PartInfo(val totalBytes: Long, val contentType: String?) {
        fun encode(): String = "$totalBytes\n${contentType.orEmpty()}"

        companion object {
            fun decode(text: String): PartInfo? {
                val lines = text.lines()
                val total = lines.firstOrNull()?.trim()?.toLongOrNull()?.takeIf { it > 0 } ?: return null
                return PartInfo(total, lines.getOrNull(1)?.trim()?.ifBlank { null })
            }
        }
    }

    internal sealed interface ResumeDecision {
        /** Append the body to the part file, which already holds [fromByte] bytes. */
        data class Append(val fromByte: Long) : ResumeDecision
        /** Write the body from the start (the server sent the whole file). */
        data object Restart : ResumeDecision
        /** The answer is not the remembered file, or not the range asked for: drop the part. */
        data object Mismatch : ResumeDecision
    }

    /**
     * How to treat the answer to a request for `bytes=<partBytes>-` of a file remembered as [part].
     * Pure, so the rules are unit-tested (AudioDownloadResumeTest).
     */
    internal fun decide(
        part: PartInfo,
        partBytes: Long,
        code: Int,
        contentRange: String?,
        contentType: String?
    ): ResumeDecision = when (code) {
        200 -> ResumeDecision.Restart
        206 -> {
            val range = contentRange?.trim()?.removePrefix("bytes ")
            val start = range?.substringBefore('-')?.trim()?.toLongOrNull()
            val end = range?.substringAfter('-', "")?.substringBefore('/')?.trim()?.toLongOrNull()
            val total = range?.substringAfter('/', "")?.trim()?.toLongOrNull()
            val sameType = part.contentType == null || contentType == null ||
                part.contentType.substringBefore(';').trim().equals(contentType.substringBefore(';').trim(), ignoreCase = true)
            if (start == partBytes && total == part.totalBytes && end == total - 1 && sameType) {
                ResumeDecision.Append(partBytes)
            } else {
                ResumeDecision.Mismatch
            }
        }
        else -> ResumeDecision.Mismatch
    }

    private fun infoFileFor(pending: File) = File(pending.path + ".info")

    /** Forgets a resumable download's partial file and what it remembered. */
    fun discardPart(pending: File) {
        pending.delete()
        infoFileFor(pending).delete()
    }

    /**
     * [onProgress] recibe el porcentaje 0..100 y solo se llama cuando ese entero cambia: el bucle
     * copia en trozos de 64 KiB, así que notificar cada trozo serían cientos de avisos por
     * canción para una barra que solo puede mostrar 100 pasos.
     *
     * No se llama nunca si el servidor no manda `Content-Length` (no se puede calcular un
     * porcentaje honesto sin saber el total).
     *
     * [resumable]: [pending] is a stable path for this song, kept when the transfer fails, so the
     * next attempt (the worker retries up to four times) asks only for the bytes still missing
     * instead of the whole song again. Without it, a failure deletes [pending] as before.
     *
     * [asked]: somebody waits for this one, so the local proxy doesn't put it off.
     */
    suspend fun fetch(
        client: OkHttpClient,
        url: String,
        pending: File,
        resumable: Boolean = false,
        headers: Map<String, String> = emptyMap(),
        asked: Boolean = false,
        onProgress: (percent: Int) -> Unit = {}
    ): String? {
        if (resumable) {
            val info = infoFileFor(pending)
            val part = info.takeIf { it.isFile }?.let { runCatching { PartInfo.decode(it.readText()) }.getOrNull() }
            val have = if (pending.isFile) pending.length() else 0L
            if (part != null && have > 0L && have < part.totalBytes) {
                transfer(client, url, pending, resume = part to have, headers = headers, asked = asked, onProgress = onProgress)?.let { return it.contentType }
                // The server answered with another file: start over, once, from the first byte.
                discardPart(pending)
            } else if (part == null || have >= part.totalBytes) {
                discardPart(pending)
            }
        }
        return transfer(client, url, pending, resume = null, resumable = resumable, headers = headers, asked = asked, onProgress = onProgress)?.contentType
    }

    private class Done(val contentType: String?)

    /** Null only when [resume] was asked for and the answer was not the remembered file. */
    private suspend fun transfer(
        client: OkHttpClient,
        url: String,
        pending: File,
        resume: Pair<PartInfo, Long>?,
        resumable: Boolean = true,
        headers: Map<String, String> = emptyMap(),
        asked: Boolean = false,
        onProgress: (percent: Int) -> Unit
    ): Done? =
        suspendCancellableCoroutine { continuation ->
            val isLoopback = url.toHttpUrlOrNull()?.host == "127.0.0.1"
            // The purpose header lets the local proxy's stream-start timings count this as a
            // download, not as the player; never send it to external CDNs/storage hosts.
            val call = client.newCall(
                Request.Builder().url(url)
                    .apply {
                        if (isLoopback) header(PROXY_PURPOSE_HEADER, if (asked) PROXY_PURPOSE_ASKED else PROXY_PURPOSE_DOWNLOAD)
                        headers.forEach { (name, value) -> header(name, value) }
                        resume?.let { (_, have) -> header("Range", "bytes=$have-") }
                    }
                    .build()
            )
            continuation.invokeOnCancellation { call.cancel() }
            fun fail(error: Exception, keepPart: Boolean) {
                if (!keepPart || !resumable) discardPart(pending)
                if (continuation.isActive) continuation.resumeWithException(error)
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    fail(error, keepPart = true)
                }

                override fun onResponse(call: Call, response: Response) {
                    var keepPart = true
                    try {
                        val done = response.use {
                            val type = response.header("Content-Type")
                            if (resume != null && response.code != 200 && response.code != 206) {
                                // A refused or failed attempt (503, no network on the far side): keep
                                // the bytes we have for the next one.
                                throw IOException("Resumed audio request returned HTTP ${response.code}")
                            }
                            val decision = resume?.let { (part, have) ->
                                decide(part, have, response.code, response.header("Content-Range"), type)
                            }
                            if (decision == ResumeDecision.Mismatch) return@use null
                            if (decision == null && response.code != 200) {
                                keepPart = false
                                throw IOException("Full audio request returned HTTP ${response.code}")
                            }
                            if (type?.startsWith("text/", ignoreCase = true) == true ||
                                type?.contains("json", ignoreCase = true) == true) {
                                keepPart = false
                                throw IOException("The audio server returned a non-audio response")
                            }
                            val body = response.body
                            val appendFrom = (decision as? ResumeDecision.Append)?.fromByte ?: 0L
                            val expectedBytes = if (appendFrom > 0L) resume!!.first.totalBytes else body.contentLength()
                            if (appendFrom == 0L && resumable) {
                                val info = infoFileFor(pending)
                                if (expectedBytes > 0L) info.writeText(PartInfo(expectedBytes, type).encode()) else info.delete()
                            }
                            var bytesWritten = appendFrom
                            var lastPercent = -1
                            body.byteStream().use { input ->
                                FileOutputStream(pending, appendFrom > 0L).use { output ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        if (!continuation.isActive) throw IOException("Audio download cancelled")
                                        // Cancelling the continuation calls call.cancel(), which
                                        // interrupts this socket read even after headers arrived.
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        output.write(buffer, 0, count)
                                        bytesWritten += count
                                        if (expectedBytes > 0L) {
                                            val percent = ((bytesWritten * 100) / expectedBytes)
                                                .coerceIn(0L, 100L).toInt()
                                            if (percent != lastPercent) {
                                                lastPercent = percent
                                                onProgress(percent)
                                            }
                                        }
                                    }
                                    output.fd.sync()
                                }
                            }
                            if (bytesWritten == 0L || (expectedBytes >= 0L && expectedBytes != bytesWritten)) {
                                if (expectedBytes >= 0L && bytesWritten > expectedBytes) keepPart = false
                                throw IOException("Incomplete audio: $bytesWritten of $expectedBytes bytes")
                            }
                            infoFileFor(pending).delete()
                            Done(type)
                        }
                        if (continuation.isActive) continuation.resume(done) else if (done != null) discardPart(pending)
                    } catch (error: Exception) {
                        fail(error, keepPart)
                    }
                }
            })
        }
}

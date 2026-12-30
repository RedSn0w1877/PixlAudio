package com.theveloper.pixelplay.data.service.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response

/** True for the app's own proxy, which may take its time: it looks the song up before it answers. */
internal fun isOwnProxy(uri: Uri): Boolean = uri.host == "127.0.0.1"

/** No source gave an address for the song in time. Asking again at once would only repeat the wait. */
internal class StreamNotFoundException(message: String) : IOException(message)

/**
 * Audio the player fetches from the internet itself: the segments of a song that comes in many.
 *
 * Over OkHttp, like every other request in the app, and not over the platform's `HttpURLConnection`: that one tries
 * a host's addresses strictly one after another, each for the whole timeout, so one dead route (IPv6 behind a VPN)
 * holds the song although the host is up. OkHttp tries the next address after a quarter of a second.
 */
@OptIn(UnstableApi::class)
internal class RemoteAudioDataSource(
    private val calls: () -> Call.Factory,
    private val userAgent: String,
) : BaseDataSource(/* isNetwork = */ true) {
    private var spec: DataSpec? = null
    private var response: Response? = null
    private var body: InputStream? = null
    private var remaining = C.LENGTH_UNSET.toLong()
    private var started = false

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        transferInitializing(dataSpec)
        val opened = try {
            val request = Request.Builder().url(dataSpec.uri.toString())
                .header("User-Agent", userAgent)
                .header("Accept-Encoding", "identity")
                .apply {
                    dataSpec.httpRequestHeaders.forEach { (name, value) -> header(name, value) }
                    rangeOf(dataSpec)?.let { header("Range", it) }
                }.build()
            calls().newCall(request).execute()
        } catch (e: IOException) {
            throw HttpDataSourceException.createForIOException(e, dataSpec, HttpDataSourceException.TYPE_OPEN)
        } catch (e: IllegalArgumentException) {
            throw HttpDataSourceException(
                "Malformed URL", dataSpec, PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK, HttpDataSourceException.TYPE_OPEN,
            )
        }
        response = opened
        if (!opened.isSuccessful) {
            val headers = opened.headers.toMultimap()
            closeQuietly()
            throw InvalidResponseCodeException(opened.code, opened.message, null, headers, dataSpec, ByteArray(0))
        }
        try {
            val stream = opened.body.byteStream()
            body = stream
            // The host ignored the range: what comes before the wanted byte is read and dropped.
            val skip = if (opened.code == 200) dataSpec.position else 0L
            var left = skip
            val scratch = ByteArray(if (skip > 0L) 8_192 else 0)
            while (left > 0L) {
                val count = stream.read(scratch, 0, minOf(left, scratch.size.toLong()).toInt())
                if (count == -1) throw IOException("The file ended before the wanted position")
                left -= count
            }
            val length = opened.body.contentLength()
            remaining = when {
                dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
                length >= 0L -> length - skip
                else -> C.LENGTH_UNSET.toLong()
            }
        } catch (e: IOException) {
            closeQuietly()
            throw HttpDataSourceException.createForIOException(e, dataSpec, HttpDataSourceException.TYPE_OPEN)
        }
        started = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val wanted = if (remaining == C.LENGTH_UNSET.toLong()) length else minOf(remaining, length.toLong()).toInt()
        val count = try {
            checkNotNull(body) { "read before open" }.read(buffer, offset, wanted)
        } catch (e: IOException) {
            throw HttpDataSourceException.createForIOException(e, checkNotNull(spec), HttpDataSourceException.TYPE_READ)
        }
        if (count == -1) return C.RESULT_END_OF_INPUT
        if (remaining != C.LENGTH_UNSET.toLong()) remaining -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = response?.request?.url?.toString()?.let(Uri::parse) ?: spec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = response?.headers?.toMultimap().orEmpty()

    override fun close() {
        closeQuietly()
        if (started) {
            started = false
            transferEnded()
        }
    }

    private fun closeQuietly() {
        runCatching { response?.close() }
        response = null
        body = null
    }

    private fun rangeOf(spec: DataSpec): String? = when {
        spec.length != C.LENGTH_UNSET.toLong() -> "bytes=${spec.position}-${spec.position + spec.length - 1}"
        spec.position > 0L -> "bytes=${spec.position}-"
        else -> null
    }
}

/** The app's own proxy through [own], hosts on the internet through [remote]; settled at every open. */
@OptIn(UnstableApi::class)
internal class ByHostDataSource(private val own: DataSource, private val remote: DataSource) : DataSource {
    private var active: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        own.addTransferListener(transferListener)
        remote.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val chosen = if (isOwnProxy(dataSpec.uri)) own else remote
        active = chosen
        return chosen.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(active).read(buffer, offset, length)

    override fun getUri(): Uri? = active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders ?: emptyMap()

    override fun close() {
        active?.close()
        active = null
    }
}

/**
 * Media3 tries a failed load three more times without a word to anyone. That is right for a hiccup, but a host that
 * says nothing at all costs its whole timeout each time, and the song has other sources: such a load gets one more try.
 *
 * Only silence, though. What fails at once (no name, no route) is the phone's own network dropping out, and Media3
 * keeps trying through that for as long as there is audio in the buffer.
 */
@OptIn(UnstableApi::class)
internal class StreamLoadErrorPolicy(private val hasNetwork: () -> Boolean) : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (isFinal(loadErrorInfo.exception, loadErrorInfo.errorCount, hasNetwork)) {
            C.TIME_UNSET
        } else {
            super.getRetryDelayMsFor(loadErrorInfo)
        }

    /** About 15 s in all: what is loaded ahead bridges a dropout in the middle of a song, and nobody hears it. */
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = maxOf(MIN_RETRIES, super.getMinimumLoadableRetryCount(dataType))

    companion object {
        fun isFinal(error: Throwable, errorCount: Int, hasNetwork: () -> Boolean): Boolean {
            val causes = generateSequence(error) { it.cause }.take(8).toList()
            if (causes.any { it is StreamNotFoundException }) return true
            val http = causes.firstNotNullOfOrNull { it as? HttpDataSourceException } ?: return false
            if (http is InvalidResponseCodeException) {
                if (http.responseCode in MOVED_ON) return true
                // A host's no to this very address. Asked again it says the same, and the song has other sources.
                if (http.responseCode in REFUSED && !isOwnProxy(http.dataSpec.uri)) return true
                // The proxy has been through every source before it says this: at the start of a song it is the last word.
                if (http.responseCode == NOT_AVAILABLE && isOwnProxy(http.dataSpec.uri) && http.dataSpec.position == 0L) return true
            }
            return !isOwnProxy(http.dataSpec.uri) && errorCount >= 2 &&
                causes.any { it is SocketTimeoutException } && hasNetwork()
        }

        /** The proxy's word that the song now comes from elsewhere, so this position means nothing any more. */
        val MOVED_ON = setOf(409, 416)
        private val REFUSED = setOf(401, 403, 404, 410)
        private const val NOT_AVAILABLE = 503
        private const val MIN_RETRIES = 6
    }
}

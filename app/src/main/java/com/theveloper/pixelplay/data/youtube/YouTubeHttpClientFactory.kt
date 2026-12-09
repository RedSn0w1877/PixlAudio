package com.theveloper.pixelplay.data.youtube

import com.theveloper.pixelplay.data.diagnostics.DiagnosticsHttpInterceptor
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Builds the `@YouTubeOkHttpClient`: the one client for InnerTube, googlevideo and the FLAC source
 * (no User-Agent rewriting interceptor; each request carries its own client identity). One place so
 * the app and the live fetch check (`StreamFetchLiveCheck`) measure the same connection settings.
 */
object YouTubeHttpClientFactory {

    /**
     * Idle connections live 5 minutes (was 60 s): a song lasts 3 to 4, so with 60 s every next song
     * paid a fresh DNS + TLS handshake to InnerTube and the FLAC source (the live check: about
     * 150 to 400 ms on the start path). Ten idle sockets cover InnerTube, Music, the FLAC host and a
     * few googlevideo nodes.
     */
    const val KEEP_ALIVE_MINUTES = 5L
    const val MAX_IDLE_CONNECTIONS = 10

    /**
     * OkHttp's default is 5 requests at a time per host; everything here is enqueued
     * (`awaitYouTubeResponse`), so a FLAC stream's three parallel pieces plus the next songs' lookups,
     * or a search fan-out plus a radio, queued behind each other on one host.
     */
    const val MAX_REQUESTS_PER_HOST = 12

    fun create(): OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(MAX_IDLE_CONNECTIONS, KEEP_ALIVE_MINUTES, TimeUnit.MINUTES))
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = MAX_REQUESTS_PER_HOST })
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor(DiagnosticsHttpInterceptor)
        .build()
}

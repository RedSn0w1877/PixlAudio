package com.theveloper.pixelplay.data.youtube

import com.theveloper.pixelplay.data.diagnostics.DiagnosticsHttpInterceptor
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Builds the `@YouTubeOkHttpClient`: the one client for InnerTube, googlevideo and the FLAC source
 * (no User-Agent rewriting interceptor; each request carries its own client identity). One place so
 * the app and the live fetch check (`StreamFetchLiveCheck`) measure the same connection settings.
 */
object YouTubeHttpClientFactory {

    fun create(): OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(maxIdleConnections = 5, keepAliveDuration = 60, timeUnit = TimeUnit.SECONDS))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor(DiagnosticsHttpInterceptor)
        .build()
}

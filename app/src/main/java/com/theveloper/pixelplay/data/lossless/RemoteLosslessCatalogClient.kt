package com.theveloper.pixelplay.data.lossless

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.theveloper.pixelplay.data.cloudstudio.CloudConfig
import com.theveloper.pixelplay.data.cloudstudio.RemoteLosslessCatalogConfig
import com.theveloper.pixelplay.data.network.lyrics.BiniLyricsSource
import com.theveloper.pixelplay.data.stream.CloudStreamSecurity
import com.theveloper.pixelplay.data.youtube.awaitYouTubeResponse
import com.theveloper.pixelplay.di.YouTubeOkHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** A ready lossless `.flac` stream returned by the private Remote Lossless Catalog broker (`200 OK`). */
data class RemoteLosslessStream(
    val isrc: String,
    val streamUrl: String,
    val mimeType: String = MIME_FLAC,
    val bitDepth: Int? = null,
    val sampleRateHz: Int? = null,
    val channels: Int? = null,
    /** Upstream headers for fetching [streamUrl] (Bearer token only on same-origin non-presigned URLs). */
    val headers: Map<String, String> = mapOf("User-Agent" to RemoteLosslessCatalogClient.USER_AGENT),
) {
    companion object {
        const val MIME_FLAC = "audio/flac"
    }
}

sealed interface RemoteLosslessResolveResult {
    data class Ready(val stream: RemoteLosslessStream) : RemoteLosslessResolveResult
    /** Broker returned `202 Accepted` (track queued on backend): fall back immediately without stalling. */
    data object Pending : RemoteLosslessResolveResult
    data object NotConfigured : RemoteLosslessResolveResult
    data object NotAvailable : RemoteLosslessResolveResult
    data object AuthFailed : RemoteLosslessResolveResult
    data class Error(val detail: String) : RemoteLosslessResolveResult
}

/**
 * Private Remote Lossless Catalog resolver.
 *
 * Calls `GET {endpoint}/v1/resolve/{isrc}` with `Authorization: Bearer <token>`:
 * - `200 OK`: validates and returns [RemoteLosslessStream] (`streamUrl` streamed & cached as raw `.flac`).
 * - `202 Accepted` or any error: returns immediately so playback falls back to the normal source without stalling.
 */
@Singleton
class RemoteLosslessCatalogClient internal constructor(
    private val configSource: RemoteLosslessCatalogConfigSource,
    sharedOkHttpClient: OkHttpClient,
    private val now: () -> Long,
) {
    @Inject
    constructor(
        settings: RemoteLosslessCatalogSettings,
        @YouTubeOkHttpClient sharedOkHttpClient: OkHttpClient,
    ) : this(
        configSource = settings,
        sharedOkHttpClient = sharedOkHttpClient,
        now = System::currentTimeMillis,
    )

    // Snappy timeouts and no redirects: never stall playback and never forward Bearer tokens across redirects.
    private val httpClient: OkHttpClient = sharedOkHttpClient.newBuilder()
        .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private data class CachedStream(val stream: RemoteLosslessStream, val expiresAtMs: Long)
    private data class AuthFailure(val configKey: Int, val untilMs: Long)

    private val positiveCache = ConcurrentHashMap<String, CachedStream>()
    private val pendingUntilMs = ConcurrentHashMap<String, Long>()
    private val notFoundUntilMs = ConcurrentHashMap<String, Long>()
    private val hostCooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val verifiedStreamUrls = ConcurrentHashMap<String, Long>()

    @Volatile
    private var lastAuthFailure: AuthFailure? = null

    /** Non-blocking check used on the playback hot path. */
    fun isConfigured(): Boolean = configSource.currentConfig().isConfigured

    /** Ensures the encrypted invite token has loaded before deciding whether to call the broker. */
    suspend fun awaitConfigured(): Boolean = configSource.loadConfig().isConfigured

    /** Current configured broker host (lowercased), if any. */
    fun configuredBrokerHost(): String? = configSource.currentConfig().endpointHost

    /** True if [url] was returned by an authenticated `200 OK` from the active broker and passed safety checks. */
    fun isVerifiedStreamUrl(url: String): Boolean {
        val expiresAt = verifiedStreamUrls[url] ?: return false
        if (now() >= expiresAt) {
            verifiedStreamUrls.remove(url)
            return false
        }
        val endpoint = configSource.currentConfig().normalizedEndpoint ?: return false
        return isSafeStreamUrl(url, endpoint)
    }

    /** Clears caches and cooldowns (called when settings change or after an upstream failure). */
    fun clearCaches() {
        positiveCache.clear()
        pendingUntilMs.clear()
        notFoundUntilMs.clear()
        hostCooldownUntilMs.clear()
        verifiedStreamUrls.clear()
        lastAuthFailure = null
    }

    /** Invalidates cached resolution for a specific [isrc] (e.g. if a signed URL expired). */
    fun invalidateIsrc(isrc: String?) {
        val normalized = BiniLyricsSource.normalizeIsrc(isrc) ?: return
        val endpoint = configSource.currentConfig().normalizedEndpoint ?: return
        val key = cacheKey(endpoint, normalized)
        positiveCache.remove(key)?.let { verifiedStreamUrls.remove(it.stream.streamUrl) }
        pendingUntilMs.remove(key)
        notFoundUntilMs.remove(key)
    }

    suspend fun resolveByIsrc(rawIsrc: String?): RemoteLosslessResolveResult = withContext(Dispatchers.IO) {
        val isrc = BiniLyricsSource.normalizeIsrc(rawIsrc) ?: return@withContext RemoteLosslessResolveResult.NotAvailable
        val config = configSource.loadConfig()
        val endpoint = config.normalizedEndpoint
        if (!config.isConfigured || endpoint == null) {
            return@withContext RemoteLosslessResolveResult.NotConfigured
        }

        val currentMs = now()
        val configHash = config.hashCode()
        lastAuthFailure?.let { authFailure ->
            if (authFailure.configKey == configHash && currentMs < authFailure.untilMs) {
                return@withContext RemoteLosslessResolveResult.AuthFailed
            }
        }

        val key = cacheKey(endpoint, isrc)
        positiveCache[key]?.let { hit ->
            if (currentMs < hit.expiresAtMs) {
                return@withContext RemoteLosslessResolveResult.Ready(hit.stream)
            }
            positiveCache.remove(key)
            verifiedStreamUrls.remove(hit.stream.streamUrl)
        }
        pendingUntilMs[key]?.let { until ->
            if (currentMs < until) return@withContext RemoteLosslessResolveResult.Pending
            pendingUntilMs.remove(key)
        }
        notFoundUntilMs[key]?.let { until ->
            if (currentMs < until) return@withContext RemoteLosslessResolveResult.NotAvailable
            notFoundUntilMs.remove(key)
        }
        hostCooldownUntilMs[endpoint]?.let { until ->
            if (currentMs < until) return@withContext RemoteLosslessResolveResult.Error("broker_cooldown")
            hostCooldownUntilMs.remove(endpoint)
        }

        val requestUrl = "$endpoint/v1/resolve/$isrc"
        val request = try {
            Request.Builder()
                .url(requestUrl)
                .get()
                .header("Authorization", "Bearer ${config.trimmedToken}")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .build()
        } catch (e: IllegalArgumentException) {
            return@withContext RemoteLosslessResolveResult.Error("invalid_request_url")
        }

        try {
            httpClient.newCall(request).awaitYouTubeResponse().use { response ->
                when (val code = response.code) {
                    200 -> {
                        val body = readBoundedBody(response)
                        if (body.isNullOrBlank()) {
                            return@withContext RemoteLosslessResolveResult.Error("empty_body")
                        }
                        val parsed = parseResolveResponse(body, isrc, endpoint, config, currentMs)
                            ?: return@withContext RemoteLosslessResolveResult.Error("invalid_response")
                        storePositive(key, parsed.stream, parsed.expiresAtMs)
                        RemoteLosslessResolveResult.Ready(parsed.stream)
                    }
                    202 -> {
                        rememberBounded(pendingUntilMs, key, currentMs + PENDING_COOLDOWN_MS, MAX_CACHE_ENTRIES)
                        RemoteLosslessResolveResult.Pending
                    }
                    401, 403 -> {
                        lastAuthFailure = AuthFailure(configHash, currentMs + AUTH_FAILURE_COOLDOWN_MS)
                        Timber.tag(TAG).w("Remote lossless broker rejected credentials (HTTP %d)", code)
                        RemoteLosslessResolveResult.AuthFailed
                    }
                    404, 410 -> {
                        rememberBounded(notFoundUntilMs, key, currentMs + NOT_FOUND_TTL_MS, MAX_CACHE_ENTRIES)
                        RemoteLosslessResolveResult.NotAvailable
                    }
                    429, in 500..599 -> {
                        hostCooldownUntilMs[endpoint] = currentMs + ERROR_COOLDOWN_MS
                        RemoteLosslessResolveResult.Error("http_$code")
                    }
                    else -> RemoteLosslessResolveResult.Error("http_$code")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            hostCooldownUntilMs[endpoint] = now() + ERROR_COOLDOWN_MS
            Timber.tag(TAG).d("Remote lossless broker unreachable (%s)", e.javaClass.simpleName)
            RemoteLosslessResolveResult.Error(e.javaClass.simpleName)
        }
    }

    private fun storePositive(key: String, stream: RemoteLosslessStream, expiresAtMs: Long) {
        if (positiveCache.size >= MAX_CACHE_ENTRIES) {
            val currentMs = now()
            positiveCache.entries.removeIf { it.value.expiresAtMs <= currentMs }
            if (positiveCache.size >= MAX_CACHE_ENTRIES) positiveCache.clear()
        }
        positiveCache[key] = CachedStream(stream, expiresAtMs)
        rememberBounded(verifiedStreamUrls, stream.streamUrl, expiresAtMs + STREAM_URL_VERIFY_GRACE_MS, MAX_CACHE_ENTRIES)
        pendingUntilMs.remove(key)
        notFoundUntilMs.remove(key)
    }

    private fun <V> rememberBounded(map: ConcurrentHashMap<String, V>, key: String, value: V, maxSize: Int) {
        if (map.size >= maxSize) map.clear()
        map[key] = value
    }

    private fun readBoundedBody(response: okhttp3.Response): String? {
        val source = response.body.source()
        source.request(MAX_RESPONSE_BYTES + 1L)
        if (source.buffer.size > MAX_RESPONSE_BYTES) return null
        return source.readUtf8()
    }

    private fun cacheKey(endpoint: String, isrc: String): String = "$endpoint|$isrc"

    private data class ParsedResolution(
        val stream: RemoteLosslessStream,
        val expiresAtMs: Long,
    )

    private fun parseResolveResponse(
        jsonText: String,
        isrc: String,
        normalizedEndpoint: String,
        config: RemoteLosslessCatalogConfig,
        currentMs: Long,
    ): ParsedResolution? {
        val root = runCatching { JsonParser.parseString(jsonText) }.getOrNull()
            ?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val payload = root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: root
        val rawUrl = payload.firstString("streamUrl", "stream_url")
            ?: root.firstString("streamUrl", "stream_url")
            ?: return null
        val resolvedUrl = resolveStreamUrl(rawUrl, normalizedEndpoint) ?: return null
        if (!isSafeStreamUrl(resolvedUrl, normalizedEndpoint)) return null

        val mimeType = payload.firstString("mimeType", "mime_type")
            ?.takeIf { it.contains("flac", ignoreCase = true) }
            ?: RemoteLosslessStream.MIME_FLAC
        val bitDepth = payload.firstInt("bitDepth", "bit_depth")?.takeIf { it in 8..32 }
        val sampleRate = payload.firstInt("sampleRate", "sample_rate", "sampleRateHz", "sample_rate_hz")
            ?.takeIf { it in 8_000..655_350 }
        val channels = payload.firstInt("channels", "channelCount", "channel_count")?.takeIf { it in 1..8 }

        val ttlExpiry = currentMs + POSITIVE_CACHE_TTL_MS
        val expiresInSec = payload.firstLong("expiresIn", "expires_in")?.takeIf { it > 0L }
        val expiresAtRaw = payload.firstLong("expiresAt", "expires_at")?.takeIf { it > 0L }
        val serverExpiry = when {
            expiresInSec != null -> currentMs + (expiresInSec * 1_000L - EXPIRY_MARGIN_MS).coerceAtLeast(10_000L)
            expiresAtRaw != null -> {
                val epochMs = if (expiresAtRaw < 10_000_000_000L) expiresAtRaw * 1_000L else expiresAtRaw
                (epochMs - EXPIRY_MARGIN_MS).takeIf { it > currentMs + 5_000L }
            }
            else -> null
        }
        val expiresAtMs = if (serverExpiry != null) minOf(ttlExpiry, serverExpiry) else ttlExpiry

        val stream = RemoteLosslessStream(
            isrc = isrc,
            streamUrl = resolvedUrl,
            mimeType = mimeType,
            bitDepth = bitDepth,
            sampleRateHz = sampleRate,
            channels = channels,
            headers = streamHeadersFor(resolvedUrl, config),
        )
        return ParsedResolution(stream, expiresAtMs)
    }

    private fun JsonObject.firstString(vararg names: String): String? {
        for (name in names) {
            val value = get(name)?.takeIf(JsonElement::isJsonPrimitive)?.asString?.trim()
            if (!value.isNullOrEmpty()) return value
        }
        return null
    }

    private fun JsonObject.firstInt(vararg names: String): Int? {
        for (name in names) {
            val el = get(name)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive ?: continue
            val parsed = runCatching { if (el.isNumber) el.asInt else el.asString.trim().toIntOrNull() }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun JsonObject.firstLong(vararg names: String): Long? {
        for (name in names) {
            val el = get(name)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive ?: continue
            val parsed = runCatching { if (el.isNumber) el.asLong else el.asString.trim().toLongOrNull() }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    companion object {
        private const val TAG = "RemoteLosslessCatalog"
        const val USER_AGENT = "PixlAudio/1.0"

        private const val CONNECT_TIMEOUT_MS = 2_500L
        private const val READ_TIMEOUT_MS = 3_500L
        private const val CALL_TIMEOUT_MS = 4_500L
        private const val MAX_RESPONSE_BYTES = 256L * 1024L

        private const val POSITIVE_CACHE_TTL_MS = 15L * 60L * 1_000L
        private const val STREAM_URL_VERIFY_GRACE_MS = 60L * 60L * 1_000L
        private const val PENDING_COOLDOWN_MS = 30L * 1_000L
        private const val NOT_FOUND_TTL_MS = 5L * 60L * 1_000L
        private const val ERROR_COOLDOWN_MS = 30L * 1_000L
        private const val AUTH_FAILURE_COOLDOWN_MS = 5L * 60L * 1_000L
        private const val EXPIRY_MARGIN_MS = 30L * 1_000L
        private const val MAX_CACHE_ENTRIES = 256

        private val PRESIGNED_QUERY_KEYS = setOf(
            "x-amz-signature",
            "x-amz-credential",
            "x-goog-signature",
            "signature",
            "sig",
            "token",
        )

        /** Resolves an absolute or broker-relative `streamUrl` against [normalizedEndpoint]. */
        internal fun resolveStreamUrl(rawUrl: String, normalizedEndpoint: String): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
            if (trimmed.startsWith("/")) {
                val base = normalizedEndpoint.toHttpUrlOrNull() ?: return null
                return base.resolve(trimmed)?.toString()
            }
            return trimmed
        }

        /**
         * Validates a `streamUrl` returned by [normalizedEndpoint]:
         * - Public brokers must return HTTPS URLs pointing to public hosts (prevents SSRF into LAN/loopback).
         * - Self-hosted local/private brokers may return URLs on that same local/private host (HTTP or HTTPS)
         *   or public HTTPS URLs (e.g. presigned R2/S3 storage).
         */
        internal fun isSafeStreamUrl(streamUrl: String, normalizedEndpoint: String): Boolean {
            val endpoint = CloudConfig.normalizedBrokerEndpoint(normalizedEndpoint)?.toHttpUrlOrNull() ?: return false
            val target = streamUrl.toHttpUrlOrNull() ?: return false
            if (target.username.isNotEmpty() || target.password.isNotEmpty()) return false

            val targetHost = target.host.lowercase(Locale.ROOT)
            val endpointHost = endpoint.host.lowercase(Locale.ROOT)
            val targetIsLocal = CloudStreamSecurity.isLocalOrPrivateHost(targetHost)
            val endpointIsLocal = CloudStreamSecurity.isLocalOrPrivateHost(endpointHost)

            if (targetIsLocal) {
                // Only allow local/private stream URLs when the user explicitly configured that same local broker host.
                return endpointIsLocal && targetHost == endpointHost && (target.scheme == "http" || target.scheme == "https")
            }
            return target.scheme == "https" && '.' in targetHost && !targetHost.startsWith('.') && !targetHost.endsWith('.')
        }

        /**
         * Upstream headers for fetching [streamUrl]: attaches the Bearer Invite Token ONLY when
         * [streamUrl] shares the exact `(scheme, host, port)` of the configured broker and carries no
         * presigned query parameters (so tokens never leak to third-party CDNs/R2/S3 and never clash
         * with S3/R2 query signatures).
         */
        internal fun streamHeadersFor(
            streamUrl: String,
            config: RemoteLosslessCatalogConfig,
        ): Map<String, String> {
            val baseHeaders = linkedMapOf("User-Agent" to USER_AGENT)
            val endpointUrl = config.normalizedEndpoint?.toHttpUrlOrNull() ?: return baseHeaders
            val targetUrl = streamUrl.toHttpUrlOrNull() ?: return baseHeaders
            val sameOrigin = targetUrl.scheme.equals(endpointUrl.scheme, ignoreCase = true) &&
                targetUrl.host.equals(endpointUrl.host, ignoreCase = true) &&
                targetUrl.port == endpointUrl.port
            val hasPresignedParam = targetUrl.queryParameterNames.any { it.lowercase(Locale.ROOT) in PRESIGNED_QUERY_KEYS }
            if (sameOrigin && !hasPresignedParam && config.trimmedToken.isNotEmpty()) {
                baseHeaders["Authorization"] = "Bearer ${config.trimmedToken}"
            }
            return baseHeaders
        }
    }
}

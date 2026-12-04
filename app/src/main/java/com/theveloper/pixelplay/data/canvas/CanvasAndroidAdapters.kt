package com.theveloper.pixelplay.data.canvas

import android.content.Context
import com.theveloper.pixelplay.data.database.AnimatedCoverDao
import com.theveloper.pixelplay.data.database.AnimatedCoverEntity
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** [CanvasHttp] over OkHttp. Bodies are small (a JSON reply, an HTML page, one script bundle). */
class OkHttpCanvasHttp(private val client: OkHttpClient) : CanvasHttp {
    override suspend fun get(url: String, headers: Map<String, String>): CanvasHttp.Response {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.get().build()
        val call = client.newCall(request)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: okhttp3.Response) {
                    val result = runCatching { response.use { CanvasHttp.Response(it.code, it.body.string()) } }
                    result.fold(
                        onSuccess = { if (cont.isActive) cont.resume(it) },
                        onFailure = { if (cont.isActive) cont.resumeWithException(it) },
                    )
                }
            })
        }
    }
}

/** [CanvasCacheStore] over the `animated_cover_cache` table. */
class RoomCanvasCacheStore(private val dao: AnimatedCoverDao) : CanvasCacheStore {
    override suspend fun get(isrc: String): CachedCanvas? = dao.get(isrc)?.let {
        CachedCanvas(
            isrc = it.isrc,
            sourceId = it.sourceId,
            found = it.found,
            videoUrl = it.videoUrl,
            shape = CanvasShape.fromStorageKey(it.shape),
            previewFrameUrl = it.previewFrameUrl,
            backgroundHex = it.backgroundHex,
            resolvedAtMs = it.resolvedAt,
            expiresAtMs = it.expiresAt,
            cachedVariantUrl = it.cachedVariantUrl,
        )
    }

    override suspend fun put(entry: CachedCanvas) = dao.upsert(
        AnimatedCoverEntity(
            isrc = entry.isrc,
            sourceId = entry.sourceId,
            found = entry.found,
            videoUrl = entry.videoUrl,
            shape = entry.shape?.storageKey,
            previewFrameUrl = entry.previewFrameUrl,
            backgroundHex = entry.backgroundHex,
            resolvedAt = entry.resolvedAtMs,
            expiresAt = entry.expiresAtMs,
            cachedVariantUrl = entry.cachedVariantUrl,
        )
    )

    override suspend fun delete(isrc: String) = dao.delete(isrc)

    override suspend fun deleteExpired(nowMs: Long) = dao.deleteExpired(nowMs)

    override suspend fun markVideoCached(isrc: String, variantUrl: String?) = dao.setCachedVariant(isrc, variantUrl)
}

/** Keeps the scraped web token (and its expiry) in a small private preferences file. */
class PrefsCanvasTokenStore(context: Context) : CanvasTokenStore {
    private val prefs by lazy { context.getSharedPreferences(FILE, Context.MODE_PRIVATE) }

    override fun load(): CanvasTokenStore.Stored? {
        val token = prefs.getString(KEY_TOKEN, null) ?: return null
        val exp = prefs.getLong(KEY_EXP, 0L)
        return if (exp > 0L) CanvasTokenStore.Stored(token, exp) else null
    }

    override fun save(stored: CanvasTokenStore.Stored?) {
        prefs.edit().apply {
            if (stored == null) {
                remove(KEY_TOKEN)
                remove(KEY_EXP)
            } else {
                putString(KEY_TOKEN, stored.token)
                putLong(KEY_EXP, stored.expiresAtSec)
            }
        }.apply()
    }

    private companion object {
        const val FILE = "animated_covers"
        const val KEY_TOKEN = "catalog_web_token"
        const val KEY_EXP = "catalog_web_token_exp"
    }
}

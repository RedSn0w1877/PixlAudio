package com.theveloper.pixelplay.data.canvas

/**
 * Recorded replies under `src/test/resources/canvas/` (live catalog, 2026-12-03; see
 * handoff/2026-12-03-live-canvas.md) and fakes the pipeline runs against.
 */
internal object CanvasFixtures {
    fun text(name: String): String =
        requireNotNull(CanvasFixtures::class.java.getResourceAsStream("/canvas/$name")) { "missing fixture $name" }
            .use { it.readBytes().toString(Charsets.UTF_8) }

    /** The AMPWebPlay token in web_player_bundle.js expires at this second (2027-02-10). */
    const val WEB_TOKEN_EXP = 1802212378L

    /** "now" in the tests: 2026-12-03, well before [WEB_TOKEN_EXP]. */
    const val NOW_SEC = 1796328000L

    /** The tall motion video of "you seem pretty sad for a girl so in love" (the cure, USUG12601729). */
    const val FOUND_TALL_VIDEO =
        "https://mvod.itunes.apple.com/itunes-assets/HLSVideo211/v4/bd/e4/6a/bde46aad-a50d-d29d-ef83-a986019c38d0/P1327674764_default.m3u8"
}

/** A [CanvasHttp] that answers from a routing function and records every request. */
internal class FakeCanvasHttp(private val route: (url: String, headers: Map<String, String>, call: Int) -> CanvasHttp.Response) : CanvasHttp {
    val requests = ArrayList<Pair<String, Map<String, String>>>()

    override suspend fun get(url: String, headers: Map<String, String>): CanvasHttp.Response {
        requests += url to headers
        return route(url, headers, requests.size)
    }

    fun catalogRequests() = requests.filter { it.first.contains("/v1/catalog/") }
    fun scrapeRequests() = requests.filter { it.first.startsWith(CatalogTokenProvider.WEB_PLAYER_ORIGIN) }
}

internal class MemoryTokenStore(var stored: CanvasTokenStore.Stored? = null) : CanvasTokenStore {
    override fun load(): CanvasTokenStore.Stored? = stored
    override fun save(stored: CanvasTokenStore.Stored?) {
        this.stored = stored
    }
}

internal class MemoryCacheStore : CanvasCacheStore {
    val rows = HashMap<String, CachedCanvas>()

    override suspend fun get(isrc: String): CachedCanvas? = rows[isrc]
    override suspend fun put(entry: CachedCanvas) {
        rows[entry.isrc] = entry
    }
    override suspend fun delete(isrc: String) {
        rows.remove(isrc)
    }
    override suspend fun deleteExpired(nowMs: Long) {
        rows.values.removeAll { it.expiresAtMs <= nowMs }
    }
    override suspend fun markVideoCached(isrc: String, variantUrl: String?) {
        rows[isrc]?.let { rows[isrc] = it.copy(cachedVariantUrl = variantUrl) }
    }
}

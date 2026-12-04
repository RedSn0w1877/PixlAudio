package com.theveloper.pixelplay.data.canvas

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable

/**
 * The real pipeline against the live services, end to end, from a PC: token scrape, ISRC search,
 * catalog lookup, master playlist, rendition pick (at the full-bleed size of a 1080 x 2400 phone),
 * the variant playlist and its first segment. Same classes the app runs ([OkHttpCanvasHttp] over a
 * plain OkHttp client, as CanvasModule builds it). Off by default (CI never calls out);
 * run with `PIXL_LIVE_CANVAS=1 ./gradlew :app:testDebugUnitTest --tests "*CanvasLiveCheck"`.
 */
@EnabledIfEnvironmentVariable(named = "PIXL_LIVE_CANVAS", matches = "1")
class CanvasLiveCheck {

    private val client = OkHttpClient.Builder().followRedirects(true).build()
    private val http = OkHttpCanvasHttp(client)
    private val tokens = CatalogTokenProvider(http, MemoryTokenStore(), configuredToken = "")
    private val resolver = CanvasResolver(listOf(CatalogCanvasSource(http, tokens)), MemoryCacheStore())
    private val search = CatalogIsrcSearch(http, tokens)

    @Test
    fun `five isrcs end to end`() = runBlocking {
        val isrcs = linkedMapOf(
            "USUG12601729" to "fixture: found",
            "USRC12601916" to "fixture: no motion art",
            "USUG11904206" to "Blinding Lights",
        )
        for ((title, artist, ms) in listOf(
            Triple("Espresso", "Sabrina Carpenter", 175_459L),
            Triple("BIRDS OF A FEATHER", "Billie Eilish", 210_373L),
            Triple("Anti-Hero", "Taylor Swift", 200_690L),
        )) {
            when (val r = search.find(title, artist, ms)) {
                is CatalogIsrcSearch.Result.Found -> isrcs[r.isrc] = "search: $title"
                else -> println("SEARCH $title / $artist -> $r")
            }
        }
        println("TOKEN failure: ${tokens.lastFailure}")
        var moving = 0
        for ((isrc, label) in isrcs) {
            val res = resolver.resolve(isrc)
            val cover = res.cover
            if (cover == null) {
                println("$isrc ($label): ${res.lookup}")
                continue
            }
            val master = http.get(cover.videoUrl)
            val variants = HlsVariantPicker.parse(master.body, cover.videoUrl).filter { CatalogCanvasSource.isAllowedMediaUrl(it.url) }
            val target = com.theveloper.pixelplay.presentation.components.player.PlayerFullBleed.videoShortSidePx(1080, 2400, cover.shape.aspect)
            val pick = HlsVariantPicker.pick(variants, target)
            val media = pick?.let { http.get(it.url) }
            val firstSegment = media?.body?.lineSequence()?.firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                ?: media?.body?.let { Regex("""#EXT-X-MAP:URI="([^"]+)"""").find(it)?.groupValues?.get(1) }
            val segmentUrl = firstSegment?.let { seg -> pick?.let { HlsVariantPicker.resolve(it.url, seg) } }
            val segmentCode = segmentUrl?.let { url ->
                client.newCall(Request.Builder().url(url).header("Range", "bytes=0-1023").build()).execute().use { it.code }
            }
            if (segmentCode in 200..299) moving++
            println(
                "$isrc ($label): ${cover.shape} master ${master.code}, ${variants.size} variants, " +
                    "picked ${pick?.width}x${pick?.height} @ ${pick?.bandwidth} for $target px, media ${media?.code}, first segment $segmentCode"
            )
        }
        assertTrue(moving >= 2, "only $moving covers reached a playable segment")
    }
}

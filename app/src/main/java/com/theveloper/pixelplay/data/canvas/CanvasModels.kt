package com.theveloper.pixelplay.data.canvas

/**
 * Animated covers ("live canvas"): a short, silent, looping video that stands in for a song's still
 * cover in the full player. Pure Kotlin, no Android, so the whole pipeline is unit-tested.
 *
 * The pipeline is: a song's ISRC -> [CanvasResolver] (cache, then each [CanvasSource] in turn) ->
 * an [AnimatedCover] (an HLS master playlist) -> [HlsVariantPicker] picks one rendition -> a muted
 * looping player in the UI. Anything that fails anywhere leaves the still cover on screen.
 *
 * Never name the source in user-visible text (see handoff/2026-12-03-live-canvas.md).
 */

/** The shape of the motion video. Tall is 3:4 (portrait phones), square is 1:1. */
enum class CanvasShape(val storageKey: String, val aspect: Float) {
    TALL("tall", 3f / 4f),
    SQUARE("square", 1f);

    companion object {
        fun fromStorageKey(key: String?): CanvasShape? = entries.firstOrNull { it.storageKey == key }
    }
}

/** One animated cover, as a source found it. URLs only; nothing is downloaded here. */
data class AnimatedCover(
    /** [CanvasSource.id] of the source that found it. */
    val sourceId: String,
    /** HLS master playlist of the motion video. */
    val videoUrl: String,
    val shape: CanvasShape,
    /** A still of the video's first frame, as a URL template with `{w}` and `{h}`; may be null. */
    val previewFrameUrl: String? = null,
    /** Background colour the source gives for the frame, `RRGGBB`, or null. */
    val backgroundHex: String? = null,
)

/** What one source said about one ISRC. */
sealed interface CanvasLookup {
    data class Found(val cover: AnimatedCover) : CanvasLookup

    /** The source answered and has nothing: the song isn't there, or it has no motion art. */
    data class NotFound(val reason: Reason) : CanvasLookup

    /** The source could not answer (network, token, unexpected reply). Never cached. */
    data class Failed(val message: String) : CanvasLookup

    enum class Reason { NO_MATCH, NO_MOTION_ART }
}

/** A swappable place animated covers come from (like YouTubeStreamResolver's strategies). */
interface CanvasSource {
    /** Short stable id, stored in the cache and shown in Developer mode. */
    val id: String

    suspend fun lookup(isrc: String): CanvasLookup
}

/** What [CanvasResolver.resolve] hands back: the answer plus where it came from, for diagnostics. */
data class CanvasResolution(
    val isrc: String,
    val lookup: CanvasLookup,
    /** True when the answer came from the cache (no network). */
    val cacheHit: Boolean,
    /** The variant playlist whose segments are already in the video cache, if any. */
    val cachedVariantUrl: String? = null,
) {
    val cover: AnimatedCover? get() = (lookup as? CanvasLookup.Found)?.cover
}

/** Minimal HTTP seam so sources and the token scraper run against recorded fixtures in tests. */
interface CanvasHttp {
    class Response(val code: Int, val body: String)

    /** GET [url] with [headers]; throws on transport errors (callers turn that into [CanvasLookup.Failed]). */
    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): Response
}

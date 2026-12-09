package com.theveloper.pixelplay.data.canvas

/**
 * Picks one rendition from an HLS master playlist, so the player loads a single variant playlist
 * (fast start, no bitrate switching, and the same variant the prefetch cached).
 *
 * Rule: among H.264 (`avc1`, decodes everywhere) renditions, the cheapest one whose shorter side
 * covers [targetShortSidePx] (the drawn short side in pixels): sharp, and no bigger than needed. When
 * none is that large, the cheapest of the largest (sizes within [SAME_SIZE_TOLERANCE] count as equal). HEVC is used only when a playlist has no H.264 at all.
 */
object HlsVariantPicker {

    data class Variant(
        val url: String,
        val width: Int,
        val height: Int,
        val bandwidth: Long,
        val codecs: String,
    ) {
        val shortSide: Int get() = minOf(width, height)
        val isAvc: Boolean get() = codecs.contains("avc1", ignoreCase = true)
    }

    /** Short sides this close (fraction) count as the same size, so the cheaper one wins. */
    const val SAME_SIZE_TOLERANCE = 0.02f

    private val ATTRIBUTE = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")

    /** The `#EXT-X-STREAM-INF` renditions of [master], with relative URIs resolved against [masterUrl]. */
    fun parse(master: String, masterUrl: String): List<Variant> {
        val lines = master.lineSequence().map { it.trim() }.toList()
        val out = ArrayList<Variant>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = HashMap<String, String>()
                ATTRIBUTE.findAll(line.substringAfter(':')).forEach { m ->
                    attrs[m.groupValues[1]] = m.groupValues[2].trim('"')
                }
                var j = i + 1
                while (j < lines.size && (lines[j].isEmpty() || lines[j].startsWith("#"))) j++
                val uri = lines.getOrNull(j)
                val resolution = attrs["RESOLUTION"]?.split('x')
                val w = resolution?.getOrNull(0)?.toIntOrNull()
                val h = resolution?.getOrNull(1)?.toIntOrNull()
                if (uri != null && w != null && h != null) {
                    out += Variant(
                        url = resolve(masterUrl, uri),
                        width = w,
                        height = h,
                        bandwidth = attrs["BANDWIDTH"]?.toLongOrNull() ?: Long.MAX_VALUE,
                        codecs = attrs["CODECS"].orEmpty(),
                    )
                }
                i = j + 1
            } else {
                i++
            }
        }
        return out
    }

    fun pick(variants: List<Variant>, targetShortSidePx: Int): Variant? {
        if (variants.isEmpty()) return null
        val pool = variants.filter { it.isAvc }.ifEmpty { variants }
        // "Sharp enough" and "same size" both allow [SAME_SIZE_TOLERANCE]: the player draws a tall
        // video 1080 px wide on a 1080 px phone, and a 1078x1438 at 4 Mbps must win over a
        // 1080x1440 at 14 Mbps there (both seen live on 2026-12-04).
        val sharp = pool.filter { it.shortSide >= targetShortSidePx * (1f - SAME_SIZE_TOLERANCE) }
        return if (sharp.isNotEmpty()) {
            val smallest = sharp.minOf { it.shortSide }
            sharp.filter { it.shortSide <= smallest * (1f + SAME_SIZE_TOLERANCE) }
                .minWith(compareBy<Variant> { it.bandwidth }.thenBy { it.shortSide })
        } else {
            // None is sharp enough: the cheapest of the largest. "Largest" allows [SAME_SIZE_TOLERANCE], so a 1080x1440 at 14 Mbps never wins
            // over a 1078x1438 at 4 Mbps (seen live on 2026-12-04).
            val largest = pool.maxOf { it.shortSide }
            pool.filter { it.shortSide >= largest * (1f - SAME_SIZE_TOLERANCE) }
                .minWith(compareBy<Variant> { it.bandwidth }.thenBy { -it.shortSide })
        }
    }

    internal fun resolve(base: String, uri: String): String = when {
        uri.startsWith("https://") || uri.startsWith("http://") -> uri
        uri.startsWith("/") -> base.substringBefore("://") + "://" + base.substringAfter("://").substringBefore('/') + uri
        else -> base.substringBeforeLast('/') + "/" + uri
    }
}

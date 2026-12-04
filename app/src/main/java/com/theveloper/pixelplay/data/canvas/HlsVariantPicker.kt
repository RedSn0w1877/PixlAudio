package com.theveloper.pixelplay.data.canvas

/**
 * Picks one rendition from an HLS master playlist, so the player loads a single variant playlist
 * (fast start, no bitrate switching, and the same variant the prefetch cached).
 *
 * Rule: among H.264 (`avc1`, decodes everywhere) renditions, the cheapest one whose shorter side
 * covers [targetShortSidePx] (the card's width in pixels): sharp, and no bigger than needed. When
 * none is that large, the largest there is. HEVC is used only when a playlist has no H.264 at all.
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
        val sharp = pool.filter { it.shortSide >= targetShortSidePx }
        return if (sharp.isNotEmpty()) {
            sharp.minWith(compareBy<Variant> { it.shortSide }.thenBy { it.bandwidth })
        } else {
            pool.maxWith(compareBy<Variant> { it.shortSide }.thenBy { -it.bandwidth })
        }
    }

    internal fun resolve(base: String, uri: String): String = when {
        uri.startsWith("https://") || uri.startsWith("http://") -> uri
        uri.startsWith("/") -> base.substringBefore("://") + "://" + base.substringAfter("://").substringBefore('/') + uri
        else -> base.substringBeforeLast('/') + "/" + uri
    }
}

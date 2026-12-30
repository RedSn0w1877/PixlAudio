package com.theveloper.pixelplay.data.stream

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * In the coroutine context of a lookup whose answer goes on in the middle of a YouTube file: only that same file will
 * do. The bytes of another one, even of the same song, would be noise at that spot.
 */
internal class SameFile(val itag: Int, val lengthBytes: Long?) : AbstractCoroutineContextElement(SameFile) {
    companion object Key : CoroutineContext.Key<SameFile> {
        /** The file at [url], or null when its address doesn't name one (every host but YouTube's). */
        fun at(url: String): SameFile? =
            StreamItag.fromUrl(url)?.let { SameFile(it, StreamItag.contentLengthFromUrl(url)) }
    }

    /** The itag alone can stand for two files: a song's plain edition and its volume-levelled one. */
    fun matches(itag: Int, lengthBytes: Long?): Boolean =
        itag == this.itag && (lengthBytes == null || this.lengthBytes == null || lengthBytes == this.lengthBytes)

    fun isAt(url: String): Boolean =
        StreamItag.fromUrl(url)?.let { matches(it, StreamItag.contentLengthFromUrl(url)) } == true
}

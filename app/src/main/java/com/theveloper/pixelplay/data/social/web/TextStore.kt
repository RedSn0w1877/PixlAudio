package com.theveloper.pixelplay.data.social.web

import android.util.AtomicFile
import java.io.File
import timber.log.Timber

/** One small text kept across process death. Calls block; use them off the main thread. */
interface TextStore {
    fun read(): String?
    fun write(text: String)
    fun clear()
}

/** [TextStore] in a file that is either the old or the new text, never half of one. */
class FileTextStore(file: File) : TextStore {
    private val atomic = AtomicFile(file)

    @Synchronized
    override fun read(): String? = runCatching {
        // readFully() also recovers the backup of an interrupted write.
        String(atomic.readFully(), Charsets.UTF_8)
    }.getOrNull()

    @Synchronized
    override fun write(text: String) {
        val stream = runCatching { atomic.startWrite() }.getOrElse {
            Timber.w(it, "friends cache not written")
            return
        }
        try {
            stream.write(text.toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            Timber.w(e, "friends cache not written")
        }
    }

    @Synchronized
    override fun clear() = atomic.delete()
}

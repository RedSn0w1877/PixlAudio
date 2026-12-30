package com.theveloper.pixelplay.data.youtube

import timber.log.Timber

/**
 * The anonymous identity (`visitorData`) that every YouTube request without an account carries.
 *
 * YouTube decides per identity how much audio it hands out. Most get whole songs; about one in eight gets only the
 * first MiB of every song, roughly a minute, and HTTP 403 from there on, whatever the song or the User-Agent. A new
 * identity is served in full at once (measured on 2026-12-23 with [InnerTubeContexts.VISIONOS]).
 *
 * The app used to keep one identity for as long as it ran, so one unlucky start meant that every song died after a
 * minute and playback ran through the queue. An identity that is turned down is now replaced.
 *
 * [fetch] asks YouTube for a new one. It may block, and runs one at a time.
 */
class AnonymousSessions(
    private val fetch: () -> String?,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
) {
    /** [number] names the identity within this process, so the identity itself is never passed around or logged. */
    class Session internal constructor(val number: Int, val visitorData: String)

    private val lock = Any()

    @Volatile
    private var active: Session? = null

    @Volatile
    private var failedAtMs: Long? = null

    private var issued = 0
    private val replacedAtMs = ArrayDeque<Long>()

    /** The identity to use now, asked for on the first call. Null when YouTube can't be reached. */
    fun current(): Session? {
        active?.let { return it }
        if (justFailed()) return null
        return synchronized(lock) { active ?: if (justFailed()) null else issue() }
    }

    fun isCurrent(number: Int): Boolean = active?.number == number

    /**
     * Audio asked for with identity [number] was turned down. True when asking again can help, because another
     * identity is in use now. Many songs report the same one: only the first report replaces it.
     */
    fun replace(number: Int): Boolean {
        if (isReplaced(number)) return true
        return synchronized(lock) {
            if (isReplaced(number)) return@synchronized true
            val nowMs = now()
            replacedAtMs.removeAll { nowMs - it !in 0L..WINDOW_MS }
            // Turned down this often, it isn't about the identity.
            if (replacedAtMs.size >= MAX_IN_WINDOW || justFailed()) return@synchronized false
            val session = issue() ?: return@synchronized false
            replacedAtMs.addLast(nowMs)
            log("the anonymous session was turned down and replaced (now number ${session.number})")
            true
        }
    }

    private fun isReplaced(number: Int): Boolean = active.let { it != null && it.number != number }

    /** A failed request isn't repeated by every caller: each would wait out the same dead connection in turn. */
    private fun justFailed(): Boolean = failedAtMs?.let { now() - it in 0L until RETRY_AFTER_MS } == true

    private fun issue(): Session? {
        val visitorData = try {
            fetch()?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Timber.w("No anonymous YouTube session: %s", e.javaClass.simpleName)
            // Offline it fails at once: nobody is spared a wait, and the network may be back any moment.
            if (e is java.net.UnknownHostException || e is java.net.ConnectException) return null
            null
        }
        if (visitorData == null) {
            failedAtMs = now()
            return null
        }
        failedAtMs = null
        return Session(++issued, visitorData).also { active = it }
    }

    companion object {
        const val RETRY_AFTER_MS = 30_000L
        const val WINDOW_MS = 10L * 60_000L
        const val MAX_IN_WINDOW = 6
    }
}

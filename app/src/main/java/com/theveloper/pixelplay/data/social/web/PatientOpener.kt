package com.theveloper.pixelplay.data.social.web

/**
 * Opens something that can fail for a moment and is fine a little later (the Android Keystore right after an unlock, or
 * under load). A failure is never the final word for the whole run: later calls try again, ever less often, and only
 * after [ROUNDS] rounds in vain is it taken for broken ([gaveUp]). Pure but for [open] and [pause].
 */
internal class PatientOpener<T : Any>(
    private val open: () -> T,
    private val pause: (Long) -> Unit,
    private val now: () -> Long,
    private val onFailure: (Exception) -> Unit = {},
) {
    private var opened: T? = null
    private var rounds = 0
    private var retryAtMs = 0L

    @get:Synchronized
    val gaveUp: Boolean get() = opened == null && rounds >= ROUNDS

    /** Null when it can't be opened right now. */
    @Synchronized
    fun get(): T? {
        opened?.let { return it }
        if (rounds >= ROUNDS || (rounds > 0 && now() < retryAtMs)) return null
        repeat(TRIES) { attempt ->
            if (attempt > 0) pause(BETWEEN_TRIES_MS)
            try {
                return open().also { opened = it }
            } catch (e: Exception) {
                onFailure(e)
            }
        }
        retryAtMs = now() + (FIRST_WAIT_MS shl rounds)
        rounds++
        return null
    }

    companion object {
        const val ROUNDS = 6
        const val TRIES = 2
        const val BETWEEN_TRIES_MS = 120L
        const val FIRST_WAIT_MS = 3_000L
    }
}

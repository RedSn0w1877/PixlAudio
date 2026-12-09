package com.theveloper.pixelplay.data.service.player

import com.theveloper.pixelplay.brain.EndReason

/**
 * Which play ends with `EndReason.ERROR` in the event log (docs/brain-spec.md, 4.1).
 *
 * It used to be one flag, set by the player error and spent by the NEXT end reason the service worked out, whatever it was
 * for. The service works one out on every player event, also when the song did not change (the IDLE state right after the
 * error, a pause), so the flag was usually spent on the failed song's own update and lost: the play that failed and
 * stopped was then logged as `pickedOther` or `next` when the listener moved on, never as an error. And a song that was
 * retried and then played on was logged as an error all the same.
 *
 * Now the mark belongs to the song that failed: it is spent only when THAT play ends, and taken back when the song is heard
 * again after a retry (it recovered: not an error). Pure, so it is unit-tested.
 */
class PlayErrorMarker {
    // The failed item's media id; "" when the player did not say which item failed (applies to whatever ends next).
    private var failedId: String? = null

    val isPending: Boolean get() = failedId != null

    /** The player failed on [mediaId]. */
    fun onError(mediaId: String?) {
        failedId = mediaId.orEmpty()
    }

    /** [mediaId] is audible: a song that failed and was retried recovered, so its play is not an error. */
    fun onAudible(mediaId: String?) {
        val failed = failedId ?: return
        if (failed.isEmpty() || failed == mediaId) failedId = null
    }

    /**
     * A play of [mediaId] begins (after the previous one's [endReason]). A mark the ending play did not take (the failed
     * song never had a play open) must not land on a later play of another song: it is dropped.
     */
    fun onPlayStarted(mediaId: String?) {
        val failed = failedId ?: return
        if (failed != mediaId) failedId = null
    }

    /**
     * The end reason of the play of [endingId] that is ending now for [reason]: `ERROR` when that play is the one that
     * failed (the mark is spent), else [reason]. Call it only when a play really ends, never for an update of the same song.
     */
    fun endReason(reason: Int, endingId: String?): Int {
        val failed = failedId ?: return reason
        if (failed.isNotEmpty() && endingId != null && failed != endingId) return reason
        failedId = null
        return EndReason.ERROR
    }
}

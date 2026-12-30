package com.theveloper.pixelplay.data.spotify.mirror

/** Where the silent Spotify player stands ([MirrorEngine.state]). */
enum class MirrorState {
    /** The switch is off. */
    OFF,
    /** On its way to playing the current song: page loading, or the song just asked for. */
    STARTING,
    /** On, with nothing to do (nothing plays, no Spotify match, mobile data, private session...). */
    READY,
    /** Spotify confirmed it plays PixlAudio's song. */
    PLAYING,
    /** PixlAudio is paused; the silent player holds the same song, paused. */
    PAUSED,
    /** The listener uses Spotify itself: hands off until that stops. */
    YIELDED,
    /** Something broke; the next attempt is scheduled. */
    RECOVERING,
    /** Spotify needs one more sign-in. */
    NEEDS_RECONNECT,
    /** Silence was broken, or this phone or account can't do it. */
    UNAVAILABLE
}

/** Why a page stopped being usable. */
enum class PageFailure {
    /** The page, the SDK script or the SDK's connection did not come up, or the renderer died. */
    BROKEN,
    /** Spotify refused the sign-in the page was given. */
    AUTH,
    /** Not a Premium account. */
    ACCOUNT,
    /** This WebView can't prove silence. */
    UNSUPPORTED
}

/** How one attempt to start a song ended. */
sealed interface StartOutcome {
    data object Accepted : StartOutcome
    /** Spotify plays on another device of this account. */
    data object BusyElsewhere : StartOutcome
    /** Spotify no longer knows the silent player. */
    data object PlayerLost : StartOutcome
    data class RateLimited(val retryAfterMs: Long) : StartOutcome
    /** [songAtFault]: Spotify answered and refused this song (4xx), rather than being unreachable. */
    data class Failed(val songAtFault: Boolean) : StartOutcome
    data object NeedsReconnect : StartOutcome
    data object NotPremium : StartOutcome
}

/** What Spotify plays apart from the silent player. */
enum class ElsewhereAnswer { PLAYING, NOTHING, UNKNOWN }

enum class AuthRefresh { OK, UNREACHABLE, SIGNED_OUT }

/**
 * Everything that can happen to the mirror. Events that come from a page, a start or a check carry
 * the number they were created with; [MirrorEngine] ignores the ones that are no longer current.
 */
sealed interface MirrorEvent {
    /**
     * [wanted]: the switch is on. [allowed]: nothing blocks sharing right now. [grant] changes
     * whenever the Spotify sign-in changes, which clears an earlier "reconnect" verdict.
     */
    data class Gate(val wanted: Boolean, val allowed: Boolean, val missingPermission: Boolean, val grant: Int) : MirrorEvent

    /** The local player, on every play, pause, song change, seek and speed change. */
    data class Local(
        val songId: String?,
        val playing: Boolean,
        val positionMs: Long,
        val durationMs: Long = 0L,
        val speed: Float = 1f,
    ) : MirrorEvent

    /** [uri] null: Spotify doesn't have this song. */
    data class Resolved(val songId: String, val uri: String?) : MirrorEvent
    data class ResolveFailed(val songId: String) : MirrorEvent

    data class PageReady(val page: Int, val deviceId: String) : MirrorEvent
    data class PageNotReady(val page: Int) : MirrorEvent
    data class PageFailed(val page: Int, val failure: PageFailure, val note: String = "") : MirrorEvent
    data class AuthRefreshed(val page: Int, val result: AuthRefresh) : MirrorEvent

    data class Remote(
        val page: Int,
        val uri: String?,
        val linkedUri: String?,
        val paused: Boolean,
        val positionMs: Long,
        val durationMs: Long = 0L,
        /** Spotify's own title of [uri]. */
        val title: String? = null,
    ) : MirrorEvent

    /** The silent player is no longer Spotify's active player. */
    data class RemoteGone(val page: Int) : MirrorEvent

    data class Started(val attempt: Int, val outcome: StartOutcome) : MirrorEvent
    data class Elsewhere(val check: Int, val answer: ElsewhereAnswer) : MirrorEvent

    /** One frame's report. [clockMs]: where its playing elements are, added up ([MediaClock]); null when it didn't say. */
    data class Silence(val page: Int, val playing: Int, val loud: Int, val clockMs: Long? = null) : MirrorEvent
    /** The page runs without silence.js. */
    data object GuardMissing : MirrorEvent

    data object NetworkChanged : MirrorEvent
    /** The self-test borrows the account's player: the mirror stays away while it is on. */
    data class Suspend(val on: Boolean) : MirrorEvent
    /** The playback service is gone. */
    data object Shutdown : MirrorEvent
    /** [MirrorEngine.nextWakeAtMs] came. */
    data object Tick : MirrorEvent
}

/** What the runtime ([SpotifyMirror]) must do, in order. */
sealed interface MirrorEffect {
    data class StartPage(val page: Int) : MirrorEffect
    data class StopPage(val page: Int) : MirrorEffect
    data class RefreshAuth(val page: Int) : MirrorEffect
    /** Find the song's Spotify URI (cache, then search); answered by Resolved or ResolveFailed. */
    data class Resolve(val songId: String) : MirrorEffect
    /** Check that Spotify is free, then play [uri] on [deviceId]; answered by Started. */
    data class Start(val attempt: Int, val deviceId: String, val uri: String) : MirrorEffect
    data class Pause(val page: Int) : MirrorEffect
    data class Resume(val page: Int, val positionMs: Long) : MirrorEffect
    data class Seek(val page: Int, val positionMs: Long) : MirrorEffect
    /** Ask every frame for a silence report and, with [poll], the player for its position. */
    data class Beat(val page: Int, val poll: Boolean) : MirrorEffect
    /** Ask Spotify what plays; answered by Elsewhere. */
    data class CheckElsewhere(val check: Int) : MirrorEffect
}

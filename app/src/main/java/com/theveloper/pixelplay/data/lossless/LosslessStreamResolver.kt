package com.theveloper.pixelplay.data.lossless

import android.net.Uri
import androidx.media3.common.MediaItem
import com.theveloper.pixelplay.data.database.SpotifySongEntity
import com.theveloper.pixelplay.data.service.player.DolbyAtmosRoutingPolicy
import com.theveloper.pixelplay.data.stream.CloudStreamSecurity
import io.ktor.client.HttpClient
import java.util.Base64
import java.util.Locale

/**
 * Selects how PixlAudio resolves lossless FLAC streams:
 * - [ON_DEVICE] (default): resolves directly on-device via Ktor and pluggable [LosslessCatalogAdapter]s
 *   with zero external backend servers required.
 * - [REMOTE_BROKER]: optional opt-in mode that queries the user's self-hosted `lossless-broker` HTTP server.
 */
enum class LosslessResolutionMode {
    ON_DEVICE,
    REMOTE_BROKER;

    companion object {
        val DEFAULT: LosslessResolutionMode = ON_DEVICE

        fun fromStoredName(raw: String?): LosslessResolutionMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/**
 * Track metadata passed into [LosslessStreamResolver] to locate a lossless stream.
 */
data class LosslessTrackMetadata(
    val trackId: String,
    val isrc: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val durationMs: Long = 0L,
    /** The highest sample rate the audio quality setting lets play; null when there is no limit. */
    val maxSampleRateHz: Int? = null,
    /** Only an edition that is one plain file: for the copy of a song whose own segments can't be made into one (Atmos). */
    val singleFileOnly: Boolean = false,
)

fun SpotifySongEntity.toLosslessTrackMetadata(
    resolvedIsrc: String? = null,
    maxSampleRateHz: Int? = null,
): LosslessTrackMetadata =
    LosslessTrackMetadata(
        trackId = spotifyId,
        isrc = resolvedIsrc?.takeIf { it.isNotBlank() } ?: isrc?.takeIf { it.isNotBlank() },
        title = title,
        artist = artist,
        album = album.takeIf { it.isNotBlank() },
        durationMs = durationMs,
        maxSampleRateHz = maxSampleRateHz,
    )

/**
 * The listener's own Tidal login, from "Connect Tidal" or typed in under Advanced.
 * `toString()` never prints any token or client secret.
 */
data class TidalCredentials(
    val accessToken: String = "",
    val refreshToken: String = "",
    val clientId: String = "",
    val countryCode: String = DEFAULT_COUNTRY_CODE,
    val clientSecret: String = "",
) {
    val trimmedAccessToken: String get() = accessToken.trim()
    val trimmedRefreshToken: String get() = refreshToken.trim()
    val trimmedClientId: String get() = clientId.trim()
    val trimmedClientSecret: String get() = clientSecret.trim()
    val normalizedCountryCode: String
        get() = countryCode.trim().uppercase(Locale.ROOT)
            .takeIf { it.length == 2 && it.all(Char::isLetter) }
            ?: DEFAULT_COUNTRY_CODE

    val isConfigured: Boolean
        get() = trimmedAccessToken.isNotEmpty() || canRefresh

    val canRefresh: Boolean
        get() = trimmedRefreshToken.isNotEmpty() && trimmedClientId.isNotEmpty()

    override fun toString(): String =
        "TidalCredentials(configured=$isConfigured, canRefresh=$canRefresh, hasSecret=${trimmedClientSecret.isNotEmpty()}, country=$normalizedCountryCode)"

    companion object {
        const val DEFAULT_COUNTRY_CODE = "US"
        val EMPTY = TidalCredentials()

        /** Plain-English validation errors for Settings UI (empty when valid or blank). */
        fun validationProblems(credentials: TidalCredentials): List<String> = buildList {
            val access = credentials.trimmedAccessToken
            val refresh = credentials.trimmedRefreshToken
            val client = credentials.trimmedClientId
            val secret = credentials.trimmedClientSecret
            val country = credentials.countryCode.trim()
            if (access.any { it.isWhitespace() || it.isISOControl() }) {
                add("The access key cannot contain spaces or line breaks.")
            }
            if (refresh.any { it.isWhitespace() || it.isISOControl() }) {
                add("The renewal key cannot contain spaces or line breaks.")
            }
            if (client.any { it.isWhitespace() || it.isISOControl() }) {
                add("The app ID cannot contain spaces or line breaks.")
            }
            if (secret.any { it.isWhitespace() || it.isISOControl() }) {
                add("The app secret cannot contain spaces or line breaks.")
            }
            if (refresh.isNotEmpty() && client.isEmpty()) {
                add("Add the app ID too, so the renewal key can be used.")
            }
            if (country.isNotEmpty() && !(country.length == 2 && country.all(Char::isLetter))) {
                add("Use the two-letter country code, such as US, GB or JP.")
            }
        }
    }
}

/** How storing a renewed login went. */
enum class TidalTokenSave { SAVED, NOT_DURABLE, SUPERSEDED }

/** The login as Settings shows it. */
enum class TidalConnection { NOT_CONNECTED, CONNECTED, NEEDS_SIGN_IN }

/**
 * Seam supplying on-device lossless credentials (Tidal OAuth + optional Custom HiFi endpoint),
 * keeping [KtorOnDeviceLosslessResolver] pure and easily unit-testable without Android Keystore.
 */
interface OnDeviceLosslessCredentialsSource {
    fun currentTidalCredentials(): TidalCredentials = TidalCredentials.EMPTY
    suspend fun loadTidalCredentials(): TidalCredentials = currentTidalCredentials()

    /**
     * Stores a renewed login. [usedRefreshToken] is the one the renewal was made with: when the
     * account has changed since, nothing is written and the answer is [TidalTokenSave.SUPERSEDED].
     */
    suspend fun replaceTidalTokens(
        usedRefreshToken: String,
        newAccessToken: String,
        newRefreshToken: String?,
    ): TidalTokenSave = TidalTokenSave.NOT_DURABLE

    /** True once Tidal ended the saved login; only a new sign-in clears it. */
    fun isTidalSignInNeeded(): Boolean = false

    /** Remembers that the login holding [refusedRefreshToken] is over (ignored if it changed since). */
    suspend fun markTidalSignInNeeded(refusedRefreshToken: String) = Unit

    /** True when a sign-in was saved here and yet there is none to use: secure storage did not open, or lost it. */
    fun isTidalLoginLost(): Boolean = false

    /** Whether Tidal renews the saved login; null until that was tried. One it doesn't renew ends when its key runs out. */
    fun isTidalRenewable(): Boolean? = true

    /** Remembers that Tidal won't renew the login holding [refusedRefreshToken] (ignored if it changed since). */
    suspend fun markTidalNotRenewable(refusedRefreshToken: String) = Unit

    /** Stores a finished sign-in. False when secure storage did not take it. */
    suspend fun saveTidalSignIn(credentials: TidalCredentials): Boolean = false

    /** Removes the Tidal login from this phone. */
    suspend fun clearTidalSignIn() = Unit

    fun currentCustomHiFiEndpoint(): String? = null
}

/**
 * A resolved, playable lossless audio stream ready for ExoPlayer / Media3 playback and LRU caching.
 */
data class ResolvedLosslessAudio(
    val streamUrl: String,
    val mimeType: String = MIME_FLAC,
    val providerId: String,
    val isrc: String? = null,
    val bitDepth: Int? = null,
    val sampleRateHz: Int? = null,
    val channels: Int? = null,
    val durationMs: Long? = null,
    val headers: Map<String, String> = mapOf("User-Agent" to DEFAULT_USER_AGENT),
    /** Stable cache key for Media3 [SimpleCache] so rotating signed URLs still hit the LRU cache. */
    val cacheKey: String? = null,
    /** Decoded `application/dash+xml` MPD XML when the provider serves Hi-Res fMP4 FLAC or Atmos over DASH. */
    val dashManifestXml: String? = null,
    /** Expanded ordered fMP4 segment URLs (initialization + media chunks) parsed from [dashManifestXml]. */
    val dashSegmentUrls: List<String> = emptyList(),
    /** Canonical inner audio codec MIME type (e.g. `audio/eac3-joc`, `audio/ac4`, or `audio/flac`). */
    val audioCodecMimeType: String? = null,
    /** Raw codec string from the BTS or DASH manifest (e.g. `ec-3`, `ac-4`, `flac`). */
    val codecs: String? = null,
    /** The provider's own id of the track this file belongs to. */
    val providerTrackId: String? = null,
    /** When the provider gave this answer (epoch ms); 0 when it didn't say. Its signed addresses age from here. */
    val resolvedAtMs: Long = 0L,
    private val uriOverride: Uri? = null,
) {
    /** Which file this is, the same for every signed address of it: bytes of two different ones never mix in the cache. */
    val sourceTag: String
        get() = listOf(providerId, providerTrackId.orEmpty(), effectiveAudioMimeType, sampleRateHz ?: 0, bitDepth ?: 0).joinToString(":")

    /** True when this stream uses an `application/dash+xml` DASH MPD manifest (e.g. Tidal HI_RES_LOSSLESS / Atmos). */
    val isDashManifest: Boolean
        get() = mimeType.equals(MIME_DASH_MPD, ignoreCase = true) || !dashManifestXml.isNullOrBlank()

    /** Effective audio codec MIME type for routing and format inspection (independent of MP4/DASH container). */
    val effectiveAudioMimeType: String
        get() = audioCodecMimeType ?: if (isDashManifest) MIME_FLAC else mimeType

    /** True when this resolved stream carries native Dolby Atmos (`audio/eac3-joc` or `audio/ac4`). */
    val isDolbyAtmos: Boolean
        get() = DolbyAtmosRoutingPolicy.isDolbyAtmosFormat(audioCodecMimeType ?: mimeType, codecs)

    /** Playable Android [Uri] for this stream (falls back to an inline `data:` MPD URI for DASH XML). */
    val uri: Uri
        get() = uriOverride ?: Uri.parse(effectivePlayableUrl())

    /** Builds a Media3 [MediaItem] carrying the stream URI, MIME type, and LRU cache key. */
    fun toMediaItem(mediaId: String? = null): MediaItem =
        MediaItem.Builder()
            .setUri(uri)
            .setMimeType(if (isDashManifest) MIME_DASH_MPD else mimeType)
            .apply {
                if (!mediaId.isNullOrBlank()) setMediaId(mediaId)
                if (!cacheKey.isNullOrBlank()) setCustomCacheKey(cacheKey)
            }
            .build()

    private fun effectivePlayableUrl(): String {
        if (streamUrl.isNotBlank() && !streamUrl.startsWith(SYNTHETIC_DASH_SCHEME)) {
            return streamUrl
        }
        val xml = dashManifestXml
        if (!xml.isNullOrBlank()) {
            val encoded = Base64.getEncoder().encodeToString(xml.toByteArray(Charsets.UTF_8))
            return "data:$MIME_DASH_MPD;base64,$encoded"
        }
        return streamUrl
    }

    companion object {
        const val MIME_FLAC = "audio/flac"
        const val MIME_EAC3_JOC = DolbyAtmosRoutingPolicy.MIME_E_AC3_JOC
        const val MIME_AC4 = DolbyAtmosRoutingPolicy.MIME_AC4
        const val MIME_DASH_MPD = "application/dash+xml"
        const val MIME_MP4_AUDIO = "audio/mp4"
        const val DEFAULT_USER_AGENT = "PixlAudio/1.0"
        const val SYNTHETIC_DASH_SCHEME = "tidal-dash://"
    }
}

sealed interface LosslessResolutionOutcome {
    data class Resolved(val audio: ResolvedLosslessAudio) : LosslessResolutionOutcome

    /** Upstream queued the track asynchronously (e.g. remote broker HTTP 202): fall back immediately. */
    data object Pending : LosslessResolutionOutcome

    data object NotFound : LosslessResolutionOutcome
    data object NotConfigured : LosslessResolutionOutcome
    data object AuthFailed : LosslessResolutionOutcome
    data class Failed(val reason: String) : LosslessResolutionOutcome
}

/**
 * Pluggable Kotlin interface that resolves track metadata (ISRC, title, artist, duration)
 * into a playable lossless audio [Uri] / [MediaItem].
 */
interface LosslessStreamResolver {
    val id: String

    /** Resolves [track] into a playable lossless stream outcome. */
    suspend fun resolve(track: LosslessTrackMetadata): LosslessResolutionOutcome

    /** Convenience helper returning a Media3 [MediaItem] directly when resolved. */
    suspend fun resolveMediaItem(track: LosslessTrackMetadata): MediaItem? =
        (resolve(track) as? LosslessResolutionOutcome.Resolved)
            ?.audio
            ?.toMediaItem(mediaId = track.trackId.ifBlank { null })

    /** Active resolution mode (defaults to [LosslessResolutionMode.ON_DEVICE]). */
    fun activeMode(): LosslessResolutionMode = LosslessResolutionMode.ON_DEVICE

    /** True when [url] was returned by this resolver and passes its origin/SSRF safety policy. */
    fun isVerifiedStreamUrl(url: String): Boolean = false

    /** Invalidates cached resolution for [trackId] and/or [isrc]. */
    fun invalidate(trackId: String? = null, isrc: String? = null) = Unit

    /** Whether [resolve] has an answer for [trackId] at hand, from a lookup made earlier. */
    fun hasAnswerFor(trackId: String): Boolean = false

    /** Signals that an upstream audio URL returned HTTP 401/403 so the provider can cool down. */
    fun markStreamRefused(url: String, statusCode: Int) = Unit

    /** Signals that the host of [url] never answered, or stopped answering, so the provider can be left alone for a while. */
    fun markStreamUnreachable(url: String) = Unit

    /** True while the host of [url] is left alone after [markStreamUnreachable]: an address kept from before is no use either. */
    fun isStreamHostResting(url: String): Boolean = false

    /** Signals that audio from [url] is playing. */
    fun markStreamWorks(url: String) = Unit

    /** Clears all cached resolutions and cooldowns. */
    fun clearCaches() = Unit
}

/**
 * Adapter contract for plugging individual catalog/provider endpoints into [KtorOnDeviceLosslessResolver].
 */
interface LosslessCatalogAdapter {
    val adapterId: String
    val allowedHostSuffixes: Set<String>

    /**
     * Queries this provider via the shared Ktor [httpClient]. Null means it does not have the song;
     * throws when it could not tell (offline, paused, busy), so that isn't remembered as "not found".
     */
    suspend fun resolve(
        track: LosslessTrackMetadata,
        httpClient: HttpClient,
    ): ResolvedLosslessAudio?

    /** Returns true when [url] points to an allowed host owned by this adapter. */
    fun isSafeAudioUrl(url: String): Boolean =
        CloudStreamSecurity.isSafeRemoteStreamUrl(url, allowedHostSuffixes)

    /** Notifies this adapter when an audio URL it returned was refused upstream (401/403). */
    fun onStreamRefused(url: String, statusCode: Int) = Unit

    /** Notifies this adapter when the host of an audio URL it returned never answered. */
    fun onStreamUnreachable(url: String) = Unit

    /** Whether this adapter's audio hosts are left alone after [onStreamUnreachable]. */
    val audioHostResting: Boolean get() = false

    /** Notifies this adapter when audio from a URL it returned plays. */
    fun onStreamWorks(url: String) = Unit

    /** Clears any per-adapter cooldowns or cached state. */
    fun clearState() = Unit
}

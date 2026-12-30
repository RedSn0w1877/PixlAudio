package com.theveloper.pixelplay.data.service.player

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import java.util.Locale

/**
 * Pure policy deciding when an active audio stream is native Dolby Atmos (`audio/eac3-joc` or
 * `audio/ac4`) backed by a hardware/vendor decoder so [DualPlayerEngine] can bypass custom stereo
 * HRTF/spatial DSP and pass audio unmodified through Media3's built-in Atmos renderer.
 *
 * Standard stereo FLAC/PCM streams always return `false` from [shouldBypassCustomSpatialDsp] so
 * decoded PCM frames continue routing through PixlAudio's custom spatial audio / HRTF stage.
 */
@OptIn(UnstableApi::class)
object DolbyAtmosRoutingPolicy {
    const val MIME_E_AC3_JOC: String = MimeTypes.AUDIO_E_AC3_JOC // "audio/eac3-joc"
    const val MIME_AC4: String = MimeTypes.AUDIO_AC4             // "audio/ac4"

    data class DecoderCandidate(
        val name: String,
        val hardwareAccelerated: Boolean = false,
    )

    /**
     * Resolves the canonical Media3 Dolby Atmos MIME type (`audio/eac3-joc` or `audio/ac4`) when
     * [mimeType], [codecs], or Tidal's [audioMode] indicates native Dolby Atmos; returns `null`
     * for standard stereo FLAC/PCM/Opus/AAC streams.
     */
    fun canonicalAtmosMimeType(
        mimeType: String?,
        codecs: String? = null,
        audioMode: String? = null,
    ): String? {
        val normMime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val codecTokens = codecs.orEmpty()
            .lowercase(Locale.ROOT)
            .split(',', ';', ' ')
            .map(String::trim)
            .filter(String::isNotEmpty)

        if (normMime == MIME_AC4 || codecTokens.any(::isAc4CodecToken)) {
            return MIME_AC4
        }
        if (normMime == MIME_E_AC3_JOC || codecTokens.any(::isEac3JocCodecToken)) {
            return MIME_E_AC3_JOC
        }
        if (audioMode.equals("DOLBY_ATMOS", ignoreCase = true)) {
            return if (codecTokens.any(::isAc4CodecToken)) MIME_AC4 else MIME_E_AC3_JOC
        }
        return null
    }

    /** True when the format represents native Dolby Atmos (`audio/eac3-joc` or `audio/ac4`). */
    fun isDolbyAtmosFormat(
        mimeType: String?,
        codecs: String? = null,
        audioMode: String? = null,
    ): Boolean = canonicalAtmosMimeType(mimeType, codecs, audioMode) != null

    /**
     * Checks whether the device exposes a hardware/vendor Dolby Atmos decoder for the resolved
     * Atmos MIME type. Accepts an injectable [decoderLookup] seam for deterministic JVM unit tests.
     */
    fun hasHardwareAtmosDecoder(
        mimeType: String?,
        codecs: String? = null,
        audioMode: String? = null,
        decoderLookup: (String) -> List<DecoderCandidate> = ::platformDecodersFor,
    ): Boolean {
        val atmosMime = canonicalAtmosMimeType(mimeType, codecs, audioMode) ?: return false
        val candidates = runCatching { decoderLookup(atmosMime) }.getOrDefault(emptyList())
        return candidates.any { candidate ->
            candidate.hardwareAccelerated || AudioDecoderPolicy.isLikelyHardwareDecoder(candidate.name)
        }
    }

    /**
     * Returns `true` ONLY when the stream is native Dolby Atmos (`audio/eac3-joc` or `audio/ac4`)
     * AND [hasHardwareAtmosDecoder] is `true`. Standard stereo FLAC/PCM always returns `false`.
     */
    fun shouldBypassCustomSpatialDsp(
        mimeType: String?,
        codecs: String? = null,
        audioMode: String? = null,
        hasHardwareAtmosDecoder: Boolean,
    ): Boolean = isDolbyAtmosFormat(mimeType, codecs, audioMode) && hasHardwareAtmosDecoder

    /**
     * Convenience overload that queries [decoderLookup] (defaults to Android [MediaCodecUtil]) for
     * hardware Atmos decoder availability.
     */
    fun shouldBypassCustomSpatialDsp(
        mimeType: String?,
        codecs: String? = null,
        audioMode: String? = null,
        decoderLookup: (String) -> List<DecoderCandidate> = ::platformDecodersFor,
    ): Boolean {
        val atmosMime = canonicalAtmosMimeType(mimeType, codecs, audioMode) ?: return false
        return hasHardwareAtmosDecoder(
            mimeType = atmosMime,
            decoderLookup = decoderLookup,
        )
    }

    internal fun platformDecodersFor(mimeType: String): List<DecoderCandidate> {
        val infos = runCatching {
            MediaCodecUtil.getDecoderInfos(
                mimeType,
                /* secure = */ false,
                /* tunneling = */ false,
            )
        }.getOrDefault(emptyList())
        return infos.map { info ->
            DecoderCandidate(
                name = info.name,
                hardwareAccelerated = info.hardwareAccelerated,
            )
        }
    }

    private fun isAc4CodecToken(token: String): Boolean =
        token == "ac-4" || token == "ac4" || token.startsWith("ac-4.") || token.startsWith("ac4.")

    private fun isEac3JocCodecToken(token: String): Boolean =
        token == "ec+3" || token == "eac3-joc" || token.startsWith("ec+3.") || token.contains("joc")
}

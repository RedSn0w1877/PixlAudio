package com.theveloper.pixelplay.data.lossless

import com.theveloper.pixelplay.data.cache.LosslessStreamCache
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Optional [LosslessStreamResolver] adapter backed by the self-hosted `lossless-broker` HTTP server.
 * Used only when the user explicitly opts into Remote Broker mode in Settings.
 */
@Singleton
class RemoteBrokerLosslessResolver @Inject constructor(
    private val client: RemoteLosslessCatalogClient,
) : LosslessStreamResolver {

    override val id: String = ID

    override fun activeMode(): LosslessResolutionMode = LosslessResolutionMode.REMOTE_BROKER

    suspend fun awaitConfigured(): Boolean = client.awaitConfigured()

    fun isConfigured(): Boolean = client.isConfigured()

    override suspend fun resolve(track: LosslessTrackMetadata): LosslessResolutionOutcome {
        return when (val result = client.resolveByIsrc(track.isrc)) {
            is RemoteLosslessResolveResult.Ready -> {
                val stream = result.stream
                val cacheKey = track.trackId.takeIf { it.isNotBlank() }
                    ?.let(LosslessStreamCache::losslessKeyFor)
                    ?: LosslessStreamCache.losslessKeyFor("isrc_${stream.isrc}")
                LosslessResolutionOutcome.Resolved(
                    ResolvedLosslessAudio(
                        streamUrl = stream.streamUrl,
                        mimeType = stream.mimeType,
                        providerId = ID,
                        isrc = stream.isrc,
                        bitDepth = stream.bitDepth,
                        sampleRateHz = stream.sampleRateHz,
                        channels = stream.channels,
                        durationMs = track.durationMs.takeIf { it > 0L },
                        headers = stream.headers,
                        cacheKey = cacheKey,
                    )
                )
            }
            RemoteLosslessResolveResult.Pending -> LosslessResolutionOutcome.Pending
            RemoteLosslessResolveResult.NotConfigured -> LosslessResolutionOutcome.NotConfigured
            RemoteLosslessResolveResult.NotAvailable -> LosslessResolutionOutcome.NotFound
            RemoteLosslessResolveResult.AuthFailed -> LosslessResolutionOutcome.AuthFailed
            is RemoteLosslessResolveResult.Error -> LosslessResolutionOutcome.Failed(result.detail)
        }
    }

    override fun isVerifiedStreamUrl(url: String): Boolean = client.isVerifiedStreamUrl(url)

    override fun invalidate(trackId: String?, isrc: String?) {
        client.invalidateIsrc(isrc)
    }

    override fun clearCaches() {
        client.clearCaches()
    }

    companion object {
        const val ID = "remote_broker"
    }
}

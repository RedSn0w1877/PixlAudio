package com.theveloper.pixelplay.data.lossless

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Mode-aware [LosslessStreamResolver] router:
 * - Defaults to [LosslessResolutionMode.ON_DEVICE], delegating strictly to [onDeviceResolver]
 *   so PixlAudio works standalone with zero backend servers.
 * - When the user toggles External Lossless Broker ON in Settings ([LosslessResolutionMode.REMOTE_BROKER]),
 *   delegates to [remoteBrokerResolver].
 */
@Singleton
class ConfigurableLosslessStreamResolver internal constructor(
    private val configSource: RemoteLosslessCatalogConfigSource,
    private val onDeviceResolver: LosslessStreamResolver,
    private val remoteBrokerResolver: LosslessStreamResolver,
) : LosslessStreamResolver {

    @Inject
    constructor(
        settings: RemoteLosslessCatalogSettings,
        onDeviceResolver: KtorOnDeviceLosslessResolver,
        remoteBrokerResolver: RemoteBrokerLosslessResolver,
    ) : this(
        configSource = settings,
        onDeviceResolver = onDeviceResolver,
        remoteBrokerResolver = remoteBrokerResolver,
    )

    override val id: String
        get() = activeDelegate().id

    override fun activeMode(): LosslessResolutionMode = configSource.currentMode()

    /** True only when Remote Broker mode is explicitly enabled AND valid broker credentials are saved. */
    suspend fun isRemoteBrokerActive(): Boolean =
        configSource.currentMode() == LosslessResolutionMode.REMOTE_BROKER &&
            configSource.loadConfig().isConfigured

    private fun activeDelegate(): LosslessStreamResolver = when (configSource.currentMode()) {
        LosslessResolutionMode.ON_DEVICE -> onDeviceResolver
        LosslessResolutionMode.REMOTE_BROKER -> remoteBrokerResolver
    }

    override suspend fun resolve(track: LosslessTrackMetadata): LosslessResolutionOutcome =
        activeDelegate().resolve(track)

    override fun isVerifiedStreamUrl(url: String): Boolean =
        activeDelegate().isVerifiedStreamUrl(url)

    override fun invalidate(trackId: String?, isrc: String?) {
        onDeviceResolver.invalidate(trackId = trackId, isrc = isrc)
        remoteBrokerResolver.invalidate(trackId = trackId, isrc = isrc)
    }

    override fun hasAnswerFor(trackId: String): Boolean = activeDelegate().hasAnswerFor(trackId)

    override fun markStreamRefused(url: String, statusCode: Int) {
        onDeviceResolver.markStreamRefused(url, statusCode)
        remoteBrokerResolver.markStreamRefused(url, statusCode)
    }

    override fun markStreamUnreachable(url: String) = activeDelegate().markStreamUnreachable(url)

    override fun isStreamHostResting(url: String): Boolean = activeDelegate().isStreamHostResting(url)

    override fun markStreamWorks(url: String) = activeDelegate().markStreamWorks(url)

    override fun clearCaches() {
        onDeviceResolver.clearCaches()
        remoteBrokerResolver.clearCaches()
    }
}

package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.cache.LosslessStreamCache
import com.theveloper.pixelplay.data.cache.LosslessStreamCacheCap
import com.theveloper.pixelplay.data.cloudstudio.CloudConfig
import com.theveloper.pixelplay.data.cloudstudio.RemoteLosslessCatalogConfig
import com.theveloper.pixelplay.data.lossless.LosslessResolutionMode
import com.theveloper.pixelplay.data.lossless.LosslessStreamResolver
import com.theveloper.pixelplay.data.lossless.RemoteLosslessCatalogSettings
import com.theveloper.pixelplay.data.lossless.TidalConnection
import com.theveloper.pixelplay.data.lossless.TidalConnector
import com.theveloper.pixelplay.data.lossless.TidalCredentials
import com.theveloper.pixelplay.data.lossless.TidalLinkState
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.spotify.SpotifyStreamProxy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RemoteLosslessCatalogUiState(
    val useRemoteBroker: Boolean = false,
    // External broker fields
    val endpointDraft: String = "",
    val tokenDraft: String = "",
    val isConfigured: Boolean = false,
    val hasStoredValues: Boolean = false,
    // "Connect Tidal"
    val tidalConnection: TidalConnection = TidalConnection.NOT_CONNECTED,
    /** When Tidal ends the sign-in, for one it won't renew. */
    val tidalEndsAtMs: Long? = null,
    val tidalLink: TidalLinkState = TidalLinkState.Idle,
    val isDisconnectingTidal: Boolean = false,
    // Advanced: typed-in Tidal login + Custom HiFi Endpoint fields
    val tidalAccessTokenDraft: String = "",
    val tidalRefreshTokenDraft: String = "",
    val tidalClientIdDraft: String = "",
    val tidalClientSecretDraft: String = "",
    val tidalCountryCodeDraft: String = TidalCredentials.DEFAULT_COUNTRY_CODE,
    val customHiFiEndpointDraft: String = "",
    val isTidalConfigured: Boolean = false,
    val isCustomHiFiConfigured: Boolean = false,
    val hasStoredOnDeviceValues: Boolean = false,
    val onDeviceProblems: List<String> = emptyList(),
    val hasUnsavedOnDeviceChanges: Boolean = false,
    // Shared state
    val loaded: Boolean = false,
    val isSaving: Boolean = false,
    val tokenMissing: Boolean = false,
    val secureStorageUnavailable: Boolean = false,
    val problems: List<String> = emptyList(),
    val hasUnsavedChanges: Boolean = false,
    val streamCacheCap: LosslessStreamCacheCap = LosslessStreamCacheCap.DEFAULT,
    val streamCacheUsedBytes: Long = 0L,
    val isClearingStreamCache: Boolean = false,
) {
    override fun toString(): String =
        "RemoteLosslessCatalogUiState(useRemoteBroker=$useRemoteBroker, brokerConfigured=$isConfigured, tidal=$tidalConnection, customHiFi=$isCustomHiFiConfigured, cap=${streamCacheCap.label}, used=$streamCacheUsedBytes)"
}

sealed interface RemoteLosslessCatalogEvent {
    data object Saved : RemoteLosslessCatalogEvent
    data object Cleared : RemoteLosslessCatalogEvent
    data object OnDeviceSaved : RemoteLosslessCatalogEvent
    data object OnDeviceCleared : RemoteLosslessCatalogEvent
    data object SaveFailed : RemoteLosslessCatalogEvent

    data class StreamCacheCleared(val freedBytes: Long) : RemoteLosslessCatalogEvent
}

@HiltViewModel
class RemoteLosslessCatalogViewModel @Inject constructor(
    private val settings: RemoteLosslessCatalogSettings,
    private val losslessStreamResolver: LosslessStreamResolver,
    private val losslessStreamCache: LosslessStreamCache,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val spotifyStreamProxy: SpotifyStreamProxy,
    private val tidalConnector: TidalConnector,
) : ViewModel() {

    private var savedConfig: RemoteLosslessCatalogConfig = RemoteLosslessCatalogConfig.EMPTY
    private var savedTidal: TidalCredentials = TidalCredentials.EMPTY
    private var savedCustomHiFi: String = ""
    private var initializedDraft = false

    private val _uiState = MutableStateFlow(
        RemoteLosslessCatalogUiState(
            useRemoteBroker = settings.currentMode() == LosslessResolutionMode.REMOTE_BROKER,
            streamCacheCap = losslessStreamCache.cacheCap.value,
            streamCacheUsedBytes = losslessStreamCache.cacheSizeBytes.value,
        )
    )
    val uiState: StateFlow<RemoteLosslessCatalogUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<RemoteLosslessCatalogEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<RemoteLosslessCatalogEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            settings.loadConfig()
            settings.state.collect { storeState ->
                val previousTidal = savedTidal
                val previousHiFi = savedCustomHiFi
                savedConfig = storeState.config
                savedTidal = storeState.tidalCredentials
                savedCustomHiFi = storeState.customHiFiEndpointUrl
                val firstLoad = !initializedDraft && storeState.loaded
                if (storeState.loaded) initializedDraft = true
                // Fields nobody edited follow the store. A sign-in or a renewed login changes it behind
                // this screen, and saving the old values over it would end the login.
                fun follow(draft: String, before: String, stored: String): String =
                    if (firstLoad || draft == before) stored else draft
                _uiState.update { current ->
                    val shouldSeed = firstLoad
                    val endpoint = if (shouldSeed) storeState.config.brokerEndpointUrl else current.endpointDraft
                    val token = if (shouldSeed) storeState.config.bearerInviteToken else current.tokenDraft
                    val stored = storeState.tidalCredentials
                    val tidalAccess = follow(current.tidalAccessTokenDraft, previousTidal.accessToken, stored.accessToken)
                    val tidalRefresh = follow(current.tidalRefreshTokenDraft, previousTidal.refreshToken, stored.refreshToken)
                    val tidalClient = follow(current.tidalClientIdDraft, previousTidal.clientId, stored.clientId)
                    val tidalSecret = follow(current.tidalClientSecretDraft, previousTidal.clientSecret, stored.clientSecret)
                    val tidalCountry = follow(
                        current.tidalCountryCodeDraft,
                        previousTidal.normalizedCountryCode,
                        stored.normalizedCountryCode,
                    )
                    val customHiFi = follow(current.customHiFiEndpointDraft, previousHiFi, storeState.customHiFiEndpointUrl)

                    val draftConfig = RemoteLosslessCatalogConfig(endpoint, token)
                    val draftTidal = TidalCredentials(tidalAccess, tidalRefresh, tidalClient, tidalCountry, tidalSecret)
                    current.copy(
                        useRemoteBroker = storeState.useRemoteBroker,
                        endpointDraft = endpoint,
                        tokenDraft = token,
                        isConfigured = storeState.config.isConfigured,
                        hasStoredValues = storeState.config.trimmedEndpointUrl.isNotEmpty() ||
                            storeState.config.trimmedToken.isNotEmpty(),
                        tidalAccessTokenDraft = tidalAccess,
                        tidalRefreshTokenDraft = tidalRefresh,
                        tidalClientIdDraft = tidalClient,
                        tidalClientSecretDraft = tidalSecret,
                        tidalCountryCodeDraft = tidalCountry,
                        customHiFiEndpointDraft = customHiFi,
                        isTidalConfigured = storeState.tidalCredentials.isConfigured,
                        isCustomHiFiConfigured = storeState.normalizedCustomHiFiEndpoint != null,
                        hasStoredOnDeviceValues = storeState.tidalCredentials.isConfigured ||
                            storeState.customHiFiEndpointUrl.isNotBlank() ||
                            storeState.tidalCredentials.normalizedCountryCode != TidalCredentials.DEFAULT_COUNTRY_CODE,
                        onDeviceProblems = onDeviceValidationProblems(draftTidal, customHiFi),
                        hasUnsavedOnDeviceChanges = hasOnDeviceChanges(draftTidal, customHiFi),
                        tidalConnection = storeState.tidalConnection,
                        tidalEndsAtMs = storeState.tidalEndsAtMs,
                        loaded = storeState.loaded,
                        tokenMissing = storeState.tokenMissing,
                        secureStorageUnavailable = storeState.secureStorageUnavailable,
                        problems = CloudConfig.brokerProblems(draftConfig),
                        hasUnsavedChanges = draftConfig != savedConfig,
                    )
                }
            }
        }
        viewModelScope.launch {
            tidalConnector.state.collect { link -> _uiState.update { it.copy(tidalLink = link) } }
        }
        // An old login is looked at now, not when the next song needs it.
        tidalConnector.checkSession()
        viewModelScope.launch {
            losslessStreamCache.cacheSizeBytes.collect { bytes ->
                _uiState.update { it.copy(streamCacheUsedBytes = bytes) }
            }
        }
        viewModelScope.launch {
            losslessStreamCache.cacheCap.collect { cap ->
                _uiState.update { it.copy(streamCacheCap = cap) }
            }
        }
        viewModelScope.launch {
            userPreferencesRepository.losslessStreamCacheCapGbFlow.collect { storedGb ->
                val cap = LosslessStreamCacheCap.fromGigabytes(storedGb)
                if (losslessStreamCache.cacheCap.value != cap) {
                    losslessStreamCache.setCap(cap)
                }
            }
        }
        refreshStreamCacheUsage()
    }

    fun refreshStreamCacheUsage() {
        viewModelScope.launch {
            losslessStreamCache.refreshUsage()
        }
    }

    fun onUseRemoteBrokerChange(enabled: Boolean) {
        val targetMode = if (enabled) {
            LosslessResolutionMode.REMOTE_BROKER
        } else {
            LosslessResolutionMode.ON_DEVICE
        }
        _uiState.update { it.copy(useRemoteBroker = enabled) }
        viewModelScope.launch {
            settings.setResolutionMode(targetMode)
            losslessStreamResolver.clearCaches()
            spotifyStreamProxy.clearRemoteLosslessCache()
        }
    }

    fun onStreamCacheCapSelected(cap: LosslessStreamCacheCap) {
        if (_uiState.value.streamCacheCap == cap) return
        _uiState.update { it.copy(streamCacheCap = cap) }
        viewModelScope.launch {
            userPreferencesRepository.setLosslessStreamCacheCapGb(cap.gigabytes)
            losslessStreamCache.setCap(cap)
        }
    }

    fun clearStreamCache() {
        if (_uiState.value.isClearingStreamCache) return
        viewModelScope.launch {
            _uiState.update { it.copy(isClearingStreamCache = true) }
            val freed = try {
                losslessStreamCache.clearCache()
            } finally {
                _uiState.update { it.copy(isClearingStreamCache = false) }
            }
            _events.tryEmit(RemoteLosslessCatalogEvent.StreamCacheCleared(freed))
        }
    }

    // -------------------------------------------------------------------------
    // Connect Tidal
    // -------------------------------------------------------------------------

    fun disconnectTidal() {
        if (_uiState.value.isDisconnectingTidal) return
        _uiState.update { it.copy(isDisconnectingTidal = true) }
        viewModelScope.launch {
            try {
                tidalConnector.disconnect()
            } finally {
                _uiState.update { it.copy(isDisconnectingTidal = false) }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Advanced: typed-in Tidal login + Custom HiFi Endpoint handlers
    // -------------------------------------------------------------------------

    fun onTidalAccessTokenChange(value: String) = updateOnDeviceDraft { it.copy(tidalAccessTokenDraft = value) }

    fun onTidalRefreshTokenChange(value: String) = updateOnDeviceDraft { it.copy(tidalRefreshTokenDraft = value) }

    fun onTidalClientIdChange(value: String) = updateOnDeviceDraft { it.copy(tidalClientIdDraft = value) }

    fun onTidalClientSecretChange(value: String) = updateOnDeviceDraft { it.copy(tidalClientSecretDraft = value) }

    fun onTidalCountryCodeChange(value: String) = updateOnDeviceDraft {
        it.copy(tidalCountryCodeDraft = value.take(2).uppercase())
    }

    fun onCustomHiFiEndpointChange(value: String) = updateOnDeviceDraft { it.copy(customHiFiEndpointDraft = value) }

    private fun updateOnDeviceDraft(
        transform: (RemoteLosslessCatalogUiState) -> RemoteLosslessCatalogUiState,
    ) {
        _uiState.update { current ->
            val updated = transform(current)
            val draftTidal = TidalCredentials(
                accessToken = updated.tidalAccessTokenDraft,
                refreshToken = updated.tidalRefreshTokenDraft,
                clientId = updated.tidalClientIdDraft,
                countryCode = updated.tidalCountryCodeDraft,
                clientSecret = updated.tidalClientSecretDraft,
            )
            updated.copy(
                onDeviceProblems = onDeviceValidationProblems(draftTidal, updated.customHiFiEndpointDraft),
                hasUnsavedOnDeviceChanges = hasOnDeviceChanges(draftTidal, updated.customHiFiEndpointDraft),
            )
        }
    }

    fun saveOnDeviceCredentials() {
        val current = _uiState.value
        val draftTidal = TidalCredentials(
            accessToken = current.tidalAccessTokenDraft,
            refreshToken = current.tidalRefreshTokenDraft,
            clientId = current.tidalClientIdDraft,
            countryCode = current.tidalCountryCodeDraft.ifBlank { TidalCredentials.DEFAULT_COUNTRY_CODE },
            clientSecret = current.tidalClientSecretDraft,
        )
        val draftHiFi = current.customHiFiEndpointDraft.trim()
        if (onDeviceValidationProblems(draftTidal, draftHiFi).isNotEmpty()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            val ok = settings.saveOnDeviceCredentials(draftTidal, draftHiFi)
            losslessStreamResolver.clearCaches()
            spotifyStreamProxy.clearRemoteLosslessCache()
            if (ok) {
                val persistedState = settings.state.value
                savedTidal = persistedState.tidalCredentials
                savedCustomHiFi = persistedState.customHiFiEndpointUrl
                _uiState.update {
                    it.copy(
                        tidalAccessTokenDraft = persistedState.tidalCredentials.accessToken,
                        tidalRefreshTokenDraft = persistedState.tidalCredentials.refreshToken,
                        tidalClientIdDraft = persistedState.tidalCredentials.clientId,
                        tidalClientSecretDraft = persistedState.tidalCredentials.clientSecret,
                        tidalCountryCodeDraft = persistedState.tidalCredentials.normalizedCountryCode,
                        customHiFiEndpointDraft = persistedState.customHiFiEndpointUrl,
                        isTidalConfigured = persistedState.tidalCredentials.isConfigured,
                        isCustomHiFiConfigured = persistedState.normalizedCustomHiFiEndpoint != null,
                        hasStoredOnDeviceValues = persistedState.tidalCredentials.isConfigured ||
                            persistedState.customHiFiEndpointUrl.isNotBlank() ||
                            persistedState.tidalCredentials.normalizedCountryCode != TidalCredentials.DEFAULT_COUNTRY_CODE,
                        isSaving = false,
                        onDeviceProblems = emptyList(),
                        hasUnsavedOnDeviceChanges = false,
                    )
                }
                _events.tryEmit(RemoteLosslessCatalogEvent.OnDeviceSaved)
            } else {
                _uiState.update { it.copy(isSaving = false) }
                _events.tryEmit(RemoteLosslessCatalogEvent.SaveFailed)
            }
        }
    }

    fun clearOnDeviceCredentials() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            settings.clearOnDeviceCredentials()
            losslessStreamResolver.clearCaches()
            spotifyStreamProxy.clearRemoteLosslessCache()
            savedTidal = TidalCredentials.EMPTY
            savedCustomHiFi = ""
            _uiState.update {
                it.copy(
                    tidalAccessTokenDraft = "",
                    tidalRefreshTokenDraft = "",
                    tidalClientIdDraft = "",
                    tidalClientSecretDraft = "",
                    tidalCountryCodeDraft = TidalCredentials.DEFAULT_COUNTRY_CODE,
                    customHiFiEndpointDraft = "",
                    isTidalConfigured = false,
                    isCustomHiFiConfigured = false,
                    hasStoredOnDeviceValues = false,
                    isSaving = false,
                    onDeviceProblems = emptyList(),
                    hasUnsavedOnDeviceChanges = false,
                )
            }
            _events.tryEmit(RemoteLosslessCatalogEvent.OnDeviceCleared)
        }
    }

    private fun onDeviceValidationProblems(
        tidal: TidalCredentials,
        customHiFiEndpointUrl: String,
    ): List<String> = buildList {
        addAll(TidalCredentials.validationProblems(tidal))
        val trimmedHiFi = customHiFiEndpointUrl.trim()
        if (trimmedHiFi.isNotEmpty() && CloudConfig.normalizedBrokerEndpoint(trimmedHiFi) == null) {
            add("The other source address must start with https:// (or http:// on your home network).")
        }
    }

    private fun hasOnDeviceChanges(
        draftTidal: TidalCredentials,
        draftHiFi: String,
    ): Boolean {
        val normalizedDraftTidal = TidalCredentials(
            accessToken = draftTidal.trimmedAccessToken,
            refreshToken = draftTidal.trimmedRefreshToken,
            clientId = draftTidal.trimmedClientId,
            countryCode = draftTidal.normalizedCountryCode,
            clientSecret = draftTidal.trimmedClientSecret,
        )
        val normalizedSavedTidal = TidalCredentials(
            accessToken = savedTidal.trimmedAccessToken,
            refreshToken = savedTidal.trimmedRefreshToken,
            clientId = savedTidal.trimmedClientId,
            countryCode = savedTidal.normalizedCountryCode,
            clientSecret = savedTidal.trimmedClientSecret,
        )
        return normalizedDraftTidal != normalizedSavedTidal || draftHiFi.trim() != savedCustomHiFi.trim()
    }

    // -------------------------------------------------------------------------
    // External Lossless Broker handlers
    // -------------------------------------------------------------------------

    fun onEndpointChange(value: String) {
        _uiState.update { current ->
            val draft = RemoteLosslessCatalogConfig(value, current.tokenDraft)
            current.copy(
                endpointDraft = value,
                problems = CloudConfig.brokerProblems(draft),
                hasUnsavedChanges = draft != savedConfig,
            )
        }
    }

    fun onTokenChange(value: String) {
        _uiState.update { current ->
            val draft = RemoteLosslessCatalogConfig(current.endpointDraft, value)
            current.copy(
                tokenDraft = value,
                problems = CloudConfig.brokerProblems(draft),
                hasUnsavedChanges = draft != savedConfig,
            )
        }
    }

    fun save() {
        val current = _uiState.value
        val draft = RemoteLosslessCatalogConfig(current.endpointDraft, current.tokenDraft)
        if (CloudConfig.brokerProblems(draft).isNotEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            val normalizedOrEmpty = if (draft.trimmedEndpointUrl.isEmpty()) "" else draft.normalizedEndpoint ?: draft.trimmedEndpointUrl
            val ok = settings.save(normalizedOrEmpty, draft.trimmedToken)
            losslessStreamResolver.clearCaches()
            spotifyStreamProxy.clearRemoteLosslessCache()
            if (ok) {
                val persisted = settings.currentConfig()
                savedConfig = persisted
                _uiState.update {
                    it.copy(
                        endpointDraft = persisted.brokerEndpointUrl,
                        tokenDraft = persisted.bearerInviteToken,
                        isConfigured = persisted.isConfigured,
                        hasStoredValues = persisted.trimmedEndpointUrl.isNotEmpty() || persisted.trimmedToken.isNotEmpty(),
                        isSaving = false,
                        problems = CloudConfig.brokerProblems(persisted),
                        hasUnsavedChanges = false,
                    )
                }
                _events.tryEmit(RemoteLosslessCatalogEvent.Saved)
            } else {
                _uiState.update { it.copy(isSaving = false) }
                _events.tryEmit(RemoteLosslessCatalogEvent.SaveFailed)
            }
        }
    }

    fun clear() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            settings.clear()
            losslessStreamResolver.clearCaches()
            spotifyStreamProxy.clearRemoteLosslessCache()
            savedConfig = RemoteLosslessCatalogConfig.EMPTY
            _uiState.update {
                it.copy(
                    endpointDraft = "",
                    tokenDraft = "",
                    isConfigured = false,
                    hasStoredValues = false,
                    isSaving = false,
                    tokenMissing = false,
                    problems = emptyList(),
                    hasUnsavedChanges = false,
                )
            }
            _events.tryEmit(RemoteLosslessCatalogEvent.Cleared)
        }
    }
}

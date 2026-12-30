package com.theveloper.pixelplay.data.lossless

import timber.log.Timber
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.theveloper.pixelplay.data.cloudstudio.CloudConfig
import com.theveloper.pixelplay.data.cloudstudio.RemoteLosslessCatalogConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Read/write seam for [RemoteLosslessCatalogSettings], allowing pure JVM tests. */
interface RemoteLosslessCatalogConfigSource {
    /** Latest loaded snapshot; non-blocking for hot-path playback checks. */
    fun currentConfig(): RemoteLosslessCatalogConfig

    /** Loads the encrypted token from secure storage if not loaded yet. */
    suspend fun loadConfig(): RemoteLosslessCatalogConfig

    /** Active lossless resolution mode; defaults to [LosslessResolutionMode.ON_DEVICE]. */
    fun currentMode(): LosslessResolutionMode = LosslessResolutionMode.ON_DEVICE
}

/** UI-facing snapshot of the lossless resolver settings store. Never prints any token. */
data class RemoteLosslessCatalogStoreState(
    val config: RemoteLosslessCatalogConfig = RemoteLosslessCatalogConfig.EMPTY,
    val resolutionMode: LosslessResolutionMode = LosslessResolutionMode.DEFAULT,
    val tidalCredentials: TidalCredentials = TidalCredentials.EMPTY,
    val customHiFiEndpointUrl: String = "",
    val loaded: Boolean = false,
    val tokenMissing: Boolean = false,
    val tidalTokensMissing: Boolean = false,
    val tidalSignInNeeded: Boolean = false,
    val tidalRenewable: Boolean? = null,
    val secureStorageUnavailable: Boolean = false,
) {
    /** When the login ends for good, for one Tidal won't renew; null while it goes on by itself. */
    val tidalEndsAtMs: Long?
        get() = if (tidalRenewable == false) {
            TidalCatalogAdapter.extractJwtExpiryEpochMs(tidalCredentials.trimmedAccessToken)
        } else {
            null
        }
    val tidalConnection: TidalConnection
        get() = when {
            tidalSignInNeeded || tidalTokensMissing -> TidalConnection.NEEDS_SIGN_IN
            tidalCredentials.isConfigured -> TidalConnection.CONNECTED
            else -> TidalConnection.NOT_CONNECTED
        }
    val useRemoteBroker: Boolean get() = resolutionMode == LosslessResolutionMode.REMOTE_BROKER
    val normalizedCustomHiFiEndpoint: String?
        get() = CloudConfig.normalizedBrokerEndpoint(customHiFiEndpointUrl)

    override fun toString(): String =
        "RemoteLosslessCatalogStoreState(mode=$resolutionMode, brokerConfigured=${config.isConfigured}, tidal=$tidalConnection, customHiFi=${normalizedCustomHiFiEndpoint != null}, loaded=$loaded, unavailable=$secureStorageUnavailable)"
}

/**
 * Persists lossless streaming configuration:
 * - Non-secret settings (`Broker Endpoint URL`, `use_remote_broker`, `tidal_country_code`,
 *   `custom_hifi_endpoint_url`) live in `remote_lossless_catalog_settings` (excluded from backups).
 * - Secrets (`Bearer Invite Token`, Tidal OAuth `access_token`, `refresh_token`, `client_id`) live
 *   ONLY in `remote_lossless_catalog_secrets` (`EncryptedSharedPreferences`, AES-256 under Android
 *   Keystore, no plaintext fallback, excluded from backups).
 */
@Singleton
class RemoteLosslessCatalogSettings internal constructor(
    context: Context,
    private val secretStoreFactory: (Context) -> SharedPreferences?,
    autoWarm: Boolean,
    private val isRetiredTidalLogin: (String) -> Boolean = { RetiredTidalLogin.matches(it) },
    /** True when Tidal has just ended the saved login, false once there is a new one or none. */
    private val onSignInNeeded: (Boolean) -> Unit = {},
) : RemoteLosslessCatalogConfigSource, OnDeviceLosslessCredentialsSource {

    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        context = context,
        secretStoreFactory = ::defaultOpenEncryptedPrefs,
        autoWarm = true,
        onSignInNeeded = { needed -> if (needed) TidalSignInNotice.show(context) else TidalSignInNotice.clear(context) },
    )

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secretsLock = Mutex()

    /** When this build was installed or updated. */
    private val installedAtMs: Long by lazy {
        runCatching { appContext.packageManager.getPackageInfo(appContext.packageName, 0).lastUpdateTime }.getOrDefault(0L)
    }

    /**
     * Tidal's refusals count for the build that got them: the next one asks once more, for it may ask in a way that Tidal
     * accepts.
     */
    private fun storedSignInNeeded(): Boolean =
        prefs.getBoolean(Keys.TIDAL_SIGN_IN_NEEDED, false) && prefs.getLong(Keys.TIDAL_REFUSED_IN_BUILD, 0L) == installedAtMs

    private fun storedRenewable(): Boolean? = when (prefs.getString(Keys.TIDAL_RENEWABLE, null)) {
        RENEWABLE -> true
        "$NOT_RENEWABLE$installedAtMs" -> false
        else -> null
    }

    /** For the log: where the login stands and how long it lasts, nothing of the login itself. */
    private fun describeLogin(tidal: TidalCredentials, unreadable: Boolean): String {
        if (unreadable) return "saved, but it can't be read"
        val minutesLeft = TidalCatalogAdapter.extractJwtExpiryEpochMs(tidal.trimmedAccessToken)
            ?.let { (it - System.currentTimeMillis()) / 60_000L }
        return "saved, ${minutesLeft ?: "?"} min left, renewal key ${if (tidal.canRefresh) "there" else "missing"}, " +
            "renewable: ${storedRenewable() ?: "not tried"}, refused before: ${prefs.getBoolean(Keys.TIDAL_SIGN_IN_NEEDED, false)}"
    }
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var secretPrefs: SharedPreferences? = null

    @Volatile
    private var secretStoreFailed = false

    @Volatile
    private var secretStoreFailedAtNs = 0L

    @Volatile
    private var loadedFromStore = false

    private val _state = MutableStateFlow(
        RemoteLosslessCatalogStoreState(
            config = RemoteLosslessCatalogConfig(
                brokerEndpointUrl = prefs.getString(Keys.BROKER_ENDPOINT_URL, "").orEmpty(),
                bearerInviteToken = "",
            ),
            resolutionMode = readStoredMode(),
            tidalCredentials = TidalCredentials(
                countryCode = prefs.getString(Keys.TIDAL_COUNTRY_CODE, TidalCredentials.DEFAULT_COUNTRY_CODE)
                    .orEmpty()
                    .ifBlank { TidalCredentials.DEFAULT_COUNTRY_CODE },
            ),
            customHiFiEndpointUrl = prefs.getString(Keys.CUSTOM_HIFI_ENDPOINT_URL, "").orEmpty(),
            loaded = false,
        )
    )
    val state: StateFlow<RemoteLosslessCatalogStoreState> = _state.asStateFlow()

    init {
        if (autoWarm) {
            // Warm the encrypted store off the main thread so playback can read the config without blocking.
            initScope.launch { loadConfig() }
        }
    }

    override fun currentConfig(): RemoteLosslessCatalogConfig = _state.value.config

    override fun currentMode(): LosslessResolutionMode = _state.value.resolutionMode

    override fun currentTidalCredentials(): TidalCredentials = _state.value.tidalCredentials

    override suspend fun loadTidalCredentials(): TidalCredentials {
        loadConfig()
        return _state.value.tidalCredentials
    }

    override fun currentCustomHiFiEndpoint(): String? = _state.value.normalizedCustomHiFiEndpoint

    private fun readStoredMode(): LosslessResolutionMode =
        if (prefs.getBoolean(Keys.USE_REMOTE_BROKER, false)) {
            LosslessResolutionMode.REMOTE_BROKER
        } else {
            LosslessResolutionMode.ON_DEVICE
        }

    suspend fun setResolutionMode(mode: LosslessResolutionMode) = withContext(Dispatchers.IO) {
        secretsLock.withLock {
            prefs.edit()
                .putBoolean(Keys.USE_REMOTE_BROKER, mode == LosslessResolutionMode.REMOTE_BROKER)
                .apply()
            _state.value = _state.value.copy(resolutionMode = mode)
        }
    }

    override suspend fun loadConfig(): RemoteLosslessCatalogConfig = withContext(Dispatchers.IO) {
        if (loadedFromStore) return@withContext _state.value.config
        secretsLock.withLock {
            if (loadedFromStore) return@withLock _state.value.config
            val endpoint = prefs.getString(Keys.BROKER_ENDPOINT_URL, "").orEmpty()
            val countryCode = prefs.getString(Keys.TIDAL_COUNTRY_CODE, TidalCredentials.DEFAULT_COUNTRY_CODE)
                .orEmpty()
                .ifBlank { TidalCredentials.DEFAULT_COUNTRY_CODE }
            val customHiFi = prefs.getString(Keys.CUSTOM_HIFI_ENDPOINT_URL, "").orEmpty()
            val store = openSecrets()
            if (store == null) {
                if (!_state.value.secureStorageUnavailable) Timber.tag("Tidal").w("login at start: safe storage did not open")
                val config = RemoteLosslessCatalogConfig(endpoint, "")
                val fallbackTidal = TidalCredentials(countryCode = countryCode)
                // Not marked as loaded: secure storage can fail once right after a restart, and the
                // saved login must come back as soon as it opens (see [openSecrets]).
                _state.value = _state.value.copy(
                    config = config,
                    resolutionMode = readStoredMode(),
                    tidalCredentials = fallbackTidal,
                    customHiFiEndpointUrl = customHiFi,
                    loaded = true,
                    secureStorageUnavailable = true,
                )
                return@withLock config
            }
            val token = safeSecretString(store, Keys.BEARER_INVITE_TOKEN)
            var tidalAccess = safeSecretString(store, Keys.TIDAL_ACCESS_TOKEN)
            var tidalRefresh = safeSecretString(store, Keys.TIDAL_REFRESH_TOKEN)
            var tidalClient = safeSecretString(store, Keys.TIDAL_CLIENT_ID)
            var tidalSecret = safeSecretString(store, Keys.TIDAL_CLIENT_SECRET)
            var effectiveCountry = countryCode

            if (isRetiredTidalLogin(tidalRefresh)) {
                store.edit().removeTidalSecrets().commit()
                prefs.edit()
                    .remove(Keys.TIDAL_COUNTRY_CODE)
                    .putBoolean(Keys.TIDAL_TOKENS_SAVED, false)
                    .putBoolean(Keys.TIDAL_SIGN_IN_NEEDED, false)
                    .apply()
                tidalAccess = ""
                tidalRefresh = ""
                tidalClient = ""
                tidalSecret = ""
                effectiveCountry = TidalCredentials.DEFAULT_COUNTRY_CODE
            }

            val config = RemoteLosslessCatalogConfig(endpoint, token)
            val tidal = TidalCredentials(
                accessToken = tidalAccess,
                refreshToken = tidalRefresh,
                clientId = tidalClient,
                countryCode = effectiveCountry,
                clientSecret = tidalSecret,
            )
            val missing = prefs.getBoolean(Keys.TOKEN_SAVED, false) && token.isBlank()
            val tidalMissing = prefs.getBoolean(Keys.TIDAL_TOKENS_SAVED, false) && !tidal.isConfigured
            loadedFromStore = true
            Timber.tag("Tidal").w(
                "login at start: %s",
                if (tidal.isConfigured || tidalMissing) describeLogin(tidal, tidalMissing) else "none saved",
            )
            _state.value = _state.value.copy(
                config = config,
                resolutionMode = readStoredMode(),
                tidalRenewable = storedRenewable(),
                tidalCredentials = tidal,
                customHiFiEndpointUrl = customHiFi,
                loaded = true,
                tokenMissing = missing,
                tidalTokensMissing = tidalMissing,
                tidalSignInNeeded = tidal.isConfigured && storedSignInNeeded(),
                secureStorageUnavailable = false,
            )
            config
        }
    }

    /**
     * Saves the broker endpoint and encrypted invite token. Returns false only if secure storage
     * cannot be opened while a non-blank token was supplied (never falls back to plaintext).
     */
    suspend fun save(brokerEndpointUrl: String, bearerInviteToken: String): Boolean = withContext(Dispatchers.IO) {
        loadConfig()
        secretsLock.withLock {
            val trimmedEndpoint = brokerEndpointUrl.trim()
            val trimmedToken = bearerInviteToken.trim()
            val store = openSecrets()
            if (store == null) {
                if (trimmedToken.isNotEmpty()) {
                    _state.value = _state.value.copy(loaded = true, secureStorageUnavailable = true)
                    return@withLock false
                }
                prefs.edit()
                    .putString(Keys.BROKER_ENDPOINT_URL, trimmedEndpoint)
                    .putBoolean(Keys.TOKEN_SAVED, false)
                    .apply()
                _state.value = _state.value.copy(
                    config = RemoteLosslessCatalogConfig(trimmedEndpoint, ""),
                    loaded = true,
                    secureStorageUnavailable = true,
                )
                return@withLock true
            }
            val tokenSaved = store.edit()
                .putString(Keys.BEARER_INVITE_TOKEN, trimmedToken)
                .commit()
            if (!tokenSaved) return@withLock false
            prefs.edit()
                .putString(Keys.BROKER_ENDPOINT_URL, trimmedEndpoint)
                .putBoolean(Keys.TOKEN_SAVED, trimmedToken.isNotEmpty())
                .apply()
            val config = RemoteLosslessCatalogConfig(trimmedEndpoint, trimmedToken)
            loadedFromStore = true
            _state.value = _state.value.copy(
                config = config,
                loaded = true,
                tokenMissing = false,
                secureStorageUnavailable = false,
            )
            true
        }
    }

    /** Clears both the broker endpoint URL and the encrypted Bearer Invite Token. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        loadConfig()
        secretsLock.withLock {
            openSecrets()?.edit()?.remove(Keys.BEARER_INVITE_TOKEN)?.commit()
            prefs.edit()
                .remove(Keys.BROKER_ENDPOINT_URL)
                .putBoolean(Keys.TOKEN_SAVED, false)
                .apply()
            _state.value = _state.value.copy(
                config = RemoteLosslessCatalogConfig.EMPTY,
                loaded = true,
                tokenMissing = false,
                secureStorageUnavailable = secretStoreFailed,
            )
        }
    }

    /**
     * Saves user-supplied Tidal OAuth credentials (encrypted) and optional Custom HiFi Endpoint URL.
     * Returns false only if encrypted storage cannot be opened while non-blank secrets were supplied.
     */
    suspend fun saveOnDeviceCredentials(
        tidalCredentials: TidalCredentials,
        customHiFiEndpointUrl: String,
    ): Boolean = withContext(Dispatchers.IO) {
        loadConfig()
        secretsLock.withLock {
            val trimmedAccess = tidalCredentials.trimmedAccessToken
            val trimmedRefresh = tidalCredentials.trimmedRefreshToken
            val trimmedClient = tidalCredentials.trimmedClientId
            val trimmedSecret = tidalCredentials.trimmedClientSecret
            val normalizedCountry = tidalCredentials.normalizedCountryCode
            val normalizedHiFi = customHiFiEndpointUrl.trim().let { raw ->
                if (raw.isEmpty()) "" else CloudConfig.normalizedBrokerEndpoint(raw) ?: raw
            }
            val hasSecrets = trimmedAccess.isNotEmpty() || trimmedRefresh.isNotEmpty() ||
                trimmedClient.isNotEmpty() || trimmedSecret.isNotEmpty()
            val store = openSecrets()
            if (store == null) {
                if (hasSecrets) {
                    _state.value = _state.value.copy(loaded = true, secureStorageUnavailable = true)
                    return@withLock false
                }
                prefs.edit()
                    .putString(Keys.TIDAL_COUNTRY_CODE, normalizedCountry)
                    .putString(Keys.CUSTOM_HIFI_ENDPOINT_URL, normalizedHiFi)
                    .putBoolean(Keys.TIDAL_TOKENS_SAVED, false)
                    .putBoolean(Keys.TIDAL_SIGN_IN_NEEDED, false)
                    .apply()
                onSignInNeeded(false)
                _state.value = _state.value.copy(
                    tidalCredentials = TidalCredentials(countryCode = normalizedCountry),
                    customHiFiEndpointUrl = normalizedHiFi,
                    loaded = true,
                    tidalTokensMissing = false,
                    tidalSignInNeeded = false,
                    secureStorageUnavailable = true,
                )
                return@withLock true
            }
            val savedSecrets = store.edit()
                .putString(Keys.TIDAL_ACCESS_TOKEN, trimmedAccess)
                .putString(Keys.TIDAL_REFRESH_TOKEN, trimmedRefresh)
                .putString(Keys.TIDAL_CLIENT_ID, trimmedClient)
                .putString(Keys.TIDAL_CLIENT_SECRET, trimmedSecret)
                .commit()
            if (!savedSecrets) return@withLock false
            prefs.edit()
                .putString(Keys.TIDAL_COUNTRY_CODE, normalizedCountry)
                .putString(Keys.CUSTOM_HIFI_ENDPOINT_URL, normalizedHiFi)
                .putBoolean(Keys.TIDAL_TOKENS_SAVED, hasSecrets)
                .putBoolean(Keys.TIDAL_SIGN_IN_NEEDED, false)
                .remove(Keys.TIDAL_RENEWABLE)
                .apply()
            onSignInNeeded(false)
            val persistedTidal = TidalCredentials(
                accessToken = trimmedAccess,
                refreshToken = trimmedRefresh,
                clientId = trimmedClient,
                countryCode = normalizedCountry,
                clientSecret = trimmedSecret,
            )
            loadedFromStore = true
            _state.value = _state.value.copy(
                tidalCredentials = persistedTidal,
                customHiFiEndpointUrl = normalizedHiFi,
                loaded = true,
                tidalTokensMissing = false,
                tidalSignInNeeded = false,
                tidalRenewable = null,
                secureStorageUnavailable = false,
            )
            true
        }
    }

    override fun isTidalSignInNeeded(): Boolean = _state.value.tidalSignInNeeded

    override fun isTidalLoginLost(): Boolean =
        prefs.getBoolean(Keys.TIDAL_TOKENS_SAVED, false) && !_state.value.tidalCredentials.isConfigured

    override fun isTidalRenewable(): Boolean? = _state.value.tidalRenewable

    override suspend fun markTidalNotRenewable(refusedRefreshToken: String) = withContext(NonCancellable + Dispatchers.IO) {
        secretsLock.withLock {
            val state = _state.value
            if (!state.tidalCredentials.isConfigured ||
                state.tidalCredentials.trimmedRefreshToken != refusedRefreshToken.trim()
            ) {
                return@withLock
            }
            prefs.edit().putString(Keys.TIDAL_RENEWABLE, "$NOT_RENEWABLE$installedAtMs").apply()
            _state.value = state.copy(tidalRenewable = false)
        }
    }

    /**
     * Stores a renewed login with `.commit()`, before anyone uses it: Tidal may have replaced the
     * refresh token, and the old one is worthless from then on. Kept in memory even when the disk
     * refuses, so this run of the app goes on playing.
     */
    override suspend fun replaceTidalTokens(
        usedRefreshToken: String,
        newAccessToken: String,
        newRefreshToken: String?,
    ): TidalTokenSave = withContext(NonCancellable + Dispatchers.IO) {
        secretsLock.withLock {
            val current = _state.value.tidalCredentials
            if (current.trimmedRefreshToken != usedRefreshToken.trim()) return@withLock TidalTokenSave.SUPERSEDED
            val renewed = current.copy(
                accessToken = newAccessToken.trim(),
                refreshToken = newRefreshToken?.trim()?.takeIf { it.isNotEmpty() } ?: current.trimmedRefreshToken,
            )
            val saved = openSecrets()?.let { store -> writeTidalSecrets(store, renewed) } ?: false
            if (saved) {
                prefs.edit()
                    .putBoolean(Keys.TIDAL_TOKENS_SAVED, true)
                    .putBoolean(Keys.TIDAL_SIGN_IN_NEEDED, false)
                    .putString(Keys.TIDAL_RENEWABLE, RENEWABLE)
                    .apply()
            }
            _state.value = _state.value.copy(
                tidalCredentials = renewed,
                tidalTokensMissing = false,
                tidalSignInNeeded = false,
                tidalRenewable = true,
            )
            onSignInNeeded(false)
            if (saved) TidalTokenSave.SAVED else TidalTokenSave.NOT_DURABLE
        }
    }

    override suspend fun markTidalSignInNeeded(refusedRefreshToken: String) = withContext(NonCancellable + Dispatchers.IO) {
        secretsLock.withLock {
            val state = _state.value
            if (state.tidalSignInNeeded || !state.tidalCredentials.isConfigured ||
                state.tidalCredentials.trimmedRefreshToken != refusedRefreshToken.trim()
            ) {
                return@withLock
            }
            prefs.edit()
                .putBoolean(Keys.TIDAL_SIGN_IN_NEEDED, true)
                .putLong(Keys.TIDAL_REFUSED_IN_BUILD, installedAtMs)
                .apply()
            _state.value = state.copy(tidalSignInNeeded = true)
            onSignInNeeded(true)
        }
    }

    override suspend fun saveTidalSignIn(credentials: TidalCredentials): Boolean = withContext(Dispatchers.IO) {
        loadConfig()
        secretsLock.withLock {
            val store = openSecrets(retryNow = true)
            if (store == null) {
                _state.value = _state.value.copy(loaded = true, secureStorageUnavailable = true)
                return@withLock false
            }
            val account = TidalCredentials(
                accessToken = credentials.trimmedAccessToken,
                refreshToken = credentials.trimmedRefreshToken,
                clientId = credentials.trimmedClientId,
                countryCode = credentials.normalizedCountryCode,
                clientSecret = credentials.trimmedClientSecret,
            )
            if (!writeTidalSecrets(store, account)) return@withLock false
            prefs.edit()
                .putString(Keys.TIDAL_COUNTRY_CODE, account.countryCode)
                .putBoolean(Keys.TIDAL_TOKENS_SAVED, true)
                .putBoolean(Keys.TIDAL_SIGN_IN_NEEDED, false)
                .remove(Keys.TIDAL_RENEWABLE)
                .apply()
            onSignInNeeded(false)
            _state.value = _state.value.copy(
                tidalCredentials = account,
                loaded = true,
                tidalTokensMissing = false,
                tidalSignInNeeded = false,
                tidalRenewable = null,
                secureStorageUnavailable = false,
            )
            true
        }
    }

    override suspend fun clearTidalSignIn() = withContext(Dispatchers.IO) {
        loadConfig()
        secretsLock.withLock {
            openSecrets(retryNow = true)?.edit()?.removeTidalSecrets()?.commit()
            prefs.edit()
                .remove(Keys.TIDAL_COUNTRY_CODE)
                .putBoolean(Keys.TIDAL_TOKENS_SAVED, false)
                .putBoolean(Keys.TIDAL_SIGN_IN_NEEDED, false)
                .remove(Keys.TIDAL_RENEWABLE)
                .apply()
            onSignInNeeded(false)
            _state.value = _state.value.copy(
                tidalCredentials = TidalCredentials.EMPTY,
                tidalTokensMissing = false,
                tidalSignInNeeded = false,
                tidalRenewable = null,
            )
        }
    }

    private fun writeTidalSecrets(store: SharedPreferences, account: TidalCredentials): Boolean {
        repeat(STORE_TRIES) {
            val saved = runCatching {
                store.edit()
                    .putString(Keys.TIDAL_ACCESS_TOKEN, account.trimmedAccessToken)
                    .putString(Keys.TIDAL_REFRESH_TOKEN, account.trimmedRefreshToken)
                    .putString(Keys.TIDAL_CLIENT_ID, account.trimmedClientId)
                    .putString(Keys.TIDAL_CLIENT_SECRET, account.trimmedClientSecret)
                    .commit()
            }.getOrDefault(false)
            if (saved) return true
        }
        return false
    }

    private fun SharedPreferences.Editor.removeTidalSecrets(): SharedPreferences.Editor =
        remove(Keys.TIDAL_ACCESS_TOKEN)
            .remove(Keys.TIDAL_REFRESH_TOKEN)
            .remove(Keys.TIDAL_CLIENT_ID)
            .remove(Keys.TIDAL_CLIENT_SECRET)

    /** Clears saved Tidal OAuth tokens and Custom HiFi Endpoint URL (stays cleared across restarts). */
    suspend fun clearOnDeviceCredentials() = withContext(Dispatchers.IO) {
        loadConfig()
        secretsLock.withLock {
            openSecrets(retryNow = true)?.edit()?.removeTidalSecrets()?.commit()
            prefs.edit()
                .remove(Keys.TIDAL_COUNTRY_CODE)
                .remove(Keys.CUSTOM_HIFI_ENDPOINT_URL)
                .putBoolean(Keys.TIDAL_TOKENS_SAVED, false)
                .putBoolean(Keys.TIDAL_SIGN_IN_NEEDED, false)
                .remove(Keys.TIDAL_RENEWABLE)
                .apply()
            onSignInNeeded(false)
            _state.value = _state.value.copy(
                tidalCredentials = TidalCredentials.EMPTY,
                customHiFiEndpointUrl = "",
                loaded = true,
                tidalTokensMissing = false,
                tidalSignInNeeded = false,
                tidalRenewable = null,
                secureStorageUnavailable = secretStoreFailed,
            )
        }
    }

    private fun safeSecretString(store: SharedPreferences, key: String): String = try {
        store.getString(key, "").orEmpty()
    } catch (_: Exception) {
        ""
    }

    /** Opens secure storage; after a failure it is tried again every half minute, or at once with [retryNow]. */
    private fun openSecrets(retryNow: Boolean = false): SharedPreferences? {
        secretPrefs?.let { return it }
        if (secretStoreFailed && !retryNow && System.nanoTime() - secretStoreFailedAtNs < STORE_RETRY_NS) return null
        return secretStoreFactory(appContext).also { opened ->
            secretPrefs = opened
            secretStoreFailed = opened == null
            if (opened == null) secretStoreFailedAtNs = System.nanoTime()
        }
    }

    private object Keys {
        const val USE_REMOTE_BROKER = "use_remote_broker"
        const val BROKER_ENDPOINT_URL = "broker_endpoint_url"
        const val TOKEN_SAVED = "token_saved"
        const val BEARER_INVITE_TOKEN = "bearer_invite_token"
        const val TIDAL_ACCESS_TOKEN = "tidal_access_token"
        const val TIDAL_REFRESH_TOKEN = "tidal_refresh_token"
        const val TIDAL_CLIENT_ID = "tidal_client_id"
        const val TIDAL_CLIENT_SECRET = "tidal_client_secret"
        const val TIDAL_COUNTRY_CODE = "tidal_country_code"
        const val TIDAL_TOKENS_SAVED = "tidal_tokens_saved"
        const val TIDAL_SIGN_IN_NEEDED = "tidal_sign_in_needed"
        const val TIDAL_REFUSED_IN_BUILD = "tidal_refused_in_build"
        const val TIDAL_RENEWABLE = "tidal_renewable"
        const val CUSTOM_HIFI_ENDPOINT_URL = "custom_hifi_endpoint_url"
    }

    companion object {
        /** Excluded from Android backups in `backup_rules.xml` / `data_extraction_rules.xml`. */
        const val PREFS_NAME = "remote_lossless_catalog_settings"
        const val SECRETS_NAME = "remote_lossless_catalog_secrets"
        private const val STORE_TRIES = 3
        private const val RENEWABLE = "yes"
        private const val NOT_RENEWABLE = "no@"
        private const val STORE_RETRY_NS = 30_000_000_000L

        private fun defaultOpenEncryptedPrefs(context: Context): SharedPreferences? = try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                SECRETS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (_: Exception) {
            null
        }
    }
}

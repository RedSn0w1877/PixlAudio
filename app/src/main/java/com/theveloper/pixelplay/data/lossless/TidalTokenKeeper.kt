package com.theveloper.pixelplay.data.lossless

import timber.log.Timber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Whether a Tidal call can be made right now. */
sealed interface TidalAccess {
    class Ready(val credentials: TidalCredentials) : TidalAccess

    /** No account, or Tidal ended the login: only a new sign-in helps. */
    data object SignedOut : TidalAccess

    /** The login is fine as far as anyone knows, but could not be renewed this moment. */
    data object Unavailable : TidalAccess
}

/**
 * Keeps the Tidal login usable.
 *
 * - Renews ahead of time: in the background while the current login still works, and waits for the
 *   renewal only when it is about to run out.
 * - One renewal at a time, whoever asks. It runs in [scope], not in the caller: a skipped song or a
 *   spent lookup budget must not cancel a renewal Tidal has already answered, or a rotated refresh
 *   token would be lost and the login with it.
 * - A refusal ends the login (Settings shows it) and is not asked again. Trouble on the way never
 *   does: it retries with growing pauses.
 * - Whether Tidal renews a login at all is tried once, right after the sign-in and while nothing depends on it. One it
 *   won't renew plays until its key runs out, and the listener knows when that is.
 */
@Singleton
class TidalTokenKeeper internal constructor(
    private val source: OnDeviceLosslessCredentialsSource,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    // WARN, so that the phone's own log shows it in a release build as well.
    private val log: (String) -> Unit = { Timber.tag("Tidal").w(it) },
) {

    @Inject
    constructor(settings: RemoteLosslessCatalogSettings) : this(
        source = settings,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        now = System::currentTimeMillis,
    )

    private val gate = Any()
    private var inFlight: Deferred<TidalAccess>? = null

    @Volatile private var refusedRefreshToken: String? = null
    @Volatile private var retryNotBeforeMs = 0L
    @Volatile private var failedRounds = 0
    @Volatile private var renewedToken: String? = null
    @Volatile private var renewedAtMs = 0L

    /** The login to use now, renewed first when it is about to run out. */
    suspend fun access(refresher: TidalTokenRefresher): TidalAccess {
        val current = source.loadTidalCredentials()
        if (!current.isConfigured) return TidalAccess.SignedOut
        if (RetiredTidalLogin.wasMadeWithACode(current)) {
            if (!source.isTidalSignInNeeded()) {
                log("made with a code, which Tidal gives no songs any more: sign-in needed")
                source.markTidalSignInNeeded(current.trimmedRefreshToken)
            }
            return TidalAccess.SignedOut
        }
        val token = current.trimmedAccessToken
        if (token.isEmpty()) return renewal(token, refresher).await()

        val nowMs = now()
        val expiresAtMs = TidalCatalogAdapter.extractJwtExpiryEpochMs(token)
        // Just renewed: trust it even if this phone's clock says it is already over, or a wrong clock
        // would renew on every single request.
        val justRenewed = token == renewedToken && nowMs - renewedAtMs in 0L until TRUST_RENEWED_MS
        if (expiresAtMs == null || justRenewed || nowMs < expiresAtMs - RENEW_AHEAD_MS) {
            if (current.canRefresh && source.isTidalRenewable() == null && !isRefused(current)) {
                renewal(token, refresher, trial = true)
            }
            return TidalAccess.Ready(current)
        }
        // Tidal won't renew this one: it is good until its key runs out, and only then is a new sign-in due.
        if (source.isTidalRenewable() == false && nowMs < expiresAtMs) return TidalAccess.Ready(current)
        if (current.canRefresh && !isRefused(current) && nowMs < expiresAtMs - TidalCatalogAdapter.TOKEN_REFRESH_MARGIN_MS) {
            renewal(token, refresher)
            return TidalAccess.Ready(current)
        }
        val renewed = if (current.canRefresh || nowMs >= expiresAtMs) {
            renewal(token, refresher).await()
        } else {
            TidalAccess.Ready(current)
        }
        return if (renewed is TidalAccess.Ready || nowMs >= expiresAtMs) renewed else TidalAccess.Ready(current)
    }

    /** Tidal turned [rejectedToken] down: the login to retry with, if there is one. */
    suspend fun renewAfterRejection(rejectedToken: String, refresher: TidalTokenRefresher): TidalAccess =
        renewal(rejectedToken.trim(), refresher).await()

    /** Forgets refusals and pauses, after the account changed. */
    fun reset() {
        refusedRefreshToken = null
        retryNotBeforeMs = 0L
        failedRounds = 0
    }

    private fun renewal(rejectedToken: String, refresher: TidalTokenRefresher, trial: Boolean = false): Deferred<TidalAccess> =
        synchronized(gate) {
            inFlight?.takeIf { it.isActive } ?: scope.async {
                try {
                    renew(rejectedToken, refresher, trial)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("renewal failed: ${e.javaClass.simpleName}")
                    TidalAccess.Unavailable
                }
            }.also { inFlight = it }
        }

    private suspend fun renew(rejectedToken: String, refresher: TidalTokenRefresher, trial: Boolean): TidalAccess {
        val latest = source.loadTidalCredentials()
        // Someone else renewed, or the listener signed in again, since the caller read its copy.
        if (latest.trimmedAccessToken.isNotEmpty() && latest.trimmedAccessToken != rejectedToken) {
            return TidalAccess.Ready(latest)
        }
        if (!latest.isConfigured) return TidalAccess.SignedOut
        if (!latest.canRefresh || isRefused(latest)) {
            source.markTidalSignInNeeded(latest.trimmedRefreshToken)
            return TidalAccess.SignedOut
        }
        if (now() < retryNotBeforeMs) return TidalAccess.Unavailable

        var trouble = ""
        for (attempt in 0 until ATTEMPTS) {
            if (attempt > 0) delay(RETRY_DELAY_MS)
            when (val answer = refresher.refresh(latest)) {
                is TidalRefreshAnswer.Renewed -> {
                    if (trial) log("the first renewal worked")
                    return keep(latest, answer)
                }
                is TidalRefreshAnswer.Refused -> {
                    if (trial) {
                        log("this login can't be renewed, it ends when it runs out: ${answer.detail}")
                        source.markTidalNotRenewable(latest.trimmedRefreshToken)
                        return TidalAccess.Ready(latest)
                    }
                    log("login refused, sign-in needed: ${answer.detail}")
                    refusedRefreshToken = latest.trimmedRefreshToken
                    source.markTidalSignInNeeded(latest.trimmedRefreshToken)
                    return TidalAccess.SignedOut
                }
                is TidalRefreshAnswer.Unavailable -> trouble = answer.detail
            }
        }
        failedRounds = (failedRounds + 1).coerceAtMost(6)
        retryNotBeforeMs = now() + (FIRST_PAUSE_MS shl (failedRounds - 1)).coerceAtMost(MAX_PAUSE_MS)
        log("renewal postponed: $trouble")
        return TidalAccess.Unavailable
    }

    private suspend fun keep(used: TidalCredentials, answer: TidalRefreshAnswer.Renewed): TidalAccess {
        failedRounds = 0
        retryNotBeforeMs = 0L
        val saved = source.replaceTidalTokens(used.trimmedRefreshToken, answer.accessToken, answer.refreshToken)
        if (saved == TidalTokenSave.SUPERSEDED) {
            // Disconnected or signed in again while Tidal was answering: that choice wins.
            val latest = source.loadTidalCredentials()
            return if (latest.trimmedAccessToken.isNotEmpty()) TidalAccess.Ready(latest) else TidalAccess.SignedOut
        }
        if (saved == TidalTokenSave.NOT_DURABLE) log("renewed login is in use but could not be stored")
        renewedToken = answer.accessToken.trim()
        renewedAtMs = now()
        return TidalAccess.Ready(
            used.copy(
                accessToken = answer.accessToken,
                refreshToken = answer.refreshToken?.takeIf { it.isNotBlank() } ?: used.trimmedRefreshToken,
            )
        )
    }

    private fun isRefused(credentials: TidalCredentials): Boolean =
        source.isTidalSignInNeeded() ||
            (credentials.trimmedRefreshToken.isNotEmpty() && credentials.trimmedRefreshToken == refusedRefreshToken)

    private companion object {
        const val RENEW_AHEAD_MS = 30L * 60L * 1_000L
        const val TRUST_RENEWED_MS = 5L * 60L * 1_000L
        const val ATTEMPTS = 2
        const val RETRY_DELAY_MS = 400L
        const val FIRST_PAUSE_MS = 15_000L
        const val MAX_PAUSE_MS = 10L * 60L * 1_000L
    }
}

/**
 * Recognises logins that are of no use any more, so an install that still holds one is signed out:
 * - the shared login early builds came with. Tidal has ended it for good. Known by a fingerprint: the login itself must
 *   never be in the source.
 * - one the listener made with a code, as the app did until 24 December 2026. Tidal neither renews it nor gives it a song.
 */
object RetiredTidalLogin {
    private const val CODE_CLIENT_ID = "zU4XHVVkc2tDPo4t"

    fun wasMadeWithACode(credentials: TidalCredentials): Boolean =
        credentials.trimmedClientId == CODE_CLIENT_ID && credentials.trimmedClientSecret.isEmpty()

    private const val REFRESH_TOKEN_SHA256 = "22c371f53cdd4c55bbc7b7793d13a3516edfe130c2588c6af38f9220eb43394c"

    fun matches(refreshToken: String, fingerprint: String = REFRESH_TOKEN_SHA256): Boolean {
        val trimmed = refreshToken.trim()
        return trimmed.isNotEmpty() && sha256(trimmed) == fingerprint
    }

    internal fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

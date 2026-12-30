package com.theveloper.pixelplay.data.youtube.potoken

import android.content.Context
import com.theveloper.pixelplay.data.diagnostics.DiagnosticsLog
import com.theveloper.pixelplay.data.youtube.AnonymousSessions
import com.theveloper.pixelplay.data.youtube.InnerTubeContexts
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.services.youtube.InnertubeClientRequestInfo
import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider
import org.schabi.newpipe.extractor.services.youtube.PoTokenResult
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Portado de la app oficial de NewPipe (`util/potoken/PoTokenProviderImpl.kt`), adaptado a
 * corrutinas. Solo implementa el cliente WEB — es el único que NewPipe mismo soporta con
 * BotGuard vía WebView; los demás (`getWebEmbedClientPoToken`, `getAndroidClientPoToken`,
 * `getIosClientPoToken`) devuelven null igual que en la app original, porque sus tokens se
 * generan con DroidGuard/iosGuard, cerrados y no reproducibles fuera de esas apps.
 */
@Singleton
class PixelPlayPoTokenProvider @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:com.theveloper.pixelplay.di.YouTubeOkHttpClient private val okHttpClient: OkHttpClient,
    private val downloader: com.theveloper.pixelplay.data.youtube.newpipe.NewPipeDownloader
) : PoTokenProvider {

    private val lock = Any()

    /**
     * `NewPipe.init()` lo llamaba únicamente
     * [com.theveloper.pixelplay.data.youtube.newpipe.NewPipeStreamResolver], que va ÚLTIMO en
     * la cadena de estrategias. Este proveedor se usa mucho antes (lo llama InnerTubeClient),
     * así que [YoutubeParsingHelper.getClientVersion] se encontraba el downloader estático a
     * null y todo generar-poToken moría con NullPointerException — es decir, el poToken nunca
     * llegó a generarse ni una vez. Se inicializa aquí también, que es idempotente.
     */
    private fun ensureNewPipeInitialized() {
        if (NewPipe.getDownloader() == null) NewPipe.init(downloader)
    }
    private var webPoTokenVisitorData: String? = null
    private var webPoTokenStreamingPot: String? = null
    private var webPoTokenGenerator: PoTokenWebView? = null

    /**
     * Las identidades anónimas (`visitorData`) para las peticiones SIN cookie; ver [AnonymousSessions].
     *
     * Hacen falta porque el valor guardado en [com.theveloper.pixelplay.data.youtube.auth.YouTubeAuthManager]
     * puede ser todavía el placeholder heredado de InnerTune, que YouTube ya no acepta: sin
     * un visitorData válido responde "LOGIN_REQUIRED — Sign in to confirm you're not a bot"
     * incluso a vídeos públicos.
     */
    private val anonymousSessions = AnonymousSessions(
        fetch = { askForVisitorData() ?: visitorDataViaNewPipe() },
        log = { DiagnosticsLog.event("YouTube", it) },
    )

    private val sessionClient by lazy {
        okHttpClient.newBuilder().callTimeout(SESSION_CALL_TIMEOUT_SEC, TimeUnit.SECONDS).build()
    }

    fun anonymousSession(): AnonymousSessions.Session? = anonymousSessions.current()

    fun anonymousVisitorData(): String? = anonymousSessions.current()?.visitorData

    /** See [AnonymousSessions.replace]. Blocks while a new one is asked for. */
    fun replaceAnonymousSession(number: Int): Boolean = anonymousSessions.replace(number)

    fun isCurrentAnonymousSession(number: Int): Boolean = anonymousSessions.isCurrent(number)

    /** One small request to the endpoint YouTube's own pages use. Null when the answer holds none. */
    private fun askForVisitorData(): String? {
        val profile = InnerTubeContexts.WEB
        val request = Request.Builder()
            .url(InnerTubeContexts.endpoint(profile, "visitor_id", includeKey = false))
            .post(InnerTubeContexts.buildContext(profile).toString().toRequestBody("application/json".toMediaType()))
            .apply { InnerTubeContexts.headers(profile).forEach { (name, value) -> header(name, value) } }
            .build()
        return sessionClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            runCatching { JSONObject(response.body.string()) }.getOrNull()
                ?.optJSONObject("responseContext")
                ?.optString("visitorData")
                ?.takeIf { it.isNotBlank() }
        }
    }

    private fun visitorDataViaNewPipe(): String? {
        ensureNewPipeInitialized()
        val requestInfo = InnertubeClientRequestInfo.ofWebClient().apply {
            clientInfo.clientVersion = YoutubeParsingHelper.getClientVersion()
        }
        return YoutubeParsingHelper.getVisitorDataFromInnertube(
            requestInfo,
            NewPipe.getPreferredLocalization(),
            NewPipe.getPreferredContentCountry(),
            YoutubeParsingHelper.getYouTubeHeaders(),
            YoutubeParsingHelper.YOUTUBEI_V1_URL,
            null,
            false
        )
    }

    /**
     * Fetches the anonymous visitorData ahead of the first song (MusicService calls it in the
     * background when it starts), so the first tap of a fresh process doesn't wait for it: the live
     * check measured it on that tap's path (handoff/2026-12-09-fetch-speed.md). No-op once cached.
     */
    fun warmUp() {
        anonymousVisitorData()
    }

    private companion object {
        /** The first song waits for this answer. */
        const val SESSION_CALL_TIMEOUT_SEC = 6L
    }

    override fun getWebClientPoToken(videoId: String): PoTokenResult? = try {
        getWebClientPoTokenBlocking(videoId, forceRecreate = false)
    } catch (e: Exception) {
        Timber.w(e, "No se pudo generar poToken para $videoId")
        null
    }

    /**
     * Igual que [getWebClientPoToken] pero deja pasar la excepción tal cual, sin
     * envolverla ni convertirla en null. Solo para el sondeo de depuración: NewPipeExtractor
     * también se traga cualquier fallo del proveedor y lo convierte en "0 pistas de audio",
     * así que sin esto no hay forma de ver qué rompió realmente.
     */
    fun getWebClientPoTokenOrThrow(videoId: String): PoTokenResult =
        getWebClientPoTokenBlocking(videoId, forceRecreate = false)

    private fun getWebClientPoTokenBlocking(videoId: String, forceRecreate: Boolean): PoTokenResult {
        data class Snapshot(
            val generator: PoTokenWebView,
            val visitorData: String,
            val streamingPot: String,
            val wasRecreated: Boolean
        )

        val snapshot = synchronized(lock) {
            ensureNewPipeInitialized()
            val shouldRecreate = webPoTokenGenerator == null || forceRecreate ||
                webPoTokenGenerator!!.isExpired()

            if (shouldRecreate) {
                val requestInfo = InnertubeClientRequestInfo.ofWebClient().apply {
                    clientInfo.clientVersion = YoutubeParsingHelper.getClientVersion()
                }
                webPoTokenVisitorData = YoutubeParsingHelper.getVisitorDataFromInnertube(
                    requestInfo,
                    NewPipe.getPreferredLocalization(),
                    NewPipe.getPreferredContentCountry(),
                    YoutubeParsingHelper.getYouTubeHeaders(),
                    YoutubeParsingHelper.YOUTUBEI_V1_URL,
                    null,
                    false
                )

                // Cierra el WebView anterior fuera del lock no hace falta: close() ya se
                // encarga de saltar al hilo principal por su cuenta.
                webPoTokenGenerator?.close()
                // Nothing may keep pointing at the closed generator if the next steps fail:
                // the following call would reuse a dead WebView (or find the streaming pot
                // missing) instead of building a fresh one.
                webPoTokenGenerator = null
                webPoTokenStreamingPot = null
                val generator = PoTokenWebView.newPoTokenGenerator(context, okHttpClient)
                // El poToken de streaming hay que generarlo una vez, antes que cualquier otro.
                val streamingPot = try {
                    generator.generatePoToken(webPoTokenVisitorData!!)
                } catch (t: Throwable) {
                    generator.close()
                    throw t
                }
                webPoTokenGenerator = generator
                webPoTokenStreamingPot = streamingPot
            }

            Snapshot(webPoTokenGenerator!!, webPoTokenVisitorData!!, webPoTokenStreamingPot!!, shouldRecreate)
        }

        val playerPot = try {
            snapshot.generator.generatePoToken(videoId)
        } catch (t: Throwable) {
            if (snapshot.wasRecreated) {
                throw t
            }
            // Puede que el WebView se haya perdido (la app pasó a segundo plano, etc.).
            // Se reintenta una vez recreándolo desde cero.
            Timber.w(t, "Fallo generando poToken; reintentando desde cero")
            return getWebClientPoTokenBlocking(videoId, forceRecreate = true)
        }

        return PoTokenResult(snapshot.visitorData, playerPot, snapshot.streamingPot)
    }

    override fun getWebEmbedClientPoToken(videoId: String): PoTokenResult? = null

    override fun getAndroidClientPoToken(videoId: String): PoTokenResult? = null

    override fun getIosClientPoToken(videoId: String): PoTokenResult? = null
}

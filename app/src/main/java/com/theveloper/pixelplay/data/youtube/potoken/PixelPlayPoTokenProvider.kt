package com.theveloper.pixelplay.data.youtube.potoken

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.OkHttpClient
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

    @Volatile
    private var cachedAnonymousVisitorData: String? = null

    /**
     * Un `visitorData` recién emitido por InnerTube, para las peticiones SIN cookie.
     *
     * Hace falta porque el guardado en [com.theveloper.pixelplay.data.youtube.auth.YouTubeAuthManager]
     * puede ser todavía el placeholder heredado de InnerTune, que YouTube ya no acepta: sin
     * un visitorData válido responde "LOGIN_REQUIRED — Sign in to confirm you're not a bot"
     * incluso a vídeos públicos. Se pide una sola vez por proceso y se guarda en memoria, así
     * que no añade latencia salvo en la primera canción.
     */
    fun anonymousVisitorData(): String? {
        cachedAnonymousVisitorData?.let { return it }
        // A failed fetch is not retried by every request for 30 s: each search and player call asks,
        // and each would wait out the same dead request (under this lock, one after another).
        if (System.currentTimeMillis() - visitorDataFailedAtMs < VISITOR_DATA_RETRY_MS) return null
        return synchronized(lock) {
            cachedAnonymousVisitorData?.let { return@synchronized it }
            if (System.currentTimeMillis() - visitorDataFailedAtMs < VISITOR_DATA_RETRY_MS) return@synchronized null
            runCatching {
                ensureNewPipeInitialized()
                val requestInfo = InnertubeClientRequestInfo.ofWebClient().apply {
                    clientInfo.clientVersion = YoutubeParsingHelper.getClientVersion()
                }
                YoutubeParsingHelper.getVisitorDataFromInnertube(
                    requestInfo,
                    NewPipe.getPreferredLocalization(),
                    NewPipe.getPreferredContentCountry(),
                    YoutubeParsingHelper.getYouTubeHeaders(),
                    YoutubeParsingHelper.YOUTUBEI_V1_URL,
                    null,
                    false
                )
            }.onFailure {
                Timber.w(it, "No se pudo pedir un visitorData fresco")
            }.getOrNull()?.also { cachedAnonymousVisitorData = it }
                ?: run { visitorDataFailedAtMs = System.currentTimeMillis(); null }
        }
    }

    @Volatile
    private var visitorDataFailedAtMs = 0L

    /**
     * Fetches the anonymous visitorData ahead of the first song (MusicService calls it in the
     * background when it starts), so the first tap of a fresh process doesn't wait for it: the live
     * check measured it on that tap's path (handoff/2026-12-09-fetch-speed.md). No-op once cached.
     */
    fun warmUp() {
        anonymousVisitorData()
    }

    @Volatile
    private var visitorDataDroppedAtMs = 0L

    /**
     * Forgets the anonymous visitorData so the next request fetches a new one; true when it did. Called when every client
     * answered LOGIN_REQUIRED ("Sign in to confirm you're not a bot"): the cached value lived for the whole process, so once
     * YouTube stopped accepting it every song failed until the app was restarted (handoff/2026-12-09-playback-reliability.md).
     * At most once per [VISITOR_DATA_REFRESH_MS]: when the network itself is behind the bot check a new identity won't help,
     * and each song would otherwise pay one more fetch and one more round of clients.
     */
    fun dropAnonymousVisitorData(nowMs: Long = System.currentTimeMillis()): Boolean {
        synchronized(lock) {
            if (nowMs - visitorDataDroppedAtMs < VISITOR_DATA_REFRESH_MS) return false
            visitorDataDroppedAtMs = nowMs
            cachedAnonymousVisitorData = null
            visitorDataFailedAtMs = 0L
            return true
        }
    }

    private companion object {
        const val VISITOR_DATA_RETRY_MS = 30_000L
        const val VISITOR_DATA_REFRESH_MS = 60_000L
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

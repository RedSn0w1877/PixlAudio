package com.theveloper.pixelplay

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.ParcelFileDescriptor
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.theveloper.pixelplay.data.spotify.mirror.SpotifyMirrorWebPlayer
import java.util.concurrent.CopyOnWriteArrayList
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The hidden Spotify player on a real Android WebView: a loud sound inside its page must really play (that is what counts as
 * a listen), and still take no audio focus, show no media player, and stay muted, also with the screen off. No account needed:
 * the sound is a tone made in the page. [an ordinary page is noticed] is the control that proves these checks can fail.
 */
@RunWith(AndroidJUnit4::class)
class SilentPlayerDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focusChanges = CopyOnWriteArrayList<Int>()
    private val messages = CopyOnWriteArrayList<JSONObject>()
    private var player: SpotifyMirrorWebPlayer? = null
    private var plain: WebView? = null

    /** Stands in for PixlAudio's own player, which holds focus while music plays. */
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        )
        .setOnAudioFocusChangeListener { focusChanges += it }
        .build()

    @Before
    fun holdFocus() {
        shell("input keyevent KEYCODE_WAKEUP")
        assertThat(audio.requestAudioFocus(focus)).isEqualTo(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
    }

    @After
    fun letGo() {
        onMain {
            player?.retire()
            plain?.destroy()
        }
        audio.abandonAudioFocusRequest(focus)
        shell("input keyevent KEYCODE_WAKEUP")
        Thread.sleep(1_000)
    }

    @Test
    fun theHiddenPagePlaysWithoutBeingHeardOrSeen() {
        startHiddenPlayer()
        onMain { player!!.eval(LOUD_TONE) }
        assertPlaysOnSilently("screen on")

        // Whatever the page tries, it stays muted.
        onMain { player!!.eval("var a = window.__tone; a.muted = false; a.volume = 1; a.defaultMuted = false;") }
        assertPlaysOnSilently("after unmuting")

        shell("input keyevent KEYCODE_SLEEP")
        Thread.sleep(10_000)
        assertPlaysOnSilently("screen off")
    }

    @Test
    fun spotifysOwnScriptLoadsBehindTheGuard() {
        startHiddenPlayer()
        val token = awaitMessage("token", 30_000)
        assertWithMessage("Spotify's script asked for a sign-in; saw ${messages.map { it.optString("type") }}").that(token).isNotNull()
        assertThat(messages.any { it.optString("type") == "sdk" }).isTrue()
        assertThat(messages.none { it.optString("kind") == "guard" }).isTrue()
        // A sign-in Spotify doesn't know is reported, but only after the script has asked, and been answered, three times.
        val answered = HashSet<Int>()
        val deadline = System.currentTimeMillis() + 40_000
        fun refused() = messages.any { it.optString("kind") == "authentication_error" }
        while (!refused() && System.currentTimeMillis() < deadline) {
            messages.filter { it.optString("type") == "token" }.map { it.optInt("id") }.filter(answered::add).forEach { id ->
                onMain { player!!.eval("window.__pxToken($id, 'not-a-token')") }
            }
            Thread.sleep(100)
        }
        assertWithMessage("refusal reported; saw $messages").that(refused()).isTrue()
        assertThat(ourMediaSessions()).isEqualTo(0)
        assertThat(focusChanges).isEmpty()
    }

    @Test
    fun anOrdinaryPageIsNoticed() {
        onMain {
            plain = WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) = view.evaluateJavascript(LOUD_TONE, null)
                }
                loadDataWithBaseURL("https://example.com/", "<html><body></body></html>", "text/html", "utf-8", null)
            }
        }
        val deadline = System.currentTimeMillis() + 20_000
        while (focusChanges.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(250)
        assertWithMessage("an audible page takes the focus away").that(focusChanges).isNotEmpty()
    }

    private fun startHiddenPlayer() {
        val guard = context.assets.open(SpotifyMirrorWebPlayer.SILENCE_ASSET).bufferedReader().use { it.readText() }
        assertThat(SpotifyMirrorWebPlayer.isSupported()).isTrue()
        onMain {
            player = SpotifyMirrorWebPlayer(context) { json, _ -> messages += json }.also { it.start(guard) }
        }
        assertWithMessage("page loaded").that(awaitMessage("sdk", 30_000)).isNotNull()
    }

    private fun assertPlaysOnSilently(moment: String) {
        fun report(): JSONObject? {
            val before = messages.size
            onMain { player!!.eval("window.__pxSilenceReport()") }
            val deadline = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < deadline) {
                messages.drop(before).lastOrNull { it.optString("type") == "silence" }?.let { return it }
                Thread.sleep(50)
            }
            return null
        }
        Thread.sleep(1_500)
        val first = report()
        Thread.sleep(6_000)
        val second = report()
        assertWithMessage("$moment: reports").that(first != null && second != null).isTrue()
        assertWithMessage("$moment: playing").that(second!!.optInt("playing")).isEqualTo(1)
        assertWithMessage("$moment: loud").that(messages.filter { it.optString("type") == "silence" }.sumOf { it.optInt("loud") }).isEqualTo(0)
        // The tone is long: its clock really moved, not only the wall clock.
        assertWithMessage("$moment: clock moved").that(second.optLong("clock") - first!!.optLong("clock")).isAtLeast(4_000L)
        assertWithMessage("$moment: focus").that(focusChanges).isEmpty()
        assertWithMessage("$moment: media players").that(ourMediaSessions()).isEqualTo(0)
    }

    private fun ourMediaSessions(): Int =
        Regex("package=" + Regex.escape(context.packageName) + "\\s").findAll(shell("dumpsys media_session") + "\n").count()

    private fun awaitMessage(type: String, timeoutMs: Long): JSONObject? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            messages.firstOrNull { it.optString("type") == type }?.let { return it }
            Thread.sleep(100)
        }
        return null
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).bufferedReader().use { it.readText() }

    private companion object {
        /** Two minutes of a 440 Hz tone at full volume, made in the page and started like a player would. */
        const val LOUD_TONE = """
            (function () {
              var rate = 8000, seconds = 120, n = rate * seconds, b = new ArrayBuffer(44 + n * 2), v = new DataView(b);
              function s(o, t) { for (var i = 0; i < t.length; i++) v.setUint8(o + i, t.charCodeAt(i)); }
              s(0, 'RIFF'); v.setUint32(4, 36 + n * 2, true); s(8, 'WAVEfmt '); v.setUint32(16, 16, true); v.setUint16(20, 1, true);
              v.setUint16(22, 1, true); v.setUint32(24, rate, true); v.setUint32(28, rate * 2, true); v.setUint16(32, 2, true);
              v.setUint16(34, 16, true); s(36, 'data'); v.setUint32(40, n * 2, true);
              for (var i = 0; i < n; i++) v.setInt16(44 + i * 2, Math.round(20000 * Math.sin(2 * Math.PI * 440 * i / rate)), true);
              var a = document.createElement('audio');
              a.src = URL.createObjectURL(new Blob([b], { type: 'audio/wav' }));
              a.volume = 1;
              document.body.appendChild(a);
              window.__tone = a;
              a.play();
            })();
        """
    }
}

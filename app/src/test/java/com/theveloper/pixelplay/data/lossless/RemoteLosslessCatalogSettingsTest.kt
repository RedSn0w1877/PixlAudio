package com.theveloper.pixelplay.data.lossless

import org.robolectric.Shadows.shadowOf
import org.junit.Assert.assertNull
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RemoteLosslessCatalogSettingsTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val prefs: SharedPreferences
        get() = context.getSharedPreferences(RemoteLosslessCatalogSettings.PREFS_NAME, Context.MODE_PRIVATE)
    private val secrets: SharedPreferences
        get() = context.getSharedPreferences("test_secure_store", Context.MODE_PRIVATE)

    private val account = TidalCredentials(
        accessToken = "access-1",
        refreshToken = "refresh-1",
        clientId = "client-1",
        countryCode = "GB",
    )

    @Before
    fun emptyStores() {
        prefs.edit().clear().commit()
        secrets.edit().clear().commit()
    }

    /** A fresh instance over the same files, as after an app restart. */
    private fun open(
        store: (Context) -> SharedPreferences? = { secrets },
        retired: (String) -> Boolean = { RetiredTidalLogin.matches(it) },
        onSignInNeeded: (Boolean) -> Unit = {},
    ) = RemoteLosslessCatalogSettings(
        context = context,
        secretStoreFactory = store,
        autoWarm = false,
        isRetiredTidalLogin = retired,
        onSignInNeeded = onSignInNeeded,
    )

    /** The next build, installed over this one. */
    private fun update() {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).lastUpdateTime += 60_000L
    }

    @Test
    fun `a new install has no Tidal login`() = runBlocking {
        val settings = open()
        assertFalse(settings.loadTidalCredentials().isConfigured)
        assertEquals(TidalConnection.NOT_CONNECTED, settings.state.value.tidalConnection)
    }

    @Test
    fun `a sign-in, its renewals and a disconnect all survive a restart`() = runBlocking {
        assertTrue(open().saveTidalSignIn(account))

        val second = open()
        assertEquals(account, second.loadTidalCredentials())
        assertEquals(TidalConnection.CONNECTED, second.state.value.tidalConnection)
        assertEquals(TidalTokenSave.SAVED, second.replaceTidalTokens("refresh-1", "access-2", "refresh-2"))

        val third = open()
        assertEquals(account.copy(accessToken = "access-2", refreshToken = "refresh-2"), third.loadTidalCredentials())
        // An answer without a new refresh token keeps the one it was made with.
        assertEquals(TidalTokenSave.SAVED, third.replaceTidalTokens("refresh-2", "access-3", null))
        assertEquals("refresh-2", third.currentTidalCredentials().refreshToken)
        third.clearTidalSignIn()

        val fourth = open()
        assertFalse(fourth.loadTidalCredentials().isConfigured)
        assertEquals(TidalConnection.NOT_CONNECTED, fourth.state.value.tidalConnection)
    }

    @Test
    fun `a renewal that answers after the account changed is dropped`() = runBlocking {
        val settings = open()
        settings.saveTidalSignIn(account.copy(refreshToken = "someone-else"))
        assertEquals(TidalTokenSave.SUPERSEDED, settings.replaceTidalTokens("refresh-1", "late", "late"))
        assertEquals("access-1", settings.currentTidalCredentials().accessToken)

        settings.clearTidalSignIn()
        assertEquals(TidalTokenSave.SUPERSEDED, settings.replaceTidalTokens("someone-else", "late", "late"))
        assertFalse(open().loadTidalCredentials().isConfigured)
    }

    @Test
    fun `a refused login needs sign-in until there is a new one`() = runBlocking {
        val settings = open()
        settings.saveTidalSignIn(account)
        settings.markTidalSignInNeeded("an-older-refresh-token")
        assertEquals(TidalConnection.CONNECTED, settings.state.value.tidalConnection)

        settings.markTidalSignInNeeded("refresh-1")
        val restarted = open()
        restarted.loadConfig()
        assertTrue(restarted.isTidalSignInNeeded())
        assertEquals(TidalConnection.NEEDS_SIGN_IN, restarted.state.value.tidalConnection)

        restarted.saveTidalSignIn(account.copy(accessToken = "access-9", refreshToken = "refresh-9"))
        assertEquals(TidalConnection.CONNECTED, open().also { it.loadConfig() }.state.value.tidalConnection)
    }

    @Test
    fun `an install that still holds the retired login is signed out for good`() = runBlocking {
        open().saveTidalSignIn(account)

        val upgraded = open(retired = { it == "refresh-1" })
        assertFalse(upgraded.loadTidalCredentials().isConfigured)
        assertEquals(TidalConnection.NOT_CONNECTED, upgraded.state.value.tidalConnection)
        assertFalse(secrets.contains("tidal_refresh_token"))
        assertFalse(secrets.contains("tidal_access_token"))
        assertFalse(open().loadTidalCredentials().isConfigured)
    }

    @Test
    fun `the retired login is recognised by fingerprint only`() {
        val fingerprint = RetiredTidalLogin.sha256("shared-login")
        assertTrue(RetiredTidalLogin.matches(" shared-login\n", fingerprint))
        assertFalse(RetiredTidalLogin.matches("my-own-login", fingerprint))
        assertFalse(RetiredTidalLogin.matches("my-own-login"))
        assertFalse(RetiredTidalLogin.matches(""))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", RetiredTidalLogin.sha256("abc"))
    }

    @Test
    fun `secure storage that opens on the second try still gives the login back`() = runBlocking {
        open().saveTidalSignIn(account)
        var calls = 0
        val settings = open(store = { if (calls++ == 0) null else secrets })
        assertFalse(settings.loadTidalCredentials().isConfigured)
        assertTrue(settings.state.value.secureStorageUnavailable)

        assertTrue(settings.saveTidalSignIn(account.copy(accessToken = "access-5")))
        assertEquals("access-5", settings.loadTidalCredentials().accessToken)
        assertFalse(settings.state.value.secureStorageUnavailable)
    }

    @Test
    fun `other fields saved while secure storage is out don't hide the login`() = runBlocking {
        open().saveTidalSignIn(account)
        var opens = false
        val settings = open(store = { secrets.takeIf { opens } })
        assertFalse(settings.loadTidalCredentials().isConfigured)
        assertTrue(settings.save("", ""))
        settings.clear()
        assertFalse(settings.loadTidalCredentials().isConfigured)
        opens = true
        // Tried again every half minute; here at once.
        RemoteLosslessCatalogSettings::class.java.getDeclaredField("secretStoreFailedAtNs").apply { isAccessible = true }
            .setLong(settings, System.nanoTime() - 60_000_000_000L)
        assertEquals(account, settings.loadTidalCredentials())
    }

    @Test
    fun `a sign-in is not claimed when secure storage is out`() = runBlocking {
        val settings = open(store = { null })
        assertFalse(settings.saveTidalSignIn(account))
        assertEquals(TidalConnection.NOT_CONNECTED, settings.state.value.tidalConnection)
    }

    @Test
    fun `a refusal counts for the build that got it, the next one asks again`() = runBlocking {
        open().run {
            saveTidalSignIn(account)
            markTidalSignInNeeded("refresh-1")
        }
        assertEquals(TidalConnection.NEEDS_SIGN_IN, open().also { it.loadConfig() }.state.value.tidalConnection)
        update()
        assertEquals(TidalConnection.CONNECTED, open().also { it.loadConfig() }.state.value.tidalConnection)
    }

    @Test
    fun `whether a login can be renewed is remembered with it, and tried again by the next build`() = runBlocking {
        val payload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"exp":1900000000}""".toByteArray())
        val settings = open()
        settings.saveTidalSignIn(account.copy(accessToken = "h.$payload.s"))
        assertNull(settings.isTidalRenewable())
        assertNull(settings.state.value.tidalEndsAtMs)

        settings.markTidalNotRenewable("somebody-else")
        assertNull(settings.isTidalRenewable())
        settings.markTidalNotRenewable("refresh-1")
        assertEquals(1_900_000_000_000L, open().also { it.loadConfig() }.state.value.tidalEndsAtMs)

        update()
        assertNull(open().also { it.loadConfig() }.isTidalRenewable())

        val renewed = open()
        renewed.loadConfig()
        renewed.replaceTidalTokens("refresh-1", "access-2", null)
        assertEquals(true, open().also { it.loadConfig() }.isTidalRenewable())
        assertNull(renewed.state.value.tidalEndsAtMs)
        renewed.saveTidalSignIn(account)
        assertNull(open().also { it.loadConfig() }.isTidalRenewable())
    }

    @Test
    fun `the listener is told once that a sign-in ended, and it is taken back with the next one`() = runBlocking {
        val told = mutableListOf<Boolean>()
        val settings = open(onSignInNeeded = { told += it })
        settings.saveTidalSignIn(account)
        repeat(2) { settings.markTidalSignInNeeded("refresh-1") }
        settings.saveTidalSignIn(account.copy(refreshToken = "refresh-2"))
        assertEquals(listOf(false, true, false), told)
    }
}

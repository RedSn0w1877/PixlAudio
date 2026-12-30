package com.theveloper.pixelplay.data.listenparty

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.annotation.RequiresApi
import com.theveloper.pixelplay.listenparty.PartyInvite
import com.theveloper.pixelplay.listenparty.PartyRules
import com.theveloper.pixelplay.listenparty.PartyText
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.ArrayDeque
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import timber.log.Timber

/** Parties on the Wi-Fi by Bonjour / DNS-SD (`_pixlparty._tcp`), the same service iPhones announce and browse. */
@Singleton
class PartyDiscovery @Inject constructor(
    @ApplicationContext private val context: Context,
) : PartyRadio {
    private val nsd by lazy { context.getSystemService(NsdManager::class.java) }
    private var announcement: NsdManager.RegistrationListener? = null

    override fun announce(name: String, partyId: String, port: Int) {
        stopAnnouncing()
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = PartyRules.SERVICE_TYPE
            setPort(port)
            setAttribute("v", PartyRules.VERSION.toString())
            setAttribute("id", partyId)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) =
                Timber.w("listen party: not announced (%d); the code still works", errorCode)
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            announcement = listener
        } catch (e: RuntimeException) {
            Timber.w(e, "listen party: not announced; the code still works")
        }
    }

    override fun stopAnnouncing() {
        val listener = announcement ?: return
        announcement = null
        runCatching { nsd.unregisterService(listener) }
    }

    override fun nearby(): Flow<List<NearbyParty>> = callbackFlow {
        // Android 13 and older only hear multicast while an app holds this.
        val multicast = runCatching {
            context.applicationContext.getSystemService(WifiManager::class.java).createMulticastLock("listen-party").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        val finder = Finder(nsd) { trySend(it) }
        finder.start()
        awaitClose {
            finder.stop()
            runCatching { multicast?.release() }
        }
    }.conflate()

    /** The Wi-Fi's address first; the phone's own hotspot when it is the one that makes the network. */
    override fun address(): String? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        try {
            @Suppress("DEPRECATION")
            for (network in connectivity.allNetworks) {
                val can = connectivity.getNetworkCapabilities(network) ?: continue
                val local = can.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || can.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                if (!local || can.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                val address = connectivity.getLinkProperties(network)?.linkAddresses.orEmpty().firstNotNullOfOrNull { usable(it.address) }
                if (address != null) return address
            }
            for (face in NetworkInterface.getNetworkInterfaces()) {
                if (!face.isUp || HOTSPOT_NAMES.none { face.name.startsWith(it) }) continue
                for (address in face.inetAddresses) usable(address)?.let { return it }
            }
        } catch (e: Exception) {
            Timber.w(e, "listen party: no address")
        }
        return null
    }

    private fun usable(address: InetAddress): String? =
        (address as? Inet4Address)?.takeIf { !it.isLoopbackAddress }?.hostAddress?.takeIf(PartyInvite::isPrivateIpv4)

    /** One search. Its callbacks all land on one thread. */
    private class Finder(private val nsd: NsdManager, private val onFound: (List<NearbyParty>) -> Unit) {
        private val executor = Executors.newSingleThreadExecutor { Thread(it, "party-find").apply { isDaemon = true } }
        private val found = LinkedHashMap<String, NearbyParty>()
        private val watching = HashMap<String, Any>()

        // Before Android 14 the system resolves one service at a time.
        private val waiting = ArrayDeque<NsdServiceInfo>()
        private var resolving = false
        private var stopped = false

        private val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, errorCode: Int) = Timber.w("listen party: can't search (%d)", errorCode)
            override fun onStopDiscoveryFailed(type: String, errorCode: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) = later { look(info) }
            override fun onServiceLost(info: NsdServiceInfo) = later { lose(info.serviceName) }
        }

        fun start() {
            try {
                nsd.discoverServices(PartyRules.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            } catch (e: RuntimeException) {
                Timber.w(e, "listen party: can't search")
            }
        }

        fun stop() {
            runCatching { nsd.stopServiceDiscovery(listener) }
            later {
                stopped = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) watching.values.toList().forEach(::unwatch)
                watching.clear()
                executor.shutdown()
            }
        }

        private fun later(block: () -> Unit) {
            runCatching { executor.execute { if (!stopped) runCatching(block).onFailure { Timber.w(it, "listen party: search") } } }
        }

        private fun look(info: NsdServiceInfo) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                watch(info)
            } else {
                waiting.add(info)
                resolveNext()
            }
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        private fun watch(info: NsdServiceInfo) {
            if (watching.containsKey(info.serviceName)) return
            val name = info.serviceName
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = lose(name)
                override fun onServiceUpdated(info: NsdServiceInfo) = seen(name, info, info.hostAddresses)
                override fun onServiceLost() = lose(name)
                override fun onServiceInfoCallbackUnregistered() = Unit
            }
            watching[name] = callback
            nsd.registerServiceInfoCallback(info, { command -> runCatching { executor.execute(command) } }, callback)
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        private fun unwatch(callback: Any) {
            runCatching { nsd.unregisterServiceInfoCallback(callback as NsdManager.ServiceInfoCallback) }
        }

        @Suppress("DEPRECATION")
        private fun resolveNext() {
            if (resolving) return
            val info = waiting.poll() ?: return
            resolving = true
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(failed: NsdServiceInfo, errorCode: Int) = later {
                    resolving = false
                    resolveNext()
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) = later {
                    seen(info.serviceName, resolved, listOfNotNull(resolved.host))
                    resolving = false
                    resolveNext()
                }
            })
        }

        private fun seen(key: String, info: NsdServiceInfo, addresses: List<InetAddress>) {
            if (stopped) return
            val address = addresses.firstOrNull { it is Inet4Address && PartyInvite.isPrivateIpv4(it.hostAddress.orEmpty()) } ?: return
            val version = info.attributes["v"]?.decodeToString()
            val name = PartyText.clean(info.serviceName, PartyRules.MAX_NAME)
            if (name.isEmpty() || info.port !in 1..65_535 || version.isNullOrEmpty()) return
            val id = info.attributes["id"]?.decodeToString()?.takeIf(PartyText::isKey) ?: key
            found[key] = NearbyParty(id, name, InetSocketAddress(address, info.port))
            onFound(found.values.toList())
        }

        private fun lose(key: String) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) watching.remove(key)?.let(::unwatch)
            if (found.remove(key) != null) onFound(found.values.toList())
        }
    }

    private companion object {
        val HOTSPOT_NAMES = listOf("ap", "swlan", "wlan", "softap")
    }
}

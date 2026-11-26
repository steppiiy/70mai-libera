package it.liberafvg.dashcam70mai.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.RouteInfo
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import it.liberafvg.dashcam70mai.util.CameraIps
import it.liberafvg.dashcam70mai.util.WifiDiagnostic
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Proxy
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Finds the dashcam Wi-Fi (even when it has no INTERNET / VALIDATED
 * capability) and binds the process so traffic does not go over mobile data.
 */
class CameraNetwork(context: Context) {

    private val appContext = context.applicationContext
    private val connectivity: ConnectivityManager? =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val wifiManager: WifiManager? =
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val requested = ConcurrentHashMap<Network, Boolean>()
    private val callbacks = mutableListOf<ConnectivityManager.NetworkCallback>()

    private fun newCallback(): ConnectivityManager.NetworkCallback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                requested[network] = true
            }

            override fun onLost(network: Network) {
                requested.remove(network)
                if (boundNetwork == network) {
                    boundNetwork = null
                    boundClient = null
                }
            }

            override fun onUnavailable() = Unit
        }

    @Volatile
    var boundNetwork: Network? = null
        private set

    @Volatile
    private var boundClient: OkHttpClient? = null

    @Volatile
    var lastSnapshot: WifiDiagnostic = WifiDiagnostic(wifiFound = false)
        private set

    @Volatile
    private var started = false

    private val cellular = ConcurrentHashMap<Network, Boolean>()
    private val _mobileData = MutableStateFlow(false)

    /**
     * Live "mobile data with internet" state from a cellular network
     * callback, so the UI does not keep a value read before airplane mode.
     */
    val mobileDataFlow: StateFlow<Boolean> = _mobileData.asStateFlow()

    private val cellularCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            cellular[network] = true
            _mobileData.value = cellular.isNotEmpty()
        }

        override fun onLost(network: Network) {
            cellular.remove(network)
            _mobileData.value = cellular.isNotEmpty()
        }
    }

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .proxy(Proxy.NO_PROXY)
        .dns(LiteralDns)
        .build()

    @Synchronized
    fun start() {
        if (started) return
        val cm = connectivity ?: return
        started = true
        val wifi = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val wifiOffline = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            .build()
        fun track(label: String, block: (ConnectivityManager.NetworkCallback) -> Unit) {
            val cb = newCallback()
            callbacks += cb
            try {
                block(cb)
            } catch (e: Exception) {
                lastSnapshot = lastSnapshot.copy(
                    notes = lastSnapshot.notes + "$label: ${e.javaClass.simpleName}: ${e.message}"
                )
            }
        }
        track("requestNetwork(wifi)") { cm.requestNetwork(wifi, it) }
        track("requestNetwork(wifi senza internet)") { cm.requestNetwork(wifiOffline, it) }
        track("registerNetworkCallback(wifi)") { cm.registerNetworkCallback(wifi, it) }
        try {
            cm.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(),
                cellularCallback
            )
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun stop() {
        val cm = connectivity ?: return
        if (!started) return
        started = false
        callbacks.forEach { cb ->
            try {
                cm.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
            }
        }
        callbacks.clear()
        try {
            cm.unregisterNetworkCallback(cellularCallback)
        } catch (_: Exception) {
        }
        cellular.clear()
        unbind()
        requested.clear()
    }

    suspend fun refresh(waitMs: Long = 4_000L): WifiDiagnostic {
        start()
        val deadline = System.currentTimeMillis() + waitMs
        var snapshot = inspect()
        while (!snapshot.wifiFound && System.currentTimeMillis() < deadline) {
            delay(250)
            snapshot = inspect()
        }
        if (snapshot.wifiFound) {
            bind(snapshot)
            snapshot = inspect()
        } else {
            unbind()
        }
        lastSnapshot = snapshot
        return snapshot
    }

    fun okHttp(): OkHttpClient? = boundClient

    /**
     * Human-readable label of the network a request used, e.g.
     * "Wi-Fi net 105, processo vincolato: sì".
     */
    fun describe(network: Network?): String {
        if (network == null) return "nessuna rete (predefinita del sistema)"
        val cm = connectivity ?: return "net $network"
        val caps = try { cm.getNetworkCapabilities(network) } catch (_: Exception) { null }
        val kind = when {
            caps == null -> "rete persa"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULARE"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "altro"
        }
        val processNet = try { cm.boundNetworkForProcess } catch (_: Exception) { null }
        return "$kind net $network, processo vincolato: ${if (processNet == network) "sì" else "no (${processNet ?: "nessuno"})"}"
    }

    fun network(): Network? = boundNetwork

    fun bind(): Boolean = bind(lastSnapshot)

    fun unbind() {
        try {
            connectivity?.bindProcessToNetwork(null)
        } catch (_: Exception) {
        }
        boundNetwork = null
        boundClient = null
    }

    private fun bind(snapshot: WifiDiagnostic): Boolean {
        val cm = connectivity ?: return false
        val network = chooseWifiNetwork() ?: return false
        val bound = try {
            cm.bindProcessToNetwork(network)
        } catch (_: Exception) {
            false
        }
        boundNetwork = network
        boundClient = baseClient.newBuilder()
            .socketFactory(network.socketFactory)
            .proxy(Proxy.NO_PROXY)
            .dns(LiteralDns)
            .build()
        lastSnapshot = snapshot.copy(
            bound = bound || boundClient != null,
            bindMethod = if (bound) {
                "bindProcessToNetwork + socketFactory"
            } else {
                "socketFactory (bindProcessToNetwork=false)"
            }
        )
        return boundClient != null
    }

    private fun inspect(): WifiDiagnostic {
        val cm = connectivity ?: return WifiDiagnostic(
            wifiFound = false,
            notes = listOf("ConnectivityManager assente")
        )
        @Suppress("DEPRECATION")
        val all = (cm.allNetworks.toList() + requested.keys).distinct()
        val notes = mutableListOf<String>()
        for (network in all) {
            val caps = cm.getNetworkCapabilities(network)
            val link = cm.getLinkProperties(network)
            notes += "rete $network: " + transportsOf(caps) +
                ", IPv4 ${ipv4Of(link) ?: "—"}, iface ${link?.interfaceName ?: "—"}" +
                if (caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) " (VPN)" else ""
        }
        var best: ScoredWifi? = null
        for (network in all) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
            val link = cm.getLinkProperties(network)
            val scored = score(network, caps, link)
            if (best == null || scored.score > best.score) best = scored
        }
        val mobile = all.any { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@any false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        _mobileData.value = mobile
        if (best == null) {
            return WifiDiagnostic(
                wifiFound = false,
                mobileDataActive = mobile,
                networksCounted = all.size,
                notes = notes
            )
        }
        return WifiDiagnostic(
            wifiFound = true,
            ssid = best.ssid,
            phoneIpv4 = best.phoneIpv4,
            gateway = best.gateway,
            dns = best.dns,
            hasInternet = best.hasInternet,
            hasValidated = best.hasValidated,
            mobileDataActive = mobile,
            networksCounted = all.size,
            bindMethod = lastSnapshot.bindMethod,
            bound = boundNetwork != null,
            wifiNetwork = describe(best.network),
            vpnActive = all.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true },
            notes = notes
        )
    }

    private fun chooseWifiNetwork(): Network? {
        val cm = connectivity ?: return null
        @Suppress("DEPRECATION")
        val all = (cm.allNetworks.toList() + requested.keys).distinct()
        var best: ScoredWifi? = null
        for (network in all) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
            val link = cm.getLinkProperties(network)
            val scored = score(network, caps, link)
            if (best == null || scored.score > best.score) best = scored
        }
        return best?.network
    }

    private fun score(
        network: Network,
        caps: NetworkCapabilities,
        link: LinkProperties?
    ): ScoredWifi {
        val phone = ipv4Of(link)
        val gateways = gatewaysOf(link)
        val gateway = gateways.firstOrNull()
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val hasValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        var score = 10
        if (!hasInternet) score += 40
        if (!hasValidated) score += 10
        if (gateway == CameraIps.DEFAULT || phone?.startsWith("192.168.0.") == true) score += 30
        if (gateway != null) score += 15
        if (phone != null) score += 5
        return ScoredWifi(
            network = network,
            score = score,
            phoneIpv4 = phone,
            gateway = gateway,
            dns = link?.dnsServers?.mapNotNull { (it as? Inet4Address)?.hostAddress ?: it.hostAddress } ?: emptyList(),
            hasInternet = hasInternet,
            hasValidated = hasValidated,
            ssid = ssidOf(caps)
        )
    }

    private fun transportsOf(caps: NetworkCapabilities?): String {
        if (caps == null) return "nessuna capacità"
        val parts = mutableListOf<String>()
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) parts += "Wi-Fi"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) parts += "cellulare"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) parts += "VPN"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) parts += "ethernet"
        if (parts.isEmpty()) parts += "altro"
        val flags = mutableListOf<String>()
        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) flags += "INTERNET"
        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) flags += "VALIDATED"
        return parts.joinToString("+") + if (flags.isEmpty()) "" else " [" + flags.joinToString(",") + "]"
    }

    private fun ipv4Of(link: LinkProperties?): String? {
        return link?.linkAddresses
            ?.mapNotNull { it.address as? Inet4Address }
            ?.mapNotNull { it.hostAddress }
            ?.firstOrNull()
    }

    private fun gatewaysOf(link: LinkProperties?): List<String> {
        val out = LinkedHashSet<String>()
        if (link == null) {
            legacyDhcpGateway()?.let { out.add(it) }
            return out.toList()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            (link.dhcpServerAddress as? Inet4Address)?.hostAddress?.let { out.add(it) }
        }
        for (route in link.routes) {
            val gw = gatewayOf(route) ?: continue
            if (route.isDefaultRoute) {
                out.add(gw)
            }
        }
        for (route in link.routes) {
            gatewayOf(route)?.let { out.add(it) }
        }
        if (out.isEmpty()) {
            legacyDhcpGateway()?.let { out.add(it) }
        }
        return out.toList()
    }

    private fun gatewayOf(route: RouteInfo): String? {
        val gw = route.gateway as? Inet4Address ?: return null
        val host = gw.hostAddress ?: return null
        if (host == "0.0.0.0") return null
        return host
    }

    @Suppress("DEPRECATION")
    private fun legacyDhcpGateway(): String? {
        val gateway = wifiManager?.dhcpInfo?.gateway ?: 0
        if (gateway == 0) return null
        return String.format(
            Locale.US,
            "%d.%d.%d.%d",
            gateway and 0xff,
            gateway shr 8 and 0xff,
            gateway shr 16 and 0xff,
            gateway shr 24 and 0xff
        )
    }

    private fun ssidOf(caps: NetworkCapabilities): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val info = caps.transportInfo as? WifiInfo
                sanitizeSsid(info?.ssid)
            } else {
                @Suppress("DEPRECATION")
                sanitizeSsid(wifiManager?.connectionInfo?.ssid)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun sanitizeSsid(raw: String?): String? {
        val value = raw?.trim()?.removePrefix("\"")?.removeSuffix("\"")
        return value?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    }

    private data class ScoredWifi(
        val network: Network,
        val score: Int,
        val phoneIpv4: String?,
        val gateway: String?,
        val dns: List<String>,
        val hasInternet: Boolean,
        val hasValidated: Boolean,
        val ssid: String?
    )

    /**
     * Resolves literal IPv4 addresses without a DNS lookup on the default
     * (often cellular) network.
     */
    object LiteralDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (CameraIps.isIpv4(hostname)) {
                val parts = hostname.split('.').map { it.toInt().toByte() }.toByteArray()
                return listOf(InetAddress.getByAddress(hostname, parts))
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }
}

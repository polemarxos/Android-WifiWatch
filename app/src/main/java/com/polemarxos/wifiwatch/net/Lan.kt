package com.polemarxos.wifiwatch.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.os.Build
import java.net.Inet4Address

/** The Wi-Fi link the phone is on right now. */
data class Link(
    val network: Network?,
    val ip: String,
    val prefix: Int,
    val gateway: String,
    val dns: List<String>,
    /** OPEN, WEP, WPA2, WPA3, ENTERPRISE or null when Android does not say. */
    val security: String?,
)

object Lan {
    /** null when not on Wi-Fi (mobile data, no network, or Wi-Fi without IPv4). */
    fun current(context: Context): Link? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val wifi = cm.allNetworksCompat().firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } ?: return null
        val lp = cm.getLinkProperties(wifi) ?: return null
        val addr = lp.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        val gw = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
            ?: return null
        val dns = lp.dnsServers.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
        return Link(wifi, addr.address.hostAddress ?: return null, addr.prefixLength, gw, dns, security(cm, wifi))
    }

    @Suppress("DEPRECATION")
    private fun ConnectivityManager.allNetworksCompat(): List<Network> {
        // The active network may be a VPN (e.g. WireGuard); we want the Wi-Fi underneath it.
        val active = activeNetwork
        return listOfNotNull(active) + allNetworks.filter { it != active }
    }

    private fun security(cm: ConnectivityManager, n: Network): String? {
        if (Build.VERSION.SDK_INT < 31) return null
        val info = cm.getNetworkCapabilities(n)?.transportInfo as? WifiInfo ?: return null
        return when (runCatching { info.currentSecurityType }.getOrDefault(-1)) {
            WifiInfo.SECURITY_TYPE_OPEN -> "OPEN"
            WifiInfo.SECURITY_TYPE_WEP -> "WEP"
            WifiInfo.SECURITY_TYPE_PSK -> "WPA2"
            WifiInfo.SECURITY_TYPE_SAE, WifiInfo.SECURITY_TYPE_OWE -> "WPA3"
            WifiInfo.SECURITY_TYPE_EAP, WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE,
            WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE_192_BIT -> "ENTERPRISE"
            else -> null
        }
    }
}

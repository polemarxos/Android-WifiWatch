package com.polemarxos.wifiwatch.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.os.Build
import com.polemarxos.wifiwatch.core.Subnet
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
    /** Wi-Fi interface (e.g. wlan0), used to send ping/ICMP past a VPN. */
    val iface: String? = null,
    val vpnActive: Boolean = false,
)

object Lan {
    /**
     * Set when Android refused to tie a socket to the Wi-Fi (EPERM): a VPN that routes everything
     * (e.g. Aspida) and does not let apps bypass it. The socket is then used without binding.
     */
    @Volatile var vpnBlocks = false

    /** Ties [socket] to the Wi-Fi network; false (and [vpnBlocks]) when the VPN does not allow it. */
    fun bind(network: Network?, socket: Any): Boolean {
        if (network == null) return false
        return try {
            when (socket) {
                is java.net.Socket -> network.bindSocket(socket)
                is java.net.DatagramSocket -> network.bindSocket(socket)
            }
            true
        } catch (e: Exception) {
            vpnBlocks = true
            false
        }
    }

    /**
     * null when not on Wi-Fi (mobile data, no network, or Wi-Fi without IPv4).
     * With a VPN on (e.g. Aspida's WireGuard) Android reports the VPN as a Wi-Fi network too; it is skipped,
     * because its address is the tunnel's and it has no real gateway.
     */
    @Suppress("DEPRECATION")
    fun current(context: Context): Link? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        var vpn = false
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            ) {
                vpn = true
                continue
            }
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
            val lp = cm.getLinkProperties(n) ?: continue
            val addr = lp.linkAddresses.firstOrNull { it.address is Inet4Address } ?: continue
            val ip = addr.address.hostAddress ?: continue
            val gw = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
                ?.takeIf { Subnet.usableGateway(it) } ?: continue
            val dns = lp.dnsServers.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
            return Link(n, ip, addr.prefixLength, gw, dns, security(cm, n), lp.interfaceName, vpn || hasVpn(cm))
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun hasVpn(cm: ConnectivityManager) = cm.allNetworks.any {
        cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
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

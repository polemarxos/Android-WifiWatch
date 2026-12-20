package com.polemarxos.wifiwatch.core

/**
 * Device identity and merging of a fresh scan into what is already known.
 *
 * Android 10+ does not let apps read MAC addresses of other devices, so a device is recognised by the
 * strongest thing it tells about itself: MAC (from NetBIOS), UPnP UDN, mDNS host name, NetBIOS name,
 * reverse-DNS name, and only as a last resort its IP address.
 */
object Inventory {
    fun keyFor(mac: String?, udn: String?, mdnsHost: String?, netbios: String?, rdns: String?, ip: String): String = when {
        // Private (random) MACs are stable per network on Android and iOS, so they still identify a device here.
        mac != null && Subnet.isMac(mac) -> "mac:${Subnet.normMac(mac)}"
        !udn.isNullOrBlank() -> "upnp:${udn.lowercase()}"
        !mdnsHost.isNullOrBlank() -> "mdns:${mdnsHost.lowercase()}"
        !netbios.isNullOrBlank() -> "nb:${netbios.lowercase()}"
        !rdns.isNullOrBlank() && !rdns.equals(ip, true) -> "dns:${rdns.lowercase()}"
        else -> "ip:$ip"
    }

    fun isWeak(key: String) = key.startsWith("ip:")

    data class Result(val devices: List<Device>, val added: List<Device>)

    fun merge(previous: List<Device>, scanned: List<Device>, now: Long): Result {
        val left = previous.toMutableList()
        val merged = ArrayList<Device>()
        val added = ArrayList<Device>()
        // Strong identities first, so an IP-only entry cannot steal a known device's slot.
        for (s in scanned.sortedBy { if (isWeak(it.key)) 1 else 0 }) {
            val p = left.firstOrNull { it.key == s.key }
                ?: left.firstOrNull { s.mac != null && it.mac.equals(s.mac, true) }
                ?: left.firstOrNull { s.hostname != null && it.hostname.equals(s.hostname, true) }
                ?: left.firstOrNull { isWeak(it.key) && it.ip == s.ip }
                ?: left.firstOrNull { isWeak(s.key) && it.ip == s.ip && it.online }
            if (p == null) {
                val d = s.copy(firstSeen = now, lastSeen = now, online = true)
                merged += d
                added += d
                continue
            }
            left.remove(p)
            merged += p.copy(
                key = if (isWeak(p.key) && !isWeak(s.key)) s.key else p.key,
                ip = s.ip,
                name = s.name ?: p.name,
                hostname = s.hostname ?: p.hostname,
                vendor = s.vendor ?: p.vendor,
                model = s.model ?: p.model,
                mac = s.mac ?: p.mac,
                type = if (s.type != DeviceType.UNKNOWN && !(s.guessed && !p.guessed && p.type != DeviceType.UNKNOWN)) s.type else p.type,
                guessed = if (s.type != DeviceType.UNKNOWN && !(s.guessed && !p.guessed && p.type != DeviceType.UNKNOWN)) s.guessed else p.guessed,
                services = s.services.ifEmpty { p.services },
                openPorts = s.openPorts.ifEmpty { p.openPorts },
                pingMs = s.pingMs ?: p.pingMs,
                lastSeen = now,
                isSelf = s.isSelf,
                isGateway = s.isGateway,
                online = true,
            )
        }
        merged += left.map { it.copy(online = false) }
        return Result(merged.sortedBy { Subnet.sortKey(it.ip) }, added)
    }

    /** Devices worth a "new device" notification. */
    fun toNotify(added: List<Device>, baselineDone: Boolean): List<Device> =
        if (!baselineDone) emptyList() else added.filter { !it.isSelf && !it.isGateway && !it.trusted }
}

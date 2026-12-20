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
        !mdnsHost.isNullOrBlank() && !isRotating(mdnsHost) -> "mdns:${mdnsHost.lowercase()}"
        !netbios.isNullOrBlank() -> "nb:${netbios.lowercase()}"
        !rdns.isNullOrBlank() && !rdns.equals(ip, true) -> "dns:${rdns.lowercase()}"
        else -> "ip:$ip"
    }

    fun isWeak(key: String) = key.startsWith("ip:") || isRotating(key.substringAfter(':'))

    /**
     * Android 12+ phones announce a random mDNS name ("Android_OZPWXOW8") that changes from time to time,
     * so it never identifies a device.
     */
    fun isRotating(name: String?): Boolean = name != null && Regex("(?i)^android[_-][a-z0-9]{6,12}$").matches(name.trim())

    private fun rank(key: String) = when {
        isWeak(key) -> 0
        key.startsWith("mac:") -> 5
        key.startsWith("upnp:") -> 4
        key.startsWith("mdns:") -> 3
        key.startsWith("nb:") -> 2
        else -> 1
    }

    /**
     * Everything that identifies [d]. Two entries that share any of these are the same device.
     * Names that several devices share right now (e.g. "TPRI-DEVICE") are left out.
     */
    private fun tokens(d: Device, shared: Set<String>): Set<String> {
        val t = HashSet<String>()
        if (!isWeak(d.key)) {
            t += d.key
            if (d.key.startsWith("mdns:") || d.key.startsWith("nb:") || d.key.startsWith("dns:")) t += "id:" + d.key.substringAfter(':')
        }
        d.mac?.takeIf { Subnet.isMac(it) }?.let { t += "mac:" + Subnet.normMac(it) }
        for (n in listOfNotNull(d.hostname, d.name)) {
            val l = n.lowercase().trim()
            if (l.isNotEmpty() && l !in shared && !isRotating(l) && l != d.ip) t += "id:$l"
        }
        return t
    }

    private fun sharedNames(list: List<Device>): Set<String> =
        list.flatMap { d -> listOfNotNull(d.name, d.hostname).map { it.lowercase().trim() }.distinct() }
            .groupingBy { it }.eachCount().filter { it.value > 1 }.keys

    /** Joins two entries of the same device: newer facts from [a], the user's choices from either. */
    private fun join(a: Device, b: Device): Device = a.copy(
        key = if (rank(b.key) > rank(a.key)) b.key else a.key,
        name = a.name ?: b.name, hostname = a.hostname ?: b.hostname, vendor = a.vendor ?: b.vendor,
        model = a.model ?: b.model, mac = a.mac ?: b.mac,
        label = a.label ?: b.label, userType = a.userType ?: b.userType, trusted = a.trusted || b.trusted,
        firstSeen = listOf(a.firstSeen, b.firstSeen).filter { it > 0 }.minOrNull() ?: 0,
        lastSeen = maxOf(a.lastSeen, b.lastSeen),
        online = a.online || b.online,
        services = a.services.ifEmpty { b.services }, openPorts = a.openPorts.ifEmpty { b.openPorts },
    )

    /** Folds saved duplicates (left over from older versions) into one entry each. */
    fun dedupe(list: List<Device>): List<Device> {
        val shared = sharedNames(list.filter { it.online })
        val out = ArrayList<Device>()
        for (d in list.sortedWith(compareByDescending<Device> { it.online }.thenByDescending { it.lastSeen })) {
            val dt = tokens(d, shared)
            val i = out.indexOfFirst { o ->
                (dt.isNotEmpty() && tokens(o, shared).any { it in dt }) ||
                    // an entry known only by a rotating Android name or its IP, at the same address
                    (o.ip == d.ip && (isWeak(d.key) || isWeak(o.key)) && !(o.online && d.online))
            }
            if (i < 0) out += d else out[i] = join(out[i], d)
        }
        return out
    }

    data class Result(val devices: List<Device>, val added: List<Device>)

    fun merge(previous: List<Device>, scanned: List<Device>, now: Long): Result {
        val left = dedupe(previous).toMutableList()
        val shared = sharedNames(scanned)
        val merged = ArrayList<Device>()
        val added = ArrayList<Device>()
        // Strong identities first, so an IP-only entry cannot steal a known device's slot.
        for (s in scanned.sortedBy { if (isWeak(it.key)) 1 else 0 }) {
            val st = tokens(s, shared)
            val p = left.firstOrNull { it.key == s.key && !isWeak(s.key) }
                ?: left.firstOrNull { st.isNotEmpty() && tokens(it, shared).any { t -> t in st } }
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
                key = if (rank(s.key) > rank(p.key)) s.key else p.key,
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
        // An offline entry that is plainly the same as one just seen is folded into it.
        return Result(dedupe(merged).sortedBy { Subnet.sortKey(it.ip) }, added)
    }

    /** Devices worth a "new device" notification. */
    fun toNotify(added: List<Device>, baselineDone: Boolean): List<Device> =
        if (!baselineDone) emptyList() else added.filter { !it.isSelf && !it.isGateway && !it.trusted }
}

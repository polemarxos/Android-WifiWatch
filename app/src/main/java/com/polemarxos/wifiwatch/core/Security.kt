package com.polemarxos.wifiwatch.core

/** Router and interception checks. Each finding has an id; the screen turns it into text. */
object Security {
    enum class Level { OK, INFO, WARN, DANGER }

    data class Finding(val id: String, val level: Level, val arg: String = "")

    data class RouterFacts(
        val gatewayIp: String,
        val openPorts: List<Int>,
        val upnpGateway: Boolean,
        val httpServer: String?,
        val wifiSecurity: String?,
        val dnsServers: List<String>,
        val routerAnswers: Boolean,
    )

    fun routerFindings(f: RouterFacts): List<Finding> {
        val out = ArrayList<Finding>()
        if (!f.routerAnswers) out += Finding("router_silent", Level.INFO)
        when (f.wifiSecurity) {
            "OPEN" -> out += Finding("wifi_open", Level.DANGER)
            "WEP" -> out += Finding("wifi_wep", Level.DANGER)
            "WPA" -> out += Finding("wifi_wpa1", Level.WARN)
            "WPA2" -> out += Finding("wifi_wpa2", Level.OK)
            "WPA3" -> out += Finding("wifi_wpa3", Level.OK)
            null -> {}
            else -> out += Finding("wifi_other", Level.INFO, f.wifiSecurity)
        }
        for ((port, id) in Ports.RISKY_ON_ROUTER) if (port in f.openPorts) {
            out += Finding("port_$id", if (port == 23 || port == 7547 || port == 5555) Level.DANGER else Level.WARN, port.toString())
        }
        if (f.upnpGateway) out += Finding("upnp_on", Level.WARN)
        val http = 80 in f.openPorts || 8080 in f.openPorts
        val https = 443 in f.openPorts || 8443 in f.openPorts
        if (http && !https) out += Finding("admin_http_only", Level.INFO)
        if (53 in f.openPorts) out += Finding("dns_on_router", Level.OK)
        val outsideDns = f.dnsServers.filter { it != f.gatewayIp }
        if (f.dnsServers.isNotEmpty() && outsideDns.size == f.dnsServers.size) out += Finding("dns_external", Level.INFO, outsideDns.joinToString(", "))
        if (out.none { it.level == Level.WARN || it.level == Level.DANGER }) out += Finding("router_ok", Level.OK)
        return out
    }

    data class Snapshot(
        val routerUdn: String?,
        val routerPorts: List<Int>,
        val routerServer: String?,
        val dnsServers: List<String>,
    )

    /**
     * Indirect signs that someone sits between this phone and the router. Without root an app cannot read
     * the ARP table, so these are warnings, not proof.
     */
    fun interceptionFindings(
        saved: Snapshot?,
        now: Snapshot,
        gatewayIp: String,
        firstHop: String?,
        gatewayPingMs: Int?,
        gatewayNamesSeen: Int,
    ): List<Finding> {
        val out = ArrayList<Finding>()
        if (firstHop != null && firstHop != gatewayIp) out += Finding("hop_not_gateway", Level.DANGER, firstHop)
        if (saved != null) {
            if (saved.routerUdn != null && now.routerUdn != null && saved.routerUdn != now.routerUdn) {
                out += Finding("router_id_changed", Level.DANGER)
            }
            val gone = saved.routerPorts - now.routerPorts.toSet()
            val newPorts = now.routerPorts - saved.routerPorts.toSet()
            if (saved.routerPorts.isNotEmpty() && now.routerPorts.isNotEmpty() && (gone.size + newPorts.size) >= 2) {
                out += Finding("router_ports_changed", Level.WARN, (newPorts.map { "+$it" } + gone.map { "-$it" }).joinToString(" "))
            }
            if (saved.routerServer != null && now.routerServer != null && saved.routerServer != now.routerServer) {
                out += Finding("router_server_changed", Level.WARN, now.routerServer)
            }
            if (saved.dnsServers.isNotEmpty() && now.dnsServers.isNotEmpty() && saved.dnsServers.toSet() != now.dnsServers.toSet()) {
                out += Finding("dns_changed", Level.WARN, now.dnsServers.joinToString(", "))
            }
        } else {
            out += Finding("first_check", Level.INFO)
        }
        if (gatewayNamesSeen > 1) out += Finding("two_gateways", Level.WARN, gatewayNamesSeen.toString())
        if (gatewayPingMs != null && gatewayPingMs > 150) out += Finding("gateway_slow", Level.INFO, gatewayPingMs.toString())
        if (out.none { it.level == Level.WARN || it.level == Level.DANGER }) out += Finding("no_interception", Level.OK)
        return out
    }
}

object NetworkId {
    fun idFor(gatewayIp: String, prefix: Int, udn: String?): String =
        if (!udn.isNullOrBlank()) "udn:${udn.lowercase()}" else "gw:${Subnet.network(gatewayIp, prefix)}/$prefix:$gatewayIp"

    /** The saved network we are on now, if any. */
    fun match(profiles: List<NetworkProfile>, gatewayIp: String, prefix: Int, udn: String?): NetworkProfile? {
        if (!udn.isNullOrBlank()) profiles.firstOrNull { it.routerUdn.equals(udn, true) }?.let { return it }
        return profiles.firstOrNull {
            it.gatewayIp == gatewayIp && it.prefix == prefix && (it.routerUdn == null || udn.isNullOrBlank())
        }
    }
}

object Csv {
    private fun cell(s: String?): String {
        var v = s ?: ""
        if (v.isNotEmpty() && v[0] in "=+-@\t\r") v = "'$v" // no formulas when opened in a spreadsheet
        return if (v.any { it == ',' || it == '"' || it == '\n' || it == ';' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
    }

    fun devices(network: String, devices: List<Device>, fmt: (Long) -> String): String = buildString {
        append("network,name,ip,type,maker,model,mac,hostname,trusted,online,open_ports,first_seen,last_seen\r\n")
        for (d in devices) {
            append(listOf(network, d.shownName, d.ip, d.shownType.name.lowercase(), d.vendor, d.model, d.mac, d.hostname,
                if (d.trusted) "yes" else "no", if (d.online) "yes" else "no", d.openPorts.joinToString(" "),
                fmt(d.firstSeen), fmt(d.lastSeen)).joinToString(",") { cell(it) })
            append("\r\n")
        }
    }
}

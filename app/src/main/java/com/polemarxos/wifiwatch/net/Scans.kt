package com.polemarxos.wifiwatch.net

import android.content.Context
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.Inventory
import com.polemarxos.wifiwatch.core.NetworkId
import com.polemarxos.wifiwatch.core.NetworkProfile
import com.polemarxos.wifiwatch.core.Ports
import com.polemarxos.wifiwatch.core.Security
import com.polemarxos.wifiwatch.data.DebugLog
import com.polemarxos.wifiwatch.data.Store

/** Scans the current network and keeps [Store] up to date. Used by the screens and the background worker. */
object Scans {
    data class Outcome(val network: NetworkProfile, val added: List<Device>, val toNotify: List<Device>, val ms: Long, val vpnBlocked: Boolean = false)

    /** null when the phone is not on Wi-Fi. */
    suspend fun scan(context: Context, light: Boolean, progress: (Float) -> Unit = {}): Outcome? {
        val link = Lan.current(context) ?: return null
        val t0 = System.currentTimeMillis()
        DebugLog.log("WifiWatch ${com.polemarxos.wifiwatch.BuildConfig.VERSION_NAME} · link ${link.iface} ${link.ip}/${link.prefix} gw ${link.gateway} dns ${link.dns} vpn=${link.vpnActive}")
        val r = try {
            Discovery(context, link).run(light, progress)
        } catch (e: Exception) {
            DebugLog.error("scan failed (${link.ip}/${link.prefix})", e)
            throw e
        }
        val now = System.currentTimeMillis()
        val known = NetworkId.match(Store.networks.value, link.gateway, link.prefix, r.routerUdn)
        val base = known ?: NetworkProfile(
            id = NetworkId.idFor(link.gateway, link.prefix, r.routerUdn),
            gatewayIp = link.gateway, prefix = link.prefix, firstSeen = now,
        )
        val merged = Inventory.merge(base.devices, r.devices, now)
        val toNotify = if (light && base.watched) Inventory.toNotify(merged.added, base.baselineDone) else emptyList()
        val updated = base.copy(
            routerUdn = r.routerUdn ?: base.routerUdn,
            routerName = r.routerName ?: base.routerName,
            dnsServers = link.dns,
            lastSeen = now,
            devices = merged.devices,
            baselineDone = base.baselineDone || base.watched,
        )
        Store.put(updated)
        val ms = now - t0
        if (r.vpnBlocked) DebugLog.log("a VPN does not let WifiWatch use the Wi-Fi directly (EPERM); exclude WifiWatch from the VPN")
        DebugLog.log("scan ${if (light) "background" else "full"}: ${r.devices.size} devices, ${merged.added.size} new, ${ms} ms on ${updated.shownName}")
        return Outcome(updated, merged.added, toNotify, ms, r.vpnBlocked)
    }

    data class Check(val findings: List<Security.Finding>, val changed: Boolean, val snapshot: Security.Snapshot? = null, val networkId: String? = null)

    suspend fun routerCheck(context: Context, progress: (Float) -> Unit = {}): Check? {
        val link = Lan.current(context) ?: return null
        val net = currentProfile(context)
        val ports = Tools.openPorts(link.network, link.gateway, Ports.ALL, progress)
        val server = Tools.httpServer(link.network, link.gateway)
        val upnp = net?.devices?.firstOrNull { it.isGateway }?.services.orEmpty().isNotEmpty() || net?.routerUdn != null
        val findings = Security.routerFindings(
            Security.RouterFacts(link.gateway, ports, upnp, server, link.security, link.dns, ports.isNotEmpty()),
        )
        net?.let { n ->
            Store.update(n.id) {
                it.copy(
                    routerPorts = it.routerPorts.ifEmpty { ports },
                    routerServer = it.routerServer ?: server,
                    devices = it.devices.map { d -> if (d.isGateway) d.copy(openPorts = ports) else d },
                )
            }
        }
        DebugLog.log("router check ${link.gateway}: ports=$ports server=$server security=${link.security}")
        return Check(findings, false)
    }

    suspend fun interceptionCheck(context: Context, progress: (Float) -> Unit = {}): Check? {
        val link = Lan.current(context) ?: return null
        progress(0.05f)
        val disc = Discovery(context, link).run(light = true) { progress(0.05f + it * 0.5f) }
        val saved = currentProfile(context)
        val portsToCheck = (saved?.routerPorts.orEmpty() + listOf(21, 22, 23, 53, 80, 443, 1900, 5000, 7547, 8080, 8443)).distinct()
        val ports = Tools.openPorts(link.network, link.gateway, portsToCheck) { progress(0.55f + it * 0.25f) }
        val server = Tools.httpServer(link.network, link.gateway)
        progress(0.85f)
        val hop = Tools.firstHop(iface = link.iface)
        val ping = Tools.ping(link.gateway, 3, link.iface).avgMs?.toInt()
        progress(1f)
        val now = Security.Snapshot(disc.routerUdn, ports, server, link.dns)
        val snap = saved?.takeIf { it.routerPorts.isNotEmpty() || it.routerServer != null || it.routerUdn != null }
            ?.let { Security.Snapshot(it.routerUdn, it.routerPorts, it.routerServer, it.dnsServers) }
        val findings = Security.interceptionFindings(snap, now, link.gateway, hop, ping, disc.gatewayAnnouncers)
        val alarming = findings.any { it.level == Security.Level.DANGER || it.level == Security.Level.WARN }
        if (saved != null && (snap == null || !alarming)) acceptSnapshot(saved.id, now)
        DebugLog.log("interception check: hop=$hop ping=$ping udn=${disc.routerUdn} ports=$ports findings=${findings.map { it.id }}")
        return Check(findings, alarming && snap != null, now, saved?.id)
    }

    fun acceptSnapshot(id: String, s: Security.Snapshot) = Store.update(id) {
        it.copy(routerUdn = s.routerUdn ?: it.routerUdn, routerPorts = s.routerPorts, routerServer = s.routerServer, dnsServers = s.dnsServers)
    }

    /** The saved profile of the network we are on, without scanning. */
    fun currentProfile(context: Context): NetworkProfile? {
        val link = Lan.current(context) ?: return null
        val nets = Store.networks.value
        return nets.filter { it.gatewayIp == link.gateway && it.prefix == link.prefix }.maxByOrNull { it.lastSeen }
    }
}

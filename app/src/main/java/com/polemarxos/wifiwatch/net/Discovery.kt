package com.polemarxos.wifiwatch.net

import android.content.Context
import android.net.Network
import android.net.wifi.WifiManager
import com.polemarxos.wifiwatch.core.Classifier
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.Dns
import com.polemarxos.wifiwatch.core.Inventory
import com.polemarxos.wifiwatch.core.NetBiosCodec
import com.polemarxos.wifiwatch.core.Ports
import com.polemarxos.wifiwatch.core.Ssdp
import com.polemarxos.wifiwatch.core.Subnet
import com.polemarxos.wifiwatch.data.DebugLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** Finds the devices on the current Wi-Fi network. */
class Discovery(private val context: Context, private val link: Link) {

    data class Result(
        val devices: List<Device>,
        val routerUdn: String?,
        val routerName: String?,
        val upnpGateway: Boolean,
        /** How many devices called themselves a gateway/router over UPnP. */
        val gatewayAnnouncers: Int,
        /** A VPN kept the scan off the Wi-Fi; results are probably incomplete. */
        val vpnBlocked: Boolean = false,
    )

    private class Seen(
        val ip: String,
        var pingMs: Int? = null,
        var mdns: Dns.Host? = null,
        var nb: NetBiosCodec.Info? = null,
        var upnp: Ssdp.Description? = null,
        var rdns: String? = null,
        val ports: MutableSet<Int> = sortedSetOf(),
    )

    /**
     * [light] is the background variant: shorter waits, no reverse-DNS lookups.
     * [progress] gets 0..1.
     */
    suspend fun run(light: Boolean = false, progress: (Float) -> Unit = {}): Result = withContext(Dispatchers.IO) {
        Lan.vpnBlocks = false
        val hosts = Subnet.hosts(link.ip, link.prefix)
        val seen = ConcurrentHashMap<String, Seen>()
        fun at(ip: String) = seen.getOrPut(ip) { Seen(ip) }
        val listen = if (light) 2_500L else 3_500L
        val lock = multicastLock()
        val ssdpReplies = ConcurrentHashMap<String, Ssdp.Reply>()
        try {
            coroutineScope {
                val mdnsJob = async { mdns(listen) }
                val ssdpJob = async { ssdp(listen, ssdpReplies) }
                val nbJob = async { netbios(hosts, listen + 1_500) }

                val gate = Semaphore(if (light) 32 else 48)
                var done = 0
                hosts.map { ip ->
                    async {
                        gate.withPermit {
                            ensureActive()
                            probe(ip, light)?.let { ms -> at(ip).pingMs = ms }
                            synchronized(this@Discovery) { done++; progress(0.85f * done / hosts.size) }
                        }
                    }
                }.awaitAll()

                mdnsJob.await().forEach { (ip, h) -> if (sameNet(ip)) at(ip).mdns = h }
                nbJob.await().forEach { (ip, info) -> if (sameNet(ip)) at(ip).nb = info }
                ssdpJob.await()
            }
            progress(0.9f)
            // UPnP descriptions: one HTTP request per device that answered SSDP.
            val routerAnnouncers = HashSet<String>()
            var routerUdn: String? = null
            var routerName: String? = null
            var upnpGateway = false
            ssdpReplies.values.mapNotNull { r -> r.location?.let { Ssdp.hostOf(it)?.let { h -> h to it } } }
                .distinctBy { it.first }
                .filter { sameNet(it.first) }
                .forEach { (ip, loc) ->
                    val xml = httpGet(loc, 2_500) ?: return@forEach
                    val d = Ssdp.parseDescription(xml)
                    at(ip).upnp = d
                    if (Ssdp.isGateway(d)) {
                        routerAnnouncers += ip
                        if (ip == link.gateway) {
                            upnpGateway = true
                            routerUdn = d.udn
                            routerName = d.friendlyName ?: d.modelName
                        }
                    }
                }
            at(link.ip)
            at(link.gateway)
            if (!light) {
                coroutineScope {
                    seen.values.map { s -> async { s.rdns = reverse(s.ip) } }.awaitAll()
                }
            }
            progress(1f)
            val now = System.currentTimeMillis()
            val devices = seen.values.filter { it.pingMs != null || it.mdns != null || it.nb != null || it.upnp != null || it.ip == link.ip || it.ip == link.gateway }
                .map { toDevice(it, now) }
                .sortedBy { Subnet.sortKey(it.ip) }
            Result(devices, routerUdn, routerName, upnpGateway, routerAnnouncers.size, Lan.vpnBlocks)
        } finally {
            runCatching { lock?.release() }
        }
    }

    private val wifiInterface: NetworkInterface? = link.iface?.let { runCatching { NetworkInterface.getByName(it) }.getOrNull() }

    private fun sameNet(ip: String) = Subnet.sameNetwork(ip, link.ip, maxOf(link.prefix, 16))

    private fun toDevice(s: Seen, now: Long): Device {
        val mac = s.nb?.mac
        val udn = s.upnp?.udn
        val host = s.mdns?.hostname
        val self = s.ip == link.ip
        val gateway = s.ip == link.gateway
        val name = s.mdns?.friendly ?: s.upnp?.friendlyName ?: s.nb?.name
        val model = s.mdns?.model ?: listOfNotNull(s.upnp?.modelName, s.upnp?.modelNumber).joinToString(" ").ifBlank { null }
        val vendor = Classifier.vendor(mac) ?: s.upnp?.manufacturer
        val services = s.mdns?.services?.toList() ?: emptyList()
        val type = Classifier.type(
            listOf(name, host, model, vendor, s.rdns, s.upnp?.manufacturer, if (self) "android phone" else null),
            services, s.ports, s.upnp?.deviceType, isGateway = gateway,
        )
        return Device(
            key = if (self) "self" else Inventory.keyFor(mac, udn, host, s.nb?.name, s.rdns, s.ip),
            ip = s.ip, name = name, hostname = host ?: s.rdns?.takeIf { it != s.ip }, vendor = vendor, model = model,
            mac = mac, type = type, services = services, pingMs = s.pingMs,
            firstSeen = now, lastSeen = now, isSelf = self, isGateway = gateway, online = true,
        )
    }

    /** Ping, then a few TCP ports. A refused connection also proves the host is there. Returns ms or null. */
    private fun probe(ip: String, light: Boolean): Int? {
        val t0 = System.nanoTime()
        val timeout = if (light) 250 else 350
        try {
            // Through the Wi-Fi interface itself, so a VPN cannot swallow the ping.
            if (InetAddress.getByName(ip).isReachable(wifiInterface, 0, timeout)) return ((System.nanoTime() - t0) / 1_000_000).toInt()
        } catch (_: Exception) {
        }
        val ports = if (light) Ports.DISCOVERY.take(5) else Ports.DISCOVERY
        for (port in ports) {
            val t = System.nanoTime()
            when (tcp(link.network, ip, port, 200)) {
                Tcp.OPEN, Tcp.REFUSED -> return ((System.nanoTime() - t) / 1_000_000).toInt()
                Tcp.SILENT -> {}
            }
        }
        return null
    }

    private fun multicastLock(): WifiManager.MulticastLock? = runCatching {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java)
        wm.createMulticastLock("wifiwatch").apply { setReferenceCounted(false); acquire() }
    }.getOrNull()

    private suspend fun mdns(ms: Long): Map<String, Dns.Host> = withContext(Dispatchers.IO) {
        val records = java.util.Collections.synchronizedList(ArrayList<Dns.Record>())
        val group = InetAddress.getByName("224.0.0.251")
        val query = Dns.query(Dns.SERVICES)
        val sockets = ArrayList<DatagramSocket>()
        runCatching { DatagramSocket().also { Lan.bind(link.network, it); sockets += it } }
            .onFailure { DebugLog.error("mDNS socket", it) }
        runCatching {
            MulticastSocket(5353).also { m ->
                wifiInterface?.let { ni -> m.networkInterface = ni }
                m.joinGroup(java.net.InetSocketAddress(group, 5353), wifiInterface)
                sockets += m
            }
        }
        try {
            sockets.firstOrNull()?.let { s ->
                repeat(2) {
                    runCatching { s.send(DatagramPacket(query, query.size, group, 5353)) }
                    Thread.sleep(120)
                }
            }
            coroutineScope {
                sockets.map { s -> async { readAll(s, ms) { p, n, _ -> records += Dns.parse(p, n) } } }.awaitAll()
            }
        } finally {
            sockets.forEach { runCatching { it.close() } }
        }
        Dns.hosts(records.toList())
    }

    private suspend fun ssdp(ms: Long, out: MutableMap<String, Ssdp.Reply>) = withContext(Dispatchers.IO) {
        val s = runCatching { DatagramSocket().also { Lan.bind(link.network, it) } }.getOrNull() ?: return@withContext
        try {
            val msg = Ssdp.SEARCH.toByteArray()
            val to = InetAddress.getByName("239.255.255.250")
            repeat(2) {
                runCatching { s.send(DatagramPacket(msg, msg.size, to, 1900)) }
                Thread.sleep(150)
            }
            readAll(s, ms) { p, n, _ ->
                val r = Ssdp.parseReply(String(p, 0, n, Charsets.UTF_8))
                val host = Ssdp.hostOf(r.location) ?: return@readAll
                if (r.st?.contains("InternetGatewayDevice", true) == true || !out.containsKey(host)) out[host] = r
            }
        } finally {
            s.close()
        }
    }

    private suspend fun netbios(hosts: List<String>, ms: Long): Map<String, NetBiosCodec.Info> = withContext(Dispatchers.IO) {
        val out = ConcurrentHashMap<String, NetBiosCodec.Info>()
        val s = runCatching { DatagramSocket().also { Lan.bind(link.network, it) } }.getOrNull() ?: return@withContext out
        try {
            val req = NetBiosCodec.request()
            coroutineScope {
                val reader = async {
                    readAll(s, ms) { p, n, from ->
                        if (from != null) NetBiosCodec.parse(p, n)?.let { out[from] = it }
                    }
                }
                for (ip in hosts) {
                    runCatching { s.send(DatagramPacket(req, req.size, InetAddress.getByName(ip), 137)) }
                }
                reader.await()
            }
        } finally {
            s.close()
        }
        out
    }

    /** Reads datagrams until [ms] has passed. */
    private fun readAll(s: DatagramSocket, ms: Long, onPacket: (ByteArray, Int, String?) -> Unit) {
        val end = System.currentTimeMillis() + ms
        val buf = ByteArray(9000)
        while (true) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) break
            try {
                s.soTimeout = left.toInt().coerceAtLeast(1)
                val pkt = DatagramPacket(buf, buf.size)
                s.receive(pkt)
                onPacket(pkt.data.copyOf(pkt.length), pkt.length, pkt.address?.hostAddress)
            } catch (_: SocketTimeoutException) {
                break
            } catch (e: Exception) {
                if (s.isClosed) break
            }
        }
    }

    private fun reverse(ip: String): String? = runCatching {
        val name = InetAddress.getByName(ip).canonicalHostName
        name.takeIf { it != ip }?.removeSuffix(".")?.removeSuffix(".lan")?.removeSuffix(".home")?.removeSuffix(".local")
    }.getOrNull()

    private fun httpGet(url: String, timeout: Int): String? = runCatching {
        val u = URL(url)
        val c = (link.network?.openConnection(u) ?: u.openConnection()) as HttpURLConnection
        c.connectTimeout = timeout
        c.readTimeout = timeout
        try {
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText().take(200_000) }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    companion object {
        enum class Tcp { OPEN, REFUSED, SILENT }

        fun tcp(network: Network?, ip: String, port: Int, timeout: Int): Tcp {
            val s = Socket()
            return try {
                Lan.bind(network, s)
                s.connect(InetSocketAddress(ip, port), timeout)
                Tcp.OPEN
            } catch (e: ConnectException) {
                if (e.message?.contains("ECONNREFUSED") == true || e.message?.contains("refused", true) == true) Tcp.REFUSED else Tcp.SILENT
            } catch (e: Exception) {
                Tcp.SILENT
            } finally {
                runCatching { s.close() }
            }
        }
    }
}

package com.polemarxos.wifiwatch.net

import android.content.Context
import android.net.Network
import android.net.wifi.WifiManager
import com.polemarxos.wifiwatch.core.Classifier
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.DeviceType
import com.polemarxos.wifiwatch.core.Dns
import com.polemarxos.wifiwatch.core.TpLinkCodec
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
        /** Name the router's DNS gives for this address (from DHCP). */
        var routerName: String? = null,
        var httpTitle: String? = null,
        var httpServer: String? = null,
        var httpCode: Int? = null,
        var httpRealm: String? = null,
        var certName: String? = null,
        var tp: TpLinkCodec.Info? = null,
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
                val tpJob = async { tplink(listen) }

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
                tpJob.await().forEach { (ip, info) -> if (sameNet(ip)) at(ip).tp = info }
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
            // Ask the router and each device who it is.
            val alive = seen.values.filter { it.ip != link.ip && (it.pingMs != null || it.mdns != null || it.nb != null || it.upnp != null ||
                it.tp != null || it.ip == link.gateway) }
            val idGate = Semaphore(if (light) 8 else 16)
            var idDone = 0
            coroutineScope {
                alive.map { s ->
                    async {
                        idGate.withPermit {
                            identify(s, light)
                            synchronized(this@Discovery) { idDone++; progress(0.9f + 0.1f * idDone / alive.size.coerceAtLeast(1)) }
                        }
                    }
                }.awaitAll()
            }
            progress(1f)
            // What every device told us, for the error log: shows why a device stays "unknown".
            DebugLog.log("router DNS ${link.gateway}:53 ${if (routerDnsAnswered) "answers" else "no answer"}")
            alive.sortedBy { Subnet.sortKey(it.ip) }.forEach { s ->
                DebugLog.log("  ${s.ip}: ping=${s.pingMs} ports=${s.ports.joinToString(",")} dns=${s.routerName} rdns=${s.rdns} " +
                    "mdns=${s.mdns?.hostname}/${s.mdns?.friendly}/${s.mdns?.services?.joinToString(",")} nb=${s.nb?.name}/${s.nb?.mac} " +
                    "upnp=${s.upnp?.friendlyName}/${s.upnp?.manufacturer}/${s.upnp?.modelName} http=${s.httpCode}/${s.httpTitle}/${s.httpServer}/${s.httpRealm} cert=${s.certName} " +
                    "tplink=${s.tp?.alias}/${s.tp?.model}/${s.tp?.type}")
            }
            val now = System.currentTimeMillis()
            val devices = seen.values.filter { it.pingMs != null || it.mdns != null || it.nb != null || it.upnp != null ||
                it.tp != null || it.ip == link.ip || it.ip == link.gateway }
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
        val mac = s.nb?.mac ?: s.tp?.mac
        val udn = s.upnp?.udn
        val host = s.mdns?.hostname?.takeIf { !Inventory.isRotating(it) }
        val androidPhone = Inventory.isRotating(s.mdns?.hostname)
        val self = s.ip == link.ip
        val gateway = s.ip == link.gateway
        val name = s.tp?.alias ?: s.mdns?.friendly ?: s.upnp?.friendlyName ?: s.nb?.name ?: s.routerName
            ?: host?.let { Dns.cleanHost(it, s.ip) } ?: s.rdns?.let { Dns.cleanHost(it, s.ip) } ?: s.httpTitle
            ?: s.httpRealm ?: Classifier.certLabel(s.certName)
        val model = s.tp?.model ?: s.mdns?.model ?: listOfNotNull(s.upnp?.modelName, s.upnp?.modelNumber).joinToString(" ").ifBlank { null }
        val vendor = Classifier.vendor(mac) ?: s.upnp?.manufacturer ?: Classifier.makerFrom(listOf(s.certName, s.httpServer, s.httpRealm, s.httpTitle))
        val services = s.mdns?.services?.toList() ?: emptyList()
        val type = Classifier.type(
            listOf(name, host, model, vendor, s.rdns, s.routerName, s.httpTitle, s.httpServer, s.upnp?.manufacturer,
                s.upnp?.deviceType, s.nb?.name, s.httpRealm, s.certName, s.tp?.type, s.tp?.model,
                if (self || androidPhone) "android phone" else null),
            services, s.ports, s.upnp?.deviceType, isGateway = gateway,
        )
        // Answers ping and nothing else, no name anywhere: almost always a phone or tablet in power saving.
        val onlyPing = type == DeviceType.UNKNOWN && !self && !gateway && s.ports.isEmpty() && name == null && host == null && s.tp == null &&
            s.mdns == null && s.nb == null && s.upnp == null && s.httpCode == null && s.certName == null && s.pingMs != null
        return Device(
            guessed = onlyPing,
            key = if (self) "self" else Inventory.keyFor(mac, udn, host, s.nb?.name, s.routerName ?: s.rdns, s.ip),
            ip = s.ip, name = name, hostname = host ?: s.rdns?.takeIf { it != s.ip }, vendor = vendor, model = model,
            mac = mac, type = if (onlyPing) DeviceType.PHONE else type, services = services, openPorts = s.ports.toList(), pingMs = s.pingMs,
            firstSeen = now, lastSeen = now, isSelf = self, isGateway = gateway, online = true,
        )
    }

    /** Ports that tell what a device is. */
    private val ID_PORTS = listOf(22, 80, 139, 443, 445, 515, 548, 554, 631, 1883, 3389, 5000, 5001, 5555, 7000, 8008, 8009,
        8080, 8123, 8443, 8554, 9100, 32400, 49152, 62078)

    private suspend fun identify(s: Seen, light: Boolean) = coroutineScope {
        val dnsJob = async { routerDns(s.ip) }
        val mdnsJob = async { if (s.mdns?.hostname == null) mdnsUnicast(s.ip) else null }
        if (!light) {
            val open = ID_PORTS.map { port -> async { if (tcp(link.network, s.ip, port, 400) == Tcp.OPEN) port else null } }
                .awaitAll().filterNotNull()
            s.ports += open
            val web = listOf(80, 8080).firstOrNull { it in open }
            if (web != null) httpInfo(s, web)
            val tls = listOf(443, 8443, 5001).firstOrNull { it in open }
            if (tls != null) certInfo(s, tls)
            if (s.nb == null && (139 in open || 445 in open)) netbiosUnicast(s)
            if (s.routerName == null) s.rdns = reverse(s.ip)
        }
        s.routerName = dnsJob.await()
        mdnsJob.await()?.let { h ->
            val cur = s.mdns
            if (cur == null) s.mdns = h else {
                if (cur.hostname == null) cur.hostname = h.hostname
                cur.services += h.services
            }
        }
    }

    @Volatile private var routerDnsAnswered = false

    /** PTR query straight to the router's DNS (and any DNS server inside this network): routers know their DHCP names. */
    private fun routerDns(ip: String): String? {
        val servers = (listOf(link.gateway) + link.dns.filter { sameNet(it) }).distinct()
        for (server in servers) {
            val s = runCatching { DatagramSocket().also { Lan.bind(link.network, it) } }.getOrNull() ?: continue
            try {
                val id = (ip.hashCode() and 0x7FFF) + 1
                val q = Dns.query(listOf(Dns.reverseName(ip)), Dns.PTR, unicastReply = false, id = id, recursion = true)
                s.soTimeout = 900
                s.send(DatagramPacket(q, q.size, InetAddress.getByName(server), 53))
                val buf = ByteArray(1500)
                val pkt = DatagramPacket(buf, buf.size)
                s.receive(pkt)
                routerDnsAnswered = true
                Dns.ptrName(Dns.parse(buf, pkt.length), ip)?.let { return it }
            } catch (_: Exception) {
            } finally {
                s.close()
            }
        }
        return null
    }

    /** mDNS asked directly (unicast to port 5353): its own host name and the services it offers. */
    private fun mdnsUnicast(ip: String): Dns.Host? {
        val s = runCatching { DatagramSocket().also { Lan.bind(link.network, it) } }.getOrNull() ?: return null
        val records = ArrayList<Dns.Record>()
        try {
            val to = InetAddress.getByName(ip)
            val q1 = Dns.query(listOf(Dns.reverseName(ip)), Dns.PTR, unicastReply = false, id = 0x1234)
            val q2 = Dns.query(listOf("_services._dns-sd._udp.local"), Dns.PTR, unicastReply = false, id = 0x1235)
            s.send(DatagramPacket(q1, q1.size, to, 5353))
            s.send(DatagramPacket(q2, q2.size, to, 5353))
            readAll(s, 900) { p, n, from -> if (from == ip) records += Dns.parse(p, n) }
        } catch (_: Exception) {
        } finally {
            s.close()
        }
        if (records.isEmpty()) return null
        val h = Dns.hosts(records)[ip] ?: Dns.Host(ip)
        Dns.ptrName(records, ip)?.let { if (h.hostname == null) h.hostname = it }
        records.filterIsInstance<Dns.PtrRec>().filter { it.name.startsWith("_services.", true) }
            .forEach { h.services += it.target.removeSuffix(".local") }
        return if (h.hostname == null && h.services.isEmpty()) null else h
    }

    /**
     * Web page: Server header, the login realm (cameras and printers put their model there), and the title,
     * following one redirect on the same device.
     */
    private fun httpInfo(s: Seen, port: Int) {
        var url = "http://${s.ip}:$port/"
        repeat(2) {
            val next = runCatching {
                val u = URL(url)
                val c = (link.network?.takeIf { !Lan.vpnBlocks }?.openConnection(u) ?: u.openConnection()) as HttpURLConnection
                c.connectTimeout = 3_000
                c.readTimeout = 3_000
                c.instanceFollowRedirects = false
                try {
                    val code = c.responseCode
                    s.httpCode = code
                    s.httpServer = s.httpServer ?: c.getHeaderField("Server")?.trim()?.take(60)
                    c.getHeaderField("WWW-Authenticate")?.let { a ->
                        Regex("realm=\"([^\"]{2,60})\"", RegexOption.IGNORE_CASE).find(a)?.groupValues?.get(1)?.let { s.httpRealm = it }
                    }
                    val stream = if (code >= 400) c.errorStream else c.inputStream
                    val html = stream?.bufferedReader()?.use { r -> CharArray(16_000).let { b -> String(b, 0, r.read(b).coerceAtLeast(0)) } } ?: ""
                    Regex("<title[^>]*>\\s*([^<]{2,80}?)\\s*</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.trim()
                        ?.takeIf { t -> t.lowercase() !in setOf("index", "login", "home", "web", "loading", "redirect", "document") && !t.contains("404") }
                        ?.let { s.httpTitle = it }
                    val loc = c.getHeaderField("Location")
                    if (code in 300..399 && loc != null && s.httpTitle == null) {
                        val target = URL(u, loc)
                        if (target.host == s.ip && target.protocol == "http") target.toString() else null
                    } else null
                } finally {
                    c.disconnect()
                }
            }.getOrNull() ?: return
            url = next
        }
    }

    /**
     * Certificate of an HTTPS port: its subject (CN, O, OU) often names the maker or model.
     * The certificate is only read; the handshake is then aborted, so nothing is trusted or sent.
     */
    private fun certInfo(s: Seen, port: Int) {
        var cert: java.security.cert.X509Certificate? = null
        val capture = object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) =
                throw java.security.cert.CertificateException("client certs not used")
            override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {
                cert = chain.firstOrNull()
                throw java.security.cert.CertificateException("only reading the certificate")
            }
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
        }
        runCatching {
            val ctx = javax.net.ssl.SSLContext.getInstance("TLS").apply { init(null, arrayOf(capture), null) }
            val raw = Socket()
            Lan.bind(link.network, raw)
            raw.connect(InetSocketAddress(s.ip, port), 2_000)
            raw.soTimeout = 2_500
            (ctx.socketFactory.createSocket(raw, s.ip, port, true) as javax.net.ssl.SSLSocket).use { it.startHandshake() }
        }
        val c = cert ?: return
        val dn = c.subjectX500Principal.name
        fun part(k: String) = Regex("(?:^|,)$k=((?:\\\\,|[^,])+)").find(dn)?.groupValues?.get(1)?.replace("\\,", ",")?.trim()
        s.certName = listOfNotNull(part("CN"), part("O"), part("OU"))
            .filter { v -> v.isNotBlank() && v != s.ip && !v.equals("localhost", true) }
            .distinct().joinToString(" · ").take(100).ifBlank { null }
    }

    /** TP-Link Kasa (9999) and Tapo (20002) broadcast discovery: model, type, MAC and the user's own name. */
    private suspend fun tplink(ms: Long): Map<String, TpLinkCodec.Info> = withContext(Dispatchers.IO) {
        val out = ConcurrentHashMap<String, TpLinkCodec.Info>()
        val bcast = Subnet.toInt(link.ip)?.let { Subnet.toIp(it or Subnet.mask(link.prefix).inv()) } ?: return@withContext out
        coroutineScope {
            listOf(9999, 20002).map { port ->
                async {
                    val sock = runCatching { DatagramSocket().also { Lan.bind(link.network, it); it.broadcast = true } }.getOrNull() ?: return@async
                    try {
                        val msg = if (port == 9999) TpLinkCodec.kasaEncrypt(TpLinkCodec.KASA_QUERY) else TpLinkCodec.TAPO_QUERY
                        repeat(2) { runCatching { sock.send(DatagramPacket(msg, msg.size, InetAddress.getByName(bcast), port)) } }
                        readAll(sock, ms) { p, n, from ->
                            if (from == null) return@readAll
                            val info = if (port == 9999) TpLinkCodec.parseKasa(TpLinkCodec.kasaDecrypt(p, n)) else TpLinkCodec.parseTapo(p, n)
                            if (info != null) out[from] = info
                        }
                    } finally {
                        sock.close()
                    }
                }
            }.awaitAll()
        }
        out
    }

    /** NetBIOS asked again, directly, of a machine that has Windows file sharing open. */
    private fun netbiosUnicast(s: Seen) {
        val sock = runCatching { DatagramSocket().also { Lan.bind(link.network, it) } }.getOrNull() ?: return
        try {
            val req = NetBiosCodec.request()
            sock.send(DatagramPacket(req, req.size, InetAddress.getByName(s.ip), 137))
            readAll(sock, 1_200) { p, n, from -> if (from == s.ip && s.nb == null) s.nb = NetBiosCodec.parse(p, n) }
        } catch (_: Exception) {
        } finally {
            sock.close()
        }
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

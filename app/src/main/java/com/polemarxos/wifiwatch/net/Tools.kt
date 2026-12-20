package com.polemarxos.wifiwatch.net

import android.net.Network
import com.polemarxos.wifiwatch.core.Ports
import com.polemarxos.wifiwatch.core.Subnet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.TimeUnit

/** Per-device network tools: port scan, ping, traceroute, Wake-on-LAN. */
object Tools {
    suspend fun openPorts(network: Network?, ip: String, ports: List<Int> = Ports.ALL, progress: (Float) -> Unit = {}): List<Int> =
        withContext(Dispatchers.IO) {
            val gate = Semaphore(32)
            var done = 0
            coroutineScope {
                ports.map { port ->
                    async {
                        gate.withPermit {
                            val open = Discovery.tcp(network, ip, port, 600) == Discovery.Companion.Tcp.OPEN
                            synchronized(this@Tools) { done++; progress(done.toFloat() / ports.size) }
                            if (open) port else null
                        }
                    }
                }.awaitAll().filterNotNull().sorted()
            }
        }

    data class PingResult(val sent: Int, val received: Int, val minMs: Double?, val avgMs: Double?, val maxMs: Double?, val lines: List<String>)

    /** ping through [iface] (the Wi-Fi interface) so it works with a VPN on. */
    private fun pingCmd(iface: String?, vararg args: String) =
        listOf("/system/bin/ping") + (if (iface != null) listOf("-I", iface) else emptyList()) + args

    suspend fun ping(ip: String, count: Int = 4, iface: String? = null): PingResult = withContext(Dispatchers.IO) {
        var lines = run(pingCmd(iface, "-c", count.toString(), "-W", "2", ip), (count * 3 + 3).toLong())
        if (iface != null && lines.any { it.contains("unknown iface", true) || it.contains("SO_BINDTODEVICE", true) }) {
            lines = run(pingCmd(null, "-c", count.toString(), "-W", "2", ip), (count * 3 + 3).toLong())
        }
        val times = lines.mapNotNull { Regex("time[=<]([0-9.]+)").find(it)?.groupValues?.get(1)?.toDoubleOrNull() }
        PingResult(count, times.size, times.minOrNull(), times.takeIf { it.isNotEmpty() }?.average(), times.maxOrNull(), lines)
    }

    data class Hop(val ttl: Int, val ip: String?, val ms: Double?)

    /** Traceroute with ping's TTL option. [onHop] gets each hop as it comes. */
    suspend fun traceroute(target: String, maxHops: Int = 20, iface: String? = null, onHop: (Hop) -> Unit = {}): List<Hop> = withContext(Dispatchers.IO) {
        val hops = ArrayList<Hop>()
        for (ttl in 1..maxHops) {
            val t0 = System.nanoTime()
            val lines = run(pingCmd(iface, "-c", "1", "-t", ttl.toString(), "-W", "2", target), 5)
            val ms = (System.nanoTime() - t0) / 1e6
            val from = lines.firstNotNullOfOrNull { Regex("[Ff]rom ([0-9.]+)").find(it)?.groupValues?.get(1) }
            val reply = lines.firstNotNullOfOrNull { Regex("bytes from ([0-9.]+)").find(it)?.groupValues?.get(1) }
            val time = lines.firstNotNullOfOrNull { Regex("time=([0-9.]+)").find(it)?.groupValues?.get(1)?.toDoubleOrNull() }
            val hop = Hop(ttl, reply ?: from, time ?: if (reply ?: from != null) ms else null)
            hops += hop
            onHop(hop)
            if (reply != null) break
        }
        hops
    }

    /** Only the first hop: who answers when a packet leaves the phone. Used by the interception check. */
    suspend fun firstHop(target: String = "1.1.1.1", iface: String? = null): String? =
        traceroute(target, maxHops = 1, iface = iface).firstOrNull()?.ip

    suspend fun wakeOnLan(network: Network?, mac: String, ip: String?, prefix: Int): Boolean = withContext(Dispatchers.IO) {
        if (!Subnet.isMac(mac)) return@withContext false
        val m = Subnet.macBytes(mac)
        val packet = ByteArray(6 + 16 * 6) { 0xFF.toByte() }
        for (i in 0 until 16) System.arraycopy(m, 0, packet, 6 + i * 6, 6)
        val targets = buildList {
            add("255.255.255.255")
            if (ip != null) Subnet.toInt(ip)?.let { add(Subnet.toIp(it or Subnet.mask(prefix).inv())) }
        }
        var ok = false
        DatagramSocket().use { s ->
            runCatching { network?.bindSocket(s) }
            s.broadcast = true
            for (t in targets) for (port in listOf(9, 7)) {
                runCatching {
                    s.send(DatagramPacket(packet, packet.size, InetAddress.getByName(t), port))
                    ok = true
                }
            }
        }
        ok
    }

    /** The router web page's "Server:" header, which changes if another box answers instead. */
    suspend fun httpServer(network: Network?, ip: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val u = URL("http://$ip/")
            val c = (network?.openConnection(u) ?: u.openConnection()) as HttpURLConnection
            c.connectTimeout = 2_000
            c.readTimeout = 2_000
            c.instanceFollowRedirects = false
            try {
                c.responseCode
                c.getHeaderField("Server")?.trim()?.take(80)
            } finally {
                c.disconnect()
            }
        }.getOrNull()
    }

    private fun run(cmd: List<String>, timeoutS: Long): List<String> = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        if (!p.waitFor(timeoutS, TimeUnit.SECONDS)) p.destroy()
        p.inputStream.bufferedReader().readLines()
    }.getOrDefault(emptyList())
}

package com.polemarxos.wifiwatch.core

import java.io.ByteArrayOutputStream

/** Minimal DNS packet writer/reader for mDNS / DNS-SD (RFC 6762/6763). */
object Dns {
    const val A = 1
    const val PTR = 12
    const val TXT = 16
    const val AAAA = 28
    const val SRV = 33

    sealed interface Record { val name: String }
    data class ARec(override val name: String, val ip: String) : Record
    data class PtrRec(override val name: String, val target: String) : Record
    data class SrvRec(override val name: String, val port: Int, val target: String) : Record
    data class TxtRec(override val name: String, val values: Map<String, String>) : Record

    /** Services asked for in every mDNS query. */
    val SERVICES = listOf(
        "_services._dns-sd._udp.local",
        "_googlecast._tcp.local", "_airplay._tcp.local", "_raop._tcp.local", "_companion-link._tcp.local",
        "_device-info._tcp.local", "_ipp._tcp.local", "_printer._tcp.local", "_pdl-datastream._tcp.local",
        "_smb._tcp.local", "_afpovertcp._tcp.local", "_ssh._tcp.local", "_http._tcp.local",
        "_spotify-connect._tcp.local", "_sonos._tcp.local", "_hap._tcp.local", "_homekit._tcp.local",
        "_androidtvremote2._tcp.local", "_amzn-wplay._tcp.local", "_workstation._tcp.local",
        "_rdlink._tcp.local", "_sleep-proxy._udp.local", "_hue._tcp.local", "_matter._tcp.local",
    )

    /** [unicastReply] sets the QU bit so answers come straight back to the asking socket. */
    fun query(names: List<String>, type: Int = PTR, unicastReply: Boolean = true, id: Int = 0, recursion: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        fun u16(v: Int) { out.write(v ushr 8 and 255); out.write(v and 255) }
        u16(id); u16(if (recursion) 0x0100 else 0); u16(names.size); u16(0); u16(0); u16(0)
        for (n in names) {
            for (label in n.trimEnd('.').split('.')) {
                val b = label.toByteArray(Charsets.UTF_8)
                out.write(b.size); out.write(b)
            }
            out.write(0)
            u16(type)
            u16(if (unicastReply) 0x8001 else 1)
        }
        return out.toByteArray()
    }

    /** All answer/authority/additional records of one packet. Never throws; bad packets give what was read so far. */
    fun parse(p: ByteArray, len: Int = p.size): List<Record> {
        val out = ArrayList<Record>()
        try {
            fun u16(i: Int) = (p[i].toInt() and 255 shl 8) or (p[i + 1].toInt() and 255)
            val qd = u16(4)
            val total = u16(6) + u16(8) + u16(10)
            var i = 12
            repeat(qd) {
                i = readName(p, len, i).second + 4
            }
            repeat(total) {
                val (name, after) = readName(p, len, i)
                i = after
                if (i + 10 > len) return out
                val type = u16(i)
                val rdLen = u16(i + 8)
                val rd = i + 10
                if (rd + rdLen > len) return out
                when (type) {
                    A -> if (rdLen == 4) out += ARec(name, (0..3).joinToString(".") { (p[rd + it].toInt() and 255).toString() })
                    PTR -> out += PtrRec(name, readName(p, len, rd).first)
                    SRV -> if (rdLen >= 7) out += SrvRec(name, u16(rd + 4), readName(p, len, rd + 6).first)
                    TXT -> out += TxtRec(name, txt(p, rd, rdLen))
                }
                i = rd + rdLen
            }
        } catch (e: IndexOutOfBoundsException) {
            // truncated packet
        }
        return out
    }

    private fun txt(p: ByteArray, start: Int, len: Int): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        var i = start
        while (i < start + len) {
            val l = p[i].toInt() and 255
            i++
            if (l == 0 || i + l > start + len) break
            val s = String(p, i, l, Charsets.UTF_8)
            val eq = s.indexOf('=')
            if (eq > 0) m[s.substring(0, eq).lowercase()] = s.substring(eq + 1) else m[s.lowercase()] = ""
            i += l
        }
        return m
    }

    /** Reads a (possibly compressed) name; returns it and the index after it in the original position. */
    fun readName(p: ByteArray, len: Int, start: Int): Pair<String, Int> {
        val labels = ArrayList<String>()
        var i = start
        var end = -1
        var jumps = 0
        while (i < len) {
            val l = p[i].toInt() and 255
            when {
                l == 0 -> { if (end < 0) end = i + 1; break }
                l and 0xC0 == 0xC0 -> {
                    if (end < 0) end = i + 2
                    i = ((l and 0x3F) shl 8) or (p[i + 1].toInt() and 255)
                    if (++jumps > 20) break
                }
                else -> {
                    labels += String(p, i + 1, l, Charsets.UTF_8)
                    i += l + 1
                }
            }
        }
        if (end < 0) end = len
        return labels.joinToString(".") to end
    }

    /** 192.168.1.7 → 7.1.168.192.in-addr.arpa */
    fun reverseName(ip: String) = ip.split('.').reversed().joinToString(".") + ".in-addr.arpa"

    /** Name in a PTR answer for [ip], cleaned of home-network suffixes; null if there is none or it is only the address. */
    fun ptrName(records: List<Record>, ip: String): String? =
        records.filterIsInstance<PtrRec>().firstOrNull { it.name.equals(reverseName(ip), true) }?.target?.let { cleanHost(it, ip) }

    private val SUFFIXES = listOf(".local", ".lan", ".home", ".home.arpa", ".localdomain", ".fritz.box", ".router", ".domain", ".station", ".gateway", ".box", ".wlan")

    fun cleanHost(name: String, ip: String): String? {
        var n = name.trim().trimEnd('.')
        var changed = true
        while (changed) {
            changed = false
            for (sfx in SUFFIXES) if (n.endsWith(sfx, true)) { n = n.dropLast(sfx.length); changed = true }
        }
        val dashed = ip.replace('.', '-')
        if (n.isBlank() || n == ip || n.contains(dashed) || n.contains(ip) || n.matches(Regex("^[0-9.\\-]+$"))) return null
        return n
    }

    data class Host(
        val ip: String,
        var hostname: String? = null,
        var friendly: String? = null,
        var model: String? = null,
        val services: MutableSet<String> = sortedSetOf(),
    )

    /** Combines the records of all mDNS answers into one entry per IPv4 address. */
    fun hosts(records: List<Record>): Map<String, Host> {
        val aByName = HashMap<String, String>()
        records.filterIsInstance<ARec>().forEach { aByName[it.name.lowercase()] = it.ip }
        val srv = records.filterIsInstance<SrvRec>().associateBy { it.name.lowercase() }
        val txt = HashMap<String, Map<String, String>>()
        records.filterIsInstance<TxtRec>().forEach { txt[it.name.lowercase()] = (txt[it.name.lowercase()] ?: emptyMap()) + it.values }
        val out = LinkedHashMap<String, Host>()
        fun host(ip: String) = out.getOrPut(ip) { Host(ip) }

        for ((name, ip) in aByName) {
            val h = host(ip)
            if (h.hostname == null) h.hostname = name.removeSuffix(".local")
        }
        val instances = records.filterIsInstance<PtrRec>()
            .filter { !it.name.startsWith("_services.") }
            .map { it.name to it.target }
        for ((service, instance) in instances) {
            val s = srv[instance.lowercase()] ?: continue
            val ip = aByName[s.target.lowercase()] ?: continue
            val h = host(ip)
            h.services += service.removeSuffix(".local")
            val label = instance.substringBefore("._")
            val t = txt[instance.lowercase()] ?: emptyMap()
            t["fn"]?.let { h.friendly = it }
            if (h.friendly == null && label.isNotBlank() && !label.startsWith("_") && !looksLikeId(label)) {
                h.friendly = label.substringAfter('@')
            }
            (t["md"] ?: t["model"] ?: t["ty"] ?: t["usb_mdl"])?.takeIf { it.isNotBlank() }?.let { if (h.model == null) h.model = it }
        }
        records.filterIsInstance<TxtRec>()
            .filter { it.name.contains("._device-info._tcp") }
            .forEach { r ->
                val label = r.name.substringBefore("._device-info").lowercase()
                val ip = aByName["$label.local"] ?: return@forEach
                r.values["model"]?.let { host(ip).model = host(ip).model ?: it }
            }
        return out
    }

    private fun looksLikeId(s: String) = s.length >= 16 && s.all { it.isLetterOrDigit() || it == '-' } && s.any { it.isDigit() }
}

package com.polemarxos.wifiwatch.core

/** IPv4 helpers. Addresses are kept as Ints in network order (a.b.c.d → a<<24 | …). */
object Subnet {
    fun toInt(ip: String): Int? {
        val p = ip.trim().split('.')
        if (p.size != 4) return null
        var v = 0
        for (s in p) {
            val n = s.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            v = (v shl 8) or n
        }
        return v
    }

    fun toIp(v: Int): String = "${v ushr 24 and 255}.${v ushr 16 and 255}.${v ushr 8 and 255}.${v and 255}"

    fun mask(prefix: Int): Int = if (prefix <= 0) 0 else (-1 shl (32 - prefix.coerceAtMost(32)))

    fun network(ip: String, prefix: Int): String? = toInt(ip)?.let { toIp(it and mask(prefix)) }

    /**
     * Hosts to probe. Large networks (/16 etc.) are cut down to the /24 around our own address,
     * so a scan never tries tens of thousands of addresses.
     */
    fun hosts(ip: String, prefix: Int, maxPrefix: Int = 24): List<String> {
        val self = toInt(ip) ?: return emptyList()
        val p = maxOf(prefix, maxPrefix).coerceAtMost(30)
        val m = mask(p)
        val net = self and m
        val broadcast = net or m.inv()
        val out = ArrayList<String>()
        var a = net + 1
        while (a < broadcast) {
            out += toIp(a)
            a++
        }
        return out
    }

    fun sameNetwork(a: String, b: String, prefix: Int): Boolean {
        val x = toInt(a) ?: return false
        val y = toInt(b) ?: return false
        return (x and mask(prefix)) == (y and mask(prefix))
    }

    /** Sort key so 192.168.1.9 comes before 192.168.1.10. */
    fun sortKey(ip: String): Long = toInt(ip)?.toLong()?.and(0xFFFFFFFFL) ?: Long.MAX_VALUE

    /** A real router address: not 0.0.0.0, not a broadcast or multicast address. */
    fun usableGateway(ip: String): Boolean {
        val v = toInt(ip) ?: return false
        val first = v ushr 24 and 255
        return v != 0 && first != 0 && first < 224 && ip != "255.255.255.255"
    }

    fun isMac(s: String?): Boolean = s != null && Regex("^([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}$").matches(s.trim())

    fun normMac(s: String): String = s.trim().replace('-', ':').uppercase()

    fun macBytes(s: String): ByteArray = normMac(s).split(':').map { it.toInt(16).toByte() }.toByteArray()
}

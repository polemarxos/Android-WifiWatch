package com.polemarxos.wifiwatch.core

/** NetBIOS node status (UDP 137): gives a Windows/Samba machine's name and, often, its MAC address. */
object NetBiosCodec {
    data class Info(val name: String?, val group: String?, val mac: String?)

    fun request(id: Int = 0x5757): ByteArray {
        val out = ByteArray(50)
        out[0] = (id ushr 8).toByte(); out[1] = id.toByte()
        out[5] = 1 // one question
        out[12] = 0x20
        // "*" padded with zeros, first-level encoded: '*' = 0x2A → "CK", 0x00 → "AA"
        out[13] = 'C'.code.toByte(); out[14] = 'K'.code.toByte()
        for (i in 15 until 45) out[i] = 'A'.code.toByte()
        out[45] = 0
        out[47] = 0x21 // NBSTAT
        out[49] = 1 // IN
        return out
    }

    fun parse(p: ByteArray, len: Int = p.size): Info? {
        if (len < 57) return null
        // Header 12 + name 34 + type 2 + class 2 + ttl 4 + rdlength 2 = 56, then count
        var i = 56
        val count = p[i].toInt() and 255
        i++
        var name: String? = null
        var group: String? = null
        repeat(count) {
            if (i + 18 > len) return Info(name, group, null)
            val raw = String(p, i, 15, Charsets.ISO_8859_1).trimEnd(' ', '\u0000')
            val suffix = p[i + 15].toInt() and 255
            val flags = p[i + 16].toInt() and 255
            val isGroup = flags and 0x80 != 0
            if (suffix == 0x00 && !isGroup && name == null) name = raw
            if (suffix == 0x00 && isGroup && group == null) group = raw
            i += 18
        }
        val mac = if (i + 6 <= len) {
            val b = (0 until 6).map { p[i + it].toInt() and 255 }
            if (b.all { it == 0 }) null else b.joinToString(":") { "%02X".format(it) }
        } else null
        return Info(name?.takeIf { it.isNotBlank() }, group?.takeIf { it.isNotBlank() }, mac)
    }
}

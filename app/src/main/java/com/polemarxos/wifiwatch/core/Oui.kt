package com.polemarxos.wifiwatch.core

import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Full MAC-prefix → maker table (IEEE MA-L via Wireshark's manuf), loaded once from assets/oui.gz. */
object Oui {
    @Volatile private var table: Map<Int, String> = emptyMap()

    val loaded: Boolean get() = table.isNotEmpty()

    @Synchronized
    fun load(gz: InputStream) {
        if (loaded) return
        val m = HashMap<Int, String>(48_000)
        GZIPInputStream(gz).bufferedReader().useLines { lines ->
            lines.forEach { l ->
                val tab = l.indexOf('\t')
                if (tab == 6) l.substring(0, 6).toIntOrNull(16)?.let { m[it] = l.substring(7) }
            }
        }
        table = m
    }

    fun lookup(mac: String): String? {
        val hex = mac.replace(":", "").replace("-", "")
        if (hex.length < 6) return null
        return hex.substring(0, 6).toIntOrNull(16)?.let { table[it] }
    }
}

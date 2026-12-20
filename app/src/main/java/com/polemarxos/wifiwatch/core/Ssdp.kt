package com.polemarxos.wifiwatch.core

/** UPnP / SSDP text helpers. */
object Ssdp {
    const val SEARCH =
        "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n\r\n"

    data class Reply(val location: String?, val server: String?, val st: String?, val usn: String?)

    fun parseReply(text: String): Reply {
        val h = HashMap<String, String>()
        text.split("\r\n", "\n").drop(1).forEach { line ->
            val c = line.indexOf(':')
            if (c > 0) h[line.substring(0, c).trim().lowercase()] = line.substring(c + 1).trim()
        }
        return Reply(h["location"], h["server"], h["st"] ?: h["nt"], h["usn"])
    }

    data class Description(
        val friendlyName: String?,
        val manufacturer: String?,
        val modelName: String?,
        val modelNumber: String?,
        val deviceType: String?,
        val udn: String?,
        val allTypes: List<String>,
    )

    /** Reads the first device block of a UPnP description XML with simple tag matching (no XML parser needed). */
    fun parseDescription(xml: String): Description {
        fun tag(t: String) = Regex("<$t>\\s*([^<]*?)\\s*</$t>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)
            ?.let(::unescape)?.takeIf { it.isNotBlank() }
        val types = Regex("<deviceType>\\s*([^<]*?)\\s*</deviceType>", RegexOption.IGNORE_CASE).findAll(xml)
            .map { it.groupValues[1] }.toList()
        return Description(tag("friendlyName"), tag("manufacturer"), tag("modelName"), tag("modelNumber"),
            types.firstOrNull(), tag("UDN"), types)
    }

    fun isGateway(d: Description) = d.allTypes.any { it.contains("InternetGatewayDevice", true) || it.contains("WANDevice", true) }

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")

    /** host of a LOCATION url, e.g. http://192.168.1.1:5000/rootDesc.xml → 192.168.1.1 */
    fun hostOf(url: String?): String? = url?.let { Regex("^https?://\\[?([^/:\\]]+)").find(it)?.groupValues?.get(1) }
}

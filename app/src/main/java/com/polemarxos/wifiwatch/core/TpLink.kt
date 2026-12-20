package com.polemarxos.wifiwatch.core

/** TP-Link Kasa (UDP 9999) and Tapo (UDP 20002) discovery answers. */
object TpLinkCodec {
    data class Info(val alias: String?, val model: String?, val type: String?, val mac: String?)

    /** Kasa's "autokey" XOR cipher, used both ways. */
    fun kasaEncrypt(plain: String): ByteArray {
        var key = 171
        return plain.toByteArray().map { b ->
            val c = (b.toInt() and 255) xor key
            key = c
            c.toByte()
        }.toByteArray()
    }

    fun kasaDecrypt(data: ByteArray, len: Int = data.size): String {
        var key = 171
        val out = ByteArray(len)
        for (i in 0 until len) {
            val b = data[i].toInt() and 255
            out[i] = (b xor key).toByte()
            key = b
        }
        return String(out, Charsets.UTF_8)
    }

    const val KASA_QUERY = """{"system":{"get_sysinfo":{}}}"""

    /** Tapo discovery probe (no key; enough for devices to answer with their type, model and MAC). */
    val TAPO_QUERY: ByteArray = "020000010000000000000000463cb5d3".chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    fun parseKasa(json: String): Info? = runCatching {
        val sys = org.json.JSONObject(json).getJSONObject("system").getJSONObject("get_sysinfo")
        Info(
            alias = sys.optString("alias").ifBlank { null },
            model = sys.optString("model").ifBlank { null },
            type = (sys.optString("type").ifBlank { sys.optString("mic_type") }).ifBlank { null },
            mac = (sys.optString("mac").ifBlank { sys.optString("mic_mac") }).ifBlank { null }?.let { fixMac(it) },
        )
    }.getOrNull()

    fun parseTapo(data: ByteArray, len: Int = data.size): Info? = runCatching {
        val text = String(data, 0, len, Charsets.UTF_8)
        val start = text.indexOf('{')
        if (start < 0) return null
        val r = org.json.JSONObject(text.substring(start)).getJSONObject("result")
        Info(
            alias = null,
            model = r.optString("device_model").ifBlank { null },
            type = r.optString("device_type").ifBlank { null },
            mac = r.optString("mac").ifBlank { null }?.let { fixMac(it) },
        )
    }.getOrNull()

    private fun fixMac(m: String): String? {
        val hex = m.replace(":", "").replace("-", "")
        if (hex.length != 12) return null
        return hex.chunked(2).joinToString(":").uppercase()
    }
}

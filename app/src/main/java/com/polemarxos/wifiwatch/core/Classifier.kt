package com.polemarxos.wifiwatch.core

/** Guesses a device's kind from names, services and ports, and a maker from the MAC prefix. */
object Classifier {
    fun type(
        names: List<String?>,
        services: Collection<String>,
        ports: Collection<Int>,
        upnpType: String? = null,
        isGateway: Boolean = false,
    ): DeviceType {
        if (isGateway) return DeviceType.ROUTER
        val n = names.filterNotNull().joinToString(" ").lowercase()
        val s = services.joinToString(" ").lowercase()
        val u = upnpType?.lowercase() ?: ""
        fun has(vararg words: String) = words.any { n.contains(it) }
        return when {
            u.contains("internetgatewaydevice") -> DeviceType.ROUTER
            u.contains("mediarenderer") && has("tv", "bravia", "tizen", "webos") -> DeviceType.TV
            s.contains("_googlecast") || s.contains("_androidtvremote") || s.contains("_amzn-wplay") ||
                has("chromecast", "bravia", "smart tv", "smarttv", "[tv]", "android tv", "fire tv", "roku", "apple tv",
                    "lg tv", "samsung tv", "tizen", "webos", "philips tv", "tcl", "hisense") -> DeviceType.TV
            s.contains("_ipp") || s.contains("_printer") || s.contains("_pdl-datastream") || 9100 in ports || 631 in ports ||
                has("printer", "laserjet", "deskjet", "officejet", "epson", "brother", "canon mf", "pixma") -> DeviceType.PRINTER
            has("ipcam", "camera", "hikvision", "dahua", "reolink", "ezviz", "tapo c", "imou", "wyze", "doorbell", "dvr", "nvr", "webcam") ||
                554 in ports || 8554 in ports -> DeviceType.CAMERA
            has("playstation", "ps4", "ps5", "xbox", "nintendo") -> DeviceType.CONSOLE
            8008 in ports && 8009 in ports -> DeviceType.TV
            has("smart.tapoplug", "smart.kasaplug", "iot.smartplug", "smart.tapobulb", "iot.smartbulb", "smart.taposwitch",
                "smart.tapohub", "tpri-device") -> DeviceType.IOT
            has("smart.ipcamera", "smart.tapocamera", "tapo c") -> DeviceType.CAMERA
            s.contains("_sonos") || s.contains("_spotify-connect") || s.contains("_raop") && !s.contains("_airplay") ||
                has("sonos", "echo", "alexa", "homepod", "nest audio", "nest mini", "google home", "speaker", "jbl", "bose") -> DeviceType.SPEAKER
            has("synology", "diskstation", "qnap", "nas", "truenas", "unraid") || 5001 in ports -> DeviceType.NAS
            has("watch") -> DeviceType.WATCH
            has("ipad", "tablet", "galaxy tab", "pad ") -> DeviceType.TABLET
            has("iphone", "android", "galaxy", "redmi-", "mi-", "sm-", "moto", "honor", "nothing-phone", "pixel", "xiaomi", "redmi", "poco", "oneplus", "huawei", "oppo", "vivo", "realme",
                "phone", "motorola", "nokia") || 62078 in ports || s.contains("_companion-link") && !has("mac") -> DeviceType.PHONE
            has("router", "gateway", "fritz", "repeater", "tp-link", "archer", "zte", "huawei hg", "speedport", "vodafone", "cosmote",
                "nova", "openwrt", "mikrotik", "unifi", "access point", "deco", "mesh") -> DeviceType.ROUTER
            s.contains("_hap") || s.contains("_homekit") || s.contains("_hue") || s.contains("_matter") ||
                has("esp_", "esp-", "esp32", "esp8266", "tasmota", "shelly", "sonoff", "tuya", "hue", "bulb", "plug", "thermostat", "vacuum", "roborock",
                    "dreame", "yeelight", "home assistant", "goahead", "boa/", "lwip", "espressif", "broadlink", "ewelink",
                "smartthings", "air conditioner", "airpurifier", "washer") || 1883 in ports || 8123 in ports -> DeviceType.IOT
            s.contains("_smb") || s.contains("_workstation") || s.contains("_rdlink") || 445 in ports || 3389 in ports ||
                139 in ports || 548 in ports || has("desktop", "laptop", "macbook", "imac", "mac-mini", "-pc", "pc-", "windows",
                    "thinkpad", "ubuntu", "debian", "fedora", "raspberry", "raspberrypi") ->
                DeviceType.COMPUTER
            else -> DeviceType.UNKNOWN
        }
    }

    /** First three MAC bytes → maker. A short list of common makers; enough for a hint, not a full registry. */
    private val OUI = mapOf(
        "00:1A:11" to "Google", "F4:F5:D8" to "Google", "54:60:09" to "Google", "3C:5A:B4" to "Google",
        "00:17:88" to "Philips Hue", "EC:B5:FA" to "Philips Hue",
        "B8:27:EB" to "Raspberry Pi", "DC:A6:32" to "Raspberry Pi", "E4:5F:01" to "Raspberry Pi", "D8:3A:DD" to "Raspberry Pi",
        "00:11:32" to "Synology", "90:09:D0" to "Synology", "24:5E:BE" to "QNAP",
        "00:0E:58" to "Sonos", "5C:AA:FD" to "Sonos", "48:A6:B8" to "Sonos",
        "FC:EC:DA" to "Ubiquiti", "24:5A:4C" to "Ubiquiti", "78:8A:20" to "Ubiquiti",
        "50:C7:BF" to "TP-Link", "98:DA:C4" to "TP-Link", "60:32:B1" to "TP-Link", "AC:84:C6" to "TP-Link",
        "C0:25:E9" to "TP-Link", "B0:95:75" to "TP-Link",
        "3C:A6:2F" to "AVM (FRITZ!Box)", "C8:0E:14" to "AVM (FRITZ!Box)", "44:4E:6D" to "AVM (FRITZ!Box)",
        "00:1D:0F" to "TP-Link", "F0:9F:C2" to "Ubiquiti",
        "AC:BC:32" to "Apple", "F0:18:98" to "Apple", "3C:22:FB" to "Apple", "A4:83:E7" to "Apple", "BC:D0:74" to "Apple",
        "8C:85:90" to "Apple", "F4:0F:24" to "Apple", "28:CF:E9" to "Apple",
        "00:16:6C" to "Samsung", "5C:49:7D" to "Samsung", "8C:79:F5" to "Samsung", "CC:6E:A4" to "Samsung",
        "64:09:80" to "Xiaomi", "28:6C:07" to "Xiaomi", "78:11:DC" to "Xiaomi", "50:EC:50" to "Xiaomi",
        "00:24:E4" to "Withings", "18:B4:30" to "Nest", "64:16:66" to "Nest",
        "00:15:5D" to "Microsoft (Hyper-V)", "28:18:78" to "Microsoft", "C8:3F:26" to "Microsoft",
        "00:50:56" to "VMware", "08:00:27" to "VirtualBox",
        "00:1B:21" to "Intel", "3C:97:0E" to "Intel", "A4:4C:C8" to "Dell", "F8:BC:12" to "Dell", "3C:52:82" to "HP",
        "00:1E:0B" to "HP", "70:5A:0F" to "HP", "00:80:77" to "Brother", "30:05:5C" to "Brother", "00:26:AB" to "Epson",
        "44:D2:44" to "Seiko Epson", "00:00:85" to "Canon", "18:0C:AC" to "Canon",
        "A0:20:A6" to "Espressif", "24:0A:C4" to "Espressif", "84:F3:EB" to "Espressif", "BC:DD:C2" to "Espressif",
        "EC:FA:BC" to "Espressif", "C4:4F:33" to "Espressif",
        "B4:E6:2D" to "Espressif", "00:04:4B" to "NVIDIA", "48:B0:2D" to "NVIDIA",
        "00:D9:D1" to "Sony", "FC:F1:52" to "Sony", "70:9E:29" to "Sony PlayStation", "00:24:BE" to "Sony",
        "7C:ED:8D" to "Microsoft Xbox", "98:5F:D3" to "Microsoft Xbox", "04:03:D6" to "Nintendo", "98:B6:E9" to "Nintendo",
        "A8:6B:AD" to "Hikvision", "C0:56:E3" to "Hikvision", "3C:EF:8C" to "Dahua", "EC:71:DB" to "Reolink",
        "FC:A1:83" to "Amazon", "44:65:0D" to "Amazon", "68:54:FD" to "Amazon", "F0:F0:A4" to "Amazon",
        "00:09:0F" to "Fortinet", "E8:48:B8" to "TP-Link", "00:1F:1F" to "Edimax", "00:22:6B" to "Cisco Linksys",
        "D8:0D:17" to "TP-Link", "34:E8:94" to "TP-Link", "00:E0:4C" to "Realtek", "52:54:00" to "QEMU",
        "00:25:9E" to "Huawei", "48:46:FB" to "Huawei", "E0:19:1D" to "Huawei", "00:1E:10" to "ZTE", "98:F5:37" to "ZTE",
        "34:4B:50" to "ZTE", "BC:30:7D" to "Wistron (TV)", "00:1C:62" to "LG", "A8:23:FE" to "LG", "C8:08:E9" to "LG",
        "00:1A:2B" to "Ayecom", "C8:3A:35" to "Tenda", "00:B0:52" to "Atheros",
    )

    private val MAKERS = listOf(
        "FRITZ!Box", "AVM", "Xiaomi", "Redmi", "Samsung", "LG Electronics", "Sony", "Philips Hue", "Philips", "Signify", "HP", "Hewlett-Packard",
        "Epson", "Canon", "Brother", "Kyocera", "Synology", "QNAP", "Hikvision", "Dahua", "Reolink", "EZVIZ", "TP-Link", "Tapo",
        "Shelly", "Sonoff", "eWeLink", "Tuya", "Google", "Chromecast", "Apple", "Amazon", "Netgear", "ASUS", "Huawei", "ZTE",
        "Ubiquiti", "UniFi", "MikroTik", "Roku", "Bosch", "Siemens", "Daikin", "Panasonic", "Nintendo", "Microsoft", "Raspberry Pi",
        "Espressif", "Broadlink", "Yeelight", "Roborock", "Dreame", "Ecovacs", "Netatmo", "Arlo", "Eufy", "Sonos", "Bose",
        "Denon", "Yamaha", "Plex", "Home Assistant", "Vodafone", "Cosmote", "Nova", "Technicolor", "Sagemcom", "Zyxel",
        "TPRI", "D-Link", "Tenda", "Mercusys", "Linksys", "Netatmo", "Somfy", "Nuki", "Tado", "Withings", "Fibaro", "Hisense", "TCL",
        "Toshiba", "Sharp", "Vestel", "Nokia", "Motorola", "OnePlus", "Oppo", "Realme", "Honor", "Lenovo", "Dell", "Acer",
    )

    /** First known maker name found in web page or certificate texts. */
    fun makerFrom(texts: List<String?>): String? {
        val t = texts.filterNotNull().joinToString(" ")
        if (t.isBlank()) return null
        return MAKERS.firstOrNull { m -> Regex("(?i)(^|[^a-z])" + Regex.escape(m) + "([^a-z]|$)").containsMatchIn(t) }
            ?.let { if (it == "TPRI") "TP-Link" else it }
    }

    /** A certificate subject worth showing as a name: not a bare serial number or UUID. */
    fun certLabel(cert: String?): String? {
        val first = cert?.split(" · ")?.firstOrNull { p ->
            p.length in 3..60 && !p.matches(Regex("(?i)^[0-9a-f:\\-]{12,}$")) && p.any { it.isLetter() } &&
                !p.contains("example", true) && !p.equals("default", true)
        }
        return first
    }

    /** Randomised ("private") MACs have the locally-administered bit set; they carry no maker. */
    fun isRandomMac(mac: String): Boolean = mac.length >= 2 && (mac.substring(0, 2).toIntOrNull(16) ?: 0) and 0x02 != 0

    fun vendor(mac: String?): String? {
        if (mac == null || !Subnet.isMac(mac)) return null
        val m = Subnet.normMac(mac)
        if (isRandomMac(m)) return null
        return OUI[m.substring(0, 8)] ?: Oui.lookup(m)
    }
}

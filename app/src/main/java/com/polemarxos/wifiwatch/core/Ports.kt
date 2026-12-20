package com.polemarxos.wifiwatch.core

/** Common TCP ports with a short service name. */
object Ports {
    val NAMES: Map<Int, String> = linkedMapOf(
        21 to "FTP", 22 to "SSH", 23 to "Telnet", 25 to "SMTP", 53 to "DNS", 80 to "HTTP", 81 to "HTTP",
        88 to "Kerberos", 110 to "POP3", 111 to "RPC", 135 to "MS RPC", 139 to "NetBIOS", 143 to "IMAP",
        443 to "HTTPS", 445 to "SMB", 515 to "LPD printer", 548 to "AFP", 554 to "RTSP camera", 631 to "IPP printer",
        993 to "IMAPS", 1883 to "MQTT", 1900 to "UPnP", 2049 to "NFS", 3000 to "Web app", 3306 to "MySQL",
        3389 to "Remote Desktop", 3689 to "iTunes/DAAP", 5000 to "UPnP/Synology", 5001 to "Synology HTTPS",
        5353 to "mDNS", 5432 to "PostgreSQL", 5555 to "ADB", 5900 to "VNC", 6379 to "Redis", 7000 to "AirPlay",
        7547 to "TR-069", 8000 to "HTTP alt", 8008 to "Chromecast", 8009 to "Chromecast", 8080 to "HTTP proxy",
        8081 to "HTTP alt", 8123 to "Home Assistant", 8443 to "HTTPS alt", 8554 to "RTSP", 8888 to "HTTP alt",
        9000 to "HTTP alt", 9100 to "Printer (RAW)", 9999 to "Router admin", 10001 to "Ubiquiti",
        32400 to "Plex", 49152 to "UPnP", 62078 to "iPhone sync",
    )

    val ALL: List<Int> = NAMES.keys.toList()

    /** Few ports probed during discovery: they wake devices that ignore ping. */
    val DISCOVERY = listOf(80, 443, 22, 445, 139, 62078, 8009, 554, 5555, 9100, 3389, 8080)

    /** Ports that are a risk when open on the router. */
    val RISKY_ON_ROUTER = mapOf(
        21 to "ftp", 23 to "telnet", 7547 to "tr069", 5555 to "adb", 445 to "smb", 3389 to "rdp", 5900 to "vnc",
    )

    fun name(port: Int) = NAMES[port] ?: "TCP $port"
}

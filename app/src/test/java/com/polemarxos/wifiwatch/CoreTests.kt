package com.polemarxos.wifiwatch

import com.polemarxos.wifiwatch.core.Background
import com.polemarxos.wifiwatch.core.Classifier
import com.polemarxos.wifiwatch.core.Csv
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.DeviceType
import com.polemarxos.wifiwatch.core.Dns
import com.polemarxos.wifiwatch.core.TpLinkCodec
import com.polemarxos.wifiwatch.core.Inventory
import com.polemarxos.wifiwatch.core.NetBiosCodec
import com.polemarxos.wifiwatch.core.NetworkId
import com.polemarxos.wifiwatch.core.NetworkProfile
import com.polemarxos.wifiwatch.core.Security
import com.polemarxos.wifiwatch.core.Ssdp
import com.polemarxos.wifiwatch.core.Subnet
import com.polemarxos.wifiwatch.update.Updater
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
class CoreTests {

    // ---- Background: the user's rule "no notifications = nothing in the background" ----

    @Test fun noBackgroundWorkWhenNotificationsOff() {
        assertFalse(Background.shouldSchedule(notificationsOn = false, watchedNetworks = 3))
        assertFalse(Background.shouldSchedule(notificationsOn = true, watchedNetworks = 0))
        assertTrue(Background.shouldSchedule(notificationsOn = true, watchedNetworks = 1))
    }

    @Test fun runStopsForGoodWhenNotificationsWereTurnedOff() {
        assertEquals(Background.Decision.STOP_FOR_GOOD, Background.decide(false, true, true, 600, null, null))
    }

    @Test fun runSkipsOffWifiOtherNetworksAndQuietHours() {
        assertEquals(Background.Decision.SKIP, Background.decide(true, onWifi = false, networkWatched = false, 600, null, null))
        assertEquals(Background.Decision.SKIP, Background.decide(true, onWifi = true, networkWatched = false, 600, null, null))
        assertEquals(Background.Decision.SKIP, Background.decide(true, true, true, 2 * 60, 23 * 60, 7 * 60))
        assertEquals(Background.Decision.SCAN, Background.decide(true, true, true, 12 * 60, 23 * 60, 7 * 60))
        assertEquals(Background.Decision.SCAN, Background.decide(true, true, true, 12 * 60, null, null))
    }

    @Test fun quietHours() {
        assertTrue(Background.inQuiet(23 * 60 + 30, 23 * 60, 7 * 60))
        assertTrue(Background.inQuiet(0, 23 * 60, 7 * 60))
        assertFalse(Background.inQuiet(7 * 60, 23 * 60, 7 * 60))
        assertTrue(Background.inQuiet(13 * 60, 12 * 60, 14 * 60))
        assertFalse(Background.inQuiet(13 * 60, 13 * 60, 13 * 60))
    }

    @Test fun batteryEstimate() {
        // 96 scans a day, 15 s each at 250 mA on a 5000 mAh battery ≈ 2 %
        val p = Background.estimatePercentPerDay(15, 15_000, null, 5_000_000)
        assertEquals(2.0, p, 0.01)
        // measured 500 µAh per scan, every 60 min → 24 × 500 = 12 000 µAh = 0.24 %
        assertEquals(0.24, Background.estimatePercentPerDay(60, 15_000, 500, 5_000_000), 0.001)
    }

    // ---- Subnet ----

    @Test fun subnetHosts() {
        val h = Subnet.hosts("192.168.1.37", 24)
        assertEquals(254, h.size)
        assertEquals("192.168.1.1", h.first())
        assertEquals("192.168.1.254", h.last())
        assertEquals(254, Subnet.hosts("10.0.5.9", 16).size) // big networks cut to the /24 around us
        assertEquals("10.0.5.1", Subnet.hosts("10.0.5.9", 16).first())
        assertEquals(126, Subnet.hosts("192.168.1.130", 25).size)
        assertEquals("192.168.1.129", Subnet.hosts("192.168.1.130", 25).first())
        assertTrue(Subnet.sameNetwork("192.168.1.2", "192.168.1.200", 24))
        assertFalse(Subnet.sameNetwork("192.168.1.2", "192.168.2.2", 24))
        assertTrue(Subnet.sortKey("192.168.1.9") < Subnet.sortKey("192.168.1.10"))
        assertTrue(Subnet.sortKey("192.168.1.200") < Subnet.sortKey("200.1.1.1"))
    }

    @Test fun vpnTunnelIsNotARouter() {
        assertFalse(Subnet.usableGateway("0.0.0.0"))
        assertFalse(Subnet.usableGateway("255.255.255.255"))
        assertFalse(Subnet.usableGateway("224.0.0.1"))
        assertFalse(Subnet.usableGateway("nonsense"))
        assertTrue(Subnet.usableGateway("192.168.1.1"))
        assertTrue(Subnet.usableGateway("10.0.0.138"))
    }

    @Test fun macHelpers() {
        assertTrue(Subnet.isMac("aa-bb-cc-dd-ee-ff"))
        assertFalse(Subnet.isMac("aa:bb:cc"))
        assertEquals("AA:BB:CC:DD:EE:FF", Subnet.normMac("aa-bb-cc-dd-ee-ff"))
        assertTrue(Classifier.isRandomMac("DA:A1:19:00:00:01"))
        assertFalse(Classifier.isRandomMac("B8:27:EB:00:00:01"))
        assertEquals("Raspberry Pi", Classifier.vendor("b8:27:eb:12:34:56"))
        assertNull(Classifier.vendor("DA:A1:19:00:00:01"))
    }

    // ---- mDNS ----

    private fun name(out: ByteArrayOutputStream, n: String) {
        n.split('.').forEach { l -> val b = l.toByteArray(); out.write(b.size); out.write(b) }
        out.write(0)
    }

    private fun u16(out: ByteArrayOutputStream, v: Int) { out.write(v ushr 8 and 255); out.write(v and 255) }

    private fun rr(out: ByteArrayOutputStream, n: String, type: Int, data: ByteArray) {
        name(out, n); u16(out, type); u16(out, 0x8001); out.write(byteArrayOf(0, 0, 0, 120)); u16(out, data.size); out.write(data)
    }

    @Test fun mdnsAnswerParsing() {
        val out = ByteArrayOutputStream()
        u16(out, 0); u16(out, 0x8400); u16(out, 0); u16(out, 4); u16(out, 0); u16(out, 0)
        val inst = "Living Room TV._googlecast._tcp.local"
        rr(out, "_googlecast._tcp.local", Dns.PTR, ByteArrayOutputStream().also { name(it, inst) }.toByteArray())
        rr(out, inst, Dns.SRV, ByteArrayOutputStream().also { u16(it, 0); u16(it, 0); u16(it, 8009); name(it, "chromecast-abc.local") }.toByteArray())
        val txt = ByteArrayOutputStream().also { o -> listOf("md=Chromecast Ultra", "fn=Living Room TV").forEach { s -> o.write(s.length); o.write(s.toByteArray()) } }
        rr(out, inst, Dns.TXT, txt.toByteArray())
        rr(out, "chromecast-abc.local", Dns.A, byteArrayOf(192.toByte(), 168.toByte(), 1, 23))
        val records = Dns.parse(out.toByteArray())
        assertEquals(4, records.size)
        val hosts = Dns.hosts(records)
        val h = hosts["192.168.1.23"]!!
        assertEquals("chromecast-abc", h.hostname)
        assertEquals("Living Room TV", h.friendly)
        assertEquals("Chromecast Ultra", h.model)
        assertTrue("_googlecast._tcp" in h.services)
        assertEquals(DeviceType.TV, Classifier.type(listOf(h.friendly, h.model), h.services, emptyList()))
    }

    @Test fun mdnsQueryAndBrokenPackets() {
        val q = Dns.query(listOf("_airplay._tcp.local"))
        assertEquals(1, q[5].toInt())
        assertEquals(0x80, q[q.size - 2].toInt() and 255) // QU bit
        assertTrue(Dns.parse(byteArrayOf(0, 0, 0)).isEmpty())
        assertTrue(Dns.parse(q.copyOf(q.size - 3)).isEmpty())
    }

    @Test fun routerDnsNames() {
        // answer from the router's DNS: 2.1.168.192.in-addr.arpa PTR Galaxy-A54.lan
        val out = ByteArrayOutputStream()
        u16(out, 0x1234); u16(out, 0x8180); u16(out, 1); u16(out, 1); u16(out, 0); u16(out, 0)
        name(out, "2.1.168.192.in-addr.arpa"); u16(out, Dns.PTR); u16(out, 1)
        rr(out, "2.1.168.192.in-addr.arpa", Dns.PTR, ByteArrayOutputStream().also { name(it, "Galaxy-A54.lan") }.toByteArray())
        assertEquals("Galaxy-A54", Dns.ptrName(Dns.parse(out.toByteArray()), "192.168.1.2"))
        assertEquals("2.1.168.192.in-addr.arpa", Dns.reverseName("192.168.1.2"))
        assertEquals("DESKTOP-ABC", Dns.cleanHost("DESKTOP-ABC.fritz.box.", "192.168.1.5"))
        assertNull(Dns.cleanHost("192-168-1-5.home", "192.168.1.5"))
        assertNull(Dns.cleanHost("host-192-168-1-5.lan", "192.168.1.5"))
        val q = Dns.query(listOf("x.in-addr.arpa"), unicastReply = false, id = 7, recursion = true)
        assertEquals(7, q[1].toInt())
        assertEquals(1, q[2].toInt()) // RD
        assertEquals(DeviceType.PHONE, Classifier.type(listOf("Galaxy-A54"), emptyList(), emptyList()))
        assertEquals(DeviceType.TV, Classifier.type(listOf(null), emptyList(), listOf(8008, 8009)))
        assertEquals(DeviceType.CAMERA, Classifier.type(listOf("NVR Login"), emptyList(), listOf(80)))
        assertEquals(DeviceType.IOT, Classifier.type(listOf("GoAhead-Webs"), emptyList(), listOf(80)))
    }

    @Test fun makersAndCertificates() {
        assertEquals("Synology", Classifier.makerFrom(listOf("CN=synology.me · O=Synology Inc.")))
        assertEquals("Philips Hue", Classifier.makerFrom(listOf(null, "Philips Hue Bridge")))
        assertNull(Classifier.makerFrom(listOf("nginx")))
        assertNull(Classifier.makerFrom(listOf("hpserver"))) // "HP" only as a word
        assertEquals("Living Room Speaker", Classifier.certLabel("Living Room Speaker · Acme"))
        assertNull(Classifier.certLabel("745a52d3-ef80-144a-53df-5f3b021c6a3a"))
        assertNull(Classifier.certLabel(null))
    }

    @Test fun guessDoesNotOverrideKnownType() {
        val known = dev("ip:192.168.1.2", "192.168.1.2").copy(type = DeviceType.TABLET, firstSeen = 1)
        val guess = dev("ip:192.168.1.2", "192.168.1.2").copy(type = DeviceType.PHONE, guessed = true)
        val r = Inventory.merge(listOf(known), listOf(guess), 5)
        assertEquals(DeviceType.TABLET, r.devices[0].type)
        assertFalse(r.devices[0].guessed)
    }

    @Test fun tplinkDiscovery() {
        val json = """{"system":{"get_sysinfo":{"alias":"Σαλόνι","model":"HS110(EU)","type":"IOT.SMARTPLUGSWITCH","mac":"50:C7:BF:00:11:22"}}}"""
        val enc = TpLinkCodec.kasaEncrypt(json)
        assertEquals(json, TpLinkCodec.kasaDecrypt(enc))
        val k = TpLinkCodec.parseKasa(json)!!
        assertEquals("Σαλόνι", k.alias); assertEquals("HS110(EU)", k.model); assertEquals("50:C7:BF:00:11:22", k.mac)
        val tapo = ByteArray(16) + """{"result":{"device_type":"SMART.TAPOPLUG","device_model":"P110(EU)","mac":"AC-84-C6-01-02-03"},"error_code":0}""".toByteArray()
        val t = TpLinkCodec.parseTapo(tapo)!!
        assertEquals("P110(EU)", t.model); assertEquals("AC:84:C6:01:02:03", t.mac)
        assertEquals(DeviceType.IOT, Classifier.type(listOf(t.type, t.model), emptyList(), emptyList()))
        assertEquals(16, TpLinkCodec.TAPO_QUERY.size)
        assertEquals("TP-Link", Classifier.makerFrom(listOf("TPRI-DEVICE · TPRI")))
        assertEquals(DeviceType.IOT, Classifier.type(listOf("TPRI-DEVICE · TPRI"), emptyList(), listOf(443)))
    }

    @Test fun fullMakerTable() {
        java.io.File("src/main/assets/oui.gz").inputStream().use { com.polemarxos.wifiwatch.core.Oui.load(it) }
        assertEquals("Xiaomi", Classifier.vendor("28:6C:07:01:02:03"))
        assertEquals("Samsung", Classifier.vendor("00:16:6C:01:02:03")) // short table
        assertTrue((com.polemarxos.wifiwatch.core.Oui.lookup("F0:9F:C2:00:00:00") ?: "").isNotEmpty())
        assertNull(Classifier.vendor("DA:11:22:33:44:55")) // private MAC: no maker
    }

    // ---- NetBIOS ----

    @Test fun netbiosStatus() {
        val p = ByteArray(56 + 1 + 18 * 2 + 6)
        p[56] = 2
        fun entry(at: Int, n: String, flags: Int) {
            n.padEnd(15).toByteArray(Charsets.ISO_8859_1).copyInto(p, at)
            p[at + 15] = 0; p[at + 16] = flags.toByte()
        }
        entry(57, "DESKTOP-ABC", 0x04)
        entry(75, "WORKGROUP", 0x84)
        byteArrayOf(0x3C, 0x52, 0x82.toByte(), 1, 2, 3).copyInto(p, 93)
        val info = NetBiosCodec.parse(p)!!
        assertEquals("DESKTOP-ABC", info.name)
        assertEquals("WORKGROUP", info.group)
        assertEquals("3C:52:82:01:02:03", info.mac)
        assertEquals(50, NetBiosCodec.request().size)
    }

    // ---- SSDP / UPnP ----

    @Test fun ssdpParsing() {
        val r = Ssdp.parseReply("HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.1:5000/rootDesc.xml\r\nSERVER: Linux UPnP/1.0\r\nST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n")
        assertEquals("192.168.1.1", Ssdp.hostOf(r.location))
        val d = Ssdp.parseDescription(
            """<root><device><deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType>
            <friendlyName>FRITZ!Box 7590</friendlyName><manufacturer>AVM</manufacturer><modelName>FRITZ!Box 7590</modelName>
            <UDN>uuid:75802409-bccb-40e7-8e6c-3431C4A1B2C3</UDN></device></root>""",
        )
        assertEquals("FRITZ!Box 7590", d.friendlyName)
        assertTrue(Ssdp.isGateway(d))
        assertEquals("uuid:75802409-bccb-40e7-8e6c-3431C4A1B2C3", d.udn)
    }

    // ---- Identity and merging ----

    private fun dev(key: String, ip: String, host: String? = null) = Device(key = key, ip = ip, hostname = host)

    @Test fun identityPrefersStrongNames() {
        assertEquals("mac:3C:52:82:01:02:03", Inventory.keyFor("3c:52:82:01:02:03", "uuid:x", "pc", "PC", null, "1.2.3.4"))
        // private MACs are stable per network, so they identify the device too
        assertEquals("mac:DA:00:00:00:00:01", Inventory.keyFor("DA:00:00:00:00:01", "uuid:X", "pc", null, null, "1.2.3.4"))
        assertEquals("upnp:uuid:x", Inventory.keyFor(null, "uuid:X", "pc", null, null, "1.2.3.4"))
        assertEquals("mdns:iphone", Inventory.keyFor(null, null, "iPhone", null, null, "1.2.3.4"))
        assertEquals("ip:1.2.3.4", Inventory.keyFor(null, null, null, null, "1.2.3.4", "1.2.3.4"))
    }

    @Test fun mergeKeepsUserDataAndFindsNewDevices() {
        val old = listOf(
            dev("mdns:iphone", "192.168.1.20", "iphone").copy(label = "Maria", trusted = true, firstSeen = 1),
            dev("ip:192.168.1.30", "192.168.1.30").copy(firstSeen = 1, online = true),
            dev("nb:desktop", "192.168.1.40").copy(firstSeen = 1),
        )
        val scan = listOf(
            dev("mdns:iphone", "192.168.1.21", "iphone"), // IP changed, same name
            dev("upnp:uuid:tv", "192.168.1.30"), // was IP-only, now known better
            dev("ip:192.168.1.99", "192.168.1.99"), // stranger
        )
        val r = Inventory.merge(old, scan, 1000)
        assertEquals(1, r.added.size)
        assertEquals("192.168.1.99", r.added[0].ip)
        val maria = r.devices.first { it.key == "mdns:iphone" }
        assertEquals("Maria", maria.label)
        assertTrue(maria.trusted)
        assertEquals("192.168.1.21", maria.ip)
        assertEquals(1L, maria.firstSeen)
        assertTrue(r.devices.any { it.key == "upnp:uuid:tv" && it.firstSeen == 1L })
        assertFalse(r.devices.first { it.key == "nb:desktop" }.online)
    }

    @Test fun noDuplicates() {
        // saved by older versions: DESKTOP2 known by its router name, an Android phone under two random mDNS names
        val saved = listOf(
            dev("dns:desktop2", "192.168.1.110").copy(name = "DESKTOP2", trusted = true, firstSeen = 1),
            dev("mdns:android_ozpwxow8", "192.168.1.11", "Android_OZPWXOW8").copy(name = "Android_OZPWXOW8", firstSeen = 2, online = false),
            dev("mdns:android_ahw45vd8", "192.168.1.11", "Android_AHW45VD8").copy(name = "Android_AHW45VD8", firstSeen = 3, online = false),
            dev("ip:192.168.1.3", "192.168.1.3").copy(name = "TPRI-DEVICE", firstSeen = 1),
            dev("ip:192.168.1.10", "192.168.1.10").copy(name = "TPRI-DEVICE", firstSeen = 1),
        )
        // now: DESKTOP2 also gives its MAC; the phone has yet another random name; two TP-Link devices share a name
        val scan = listOf(
            dev("mac:3C:52:82:01:02:03", "192.168.1.110").copy(name = "DESKTOP2", mac = "3C:52:82:01:02:03"),
            dev(Inventory.keyFor(null, null, "Android_ZZZ11122", null, null, "192.168.1.11"), "192.168.1.11"),
            dev("ip:192.168.1.3", "192.168.1.3").copy(name = "TPRI-DEVICE"),
            dev("ip:192.168.1.10", "192.168.1.10").copy(name = "TPRI-DEVICE"),
        )
        val r = Inventory.merge(saved, scan, 100)
        assertEquals(r.devices.map { it.ip }.toString(), 4, r.devices.size)
        assertTrue(r.added.isEmpty())
        val pc = r.devices.first { it.ip == "192.168.1.110" }
        assertTrue(pc.trusted)
        assertEquals("mac:3C:52:82:01:02:03", pc.key)
        assertEquals(1L, pc.firstSeen)
        assertEquals(2L, r.devices.first { it.ip == "192.168.1.11" }.firstSeen)
        assertTrue(Inventory.isRotating("Android_OZPWXOW8"))
        assertFalse(Inventory.isRotating("Android TV"))
        assertEquals("ip:192.168.1.11", Inventory.keyFor(null, null, "Android_OZPWXOW8", null, null, "192.168.1.11"))
    }

    @Test fun baselineScanDoesNotNotify() {
        val stranger = dev("ip:192.168.1.99", "192.168.1.99")
        assertTrue(Inventory.toNotify(listOf(stranger), baselineDone = false).isEmpty())
        assertEquals(1, Inventory.toNotify(listOf(stranger), baselineDone = true).size)
        assertTrue(Inventory.toNotify(listOf(stranger.copy(isSelf = true)), true).isEmpty())
    }

    @Test fun networkMatching() {
        val home = NetworkProfile("udn:a", "192.168.1.1", 24, routerUdn = "uuid:A")
        val cafe = NetworkProfile("gw:x", "192.168.1.1", 24)
        assertEquals(home, NetworkId.match(listOf(home, cafe), "192.168.1.1", 24, "uuid:a"))
        // another router at the same address with its own UDN is a different network
        assertNull(NetworkId.match(listOf(home), "192.168.1.1", 24, "uuid:B"))
        assertEquals(cafe, NetworkId.match(listOf(cafe), "192.168.1.1", 24, null))
    }

    @Test fun profileJsonRoundTrip() {
        val n = NetworkProfile("udn:a", "192.168.1.1", 24, routerUdn = "uuid:A", label = "Σπίτι", watched = true, baselineDone = true,
            devices = listOf(dev("mdns:tv", "192.168.1.5", "tv").copy(label = "TV", userType = DeviceType.TV, openPorts = listOf(8009))))
        val back = NetworkProfile.fromJson(JSONObject(n.toJson().toString()))
        assertEquals(n, back)
    }

    // ---- Security ----

    @Test fun routerFindings() {
        val bad = Security.routerFindings(Security.RouterFacts("192.168.1.1", listOf(23, 80, 7547), true, null, "WEP", listOf("192.168.1.1"), true))
        val ids = bad.map { it.id }
        assertTrue("wifi_wep" in ids && "port_telnet" in ids && "port_tr069" in ids && "upnp_on" in ids && "admin_http_only" in ids)
        assertFalse("router_ok" in ids)
        val good = Security.routerFindings(Security.RouterFacts("192.168.1.1", listOf(53, 443), false, null, "WPA3", listOf("192.168.1.1"), true))
        assertTrue(good.any { it.id == "router_ok" })
        assertTrue(Security.routerFindings(Security.RouterFacts("192.168.1.1", emptyList(), false, null, null, listOf("1.1.1.1"), true))
            .any { it.id == "dns_external" && it.arg == "1.1.1.1" })
    }

    @Test fun interceptionFindings() {
        val saved = Security.Snapshot("uuid:A", listOf(53, 80, 443), "nginx", listOf("192.168.1.1"))
        val same = Security.interceptionFindings(saved, saved, "192.168.1.1", "192.168.1.1", 3, 1)
        assertEquals(listOf("no_interception"), same.map { it.id })
        val evil = Security.interceptionFindings(saved, saved.copy(routerUdn = "uuid:B", dnsServers = listOf("192.168.1.66")),
            "192.168.1.1", "192.168.1.66", 3, 2)
        val ids = evil.map { it.id }
        assertTrue("hop_not_gateway" in ids && "router_id_changed" in ids && "dns_changed" in ids && "two_gateways" in ids)
        assertEquals("first_check", Security.interceptionFindings(null, saved, "192.168.1.1", null, null, 1).first().id)
    }

    @Test fun csvIsSafe() {
        val csv = Csv.devices("Home", listOf(dev("k", "192.168.1.5").copy(label = "=HYPERLINK(\"x\")", vendor = "A, B"))) { "" }
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"x\"\")\""))
        assertTrue(csv.contains("\"A, B\""))
    }

    @Test fun classify() {
        assertEquals(DeviceType.PRINTER, Classifier.type(listOf("HP LaserJet"), emptyList(), listOf(9100)))
        assertEquals(DeviceType.PHONE, Classifier.type(listOf("Maria's iPhone"), emptyList(), emptyList()))
        assertEquals(DeviceType.COMPUTER, Classifier.type(listOf("DESKTOP-ABC"), emptyList(), listOf(445)))
        assertEquals(DeviceType.ROUTER, Classifier.type(listOf("x"), emptyList(), emptyList(), isGateway = true))
        assertEquals(DeviceType.UNKNOWN, Classifier.type(listOf(null), emptyList(), emptyList()))
    }

    @Test fun versions() {
        assertTrue(Updater.isNewer("1.0.1", "1.0.0"))
        assertTrue(Updater.isNewer("v1.10.0", "1.9.9"))
        assertFalse(Updater.isNewer("1.0.0", "1.0.0"))
    }
}

package com.polemarxos.wifiwatch

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.DeviceType
import com.polemarxos.wifiwatch.core.NetworkProfile
import com.polemarxos.wifiwatch.core.Security
import com.polemarxos.wifiwatch.data.Settings
import com.polemarxos.wifiwatch.data.ThemeMode
import com.polemarxos.wifiwatch.data.Usage
import com.polemarxos.wifiwatch.net.Scans
import com.polemarxos.wifiwatch.ui.Status
import com.polemarxos.wifiwatch.ui.WatchTheme
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.Calendar
import java.util.Locale

/** Shared demo data and a helper that renders any screen to a PNG. */
object Demo {
    val now: Long = Calendar.getInstance().apply { set(2026, 11, 20, 19, 30, 0) }.timeInMillis
    private const val H = 60 * 60_000L
    private const val D = 24 * H

    private fun d(key: String, ip: String, type: DeviceType, name: String? = null, vendor: String? = null, model: String? = null,
                  trusted: Boolean = false, online: Boolean = true, first: Long = now - 30 * D, label: String? = null,
                  self: Boolean = false, gw: Boolean = false, ports: List<Int> = emptyList(), mac: String? = null, host: String? = null) =
        Device(key, ip, name = name, hostname = host, vendor = vendor, model = model, mac = mac, type = type, openPorts = ports,
            firstSeen = first, lastSeen = if (online) now else now - 2 * D, label = label, trusted = trusted, isSelf = self,
            isGateway = gw, online = online, pingMs = if (online) 4 else null)

    val home = NetworkProfile(
        id = "udn:home", gatewayIp = "192.168.1.1", prefix = 24, routerUdn = "uuid:home", routerName = "FRITZ!Box 7590",
        label = "Home", watched = true, baselineDone = true, firstSeen = now - 30 * D, lastSeen = now,
        devices = listOf(
            d("gw", "192.168.1.1", DeviceType.ROUTER, name = "FRITZ!Box 7590", vendor = "AVM", gw = true, trusted = true, ports = listOf(53, 80, 443)),
            d("self", "192.168.1.23", DeviceType.PHONE, model = "Xiaomi 17 Ultra", self = true),
            d("mdns:maria-iphone", "192.168.1.24", DeviceType.PHONE, name = "Maria's iPhone", vendor = "Apple", trusted = true, host = "maria-iphone"),
            d("mac:3C:52:82:01:02:03", "192.168.1.30", DeviceType.COMPUTER, name = "DESKTOP-NIKOS", vendor = "HP", trusted = true,
                mac = "3C:52:82:01:02:03", ports = listOf(135, 139, 445, 3389)),
            d("upnp:tv", "192.168.1.31", DeviceType.TV, name = "Living Room TV", model = "Chromecast", vendor = "Google", trusted = true),
            d("mdns:printer", "192.168.1.40", DeviceType.PRINTER, name = "HP LaserJet M110", vendor = "HP", trusted = true),
            d("mdns:nas", "192.168.1.50", DeviceType.NAS, name = "DiskStation", vendor = "Synology", trusted = true),
            d("ip:192.168.1.61", "192.168.1.61", DeviceType.IOT, name = "Shelly Plug", vendor = "Espressif", trusted = true),
            d("mdns:ps5", "192.168.1.70", DeviceType.CONSOLE, name = "PS5", vendor = "Sony", trusted = true, online = false),
            d("ip:192.168.1.87", "192.168.1.87", DeviceType.UNKNOWN, first = now - 2 * H),
            d("mdns:galaxy-a54", "192.168.1.88", DeviceType.PHONE, name = "Galaxy-A54", vendor = "Samsung", first = now - 40 * 60_000L),
        ),
    )
    val office = NetworkProfile(id = "gw:office", gatewayIp = "10.0.0.1", prefix = 24, label = "Office", firstSeen = now - 9 * D,
        lastSeen = now - 3 * D, devices = home.devices.take(4))

    val networks = listOf(home, office)
    val settings = Settings(notify = true, intervalMin = 30, quiet = true)
    val usage = Usage(day = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date()), scansToday = 21,
        msToday = 260_000, scansTotal = 300, msTotal = 3_700_000, measuredScans = 120, microAhTotal = 120 * 900, capacityMicroAh = 5_300_000)
    val status = Status(onWifi = true, ip = "192.168.1.23", gateway = "192.168.1.1", currentNetworkId = "udn:home",
        notificationsAllowed = true, watchRunning = true, xiaomi = true, version = "1.0.0")
    val offline = Status(version = "1.0.0", xiaomi = true)

    val router = Scans.Check(
        listOf(
            Security.Finding("wifi_wpa2", Security.Level.OK),
            Security.Finding("upnp_on", Security.Level.WARN),
            Security.Finding("admin_http_only", Security.Level.INFO),
            Security.Finding("dns_on_router", Security.Level.OK),
        ), false,
    )
    val intercept = Scans.Check(listOf(Security.Finding("no_interception", Security.Level.OK)), false)
    val interceptBad = Scans.Check(
        listOf(Security.Finding("hop_not_gateway", Security.Level.DANGER, "192.168.1.87"),
            Security.Finding("dns_changed", Security.Level.WARN, "192.168.1.87")), true,
    )
}

class Shooter(private val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>) {
    private val content = mutableStateOf<(@Composable () -> Unit)?>(null)
    private var started = false
    var outDir: File = File(System.getProperty("outDir") ?: ".", "app/build/layout").apply { mkdirs() }
    var enabled = System.getProperty("screenshots") == "true"

    fun show(lang: String, dark: Boolean, fontScale: Float, body: @Composable () -> Unit) {
        content.value = {
            val base = LocalContext.current
            val cfg = Configuration(LocalConfiguration.current).apply {
                setLocale(Locale.forLanguageTag(lang))
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            }
            val ctx: Context = base.createConfigurationContext(cfg)
            val dens = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides ctx,
                LocalConfiguration provides cfg,
                LocalDensity provides Density(dens.density, fontScale),
            ) {
                WatchTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamic = false) { body() }
            }
        }
        if (!started) {
            started = true
            rule.setContent { content.value?.invoke() }
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    fun save(name: String) {
        if (!enabled) return
        draw(name, rule.activity.window.decorView)
    }

    fun saveDialog(name: String) {
        val dialog = ShadowDialog.getLatestDialog() ?: error("no dialog for $name")
        if (enabled) draw(name, dialog.window!!.decorView)
        dialog.dismiss()
        rule.waitForIdle()
    }

    private fun draw(name: String, view: View) {
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.GRAY)
        view.draw(Canvas(bmp))
        File(outDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

package com.polemarxos.wifiwatch.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TabletAndroid
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.polemarxos.wifiwatch.R
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.DeviceType
import com.polemarxos.wifiwatch.core.Security
import com.polemarxos.wifiwatch.data.Settings
import com.polemarxos.wifiwatch.net.Scans
import com.polemarxos.wifiwatch.net.Tools

enum class Tab { DEVICES, MAP, SECURITY, SETTINGS }

/** What the screens need to know about the phone right now. */
data class Status(
    val onWifi: Boolean = false,
    val ip: String? = null,
    val gateway: String? = null,
    /** Saved network we are on (matched by router), if scanned before. */
    val currentNetworkId: String? = null,
    val notificationsAllowed: Boolean = false,
    val watchRunning: Boolean = false,
    val xiaomi: Boolean = false,
    val language: String = "",
    val version: String = "",
    /** The last scan was blocked by a VPN that does not let apps reach the Wi-Fi directly. */
    val vpnBlocked: Boolean = false,
    /** Aspida is installed (it has a per-app "skip" switch). */
    val aspida: Boolean = false,
)

object ScanUi {
    var scanning by mutableStateOf(false)
    var progress by mutableStateOf(0f)
}

sealed interface ToolRun {
    data class Ports(val total: Int, val progress: Float, val open: List<Int>?) : ToolRun
    data class Ping(val result: Tools.PingResult?) : ToolRun
    data class Trace(val hops: List<Tools.Hop>, val done: Boolean) : ToolRun
    data class Wol(val sent: Boolean) : ToolRun
}

/** Result of the last tool run in the device dialog, for the device with [key]. */
object ToolUi {
    var key by mutableStateOf<String?>(null)
    var run by mutableStateOf<ToolRun?>(null)
}

data class CheckUi(val running: Boolean = false, val progress: Float = 0f, val result: Scans.Check? = null, val accepted: Boolean = false)

object SecurityUi {
    var router by mutableStateOf(CheckUi())
    var intercept by mutableStateOf(CheckUi())
}

interface Actions {
    fun scan() {}
    fun selectNetwork(id: String) {}
    fun setWatched(networkId: String, on: Boolean) {}
    fun dismissWatchPrompt(networkId: String) {}
    fun renameNetwork(networkId: String, name: String) {}
    fun forgetNetwork(networkId: String) {}
    fun updateDevice(networkId: String, key: String, change: (Device) -> Device) {}
    fun forgetDevice(networkId: String, key: String) {}
    fun portScan(device: Device) {}
    fun ping(device: Device) {}
    fun traceroute(device: Device) {}
    fun wake(device: Device, mac: String) {}
    fun routerCheck() {}
    fun interceptionCheck() {}
    fun acceptChanges() {}
    fun exportCsv(networkId: String) {}
    fun exportPdf(networkId: String) {}
    fun updateSettings(change: (Settings) -> Settings) {}
    fun askNotifications() {}
    fun openAutostart() {}
    fun openBatterySettings() {}
    fun setLanguage(tag: String) {}
    fun checkUpdate() {}
    fun openGitHub() {}
    fun openWebsite() {}
    fun openVpnApp() {}
    fun shareLog() {}
    fun clearLog() {}

    object None : Actions
}

fun DeviceType.icon(): ImageVector = when (this) {
    DeviceType.ROUTER -> Icons.Outlined.Router
    DeviceType.PHONE -> Icons.Outlined.Smartphone
    DeviceType.COMPUTER -> Icons.Outlined.Computer
    DeviceType.TV -> Icons.Outlined.Tv
    DeviceType.SPEAKER -> Icons.Outlined.Speaker
    DeviceType.PRINTER -> Icons.Outlined.Print
    DeviceType.CAMERA -> Icons.Outlined.Videocam
    DeviceType.CONSOLE -> Icons.Outlined.SportsEsports
    DeviceType.TABLET -> Icons.Outlined.TabletAndroid
    DeviceType.WATCH -> Icons.Outlined.Watch
    DeviceType.NAS -> Icons.Outlined.Storage
    DeviceType.IOT -> Icons.Outlined.Lightbulb
    DeviceType.UNKNOWN -> Icons.Outlined.DevicesOther
}

fun DeviceType.label(): Int = when (this) {
    DeviceType.ROUTER -> R.string.type_router
    DeviceType.PHONE -> R.string.type_phone
    DeviceType.COMPUTER -> R.string.type_computer
    DeviceType.TV -> R.string.type_tv
    DeviceType.SPEAKER -> R.string.type_speaker
    DeviceType.PRINTER -> R.string.type_printer
    DeviceType.CAMERA -> R.string.type_camera
    DeviceType.CONSOLE -> R.string.type_console
    DeviceType.TABLET -> R.string.type_tablet
    DeviceType.WATCH -> R.string.type_watch
    DeviceType.NAS -> R.string.type_nas
    DeviceType.IOT -> R.string.type_iot
    DeviceType.UNKNOWN -> R.string.type_unknown
}

/** Title and description strings for a security finding. */
fun Security.Finding.texts(): Pair<Int, Int> = when (id) {
    "router_silent" -> R.string.f_router_silent_t to R.string.f_router_silent_d
    "wifi_open" -> R.string.f_wifi_open_t to R.string.f_wifi_open_d
    "wifi_wep" -> R.string.f_wifi_wep_t to R.string.f_wifi_wep_d
    "wifi_wpa1" -> R.string.f_wifi_wpa1_t to R.string.f_wifi_wpa1_d
    "wifi_wpa2" -> R.string.f_wifi_wpa2_t to R.string.f_wifi_wpa2_d
    "wifi_wpa3" -> R.string.f_wifi_wpa3_t to R.string.f_wifi_wpa3_d
    "wifi_other" -> R.string.f_wifi_other_t to R.string.f_wifi_other_d
    "port_ftp" -> R.string.f_port_ftp_t to R.string.f_port_ftp_d
    "port_telnet" -> R.string.f_port_telnet_t to R.string.f_port_telnet_d
    "port_tr069" -> R.string.f_port_tr069_t to R.string.f_port_tr069_d
    "port_adb" -> R.string.f_port_adb_t to R.string.f_port_adb_d
    "port_smb" -> R.string.f_port_smb_t to R.string.f_port_smb_d
    "port_rdp" -> R.string.f_port_rdp_t to R.string.f_port_rdp_d
    "port_vnc" -> R.string.f_port_vnc_t to R.string.f_port_vnc_d
    "upnp_on" -> R.string.f_upnp_on_t to R.string.f_upnp_on_d
    "admin_http_only" -> R.string.f_admin_http_only_t to R.string.f_admin_http_only_d
    "dns_on_router" -> R.string.f_dns_on_router_t to R.string.f_dns_on_router_d
    "dns_external" -> R.string.f_dns_external_t to R.string.f_dns_external_d
    "hop_not_gateway" -> R.string.f_hop_not_gateway_t to R.string.f_hop_not_gateway_d
    "router_id_changed" -> R.string.f_router_id_changed_t to R.string.f_router_id_changed_d
    "router_ports_changed" -> R.string.f_router_ports_changed_t to R.string.f_router_ports_changed_d
    "router_server_changed" -> R.string.f_router_server_changed_t to R.string.f_router_server_changed_d
    "dns_changed" -> R.string.f_dns_changed_t to R.string.f_dns_changed_d
    "first_check" -> R.string.f_first_check_t to R.string.f_first_check_d
    "two_gateways" -> R.string.f_two_gateways_t to R.string.f_two_gateways_d
    "gateway_slow" -> R.string.f_gateway_slow_t to R.string.f_gateway_slow_d
    "no_interception" -> R.string.f_no_interception_t to R.string.f_no_interception_d
    else -> R.string.f_router_ok_t to R.string.f_router_ok_d
}

const val NEW_FOR_MS = 24 * 60 * 60 * 1000L

fun Device.isNew(now: Long) = !trusted && !isSelf && !isGateway && firstSeen > 0 && now - firstSeen < NEW_FOR_MS

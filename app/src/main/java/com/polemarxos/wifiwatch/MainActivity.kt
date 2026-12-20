package com.polemarxos.wifiwatch

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.Ports
import com.polemarxos.wifiwatch.data.DebugLog
import com.polemarxos.wifiwatch.data.Prefs
import com.polemarxos.wifiwatch.data.Store
import com.polemarxos.wifiwatch.export.Report
import com.polemarxos.wifiwatch.net.Lan
import com.polemarxos.wifiwatch.net.Scans
import com.polemarxos.wifiwatch.net.Tools
import com.polemarxos.wifiwatch.ui.Actions
import com.polemarxos.wifiwatch.ui.AppScreen
import com.polemarxos.wifiwatch.ui.CheckUi
import com.polemarxos.wifiwatch.ui.ScanUi
import com.polemarxos.wifiwatch.ui.SecurityUi
import com.polemarxos.wifiwatch.ui.Status
import com.polemarxos.wifiwatch.ui.Tab
import com.polemarxos.wifiwatch.ui.ToolRun
import com.polemarxos.wifiwatch.ui.ToolUi
import com.polemarxos.wifiwatch.ui.UpdateState
import com.polemarxos.wifiwatch.ui.UpdateUi
import com.polemarxos.wifiwatch.ui.WatchTheme
import com.polemarxos.wifiwatch.ui.label
import com.polemarxos.wifiwatch.update.Updater
import com.polemarxos.wifiwatch.work.Watch
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : AppCompatActivity(), Actions {

    private var status by mutableStateOf(Status())
    private var tab by mutableStateOf(Tab.DEVICES)
    private var selectedId by mutableStateOf<String?>(null)
    private var hidden by mutableStateOf(setOf<String>())
    private val snackbar = SnackbarHostState()
    private var toolJob: Job? = null
    private var autoScanned = false
    private var vpnBlocked = false

    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh()
        Watch.apply(this)
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = runOnUiThread { refresh() }
        override fun onLost(network: Network) = runOnUiThread { refresh() }
        override fun onLinkPropertiesChanged(network: Network, lp: android.net.LinkProperties) = runOnUiThread { refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        hidden = getSharedPreferences("ui", MODE_PRIVATE).getStringSet("hiddenPrompts", emptySet()) ?: emptySet()
        UpdateUi.onDownload = { downloadUpdate(it) }
        setContent {
            val settings by Prefs.settings.collectAsState()
            val usage by Prefs.usage.collectAsState()
            val networks by Store.networks.collectAsState()
            WatchTheme(settings.theme, settings.dynamicColor) {
                AppScreen(tab, { tab = it }, networks, selectedId, settings, usage, status, this, snackbar, hiddenPrompts = hidden)
            }
        }
        handle(intent)
        if (savedInstanceState == null) autoCheckUpdate()
        runCatching { getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(netCallback) }
    }

    override fun onDestroy() {
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(netCallback) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        Watch.apply(this)
        if (!autoScanned && status.onWifi) {
            autoScanned = true
            scan()
        }
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == ACTION_SHOW_NEW) {
            intent.action = null
            tab = Tab.DEVICES
            selectedId = null
        }
    }

    private fun refresh() {
        val link = Lan.current(this)
        val current = if (link != null) Scans.currentProfile(this) else null
        status = Status(
            onWifi = link != null,
            ip = link?.ip,
            gateway = link?.gateway,
            currentNetworkId = current?.id,
            notificationsAllowed = Notifier.allowed(this),
            watchRunning = Watch.isOn(this),
            xiaomi = Build.MANUFACTURER.equals("Xiaomi", true) || Build.BRAND.lowercase().let { it == "redmi" || it == "poco" || it == "xiaomi" },
            language = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore('-'),
            version = BuildConfig.VERSION_NAME,
            vpnBlocked = vpnBlocked && link?.vpnActive == true,
            aspida = runCatching { packageManager.getPackageInfo(ASPIDA, 0) }.isSuccess,
        )
    }

    private fun autoCheckUpdate() {
        if (!Prefs.current().autoUpdate) return
        val now = System.currentTimeMillis()
        if (!Updater.autoCheckDue(Prefs.lastUpdateCheck(), now)) return
        lifecycleScope.launch {
            val release = try {
                Updater.check().also { Prefs.setLastUpdateCheck(now) }
            } catch (e: Exception) {
                null
            }
            if (release != null && UpdateUi.state == null) UpdateUi.state = UpdateState.Available(release)
        }
    }

    // ---- Actions ----

    override fun scan() {
        if (ScanUi.scanning) return
        ScanUi.scanning = true
        ScanUi.progress = 0f
        lifecycleScope.launch {
            try {
                val out = Scans.scan(this@MainActivity, light = false) { ScanUi.progress = it }
                vpnBlocked = out?.vpnBlocked == true
                refresh()
                if (out != null) {
                    selectedId = out.network.id
                    val fresh = out.added.count { !it.isSelf && !it.isGateway }
                    if (fresh > 0 && out.network.devices.size > out.added.size) {
                        snackbar.showSnackbar(getString(R.string.scan_found_new, fresh))
                    }
                }
            } catch (e: Exception) {
                snackbar.showSnackbar(getString(R.string.scan_failed, e.message ?: e.javaClass.simpleName))
            } finally {
                ScanUi.scanning = false
            }
        }
    }

    override fun selectNetwork(id: String) {
        selectedId = id
    }

    override fun setWatched(networkId: String, on: Boolean) {
        Store.update(networkId) { it.copy(watched = on, baselineDone = on && it.devices.isNotEmpty()) }
        DebugLog.log("watch ${if (on) "on" else "off"} for ${Store.get(networkId)?.shownName}")
        if (on && !Prefs.current().notify) {
            // Watching means notifications; ask for the permission and switch them on.
            if (!Notifier.allowed(this)) askNotifications()
            Prefs.update { it.copy(notify = true) }
        }
        Watch.apply(this)
        refresh()
    }

    override fun dismissWatchPrompt(networkId: String) {
        hidden = hidden + networkId
        getSharedPreferences("ui", MODE_PRIVATE).edit().putStringSet("hiddenPrompts", hidden).apply()
    }

    override fun renameNetwork(networkId: String, name: String) =
        Store.update(networkId) { it.copy(label = name.trim().ifBlank { null }) }

    override fun forgetNetwork(networkId: String) {
        Store.remove(networkId)
        if (selectedId == networkId) selectedId = null
        Watch.apply(this)
        refresh()
    }

    override fun updateDevice(networkId: String, key: String, change: (Device) -> Device) = Store.updateDevice(networkId, key, change)

    override fun forgetDevice(networkId: String, key: String) = Store.removeDevice(networkId, key)

    private fun tool(d: Device, block: suspend () -> Unit) {
        toolJob?.cancel()
        ToolUi.key = d.key
        toolJob = lifecycleScope.launch {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.error("tool on ${d.ip}", e)
            }
        }
    }

    override fun portScan(device: Device) = tool(device) {
        val total = Ports.ALL.size
        ToolUi.run = ToolRun.Ports(total, 0f, null)
        val link = Lan.current(this)
        val open = Tools.openPorts(link?.network, device.ip) { ToolUi.run = ToolRun.Ports(total, it, null) }
        ToolUi.run = ToolRun.Ports(total, 1f, open)
        Store.networks.value.firstOrNull { n -> n.devices.any { it.key == device.key } }?.let { n ->
            Store.updateDevice(n.id, device.key) { it.copy(openPorts = open) }
        }
    }

    override fun ping(device: Device) = tool(device) {
        ToolUi.run = ToolRun.Ping(null)
        ToolUi.run = ToolRun.Ping(Tools.ping(device.ip, iface = Lan.current(this)?.iface))
    }

    override fun traceroute(device: Device) = tool(device) {
        val hops = ArrayList<Tools.Hop>()
        ToolUi.run = ToolRun.Trace(emptyList(), false)
        Tools.traceroute(device.ip, iface = Lan.current(this)?.iface) { h -> hops += h; ToolUi.run = ToolRun.Trace(hops.toList(), false) }
        ToolUi.run = ToolRun.Trace(hops.toList(), true)
    }

    override fun wake(device: Device, mac: String) = tool(device) {
        val link = Lan.current(this)
        val ok = Tools.wakeOnLan(link?.network, mac, device.ip, link?.prefix ?: 24)
        ToolUi.run = ToolRun.Wol(ok)
        if (ok && device.mac == null) {
            Store.networks.value.firstOrNull { n -> n.devices.any { it.key == device.key } }?.let { n ->
                Store.updateDevice(n.id, device.key) { it.copy(mac = mac) }
            }
        }
    }

    override fun routerCheck() {
        if (SecurityUi.router.running) return
        SecurityUi.router = CheckUi(running = true)
        lifecycleScope.launch {
            val r = runCatching { Scans.routerCheck(this@MainActivity) { SecurityUi.router = SecurityUi.router.copy(progress = it) } }
                .onFailure { DebugLog.error("router check", it) }.getOrNull()
            SecurityUi.router = CheckUi(result = r)
        }
    }

    override fun interceptionCheck() {
        if (SecurityUi.intercept.running) return
        SecurityUi.intercept = CheckUi(running = true)
        lifecycleScope.launch {
            val r = runCatching { Scans.interceptionCheck(this@MainActivity) { SecurityUi.intercept = SecurityUi.intercept.copy(progress = it) } }
                .onFailure { DebugLog.error("interception check", it) }.getOrNull()
            SecurityUi.intercept = CheckUi(result = r)
            refresh()
        }
    }

    override fun acceptChanges() {
        val r = SecurityUi.intercept.result ?: return
        val id = r.networkId ?: return
        val snap = r.snapshot ?: return
        Scans.acceptSnapshot(id, snap)
        SecurityUi.intercept = SecurityUi.intercept.copy(accepted = true)
    }

    override fun exportCsv(networkId: String) {
        val n = Store.get(networkId) ?: return
        share(Report.csv(this, n), "text/csv")
    }

    override fun exportPdf(networkId: String) {
        val n = Store.get(networkId) ?: return
        share(Report.pdf(this, n) { getString(it.label()) }, "application/pdf")
    }

    override fun shareLog() {
        val f = File(cacheDir, "export").apply { mkdirs() }.let { File(it, "WifiWatch-log.txt") }
        f.writeText("WifiWatch ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}\n\n" + DebugLog.text())
        share(f, "text/plain")
    }

    override fun clearLog() = DebugLog.clear()

    private fun share(f: File, mime: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        openSafely(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                null,
            )
        )
    }

    override fun updateSettings(change: (com.polemarxos.wifiwatch.data.Settings) -> com.polemarxos.wifiwatch.data.Settings) {
        Prefs.update(change)
        // Any change to the switch or the interval re-checks the background work right away:
        // switching notifications off cancels it at once.
        Watch.apply(this)
        refresh()
    }

    override fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !Notifier.allowed(this) &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openSafely(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    override fun openAutostart() {
        val xiaomi = Intent().setComponent(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        )
        if (!openSafely(xiaomi)) openSafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    override fun openBatterySettings() {
        val miui = Intent("miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY")
            .putExtra("package_name", packageName).putExtra("package_label", getString(R.string.app_name))
        if (!openSafely(miui)) openSafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    override fun setLanguage(tag: String) {
        AppCompatDelegate.setApplicationLocales(
            if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
        )
    }

    override fun checkUpdate() {
        UpdateUi.state = UpdateState.Checking
        lifecycleScope.launch {
            UpdateUi.state = try {
                Updater.check()?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate
            } catch (e: Exception) {
                UpdateState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun downloadUpdate(release: Updater.Release) {
        if (!Updater.canInstall(this)) {
            openSafely(Updater.allowInstallIntent(this))
            return
        }
        UpdateUi.state = UpdateState.Downloading(0f)
        lifecycleScope.launch {
            try {
                val apk = Updater.download(this@MainActivity, release) { UpdateUi.state = UpdateState.Downloading(it) }
                UpdateUi.state = null
                Updater.install(this@MainActivity, apk)
            } catch (e: Exception) {
                DebugLog.error("update download", e)
                UpdateUi.state = UpdateState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    override fun openGitHub() {
        openSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${Updater.REPO}")))
    }

    override fun openVpnApp() {
        val aspida = packageManager.getLaunchIntentForPackage(ASPIDA)
        if (aspida == null || !openSafely(aspida)) openSafely(Intent(Settings.ACTION_VPN_SETTINGS))
    }

    override fun openWebsite() {
        openSafely(Intent(Intent.ACTION_VIEW, Uri.parse(WEBSITE)))
    }

    private fun openSafely(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }

    companion object {
        const val ACTION_SHOW_NEW = "com.polemarxos.wifiwatch.SHOW_NEW"
        const val WEBSITE = "https://polemarxos.github.io"
        const val ASPIDA = "com.polemarxos.aspida"
    }
}

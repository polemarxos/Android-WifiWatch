package com.polemarxos.wifiwatch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.polemarxos.wifiwatch.R
import com.polemarxos.wifiwatch.core.Background
import com.polemarxos.wifiwatch.core.NetworkProfile
import com.polemarxos.wifiwatch.data.DebugLog
import com.polemarxos.wifiwatch.data.Settings
import com.polemarxos.wifiwatch.data.ThemeMode
import com.polemarxos.wifiwatch.data.Usage
import java.util.Locale

@Composable
fun SettingsScreen(
    networks: List<NetworkProfile>,
    selected: NetworkProfile?,
    settings: Settings,
    usage: Usage,
    status: Status,
    actions: Actions,
    now: Long,
) {
    var showLog by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        NotificationsCard(networks, settings, usage, status, actions)
        NetworksCard(networks, status, actions)
        SectionCard(stringResource(R.string.sec_export)) {
            Text(stringResource(if (selected == null) R.string.export_none else R.string.export_text), style = MaterialTheme.typography.bodyMedium)
            if (selected != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { actions.exportCsv(selected.id) }) { Text(stringResource(R.string.export_csv)) }
                    OutlinedButton(onClick = { actions.exportPdf(selected.id) }) { Text(stringResource(R.string.export_pdf)) }
                }
            }
        }
        AppearanceCard(settings, status, actions)
        SectionCard(stringResource(R.string.sec_about)) {
            Text(stringResource(R.string.app_name) + " · " + stringResource(R.string.version, status.version), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SwitchRow(stringResource(R.string.auto_update), null, settings.autoUpdate) { on -> actions.updateSettings { it.copy(autoUpdate = on) } }
            OutlinedButton(onClick = actions::checkUpdate, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.check_updates)) }
            OutlinedButton(onClick = actions::openWebsite, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.website)) }
            OutlinedButton(onClick = actions::openGitHub, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.github)) }
            OutlinedButton(onClick = { showLog = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.error_log)) }
        }
    }
    if (showLog) LogDialog(actions) { showLog = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotificationsCard(networks: List<NetworkProfile>, s: Settings, usage: Usage, status: Status, actions: Actions) {
    SectionCard(stringResource(R.string.sec_notifications)) {
        SwitchRow(
            stringResource(R.string.notify_switch),
            stringResource(if (s.notify) R.string.notify_on_text else R.string.notify_off_text),
            s.notify,
        ) { on ->
            if (on && !status.notificationsAllowed) actions.askNotifications()
            actions.updateSettings { it.copy(notify = on) }
        }
        if (s.notify && !status.notificationsAllowed) {
            Text(stringResource(R.string.notify_blocked), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Button(onClick = actions::askNotifications) { Text(stringResource(R.string.allow)) }
        }
        if (s.notify) {
            if (networks.none { it.watched }) {
                Text(stringResource(R.string.no_watched), style = MaterialTheme.typography.bodySmall, color = Warn)
            }
            Text(stringResource(R.string.interval), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Background.INTERVALS.forEach { m ->
                    FilterChip(s.intervalMin == m, { actions.updateSettings { it.copy(intervalMin = m) } }, {
                        Text(if (m < 60) stringResource(R.string.minutes, m) else stringResource(R.string.hours, m / 60))
                    })
                }
            }
            SwitchRow(stringResource(R.string.quiet), stringResource(R.string.quiet_text, hhmm(s.quietFrom), hhmm(s.quietTo)), s.quiet) { on ->
                actions.updateSettings { it.copy(quiet = on) }
            }
            if (s.quiet) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    HourPicker(stringResource(R.string.from), s.quietFrom) { v -> actions.updateSettings { it.copy(quietFrom = v) } }
                    HourPicker(stringResource(R.string.to), s.quietTo) { v -> actions.updateSettings { it.copy(quietTo = v) } }
                }
            }
        }
        HorizontalDivider()
        BatteryBlock(s, usage, status)
        if (s.notify && status.xiaomi) {
            HorizontalDivider()
            Text(stringResource(R.string.xiaomi_title), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.xiaomi_text), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = actions::openAutostart) { Text(stringResource(R.string.autostart)) }
                OutlinedButton(onClick = actions::openBatterySettings) { Text(stringResource(R.string.battery_settings)) }
            }
        }
    }
}

@Composable
private fun BatteryBlock(s: Settings, usage: Usage, status: Status) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.BatteryChargingFull, null, tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.battery_title), style = MaterialTheme.typography.labelLarge)
    }
    if (!status.watchRunning) {
        Text(stringResource(R.string.battery_none), style = MaterialTheme.typography.bodyMedium)
        return
    }
    val avg = if (usage.scansTotal > 0) usage.avgMs else 15_000L
    val pct = Background.estimatePercentPerDay(s.intervalMin, avg, usage.microAhPerScan, usage.capacityMicroAh.takeIf { it > 0 })
    val pctText = if (pct < 0.1) "< 0.1" else String.format(Locale.getDefault(), "%.1f", pct)
    Text(
        stringResource(if (usage.microAhPerScan != null) R.string.battery_estimate_measured else R.string.battery_estimate, pctText),
        style = MaterialTheme.typography.bodyMedium,
    )
    val today = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
    val scansToday = if (usage.day == today) usage.scansToday else 0
    val msToday = if (usage.day == today) usage.msToday else 0
    Text(stringResource(R.string.battery_today, scansToday, String.format(Locale.getDefault(), "%.0f", msToday / 1000.0)),
        style = MaterialTheme.typography.bodySmall)
    if (usage.scansTotal > 0) {
        Text(stringResource(R.string.battery_avg, String.format(Locale.getDefault(), "%.1f", usage.avgMs / 1000.0)), style = MaterialTheme.typography.bodySmall)
    }
    Text(stringResource(R.string.battery_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun hhmm(m: Int) = String.format(Locale.US, "%02d:%02d", m / 60, m % 60)

@Composable
private fun HourPicker(label: String, value: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text("$label ${hhmm(value)}") }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 320.dp)) {
            (0 until 24).forEach { h ->
                DropdownMenuItem(text = { Text(hhmm(h * 60)) }, onClick = { open = false; onPick(h * 60) })
            }
        }
    }
}

@Composable
private fun NetworksCard(networks: List<NetworkProfile>, status: Status, actions: Actions) {
    var rename by remember { mutableStateOf<NetworkProfile?>(null) }
    var forget by remember { mutableStateOf<NetworkProfile?>(null) }
    SectionCard(stringResource(R.string.sec_networks)) {
        if (networks.isEmpty()) Text(stringResource(R.string.networks_none), style = MaterialTheme.typography.bodyMedium)
        networks.sortedByDescending { it.lastSeen }.forEachIndexed { i, n ->
            if (i > 0) HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(n.shownName + if (n.id == status.currentNetworkId) " (${stringResource(R.string.current)})" else "",
                        style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.network_devices, n.devices.size, dateTime(n.lastSeen)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Switch(n.watched, { actions.setWatched(n.id, it) })
                    Text(stringResource(R.string.watch), style = MaterialTheme.typography.labelSmall)
                }
            }
            Row {
                TextButton(onClick = { rename = n }) { Text(stringResource(R.string.rename)) }
                TextButton(onClick = { forget = n }) { Text(stringResource(R.string.forget), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    rename?.let { n ->
        var text by remember(n.id) { mutableStateOf(n.label ?: n.shownName) }
        AlertDialog(
            onDismissRequest = { rename = null },
            title = { Text(stringResource(R.string.rename)) },
            text = { OutlinedTextField(text, { text = it.take(40) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { actions.renameNetwork(n.id, text); rename = null }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { rename = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    forget?.let { n ->
        AlertDialog(
            onDismissRequest = { forget = null },
            text = { Text(stringResource(R.string.forget_network_q, n.shownName)) },
            confirmButton = { TextButton(onClick = { actions.forgetNetwork(n.id); forget = null }) { Text(stringResource(R.string.forget), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { forget = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceCard(s: Settings, status: Status, actions: Actions) {
    SectionCard(stringResource(R.string.sec_appearance)) {
        Text(stringResource(R.string.theme), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.DARK to R.string.theme_dark)
                .forEach { (m, l) -> FilterChip(s.theme == m, { actions.updateSettings { it.copy(theme = m) } }, { Text(stringResource(l)) }) }
        }
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            SwitchRow(stringResource(R.string.dynamic_color), null, s.dynamicColor) { on -> actions.updateSettings { it.copy(dynamicColor = on) } }
        }
        Text(stringResource(R.string.language), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("" to stringResource(R.string.lang_system), "el" to "Ελληνικά", "en" to "English").forEach { (tag, l) ->
                FilterChip(status.language == tag, { actions.setLanguage(tag) }, { Text(l) })
            }
        }
    }
}

@Composable
fun SwitchRow(title: String, text: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun LogDialog(actions: Actions, onClose: () -> Unit) {
    var text by remember { mutableStateOf(DebugLog.text()) }
    val clip = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.error_log)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                SelectionContainer {
                    Text(text.ifBlank { stringResource(R.string.error_log_empty) },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        dismissButton = {
            Row {
                TextButton(onClick = { clip.setText(AnnotatedString(text)) }) { Text(stringResource(R.string.copy)) }
                TextButton(onClick = actions::shareLog) { Text(stringResource(R.string.share)) }
                TextButton(onClick = { actions.clearLog(); text = "" }) { Text(stringResource(R.string.clear)) }
            }
        },
    )
}

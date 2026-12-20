package com.polemarxos.wifiwatch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.polemarxos.wifiwatch.R
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.NetworkProfile

private enum class Filter { ALL, UNKNOWN, ONLINE }

@Composable
fun DevicesScreen(
    networks: List<NetworkProfile>,
    selected: NetworkProfile?,
    status: Status,
    actions: Actions,
    now: Long,
    hiddenPrompts: Set<String>,
    openDevice: String? = null,
) {
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var open by remember { mutableStateOf<String?>(openDevice) }
    LaunchedEffect(openDevice) { if (openDevice != null) open = openDevice }
    val isCurrent = selected != null && selected.id == status.currentNetworkId
    val devices = selected?.devices.orEmpty().filter {
        when (filter) {
            Filter.ALL -> true
            Filter.UNKNOWN -> !it.trusted && !it.isSelf && !it.isGateway
            Filter.ONLINE -> it.online
        }
    }.sortedWith(compareByDescending<Device> { it.isGateway }.thenByDescending { it.isSelf }.thenByDescending { it.online })

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Header(networks, selected, status, actions, isCurrent)
        }
        if (status.vpnBlocked && status.onWifi) {
            item {
                SectionCard(stringResource(R.string.vpn_blocks_title)) {
                    Text(stringResource(if (status.aspida) R.string.vpn_blocks_aspida else R.string.vpn_blocks_text),
                        style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = actions::openVpnApp, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(if (status.aspida) R.string.open_aspida else R.string.open_vpn_settings))
                    }
                }
            }
        }
        if (selected != null && isCurrent && !selected.watched && selected.id !in hiddenPrompts && selected.devices.isNotEmpty()) {
            item {
                SectionCard(stringResource(R.string.watch_prompt_title)) {
                    Text(stringResource(R.string.watch_prompt_text), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { actions.setWatched(selected.id, true) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.watch_yes))
                    }
                    TextButton(onClick = { actions.dismissWatchPrompt(selected.id) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.not_now))
                    }
                }
            }
        }
        if (selected == null) {
            item {
                Text(
                    stringResource(if (status.onWifi) R.string.no_scan_yet else R.string.networks_none),
                    Modifier.padding(vertical = 24.dp), style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(filter == Filter.ALL, { filter = Filter.ALL }, { Text(stringResource(R.string.filter_all)) })
                    FilterChip(filter == Filter.UNKNOWN, { filter = Filter.UNKNOWN }, { Text(stringResource(R.string.filter_unknown), maxLines = 1) })
                    FilterChip(filter == Filter.ONLINE, { filter = Filter.ONLINE }, { Text(stringResource(R.string.filter_online), maxLines = 1) })
                }
            }
            items(devices, key = { it.key }) { d ->
                DeviceRow(d, now) { open = d.key }
            }
            item {
                Text(stringResource(R.string.mac_note), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    val dev = selected?.devices?.firstOrNull { it.key == open }
    if (dev != null && selected != null) {
        DeviceDialog(selected, dev, isCurrent, actions, onClose = { open = null })
    }
}

@Composable
private fun Header(networks: List<NetworkProfile>, selected: NetworkProfile?, status: Status, actions: Actions, isCurrent: Boolean) {
    SectionCard(null) {
        if (!status.onWifi) {
            CenterRow {
                Icon(Icons.Outlined.WifiOff, null, tint = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.no_wifi_title), style = MaterialTheme.typography.titleMedium)
            }
            Text(stringResource(R.string.no_wifi_text), style = MaterialTheme.typography.bodyMedium)
        }
        if (networks.isNotEmpty()) {
            var menu by remember { mutableStateOf(false) }
            Box {
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = networks.size > 1) { menu = true },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(selected?.shownName ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        selected?.let { n ->
                            val online = n.devices.count { it.online }
                            Text(
                                listOfNotNull(
                                    stringResource(R.string.devices_count, n.devices.size, online),
                                    if (n.watched) stringResource(R.string.watched) else null,
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (networks.size > 1) Icon(Icons.Outlined.ArrowDropDown, stringResource(R.string.network_pick))
                }
                DropdownMenu(menu, { menu = false }) {
                    networks.sortedByDescending { it.lastSeen }.forEach { n ->
                        DropdownMenuItem(
                            text = {
                                Text(n.shownName + if (n.id == status.currentNetworkId) " (${stringResource(R.string.current)})" else "")
                            },
                            onClick = { menu = false; actions.selectNetwork(n.id) },
                        )
                    }
                }
            }
        } else if (status.onWifi) {
            Text("Wi-Fi ${status.gateway ?: ""}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        if (status.onWifi && (isCurrent || selected == null)) {
            if (ScanUi.scanning) {
                Text(stringResource(R.string.scanning), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { ScanUi.progress }, modifier = Modifier.fillMaxWidth())
            } else {
                Button(onClick = actions::scan, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Radar, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (selected?.devices.isNullOrEmpty()) R.string.scan else R.string.scan_again))
                }
            }
        }
    }
}

@Composable
fun typeText(d: Device): String {
    val t = stringResource(d.shownType.label())
    return if (d.guessed && d.userType == null) stringResource(R.string.probably, t.lowercase()) else t
}

@Composable
fun DeviceRow(d: Device, now: Long, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        color = cs.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().alpha(if (d.online) 1f else 0.55f),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = CircleShape,
                color = if (d.trusted || d.isSelf || d.isGateway) cs.primaryContainer else cs.surfaceContainerHigh,
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(d.shownType.icon(), null, tint = if (d.trusted || d.isSelf || d.isGateway) cs.onPrimaryContainer else Warn)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                val name = when {
                    d.isSelf -> stringResource(R.string.you)
                    d.isGateway && d.label == null && d.name == null -> stringResource(R.string.router)
                    else -> d.shownName
                }
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(d.ip, d.vendor ?: d.model ?: typeText(d)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            when {
                d.isNew(now) -> Pill(stringResource(R.string.new_badge), Warn, cs.surface)
                d.trusted -> Icon(Icons.Outlined.Verified, stringResource(R.string.trusted), tint = cs.primary)
                !d.online -> Text(stringResource(R.string.offline), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

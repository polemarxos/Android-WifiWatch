package com.polemarxos.wifiwatch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.polemarxos.wifiwatch.R
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.DeviceType
import com.polemarxos.wifiwatch.core.NetworkProfile
import com.polemarxos.wifiwatch.core.Ports
import com.polemarxos.wifiwatch.core.Subnet

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceDialog(network: NetworkProfile, d: Device, isCurrent: Boolean, actions: Actions, onClose: () -> Unit) {
    var label by remember(d.key) { mutableStateOf(d.label ?: "") }
    var typeMenu by remember { mutableStateOf(false) }
    var wol by remember { mutableStateOf(false) }
    val run = ToolUi.run.takeIf { ToolUi.key == d.key }

    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Text(if (d.isSelf) stringResource(R.string.you) else d.shownName, maxLines = 2)
        },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!d.isSelf) {
                    OutlinedTextField(
                        value = label, onValueChange = { label = it.take(40) },
                        label = { Text(stringResource(R.string.device_name)) },
                        placeholder = { Text(d.name ?: d.hostname ?: d.ip) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Box {
                        AssistChip(
                            onClick = { typeMenu = true },
                            label = { Text(stringResource(R.string.device_type) + ": " + stringResource(d.shownType.label())) },
                            leadingIcon = { Icon(d.shownType.icon(), null) },
                        )
                        DropdownMenu(typeMenu, { typeMenu = false }) {
                            DeviceType.entries.forEach { t ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(t.label())) },
                                    leadingIcon = { Icon(t.icon(), null) },
                                    onClick = {
                                        typeMenu = false
                                        actions.updateDevice(network.id, d.key) { it.copy(userType = t) }
                                    },
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.mark_trusted), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.mark_trusted_text), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(d.trusted, { on -> actions.updateDevice(network.id, d.key) { it.copy(trusted = on) } })
                    }
                    HorizontalDivider()
                }
                InfoRow(stringResource(R.string.ip), d.ip)
                InfoRow(stringResource(R.string.mac), d.mac)
                InfoRow(stringResource(R.string.maker), d.vendor)
                InfoRow(stringResource(R.string.model), d.model)
                InfoRow(stringResource(R.string.hostname), d.hostname)
                InfoRow(stringResource(R.string.services), d.services.joinToString(", ") { it.removePrefix("_").substringBefore("._") })
                InfoRow(stringResource(R.string.open_ports), d.openPorts.joinToString(", ") { "$it ${Ports.name(it)}" })
                InfoRow(stringResource(R.string.ping_ms), d.pingMs?.let { "$it ms" })
                InfoRow(stringResource(R.string.first_seen), dateTime(d.firstSeen))
                InfoRow(stringResource(R.string.last_seen), dateTime(d.lastSeen))

                if (isCurrent) {
                    HorizontalDivider()
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { actions.portScan(d) }) { Text(stringResource(R.string.tool_ports)) }
                        OutlinedButton(onClick = { actions.ping(d) }) { Text(stringResource(R.string.tool_ping)) }
                        if (!d.isSelf) OutlinedButton(onClick = { actions.traceroute(d) }) { Text(stringResource(R.string.tool_trace)) }
                        if (!d.isSelf && !d.isGateway) OutlinedButton(onClick = { wol = true }) { Text(stringResource(R.string.tool_wol)) }
                    }
                    run?.let { ToolResult(it) }
                }
                if (!d.isSelf && !d.isGateway) {
                    TextButton(onClick = { actions.forgetDevice(network.id, d.key); onClose() }) {
                        Text(stringResource(R.string.forget_device), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (!d.isSelf && label != (d.label ?: "")) {
                    actions.updateDevice(network.id, d.key) { it.copy(label = label.trim().ifBlank { null }) }
                }
                onClose()
            }) { Text(stringResource(if (!d.isSelf && label != (d.label ?: "")) R.string.save else R.string.close)) }
        },
        dismissButton = if (!d.isSelf && label != (d.label ?: "")) {
            { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } }
        } else null,
    )

    if (wol) WolDialog(d, onSend = { mac -> actions.wake(d, mac); wol = false }, onClose = { wol = false })
}

@Composable
private fun ToolResult(run: ToolRun) {
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (run) {
            is ToolRun.Ports -> {
                if (run.open == null) {
                    Text(stringResource(R.string.ports_running, run.total), style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress = { run.progress }, modifier = Modifier.fillMaxWidth())
                } else if (run.open.isEmpty()) {
                    Text(stringResource(R.string.ports_none, run.total), style = MaterialTheme.typography.bodySmall)
                } else {
                    run.open.forEach { Text("$it  ${Ports.name(it)}", style = mono) }
                }
            }
            is ToolRun.Ping -> {
                val r = run.result
                if (r == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (r.received == 0) Text(stringResource(R.string.ping_none), style = MaterialTheme.typography.bodySmall)
                else Text(
                    stringResource(R.string.ping_result, r.received, r.sent, fmt(r.minMs), fmt(r.avgMs), fmt(r.maxMs)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            is ToolRun.Trace -> {
                run.hops.forEach { h ->
                    Text("${h.ttl.toString().padStart(2)}  ${h.ip ?: "*"}  ${h.ms?.let { fmt(it) + " ms" } ?: ""}", style = mono)
                }
                if (!run.done) {
                    Text(stringResource(R.string.trace_running), style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            is ToolRun.Wol -> Text(stringResource(if (run.sent) R.string.wol_sent else R.string.wol_bad_mac), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun fmt(v: Double?) = v?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "-"

@Composable
private fun WolDialog(d: Device, onSend: (String) -> Unit, onClose: () -> Unit) {
    var mac by remember { mutableStateOf(d.mac ?: "") }
    val ok = Subnet.isMac(mac)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.wol_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.wol_text), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    mac, { mac = it.uppercase().take(17) }, singleLine = true,
                    label = { Text(stringResource(R.string.mac)) },
                    isError = mac.isNotEmpty() && !ok,
                    supportingText = { if (mac.isNotEmpty() && !ok) Text(stringResource(R.string.wol_bad_mac)) },
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSend(mac) }, enabled = ok) { Text(stringResource(R.string.send)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

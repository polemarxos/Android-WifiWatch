package com.polemarxos.wifiwatch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.polemarxos.wifiwatch.R
import com.polemarxos.wifiwatch.core.Security

@Composable
fun SecurityScreen(status: Status, actions: Actions) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!status.onWifi) {
            SectionCard(null) {
                CenterRow {
                    Icon(Icons.Outlined.WifiOff, null, tint = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.no_wifi_title), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        CheckCard(R.string.router_check, R.string.router_check_text, SecurityUi.router, status.onWifi, actions::routerCheck, null)
        CheckCard(R.string.intercept_check, R.string.intercept_check_text, SecurityUi.intercept, status.onWifi, actions::interceptionCheck,
            onAccept = actions::acceptChanges)
    }
}

@Composable
private fun CheckCard(title: Int, text: Int, ui: CheckUi, enabled: Boolean, run: () -> Unit, onAccept: (() -> Unit)?) {
    SectionCard(stringResource(title)) {
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ui.result?.findings?.forEach { FindingRow(it) }
        if (ui.result?.changed == true && onAccept != null) {
            if (ui.accepted) Text(stringResource(R.string.accepted), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            else OutlinedButton(onClick = onAccept) { Text(stringResource(R.string.accept_changes)) }
        }
        if (ui.running) {
            Text(stringResource(R.string.checking), style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth())
        } else {
            Button(onClick = run, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.run_check)) }
        }
    }
}

@Composable
private fun FindingRow(f: Security.Finding) {
    val (t, d) = f.texts()
    val icon = when (f.level) {
        Security.Level.OK -> Icons.Outlined.CheckCircle
        Security.Level.INFO -> Icons.Outlined.Info
        Security.Level.WARN -> Icons.Outlined.ReportProblem
        Security.Level.DANGER -> Icons.Outlined.ErrorOutline
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = levelColor(f.level))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(t, f.arg), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(d), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

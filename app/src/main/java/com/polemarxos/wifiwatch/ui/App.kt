package com.polemarxos.wifiwatch.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.polemarxos.wifiwatch.R
import com.polemarxos.wifiwatch.core.NetworkProfile
import com.polemarxos.wifiwatch.data.Settings
import com.polemarxos.wifiwatch.data.Usage

@Composable
fun AppScreen(
    tab: Tab,
    onTab: (Tab) -> Unit,
    networks: List<NetworkProfile>,
    selectedId: String?,
    settings: Settings,
    usage: Usage,
    status: Status,
    actions: Actions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    now: Long = System.currentTimeMillis(),
    hiddenPrompts: Set<String> = emptySet(),
    openDevice: String? = null,
) {
    val selected = networks.firstOrNull { it.id == selectedId }
        ?: networks.firstOrNull { it.id == status.currentNetworkId }
        ?: if (status.currentNetworkId == null && !status.onWifi) networks.maxByOrNull { it.lastSeen } else null
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    val (icon, label) = when (t) {
                        Tab.DEVICES -> Icons.Outlined.Lan to R.string.tab_devices
                        Tab.MAP -> Icons.Outlined.Hub to R.string.tab_map
                        Tab.SECURITY -> Icons.Outlined.Shield to R.string.tab_security
                        Tab.SETTINGS -> Icons.Outlined.Settings to R.string.tab_settings
                    }
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { onTab(t) },
                        icon = { Icon(icon, null) },
                        label = {
                            // Greek labels are long: shrink instead of cutting them at 320 dp / large text.
                            BasicText(
                                stringResource(label), maxLines = 1,
                                style = MaterialTheme.typography.labelMedium.copy(color = LocalContentColor.current),
                                autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
                            )
                        },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (tab) {
                Tab.DEVICES -> DevicesScreen(networks, selected, status, actions, now, hiddenPrompts, openDevice)
                Tab.MAP -> MapScreen(selected, status, actions, now)
                Tab.SECURITY -> SecurityScreen(status, actions)
                Tab.SETTINGS -> SettingsScreen(networks, selected, settings, usage, status, actions, now)
            }
        }
        UpdateDialog(actions)
    }
}

package com.polemarxos.wifiwatch.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.polemarxos.wifiwatch.R
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.NetworkProfile
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun MapScreen(network: NetworkProfile?, status: Status, actions: Actions, now: Long) {
    var open by remember { mutableStateOf<String?>(null) }
    if (network == null || network.devices.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.map_empty), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val router = network.devices.firstOrNull { it.isGateway }
    val others = network.devices.filter { it !== router }.sortedWith(
        compareByDescending<Device> { it.isSelf }.thenByDescending { it.online }.thenBy { it.ip.length }.thenBy { it.ip }
    )
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Text(network.shownName, Modifier.padding(8.dp), style = MaterialTheme.typography.titleMedium)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val w = maxWidth
            val h = maxHeight
            val node = 64.dp
            val cx = w / 2
            val cy = h / 2
            // Ellipse that uses the whole screen height, so labels on a phone in portrait do not collide.
            val rx = w.value / 2 - node.value / 2 - 10
            val ry = h.value / 2 - 44
            val inner = if (others.size <= 12) others else others.take(others.size / 3)
            val outer = if (others.size <= 12) emptyList() else others.drop(inner.size)
            fun place(list: List<Device>, sx: Float, sy: Float, phase: Double) = list.mapIndexed { i, d ->
                val a = phase + 2 * Math.PI * i / list.size.coerceAtLeast(1)
                d to Offset((cx.value + sx * cos(a)).toFloat(), (cy.value + sy * sin(a)).toFloat())
            }
            val rings = if (outer.isEmpty()) place(inner, rx, ry * 0.85f, -Math.PI / 2)
            else place(inner, rx * 0.5f, ry * 0.45f, -Math.PI / 2) + place(outer, rx, ry, -Math.PI / 2 + Math.PI / outer.size)
            val cs = MaterialTheme.colorScheme
            val density = LocalDensity.current
            Canvas(Modifier.fillMaxSize()) {
                val c = Offset(cx.toPx(), cy.toPx())
                rings.forEach { (d, p) ->
                    val pt = with(density) { Offset(p.x.dp.toPx(), p.y.dp.toPx()) }
                    drawLine(
                        color = lineColor(d, cs.primary, cs.outline),
                        start = c, end = pt, strokeWidth = 2.dp.toPx(),
                        pathEffect = if (d.online) null else PathEffect.dashPathEffect(floatArrayOf(10f, 10f)),
                    )
                }
            }
            router?.let { MapNode(it, cx, cy, node, now, isRouter = true) { open = it.key } }
            rings.forEach { (d, p) -> MapNode(d, p.x.dp, p.y.dp, node, now) { open = d.key } }
        }
        Text(stringResource(R.string.map_legend), Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val dev = network.devices.firstOrNull { it.key == open }
    if (dev != null) DeviceDialog(network, dev, network.id == status.currentNetworkId, actions) { open = null }
}

private fun lineColor(d: Device, trusted: Color, off: Color): Color = when {
    !d.online -> off.copy(alpha = 0.5f)
    d.trusted || d.isSelf -> trusted.copy(alpha = 0.7f)
    else -> Warn.copy(alpha = 0.8f)
}

@Composable
private fun MapNode(d: Device, x: Dp, y: Dp, size: Dp, now: Long, isRouter: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg = when {
        isRouter -> cs.primary
        !d.online -> cs.surfaceContainerHigh
        d.trusted || d.isSelf -> cs.primaryContainer
        else -> Warn
    }
    val fg = when {
        isRouter -> cs.onPrimary
        !d.online -> cs.onSurfaceVariant
        d.trusted || d.isSelf -> cs.onPrimaryContainer
        else -> Color.White
    }
    val iconSize = if (isRouter) 52.dp else 40.dp
    Column(
        Modifier.offset(x - size / 2 - 8.dp, y - iconSize / 2).width(size + 16.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Surface(shape = CircleShape, color = bg, modifier = Modifier.size(iconSize)) {
            Box(contentAlignment = Alignment.Center) { Icon(d.shownType.icon(), null, tint = fg) }
        }
        Text(
            if (d.isSelf) stringResource(R.string.you) else if (isRouter && d.label == null && d.name == null) stringResource(R.string.router) else d.shownName,
            style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            color = if (d.isNew(now)) Warn else cs.onSurface,
        )
    }
}

package com.polemarxos.wifiwatch.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.polemarxos.wifiwatch.data.ThemeMode

private val Light = lightColorScheme(
    primary = Color(0xFF1A6FD6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E3FF),
    onPrimaryContainer = Color(0xFF001B3E),
    secondary = Color(0xFF4F6077),
    secondaryContainer = Color(0xFFD3E4FF),
    onSecondaryContainer = Color(0xFF0B1D31),
    tertiary = Color(0xFF00897B),
    background = Color(0xFFF8F9FF),
    surface = Color(0xFFF8F9FF),
    surfaceContainer = Color(0xFFECEEF5),
    surfaceContainerHigh = Color(0xFFE6E8F0),
    surfaceContainerLow = Color(0xFFF2F3FA),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8CC4FF),
    onPrimary = Color(0xFF003063),
    primaryContainer = Color(0xFF1A6FD6),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFB7C8E1),
    secondaryContainer = Color(0xFF37485E),
    onSecondaryContainer = Color(0xFFD3E4FF),
    tertiary = Color(0xFF6FD8C8),
    background = Color(0xFF0E1420),
    surface = Color(0xFF0E1420),
    surfaceContainer = Color(0xFF18202D),
    surfaceContainerHigh = Color(0xFF222B3A),
    surfaceContainerLow = Color(0xFF141B27),
)

@Composable
fun WatchTheme(mode: ThemeMode, dynamic: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

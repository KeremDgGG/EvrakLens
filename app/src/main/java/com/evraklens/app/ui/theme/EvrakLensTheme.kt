package com.evraklens.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val EvrakLensLightColors = lightColorScheme(
    primary = Color(0xFF1B365D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6F4),
    onPrimaryContainer = Color(0xFF0E2240),
    secondary = Color(0xFF3E608C),
    onSecondary = Color.White,
    background = Color(0xFFF6F8FB),
    onBackground = Color(0xFF141B24),
    surface = Color.White,
    onSurface = Color(0xFF141B24),
    surfaceVariant = Color(0xFFEAF0F7),
    onSurfaceVariant = Color(0xFF425066)
)

@Composable
fun EvrakLensTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EvrakLensLightColors,
        content = content
    )
}

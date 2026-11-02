package com.nyx.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val NyxDark = darkColorScheme(
    primary = Color(0xFFB09BFF),
    onPrimary = Color(0xFF211644),
    primaryContainer = Color(0xFF34275A),
    onPrimaryContainer = Color(0xFFE8DFFF),
    secondary = Color(0xFF47DEB4),
    onSecondary = Color(0xFF06271E),
    secondaryContainer = Color(0xFF164A3D),
    onSecondaryContainer = Color(0xFFB8F6E4),
    background = Color(0xFF0B0D14),
    onBackground = Color(0xFFF1F2F7),
    surface = Color(0xFF131621),
    onSurface = Color(0xFFF1F2F7),
    surfaceVariant = Color(0xFF1B1F2C),
    onSurfaceVariant = Color(0xFF9AA3B8),
    outline = Color(0xFF343B4E),
    error = Color(0xFFFF7C81),
    onError = Color(0xFF3A0810),
)

private val NyxLight = lightColorScheme(
    primary = Color(0xFF654BCB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE7E0FF),
    onPrimaryContainer = Color(0xFF28175F),
    secondary = Color(0xFF087B62),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC9F3E5),
    onSecondaryContainer = Color(0xFF052D23),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF181A25),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF181A25),
    surfaceVariant = Color(0xFFEBEDF4),
    onSurfaceVariant = Color(0xFF5F6678),
    outline = Color(0xFFD2D6E1),
    error = Color(0xFFBD354B),
    onError = Color(0xFFFFFFFF),
)

/** themeMode: 0 = follow system, 1 = light, 2 = dark. */
@Composable
fun NyxTheme(themeMode: Int = 0, content: @Composable () -> Unit) {
    val darkTheme = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(colorScheme = if (darkTheme) NyxDark else NyxLight, content = content)
}

package app.relay

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Monochrome: soft greys, with black/white as the only "accent".
private val Light = lightColorScheme(
    background = Color(0xFFF4F4F5),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF111113),
    onSurface = Color(0xFF111113),
    onSurfaceVariant = Color(0xFF8A8A90),
    outlineVariant = Color(0xFFE4E4E7),
    primary = Color(0xFF18181B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEDEDEF),
    onPrimaryContainer = Color(0xFF18181B),
)

private val Dark = darkColorScheme(
    background = Color(0xFF0D0D0F),
    surface = Color(0xFF18181B),
    onBackground = Color(0xFFF2F2F3),
    onSurface = Color(0xFFF2F2F3),
    onSurfaceVariant = Color(0xFF8E8E95),
    outlineVariant = Color(0xFF2A2A2E),
    primary = Color(0xFFF2F2F3),
    onPrimary = Color(0xFF111113),
    primaryContainer = Color(0xFF26262A),
    onPrimaryContainer = Color(0xFFF2F2F3),
)

// AMOLED: true black background, near-black cards.
private val Black = darkColorScheme(
    background = Color(0xFF000000),
    surface = Color(0xFF121214),
    onBackground = Color(0xFFF2F2F3),
    onSurface = Color(0xFFF2F2F3),
    onSurfaceVariant = Color(0xFF8E8E95),
    outlineVariant = Color(0xFF242427),
    primary = Color(0xFFF2F2F3),
    onPrimary = Color(0xFF111113),
    primaryContainer = Color(0xFF1F1F22),
    onPrimaryContainer = Color(0xFFF2F2F3),
)

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.AUTO -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.BLACK -> true
}

@Composable
fun RelayTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val scheme = when {
        mode == ThemeMode.BLACK -> Black
        isDark(mode) -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

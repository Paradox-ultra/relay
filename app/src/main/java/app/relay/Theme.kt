package app.relay

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Calm neutrals with one muted slate-indigo accent.
private val Light = lightColorScheme(
    background = Color(0xFFF5F5F7),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF17181C),
    onSurface = Color(0xFF17181C),
    onSurfaceVariant = Color(0xFF858A94),
    outlineVariant = Color(0xFFE4E5EA),
    primary = Color(0xFF5561B8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFECEEFB),
    onPrimaryContainer = Color(0xFF2E3577),
)

private val Dark = darkColorScheme(
    background = Color(0xFF0E0F12),
    surface = Color(0xFF17181C),
    onBackground = Color(0xFFECEDF1),
    onSurface = Color(0xFFECEDF1),
    onSurfaceVariant = Color(0xFF8B8F99),
    outlineVariant = Color(0xFF2A2C33),
    primary = Color(0xFFA6B0F2),
    onPrimary = Color(0xFF1A1F4D),
    primaryContainer = Color(0xFF252A45),
    onPrimaryContainer = Color(0xFFDCE0FC),
)

// AMOLED: true black background, near-black cards.
private val Black = darkColorScheme(
    background = Color(0xFF000000),
    surface = Color(0xFF111215),
    onBackground = Color(0xFFECEDF1),
    onSurface = Color(0xFFECEDF1),
    onSurfaceVariant = Color(0xFF8B8F99),
    outlineVariant = Color(0xFF24262C),
    primary = Color(0xFFA6B0F2),
    onPrimary = Color(0xFF1A1F4D),
    primaryContainer = Color(0xFF1C2038),
    onPrimaryContainer = Color(0xFFDCE0FC),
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

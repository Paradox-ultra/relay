package app.relay

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    background = Color(0xFFF4F2EE),
    surface = Color(0xFFFCFBF9),
    onBackground = Color(0xFF1E1D1B),
    onSurface = Color(0xFF1E1D1B),
    onSurfaceVariant = Color(0xFF8C8882),
    outlineVariant = Color(0xFFE3DFD8),
    primary = Color(0xFF5E7D6C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE2EAE4),
    onPrimaryContainer = Color(0xFF2F4A3B),
)

private val Dark = darkColorScheme(
    background = Color(0xFF121211),
    surface = Color(0xFF1C1C1A),
    onBackground = Color(0xFFECEAE6),
    onSurface = Color(0xFFECEAE6),
    onSurfaceVariant = Color(0xFF8F8B85),
    outlineVariant = Color(0xFF2E2D2A),
    primary = Color(0xFF9DBFAA),
    onPrimary = Color(0xFF10231A),
    primaryContainer = Color(0xFF233229),
    onPrimaryContainer = Color(0xFFCFE3D6),
)

// AMOLED: true black background, near-black cards.
private val Black = darkColorScheme(
    background = Color(0xFF000000),
    surface = Color(0xFF101010),
    onBackground = Color(0xFFECEAE6),
    onSurface = Color(0xFFECEAE6),
    onSurfaceVariant = Color(0xFF8F8B85),
    outlineVariant = Color(0xFF262624),
    primary = Color(0xFF9DBFAA),
    onPrimary = Color(0xFF10231A),
    primaryContainer = Color(0xFF1A2620),
    onPrimaryContainer = Color(0xFFCFE3D6),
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

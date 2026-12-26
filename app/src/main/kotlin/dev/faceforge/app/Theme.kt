package dev.faceforge.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Light = lightColorScheme(
    primary = Color(0xFF2F5DA8), onPrimary = Color.White,
    primaryContainer = Color(0xFFB9D1FB), onPrimaryContainer = Color(0xFF0A1F44),
    secondary = Color(0xFF545F78), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5E5FF), onSecondaryContainer = Color(0xFF10264D),
    tertiary = Color(0xFF6B5778), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF2DAFF), onTertiaryContainer = Color(0xFF251431),
    background = Color(0xFFF9F9FB), onBackground = Color(0xFF1B1B21),
    surface = Color(0xFFF9F9FB), onSurface = Color(0xFF1B1B21),
    surfaceVariant = Color(0xFFE0E2EC), onSurfaceVariant = Color(0xFF45464F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF1F1F6), surfaceContainer = Color(0xFFE9EBF7),
    surfaceContainerHigh = Color(0xFFEBECF1), surfaceContainerHighest = Color(0xFFDFE5F8),
    outline = Color(0xFF75777F), outlineVariant = Color(0xFFC5C6D0),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFABC7FF), onPrimary = Color(0xFF062F68),
    primaryContainer = Color(0xFF2A4678), onPrimaryContainer = Color(0xFFD7E3FF),
    secondary = Color(0xFFBCC7DF), onSecondary = Color(0xFF263144),
    secondaryContainer = Color(0xFF34425E), onSecondaryContainer = Color(0xFFD8E3FB),
    tertiary = Color(0xFFD7BEE4), onTertiary = Color(0xFF3B2948),
    tertiaryContainer = Color(0xFF523F5F), onTertiaryContainer = Color(0xFFF2DAFF),
    background = Color(0xFF111318), onBackground = Color(0xFFE3E2E9),
    surface = Color(0xFF111318), onSurface = Color(0xFFE3E2E9),
    surfaceVariant = Color(0xFF44474F), onSurfaceVariant = Color(0xFFC5C6D0),
    surfaceContainerLowest = Color(0xFF0C0E13), surfaceContainerLow = Color(0xFF191B21), surfaceContainer = Color(0xFF1C2029),
    surfaceContainerHigh = Color(0xFF23262D), surfaceContainerHighest = Color(0xFF303746),
    outline = Color(0xFF8E9099), outlineVariant = Color(0xFF44474F),
)

/** Material You. [wallpaper] takes the colours from the phone's wallpaper instead of the app's own blue. */
@Composable
fun AmazWatchTheme(dark: Boolean, wallpaper: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = when {
        wallpaper -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> if (dark) Dark else Light
    }
    MaterialTheme(colors, content = content)
}

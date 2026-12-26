package dev.faceforge.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF2B6AEB), onPrimary = Color.White,
    primaryContainer = Color(0xFFD5E3FE), onPrimaryContainer = Color(0xFF244EA4),
    secondary = Color(0xFF8A4B00), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDFE2E9), onSecondaryContainer = Color(0xFF3A4256),
    background = Color(0xFFF8F8FA), onBackground = Color(0xFF202124),
    surface = Color(0xFFF8F8FA), onSurface = Color(0xFF202124),
    surfaceVariant = Color(0xFFE3E4E8), onSurfaceVariant = Color(0xFF4C4E54),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF1F1F4), surfaceContainer = Color(0xFFEFEFF1),
    surfaceContainerHigh = Color(0xFFE9E9EC), surfaceContainerHighest = Color(0xFFE3E4E8),
    outline = Color(0xFF75777F), outlineVariant = Color(0xFFD0D2D9),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA9C7FF), onPrimary = Color(0xFF0B2F6E),
    primaryContainer = Color(0xFF27447F), onPrimaryContainer = Color(0xFFD5E3FE),
    secondary = Color(0xFFF2B872), onSecondary = Color(0xFF472A00),
    secondaryContainer = Color(0xFF3A4152), onSecondaryContainer = Color(0xFFDDE3F2),
    background = Color(0xFF111318), onBackground = Color(0xFFE4E5EA),
    surface = Color(0xFF111318), onSurface = Color(0xFFE4E5EA),
    surfaceVariant = Color(0xFF353841), onSurfaceVariant = Color(0xFFBFC2CB),
    surfaceContainerLowest = Color(0xFF0C0E12), surfaceContainerLow = Color(0xFF1A1C22), surfaceContainer = Color(0xFF1E2027),
    surfaceContainerHigh = Color(0xFF272A32), surfaceContainerHighest = Color(0xFF31343D),
    outline = Color(0xFF8B8E98), outlineVariant = Color(0xFF3F424B),
)

@Composable
fun AmazWatchTheme(dark: Boolean, content: @Composable () -> Unit) = MaterialTheme(if (dark) Dark else Light, content = content)

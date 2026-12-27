package dev.faceforge.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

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
    outline = Color(0xFFA9A8B0), outlineVariant = Color(0xFFC5C6D0),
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

/** Comes with the app, because phones replace the system font: Samsung's has no medium weight. */
@OptIn(ExperimentalTextApi::class)
private val Roboto = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold).map {
        Font(R.font.roboto, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

/** [headings] and [text] make those larger, from 1. */
private fun type(headings: Float, text: Float) = Typography().run {
    fun TextStyle.sized(by: Float) = copy(fontFamily = Roboto, letterSpacing = 0.sp, fontSize = fontSize * by, lineHeight = lineHeight * by)
    fun TextStyle.large() = sized(headings)
    // Without the extra space between letters, small text can be a little larger, as in the design.
    fun TextStyle.small() = sized(text).let { it.copy(fontSize = it.fontSize * 1.03f) }
    Typography(
        displayLarge.large(), displayMedium.large(), displaySmall.large(),
        headlineLarge.large(), headlineMedium.large(), headlineSmall.large(),
        titleLarge.large(), titleMedium.small(), titleSmall.small(),
        bodyLarge.small(), bodyMedium.small(), bodySmall.small(),
        labelLarge.small(), labelMedium.small(), labelSmall.small(),
    )
}

/** Material You. [wallpaper] takes the colours from the phone's wallpaper instead of the app's own blue. */
@Composable
fun AmazWatchTheme(dark: Boolean, wallpaper: Boolean, headingSize: Float, textSize: Float, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = when {
        wallpaper -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> if (dark) Dark else Light
    }
    val type = remember(headingSize, textSize) { type(headingSize, textSize) }
    MaterialTheme(colors, typography = type, content = content)
}

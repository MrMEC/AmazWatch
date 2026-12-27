package dev.faceforge.app

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(preferences: Preferences, watchName: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val build = remember { buildNumber(context) }
    val theme by preferences.theme.collectAsStateWithLifecycle()
    val columns by preferences.columns.collectAsStateWithLifecycle()
    val headingSize by preferences.headingSize.collectAsStateWithLifecycle()
    val textSize by preferences.textSize.collectAsStateWithLifecycle()
    val wallpaper by preferences.wallpaper.collectAsStateWithLifecycle()
    val rotate by preferences.rotate.collectAsStateWithLifecycle()
    AppFrame(onBack = onClose) { space ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(space)) {
            Text("Settings", Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 16.dp), style = MaterialTheme.typography.headlineLarge)
            Choice("Theme", ThemeChoice.entries, theme, { it.label }, preferences::setTheme)
            Choice("Faces per row", listOf(2, 3), columns, { "$it" }, preferences::setColumns)
            SizeSlider("Heading size", headingSize, preferences::setHeadingSize)
            SizeSlider("Text size", textSize, preferences::setTextSize)
            ListItem(
                headlineContent = { Text("Wallpaper colors") }, trailingContent = { Switch(wallpaper, null) },
                modifier = Modifier.toggleable(wallpaper, role = Role.Switch, onValueChange = preferences::setWallpaper),
            )
            ListItem(
                headlineContent = { Text("Rotate when pinching") }, trailingContent = { Switch(rotate, null) },
                modifier = Modifier.toggleable(rotate, role = Role.Switch, onValueChange = preferences::setRotate),
            )
            HorizontalDivider()
            ListItem(headlineContent = { Text("Build number") }, supportingContent = { Text("$build") })
            ListItem(headlineContent = { Text("Watch") }, supportingContent = { Text(watchName) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Choice(title: String, options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, option ->
                SegmentedButton(option == selected, { onPick(option) }, SegmentedButtonDefaults.itemShape(index, options.size)) { Text(label(option)) }
            }
        }
    }
}

/** In steps of 10%. The whole app follows at once, this page too. */
@Composable
private fun SizeSlider(title: String, size: Float, onChange: (Float) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("$title ${(size * 100).roundToInt()}%", style = MaterialTheme.typography.titleMedium)
        Slider(
            size, { onChange((it * 10).roundToInt() / 10f) }, Modifier.systemGestureExclusion().semantics { contentDescription = title }, // else a drag from the start goes back
            valueRange = FONT_SIZES, steps = 4,
        )
    }
}

/** Read from the installed app, so it always matches the "build-N" release it came from. */
private fun buildNumber(context: Context): Long =
    context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

package dev.faceforge.app

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(model: FaceViewModel, onClose: () -> Unit) {
    val preferences = model.preferences
    val context = LocalContext.current
    val build = remember { buildNumber(context) }
    val theme by preferences.theme.collectAsStateWithLifecycle()
    val columns by preferences.columns.collectAsStateWithLifecycle()
    val headingSize by preferences.headingSize.collectAsStateWithLifecycle()
    val textSize by preferences.textSize.collectAsStateWithLifecycle()
    val appFont by preferences.appFont.collectAsStateWithLifecycle()
    val headingFont by preferences.headingFont.collectAsStateWithLifecycle()
    val hidden by preferences.hiddenFonts.collectAsStateWithLifecycle()
    val own by model.fonts.own.collectAsStateWithLifecycle()
    val wallpaper by preferences.wallpaper.collectAsStateWithLifecycle()
    val rotate by preferences.rotate.collectAsStateWithLifecycle()
    AppFrame(onBack = onClose) { space ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(space)) {
            Text("Settings", Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 16.dp), style = MaterialTheme.typography.headlineLarge)
            Choice("Theme", ThemeChoice.entries, theme, { it.label }, preferences::setTheme)
            Choice("Faces per row", listOf(2, 3), columns, { "$it" }, preferences::setColumns)
            FontChoice("App font", model.fonts, APP_FONTS + own, appFont ?: ROBOTO) { preferences.setAppFont(it) }
            SizeSlider("Text size", textSize, preferences::setTextSize)
            FontChoice("Heading font", model.fonts, listOf(null) + APP_FONTS + own, headingFont, preferences::setHeadingFont)
            SizeSlider("Heading size", headingSize, preferences::setHeadingSize)
            Section("Watch face fonts") {
                ChipRow {
                    (own + WATCH_FONTS).forEach { name -> FontChip(model.fonts, name, name !in hidden, check = true) { preferences.setFontHidden(name, name !in hidden) } }
                }
            }
            OwnFonts(model, own)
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
            ListItem(headlineContent = { Text("Watch") }, supportingContent = { Text(model.spec.name) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Choice(title: String, options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    Section(title) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, option ->
                SegmentedButton(option == selected, { onPick(option) }, SegmentedButtonDefaults.itemShape(index, options.size)) { Text(label(option)) }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

/** Chips that show the fonts themselves. Null in [names] is the same font as the app. */
@Composable
private fun FontChoice(title: String, fonts: Fonts, names: List<String?>, selected: String?, onPick: (String?) -> Unit) = Section(title) {
    // The one in use when the page opens comes first, and stays there while choosing.
    val first = remember { selected }
    ChipRow {
        names.sortedByDescending { it == first }.forEach { name ->
            if (name == null) FilterChip(selected == null, { onPick(null) }, { Text("Same as app") })
            else FontChip(fonts, name, selected == name) { onPick(name) }
        }
    }
}

/** The name of a font, written in it. */
@Composable
fun FontChip(fonts: Fonts, name: String, selected: Boolean, check: Boolean = false, onClick: () -> Unit) = FilterChip(
    selected, onClick, { Text(fontLabel(name), style = LocalTextStyle.current.let { style -> fonts.family(name)?.let { style.copy(fontFamily = it) } ?: style }) },
    leadingIcon = if (check && selected) ({ Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp)) }) else null,
)

/** Fonts from files, which can be used everywhere. */
@Composable
private fun OwnFonts(model: FaceViewModel, own: List<String>) {
    var problem by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    val add = rememberFontPicker(model) { _, why -> problem = why }
    Section("Your fonts") {
        own.forEach { name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fontLabel(name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge.copy(fontFamily = model.fonts.family(name)))
                IconButton(onClick = { removing = name }) { Icon(painterResource(R.drawable.ic_delete), "Remove ${fontLabel(name)}") }
            }
        }
        OutlinedButton(onClick = add, modifier = Modifier.fillMaxWidth()) { Text("Add font file") }
    }
    problem?.let {
        AlertDialog(onDismissRequest = { problem = null }, text = { Text(it) }, confirmButton = { TextButton(onClick = { problem = null }) { Text("OK") } })
    }
    removing?.let { name ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${fontLabel(name)}?") },
            text = { Text("Faces made with it need another font when you edit them.") },
            confirmButton = { TextButton(onClick = { removing = null; model.removeFont(name) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

/** Opens the phone's files. Phones disagree about the type of a font file, so every file can be picked and is checked afterwards. */
@Composable
fun rememberFontPicker(model: FaceViewModel, done: (List<String>, String?) -> Unit): () -> Unit {
    val latest by rememberUpdatedState(done)
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked ->
        if (picked.isNotEmpty()) model.addFonts(picked) { names, problem -> latest(names, problem) }
    }
    return { files.launch(arrayOf("*/*")) }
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

package dev.faceforge.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The four screens of the bottom menu. [grids] remembers how far each list was scrolled. */
@Composable
fun HomeScreen(state: FaceState, model: FaceViewModel, tab: Tab, grids: Map<Tab, LazyGridState>, onBack: (() -> Unit)?, onSettings: () -> Unit) {
    val faceFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.openFaceFile(uri)
    }
    val faceFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) model.openFaceFolder(uri)
    }
    var askSource by remember { mutableStateOf(false) }
    if (askSource) {
        AlertDialog(
            onDismissRequest = { askSource = false },
            title = { Text("Install a downloaded face") },
            text = { Text("Choose the zip file as you downloaded it, or the folder you extracted it to.") },
            confirmButton = {
                // Some file managers give a zip an unusual type, so every file can be picked and is checked afterwards.
                TextButton(onClick = { askSource = false; faceFile.launch(arrayOf("*/*")) }) { Text("Zip file") }
            },
            dismissButton = { TextButton(onClick = { askSource = false; faceFolder.launch(null) }) { Text("Folder") } },
        )
    }
    val columns by model.preferences.columns.collectAsStateWithLifecycle()
    val favorites by model.library.favorites.collectAsStateWithLifecycle()
    val items by model.library.items.collectAsStateWithLifecycle()
    val menu = listOf(MenuEntry("Install a downloaded face") { askSource = true }, MenuEntry("Settings", onSettings))

    AppFrame(onBack, menu, tab, model::show) { space ->
        when (tab) {
            Tab.GALLERY -> FaceGrid(
                state.gallery.filter { it.isLink == state.showLinks }, favorites, columns, grids.getValue(tab), space, model, { model.choose(it) },
            ) { GalleryHeader(state, model) }
            Tab.CREATE -> CreatePage(space, model)
            Tab.ITEMS -> FaceGrid(
                items.map { it.face }, favorites, columns, grids.getValue(tab), space, model, { face -> model.reopen(items.first { it.face.id == face.id }) },
            ) {
                ListHeader("My Items", "Faces you install with AmazWatch will show up here.".takeIf { items.isEmpty() }) {
                    OutlinedButton(onClick = { askSource = true }, modifier = Modifier.fillMaxWidth()) { Text("Install a downloaded face") }
                }
            }
            Tab.FAVORITES -> {
                val newest = remember(state.gallery) { state.gallery.associateBy { it.id } } // a face may have been updated since
                FaceGrid(
                    favorites.map { newest[it.id] ?: it }, favorites, columns, grids.getValue(tab), space, model, { model.choose(it) },
                ) { ListHeader("Favorites", "No favorites yet. Tap the heart on any face in the gallery.".takeIf { favorites.isEmpty() }) }
            }
        }
    }
    state.message?.let { Problem(it, state.failed, model) }
}

@Composable
private fun ListHeader(title: String, empty: String?, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        content()
        empty?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun GalleryHeader(state: FaceState, model: FaceViewModel) {
    ListHeader("Gallery", null) {
        if (state.gallery.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val links = state.gallery.count { it.isLink }
                FilterChip(!state.showLinks, { model.showLinks(false) }, { Text("Open source (${state.gallery.size - links})") })
                FilterChip(state.showLinks, { model.showLinks(true) }, { Text("Community (${links})") })
            }
        }
        if (state.galleryLoading && state.gallery.isEmpty()) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(top = 48.dp))
        }
        state.galleryProblem?.let {
            Text(it, color = MaterialTheme.colorScheme.secondary)
            OutlinedButton(onClick = model::loadGallery, modifier = Modifier.fillMaxWidth()) { Text("Try again") }
        }
    }
}

@Composable
private fun CreatePage(space: PaddingValues, model: FaceViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) model.open(uri)
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(space).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Create", Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineMedium)
        WatchPicture(null, Modifier.fillMaxWidth(0.6f).padding(vertical = 16.dp))
        Text("Turn a screenshot of any watch face into one for your ${model.spec.name}.", Modifier.fillMaxWidth())
        Button(
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Choose a screenshot") }
    }
}

/** A dialog, because the top of the list may be far out of sight. */
@Composable
private fun Problem(message: String, face: GalleryFace?, model: FaceViewModel) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = model::closeProblem,
        text = { Text(message) },
        confirmButton = { TextButton(onClick = model::closeProblem) { Text("OK") } },
        dismissButton = face?.let {
            { TextButton(onClick = { openPage(context, it.source); model.closeProblem() }) { Text("Open its page") } }
        },
    )
}

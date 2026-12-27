package dev.faceforge.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The four screens of the bottom menu. [grids] remembers how far each list was scrolled. */
@OptIn(ExperimentalMaterial3Api::class)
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
            text = { Text("Choose the zip or its extracted folder.") },
            confirmButton = {
                // Some file managers give a zip an unusual type, so every file can be picked and is checked afterwards.
                TextButton(onClick = { askSource = false; faceFile.launch(arrayOf("*/*")) }) { Text("Zip file") }
            },
            dismissButton = { TextButton(onClick = { askSource = false; faceFolder.launch(null) }) { Text("Folder") } },
        )
    }
    var removing by remember { mutableStateOf<GalleryFace?>(null) }
<<<<<<< HEAD
    removing?.let { face ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${face.name}?") },
            text = { Text("It stays on your watch.") },
            confirmButton = { TextButton(onClick = { removing = null; model.removeFromItems(face.id) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
=======
    removing?.let { RemoveDialog(it, model) { removing = null } }
>>>>>>> confirm-remove
    val columns by model.preferences.columns.collectAsStateWithLifecycle()
    val favorites by model.library.favorites.collectAsStateWithLifecycle()
    val items by model.library.items.collectAsStateWithLifecycle()
    val sort by model.preferences.sort.collectAsStateWithLifecycle()
    var query by rememberSaveable(tab) { mutableStateOf<String?>(null) }
    var showView by rememberSaveable { mutableStateOf(false) }
    if (query != null) BackHandler { query = null }
    if (showView) {
        ModalBottomSheet(onDismissRequest = { showView = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Choice("Sort by", Sort.entries, sort, { it.label }, model.preferences::setSort)
                Choice("Faces per row", listOf(2, 3), columns, { "$it" }, model.preferences::setColumns)
            }
        }
    }
    fun shown(faces: List<GalleryFace>): List<GalleryFace> {
        val wanted = query?.trim().orEmpty()
        val found = faces.filter { it.name.contains(wanted, ignoreCase = true) || it.author.contains(wanted, ignoreCase = true) }
        return when (sort) {
            Sort.DEFAULT -> found
            Sort.NAME -> found.sortedBy { it.name.lowercase() }
            Sort.MAKER -> found.sortedBy { it.author.lowercase() }
        }
    }

    AppFrame(
        onBack = if (query != null) ({ query = null }) else onBack,
        actions = {
            if (tab != Tab.CREATE && query == null) {
                IconButton(onClick = { query = "" }) { Icon(painterResource(R.drawable.ic_search), "Search") }
                IconButton(onClick = { showView = true }) { Icon(painterResource(R.drawable.ic_tune), "Sort and layout") }
            }
            if (query == null) ProfileMenu(listOf(MenuEntry("Install a downloaded face") { askSource = true }, MenuEntry("Settings", onSettings)))
        },
        title = { query?.let { SearchField(it) { text -> query = text } } ?: Text("AmazWatch") },
        tab = tab, onTab = model::show,
    ) { space ->
        when (tab) {
            Tab.GALLERY -> FaceGrid(
                shown(state.gallery).filter { it.isLink == state.showLinks }, favorites, columns, grids.getValue(tab), space, model, { model.choose(it) },
            ) { GalleryHeader(state, shown(state.gallery), model) { askSource = true } }
            Tab.CREATE -> CreatePage(space, model)
            Tab.ITEMS -> FaceGrid(
                shown(items.map { it.face }), favorites, columns, grids.getValue(tab), space, model, { face -> model.reopen(items.first { it.face.id == face.id }) },
                actions = { face ->
                    IconButton(onClick = { model.edit(face) }) { Icon(painterResource(R.drawable.ic_edit), "Edit ${face.name}") }
                    IconButton(onClick = { removing = face }) { Icon(painterResource(R.drawable.ic_delete), "Remove ${face.name}") }
                },
            ) {
                ListHeader("My Items", "No faces yet".takeIf { items.isEmpty() }) {
                    OutlinedButton(onClick = { askSource = true }, modifier = Modifier.fillMaxWidth()) { Text("Install a downloaded face") }
                }
            }
            Tab.FAVORITES -> {
                val newest = remember(state.gallery) { state.gallery.associateBy { it.id } } // a face may have been updated since
                FaceGrid(
                    shown(favorites.map { newest[it.id] ?: it }), favorites, columns, grids.getValue(tab), space, model, { model.choose(it) },
                ) { ListHeader("Favorites", "No favorites yet".takeIf { favorites.isEmpty() }) }
            }
        }
    }
    state.message?.let { Problem(it, state.failed, model) }
}

@Composable
private fun ListHeader(title: String, empty: String?, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineLarge)
        content()
        empty?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun GalleryHeader(state: FaceState, shown: List<GalleryFace>, model: FaceViewModel, onMore: () -> Unit) {
    ListHeader("Gallery", null) {
        if (state.gallery.isNotEmpty()) {
            ChipRow {
                val links = shown.count { it.isLink }
                SourceChip("Open source (${shown.size - links})", !state.showLinks) { model.showLinks(false) }
                SourceChip("Community ($links)", state.showLinks) { model.showLinks(true) }
                AssistChip(
                    onMore, { Text("More") }, leadingIcon = { Icon(painterResource(R.drawable.ic_add), null, Modifier.size(18.dp)) },
                    colors = MaterialTheme.colorScheme.onSurfaceVariant.let { AssistChipDefaults.assistChipColors(labelColor = it, leadingIconContentColor = it) },
                )
            }
        }
        if (state.galleryLoading && state.gallery.isEmpty()) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(top = 48.dp))
        }
        state.galleryProblem?.let {
            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = model::loadGallery, modifier = Modifier.fillMaxWidth()) { Text("Try again") }
        }
    }
}

@Composable
private fun SourceChip(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected, onClick, { Text(label, if (selected) Modifier else Modifier.closerEdges()) },
    leadingIcon = if (selected) ({ Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp)) }) else null,
)

/** The design has a little less room around the words than Material's chips. */
private fun Modifier.closerEdges() = layout { measurable, constraints ->
    val text = measurable.measure(constraints)
    val less = 3.dp.roundToPx()
    layout(text.width - 2 * less, text.height) { text.place(-less, 0) }
}

/** Takes the place of the title. */
@Composable
private fun SearchField(text: String, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        text, onChange, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
        placeholder = { Text("Search faces") },
        trailingIcon = if (text.isEmpty()) null else ({ IconButton(onClick = { onChange("") }) { Icon(painterResource(R.drawable.ic_close), "Clear") } }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
    )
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
        Text("Create", Modifier.fillMaxWidth().padding(top = 8.dp), style = MaterialTheme.typography.headlineLarge)
        WatchPicture(null, Modifier.fillMaxWidth(0.6f).padding(vertical = 16.dp))
        Button(
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Choose image or GIF") }
        OutlinedButton(onClick = model::startEmpty, modifier = Modifier.fillMaxWidth()) { Text("Start empty") }
    }
}

/** Asks before a face leaves My Items, wherever that was chosen. */
@Composable
fun RemoveDialog(face: GalleryFace, model: FaceViewModel, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Remove ${face.name}?") },
        text = { Text(if (face.isMade) "It stays on your watch, but you can't edit it again." else "It stays on your watch.") },
        confirmButton = { TextButton(onClick = { onClose(); model.removeFromItems(face.id) }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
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

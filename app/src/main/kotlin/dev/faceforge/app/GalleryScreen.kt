package dev.faceforge.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The home screen: ready-made faces from other makers, and the way to make one from a screenshot. */
@Composable
fun GalleryScreen(state: FaceState, model: FaceViewModel, grid: LazyGridState, onSettings: () -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) model.open(uri)
    }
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
    Scaffold(topBar = { MainBar(onSettings) }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets)) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = grid,
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Make a face from a screenshot") }
                        OutlinedButton(onClick = { askSource = true }, modifier = Modifier.fillMaxWidth()) { Text("Install a downloaded face") }
                        Text("Watch face gallery", style = MaterialTheme.typography.headlineMedium)
                        if (state.gallery.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val links = state.gallery.count { it.isLink }
                                FilterChip(!state.showLinks, { model.showLinks(false) }, { Text("Open source (${state.gallery.size - links})") })
                                FilterChip(state.showLinks, { model.showLinks(true) }, { Text("Community (${links})") })
                            }
                            Text(
                                if (state.showLinks) "Free faces for the ${model.spec.name} from amazfitwatchfaces.com. Tap one to download it from the site and install it."
                                else "Free faces for the ${model.spec.name}, shared by their makers. Tap one to install it.",
                            )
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
                items(state.gallery.filter { it.isLink == state.showLinks }, key = { it.id }) { face -> FaceCard(face, model) }
            }
            state.message?.let { Problem(it, state.failed, model) }
            state.busy?.let { BusyOverlay(it) }
        }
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

@Composable
private fun FaceCard(face: GalleryFace, model: FaceViewModel) {
    val picture by produceState(model.previews[face.id], face) { if (value == null) value = model.preview(face) }
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable { model.choose(face) }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
            picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
        }
        Text(
            face.name, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text("by ${face.author}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

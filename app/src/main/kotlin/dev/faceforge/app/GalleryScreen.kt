package dev.faceforge.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Ready-made faces from other makers. Tapping one downloads it and opens the usual install screen. */
@Composable
fun GalleryScreen(state: FaceState, model: FaceViewModel, grid: LazyGridState, onSettings: () -> Unit) {
    Scaffold(topBar = { MainBar(onSettings) }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets)) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(140.dp),
                state = grid,
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Watch face gallery", style = MaterialTheme.typography.headlineMedium)
                        if (state.gallery.isNotEmpty()) {
                            Text("${state.gallery.size} free faces for the ${model.spec.name}, shared by their makers. Tap one to install it.")
                        }
                        state.message?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
                        if (state.gallery.isEmpty() && state.busy == null) {
                            OutlinedButton(onClick = model::openGallery, modifier = Modifier.fillMaxWidth()) { Text("Try again") }
                        }
                    }
                }
                items(state.gallery, key = { it.id }) { face -> FaceCard(face, model) }
            }
            state.busy?.let { BusyOverlay(it) }
        }
    }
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

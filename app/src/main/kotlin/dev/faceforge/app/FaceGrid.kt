package dev.faceforge.app

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Faces in rows of two or three, under an optional [header]. */
@Composable
fun FaceGrid(
    faces: List<GalleryFace>,
    favorites: List<GalleryFace>,
    columns: Int,
    grid: LazyGridState,
    space: PaddingValues,
    model: FaceViewModel,
    onOpen: (GalleryFace) -> Unit,
    header: @Composable () -> Unit,
) {
    val hearts = favorites.mapTo(HashSet()) { it.id }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        state = grid,
        contentPadding = PaddingValues(12.dp, space.calculateTopPadding() + 12.dp, 12.dp, space.calculateBottomPadding() + 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { header() }
        items(faces, key = { it.id }) { face ->
            val picture by produceState(model.previews[face.id], face) { if (value == null) value = model.preview(face) }
            if (columns == 2) WideCard(face, picture, face.id in hearts, { onOpen(face) }) { model.library.toggleFavorite(face) }
            else SmallCard(face, picture) { onOpen(face) }
        }
    }
}

/** Two in a row: a large picture with a heart on it. */
@Composable
private fun WideCard(face: GalleryFace, picture: Bitmap?, favorite: Boolean, onOpen: () -> Unit, onFavorite: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Column(Modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable(onClick = onOpen)) {
        Box(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)) {
            WatchPicture(picture, Modifier.padding(14.dp))
            if (face.source.isNotEmpty()) HeartButton(favorite, onFavorite, Modifier.align(Alignment.BottomEnd).padding(10.dp), 48.dp)
        }
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 18.dp)) {
            Text(face.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(face.credit, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Three in a row: too small for a heart, which is on the face's own page. */
@Composable
private fun SmallCard(face: GalleryFace, picture: Bitmap?, onOpen: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable(onClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WatchPicture(picture)
        Text(
            face.name, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            face.credit, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun HeartButton(favorite: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 56.dp) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, modifier = modifier.size(size), shape = CircleShape, shadowElevation = 3.dp,
        color = if (favorite) colors.primaryContainer else colors.secondaryContainer,
        contentColor = if (favorite) colors.onPrimaryContainer else colors.onSecondaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(if (favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart),
                if (favorite) "Remove from Favorites" else "Add to Favorites",
            )
        }
    }
}

/** A face shown in the case of a watch. */
@Composable
fun WatchPicture(picture: Bitmap?, modifier: Modifier = Modifier, description: String? = null) {
    Box(
        modifier.fillMaxWidth().aspectRatio(1f).drawBehind {
            val width = size.width
            val crown = Size(width * 0.05f, width * 0.1f)
            drawRoundRect(Color(0xFF26272A), Offset(width - crown.width, (size.height - crown.height) / 2), crown, CornerRadius(crown.width / 2))
            val radius = width * 0.48f
            drawCircle(Brush.verticalGradient(listOf(Color(0xFF45474B), Color(0xFF1B1C1E))), radius)
            drawCircle(Color(0xFF0B0B0C), radius * 0.94f)
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize(0.88f).clip(CircleShape), contentAlignment = Alignment.Center) {
            if (picture != null) Image(picture.asImageBitmap(), description, Modifier.fillMaxSize())
            else Icon(painterResource(R.drawable.ic_gallery), null, Modifier.fillMaxSize(0.3f), tint = Color(0xFF5A5D66))
        }
    }
}

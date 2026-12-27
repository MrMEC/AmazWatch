package dev.faceforge.app

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

private val WIDE_PADDING = 16.dp
private val SMALL_PADDING = 8.dp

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
    actions: ((GalleryFace) -> List<FaceAction>)? = null,
    header: @Composable () -> Unit,
) {
    val hearts = favorites.mapTo(HashSet()) { it.id }
    val gap = if (columns == 2) 16.dp else 8.dp
    val measurer = rememberTextMeasurer()
    val nameStyle = if (columns == 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall
    val nameWidth = with(LocalDensity.current) {
        val card = (LocalConfiguration.current.screenWidthDp.dp - 32.dp - gap * (columns - 1)) / columns
        (card - (if (columns == 2) WIDE_PADDING else SMALL_PADDING) * 2).toPx()
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        state = grid,
        contentPadding = PaddingValues(16.dp, space.calculateTopPadding() + 16.dp, 16.dp, space.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { header() }
        itemsIndexed(faces, key = { _, face -> face.id }) { index, face ->
            // Cards beside each other stay equally tall when only one of the names needs a second line.
            val names = faces.subList(index - index % columns, min(faces.size, index - index % columns + columns)).map { it.name }
            val lines = remember(names, nameWidth, nameStyle) {
                if (names.any { measurer.measure(it, nameStyle, maxLines = 1, softWrap = false).size.width > nameWidth }) 2 else 1
            }
            val picture by produceState(model.previews[face.id], face) { if (value == null) value = model.preview(face) }
            if (columns == 2) WideCard(face, picture, face.id in hearts, lines, model, actions) { onOpen(face) }
            else SmallCard(face, picture, lines, actions) { onOpen(face) }
        }
    }
}

/** Two in a row: a large picture with a heart on it. */
@Composable
private fun WideCard(
    face: GalleryFace, picture: Bitmap?, favorite: Boolean, nameLines: Int, model: FaceViewModel, actions: ((GalleryFace) -> List<FaceAction>)?, onOpen: () -> Unit,
) {
    Card(onOpen, shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Box {
                WatchPicture(picture, Modifier.padding(18.dp))
                if (face.source.isNotEmpty()) {
                    HeartButton(favorite, { model.library.toggleFavorite(face) }, Modifier.align(Alignment.BottomEnd).padding(16.dp).size(48.dp))
                }
            }
        }
        Column(Modifier.padding(horizontal = WIDE_PADDING, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(face.name, style = MaterialTheme.typography.titleMedium, minLines = nameLines, maxLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (face.author.isNotEmpty()) MakerPicture(face, model)
                Text(
                    face.credit, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        CardActions(face, actions)
    }
}

/** Something to do with a face, as an icon on its card. */
class FaceAction(val label: String, @DrawableRes val icon: Int, val onClick: () -> Unit)

/** A row of icons at the bottom of a card. They share its width, because three of full size do not fit on a small card. */
@Composable
private fun CardActions(face: GalleryFace, actions: ((GalleryFace) -> List<FaceAction>)?) {
    if (actions == null) return
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            actions(face).forEach { action ->
                IconButton(action.onClick, Modifier.weight(1f).height(48.dp)) { Icon(painterResource(action.icon), "${action.label} ${face.name}") }
            }
        }
    }
}

/** The maker's picture, or the first letter of the name. */
@Composable
private fun MakerPicture(face: GalleryFace, model: FaceViewModel) {
    val picture by produceState(model.avatars[face.author], face) { if (value == null) value = model.avatar(face) }
    val size = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() } + 4.dp // the letter has to fit
    Surface(Modifier.padding(end = 8.dp).size(size), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        val shown = picture
        if (shown != null) Image(shown.asImageBitmap(), null, Modifier.fillMaxSize())
        else Box(Modifier.clearAndSetSemantics { }, contentAlignment = Alignment.Center) { Text(face.author.take(1).uppercase(), style = MaterialTheme.typography.labelSmall) }
    }
}

/** Three in a row: too small for a heart, which is on the face's own page. */
@Composable
private fun SmallCard(face: GalleryFace, picture: Bitmap?, nameLines: Int, actions: ((GalleryFace) -> List<FaceAction>)?, onOpen: () -> Unit) {
    Card(onOpen, shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(horizontal = SMALL_PADDING, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            WatchPicture(picture)
            Text(face.name, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, minLines = nameLines, maxLines = 2)
            Text(
                face.credit, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        CardActions(face, actions)
    }
}

@Composable
fun HeartButton(favorite: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SmallFloatingActionButton(
        onClick, modifier, CircleShape,
        containerColor = if (favorite) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        elevation = FloatingActionButtonDefaults.loweredElevation(),
    ) {
        Icon(
            painterResource(if (favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart),
            if (favorite) "Remove from Favorites" else "Add to Favorites",
        )
    }
}

/** A face shown in the case of a watch: a [picture], or [live] in its place. */
@Composable
fun WatchPicture(picture: Bitmap?, modifier: Modifier = Modifier, description: String? = null, live: (@Composable () -> Unit)? = null) {
    Box(
        modifier.fillMaxWidth().aspectRatio(1f).drawBehind {
            val width = size.width
            val crown = Size(width * 0.05f, width * 0.1f)
            drawRoundRect(Color(0xFF26272A), Offset(width - crown.width, (size.height - crown.height) / 2), crown, CornerRadius(crown.width / 2))
            val radius = width * 0.48f
            drawCircle(Color(0xFF30323A), radius)
            drawCircle(Color(0xFF0B0B0C), radius * 0.96f)
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize(0.91f).clip(CircleShape), contentAlignment = Alignment.Center) {
            if (live != null) live()
            else if (picture != null) Image(picture.asImageBitmap(), description, Modifier.fillMaxSize())
            else Icon(painterResource(R.drawable.ic_gallery), null, Modifier.fillMaxSize(0.3f), tint = Color(0xFF5A5D66))
        }
    }
}

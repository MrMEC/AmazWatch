package dev.faceforge.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.faceforge.core.Align
import dev.faceforge.core.AnalogHands
import dev.faceforge.core.CaptionStyle
import dev.faceforge.core.City
import dev.faceforge.core.Clip
import dev.faceforge.core.ComplicationKind
import dev.faceforge.core.Cutout
import dev.faceforge.core.DatePattern
import dev.faceforge.core.FontStyle
import dev.faceforge.core.HandPicture
import dev.faceforge.core.HandPose
import dev.faceforge.core.Mask
import dev.faceforge.core.Meter
import dev.faceforge.core.MeterShape
import dev.faceforge.core.RgbaImage
import dev.faceforge.core.Shape
import dev.faceforge.core.ShapeKind
import dev.faceforge.core.TextElement
import dev.faceforge.core.TouchTarget
import dev.faceforge.core.WatchApp
import dev.faceforge.core.WatchfaceLayout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.delay

/** Crop a screenshot to the round panel, then correct what was detected. */
@Composable
fun ScreenshotImporterScreen(state: FaceState, model: FaceViewModel, onSettings: () -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) model.open(uri)
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val editing = state.step != Step.CROP && state.picking == null
    var askAi by remember { mutableStateOf(false) }
    // Kept here, so they stay while a hand is selected in the picture.
    val empty = state.layout.layers.isEmpty() && state.layout.backdrop?.isSource == true
    val facePage = rememberSaveable(state.croppedBitmap != null) { mutableStateOf(if (empty) Page.ADD else Page.FACE) }
    val group = rememberSaveable { mutableStateOf(AddGroup.VALUES) }

    // Back closes the panel of a part before it leaves the editor.
    val closesPart = editing && state.panel != null
    BackHandler(enabled = closesPart && state.busy == null) { model.select(null) }
    AppFrame(
        onBack = { if (closesPart) model.select(null) else model.back() },
        title = {
            val title = if (state.step == Step.CROP) "Fit to circle" else if (state.picking != null) "Select ${state.picking.part.label.lowercase()}" else "Edit face"
            Text(title, maxLines = 1)
        },
        actions = {
            if (editing) {
                TextButton(onClick = model::preview, enabled = state.hasFace) { Text("Preview", maxLines = 1) }
                Button(onClick = model::build, enabled = state.hasFace, contentPadding = PaddingValues(horizontal = 16.dp)) { Text("Build", maxLines = 1) }
            }
            ProfileMenu(listOfNotNull(if (editing) MenuEntry("Detect with AI") { askAi = true } else null, MenuEntry("Settings", onSettings)))
        },
        fixed = true,
    ) { space ->
        Box(Modifier.fillMaxSize()) {
            if (state.step == Step.CROP) CropStep(state, model, space, pick)
            else if (state.picking != null) PickStep(state, state.picking, model, space)
            else EditStep(state, model, space, facePage, group)
            if (!state.trouble) state.message?.let { message ->
                LaunchedEffect(message, state.busy) { if (state.busy == null) { delay(6000); model.say(null) } }
                Snackbar(Modifier.align(Alignment.BottomCenter).padding(space).padding(16.dp)) { Text(message) }
            }
        }
    }
    if (state.trouble) state.message?.let { Problem(it, null, model) }
    if (askAi) AiDialog(onDismiss = { askAi = false }) { key -> askAi = false; model.detectWithAi(key) }
}

/** The face stays in place while the controls below [head] scroll. They start at their top for every [page]. */
@Composable
private fun EditorFrame(space: PaddingValues, page: Any?, face: @Composable () -> Unit, head: @Composable () -> Unit = { }, controls: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(space).consumeWindowInsets(space).imePadding()) {
        // As wide as the page, but smaller while the keyboard is open.
        val side = minOf(maxWidth - 32.dp, maxHeight * 0.52f)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.padding(top = 8.dp).size(side).align(Alignment.CenterHorizontally)) { face() }
            head()
            key(page) {
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp), content = controls,
                )
            }
        }
    }
}

/** Android slows Bluetooth and background work down once the screen goes dark. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
fun BusyOverlay(label: String, progress: Float? = null) {
    KeepScreenOn()
    Box(
        // Consume touches so nothing can change underneath.
        Modifier.fillMaxSize().background(Color(0xCC000000)).pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (progress == null) CircularProgressIndicator()
            else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(0.7f))
            Text(label, Modifier.padding(horizontal = 32.dp), color = Color.White, textAlign = TextAlign.Center)
        }
    }
}

// ------------------------------------------------------------------------------------- crop

@Composable
private fun CropStep(state: FaceState, model: FaceViewModel, space: PaddingValues, pick: () -> Unit) {
    val film = state.fitting ?: state.photo ?: return
    val photo = film.first
    val time = animationTime(film.moves)
    var crop by remember(photo) { mutableStateOf(CropTransform()) }
    var window by remember { mutableFloatStateOf(0f) }
    val rotate by model.preferences.rotate.collectAsStateWithLifecycle()

    EditorFrame(space, null, face = { Canvas(
        Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds().background(Color.Black)
            .onSizeChanged { window = it.width.toFloat() }
            .pointerInput(photo, rotate) {
                detectTransformGestures { centroid, pan, zoom, twist ->
                    val rotation = if (rotate) twist else 0f
                    // Zoom and rotate around the fingers, not around the middle of the picture.
                    val cx = centroid.x - size.width / 2f
                    val cy = centroid.y - size.height / 2f
                    val scale = (crop.scale * zoom).coerceIn(0.3f, 12f)
                    val k = scale / crop.scale
                    val rad = rotation * PI.toFloat() / 180f
                    val ox = (crop.dx - cx) * k
                    val oy = (crop.dy - cy) * k
                    crop = CropTransform(
                        scale = scale,
                        rotation = crop.rotation + rotation,
                        dx = ox * cos(rad) - oy * sin(rad) + cx + pan.x,
                        dy = ox * sin(rad) + oy * cos(rad) + cy + pan.y,
                    )
                }
            },
    ) {
        val matrix = crop.matrix(photo, size.width)
        drawIntoCanvas { it.nativeCanvas.drawBitmap(film.at(time.value), matrix, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)) }
        val shade = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            addOval(Rect(Offset.Zero, size))
        }
        drawPath(shade, Color(0xB3000000))
        drawCircle(Color.White, radius = size.width / 2 - 1.dp.toPx(), style = Stroke(1.dp.toPx()))
        // Crosshair: put the middle of the dial here, or the hands will wobble.
        val c = size.width / 2
        val arm = 12.dp.toPx()
        drawLine(Color.White, Offset(c - arm, c), Offset(c + arm, c), 1.dp.toPx())
        drawLine(Color.White, Offset(c, c - arm), Offset(c, c + arm), 1.dp.toPx())
    } }) {
    Text(if (rotate) "Drag, pinch or twist" else "Drag or pinch", color = MaterialTheme.colorScheme.onSurfaceVariant)
    LabelledSwitch("Rotate when pinching", rotate, model.preferences::setRotate)
    Button(
        onClick = { model.confirmCrop(crop, window) },
        enabled = window > 0f,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (state.fitting != null) "Use as background" else "Detect parts") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { crop = CropTransform() }) { Text("Reset") }
        if (state.fitting == null) TextButton(onClick = pick) { Text("Choose another") }
    }
    }
}

// ------------------------------------------------------------------------------------- edit

/** The tabs below the face: the first three are about the whole face, the others about the selected part. */
private enum class Page(val label: String) {
    FACE("Face"), ADD("Add"), LAYERS("Layers"), STYLE("Style"), OPTIONS("Options"), VALUES("Values"), OPENS("Opens"), POSITION("Position")
}

private val FACE_PAGES = listOf(Page.FACE, Page.ADD, Page.LAYERS)

/** What the area below the face shows for the selected part. */
private class Panel(val title: String, val guess: Boolean, val pages: List<Page>)

/** Null while nothing is selected. */
private val FaceState.panel: Panel?
    get() = when (val s = selection) {
        null -> null
        is Selection.Text -> layout.texts.firstOrNull { it.id == s.id }?.let { text ->
            val pages = listOf(Page.STYLE, Page.OPTIONS, Page.POSITION)
            // Words are typed before they are styled.
            Panel(text.label, text.confidence < 0.6f, if (text.kind == ComplicationKind.TEXT) listOf(Page.OPTIONS, Page.STYLE, Page.POSITION) else if (text.hasOptions) pages else pages - Page.OPTIONS)
        }
        is Selection.Bar -> layout.meters.firstOrNull { it.id == s.id }?.let { Panel("Progress bar", it.confidence < 0.6f, listOf(Page.OPTIONS)) }
        is Selection.Target -> layout.targets.firstOrNull { it.id == s.id }?.let { target ->
            Panel(target.label, false, if (target.app == null) listOf(Page.VALUES, Page.OPENS, Page.POSITION) else listOf(Page.OPENS, Page.POSITION))
        }
        is Selection.Image -> layout.images.firstOrNull { it.id == s.id }?.let {
            Panel(it.label, false, if (it.shape == null) listOf(Page.OPTIONS, Page.POSITION) else listOfNotNull(Page.STYLE, Page.OPTIONS.takeIf { layout.cycles.isNotEmpty() }, Page.POSITION))
        }
        is Selection.Hand -> layout.hands?.pose(s.part)?.let { Panel(s.part.label, false, listOf(Page.STYLE, Page.OPTIONS, Page.POSITION)) }
    }

private val TextElement.hasOptions
    get() = hasHours || takesCaption || kind?.isTemperature == true ||
        kind in setOf(ComplicationKind.TEXT, ComplicationKind.BATTERY, ComplicationKind.DATE, ComplicationKind.WEEK, ComplicationKind.SECOND_TIME)

@Composable
private fun EditStep(state: FaceState, model: FaceViewModel, space: PaddingValues, facePage: MutableState<Page>, group: MutableState<AddGroup>) {
    val addPicture = picturePicker(model)
    val panel = state.panel
    // Stays while going from part to part, so several can be styled or moved in a row.
    var partPage by remember(panel == null) { mutableStateOf<Page?>(null) }
    val pages = panel?.pages ?: FACE_PAGES
    val page = if (panel == null) facePage.value else partPage?.takeIf { it in pages } ?: pages.first()

    EditorFrame(
        space, state.selection to page,
        face = { LayoutCanvas(state, model) },
        head = {
            if (panel != null) PartTitle(panel, model)
            if (pages.size > 1) PageTabs(pages, page) { if (panel == null) facePage.value = it else partPage = it } else HorizontalDivider()
        },
    ) {
        when (page) {
            Page.FACE -> FacePage(state, model)
            Page.ADD -> AddPage(state, model, group, addPicture)
            Page.LAYERS -> LayersPage(state, model)
            else -> PartPage(state, page, model, addPicture)
        }
    }
    state.live?.let { PreviewSheet(it, model::closePreview) }
    if (state.leaving) SaveDialog(model)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageTabs(pages: List<Page>, page: Page, onPick: (Page) -> Unit) {
    PrimaryTabRow(pages.indexOf(page), containerColor = Color.Transparent) {
        pages.forEach { Tab(it == page, { onPick(it) }, text = { Text(it.label, maxLines = 1) }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun PartTitle(panel: Panel, model: FaceViewModel) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { model.select(null) }) { Icon(painterResource(R.drawable.ic_close), "Close") }
        Text(panel.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
        if (panel.guess) Text("Best guess", Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.primary, maxLines = 1)
        IconButton(onClick = model::deleteSelection) { Icon(painterResource(R.drawable.ic_delete), "Delete") }
    }
}

/** Everything that is about the face as a whole. */
@Composable
private fun FacePage(state: FaceState, model: FaceViewModel) {
    FaceFont(state, model)
    state.layout.texts.firstOrNull { it.hasHours }?.let { LeadingZeroSwitch(it, model) }
    LabelledSwitch("Always-on display", state.layout.alwaysOnDisplay, model::setAlwaysOn)
    if (state.layout.canFlip) {
        LabelledSwitch("Flip from 12:00 to 6:00", state.layout.flipByTime, model::setFlipByTime)
        if (state.layout.flipByTime) LabelledSwitch("Flip background", state.layout.flipBackground, model::setFlipBackground)
    }
    OutlinedTextField(
        value = state.layout.name, onValueChange = model::rename, label = { Text("Name on the watch") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SaveDialog(model: FaceViewModel) = AlertDialog(
    onDismissRequest = model::stay,
    title = { Text("Save changes?") },
    text = { Text("The face will be in My Faces.") },
    confirmButton = { TextButton(onClick = model::saveAndLeave) { Text("Save") } },
    dismissButton = {
        Row {
            TextButton(onClick = model::stay) { Text("Cancel") }
            TextButton(onClick = model::leaveWithoutSaving) { Text("Discard") }
        }
    },
)

@Composable
private fun AiDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var key by remember { mutableStateOf("") } // memory only, never written to disk
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Detect with AI") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sends the picture to Anthropic, billed to your API key. Replaces the current parts.")
                OutlinedTextField(key, { key = it }, label = { Text("API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(key) }, enabled = key.isNotBlank()) { Text("Send picture") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ------------------------------------------------------------------------------------- select a hand

@Composable
private fun PickStep(state: FaceState, picking: Picking, model: FaceViewModel, space: PaddingValues) {
    val picture = state.croppedBitmap ?: return
    val image = remember(picture) { picture.asImageBitmap() }
    val chosen = picking.steps.last()
    val overlay = remember(chosen) { chosen.overlay() }
    val screen = model.spec.screenSize
    var zoom by remember { mutableFloatStateOf(1f) }
    var corner by remember { mutableStateOf(Offset.Zero) } // top left of what shows, in watch pixels

    EditorFrame(space, null, face = { Canvas(
        Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds().background(Color.Black)
            .pointerInput(Unit) {
                awaitEachGesture {
                    fun at(p: Offset) = corner + p / (size.width.toFloat() / screen * zoom)
                    val down = awaitFirstDown()
                    down.consume()
                    var moving = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers > 1 || (event.changes.first().position - down.position).getDistance() > viewConfiguration.touchSlop) moving = true
                        if (moving && fingers > 0) {
                            val middle = event.calculateCentroid()
                            val held = at(middle - event.calculatePan())
                            zoom = (zoom * event.calculateZoom()).coerceIn(1f, 6f)
                            val scale = size.width.toFloat() / screen * zoom
                            val room = screen - screen / zoom
                            corner = (held - middle / scale).let { Offset(it.x.coerceIn(0f, room), it.y.coerceIn(0f, room)) }
                        }
                        event.changes.forEach { it.consume() }
                        if (fingers == 0) break
                    }
                    if (!moving) at(down.position).let { model.pick(it.x.toInt(), it.y.toInt()) }
                }
            },
    ) {
        val scale = size.width / screen * zoom
        val from = IntOffset((-corner.x * scale).roundToInt(), (-corner.y * scale).roundToInt())
        val whole = (screen * scale).roundToInt().let { IntSize(it, it) }
        drawImage(image, dstOffset = from, dstSize = whole)
        drawImage(overlay, dstOffset = from, dstSize = whole, alpha = 0.6f, colorFilter = ColorFilter.tint(SELECTED))
    } }) {
    Text("Tap the hand, then any part it missed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(picking.adding, { model.setPickAdding(true) }, { Text("Add") })
        FilterChip(!picking.adding, { model.setPickAdding(false) }, { Text("Remove") })
        Spacer(Modifier.weight(1f))
        TextButton(onClick = model::undoPick, enabled = picking.steps.size > 1) { Text("Undo") }
    }
    Text("Tolerance ${picking.tolerance}")
    Slider(picking.tolerance.toFloat(), { model.setTolerance(it.roundToInt()) }, valueRange = 4f..100f)
    Button(onClick = model::finishPicking, enabled = chosen.bits.any { it }, modifier = Modifier.fillMaxWidth()) { Text("Use as ${picking.part.label.lowercase()}") }
    TextButton(onClick = model::back) { Text("Cancel") }
    }
}

private enum class Grab { MOVE, RESIZE, HAND_TIP }

@Composable
private fun LayoutCanvas(whole: FaceState, model: FaceViewModel) {
    val state = remember(whole) { whole.copy(layout = whole.visible) }
    val picture = state.croppedBitmap ?: return
    val image = remember(picture) { picture.asImageBitmap() }
    val shapes = HandPart.entries.mapNotNull { part -> state.layout.hands?.pose(part)?.cut?.let { part to it } }
    val cuts = remember(shapes) { shapes.map { (part, cut) -> part to cut.pixels.overlay() } }
    val current by rememberUpdatedState(state)
    val measurer = rememberTextMeasurer()
    val labelSize = MaterialTheme.typography.labelSmall.fontSize
    val screen = model.spec.screenSize
    val clips = remember { mutableMapOf<Clip, List<ImageBitmap>>() }
    clips.keys.retainAll(state.layout.images.map { it.clip }.toSet()) // a shape gets a new one with every change
    val time = animationTime(state.layout.backdrop.let { it != null && it.frames.size > 1 } || state.layout.images.any { it.clip.moves })

    Canvas(
        Modifier.fillMaxWidth().aspectRatio(1f).background(Color.Black, CircleShape).clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures { p ->
                    val scale = size.width.toFloat() / screen
                    model.select(hit(current, p / scale, 24.dp.toPx() / scale, moving = false)?.first)
                }
            }
            .pointerInput(Unit) {
                var grab: Pair<Selection, Grab>? = null
                var position = Offset.Zero
                var startElement: TextElement? = null
                var startImage = dev.faceforge.core.Box(0, 0, 1, 1)
                var startShape: Shape? = null
                var startTarget: TouchTarget? = null
                var startPoint = Offset.Zero
                detectDragGestures(
                    onDragStart = { p ->
                        val scale = size.width.toFloat() / screen
                        position = p / scale
                        startPoint = position
                        grab = hit(current, position, 24.dp.toPx() / scale, moving = true)
                        val selection = grab?.first
                        startElement = (selection as? Selection.Text)?.let { s -> current.layout.texts.firstOrNull { it.id == s.id } }
                        (selection as? Selection.Image)?.let { s -> current.layout.images.firstOrNull { it.id == s.id } }?.let { startImage = it.box; startShape = it.shape }
                        startTarget = (selection as? Selection.Target)?.let { s -> current.layout.targets.firstOrNull { it.id == s.id } }
                        model.select(selection)
                    },
                ) { change, amount ->
                    val (selection, how) = grab ?: return@detectDragGestures
                    change.consume()
                    position += amount / (size.width.toFloat() / screen)
                    // Work from the starting box so rounding to whole pixels never accumulates.
                    val moved = position - startPoint
                    when (selection) {
                        is Selection.Bar -> Unit // stays where the picture has it
                        is Selection.Image -> startImage.let { start ->
                            val shape = startShape
                            if (how == Grab.RESIZE && shape != null) {
                                // A turned shape keeps its proportions, because its sides don't follow the finger.
                                val grow = max((start.w + moved.x) / start.w, (start.h + moved.y) / start.h).coerceAtLeast(0f)
                                model.changeShape(selection.id, { box -> start.x + box.w / 2 to start.y + box.h / 2 }) {
                                    if (shape.turn % 180 == 0) it.copy(width = shape.width + moved.x.roundToInt(), height = shape.height + moved.y.roundToInt())
                                    else it.copy(width = (shape.width * grow).roundToInt(), height = (shape.height * grow).roundToInt())
                                }
                            } else if (how == Grab.RESIZE) {
                                val wider = max(moved.x, moved.y * start.w / start.h).roundToInt()
                                val w = (start.w + wider).coerceAtLeast(16)
                                // The opposite corner stays where it is.
                                model.placeImage(selection.id, w, start.x + w / 2, start.y + (w * start.h / start.w) / 2)
                            } else model.placeImage(selection.id, start.w, start.centerX + moved.x.roundToInt(), start.centerY + moved.y.roundToInt())
                        }
                        is Selection.Text -> startElement?.let { start ->
                            model.updateText(selection.id) { it.copy(box = start.box.dragged(how, moved)) }
                        }
                        is Selection.Target -> startTarget?.let { start ->
                            model.updateTarget(selection.id) { it.copy(box = start.box.dragged(how, moved)) }
                        }
                        is Selection.Hand -> {
                            if (how != Grab.HAND_TIP) return@detectDragGestures
                            val hands = current.layout.hands ?: return@detectDragGestures
                            val pose = hands.pose(selection.part) ?: return@detectDragGestures
                            val dx = position.x - hands.centerX
                            val dy = position.y - hands.centerY
                            model.setHand(
                                selection.part,
                                pose.copy(
                                    angle = (atan2(dx, -dy) * 180.0 / PI).mod(360.0),
                                    length = hypot(dx, dy).roundToInt().coerceIn(20, screen / 2),
                                ),
                            )
                        }
                    }
                }
            },
    ) {
        val scale = size.width / screen
        if (state.layout.isComposed) {
            state.parts?.let { drawParts(state.layout, it, time.value, scale) { clip -> clips.getOrPut(clip) { clip.frames.map { f -> f.toBitmap().asImageBitmap() } } } }
            drawTargets(state.layout, state.selection, scale, measurer, labelSize)
            drawSelected(state.layout, state.selection, scale)
            return@Canvas
        }
        clipPath(Path().apply { addOval(Rect(Offset.Zero, size)) }) { drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt())) }
        state.layout.meters.forEach { drawMeter(it.shape, state.selection == Selection.Bar(it.id), scale) }
        cuts.forEach { (part, shape) ->
            val color = if (state.selection == Selection.Hand(part)) SELECTED else NORMAL
            drawImage(shape, dstSize = IntSize(size.width.toInt(), size.height.toInt()), alpha = 0.6f, colorFilter = ColorFilter.tint(color))
        }
        state.layout.hands?.let { drawHands(it, state.selection, scale) }
        state.layout.texts.forEach { drawText(it, state.selection == Selection.Text(it.id), scale) }
        drawTargets(state.layout, state.selection, scale, measurer, labelSize)
    }
}

private fun dev.faceforge.core.Box.dragged(how: Grab, by: Offset) =
    if (how == Grab.RESIZE) copy(w = w + by.x.roundToInt(), h = h + by.y.roundToInt()) else copy(x = x + by.x.roundToInt(), y = y + by.y.roundToInt())

/** Dashed, because the watch shows nothing there, with what a tap does. */
fun DrawScope.drawTargets(layout: WatchfaceLayout, selection: Selection?, scale: Float, measurer: TextMeasurer, labelSize: TextUnit) {
    layout.targets.sortedBy { it.app != null }.forEach { target -> drawBox(target.box, selection == Selection.Target(target.id), scale, dashed = true) }
    val taken = mutableListOf<Rect>()
    for (target in layout.targets) {
        val words = measurer.measure(target.label, TextStyle(Color.White, labelSize, FontWeight.Medium), maxLines = 1, softWrap = false)
        val pad = 4.dp.toPx()
        val area = Size(words.size.width + pad * 2, words.size.height.toFloat())
        // On an edge, but never off the round screen.
        fun on(edge: Int): Offset {
            val y = (edge * scale - area.height / 2).coerceIn(0f, max(0f, size.height - area.height))
            val radius = size.width / 2
            val rise = max(abs(y - radius), abs(y + area.height - radius)).coerceAtMost(radius)
            val room = max(0f, sqrt(radius * radius - rise * rise) - area.width / 2)
            return Offset((target.box.centerX * scale).coerceIn(radius - room, radius + room) - area.width / 2, y)
        }
        val at = on(target.box.y).takeIf { top -> taken.none { it.overlaps(Rect(top, area)) } } ?: on(target.box.y + target.box.h)
        taken += Rect(at, area)
        drawRoundRect(Color(0xE6202124), at, area, CornerRadius(pad))
        drawText(words, topLeft = at + Offset(pad, 0f))
    }
}

private val SELECTED = Color(0xFF7FD1C0)
private val NORMAL = Color(0xFFF2B872)

/**
 * Draws the face as the watch will, from the bottom layer to the top. With a [second], rings that count the seconds
 * follow it. While [flipped], pictures and hands are mirrored, and text and bars are not.
 */
fun DrawScope.drawParts(
    layout: WatchfaceLayout, parts: EditorParts, time: Float, scale: Float, pieces: Map<String, EditorParts.Piece> = parts.pieces, second: Float? = null, flipped: Boolean = false,
    pictures: (Clip) -> List<ImageBitmap>,
) {
    fun put(image: ImageBitmap, x: Int, y: Int, w: Int = image.width, h: Int = image.height) {
        val left = (x * scale).roundToInt()
        val top = (y * scale).roundToInt()
        drawImage(image, dstOffset = IntOffset(left, top), dstSize = IntSize(((x + w) * scale).roundToInt() - left, ((y + h) * scale).roundToInt() - top))
    }
    // Around the middle of the pixel that the hands turn on.
    val axis = Offset((layout.flipAxis(parts.background.width) + 1) / 2f * scale, 0f)
    fun facing(flip: Boolean, draw: DrawScope.() -> Unit) = if (flip) scale(-1f, 1f, axis, draw) else draw()
    clipPath(Path().apply { addOval(Rect(Offset.Zero, size)) }) {
        facing(flipped && layout.flipBackground) {
            put(parts.background, 0, 0)
            parts.motion?.let { put(it.at(time), it.x, it.y) }
        }
        for (id in layout.layers) {
            layout.images.firstOrNull { it.id == id }?.let { layer ->
                val frames = pictures(layer.clip)
                facing(flipped && layer.shape == null) { put(frames[(time * layer.clip.fps).toInt() % frames.size], layer.box.x, layer.box.y, layer.box.w, layer.box.h) }
            }
            val ring = layout.meters.firstOrNull { it.id == id && it.kind == null }
            val arc = ring?.shape as? MeterShape.Arc
            if (second != null && ring != null && arc != null && arc.stripes == 0) {
                val radius = arc.radius * scale
                drawArc(
                    Color(ring.lit), arc.start - 90f, arc.sweep * second / 60, false,
                    Offset(arc.centerX * scale - radius, arc.centerY * scale - radius), Size(radius * 2, radius * 2), style = Stroke(arc.width * scale),
                )
                continue
            }
            val piece = pieces[id] ?: continue
            val text = layout.texts.firstOrNull { it.id == id }
            val hands = layout.hands
            val pose = HandPart.entries.firstOrNull { it.layer == id }?.let { hands?.pose(it) }
            if (hands != null && pose != null) {
                rotate(pose.angle.toFloat(), Offset(hands.centerX * scale, hands.centerY * scale)) {
                    facing(flipped) { put(piece.at(0f), hands.centerX + piece.x, hands.centerY + piece.y) }
                }
                if (id == WatchfaceLayout.HOUR) parts.head?.let { facing(flipped && (layout.flipBackground || !parts.headInBackground)) { put(it.at(time), it.x, it.y) } }
            } else if (text != null) put(piece.at(0f), text.box.x + piece.x, text.box.y + piece.y)
            else put(piece.at(0f), piece.x, piece.y)
        }
    }
}

private fun DrawScope.drawSelected(layout: WatchfaceLayout, selection: Selection?, scale: Float) {
    when (selection) {
        null, is Selection.Target -> Unit
        is Selection.Text -> layout.texts.firstOrNull { it.id == selection.id }?.let { drawText(it, true, scale, fill = false) }
        is Selection.Image -> layout.images.firstOrNull { it.id == selection.id }?.let { drawBox(it.box, true, scale, fill = false) }
        is Selection.Bar -> layout.meters.firstOrNull { it.id == selection.id }?.let { drawMeter(it.shape, true, scale) }
        is Selection.Hand -> layout.hands?.let { hands ->
            val pose = hands.pose(selection.part) ?: return
            val center = Offset(hands.centerX * scale, hands.centerY * scale)
            drawLine(SELECTED, center, hands.tip(pose) * scale, 1.5.dp.toPx())
            drawCircle(SELECTED, 7.dp.toPx(), hands.tip(pose) * scale)
            drawCircle(Color.White, 4.dp.toPx(), center, style = Stroke(1.5.dp.toPx()))
        }
    }
}

/** Its box, turned along with a text that runs along a circle. */
private fun DrawScope.drawText(text: TextElement, selected: Boolean, scale: Float, fill: Boolean = true) =
    rotate(text.curve?.turn(text.box)?.toFloat() ?: 0f, Offset(text.box.x + text.box.w / 2f, text.box.y + text.box.h / 2f) * scale) { drawBox(text.box, selected, scale, fill) }

/** Where a finger is on the box as it lies before it is turned. */
private fun TextElement.untwisted(p: Offset): Offset {
    val turn = -(curve?.turn(box) ?: return p) * PI / 180
    val from = p - Offset(box.x + box.w / 2f, box.y + box.h / 2f)
    return p - from + Offset((from.x * cos(turn) - from.y * sin(turn)).toFloat(), (from.x * sin(turn) + from.y * cos(turn)).toFloat())
}

private fun DrawScope.drawBox(box: dev.faceforge.core.Box, selected: Boolean, scale: Float, fill: Boolean = true, dashed: Boolean = false) {
    val color = if (selected) SELECTED else NORMAL
    val topLeft = Offset(box.x * scale, box.y * scale)
    val area = Size(box.w * scale, box.h * scale)
    if (fill) drawRect(color.copy(alpha = 0.18f), topLeft, area)
    val dashes = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null
    drawRect(color, topLeft, area, style = Stroke(if (selected) 2.5.dp.toPx() else 1.5.dp.toPx(), pathEffect = dashes))
    if (selected) drawCircle(color, 7.dp.toPx(), topLeft + Offset(area.width, area.height))
}

private fun DrawScope.drawMeter(shape: MeterShape, selected: Boolean, scale: Float) {
    val color = if (selected) SELECTED else NORMAL
    val stroke = Stroke(if (selected) 2.5.dp.toPx() else 1.5.dp.toPx())
    if (shape is MeterShape.Arc) {
        for (edge in listOf(-1, 1)) {
            val radius = (shape.radius + edge * (shape.width / 2f + 2)) * scale
            drawArc(
                color, shape.start - 90f, shape.sweep.toFloat(), false,
                Offset(shape.centerX * scale - radius, shape.centerY * scale - radius), Size(radius * 2, radius * 2), style = stroke,
            )
        }
    } else {
        val box = shape.bounds
        drawRect(color, Offset((box.x - 2) * scale, (box.y - 2) * scale), Size((box.w + 4) * scale, (box.h + 4) * scale), style = stroke)
    }
}

private fun DrawScope.drawHands(hands: AnalogHands, selection: Selection?, scale: Float) {
    val center = Offset(hands.centerX * scale, hands.centerY * scale)
    for (part in HandPart.entries) {
        val pose = hands.pose(part) ?: continue
        val color = if (selection == Selection.Hand(part)) SELECTED else NORMAL
        val tip = hands.tip(pose) * scale
        if (pose.cut == null) drawLine(color.copy(alpha = 0.45f), center, tip, pose.halfWidth * 2 * scale, StrokeCap.Round)
        drawLine(color, center, tip, 1.5.dp.toPx())
        drawCircle(color, 7.dp.toPx(), tip)
    }
    drawCircle(Color.White, 4.dp.toPx(), center, style = Stroke(1.5.dp.toPx()))
}

/** The shape of a cut out hand, to be tinted. */
private fun Mask.overlay() = RgbaImage(width, height, IntArray(bits.size) { if (bits[it]) -1 else 0 }).toBitmap().asImageBitmap()

fun AnalogHands.pose(part: HandPart): HandPose? = when (part) {
    HandPart.HOUR -> hour
    HandPart.MINUTE -> minute
    HandPart.SECOND -> second
}

private fun AnalogHands.tip(pose: HandPose): Offset {
    val rad = pose.angle * PI / 180
    return Offset((centerX + pose.length * sin(rad)).toFloat(), (centerY - pose.length * cos(rad)).toFloat())
}

/** Whether a finger is on the corner that resizes. A small box is all near its corner, so most of it is left for moving. */
private fun dev.faceforge.core.Box.holdsCorner(p: Offset, slop: Float) =
    (p - Offset((x + w).toFloat(), (y + h).toFloat())).getDistance() < slop && p.x > x + w * 0.75f && p.y > y + h * 0.75f

/** The same for a face with layers: the top one wins. A drag moves what is selected, even when something covers it. */
private fun hitLayer(state: FaceState, p: Offset, slop: Float, moving: Boolean): Pair<Selection, Grab>? {
    val layout = state.layout
    fun near(box: dev.faceforge.core.Box, by: Float, at: Offset = p) = at.x in box.x - by..box.x + box.w + by && at.y in box.y - by..box.y + box.h + by
    val chosen = when (val s = state.selection) {
        is Selection.Text -> layout.texts.firstOrNull { it.id == s.id }?.box
        is Selection.Image -> layout.images.firstOrNull { it.id == s.id }?.box
        else -> null
    }
    if (moving && chosen != null) {
        val at = (state.selection as? Selection.Text)?.let { s -> layout.texts.first { it.id == s.id }.untwisted(p) } ?: p
        if (chosen.holdsCorner(at, slop)) return state.selection!! to Grab.RESIZE
        if (near(chosen, slop / 3, at)) return state.selection!! to Grab.MOVE
    }
    fun touched(id: String, by: Float): Pair<Selection, Grab>? {
        layout.texts.firstOrNull { it.id == id }?.let { return if (near(it.box, by, it.untwisted(p))) Selection.Text(id) to Grab.MOVE else null }
        layout.meters.firstOrNull { it.id == id }?.let { meter ->
            val shape = meter.shape
            val on = if (shape is MeterShape.Arc) shape.holds(p.x.toDouble(), p.y.toDouble(), by.toDouble()) else near(shape.bounds, by)
            return if (on) Selection.Bar(id) to Grab.MOVE else null
        }
        layout.images.firstOrNull { it.id == id }?.let { layer ->
            if (!near(layer.box, by)) return null
            val picture = layer.clip.first
            fun shows(x: Float, y: Float): Boolean {
                val px = ((x - layer.box.x) / layer.box.w * picture.width).toInt()
                val py = ((y - layer.box.y) / layer.box.h * picture.height).toInt()
                // What shows through a hole is meant, not the hole.
                return picture.contains(px, py) && picture[px, py] ushr 24 > 16
            }
            // A thin line is hard to hit exactly.
            val steps = if (by == 0f || layer.shape == null) listOf(0f) else listOf(0f, -by / 2, by / 2, -by, by)
            return if (steps.any { dx -> steps.any { dy -> shows(p.x + dx, p.y + dy) } }) Selection.Image(id) to Grab.MOVE else null
        }
        val part = HandPart.entries.firstOrNull { it.layer == id } ?: return null
        val hands = layout.hands ?: return null
        val tip = hands.tip(hands.pose(part) ?: return null)
        if ((p - tip).getDistance() < slop) return Selection.Hand(part) to Grab.HAND_TIP
        val from = p - Offset(hands.centerX.toFloat(), hands.centerY.toFloat())
        val along = tip - Offset(hands.centerX.toFloat(), hands.centerY.toFloat())
        val t = ((from.x * along.x + from.y * along.y) / along.getDistanceSquared()).coerceIn(0f, 1f)
        return if ((from - along * t).getDistance() < slop / 3 + by) Selection.Hand(part) to Grab.MOVE else null
    }
    val fromTop = layout.layers.asReversed()
    return fromTop.firstNotNullOfOrNull { touched(it, 0f) } ?: fromTop.firstNotNullOfOrNull { touched(it, slop / 3) }
}

/** What is under the finger, in watch pixels. The selected box wins, then hand tips, then small boxes. */
private fun hit(state: FaceState, p: Offset, slop: Float, moving: Boolean): Pair<Selection, Grab>? {
    val selected = (state.selection as? Selection.Target)?.id
    val touched = state.layout.targets.filter { p.x.toInt() in it.box.x..it.box.x + it.box.w && p.y.toInt() in it.box.y..it.box.y + it.box.h }.sortedBy { it.box.w * it.box.h }
    if (moving && selected != null) {
        if (state.layout.targets.any { it.id == selected && it.box.holdsCorner(p, slop) }) return Selection.Target(selected) to Grab.RESIZE
        if (touched.any { it.id == selected }) return Selection.Target(selected) to Grab.MOVE
    }
    val under = hitPart(state, p, slop, moving)
    if (moving && under != null && under.first == state.selection) return under
    // A target often covers a value. Another tap reaches what lies under the selected one.
    val next = touched.getOrNull(touched.indexOfFirst { it.id == selected } + 1)
    return next?.let { Selection.Target(it.id) to Grab.MOVE } ?: under ?: touched.firstOrNull()?.let { Selection.Target(it.id) to Grab.MOVE }
}

private fun hitPart(state: FaceState, p: Offset, slop: Float, moving: Boolean): Pair<Selection, Grab>? {
    if (state.layout.isComposed) return hitLayer(state, p, slop, moving)
    val texts = state.layout.texts
    val chosen = (state.selection as? Selection.Text)?.let { s -> texts.firstOrNull { it.id == s.id } }
    if (chosen != null) {
        if (chosen.box.holdsCorner(chosen.untwisted(p), slop)) return Selection.Text(chosen.id) to Grab.RESIZE
    }
    state.layout.hands?.let { hands ->
        HandPart.entries.mapNotNull { part -> hands.pose(part)?.let { part to (hands.tip(it) - p).getDistance() } }
            .filter { it.second < slop }.minByOrNull { it.second }
            ?.let { return Selection.Hand(it.first) to Grab.HAND_TIP }
    }
    state.layout.hands?.let { hands ->
        HandPart.entries.firstOrNull { part -> hands.pose(part)?.cut?.pixels?.get(p.x.toInt(), p.y.toInt()) == true }?.let { return Selection.Hand(it) to Grab.MOVE }
    }
    val margin = slop / 3
    fun near(box: dev.faceforge.core.Box, by: Float, at: Offset = p) = at.x in box.x - by..box.x + box.w + by && at.y in box.y - by..box.y + box.h + by
    fun text(by: Float) = texts.sortedBy { it.box.w * it.box.h }.firstOrNull { near(it.box, by, it.untwisted(p)) }?.let { Selection.Text(it.id) to Grab.MOVE }
    fun bar(by: Float) = state.layout.meters.firstOrNull { meter ->
        when (val shape = meter.shape) {
            is MeterShape.Arc -> shape.holds(p.x.toDouble(), p.y.toDouble(), by.toDouble())
            else -> near(shape.bounds, by)
        }
    }?.let { Selection.Bar(it.id) to Grab.MOVE }
    // A bar often lies right under its value, so what is touched exactly comes before what is close.
    return text(0f) ?: bar(1f) ?: text(margin) ?: bar(margin)
}

/** One tab of the selected part. */
@Composable
private fun PartPage(state: FaceState, page: Page, model: FaceViewModel, addPicture: (Purpose) -> Unit) {
    when (val selection = state.selection) {
        null -> Unit
        is Selection.Text -> {
            val element = state.layout.texts.firstOrNull { it.id == selection.id } ?: return
            when (page) {
                Page.STYLE -> TextStylePage(state, element, model)
                Page.OPTIONS -> TextOptions(element, model)
                else -> {
                    ChipRow {
                        Align.entries.forEach { side -> FilterChip(element.align == side, { model.updateText(element.id) { it.copy(align = side) } }, { Text(side.label) }) }
                    }
                    Nudges(element.box) { dx, dy -> model.updateText(element.id) { it.copy(box = it.box.copy(x = it.box.x + dx, y = it.box.y + dy)) } }
                }
            }
        }
        is Selection.Bar -> {
            val meter = state.layout.meters.firstOrNull { it.id == selection.id } ?: return
            Text("Shows")
            ChipRow {
                Meter.KINDS.forEach { kind -> FilterChip(meter.kind == kind, { model.setMeter(meter.id, kind) }, { Text(Meter.label(kind)) }) }
            }
        }
        is Selection.Target -> {
            val target = state.layout.targets.firstOrNull { it.id == selection.id } ?: return
            when (page) {
                Page.VALUES -> CycleValues(state, target, model)
                Page.OPENS -> if (target.app == null) CycleOpens(state, target, model) else {
                    // In a fixed order, with the app it had when it was selected first, so chips stay put while choosing.
                    val apps = remember(target.id) { WatchApp.entries.sortedByDescending { it == target.app } }
                    ChipFlow { apps.forEach { app -> FilterChip(target.app == app, { model.updateTarget(target.id) { it.copy(app = app) } }, { Text(app.label) }) } }
                }
                else -> {
                    Nudges(target.box) { dx, dy -> model.updateTarget(target.id) { it.copy(box = it.box.copy(x = it.box.x + dx, y = it.box.y + dy)) } }
                    if (target.app == null) LabelledSwitch("Same place", target.samePlace) { model.setSamePlace(target.id, it) }
                    else ShowWith(state, target.showsWith) { with -> model.updateTarget(target.id) { it.copy(showsWith = with) } }
                }
            }
        }
        is Selection.Image -> {
            val layer = state.layout.images.firstOrNull { it.id == selection.id } ?: return
            val box = layer.box
            layer.shape?.let { shape ->
                when (page) {
                    Page.STYLE -> ShapeStyle(layer.id, shape, model)
                    Page.OPTIONS -> ShowWith(state, layer.showsWith) { model.showImageWith(layer.id, it) }
                    else -> ShapePosition(layer.id, shape, box, model)
                }
                return
            }
            if (page == Page.OPTIONS) {
                UseAs(null, { }) { model.imageToHand(layer.id, it) }
                ShowWith(state, layer.showsWith) { model.showImageWith(layer.id, it) }
                val paper = remember(layer.clip) { Cutout.edgeColor(layer.clip.original.first()) != null }
                if (paper) LabelledSwitch("Remove background", layer.clip.cutOut) { model.cutOutImage(layer.id, it) }
            } else {
                Nudges(box) { dx, dy -> model.placeImage(layer.id, box.w, box.centerX + dx, box.centerY + dy) }
                Text("Size")
                Slider(box.w.toFloat(), { model.placeImage(layer.id, it.roundToInt(), box.centerX, box.centerY) }, valueRange = 16f..600f)
                TextButton(onClick = { model.fillScreen(layer.id) }) { Text("Fill screen") }
            }
        }
        is Selection.Hand -> {
            val hands = state.layout.hands ?: return
            val pose = hands.pose(selection.part) ?: return
            when (page) {
                Page.STYLE -> HandStyle(state, selection.part, pose, model)
                Page.OPTIONS -> HandOptions(state, selection.part, pose, model, addPicture)
                else -> {
                    MoveButtons("Center ${hands.centerX}, ${hands.centerY}", model::movePivot)
                    // One cut out of the picture has a size instead.
                    if (pose.cut != null) return
                    Text("Length ${pose.length} px")
                    Slider(pose.length.toFloat(), { model.setHand(selection.part, pose.copy(length = it.roundToInt())) }, valueRange = 20f..233f)
                }
            }
        }
    }
}

@Composable
private fun ShapeStyle(id: String, shape: Shape, model: FaceViewModel) {
    fun change(to: (Shape) -> Shape) = model.changeShape(id, change = to)
    Swatches(shape.color) { color -> change { it.copy(color = color) } }
    if (shape.kind != ShapeKind.LINE) {
        LabelledSwitch("Filled", shape.outline == null) { on -> change { it.copy(outline = if (on) null else 6) } }
        shape.outline?.let { width ->
            Text("Outline $width px")
            Slider(width.toFloat(), { new -> change { it.copy(outline = new.roundToInt()) } }, valueRange = 1f..40f)
        }
    }
    Text("Opacity ${(shape.opacity * 100).roundToInt()}%")
    Slider(shape.opacity, { new -> change { it.copy(opacity = new) } }, valueRange = 0.1f..1f)
    if (shape.kind.isBox) {
        Text("Rounded corners ${(shape.rounding * 100).roundToInt()}%")
        Slider(shape.rounding, { new -> change { it.copy(rounding = new) } })
    }
}

@Composable
private fun ShapePosition(id: String, shape: Shape, box: dev.faceforge.core.Box, model: FaceViewModel) {
    fun change(to: (Shape) -> Shape) = model.changeShape(id, change = to)
    val line = shape.kind == ShapeKind.LINE
    Nudges(box) { dx, dy -> model.placeImage(id, box.w, box.centerX + dx, box.centerY + dy) }
    Text("${if (line) "Length" else "Width"} ${shape.width} px")
    Slider(shape.width.toFloat(), { new -> change { it.copy(width = new.roundToInt()) } }, valueRange = 2f..466f)
    Text("${if (line) "Thickness" else "Height"} ${shape.height} px")
    Slider(shape.height.toFloat(), { new -> change { it.copy(height = new.roundToInt()) } }, valueRange = if (line) 2f..40f else 2f..466f)
    Text("Turned ${shape.turn}°")
    Slider(shape.turn.toFloat(), { new -> change { it.copy(turn = new.roundToInt()) } }, valueRange = 0f..180f)
    Row {
        TextButton(onClick = { model.moveToEnd(id, top = true) }) { Text("Bring to front") }
        TextButton(onClick = { model.moveToEnd(id, top = false) }) { Text("Send to back") }
    }
}

@Composable
private fun TextStylePage(state: FaceState, element: TextElement, model: FaceViewModel) {
    // The fonts and colors below are for one of the two.
    var forLabel by remember(element.id) { mutableStateOf(false) }
    if (element.hasCaption) ChipRow {
        FilterChip(!forLabel, { forLabel = false }, { Text("Value") })
        FilterChip(forLabel, { forLabel = true }, { Text("Label") })
    }
    if (element.hasCaption && forLabel) {
        CaptionStyles(element, model) { style -> model.updateText(element.id) { it.captioned(style(it.captionStyle)) } }
        return
    }
    FontChips(model, element.typefaces, element.typeface, element.font) { name, font -> model.updateText(element.id) { it.copy(typeface = name, font = font ?: it.font) } }
    Swatches(element.color) { color -> model.updateText(element.id) { it.copy(color = color, shades = emptyList()) } }
    if (element.kind != ComplicationKind.TEXT) TextButton(onClick = { model.matchPicture(element.id) }) { Text("Match color and font") }
    val same = element.typeface to if (element.typeface == null) element.font else FontStyle.SANS
    if (state.layout.texts.size > 1) TextButton(onClick = { model.setFont(element.typeface, element.font) }, enabled = state.layout.commonFont != same) { Text("Use font for whole face") }
}

/** What only some values have. */
@Composable
private fun TextOptions(element: TextElement, model: FaceViewModel) {
    if (element.kind == ComplicationKind.TEXT) WordsField(element, model)
    if (element.hasHours) LeadingZeroSwitch(element, model)
    if (element.kind?.isTemperature == true) {
        ChipRow {
            listOf("°F" to true, "°C" to false).forEach { (label, on) -> FilterChip(element.fahrenheit == on, { model.updateText(element.id) { it.copy(fahrenheit = on) } }, { Text(label) }) }
        }
        LabelledSwitch("Show unit letter", element.unitLetter) { on -> model.updateText(element.id) { it.resized { t -> t.copy(unitLetter = on) } } }
    }
    if (element.kind == ComplicationKind.BATTERY) LabelledSwitch("Percent sign", element.percent) { on -> model.updateText(element.id) { it.resized { t -> t.copy(percent = on) } } }
    if (element.kind == ComplicationKind.DATE) DateFormats(element, model)
    if (element.kind == ComplicationKind.WEEK) ChipRow {
        listOf("From Sunday" to true, "From Monday" to false).forEach { (label, on) -> FilterChip(element.weekFromSunday == on, { model.updateText(element.id) { it.copy(weekFromSunday = on) } }, { Text(label) }) }
    }
    if (element.kind == ComplicationKind.SECOND_TIME) ChipRow {
        City.entries.sortedByDescending { it.zone == element.zone }.forEach { city ->
            FilterChip(city.zone == (element.zone ?: City.UTC.zone), { model.updateText(element.id) { it.copy(zone = city.zone) } }, { Text(city.label) })
        }
    }
    if (element.takesCaption) OutlinedTextField(
        value = element.caption, onValueChange = { words -> model.updateText(element.id) { it.captioned(words) } }, label = { Text("Label") },
        singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
    )
}

@Composable
private fun HandStyle(state: FaceState, part: HandPart, pose: HandPose, model: FaceViewModel) {
    val picture = pose.picture
    if (picture != null) {
        fun change(new: HandPicture) = model.setHand(part, pose.copy(picture = new))
        Text("Turning point ${(picture.turningPoint * 100).roundToInt()}%")
        Slider(picture.turningPoint.toFloat(), { change(picture.copy(pivot = it.toDouble())) }, valueRange = 0.5f..1f)
        val paper = remember(picture.clip) { Cutout.edgeColor(picture.clip.original.first()) != null }
        if (paper) LabelledSwitch("Remove background", picture.clip.cutOut) { change(picture.copy(clip = picture.clip.withCutOut(it))) }
        TextButton(onClick = { change(picture.copy(turns = picture.turns + if (picture.isArm) 2 else 1)) }) { Text(if (picture.isArm) "Turn around" else "Turn 90°") }
        return
    }
    if (state.canSelectHands) LabelledSwitch("Original hands", state.liftHands, model::setLiftHands)
    if (!state.liftHands || !state.canSelectHands) Swatches(state.handColor, model::setHandColor)
    val cut = pose.cut
    if (cut != null) {
        Text("Size ${(pose.size * 100).roundToInt()}%")
        Slider(pose.size.toFloat(), { model.setHand(part, pose.copy(size = it.toDouble())) }, valueRange = 0.5f..1.2f)
        Text("Arm ${cut.width} px")
        Slider(cut.width.toFloat(), { model.setHand(part, pose.copy(cut = cut.withArm(width = it.roundToInt()))) }, valueRange = 0f..40f)
        Swatches(cut.color) { model.setHand(part, pose.copy(cut = cut.withArm(color = it))) }
        return
    }
    Text("Thickness ${pose.halfWidth * 2} px")
    Slider(pose.halfWidth.toFloat(), { model.setHand(part, pose.copy(halfWidth = it.roundToInt())) }, valueRange = 1f..24f)
    Text("Tail ${pose.tail} px")
    Slider(pose.tail.toFloat(), { model.setHand(part, pose.copy(tail = it.roundToInt())) }, valueRange = 0f..90f)
}

/** Where a hand comes from and how it goes with the rest of the face. */
@Composable
private fun HandOptions(state: FaceState, part: HandPart, pose: HandPose, model: FaceViewModel, addPicture: (Purpose) -> Unit) {
    val picture = pose.picture
    if (picture != null) UseAs(part, { model.handToImage(part) }) { model.swapHandPicture(part, it) }
    if (part == HandPart.HOUR && pose.isArm) LabelledSwitch("Behind the head", state.layout.hourBehindHead, model::setHourBehindHead)
    OutlinedButton(onClick = { addPicture(Purpose.entries.first { it.hand == part }) }, modifier = Modifier.fillMaxWidth()) {
        Text(if (picture != null) "Choose another image" else "Use an image")
    }
    if (picture == null && state.canSelectHands) OutlinedButton(onClick = { model.startPicking(part) }, modifier = Modifier.fillMaxWidth()) { Text("Select in picture") }
}

/** The closest downloaded fonts, then the phone's own. */
@Composable
private fun FontChips(
    model: FaceViewModel, typefaces: List<String>, typeface: String?, font: FontStyle?, first: (@Composable () -> Unit)? = null, onPick: (String?, FontStyle?) -> Unit,
) {
    val own by model.fonts.own.collectAsStateWithLifecycle()
    val hidden by model.preferences.hiddenFonts.collectAsStateWithLifecycle()
    val pick by rememberUpdatedState(onPick)
    val add = rememberFontPicker(model) { names, problem ->
        names.firstOrNull()?.let { pick(it, null) }
        problem?.let(model::warn)
    }
    ChipRow {
        first?.invoke()
        // What looks like the picture comes first.
        val offered = typefaces + (own + WATCH_FONTS).filter { it !in hidden }
        (if (typeface == null || typeface in offered) offered else listOf(typeface) + offered).distinct()
            .forEach { name -> FontChip(model.fonts, name, typeface == name) { onPick(name, null) } }
        FontStyle.entries.forEach { phone -> FilterChip(typeface == null && font == phone, { onPick(null, phone) }, { Text(phone.label) }) }
        AssistChip(add, { Text("Add font") }, leadingIcon = { Icon(painterResource(R.drawable.ic_add), null, Modifier.size(18.dp)) })
    }
}

/** Place, size, font and color of the words beside a value. */
@Composable
private fun CaptionStyles(element: TextElement, model: FaceViewModel, change: ((CaptionStyle) -> CaptionStyle) -> Unit) {
    val style = element.captionStyle
    val drawn = element.captionElement
    ChipRow {
        FilterChip(style.before, { change { it.copy(before = true) } }, { Text("Before value") })
        FilterChip(!style.before, { change { it.copy(before = false) } }, { Text("After value") })
    }
    Text("Size ${(style.size * 100).roundToInt()}%")
    Slider(style.size, { size -> change { it.copy(size = size) } }, valueRange = 0.4f..1f)
    FontChips(model, element.typefaces, drawn.typeface, drawn.font) { name, font -> change { it.copy(typeface = name, font = font) } }
    Swatches(drawn.color) { color -> change { it.copy(color = color) } }
}

/** What an image is on the face: a hand, or with null just an image. */
@Composable
private fun UseAs(now: HandPart?, onImage: () -> Unit, onHand: (HandPart) -> Unit) {
    Text("Use as")
    ChipRow {
        FilterChip(now == null, { if (now != null) onImage() }, { Text("Image") })
        HandPart.entries.forEach { part -> FilterChip(now == part, { if (now != part) onHand(part) }, { Text(part.label) }) }
    }
}

/** Hands can only be taken from a screenshot, where they stand still. */
private val FaceState.canSelectHands get() = layout.backdrop?.isSource != true

/** Opens the photo picker for one of the uses in [Purpose]. */
@Composable
private fun picturePicker(model: FaceViewModel): (Purpose) -> Unit {
    var purpose by rememberSaveable { mutableStateOf(Purpose.IMAGE) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) model.addPicture(purpose, uri) }
    return { purpose = it; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** Everything on the face, top layer first. A tap selects, also what lies under something else. */
@Composable
private fun LayersPage(state: FaceState, model: FaceViewModel) = Column {
    val layout = state.layout
    layout.targets.forEach { target -> LayerRow(target.label, false, { model.select(Selection.Target(target.id)) }) { } }
    val layers = layout.layers.asReversed()
    layers.forEachIndexed { i, id ->
        val hand = HandPart.entries.firstOrNull { it.layer == id }
        val text = layout.texts.firstOrNull { it.id == id }
        val meter = layout.meters.firstOrNull { it.id == id }
        val (label, selection) = when {
            hand != null -> hand.label to Selection.Hand(hand)
            text != null -> text.label to Selection.Text(id)
            meter != null -> "${meter.label} bar" to Selection.Bar(id)
            else -> layout.images.first { it.id == id }.label to Selection.Image(id)
        }
        LayerRow(label, false, { model.select(selection) }) {
            IconButton(onClick = { model.moveLayer(id, up = true) }, enabled = i > 0) { Icon(painterResource(R.drawable.ic_up), "Move $label up") }
            IconButton(onClick = { model.moveLayer(id, up = false) }, enabled = i < layers.lastIndex) { Icon(painterResource(R.drawable.ic_down), "Move $label down") }
        }
    }
    LayerRow("Background", false, null) {
        if (layout.backdrop != null) IconButton(onClick = model::removeBackground) { Icon(painterResource(R.drawable.ic_delete), "Remove background") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewSheet(face: LiveFace, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LivePicture(face, Modifier.padding(vertical = 16.dp).fillMaxWidth(0.8f).align(Alignment.CenterHorizontally), testing = true)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun LayerRow(label: String, selected: Boolean, onClick: (() -> Unit)?, actions: @Composable () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        modifier = if (onClick != null) Modifier.selectable(selected, onClick = onClick) else Modifier,
        trailingContent = { Row { actions() } },
        colors = ListItemDefaults.colors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
    )
}

@Composable
private fun Nudges(box: dev.faceforge.core.Box, move: (Int, Int) -> Unit) = MoveButtons("x ${box.x}, y ${box.y}\n${box.w} × ${box.h}", move)

/** Moves by one pixel at a time. */
@Composable
private fun MoveButtons(place: String, move: (Int, Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(place, Modifier.weight(1f))
        Arrow("Left", -90f) { move(-1, 0) }
        Arrow("Right", 90f) { move(1, 0) }
        Arrow("Up", 0f) { move(0, -1) }
        Arrow("Down", 180f) { move(0, 1) }
    }
}

@Composable
private fun Arrow(label: String, turn: Float, onClick: () -> Unit) =
    FilledTonalIconButton(onClick) { Icon(painterResource(R.drawable.ic_up), label, Modifier.rotate(turn)) }

private enum class AddGroup(val label: String) { VALUES("Values"), SHAPES("Shapes"), IMAGES("Images"), HANDS("Hands"), TAPS("Taps") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddPage(state: FaceState, model: FaceViewModel, group: MutableState<AddGroup>, addPicture: (Purpose) -> Unit) {
    val layout = state.layout
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        AddGroup.entries.forEachIndexed { i, it ->
            SegmentedButton(it == group.value, { group.value = it }, SegmentedButtonDefaults.itemShape(i, AddGroup.entries.size), icon = { }) { Text(it.label, maxLines = 1) }
        }
    }
    ChipFlow {
        when (group.value) {
            AddGroup.VALUES -> {
                val present = layout.texts.map { it.kind }.toSet()
                if (null !in present) AddChip("Digital time") { model.addText(null) }
                AddChip(ComplicationKind.TEXT.label) { model.addText(ComplicationKind.TEXT) }
                ComplicationKind.entries.filter { it !in present && it != ComplicationKind.TEXT }.forEach { kind -> AddChip(kind.label) { model.addText(kind) } }
            }
            AddGroup.HANDS -> {
                Purpose.entries.filter { it.hand != null }.forEach { purpose -> AddChip("${purpose.label} image") { addPicture(purpose) } }
                if (state.canSelectHands && layout.hands?.hour == null) AddChip("Hour hand in picture") { model.startPicking(HandPart.HOUR) }
                if (state.canSelectHands && layout.hands?.minute == null) AddChip("Minute hand in picture") { model.startPicking(HandPart.MINUTE) }
                if (layout.hands == null) AddChip("Plain hands", model::addHands)
                if (layout.hands?.let { it.second == null } == true) AddChip("Plain second hand") { model.setHand(HandPart.SECOND, HandPose(216.0, 180, 2, 36)) }
            }
            AddGroup.SHAPES -> ShapeKind.entries.forEach { kind -> AddChip(kind.label) { model.addShape(kind) } }
            AddGroup.IMAGES -> Purpose.entries.filter { it.hand == null }.forEach { purpose -> AddChip(purpose.label) { addPicture(purpose) } }
            AddGroup.TAPS -> {
                AddChip("Cycle values", model::addCycle)
                AddChip("Open an app", model::addTarget)
            }
        }
    }
}

@Composable
private fun AddChip(label: String, onClick: () -> Unit) = AssistChip(onClick, { Text(label) })

/** Chips on as many lines as they need. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipFlow(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** The values that a tap goes through. The selected one shows on the face. */
@Composable
private fun CycleValues(state: FaceState, target: TouchTarget, model: FaceViewModel) {
    val layout = state.layout
    val steps = layout.steps(target)
    val current = layout.current(target, state.shown)
    Column {
        steps.forEachIndexed { i, step ->
            LayerRow("${i + 1}. ${step.label}", step == current, { model.showStep(target.id, step.id) }) {
                IconButton(onClick = { model.stepUp(target.id, step.id) }, enabled = i > 0) { Icon(painterResource(R.drawable.ic_up), "Move ${step.label} up") }
                IconButton(onClick = { model.removeStep(target.id, step.id) }) { Icon(painterResource(R.drawable.ic_close), "Remove ${step.label}") }
            }
        }
    }
    if (current?.kind == ComplicationKind.TEXT) current.text?.let { WordsField(it, model) }
    val free = (layout.texts.map { it.id } + layout.images.map { it.id }).filter { id -> steps.none { it.id == id } }.mapNotNull(layout::step)
    if (free.isNotEmpty()) {
        Text("Add from face")
        ChipRow { free.forEach { part -> AddChip(part.label) { model.addStep(target.id, part.id) } } }
    }
    Text("Add new")
    ChipRow {
        AddChip(ComplicationKind.TEXT.label) { model.addStep(target.id, ComplicationKind.TEXT) }
        val absent = ComplicationKind.entries.filter { kind -> kind != ComplicationKind.TEXT && layout.texts.none { it.kind == kind } }
        absent.sortedByDescending { it == ComplicationKind.DATE }.forEach { kind -> AddChip(kind.label) { model.addStep(target.id, kind) } }
        if (layout.texts.none { it.kind == null }) AddChip("Digital time") { model.addStep(target.id, null as ComplicationKind?) }
    }
}

/** What a tap on each value of a cycle opens. */
@Composable
private fun CycleOpens(state: FaceState, target: TouchTarget, model: FaceViewModel) {
    val steps = state.layout.steps(target)
    val current = state.layout.current(target, state.shown) ?: return
    ChipRow { steps.forEach { step -> FilterChip(step == current, { model.showStep(target.id, step.id) }, { Text(step.label) }) } }
    val opens = state.layout.targets.firstOrNull { it.app != null && it.showsWith == current.id }?.app
    Text("Tapping ${current.label} opens")
    val apps = remember(current.id) { WatchApp.entries.sortedByDescending { if (it == opens) 2 else if (it.belongsTo(current.kind)) 1 else 0 } }
    ChipFlow {
        FilterChip(opens == null, { model.openFrom(current.id, null) }, { Text("Nothing") })
        apps.forEach { app -> FilterChip(opens == app, { model.openFrom(current.id, app) }, { Text(app.label) }) }
    }
}

/** The user's own words. */
@Composable
private fun WordsField(element: TextElement, model: FaceViewModel) = OutlinedTextField(
    value = element.words, onValueChange = { words -> model.updateText(element.id) { it.worded(words) } }, label = { Text("Text") },
    singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
)

/** The value of a cycle that a part comes and goes with. */
@Composable
private fun ShowWith(state: FaceState, value: String?, onPick: (String?) -> Unit) {
    val values = state.layout.cycles.flatMap { state.layout.steps(it) }.ifEmpty { return }
    val chosen = values.firstOrNull { it.id == value }
    Text("Shows with")
    ChipRow {
        FilterChip(chosen == null, { onPick(null) }, { Text("Always") })
        values.forEach { v -> FilterChip(chosen == v, { onPick(v.id) }, { Text(v.label) }) }
    }
}

/** One font for everything on the face. */
@Composable
private fun FaceFont(state: FaceState, model: FaceViewModel) {
    val texts = state.layout.texts.ifEmpty { return }
    val matched = texts.any { it.typefaces.isNotEmpty() }
    val asPicture = matched && texts.all { it.typeface == (it.typefaces.firstOrNull() ?: it.typeface) }
    val (typeface, font) = (if (asPicture) null else state.layout.commonFont) ?: (null to null)
    Text("Font for whole face", style = MaterialTheme.typography.titleMedium)
    FontChips(model, texts.first().typefaces, typeface, font, first = if (matched) ({ FilterChip(asPicture, model::matchFonts, { Text("As in picture") }) }) else null) { name, phone -> model.setFont(name, phone) }
}

/** Written as today would be. */
@Composable
private fun DateFormats(element: TextElement, model: FaceViewModel) {
    val pattern = DatePattern(element.pattern)
    fun change(to: String) = model.updateText(element.id) { it.resized { t -> t.copy(pattern = to) } }
    val today = remember { java.time.LocalDate.now() }
    // In a fixed order, so chips stay put while choosing. The one of the picture comes first when it is another.
    val found = remember(element.id) { pattern.inCapitals(false).text }
    ChipRow {
        (listOf(found).filter { it !in DatePattern.CHOICES } + DatePattern.CHOICES).map { DatePattern(it).inCapitals(pattern.capitals) }.forEach { choice ->
            FilterChip(choice.text == pattern.text, { change(choice.text) }, { Text(choice.write(today)) })
        }
    }
    LabelledSwitch("Capitals", pattern.capitals) { on -> change(pattern.inCapitals(on).text) }
}

@Composable
private fun LeadingZeroSwitch(clock: TextElement, model: FaceViewModel) =
    LabelledSwitch("Leading zero", clock.leadingZero) { on -> model.updateText(clock.id) { it.copy(leadingZero = on) } }

@Composable
private fun LabelledSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, null)
    }
}

private val PALETTE = listOf(
    0xFFFFFFFF, 0xFFB8BEC8, 0xFF101010, 0xFFFF5A4F, 0xFFFF9F43, 0xFFFFD84D, 0xFF62D77C, 0xFF46C9E8, 0xFF5B8CFF, 0xFFC583FF,
).map { it.toInt() }

@Composable
private fun Swatches(selected: Int, onPick: (Int) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    ChipRow {
        // The sampled colour is rarely in the palette, so show it first.
        (listOf(selected) + PALETTE).distinct().forEachIndexed { i, color ->
            Box(
                Modifier.align(Alignment.CenterVertically).size(40.dp).clip(CircleShape).background(Color(color))
                    .border(if (color == selected) 3.dp else 1.dp, if (color == selected) SELECTED else Color.Gray, CircleShape)
                    .clickable { onPick(color) },
            )
            if (i == 0) OutlinedIconButton({ custom = true }) { Icon(painterResource(R.drawable.ic_tune), "Custom color") }
        }
    }
    Spacer(Modifier.height(4.dp))
    if (custom) ColorDialog(selected, { custom = false }) { custom = false; onPick(it) }
}

/** Its start is at the edge of the screen, where a drag would go back instead. */
@Composable
private fun Slider(value: Float, onChange: (Float) -> Unit, valueRange: ClosedFloatingPointRange<Float> = 0f..1f) =
    androidx.compose.material3.Slider(value, onChange, Modifier.systemGestureExclusion(), valueRange = valueRange)

/** Any colour. */
@Composable
private fun ColorDialog(from: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val start = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(from, it) } }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var saturation by remember { mutableFloatStateOf(start[1]) }
    var brightness by remember { mutableFloatStateOf(start[2]) }
    val color = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom color") },
        text = {
            Column {
                Box(Modifier.fillMaxWidth().height(56.dp).clip(MaterialTheme.shapes.medium).background(Color(color)).border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium))
                Spacer(Modifier.height(16.dp))
                Text("Hue")
                Slider(hue, { hue = it }, valueRange = 0f..360f)
                Text("Saturation")
                Slider(saturation, { saturation = it })
                Text("Brightness")
                Slider(brightness, { brightness = it })
            }
        },
        confirmButton = { TextButton(onClick = { onPick(color) }) { Text("Use color") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

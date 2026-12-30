package dev.faceforge.app

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.faceforge.core.AnalogHands
import dev.faceforge.core.Backdrop
import dev.faceforge.core.Box
import dev.faceforge.core.Clip
import dev.faceforge.core.ColorPicker
import dev.faceforge.core.ComplicationKind
import dev.faceforge.core.CurvedText
import dev.faceforge.core.Cutout
import dev.faceforge.core.DeviceSpec
import dev.faceforge.core.FaceBuilder
import dev.faceforge.core.FaceServer
import dev.faceforge.core.FigureHandFinder
import dev.faceforge.core.FontStyle
import dev.faceforge.core.HandPicture
import dev.faceforge.core.HandPose
import dev.faceforge.core.IconFinder
import dev.faceforge.core.ImageLayer
import dev.faceforge.core.MagicWand
import dev.faceforge.core.Mask
import dev.faceforge.core.MeterFinder
import dev.faceforge.core.MeterLinker
import dev.faceforge.core.MeterShape
import dev.faceforge.core.PreviewRenderer
import dev.faceforge.core.RgbaImage
import dev.faceforge.core.Shape
import dev.faceforge.core.ShapeKind
import dev.faceforge.core.TextElement
import dev.faceforge.core.TouchTarget
import dev.faceforge.core.WatchApp
import dev.faceforge.core.WatchfaceLayout
import dev.faceforge.core.WatchfaceProjectGenerator
import dev.faceforge.core.ZpkPackager
import dev.faceforge.core.alignedDate
import dev.faceforge.core.placesOf
import dev.faceforge.core.sameDateLine
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class Step { HOME, CROP, EDIT, INSTALL }

/** A hand being selected in the picture: every version of the chosen pixels, for undo. */
data class Picking(
    val part: HandPart,
    val steps: List<Mask>,
    val adding: Boolean = true,
    val tolerance: Int = MagicWand.TOLERANCE,
    /** The tap that led to the last step, in watch pixels. A new tolerance applies to it again. */
    val tap: Pair<Int, Int>? = null,
)

/** What is selected in the editor: a text box or progress bar by id, or a hand by name. */
sealed interface Selection {
    data class Text(val id: String) : Selection
    data class Hand(val part: HandPart) : Selection
    data class Bar(val id: String) : Selection
    data class Image(val id: String) : Selection
    data class Target(val id: String) : Selection
}

enum class HandPart(val label: String, val layer: String) {
    HOUR("Hour hand", WatchfaceLayout.HOUR), MINUTE("Minute hand", WatchfaceLayout.MINUTE), SECOND("Second hand", WatchfaceLayout.SECOND)
}

/** What a picture from the phone is for. */
enum class Purpose(val label: String, val hand: HandPart? = null) {
    HOUR("Hour hand", HandPart.HOUR), MINUTE("Minute hand", HandPart.MINUTE), SECOND("Second hand", HandPart.SECOND), IMAGE("Image or GIF"), BACKGROUND("Background")
}

data class FaceState(
    val step: Step = Step.HOME,
    val photo: Film? = null,
    /** A new background that is being fitted to the circle. */
    val fitting: Film? = null,
    val cropped: RgbaImage? = null,
    val croppedBitmap: Bitmap? = null,
    val layout: WatchfaceLayout = WatchfaceLayout("My face"),
    val selection: Selection? = null,
    /** Which value of each cycle the editor shows. */
    val shown: Map<String, String> = emptyMap(),
    val picking: Picking? = null,
    /** What the editor draws once the face differs from its picture. */
    val parts: EditorParts? = null,
    val liftHands: Boolean = true,
    val handColor: Int = 0xFFFFFFFF.toInt(),
    val preview: Bitmap? = null,
    /** The same face with a running clock, for faces made here. In the editor it is on screen when set. */
    val live: LiveFace? = null,
    val packages: ZpkPackager.Packages? = null,
    val projectZip: ByteArray? = null,
    val qrText: String? = null,
    val online: Boolean = false,
    val serverEvent: FaceServer.Event? = null,
    val busy: String? = null,
    /** 0..1 while a face is being sent to the watch. */
    val progress: Float? = null,
    val message: String? = null,
    /** [message] says why something didn't work, so it may not be missed. */
    val trouble: Boolean = false,
    val gallery: List<GalleryFace> = emptyList(),
    val galleryLoading: Boolean = false,
    /** Why the gallery is empty. */
    val galleryProblem: String? = null,
    /** The gallery face on the install screen; null for a face made from a screenshot. */
    val chosen: GalleryFace? = null,
    val version: GalleryFace.Version? = null,
    /** A linked face that could not be downloaded, so the app can offer its page. */
    val failed: GalleryFace? = null,
    val showLinks: Boolean = false,
    /** What the face on the install screen is called in My Faces. */
    val itemId: String? = null,
    /** The face from My Faces that is being edited. */
    val origin: GalleryFace? = null,
    /** The face as it was found in the picture or last kept in My Faces. */
    val kept: Work? = null,
    /** It was built, but is not in My Faces. */
    val built: Boolean = false,
    /** Asks whether to save before leaving the editor. */
    val leaving: Boolean = false,
) {
    val hasFace get() = layout.layers.isNotEmpty() || layout.backdrop != null || layout.targets.isNotEmpty()
    /** The layout without the values that wait for their turn. */
    val visible get() = layout.showing(shown)
    val work get() = Work(layout, liftHands, handColor)

    /** Leaving the editor now would lose something. */
    val unsaved get() = hasFace && (built || work != kept)

    /** Whose face is on the install screen; null for a new one from a screenshot. */
    val maker get() = chosen ?: origin
}

/** What the user can change about a face. */
data class Work(val layout: WatchfaceLayout, val liftHands: Boolean, val handColor: Int)

class FaceViewModel(application: Application) : AndroidViewModel(application) {
    val spec = DeviceSpec.GTR_4
    val fonts = Fonts(application)
    private val builder = FaceBuilder(spec, CanvasGlyphRenderer(fonts))
    private val generator = WatchfaceProjectGenerator(spec)
    private val packager = ZpkPackager(generator, spec)
    private val installer = WatchInstaller(application, spec.bluetoothName)

    private val galleryFiles = Gallery(application)
    private val faceFiles = FaceFiles(application.contentResolver)
    val previews = mutableMapOf<String, Bitmap>()
    val preferences = Preferences(application)
    val library = Library(application)

    /** The main screens the user went through, ending with the one showing. The gallery is always first. */
    private val mutableTabs = MutableStateFlow(listOf(Tab.GALLERY))
    val tabs: StateFlow<List<Tab>> = mutableTabs.asStateFlow()

    /** The face Zepp can fetch right now. It outlives the install screen. */
    private class Offered(val item: Library.Item, val zpk: ByteArray, val picture: Bitmap?, val draft: ByteArray?, val work: Work?)
    @Volatile private var offered: Offered? = null

    /** One id per imported screenshot: re-installing an edited face replaces the earlier version. */
    private var projectKey = ""

    private val mutable = MutableStateFlow(FaceState())
    val state: StateFlow<FaceState> = mutable.asStateFlow()

    init {
        loadGallery()
        viewModelScope.launch {
            // Where images are and what covers what is known while drawing; only the other parts have to be made.
            state.map { s -> Look(s.cropped.takeIf { s.step == Step.EDIT && s.layout.isComposed }, s.layout.copy(name = "", images = emptyList(), order = emptyList(), flipByTime = false, flipBackground = false, targets = s.layout.cycles.map { TouchTarget(it.id, Box(0, 0, 1, 1), null, it.cycle) }), s.liftHands, s.handColor) }
                .distinctUntilChanged().collectLatest { look ->
                    if (look.picture == null) { mutable.update { it.copy(parts = null) }; return@collectLatest }
                    delay(60)
                    val parts = withContext(Dispatchers.Default) {
                        look.layout.texts.flatMap { it.fontsUsed }.distinct().forEach { runCatching { fonts.load(it) } }
                        EditorParts.of(look.layout, builder.build(look.picture, look.layout, look.lift, look.color, withImages = false))
                    }
                    mutable.update { it.copy(parts = parts) }
                }
        }
        viewModelScope.launch {
            LocalInstall.event.collect { event ->
                mutable.update { it.copy(serverEvent = event) }
                if (event == FaceServer.Event.SENT) runCatching { keepOffered() }
            }
        }
    }

    private data class Look(val picture: RgbaImage?, val layout: WatchfaceLayout, val lift: Boolean, val color: Int)

    // ---- main screens

    fun show(tab: Tab) = mutableTabs.update { if (tab == Tab.GALLERY) listOf(tab) else it - tab + tab }
    fun previousTab() = mutableTabs.update { if (it.size > 1) it.dropLast(1) else it }

    // ---- my faces

    private fun offer(face: GalleryFace, version: String?, packages: ZpkPackager.Packages, picture: Bitmap?, draft: ByteArray? = null, work: Work? = null): String {
        val link = LocalInstall.offer(packages.zpk)
        offered = Offered(Library.Item(face, version), packages.zpk, picture, draft, work)
        return link
    }

    private suspend fun keepOffered() {
        val now = offered ?: return
        library.add(now.item, now.zpk, now.picture, now.draft)
        now.picture?.let { previews[now.item.face.id] = it }
        if (now.work != null) mutable.update { if (it.itemId == now.item.face.id) it.copy(kept = now.work, built = false) else it }
    }

    /** By hand, for faces that reached the watch some other way. */
    fun addToItems() = work("Saving the face") { keepOffered() }
    fun removeFromItems(id: String) = work("Removing the face") { library.remove(id) }

    /**
     * A second face that is edited, installed and removed on its own. A copy of a face made here can be edited just like
     * the original. Nothing can be downloaded for a copy of any other face, so it has no page, versions or heart.
     */
    fun duplicate(face: GalleryFace) = work("Duplicating ${face.name}") {
        val key = System.currentTimeMillis().toString()
        val name = copyName(face.name, library.items.value.map { it.face.name })
        val picture = previews[face.id] ?: preview(face)
        val zpk = library.zpk(face.id)
        val draft = library.draft(face.id)
        val copy = face.copy(
            id = (if (face.isMade) GalleryFace.MADE else GalleryFace.COPY) + key, name = name, source = "", sha256 = null, versions = emptyList(),
        )
        val (file, saved) = withContext(Dispatchers.Default) {
            val id = WatchfaceProjectGenerator.appIdFor(key)
            ZpkPackager.copyOf(ZpkPackager.open(zpk), id, name).zpk to draft?.let { Draft.renamed(it, name) }
        }
        library.add(Library.Item(copy, null), file, picture, saved, after = face.id)
        picture?.let { previews[copy.id] = it }
    }

    /** "Name copy", then "Name copy 2", within the 30 characters a name may have. */
    private fun copyName(name: String, taken: List<String>): String {
        val base = name.replace(Regex(" copy( \\d+)?$"), "")
        return generateSequence(1) { it + 1 }.map { if (it == 1) " copy" else " copy $it" }.map { base.take(30 - it.length).trimEnd() + it }.first { it !in taken }
    }

    /** From the copy on this phone, so it also works without a connection. */
    fun reopen(item: Library.Item) = work("Opening ${item.face.name}") {
        val face = item.face
        val packages = ZpkPackager.open(library.zpk(face.id))
        val picture = previews[face.id] ?: preview(face)
        val link = offer(face, item.version, packages, picture, library.draft(face.id))
        mutable.update {
            it.copy(
                step = Step.INSTALL, chosen = face, version = face.versions.firstOrNull { v -> v.name == item.version }, preview = picture,
                packages = packages, qrText = link, online = false, itemId = face.id,
            )
        }
        // Its still picture shows until this is ready.
        viewModelScope.launch {
            try {
                val draft = library.draft(face.id)?.let { saved -> withContext(Dispatchers.Default) { Draft.of(saved) } } ?: return@launch
                val live = live(draft.picture, draft.layout, draft.liftHands, draft.handColor)
                mutable.update { if (it.step == Step.INSTALL && it.itemId == face.id && it.packages === packages) it.copy(live = live) else it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } catch (_: OutOfMemoryError) {
            }
        }
    }

    /**
     * A face made here opens as it was left. Any other face is finished code, so its picture becomes the start of a
     * new face, and the original stays as it is.
     */
    fun edit(face: GalleryFace) = work("Opening ${face.name}") {
        val draft = library.draft(face.id)?.let { saved -> withContext(Dispatchers.Default) { Draft.of(saved) } }
        if (draft != null) {
            projectKey = face.id.removePrefix(GalleryFace.MADE)
            mutable.update {
                fresh(it).copy(
                    step = Step.EDIT, cropped = draft.picture, croppedBitmap = draft.picture.toBitmap(), layout = draft.layout,
                    liftHands = draft.liftHands, handColor = draft.handColor, origin = face, busy = it.busy,
                ).let { s -> s.copy(kept = s.work) }
            }
            return@work
        }
        val picture = previews[face.id] ?: preview(face) ?: pictureInside(ZpkPackager.open(library.zpk(face.id)))
            ?: throw IOException("This face has no picture to edit.")
        projectKey = if (face.isMade) face.id.removePrefix(GalleryFace.MADE) else System.currentTimeMillis().toString()
        mutable.update { fresh(it).copy(layout = WatchfaceLayout(face.name.take(30)), origin = face, busy = it.busy) }
        if (face.isMade) {
            // Made before drafts were kept. The picture is already cropped, so only its parts have to be found again.
            detect(withContext(Dispatchers.Default) { cropToWatch(picture, CropTransform(), spec.screenSize.toFloat(), spec.screenSize) })
        } else {
            mutable.update { it.copy(step = Step.CROP, photo = Film(listOf(picture))) }
        }
    }

    private suspend fun pictureInside(packages: ZpkPackager.Packages): Bitmap? = withContext(Dispatchers.Default) { ZpkPackager.picture(packages)?.toBitmap() }

    fun open(uri: Uri) = work("Opening image") {
        val photo = load(uri, 640)
        projectKey = System.currentTimeMillis().toString()
        mutable.update { fresh(it).copy(step = Step.CROP, photo = photo, busy = it.busy) }
    }

    private suspend fun load(uri: Uri, longest: Int) = withContext(Dispatchers.IO) { loadFilm(getApplication<Application>().contentResolver, uri, longest) }

    /** Without a screenshot, for faces made of the user's own images. */
    fun startEmpty() {
        projectKey = System.currentTimeMillis().toString()
        val black = RgbaImage(spec.screenSize, spec.screenSize).circularMasked()
        mutable.update {
            fresh(it).copy(step = Step.EDIT, cropped = black, croppedBitmap = black.toBitmap(), layout = WatchfaceLayout("My face", backdrop = Backdrop(listOf(black), 0, isSource = true)))
                .let { s -> s.copy(kept = s.work) }
        }
    }

    fun confirmCrop(crop: CropTransform, window: Float) {
        val background = state.value.fitting
        val photo = background ?: state.value.photo ?: return
        work(if (background != null) "Adding background" else "Detecting parts") {
            val frames = withContext(Dispatchers.Default) { photo.pictures.map { cropToWatch(it, crop, window, spec.screenSize) } }
            if (background != null) setBackground(Backdrop(frames, photo.fps, isSource = false))
            else detect(frames.first(), if (photo.moves) Backdrop(frames, photo.fps, isSource = true) else null)
            tellShortened(photo)
        }
    }

    private fun setBackground(new: Backdrop?) = mutable.update { s ->
        val source = s.layout.backdrop?.isSource == true
        s.copy(
            step = Step.EDIT, fitting = null,
            layout = s.layout.copy(
                backdrop = new?.let { Backdrop(it.frames, it.fps, source) },
                // Nothing has to be wiped out of the new one.
                texts = if (source) s.layout.texts.map { it.copy(read = "") } else s.layout.texts,
            ),
        )
    }

    fun removeBackground() {
        val black = RgbaImage(spec.screenSize, spec.screenSize).circularMasked()
        setBackground(if (state.value.layout.backdrop?.isSource == true) Backdrop(listOf(black), 0, isSource = true) else null)
    }

    private fun tellShortened(film: Film) { film.shortenedTo?.let { say("Long GIF. Its first $it seconds play.") } }

    // ---- the user's own images

    fun addPicture(purpose: Purpose, uri: Uri) = work("Opening image") {
        val film = load(uri, if (purpose == Purpose.BACKGROUND) 640 else spec.screenSize)
        if (purpose == Purpose.BACKGROUND) { mutable.update { it.copy(step = Step.CROP, fitting = film) }; return@work }
        val frames = withContext(Dispatchers.Default) { film.pictures.map { it.limited(spec.screenSize) } }
        if (purpose.hand != null) { useAsHand(purpose.hand, Clip(frames.take(1))); return@work }
        placeOnFace(Clip(frames, film.fps), (spec.screenSize * 0.45).toInt(), spec.center, spec.center)
        tellShortened(film)
    }

    private fun newImage() = generateSequence(1) { it + 1 }.map { "image$it" }.first { name -> state.value.layout.images.none { it.id == name } }

    fun addShape(kind: ShapeKind) {
        val id = newImage()
        editLayout { it.copy(images = it.images + ImageLayer.of(id, Shape(kind, NEW_SHAPE), spec.center, spec.center)) }
        select(Selection.Image(id))
    }

    /** Around the same point, unless there is a new one. */
    fun changeShape(id: String, center: ((Box) -> Pair<Int, Int>)? = null, change: (Shape) -> Shape) = updateImage(id) { layer ->
        val old = layer.shape ?: return@updateImage layer
        val new = change(old).let { it.copy(width = it.width.coerceIn(2, LARGEST_IMAGE), height = it.height.coerceIn(2, LARGEST_IMAGE)) }
        val (x, y) = center?.invoke(new.boxAt(0, 0)) ?: (layer.box.centerX to layer.box.centerY)
        layer.with(new, x.coerceIn(0, spec.screenSize), y.coerceIn(0, spec.screenSize))
    }

    private fun placeOnFace(clip: Clip, longest: Int, centerX: Int, centerY: Int) {
        val id = newImage()
        val (w, h) = clip.first.let { it.width to it.height }
        val box = fitted(w, h, (w * (longest.toDouble() / maxOf(w, h))).toInt(), centerX, centerY)
        editLayout { it.copy(images = it.images + ImageLayer(id, box, clip)) }
        select(Selection.Image(id))
    }

    /** Turns an image on the face into a hand. */
    fun imageToHand(id: String, part: HandPart) = work("Making the hand") {
        val clip = state.value.layout.images.firstOrNull { it.id == id }?.clip ?: return@work
        useAsHand(part, clip)
        editLayout { l -> l.copy(images = l.images.filterNot { it.id == id }) }
        if (clip.moves) say("As a hand, a GIF shows its first picture.")
    }

    /** Turns a hand back into an image that can lie anywhere. */
    fun handToImage(part: HandPart) {
        val hands = state.value.layout.hands ?: return
        val pose = hands.pose(part) ?: return
        val picture = pose.picture ?: return
        setHand(part, picture.replaces)
        placeOnFace(picture.clip, (pose.length / picture.turningPoint).toInt(), hands.centerX, hands.centerY)
    }

    /** Gives the picture of one hand to another, which hands over its own if it has one. */
    fun swapHandPicture(from: HandPart, to: HandPart) {
        val one = state.value.layout.hands?.pose(from) ?: return
        val other = state.value.layout.hands?.pose(to)
        val picture = one.picture ?: return
        setHand(from, other?.picture?.let { one.copy(picture = it.copy(replaces = picture.replaces)) } ?: picture.replaces)
        setHand(to, (other ?: newHand(to)).showing(picture.copy(replaces = other.inScreenshot)))
        select(Selection.Hand(to))
    }

    private suspend fun useAsHand(part: HandPart, clip: Clip) {
        val old = state.value.layout.hands?.pose(part)
        val picture = withContext(Dispatchers.Default) {
            val bare = clip.withCutOut(clip.cutOut || Cutout.edgeColor(clip.original.first()) != null)
            val shape = bare.first.trimmed()
            HandPicture(bare, turns = if (shape.width > shape.height) 3 else 0, replaces = old.inScreenshot).gloveUp()
        }
        setHand(part, (old ?: newHand(part)).showing(picture))
        select(Selection.Hand(part))
    }

    private fun HandPose.showing(picture: HandPicture) = copy(cut = null, size = 1.0, picture = picture)

    /** The hand that the screenshot shows here, if any. */
    private val HandPose?.inScreenshot: HandPose? get() = if (this?.picture != null) this.picture?.replaces else this

    private fun newHand(part: HandPart) = when (part) {
        HandPart.HOUR -> HandPose(304.5, 110, 7, 18)
        HandPart.MINUTE -> HandPose(54.0, 165, 5, 18)
        HandPart.SECOND -> HandPose(216.0, 180, 2, 36)
    }

    /** A box [width] wide in the shape of a [w] x [h] picture, around a point that stays on the screen. */
    private fun fitted(w: Int, h: Int, width: Int, centerX: Int, centerY: Int): Box {
        val scale = (width.toDouble() / w).coerceIn(16.0 / maxOf(w, h), LARGEST_IMAGE.toDouble() / maxOf(w, h))
        val bw = (w * scale).toInt().coerceAtLeast(1)
        val bh = (h * scale).toInt().coerceAtLeast(1)
        return Box(centerX.coerceIn(0, spec.screenSize) - bw / 2, centerY.coerceIn(0, spec.screenSize) - bh / 2, bw, bh)
    }

    private fun updateImage(id: String, change: (ImageLayer) -> ImageLayer) = editLayout { l -> l.images.firstOrNull { it.id == id }?.let { l.replacing(change(it)) } ?: l }

    fun placeImage(id: String, width: Int, centerX: Int, centerY: Int) =
        updateImage(id) { if (it.shape != null) it.with(it.shape!!, centerX.coerceIn(0, spec.screenSize), centerY.coerceIn(0, spec.screenSize)) else it.copy(box = fitted(it.clip.first.width, it.clip.first.height, width, centerX, centerY)) }

    /** As large as the screen, without empty space beside it. */
    fun fillScreen(id: String) = updateImage(id) {
        val picture = it.clip.first
        it.copy(box = fitted(picture.width, picture.height, spec.screenSize * picture.width / minOf(picture.width, picture.height), spec.center, spec.center))
    }

    fun cutOutImage(id: String, on: Boolean) = work("Removing background") {
        val clip = state.value.layout.images.firstOrNull { it.id == id }?.clip ?: return@work
        val changed = withContext(Dispatchers.Default) { clip.withCutOut(on) }
        updateImage(id) { it.copy(clip = changed) }
    }

    fun moveLayer(id: String, up: Boolean) = editLayout { it.moved(id, up) }
    fun moveToEnd(id: String, top: Boolean) = editLayout { it.movedToEnd(id, top) }

    private suspend fun detect(image: RgbaImage, backdrop: Backdrop? = null) {
        mutable.update {
            it.copy(
                step = Step.EDIT, cropped = image, croppedBitmap = image.toBitmap(), selection = null,
                busy = "Detecting parts",
                layout = it.layout.copy(texts = emptyList(), hands = null, meters = emptyList(), backdrop = backdrop),
            ).let { s -> s.copy(kept = s.work, built = false) }
        }
        runDetector(OnDeviceDetector(spec, fonts), image)
        mutable.update { it.copy(kept = it.work) }
    }

    fun detectWithAi(apiKey: String) {
        val image = state.value.cropped ?: return
        work("Detecting with AI") { runDetector(VisionModelDetector(apiKey.trim(), spec), image) }
    }

    private suspend fun runDetector(detector: FaceDetector, image: RgbaImage) {
        val found = detector.detect(image)
        if (state.value.layout.backdrop?.isSource == true) return keepTexts(image, found)
        mutable.update { it.copy(busy = "Matching fonts") }
        val (texts, meters, buttons) = withContext(Dispatchers.Default) {
            val boxes = placesOf(found.texts)
            // Without bars the rest is still worth having.
            val meters = safely("bars", emptyList()) { FigureHandFinder.besideFigure(image, found.hands, MeterFinder.find(image, boxes, found.hands), boxes) }
            val texts = CurvedText.join(found.texts, found.curved, meters)
            val linked = MeterLinker.link(meters, placed(safely("fonts", texts) { fonts.match(found.clear ?: image, texts) }, found.captions), spec)
            Triple(linked.texts, linked.meters, safely("buttons", emptyList()) { if (found.hands?.all.orEmpty().any { it.cut != null }) emptyList() else IconFinder.buttons(found.clear ?: image, placesOf(linked.texts)) })
        }
        mutable.update {
            it.copy(
                layout = it.layout.copy(texts = texts, hands = found.hands, meters = meters, targets = it.layout.targets.ifEmpty { buttons }),
                selection = null,
                message = when {
                    texts.isEmpty() && found.hands == null && meters.isEmpty() -> "Nothing found. Add parts by hand."
                    found.hands == null && texts.none { t -> t.hasHours } -> "No hands found. Select them under Add."
                    else -> null
                },
            )
        }
    }

    /** In a GIF only text is looked for: a hand or bar in one of its pictures would keep moving in the others. */
    private suspend fun keepTexts(image: RgbaImage, found: Detection) {
        mutable.update { it.copy(busy = "Matching fonts") }
        val texts = placed(fonts.match(image, CurvedText.join(found.texts, found.curved, emptyList())), found.captions).map { it.copy(read = it.read.ifEmpty { "?" }) }
        mutable.update { it.copy(layout = it.layout.copy(texts = texts, hands = null, meters = emptyList()), selection = null) }
        if (texts.none { it.hasHours }) addText(null)
    }

    private fun placed(texts: List<TextElement>, captions: Map<String, Pair<String, Box>>) = alignedDate(sameDateLine(texts)).map { text ->
        // Only now, because the letters would mislead the search for the font of the digits.
        val (words, at) = captions[text.id] ?: return@map text.copy(found = text.box, foundCurve = text.curve)
        text.copy(caption = words, box = text.box.copy(w = at.x + at.w - text.box.x)).let { it.copy(found = it.box) }
    }

    // ---- editing

    /** What is selected also shows, when it waits for its turn in a cycle. */
    fun select(selection: Selection?) = mutable.update {
        val id = when (selection) {
            is Selection.Text -> selection.id
            is Selection.Bar -> selection.id
            is Selection.Image -> selection.id
            is Selection.Target -> selection.id
            is Selection.Hand, null -> null
        }
        val owner = id?.let(it.layout::ownerOf)
        it.copy(selection = selection, shown = if (owner == null) it.shown else it.shown + (it.layout.cycleOf(owner.id)!!.id to owner.id))
    }
    fun rename(name: String) = editLayout { it.copy(name = name.take(30)) }
    fun setHourBehindHead(on: Boolean) = editLayout { it.copy(hourBehindHead = on) }
    fun setAlwaysOn(on: Boolean) = editLayout { it.copy(alwaysOnDisplay = on) }
    fun setFlipByTime(on: Boolean) = editLayout { it.copy(flipByTime = on, flipBackground = on && it.figureInBackground) }
    fun setFlipBackground(on: Boolean) = editLayout { it.copy(flipBackground = on) }
    fun setLiftHands(lift: Boolean) = mutable.update { it.copy(liftHands = lift) }
    fun setHandColor(color: Int) = mutable.update { it.copy(handColor = color) }

    fun updateText(id: String, change: (TextElement) -> TextElement) = editLayout { layout ->
        layout.texts.firstOrNull { it.id == id }?.let { layout.replacing(change(it).let { e -> e.copy(box = clamp(e.box), edited = true) }) } ?: layout
    }

    /** One font for the whole face. */
    fun setFont(typeface: String?, font: FontStyle?) = editLayout { it.inFont(typeface, font) }

    /** Every text in the font that looks most like the picture again. */
    fun matchFonts() = editLayout { l -> l.copy(texts = l.texts.map { it.copy(typeface = it.typefaces.firstOrNull() ?: it.typeface) }) }

    fun addText(kind: ComplicationKind?) {
        val size = if (kind == null) Box(133, 190, 200, 70) else if (kind == ComplicationKind.DATE) Box(123, 300, 220, 24) else if (kind == ComplicationKind.HOUR) Box(173, 130, 120, 90) else if (kind == ComplicationKind.MINUTE) Box(173, 245, 120, 90) else Box(198, 300, 70, 26)
        val like = state.value.layout.texts.firstOrNull { it.hasHours } ?: state.value.layout.texts.firstOrNull()
        val element = TextElement(newText(state.value.layout, kind), kind, size, 0xFFFFFFFF.toInt(), typeface = like?.typeface, typefaces = like?.typefaces.orEmpty(), fahrenheit = prefersFahrenheit(), weekFromSunday = weekStartsOnSunday()).withWords()
        if (state.value.layout.texts.any { it.id == element.id }) return
        editLayout { it.copy(texts = it.texts + element) }
        select(Selection.Text(element.id))
    }

    /** A face has one text of each kind, except for the user's own words. */
    private fun newText(layout: WatchfaceLayout, kind: ComplicationKind?) =
        if (kind != ComplicationKind.TEXT) idFor(kind) else generateSequence(1) { it + 1 }.map { "text_$it" }.first { id -> layout.texts.none { it.id == id } }

    private fun TextElement.withWords() = if (kind == ComplicationKind.TEXT) worded(ComplicationKind.TEXT.sample) else this

    /** Over the selected value or bar, otherwise in the middle. */
    fun addTarget() {
        val layout = state.value.layout
        val value = (state.value.selection as? Selection.Text)?.id
        val app = appFor(layout.texts.firstOrNull { it.id == value }?.kind)
        val under = when (val s = state.value.selection) {
            is Selection.Text -> layout.texts.firstOrNull { it.id == s.id }?.box
            is Selection.Bar -> layout.meters.firstOrNull { it.id == s.id }?.shape?.takeIf { it !is MeterShape.Arc }?.bounds // a ring spans the face
            else -> null
        }
        val w = max(under?.w ?: 0, NEW_TARGET)
        val h = max(under?.h ?: 0, NEW_TARGET)
        // Beside the last one, so that two never look like one.
        val aside = if (under == null) (layout.targets.size % 5) * 24 else 0
        val box = Box((under?.centerX ?: spec.center) - w / 2 + aside, (under?.centerY ?: spec.center) - h / 2 + aside, w, h)
        val target = TouchTarget(newTarget(layout), clamp(box, TouchTarget.MIN_SIZE), app, showsWith = value)
        editLayout { it.copy(targets = it.targets + target) }
        select(Selection.Target(target.id))
    }

    private fun newTarget(layout: WatchfaceLayout) = "target_${(layout.targets.mapNotNull { it.id.removePrefix("target_").toIntOrNull() }.maxOrNull() ?: 0) + 1}"

    private fun appFor(kind: ComplicationKind?) = WatchApp.entries.firstOrNull { it.belongsTo(kind) } ?: WatchApp.ACTIVITY

    /** An area that goes through values: battery level, steps and temperature to begin with. A face has one; the second time it is selected. */
    fun addCycle() {
        val layout = state.value.layout
        layout.targets.firstOrNull { it.app == null }?.let { return select(Selection.Target(it.id)) }
        val present = CYCLED.filter { kind -> layout.texts.any { it.kind == kind } }
        val target = TouchTarget(newTarget(layout), Box(spec.center - NEW_TARGET / 2, spec.center - NEW_TARGET / 2, NEW_TARGET, NEW_TARGET), app = null)
        editLayout { l -> (if (present.size > 1) present else CYCLED).fold(l.copy(targets = l.targets + target)) { all, kind -> all.withStep(target.id, kind) }.withRoom(target.id) }
        select(Selection.Target(target.id))
    }

    /** Adds a new part to a cycle; null is the digital time. */
    fun addStep(id: String, kind: ComplicationKind?) {
        editLayout { it.withStep(id, kind) }
        state.value.layout.targets.firstOrNull { it.id == id }?.cycle?.lastOrNull()?.let { showStep(id, it) }
    }

    /** Adds what is on the face already. */
    fun addStep(id: String, part: String) {
        editLayout { it.withStep(id, part) }
        showStep(id, part)
    }

    fun removeStep(id: String, value: String) = editLayout { it.withoutStep(id, value) }

    fun stepUp(id: String, value: String) = updateTarget(id) { t ->
        val at = t.cycle.indexOf(value)
        if (at < 1) t else t.copy(cycle = t.cycle.toMutableList().apply { add(at - 1, removeAt(at)) })
    }

    fun showStep(id: String, value: String) = mutable.update { it.copy(shown = it.shown + (id to value)) }

    fun setSamePlace(id: String, on: Boolean) = editLayout { l ->
        val target = l.targets.firstOrNull { it.id == id } ?: return@editLayout l
        (if (on) l.inOnePlace(target) else l.apart(target)).let { it.copy(targets = it.targets.map { t -> if (t.id == id) t.copy(samePlace = on) else t }) }
    }

    /** What a tap on a value opens, or null for nothing. */
    fun openFrom(value: String, app: WatchApp?) = editLayout { l ->
        val step = l.step(value) ?: return@editLayout l
        val old = l.targets.firstOrNull { it.app != null && it.showsWith == value }
        val targets = when {
            app == null -> l.targets.filterNot { it.app != null && it.showsWith == value }
            old != null -> l.targets.map { if (it.id == old.id) it.copy(app = app) else it }
            else -> {
                val w = max(step.box.w, NEW_TARGET)
                val h = max(step.box.h, TouchTarget.MIN_SIZE + 20)
                l.targets + TouchTarget(newTarget(l), clamp(Box(step.box.centerX - w / 2, step.box.centerY - h / 2, w, h), TouchTarget.MIN_SIZE), app, showsWith = value)
            }
        }
        val cycle = l.cycleOf(value)
        l.copy(targets = targets).let { if (cycle != null && old == null && app != null) it.withRoom(cycle.id) else it }
    }

    /** Moves the area of a cycle off what opens an app, if that takes most of its taps. */
    private fun WatchfaceLayout.withRoom(id: String): WatchfaceLayout {
        val target = targets.firstOrNull { it.id == id } ?: return this
        val near = steps(target).firstOrNull()?.box ?: return this
        return copy(targets = targets.map { if (it.id == id) it.copy(box = roomFor(near, target.box.w.coerceAtMost(NEW_TARGET), spec.screenSize)) else it })
    }

    /** Adds a value to a cycle, and to the face when it isn't there. A new one looks like the first. */
    private fun WatchfaceLayout.withStep(id: String, kind: ComplicationKind?): WatchfaceLayout {
        val target = targets.firstOrNull { it.id == id } ?: return this
        val there = if (kind == ComplicationKind.TEXT) null else texts.firstOrNull { it.kind == kind }
        if (there != null) return withStep(id, there.id)
        val new = run {
            val like = steps(target).firstNotNullOfOrNull { it.text } ?: texts.firstOrNull { it.kind != null && it.takesCaption }
            val look = like ?: texts.firstOrNull()
            val length = kind?.sample?.length ?: 5 // 10:09
            // A long date may have to be smaller to fit on the screen.
            val h = (like?.box?.h ?: 30).coerceAtMost(LONGEST_TEXT * 3 / 2 / length)
            val w = h * length * 2 / 3
            val at = steps(target).firstOrNull { !it.staysPut }?.box ?: like?.box ?: Box(spec.center, 320, 0, 0)
            TextElement(
                newText(this, kind), kind, clamp(Box(at.centerX - w / 2, at.centerY - h / 2, w, h)), look?.color ?: 0xFFFFFFFF.toInt(), look?.font ?: FontStyle.SANS,
                typeface = look?.typeface, typefaces = look?.typefaces.orEmpty(), edited = true, fahrenheit = prefersFahrenheit(), weekFromSunday = weekStartsOnSunday(),
            ).withWords()
        }
        return copy(texts = texts + new).withStep(id, new.id)
    }

    private fun WatchfaceLayout.withStep(id: String, part: String): WatchfaceLayout {
        val target = targets.firstOrNull { it.id == id } ?: return this
        val all = cycled(id, part)
        return if (target.samePlace) all.inOnePlace(all.targets.first { it.id == id }) else all
    }

    fun showImageWith(id: String, value: String?) = updateImage(id) { it.copy(showsWith = value) }

    fun updateTarget(id: String, change: (TouchTarget) -> TouchTarget) = editLayout { layout ->
        layout.copy(targets = layout.targets.map { if (it.id == id) change(it).let { t -> t.copy(box = clamp(t.box, TouchTarget.MIN_SIZE)) } else it })
    }

    /** Takes colour and font from what is under the box now. */
    fun matchPicture(id: String) {
        val image = state.value.cropped ?: return
        updateText(id) { text ->
            val (upright, box) = CurvedText.upright(image, text)
            text.copy(color = ColorPicker.textColor(upright, box), shades = ColorPicker.shades(upright, box))
        }
        work("Matching fonts") {
            val matched = fonts.match(image, state.value.layout.texts).firstOrNull { it.id == id } ?: return@work
            updateText(id) { it.copy(typeface = matched.typeface, typefaces = matched.typefaces) }
        }
    }

    fun setMeter(id: String, kind: ComplicationKind?) = editLayout { l -> l.copy(meters = l.meters.map { if (it.id == id) it.copy(kind = kind, confidence = 1f) else it }) }

    /** Drawn, not taken from the picture, in a color that shows on it. */
    fun addHands() {
        val picture = state.value.cropped ?: return
        val seen = picture.argb.filterIndexed { i, _ -> i % 97 == 0 }
        val bright = seen.sumOf { (it shr 16 and 255) + (it shr 8 and 255) + (it and 255) } / (3 * seen.size) > 127
        setLiftHands(false)
        setHandColor(if (bright) 0xFF101010.toInt() else 0xFFFFFFFF.toInt())
        editLayout {
            it.copy(
                hands = AnalogHands(
                    spec.center, spec.center,
                    newHand(HandPart.HOUR), newHand(HandPart.MINUTE), null,
                ),
            )
        }
        select(Selection.Hand(HandPart.HOUR))
    }

    fun setHand(part: HandPart, pose: HandPose?) = editLayout { layout ->
        val hands = layout.hands ?: AnalogHands(spec.center, spec.center, null, null, null)
        val changed = when (part) {
            HandPart.HOUR -> hands.copy(hour = pose)
            HandPart.MINUTE -> hands.copy(minute = pose)
            HandPart.SECOND -> hands.copy(second = pose)
        }
        layout.copy(hands = changed.takeIf { it.all.isNotEmpty() })
    }

    // ---- selecting a hand in the picture

    private var wand: MagicWand? = null
    private var selecting: Job? = null

    fun startPicking(part: HandPart) {
        val image = state.value.cropped ?: return
        val hands = state.value.layout.hands
        work("Preparing") {
            wand = withContext(Dispatchers.Default) {
                MagicWand(image, hands?.centerX ?: spec.center, hands?.centerY ?: spec.center, state.value.layout.texts.map { it.box })
            }
            mutable.update { it.copy(picking = Picking(part, listOf(hands?.pose(part)?.cut?.pixels ?: Mask(spec.screenSize, spec.screenSize)))) }
        }
    }

    /** Adds or removes the whole area around a tap. */
    fun pick(x: Int, y: Int) = inTurn {
        state.value.picking?.let { select(it.copy(steps = it.steps.takeLast(20) + it.steps.last(), tap = x to y)) }
    }

    fun setTolerance(tolerance: Int) {
        if (state.value.picking?.tolerance == tolerance) return
        mutable.update { it.copy(picking = it.picking?.copy(tolerance = tolerance)) }
        // While the slider moves, only its latest place counts.
        inTurn { state.value.picking?.let { if (it.tolerance == tolerance) select(it) } }
    }

    private fun inTurn(work: suspend () -> Unit) {
        val before = selecting
        selecting = viewModelScope.launch { before?.join(); work() }
    }

    /** Works out the last step again from the one before it. */
    private suspend fun select(next: Picking) {
        val tool = wand ?: return
        val (x, y) = next.tap ?: return
        val before = next.steps[next.steps.size - 2]
        val after = withContext(Dispatchers.Default) {
            val area = tool.select(x, y, next.tolerance) ?: return@withContext null
            Mask(before.width, before.height).also { m ->
                for (i in m.bits.indices) m.bits[i] = if (next.adding) before.bits[i] || area.bits[i] else before.bits[i] && !area.bits[i]
            }
        } ?: return
        mutable.update { s -> s.copy(picking = s.picking?.let { next.copy(steps = next.steps.dropLast(1) + after, tolerance = it.tolerance) }) }
    }

    fun setPickAdding(adding: Boolean) = inTurn { mutable.update { it.copy(picking = it.picking?.copy(adding = adding, tap = null)) } }

    fun undoPick() = inTurn {
        mutable.update { s -> s.copy(picking = s.picking?.let { if (it.steps.size > 1) it.copy(steps = it.steps.dropLast(1), tap = null) else it }) }
    }

    private fun endPicking() {
        selecting?.cancel()
        wand = null
        mutable.update { it.copy(picking = null, message = null) }
    }

    fun finishPicking() {
        val now = state.value.picking ?: return
        val tool = wand ?: return
        work("Cutting out") {
            selecting?.join()
            val hands = state.value.layout.hands
            val other = if (now.part == HandPart.HOUR) hands?.minute else hands?.hour
            val pose = withContext(Dispatchers.Default) { tool.hand((state.value.picking ?: now).steps.last(), other?.cut) }
            if (pose == null) { say("Tap the hand first."); return@work }
            setHand(now.part, pose.copy(size = hands?.pose(now.part)?.size ?: 1.0))
            // Two equally long hands cannot be told apart.
            state.value.layout.hands?.let { h ->
                val hour = h.hour
                val minute = h.minute
                if (hour?.cut != null && minute != null && hour.size == 1.0 && FigureHandFinder.alike(hour, minute)) setHand(HandPart.HOUR, hour.copy(size = FigureHandFinder.HOUR_SIZE))
            }
            endPicking()
            select(Selection.Hand(now.part))
        }
    }

    fun movePivot(dx: Int, dy: Int) = editLayout { layout ->
        layout.copy(hands = layout.hands?.let { it.copy(centerX = it.centerX + dx, centerY = it.centerY + dy) })
    }

    fun deleteSelection() {
        when (val s = state.value.selection) {
            is Selection.Text -> editLayout { l -> l.copy(texts = l.texts.filterNot { it.id == s.id }) }
            is Selection.Hand -> setHand(s.part, null)
            is Selection.Bar -> editLayout { l -> l.copy(meters = l.meters.filterNot { it.id == s.id }) }
            is Selection.Image -> editLayout { l -> l.copy(images = l.images.filterNot { it.id == s.id }) }
            is Selection.Target -> editLayout { l ->
                // All values show again, so they can't stay on top of each other.
                val cycle = l.cycles.firstOrNull { it.id == s.id }
                (if (cycle != null && cycle.samePlace) l.apart(cycle) else l).let { it.copy(targets = it.targets.filterNot { t -> t.id == s.id }) }
            }
            null -> return
        }
        select(null)
    }

    private fun editLayout(change: (WatchfaceLayout) -> WatchfaceLayout) =
        mutable.update { it.copy(layout = change(it.layout)) }

    private fun clamp(box: Box, least: Int = 8): Box {
        val w = box.w.coerceIn(least, spec.screenSize)
        val h = box.h.coerceIn(least, spec.screenSize)
        return Box(box.x.coerceIn(0, spec.screenSize - w), box.y.coerceIn(0, spec.screenSize - h), w, h)
    }

    // ---- gallery

    /** Runs beside everything else, so a slow connection never blocks making a face from a screenshot. */
    fun loadGallery() {
        if (state.value.galleryLoading) return
        mutable.update { it.copy(galleryLoading = true, galleryProblem = null) }
        viewModelScope.launch {
            try {
                val faces = galleryFiles.faces()
                mutable.update { it.copy(gallery = faces) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutable.update { it.copy(galleryProblem = e.message ?: "Could not load the gallery.") }
            } finally {
                mutable.update { it.copy(galleryLoading = false) }
            }
        }
    }

    /** The home screen with nothing chosen, keeping the gallery. */
    private fun fresh(now: FaceState) =
        FaceState(gallery = now.gallery, galleryLoading = now.galleryLoading, galleryProblem = now.galleryProblem, showLinks = now.showLinks)

    fun showLinks(links: Boolean) = mutable.update { it.copy(showLinks = links) }
    fun closeProblem() = mutable.update { it.copy(message = null, trouble = false, failed = null) }

    /** The maker's own picture, for makers on GitHub. */
    val avatars = mutableMapOf<String, Bitmap>()
    suspend fun avatar(face: GalleryFace): Bitmap? = galleryFiles.avatar(face)?.also { avatars[face.author] = it }

    suspend fun preview(face: GalleryFace): Bitmap? = 
        (library.picture(face.id) ?: if (face.source.isEmpty()) null else galleryFiles.preview(face))?.also { previews[face.id] = it }

    fun choose(face: GalleryFace, version: GalleryFace.Version? = face.versions.firstOrNull()) = work("Downloading ${face.name}") {
        mutable.update { it.copy(failed = if (face.isLink) face else null) }
        val packages = if (version != null) galleryFiles.linked(face, version) else ZpkPackager.open(galleryFiles.zpk(face))
        val picture = previews[face.id] ?: preview(face)
        val link = offer(face, version?.name, packages, picture)
        mutable.update {
            it.copy(
                step = Step.INSTALL, chosen = face, version = version, failed = null, preview = picture, packages = packages,
                qrText = link, online = false, itemId = face.id,
            )
        }
    }

    fun openFaceFile(uri: Uri) = work("Opening the watch face") { showOwn(faceFiles.file(uri)) }
    fun openFaceFolder(tree: Uri) = work("Opening the watch face") { showOwn(faceFiles.folder(tree)) }

    private suspend fun showOwn(opened: FaceFiles.Opened) {
        val face = GalleryFace("file-" + opened.sha256.take(16), opened.name, author = "", license = null, source = "", sha256 = null)
        val picture = pictureInside(opened.packages)
        val link = offer(face, null, opened.packages, picture)
        mutable.update {
            fresh(it).copy(step = Step.INSTALL, chosen = face, preview = picture, packages = opened.packages, qrText = link, busy = it.busy, itemId = face.id)
        }
    }

    // ---- building and installing

    /** Shows the face in the editor as it runs on the watch. */
    fun preview() {
        val now = state.value
        val image = now.cropped ?: return
        work("Preparing preview") {
            val live = live(image, now.layout, now.liftHands, now.handColor)
            mutable.update { if (it.step == Step.EDIT) it.copy(live = live) else it }
        }
    }

    fun closePreview() = mutable.update { it.copy(live = null) }

    private suspend fun live(image: RgbaImage, layout: WatchfaceLayout, liftHands: Boolean, handColor: Int) = withContext(Dispatchers.Default) {
        layout.texts.flatMap { it.fontsUsed }.distinct().forEach { fonts.load(it) }
        LiveFace(layout, builder.build(image, layout, liftHands, handColor, withImages = false))
    }

    private class Made(val face: GalleryFace, val packages: ZpkPackager.Packages, val preview: Bitmap, val live: LiveFace, val project: ByteArray, val draft: ByteArray)

    private suspend fun make(now: FaceState, image: RgbaImage): Made {
        val used = now.layout.texts.flatMap { it.fontsUsed }.distinct()
        used.forEach { fonts.load(it) }
        return withContext(Dispatchers.Default) {
            val layout = now.layout.copy(name = now.layout.name.ifBlank { "My face" })
            val assets = builder.build(image, layout, now.liftHands, now.handColor)
            val id = WatchfaceProjectGenerator.appIdFor(projectKey)
            val packages = packager.build(layout, assets, id, System.currentTimeMillis() / 1000)
            val folder = File(getApplication<Application>().cacheDir, "project")
            generator.writeProject(layout, assets, id, folder)
            File(folder, "fonts").apply { deleteRecursively(); mkdirs() }.let { to -> used.forEach { fonts.copy(it, File(to, "$it.ttf")) } }
            val face = GalleryFace(GalleryFace.MADE + projectKey, layout.name, now.origin?.author.orEmpty(), now.origin?.license, source = "", sha256 = null)
            Made(
                face, packages, PreviewRenderer.render(layout, assets, spec).toBitmap(), LiveFace(layout, assets), zipFolder(folder),
                Draft(image, layout, now.liftHands, now.handColor).toBytes(),
            )
        }
    }

    fun build() {
        val now = state.value
        val image = now.cropped ?: return
        work("Building the watch face") {
            val made = make(now, image)
            val link = offer(made.face, null, made.packages, made.preview, made.draft, now.work)
            mutable.update {
                it.copy(
                    step = Step.INSTALL, preview = made.preview, live = made.live, packages = made.packages, projectZip = made.project, qrText = link, online = false,
                    itemId = made.face.id, built = library.items.value.none { item -> item.face.id == made.face.id },
                )
            }
            if (now.origin != null) keepOffered() // it came from My Faces, so that is where the result belongs
        }
    }

    /** Keeps the face in My Faces and leaves the editor. If that fails, the editor stays open. */
    fun saveAndLeave() {
        val now = state.value
        val image = now.cropped ?: return
        stay()
        work("Saving the face") {
            val made = make(now, image)
            library.add(Library.Item(made.face, null), made.packages.zpk, made.preview, made.draft)
            previews[made.face.id] = made.preview
            // An earlier version that Zepp may still fetch must not replace this one.
            if (offered?.item?.face?.id == made.face.id) offered = null
            show(Tab.ITEMS)
            mutable.update { fresh(it).copy(busy = it.busy) }
        }
    }

    fun leaveWithoutSaving() {
        mutable.update { s -> s.kept?.let { s.copy(layout = it.layout, liftHands = it.liftHands, handColor = it.handColor, built = false, leaving = false) } ?: s.copy(leaving = false) }
        leave()
    }

    fun stay() = mutable.update { it.copy(leaving = false) }

    fun installOverBluetooth() {
        val file = state.value.packages?.deviceZip ?: return
        work("Sending to watch. Stay on this screen.") {
            installer.install(file) { sent -> mutable.update { it.copy(progress = sent) } }
            runCatching { keepOffered() } // the watch has it, even if this phone is out of space
            say("Installed. Not showing? Hold the watch screen and swipe to it.")
        }
    }

    fun useOnlineLink() {
        val zpk = state.value.packages?.zpk ?: return
        work("Making an online link") {
            val link = state.value.chosen?.takeIf { it.isStored }?.let(Gallery::onlineLink) ?: uploadTemporarily(zpk)
            mutable.update { it.copy(qrText = link, online = true) }
        }
    }

    fun back() {
        val now = state.value
        if (now.picking != null) endPicking()
        else if (now.step == Step.EDIT && now.unsaved) mutable.update { it.copy(leaving = true) }
        else leave()
    }

    private fun leave() = mutable.update {
        when (it.step) {
            Step.INSTALL -> if (it.chosen != null) fresh(it) else it.copy(step = Step.EDIT, live = null)
            Step.CROP -> if (it.fitting != null) it.copy(step = Step.EDIT, fitting = null) else fresh(it)
            Step.EDIT -> if (it.photo != null) it.copy(step = Step.CROP) else fresh(it)
            else -> fresh(it)
        }
    }

    /** Gives [done] the names of the new fonts and, if some file had none, why. */
    fun addFonts(files: List<Uri>, done: (List<String>, String?) -> Unit) {
        viewModelScope.launch {
            var problem: String? = null
            val names = files.flatMap { file ->
                try { fonts.add(file) } catch (e: IOException) { problem = e.message; emptyList() } catch (e: SecurityException) { problem = "Couldn't open the file."; emptyList() }
            }
            done(names, problem)
        }
    }

    fun removeFont(name: String) {
        if (preferences.appFont.value == name) preferences.setAppFont(null)
        if (preferences.headingFont.value == name) preferences.setHeadingFont(null)
        preferences.setFontHidden(name, false)
        fonts.remove(name)
    }

    fun warn(problem: String) = mutable.update { it.copy(message = problem, trouble = true) }

    fun say(message: String?) = mutable.update { it.copy(message = message, trouble = false) }

    private fun work(label: String, block: suspend () -> Unit) {
        if (state.value.busy != null) return
        mutable.update { it.copy(busy = label, message = null, trouble = false) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutable.update { it.copy(message = e.message ?: "$label failed", trouble = true) }
            } catch (e: OutOfMemoryError) {
                mutable.update { it.copy(message = "Not enough memory. Use fewer or smaller GIFs.", trouble = true) }
            } finally {
                mutable.update { it.copy(busy = null, progress = null) }
            }
        }
    }

    private companion object {
        const val LARGEST_IMAGE = 600
        const val NEW_SHAPE = 0xFF5B8CFF.toInt()
        const val NEW_TARGET = 90
        const val LONGEST_TEXT = 300
        val CYCLED = listOf(ComplicationKind.BATTERY, ComplicationKind.STEPS, ComplicationKind.TEMPERATURE)
    }

    private fun zipFolder(folder: File): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            folder.walkTopDown().filter { it.isFile }.forEach {
                zip.putNextEntry(ZipEntry(it.relativeTo(folder).invariantSeparatorsPath))
                zip.write(it.readBytes())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}

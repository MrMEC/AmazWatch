package dev.faceforge.app

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.faceforge.core.FaceAssets
import dev.faceforge.core.GifReader
import dev.faceforge.core.HandSprite
import dev.faceforge.core.Motion
import dev.faceforge.core.PreviewRenderer
import dev.faceforge.core.RgbaImage
import dev.faceforge.core.WatchfaceLayout
import kotlinx.coroutines.delay
import java.io.IOException
import kotlin.math.max

/** A picture from the phone, or the pictures of a GIF. */
class Film(val pictures: List<Bitmap>, val fps: Int = 0, /** How much of a long GIF is left, in seconds. */ val shortenedTo: Int? = null) {
    val first: Bitmap get() = pictures.first()
    val moves: Boolean get() = pictures.size > 1
    fun at(seconds: Float): Bitmap = pictures[(seconds * fps).toInt() % pictures.size]
}

private const val LARGEST_FILE = 40_000_000

/** Loads a picked picture. The sides of a GIF are kept below [longest], because it holds many pictures. */
fun loadFilm(resolver: ContentResolver, uri: Uri, longest: Int): Film {
    val file = resolver.openInputStream(uri)?.use { input ->
        val head = input.readNBytes(14)
        if (!GifReader.isGif(head)) null else head + input.readNBytes(LARGEST_FILE)
    } ?: return Film(listOf(loadScreenshot(resolver, uri)))
    if (file.size > LARGEST_FILE) throw IOException("This GIF is too large.")
    val reader = GifReader(file)
    val plan = reader.plan()
    val scale = (longest.toFloat() / max(reader.width, reader.height)).coerceAtMost(1f)
    val wanted = plan.picks.toSet()
    val pictures = HashMap<Int, Bitmap>()
    reader.read(plan.picks.last()) { i, image -> if (i in wanted) pictures[i] = image.toBitmap().smaller(scale) }
    return Film(plan.picks.map(pictures::getValue), plan.fps, (plan.picks.size / plan.fps).takeIf { plan.shortened })
}

private fun Bitmap.smaller(scale: Float): Bitmap =
    if (scale >= 1f) this else Bitmap.createScaledBitmap(this, (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), true)

/** At most [longest] pixels on its longer side. */
fun Bitmap.limited(longest: Int): RgbaImage = smaller(longest.toFloat() / max(width, height)).toRgba()

/** Seconds since it came on screen. Read it only while drawing, so nothing else is redone for each picture. */
@Composable
fun animationTime(moves: Boolean): State<Float> = produceState(0f, moves) {
    val start = System.nanoTime()
    while (moves) { value = (System.nanoTime() - start) / 1e9f; delay(1000L / GifReader.MAX_FPS) }
}

fun Motion.piece(fromX: Int = 0, fromY: Int = 0) = EditorParts.Piece(frames.map { it.toBitmap().asImageBitmap() }, fps, x - fromX, y - fromY)

/** The parts of a face as the editor draws them. Images are not among them, because the layout holds those itself. */
class EditorParts private constructor(val background: ImageBitmap, val motion: Piece?, val pieces: Map<String, Piece>, val head: Piece?, val headInBackground: Boolean) {
    /** Text is placed from the corner of its box, a hand from the center of the dial, everything else on the screen. */
    class Piece(val pictures: List<ImageBitmap>, val fps: Int, val x: Int, val y: Int) {
        fun at(seconds: Float) = pictures[(seconds * fps).toInt() % pictures.size]
    }

    companion object {
        fun of(layout: WatchfaceLayout, assets: FaceAssets): EditorParts {
            fun HandSprite.piece() = Piece(listOf(image.toBitmap().asImageBitmap()), 0, -pivotX, -pivotY)
            val pieces = buildMap {
                for (text in layout.texts) PreviewRenderer.text(text, assets, layout = layout)?.let { put(text.id, it.piece(text.box.x, text.box.y)) }
                for (meter in layout.meters) PreviewRenderer.meter(meter, assets)?.let { put(meter.id, it.piece()) }
                assets.hands?.hour?.let { put(WatchfaceLayout.HOUR, it.piece()) }
                assets.hands?.minute?.let { put(WatchfaceLayout.MINUTE, it.piece()) }
                assets.hands?.second?.let { put(WatchfaceLayout.SECOND, it.piece()) }
            }
            // With what lies around it filled in: drawn larger, the edges of holes would let the first picture shine through.
            val motion = assets.motion?.let { m ->
                val under = assets.background.part(m.x, m.y, m.frames.first().width, m.frames.first().height)
                Motion(m.frames.map { frame -> under.copy().also { it.draw(frame, 0, 0) } }, m.x, m.y, m.fps)
            }
            return EditorParts(assets.background.toBitmap().asImageBitmap(), motion?.piece(), pieces, assets.head?.piece(), assets.headInBackground)
        }
    }
}

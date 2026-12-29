package dev.faceforge.app

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import dev.faceforge.core.FontStyle
import dev.faceforge.core.ComplicationKind
import dev.faceforge.core.GlyphRenderer
import dev.faceforge.core.RgbaImage
import dev.faceforge.core.TextElement
import kotlin.math.ceil
import kotlin.math.max

fun Bitmap.toRgba(): RgbaImage {
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    return RgbaImage(width, height, pixels)
}

fun RgbaImage.toBitmap(): Bitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)

/** Loads a picked image upright and no larger than 2048 px, so a 50 MP photo cannot exhaust memory. */
fun loadScreenshot(resolver: ContentResolver, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longest = max(info.size.width, info.size.height)
        if (longest > 2048) {
            val scale = 2048f / longest
            decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
        }
    }

/** How the user has placed the screenshot under the round crop window (values in view pixels). */
data class CropTransform(val scale: Float = 1f, val rotation: Float = 0f, val dx: Float = 0f, val dy: Float = 0f) {
    /** Maps bitmap pixels into a square window whose side is [window] pixels. */
    fun matrix(bitmap: Bitmap, window: Float): Matrix {
        val fit = window / minOf(bitmap.width, bitmap.height)
        return Matrix().apply {
            postTranslate(-bitmap.width / 2f, -bitmap.height / 2f)
            postScale(fit * scale, fit * scale)
            postRotate(rotation)
            postTranslate(window / 2 + dx, window / 2 + dy)
        }
    }
}

/** Renders the crop at the watch's native resolution. */
fun cropToWatch(bitmap: Bitmap, crop: CropTransform, window: Float, size: Int): RgbaImage {
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val matrix = crop.matrix(bitmap, window).apply { postScale(size / window, size / window) }
    Canvas(out).apply {
        drawColor(android.graphics.Color.BLACK)
        drawBitmap(bitmap, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
    return out.toRgba().circularMasked()
}

/** Draws replacement digits and words with the matched font, or one of the phone's own. */
class CanvasGlyphRenderer(private val fonts: Fonts) : GlyphRenderer {
    override fun render(text: String, height: Int, element: TextElement, cellWidth: Int?, room: Int): RgbaImage {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = element.color
            typeface = element.typeface?.let(fonts::typeface) ?: typefaceFor(element.font)
            textSize = 100f
            // Equal-width digits, so the clock does not wobble, but not in a date, where nothing has to line up. All on one line.
            fontFeatureSettings = if (element.kind == ComplicationKind.DATE || element.kind == ComplicationKind.TEXT) "lnum" else "tnum, lnum"
        }
        // Size by digit height: the detected box hugs the digits, not the font's line height.
        val bounds = Rect()
        paint.getTextBounds("0", 0, 1, bounds)
        paint.textSize = 100f * (height - 2) / bounds.height().coerceAtLeast(1)
        paint.getTextBounds("0", 0, 1, bounds)

        val advance = paint.measureText(text)
        val width = cellWidth ?: ceil(advance).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height + 2 * room, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawText(text, (width - advance) / 2, room + height - 1f - bounds.bottom, paint)
        return bitmap.toRgba()
    }

    private fun typefaceFor(font: FontStyle): Typeface = when (font) {
        FontStyle.SANS -> Typeface.create("sans-serif", Typeface.NORMAL)
        FontStyle.BOLD -> Typeface.create("sans-serif", Typeface.BOLD)
        FontStyle.LIGHT -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        FontStyle.CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        FontStyle.MONO -> Typeface.create("monospace", Typeface.BOLD)
        FontStyle.SERIF -> Typeface.create("serif", Typeface.NORMAL)
    }
}

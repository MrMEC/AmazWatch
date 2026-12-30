package dev.faceforge.app

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Base64
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dev.faceforge.core.AnalogHands
import dev.faceforge.core.Align
import dev.faceforge.core.Box
import dev.faceforge.core.ClockFinder
import dev.faceforge.core.ColorPicker
import dev.faceforge.core.ComplicationKind
import dev.faceforge.core.CurvedText
import dev.faceforge.core.DeviceSpec
import dev.faceforge.core.FigureHandFinder
import dev.faceforge.core.FontStyle
import dev.faceforge.core.HandDetector
import dev.faceforge.core.HandPose
import dev.faceforge.core.IconFinder
import dev.faceforge.core.Inpainter
import dev.faceforge.core.RgbaImage
import dev.faceforge.core.ShapeReader
import dev.faceforge.core.TextBoxSnapper
import dev.faceforge.core.TextClassifier
import dev.faceforge.core.TextElement
import dev.faceforge.core.TextHit
import dev.faceforge.core.placesOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max

data class Detection(
    val texts: List<TextElement>, val hands: AnalogHands?,
    /** Words that belong to a text, by its id. */
    val captions: Map<String, Pair<String, Box>> = emptyMap(),
    /** Values that run along a circle. */
    val curved: List<TextElement> = emptyList(),
    /** The picture without the hands, where it shows texts better. */
    val clear: RgbaImage? = null,
)

/** One part of the detection that fails must not take the others with it. */
inline fun <T> safely(what: String, otherwise: T, find: () -> T): T = try {
    find()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.w("AmazWatch", "Could not look for $what", e)
    otherwise
}

fun interface FaceDetector {
    suspend fun detect(image: RgbaImage): Detection
}

/** Default: runs entirely on the phone. ML Kit reads the text, [ClockFinder] and [HandDetector] find the time by its shape. */
class OnDeviceDetector(private val spec: DeviceSpec, private val fonts: Fonts) : FaceDetector {
    override suspend fun detect(image: RgbaImage): Detection {
        val bitmap = image.toBitmap()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val sheets = withContext(Dispatchers.Default) { safely("curved text", emptyList()) { CurvedText.sheets(image, spec.center, spec.center) } }
        val (read, curvedHits, sideways) = try {
            val numbers = sheets.map { fonts.read(it.image) }
            val closeUps = CurvedText.closeUps(sheets, numbers)
            val close = closeUps?.let { recognizer.read(it.image.toBitmap(), Box(0, 0, it.image.width, it.image.height), 3) }.orEmpty()
            val curvedHits = sheets.mapIndexed { i, sheet ->
                val whole = recognizer.read(sheet.image.toBitmap(), Box(0, 0, sheet.image.width, sheet.image.height), 3)
                sheet to CurvedText.joined(sheet, whole + closeUps?.on(i, close).orEmpty(), numbers[i])
            }
            Log.i("AmazWatch", "Read close up: " + close.joinToString { "${it.text} ${it.box.x},${it.box.y},${it.box.w},${it.box.h}" } + "; by shape: " + numbers.map { it.map(TextHit::text) })
            val sideways = listOf(90, 270).flatMap { turned ->
                val upright = CurvedText.sideways(image, turned)
                recognizer.read(upright.toBitmap(), Box(0, 0, upright.width, upright.height), 2).flatMap { it.words.ifEmpty { listOf(it) } }
                    .filter { it.text.trim().uppercase() in listOf("AM", "PM") }.map { hit ->
                        val at = TextBoxSnapper.snap(upright, hit.box)
                        TextElement(
                            idFor(ComplicationKind.AM_PM), ComplicationKind.AM_PM, CurvedText.fromSideways(at, turned, image), ColorPicker.textColor(upright, at),
                            confidence = 0.8f, read = hit.text.trim().uppercase(), turned = turned,
                        )
                    }
            }
            Triple(recognizer.readAll(bitmap), curvedHits, sideways)
        } finally {
            recognizer.close()
        }
        val (upright, hits) = texts(image, read)
        curvedHits.forEachIndexed { i, (_, found) -> Log.i("AmazWatch", "Read on sheet $i: " + found.joinToString { "${it.text} ${it.box.x},${it.box.y},${it.box.w},${it.box.h}" }) }
        // Hands hide a part of what they lie over, so without them there is more to read.
        val barred = withContext(Dispatchers.Default) {
            val places = placesOf(upright + sideways)
            val boxes = places + upright.mapNotNull { text -> TextClassifier.captionBehind(text.kind, text.box, hits)?.let { (_, at) -> TextBoxSnapper.snap(image, at, places) } }
            safely("hands", null) { FigureHandFinder.find(image, spec.center, spec.center, boxes) ?: HandDetector.detect(image, spec.center, spec.center, boxes) }
        }
        val clear = barred?.let { withContext(Dispatchers.Default) { safely("what is under the hands", null) { Inpainter.withoutHands(image, it) } } }
        val all = if (barred == null || clear == null) upright else safely("text under the hands", upright) {
            val again = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val under = try { again.readAll(clear.toBitmap()) } finally { again.close() }
            TextClassifier.merged(upright, texts(clear, under).first, barred, spec, { it.kind }, { it.box }, { it.confidence })
        }
        return withContext(Dispatchers.Default) {
            // A word on its side only says which half of the day it is when there is a digital time.
            val texts = all + sideways.take(if (all.any { it.hasHours } && all.none { it.kind == ComplicationKind.AM_PM }) 1 else 0)
            val captions = texts.mapNotNull { text -> TextClassifier.captionBehind(text.kind, text.box, hits)?.let { (word, at) -> text.id to (word to TextBoxSnapper.snap(image, at, texts.map { it.box })) } }.toMap()
            val curved = safely("curved text", emptyList()) {
                CurvedText.find(image, curvedHits, TextElement("", null, Box(0, 0, 1, 1), 0, fahrenheit = prefersFahrenheit(), weekFromSunday = weekStartsOnSunday()))
            }
            Detection(texts, barred, captions, curved, clear)
        }
    }

    /** The texts in [image] by what ML Kit [read] and by their shape, with all that stands there. */
    private suspend fun texts(image: RgbaImage, read: List<TextHit>): Pair<List<TextElement>, List<TextHit>> {
        val shapes = fonts.read(image)
        val icons = HashMap<Box, IconFinder.Icon?>()
        fun icon(box: Box) = icons.getOrPut(box) { IconFinder.beside(image, box, shapes.filter { it.text.length > 1 }.map { it.box }) }
        val hits = ShapeReader.join(read, shapes) { icon(it)?.box }
        Log.i("AmazWatch", "Read: " + read.flatMap { it.words.ifEmpty { listOf(it) } }.joinToString { "${it.text} ${it.box.x},${it.box.y},${it.box.w},${it.box.h}" } + "; by shape: " + shapes.joinToString { it.text } + "; joined: " + hits.joinToString { "${it.text} ${it.box.x},${it.box.y},${it.box.w},${it.box.h}" })
        return withContext(Dispatchers.Default) {
            val guesses = TextClassifier.classify(hits, spec, ClockFinder.find(image), ::icon)
            guesses.map { guess ->
                val box = if (guess.exact) guess.box else if (guess.kind == ComplicationKind.DATE) TextBoxSnapper.snapLine(image, guess.box) else TextBoxSnapper.snap(image, guess.box, guesses.map { it.box } + guesses.mapNotNull { it.icon?.box })
                guess.fill(TextElement(
                    id = idFor(guess.kind),
                    kind = guess.kind,
                    box = box,
                    color = ColorPicker.textColor(image, box),
                    font = if (guess.kind == null) FontStyle.BOLD else FontStyle.SANS,
                    confidence = guess.confidence,
                    read = guess.text,
                    shades = ColorPicker.shades(image, box),
                    fahrenheit = prefersFahrenheit(),
                    weekFromSunday = weekStartsOnSunday(),
                    // Lined up with its caption: a longer value then grows to the right.
                    align = if (guess.kind != null && hits.any { abs(it.box.x - box.x) <= 3 && abs(it.box.centerY - box.centerY) in box.h * 2 / 3..box.h * 2 && it.box.w != box.w }) Align.LEFT else Align.CENTER,
                ))
            } to hits
        }
    }
}

/** Once as a whole, then closer up in overlapping parts, because small values are easily missed. */
private suspend fun TextRecognizer.readAll(picture: Bitmap): List<TextHit> {
    val part = picture.width * 3 / 5
    val far = picture.width - part
    return read(picture, Box(0, 0, picture.width, picture.height), 2) +
        listOf(0 to 0, far to 0, 0 to far, far to far).flatMap { (x, y) -> read(picture, Box(x, y, part, part), 4) }
}

/** Text turned by more degrees is not read where it is. */
private const val SLANTED = 12f

/** Reads one [area] of the picture, enlarged [zoom] times. */
private suspend fun TextRecognizer.read(picture: Bitmap, area: Box, zoom: Int): List<TextHit> {
    val large = Bitmap.createScaledBitmap(Bitmap.createBitmap(picture, area.x, area.y, area.w, area.h), area.w * zoom, area.h * zoom, true)
    val result = suspendCancellableCoroutine { continuation ->
        process(InputImage.fromBitmap(large, 0))
            .addOnSuccessListener { continuation.resume(it) }
            .addOnFailureListener { continuation.resumeWithException(it) }
    }
    return result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
        fun hit(text: String, at: Rect, words: List<TextHit> = emptyList()) =
            TextHit(text, Box(area.x + at.left / zoom, area.y + at.top / zoom, max(1, at.width() / zoom), max(1, at.height() / zoom)), words)
        val at = line.boundingBox ?: return@mapNotNull null
        if (abs(line.angle) > SLANTED) return@mapNotNull null // it runs along a circle, or on its side
        // Text at the edge of a part is cut off. Another part has all of it.
        fun cut(start: Int, end: Int, from: Int, size: Int, whole: Int) = (from > 0 && start < 3 * zoom) || (from + size < whole && end > (size - 3) * zoom)
        if (cut(at.left, at.right, area.x, area.w, picture.width) || cut(at.top, at.bottom, area.y, area.h, picture.height)) return@mapNotNull null
        val words = line.elements.flatMap { e ->
            val whole = listOfNotNull(e.boundingBox?.let { hit(e.text, it) })
            val letters = e.symbols.mapNotNull { s -> s.boundingBox?.let { hit(s.text, it) } }
            if (letters.size == e.symbols.size && letters.size > 1) TextHit.words(letters) else whole
        }
        hit(line.text, at, words)
    }
}

/** Optional: a vision model copes better with busy dials. Sends the cropped image to Anthropic's API. */
class VisionModelDetector(private val apiKey: String, private val spec: DeviceSpec) : FaceDetector {

    override suspend fun detect(image: RgbaImage): Detection = withContext(Dispatchers.IO) {
        val content = JSONObject()
            .put("model", MODEL)
            .put("max_tokens", 4096)
            .put(
                "messages",
                org.json.JSONArray().put(
                    JSONObject().put("role", "user").put(
                        "content",
                        org.json.JSONArray()
                            .put(
                                JSONObject().put("type", "image").put(
                                    "source",
                                    JSONObject().put("type", "base64").put("media_type", "image/png")
                                        .put("data", Base64.encodeToString(image.toPng(), Base64.NO_WRAP)),
                                ),
                            )
                            .put(JSONObject().put("type", "text").put("text", PROMPT)),
                    ),
                ),
            )
        val connection = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 120_000
            connection.doOutput = true
            connection.setRequestProperty("content-type", "application/json")
            connection.setRequestProperty("anthropic-version", "2023-06-01")
            connection.setRequestProperty("x-api-key", apiKey)
            connection.outputStream.use { it.write(content.toString().toByteArray()) }
            if (connection.responseCode != 200) {
                val error = connection.errorStream?.bufferedReader()?.readText().orEmpty()
                throw IOException("AI detection failed (${connection.responseCode}): ${error.take(200)}")
            }
            val blocks = JSONObject(connection.inputStream.bufferedReader().readText()).getJSONArray("content")
            val text = (0 until blocks.length()).map { blocks.getJSONObject(it) }.filter { it.optString("type") == "text" }
                .joinToString("") { it.getString("text") }
            parse(text, image)
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(reply: String, image: RgbaImage): Detection {
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) throw IOException("The AI reply did not contain a layout")
        val json = JSONObject(reply.substring(start, end + 1))

        val texts = mutableListOf<TextElement>()
        val list = json.optJSONArray("texts")
        for (i in 0 until (list?.length() ?: 0)) {
            val item = list!!.getJSONObject(i)
            val name = item.getString("kind")
            val kind = if (name == "TIME") null else ComplicationKind.entries.firstOrNull { it.name == name } ?: continue
            if (texts.any { it.kind == kind }) continue
            val b = item.getJSONArray("box")
            val x = b.getInt(0).coerceIn(0, spec.screenSize - 8)
            val y = b.getInt(1).coerceIn(0, spec.screenSize - 8)
            val box = Box(x, y, b.getInt(2).coerceIn(8, spec.screenSize - x), b.getInt(3).coerceIn(8, spec.screenSize - y))
            val font = FontStyle.entries.firstOrNull { it.name == item.optString("font") } ?: FontStyle.SANS
            texts += TextElement(idFor(kind), kind, box, ColorPicker.textColor(image, box), font, item.optDouble("confidence", 0.8).toFloat(), shades = ColorPicker.shades(image, box), fahrenheit = prefersFahrenheit())
        }

        val hands = json.optJSONObject("hands")?.let { h ->
            fun pose(key: String) = h.optJSONObject(key)?.let {
                HandPose(
                    angle = it.getDouble("angle").mod(360.0),
                    length = it.getInt("length").coerceIn(20, spec.center),
                    halfWidth = (it.getInt("width") / 2).coerceIn(1, 24),
                    tail = it.optInt("tail", 0).coerceIn(0, 90),
                )
            }
            val pivot = h.optJSONArray("pivot")
            AnalogHands(
                pivot?.optInt(0, spec.center) ?: spec.center, pivot?.optInt(1, spec.center) ?: spec.center,
                pose("hour"), pose("minute"), pose("second"),
            )
        }?.takeIf { it.all.isNotEmpty() }
        // The model names angles and lengths only. A figure's arms need their shape as well.
        val figure = hands?.let { FigureHandFinder.find(image, spec.center, spec.center, texts.map { it.box }) }
        return Detection(texts, figure ?: hands)
    }

    companion object {
        // Any vision-capable model works; check the current list at https://docs.claude.com
        const val MODEL = "claude-sonnet-5-6"

        val PROMPT = """
            This is a round smartwatch face, exactly 466 x 466 pixels. The origin is the top-left corner,
            x grows right, y grows down. Find the parts that change over time. Ignore printed dial numerals,
            tick marks, logos and decoration.

            Reply with one JSON object and nothing else:
            {
              "texts": [
                {"kind": "TIME", "box": [x, y, width, height], "font": "BOLD", "confidence": 0.9}
              ],
              "hands": {
                "pivot": [x, y],
                "hour":   {"angle": 304.5, "length": 110, "width": 14, "tail": 18},
                "minute": {"angle": 54.0,  "length": 168, "width": 10, "tail": 18},
                "second": {"angle": 216.0, "length": 180, "width": 3,  "tail": 36}
              }
            }

            Rules:
            - kind is one of TIME, HOUR and MINUTE (when these stand apart, instead of TIME), BATTERY, STEPS, HEART_RATE, CALORIES, TEMPERATURE, HIGH and LOW (today's highest and lowest temperature), DAY, MONTH, WEEKDAY,
              AM_PM, DISTANCE (kilometers), MILES, SUNRISE, SUNSET, SECOND_TIME (the time in another place),
              SECONDS, WEEK (the number of the week), DATE (a weekday, month or day written out on one line).
              Use nearby icons to tell bare numbers apart. Use each kind at most once.
            - TIME covers hours and minutes together, without seconds or AM/PM.
            - box must hug the glyphs tightly and must not include icons or labels.
            - font is one of SANS, BOLD, LIGHT, CONDENSED, MONO, SERIF: the closest match.
            - angle is degrees clockwise from 12 o'clock. length runs from pivot to tip. tail is the part
              behind the pivot. All in pixels.
            - The hour hand must sit between hour marks in agreement with the minute hand.
            - Set "hands" to null on a digital face. Set a missing hand to null.
        """.trimIndent()
    }
}

fun idFor(kind: ComplicationKind?): String = kind?.name?.lowercase() ?: "time"

/** Where the phone's region measures temperatures in Fahrenheit. */
/** In the US, Canada and Japan among others, unlike in Europe. */
fun weekStartsOnSunday(): Boolean = java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek == java.time.DayOfWeek.SUNDAY

fun prefersFahrenheit(): Boolean = java.util.Locale.getDefault().country in setOf("US", "PR", "GU", "VI", "AS", "MP", "BS", "BZ", "KY", "PW", "FM", "MH", "LR")

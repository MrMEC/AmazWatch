package dev.faceforge.core

/** A rectangle in screen pixels (0..466 on the GTR 4). */
data class Box(val x: Int, val y: Int, val w: Int, val h: Int) {
    val centerX: Int get() = x + w / 2
    val centerY: Int get() = y + h / 2
}

enum class ComplicationKind(
    val label: String,
    /** hmUI.data_type.* used by TEXT_IMG, or null when another widget handles it. */
    val dataType: String?,
    val permission: String?,
    val sample: String,
) {
    BATTERY("Battery", "BATTERY", null, "85%"),
    STEPS("Steps", "STEP", "data:user.hd.step", "8250"),
    HEART_RATE("Heart rate", "HEART", "data:user.hd.heart_rate", "72"),
    CALORIES("Calories", "CAL", "data:user.hd.calorie", "430"),
    TEMPERATURE("Temperature", "WEATHER_CURRENT", "data:os.weather", "21°"),
    DAY("Day of month", null, null, "25"),
    MONTH("Month", null, null, "DEC"),
    WEEKDAY("Weekday", null, null, "FRI"),
}

enum class FontStyle(val label: String) { SANS("Sans"), BOLD("Bold"), LIGHT("Light"), CONDENSED("Condensed"), MONO("Mono"), SERIF("Serif") }

/** What the user sees and edits as one box. */
data class TextElement(
    val id: String,
    /** null means this is the digital clock. */
    val kind: ComplicationKind?,
    val box: Box,
    val color: Int,
    val font: FontStyle = FontStyle.SANS,
    val confidence: Float = 1f,
    /** The open source font to draw it with, as named by [FontMatcher]; null uses [font]. */
    val typeface: String? = null,
    /** The closest fonts, best first. */
    val typefaces: List<String> = emptyList(),
    /** What the picture says here. */
    val read: String = "",
    /** Longer values grow to the right, not to both sides. */
    val fromLeft: Boolean = false,
) {
    val label: String get() = kind?.label ?: "Digital time"
    val number: Int? get() = read.filter(Char::isDigit).take(6).toIntOrNull()
}

/** One hand as found in the screenshot. Angle is clockwise from 12 o'clock, in degrees. */
data class HandPose(
    val angle: Double,
    val length: Int,
    val halfWidth: Int,
    val tail: Int = 0,
    /** Set when the hand has a shape of its own, which is then cut out of the picture. */
    val cut: HandCut? = null,
    /** How large a cut out hand is on the watch; 1 is its size in the picture. */
    val size: Double = 1.0,
)

data class AnalogHands(
    val centerX: Int,
    val centerY: Int,
    val hour: HandPose?,
    val minute: HandPose?,
    val second: HandPose?,
) {
    val all: List<HandPose> get() = listOfNotNull(hour, minute, second)
}

data class WatchfaceLayout(
    val name: String,
    val texts: List<TextElement> = emptyList(),
    val hands: AnalogHands? = null,
    val meters: List<Meter> = emptyList(),
    val alwaysOnDisplay: Boolean = true,
)

/** A hand image plus the point inside it that sits on the dial centre. */
data class HandSprite(val image: RgbaImage, val pivotX: Int, val pivotY: Int)

data class HandSprites(val hour: HandSprite?, val minute: HandSprite?, val second: HandSprite?)

/** Glyph images for one text element. Digits must share one width and one height. */
data class GlyphSet(
    val digits: List<RgbaImage>,
    val colon: RgbaImage? = null,
    val unit: RgbaImage? = null,
    val minus: RgbaImage? = null,
    val noData: RgbaImage? = null,
    /** 7 weekday images (Monday first) or 12 month images. */
    val words: List<RgbaImage> = emptyList(),
)

/** Implemented with android.graphics.Canvas in the app and java.awt in the tests. */
fun interface GlyphRenderer {
    /** Renders [text] in the colour and font of [element] at the given pixel [height]; when [cellWidth] is set, centres it in that width. */
    fun render(text: String, height: Int, element: TextElement, cellWidth: Int?): RgbaImage
}

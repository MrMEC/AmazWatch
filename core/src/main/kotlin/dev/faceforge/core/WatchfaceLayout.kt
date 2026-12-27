package dev.faceforge.core

import kotlin.math.roundToInt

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
    AM_PM("AM or PM", null, null, "AM"),
    DISTANCE("Kilometers", null, "data:user.hd.distance", "6.6"),
    MILES("Miles", null, "data:user.hd.distance", "4.1"),
    SUNRISE("Sunrise", "SUN_RISE", "data:os.weather", "06:41"),
    SUNSET("Sunset", "SUN_SET", "data:os.weather", "18:52"),
    SECOND_TIME("Second time zone", null, null, "15:09"),
}

enum class FontStyle(val label: String) { SANS("Sans"), BOLD("Bold"), LIGHT("Light"), CONDENSED("Condensed"), MONO("Mono"), SERIF("Serif") }

/** Which side of its box a text keeps to when its value gets longer or shorter. */
enum class Align(val label: String) { LEFT("Left"), CENTER("Center"), RIGHT("Right") }

/** How the words beside a value look. What is null is the same as for the value. */
data class CaptionStyle(
    val before: Boolean = false,
    /** Their height compared to that of the value. */
    val size: Float = 1f,
    val color: Int? = null,
    /** One of the phone's own fonts, instead of [typeface]. */
    val font: FontStyle? = null,
    val typeface: String? = null,
)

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
    val align: Align = Align.CENTER,
    /** For the time: 09:05 instead of 9:05. */
    val leadingZero: Boolean = true,
    /** Where the picture has this text, which must be wiped out there wherever the user puts it. */
    val found: Box? = null,
    /** The user changed it, so the picture no longer shows how it will look. */
    val edited: Boolean = false,
    /** The colour of each row from top to bottom, when the text is not in one colour. */
    val shades: List<Int> = emptyList(),
    /** For [ComplicationKind.SECOND_TIME]: whose time it is, such as "Europe/London". */
    val zone: String? = null,
    /** Words right beside the value, such as "BATTERY" in "86% BATTERY". They move along when the value gets longer. */
    val caption: String = "",
    val captionStyle: CaptionStyle = CaptionStyle(),
    /** For [ComplicationKind.TEMPERATURE]. */
    val fahrenheit: Boolean = false,
) {
    /** Shown until the real value is known. */
    val sample: String get() = if (kind == ComplicationKind.TEMPERATURE && fahrenheit) "70°" else kind?.sample.orEmpty()

    /** The watch can only keep words beside a number. */
    val takesCaption: Boolean get() = kind != null && kind !in setOf(ComplicationKind.DAY, ComplicationKind.MONTH, ComplicationKind.WEEKDAY, ComplicationKind.AM_PM)

    val hasCaption: Boolean get() = takesCaption && caption.isNotBlank()

    /** Every downloaded font that this text needs. */
    val fontsUsed: List<String> get() = listOfNotNull(typeface, captionStyle.typeface.takeIf { hasCaption && captionStyle.font == null })

    /** With other words, in a box that fits them. The fonts that faces use have capitals only. */
    fun captioned(words: String): TextElement = fitting(copy(caption = words.uppercase().filter { !it.isISOControl() }.trimStart().take(MAX_CAPTION)))
    fun captioned(style: CaptionStyle): TextElement = fitting(copy(captionStyle = style))

    /** About as wide as it will be, in characters of the value. */
    private val length get() = sample.length + (if (hasCaption) (caption.trim().length + 1) * captionStyle.size else 0f)

    private fun fitting(new: TextElement): TextElement {
        val width = (box.w * new.length / length.coerceAtLeast(1f)).roundToInt().coerceAtLeast(8)
        return new.copy(box = box.copy(x = startOf(width), w = width))
    }

    /** What the caption is drawn as. */
    val captionElement: TextElement get() = copy(
        color = captionStyle.color ?: color, shades = if (captionStyle.color == null) shades else emptyList(),
        font = captionStyle.font ?: font, typeface = if (captionStyle.font != null) null else captionStyle.typeface ?: typeface,
    )

    /** The left edge of something [width] wide in this box. */
    fun startOf(width: Int): Int = when (align) {
        Align.LEFT -> box.x
        Align.CENTER -> box.centerX - width / 2
        Align.RIGHT -> box.x + box.w - width
    }

    /** A distance that the picture shows without a decimal. */
    val wholeNumber: Boolean get() = (kind == ComplicationKind.DISTANCE || kind == ComplicationKind.MILES) && read.isNotEmpty() && '.' !in read && ',' !in read

    val label: String get() = kind?.label ?: "Digital time"
    companion object { const val MAX_CAPTION = 16 }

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
    /** Set when the hand is a picture of the user's own. */
    val picture: HandPicture? = null,
) {
    /** The arm of a figure. */
    val isArm: Boolean get() = cut != null || picture?.isArm == true
}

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
    val images: List<ImageLayer> = emptyList(),
    val backdrop: Backdrop? = null,
    /** Ids from the bottom to the top, once the user has changed it. Read [layers] instead. */
    val order: List<String> = emptyList(),
    /** An arm used as the hour hand goes behind the head of its figure. The minute hand stays in front. */
    val hourBehindHead: Boolean = true,
    /** Mirror the images and hands for half of the day, so that a figure faces the other way. Read [flips] instead. */
    val flipByTime: Boolean = false,
    /** The background too, for a figure that is part of it. */
    val flipBackground: Boolean = false,
    /** Above everything else, the last one on top. */
    val targets: List<TouchTarget> = emptyList(),
) {
    /** There is a picture that could face the other way. */
    val canFlip: Boolean get() = images.isNotEmpty() || backdrop?.let { it.frames.size > 1 || !it.isSource } == true || hands?.all.orEmpty().any { it.isArm || it.picture != null }
    val flips: Boolean get() = flipByTime && canFlip

    /** Mirrored from 12:00 until 6:00, at night and in the afternoon. */
    fun flippedAt(hour: Int): Boolean = flips && hour % 12 < FLIP_UNTIL

    /** The figure is part of the background when arms turn on it, or when it moves, and no image lies on it. */
    val figureInBackground: Boolean get() = images.isEmpty() && ((backdrop?.frames?.size ?: 0) > 1 || hands?.all.orEmpty().any { it.isArm })

    /** Mirroring moves a pixel from x to this minus x. The hands stay on the same center. */
    fun flipAxis(screen: Int): Int = hands?.let { it.centerX * 2 } ?: (screen - 1)

    /** Everything above the background, from the bottom to the top. New parts go under the hands, new images on top. */
    val layers: List<String> get() {
        val under = meters.map { it.id } + texts.map { it.id }
        val all = under + listOfNotNull(hands?.hour?.let { HOUR }, hands?.minute?.let { MINUTE }, hands?.second?.let { SECOND }) + images.map { it.id }
        val out = order.filter { it in all }.toMutableList()
        for (id in all - out.toSet()) {
            val hand = out.indexOfFirst { it in HANDS }
            if (id in under && hand >= 0) out.add(hand, id) else out.add(id)
        }
        return out
    }

    /** Swaps a layer with the one above it, or below it. */
    fun moved(id: String, up: Boolean): WatchfaceLayout {
        val list = layers.toMutableList()
        val at = list.indexOf(id)
        val to = if (up) at + 1 else at - 1
        if (at < 0 || to !in list.indices) return this
        list[at] = list[to]; list[to] = id
        return copy(order = list)
    }

    /** The user has changed how the face looks, so the picture it was made from no longer shows that. */
    val isComposed: Boolean get() = backdrop != null || images.isNotEmpty() || order.isNotEmpty() || hands?.all.orEmpty().any { it.picture != null } || texts.any { it.edited }

    companion object {
        const val FLIP_UNTIL = 6
        const val HOUR = "hand_hour"
        const val MINUTE = "hand_minute"
        const val SECOND = "hand_second"
        val HANDS = listOf(HOUR, MINUTE, SECOND)
    }
}

/** A hand image plus the point inside it that sits on the dial centre. */
data class HandSprite(val image: RgbaImage, val pivotX: Int, val pivotY: Int) {
    /** Turned over along its own length, so it still points at the same time. */
    fun mirrored() = HandSprite(image.mirrored(), image.width - 1 - pivotX, pivotY)
}

data class HandSprites(val hour: HandSprite?, val minute: HandSprite?, val second: HandSprite?)

/** Glyph images for one text element. Digits must share one width and one height. */
data class GlyphSet(
    val digits: List<RgbaImage>,
    /** Also the point in a distance. */
    val colon: RgbaImage? = null,
    /** What stands behind the number: its sign, its caption or both. */
    val unit: RgbaImage? = null,
    /** The caption, when it stands before the number. */
    val front: RgbaImage? = null,
    val minus: RgbaImage? = null,
    val noData: RgbaImage? = null,
    /** 7 weekday images (Monday first), 12 month images, or AM and PM. */
    val words: List<RgbaImage> = emptyList(),
)

/** Implemented with android.graphics.Canvas in the app and java.awt in the tests. */
fun interface GlyphRenderer {
    /** Renders [text] in the colour and font of [element] at the given pixel [height]; when [cellWidth] is set, centres it in that width. */
    fun render(text: String, height: Int, element: TextElement, cellWidth: Int?): RgbaImage
}

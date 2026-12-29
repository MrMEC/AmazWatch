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
    HIGH("Today's high", "WEATHER_HIGH", "data:os.weather", "24°"),
    LOW("Today's low", "WEATHER_LOW", "data:os.weather", "15°"),
    HOUR("Hours", null, null, "10"),
    MINUTE("Minutes", null, null, "09"),
    DAY("Day of month", null, null, "25"),
    MONTH("Month", null, null, "DEC"),
    WEEKDAY("Weekday", null, null, "FRI"),
    DATE("Date", null, null, "Friday, December 25"),
    AM_PM("AM or PM", null, null, "AM"),
    SECONDS("Seconds", null, null, "36"),
    WEEK("Week number", null, null, "52"),
    DISTANCE("Kilometers", null, "data:user.hd.distance", "6.6"),
    MILES("Miles", null, "data:user.hd.distance", "4.1"),
    SUNRISE("Sunrise", "SUN_RISE", "data:os.weather", "06:41"),
    SUNSET("Sunset", "SUN_SET", "data:os.weather", "18:52"),
    SECOND_TIME("Second time zone", null, null, "15:09"),
    /** Words of the user's own, which never change. A face can have several. */
    TEXT("Text", null, null, "Text"),
    ;

    val isTemperature: Boolean get() = this == TEMPERATURE || this == HIGH || this == LOW

    /** Half of a digital clock whose hours and minutes stand apart. */
    val isTime: Boolean get() = this == HOUR || this == MINUTE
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

/** The places of [texts], along with that of the whole time when its hours and minutes stand apart. */
fun placesOf(texts: List<TextElement>): List<Box> {
    val halves = texts.filter { it.kind?.isTime == true }.map { it.box }
    val time = if (halves.size < 2) null else Box(halves.minOf { it.x }, halves.minOf { it.y }, halves.maxOf { it.x + it.w } - halves.minOf { it.x }, halves.maxOf { it.y + it.h } - halves.minOf { it.y })
    return texts.map { it.box } + listOfNotNull(time)
}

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
    /** For temperatures. */
    val fahrenheit: Boolean = false,
    /** For temperatures: 70°F instead of 70°. */
    val unitLetter: Boolean = false,
    /** For [ComplicationKind.BATTERY]: 85% instead of 85. */
    val percent: Boolean = true,
    /** For [ComplicationKind.DATE], as in [DatePattern]. */
    val pattern: String = DatePattern.DEFAULT,
    /** For [ComplicationKind.WEEK]: weeks start on Sunday and count from January 1, as in the US. */
    val weekFromSunday: Boolean = false,
    /** Set when the text runs along a circle. Its [box] then lies around the middle of it. */
    val curve: TextCurve? = null,
    /** The same for the place in the picture, [found]. */
    val foundCurve: TextCurve? = null,
    /** For [ComplicationKind.AM_PM]: how far it is turned clockwise, 0, 90 or 270 degrees. The [box] is that of the turned word. */
    val turned: Int = 0,
    /** For [ComplicationKind.TEXT]. */
    val words: String = "",
) {
    /** The time, or its hours when they stand apart. */
    val hasHours: Boolean get() = kind == null || kind == ComplicationKind.HOUR

    /** 8,250 instead of 8250. Only the script can write it like that. */
    val grouped: Boolean get() = curve != null && kind == ComplicationKind.STEPS && ',' in read

    /** Shown until the real value is known. */
    val sample: String get() = when (kind) {
        ComplicationKind.TEMPERATURE -> (if (fahrenheit) "70" else "21") + degrees
        ComplicationKind.HIGH -> (if (fahrenheit) "75" else "24") + degrees
        ComplicationKind.LOW -> (if (fahrenheit) "59" else "15") + degrees
        ComplicationKind.BATTERY -> if (percent) kind.sample else kind.sample.trimEnd('%')
        ComplicationKind.DATE -> DatePattern(pattern).write(SAMPLE_DATE)
        ComplicationKind.TEXT -> words
        else -> kind?.sample.orEmpty()
    }

    /** The sign behind a temperature. */
    val degrees: String get() = if (!unitLetter) "°" else if (fahrenheit) "°F" else "°C"

    /** The watch can only keep words beside a number. */
    val takesCaption: Boolean get() = kind != null && curve == null && kind !in setOf(ComplicationKind.DAY, ComplicationKind.MONTH, ComplicationKind.WEEKDAY, ComplicationKind.DATE, ComplicationKind.AM_PM, ComplicationKind.SECONDS, ComplicationKind.HOUR, ComplicationKind.MINUTE, ComplicationKind.TEXT)

    val hasCaption: Boolean get() = takesCaption && caption.isNotBlank()

    /** Every downloaded font that this text needs. */
    val fontsUsed: List<String> get() = listOfNotNull(typeface, captionStyle.typeface.takeIf { hasCaption && captionStyle.font == null })

    /** With other words, in a box that fits them. The fonts that faces use have capitals only. */
    fun captioned(words: String): TextElement = fitting(copy(caption = words.uppercase().filter { !it.isISOControl() }.trimStart().take(MAX_CAPTION)))
    /** A [ComplicationKind.TEXT] with other words, in a box about as wide as they are. */
    fun worded(new: String): TextElement {
        val kept = new.filter { !it.isISOControl() }.take(MAX_WORDS)
        val width = (box.h * kept.length * 2 / 3).coerceAtLeast(box.h)
        return copy(words = kept, box = box.copy(x = startOf(width), w = width))
    }

    fun captioned(style: CaptionStyle): TextElement = fitting(copy(captionStyle = style))

    /** About as wide as it will be, in characters of the value. */
    private val length get() = sample.length + (if (hasCaption) (caption.trim().length + 1) * captionStyle.size else 0f)

    /** With another sample, such as a date written in another way, in a box that fits it. */
    fun resized(change: (TextElement) -> TextElement): TextElement = fitting(change(this))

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

    val label: String get() = if (kind == ComplicationKind.TEXT) words.trim().ifEmpty { kind.label } else kind?.label ?: "Digital time"
    companion object {
        const val MAX_CAPTION = 16
        const val MAX_WORDS = 40
        /** A Friday in December, like the samples of [ComplicationKind]. */
        val SAMPLE_DATE: java.time.LocalDate = java.time.LocalDate.of(2026, 12, 25)
    }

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
    /** How far from the center it begins, when a cap that stays in the picture covers the rest. */
    val from: Int = 0,
    /** The colour of a hand that is only an outline, with the dial inside of it. */
    val outline: Int? = null,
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

/** A text or an image that takes its turn in a cycle. */
data class Step(val id: String, val label: String, val box: Box, /** Null for an image. */ val text: TextElement?) {
    constructor(text: TextElement) : this(text.id, text.label, text.box, text)
    constructor(image: ImageLayer) : this(image.id, image.label, image.box, null)

    val kind: ComplicationKind? get() = text?.kind
    /** Where the picture has it. */
    val found: Box? get() = text?.found
    /** A text along a circle and a picture that fills the screen only fit where they are. */
    val staysPut: Boolean get() = text?.curve != null || text == null && box.w > LARGE && box.h > LARGE

    private companion object { const val LARGE = 300 }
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
    val canFlip: Boolean get() = images.any { it.shape == null } || backdrop?.let { it.frames.size > 1 || !it.isSource } == true || hands?.all.orEmpty().any { it.isArm || it.picture != null }
    val flips: Boolean get() = flipByTime && canFlip

    /** Mirrored from 12:00 until 6:00, at night and in the afternoon. */
    fun flippedAt(hour: Int): Boolean = flips && hour % 12 < FLIP_UNTIL

    /** The figure is part of the background when arms turn on it, or when it moves, and no image lies on it. */
    val figureInBackground: Boolean get() = images.none { it.shape == null } && ((backdrop?.frames?.size ?: 0) > 1 || hands?.all.orEmpty().any { it.isArm })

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

    /** Puts a layer above or below all others. */
    fun movedToEnd(id: String, top: Boolean): WatchfaceLayout {
        val rest = layers - id
        return if (id !in layers) this else copy(order = if (top) rest + id else listOf(id) + rest)
    }

    /** The user has changed how the face looks, so the picture it was made from no longer shows that. */
    val isComposed: Boolean get() = backdrop != null || images.isNotEmpty() || order.isNotEmpty() || hands?.all.orEmpty().any { it.picture != null } || texts.any { it.edited } || cycles.isNotEmpty()

    /** Touch targets that go through at least two parts. */
    val cycles: List<TouchTarget> get() = targets.filter { steps(it).size > 1 }

    /** A text or an image, as it would be in a cycle. */
    fun step(id: String): Step? = texts.firstOrNull { it.id == id }?.let(::Step) ?: images.firstOrNull { it.id == id }?.let(::Step)

    /** The parts that [target] goes through, without those that are no longer on the face. */
    fun steps(target: TouchTarget): List<Step> = target.cycle.mapNotNull(::step)

    /** The part of a cycle that a part comes and goes with: itself, the value of a bar, or the one chosen for it. */
    fun ownerOf(id: String): Step? {
        step(id)?.let { if (cycleOf(id) != null) return it }
        val owner = meters.firstOrNull { it.id == id }?.let { bar -> texts.firstOrNull { it.kind != null && it.kind == bar.kind }?.let(::Step) }
            ?: (images.firstOrNull { it.id == id }?.showsWith ?: targets.firstOrNull { it.id == id }?.showsWith)?.let(::step)
        return owner?.takeIf { cycleOf(it.id) != null }
    }

    fun cycleOf(text: String): TouchTarget? = cycles.firstOrNull { text in it.cycle }

    /** The value that shows now. [shown] has the ids of values by those of their targets; each starts with its first. */
    fun current(target: TouchTarget, shown: Map<String, String>): Step? = steps(target).let { all -> all.firstOrNull { it.id == shown[target.id] } ?: all.firstOrNull() }

    /** After a tap on [target]. */
    fun next(target: TouchTarget, shown: Map<String, String>): Map<String, String> {
        val all = steps(target).ifEmpty { return shown }
        return shown + (target.id to all[(all.indexOf(current(target, shown)) + 1) % all.size].id)
    }

    /** Only what is on the screen while the cycles are at [shown]. */
    fun showing(shown: Map<String, String> = emptyMap()): WatchfaceLayout {
        if (cycles.isEmpty()) return this
        val now = cycles.mapNotNull { current(it, shown)?.id }
        fun on(id: String) = ownerOf(id).let { it == null || it.id in now }
        // Marked as edited, because the picture shows all of them at once.
        return copy(texts = texts.filter { on(it.id) }.map { it.copy(edited = true) }, meters = meters.filter { on(it.id) }, images = images.filter { on(it.id) }, targets = targets.filter { on(it.id) })
    }

    /**
     * The texts at the places where the picture must lose what it says. The user's own words are new to it, and what came to the place
     * of others in a cycle was wiped out where it was.
     */
    val wiped: List<TextElement> get() {
        val came = cycles.filter { it.samePlace }.flatMap { cycle ->
            val together = steps(cycle).filter { !it.staysPut }.mapNotNull { it.text }
            val place = together.firstOrNull()?.box ?: return@flatMap emptyList()
            val stays = together.firstOrNull { it.found?.let { f -> place.centerX in f.x until f.x + f.w && place.centerY in f.y until f.y + f.h } == true }
                ?: together.filter { it.found == null && it.kind != ComplicationKind.TEXT }.minByOrNull { it.box.w }
            together - setOfNotNull(stays)
        }.map { it.id }.toSet()
        return texts.mapNotNull { text ->
            if (text.id in came || text.kind == ComplicationKind.TEXT) text.found?.let { text.copy(box = it, curve = text.foundCurve) } else text
        }
    }

    /** Adds a text or an image to a cycle, along with the touch targets that lie on it or open its app. */
    fun cycled(target: String, text: String): WatchfaceLayout {
        val value = step(text) ?: return this
        return copy(targets = targets.map { t ->
            val covers = t.holds(value.box.centerX, value.box.centerY) && texts.none { it.id != text && t.holds(it.box.centerX, it.box.centerY) }
            when {
                t.id == target -> t.copy(cycle = t.cycle - text + text)
                t.app == null -> t.copy(cycle = t.cycle - text)
                t.showsWith == null && (covers && value.text != null || t.app.belongsTo(value.kind)) -> t.copy(showsWith = text)
                else -> t
            }
        })
    }

    /** Puts the values of a cycle, and their touch targets, in the place of [leader], or else of the first one. */
    fun inOnePlace(target: TouchTarget, leader: String? = null): WatchfaceLayout {
        val steps = steps(target).filter { !it.staysPut }
        val first = (steps.firstOrNull { it.id == leader } ?: steps.firstOrNull())?.box ?: return this
        return moved(steps.associate { it.id to (first.centerX - it.box.centerX to first.centerY - it.box.centerY) })
    }

    /** Puts them back where the picture has them. The others go below the first one. */
    fun apart(target: TouchTarget): WatchfaceLayout {
        val steps = steps(target).filter { !it.staysPut }
        val first = steps.firstOrNull()?.let { it.found ?: it.box } ?: return this
        return moved(steps.withIndex().associate { (i, text) ->
            text.id to (text.found?.let { it.centerX - text.box.centerX to it.centerY - text.box.centerY } ?: (first.centerX - text.box.centerX to first.centerY + i * (first.h + 8) - text.box.centerY))
        })
    }

    /** Takes a value out of a cycle. It stays on the face, back in its own place or else below the others. */
    fun withoutStep(target: String, value: String): WatchfaceLayout {
        val from = targets.firstOrNull { it.id == target } ?: return this
        val text = steps(from).firstOrNull { it.id == value } ?: return this
        val home = text.found
        val way = when {
            !from.samePlace || text.staysPut || steps(from).size < 2 -> 0 to 0
            home != null -> home.centerX - text.box.centerX to home.centerY - text.box.centerY
            else -> 0 to text.box.h + 8
        }
        return moved(mapOf(value to way)).let { it.copy(targets = it.targets.map { t -> if (t.id == target) t.copy(cycle = t.cycle - value) else t }) }
    }

    private fun moved(by: Map<String, Pair<Int, Int>>): WatchfaceLayout {
        fun Box.moved(way: Pair<Int, Int>?) = if (way == null) this else copy(x = x + way.first, y = y + way.second)
        return copy(
            texts = texts.map { t -> if (t.id in by) t.copy(box = t.box.moved(by[t.id]), edited = true) else t },
            images = images.map { it.copy(box = it.box.moved(by[it.id])) },
            targets = targets.map { t -> t.copy(box = t.box.moved(by[t.showsWith])) },
        )
    }

    /** With a changed value. Its touch target follows it, and so does everything that shares its place in a cycle. */
    fun replacing(new: TextElement): WatchfaceLayout {
        val old = texts.firstOrNull { it.id == new.id } ?: return this
        return copy(texts = texts.map { if (it.id == new.id) new else it }).followed(new.id, old.box)
    }

    fun replacing(new: ImageLayer): WatchfaceLayout {
        val old = images.firstOrNull { it.id == new.id } ?: return this
        return copy(images = images.map { if (it.id == new.id) new else it }).followed(new.id, old.box)
    }

    /** After [id] was moved away from [old]. */
    private fun followed(id: String, old: Box): WatchfaceLayout {
        val cycle = cycleOf(id) ?: return this
        val step = step(id) ?: return this
        val x = step.box.centerX - old.centerX
        val y = step.box.centerY - old.centerY
        if (x == 0 && y == 0) return this
        val together = cycle.samePlace && !step.staysPut
        val holds = together && cycle.holds(old.centerX, old.centerY)
        val followed = copy(targets = targets.map { if (it.showsWith == id || holds && it.id == cycle.id) it.copy(box = it.box.copy(x = it.box.x + x, y = it.box.y + y)) else it })
        return if (together) followed.inOnePlace(cycle, id) else followed
    }

    /** A place of [size] for tapping through values that lie around [near]: on them, unless something there opens an app and would take the taps. */
    fun roomFor(near: Box, size: Int, screen: Int, except: String? = null): Box {
        val apps = targets.filter { it.app != null && it.id != except }.map { it.box }
        fun at(x: Int, y: Int) = Box((near.centerX - size / 2 + x).coerceIn(0, screen - size), (near.centerY - size / 2 + y).coerceIn(0, screen - size), size, size)
        fun covered(b: Box) = apps.maxOfOrNull { (minOf(it.x + it.w, b.x + b.w) - maxOf(it.x, b.x)).coerceAtLeast(0) * (minOf(it.y + it.h, b.y + b.h) - maxOf(it.y, b.y)).coerceAtLeast(0) } ?: 0
        fun onScreen(b: Box) = kotlin.math.hypot(b.centerX - screen / 2.0, b.centerY - screen / 2.0) < screen / 2.0 - size / 2.0
        val places = listOf(at(0, 0), at(0, size), at(0, -size), at(size, 0), at(-size, 0))
        return places.firstOrNull { covered(it) == 0 && onScreen(it) } ?: places.minBy { covered(it) }
    }

    /** All texts in one font: one of [FontMatcher], or one of the phone's own. */
    fun inFont(typeface: String?, font: FontStyle?): WatchfaceLayout = copy(texts = texts.map {
        // Labels that have the font of their value follow it. The others change along with them.
        it.copy(typeface = typeface, font = font ?: it.font, captionStyle = it.captionStyle.copy(typeface = null, font = null), edited = true)
    })

    /** The font that all texts share, with the phone's own as the second. */
    val commonFont: Pair<String?, FontStyle>? get() = texts.flatMap { t -> listOf(t.typeface to t.font) + listOfNotNull(t.captionElement.takeIf { t.hasCaption }?.let { it.typeface to it.font }) }
        .map { (name, font) -> name to if (name == null) font else FontStyle.SANS }.distinct().singleOrNull()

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
    /** For a written date: every word of each of its parts. These have room above and below for letters that reach out of the line. */
    val parts: List<List<RgbaImage>> = emptyList(),
)

/** Implemented with android.graphics.Canvas in the app and java.awt in the tests. */
fun interface GlyphRenderer {
    /**
     * Renders [text] in the colour and font of [element] at the given pixel [height]; when [cellWidth] is set, centres it in that width.
     * [room] adds as many rows above and below, for small letters such as "y".
     */
    fun render(text: String, height: Int, element: TextElement, cellWidth: Int?, room: Int): RgbaImage
}

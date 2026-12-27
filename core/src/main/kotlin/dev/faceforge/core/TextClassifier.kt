package dev.faceforge.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** One line of recognised text. [words] holds the exact place of each word when the reader knows it. */
data class TextHit(val text: String, val box: Box, val words: List<TextHit> = emptyList()) {
    companion object {
        /** Readers run separate values on one line together, such as "60" and "49%" into "6049%". Splits [letters] at the wide gaps. */
        fun words(letters: List<TextHit>): List<TextHit> {
            val height = letters.maxOf { it.box.h }
            val groups = mutableListOf(mutableListOf<TextHit>())
            for (letter in letters.sortedBy { it.box.x }) {
                val last = groups.last().lastOrNull()?.box
                val gap = if (last == null) 0 else letter.box.x - last.x - last.w
                // "60" and a small "BPM" stand closer together than two values.
                val unit = groups.last().lastOrNull()?.text?.last()?.isDigit() == true && letter.text.first().isLetter() &&
                    (gap > height * 0.2 || letter.box.h < height * 0.75)
                if (gap > height * 0.6 || unit) groups += mutableListOf<TextHit>()
                groups.last() += letter
            }
            return groups.map { group ->
                val x = group.minOf { it.box.x }
                val y = group.minOf { it.box.y }
                val box = Box(x, y, group.maxOf { it.box.x + it.box.w } - x, group.maxOf { it.box.y + it.box.h } - y)
                TextHit(group.joinToString("") { it.text }, box)
            }
        }
    }
}

/** Decides what a piece of recognised text means on a watch face. */
object TextClassifier {
    private val WEEKDAYS = setOf(
        "MON", "TUE", "TUES", "WED", "THU", "THUR", "THURS", "FRI", "SAT", "SUN",
        "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY",
    )
    private val MONTHS = setOf(
        "JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "SEPT", "OCT", "NOV", "DEC",
        "JANUARY", "FEBRUARY", "MARCH", "APRIL", "JUNE", "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER",
    )
    private val TIME = Regex("""(\d{1,2})\s?[:.;·]\s?(\d{2})""")
    private val LOOKALIKES = mapOf('O' to '0', 'Q' to '0', 'D' to '0', 'I' to '1', 'L' to '1', '|' to '1', 'Z' to '2', 'S' to '5', 'G' to '6', 'B' to '8')

    data class Guess(val kind: ComplicationKind?, val box: Box, val confidence: Float, val text: String = "")

    /** [found] is the clock as seen by [ClockFinder], which counts even when nobody could read its digits. */
    fun classify(hits: List<TextHit>, spec: DeviceSpec, found: ClockFinder.Found? = null): List<Guess> {
        val guesses = mutableListOf<Guess>()
        val labels = hits.flatMap { hit -> hit.words.ifEmpty { listOf(hit) } }.flatMap { words(it.text.trim().uppercase(), it.box) }
            .mapNotNull { (word, box) -> LABELS[word.trim(':', '.')]?.let { it to box } }
        val numerals = hits.filter { isDialNumeral(it.text.trim(), it.box, spec) }.distinctBy { it.text.trim() }.size
        for (hit in hits) {
            val text = hit.text.trim().uppercase()
            if (isTime(text)) { guesses += Guess(null, hit.box, 0.95f); continue }
            // A minute track has many numbers. One on its own is a value.
            if (isDialNumeral(text, hit.box, spec) && (numerals > 2 || text.toInt() <= 12) && labelled(hit.box, text, labels) == null) continue
            // The reader often breaks up a percent or degree sign.
            val whole = unit(text)
            if (whole != null) { guesses += Guess(whole.first, hit.box, 0.85f, whole.second); continue }
            guesses += hit.words.ifEmpty { listOf(hit) }.flatMap { words(it.text.trim().uppercase(), it.box) }.mapNotNull { (word, box) ->
                if (isTime(word)) return@mapNotNull Guess(null, box, 0.9f, word)
                unit(word)?.let { (kind, digits) -> return@mapNotNull Guess(kind, box, 0.85f, digits) }
                labelled(box, word, labels)?.let { return@mapNotNull Guess(it, box, 0.8f, word) }
                if (isDialNumeral(word, box, spec) && word.toInt() <= 12) return@mapNotNull null // read together with something beside it
                kindOf(word)?.let { (kind, confidence) -> Guess(kind, box, confidence, word) }
            }
        }
        // A number on the line of the weekday or month is the day.
        val words = guesses.filter { it.kind == ComplicationKind.WEEKDAY || it.kind == ComplicationKind.MONTH }
        for ((i, guess) in guesses.withIndex()) {
            if (guess.kind == ComplicationKind.DAY && words.any { abs(it.box.centerY - guess.box.centerY) <= it.box.h / 2 }) guesses[i] = guess.copy(confidence = 0.8f)
        }
        // Keep the tallest clock and the most confident guess for each complication.
        val clock = clock(guesses.filter { it.kind == null }.maxByOrNull { it.box.h }, found)
        // Digits of the clock itself are not a day or a heart rate.
        val rest = guesses.filter { it.kind != null && (clock == null || !clock.box.holds(it.box)) }.groupBy { it.kind }.values.map { g -> g.maxBy { it.confidence } }
        // The same text can be read twice, with and without its sign.
        val kept = rest.sortedByDescending { it.confidence }.fold(emptyList<Guess>()) { kept, guess ->
            if (kept.any { it.box.holds(guess.box) || guess.box.holds(it.box) }) kept else kept + guess
        }
        return listOfNotNull(clock) + kept
    }

    private fun clock(read: Guess?, found: ClockFinder.Found?): Guess? {
        if (found == null) return read
        val seen = Guess(null, found.box, found.confidence)
        if (read == null) return seen
        if (!read.box.holds(found.box) && !found.box.holds(read.box)) {
            // Two different places: a real clock is the larger one, but a guess never beats text that was read.
            return if (found.confidence > 0.6f && found.box.h > read.box.h) seen else read
        }
        // Same place. The shape has the exact edges, unless something such as a hand cut a digit off.
        return if (read.box.w > found.box.w * 1.2) read else seen.copy(confidence = 0.95f)
    }

    private fun Box.holds(other: Box) = other.centerX in x until x + w && other.centerY in y until y + h

    /** Text recognition often mixes up digits with letters of the same shape, and the colon with other marks. */
    private fun isTime(text: String): Boolean {
        val digits = text.map { LOOKALIKES[it] ?: it }.joinToString("")
        if (text.count { it.isDigit() } < 2) return false
        val (hours, minutes) = TIME.matchEntire(digits)?.destructured ?: return false
        return hours.toInt() <= 24 && minutes.toInt() <= 59
    }

    /** Splits text such as "FRI|25". Without exact places, the box is shared out by character count. */
    private fun words(text: String, box: Box): List<Pair<String, Box>> {
        if (text.isEmpty()) return emptyList()
        val perChar = box.w.toDouble() / text.length
        return Regex("""\d+(?=(?:BPM|K?CAL|STEPS?)$)|(?:[^\s,|/·•]|(?<=\d),(?=\d{3}))+""").findAll(text).map {
            it.value to Box((box.x + it.range.first * perChar).toInt(), box.y, (it.value.length * perChar).toInt().coerceAtLeast(1), box.h)
        }.toList()
    }

    private val LABELS = mapOf(
        "BPM" to ComplicationKind.HEART_RATE, "HEART" to ComplicationKind.HEART_RATE, "HR" to ComplicationKind.HEART_RATE, "PULSE" to ComplicationKind.HEART_RATE,
        "STEPS" to ComplicationKind.STEPS, "STEP" to ComplicationKind.STEPS,
        "KCAL" to ComplicationKind.CALORIES, "CAL" to ComplicationKind.CALORIES, "CALORIES" to ComplicationKind.CALORIES, "CALS" to ComplicationKind.CALORIES,
        "BATTERY" to ComplicationKind.BATTERY, "BATT" to ComplicationKind.BATTERY, "BAT" to ComplicationKind.BATTERY, "POWER" to ComplicationKind.BATTERY,
        "WEATHER" to ComplicationKind.TEMPERATURE, "TEMP" to ComplicationKind.TEMPERATURE, "TEMPERATURE" to ComplicationKind.TEMPERATURE,
    )

    /** What the caption beside, under or above a number says it is. */
    private fun labelled(box: Box, word: String, labels: List<Pair<ComplicationKind, Box>>): ComplicationKind? {
        val number = word.replace(",", "").replace(".", "").toIntOrNull() ?: return null
        return labels.filter { (kind, _) ->
            when (kind) {
                ComplicationKind.BATTERY -> number <= 100
                ComplicationKind.HEART_RATE -> number in 25..230
                ComplicationKind.TEMPERATURE -> number <= 130
                else -> true
            }
        }.mapNotNull { (kind, label) ->
            val aside = max(label.x - box.x - box.w, box.x - label.x - label.w)
            val apart = max(label.y - box.y - box.h, box.y - label.y - label.h)
            when {
                apart < 0 && aside in -box.h..box.h * 3 / 2 -> kind to aside
                aside < 0 && apart in -box.h / 2..box.h * 3 / 2 -> kind to apart
                else -> null
            }
        }.minByOrNull { it.second }?.first
    }

    /** "49%" and "20°", also when the sign was read as something like it. */
    private fun unit(text: String): Pair<ComplicationKind, String>? {
        Regex("""(100|\d{1,2})\s?(%|[°º]?[O0]?/[O0o]|%[O0])""").matchEntire(text)?.let { return ComplicationKind.BATTERY to it.groupValues[1] }
        Regex("""(-?\d{1,3})\s?[°º˚][CF]?""").matchEntire(text)?.let { return ComplicationKind.TEMPERATURE to it.groupValues[1] }
        return null
    }

    private fun isDialNumeral(text: String, box: Box, spec: DeviceSpec): Boolean {
        val n = text.toIntOrNull() ?: return false
        if (n !in 1..12 && n % 5 != 0) return false
        val distance = hypot((box.centerX - spec.center).toDouble(), (box.centerY - spec.center).toDouble())
        return distance > spec.center * 0.62
    }

    private fun kindOf(word: String): Pair<ComplicationKind, Float>? {
        val bare = word.trimEnd('.')
        if (bare in WEEKDAYS) return ComplicationKind.WEEKDAY to 0.95f
        if (bare in MONTHS) return ComplicationKind.MONTH to 0.9f
        if (Regex("""\d{1,3}%""").matches(word)) return ComplicationKind.BATTERY to 0.85f
        if (Regex("""-?\d{1,3}[°º][CF]?""").matches(word)) return ComplicationKind.TEMPERATURE to 0.9f
        val number = word.replace(",", "").toIntOrNull() ?: return null
        // Bare numbers are ambiguous: these are starting guesses for the editor, not facts.
        return when {
            word.contains(',') || number in 1000..99999 -> ComplicationKind.STEPS to 0.7f
            number in 1..31 -> ComplicationKind.DAY to 0.55f
            number in 40..220 -> ComplicationKind.HEART_RATE to 0.45f
            number in 221..999 -> ComplicationKind.CALORIES to 0.35f
            else -> null
        }
    }
}

/** Weekday, month and day on one line are one piece of text, so two thin digits get the font and colour of the words beside them. */
fun sameDateLine(texts: List<TextElement>): List<TextElement> {
    val words = texts.filter { it.kind == ComplicationKind.WEEKDAY || it.kind == ComplicationKind.MONTH }
    return texts.map { day ->
        val like = words.filter { abs(it.box.centerY - day.box.centerY) <= 3 && abs(it.box.h - day.box.h) <= max(2, day.box.h / 5) }.maxByOrNull { it.box.w }
        if (day.kind != ComplicationKind.DAY || like == null || colorDistance(like.color, day.color) > 60) day
        else day.copy(color = like.color, font = like.font, typeface = like.typeface, typefaces = like.typefaces)
    }
}

/**
 * In "FRI 18 DEC" the outer words keep to the side of the day, so that a longer one grows away from it.
 * On its own, a text keeps its place.
 */
fun alignedDate(texts: List<TextElement>): List<TextElement> {
    val date = texts.filter { it.kind == ComplicationKind.WEEKDAY || it.kind == ComplicationKind.MONTH || it.kind == ComplicationKind.DAY }
    return texts.map { text ->
        if (text !in date || text.align != Align.CENTER) return@map text
        val line = date.filter { it !== text && abs(it.box.centerY - text.box.centerY) <= text.box.h / 3 }
        val before = line.any { text.box.x - it.box.x - it.box.w in -2..text.box.h * 3 / 2 }
        val behind = line.any { it.box.x - text.box.x - text.box.w in -2..text.box.h * 3 / 2 }
        if (before == behind) text else text.copy(align = if (behind) Align.RIGHT else Align.LEFT)
    }
}

object ColorPicker {
    /** Text colour inside a box: the average of the pixels furthest from the colour just above and below it. */
    fun textColor(image: RgbaImage, box: Box): Int {
        val xs = columns(image, box)
        val ys = box.y.coerceIn(0, image.height - 1)..(box.y + box.h - 1).coerceIn(0, image.height - 1)
        val background = background(image, box)
        val inside = ys.flatMap { y -> xs.map { x -> image[x, y] } }.sortedByDescending { colorDistance(it, background) }
        val top = inside.take((inside.size / 12).coerceAtLeast(1))
        return argbOf(255, top.sumOf { it.r } / top.size, top.sumOf { it.g } / top.size, top.sumOf { it.b } / top.size)
    }

    private fun columns(image: RgbaImage, box: Box) = box.x.coerceIn(0, image.width - 1)..(box.x + box.w - 1).coerceIn(0, image.width - 1)

    /** The usual colour around a box. */
    fun background(image: RgbaImage, box: Box): Int {
        // Just outside, because a box that fits tightly has more letters than background along its edge.
        val above = (box.y - 2).coerceIn(0, image.height - 1)
        val below = (box.y + box.h + 1).coerceIn(0, image.height - 1)
        val border = columns(image, box).flatMap { listOf(image[it, above], image[it, below]) }
        fun mid(channel: (Int) -> Int) = border.map(channel).sorted()[border.size / 2]
        return argbOf(255, mid { it.r }, mid { it.g }, mid { it.b })
    }
}

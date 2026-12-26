package dev.faceforge.core

import kotlin.math.hypot

/** One line of recognised text. [words] holds the exact place of each word when the reader knows it. */
data class TextHit(val text: String, val box: Box, val words: List<TextHit> = emptyList())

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
    private val TIME = Regex("""\d{1,2}\s?[:.]\s?\d{2}""")

    data class Guess(val kind: ComplicationKind?, val box: Box, val confidence: Float)

    fun classify(hits: List<TextHit>, spec: DeviceSpec): List<Guess> {
        val guesses = mutableListOf<Guess>()
        for (hit in hits) {
            val text = hit.text.trim().uppercase()
            if (TIME.matches(text)) { guesses += Guess(null, hit.box, 0.95f); continue }
            if (isDialNumeral(text, hit.box, spec)) continue
            guesses += hit.words.ifEmpty { listOf(hit) }.flatMap { words(it.text.trim().uppercase(), it.box) }.mapNotNull { (word, box) ->
                if (TIME.matches(word)) return@mapNotNull Guess(null, box, 0.9f)
                kindOf(word)?.let { (kind, confidence) -> Guess(kind, box, confidence) }
            }
        }
        // Keep the tallest clock and the most confident guess for each complication.
        val clock = guesses.filter { it.kind == null }.maxByOrNull { it.box.h }
        val rest = guesses.filter { it.kind != null }.groupBy { it.kind }.values.map { g -> g.maxBy { it.confidence } }
        return listOfNotNull(clock) + rest
    }

    /** Splits text such as "FRI|25". Without exact places, the box is shared out by character count. */
    private fun words(text: String, box: Box): List<Pair<String, Box>> {
        if (text.isEmpty()) return emptyList()
        val perChar = box.w.toDouble() / text.length
        return Regex("""(?:[^\s,|/·•]|(?<=\d),(?=\d{3}))+""").findAll(text).map {
            it.value to Box((box.x + it.range.first * perChar).toInt(), box.y, (it.value.length * perChar).toInt().coerceAtLeast(1), box.h)
        }.toList()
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

object ColorPicker {
    /** Text colour inside a box: the average of the pixels furthest from the box's own border colour. */
    fun textColor(image: RgbaImage, box: Box): Int {
        val xs = box.x.coerceIn(0, image.width - 1)..(box.x + box.w - 1).coerceIn(0, image.width - 1)
        val ys = box.y.coerceIn(0, image.height - 1)..(box.y + box.h - 1).coerceIn(0, image.height - 1)
        val border = xs.flatMap { listOf(image[it, ys.first], image[it, ys.last]) }
        fun mid(channel: (Int) -> Int) = border.map(channel).sorted()[border.size / 2]
        val background = argbOf(255, mid { it.r }, mid { it.g }, mid { it.b })
        val inside = ys.flatMap { y -> xs.map { x -> image[x, y] } }.sortedByDescending { colorDistance(it, background) }
        val top = inside.take((inside.size / 12).coerceAtLeast(1))
        return argbOf(255, top.sumOf { it.r } / top.size, top.sumOf { it.g } / top.size, top.sumOf { it.b } / top.size)
    }
}

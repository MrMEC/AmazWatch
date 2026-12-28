package dev.faceforge.core

import kotlin.math.abs
import kotlin.math.max

/**
 * Reads short text by its shape: numbers, times and the few words that watch faces use. Text recognition is made for
 * pages of text and skips many of the short values on a face. This compares every character with those of the open
 * source fonts in [FontMatcher], and accepts a word only when one single font explains all of it.
 */
class ShapeReader(private val fonts: FontMatcher) {
    private class Line(val shapes: List<ClockFinder.Shape>, val colon: Int?, val dot: Int?) {
        val box: Box = shapes.minOf { it.left }.let { x -> shapes.minOf { it.top }.let { y -> Box(x, y, shapes.maxOf { it.right } - x + 1, shapes.maxOf { it.bottom } - y + 1) } }
    }

    private class Read(val hit: TextHit, val distance: Double)

    /** [image] may be larger than the watch, which shows small text better. The places come back in its own pixels. */
    fun read(image: RgbaImage): List<TextHit> {
        val greys = CHANNELS.map { channel -> IntArray(image.argb.size) { channel(image.argb[it]) } }
        val looks = greys.flatMap { grey -> LEVELS.flatMap { level -> listOf(true, false).map { light -> Triple(grey, level, light) } } }
        val lines = looks.parallelStream().map { (grey, level, light) -> lines(ClockFinder.shapes(image.width, image.height, 0) { (grey[it] > level) == light }, image) }
            .toList().flatten().distinctBy { it.box to it.shapes.size }
        val read = lines.parallelStream().map { read(image, it) }.toList().filterNotNull()
        // The same place is seen at many levels of brightness. The best match counts, and a longer text before a part of it.
        val kept = mutableListOf<Read>()
        for (one in read.sortedBy { it.distance - it.hit.text.length * 0.02 }) if (kept.none { it.hit.box.overlaps(one.hit.box) }) kept += one
        return kept.map { it.hit }
    }

    private fun Box.overlaps(o: Box) = x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h

    /** Characters of one height beside each other. */
    private fun lines(shapes: List<ClockFinder.Shape>, image: RgbaImage): List<Line> {
        val tall = shapes.filter { it.h in image.height / 42..image.height * 2 / 5 && it.w in max(2, it.h / 9)..it.h * 13 / 10 && it.fill > 0.18 }.sortedBy { it.left }
        val used = mutableSetOf<ClockFinder.Shape>()
        val found = mutableListOf<Line>()
        for (first in tall) {
            if (first in used) continue
            val row = mutableListOf(first)
            while (true) {
                val last = row.last()
                val next = tall.firstOrNull { it !in used && it.left > last.right && it.left - last.right <= first.h * 0.75 && abs(it.top - first.top) <= max(1, first.h / 10) && abs(it.bottom - first.bottom) <= max(1, first.h / 10) } ?: break
                row += next
            }
            used += row
            // Words end at a wide gap. A colon or a point makes one inside a value.
            var part = mutableListOf(row.first())
            var colon: Int? = null
            var dot: Int? = null
            fun end() { found += Line(part, colon, dot); colon = null; dot = null }
            for ((a, b) in row.zipWithNext()) {
                val between = shapes.filter { it.left > a.right && it.right < b.left && it.h < first.h * 0.4 && it.w < first.h * 0.4 && it.h * 3 > it.w && it.top >= first.top && it.bottom <= first.bottom + 2 }
                val low = between.singleOrNull()?.takeIf { it.top > first.top + first.h * 0.6 }
                when {
                    between.size == 2 && colon == null && abs(between[0].cx - between[1].cx) < first.h * 0.15 && abs(between[0].cy - between[1].cy) > first.h * 0.2 -> colon = part.size
                    low != null && dot == null -> dot = part.size
                    b.left - a.right > first.h * 0.4 || between.isNotEmpty() -> { end(); part = mutableListOf() }
                }
                part += b
            }
            end()
        }
        return found.filter { it.shapes.size <= 9 }
    }

    private fun read(image: RgbaImage, line: Line): Read? {
        val box = line.box
        val paper = ColorPicker.background(image, box)
        val ink = colorDistance(ColorPicker.textColor(image, box), paper).toDouble()
        if (ink < 40) return null
        // Text can fade from one side to the other, so every character has its own strength.
        val inks = line.shapes.associateWith { s ->
            val all = (s.top..s.bottom).flatMap { y -> (s.left..s.right).map { x -> colorDistance(image[x, y], paper) } }.sorted()
            max(ink * 0.3, all[all.size * 9 / 10].toDouble())
        }
        fun glyphs(letter: Boolean) = line.shapes.map { s -> fonts.glyph(s.left..s.right, s.top..s.bottom, letter) { x, y -> (colorDistance(image[x, y], paper) / inks.getValue(s)).coerceAtMost(1.0) } }
        val number = number(line, glyphs(false))
        val word = if (line.colon == null && line.dot == null && line.shapes.size >= 2) word(glyphs(true)) else null
        val (text, distance) = listOfNotNull(number, word).minByOrNull { it.second } ?: return null
        return Read(TextHit(text, box, byShape = true), distance)
    }

    private fun number(line: Line, glyphs: List<FontMatcher.Glyph>): Pair<String, Double>? {
        val best = fonts.fonts.minOf2 { font -> glyphs.sumOf { g -> font.digits.minOf { fonts.distance(g, it) } } / glyphs.size } ?: return null
        val digits = glyphs.map { g -> best.first.digits.indices.minBy { fonts.distance(g, best.first.digits[it]) } }.joinToString("")
        val (text, limit) = when {
            // A colon or a point leaves little doubt that this is a value.
            line.colon != null -> digits.take(line.colon) + ":" + digits.drop(line.colon) to if (TIME.matches(digits.drop(line.colon)) && line.colon <= 2 && digits.take(line.colon).toInt() < 25) 0.1 else 0.0
            line.dot != null -> digits.take(line.dot) + "." + digits.drop(line.dot) to if (digits.length in 2..4) 0.085 else 0.0
            digits.all { it == '0' || it == '1' } -> digits to if (digits.length == 2 && digits != "00") SURE else 0.0 // ticks, dots and rings
            // A lone character can be any mark on the dial.
            else -> digits to if (digits.length == 1) ALONE else SURE
        }
        return (text to best.second).takeIf { best.second <= limit }
    }

    private fun word(glyphs: List<FontMatcher.Glyph>): Pair<String, Double>? {
        val candidates = TextClassifier.WORDS.filter { it.length == glyphs.size }
        if (candidates.isEmpty()) return null
        var best: Pair<String, Double>? = null
        for (font in fonts.fonts) {
            if (font.letters.isEmpty()) continue
            val near = glyphs.map { g -> DoubleArray(26) { fonts.distance(g, font.letters[it]) } }
            for (word in candidates) {
                val distance = word.indices.sumOf { near[it][word[it] - 'A'] } / word.length
                if (distance < (best?.second ?: 9.0)) best = word to distance
            }
        }
        return best?.takeIf { it.second <= when (it.first) { in TextClassifier.VALUES -> 0.045; else -> if (it.first.length == 2) 0.05 else 0.07 } }
    }

    private inline fun <T> List<T>.minOf2(value: (T) -> Double): Pair<T, Double>? {
        var best: T? = null
        var least = Double.MAX_VALUE
        for (item in this) { val v = value(item); if (v < least) { least = v; best = item } }
        return best?.let { it to least }
    }

    companion object {
        /** Adds what was read by shape to what text recognition [seen]. Where both saw a value, the shape has the exact edges. */
        fun join(seen: List<TextHit>, shapes: List<TextHit>, /** The icon beside a value, which text recognition may take for another character. */ icon: (Box) -> Box? = { null }): List<TextHit> {
            val read = seen.map { it.copy(text = TextHit.signs(it.text), words = it.words.map { word -> word.copy(text = TextHit.signs(word.text)) }) }
            fun same(a: Box, b: Box): Boolean {
                val w = minOf(a.x + a.w, b.x + b.w) - max(a.x, b.x)
                val h = minOf(a.y + a.h, b.y + b.h) - max(a.y, b.y)
                return w > 0 && h > 0 && w * h > 0.4 * minOf(a.w * a.h, b.w * b.h)
            }
            fun size(text: String) = text.count { it.isLetterOrDigit() }
            fun parts(hit: TextHit) = hit.words.ifEmpty { listOf(hit) }
            fun plain(text: String) = text.filter { it.isLetterOrDigit() }.uppercase()
            /** Whether [text] is [one] with only [others] before and behind it. Single characters are rather pieces of one number. */
            fun built(text: String, others: Set<String>, one: String): Boolean {
                fun whole(rest: String, seen: Boolean): Boolean = if (rest.isEmpty()) seen else rest.startsWith(one) && whole(rest.drop(one.length), true) || others.any { rest.startsWith(it) && whole(rest.drop(it.length), seen) }
                return one.length > 1 && whole(text, false)
            }
            /** Whether [longer] only says more than [shape] because it runs values together, or takes an icon for a character. */
            fun explained(longer: TextHit, shape: TextHit, mark: Box?): Boolean {
                val across = minOf(longer.box.x + longer.box.w, shape.box.x + shape.box.w) - max(longer.box.x, shape.box.x)
                val text = plain(longer.text)
                return across < shape.box.w * 0.85 || // it begins or ends inside of the value
                    longer.text.split(' ').any { plain(it) == plain(shape.text) } ||
                    longer.box.w < shape.box.w + shape.box.h * 0.3 || // no room for another character
                    built(text, shapes.filter { same(it.box, longer.box) && it !== shape }.map { plain(it.text) }.filter { it.length > 1 }.toSet(), plain(shape.text)) ||
                    mark != null && mark.centerX in longer.box.x..longer.box.x + longer.box.w && (text.drop(1) == plain(shape.text) || text.dropLast(1) == plain(shape.text))
            }
            // A sign, or a character that the shapes missed, makes the read text the better one.
            val good = shapes.filter { shape ->
                val mark = if (shape.text.length > 1 && shape.text.all { it.isDigit() }) icon(shape.box) else null
                read.flatMap(::parts).none { one ->
                    val sign = one.text.any { c -> c in "%°º˚" }
                    same(one.box, shape.box) && !(mark != null && same(one.box, mark) && !sign) && (sign || size(one.text) > size(shape.text) && !explained(one, shape, mark))
                }
            }
            val left = read.flatMap { hit ->
                if (good.none { same(it.box, hit.box) }) listOf(hit) else parts(hit).filter { part -> good.none { same(it.box, part.box) } }
            }
            val exact = good.map { shape -> shape.copy(alsoRead = read.flatMap(::parts).any { same(it.box, shape.box) }) }
            return left + exact
        }

        private val CHANNELS = listOf<(Int) -> Int>({ maxOf(it.r, it.g, it.b) }, { minOf(it.r, it.g, it.b) })
        private val LEVELS = 50..210 step 20
        private const val SURE = 0.055
        private val TIME = Regex("[0-5]\\d")
        private const val ALONE = 0.045
    }
}

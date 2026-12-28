package dev.faceforge.core

import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Finds the open source font that looks most like the text in a picture. It compares the shape of each character
 * with those of about 2,500 fonts in an index made by fonts/build.py, and does not need to know what the text says.
 */
class FontMatcher(index: InputStream) {
    /** [name] is "Family@weight", or a file in this project's fonts folder. A lower [distance] is a better match. */
    data class Match(val name: String, val distance: Double)

    internal class Font(val name: String, val digits: List<Glyph>, val letters: List<Glyph>)

    /** Ink in a tight grid, 0..15 a cell, and width divided by height. */
    internal class Glyph(val ink: ByteArray, val shape: Double)

    internal val fonts: List<Font> = DataInputStream(GZIPInputStream(index).buffered(1 shl 16)).use { input ->
        fun glyph(cells: Int): Glyph {
            val shape = input.readUnsignedByte() / 100.0
            val packed = ByteArray(cells / 2).also(input::readFully)
            return Glyph(ByteArray(cells) { i -> (packed[i / 2].toInt() shr (if (i % 2 == 0) 4 else 0) and 15).toByte() }, shape)
        }
        List(input.readUnsignedShort()) {
            val name = String(ByteArray(input.readUnsignedByte()).also(input::readFully))
            val hasLetters = input.readBoolean()
            Font(name, List(10) { glyph(DIGIT_W * DIGIT_H) }, if (hasLetters) List(26) { glyph(LETTER_W * LETTER_H) } else emptyList())
        }
    }

    /** Gives every text its font and the runners-up. */
    fun match(image: RgbaImage, texts: List<TextElement>): List<TextElement> {
        val (flat, straight) = CurvedText.unrolled(image, texts)
        return matchStraight(flat, straight).mapIndexed { i, matched -> texts[i].copy(typeface = matched.typeface, typefaces = matched.typefaces) }
    }

    private fun matchStraight(image: RgbaImage, texts: List<TextElement>): List<TextElement> {
        val ranks = texts.associateWith { rank(image, it) }
        // Hours and minutes that stand apart often differ in weight, so the bolder hours alone speak for the clock.
        val clock = texts.firstOrNull { it.hasHours }?.let { ranks[it] }.orEmpty()
        val clockFamily = family(clock, texts.filter { !it.hasHours && it.read.length > 1 }.mapNotNull { t -> ranks[t]?.takeIf { it.isNotEmpty() }?.to(t.read.length.coerceAtMost(5)) })
        // Small text says little about its font, and a face seldom mixes many. So the small numbers together choose one, and so do the words.
        val shared = texts.filter { !isClock(it) }.groupBy { isWord(it) }.mapValues { (_, group) ->
            val sums = HashMap<String, Double>()
            val known = group.mapNotNull { ranks[it]?.takeIf(List<Match>::isNotEmpty)?.to(it.read.length.coerceIn(1, 5)) }
            for ((ranked, weight) in known) for (match in ranked) sums.merge(match.name, match.distance * weight, Double::plus)
            sums.minByOrNull { it.value }?.key
        }
        // What is in the font of the clock, apart from the clock itself, has one weight: strokes of two pixels don't tell it each on their own.
        val alike = if (clockFamily == null) emptyList() else texts.filter { t ->
            val ranked = ranks.getValue(t)
            val same = ranked.firstOrNull { it.name.substringBefore('@') == clockFamily }
            !isClock(t) && same != null && (t.kind == ComplicationKind.AM_PM || same.distance < ranked.first().distance * 2 + (if (t.read.length <= 2) 0.06 else 0.03))
        }
        val small = alike.flatMap { t -> ranks.getValue(t).filter { it.name.substringBefore('@') == clockFamily } }.groupBy { it.name }
            .filterValues { it.size == alike.size }.minByOrNull { (_, all) -> all.sumOf { it.distance } }?.key?.let { weighed(image, alike, it) }
        return texts.map { element ->
            val ranked = ranks.getValue(element)
            val best = ranked.firstOrNull()
            val same = ranked.firstOrNull { it.name.substringBefore('@') == clockFamily }
            val common = ranked.firstOrNull { it.name == shared[isWord(element)] }
            val chosen = when {
                best == null -> clock.firstOrNull()
                small != null && element in alike -> Match(small, 0.0)
                same != null && same.distance < best.distance * 2 + 0.03 -> same
                !isClock(element) && common != null && common.distance < best.distance * 2 + 0.03 -> common
                else -> best
            } ?: return@map element
            val name = if (element in alike && small != null) small else weighed(image, listOf(element), chosen.name)
            val others = ranked.distinctBy { it.name.substringBefore('@') }.filter { it.name.substringBefore('@') != chosen.name.substringBefore('@') }
            element.copy(typeface = name, typefaces = listOf(name) + others.take(3).map { it.name })
        }
    }

    /** The one that looks like the clock and best like everything else too, because most faces use a single one. Null when the clock looks like none. */
    private fun family(clock: List<Match>, others: List<Pair<List<Match>, Int>>): String? {
        val best = clock.firstOrNull()?.takeIf { it.distance < SURE } ?: return null
        fun closest(ranked: List<Match>) = ranked.groupBy { it.name.substringBefore('@') }.mapValues { (_, all) -> all.first().distance }
        val rest = others.map { (ranked, weight) -> closest(ranked) to weight }
        return closest(clock).filter { it.value < min(SURE, best.distance * 2 + 0.01) }.minByOrNull { (family, distance) ->
            distance * 4 + rest.sumOf { (known, weight) -> min(known[family] ?: UNLIKE, UNLIKE) * weight }
        }?.key
    }

    /** The index has the weights 300, 400 and 700. This one is between the last two when the strokes in the picture are. */
    private fun weighed(image: RgbaImage, elements: List<TextElement>, name: String): String {
        val family = name.substringBefore('@')
        val regular = fonts.firstOrNull { it.name == "$family@400" } ?: return name
        val bold = fonts.firstOrNull { it.name == "$family@700" } ?: return name
        if (name != regular.name && name != bold.name) return name
        fun ink(glyph: Glyph) = glyph.ink.sumOf { it.toInt() }
        var from = 0; var to = 0; var own = 0
        for (element in elements) {
            if (element.kind == ComplicationKind.DATE || element.kind == ComplicationKind.TEXT) continue // its small letters are not in the index
            val words = isWord(element)
            val (light, heavy) = if (words) regular.letters to bold.letters else regular.digits to bold.digits
            if (light.isEmpty() || heavy.isEmpty()) continue
            for (glyph in glyphs(image, element, words)) {
                val at = light.indices.minBy { min(distance(glyph, light[it]), distance(glyph, heavy[it])) }
                from += ink(light[at]); to += ink(heavy[at]); own += ink(glyph)
            }
        }
        if (to <= from) return name
        val weight = 400 + 300.0 * (own - from) / (to - from)
        return if (weight < 450) regular.name else if (weight > 650) bold.name else "$family@${if (weight < 550) 500 else 600}"
    }

    private fun isClock(element: TextElement) = element.kind == null || element.kind.isTime

    private fun isWord(element: TextElement) = element.kind == ComplicationKind.MONTH || element.kind == ComplicationKind.WEEKDAY || element.kind == ComplicationKind.AM_PM

    private fun rank(image: RgbaImage, element: TextElement): List<Match> {
        if (element.kind == ComplicationKind.TEXT) return emptyList() // not from the picture
        if (element.kind == ComplicationKind.DATE) return rankDate(image, element)
        val words = isWord(element)
        val seen = glyphs(image, element, words)
        if (seen.isEmpty()) return emptyList()
        // Small letters in a blurry photo pass for torn ones, but cannot really show such a texture.
        val plain = element.box.h < TEXTURE
        return fonts.filter { (!words || it.letters.isNotEmpty()) && it.name.substringBefore('@') !in UNEVEN && !(plain && TORN.containsMatchIn(it.name)) }.map { font ->
            val known = if (words) font.letters else font.digits
            Match(font.name, seen.sumOf { glyph -> known.minOf { distance(glyph, it) } } / seen.size)
        }.sortedBy { it.distance }
    }

    /** By its first letter and the digits at its end, because the index has no small letters. */
    private fun rankDate(image: RgbaImage, element: TextElement): List<Match> {
        val capital = element.read.firstOrNull()?.takeIf { it in 'A'..'Z' }
        val digits = element.read.takeLastWhile { it.isDigit() }
        val letter = if (capital == null) null else glyphs(image, element, true).firstOrNull()
        val numbers = if (digits.isEmpty()) emptyList() else glyphs(image, element, false).takeLast(digits.length)
        if (letter == null && numbers.isEmpty()) return emptyList()
        val plain = element.box.h < TEXTURE
        return fonts.filter { it.letters.isNotEmpty() && it.name.substringBefore('@') !in UNEVEN && !(plain && TORN.containsMatchIn(it.name)) }.map { font ->
            val all = listOfNotNull(letter?.let { distance(it, font.letters[capital!! - 'A']) }) + numbers.mapIndexed { i, glyph -> distance(glyph, font.digits[digits[i] - '0']) }
            Match(font.name, all.average())
        }.sortedBy { it.distance }
    }

    internal fun distance(a: Glyph, b: Glyph): Double {
        var sum = 0
        for (i in a.ink.indices) { val d = a.ink[i] - b.ink[i]; sum += d * d }
        val shape = ln(a.shape / b.shape)
        return sum / (225.0 * a.ink.size) + shape * shape / 4
    }

    /** Cuts the text into characters. Marks such as a colon, comma or degree sign are left out, because they are smaller. */
    private fun glyphs(image: RgbaImage, element: TextElement, words: Boolean): List<Glyph> {
        val box = element.box
        val left = max(0, box.x - 2)
        val top = max(0, box.y - 2)
        // The percent sign would pass for a digit.
        val right = min(image.width, if (element.kind == ComplicationKind.BATTERY) box.x + box.w * 6 / 10 else box.x + box.w + 2)
        val bottom = min(image.height, box.y + box.h + 2)
        if (right - left < 4 || bottom - top < 6) return emptyList()
        val paper = ColorPicker.background(image, box)
        val ink = colorDistance(element.color, paper).toDouble()
        if (ink < 20) return emptyList()
        // In a colour that runs from top to bottom, a darker row is still all ink.
        val rows = element.shades.map { max(ink * 0.3, colorDistance(it, paper).toDouble()) }
        fun cover(x: Int, y: Int) = (colorDistance(image[x, y], paper) / (if (rows.isEmpty()) ink else rows[((y - box.y) * rows.size / box.h).coerceIn(rows.indices)])).coerceAtMost(1.0)

        // Digits made of segments have thin gaps, which do not end a character.
        val gap = (box.h * 0.035).toInt()
        val runs = mutableListOf<IntRange>()
        for (x in left until right) {
            if ((top until bottom).none { cover(x, it) > 0.5 }) continue
            val last = runs.lastOrNull()
            if (last != null && x - last.last <= gap + 1) runs[runs.size - 1] = last.first..x else runs += x..x
        }
        val boxes = runs.mapNotNull { run ->
            val rows = (top until bottom).filter { y -> run.any { cover(it, y) > 0.5 } }
            if (rows.isEmpty()) null else run to rows.first()..rows.last()
        }
        val tallest = boxes.maxOfOrNull { (_, rows) -> rows.last - rows.first + 1 } ?: return emptyList()
        return boxes.mapNotNull { (columns, rows) ->
            val w = columns.last - columns.first + 1
            val h = rows.last - rows.first + 1
            if (h < tallest * 0.8 || h < 6 || w > h * 1.4) return@mapNotNull null
            glyph(columns, rows, words, ::cover)
        }
    }

    /** One character, given how much ink is on each pixel. */
    internal fun glyph(columns: IntRange, rows: IntRange, letter: Boolean, cover: (Int, Int) -> Double) = Glyph(
        grid(columns, rows, if (letter) LETTER_W else DIGIT_W, if (letter) LETTER_H else DIGIT_H, cover),
        (columns.last - columns.first + 1.0) / (rows.last - rows.first + 1),
    )

    companion object {
        /** Averages the ink over each cell, counting parts of pixels. */
        internal fun grid(columns: IntRange, rows: IntRange, w: Int, h: Int, cover: (Int, Int) -> Double): ByteArray {
            val stepX = (columns.last - columns.first + 1).toDouble() / w
            val stepY = (rows.last - rows.first + 1).toDouble() / h
            fun part(from: Double, to: Double, pixel: Int) = (min(to, pixel + 1.0) - max(from, pixel.toDouble())).coerceAtLeast(0.0)
            return ByteArray(w * h) { i ->
                val x0 = i % w * stepX
                val y0 = i / w * stepY
                var sum = 0.0
                for (y in y0.toInt()..min((y0 + stepY).toInt(), rows.last - rows.first)) for (x in x0.toInt()..min((x0 + stepX).toInt(), columns.last - columns.first)) {
                    val share = part(x0, x0 + stepX, x) * part(y0, y0 + stepY, y)
                    if (share > 0) sum += share * cover(columns.first + x, rows.first + y)
                }
                Math.round(sum / (stepX * stepY) * 15).toInt().coerceIn(0, 15).toByte()
            }
        }

        private const val DIGIT_W = 12
        private const val DIGIT_H = 16
        private const val LETTER_W = 8
        private const val LETTER_H = 12
        private const val SURE = 0.05
        private const val TEXTURE = 60
        /** One bad character counts no more than this. */
        private const val UNLIKE = 0.15
        /** Their digits reach above or below the line, which no watch face does. Made by fonts/oldstyle.py. */
        private val UNEVEN: Set<String> by lazy { FontMatcher::class.java.getResourceAsStream("/oldstyle.txt")!!.bufferedReader().readLines().toSet() }
        private val TORN = Regex("Charted|Rough|Sketch|^Rubik (?!Mono|Bubbles)")
    }
}

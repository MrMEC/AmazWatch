package dev.faceforge.core

import kotlin.math.max
import kotlin.math.min

/**
 * Text recognition places boxes roughly: one can cut off the first letter or reach into the gap beside
 * the word. This moves the edges to where the letters really start and end.
 */
object TextBoxSnapper {
    /** A line in small letters is as high as its first character, which is a capital or a digit. What hangs below the line does not count. */
    fun snapLine(image: RgbaImage, box: Box): Box {
        val color = ColorPicker.textColor(image, box)
        fun ink(x: Int, y: Int) = image.contains(x, y) && colorDistance(image[x, y], color) < 110
        val rows = max(0, box.y - box.h / 5)..min(image.height - 1, box.y + box.h + box.h / 5)
        fun column(x: Int) = rows.any { ink(x, it) }
        val reach = max(3, box.h / 4)
        val left = (box.x - reach..box.x + box.w).firstOrNull(::column) ?: return box
        val right = (box.x + box.w + reach downTo left).firstOrNull(::column) ?: return box
        val end = (left..right).firstOrNull { !column(it) } ?: return box
        val tall = rows.filter { y -> (left until end).any { ink(it, y) } }
        val height = tall.last() - tall.first() + 1
        return if (height < box.h / 2) box else Box(left, tall.first(), right - left + 1, height)
    }

    fun snap(image: RgbaImage, box: Box, others: List<Box> = emptyList()): Box {
        val top = box.y.coerceIn(0, image.height - 1)
        val bottom = min(box.y + box.h, image.height)
        // Include a few rows above and below, or tall letters can be mistaken for the background.
        val color = ColorPicker.textColor(image, Box(box.x, box.y - 3, box.w, box.h + 6))
        fun ink(x: Int): Boolean {
            if (x !in 0 until image.width) return false
            return (top until bottom).count { colorDistance(image[x, it], color) < 90 } >= max(1, box.h / 12)
        }
        val gap = max(2, box.h / 6)       // letters sit closer than this, words further apart
        val limit = max(6, box.h * 4 / 5) // about one letter
        fun taken(x: Int) = others.any { it != box && x >= it.x && x < it.x + it.w && it.y < bottom && it.y + it.h > top }

        /** Walks outwards from [edge]. Ink that never ends is a hand or a ring, so the edge stays put. */
        fun edge(edge: Int, step: Int): Int {
            var last = edge
            var blank = 0
            var x = edge + step
            while (blank < gap) {
                if (taken(x)) return last
                if ((x - edge) * step > limit) return edge
                if (ink(x)) { last = x; blank = 0 } else blank++
                x += step
            }
            return last
        }

        var left = edge(box.x, -1)
        var right = edge(box.x + box.w - 1, 1)
        // Only trim a sliver. More than that means a hand in the box was taken for the letters.
        val spare = max(3, box.h / 2)
        (left..min(left + spare, right)).firstOrNull(::ink)?.let { left = it } ?: return box
        (right downTo max(right - spare, left)).firstOrNull(::ink)?.let { right = it } ?: return box
        // The reader leaves room above and below, which would make the new text too large. Take the height of its letters.
        val letters = mutableListOf<IntRange>()
        for (x in left..right) {
            val last = letters.lastOrNull()
            if (!ink(x)) continue
            if (last != null && x - last.last == 1) letters[letters.size - 1] = last.first..x else letters += x..x
        }
        val rows = letters.mapNotNull { columns ->
            val inked = (top until bottom).filter { y -> columns.any { colorDistance(image[it, y], color) < 110 } }
            if (inked.isEmpty()) null else columns to inked.first()..inked.last()
        }
        val tallest = rows.maxOfOrNull { (_, y) -> y.last - y.first + 1 } ?: return Box(left, box.y, right - left + 1, box.h)
        val full = rows.map { it.second }.filter { it.last - it.first + 1 >= tallest * 0.7 }.sortedBy { it.last - it.first }
        val usual = full[full.size / 2]
        val height = usual.last - usual.first + 1
        if (height < box.h / 2) return Box(left, box.y, right - left + 1, box.h)
        // A small unit such as "BPM" stands apart from its number, unlike a comma or a degree sign.
        val end = rows.indices.drop(1).firstOrNull { i ->
            rows[i].first.first - rows[i - 1].first.last - 1 > height * 0.25 && rows.drop(i).all { (_, y) -> y.last - y.first + 1 < height * 0.7 }
        }
        if (end != null) right = rows[end - 1].first.last
        return Box(left, usual.first, right - left + 1, height)
    }
}

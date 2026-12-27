package dev.faceforge.core

import kotlin.math.abs
import kotlin.math.max

/** Cuts the colon out of a time in the picture. Fonts place its dots very differently, even when their digits look alike. */
object ColonFinder {
    /** As high as [box], and see-through around the dots. [color] replaces their own colours. Null when they cannot be told apart. */
    fun find(image: RgbaImage, box: Box, color: Int?): RgbaImage? {
        if (box.x < 0 || box.y < 0 || box.x + box.w > image.width || box.y + box.h > image.height) return null
        val paper = ColorPicker.background(image, box)
        val rowInk = (box.y until box.y + box.h).map { y -> (box.x until box.x + box.w).maxOf { colorDistance(image[it, y], paper) } }
        val ink = rowInk.max()
        if (ink < 40) return null
        fun on(x: Int, y: Int) = colorDistance(image[x, y], paper) > ink * 0.35
        val columns = mutableListOf<IntRange>()
        for (x in box.x until box.x + box.w) {
            if ((box.y until box.y + box.h).none { on(x, it) }) continue
            val last = columns.lastOrNull()
            if (last != null && x - last.last == 1) columns[columns.size - 1] = last.first..x else columns += x..x
        }
        for (run in columns.drop(1).dropLast(1)) {
            val rows = mutableListOf<IntRange>()
            for (y in box.y until box.y + box.h) {
                if (run.none { on(it, y) }) continue
                val last = rows.lastOrNull()
                if (last != null && y - last.last == 1) rows[rows.size - 1] = last.first..y else rows += y..y
            }
            // Something small such as "AM" may stand above the dots.
            if (rows.size !in 2..3) continue
            val (upper, lower) = rows.takeLast(2)
            fun IntRange.size() = last - first + 1
            fun width(part: IntRange) = run.filter { x -> part.any { on(x, it) } }.let { it.first()..it.last() }
            val (above, below) = width(upper) to width(lower)
            if (max(upper.size(), lower.size()) > box.h * 0.3 || abs(upper.size() - lower.size()) > 1 + box.h / 20 || abs(above.size() - below.size()) > 1 + box.h / 20) continue
            if (above.size() > upper.size() * 2 + 1 || upper.size() > above.size() * 2 + 1) continue
            val left = minOf(above.first, below.first) - 1
            val out = RgbaImage(max(above.last, below.last) - left + 2, box.h)
            for (part in listOf(upper, lower)) {
                val middle = (above.first + above.last) / 2
                for (y in part.first - 1..part.last + 1) for (x in 0 until out.width) {
                    if (y - box.y !in 0 until box.h || !image.contains(left + x, y)) continue
                    val inner = y.coerceIn(part.first + part.size() / 5, part.last - part.size() / 5)
                    val own = image[middle, inner]
                    val cover = (colorDistance(image[left + x, y], paper) / colorDistance(own, paper).coerceAtLeast(1).toDouble()).coerceAtMost(1.0)
                    // A soft shadow around the dots is not part of them.
                    val alpha = ((cover - 0.15) / 0.85).coerceAtLeast(0.0)
                    val c = color ?: own
                    out[x, y - box.y] = argbOf((alpha * 255).toInt(), c.r, c.g, c.b)
                }
            }
            return out
        }
        return null
    }
}

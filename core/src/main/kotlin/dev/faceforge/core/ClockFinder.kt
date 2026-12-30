package dev.faceforge.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Finds a digital clock by its shape: tall characters of one height with a colon between them. It does not read the
 * digits, so it also works for styles that text recognition misses, such as very large or angular ones.
 */
object ClockFinder {
    /** [confidence] is low when there was no colon to go by. */
    data class Found(val box: Box, val confidence: Float, /** Two more digits behind a second colon. */ val seconds: Box? = null)

    /** What stands on both sides of a colon. */
    private class Pair(val left: List<Shape>, val right: List<Shape>) { val box = around(left + right) }

    internal class Shape(val left: Int, val top: Int, val right: Int, val bottom: Int, val fill: Double) {
        val w get() = right - left + 1
        val h get() = bottom - top + 1
        val cx get() = (left + right) / 2.0
        val cy get() = (top + bottom) / 2.0
    }

    private const val MIN_HEIGHT = 26

    fun find(image: RgbaImage): Found? {
        // Text can differ from its background in brightness or only in colour, and be lighter or darker than it.
        val channels = listOf<(Int) -> Int>({ maxOf(it.r, it.g, it.b) }, { minOf(it.r, it.g, it.b) }, { (it.r * 3 + it.g * 6 + it.b) / 10 })
        var best: Found? = null
        for ((index, channel) in channels.withIndex()) {
            val grey = IntArray(image.argb.size) { channel(image.argb[it]) }
            // Digits made of separate segments or stripes only become whole once small gaps are closed.
            for (gap in if (index < 2) 0..3 else 0..0) for (level in 40..220 step 30) for (light in listOf(true, false)) {
                val shapes = shapes(image.width, image.height, gap) { (grey[it] > level) == light }
                val found = withColon(shapes) ?: withoutColon(shapes, image.width) ?: continue
                val now = best
                if (now == null || found.confidence > now.confidence || (found.confidence == now.confidence && isBetter(found, now))) best = found
            }
        }
        return best
    }

    /** The larger one, unless one of them only saw the minutes and seconds of the other. */
    private fun isBetter(a: Found, b: Found): Boolean {
        val same = a.box.x < b.box.x + b.box.w && b.box.x < a.box.x + a.box.w && a.box.y < b.box.y + b.box.h && b.box.y < a.box.y + a.box.h
        return if (same && (a.seconds == null) != (b.seconds == null)) a.seconds != null else area(a.box) > area(b.box)
    }

    private fun area(box: Box) = box.w * box.h

    private fun withColon(shapes: List<Shape>): Found? {
        val tall = shapes.filter { it.h >= MIN_HEIGHT && it.w <= it.h * 2.4 && it.fill > 0.12 }
        val dots = shapes.filter { it.h >= 2 && it.fill > 0.5 }
        val pairs = mutableListOf<Pair>()
        for (upper in dots) for (lower in dots) {
            if (lower.top <= upper.bottom) continue
            val size = max(upper.h, upper.w)
            if (max(upper.h, lower.h) > min(upper.h, lower.h) * 1.4 + 1 || max(upper.w, lower.w) > min(upper.w, lower.w) * 1.4 + 1) continue
            if (upper.w > upper.h * 2 + 1 || upper.h > upper.w * 2 + 1) continue
            for (next in tall) {
                val h = next.h
                if (next.left <= upper.left || size > h * 0.36 || size < h * 0.06) continue
                if (abs(upper.cx - lower.cx) > h * 0.12) continue // slanted digits have a slanted colon
                if (upper.top < next.top - h * 0.05 || lower.bottom > next.bottom + h * 0.05) continue
                if (upper.cy > next.cy || lower.cy < next.cy || lower.top - upper.bottom < max(2.0, h * 0.04)) continue
                // Dots this close together are large and square. Stripes are not.
                if (lower.top - upper.bottom < h * 0.1 && (size < h * 0.1 || min(upper.h, upper.w) < size * 0.75 || min(upper.fill, lower.fill) < 0.8)) continue
                val right = run(tall, next, upper.right, h, 1) ?: continue
                val before = tall.filter { sameLine(it, next) && it.right < max(upper.right, lower.right) }.maxByOrNull { it.right } ?: continue
                val left = run(tall, before, upper.left, h, -1) ?: continue
                Pair(left, right).let { if (it.box.w >= it.box.h * 1.1) pairs += it }
            }
        }
        val best = pairs.minWithOrNull(compareBy({ -it.box.h }, { it.box.x })) ?: return null
        // In 10:09:30 the minutes have a colon on both sides.
        val clock = pairs.firstOrNull { it.right.size == 2 && it.right.toSet() == best.left.toSet() } ?: best
        val seconds = pairs.firstOrNull { it.right.size == 2 && clock.right.size == 2 && it.left.toSet() == clock.right.toSet() }
        return Found(clock.box, 0.95f, seconds?.let { around(it.right) })
    }

    /** One or two digits next to the colon, starting with [first]. Digits that touch count as two. */
    private fun run(tall: List<Shape>, first: Shape, colon: Int, h: Int, step: Int): List<Shape>? {
        val gap = if (step > 0) first.left - colon else colon - first.right
        if (gap > h * 0.6) return null
        if (tall.any { it !== first && sameLine(it, first) && if (step > 0) it.left in (colon + 1) until first.left else it.right in (first.right + 1) until colon }) return null
        if (first.w > h * 1.05) return listOf(first)
        val second = tall.filter {
            it !== first && sameLine(it, first) && it.w <= h * 1.05 &&
                (if (step > 0) it.left - first.right else first.left - it.right) in -(h / 8)..(h * 0.45).toInt()
        }.minByOrNull { abs(it.cx - first.cx) }
        // Hours may have one digit, minutes always have two.
        return if (second != null) listOf(first, second) else if (step < 0) listOf(first) else null
    }

    /** Four equal characters, wider apart in the middle or alone on their line, and taller than other text. */
    private fun withoutColon(shapes: List<Shape>, size: Int): Found? {
        val tall = shapes.filter { it.h >= size * 0.12 && it.h <= size * 0.5 && it.w in it.h / 12..it.h && it.fill > 0.15 }
        for (first in tall.sortedByDescending { it.h }) {
            val line = tall.filter { sameLine(it, first) }.sortedBy { it.left }
            if (line.size != 4) continue
            if (hypot(line[0].left - size / 2.0, first.cy - size / 2.0) > size / 2.0) continue
            val gaps = line.zipWithNext { a, b -> b.left - a.right }
            if (gaps.any { it < -first.h / 8 || it > first.h * 0.8 }) continue
            if (max(gaps[0], gaps[2]) > first.h * 0.45 || gaps[1] < max(gaps[0], gaps[2])) continue
            if (line.all { it.w > it.h * 0.85 }) continue // round dots, not digits
            return around(line).takeIf { it.w > it.h * 1.7 }?.let { Found(it, 0.5f) } ?: continue
        }
        return null
    }

    private fun sameLine(a: Shape, b: Shape) =
        abs(a.h - b.h) <= max(2.0, b.h * 0.1) && abs(a.top - b.top) <= max(2.0, b.h * 0.1)

    private fun around(shapes: List<Shape>): Box {
        val left = shapes.minOf { it.left }
        val top = shapes.minOf { it.top }
        return Box(left, top, shapes.maxOf { it.right } - left + 1, shapes.maxOf { it.bottom } - top + 1)
    }

    /** Areas of touching pixels for which [inside] holds. Pixels up to twice [gap] apart count as touching. */
    internal fun shapes(width: Int, height: Int, gap: Int, inside: (Int) -> Boolean): List<Shape> {
        var todo = BooleanArray(width * height) { inside(it) }
        if (gap > 0) todo = grow(grow(todo, width, height, gap, 1), width, height, gap, width)
        val stack = IntArray(width * height)
        val found = mutableListOf<Shape>()
        for (start in todo.indices) {
            if (!todo[start]) continue
            var left = width; var right = 0; var top = height; var bottom = 0; var count = 0
            var size = 0
            stack[size++] = start
            todo[start] = false
            while (size > 0) {
                val at = stack[--size]
                val x = at % width
                val y = at / width
                count++
                left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
                for (ny in max(0, y - 1)..min(height - 1, y + 1)) for (nx in max(0, x - 1)..min(width - 1, x + 1)) {
                    val next = ny * width + nx
                    if (todo[next]) { todo[next] = false; stack[size++] = next }
                }
            }
            if (count < 4 || right - left < 2 * gap || bottom - top < 2 * gap) continue
            found += Shape(left + gap, top + gap, right - gap, bottom - gap, count.toDouble() / ((right - left + 1) * (bottom - top + 1)))
        }
        return found
    }

    /** Widens everything by [by] pixels along a row ([step] 1) or a column ([step] is the width). */
    private fun grow(from: BooleanArray, width: Int, height: Int, by: Int, step: Int): BooleanArray {
        val out = BooleanArray(from.size)
        val along = if (step == 1) width else height
        val across = if (step == 1) width else 1
        for (line in 0 until if (step == 1) height else width) {
            var until = -1
            // Look ahead by [by], so a pixel also spreads to those before it.
            for (i in 0 until along + by) {
                if (i < along && from[line * across + i * step]) until = i + 2 * by
                if (i >= by && i <= until) out[line * across + (i - by) * step] = true
            }
        }
        return out
    }
}

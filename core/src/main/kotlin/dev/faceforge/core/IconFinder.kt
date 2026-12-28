package dev.faceforge.core

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** What an icon beside a value stands for. */
enum class IconKind { WATCH, PHONE, BATTERY, HEART, STEPS, FLAME, CALENDAR, WEATHER, PLACE, OTHER }

/** Finds the icon that belongs to a value and tells what it shows, by comparing it with those of open source icon sets. */
object IconFinder {
    data class Icon(val kind: IconKind, val box: Box, /** On the line of the value, rather than above or below it. */ val aside: Boolean)

    private class Known(val kind: IconKind, val shape: Double, val ink: ByteArray)

    /** Made by fonts/icons.py. */
    private val known: List<Known> by lazy {
        IconFinder::class.java.getResourceAsStream("/icons.txt")!!.bufferedReader().readLines().filter { it.isNotBlank() }.map { line ->
            val (kind, shape, ink) = line.split(' ')
            Known(IconKind.valueOf(kind), shape.toInt() / 100.0, ByteArray(ink.length) { ink[it].digitToInt(16).toByte() })
        }
    }

    /** The closest icon beside, above or below the value in [box], if it is one that is known. */
    fun beside(image: RgbaImage, box: Box, others: List<Box> = emptyList()): Icon? {
        val h = box.h
        val near = max(2, h / 5)
        val wide = max(box.w / 2, h * 3 / 2)
        // How far off each one is counts most, but an icon on the same line only belongs to the value when it is close.
        val areas = listOf(
            Box(box.x - h * 3, box.centerY - h * 5 / 4, h * 3, h * 5 / 2) to true, Box(box.x + box.w, box.centerY - h * 5 / 4, h * 3, h * 5 / 2) to true,
            Box(box.centerX - wide, box.y - h * 7 / 2, wide * 2, h * 7 / 2) to false, Box(box.centerX - wide, box.y + box.h, wide * 2, h * 7 / 2) to false,
        )
        return areas.flatMap { (area, aside) ->
            groups(image, area, box, near).filter { icon ->
                val gap = if (aside) max(icon.x - box.x - box.w, box.x - icon.x - icon.w) else max(icon.y - box.y - box.h, box.y - icon.y - icon.h)
                max(icon.w, icon.h) in h * 2 / 3..h * 13 / 5 && gap <= (if (aside) h else h * 5 / 4) &&
                    (if (aside) abs(icon.centerY - box.centerY) <= h / 2 else abs(icon.centerX - box.centerX) <= max(box.w / 3, h / 2)) &&
                    others.none { it != box && it.centerX in icon.x..icon.x + icon.w && it.centerY in icon.y..icon.y + icon.h && it.w > icon.w / 2 }
            }.mapNotNull { icon ->
                val gap = if (aside) max(icon.x - box.x - box.w, box.x - icon.x - icon.w) else max(icon.y - box.y - box.h, box.y - icon.y - icon.h)
                whatIs(image, icon)?.let { (kind, distance) -> Icon(kind, icon, aside) to distance + gap.toDouble() / h * 0.05 }
            }
        }.minByOrNull { it.second }?.first
    }

    /** Shapes that lie close together, as boxes. Those that run on beyond [area] are no icons. */
    private fun groups(image: RgbaImage, area: Box, value: Box, near: Int): List<Box> {
        val left = max(0, area.x); val top = max(0, area.y)
        val w = min(image.width, area.x + area.w) - left; val h = min(image.height, area.y + area.h) - top
        if (w < 4 || h < 4) return emptyList()
        val paper = ColorPicker.background(image, value)
        val away = IntArray(w * h) { colorDistance(image[left + it % w, top + it / w], paper) }
        val shapes = ClockFinder.shapes(w, h, 0) { away[it] > INK }.filter { it.left > 0 && it.top > 0 && it.right < w - 1 && it.bottom < h - 1 || it.w < w / 2 && it.h < h / 2 }
        val groups = shapes.map { mutableListOf(it) }.toMutableList()
        fun gap(a: ClockFinder.Shape, b: ClockFinder.Shape) = max(max(a.left - b.right, b.left - a.right), max(a.top - b.bottom, b.top - a.bottom))
        var i = 0
        while (i < groups.size) {
            val with = groups.indices.firstOrNull { it > i && groups[i].any { a -> groups[it].any { b -> gap(a, b) <= near } } }
            if (with == null) i++ else { groups[i] += groups.removeAt(with); i = 0 }
        }
        return groups.map { g ->
            val x = g.minOf { it.left }; val y = g.minOf { it.top }
            Box(left + x, top + y, g.maxOf { it.right } - x + 1, g.maxOf { it.bottom } - y + 1)
        }
    }

    /** What the icon in [box] shows and how much it differs from the one that is most like it. */
    internal fun whatIs(image: RgbaImage, box: Box): Pair<IconKind, Double>? {
        val paper = ColorPicker.background(image, box)
        val away = (box.y until box.y + box.h).flatMap { y -> (box.x until box.x + box.w).map { colorDistance(image[it, y], paper) } }.sorted()
        val ink = away[away.size * 95 / 100].toDouble()
        if (ink < INK) return null
        fun cover(x: Int, y: Int) = (colorDistance(image[x, y], paper) / ink).coerceAtMost(1.0)
        // Without the soft edge, which makes small icons look wider.
        val columns = (box.x until box.x + box.w).filter { x -> (box.y until box.y + box.h).any { cover(x, it) > 0.5 } }
        val rows = (box.y until box.y + box.h).filter { y -> (box.x until box.x + box.w).any { cover(it, y) > 0.5 } }
        if (columns.size < 3 || rows.size < 3) return null
        val grid = FontMatcher.grid(columns.first()..columns.last(), rows.first()..rows.last(), SIZE, SIZE, ::cover)
        val shape = (columns.last() - columns.first() + 1.0) / (rows.last() - rows.first() + 1)
        val best = known.groupBy { it.kind }.mapValues { (_, all) -> all.minOf { distance(grid, shape, it) } }.entries.minBy { it.value }
        return (best.key to best.value).takeIf { best.value < LIKE }
    }

    private fun distance(ink: ByteArray, shape: Double, icon: Known): Double {
        var sum = 0
        for (i in ink.indices) { val d = ink[i] - icon.ink[i]; sum += d * d }
        val wide = ln(shape / icon.shape)
        return sum / (225.0 * ink.size) + wide * wide / 4
    }

    private const val INK = 70
    private const val SIZE = 16
    private const val LIKE = 0.13
}

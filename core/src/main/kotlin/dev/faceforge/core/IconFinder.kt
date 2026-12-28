package dev.faceforge.core

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.hypot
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
        val paper = ColorPicker.background(image, box)
        fun closest(shapes: (Box) -> List<Pair<Box, (Int, Int) -> Double>>) = areas.flatMap { (area, aside) ->
            shapes(area).filter { (icon, _) ->
                val gap = if (aside) max(icon.x - box.x - box.w, box.x - icon.x - icon.w) else max(icon.y - box.y - box.h, box.y - icon.y - icon.h)
                max(icon.w, icon.h) in h * 2 / 3..h * 13 / 5 && gap <= (if (aside) h * 7 / 5 else h * 5 / 4) &&
                    (if (aside) abs(icon.centerY - box.centerY) <= h / 2 else abs(icon.centerX - box.centerX) <= max(box.w / 3, h / 2)) &&
                    others.none { it != box && it.centerX in icon.x..icon.x + icon.w && it.centerY in icon.y..icon.y + icon.h && it.w > icon.w / 2 }
            }.filter { (icon, _) ->
                // The minute track runs along the edge of the dial.
                hypot(icon.centerX - image.width / 2.0, icon.centerY - image.width / 2.0) < image.width / 2 * 0.93
            }.mapNotNull { (icon, cover) ->
                val gap = if (aside) max(icon.x - box.x - box.w, box.x - icon.x - icon.w) else max(icon.y - box.y - box.h, box.y - icon.y - icon.h)
                whatIs(icon, cover)?.let { (kind, distance) -> Icon(kind, icon, aside) to distance + gap.toDouble() / h * 0.05 }
            }
        }.minByOrNull { it.second }
        closest { area -> groups(image, area, box, near).mapNotNull { icon -> cover(image, icon, ColorPicker.background(image, icon))?.let { icon to it } } }?.let { return it.first }
        // One in a colour of its own, on a patch that touches the value.
        return closest { area -> solid(image, area, paper) }?.takeIf { it.second < SURE && it.first.aside }?.first
    }

    /** The icon on its own in [area], such as inside of a ring. */
    internal fun within(image: RgbaImage, area: Box): IconKind? {
        val corner = image[area.x.coerceIn(0, image.width - 1), area.y.coerceIn(0, image.height - 1)]
        return solid(image, area, corner).filter { (icon, _) -> max(icon.w, icon.h) > area.w / 2 }.mapNotNull { (icon, cover) -> whatIs(icon, cover) }.minByOrNull { it.second }?.takeIf { it.second < SURE }?.first
    }

    /** Shapes that are lighter or darker than all around them, whatever the background of the value is. */
    private fun solid(image: RgbaImage, area: Box, paper: Int): List<Pair<Box, (Int, Int) -> Double>> {
        val left = max(0, area.x); val top = max(0, area.y)
        val w = min(image.width, area.x + area.w) - left; val h = min(image.height, area.y + area.h) - top
        if (w < 4 || h < 4) return emptyList()
        val grey = IntArray(w * h) { image[left + it % w, top + it / w].let { c -> minOf(c.r, c.g, c.b) } }
        return listOf(110, 170).flatMap { level -> listOf(true, false).flatMap { light ->
            ClockFinder.shapes(w, h, 0) { (grey[it] > level) == light }.filter { it.left > 0 && it.top > 0 && it.right < w - 1 && it.bottom < h - 1 && min(it.w, it.h) > 8 }
                .map { Box(left + it.left, top + it.top, it.w, it.h) }
                .filter { colorDistance(ColorPicker.textColor(image, it), paper) > INK }
                .map { icon -> icon to { x: Int, y: Int -> if ((grey[(y - top) * w + x - left] > level) == light) 1.0 else 0.0 } }
        } }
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
    internal fun whatIs(image: RgbaImage, box: Box): Pair<IconKind, Double>? = cover(image, box, ColorPicker.background(image, box))?.let { whatIs(box, it) }

    /** How much ink is on each pixel, from 0 to 1. Null when nothing stands out. */
    private fun cover(image: RgbaImage, box: Box, paper: Int): ((Int, Int) -> Double)? {
        val away = (box.y until box.y + box.h).flatMap { y -> (box.x until box.x + box.w).map { colorDistance(image[it, y], paper) } }.sorted()
        val ink = away[away.size * 95 / 100].toDouble()
        if (ink < INK) return null
        return { x, y -> (colorDistance(image[x, y], paper) / ink).coerceAtMost(1.0) }
    }

    private fun whatIs(box: Box, cover: (Int, Int) -> Double): Pair<IconKind, Double>? {
        // Without the soft edge, which makes small icons look wider.
        val columns = (box.x until box.x + box.w).filter { x -> (box.y until box.y + box.h).any { cover(x, it) > 0.5 } }
        val rows = (box.y until box.y + box.h).filter { y -> (box.x until box.x + box.w).any { cover(it, y) > 0.5 } }
        if (columns.size < 3 || rows.size < 3) return null
        val grid = FontMatcher.grid(columns.first()..columns.last(), rows.first()..rows.last(), SIZE, SIZE, cover)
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
    /** For a shape that is only told apart by how light it is. */
    private const val SURE = 0.1
}

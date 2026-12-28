package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Finds progress bars in a picture: rows and grids of blocks, plain bars, and arcs. All of them start in one colour
 * and go on in another, which also tells how full they are.
 */
object MeterFinder {
    data class Found(val shape: MeterShape, val lit: Int, val unlit: Int, /** 0..1 */ val filled: Double, /** Inside of a ring. */ val icon: IconKind? = null)

    /** [values] are the places of numbers, which often have an arc around them. */
    fun find(image: RgbaImage, values: List<Box> = emptyList(), hands: AnalogHands? = null): List<Found> {
        val rim = RimFinder.find(image, hands?.centerX ?: (image.width / 2), hands?.centerY ?: (image.height / 2), hands).filter { bar ->
            // Large digits have such pieces too.
            val arc = bar.shape as MeterShape.Arc
            (0..8).count { i -> ((arc.start + arc.sweep * i / 8.0) * PI / 180).let { a -> values.any { it.overlap(Box((arc.centerX + arc.radius * sin(a)).toInt(), (arc.centerY - arc.radius * cos(a)).toInt(), 1, 1)) > 0 } } } < 3
        }
        val others = others(image, values)
        // Dots along the edge pass for stripes, but are known better one by one. The other way round, stripes and ends look like other bars.
        val dots = others.filter { it.shape is MeterShape.Blocks && it.shape.cells.let { cells -> cells.maxOf { c -> c.y } - cells.minOf { c -> c.y } > 2 && cells.maxOf { c -> c.x } - cells.minOf { c -> c.x } > 2 } }
        val bars = rim.filter { bar -> dots.none { dot -> (dot.shape as MeterShape.Blocks).cells.count { (bar.shape as MeterShape.Arc).holds(it.centerX.toDouble(), it.centerY.toDouble(), 2.0) } > 2 } }
        return bars + others.filter { one -> bars.none { (it.shape as MeterShape.Arc).covers(one.shape) } }
    }

    private fun MeterShape.Arc.covers(other: MeterShape): Boolean =
        if (other is MeterShape.Arc) abs(other.radius - radius) < width && hypot((other.centerX - centerX).toDouble(), (other.centerY - centerY).toDouble()) < width
        else holds(other.bounds.centerX.toDouble(), other.bounds.centerY.toDouble(), 3.0)

    private fun others(image: RgbaImage, values: List<Box>): List<Found> {
        val flat = blocks(image, grids = true) + bars(image)
        // Turned a quarter, a bar that fills upwards becomes one that fills to the right.
        val turned = RgbaImage(image.height, image.width)
        for (y in 0 until turned.height) for (x in 0 until turned.width) turned[x, y] = image[y, image.height - 1 - x]
        fun back(b: Box) = Box(b.y, image.height - b.x - b.w, b.h, b.w)
        val upright = (blocks(turned, grids = false) + bars(turned)).map { found ->
            found.copy(
                shape = when (val s = found.shape) {
                    is MeterShape.Blocks -> MeterShape.Blocks(s.cells.map(::back))
                    is MeterShape.Bar -> MeterShape.Bar(back(s.box), vertical = true)
                    is MeterShape.Arc -> s
                },
            )
        }
        val kept = mutableListOf<Found>()
        for (found in (flat + upright + curved(image)).sortedByDescending { it.shape.bounds.w * it.shape.bounds.h }) {
            // Digits are not bars.
            if (values.any { it.overlap(found.shape.bounds) > 0.3 * min(it.w * it.h, found.shape.bounds.w * found.shape.bounds.h) }) continue
            if (kept.none { it.shape.bounds.overlap(found.shape.bounds) > 0 }) kept += found
        }
        return kept + arcs(image, values)
    }

    private fun Box.overlap(o: Box) = max(0, min(x + w, o.x + o.w) - max(x, o.x)) * max(0, min(y + h, o.y + o.h) - max(y, o.y))

    // ---------------------------------------------------------------- blocks

    private class Blob(val box: Box, val color: Int) {
        val x get() = box.x + (box.w - 1) / 2.0
        val y get() = box.y + (box.h - 1) / 2.0
    }

    private fun blocks(image: RgbaImage, grids: Boolean): List<Found> {
        val blobs = blobs(image)
        val found = mutableListOf<Found>()
        val used = mutableSetOf<Blob>()
        for (first in blobs) {
            if (first in used) continue
            // The lit blocks: alike, on one line, evenly spaced.
            val row = mutableListOf(first)
            var pitch = 0.0
            while (true) {
                val last = row.last()
                val next = blobs.filter { b ->
                    val step = b.x - last.x
                    abs(b.y - last.y) <= 1.5 && step > first.box.w && step < first.box.w * 2.6 + 2 && alike(b, first) &&
                        (pitch == 0.0 || abs(step - pitch) <= 1.5)
                }.minByOrNull { it.x } ?: break
                row += next
                pitch = (next.x - first.x) / (row.size - 1)
            }
            if (row.size < 2) continue
            used += row
            row(image, row, pitch, grids)?.let { found += it }
        }
        return found
    }

    private fun alike(a: Blob, b: Blob) =
        abs(a.box.w - b.box.w) <= 1 + b.box.w / 6 && abs(a.box.h - b.box.h) <= 1 + b.box.h / 6 && colorDistance(a.color, b.color) < 45

    private fun row(image: RgbaImage, row: List<Blob>, pitch: Double, grids: Boolean): Found? {
        val first = row.first()
        val w = row.map { it.box.w }.sorted()[row.size / 2]
        val h = row.map { it.box.h }.sorted()[row.size / 2]
        val y = row.map { it.y }.average()
        val lit = middle(row.map { it.color })
        val paper = paperAround(image, first.box, pitch) ?: return null
        val contrast = colorDistance(lit, paper)
        if (contrast < 50) return null
        fun cell(cx: Double, cy: Double) = Box((cx - (w - 1) / 2.0).roundToInt(), (cy - (h - 1) / 2.0).roundToInt(), w, h)

        /** The colour at a place in the pattern, or null when there is no block. */
        fun block(cx: Double, cy: Double): Int? {
            val color = patch(image, cx, cy) ?: return null
            val own = colorDistance(color, paper)
            if (own < 9) return null
            // A block ends before the next one begins.
            val gap = listOf(-1, 1).map { side -> patch(image, cx, cy + side * (h / 2.0 + max(1.5, (pitch - w) / 2)), 0) ?: paper }
            return color.takeIf { gap.all { g -> colorDistance(g, color) > own * 0.35 } }
        }

        val start = first.x
        if (block(start - pitch, y) != null) return null
        val cells = MutableList(row.size) { cell(start + it * pitch, y) }
        val spare = mutableListOf<Int>()
        fun isSpare(color: Int) = colorDistance(color, lit) > contrast * 0.35 && (spare.isEmpty() || colorDistance(color, middle(spare)) <= 14)
        while (true) {
            val x = start + cells.size * pitch
            val color = block(x, y) ?: break
            if (!isSpare(color)) return null
            // Between two spare blocks the background must show.
            val between = patch(image, x - pitch / 2, y, 0) ?: break
            if (colorDistance(between, color) < colorDistance(color, paper) * 0.2) break
            spare += color
            cells += cell(x, y)
        }
        var full = row.size
        if (grids && spare.isEmpty() && row.size >= 3 && w <= 14) {
            // A grid fills row by row from below.
            val columns = row.size
            if (block(start, y + pitch) != null) return null
            var ended = false
            var up = 1
            while (true) {
                val line = (0 until columns).map { block(start + it * pitch, y - up * pitch) }
                if (line.any { it == null }) break
                for ((column, color) in line.withIndex()) {
                    if (colorDistance(color!!, lit) <= contrast * 0.3) { if (ended) return null else full++ } else {
                        ended = true
                        if (!isSpare(color)) return null
                        spare += color
                    }
                    cells += cell(start + column * pitch, y - up * pitch)
                }
                up++
            }
        }
        if (spare.isEmpty() || cells.size < 5) return null
        return Found(MeterShape.Blocks(cells), lit, middle(spare), full.toDouble() / cells.size)
    }

    /** Dots along part of a circle. The empty ones may be open rings. */
    private fun curved(image: RgbaImage): List<Found> {
        val blobs = blobs(image).filter { it.box.w in 6..30 && abs(it.box.w - it.box.h) <= 2 + it.box.w / 6 }
        val found = mutableListOf<Found>()
        val used = mutableSetOf<Blob>()
        for (first in blobs) {
            if (first in used) continue
            val row = mutableListOf(first)
            while (true) {
                val last = row.last()
                val size = first.box.w
                val next = blobs.filter { b ->
                    val step = hypot(b.x - last.x, b.y - last.y)
                    if (b in used || b in row || step !in size * 1.1..size * 2.6 || !alike(b, first)) return@filter false
                    if (row.size == 1) return@filter true
                    // On evenly, and never round a corner.
                    val before = row[row.size - 2]
                    abs(step - hypot(last.x - before.x, last.y - before.y)) <= 2 && (b.x - last.x) * (last.x - before.x) + (b.y - last.y) * (last.y - before.y) > 0.8 * step * step
                }.minByOrNull { hypot(it.x - last.x, it.y - last.y) } ?: break
                row += next
            }
            if (row.size < 3) continue
            used += row
            along(image, row)?.let { found += it }
        }
        return found
    }

    private fun along(image: RgbaImage, row: List<Blob>): Found? {
        // The circle through the first, middle and last one.
        val (a, b, c) = listOf(row.first(), row[row.size / 2], row.last())
        val d = 2 * (a.x * (b.y - c.y) + b.x * (c.y - a.y) + c.x * (a.y - b.y))
        if (abs(d) < 1) return null
        fun square(p: Blob) = p.x * p.x + p.y * p.y
        val cx = (square(a) * (b.y - c.y) + square(b) * (c.y - a.y) + square(c) * (a.y - b.y)) / d
        val cy = (square(a) * (c.x - b.x) + square(b) * (a.x - c.x) + square(c) * (b.x - a.x)) / d
        val radius = hypot(a.x - cx, a.y - cy)
        if (radius > image.width || row.any { abs(hypot(it.x - cx, it.y - cy) - radius) > 2 }) return null
        fun angle(p: Blob) = atan2(p.x - cx, cy - p.y)
        fun turn(from: Double, to: Double) = (to - from + 3 * PI).mod(2 * PI) - PI
        val step = turn(angle(a), angle(c)) / (row.size - 1)
        val size = row.map { max(it.box.w, it.box.h) }.sorted()[row.size / 2]
        val lit = middle(row.map { it.color })
        val paper = paperAround(image, a.box, abs(step) * radius) ?: return null
        val contrast = colorDistance(lit, paper)
        if (contrast < 50) return null

        /** The colour of an empty dot at this [angle], filled or open, or null when there is none. */
        fun spare(angle: Double): Int? {
            val x = cx + radius * sin(angle)
            val y = cy - radius * cos(angle)
            val rim = (0 until 12).map { i ->
                (1..size / 2 + 1).mapNotNull { r -> patch(image, x + r * sin(i * PI / 6), y + r * cos(i * PI / 6), 0) }.maxByOrNull { colorDistance(it, paper) } ?: return null
            }
            if (rim.any { colorDistance(it, paper) < 12 }) return null
            // Beyond it the background shows again.
            val beyond = (0 until 12).mapNotNull { i -> patch(image, x + (size / 2 + 3) * sin(i * PI / 6), y + (size / 2 + 3) * cos(i * PI / 6), 0) }
            if (beyond.count { colorDistance(it, paper) < 12 + contrast / 8 } < 9) return null
            val center = patch(image, x, y) ?: return null
            val color = middle(rim)
            return color.takeIf { colorDistance(center, lit) > contrast * 0.35 && (colorDistance(center, paper) < contrast * 0.4 || colorDistance(center, color) < 30) }
        }
        fun spares(from: Double, by: Double): List<Pair<Double, Int>> = generateSequence(from + by) { it + by }.take(24).map { at -> spare(at)?.let { at to it } }.takeWhile { it != null }.toList().filterNotNull()
        val behind = spares(angle(c), step)
        val before = spares(angle(a), -step)
        if (behind.isEmpty() == before.isEmpty()) return null
        // Lit dots come first.
        val angles = if (before.isEmpty()) row.indices.map { angle(a) + it * step } + behind.map { it.first } else row.indices.map { angle(c) - it * step } + before.map { it.first }
        if (angles.size !in 5..24) return null
        val cells = angles.map { Box((cx + radius * sin(it) - (size - 1) / 2.0).roundToInt(), (cy - radius * cos(it) - (size - 1) / 2.0).roundToInt(), size, size) }
        return Found(MeterShape.Blocks(cells), lit, middle((behind + before).map { it.second }), row.size.toDouble() / cells.size)
    }

    /** The background beside a block, when it is even. */
    private fun paperAround(image: RgbaImage, box: Box, pitch: Double): Int? {
        val out = max(2, ((pitch - box.w) / 2).roundToInt()) + 1
        val x = box.x + box.w / 2
        val y = box.y + box.h / 2
        val around = listOf(x to box.y - out, x to box.y + box.h - 1 + out, box.x - out - 1 to y).mapNotNull { (px, py) -> patch(image, px.toDouble(), py.toDouble(), 0) }
        if (around.size < 2) return null
        return around.sortedBy { c -> around.sumOf { colorDistance(it, c) } }.first()
    }

    /** Solid spots no larger than a block. Each pixel is compared with its surroundings, so blurred neighbours stay apart. */
    private fun blobs(image: RgbaImage): List<Blob> {
        val w = image.width
        val h = image.height
        val label = IntArray(w * h)
        val found = mutableListOf<Blob>()
        val stack = IntArray(w * h)
        var count = 0
        for (seed in image.argb.indices) {
            if (label[seed] != 0) continue
            val sx = seed % w
            val sy = seed / w
            if (sx + 1 >= w || sy + 1 >= h) continue
            // Start inside a flat spot, not on its blurred edge.
            val color = image.argb[seed]
            if (colorDistance(color, image[sx + 1, sy]) > 24 || colorDistance(color, image[sx, sy + 1]) > 24 || colorDistance(color, image[sx + 1, sy + 1]) > 24) continue
            count++
            var size = 0
            stack[size++] = seed
            label[seed] = count
            var read = 0
            var x0 = sx; var x1 = sx; var y0 = sy; var y1 = sy
            while (read < size) {
                val at = stack[read++]
                val x = at % w
                val y = at / w
                x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                fun visit(nx: Int, ny: Int) {
                    if (nx !in 0 until w || ny !in 0 until h) return
                    val i = ny * w + nx
                    if (label[i] == 0 && colorDistance(image.argb[i], color) <= 60) { label[i] = count; stack[size++] = i }
                }
                visit(x - 1, y); visit(x + 1, y); visit(x, y - 1); visit(x, y + 1)
            }
            val box = Box(x0, y0, x1 - x0 + 1, y1 - y0 + 1)
            if (box.w !in 2..40 || box.h !in 2..60 || size < box.w * box.h * 0.6) continue
            found += Blob(box, middle((0 until size).map { image.argb[stack[it]] }))
        }
        return found.sortedBy { it.box.x }
    }

    // ---------------------------------------------------------------- plain bars

    private fun bars(image: RgbaImage): List<Found> {
        val found = mutableListOf<Found>()
        for (y in 3 until image.height - 3) {
            var x = 3
            while (x < image.width - 40) {
                val end = run(image, x, y)
                if (end - x < 8) { x++; continue }
                bar(image, x, end, y)?.let { new -> if (found.none { it.shape.bounds.overlap(new.shape.bounds) > 0 }) found += new }
                x = end
            }
        }
        return found
    }

    /** Where the even colour that starts at [x] ends. */
    private fun run(image: RgbaImage, x: Int, y: Int): Int {
        var end = x + 1
        while (end < image.width && colorDistance(image[end, y], image[x, y]) <= 12) end++
        return end
    }

    private fun bar(image: RgbaImage, x: Int, end: Int, y: Int): Found? {
        val lit = image[(x + end) / 2, y]
        // The second colour may begin after a blurred pixel or two.
        val next = (end..min(end + 4, image.width - 9)).firstOrNull { run(image, it, y) - it >= 8 } ?: return null
        val stop = run(image, next, y)
        val unlit = image[(next + stop) / 2, y]
        if (stop - x < 40 || stop + 4 >= image.width || colorDistance(lit, unlit) < 40) return null
        fun thickness(column: Int, color: Int): IntRange? {
            // The empty part is often only a little darker than the background.
            val limit = min(30, colorDistance(color, image[x - 3, y]) / 2)
            var top = y
            var bottom = y
            while (top > 0 && y - top <= 26 && colorDistance(image[column, top - 1], color) <= limit) top--
            while (bottom < image.height - 1 && bottom - y <= 26 && colorDistance(image[column, bottom + 1], color) <= limit) bottom++
            return (top..bottom).takeIf { bottom - top + 1 in 2..24 }
        }
        val a = thickness((x + end) / 2, lit) ?: return null
        val b = thickness((next + stop) / 2, unlit) ?: return null
        if (abs(a.first - b.first) > 1 || abs(a.last - b.last) > 1) return null
        val height = a.last - a.first + 1
        if (stop - x < height * 4) return null
        val outside = listOf(
            (x + end) / 2 to a.first - 3, (x + end) / 2 to a.last + 3, (next + stop) / 2 to b.first - 3, (next + stop) / 2 to b.last + 3,
            x - 3 to y, stop + 3 to y,
        ).map { (px, py) -> if (image.contains(px, py)) image[px, py] else return null }
        val paper = middle(outside)
        if (outside.any { colorDistance(it, paper) > 14 } || colorDistance(lit, paper) < 50 || colorDistance(unlit, paper) < 9) return null
        if (colorDistance(unlit, paper) > colorDistance(lit, paper)) return null
        // Take in the rounded ends.
        val left = (x - 2..x).first { colorDistance(image[it, y], paper) > 8 }
        val right = (stop + 1 downTo stop - 1).first { colorDistance(image[it, y], paper) > 8 }
        return Found(MeterShape.Bar(Box(left, a.first, right - left + 1, height), vertical = false), lit, unlit, (end - left).toDouble() / (right - left + 1))
    }

    // ---------------------------------------------------------------- arcs

    private fun arcs(image: RgbaImage, values: List<Box>): List<Found> {
        val middle = Box(image.width / 2, image.height / 2, 0, 0)
        // Trying every circle takes long, so each place is searched on its own core.
        val places = listOf(middle to image.width / 5..image.width / 2 - 3) + values.filter { it.w <= 90 }.map { it to max(it.w, it.h) / 2 + 4..70 }
        // Smaller ones often have an icon inside instead of a number.
        val rings = rings(image).filter { ring -> values.none { it.overlap(ring) > 0 } }
        val found = places.parallelStream().map { (box, radii) ->
            listOfNotNull(best(image, box, 5, radii, values)).filter { one ->
                // A small panel behind a number has round corners, but goes on around the number.
                box === middle || ColorPicker.background(image, box).let { paper -> min(colorDistance(paper, one.lit), colorDistance(paper, one.unlit)) > 40 }
            }
        }.toList().flatten() +
            rings.parallelStream().map { ring -> listOfNotNull(best(image, ring, 2, ring.w * 3 / 10..ring.w / 2, values, ring = true)) }.toList().flatten().map { one ->
                val arc = one.shape as MeterShape.Arc
                val inner = arc.radius - arc.width
                one.copy(icon = IconFinder.within(image, Box(arc.centerX - inner, arc.centerY - inner, inner * 2, inner * 2)))
            }
        return found.distinctBy { (it.shape as MeterShape.Arc).let { a -> listOf(a.centerX / 12, a.centerY / 12, a.radius / 8) } }
    }

    /** Round shapes that are open inside, by the box around them. */
    private fun rings(image: RgbaImage): List<Box> {
        val grey = IntArray(image.argb.size) { image.argb[it].let { c -> maxOf(c.r, c.g, c.b) } }
        return listOf(40, 60, 80, 110).flatMap { level -> listOf(true, false).flatMap { light -> ClockFinder.shapes(image.width, image.height, 0) { (grey[it] > level) == light } } }
            .filter { it.w in 28..110 && abs(it.w - it.h) <= 2 && it.fill < 0.6 }
            .map { Box(it.left, it.top, it.w, it.h) }
            .fold(emptyList()) { kept, one -> if (kept.any { abs(it.centerX - one.centerX) < 5 && abs(it.centerY - one.centerY) < 5 && abs(it.w - one.w) < 6 }) kept else kept + one }
    }

    private fun best(image: RgbaImage, around: Box, reach: Int, radii: IntRange, values: List<Box>, ring: Boolean = false): Found? {
        var best: Pair<Double, Found>? = null
        for (cy in around.centerY - reach..around.centerY + reach) for (cx in around.centerX - reach..around.centerX + reach) {
            for (radius in radii) for (start in if (ring) listOf(0) else STARTS) {
                val (score, found) = arc(image, cx, cy, radius, start, values, ring) ?: continue
                if (score > (best?.first ?: 0.0)) best = score to found
            }
        }
        return best?.second
    }

    private fun arc(image: RgbaImage, cx: Int, cy: Int, radius: Int, start: Int, values: List<Box>, ring: Boolean): Pair<Double, Found>? {
        fun at(angle: Int, r: Int): Int? {
            val x = (cx + r * SIN[angle.mod(360)]).roundToInt()
            val y = (cy - r * COS[angle.mod(360)]).roundToInt()
            return if (image.contains(x, y)) image[x, y] else null
        }
        val lit = at(start + 7, radius) ?: return null
        // Quick test first: most places are not on an arc.
        if (colorDistance(at(start + 10, radius) ?: return null, lit) > 60) return null
        // Neither is a wide area of one colour, and leaving that early saves most of the time.
        if ((1..12).all { at(start + 9, radius + it)?.let { c -> colorDistance(c, lit) <= 60 } == true } &&
            (1..12).all { at(start + 9, radius - it)?.let { c -> colorDistance(c, lit) <= 60 } == true }
        ) return null
        fun near(angle: Int, color: Int, limit: Int) = (-1..1).any { at(angle, radius + it)?.let { c -> colorDistance(c, color) <= limit } == true }
        // Clockwise as far as the first colour goes, then as far as the second goes.
        var end = start + 7
        while (end < start + 360 && near(end + 1, lit, 60)) end++
        var from = start + 7
        while (from > start - 12 && near(from - 1, lit, 60)) from--
        if (abs(from - start) > 5 || end - start < 14 || end - start > 345) return null
        // A short piece of a circle can be a bit of a letter.
        if ((end - start) * PI / 180 * radius < (if (ring) 8 else 20)) return null
        if ((start until end step 3).any { a ->
                val x = cx + radius * SIN[a.mod(360)]
                val y = cy - radius * COS[a.mod(360)]
                values.any { x >= it.x - 1 && x <= it.x + it.w && y >= it.y - 1 && y <= it.y + it.h }
            }
        ) return null
        var width = 1
        val mid = (start + end) / 2
        for (side in listOf(-1, 1)) { var r = 1; while (r < 26 && at(mid, radius + side * r)?.let { colorDistance(it, lit) <= 60 } == true) { r++; width++ } }
        if (width > 24) return null
        val outer = (start + 7 until end step 3).map { at(it, radius + width + 3) ?: return null }
        val inner = (start + 7 until end step 3).map { at(it, radius - width - 3) ?: return null }
        if ((outer + inner).count { colorDistance(it, lit) < 70 } > (outer.size + inner.size) / 12) return null
        // The rest of the track: the strongest colour near the circle.
        fun track(angle: Int): Int? {
            val paper = at(angle, radius - width - 3) ?: return null
            return (-1..1).mapNotNull { at(angle, radius + it) }.maxByOrNull { colorDistance(it, paper) }?.takeIf { colorDistance(it, paper) >= 10 }
        }
        val sample = (end + 5..end + 25 step 4).mapNotNull(::track)
        if (sample.size < 5) return null
        val unlit = middle(sample)
        if (colorDistance(unlit, lit) < 50) return null
        var stop = end + 3
        var misses = 0
        while (stop < start + 360 && misses < 4) { stop++; if (track(stop)?.let { colorDistance(it, unlit) <= 45 } == true) misses = 0 else misses++ }
        stop -= misses
        if (stop - end < 14) return null
        if (stop > start + 352) stop = start + 360
        val even = (start == 0 && stop == 360) || (start > 180 && abs(start + stop - 720) <= 14)
        if (!even) return null
        // A picture can have colours that change along a circle by chance. A bar keeps to two.
        val pure = (start + 3 until end - 1).count { near(it, lit, 30) }.toDouble() / (end - start - 4)
        val steady = (end + 5 until stop - 3).count { track(it)?.let { c -> colorDistance(c, unlit) <= 25 } == true }.toDouble() / max(1, stop - end - 8)
        if (pure < 0.85 || steady < 0.85) return null
        // Blur makes a thin line pale, so take its strongest colour.
        val strong = if (width > 3) lit else (start + 7 until end - 3).mapNotNull(::track).let { if (it.isEmpty()) return null else middle(it) }
        val shape = MeterShape.Arc(cx, cy, radius, start, stop - start, max(2, width))
        return (stop - start) * pure + min(width, 8) * 4 to Found(shape, strong, unlit, (end - start).toDouble() / (stop - start))
    }

    /** At the top, or as a gauge that is open at the bottom. */
    private val SIN = DoubleArray(360) { sin(it * PI / 180) }
    private val COS = DoubleArray(360) { cos(it * PI / 180) }
    private val STARTS = listOf(0) + (190..270 step 5)

    // ---------------------------------------------------------------- colours

    private fun patch(image: RgbaImage, x: Double, y: Double, reach: Int = 1): Int? {
        val cx = x.roundToInt()
        val cy = y.roundToInt()
        if (!image.contains(cx - reach, cy - reach) || !image.contains(cx + reach, cy + reach)) return null
        return middle((-reach..reach).flatMap { j -> (-reach..reach).map { i -> image[cx + i, cy + j] } })
    }

    private fun middle(colors: List<Int>): Int {
        fun mid(channel: (Int) -> Int) = colors.map(channel).sorted()[colors.size / 2]
        return argbOf(255, mid { it.r }, mid { it.g }, mid { it.b })
    }
}

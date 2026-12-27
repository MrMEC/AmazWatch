package dev.faceforge.core

import java.util.PriorityQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** The exact shape of a hand that is not a straight bar, such as the arm of a drawn figure. */
class HandCut(
    /** Every pixel of the picture that belongs to the hand. */
    val pixels: Mask,
    /** Where the hand leaves the body, and its width and colour there. The hand is carried on from here to its pivot. */
    val rootX: Int,
    val rootY: Int,
    val width: Int,
    val color: Int,
) {
    fun withArm(width: Int = this.width, color: Int = this.color) = HandCut(pixels, rootX, rootY, width, color)
}

/** Cuts out hands that the user points at, for pictures in which [FigureHandFinder] sees none. */
class HandTracer(private val image: RgbaImage, private val cx: Int, private val cy: Int, ignore: List<Box> = emptyList()) {
    private val shapes = FigureHandFinder.Shapes(image, cx, cy, ignore)
    private val w = image.width

    /** What lies inside a line drawn around it. The dial that shows between is left out. */
    fun loop(points: List<Pair<Float, Float>>): Mask {
        val inside = Mask(w, image.height)
        for (y in 0 until image.height) {
            // Where the line crosses this row, and in which direction.
            val crossings = points.indices.mapNotNull { i ->
                val (x0, y0) = points[i]
                val (x1, y1) = points[(i + 1) % points.size]
                if ((y0 <= y) == (y1 <= y)) null else x0 + (y - y0) / (y1 - y0) * (x1 - x0) to if (y1 > y0) 1 else -1
            }.sortedBy { it.first }
            var turns = 0
            for ((from, to) in crossings.zipWithNext()) {
                turns += from.second
                if (turns != 0) for (x in ceil(from.first).toInt().coerceAtLeast(0)..to.first.toInt().coerceAtMost(w - 1)) inside.bits[y * w + x] = true
            }
        }
        val solid = inside.bits.indices.filter { inside.bits[it] && shapes.solid[it] }
        // On a busy dial everything or nothing stands out. Then the line itself is the shape.
        if (solid.size < inside.bits.count { it } / 10) return inside
        return Mask(w, image.height).also { m -> solid.forEach { m.bits[it] = true } }
    }

    /** The evenly coloured piece at a point, such as one finger. Null on the empty dial. */
    fun piece(x: Int, y: Int): Mask? {
        val start = y * w + x
        if (!image.contains(x, y) || !shapes.solid[start]) return null
        val found = Mask(w, image.height)
        val queue = ArrayDeque(listOf(start))
        found.bits[start] = true
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            for ((dx, dy) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) {
                val j = i + dy * w + dx
                if (!image.contains(i % w + dx, i / w + dy) || found.bits[j] || !shapes.solid[j] || colorDistance(image.argb[j], image.argb[start]) > 60) continue
                found.bits[j] = true
                queue += j
            }
        }
        return found
    }

    /** Turns the chosen pixels into a hand. An arm that is not in the picture is drawn like the one of the [other] hand. */
    fun hand(chosen: Mask, other: HandCut?): HandPose? {
        fun radius(i: Int) = hypot((i % w - cx).toDouble(), (i / w - cy).toDouble())
        val pixels = chosen.bits.indices.filter { chosen.bits[it] }
        if (pixels.size < 60) return null
        val tip = pixels.maxBy { radius(it) }
        if (radius(tip) < 20) return null
        val near = pixels.minOf { radius(it) }
        val root = pixels.filter { radius(it) < near + 6 }
        val end = pixels.filter { radius(it) in near + 4..near + 12 }
        val measured = (end.size / 9.0).roundToInt()
        val shown = near < w * 0.13 && measured in 3..(w * 0.07).toInt()
        val outline = pixels.sortedBy { image.argb[it].let { c -> c.r + c.g + c.b } }.take(pixels.size / 12 + 1)
        return HandPose(
            (atan2((tip % w - cx).toDouble(), (cy - tip / w).toDouble()) * 180 / PI).mod(360.0), radius(tip).roundToInt(), 7, 0,
            HandCut(
                shapes.withOutline(pixels), root.sumOf { it % w } / root.size, root.sumOf { it / w } / root.size,
                if (shown) measured else other?.width ?: (w * 0.032).roundToInt(),
                if (shown) shapes.middle(end) else other?.color ?: shapes.middle(outline),
            ),
        )
    }
}

/**
 * Finds hands that are part of a figure: a character whose arms point at the time.
 *
 * 1. The dial is what varies smoothly around the centre. Whatever stands out from it is a shape.
 * 2. From every tip of the shape in the middle, walk back along the shape and note how wide it is.
 *    An arm keeps one narrow width for a while and then runs into something much wider, the body.
 *    Ears, shoes and tails do not.
 * 3. Of all such arms, take the two that look alike and agree with clock maths.
 */
object FigureHandFinder {
    private const val SMOOTH = 5            // largest step between neighbouring pixels of the dial
    private const val CONTRAST = 35
    private const val ROW = 4               // pixels per step when measuring widths along an arm
    private const val MAX_CLOCK_ERROR = 90.0 // wide, because the crop is seldom exactly centred and arms are drawn by eye
    private const val OUTLINE = 2
    private const val DARK = 45

    /** Two arms of one figure are often equally long, which nobody could read as a time. */
    const val HOUR_SIZE = 0.75

    fun alike(hour: HandPose, minute: HandPose) = hour.length > minute.length * 0.85

    fun find(image: RgbaImage, cx: Int, cy: Int, ignore: List<Box> = emptyList()): AnalogHands? {
        // A digital clock across the middle leaves no place for hands.
        if (ignore.any { it.w > image.width * 0.3 && cx in it.x until it.x + it.w && cy in it.y until it.y + it.h }) return null
        val shapes = Shapes(image, cx, cy, ignore)
        val arms = shapes.tips().mapNotNull { shapes.arm(it) }
        var best: Pair<HandPose, HandPose>? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (hour in arms) for (minute in arms) {
            if (hour === minute || hour.length > minute.length * 1.15) continue
            val error = HandDetector.angleGap(hour.angle.mod(30.0) * 12, minute.angle)
            val difference = colorDistance(shapes.tipColor(hour, cx, cy), shapes.tipColor(minute, cx, cy))
            if (error > MAX_CLOCK_ERROR || difference > 60 || HandDetector.angleGap(hour.angle, minute.angle) < 30) continue
            // Equally long arms fit two times. Pictures of watches nearly always show ten past ten.
            val usual = if (HandDetector.angleGap(hour.angle, 305.0) < 15 && HandDetector.angleGap(minute.angle, 58.0) < 20) 40 else 0
            val score = usual - error - difference / 2.0 + (hour.length + minute.length) / 12.0
            if (score > bestScore) { bestScore = score; best = hour to minute }
        }
        val (hour, minute) = best ?: return null
        return AnalogHands(cx, cy, hour.copy(size = if (alike(hour, minute)) HOUR_SIZE else 1.0), minute, null)
    }

    /** The picture without the [hand] pixels: the dial closes behind them, and a numeral they covered in part is completed. */
    fun erase(image: RgbaImage, hand: Mask, cx: Int, cy: Int): RgbaImage = Shapes(image, cx, cy).without(hand)

    /** Curved sleeves and shoes look like progress bars. Keeps only the bars that do not touch the figure. */
    fun besideFigure(image: RgbaImage, hands: AnalogHands?, found: List<MeterFinder.Found>, ignore: List<Box> = emptyList()): List<MeterFinder.Found> {
        val cuts = hands?.all?.mapNotNull { it.cut }.orEmpty()
        if (hands == null || cuts.isEmpty() || found.isEmpty()) return found
        val figure = Shapes(image, hands.centerX, hands.centerY, ignore).figure()
        cuts.forEach { cut -> cut.pixels.bits.forEachIndexed { i, on -> if (on) figure.bits[i] = true } }
        return found.filter { bar ->
            when (val shape = bar.shape) {
                is MeterShape.Arc -> (0..shape.sweep).none {
                    val angle = (shape.start + it) * PI / 180
                    figure[(shape.centerX + shape.radius * sin(angle)).roundToInt(), (shape.centerY - shape.radius * cos(angle)).roundToInt()]
                }
                else -> shape.bounds.let { b -> (b.y until b.y + b.h).none { y -> (b.x until b.x + b.w).any { x -> figure[x, y] } } }
            }
        }
    }

    internal class Shapes(private val image: RgbaImage, private val cx: Int, private val cy: Int, ignore: List<Box> = emptyList()) {
        private val w = image.width
        private val size = image.argb.size
        private val smooth = smoothArea()
        /** The empty dial, filled in where something covers it. */
        val dial = Inpainter.fillSmooth(image, Mask(w, image.height).also { m -> for (i in 0 until size) m.bits[i] = !smooth[i] })
        private val text = Mask(w, image.height).also { m -> ignore.forEach { m.addBox(it, grow = 1) } }
        val solid = BooleanArray(size) { !smooth[it] && !text.bits[it] && colorDistance(image.argb[it], dial.argb[it]) > CONTRAST }

        private fun radius(i: Int) = hypot((i % w - cx).toDouble(), (i / w - cy).toDouble())

        private fun smoothArea(): BooleanArray {
            val found = BooleanArray(size)
            val queue = ArrayDeque<Int>()
            val rings = (0 until size).groupBy { radius(it).toInt() }
            val usual = IntArray(rings.keys.max() + 1)
            for (r in usual.indices.reversed()) {
                val ring = rings[r].orEmpty()
                if (r + 1 < usual.size) usual[r] = usual[r + 1]
                if (r < 20 || ring.isEmpty()) continue
                val common = middle(ring)
                val same = ring.filter { colorDistance(image.argb[it], common) <= 18 }
                if (same.size * 2 < ring.size) continue
                // Close to the middle, most of a circle can lie on the figure itself. The dial does not change colour so suddenly.
                if (r < w * 0.2 && colorDistance(common, usual[r]) > 30) continue
                usual[r] = common
                same.forEach { found[it] = true; queue += it }
            }
            while (queue.isNotEmpty()) {
                val i = queue.removeFirst()
                for (j in intArrayOf(i - 1, i + 1, i - w, i + w)) {
                    if (j !in 0 until size || found[j] || colorDistance(image.argb[i], image.argb[j]) > SMOOTH) continue
                    // A black outline on a dark rim would otherwise lead into a black sleeve further in.
                    if (colorDistance(image.argb[j], usual[radius(j).toInt()]) > 45) continue
                    found[j] = true
                    queue += j
                }
            }
            return found
        }

        fun without(hand: Mask): RgbaImage {
            val others = Mask(w, image.height).also { m -> for (i in 0 until size) m.bits[i] = solid[i] && !hand.bits[i] }
            // Soft edges and shadows of the hand are not the dial either.
            val far = hand.grown(10)
            val empty = Inpainter.fillSmooth(image, Mask(w, image.height).also { m -> for (i in 0 until size) m.bits[i] = !smooth[i] || far.bits[i] })
            val hole = hand.grown(2)
            for (i in 0 until size) if (far.bits[i] && smooth[i]) hole.bits[i] = true
            val close = hand.grown(4)
            val parts = parts(others)
            val body = parts.filter { part -> part.any { radius(it) < w * 0.065 } }
            val outline = Mask(w, image.height).also { m -> body.forEach { part -> part.forEach { m.bits[it] = true } } }.grown(2)
            // Bits of the hand's own outline that were not cut out with it.
            for (part in parts) if (part.all { close.bits[it] }) part.forEach { others.bits[it] = false; hole.bits[it] = true }
            val out = image.copy()
            val stump = Mask(w, image.height)
            for (i in 0 until size) {
                val c = image.argb[i]
                // Where the hand met the body, the body keeps its own outline.
                val kept = others.bits[i] || (outline.bits[i] && hand.bits[i] && maxOf(c.r, c.g, c.b) < DARK)
                if (kept) { hole.bits[i] = false; stump.bits[i] = !others.bits[i] }
                if (hole.bits[i]) out.argb[i] = empty.argb[i]
            }
            // Soft edges where the hand was cut off.
            for (i in 0 until size) {
                if (!hole.bits[i]) continue
                val touching = intArrayOf(i - 1, i + 1, i - w, i + w).filter { it in 0 until size && stump.bits[it] }
                if (touching.isEmpty()) continue
                val share = touching.size / 4.0
                fun mix(channel: (Int) -> Int) = (channel(empty.argb[i]) * (1 - share) + channel(image.argb[touching.first()]) * share).roundToInt()
                out.argb[i] = argbOf(255, mix { it.r }, mix { it.g }, mix { it.b })
            }
            complete(out, hand, parts)
            return out
        }

        /** A numeral that looks the same mirrored, like 0 or 8, gets the part behind the hand back from its other side. */
        private fun complete(out: RgbaImage, hand: Mask, parts: List<List<Int>>) {
            val near = hand.grown(4) // the hand's edge also darkened what is right beside it
            for (part in parts) {
                val x0 = part.minOf { it % w }; val x1 = part.maxOf { it % w }
                val y0 = part.minOf { it / w }; val y1 = part.maxOf { it / w }
                if (part.size < 40 || x1 - x0 > w * 0.2 || y1 - y0 > w * 0.2 || part.none { near.bits[it] }) continue
                val shape = Mask(w, image.height).also { m -> part.forEach { m.bits[it] = true } }
                // The hand may cover one side entirely, so the numeral can be wider or taller than what shows of it.
                val spareX = (x1 - x0) / 2
                val spareY = (y1 - y0) / 2
                val across = (-spareX..spareX).map { by -> abs(by) to { x: Int, y: Int -> x0 + x1 + by - x to y } }
                val down = (-spareY..spareY).map { by -> abs(by) to { x: Int, y: Int -> x to y0 + y1 + by - y } }
                val turned = listOf(0 to { x: Int, y: Int -> x0 + x1 - x to y0 + y1 - y })
                val soft = shape.grown(1)
                for (way in listOf(across, down, turned)) {
                    val mirror = way.mapNotNull { (by, m) ->
                        val visible = part.map { m(it % w, it / w) }.filter { (x, y) -> !near[x, y] }
                        val same = visible.count { (x, y) -> shape[x, y] }.toDouble() / visible.size.coerceAtLeast(1)
                        if (visible.size < part.size / 2 || same < 0.92) null else m to same - by * 0.002
                    }.maxByOrNull { it.second }?.first ?: continue
                    for (y in y0 - 1 - spareY..y1 + 1 + spareY) for (x in x0 - 1 - spareX..x1 + 1 + spareX) {
                        val (mx, my) = mirror(x, y)
                        if (near[x, y] && soft[mx, my] && !near[mx, my]) out[x, y] = image[mx, my]
                    }
                }
            }
        }

        /** The connected pieces of [area]. */
        private fun parts(area: Mask): List<List<Int>> {
            val seen = BooleanArray(size)
            return (0 until size).mapNotNull { first ->
                if (!area.bits[first] || seen[first]) return@mapNotNull null
                val part = ArrayList<Int>().apply { add(first) }
                seen[first] = true
                var at = 0
                while (at < part.size) {
                    val i = part[at++]
                    for (j in intArrayOf(i - 1, i + 1, i - w, i + w)) if (j in 0 until size && area.bits[j] && !seen[j]) { seen[j] = true; part += j }
                }
                part
            }
        }

        /** Distance from the starting points along the shape, in fifths of a pixel; [FAR] where it does not lead. */
        private fun walk(from: List<Int>): IntArray {
            val distance = IntArray(size) { FAR }
            val queue = PriorityQueue<Long>()
            from.forEach { distance[it] = 0; queue += it.toLong() }
            while (queue.isNotEmpty()) {
                val entry = queue.poll()!!
                val i = (entry and 0xFFFFFF).toInt()
                val d = (entry shr 24).toInt()
                if (d > distance[i]) continue
                for (dy in -1..1) for (dx in -1..1) {
                    val j = i + dy * w + dx
                    if (i % w + dx !in 0 until w || j !in 0 until size || !solid[j]) continue
                    val next = d + if (dx != 0 && dy != 0) 7 else 5
                    if (next < distance[j]) { distance[j] = next; queue += (next.toLong() shl 24) or j.toLong() }
                }
            }
            return distance
        }

        /** All that hangs together with the shape in the middle. */
        fun figure() = Mask(w, image.height).also { m ->
            walk((0 until size).filter { solid[it] && radius(it) < w * 0.065 }).forEachIndexed { i, d -> m.bits[i] = d != FAR }
        }

        /** The ends of everything that sticks out of the shape in the middle. */
        fun tips(): List<Int> {
            val body = walk((0 until size).filter { solid[it] && radius(it) < w * 0.065 })
            return (0 until size).filter { i ->
                body[i] != FAR && radius(i) > w * 0.17 && (-NEAR..NEAR).all { dy ->
                    (-NEAR..NEAR).all { dx ->
                        val j = i + dy * w + dx
                        i % w + dx !in 0 until w || j !in 0 until size || body[j] == FAR || body[j] < body[i] || (body[j] == body[i] && j <= i)
                    }
                }
            }
        }

        fun arm(tip: Int): HandPose? {
            val distance = walk(listOf(tip))
            val rows = MutableList(w * 2 / ROW) { 0 }
            for (d in distance) if (d != FAR && d / 5 / ROW < rows.size) rows[d / 5 / ROW]++
            val widths = rows.map { it.toDouble() / ROW }

            // The last stretch of even width that ends in the body. A pointing finger is one too, but it ends in the hand.
            var end = -1
            var width = 0.0
            for (start in 4 until widths.size - MIN_ROWS) {
                if (widths[start] < 4 || widths[start] > w * 0.07) continue
                var low = widths[start]
                var high = low
                var next = start
                while (next < widths.size) {
                    val l = minOf(low, widths[next])
                    val h = maxOf(high, widths[next])
                    if (h > l * 1.25 + 1) break
                    low = l; high = h; next++
                }
                if (next - start < MIN_ROWS || next <= end) continue
                val wide = widths.subList(next, minOf(next + 25, widths.size)).maxOrNull() ?: continue
                if (wide < maxOf(low * 3.5, w * 0.1)) continue
                val edge = distance.indices.filter { distance[it] != FAR && distance[it] / 5 / ROW == next - 1 }
                if (edge.minOf { radius(it) } > radius(tip) * 0.55) continue
                end = next; width = (low + high) / 2
            }
            // An arm ends in a hand that is wider than the arm. Anything else is a plain bar, which [HandDetector] knows better.
            if (end < 0 || widths.subList(0, end).max() < width * 1.6) return null
            while (end < widths.size - 1 && widths[end] <= width * 1.35) end++

            val inside = (0 until size).filter { distance[it] != FAR && distance[it] / 5 / ROW < end }
            val root = inside.filter { distance[it] / 5 / ROW >= end - 2 }
            val neck = inside.filter { distance[it] / 5 / ROW in end - MIN_ROWS until end }
            // The real tip is the point farthest out, not the start of the walk, which can lie on an outline.
            val angle = (atan2((tip % w - cx).toDouble(), (cy - tip / w).toDouble()) * 180 / PI).mod(360.0)
            return HandPose(
                angle, radius(tip).roundToInt(), (width / 2).roundToInt().coerceIn(1, 24), 0,
                HandCut(withOutline(inside), root.sumOf { it % w } / root.size, root.sumOf { it / w } / root.size, width.roundToInt(), middle(neck)),
            )
        }

        /** Drawings have dark outlines, which do not stand out where the dial is dark too. */
        fun withOutline(inside: List<Int>): Mask {
            val mask = Mask(w, image.height)
            for (i in inside) for (dy in -OUTLINE..OUTLINE) for (dx in -OUTLINE..OUTLINE) {
                val x = i % w + dx
                val y = i / w + dy
                if (!image.contains(x, y) || dx * dx + dy * dy > OUTLINE * OUTLINE + 1) continue
                val c = image[x, y]
                if (!solid[y * w + x] && maxOf(c.r, c.g, c.b) < DARK) mask.bits[y * w + x] = true
            }
            for (i in inside) mask.bits[i] = true
            // Between a white glove and its black outline lies a line as grey as the dial. Close such gaps.
            val outside = Mask(w, image.height).also { m -> mask.grown(2).bits.forEachIndexed { i, on -> m.bits[i] = !on } }.grown(2)
            for (i in 0 until size) if (!outside.bits[i]) mask.bits[i] = true
            return mask
        }

        fun tipColor(pose: HandPose, cx: Int, cy: Int): Int {
            val cut = pose.cut!!.pixels.bits
            return middle((0 until size).filter { cut[it] && solid[it] && radius(it) > pose.length * 0.7 && maxOf(image.argb[it].r, image.argb[it].g, image.argb[it].b) > 60 }
                .ifEmpty { return pose.cut.color })
        }

        fun middle(pixels: List<Int>): Int {
            fun channel(of: (Int) -> Int) = IntArray(pixels.size) { of(image.argb[pixels[it]]) }.apply { sort() }[pixels.size / 2]
            return argbOf(255, channel { it.r }, channel { it.g }, channel { it.b })
        }
    }

    private const val FAR = Int.MAX_VALUE
    private const val NEAR = 12
    private const val MIN_ROWS = 5
}

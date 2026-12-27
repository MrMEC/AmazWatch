package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Selects the whole area around a point, for hands that [FigureHandFinder] does not see.
 *
 * 1. Spread from the point over everything that has nearly its colour.
 * 2. Go on across thin dark lines into pieces of the same colour, such as the other fingers of a glove.
 * 3. Where a narrow piece runs into something much wider, as an arm does into a body, stop there.
 * 4. Take in the drawn outline, and close every gap inside it.
 * 5. If a sleeve leads from there to the centre, take it too.
 */
class MagicWand(private val image: RgbaImage, private val cx: Int, private val cy: Int, ignore: List<Box> = emptyList()) {
    private val shapes = FigureHandFinder.Shapes(image, cx, cy, ignore)
    private val w = image.width
    private val h = image.height
    private val size = w * h

    /** The area around a point, or null on the empty dial. A higher [tolerance] takes in more colours and larger neighbours. */
    fun select(x: Int, y: Int, tolerance: Int = TOLERANCE): Mask? {
        val seed = steady(x, y) ?: return null
        val found = area(seed, tolerance)
        val sleeve = sleeve(found, tolerance)
        return finish(if (sleeve == null) found else found + sleeve)
    }

    /** Turns the chosen pixels into a hand. An arm that is not in the picture is drawn like the one of the [other] hand. */
    fun hand(chosen: Mask, other: HandCut?): HandPose? {
        val parts = shapes.parts(chosen)
        val largest = parts.maxOfOrNull { it.size } ?: return null
        val pixels = parts.filter { it.size * 12 >= largest }.flatten()
        if (pixels.size < 60) return null
        val length = pixels.maxOf { radius(it) }
        if (length < 20) return null
        val tip = pixels.filter { radius(it) > length - 5 }
        val tipX = tip.sumOf { it % w }.toDouble() / tip.size
        val tipY = tip.sumOf { it / w }.toDouble() / tip.size
        val near = pixels.minOf { radius(it) }
        val root = pixels.filter { radius(it) < near + 6 }
        // Where it meets the body, an arm can be cut off at a slant. Further out it has its real width.
        val widths = (4..28 step 4).map { from -> pixels.filter { radius(it) >= near + from && radius(it) < near + from + 8 } }.filter { it.isNotEmpty() }
        val end = widths.minByOrNull { it.size } ?: root
        val measured = (end.size / 8.0).roundToInt()
        val shown = near < w * 0.16 && measured in 3..widest
        val hidden = covered(mask(pixels))
        val cover = shapes.middle(pixels.filter { light(it) > 60 }.ifEmpty { pixels })
        val outline = pixels.sortedBy { image.argb[it].let { c -> c.r + c.g + c.b } }.take(pixels.size / 12 + 1)
        return HandPose(
            (atan2(tipX - cx, cy - tipY) * 180 / PI).mod(360.0), length.roundToInt(), 7, 0,
            HandCut(
                mask(pixels), root.sumOf { it % w } / root.size, root.sumOf { it / w } / root.size,
                if (shown) measured else other?.width ?: (w * 0.032).roundToInt(),
                if (shown) shapes.middle(end) else other?.color ?: shapes.middle(outline),
                hidden, cover,
            ),
        )
    }

    /** An arm is never wider than this. */
    private val widest = (w * 0.07).toInt()

    private fun radius(i: Int) = hypot((i % w - cx).toDouble(), (i / w - cy).toDouble())
    private fun mask(pixels: Iterable<Int>) = Mask(w, h).also { m -> pixels.forEach { m.bits[it] = true } }
    private operator fun Mask.plus(other: Mask) = Mask(w, h).also { m -> for (i in 0 until size) m.bits[i] = bits[i] || other.bits[i] }
    private fun Mask.pixels() = (0 until size).filter { bits[it] }
    private fun around(x: Int, y: Int, reach: Int) = (-reach..reach).flatMap { dy -> (-reach..reach).map { dx -> x + dx to y + dy } }.filter { (px, py) -> image.contains(px, py) }

    /** How much the colours around a pixel differ. */
    private fun unrest(i: Int) = around(i % w, i / w, 1).maxOf { (x, y) -> colorDistance(image[x, y], image.argb[i]) }

    private fun onDial(i: Int) = colorDistance(image.argb[i], shapes.dial.argb[i]) <= 20

    /** A finger often lands on a line or an edge. The closest evenly coloured spot is what was meant. */
    private fun steady(x: Int, y: Int): Int? = around(x, y, 6)
        .filter { (px, py) -> !onDial(py * w + px) && unrest(py * w + px) <= 24 }
        .minByOrNull { (px, py) -> (px - x) * (px - x) + (py - y) * (py - y) }?.let { (px, py) -> py * w + px }

    private fun flood(from: Iterable<Int>, allowed: (Int) -> Boolean): Mask {
        val found = mask(from)
        val queue = ArrayDeque(from.toList())
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            for ((dx, dy) in SIDES) {
                val j = i + dy * w + dx
                if (!image.contains(i % w + dx, i / w + dy) || found.bits[j] || !allowed(j)) continue
                found.bits[j] = true
                queue += j
            }
        }
        return found
    }

    private fun area(seed: Int, tolerance: Int): Mask {
        val color = shapes.middle(around(seed % w, seed / w, 1).map { (x, y) -> y * w + x })
        fun near(i: Int, limit: Int, to: Int = color) = colorDistance(image.argb[i], to).let { it <= limit && it < colorDistance(image.argb[i], shapes.dial.argb[i]) }
        // Soft shading belongs to the thing it lies on. Only the drawn lines are much darker.
        val shaded = maxOf(color.r, color.g, color.b) > 130
        fun shade(i: Int) = shaded && light(i) > 125 && tint(image.argb[i], color) <= tolerance / 3 && near(i, tolerance * 5 / 2)
        val whole = flood(listOf(seed)) { near(it, tolerance) || shade(it) }
        val most = size * LARGEST * tolerance / TOLERANCE
        val dark = maxOf(color.r, color.g, color.b) < 90
        if (!dark && whole.bits.count { it } > most) return whole
        if (dark) return limb(whole, seed)
        // The tap may have been on a shaded spot.
        val usual = shapes.middle(whole.pixels())
        return neighbours(whole, usual, tolerance, most) { near(it, tolerance * 2, usual) }
    }

    /** Black sleeves run on into a black body and into every outline. Keeps the part that is about as wide as at the [seed]. */
    private fun limb(whole: Mask, seed: Int): Mask {
        val depth = whole.depth()
        val here = around(seed % w, seed / w, 5).maxOf { (x, y) -> depth[y * w + x] }
        val firm = whole.wide((here * 0.6).coerceAtLeast(1.0))
        val body = whole.wide(here * 1.5 + 1)
        val start = around(seed % w, seed / w, 5).map { (x, y) -> y * w + x }.filter { firm.bits[it] && !body.bits[it] }
            .minByOrNull { i -> hypot((i % w - seed % w).toDouble(), (i / w - seed / w).toDouble()) } ?: return whole
        return flood(listOf(start)) { firm.bits[it] && !body.bits[it] }
    }

    /** Goes across the thin lines inside a drawing into the pieces of the same colour beyond. */
    private fun neighbours(first: Mask, color: Int, tolerance: Int, most: Double, fits: (Int) -> Boolean): Mask {
        var found = first
        val seen = first.bits.copyOf()
        while (true) {
            val near = found.grown(LINE)
            val next = (0 until size).filter { near.bits[it] && !seen[it] && fits(it) }
            var grew = false
            for (i in next) {
                if (seen[i]) continue
                val piece = flood(listOf(i), fits)
                val pixels = piece.pixels()
                pixels.forEach { seen[it] = true }
                // The face behind a white glove is seldom of exactly the same white, and it is larger.
                val core = pixels.sortedBy { colorDistance(image.argb[it], color) }.take(pixels.size / 2 + 1)
                if (pixels.size > most || pixels.size < 3 || !twin(shapes.middle(core), color, if (pixels.size < 80) tolerance * 4 else tolerance)) continue
                // What lies between must be a line of the drawing, not the dial.
                if (pixels.none { near.bits[it] && line(it, found) }) continue
                found = found + piece
                grew = true
            }
            if (!grew) return found
        }
    }

    /** Shade may differ a little between pieces of one thing, but hardly the tint. */
    private fun twin(a: Int, b: Int, tolerance: Int) = colorDistance(a, b) <= tolerance / 2 &&
        tint(a, b) <= tolerance / 8

    private fun tint(a: Int, b: Int) = maxOf(abs((a.r - a.g) - (b.r - b.g)), abs((a.g - a.b) - (b.g - b.b)))

    /** Whether something dark lies between a pixel and the closest one of [area]. */
    private fun line(i: Int, area: Mask): Boolean {
        val (x, y) = around(i % w, i / w, LINE).filter { (x, y) -> area[x, y] }.minByOrNull { (x, y) -> hypot((x - i % w).toDouble(), (y - i / w).toDouble()) } ?: return false
        return (1..3).any { step -> image[x + (i % w - x) * step / 4, y + (i / w - y) * step / 4].let { maxOf(it.r, it.g, it.b) < 110 } }
    }

    /** The sleeve that a glove sits on, when it shows in the picture. */
    private fun sleeve(glove: Mask, tolerance: Int): Mask? {
        val pixels = glove.pixels()
        val near = pixels.minOf { radius(it) }
        if (near < w * 0.13 || pixels.size > size * LARGEST) return null
        val middle = pixels.map { radius(it) }.average()
        val close = glove.grown(LINE)
        val ring = glove.grown(LINE + 6).pixels().filter { !close.bits[it] && radius(it) < middle && !onDial(it) && unrest(it) <= 24 }.toMutableList()
        while (ring.isNotEmpty()) {
            val seed = ring.minBy { radius(it) }
            val found = area(seed, tolerance)
            ring.removeAll { found.bits[it] || it == seed }
            val part = found.pixels()
            val length = part.maxOf { radius(it) } - part.minOf { radius(it) }
            val width = part.size / length.coerceAtLeast(1.0)
            if (width in 3.0..widest.toDouble() && length > width * 2 && part.minOf { radius(it) } < w * 0.16 && part.none { glove.bits[it] }) return found
        }
        return null
    }

    /** Takes in the outline and closes the gaps between the pieces. */
    private fun finish(found: Mask): Mask {
        val closed = found.closed(4)
        val reach = closed.grown(OUTLINE)
        // Between a white glove and its black line lies a blurred pixel or two.
        val edge = closed.grown(1)
        // Outlines are darker than the dial. A nose or an ear behind the hand is dark too, but much thicker than a line.
        val dark = Mask(w, h).also { m -> for (i in 0 until size) m.bits[i] = light(i) < 60 || (light(i) < 110 && !onDial(i)) }
        val thick = Mask(w, h).also { m -> for (i in 0 until size) m.bits[i] = dark.bits[i] && !onDial(i) }.wide(OUTLINE - 1.0)
        val touching = closed.grown(2)
        val out = flood(edge.pixels()) { i -> reach.bits[i] && dark.bits[i] && (!thick.bits[i] || touching.bits[i]) }
        return holes(out.closed(3))
    }

    private fun light(i: Int) = image.argb[i].let { maxOf(it.r, it.g, it.b) }

    /** Where something else, such as a nose, bites into the hand. */
    private fun covered(hand: Mask): Mask {
        val whole = hand.closed(10)
        val gaps = Mask(w, h).also { m -> for (i in 0 until size) m.bits[i] = whole.bits[i] && !hand.bits[i] && !onDial(i) }
        val bites = mask(shapes.parts(gaps).filter { gap ->
            val inside = mask(gap)
            val rim = inside.grown(1).pixels().filter { !inside.bits[it] }
            gap.size > 30 && rim.count { hand.bits[it] } > rim.size * 0.6
        }.flatten())
        // The line around the nose goes too, except where it is also the edge of the hand.
        val depth = (hand + bites).depth()
        val line = bites.grown(3)
        for (i in 0 until size) if (line.bits[i] && hand.bits[i] && depth[i] > 3.5) bites.bits[i] = true
        return bites
    }

    private fun holes(area: Mask): Mask {
        val outside = flood(listOf(0)) { !area.bits[it] }
        return Mask(w, h).also { m -> for (i in 0 until size) m.bits[i] = !outside.bits[i] || area.bits[i] }
    }

    companion object {
        const val TOLERANCE = 32
        private const val LARGEST = 0.02 // of the picture, for a piece that is joined on its own
        private const val LINE = 7
        private const val OUTLINE = 5
        private val SIDES = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    }
}

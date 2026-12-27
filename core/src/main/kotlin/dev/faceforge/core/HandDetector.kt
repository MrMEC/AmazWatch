package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Finds analog hands without a neural network.
 *
 * 1. For every radius, the median colour around the ring is "the dial"; hands stand out from it.
 * 2. For every angle, walk outwards and measure how far the stand-out run reaches.
 * 3. Pick the hour/minute pair that best obeys clock maths: the hour hand's position between two
 *    hour marks must agree with where the minute hand points.
 *
 * Works best on a clean dial. Busy textures and sub-dials can fool it, so the editor lets the
 * user correct every value.
 */
object HandDetector {
    private const val STEPS = 720            // half-degree resolution
    private const val INNER = 34             // skip the hub, where all hands overlap
    private const val MAX_GAP = 5            // tolerated gap inside a hand (lume, skeleton cut-outs)
    private const val CONTRAST = 38
    private const val EDGE = 2               // soft edges of letters reach just outside their box
    private const val MAX_CLOCK_ERROR = 40.0 // minute-hand degrees; = 3.3 degrees of hour-hand error

    private class Candidate(val angle: Double, val length: Int, val halfWidth: Int)

    fun detect(image: RgbaImage, cx: Int, cy: Int, ignore: List<Box> = emptyList()): AnalogHands? {
        // A digital clock across the middle leaves no place for hands.
        if (ignore.any { it.w > image.width * 0.3 && cx in it.x until it.x + it.w && cy in it.y until it.y + it.h }) return null
        val outer = (min(image.width, image.height) / 2 * 0.95).toInt()
        val differs = Array(outer + 1) { BooleanArray(STEPS) }
        val covered = Array(outer + 1) { BooleanArray(STEPS) }
        for (r in INNER..outer) {
            val ring = IntArray(STEPS) { i -> at(image, cx, cy, r.toDouble(), i * 360.0 / STEPS) }
            val median = argbOf(255, median(ring) { it.r }, median(ring) { it.g }, median(ring) { it.b })
            for (i in 0 until STEPS) {
                val rad = i * 2 * PI / STEPS
                val x = (cx + r * sin(rad)).toInt()
                val y = (cy - r * cos(rad)).toInt()
                val hidden = ignore.any { x >= it.x - EDGE && x < it.x + it.w + EDGE && y >= it.y - EDGE && y < it.y + it.h + EDGE }
                covered[r][i] = hidden
                differs[r][i] = !hidden && colorDistance(ring[i], median) > CONTRAST
            }
        }

        val reach = IntArray(STEPS) { i ->
            var last = 0
            var gap = 0
            var seen = 0
            var r = INNER
            while (r <= outer && gap <= MAX_GAP) {
                // A hand may carry on behind text, so text is neither part of it nor a gap.
                if (differs[r][i]) { last = r; gap = 0; seen++ } else if (!covered[r][i]) gap++
                r++
            }
            // Enough of a hand must show beside the text, or the end of a letter passes for one.
            if (seen >= (last - INNER) * 0.4) last else 0
        }

        val candidates = mutableListOf<Candidate>()
        val used = BooleanArray(STEPS)
        repeat(6) {
            val best = (0 until STEPS).filter { !used[it] }.maxByOrNull { reach[it] } ?: return@repeat
            if (reach[best] < 55) return@repeat
            // Average the plateau of near-equal reach to find the hand's centre line.
            var lo = 0
            while (lo < 40 && reach[(best - lo - 1).mod(STEPS)] >= reach[best] * 0.92) lo++
            var hi = 0
            while (hi < 40 && reach[(best + hi + 1).mod(STEPS)] >= reach[best] * 0.92) hi++
            val angle = ((best + (hi - lo) / 2.0) * 360.0 / STEPS).mod(360.0)
            val length = reach[best]
            candidates += Candidate(angle, length, halfWidthOf(differs, angle, length))
            for (k in -(lo + 8)..(hi + 8)) used[(best + k).mod(STEPS)] = true
        }
        if (candidates.size < 2) return null

        var bestScore = Double.NEGATIVE_INFINITY
        var pair: Pair<Candidate, Candidate>? = null
        for (hour in candidates) for (minute in candidates) {
            if (hour === minute || hour.length > minute.length * 0.93) continue
            // Too wide for a hand: the outline of a figure or a picture.
            if (hour.halfWidth >= 24 && minute.halfWidth >= 24) continue
            val expectedMinute = (hour.angle.mod(30.0)) * 12
            val error = angleGap(expectedMinute, minute.angle)
            // Text and icons on a digital face also stick out from the dial. Real hands reach
            // well towards the edge and agree with each other.
            if (minute.length < outer * 0.45 || error > MAX_CLOCK_ERROR) continue
            val score = -error + (hour.length + minute.length) / 12.0 +
                min(hour.halfWidth, 12) * 2.0 + min(minute.halfWidth, 12) * 1.5
            if (score > bestScore) { bestScore = score; pair = hour to minute }
        }
        val (hour, minute) = pair ?: return null
        val second = candidates
            .filter { it !== hour && it !== minute && it.halfWidth <= max(3, minute.halfWidth) && it.length > hour.length }
            .maxByOrNull { it.length }

        val chosen = listOfNotNull(hour, minute, second)
        fun pose(c: Candidate): HandPose {
            // When another hand points the opposite way, what looks like a tail is that hand.
            val opposed = chosen.any { it !== c && angleGap(it.angle, c.angle + 180) < 14 }
            return HandPose(c.angle, c.length, c.halfWidth, if (opposed) INNER / 2 else tailOf(differs, c))
        }
        return AnalogHands(cx, cy, pose(hour), pose(minute), second?.let { pose(it) })
    }

    private fun tailOf(differs: Array<BooleanArray>, c: Candidate): Int {
        val opposite = ((c.angle + 180).mod(360.0) * STEPS / 360).roundToInt().mod(STEPS)
        var last = INNER / 2
        var gap = 0
        for (r in INNER..min(c.length / 2, differs.size - 1)) {
            if (differs[r][opposite]) { last = r; gap = 0 } else if (++gap > MAX_GAP) break
        }
        return last
    }

    /** Widest half-width seen along the hand, in pixels. */
    private fun halfWidthOf(differs: Array<BooleanArray>, angle: Double, length: Int): Int {
        val widths = mutableListOf<Int>()
        for (r in max(INNER, length / 3)..(length * 9 / 10) step 3) {
            val center = (angle * STEPS / 360).roundToInt()
            var n = 0
            while (n < 60 && (differs[r][(center - n).mod(STEPS)] || differs[r][(center + n).mod(STEPS)])) n++
            widths += (n * 2 * PI * r / STEPS).roundToInt()
        }
        widths.sort()
        return (widths.getOrNull(widths.size * 8 / 10) ?: 2).coerceIn(1, 24)
    }

    fun angleGap(p: Double, q: Double): Double = abs((p - q + 180).mod(360.0) - 180)

    private fun at(image: RgbaImage, cx: Int, cy: Int, r: Double, degrees: Double): Int {
        val rad = degrees * PI / 180
        val x = (cx + r * sin(rad)).roundToInt().coerceIn(0, image.width - 1)
        val y = (cy - r * cos(rad)).roundToInt().coerceIn(0, image.height - 1)
        return image[x, y]
    }

    private fun median(values: IntArray, channel: (Int) -> Int): Int {
        val sorted = IntArray(values.size) { channel(values[it]) }
        sorted.sort()
        return sorted[sorted.size / 2]
    }
}

/** Turns a detected hand into an upright, transparent sprite. */
object HandSpriteMaker {
    private const val PAD = 4
    private const val HUB = 40
    private val SOFT = intArrayOf(1, 4, 6, 4, 1)

    /** Lifts the real pixels out of the screenshot by comparing it with the cleaned background. */
    fun extract(source: RgbaImage, clean: RgbaImage, cx: Int, cy: Int, pose: HandPose): HandSprite {
        val rad = pose.angle * PI / 180
        return paint(pose) { side, up ->
            val x = cx + side * cos(rad) + up * sin(rad)
            val y = cy + side * sin(rad) - up * cos(rad)
            val s = source.sample(x, y)
            val c = clean.sample(x, y)
            // Near the hub the other hands cross this one; keep only this hand's own strip there.
            val strip = if (up < HUB) (pose.halfWidth + 1.5 - kotlin.math.abs(side)).coerceIn(0.0, 1.0) else 1.0
            val alpha = ((colorDistance(s, c) - 14) / 44.0).coerceIn(0.0, 1.0) * strip
            if (alpha == 0.0) 0 else {
                // Undo the blend with the dial so edges do not keep a halo of the old background.
                fun channel(sv: Int, cv: Int) = ((sv - (1 - alpha) * cv) / alpha).roundToInt()
                argbOf((alpha * 255).roundToInt(), channel(s.r, c.r), channel(s.g, c.g), channel(s.b, c.b))
            }
        }
    }

    /** Turns a hand with a shape of its own upright, and carries it on to the pivot, which the body covered in the picture. */
    fun cutOut(source: RgbaImage, cx: Int, cy: Int, pose: HandPose, cut: HandCut): HandSprite {
        val w = source.width
        // The outermost pixels are mixed with the dial, so they take the colour of the closest pixel further in.
        // A softened outline takes away the steps that would show once the hand turns.
        val ink = RgbaImage(w, source.height)
        val area = Mask(w, source.height).also { m -> for (i in m.bits.indices) m.bits[i] = cut.pixels.bits[i] || cut.hidden?.bits?.get(i) == true }
        fun inner(x: Int, y: Int) = (-1..1).all { area[x + it, y] && area[x, y + it] }
        for (y in 0 until source.height) for (x in 0 until w) {
            var cover = 0
            for (dy in -2..2) for (dx in -2..2) if (area[x + dx, y + dy]) cover += SOFT[dx + 2] * SOFT[dy + 2]
            val alpha = ((cover / 256.0 - 0.5) * 2 + 0.5).coerceIn(0.0, 1.0)
            if (alpha == 0.0) continue
            val from = if (inner(x, y)) x to y else (-3..3).flatMap { dy -> (-3..3).map { dx -> dx to dy } }
                .filter { (dx, dy) -> inner(x + dx, y + dy) }.minByOrNull { (dx, dy) -> dx * dx + dy * dy }?.let { (dx, dy) -> x + dx to y + dy } ?: continue
            val c = if (cut.hidden?.get(from.first, from.second) == true) cut.hiddenColor else source[from.first, from.second]
            ink[x, y] = argbOf((alpha * 255).roundToInt(), c.r, c.g, c.b)
        }

        val rad = pose.angle * PI / 180
        val rootX = cut.rootX - cx
        val rootY = cut.rootY - cy
        val rootLength = max(1.0, hypot(rootX.toDouble(), rootY.toDouble()))
        val half = cut.width / 2.0
        var left = half; var right = half; var top = half; var bottom = half
        for (y in 0 until source.height) for (x in 0 until w) if (cut.pixels[x, y]) {
            val side = (x - cx) * cos(rad) + (y - cy) * sin(rad)
            val up = (x - cx) * sin(rad) - (y - cy) * cos(rad)
            left = max(left, -side); right = max(right, side); top = max(top, up); bottom = max(bottom, -up)
        }
        val pivotX = ceil(left * pose.size).toInt() + 2
        val pivotY = ceil(top * pose.size).toInt() + 2
        val image = RgbaImage(pivotX + ceil(right * pose.size).toInt() + 3, pivotY + ceil(bottom * pose.size).toInt() + 3)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            // Averages a few points per pixel, so edges stay smooth at a smaller size.
            var a = 0; var r = 0; var g = 0; var b = 0
            for (j in 0..2) for (i in 0..2) {
                val side = (x - pivotX + (i - 1) / 3.0) / pose.size
                val up = (pivotY - y - (j - 1) / 3.0) / pose.size
                val px = side * cos(rad) + up * sin(rad)
                val py = side * sin(rad) - up * cos(rad)
                var c = ink.sample(cx + px, cy + py)
                if (c.a < 255 && cut.width > 0) {
                    val along = ((px * rootX + py * rootY) / rootLength).coerceIn(0.0, rootLength)
                    val off = hypot(px - along * rootX / rootLength, py - along * rootY / rootLength)
                    val under = ((half + 0.5 - off).coerceIn(0.0, 1.0) * 255).roundToInt()
                    if (under > c.a) c = argbOf(under, cut.color.r, cut.color.g, cut.color.b)
                }
                a += c.a; r += c.r * c.a; g += c.g * c.a; b += c.b * c.a
            }
            if (a > 0) image[x, y] = argbOf(a / 9, r / a, g / a, b / a)
        }
        return HandSprite(image, pivotX, pivotY)
    }

    /** Clean vector replacement, for blurry photos or overlapping hands. */
    fun draw(pose: HandPose, color: Int): HandSprite = paint(pose) { side, up ->
        val along = up.coerceIn(-pose.tail.toDouble(), pose.length.toDouble())
        val taper = if (along > 0) 1 - 0.45 * along / pose.length else 1.0
        val distance = hypot(side, up - along) - pose.halfWidth * taper
        val alpha = (0.5 - distance).coerceIn(0.0, 1.0)
        argbOf((alpha * 255).roundToInt(), color.r, color.g, color.b)
    }

    private inline fun paint(pose: HandPose, pixel: (side: Double, up: Double) -> Int): HandSprite {
        val half = pose.halfWidth + PAD
        val top = pose.length + PAD
        val image = RgbaImage(half * 2 + 1, top + pose.tail + PAD + 1)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            image[x, y] = pixel((x - half).toDouble(), (top - y).toDouble())
        }
        return HandSprite(image, half, top)
    }
}

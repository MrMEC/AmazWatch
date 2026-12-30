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
 * A busy dial with sub-dials hides hands from that, so straight bars that point away from the center are looked for
 * first, see [bars]. The editor lets the user correct every value.
 */
object HandDetector {
    private const val STEPS = 720            // half-degree resolution
    private const val INNER = 34             // skip the hub, where all hands overlap
    private const val MAX_GAP = 5            // tolerated gap inside a hand (lume, skeleton cut-outs)
    private const val CONTRAST = 38
    private const val EDGE = 2               // soft edges of letters reach just outside their box
    private const val MAX_CLOCK_ERROR = 40.0 // minute-hand degrees; = 3.3 degrees of hour-hand error

    private const val NEAREST = 18           // where a bar may begin, from the center
    private const val LATEST = 75
    private const val SHORTEST = 42
    private const val WIDEST = 20
    private const val ALIKE = 70
    private const val EDGED = 80

    private class Candidate(val angle: Double, val length: Int, val halfWidth: Int)

    fun detect(image: RgbaImage, cx: Int, cy: Int, ignore: List<Box> = emptyList()): AnalogHands? =
        roughly(image, cx, cy, ignore)?.let { hands -> hands.copy(second = hands.second?.let { measured(image, hands, it) }) }

    /** A thin hand with its own width, and all of its tail. Both are easily taken for more or less among what it crosses. */
    private fun measured(image: RgbaImage, hands: AnalogHands, hand: HandPose): HandPose {
        val cx = hands.centerX
        val cy = hands.centerY
        val reach = LATEST / 2..hand.length * 9 / 10
        if (reach.isEmpty()) return hand
        val line = reach.map { at(image, cx, cy, it.toDouble(), hand.angle) }.toIntArray()
        val color = argbOf(255, median(line) { it.r }, median(line) { it.g }, median(line) { it.b })
        if (line.count { colorDistance(it, color) < ALIKE } < line.size * 0.6) return hand
        val x = sin(hand.angle * PI / 180)
        val y = -cos(hand.angle * PI / 180)
        fun beside(r: Int, aside: Double) = image.sample(cx + r * x - aside * y, cy + r * y + aside * x)
        val widths = reach.flatMap { r -> listOf(-1, 1).map { way ->
            val dial = colorDistance(beside(r, way * 8.0), color)
            (1..16).map { it / 2.0 }.firstOrNull { colorDistance(beside(r, way * it), color) > dial / 2 } ?: 8.0
        } }.sorted()
        val half = ceil(widths[widths.size / 2]).toInt()
        val alone = hands.all.none { it !== hand && angleGap(it.angle, hand.angle + 180) < 14 }
        var tail = 0
        var gap = 0
        if (alone) for (r in 4..hand.length / 2) if (colorDistance(at(image, cx, cy, r.toDouble(), hand.angle + 180), color) < ALIKE) { tail = r; gap = 0 } else if (++gap > MAX_GAP) break
        // A tick of the dial that the hand points at is not its tip.
        var length = hand.length
        while (length > hand.length * 3 / 4) {
            val end = at(image, cx, cy, length.toDouble(), hand.angle)
            if (colorDistance(end, color) < ALIKE || listOf(90, 180, 270).count { colorDistance(at(image, cx, cy, length.toDouble(), hand.angle + it), end) < ALIKE } < 2) break
            length--
        }
        return hand.copy(halfWidth = min(max(hand.halfWidth, 2), max(1, half)), tail = max(hand.tail, tail), length = length)
    }

    private fun roughly(image: RgbaImage, cx: Int, cy: Int, ignore: List<Box>): AnalogHands? {
        // A digital clock across the middle leaves no place for hands.
        if (ignore.any { max(it.w, it.h) > image.width * 0.3 && cx in it.x until it.x + it.w && cy in it.y until it.y + it.h }) return null
        // Hands stand out from the dial: they are light on a dark one. The other way round, the dial inside of an outline would pass for a hand.
        val dark = (0 until STEPS step 4).flatMap { a -> (60..180 step 20).map { light(at(image, cx, cy, it.toDouble(), a * 360.0 / STEPS)) } }.sorted().let { it[it.size / 2] < 110 }
        (bars(image, cx, cy, dark) ?: bars(image, cx, cy, !dark))?.let { return it }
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

    private fun light(color: Int) = maxOf(color.r, color.g, color.b)

    /** A bar along a line from the center, solid or only an outline. [side] is how far its edges are from that line. */
    private class Bar(val step: Int, val side: Int, val from: Int, val to: Int, val color: Int) {
        val angle get() = step * 360.0 / STEPS
        val run get() = to - from
        /** The outline of a wide hand is seen from more angles than the dial between its edges, but for a shorter part. */
        val size get() = run * (1 + side / 20.0)
    }

    /**
     * Hands as bars of one colour whose two edges run alongside a line from the center. Numerals, ticks and arcs have no
     * such edges, or short ones. Only a pair that shows a possible time counts.
     */
    private fun bars(image: RgbaImage, cx: Int, cy: Int, lighter: Boolean): AnalogHands? {
        val outer = (min(image.width, image.height) / 2 * 0.97).toInt()
        val found = (0 until STEPS).toList().parallelStream().map { bar(image, cx, cy, it, outer, lighter) }.toList().filterNotNull()
        // Neighbouring angles see the same hand. The middle of those that see nearly all of it is where it points.
        val kept = mutableListOf<Bar>()
        for (best in found.sortedByDescending { it.size }) {
            if (kept.any { angleGap(it.angle, best.angle) < 10 }) continue
            val alike = found.filter { angleGap(it.angle, best.angle) < 5 && it.size >= best.size * 0.9 && abs(it.side - best.side) <= 2 }
            val middle = alike.map { (it.step - best.step + STEPS / 2).mod(STEPS) - STEPS / 2 }.average().roundToInt()
            kept += alike.minBy { abs((it.step - best.step + STEPS / 2).mod(STEPS) - STEPS / 2 - middle) }
        }
        val pairs = kept.flatMap { hour -> kept.map { hour to it } }.mapNotNull { (hour, minute) ->
            val error = angleGap(hour.angle.mod(30.0) * 12, minute.angle)
            // Two bars that look the same are hands, even when the picture doesn't set them exactly.
            val alike = hour.side >= 3 && abs(hour.side - minute.side) <= 2 && colorDistance(hour.color, minute.color) < 40
            if (hour === minute || hour.to > minute.to * 0.93 || minute.run < outer * 0.36 || error > MAX_CLOCK_ERROR * (if (alike) 0.75 else 0.5)) return@mapNotNull null
            Triple(hour, minute, hour.run + minute.run - error * 2 + (if (colorDistance(hour.color, minute.color) < 60) 40 else 0) - abs(hour.side - minute.side) * 3)
        }
        val (hour, minute) = pairs.maxByOrNull { it.third } ?: return null
        val second = kept.filter { it !== hour && it !== minute && it.side <= 3 && it.side <= minute.side && it.to > hour.to && it.run > outer * 0.4 }.maxByOrNull { it.run }
        val hub = hubOf(image, cx, cy, hour, minute)
        fun pose(bar: Bar) = HandPose(bar.angle, bar.to, bar.side + 1, INNER / 2, from = if (bar === second) 0 else hub, outline = bar.color.takeIf { isHollow(image, cx, cy, bar) })
        return AnalogHands(cx, cy, pose(hour), pose(minute), second?.let { pose(it) })
    }

    private fun bar(image: RgbaImage, cx: Int, cy: Int, step: Int, outer: Int, lighter: Boolean): Bar? {
        val x = sin(step * 2 * PI / STEPS)
        val y = -cos(step * 2 * PI / STEPS)
        /** The colour [along] the line, and [aside] of it. */
        fun at(along: Int, aside: Double): Int {
            val px = (cx + along * x - aside * y).roundToInt().coerceIn(0, image.width - 1)
            val py = (cy + along * y + aside * x).roundToInt().coerceIn(0, image.height - 1)
            return image[px, py]
        }
        val all = mutableListOf<Bar>()
        for (side in 0..WIDEST) {
            var from = -1
            var last = 0
            var color = 0
            var gap = 0
            var seen = 0
            fun end() { if (from >= 0 && last - from >= SHORTEST && seen >= (last - from) * 0.6) all += Bar(step, side, from, last, color) }
            for (r in NEAREST..outer) {
                val left = at(r, -side.toDouble())
                val right = at(r, side.toDouble())
                fun edge(own: Int, aside: Int) = colorDistance(at(r, aside.toDouble()), own) > EDGED && (light(own) > light(at(r, aside.toDouble()))) == lighter
                val alike = colorDistance(left, right) < ALIKE && (from < 0 || colorDistance(left, color) < ALIKE)
                val ink = alike && (3..5).any { edge(left, -(side + it)) } && (3..5).any { edge(right, side + it) }
                if (ink) {
                    if (from < 0) { if (r > LATEST) break; from = r; color = left }
                    if ((light(left) > light(color)) == lighter) color = left // the strongest, not that of a blurred end
                    last = r; gap = 0; seen++
                    // Text of the same colour that touches the hand hides its edge, but does not end it.
                } else if (from >= 0 && !alike && ++gap > MAX_GAP) { end(); from = -1; gap = 0; seen = 0 }
            }
            end()
        }
        // The dial that shows through an outline has edges too, just inside of the hand's own.
        val longest = all.maxOfOrNull { it.run } ?: return null
        val rim = all.filter { it.run > longest * 0.5 }.maxBy { it.side }.let { rim ->
            // Something of the same colour that touches the hand hides a part of its edge.
            val same = all.filter { it.side in rim.side - 6..rim.side && colorDistance(it.color, rim.color) < ALIKE }
            Bar(step, rim.side, same.minOf { it.from }, same.maxOf { it.to }, rim.color)
        }
        // The end is often round or pointed, so it reaches furthest in the middle.
        val tip = (rim.to..min(outer, rim.to + rim.side + 4)).lastOrNull { colorDistance(at(it, 0.0), rim.color) < ALIKE } ?: rim.to
        return Bar(step, rim.side, rim.from, tip, rim.color)
    }

    private fun isHollow(image: RgbaImage, cx: Int, cy: Int, bar: Bar): Boolean =
        bar.side >= 4 && (bar.from..bar.to).count { colorDistance(at(image, cx, cy, it.toDouble(), bar.angle), bar.color) > EDGED } > bar.run / 2

    /** How far a cap of another colour covers the hands around the center, or 0 when they reach it. */
    private fun hubOf(image: RgbaImage, cx: Int, cy: Int, hour: Bar, minute: Bar): Int {
        val cap = image[cx, cy]
        if (colorDistance(cap, hour.color) < 90 || colorDistance(cap, minute.color) < 90) return 0
        fun covered(r: Int) = (0 until 12).count { colorDistance(at(image, cx, cy, r.toDouble(), it * 30.0), cap) < 60 } >= 9
        return (2..NEAREST + 10).takeWhile(::covered).lastOrNull()?.plus(2) ?: 0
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
    /** Half the width of a hand that is one line, such as a second hand. */
    private const val THIN = 3
    private const val SAME = 60
    private val SOFT = intArrayOf(1, 4, 6, 4, 1)

    /** Lifts the real pixels out of the screenshot by comparing it with the cleaned background. */
    fun extract(source: RgbaImage, clean: RgbaImage, cx: Int, cy: Int, pose: HandPose): HandSprite {
        val rad = pose.angle * PI / 180
        val own = colorOf(source, cx, cy, pose)
        val thin = pose.halfWidth <= THIN
        return paint(pose) { side, up ->
            val x = cx + side * cos(rad) + up * sin(rad)
            val y = cy + side * sin(rad) - up * cos(rad)
            val s = source.sample(x, y)
            val c = clean.sample(x, y)
            // Near the hub the other hands cross this one; keep only this hand's own strip there.
            if (up < pose.from && (pose.from > 0 || !thin || own == null || up < -pose.tail)) return@paint 0
            // The round middle of a thin hand is wider than the rest of it.
            val strip = if (thin && own != null && hypot(side, up) <= pose.halfWidth + PAD && colorDistance(s, own) < SAME) 1.0 else if (up < HUB) (pose.halfWidth + 1.5 - kotlin.math.abs(side)).coerceIn(0.0, 1.0) else 1.0
            val alpha = ((colorDistance(s, c) - 14) / 44.0).coerceIn(0.0, 1.0) * strip
            if (alpha == 0.0) 0 else {
                // Undo the blend with the dial so edges do not keep a halo of the old background.
                fun channel(sv: Int, cv: Int) = ((sv - (1 - alpha) * cv) / alpha).roundToInt()
                argbOf((alpha * 255).roundToInt(), channel(s.r, c.r), channel(s.g, c.g), channel(s.b, c.b))
            }
        }.also { if (own != null) tidy(it, pose, own) }
    }

    /** The colour of a plain hand, or null when it has several. */
    private fun colorOf(source: RgbaImage, cx: Int, cy: Int, pose: HandPose): Int? {
        if (pose.outline != null || pose.length < HUB * 2) return null
        val rad = pose.angle * PI / 180
        val line = (HUB..pose.length * 9 / 10).map { source.sample(cx + it * sin(rad), cy - it * cos(rad)) }
        fun mid(channel: (Int) -> Int) = line.map(channel).sorted()[line.size / 2]
        val color = argbOf(255, mid { it.r }, mid { it.g }, mid { it.b })
        return color.takeIf { line.count { colorDistance(it, color) < SAME } >= line.size * 0.7 }
    }

    /** Takes away what other hands, marks and texts left on a plain hand, and fills in what they covered. */
    private fun tidy(sprite: HandSprite, pose: HandPose, own: Int) {
        val image = sprite.image
        val middle = sprite.pivotX
        fun isOwn(x: Int, y: Int) = image[x, y].let { it.a > 100 && colorDistance(it, own) < SAME }
        /** How far the hand reaches to both sides of its middle, or null where something else lies there. */
        fun run(y: Int): IntRange? {
            if (!isOwn(middle, y)) return null
            var left = middle; while (left > 0 && isOwn(left - 1, y)) left--
            var right = middle; while (right < image.width - 1 && isOwn(right + 1, y)) right++
            return left..right
        }
        fun copyRow(from: Int, to: Int) { for (x in 0 until image.width) image[x, to] = image[x, from] }
        if (pose.halfWidth <= THIN) {
            val rows = (sprite.pivotY - pose.length * 9 / 10..sprite.pivotY - HUB).mapNotNull { y -> run(y)?.let { y to it } }
            val usual = rows.groupBy { it.second }.maxByOrNull { it.value.size }?.value ?: return
            val clean = usual[usual.size / 2].first
            fun foreign(x: Int, y: Int) = image[x, y].let { it.a > 0 && colorDistance(it, own) > SAME }
            val plain = usual.size > rows.size * 0.6
            for (y in 0 until image.height) {
                val up = sprite.pivotY - y
                if (up > pose.length || up < -pose.tail) { for (x in 0 until image.width) if (foreign(x, y)) image[x, y] = 0 }
                else if (run(y) == null || plain && up in HUB..pose.length * 9 / 10 || abs(up) > HUB / 4 && (0 until image.width).any { foreign(it, y) || image[it, clean].a - image[it, y].a > 60 }) copyRow(clean, y)
                else for (x in 0 until image.width) if (foreign(x, y)) image[x, y] = image[x, clean]
            }
            return
        }
        // Towards the middle the other hands come close, and the round cap of one of them covers this hand.
        val stem = (pose.from until HUB).firstOrNull { up ->
            val runs = (up..up + 4).map { run(sprite.pivotY - it) ?: return@firstOrNull false }
            runs.all { abs(it.first - runs[0].first) <= 1 && abs(it.last - runs[0].last) <= 1 }
        } ?: return
        for (up in stem..HUB) {
            val y = sprite.pivotY - up
            val run = run(y) ?: continue
            for (x in 0 until image.width) if (x < run.first - 1 || x > run.last + 1) image[x, y] = 0
        }
        for (up in pose.from until stem) copyRow(sprite.pivotY - stem - 2, sprite.pivotY - up)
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
        val along = up.coerceIn(if (pose.from > 0) pose.from + pose.halfWidth.toDouble() else -pose.tail.toDouble(), pose.length.toDouble())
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

package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Finds progress bars that run along a part of the dial's edge, wherever they start and end, in one colour or made of
 * stripes. Bars whose colours change along the way are scales, not a level, and are left alone.
 */
internal object RimFinder {
    private const val STEPS = 720
    /** How far apart stripes can be, in half degrees to each side. */
    private const val REACH = 3
    private const val INK = 24

    fun find(image: RgbaImage, cx: Int, cy: Int, hands: AnalogHands?): List<MeterFinder.Found> {
        val outer = min(image.width, image.height) / 2 - 3
        val inner = outer * 45 / 100
        val rings = outer - inner + 1
        val colors = Array(rings) { i -> IntArray(STEPS) { a -> at(image, cx, cy, (inner + i).toDouble(), a) } }
        // Between stripes the bar is darker, so each place counts as the strongest colour close by.
        val paper = colors.map(::usual)
        val strong = Array(rings) { i ->
            IntArray(STEPS) { a -> (-REACH..REACH).map { colors[i][(a + it).mod(STEPS)] }.maxBy { colorDistance(it, paper[i]) } }
        }
        fun ink(ring: Int, a: Int) = ring in 0 until rings && colorDistance(strong[ring][a.mod(STEPS)], paper[ring]) > INK
        fun hidden(ring: Int, a: Int): Boolean = hands != null && hands.all.any { hand ->
            val away = HandDetector.angleGap(a * 360.0 / STEPS, hand.angle)
            away < 90 && (inner + ring) * sin(max(0.0, away - REACH * 360.0 / STEPS) * PI / 180) < hand.halfWidth + 4 && inner + ring < hand.length + hand.halfWidth + 6
        }

        /** The rings that the bar at [ring] covers at this angle. */
        fun across(ring: Int, a: Int): IntRange? {
            if (!ink(ring, a)) return null
            var from = ring; while (ink(from - 1, a)) from--
            var to = ring; while (ink(to + 1, a)) to++
            return (from..to).takeIf { to - from in 4..26 && from > 0 && to < rings - 1 }
        }

        val found = mutableListOf<MeterFinder.Found>()
        val taken = mutableListOf<Triple<IntRange, Int, Int>>()
        fun shared(rings: IntRange, from: Int, to: Int) = taken.any { (r, f, t) ->
            rings.first <= r.last && r.first <= rings.last && listOf(-STEPS, 0, STEPS).any { from + it <= t && f <= to + it }
        }
        for (ring in 3 until rings - 3 step 3) {
            var a = 0
            while (a < STEPS) {
                val band = across(ring, a)
                if (band == null || hidden(ring, a) || shared(band, a, a)) { a++; continue }
                val middle = (band.first + band.last) / 2
                // Text often touches one side of it.
                fun same(b: Int): Boolean = (band.first + 2..band.last - 2).all { ink(it, b) } && (!ink(band.first - 3, b) || !ink(band.last + 3, b))
                fun walk(way: Int): Int {
                    var end = a
                    var next = a + way
                    var misses = 0
                    while (abs(next - a) < STEPS) {
                        if (hidden(middle, next)) misses = 0 else if (same(next)) { end = next; misses = 0 } else if (++misses > 1) break
                        next += way
                    }
                    // The strongest colour close by reaches out beyond the end.
                    return end - way * REACH
                }
                val from = walk(-1)
                val to = walk(1)
                // Shorter ones are ticks and parts of letters. A whole ring is a border.
                if (to - from in STEPS / 15..STEPS * 9 / 10 && !shared(band, from, to)) {
                    bar(colors, paper, middle, band, from, to, inner, cx, cy, ::hidden)?.let { found += it; taken += Triple(band, from, to) }
                }
                a = max(a + 1, to + REACH * 2)
            }
        }
        return found
    }

    private fun bar(
        colors: Array<IntArray>, paper: List<Int>, middle: Int, band: IntRange, first: Int, last: Int, inner: Int, cx: Int, cy: Int, hidden: (Int, Int) -> Boolean,
    ): MeterFinder.Found? {
        fun shows(a: Int) = hidden(middle, a) || colorDistance(colors[middle][a.mod(STEPS)], paper[middle]) > INK
        val (left, right) = whole(first, last, ::shows)
        // Round ends reach on in the middle.
        val most = ((band.last - band.first) / 2.0 / (inner + middle) * STEPS / (2 * PI)).roundToInt()
        fun end(at: Int, way: Int): Int = at + way * generateSequence(at) { it + way }.takeWhile { shows(it + way) }.take(most).count()
        val from = end(left, -1)
        val to = end(right, 1)
        // Its blurred ends say nothing about its colours.
        val seen = (left + 2..right - 2).filter { !hidden(middle, it) }
        if (seen.size < max(8.0, (to - from) * 0.55)) return null
        fun color(a: Int) = middle(listOf(-1, 0, 1).map { colors[middle + it][a.mod(STEPS)] })
        fun strength(a: Int) = colorDistance(color(a), paper[middle])
        val strengths = seen.associateWith(::strength)
        // Stripes: strong and weak take turns.
        val weakest = strengths.values.sorted()[seen.size / 10]
        val strongest = strengths.values.sorted()[seen.size * 9 / 10]
        if (strongest < 60) return null
        val half = (weakest + strongest) / 2
        val swing = (strongest - weakest) / 5
        var on = strengths.getValue(seen.first()) > half
        val rises = mutableListOf<Int>()
        for (a in seen) {
            val value = strengths.getValue(a)
            if (!on && value > half + swing) { on = true; rises += a } else if (on && value < half - swing) on = false
        }
        val gaps = rises.zipWithNext { a, b -> b - a }.sorted()
        val pitch = gaps.getOrNull(gaps.size / 2) ?: 0
        val striped = rises.size >= 6 && pitch in 3..REACH * 4 && gaps.count { abs(it - pitch) <= 2 } >= gaps.size * 0.7
        if (!striped && rises.size > 2) return null

        // A bar is as strong at its sides as in the middle. A line of letters is not.
        val rows = band.first + 2..band.last - 2
        val solid = seen.filter { strengths.getValue(it) > half + swing }.map { a -> rows.count { colorDistance(colors[it][a.mod(STEPS)], color(a)) < 60 }.toDouble() / rows.count() }.sorted()
        if (solid.isEmpty() || solid[solid.size / 2] < 0.7) return null

        // One colour all along, though it may be weaker where the bar is empty.
        val lit = middle(seen.filter { strengths.getValue(it) > half }.map(::color))
        if (seen.any { a -> strengths.getValue(a) > strongest * 0.6 && turned(color(a), lit) > 0.3 }) return null

        /** How strong the bar is around each place: that of its stripes, not of the gaps between them. */
        fun level(a: Int) = if (!striped) strengths.getValue(a) else seen.filter { abs(it - a) <= pitch / 2 + 1 }.maxOf { strengths.getValue(it) }
        val levels = seen.map(::level)
        var filled = 1.0
        var backwards = false
        var unlit: Int? = null
        // The place where it is best told apart in two.
        val top = levels.sorted()[levels.size * 19 / 20]
        val full = levels.map { it > top * 0.62 }
        val changes = full.zipWithNext().withIndex().filter { (_, pair) -> pair.first != pair.second }.map { it.index }
        if (changes.isNotEmpty()) {
            // More than one change is a pattern, apart from a blurred place or two.
            val cut = (1 until full.size).maxBy { at -> (0 until at).count { full[it] == full.first() } + (at until full.size).count { full[it] != full.first() } }
            val wrong = (0 until cut).count { full[it] != full.first() } + (cut until full.size).count { full[it] == full.first() }
            if (wrong > full.size / 12) return null
            val before = (seen[cut] - from).toDouble() / (to - from)
            if (cut > 3 && cut < full.size - 3) {
                backwards = !full.first()
                filled = if (backwards) 1 - before else before
                val empty = if (backwards) seen.take(cut) else seen.drop(cut)
                unlit = middle((if (empty.size > 8) empty.drop(3).dropLast(3) else empty).map(::color))
            }
        }
        // Full, it does not show how it looks when it is empty. Between its stripes it does.
        val spare = unlit ?: if (striped) middle(seen.filter { strengths.getValue(it) < half }.map(::color)) else mix(paper[middle], lit, 0.3)
        val width = band.last - band.first
        val radius = inner + (band.first + band.last) / 2
        // The ends are round, so the line through the middle is shorter by half its width on each side.
        val cap = width / 2.0 / radius * 180 / PI
        val start = (from * 360.0 / STEPS + cap).roundToInt()
        val end = (to * 360.0 / STEPS - cap).roundToInt()
        val sweep = end - start
        if (sweep < 20) return null
        val stripes = if (striped) ((to - from).toDouble() / pitch).roundToInt() else 0
        val shape = if (backwards) MeterShape.Arc(cx, cy, radius, end.mod(360), -sweep, width, stripes, round = true) else MeterShape.Arc(cx, cy, radius, start.mod(360), sweep, width, stripes, round = true)
        return MeterFinder.Found(shape, lit, spare, filled)
    }

    /** Without an icon right before or behind the bar: the gap to it is wider than those between stripes. */
    private fun whole(from: Int, to: Int, ink: (Int) -> Boolean): Pair<Int, Int> {
        val gaps = mutableListOf<IntRange>()
        for (a in from..to) if (!ink(a)) { if (gaps.lastOrNull()?.last == a - 1) gaps[gaps.size - 1] = gaps.last().first..a else gaps += a..a }
        val usual = if (gaps.size < 6) 0 else gaps.map { it.last - it.first + 1 }.sorted()[gaps.size / 2]
        val ends = listOf(from - 1..from - 1) + gaps.filter { it.last - it.first + 1 > usual + 1 } + listOf(to + 1..to + 1)
        return ends.zipWithNext { a, b -> a.last + 1 to b.first - 1 }.maxBy { it.second - it.first }
    }

    /** How different two colours are apart from their brightness, 0..1. */
    private fun turned(p: Int, q: Int): Double {
        fun parts(c: Int) = max(1, max(c.r, max(c.g, c.b))).toDouble().let { doubleArrayOf(c.r / it, c.g / it, c.b / it) }
        val a = parts(p)
        val b = parts(q)
        return a.indices.maxOf { abs(a[it] - b[it]) }
    }

    private fun mix(p: Int, q: Int, t: Double) =
        argbOf(255, (p.r + (q.r - p.r) * t).roundToInt(), (p.g + (q.g - p.g) * t).roundToInt(), (p.b + (q.b - p.b) * t).roundToInt())

    private fun at(image: RgbaImage, cx: Int, cy: Int, r: Double, step: Int): Int {
        val rad = step * 2 * PI / STEPS
        return image[(cx + r * sin(rad)).roundToInt().coerceIn(0, image.width - 1), (cy - r * cos(rad)).roundToInt().coerceIn(0, image.height - 1)]
    }

    /** The colour that most of a ring has. Bars can cover half of it, so the one in the middle would not do. */
    private fun usual(ring: IntArray): Int =
        middle(ring.groupBy { Triple(it.r / 24, it.g / 24, it.b / 24) }.values.maxBy { it.size })

    private fun middle(colors: List<Int>): Int {
        fun mid(channel: (Int) -> Int) = colors.map(channel).sorted()[colors.size / 2]
        return argbOf(255, mid { it.r }, mid { it.g }, mid { it.b })
    }
}

package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The circle that a text runs along. Its characters stand with their tops away from the center, or with [inward] towards it,
 * as in the lower half of a dial. The box of such a text has the size it would have on a straight line, around the text's middle.
 */
data class TextCurve(val centerX: Int, val centerY: Int, val inward: Boolean) {
    fun radius(box: Box): Double = max(1.0, hypot((box.centerX - centerX).toDouble(), (box.centerY - centerY).toDouble()))

    /** Where the middle of the text is, clockwise from the top, in radians. */
    fun angle(box: Box): Double = atan2((box.centerX - centerX).toDouble(), (centerY - box.centerY).toDouble())

    /** How far the middle of the text is turned from upright, in degrees from -180 to 180. */
    fun turn(box: Box): Double = ((angle(box) + if (inward) PI else 0.0) * 180 / PI + 180).mod(360.0) - 180
}

/** Text that runs along a circle: finding it in a picture, straightening it to be read, and drawing it. */
object CurvedText {
    /** What the watch can show along a circle: numbers that a script can ask for. */
    val KINDS = setOf(
        ComplicationKind.BATTERY, ComplicationKind.STEPS, ComplicationKind.HEART_RATE, ComplicationKind.CALORIES,
        ComplicationKind.TEMPERATURE, ComplicationKind.DISTANCE, ComplicationKind.MILES, ComplicationKind.DAY,
    )

    // ---------------------------------------------------------------- straightening

    /** Where a point lies that is [along] pixels behind the middle of the text and [up] pixels above it. */
    private inline fun <T> at(curve: TextCurve, radius: Double, angle: Double, along: Double, up: Double, use: (Double, Double) -> T): T {
        val turn = if (curve.inward) angle - along / radius else angle + along / radius
        val r = if (curve.inward) radius - up else radius + up
        return use(curve.centerX + r * sin(turn), curve.centerY - r * cos(turn))
    }

    /** The text in [box] on a straight line, with [margin] pixels around it. */
    fun straight(image: RgbaImage, box: Box, curve: TextCurve, margin: Int = MARGIN): RgbaImage =
        straight(image, curve, curve.radius(box), curve.angle(box), box.w + margin * 2, box.h + margin * 2)

    private fun straight(image: RgbaImage, curve: TextCurve, radius: Double, angle: Double, w: Int, h: Int): RgbaImage {
        val out = RgbaImage(w, h)
        for (y in 0 until h) for (x in 0 until w) {
            val color = at(curve, radius, angle, x - (w - 1) / 2.0, (h - 1) / 2.0 - y) { px, py -> image.sample(px, py) }
            out[x, y] = argbOf(255, color.r * color.a / 255, color.g * color.a / 255, color.b * color.a / 255)
        }
        return out
    }

    /** The picture and the place in it to look at for a text, on a straight line. */
    fun upright(image: RgbaImage, element: TextElement): Pair<RgbaImage, Box> {
        if (element.turned != 0) {
            val box = element.box
            val part = RgbaImage(box.w + MARGIN * 2, box.h + MARGIN * 2)
            for (y in 0 until part.height) for (x in 0 until part.width) part[x, y] = image[(box.x - MARGIN + x).coerceIn(0, image.width - 1), (box.y - MARGIN + y).coerceIn(0, image.height - 1)]
            return part.turned(-element.turned / 90) to Box(MARGIN, MARGIN, box.h, box.w)
        }
        val curve = element.curve ?: return image to element.box
        return straight(image, element.box, curve) to Box(MARGIN, MARGIN, element.box.w, element.box.h)
    }

    /** [image] with the curved ones of [texts] straightened below it, and the texts in their places there. */
    fun unrolled(image: RgbaImage, texts: List<TextElement>): Pair<RgbaImage, List<TextElement>> {
        if (texts.none { it.curve != null || it.turned != 0 }) return image to texts
        val strips = texts.map { if (it.curve == null && it.turned == 0) null else upright(image, it) }
        val out = RgbaImage(max(image.width, strips.maxOf { it?.first?.width ?: 0 }), image.height + strips.sumOf { it?.first?.height ?: 0 })
        out.argb.fill(RgbaImage.BLACK)
        out.draw(image, 0, 0)
        var y = image.height
        return out to texts.mapIndexed { i, text ->
            val (strip, box) = strips[i] ?: return@mapIndexed text
            out.draw(strip, 0, y)
            text.copy(turned = 0, box = box.copy(y = box.y + y)).also { y += strip.height }
        }
    }

    /** The picture turned so that text at [turned] degrees stands upright. */
    fun sideways(image: RgbaImage, turned: Int): RgbaImage = image.turned(-turned / 90)

    /** Where a box on that picture lies in [image]. */
    fun fromSideways(box: Box, turned: Int, image: RgbaImage): Box =
        if (turned == 90) Box(image.width - box.y - box.h, box.x, box.h, box.w) else Box(box.y, image.height - box.x - box.w, box.h, box.w)

    // ---------------------------------------------------------------- finding

    internal class Row(val radius: Double, /** Of its left end. */ val start: Double, val curve: TextCurve)

    /** Rings around the center on straight lines below each other, so that curved text on them can be read. */
    class Sheet internal constructor(val image: RgbaImage, private val rows: List<Row>) {
        /** The box of something on this sheet as it lies on the dial, or null when the end of its row cuts it off. */
        internal fun place(box: Box): Pair<Box, TextCurve>? {
            val row = rows.getOrNull(box.centerY / ROW) ?: return null
            val top = box.centerY / ROW * ROW
            if (box.y < top + 2 || box.y + box.h > top + ROW - 2 || box.x < 3 || box.x + box.w > image.width - 3) return null
            val up = ROW / 2.0 - (box.y + box.h / 2.0 - top)
            val radius = if (row.curve.inward) row.radius - up else row.radius + up
            val along = (box.x + box.w / 2.0) / row.radius
            val angle = if (row.curve.inward) row.start - along else row.start + along
            val x = row.curve.centerX + radius * sin(angle)
            val y = row.curve.centerY - radius * cos(angle)
            val w = (box.w * radius / row.radius).roundToInt()
            return Box(x.roundToInt() - w / 2, y.roundToInt() - box.h / 2, w, box.h) to row.curve
        }

        /** How far a place is from the middle of its row, where nothing is distorted. */
        internal fun off(box: Box) = abs(box.centerY % ROW - ROW / 2)
    }

    fun sheets(image: RgbaImage, cx: Int, cy: Int): List<Sheet> {
        val width = image.width
        val outer = min(width, image.height) / 2 - 12
        val rows = listOf(false, true).flatMap { inward ->
            val curve = TextCurve(cx, cy, inward)
            (NEAREST..outer step ROW / 2).flatMap { radius ->
                // Rows overlap, so that every text is whole on one of them.
                val around = 2 * PI * radius
                val step = width - OVERLAP
                val count = max(1, ceil((around + OVERLAP - width) / step).toInt() + 1)
                // Text that is nearly upright is read where it is, so the seam goes there.
                (0 until count).map { i -> Row(radius.toDouble(), (if (inward) PI else 0.0) + (if (inward) -1 else 1) * i * step / radius.toDouble(), curve) }
            }
        }
        val strips = rows.map { row ->
            val length = min(width.toDouble(), 2 * PI * row.radius + OVERLAP).toInt()
            val middle = (length - 1) / 2.0 / row.radius
            row to straight(image, row.curve, row.radius, if (row.curve.inward) row.start - middle else row.start + middle, length, ROW)
        }.filter { (_, strip) -> strip.argb.maxOf { max(it.r, max(it.g, it.b)) } - strip.argb.minOf { max(it.r, max(it.g, it.b)) } > 50 }
        return strips.chunked(width / ROW).map { part ->
            val sheet = RgbaImage(width, width).also { it.argb.fill(RgbaImage.BLACK) }
            part.forEachIndexed { i, (_, strip) -> sheet.draw(strip, 0, i * ROW) }
            Sheet(sheet, part.map { it.first })
        }
    }

    /** Every number on the sheets by itself. Among ticks, bars and hands text recognition skips most of them. */
    class CloseUps internal constructor(val image: RgbaImage, private val parts: List<Part>) {
        /** [from] on a sheet is shown at [y]. */
        internal class Part(val sheet: Int, val from: Box, val y: Int)

        /** What was read on [sheet], given all that was read on this picture. */
        fun on(sheet: Int, read: List<TextHit>): List<TextHit> = read.mapNotNull { hit ->
            val part = parts.firstOrNull { it.sheet == sheet && hit.box.centerY in it.y until it.y + it.from.h } ?: return@mapNotNull null
            fun back(box: Box) = box.copy(x = box.x - GAP + part.from.x, y = box.y - part.y + part.from.y)
            hit.copy(box = back(hit.box), words = hit.words.map { it.copy(box = back(it.box)) })
        }
    }

    /** [shapes] are the numbers that [ShapeReader] sees on each sheet. */
    fun closeUps(sheets: List<Sheet>, shapes: List<List<TextHit>>): CloseUps? {
        class Seen(val sheet: Int, val box: Box, val at: Box, val inward: Boolean)
        val seen = shapes.flatMapIndexed { i, hits ->
            hits.filter { it.text.count(Char::isDigit) > 1 }.mapNotNull { hit -> sheets[i].place(hit.box)?.let { (at, curve) -> Seen(i, hit.box, at, curve.inward) } }
        }.sortedBy { sheets[it.sheet].off(it.box) }
        // Rows overlap, so most are seen twice.
        val once = seen.fold(emptyList<Seen>()) { kept, one -> if (kept.any { it.inward == one.inward && hypot((it.at.centerX - one.at.centerX).toDouble(), (it.at.centerY - one.at.centerY).toDouble()) < one.at.h }) kept else kept + one }.take(MOST)
        if (once.isEmpty()) return null
        var y = GAP
        val parts = once.map { one ->
            val from = one.box
            val sheet = sheets[one.sheet].image
            val row = from.centerY / ROW * ROW
            val left = max(0, from.x - from.h * 2)
            val top = max(row, from.y - from.h * 2 / 3)
            // Behind the number there is room for its unit.
            CloseUps.Part(one.sheet, Box(left, top, min(sheet.width, from.x + from.w + from.h * 6) - left, min(row + ROW, from.y + from.h * 5 / 3) - top), y).also { y += it.from.h + GAP }
        }
        val image = RgbaImage(max(sheets[0].image.width, parts.maxOf { it.from.w } + 2 * GAP), max(sheets[0].image.height, y)).also { it.argb.fill(RgbaImage.BLACK) }
        parts.forEach { part -> for (dy in 0 until part.from.h) for (dx in 0 until part.from.w) image[GAP + dx, part.y + dy] = sheets[part.sheet].image[part.from.x + dx, part.from.y + dy] }
        return CloseUps(image, parts)
    }

    /**
     * What text recognition [read] on a [sheet], with the exact places from [shapes]. Those count by themselves only when a comma
     * or a percent sign gives the number away.
     */
    fun joined(sheet: Sheet, read: List<TextHit>, shapes: List<TextHit>): List<TextHit> = ShapeReader.join(read, shapes).mapNotNull { hit ->
        if (!hit.byShape) return@mapNotNull hit
        if (GROUPED.matches(hit.text)) return@mapNotNull hit.copy(text = hit.text.replace('.', ','))
        val percent = if (hit.text.toIntOrNull() in 1..100) percentBehind(sheet.image, hit.box) else null
        if (percent != null) hit.copy(text = hit.text + "%", box = hit.box.copy(w = percent.x + percent.w - hit.box.x)) else hit.takeIf { it.alsoRead }
    }

    /** The percent sign behind a number: as high as the digits, with one opening at the top left and one at the bottom right. */
    internal fun percentBehind(image: RgbaImage, number: Box): Box? {
        val h = number.h
        val paper = ColorPicker.background(image, number)
        val ink = colorDistance(ColorPicker.textColor(image, number), paper)
        val left = number.x + number.w
        val top = max(0, number.y - 2)
        val w = min(image.width - left, h * 2)
        val rows = min(image.height - top, h + 4)
        if (w < h || ink < 40) return null
        fun away(x: Int, y: Int) = colorDistance(image[left + x, top + y], paper)
        val inked = (0 until w).map { x -> (0 until rows).any { away(x, it) > ink / 2 } }
        val first = inked.indexOf(true)
        if (first < 0 || first > h * 2 / 5) return null
        // Its parts can stand apart by a pixel or two.
        val gap = max(2, h / 6)
        val end = (first until w).firstOrNull { x -> (x..x + gap).all { it >= w || !inked[it] } } ?: return null
        val sign = end - first
        if (sign !in h * 3 / 5..h * 8 / 5) return null
        for (level in listOf(0.35, 0.5, 0.65)) {
            // One more column and row all around lets the outside run together.
            val holes = ClockFinder.shapes(sign + 2, rows + 2, 0) { i ->
                val x = i % (sign + 2) - 1
                val y = i / (sign + 2) - 1
                x !in 0 until sign || y !in 0 until rows || away(first + x, y) < ink * level
            }.filter { it.left > 0 && it.top > 0 && it.right <= sign && it.bottom <= rows }
            val upper = holes.any { it.cx < sign * 0.45 && it.cy < rows * 0.5 }
            val lower = holes.any { it.cx > sign * 0.55 && it.cy > rows * 0.5 }
            if (upper && lower && holes.size == 2) return Box(left + first, number.y, sign, h)
        }
        return null
    }

    /** Values that run along a circle, given what was read on each of the [sheets]. */
    fun find(image: RgbaImage, sheets: List<Pair<Sheet, List<TextHit>>>, /** The look of a new text. */ like: TextElement): List<TextElement> {
        class Seen(val guess: TextClassifier.Guess, val box: Box, val curve: TextCurve, val off: Int)
        val seen = sheets.flatMap { (sheet, hits) ->
            TextClassifier.numbers(hits) { IconFinder.beside(sheet.image, it) }.mapNotNull { guess ->
                val (box, curve) = sheet.place(guess.box) ?: return@mapNotNull null
                if (guess.kind !in KINDS || abs(curve.turn(box)) < UPRIGHT) null else Seen(guess, box, curve, sheet.off(guess.box))
            }
        }
        return seen.groupBy { it.guess.kind }.values.mapNotNull { all ->
            val best = all.maxWith(compareBy({ it.guess.confidence }, { it.guess.text.length }, { -it.off }))
            val rough = straight(image, best.box, best.curve)
            val near = Box(MARGIN, MARGIN, best.box.w, best.box.h)
            val exact = TextBoxSnapper.snap(rough, near)
            // The box is centered on the text, so what it moved by is a turn and a distance from the center.
            val along = exact.x + exact.w / 2.0 - rough.width / 2.0
            val up = rough.height / 2.0 - exact.y - exact.h / 2.0
            val box = at(best.curve, best.curve.radius(best.box), best.curve.angle(best.box), along, up) { x, y -> Box(x.roundToInt() - exact.w / 2, y.roundToInt() - exact.h / 2, exact.w, exact.h) }
            if (exact.h !in 7..60) return@mapNotNull null
            best.guess.fill(like.copy(id = best.guess.kind!!.name.lowercase(), kind = best.guess.kind, box = box, curve = best.curve, read = best.guess.text, confidence = best.guess.confidence,
                color = ColorPicker.textColor(rough, exact), shades = emptyList()))
        }.sortedByDescending { it.confidence }.fold(emptyList()) { kept, one ->
            // Upside down, 89 passes for 68.
            if (kept.any { hypot((it.box.centerX - one.box.centerX).toDouble(), (it.box.centerY - one.box.centerY).toDouble()) < one.box.h }) kept else kept + one
        }
    }

    /** All texts of a face. What was found along a circle counts more than an upright reading of the same place. */
    fun join(straight: List<TextElement>, curved: List<TextElement>, /** Progress bars around the dial. */ arcs: List<MeterFinder.Found>): List<TextElement> {
        fun near(a: Box, b: Box) = abs(a.centerX - b.centerX) < (a.w + b.w) / 2 && abs(a.centerY - b.centerY) < (a.h + b.w) / 2
        fun hasArc(text: TextElement) = arcs.any { colorDistance(it.lit, text.color) < 70 }
        val kept = curved.filter { text -> straight.none { it.kind == text.kind && it.confidence > text.confidence && !near(it.box, text.box) && !hasArc(text) } }
        return straight.filter { text -> kept.none { it.kind == text.kind || text.kind != null && near(it.box, text.box) } } + kept
    }

    // ---------------------------------------------------------------- drawing

    /** The characters of [value] as the script writes them: a point is any mark inside of the number, u what stands behind it. */
    private fun signs(element: TextElement, set: GlyphSet, value: String): List<RgbaImage> {
        val grouped = if (element.grouped) value.filter { it.isDigit() }.reversed().chunked(3).joinToString(".").reversed() else value
        return grouped.mapNotNull { c -> if (c.isDigit()) set.digits[c - '0'] else if (c == '.') set.colon else if (c == '-') set.minus else null } + listOfNotNull(set.unit)
    }

    /** The text in its place on a picture as large as the screen, cut to what it covers. */
    fun draw(element: TextElement, set: GlyphSet, value: String): Motion? {
        val curve = element.curve ?: return null
        val signs = signs(element, set, value).ifEmpty { return null }
        val radius = curve.radius(element.box)
        val middle = curve.angle(element.box)
        var along = (element.startOf(signs.sumOf { it.width }) - element.box.centerX).toDouble()
        val placed = signs.map { sign -> (sign to along + sign.width / 2.0).also { along += sign.width } }.map { (sign, at) ->
            val angle = if (curve.inward) middle - at / radius else middle + at / radius
            Triple(sign, angle, if (curve.inward) angle + PI else angle)
        }
        fun x(angle: Double) = curve.centerX + radius * sin(angle)
        fun y(angle: Double) = curve.centerY - radius * cos(angle)
        fun reach(sign: RgbaImage) = hypot(sign.width.toDouble(), sign.height.toDouble()) / 2 + 1
        val left = floor(placed.minOf { (sign, a) -> x(a) - reach(sign) }).toInt()
        val top = floor(placed.minOf { (sign, a) -> y(a) - reach(sign) }).toInt()
        val out = RgbaImage(ceil(placed.maxOf { (sign, a) -> x(a) + reach(sign) }).toInt() - left + 1, ceil(placed.maxOf { (sign, a) -> y(a) + reach(sign) }).toInt() - top + 1)
        for ((sign, angle, turn) in placed) {
            val r = ceil(reach(sign)).toInt()
            for (py in (y(angle) - r).toInt()..(y(angle) + r).toInt()) for (px in (x(angle) - r).toInt()..(x(angle) + r).toInt()) {
                if (!out.contains(px - left, py - top)) continue
                val dx = px - x(angle)
                val dy = py - y(angle)
                out.blend(px - left, py - top, sign.sample(dx * cos(turn) + dy * sin(turn) + (sign.width - 1) / 2.0, -dx * sin(turn) + dy * cos(turn) + (sign.height - 1) / 2.0))
            }
        }
        return Motion(listOf(out), left, top, 0)
    }

    private const val MARGIN = 10
    /** Between the parts of [CloseUps], and how many of them there can be. */
    private const val GAP = 12
    private const val MOST = 24
    private val GROUPED = Regex("\\d{1,2}[.,]\\d{3}")
    private const val ROW = 58
    private const val OVERLAP = 100
    /** Closer to the center no line of text fits. */
    private const val NEAREST = 58
    /** Turned by less, in degrees, text is read as it is. */
    private const val UPRIGHT = 9.0
}

/** Marks the place of a text, also when it runs along a circle. */
fun Mask.addPlace(text: TextElement, grow: Int) {
    val curve = text.curve ?: return addBox(text.box, grow)
    val radius = curve.radius(text.box)
    val middle = curve.angle(text.box)
    for (y in 0 until height) for (x in 0 until width) {
        val dx = (x - curve.centerX).toDouble()
        val dy = (y - curve.centerY).toDouble()
        if (abs(hypot(dx, dy) - radius) > text.box.h / 2.0 + grow) continue
        val along = ((atan2(dx, -dy) - middle + PI).mod(2 * PI) - PI) * radius
        if (abs(along) <= text.box.w / 2.0 + grow) bits[y * width + x] = true
    }
}

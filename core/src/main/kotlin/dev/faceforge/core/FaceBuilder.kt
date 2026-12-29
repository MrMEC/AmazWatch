package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The screenshot-to-assets step: clean the background, then make hands and glyphs. */
class FaceBuilder(private val spec: DeviceSpec, private val glyphs: GlyphRenderer) {

    fun build(screenshot: RgbaImage, layout: WatchfaceLayout, liftHandsFromPhoto: Boolean, handColor: Int, withImages: Boolean = true): FaceAssets {
        val fromPhoto = layout.backdrop?.isSource != true
        val lift = liftHandsFromPhoto && fromPhoto // one lifted from a GIF would still move in its other pictures
        require(screenshot.width == spec.screenSize && screenshot.height == spec.screenSize) {
            "Crop the screenshot to ${spec.screenSize} x ${spec.screenSize} first"
        }
        val source = screenshot.circularMasked()

        // 1. Remove hands along the dial's own rings, then text with a smooth fill.
        var clean = source.copy()
        val hands = layout.hands
        // The hands as they are in the screenshot. A picture takes the place of one, or was added where there was none.
        fun seen(pose: HandPose?) = if (pose?.picture == null) pose else pose.picture.replaces
        val shown = hands?.let { h -> AnalogHands(h.centerX, h.centerY, seen(h.hour), seen(h.minute), seen(h.second)) }
        if (fromPhoto && shown != null && shown.all.isNotEmpty()) {
            val mask = Mask(spec.screenSize, spec.screenSize)
            val bars = shown.all.filter { it.cut == null }
            if (bars.isNotEmpty()) {
                bars.forEach { mask.addHand(source, shown.centerX, shown.centerY, it, grow = 4) }
                if (bars.none { it.from > 0 }) mask.addDisc(shown.centerX, shown.centerY, bars.maxOf { it.halfWidth } + 8)
                clean = Inpainter.fillAlongRings(clean, mask, shown.centerX, shown.centerY)
            }
            val cuts = Mask(spec.screenSize, spec.screenSize)
            shown.all.mapNotNull { it.cut }.forEach { cut -> cut.pixels.bits.forEachIndexed { i, on -> if (on) cuts.bits[i] = true } }
            if (bars.size < shown.all.size) clean = FigureHandFinder.erase(clean, cuts, shown.centerX, shown.centerY)
        }
        if (fromPhoto && layout.texts.isNotEmpty()) {
            val mask = Mask(spec.screenSize, spec.screenSize)
            layout.wiped.forEach { text ->
                val own = Mask(spec.screenSize, spec.screenSize).apply { addText(source, text) }
                if (!wipedEvenly(clean, own, text)) for (i in own.bits.indices) if (own.bits[i]) mask.bits[i] = true
            }
            // Keeps the colour of a bar from running into the place of the text above it. Its blocks are drawn again below.
            layout.meters.forEach { if (it.shape !is MeterShape.Arc) mask.addBox(it.shape.bounds, grow = 2) }
            clean = Inpainter.fillSmooth(clean, mask, Leftovers.beside(clean, mask))
        }

        // A bar that comes and goes takes its empty part along, so that stays off the background.
        val painted = layout.meters.associate { it.id to MeterPainter.paint(source, if (layout.ownerOf(it.id) == null || it.shape is MeterShape.Arc) clean else clean.copy(), it) }

        // 2. Hand sprites. Text and bars right beside a hand must not be lifted along with it.
        val liftable = source.copy()
        if (lift && hands != null && (layout.texts.isNotEmpty() || layout.meters.isNotEmpty())) {
            val text = Mask(spec.screenSize, spec.screenSize)
            layout.texts.forEach { text.addPlace(it, grow = 4) }
            val hand = Mask(spec.screenSize, spec.screenSize)
            hands.all.forEach { hand.addHand(hands.centerX, hands.centerY, it, grow = 1) }
            for (i in liftable.argb.indices) if (text.bits[i] && !hand.bits[i]) liftable.argb[i] = clean.argb[i]
            // Under the hand itself, drop pixels that look like the text rather than like the hand.
            for (pose in hands.all.filter { it.cut == null && it.picture == null }) {
                val own = pose.outline ?: handColor(source, hands, pose, text) ?: continue
                val strip = Mask(spec.screenSize, spec.screenSize).apply { addHand(hands.centerX, hands.centerY, pose, grow = 1) }
                fun drop(color: Int, there: (Int) -> Boolean) {
                    if (colorDistance(own, color) < 80) return
                    for (i in liftable.argb.indices) {
                        if (!strip.bits[i] || !there(i)) continue
                        val pixel = source.argb[i]
                        if (colorDistance(pixel, color) < colorDistance(pixel, own)) liftable.argb[i] = clean.argb[i]
                    }
                }
                for (element in layout.texts) {
                    val area = Mask(spec.screenSize, spec.screenSize).apply { addPlace(element, grow = 4) }
                    drop(element.color) { area.bits[it] }
                }
                for (meter in layout.meters) {
                    val shape = meter.shape as? MeterShape.Arc ?: continue
                    // Its empty part is often as dark as the dial, which has to stay for the hand to stand out from.
                    drop(meter.lit) { shape.holds((it % spec.screenSize).toDouble(), (it / spec.screenSize).toDouble(), 3.0) }
                }
            }
        }
        val sprites = hands?.let { h ->
            fun sprite(pose: HandPose?): HandSprite? = pose?.let {
                if (it.picture != null) it.picture.sprite(it.length)
                else if (lift && it.cut != null) HandSpriteMaker.cutOut(source, h.centerX, h.centerY, it, it.cut)
                else if (lift) HandSpriteMaker.extract(liftable, clean, h.centerX, h.centerY, it)
                else HandSpriteMaker.draw(it, handColor)
            }
            HandSprites(sprite(h.hour), sprite(h.minute), sprite(h.second))
        }
        val (background, motion) = background(clean, layout)
        val images = if (withImages) layout.images.mapNotNull { layer -> Motion.of(layer, spec.screenSize)?.let { layer.id to it } }.toMap() else emptyMap()
        val (head, onImage) = head(background, motion, layout, lift)
        val drawn = layout.texts.associate { it.id to glyphSet(it) }
        return FaceAssets(background, layout.texts.associate { it.id to likePicture(drawn.getValue(it.id), it, source, roomFor(it, layout, drawn)) }, sprites, painted, motion, images, head, headInBackground = !onImage)
    }

    /** The head of the figure that the hour hand is an arm of, and whether it is on an image under the hands. Otherwise it is in the background. */
    private fun head(background: RgbaImage, motion: Motion?, layout: WatchfaceLayout, lift: Boolean): Pair<Motion?, Boolean> {
        val none = null to false
        val hands = layout.hands ?: return none
        val order = layout.layers
        val hour = hands.hour ?: return none
        if (!layout.hourBehindHead || !hour.isArm || (hour.picture == null && !lift)) return none
        for (layer in layout.images.filter { it.shape == null && order.indexOf(it.id) < order.indexOf(WatchfaceLayout.HOUR) }.sortedByDescending { order.indexOf(it.id) }) {
            val known = layerHeads.firstOrNull { it.layer == layer && it.cx == hands.centerX && it.cy == hands.centerY }
                ?: LayerHead(layer, hands.centerX, hands.centerY, headOf(layer, hands.centerX, hands.centerY)).also { layerHeads = layerHeads.takeLast(3) + it }
            if (known.motion != null) return known.motion to true
        }
        if (motion != null) return none // in a moving background nothing stays in its place
        val known = backgroundHead?.takeIf { it.cx == hands.centerX && it.cy == hands.centerY && it.background.argb.contentEquals(background.argb) }
            ?: BackgroundHead(background, hands.centerX, hands.centerY, HeadFinder.find(background, hands.centerX, hands.centerY)?.let { headOf(listOf(background), listOf(it), 0) }).also { backgroundHead = it }
        return known.motion to false
    }

    private fun headOf(layer: ImageLayer, cx: Int, cy: Int): Motion? {
        val placed = Motion.of(layer, spec.screenSize) ?: return null
        val screens = inParallel(placed.frames.size) { i -> RgbaImage(spec.screenSize, spec.screenSize).also { screen ->
            val frame = placed.frames[i]
            for (y in 0 until frame.height) frame.argb.copyInto(screen.argb, (placed.y + y) * screen.width + placed.x, y * frame.width, (y + 1) * frame.width)
        } }
        val first = HeadFinder.find(screens.first(), cx, cy) ?: return null
        val same = screens.all { s -> first.bits.indices.none { first.bits[it] && s.argb[it] != screens.first().argb[it] } }
        if (same) return headOf(screens.take(1), listOf(first), 0)
        // A head that moves is looked for in every picture. Where it cannot be told, the first one's place has to do.
        return headOf(screens, inParallel(screens.size) { HeadFinder.find(screens[it], cx, cy) ?: first }, placed.fps)
    }

    private fun headOf(screens: List<RgbaImage>, heads: List<Mask>, fps: Int): Motion {
        val w = spec.screenSize
        val shown = (0 until w * w).filter { i -> heads.any { it.bits[i] } }
        val left = shown.minOf { it % w }; val top = shown.minOf { it / w }
        val width = shown.maxOf { it % w } - left + 1; val height = shown.maxOf { it / w } - top + 1
        return Motion(screens.mapIndexed { n, screen ->
            RgbaImage(w, w).also { out -> for (i in shown) if (heads[n].bits[i]) out.argb[i] = screen.argb[i] }.part(left, top, width, height)
        }, left, top, fps)
    }

    private companion object {
        /** How far around a text its panel is looked at, and how much its colour may vary there. */
        const val PANEL = 24
        const val SHADING = 24
    }

    private class LayerHead(val layer: ImageLayer, val cx: Int, val cy: Int, val motion: Motion?)
    private class BackgroundHead(val background: RgbaImage, val cx: Int, val cy: Int, val motion: Motion?)
    @Volatile private var layerHeads = emptyList<LayerHead>()
    @Volatile private var backgroundHead: BackgroundHead? = null

    /** The background without the parts that the watch draws itself, first at rest and then in motion. */
    private fun background(clean: RgbaImage, layout: WatchfaceLayout): Pair<RgbaImage, Motion?> {
        val backdrop = layout.backdrop ?: return clean.circularMasked() to null
        val found = if (backdrop.isSource) layout.wiped.filter { it.read.isNotEmpty() } else emptyList()
        last?.let { if (it.backdrop === backdrop && it.erased == found.map(::placeOf)) return it.background to it.motion }
        val mask = Mask(spec.screenSize, spec.screenSize)
        found.forEach { mask.addText(backdrop.frames.first(), it) }
        val pictures = inParallel(backdrop.frames.size) { i ->
            backdrop.frames[i].circularMasked().let { if (found.isEmpty()) it else Inpainter.fillSmooth(it, mask).circularMasked() }
        }
        val motion = Motion.of(pictures, backdrop.fps)
        // With the same rounding of colours as the animation, or places that the animation uncovers would stand out.
        val still = pictures.first().let { if (motion == null) it else RgbaImage(it.width, it.height, IntArray(it.argb.size) { i -> Motion.onScreen(it.argb[i]) }) }
        return Cleaned(backdrop, found.map(::placeOf), still, motion).also { last = it }.let { it.background to it.motion }
    }

    private class Cleaned(val backdrop: Backdrop, val erased: List<Any?>, val background: RgbaImage, val motion: Motion?)
    /** The editor builds after every change, which seldom touches the background. */
    @Volatile private var last: Cleaned? = null

    private fun placeOf(text: TextElement) = listOf(text.box, text.found, text.kind, text.curve)

    private fun Mask.addText(source: RgbaImage, text: TextElement): Unit = if (text.curve != null || text.foundCurve != null) {
        // Bars often run right beside it.
        addPlace(text, grow = 2)
        text.found?.let { addPlace(text.copy(box = it, curve = text.foundCurve), grow = 2) } ?: Unit
    } else listOfNotNull(text.box, text.found).distinct().forEach { box ->
        val grow = if (text.kind == ComplicationKind.DATE) box.h * 3 / 10 + 1 else (box.h * 3 / 10).coerceIn(4, 6) // commas hang below the digits
        val kept = Leftovers.beside(source, box, grow)
        val before = bits.copyOf()
        addBox(box, grow)
        for (i in bits.indices) if (kept[i]) bits[i] = before[i]
        Leftovers.around(source, box, text.kind).forEachIndexed { i, on -> if (on) bits[i] = true }
    }

    /**
     * Text on a panel is wiped with the colour of just that panel. It is often hardly higher than its text, and
     * what lies beside it must not shine in.
     */
    private fun wipedEvenly(image: RgbaImage, mask: Mask, text: TextElement): Boolean {
        val place = text.found ?: text.box
        if (place != text.box || text.curve != null || text.foundCurve != null || text.shades.isNotEmpty()) return false
        val paper = ColorPicker.background(image, place)
        val ink = text.color
        val far = colorDistance(ink, paper)
        if (far < 60) return false
        /** Either colour or a blend of both, as along the edge of a letter. */
        fun plain(color: Int): Boolean {
            val share = (colorDistance(color, paper).toDouble() / far).coerceIn(0.0, 1.0)
            fun off(channel: (Int) -> Int) = kotlin.math.abs(channel(color) - channel(paper) - (channel(ink) - channel(paper)) * share)
            return max(off { it.r }, max(off { it.g }, off { it.b })) <= 40
        }
        val inside = (max(0, place.y) until min(image.height, place.y + place.h)).flatMap { y -> (max(0, place.x) until min(image.width, place.x + place.w)).map { image[it, y] } }
        fun even(colors: List<Int>, share: Double) = colors.count { colorDistance(it, paper) <= 14 } >= colors.size * share
        // Small bold text leaves little of the panel to see, so what is right around it counts as well.
        val around = (place.x - 2..place.x + place.w + 1).flatMap { listOf(it to place.y - 2, it to place.y + place.h + 1) } + (place.y until place.y + place.h).flatMap { listOf(place.x - 2 to it, place.x + place.w + 1 to it) }
        if (!even(inside, 0.2) && !even(around.filter { (x, y) -> image.contains(x, y) }.map { (x, y) -> image[x, y] }, 0.75) || inside.count { !plain(it) } > inside.size / 12) return false
        // Around the text a whole row or column in another colour is the end of the panel, even when that is the colour of the text.
        fun open(line: List<Int>) = line.count { colorDistance(it, paper) <= far / 2 } > line.size / 7
        val xs = max(0, place.x) until min(image.width, place.x + place.w)
        val ys = max(0, place.y) until min(image.height, place.y + place.h)
        fun reach(edge: Int, step: Int, line: (Int) -> List<Int>?): Int {
            fun isOpen(at: Int) = line(at)?.let(::open) == true
            // The soft edge of a letter can stick out of the box.
            val from = (0..2).firstOrNull { isOpen(edge + step * (it + 1)) }?.let { edge + step * it } ?: return edge
            return generateSequence(from + step) { it + step }.take(12).takeWhile(::isOpen).last()
        }
        fun row(y: Int) = if (y in 0 until image.height) xs.map { image[it, y] } else null
        fun column(x: Int) = if (x in 0 until image.width) ys.map { image[x, it] } else null
        val rows = reach(ys.first, -1, ::row)..reach(ys.last, 1, ::row)
        val columns = reach(xs.first, -1, ::column)..reach(xs.last, 1, ::column)
        // Filled from the panel alone, which keeps its shading.
        val left = max(0, place.x - PANEL)
        val top = max(0, place.y - PANEL)
        val part = image.part(left, top, min(image.width, place.x + place.w + PANEL) - left, min(image.height, place.y + place.h + PANEL) - top)
        val wiped = Mask(part.width, part.height)
        for (i in part.argb.indices) {
            val x = left + i % part.width
            val y = top + i / part.width
            wiped.bits[i] = mask[x, y] && (x in xs && y in ys || x in columns && y in rows && plain(part.argb[i]))
        }
        val filled = Inpainter.fillSmooth(part, wiped, BooleanArray(part.argb.size) { colorDistance(part.argb[it], paper) > SHADING })
        image.draw(filled, left, top)
        return true
    }

    /** The hand's usual colour, read along its middle where no text is in the way. */
    private fun handColor(source: RgbaImage, hands: AnalogHands, pose: HandPose, text: Mask): Int? {
        val rad = pose.angle * PI / 180
        val pixels = (pose.length / 4..pose.length * 9 / 10).mapNotNull { r ->
            val x = (hands.centerX + r * sin(rad)).roundToInt()
            val y = (hands.centerY - r * cos(rad)).roundToInt()
            if (source.contains(x, y) && !text[x, y]) source[x, y] else null
        }
        if (pixels.isEmpty()) return null
        fun middle(channel: (Int) -> Int) = pixels.map(channel).sorted()[pixels.size / 2]
        return argbOf(255, middle { it.r }, middle { it.g }, middle { it.b })
    }

    /**
     * Digits as close together as those in the picture. Fonts give digits of one width a lot of room, most of all around a "1".
     * The digits themselves keep their shape.
     */
    private fun snug(element: TextElement, digits: List<RgbaImage>): List<RgbaImage> {
        val found = element.found ?: return digits
        val wide = digits.first().width
        if (element.kind == null || element.read.length < 2 || !element.read.all { it.isDigit() } || element.hasCaption || element.kind == ComplicationKind.BATTERY && element.percent) return digits
        val ink = digits.map(::inkOf)
        val first = ink[element.read.first() - '0']
        val last = ink[element.read.last() - '0']
        val scale = element.box.h / found.h.toDouble()
        val cell = (found.w * scale - (first.last - first.first + 1) / 2.0 - (last.last - last.first + 1) / 2.0) / (element.read.length - 1)
        return spaced(digits, cell.roundToInt().coerceIn(min(ink.maxOf { it.last - it.first + 1 } + max(1, element.box.h / 14), wide), wide))
    }

    private fun inkOf(digit: RgbaImage): IntRange =
        (0 until digit.width).filter { x -> (0 until digit.height).any { digit[x, it].a > 60 } }.let { if (it.isEmpty()) 0..0 else it.first()..it.last() }

    /** Each in the middle of a place of [cell] pixels. */
    private fun spaced(digits: List<RgbaImage>, cell: Int) = digits.map { digit ->
        val ink = inkOf(digit)
        RgbaImage(cell, digit.height).also { it.draw(digit, cell / 2 - (ink.first + ink.last + 1) / 2, 0) }
    }

    /** How wide a time can be without running into the values to its left and right. */
    private fun roomFor(clock: TextElement, layout: WatchfaceLayout, drawn: Map<String, GlyphSet>): Int {
        if (clock.kind != null) return clock.box.w
        val beside = layout.texts.filter { it.id != clock.id && it.box.y < clock.box.y + clock.box.h && it.box.y + it.box.h > clock.box.y }.map { text ->
            val set = drawn.getValue(text.id)
            // In another font they can be wider than in the picture.
            val width = when (text.kind) {
                ComplicationKind.AM_PM -> set.words.first().width
                ComplicationKind.SECONDS -> set.digits.first().width * 2
                else -> text.box.w
            }
            Box(min(text.box.x, text.startOf(width)), text.box.y, max(text.box.w, width), text.box.h)
        }
        val center = clock.box.centerX
        val left = beside.filter { it.centerX < clock.box.x }.maxOfOrNull { it.x + it.w } ?: 0
        val right = beside.filter { it.centerX > clock.box.x + clock.box.w }.minOfOrNull { it.x } ?: spec.screenSize
        return max(clock.box.w / 2, 2 * min(center - left, right - center) - 4)
    }

    /** A time gets the colon of the picture, and digits that take no more room than those there. */
    private fun likePicture(set: GlyphSet, element: TextElement, source: RgbaImage, room: Int): GlyphSet {
        val found = element.found
        if (found == null && element.kind != null) return set
        if (':' !in element.kind?.sample.orEmpty() && element.kind != null) return set
        val own = if (found == null) null else ColonFinder.find(source, found, element.color.takeIf { element.shades.isEmpty() })
        val height = set.digits.first().height
        val colon = own?.let {
            val scaled = it.resized(max(1, it.width * height / it.height), height)
            val width = max(scaled.width, minOf(set.colon?.width ?: 0, scaled.width * 3 / 2))
            RgbaImage(width, height).apply { draw(scaled, (width - scaled.width) / 2, 0) }
        } ?: set.colon ?: return set
        val wide = set.digits.first().width
        if (element.kind == null) {
            // Less space between the digits first, and only then narrower digits, as far as that does not show.
            val widest = set.digits.map(::inkOf).maxOf { it.last - it.first + 1 }
            val seen = if (found == null) wide else ((found.w * height / found.h * 1.02 - colon.width) / 4).toInt()
            val cell = min(seen.coerceIn(min(widest + height / 9, wide), wide), (room - colon.width) / 4)
            val loose = min(widest + max(1, height / 24), wide)
            val digits = spaced(set.digits, max(cell, loose))
            val narrow = loose * 85 / 100
            if (cell >= loose) return set.copy(colon = colon, digits = digits)
            if (cell >= narrow) return set.copy(colon = colon, digits = digits.map { it.resized(cell, height) })
            // A font this wide only fits when all of it gets smaller.
            val scale = room.toDouble() / (narrow * 4 + colon.width)
            val tall = max(8, (height * scale).toInt())
            return set.copy(colon = colon.resized(max(1, (colon.width * scale).toInt()), tall), digits = digits.map { it.resized(max(1, (narrow * scale).toInt()), tall) })
        }
        // Only as far as it does not show.
        val fits = ((element.box.w * 1.02 - colon.width) / 4).toInt().coerceIn(wide * 85 / 100, wide)
        return set.copy(colon = colon, digits = set.digits.map { it.resized(fits, height) })
    }

    /** A screenshot only shows a few digits, so all glyphs are redrawn in a matching colour, size and style. */
    private fun glyphSet(element: TextElement): GlyphSet {
        val height = (if (element.turned == 0) element.box.h else element.box.w).coerceIn(10, 220)
        fun draw(text: String, cell: Int? = null, like: TextElement = element, tall: Int = height, room: Int = 0) = glyphs.render(text, tall, like, cell, room).also { glyph ->
            // The same run of colours from top to bottom as in the picture.
            if (like.shades.isNotEmpty()) for (i in glyph.argb.indices) {
                val shade = like.shades[((i / glyph.width - room) * like.shades.size / tall).coerceIn(like.shades.indices)]
                glyph.argb[i] = argbOf(glyph.argb[i].a, shade.r, shade.g, shade.b)
            }
        }
        fun digits(): List<RgbaImage> {
            val cell = (0..9).maxOf { draw(it.toString()).width }
            return snug(element, (0..9).map { draw(it.toString(), cell) })
        }
        fun words(list: List<String>): List<RgbaImage> {
            val drawn = list.map { draw(it) }
            val cell = max(drawn.maxOf { it.width }, 1)
            return drawn.map { word -> RgbaImage(cell, word.height).also { it.draw(word, element.copy(box = Box(0, 0, cell, word.height)).startOf(word.width), 0) } }
                .map { it.turned(element.turned / 90) }
        }
        val set = when (element.kind) {
            null -> GlyphSet(digits(), colon = draw(":"))
            ComplicationKind.WEEKDAY -> GlyphSet(emptyList(), words = words(listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")))
            ComplicationKind.MONTH -> GlyphSet(
                emptyList(),
                words = words(listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")),
            )
            ComplicationKind.AM_PM -> GlyphSet(emptyList(), words = words(listOf("AM", "PM")))
            ComplicationKind.DISTANCE, ComplicationKind.MILES -> GlyphSet(digits(), colon = draw("."))
            ComplicationKind.SUNRISE, ComplicationKind.SUNSET -> GlyphSet(digits(), colon = draw(":"), noData = draw("--"))
            ComplicationKind.SECOND_TIME -> GlyphSet(digits(), colon = draw(":"))
            ComplicationKind.DAY, ComplicationKind.SECONDS, ComplicationKind.WEEK, ComplicationKind.HOUR, ComplicationKind.MINUTE -> GlyphSet(digits())
            ComplicationKind.DATE -> GlyphSet(emptyList(), parts = DatePattern(element.pattern).parts.map { part -> part.words.map { draw(it, room = height * 2 / 5 + 1) } })
            ComplicationKind.TEXT -> GlyphSet(emptyList(), words = listOf(draw(element.words.trim(), room = height * 2 / 5 + 1)))
            ComplicationKind.BATTERY -> GlyphSet(digits(), unit = if (element.percent) draw("%") else null)
            ComplicationKind.TEMPERATURE, ComplicationKind.HIGH, ComplicationKind.LOW -> GlyphSet(digits(), unit = draw(element.degrees), minus = draw("-"), noData = draw("--"))
            // A comma hangs below the line.
            else -> GlyphSet(digits(), colon = if (element.grouped) draw(",", room = height / 3) else null, noData = draw("--"))
        }
        if (!element.hasCaption) return set
        val words = draw(element.caption.trim(), like = element.captionElement, tall = max(6, (height * element.captionStyle.size.coerceIn(0.1f, 1f)).roundToInt()))
        val gap = max(3, height / 4)
        /** On the line of the digits, with room to their side. */
        fun beside(sign: RgbaImage?): RgbaImage {
            val start = sign?.width ?: 0
            return RgbaImage(start + gap + words.width, height).apply {
                sign?.let { draw(it, 0, 0) }
                draw(words, if (element.captionStyle.before) 0 else start + gap, height - words.height)
            }
        }
        // The watch puts one picture behind the number, so the words there share it with the sign.
        return if (element.captionStyle.before) set.copy(front = beside(null)) else set.copy(unit = beside(set.unit))
    }
}

package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** The screenshot-to-assets step: clean the background, then make hands and glyphs. */
class FaceBuilder(private val spec: DeviceSpec, private val glyphs: GlyphRenderer) {

    fun build(screenshot: RgbaImage, layout: WatchfaceLayout, liftHandsFromPhoto: Boolean, handColor: Int): FaceAssets {
        require(screenshot.width == spec.screenSize && screenshot.height == spec.screenSize) {
            "Crop the screenshot to ${spec.screenSize} x ${spec.screenSize} first"
        }
        val source = screenshot.circularMasked()

        // 1. Remove hands along the dial's own rings, then text with a smooth fill.
        var clean = source.copy()
        val hands = layout.hands
        if (hands != null && hands.all.isNotEmpty()) {
            val mask = Mask(spec.screenSize, spec.screenSize)
            val bars = hands.all.filter { it.cut == null }
            if (bars.isNotEmpty()) {
                bars.forEach { mask.addHand(hands.centerX, hands.centerY, it, grow = 4) }
                mask.addDisc(hands.centerX, hands.centerY, bars.maxOf { it.halfWidth } + 8)
                clean = Inpainter.fillAlongRings(clean, mask, hands.centerX, hands.centerY)
            }
            val cuts = Mask(spec.screenSize, spec.screenSize)
            hands.all.mapNotNull { it.cut }.forEach { cut -> cut.pixels.bits.forEachIndexed { i, on -> if (on) cuts.bits[i] = true } }
            if (bars.size < hands.all.size) clean = FigureHandFinder.erase(clean, cuts, hands.centerX, hands.centerY)
        }
        if (layout.texts.isNotEmpty()) {
            val mask = Mask(spec.screenSize, spec.screenSize)
            layout.texts.forEach { mask.addBox(it.box, grow = (it.box.h * 3 / 10).coerceIn(4, 6)) } // commas hang below the digits
            // Keeps the colour of a bar from running into the place of the text above it. Its blocks are drawn again below.
            layout.meters.forEach { if (it.shape !is MeterShape.Arc) mask.addBox(it.shape.bounds, grow = 2) }
            clean = Inpainter.fillSmooth(clean, mask)
        }

        val painted = layout.meters.associate { it.id to MeterPainter.paint(source, clean, it) }

        // 2. Hand sprites. Text right beside a hand must not be lifted along with it.
        val liftable = source.copy()
        if (hands != null && layout.texts.isNotEmpty()) {
            val text = Mask(spec.screenSize, spec.screenSize)
            layout.texts.forEach { text.addBox(it.box, grow = 4) }
            val hand = Mask(spec.screenSize, spec.screenSize)
            hands.all.forEach { hand.addHand(hands.centerX, hands.centerY, it, grow = 1) }
            for (i in liftable.argb.indices) if (text.bits[i] && !hand.bits[i]) liftable.argb[i] = clean.argb[i]
            // Under the hand itself, drop pixels that look like the text rather than like the hand.
            for (pose in hands.all.filter { it.cut == null }) {
                val own = handColor(source, hands, pose, text) ?: continue
                val strip = Mask(spec.screenSize, spec.screenSize).apply { addHand(hands.centerX, hands.centerY, pose, grow = 1) }
                for (element in layout.texts) {
                    if (colorDistance(own, element.color) < 80) continue
                    val area = Mask(spec.screenSize, spec.screenSize).apply { addBox(element.box, grow = 4) }
                    for (i in liftable.argb.indices) {
                        if (!area.bits[i] || !strip.bits[i]) continue
                        val pixel = source.argb[i]
                        if (colorDistance(pixel, element.color) < colorDistance(pixel, own)) liftable.argb[i] = clean.argb[i]
                    }
                }
            }
        }
        val sprites = hands?.let { h ->
            fun sprite(pose: HandPose?): HandSprite? = pose?.let {
                if (liftHandsFromPhoto && it.cut != null) HandSpriteMaker.cutOut(source, h.centerX, h.centerY, it, it.cut)
                else if (liftHandsFromPhoto) HandSpriteMaker.extract(liftable, clean, h.centerX, h.centerY, it)
                else HandSpriteMaker.draw(it, handColor)
            }
            HandSprites(sprite(h.hour), sprite(h.minute), sprite(h.second))
        }
        return FaceAssets(clean.circularMasked(), layout.texts.associate { it.id to glyphSet(it) }, sprites, painted)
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

    /** A screenshot only shows a few digits, so all glyphs are redrawn in a matching colour, size and style. */
    private fun glyphSet(element: TextElement): GlyphSet {
        val height = element.box.h.coerceIn(10, 220)
        fun draw(text: String, cell: Int? = null) = glyphs.render(text, height, element, cell)
        fun digits(): List<RgbaImage> {
            val cell = (0..9).maxOf { draw(it.toString()).width }
            return (0..9).map { draw(it.toString(), cell) }
        }
        fun words(list: List<String>): List<RgbaImage> {
            val cell = max(list.maxOf { draw(it).width }, 1)
            return list.map { draw(it, cell) }
        }
        return when (element.kind) {
            null -> GlyphSet(digits(), colon = draw(":"))
            ComplicationKind.WEEKDAY -> GlyphSet(emptyList(), words = words(listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")))
            ComplicationKind.MONTH -> GlyphSet(
                emptyList(),
                words = words(listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")),
            )
            ComplicationKind.DAY -> GlyphSet(digits())
            ComplicationKind.BATTERY -> GlyphSet(digits(), unit = draw("%"))
            ComplicationKind.TEMPERATURE -> GlyphSet(digits(), unit = draw("°"), minus = draw("-"), noData = draw("--"))
            else -> GlyphSet(digits(), noData = draw("--"))
        }
    }
}

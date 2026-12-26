package dev.faceforge.core

import kotlin.math.max

/** The screenshot-to-assets step: clean the background, then make hands and glyphs. */
class FaceBuilder(private val spec: DeviceSpec, private val glyphs: GlyphRenderer) {

    fun build(screenshot: RgbaImage, layout: WatchfaceLayout, liftHandsFromPhoto: Boolean, handColor: Int): FaceAssets {
        require(screenshot.width == spec.screenSize && screenshot.height == spec.screenSize) {
            "Crop the screenshot to ${spec.screenSize} x ${spec.screenSize} first"
        }
        val source = screenshot.circularMasked()

        // 1. Remove hands along the dial's own rings, then text with a smooth fill.
        var clean = source
        val hands = layout.hands
        if (hands != null && hands.all.isNotEmpty()) {
            val mask = Mask(spec.screenSize, spec.screenSize)
            hands.all.forEach { mask.addHand(hands.centerX, hands.centerY, it, grow = 4) }
            mask.addDisc(hands.centerX, hands.centerY, hands.all.maxOf { it.halfWidth } + 8)
            clean = Inpainter.fillAlongRings(clean, mask, hands.centerX, hands.centerY)
        }
        if (layout.texts.isNotEmpty()) {
            val mask = Mask(spec.screenSize, spec.screenSize)
            layout.texts.forEach { mask.addBox(it.box, grow = 4) }
            clean = Inpainter.fillSmooth(clean, mask)
        }

        // 2. Hand sprites. Text right beside a hand must not be lifted along with it.
        val liftable = source.copy()
        if (hands != null && layout.texts.isNotEmpty()) {
            val text = Mask(spec.screenSize, spec.screenSize)
            layout.texts.forEach { text.addBox(it.box, grow = 4) }
            val hand = Mask(spec.screenSize, spec.screenSize)
            hands.all.forEach { hand.addHand(hands.centerX, hands.centerY, it, grow = 1) }
            for (i in liftable.argb.indices) if (text.bits[i] && !hand.bits[i]) liftable.argb[i] = clean.argb[i]
        }
        val sprites = hands?.let { h ->
            fun sprite(pose: HandPose?): HandSprite? = pose?.let {
                if (liftHandsFromPhoto) HandSpriteMaker.extract(liftable, clean, h.centerX, h.centerY, it)
                else HandSpriteMaker.draw(it, handColor)
            }
            HandSprites(sprite(h.hour), sprite(h.minute), sprite(h.second))
        }
        return FaceAssets(clean.circularMasked(), layout.texts.associate { it.id to glyphSet(it) }, sprites)
    }

    /** A screenshot only shows a few digits, so all glyphs are redrawn in a matching colour, size and style. */
    private fun glyphSet(element: TextElement): GlyphSet {
        val height = element.box.h.coerceIn(10, 220)
        fun draw(text: String, cell: Int? = null) = glyphs.render(text, height, element.color, element.font, cell)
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

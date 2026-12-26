package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Draws the face the way the watch will, at Zepp's standard sample time of 10:09:36. */
object PreviewRenderer {
    fun render(
        layout: WatchfaceLayout,
        assets: FaceAssets,
        spec: DeviceSpec,
        hour: Int = 10,
        minute: Int = 9,
        second: Int = 36,
    ): RgbaImage {
        val out = assets.background.copy()
        for (meter in layout.meters) {
            val painted = assets.meters[meter.id] ?: continue
            val level = if (meter.kind == null) second / 60.0 else meter.sample
            val shape = meter.shape
            if (shape is MeterShape.Arc) out.arc(shape, meter.lit, level)
            else out.draw(painted.frames[(ceil(level * painted.frames.size).toInt() - 1).coerceIn(painted.frames.indices)], painted.x, painted.y)
        }
        for (element in layout.texts) {
            val set = assets.glyphs[element.id] ?: continue
            when (element.kind) {
                null -> {
                    val p = ClockPlacement.of(element.box, set)
                    val w = set.digits.first().width
                    out.draw(set.digits[hour / 10], p.hourX, p.y)
                    out.draw(set.digits[hour % 10], p.hourX + w, p.y)
                    set.colon?.let { out.draw(it, p.colonX, p.y) }
                    out.draw(set.digits[minute / 10], p.minuteX, p.y)
                    out.draw(set.digits[minute % 10], p.minuteX + w, p.y)
                }
                ComplicationKind.WEEKDAY -> out.centred(set.words[4], element.box)
                ComplicationKind.MONTH -> out.centred(set.words[11], element.box)
                else -> {
                    val glyphs = element.kind.sample.mapNotNull { c -> if (c.isDigit()) set.digits[c - '0'] else set.unit }
                    var x = if (element.fromLeft) element.box.x else element.box.centerX - glyphs.sumOf { it.width } / 2
                    for (g in glyphs) { out.draw(g, x, element.box.centerY - g.height / 2); x += g.width }
                }
            }
        }
        val hands = layout.hands
        val sprites = assets.hands
        if (hands != null && sprites != null) {
            val m = minute + second / 60.0
            sprites.hour?.let { out.rotated(it, hands, (hour % 12 + m / 60) * 30) }
            sprites.minute?.let { out.rotated(it, hands, m * 6) }
            sprites.second?.let { out.rotated(it, hands, second * 6.0) }
        }
        return out.circularMasked()
    }

    private fun RgbaImage.arc(shape: MeterShape.Arc, color: Int, level: Double) {
        for (y in 0 until height) for (x in 0 until width) {
            val dx = (x - shape.centerX).toDouble()
            val dy = (y - shape.centerY).toDouble()
            val cover = (shape.width / 2.0 + 0.5 - abs(hypot(dx, dy) - shape.radius)).coerceIn(0.0, 1.0)
            if (cover == 0.0 || (atan2(dx, -dy) * 180 / PI - shape.start).mod(360.0) > shape.sweep * level) continue
            blend(x, y, argbOf((cover * 255).toInt(), color.r, color.g, color.b))
        }
    }

    private fun RgbaImage.centred(image: RgbaImage, box: Box) =
        draw(image, box.centerX - image.width / 2, box.centerY - image.height / 2)

    private fun RgbaImage.rotated(sprite: HandSprite, hands: AnalogHands, degrees: Double) {
        val rad = degrees * PI / 180
        val c = cos(rad)
        val s = sin(rad)
        val reach = hypot(sprite.image.width.toDouble(), sprite.image.height.toDouble()).toInt() + 1
        for (y in max(0, hands.centerY - reach)..min(height - 1, hands.centerY + reach)) {
            for (x in max(0, hands.centerX - reach)..min(width - 1, hands.centerX + reach)) {
                val dx = (x - hands.centerX).toDouble()
                val dy = (y - hands.centerY).toDouble()
                blend(x, y, sprite.image.sample(sprite.pivotX + dx * c + dy * s, sprite.pivotY - dx * s + dy * c))
            }
        }
    }
}

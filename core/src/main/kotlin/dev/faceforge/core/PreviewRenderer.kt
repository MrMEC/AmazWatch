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
        /** Seconds since the animations started. */
        time: Double = 0.0,
    ): RgbaImage {
        val out = assets.background.copy()
        assets.motion?.let { out.draw(it.at(time), it.x, it.y) }
        val m = minute + second / 60.0
        for (id in layout.layers) when (id) {
            WatchfaceLayout.HOUR -> out.hand(assets.hands?.hour, layout.hands, (hour % 12 + m / 60) * 30)
            WatchfaceLayout.MINUTE -> out.hand(assets.hands?.minute, layout.hands, m * 6)
            WatchfaceLayout.SECOND -> out.hand(assets.hands?.second, layout.hands, second * 6.0)
            else -> {
                val meter = layout.meters.firstOrNull { it.id == id }
                val element = layout.texts.firstOrNull { it.id == id }
                val part = if (meter != null) meter(meter, assets, second) else if (element != null) text(element, assets, hour, minute) else null
                part?.let { out.draw(it.first, it.x, it.y) }
                assets.images[id]?.let { out.draw(it.at(time), it.x, it.y) }
            }
        }
        return out.circularMasked()
    }

    private val Motion.first get() = frames.first()

    /** A sample of a value, in its place. */
    fun text(element: TextElement, assets: FaceAssets, hour: Int = 10, minute: Int = 9): Motion? {
        val set = assets.glyphs[element.id] ?: return null
        val box = element.box
        /** Side by side. */
        fun row(glyphs: List<RgbaImage>): RgbaImage {
            val out = RgbaImage(glyphs.sumOf { it.width }, glyphs.maxOf { it.height })
            var x = 0
            for (g in glyphs) { out.draw(g, x, 0); x += g.width }
            return out
        }
        return when (element.kind) {
            null -> {
                val p = ClockPlacement.of(box, set)
                // An hour of one digit, or the choice would not show.
                if (!element.leadingZero) return Motion(listOf(row(listOf(set.digits[minOf(hour, 9)]) + listOfNotNull(set.colon) + listOf(set.digits[minute / 10], set.digits[minute % 10]))), p.hourX + set.digits.first().width, p.y, 0)
                Motion(listOf(row(listOf(set.digits[hour / 10], set.digits[hour % 10]) + listOfNotNull(set.colon) + listOf(set.digits[minute / 10], set.digits[minute % 10]))), p.hourX, p.y, 0)
            }
            ComplicationKind.WEEKDAY, ComplicationKind.MONTH -> {
                val word = set.words[if (element.kind == ComplicationKind.WEEKDAY) 4 else 11]
                Motion(listOf(word), box.centerX - word.width / 2, box.centerY - word.height / 2, 0)
            }
            else -> {
                val value = row(element.kind.sample.mapNotNull { c -> if (c.isDigit()) set.digits[c - '0'] else set.unit })
                Motion(listOf(value), if (element.fromLeft) box.x else box.centerX - value.width / 2, box.centerY - value.height / 2, 0)
            }
        }
    }

    fun meter(meter: Meter, assets: FaceAssets, second: Int = 36): Motion? {
        val painted = assets.meters[meter.id] ?: return null
        val level = if (meter.kind == null) second / 60.0 else meter.sample
        val shape = meter.shape
        if (shape !is MeterShape.Arc) {
            return Motion(listOf(painted.frames[(ceil(level * painted.frames.size).toInt() - 1).coerceIn(painted.frames.indices)]), painted.x, painted.y, 0)
        }
        val area = shape.bounds
        val image = RgbaImage(area.w + 1, area.h + 1).apply { arc(shape.copy(centerX = shape.centerX - area.x, centerY = shape.centerY - area.y), meter.lit, level) }
        return Motion(listOf(image), area.x, area.y, 0)
    }

    /** The pictures of a face that moves, and how many to show a second. Several animations go on for as long as the longest. */
    fun moving(layout: WatchfaceLayout, assets: FaceAssets, spec: DeviceSpec): Pair<List<RgbaImage>, Int> {
        val motions = (assets.images.values + listOfNotNull(assets.motion)).filter { it.moves }
        if (motions.isEmpty()) return emptyList<RgbaImage>() to 0
        val fps = motions.maxOf { it.fps }
        val count = (motions.maxOf { it.frames.size.toDouble() / it.fps } * fps).toInt().coerceIn(2, MOST)
        return inParallel(count) { render(layout, assets, spec, time = it.toDouble() / fps) } to fps
    }

    private const val MOST = 48

    private fun RgbaImage.arc(shape: MeterShape.Arc, color: Int, level: Double) {
        for (y in 0 until height) for (x in 0 until width) {
            val dx = (x - shape.centerX).toDouble()
            val dy = (y - shape.centerY).toDouble()
            val cover = (shape.width / 2.0 + 0.5 - abs(hypot(dx, dy) - shape.radius)).coerceIn(0.0, 1.0)
            if (cover == 0.0 || (atan2(dx, -dy) * 180 / PI - shape.start).mod(360.0) > shape.sweep * level) continue
            blend(x, y, argbOf((cover * 255).toInt(), color.r, color.g, color.b))
        }
    }

    private fun RgbaImage.hand(sprite: HandSprite?, hands: AnalogHands?, degrees: Double) {
        if (sprite != null && hands != null) rotated(sprite, hands, degrees)
    }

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

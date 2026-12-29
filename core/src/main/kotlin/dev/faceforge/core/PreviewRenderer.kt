package dev.faceforge.core

import java.time.LocalDate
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
        /** Null means 10, or 9 where the digital time leaves out the zero, so that choice shows. */
        hour: Int? = null,
        minute: Int = 9,
        second: Int = 36,
        /** Seconds since the animations started. */
        time: Double = 0.0,
    ): RgbaImage {
        if (layout.cycles.isNotEmpty()) return render(layout.showing().let { it.copy(targets = emptyList()) }, assets, spec, hour, minute, second, time)
        if (layout.flippedAt(hour ?: 10)) return render(layout.copy(flipByTime = false), assets.mirrored(layout, spec.screenSize), spec, hour, minute, second, time)
        val out = assets.background.copy()
        assets.motion?.let { out.draw(it.at(time), it.x, it.y) }
        val m = minute + second / 60.0
        for (id in layout.layers) {
            when (id) {
                WatchfaceLayout.HOUR -> out.hand(assets.hands?.hour, layout.hands, ((hour ?: 10) % 12 + m / 60) * 30)
                WatchfaceLayout.MINUTE -> out.hand(assets.hands?.minute, layout.hands, m * 6)
                WatchfaceLayout.SECOND -> out.hand(assets.hands?.second, layout.hands, second * 6.0)
                else -> {
                    val meter = layout.meters.firstOrNull { it.id == id }
                    val element = layout.texts.firstOrNull { it.id == id }
                    val part = if (meter != null) meter(meter, assets, second) else if (element != null) text(element, assets, hour, minute, layout = layout) else null
                    part?.let { out.draw(it.first, it.x, it.y) }
                    assets.images[id]?.let { out.draw(it.at(time), it.x, it.y) }
                }
            }
            if (id == WatchfaceLayout.HOUR) assets.head?.let { out.draw(it.at(time), it.x, it.y) }
        }
        return out.circularMasked()
    }

    private val Motion.first get() = frames.first()

    /** The time or date, or a sample of any other value, in its place. */
    fun text(element: TextElement, assets: FaceAssets, hour: Int? = null, minute: Int = 9, date: LocalDate = TextElement.SAMPLE_DATE, /** Instead of the sample. */ value: String? = null, /** What moves with the time needs it. */ layout: WatchfaceLayout? = null): Motion? {
        val set = assets.glyphs[element.id] ?: return null
        val box = element.box
        /** Side by side. */
        fun row(glyphs: List<RgbaImage>): RgbaImage {
            val out = RgbaImage(glyphs.sumOf { it.width }, glyphs.maxOf { it.height })
            var x = 0
            for (g in glyphs) { out.draw(g, x, 0); x += g.width }
            return out
        }
        if (element.curve != null) return CurvedText.draw(element, set, if (element.kind == ComplicationKind.DAY) "%02d".format(java.util.Locale.ROOT, date.dayOfMonth) else value ?: element.sample)
        return when (element.kind) {
            null -> {
                val shown = hour ?: if (element.leadingZero) 10 else 9
                val single = !element.leadingZero && shown < 10
                val p = ClockPlacement.of(element, set, single)
                val hours = if (single) listOf(set.digits[shown]) else listOf(set.digits[shown / 10], set.digits[shown % 10])
                val picture = row(hours + listOfNotNull(set.colon) + listOf(set.digits[minute / 10], set.digits[minute % 10]))
                Motion(listOf(picture), if (single) p.hourX + set.digits.first().width else p.hourX, p.y, 0)
            }
            ComplicationKind.HOUR -> {
                val shown = hour ?: if (element.leadingZero) 10 else 9
                val single = !element.leadingZero && shown < 10
                val p = ClockPlacement.of(element, set, single)
                val digits = if (single) listOf(set.digits[shown]) else listOf(set.digits[shown / 10], set.digits[shown % 10])
                Motion(listOf(row(digits)), if (single) p.hourX + set.digits.first().width else p.hourX, p.y, 0)
            }
            ComplicationKind.AM_PM -> {
                val word = set.words[if (value == "PM") 1 else 0]
                val shift = if (layout == null || (hour ?: 9) > 9) 0 else ClockPlacement.shift(layout, assets, element)
                Motion(listOf(word), element.startOf(word.width) + shift, box.centerY - word.height / 2, 0)
            }
            ComplicationKind.DATE -> {
                val line = row(DatePattern(element.pattern).parts.zip(set.parts) { part, words -> words[part.index(date)] }.ifEmpty { return null })
                Motion(listOf(line), element.startOf(line.width), box.centerY - line.height / 2, 0)
            }
            ComplicationKind.TEXT -> {
                val words = set.words.first()
                Motion(listOf(words), element.startOf(words.width), box.centerY - words.height / 2, 0)
            }
            ComplicationKind.WEEKDAY, ComplicationKind.MONTH -> {
                val word = set.words[if (element.kind == ComplicationKind.WEEKDAY) date.dayOfWeek.value - 1 else date.monthValue - 1]
                Motion(listOf(word), element.startOf(word.width), box.centerY - word.height / 2, 0)
            }
            else -> {
                val sample = if (element.kind == ComplicationKind.DAY) "%02d".format(java.util.Locale.ROOT, date.dayOfMonth) else if (element.kind == ComplicationKind.WEEK) "${DatePattern.week(date, element.weekFromSunday)}" else if (element.kind == ComplicationKind.MINUTE) "%02d".format(java.util.Locale.ROOT, minute) else value ?: element.sample.let { if (element.wholeNumber) it.substringBefore('.') else it }
                val shown = row(listOfNotNull(set.front) + sample.mapNotNull { c -> if (c.isDigit()) set.digits[c - '0'] else if (c in ".:") set.colon else null } + listOfNotNull(set.unit))
                val shift = if (element.kind != ComplicationKind.SECONDS || layout == null || (hour ?: 9) > 9) 0 else ClockPlacement.shift(layout, assets, element)
                Motion(listOf(shown), element.startOf(shown.width) + shift, box.centerY - shown.height / 2, 0)
            }
        }
    }

    fun meter(meter: Meter, assets: FaceAssets, second: Int = 36): Motion? {
        val painted = assets.meters[meter.id] ?: return null
        val level = if (meter.kind == null) second / 60.0 else meter.sample
        val shape = meter.shape
        if (shape !is MeterShape.Arc || shape.stripes > 0) {
            return Motion(listOf(painted.frames[(ceil(level * painted.frames.size).toInt() - 1).coerceIn(painted.frames.indices)]), painted.x, painted.y, 0)
        }
        val area = shape.bounds
        val image = RgbaImage(area.w + 1, area.h + 1).apply { arc(shape.copy(centerX = shape.centerX - area.x, centerY = shape.centerY - area.y), meter.lit, level) }
        return Motion(listOf(image), area.x, area.y, 0)
    }

    private fun RgbaImage.arc(shape: MeterShape.Arc, color: Int, level: Double) {
        for (y in 0 until height) for (x in 0 until width) {
            val dx = (x - shape.centerX).toDouble()
            val dy = (y - shape.centerY).toDouble()
            if (shape.round) {
                val part = shape.copy(sweep = (shape.sweep * level).toInt())
                val ink = (shape.width / 2.0 + 0.5 - part.distance(x.toDouble(), y.toDouble())).coerceIn(0.0, 1.0)
                if (ink > 0 && level > 0) blend(x, y, argbOf((ink * 255).toInt(), color.r, color.g, color.b))
                continue
            }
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

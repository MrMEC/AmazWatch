package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The form of a progress bar. */
sealed interface MeterShape {
    val bounds: Box

    /** Separate blocks or dots, in the order in which they light up. */
    data class Blocks(val cells: List<Box>) : MeterShape {
        override val bounds: Box = cells.fold(cells.first()) { a, b ->
            val x = min(a.x, b.x)
            val y = min(a.y, b.y)
            Box(x, y, max(a.x + a.w, b.x + b.w) - x, max(a.y + a.h, b.y + b.h) - y)
        }
    }

    /** One bar that fills to the right, or upwards when [vertical]. */
    data class Bar(val box: Box, val vertical: Boolean) : MeterShape {
        override val bounds: Box get() = box
    }

    /** Fills clockwise from [start], in degrees from 12 o'clock, or the other way when [sweep] is below 0. */
    data class Arc(
        val centerX: Int, val centerY: Int, val radius: Int, val start: Int, val sweep: Int, val width: Int,
        /** How many stripes light up along it; 0 is one line. */
        val stripes: Int = 0,
        /** Round ends, which reach out beyond [start] and [sweep]. */
        val round: Boolean = false,
    ) : MeterShape {
        override val bounds: Box get() = (radius + width / 2 + 1).let { Box(centerX - it, centerY - it, it * 2, it * 2) }

        /** How far along it a direction is, in degrees from its start: below 0 or above its length for what lies beyond its ends. */
        fun along(degrees: Double): Double {
            val size = abs(sweep)
            val turn = (if (sweep < 0) start - degrees else degrees - start).mod(360.0)
            return if (turn > size + (360 - size) / 2.0) turn - 360 else turn
        }

        /** Whether a point is on it, or at most [by] pixels away. */
        fun holds(x: Double, y: Double, by: Double): Boolean = distance(x, y) <= width / 2.0 + by

        /** From the line through its middle. */
        fun distance(x: Double, y: Double): Double {
            val dx = x - centerX
            val dy = y - centerY
            val at = along(atan2(dx, -dy) * 180 / PI)
            if (at in 0.0..abs(sweep).toDouble()) return abs(hypot(dx, dy) - radius)
            return listOf(start, start + sweep).minOf { end -> hypot(dx - radius * sin(end * PI / 180), dy + radius * cos(end * PI / 180)) }
        }
    }
}

/** A progress bar on the face. */
data class Meter(
    val id: String,
    /** What it shows; null means the seconds. */
    val kind: ComplicationKind?,
    val shape: MeterShape,
    val lit: Int,
    val unlit: Int,
    /** How full it is in the picture, 0..1. */
    val filled: Double,
    val confidence: Float = 1f,
) {
    val label: String get() = label(kind)

    /** What the preview shows, from the same samples as the numbers. */
    val sample: Double get() = when (kind) {
        null -> 0.6
        ComplicationKind.BATTERY -> 0.85
        ComplicationKind.STEPS -> 0.825
        else -> 0.4
    }

    companion object {
        /** What the watch can show as a progress bar. */
        val KINDS = listOf(ComplicationKind.BATTERY, ComplicationKind.STEPS, ComplicationKind.HEART_RATE, ComplicationKind.CALORIES, null)
        fun label(kind: ComplicationKind?) = kind?.label ?: "Seconds"
    }
}

/** Works out which value each progress bar belongs to. */
object MeterLinker {
    data class Linked(val texts: List<TextElement>, val meters: List<Meter>)

    fun link(found: List<MeterFinder.Found>, texts: List<TextElement>, spec: DeviceSpec): Linked {
        val values = texts.toMutableList()
        // A bare number can be anything, but beside a bar that is just as full it is a percentage.
        for (bar in found) {
            if (values.any { it.kind == ComplicationKind.BATTERY }) break
            val at = values.indexOfFirst { it.kind != null && it.confidence < 0.6f && gap(it.box, bar.shape.bounds) < 40 && abs((it.number ?: -99) / 100.0 - bar.filled) < 0.06 }
            if (at >= 0) values[at] = values[at].copy(id = ComplicationKind.BATTERY.name.lowercase(), kind = ComplicationKind.BATTERY, confidence = 0.8f)
        }
        val free = values.filter { it.kind in Meter.KINDS && it.kind != null }.toMutableList()
        val linked = arrayOfNulls<Pair<ComplicationKind?, Float>>(found.size)
        val pairs = found.flatMapIndexed { i, bar -> free.mapNotNull { value -> cost(bar, value, spec)?.let { Triple(i, value, it) } } }.sortedBy { it.third }
        for ((i, value, cost) in pairs) if (linked[i] == null && value in free) {
            linked[i] = value.kind to if (cost < 60) 0.8f else 0.5f
            free -= value
        }
        val meters = found.mapIndexedNotNull { i, bar ->
            // A part of the dial's edge in one colour can be decoration, unless there is a value for it.
            if (linked[i] == null && (bar.shape as? MeterShape.Arc)?.round == true) return@mapIndexedNotNull null
            val (kind, confidence) = linked[i] ?: when {
                // A full ring around the dial that agrees with no value counts the seconds.
                aroundDial(bar.shape, spec) && (bar.shape as MeterShape.Arc).sweep == 360 -> null to 0.5f
                shown[bar.icon] != null && linked.none { it?.first == shown[bar.icon] } -> shown[bar.icon] to 0.7f
                else -> (listOf(ComplicationKind.BATTERY, ComplicationKind.STEPS).firstOrNull { k -> linked.none { it?.first == k } } ?: ComplicationKind.BATTERY) to 0.3f
            }
            Meter("meter$i", kind, bar.shape, bar.lit, bar.unlit, bar.filled, confidence)
        }
        return Linked(values, meters)
    }

    /** Lower is likelier; null rules it out. */
    private fun cost(bar: MeterFinder.Found, value: TextElement, spec: DeviceSpec): Double? {
        val number = value.number
        if (bar.shape is MeterShape.Arc && bar.shape.round) {
            // It has the colour of its value, and runs beside it.
            if (colorDistance(bar.lit, value.color) >= 80) return null
            val away = bar.shape.distance(value.box.centerX.toDouble(), value.box.centerY.toDouble()) - bar.shape.width / 2.0 - value.box.h / 2.0
            return max(0.0, away).takeIf { it < 60 }
        }
        val full = when (value.kind) {
            ComplicationKind.BATTERY -> listOf(100)
            ComplicationKind.STEPS -> listOf(10_000, 8_000, 6_000, 5_000)
            else -> emptyList()
        }
        // An icon in the middle of a ring says what it shows.
        if (bar.icon != null && shown[bar.icon] != null && shown[bar.icon] != value.kind) return null
        val off = if (number == null) null else full.minOfOrNull { abs(min(1.0, number.toDouble() / it) - bar.filled) }
        if (aroundDial(bar.shape, spec)) return if (off != null && off < 0.02) 100 + off * 500 else null
        // A value beside a ring, rather than inside of it, is only the same when both say as much.
        if (bar.shape is MeterShape.Arc && bar.shape.sweep == 360 && gap(value.box, bar.shape.bounds) > 0 && (off == null || off > 0.03)) return null
        return (gap(value.box, bar.shape.bounds) + (off?.times(200) ?: 15.0)).takeIf { it < 90 }
    }

    private val shown = mapOf(IconKind.WATCH to ComplicationKind.BATTERY, IconKind.BATTERY to ComplicationKind.BATTERY, IconKind.STEPS to ComplicationKind.STEPS, IconKind.HEART to ComplicationKind.HEART_RATE, IconKind.FLAME to ComplicationKind.CALORIES)

    private fun aroundDial(shape: MeterShape, spec: DeviceSpec) =
        shape is MeterShape.Arc && shape.radius > spec.center * 0.55 && abs(shape.centerX - spec.center) < 12 && abs(shape.centerY - spec.center) < 12

    private fun gap(a: Box, b: Box): Int =
        max(0, max(b.x - a.x - a.w, a.x - b.x - b.w)) + max(0, max(b.y - a.y - a.h, a.y - b.y - b.h))
}

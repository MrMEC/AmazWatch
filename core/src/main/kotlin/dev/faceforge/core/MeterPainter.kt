package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Pictures of a progress bar at every level, made from the blocks in the screenshot. */
object MeterPainter {
    /** [frames] go from the first step to full, and are drawn at [x], [y]. An arc has none, because the watch draws it. */
    class Painted(val x: Int, val y: Int, val frames: List<RgbaImage>)

    /** Also empties the bar on [background]. */
    fun paint(source: RgbaImage, background: RgbaImage, meter: Meter): Painted = when (val shape = meter.shape) {
        is MeterShape.Blocks -> blocks(source, background, shape, meter)
        is MeterShape.Bar -> bar(source, background, shape, meter)
        is MeterShape.Arc -> if (shape.round) rim(source, background, shape, meter) else { empty(source, background, shape, meter); Painted(shape.bounds.x, shape.bounds.y, emptyList()) }
    }

    private fun blocks(source: RgbaImage, background: RgbaImage, shape: MeterShape.Blocks, meter: Meter): Painted {
        val cells = shape.cells
        val lit = (meter.filled * cells.size).roundToInt().coerceIn(1, cells.size - 1)
        val step = max(abs(cells[1].x - cells[0].x) - cells[0].w, abs(cells[1].y - cells[0].y) - cells[0].h)
        val edge = (step / 2).coerceIn(0, 2) // the blurred rim of a block belongs to it
        val on = crop(source, cells[lit / 2], edge)
        val off = crop(source, cells[(lit + cells.size) / 2], edge)
        val area = shape.bounds
        val frame = crop(source, area, edge)
        fun stamp(picture: RgbaImage, cell: Box) {
            for (y in 0 until picture.height) for (x in 0 until picture.width) {
                val px = cell.x - area.x + x
                val py = cell.y - area.y + y
                if (frame.contains(px, py)) frame[px, py] = picture[x, y]
            }
        }
        cells.forEach { stamp(off, it) }
        background.draw(frame, area.x - edge, area.y - edge)
        return Painted(area.x - edge, area.y - edge, cells.map { stamp(on, it); frame.copy() })
    }

    private fun bar(source: RgbaImage, background: RgbaImage, shape: MeterShape.Bar, meter: Meter): Painted {
        val area = shape.box
        val edge = 1
        val picture = crop(source, area, edge)
        val length = if (shape.vertical) area.h else area.w
        val paper = if (shape.vertical) source[max(0, area.x - 3), area.centerY] else source[area.centerX, max(0, area.y - 3)]
        fun along(x: Int, y: Int) = if (shape.vertical) length - 1 - (y - edge) else x - edge
        /** The picture with the bar filled as far as [end]; only the shape is kept, so round ends stay round. */
        fun filled(end: Double): RgbaImage {
            val out = picture.copy()
            for (y in 0 until out.height) for (x in 0 until out.width) {
                val at = along(x, y)
                val was = if (at < meter.filled * length) meter.lit else meter.unlit
                // Where the two colours blend there is no edge of the bar.
                val across = if (shape.vertical) x - edge else y - edge
                val inside = across in 1 until (if (shape.vertical) area.w else area.h) - 1 && at in area.let { min(it.w, it.h) / 2 }..length - 1 - min(area.w, area.h) / 2
                val cover = if (inside) 1.0 else (colorDistance(picture[x, y], paper).toDouble() / max(1, colorDistance(was, paper))).coerceAtMost(1.0)
                out[x, y] = mix(paper, if (at < end) meter.lit else meter.unlit, cover)
            }
            return out
        }
        val steps = (length / 4).coerceIn(5, 40)
        background.draw(filled(0.0), area.x - edge, area.y - edge)
        return Painted(area.x - edge, area.y - edge, (1..steps).map { filled(length.toDouble() * it / steps) })
    }

    /**
     * An arc along the edge of the dial, drawn anew, because hands may cover parts of it in the picture. One with stripes gets
     * a picture of every level, as the watch only draws plain lines.
     */
    private fun rim(source: RgbaImage, background: RgbaImage, arc: MeterShape.Arc, meter: Meter): Painted {
        val half = arc.width / 2.0
        val left = background.width; val area = intArrayOf(left, background.height, -1, -1)
        for (y in 0 until background.height) for (x in 0 until background.width) {
            val away = arc.distance(x.toDouble(), y.toDouble())
            if (away > half + 3) continue
            area[0] = min(area[0], x); area[1] = min(area[1], y); area[2] = max(area[2], x); area[3] = max(area[3], y)
            // The dial beside it, for the blurred edge.
            val dx = (x - arc.centerX).toDouble()
            val dy = (y - arc.centerY).toDouble()
            val r = max(1.0, hypot(dx, dy))
            fun beside(by: Double) = background.sample(arc.centerX + dx / r * by, arc.centerY + dy / r * by)
            val paper = listOf(beside(arc.radius - half - 5), beside(arc.radius + half + 5)).minBy { colorDistance(it, RgbaImage.BLACK) }
            background[x, y] = mix(paper, meter.unlit, (half + 0.5 - away).coerceIn(0.0, 1.0))
        }
        if (arc.stripes == 0 || area[2] < 0) return Painted(arc.bounds.x, arc.bounds.y, emptyList())
        val x0 = area[0]; val y0 = area[1]
        val size = abs(arc.sweep).toDouble()
        val cap = half / arc.radius * 180 / PI
        val pitch = (size + cap * 2) / arc.stripes
        // About as wide as the gaps, unless the picture shows otherwise.
        val thick = pitch * stripeShare(source, arc, meter)
        val frame = RgbaImage(area[2] - x0 + 1, area[3] - y0 + 1)
        return Painted(x0, y0, (0 until arc.stripes).map { stripe ->
            val middle = -cap + (stripe + 0.5) * pitch
            for (y in 0 until frame.height) for (x in 0 until frame.width) {
                val px = (x + x0).toDouble()
                val py = (y + y0).toDouble()
                val off = abs(arc.along(atan2(px - arc.centerX, arc.centerY - py) * 180 / PI) - middle)
                if (off > pitch) continue
                val cover = min(half + 0.5 - arc.distance(px, py), (thick / 2 - off) * PI / 180 * arc.radius + 0.5).coerceIn(0.0, 1.0)
                if (cover > 0) frame.blend(x, y, argbOf((cover * 255).roundToInt(), meter.lit.r, meter.lit.g, meter.lit.b))
            }
            frame.copy()
        })
    }

    /** How much of a striped arc its stripes take up. */
    private fun stripeShare(source: RgbaImage, arc: MeterShape.Arc, meter: Meter): Double {
        val lit = (0..(abs(arc.sweep) * meter.filled * 4).toInt()).map { step ->
            val angle = (arc.start + (if (arc.sweep < 0) -1 else 1) * step / 4.0) * PI / 180
            source.sample(arc.centerX + arc.radius * sin(angle), arc.centerY - arc.radius * cos(angle))
        }.filter { min(colorDistance(it, meter.lit), colorDistance(it, meter.unlit)) < 60 }
        if (lit.size < 20) return 0.5
        return (lit.count { colorDistance(it, meter.lit) < colorDistance(it, meter.unlit) }.toDouble() / lit.size).coerceIn(0.25, 0.75)
    }

    /** Covers the filled part of an arc with the look of the rest of its track. */
    private fun empty(source: RgbaImage, background: RgbaImage, arc: MeterShape.Arc, meter: Meter) {
        val end = arc.sweep * meter.filled
        val spare = max(4.0, arc.sweep - end - 12)
        val reach = arc.width / 2.0 + 2.5
        for (y in 0 until source.height) for (x in 0 until source.width) {
            val dx = (x - arc.centerX).toDouble()
            val dy = (y - arc.centerY).toDouble()
            val r = hypot(dx, dy)
            if (abs(r - arc.radius) > reach) continue
            var angle = (atan2(dx, -dy) * 180 / PI - arc.start).mod(360.0)
            if (angle > 356) angle -= 360
            if (angle > end + 3) continue
            val from = (arc.start + end + 6 + (angle + 4).mod(spare)) * PI / 180
            background[x, y] = source.sample(arc.centerX + r * sin(from), arc.centerY - r * cos(from))
        }
    }

    private fun crop(image: RgbaImage, box: Box, edge: Int): RgbaImage {
        val out = RgbaImage(box.w + edge * 2, box.h + edge * 2)
        for (y in 0 until out.height) for (x in 0 until out.width) {
            out[x, y] = image[(box.x - edge + x).coerceIn(0, image.width - 1), (box.y - edge + y).coerceIn(0, image.height - 1)]
        }
        return out
    }

    private fun mix(p: Int, q: Int, t: Double) =
        argbOf(255, (p.r + (q.r - p.r) * t).roundToInt(), (p.g + (q.g - p.g) * t).roundToInt(), (p.b + (q.b - p.b) * t).roundToInt())
}

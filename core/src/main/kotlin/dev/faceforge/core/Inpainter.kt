package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** true = this pixel must be replaced. */
class Mask(val width: Int, val height: Int) {
    val bits = BooleanArray(width * height)
    operator fun get(x: Int, y: Int) = x in 0 until width && y in 0 until height && bits[y * width + x]

    fun addBox(box: Box, grow: Int = 0) {
        for (y in max(0, box.y - grow) until min(height, box.y + box.h + grow))
            for (x in max(0, box.x - grow) until min(width, box.x + box.w + grow)) bits[y * width + x] = true
    }

    /** Marks the capsule covered by a hand, tail included. */
    fun addHand(cx: Int, cy: Int, pose: HandPose, grow: Int) {
        val rad = pose.angle * PI / 180
        val dx = sin(rad)
        val dy = -cos(rad)
        for (y in 0 until height) for (x in 0 until width) {
            val px = (x - cx).toDouble()
            val py = (y - cy).toDouble()
            if (pose.from > 0 && px * dx + py * dy < pose.from) continue
            val along = (px * dx + py * dy).coerceIn(-pose.tail.toDouble() - grow, pose.length.toDouble() + grow)
            if (hypot(px - along * dx, py - along * dy) <= pose.halfWidth + grow) bits[y * width + x] = true
        }
    }

    /** The same, without the dial that shows through a hand that is only an outline. */
    fun addHand(source: RgbaImage, cx: Int, cy: Int, pose: HandPose, grow: Int) {
        val whole = Mask(width, height).also { it.addHand(cx, cy, pose, grow) }
        val color = pose.outline
        if (color != null) {
            val ink = Mask(width, height).also { m -> for (i in bits.indices) m.bits[i] = whole.bits[i] && colorDistance(source.argb[i], color) < 150 }.grown(3)
            for (i in bits.indices) whole.bits[i] = whole.bits[i] && ink.bits[i]
        }
        for (i in bits.indices) if (whole.bits[i]) bits[i] = true
    }

    /** The same area, [by] pixels larger on every side. */
    fun grown(by: Int): Mask {
        val out = Mask(width, height)
        for (y in 0 until height) for (x in 0 until width) if (bits[y * width + x]) {
            for (dy in -by..by) for (dx in -by..by) {
                if (dx * dx + dy * dy <= by * by + 1 && x + dx in 0 until width && y + dy in 0 until height) out.bits[(y + dy) * width + x + dx] = true
            }
        }
        return out
    }

    /** Without gaps and notches that are at most twice [by] wide. */
    fun closed(by: Int): Mask {
        val outside = Mask(width, height).also { m -> grown(by).bits.forEachIndexed { i, on -> m.bits[i] = !on } }.grown(by)
        return Mask(width, height).also { m -> for (i in bits.indices) m.bits[i] = bits[i] || !outside.bits[i] }
    }

    /** Without everything that reaches less than [reach] pixels to each side. */
    fun wide(reach: Double): Mask {
        val depth = depth()
        val away = Mask(width, height).also { m -> for (i in bits.indices) m.bits[i] = depth[i] > reach }.away()
        return Mask(width, height).also { m -> for (i in bits.indices) m.bits[i] = bits[i] && away[i] <= reach }
    }

    /** How far each pixel is from the closest one of this area, in pixels. */
    fun away() = distance(to = true)

    /** How far each pixel of this area is from its edge. */
    fun depth() = distance(to = false)

    private fun distance(to: Boolean): DoubleArray {
        val d = DoubleArray(bits.size) { if (bits[it] == to) 0.0 else 1e6 }
        fun pass(ys: IntProgression, xs: IntProgression, s: Int) {
            for (y in ys) for (x in xs) {
                var least = d[y * width + x]
                fun from(dx: Int, dy: Int, by: Double) { if (x + dx in 0 until width && y + dy in 0 until height) least = min(least, d[(y + dy) * width + x + dx] + by) }
                from(-s, 0, 1.0); from(0, -s, 1.0); from(-s, -s, 1.4); from(s, -s, 1.4)
                d[y * width + x] = least
            }
        }
        pass(0 until height, 0 until width, 1)
        pass(height - 1 downTo 0, width - 1 downTo 0, -1)
        return d
    }

    fun addDisc(cx: Int, cy: Int, radius: Int) {
        for (y in 0 until height) for (x in 0 until width)
            if (hypot((x - cx).toDouble(), (y - cy).toDouble()) <= radius) bits[y * width + x] = true
    }
}

object Inpainter {
    /** Without hands that are bars, so that what they cross can be read. */
    fun withoutHands(image: RgbaImage, hands: AnalogHands): RgbaImage? {
        val bars = hands.all.filter { it.cut == null }.ifEmpty { return null }
        val mask = Mask(image.width, image.height)
        bars.forEach { mask.addHand(image, hands.centerX, hands.centerY, it, grow = if (it.halfWidth > 2) 2 else 1) }
        return fillAlongRings(image, mask, hands.centerX, hands.centerY)
    }

    /**
     * For analog hands. Each hidden pixel is filled from the nearest visible pixels on the SAME
     * circle around the dial centre, so rings, tick tracks and sunburst textures survive.
     */
    fun fillAlongRings(image: RgbaImage, mask: Mask, cx: Int, cy: Int): RgbaImage {
        val out = image.copy()
        val leftovers = Mask(image.width, image.height)
        /** The usual colour of each ring, by its radius. */
        val usual = HashMap<Int, Int>()
        fun usual(radius: Int) = usual.getOrPut(radius) {
            val seen = (0 until 360 step 2).mapNotNull { a ->
                val sx = (cx + radius * sin(a * PI / 180)).roundToInt()
                val sy = (cy - radius * cos(a * PI / 180)).roundToInt()
                if (image.contains(sx, sy) && !mask[sx, sy]) image[sx, sy] else null
            }
            fun mid(channel: (Int) -> Int) = if (seen.isEmpty()) 0 else seen.map(channel).sorted()[seen.size / 2]
            argbOf(255, mid { it.r }, mid { it.g }, mid { it.b })
        }
        for (y in 0 until image.height) for (x in 0 until image.width) {
            if (!mask[x, y]) continue
            val radius = hypot((x - cx).toDouble(), (y - cy).toDouble())
            val start = kotlin.math.atan2((x - cx).toDouble(), (cy - y).toDouble())
            val step = 1.0 / max(radius, 1.0)
            val limit = (PI / step).toInt()
            fun probe(direction: Int): Pair<Int, Int>? {
                for (k in 1..limit) {
                    val t = start + direction * k * step
                    val sx = (cx + radius * sin(t)).roundToInt()
                    val sy = (cy - radius * cos(t)).roundToInt()
                    if (image.contains(sx, sy) && !mask[sx, sy]) return image[sx, sy] to k
                }
                return null
            }
            val left = probe(-1)
            val right = probe(1)
            if (left == null || right == null) {
                leftovers.bits[y * image.width + x] = true
            } else if (colorDistance(left.first, right.first) > 50) {
                // A letter or icon ends on one side. Blending would draw it out into a smear.
                val own = usual(radius.roundToInt())
                out[x, y] = if (colorDistance(left.first, own) < colorDistance(right.first, own)) left.first else right.first
            } else {
                val t = left.second.toDouble() / (left.second + right.second)
                out[x, y] = lerp(left.first, right.first, t)
            }
        }
        return if (leftovers.bits.any { it }) fillSmooth(out, leftovers) else out
    }

    /** For text boxes. Push-pull pyramid fill: smooth, fast, no OpenCV needed. */
    fun fillSmooth(image: RgbaImage, mask: Mask, ignore: BooleanArray? = null): RgbaImage {
        class Level(val w: Int, val h: Int) {
            val c = Array(3) { FloatArray(w * h) }
            val weight = FloatArray(w * h)
        }
        val base = Level(image.width, image.height)
        for (i in image.argb.indices) if (!mask.bits[i] && ignore?.get(i) != true) {
            base.c[0][i] = image.argb[i].r.toFloat()
            base.c[1][i] = image.argb[i].g.toFloat()
            base.c[2][i] = image.argb[i].b.toFloat()
            base.weight[i] = 1f
        }
        val levels = mutableListOf(base)
        while (levels.last().w > 1 || levels.last().h > 1) {
            val s = levels.last()
            val d = Level((s.w + 1) / 2, (s.h + 1) / 2)
            for (y in 0 until s.h) for (x in 0 until s.w) {
                val si = y * s.w + x
                val di = (y / 2) * d.w + x / 2
                if (s.weight[si] == 0f) continue
                for (k in 0..2) d.c[k][di] += s.c[k][si] * s.weight[si]
                d.weight[di] += s.weight[si]
            }
            for (i in d.weight.indices) if (d.weight[i] > 0f) {
                for (k in 0..2) d.c[k][i] /= d.weight[i]
                d.weight[i] = 1f
            }
            levels += d
        }
        for (l in levels.size - 2 downTo 0) {
            val fine = levels[l]
            val coarse = levels[l + 1]
            for (y in 0 until fine.h) for (x in 0 until fine.w) {
                val i = y * fine.w + x
                if (fine.weight[i] > 0f) continue
                val fx = ((x + 0.5f) / 2 - 0.5f).coerceIn(0f, (coarse.w - 1).toFloat())
                val fy = ((y + 0.5f) / 2 - 0.5f).coerceIn(0f, (coarse.h - 1).toFloat())
                val x0 = fx.toInt(); val y0 = fy.toInt()
                val x1 = min(x0 + 1, coarse.w - 1); val y1 = min(y0 + 1, coarse.h - 1)
                val tx = fx - x0; val ty = fy - y0
                for (k in 0..2) {
                    val p = coarse.c[k]
                    val top = p[y0 * coarse.w + x0] * (1 - tx) + p[y0 * coarse.w + x1] * tx
                    val bottom = p[y1 * coarse.w + x0] * (1 - tx) + p[y1 * coarse.w + x1] * tx
                    fine.c[k][i] = top * (1 - ty) + bottom * ty
                }
            }
        }
        val out = image.copy()
        for (i in out.argb.indices) if (mask.bits[i]) {
            out.argb[i] = argbOf(255, base.c[0][i].roundToInt(), base.c[1][i].roundToInt(), base.c[2][i].roundToInt())
        }
        return out
    }

    private fun lerp(p: Int, q: Int, t: Double): Int = argbOf(
        255,
        (p.r + (q.r - p.r) * t).roundToInt(),
        (p.g + (q.g - p.g) * t).roundToInt(),
        (p.b + (q.b - p.b) * t).roundToInt(),
    )
}

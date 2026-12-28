package dev.faceforge.core

import kotlin.math.max
import kotlin.math.min

/** Finds the bits of old text that a box misses, so that no trace of them stays in the background. */
object Leftovers {
    private const val INK = 60

    /** Whole letters that a box covers in part, and a degree or percent sign right behind a number. */
    fun around(image: RgbaImage, box: Box, kind: ComplicationKind?): BooleanArray {
        val out = BooleanArray(image.argb.size)
        val paper = ColorPicker.background(image, box)
        val left = max(0, box.x - box.h * 4 / 5)
        val right = min(image.width - 1, box.x + box.w + box.h * 4 / 5)
        val top = max(0, box.y - box.h * 3 / 10)
        // A "y" hangs far below its line.
        val bottom = min(image.height - 1, box.y + box.h + if (kind == ComplicationKind.DATE) box.h / 2 else box.h * 3 / 10)
        val seen = BooleanArray(image.argb.size)
        val open = ArrayDeque<Int>()
        for (y in top..bottom) for (x in left..right) {
            val from = y * image.width + x
            if (seen[from] || colorDistance(image.argb[from], paper) < INK) continue
            // One shape. What runs on beyond the area is a line or a ring, and stays.
            val shape = ArrayList<Int>()
            var inside = true
            var covered = false
            var minX = x; var maxY = y
            seen[from] = true; open += from
            while (open.isNotEmpty()) {
                val i = open.removeLast()
                shape += i
                val px = i % image.width; val py = i / image.width
                if (px == left || px == right || py == top || py == bottom) inside = false
                if (px in box.x until box.x + box.w && py in box.y until box.y + box.h) covered = true
                minX = min(minX, px); maxY = max(maxY, py)
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = px + dx; val ny = py + dy
                    if (nx !in left..right || ny !in top..bottom) continue
                    val n = ny * image.width + nx
                    if (!seen[n] && colorDistance(image.argb[n], paper) >= INK) { seen[n] = true; open += n }
                }
            }
            val end = box.x + box.w
            val sign = (kind == ComplicationKind.TEMPERATURE && maxY < box.centerY || kind == ComplicationKind.BATTERY) && minX in end..end + box.h * 3 / 10
            if (!inside || !covered && !sign) continue
            for (i in shape) for (dy in -2..2) for (dx in -2..2) {
                val nx = i % image.width + dx; val ny = i / image.width + dy
                if (image.contains(nx, ny)) out[ny * image.width + nx] = true
            }
        }
        return out
    }

    /** Shapes that only touch the margin of [grow] pixels around [box], such as the marks of the dial. They are not part of the text. */
    fun beside(image: RgbaImage, box: Box, grow: Int): BooleanArray {
        val out = BooleanArray(image.argb.size)
        val seen = BooleanArray(image.argb.size)
        val paper = ColorPicker.background(image, box)
        fun inside(x: Int, y: Int, by: Int) = x in box.x - by until box.x + box.w + by && y in box.y - by until box.y + box.h + by
        val reach = grow + 24
        val open = ArrayDeque<Int>()
        for (y in max(0, box.y - grow) until min(image.height, box.y + box.h + grow)) for (x in max(0, box.x - grow) until min(image.width, box.x + box.w + grow)) {
            val from = y * image.width + x
            if (seen[from] || inside(x, y, 0) || colorDistance(image.argb[from], paper) < INK) continue
            val shape = ArrayList<Int>()
            var text = false
            seen[from] = true; open += from
            while (open.isNotEmpty()) {
                val i = open.removeLast()
                shape += i
                val px = i % image.width; val py = i / image.width
                if (inside(px, py, 0)) text = true
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = px + dx; val ny = py + dy
                    if (!image.contains(nx, ny) || !inside(nx, ny, reach)) continue
                    val n = ny * image.width + nx
                    if (!seen[n] && colorDistance(image.argb[n], paper) >= INK) { seen[n] = true; open += n }
                }
            }
            if (!text && shape.size >= 6) for (i in shape) for (dy in -2..2) for (dx in -2..2) {
                val nx = i % image.width + dx; val ny = i / image.width + dy
                if (image.contains(nx, ny) && !inside(nx, ny, 0)) out[ny * image.width + nx] = true
            }
        }
        return out
    }

    /**
     * The pixels that must not colour what is filled in: all but those along the edge of [mask], which would let a dark
     * rim far away shine in, and those that stand out from the others there.
     */
    fun beside(image: RgbaImage, mask: Mask): BooleanArray {
        val out = BooleanArray(image.argb.size) { true }
        val w = image.width
        val near = 6
        val reach = 12
        val apart = ArrayList<Int>()
        val total = IntArray(4 * (w + 1) * (image.height + 1))
        // Sums over areas, to know the usual colour around each pixel without looking at every neighbour.
        for (y in 0 until image.height) for (x in 0 until w) {
            val i = y * w + x
            val at = 4 * ((y + 1) * (w + 1) + x + 1)
            val on = !mask.bits[i]
            val c = image.argb[i]
            val own = intArrayOf(if (on) 1 else 0, if (on) c.r else 0, if (on) c.g else 0, if (on) c.b else 0)
            for (k in 0..3) total[at + k] = own[k] + total[at - 4 + k] + total[at - 4 * (w + 1) + k] - total[at - 4 * (w + 1) - 4 + k]
        }
        fun sum(x0: Int, y0: Int, x1: Int, y1: Int, k: Int): Int {
            fun t(x: Int, y: Int) = total[4 * (y * (w + 1) + x) + k]
            return t(x1 + 1, y1 + 1) - t(x0, y1 + 1) - t(x1 + 1, y0) + t(x0, y0)
        }
        for (y in 0 until image.height) for (x in 0 until w) {
            val i = y * w + x
            if (mask.bits[i]) continue
            val nx0 = max(0, x - near); val ny0 = max(0, y - near); val nx1 = min(w - 1, x + near); val ny1 = min(image.height - 1, y + near)
            if (sum(nx0, ny0, nx1, ny1, 0) == (nx1 - nx0 + 1) * (ny1 - ny0 + 1)) continue // not beside the mask
            val x0 = max(0, x - reach); val y0 = max(0, y - reach); val x1 = min(w - 1, x + reach); val y1 = min(image.height - 1, y + reach)
            val n = sum(x0, y0, x1, y1, 0)
            val usual = argbOf(255, sum(x0, y0, x1, y1, 1) / n, sum(x0, y0, x1, y1, 2) / n, sum(x0, y0, x1, y1, 3) / n)
            out[i] = colorDistance(image.argb[i], usual) >= 40
            if (out[i]) apart += i
        }
        // The soft edge of a mark differs less than the mark itself, but would still glow into the filled area.
        for (i in apart) for (dy in -2..2) for (dx in -2..2) {
            val nx = i % w + dx; val ny = i / w + dy
            if (image.contains(nx, ny)) out[ny * w + nx] = true
        }
        return out
    }
}

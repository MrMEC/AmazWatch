package dev.faceforge.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** A picture of an arm, or of any other hand that is bent or leans. It turns on its own end, wherever that lies in the picture. */
internal class Limb private constructor(private val image: RgbaImage, private val distance: IntArray, private val far: Int) {
    private val w = image.width
    /** How wide the arm is close to its end. */
    private val thickness = (distance.count { it in far * 80 / 100..far * 90 / 100 } * 10.0 * STEP / far).coerceIn(1.0, far / 3.0 / STEP)

    /** The middle of the limb at a part of its length, from 0 at the tip to 1 at the end, where it is as far in as the arm is wide. */
    private fun middle(part: Double): Pair<Double, Double> {
        val reach = (thickness * STEP / 2).roundToInt().coerceAtLeast(STEP)
        val at = ((far - reach) * part).roundToInt()
        val pixels = distance.indices.filter { distance[it] in at - reach..at + reach }
        return pixels.sumOf { it % w }.toDouble() / pixels.size to pixels.sumOf { it / w }.toDouble() / pixels.size
    }

    /** The limb pointing straight up, with its tip [length] above the point it turns on. */
    fun sprite(length: Int, pivot: Double): HandSprite {
        val (px, py) = middle(pivot)
        // The end stays the end, also when it turns on a point further up.
        val (ex, ey) = middle(1.0)
        val tip = distance.indices.filter { distance[it] != NONE }.maxBy { hypot(it % w - ex, it / w - ey) }
        val dx = tip % w - px
        val dy = tip / w - py
        val scale = length / max(1.0, hypot(dx, dy))
        val turn = -atan2(dx, -dy)
        val c = cos(turn); val s = sin(turn)
        val small = image.resized(max(1, (w * scale).roundToInt()), max(1, (image.height * scale).roundToInt()))
        val sx = small.width.toDouble() / w; val sy = small.height.toDouble() / image.height
        val corners = listOf(0 to 0, w to 0, 0 to image.height, w to image.height).map { (x, y) ->
            val a = (x - px) * scale; val b = (y - py) * scale
            a * c - b * s to a * s + b * c
        }
        // As wide on both sides, which also makes the width odd, as the watch wants it.
        val half = ceil(corners.maxOf { abs(it.first) }).toInt() + 1
        val top = ceil(corners.maxOf { -it.second }).toInt().coerceAtLeast(0) + 1
        val bottom = ceil(corners.maxOf { it.second }).toInt().coerceAtLeast(0) + 1
        val out = RgbaImage(half * 2 + 1, top + bottom + 1)
        for (y in 0 until out.height) for (x in 0 until out.width) {
            val a = (x - half) / scale; val b = (y - top) / scale
            out[x, y] = small.sample((px + a * c + b * s + 0.5) * sx - 0.5, (py - a * s + b * c + 0.5) * sy - 0.5)
        }
        return cropped(out, half, top)
    }

    /** Without the empty space that the turning left. */
    private fun cropped(image: RgbaImage, pivotX: Int, pivotY: Int): HandSprite {
        var side = 1; var first = pivotY; var last = pivotY
        for (y in 0 until image.height) for (x in 0 until image.width) if (image[x, y].a > 0) { side = max(side, abs(x - pivotX)); first = minOf(first, y); last = max(last, y) }
        return HandSprite(image.part(pivotX - side, first, side * 2 + 1, last - first + 1), side, pivotY - first)
    }

    companion object {
        private const val STEP = 5
        private const val NONE = -1

        /** Null for an ordinary hand, which is the same on both sides. [image] points up. */
        fun of(image: RgbaImage): Limb? {
            val w = image.width; val h = image.height
            val solid = BooleanArray(w * h) { image.argb[it].a >= 128 }
            var same = 0; var all = 0
            for (y in 0 until h) for (x in 0 until w) {
                val one = solid[y * w + x]; val other = solid[y * w + w - 1 - x]
                if (one && other) same++
                if (one || other) all++
            }
            if (all == 0 || same > all * 0.85) return null
            // The largest piece, seen from its top: what is farthest along it is the other end.
            val part = pieces(solid, w).maxBy { it.size }
            val distance = walk(part, part.minBy { it / w }, w, h)
            val far = distance.max()
            return if (far < 20 * STEP) null else Limb(image, distance, far)
        }

        private fun pieces(solid: BooleanArray, w: Int): List<List<Int>> {
            val seen = BooleanArray(solid.size)
            return solid.indices.mapNotNull { first ->
                if (!solid[first] || seen[first]) return@mapNotNull null
                val part = arrayListOf(first)
                seen[first] = true
                var at = 0
                while (at < part.size) {
                    val i = part[at++]
                    fun visit(j: Int) { if (j in solid.indices && solid[j] && !seen[j]) { seen[j] = true; part += j } }
                    if (i % w > 0) visit(i - 1)
                    if (i % w < w - 1) visit(i + 1)
                    visit(i - w); visit(i + w)
                }
                part
            }
        }

        /** How far each pixel is from [start] along the piece, in fifths of a pixel. */
        private fun walk(part: List<Int>, start: Int, w: Int, h: Int): IntArray {
            val inside = BooleanArray(w * h).also { m -> part.forEach { m[it] = true } }
            val distance = IntArray(w * h) { NONE }
            val rings = ArrayList<ArrayList<Int>>()
            fun put(i: Int, d: Int) { while (rings.size <= d) rings += ArrayList<Int>(); rings[d].add(i) }
            put(start, 0)
            var d = 0
            while (d < rings.size) {
                for (i in rings[d].toList()) {
                    if (distance[i] != NONE) continue
                    distance[i] = d
                    for (dy in -1..1) for (dx in -1..1) {
                        val x = i % w + dx; val y = i / w + dy
                        if ((dx != 0 || dy != 0) && x in 0 until w && y in 0 until h && inside[y * w + x] && distance[y * w + x] == NONE) put(y * w + x, d + if (dx != 0 && dy != 0) 7 else STEP)
                    }
                }
                d++
            }
            return distance
        }
    }
}

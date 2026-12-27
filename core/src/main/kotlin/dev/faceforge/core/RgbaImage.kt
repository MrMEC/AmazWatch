package dev.faceforge.core

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.floor
import kotlin.math.roundToInt

/** Straight-alpha ARGB image with no Android dependency, so the pipeline can be tested on a JVM. */
class RgbaImage(val width: Int, val height: Int, val argb: IntArray = IntArray(width * height)) {
    init {
        require(width > 0 && height > 0 && argb.size == width * height) { "Bad image size ${width}x$height" }
    }

    operator fun get(x: Int, y: Int): Int = argb[y * width + x]
    operator fun set(x: Int, y: Int, color: Int) { argb[y * width + x] = color }
    fun contains(x: Int, y: Int) = x in 0 until width && y in 0 until height
    fun copy() = RgbaImage(width, height, argb.copyOf())
    val isOpaque: Boolean get() = argb.all { it ushr 24 == 0xFF }

    /** Bilinear sample with premultiplied weighting. Outside the image is transparent. */
    fun sample(x: Double, y: Double): Int {
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        var a = 0.0; var r = 0.0; var g = 0.0; var b = 0.0
        for (j in 0..1) for (i in 0..1) {
            if (!contains(x0 + i, y0 + j)) continue
            val weight = (if (i == 0) 1 - fx else fx) * (if (j == 0) 1 - fy else fy)
            val c = this[x0 + i, y0 + j]
            val wa = weight * c.a
            a += wa; r += wa * c.r; g += wa * c.g; b += wa * c.b
        }
        if (a < 0.5) return 0
        return argbOf(a.roundToInt(), (r / a).roundToInt(), (g / a).roundToInt(), (b / a).roundToInt())
    }

    /** Alpha-composites [top] at (left, topY). */
    fun draw(top: RgbaImage, left: Int, topY: Int) {
        for (y in 0 until top.height) for (x in 0 until top.width) {
            if (contains(left + x, topY + y)) blend(left + x, topY + y, top[x, y])
        }
    }

    fun blend(x: Int, y: Int, src: Int) {
        val sa = src.a
        if (sa == 0) return
        val dst = this[x, y]
        if (sa == 255) { this[x, y] = src; return }
        val da = dst.a
        val outA = sa + da * (255 - sa) / 255
        fun mix(s: Int, d: Int) = (s * sa + d * da * (255 - sa) / 255) / outA
        this[x, y] = argbOf(outA, mix(src.r, dst.r), mix(src.g, dst.g), mix(src.b, dst.b))
    }

    /** Area-averaged downscale (good enough for the 466 -> 314 preview). */
    fun scaledTo(w: Int, h: Int): RgbaImage {
        val out = RgbaImage(w, h)
        val sx = width.toDouble() / w
        val sy = height.toDouble() / h
        for (y in 0 until h) for (x in 0 until w) {
            var a = 0; var r = 0; var g = 0; var b = 0
            for (j in 0..2) for (i in 0..2) {
                val c = this[
                    ((x + (i + 0.5) / 3) * sx).toInt().coerceIn(0, width - 1),
                    ((y + (j + 0.5) / 3) * sy).toInt().coerceIn(0, height - 1),
                ]
                a += c.a; r += c.r * c.a; g += c.g * c.a; b += c.b * c.a
            }
            if (a > 0) out[x, y] = argbOf(a / 9, r / a, g / a, b / a)
        }
        return out
    }

    /** At any size: averaged when it gets smaller, smooth when it gets larger. */
    fun resized(w: Int, h: Int): RgbaImage {
        if (w == width && h == height) return this
        if (w <= width && h <= height) return scaledTo(w, h)
        val out = RgbaImage(w, h)
        for (y in 0 until h) for (x in 0 until w) {
            // Kept inside the picture, so its edges do not fade.
            out[x, y] = sample(((x + 0.5) * width / w - 0.5).coerceIn(0.0, width - 1.0), ((y + 0.5) * height / h - 0.5).coerceIn(0.0, height - 1.0))
        }
        return out
    }

    fun part(x: Int, y: Int, w: Int, h: Int) = RgbaImage(w, h).also { for (row in 0 until h) argb.copyInto(it.argb, row * w, (y + row) * width + x, (y + row) * width + x + w) }

    /** Without see-through rows and columns at the edges. */
    fun trimmed(): RgbaImage {
        var left = width; var right = -1; var top = height; var bottom = -1
        for (y in 0 until height) for (x in 0 until width) if (this[x, y].a > 16) {
            left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y); bottom = maxOf(bottom, y)
        }
        return if (right < 0) this else part(left, top, right - left + 1, bottom - top + 1)
    }

    /** Left and right swapped. */
    fun mirrored() = RgbaImage(width, height, IntArray(argb.size) { argb[it - it % width + width - 1 - it % width] })

    /** Turned clockwise by a number of quarter turns. */
    fun turned(quarters: Int): RgbaImage = when (quarters.mod(4)) {
        0 -> this
        2 -> RgbaImage(width, height, argb.reversedArray())
        else -> RgbaImage(height, width).also { out ->
            for (y in 0 until height) for (x in 0 until width) {
                if (quarters.mod(4) == 1) out[height - 1 - y, x] = this[x, y] else out[y, width - 1 - x] = this[x, y]
            }
        }
    }

    /** Paints everything outside the round panel black and makes the image opaque. */
    fun circularMasked(): RgbaImage {
        val out = copy()
        val c = (width - 1) / 2.0
        val r2 = (width / 2.0) * (width / 2.0)
        for (y in 0 until height) for (x in 0 until width) {
            val inside = (x - c) * (x - c) + (y - c) * (y - c) <= r2
            val p = this[x, y]
            out[x, y] = if (inside) {
                argbOf(255, p.r * p.a / 255, p.g * p.a / 255, p.b * p.a / 255)
            } else BLACK
        }
        return out
    }

    fun toPng(): ByteArray {
        val raw = ByteArray((width * 4 + 1) * height)
        var o = 0
        for (y in 0 until height) {
            raw[o++] = 0
            for (x in 0 until width) {
                val c = this[x, y]
                raw[o++] = c.r.toByte(); raw[o++] = c.g.toByte(); raw[o++] = c.b.toByte(); raw[o++] = c.a.toByte()
            }
        }
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val header = be32(width) + be32(height) + byteArrayOf(8, 6, 0, 0, 0)
        out.write(pngChunk("IHDR", header))
        out.write(pngChunk("IDAT", deflate(raw)))
        out.write(pngChunk("IEND", ByteArray(0)))
        return out.toByteArray()
    }

    companion object {
        const val BLACK: Int = 0xFF shl 24

        private fun be32(v: Int) =
            byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

        private fun pngChunk(type: String, data: ByteArray): ByteArray {
            val body = type.toByteArray(Charsets.US_ASCII) + data
            val crc = CRC32().apply { update(body) }.value.toInt()
            return be32(data.size) + body + be32(crc)
        }

        private fun deflate(raw: ByteArray): ByteArray {
            val deflater = Deflater()
            deflater.setInput(raw)
            deflater.finish()
            val buffer = ByteArray(32 * 1024)
            val out = ByteArrayOutputStream()
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
            deflater.end()
            return out.toByteArray()
        }
    }
}

val Int.a: Int get() = this ushr 24
val Int.r: Int get() = (this ushr 16) and 0xFF
val Int.g: Int get() = (this ushr 8) and 0xFF
val Int.b: Int get() = this and 0xFF

fun argbOf(a: Int, r: Int, g: Int, b: Int): Int =
    (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

/** Largest per-channel difference, 0..255. */
fun colorDistance(p: Int, q: Int): Int =
    maxOf(kotlin.math.abs(p.r - q.r), kotlin.math.abs(p.g - q.g), kotlin.math.abs(p.b - q.b))

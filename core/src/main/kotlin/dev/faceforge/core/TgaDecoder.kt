package dev.faceforge.core

import java.io.IOException

/** Reads the pictures inside a face file, which are TGA whatever their name says. The counterpart of [TgaEncoder]. */
object TgaDecoder {
    fun decode(file: ByteArray): RgbaImage = try { read(file) } catch (e: IndexOutOfBoundsException) { throw IOException("This picture is damaged.", e) }

    private fun read(file: ByteArray): RgbaImage {
        fun u8(at: Int) = file[at].toInt() and 0xFF
        fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
        val type = u8(2)
        val indexed = type == 1 || type == 9
        if (!indexed && type != 2 && type != 10) throw IOException("Unknown kind of picture")
        val stride = u16(12)
        val height = u16(14)
        val depth = u8(16) / 8
        if (stride !in 1..2048 || height !in 1..2048 || depth !in 1..4) throw IOException("Unknown kind of picture")
        val named = u8(0) >= 6 && String(file, 18, 4, Charsets.US_ASCII) == "SOMH"
        val width = if (named) u16(22).takeIf { it in 1..stride } ?: stride else stride

        val paletteAt = 18 + u8(0)
        val entry = u8(7) / 8
        var at = paletteAt + if (u8(1) == 1) u16(5) * entry else 0
        fun pixel(p: Int): Int = when {
            indexed -> (paletteAt + u8(p) * entry).let { argbOf(if (entry == 4) u8(it + 3) else 255, u8(it), u8(it + 1), u8(it + 2)) }
            depth == 2 -> u16(p).let { argbOf(255, (it shr 11) * 255 / 31, (it shr 5 and 63) * 255 / 63, (it and 31) * 255 / 31) }
            depth >= 3 -> argbOf(if (depth == 4) u8(p + 3) else 255, u8(p + 2), u8(p + 1), u8(p))
            else -> throw IOException("Unknown kind of picture")
        }
        val pixels = IntArray(stride * height)
        var done = 0
        while (done < pixels.size) {
            if (type < 9) { pixels[done++] = pixel(at); at += depth; continue }
            val head = u8(at++) // packed: a run of one colour, or a stretch of different ones
            val same = head and 0x80 != 0
            repeat(minOf((head and 0x7F) + 1, pixels.size - done)) { pixels[done++] = pixel(at); if (!same) at += depth }
            if (same) at += depth
        }
        val fromTop = u8(17) and 0x20 != 0
        return RgbaImage(width, height).also { for (y in 0 until height) pixels.copyInto(it.argb, y * width, (if (fromTop) y else height - 1 - y) * stride, (if (fromTop) y else height - 1 - y) * stride + width) }
    }
}

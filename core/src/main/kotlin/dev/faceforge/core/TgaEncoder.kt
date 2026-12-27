package dev.faceforge.core

import java.io.ByteArrayOutputStream

/**
 * Zepp OS does not decode real PNGs from a package. The official packager rewrites every asset
 * as a TGA variant but KEEPS the .png file name. This is that conversion for the GTR 4 (chip
 * family "NXP" in Zepp's tooling) and the Active 2 ("ZPS"). They differ only in transparency:
 *
 *   - 18-byte TGA header, top-left origin
 *   - 46-byte image id: "SOMH", then the real width as uint16 LE
 *   - rows padded to a multiple of 16 pixels
 *   - opaque image  -> type 2, RGB565 little endian
 *   - with alpha    -> type 1, 8-bit indices into 256 palette entries stored R,G,B,A;
 *                      multiplied by alpha on NXP, untouched on ZPS
 *
 * VERIFY for other watches: older chips use a different palette byte order and row alignment.
 */
object TgaEncoder {
    private const val ID_LENGTH = 46

    /** [indexed] takes half the space, with at most 255 colours. */
    fun encode(image: RgbaImage, premultiplied: Boolean, indexed: Boolean = !image.isOpaque): ByteArray =
        if (indexed) encodeIndexed(image, premultiplied) else encode565(image, premultiplied)

    fun paddedWidth(width: Int): Int = (width + 15) / 16 * 16

    private fun header(image: RgbaImage, indexed: Boolean, premultiplied: Boolean): ByteArray {
        val h = ByteArray(18 + ID_LENGTH)
        val stride = paddedWidth(image.width)
        h[0] = ID_LENGTH.toByte()
        if (indexed) {
            h[1] = 1            // has a colour map
            h[2] = 1            // colour-mapped, uncompressed
            h[6] = 1            // 256 entries (uint16 LE at offset 5)
            h[7] = 32           // bits per entry
        } else {
            h[2] = 2            // true colour, uncompressed
        }
        h[12] = stride.toByte(); h[13] = (stride ushr 8).toByte()
        h[14] = image.height.toByte(); h[15] = (image.height ushr 8).toByte()
        h[16] = if (indexed) 8 else 16
        h[17] = 0x20            // rows run top to bottom
        "SOMH".toByteArray(Charsets.US_ASCII).copyInto(h, 18)
        h[22] = image.width.toByte(); h[23] = (image.width ushr 8).toByte()
        h[26] = if (premultiplied) 0 else 1
        return h
    }

    private fun encode565(image: RgbaImage, premultiplied: Boolean): ByteArray {
        val stride = paddedWidth(image.width)
        val out = ByteArrayOutputStream()
        out.write(header(image, indexed = false, premultiplied))
        for (y in 0 until image.height) for (x in 0 until stride) {
            val c = if (x < image.width) image[x, y] else 0
            val v = ((c.r shr 3) shl 11) or ((c.g shr 2) shl 5) or (c.b shr 3)
            out.write(v and 0xFF)
            out.write(v ushr 8)
        }
        return out.toByteArray()
    }

    private fun encodeIndexed(image: RgbaImage, premultiplied: Boolean): ByteArray {
        val (palette, indexOf) = Palette.build(image)
        val stride = paddedWidth(image.width)
        val out = ByteArrayOutputStream()
        out.write(header(image, indexed = true, premultiplied))
        for (i in 0 until 256) {
            val c = palette.getOrElse(i) { 0 }
            val scale = if (premultiplied) c.a else 255
            out.write(c.r * scale / 255); out.write(c.g * scale / 255); out.write(c.b * scale / 255); out.write(c.a)
        }
        for (y in 0 until image.height) for (x in 0 until stride) {
            // Entry 0 is always fully transparent, so padding never shows.
            out.write(if (x < image.width) indexOf(image[x, y]) else 0)
        }
        return out.toByteArray()
    }
}

/** Median-cut quantiser. Entry 0 is reserved for transparent. */
internal object Palette {
    private class Bucket(val colors: List<Int>, val counts: Map<Int, Int>) {
        private fun range(ch: (Int) -> Int) = colors.maxOf(ch) - colors.minOf(ch)
        val widest: Pair<Int, (Int) -> Int> by lazy {
            // Alpha is weighted up: banded edges are more visible than a small colour shift.
            listOf<Pair<Int, (Int) -> Int>>(
                range { it.a } * 2 to { it.a },
                range { it.r } to { it.r },
                range { it.g } to { it.g },
                range { it.b } to { it.b },
            ).maxBy { it.first }
        }

        fun split(): Pair<Bucket, Bucket> {
            val sorted = colors.sortedBy(widest.second)
            val half = sorted.sumOf { counts.getValue(it).toLong() } / 2
            var seen = 0L
            var cut = sorted.indexOfFirst { seen += counts.getValue(it); seen >= half } + 1
            cut = cut.coerceIn(1, sorted.size - 1)
            return Bucket(sorted.subList(0, cut), counts) to Bucket(sorted.subList(cut, sorted.size), counts)
        }

        fun average(): Int {
            var n = 0L; var a = 0L; var r = 0L; var g = 0L; var b = 0L
            for (c in colors) {
                val k = counts.getValue(c).toLong()
                n += k; a += k * c.a; r += k * c.r; g += k * c.g; b += k * c.b
            }
            return argbOf((a / n).toInt(), (r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        }
    }

    fun build(image: RgbaImage): Pair<List<Int>, (Int) -> Int> {
        val counts = HashMap<Int, Int>()
        for (c in image.argb) if (c.a > 0) counts.merge(c, 1, Int::plus)
        if (counts.isEmpty()) return listOf(0) to { 0 }

        val buckets = mutableListOf(Bucket(counts.keys.toList(), counts))
        while (buckets.size < 255) {
            val target = buckets.filter { it.colors.size > 1 }.maxByOrNull { it.widest.first } ?: break
            buckets.remove(target)
            val (left, right) = target.split()
            buckets += left; buckets += right
        }
        val palette = ArrayList<Int>(256).apply { add(0) }
        val lookup = HashMap<Int, Int>()
        for (bucket in buckets) {
            palette += bucket.average()
            bucket.colors.forEach { lookup[it] = palette.size - 1 }
        }
        return palette to { c -> if (c.a == 0) 0 else lookup.getValue(c) }
    }
}

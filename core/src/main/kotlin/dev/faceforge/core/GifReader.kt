package dev.faceforge.core

import java.io.IOException
import kotlin.math.roundToInt

/** Reads the pictures of a GIF. Android can only play one, not hand out its pictures. */
class GifReader(private val file: ByteArray) {
    private class Frame(
        val x: Int, val y: Int, val w: Int, val h: Int, val interlaced: Boolean, val colors: IntArray,
        val transparent: Int, val after: Int, val codeSize: Int, val data: ByteArray,
    )

    /** Which pictures to show, at an even pace, because the watch cannot hold each one for its own time. */
    class Plan(val fps: Int, val picks: List<Int>, val shortened: Boolean)

    val width: Int
    val height: Int
    /** How long each picture shows, in milliseconds. */
    val delays: List<Int>
    private val frames = mutableListOf<Frame>()
    private var at = 0

    init {
        if (!isGif(file)) throw IOException("This is not a GIF.")
        at = 6
        try {
            width = short(); height = short()
            if (width == 0 || height == 0) throw IOException(DAMAGED)
            if (width.toLong() * height > MAX_PIXELS) throw IOException("This GIF is too large.")
            val flags = byte()
            at += 2
            val shared = if (flags and 0x80 != 0) colors(flags) else IntArray(0)
            delays = blocks(shared)
        } catch (e: IndexOutOfBoundsException) {
            throw IOException(DAMAGED, e)
        }
        if (frames.isEmpty()) throw IOException(DAMAGED)
    }

    private fun byte() = file[at++].toInt() and 0xFF
    private fun short() = byte() or (byte() shl 8)
    private fun colors(flags: Int) = IntArray(2 shl (flags and 7)) { argbOf(255, byte(), byte(), byte()) }

    private fun blocks(shared: IntArray): List<Int> {
        val delays = mutableListOf<Int>()
        var transparent = -1
        var after = 0
        var delay = 0
        // Many GIFs lack a proper end, so running out of data after a picture is fine.
        while (at < file.size) when (byte()) {
            0x21 -> {
                if (byte() == 0xF9 && at + 5 < file.size && file[at].toInt() == 4) {
                    at++
                    val flags = byte()
                    delay = short() * 10
                    val index = byte()
                    transparent = if (flags and 1 != 0) index else -1
                    after = flags shr 2 and 7
                }
                while (at < file.size) { val size = byte(); if (size == 0) break; at += size }
            }
            0x2C -> {
                if (at + 10 > file.size) break
                val x = short(); val y = short(); val w = short(); val h = short()
                val flags = byte()
                val colors = if (flags and 0x80 != 0) colors(flags) else shared
                val codeSize = byte()
                val data = java.io.ByteArrayOutputStream()
                while (at < file.size) {
                    val size = byte()
                    if (size == 0) break
                    data.write(file, at, minOf(size, file.size - at))
                    at += size
                }
                if (codeSize !in 1..8 || w == 0 || h == 0) throw IOException(DAMAGED)
                if (w.toLong() * h > MAX_PIXELS) throw IOException("This GIF is too large.")
                frames += Frame(x, y, w, h, flags and 0x40 != 0, colors, transparent, after, codeSize, data.toByteArray())
                delays += if (delay <= 10) 100 else delay // what browsers do
                transparent = -1; after = 0; delay = 0
            }
            0x3B -> break
            else -> if (frames.isEmpty()) throw IOException(DAMAGED) else break
        }
        return delays
    }

    fun plan(): Plan {
        val total = delays.sum()
        val own = (1000.0 / delays.min()).roundToInt().coerceIn(1, MAX_FPS)
        // A long GIF first gets fewer pictures a second, and only then loses its end.
        val fps = (MAX_FRAMES * 1000 / total).coerceIn(minOf(own, SMOOTH_FPS), own)
        val wanted = (total * fps / 1000.0).roundToInt().coerceAtLeast(minOf(delays.size, 2))
        val ends = delays.runningReduce(Int::plus)
        val picks = List(minOf(wanted, MAX_FRAMES)) { i -> ends.indexOfFirst { it > (i + 0.5) * total.coerceAtMost(wanted * 1000 / fps) / wanted }.let { p -> if (p < 0) delays.lastIndex else p } }
        return Plan(fps, picks, wanted > MAX_FRAMES)
    }

    /** Draws the pictures one after the other. The one passed to [show] is only valid during the call. */
    fun read(last: Int = delays.lastIndex, show: (Int, RgbaImage) -> Unit) {
        val canvas = RgbaImage(width, height)
        for (i in 0..last) {
            val frame = frames[i]
            val before = if (frame.after == 3) canvas.argb.copyOf() else null
            val pixels = unpack(frame)
            var row = 0
            // Interlaced pictures store every 8th row first, then the rows in between.
            val passes = if (frame.interlaced) listOf(0 to 8, 4 to 8, 2 to 4, 1 to 2) else listOf(0 to 1)
            for ((start, step) in passes) for (y in start until frame.h step step) {
                for (x in 0 until frame.w) {
                    val index = pixels[row * frame.w + x].toInt() and 0xFF
                    if (index == frame.transparent || index >= frame.colors.size) continue
                    if (canvas.contains(frame.x + x, frame.y + y)) canvas[frame.x + x, frame.y + y] = frame.colors[index]
                }
                row++
            }
            show(i, canvas)
            if (before != null) before.copyInto(canvas.argb)
            if (frame.after == 2) {
                for (y in frame.y until minOf(frame.y + frame.h, height)) for (x in frame.x until minOf(frame.x + frame.w, width)) canvas[x, y] = 0
            }
        }
    }

    /** LZW. Damaged data leaves the rest of the picture as colour 0 or, where there is one, see-through. */
    private fun unpack(frame: Frame): ByteArray {
        val out = ByteArray(frame.w * frame.h) { frame.transparent.coerceAtLeast(0).toByte() }
        val clear = 1 shl frame.codeSize
        val prefix = IntArray(4096)
        val suffix = ByteArray(4096)
        val stack = ByteArray(4097)
        for (i in 0 until clear) suffix[i] = i.toByte()
        var bits = 0; var held = 0
        var size = frame.codeSize + 1
        var next = clear + 2
        var old = -1
        var first = 0
        var o = 0
        for (b in frame.data) {
            held = held or ((b.toInt() and 0xFF) shl bits); bits += 8
            while (bits >= size) {
                val code = held and ((1 shl size) - 1)
                held = held ushr size; bits -= size
                if (code == clear) { size = frame.codeSize + 1; next = clear + 2; old = -1; continue }
                if (code == clear + 1 || code > next || (old < 0 && code >= clear) || (code == next && old < 0)) return out
                var n = 0
                var c = code
                if (code == next) { stack[n++] = first.toByte(); c = old }
                while (c >= clear) { stack[n++] = suffix[c]; c = prefix[c] }
                first = c
                stack[n++] = c.toByte()
                while (n > 0) { if (o == out.size) return out; out[o++] = stack[--n] }
                if (old >= 0 && next < 4096) {
                    prefix[next] = old; suffix[next] = first.toByte(); next++
                    if (next == 1 shl size && size < 12) size++
                }
                old = code
            }
        }
        return out
    }

    companion object {
        /** Zepp's own animated face shows 23 full-screen pictures at 25 a second. Its other examples use up to 36. */
        const val MAX_FRAMES = 36
        const val MAX_FPS = 15
        const val SMOOTH_FPS = 8
        private const val MAX_PIXELS = 16_000_000L
        private const val DAMAGED = "This GIF is damaged."

        fun isGif(file: ByteArray) = file.size > 13 && String(file, 0, 6, Charsets.US_ASCII).let { it == "GIF87a" || it == "GIF89a" }
    }
}

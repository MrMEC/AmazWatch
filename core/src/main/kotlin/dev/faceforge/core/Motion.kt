package dev.faceforge.core

import java.util.stream.IntStream

/** A picture in its place on the screen, or a looping animation when there are several. */
class Motion(val frames: List<RgbaImage>, val x: Int, val y: Int, val fps: Int) {
    val moves: Boolean get() = frames.size > 1

    /** The picture that shows some time after the start. */
    fun at(seconds: Double): RgbaImage = frames[(seconds * fps + 1e-6).toInt() % frames.size]

    /** Mirrored left to right, where a pixel goes from x to [axis] minus x. Null when nothing is left on the screen. */
    fun mirrored(axis: Int, screen: Int): Motion? {
        val w = frames.first().width; val h = frames.first().height
        val to = axis - x - w + 1
        val left = maxOf(0, -to)
        val width = minOf(w, screen - to) - left
        if (width <= 0) return null
        return Motion(inParallel(frames.size) { i -> frames[i].mirrored().let { if (width == w) it else it.part(left, 0, width, h) } }, to + left, y, fps)
    }

    fun looksLike(other: Motion): Boolean = x == other.x && y == other.y && frames.size == other.frames.size &&
        frames.indices.all { frames[it].width == other.frames[it].width && frames[it].argb.contentEquals(other.frames[it].argb) }

    companion object {
        const val FOLDER = "anim"

        /** A layer at its size on the watch, without what falls off the screen. Null when nothing is left. */
        fun of(layer: ImageLayer, screen: Int): Motion? {
            val box = layer.box
            val left = maxOf(0, -box.x); val top = maxOf(0, -box.y)
            val w = minOf(box.w, screen - box.x) - left; val h = minOf(box.h, screen - box.y) - top
            if (w <= 0 || h <= 0) return null
            val frames = layer.clip.frames
            return Motion(inParallel(frames.size) { frames[it].resized(box.w, box.h).part(left, top, w, h) }, box.x + left, box.y + top, layer.clip.fps)
        }

        /**
         * [pictures] are whole screens, of which the first is the background. Holds only what differs from it.
         * Null when nothing moves.
         */
        fun of(pictures: List<RgbaImage>, fps: Int): Motion? {
            val base = pictures.first()
            var left = base.width; var right = -1; var top = base.height; var bottom = -1
            for (picture in pictures) for (y in 0 until base.height) for (x in 0 until base.width) {
                if (!differs(picture[x, y], base[x, y])) continue
                left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y); bottom = maxOf(bottom, y)
            }
            if (right < 0) return null
            val frames = inParallel(pictures.size) { i ->
                RgbaImage(right - left + 1, bottom - top + 1).also { part ->
                    for (y in top..bottom) for (x in left..right) {
                        val pixel = pictures[i][x, y]
                        if (differs(pixel, base[x, y])) part[x - left, y - top] = onScreen(pixel)
                    }
                }
            }
            return Motion(frames, left, top, fps)
        }

        private fun differs(p: Int, q: Int) = onScreen(p) != onScreen(q)

        /** The colour as the watch stores backgrounds, with 5 or 6 bits per channel. */
        fun onScreen(c: Int): Int {
            val r = c.r shr 3; val g = c.g shr 2; val b = c.b shr 3
            return argbOf(255, r shl 3 or (r shr 2), g shl 2 or (g shr 4), b shl 3 or (b shr 2))
        }
    }
}

/** Runs [make] on all processor cores and keeps the order. */
internal fun <T : Any> inParallel(count: Int, make: (Int) -> T): List<T> {
    val out = arrayOfNulls<Any>(count)
    IntStream.range(0, count).parallel().forEach { out[it] = make(it) }
    @Suppress("UNCHECKED_CAST")
    return out.map { it as T }
}

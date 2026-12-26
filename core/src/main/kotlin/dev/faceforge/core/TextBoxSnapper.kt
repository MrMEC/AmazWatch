package dev.faceforge.core

import kotlin.math.max
import kotlin.math.min

/**
 * Text recognition places boxes roughly: one can cut off the first letter or reach into the gap beside
 * the word. This moves the left and right edges to where the letters really start and end.
 */
object TextBoxSnapper {
    fun snap(image: RgbaImage, box: Box, others: List<Box> = emptyList()): Box {
        val top = box.y.coerceIn(0, image.height - 1)
        val bottom = min(box.y + box.h, image.height)
        // Include a few rows above and below, or tall letters can be mistaken for the background.
        val color = ColorPicker.textColor(image, Box(box.x, box.y - 3, box.w, box.h + 6))
        fun ink(x: Int): Boolean {
            if (x !in 0 until image.width) return false
            return (top until bottom).count { colorDistance(image[x, it], color) < 90 } >= max(1, box.h / 12)
        }
        val gap = max(2, box.h / 6)       // letters sit closer than this, words further apart
        val limit = max(6, box.h * 4 / 5) // about one letter
        fun taken(x: Int) = others.any { it != box && x >= it.x && x < it.x + it.w && it.y < bottom && it.y + it.h > top }

        /** Walks outwards from [edge]. Ink that never ends is a hand or a ring, so the edge stays put. */
        fun edge(edge: Int, step: Int): Int {
            var last = edge
            var blank = 0
            var x = edge + step
            while (blank < gap) {
                if (taken(x)) return last
                if ((x - edge) * step > limit) return edge
                if (ink(x)) { last = x; blank = 0 } else blank++
                x += step
            }
            return last
        }

        var left = edge(box.x, -1)
        var right = edge(box.x + box.w - 1, 1)
        // Only trim a sliver. More than that means a hand in the box was taken for the letters.
        val spare = max(3, box.h / 2)
        (left..min(left + spare, right)).firstOrNull(::ink)?.let { left = it } ?: return box
        (right downTo max(right - spare, left)).firstOrNull(::ink)?.let { right = it } ?: return box
        return Box(left, box.y, right - left + 1, box.h)
    }
}

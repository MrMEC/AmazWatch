package dev.faceforge.core

import kotlin.math.hypot

/** Finds the head of a figure whose arms are the hands. The hour hand belongs behind it. */
object HeadFinder {
    /** [picture] is a whole screen: a figure on nothing, or on a dial. Null when there is no head above the centre. */
    fun find(picture: RgbaImage, cx: Int, cy: Int): Mask? {
        val w = picture.width
        val figure = figure(picture, cx, cy) ?: return null
        val reach = w / 4
        val widths = IntArray(picture.height) { y -> (cx - reach..cx + reach).count { figure[it, y] } }
        // The neck is the narrowest place close to the centre.
        val rows = cy - w / 5..cy + w / 25
        val neck = rows.filter { widths[it] > 0 }.minWithOrNull(compareBy({ widths[it] }, { -it })) ?: return null
        val head = Mask(w, picture.height)
        var size = 0
        for (i in 0 until neck * w) if (figure.bits[i]) { head.bits[i] = true; size++ }
        if (size < w * w * 0.02 || (0 until neck).maxOf { widths[it] } < widths[neck] * 1.25) return null
        // A chin can hang over the collar. It has another colour than the body where the arms begin.
        val body = around(picture, figure, cx, minOf(cy + 2, picture.height - 1)) ?: return head
        for (x in 0 until w) {
            if (!figure[x, neck - 1] || colorDistance(picture[x, neck - 1], body) < 60) continue
            var y = neck
            while (y < neck + w / 16 && figure[x, y] && colorDistance(picture[x, y], body) >= 60 && colorDistance(picture[x, y], picture[x, y - 1]) < 60) head.bits[y++ * w + x] = true
        }
        return head
    }

    private fun figure(picture: RgbaImage, cx: Int, cy: Int): Mask? {
        val w = picture.width
        var clear = 0
        val shown = Mask(w, picture.height).also { m -> for (i in m.bits.indices) { m.bits[i] = picture.argb[i].a >= 128; if (!m.bits[i]) clear++ } }
        // The corners of a round dial are empty anyway.
        if (clear < w * w * 0.3) return FigureHandFinder.Shapes(picture, cx, cy).figure()
        val near = shown.bits.indices.filter { shown.bits[it] && hypot((it % w - cx).toDouble(), (it / w - cy).toDouble()) < w * 0.13 }
        if (near.isEmpty()) return null
        val open = ArrayDeque(near)
        val figure = Mask(w, picture.height).also { m -> near.forEach { m.bits[it] = true } }
        while (open.isNotEmpty()) {
            val i = open.removeFirst()
            for ((dx, dy) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) {
                val x = i % w + dx; val y = i / w + dy
                if (shown[x, y] && !figure[x, y]) { figure.bits[y * w + x] = true; open += y * w + x }
            }
        }
        return figure
    }

    private fun around(picture: RgbaImage, figure: Mask, cx: Int, cy: Int): Int? {
        val colors = (-3..3).flatMap { dy -> (-3..3).map { cx + it to cy + dy } }.filter { (x, y) -> figure[x, y] }.map { (x, y) -> picture[x, y] }
        fun middle(channel: (Int) -> Int) = colors.map(channel).sorted()[colors.size / 2]
        return if (colors.isEmpty()) null else argbOf(255, middle { it.r }, middle { it.g }, middle { it.b })
    }
}

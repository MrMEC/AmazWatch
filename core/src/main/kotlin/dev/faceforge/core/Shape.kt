package dev.faceforge.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class ShapeKind(val label: String, val width: Int, val height: Int, /** Around the middle, in any size. Empty for what is not a polygon. */ corners: List<Pair<Double, Double>> = emptyList()) {
    RECTANGLE("Rectangle", 160, 100),
    CIRCLE("Circle", 130, 130),
    LINE("Line", 200, 6),
    TRIANGLE("Triangle", 130, 112, listOf(0.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)),
    DIAMOND("Diamond", 130, 130, listOf(0.0 to -1.0, 1.0 to 0.0, 0.0 to 1.0, -1.0 to 0.0)),
    HEXAGON("Hexagon", 140, 122, (0 until 6).map { at(it * 60.0, 1.0) }),
    STAR("Star", 140, 134, (0 until 10).map { at(it * 36.0 - 90, if (it % 2 == 0) 1.0 else 0.4) });

    /** From -1 to 1 in both directions, so the shape fills its box. */
    val corners: List<Pair<Double, Double>> = if (corners.isEmpty()) corners else {
        val left = corners.minOf { it.first }; val right = corners.maxOf { it.first }
        val top = corners.minOf { it.second }; val bottom = corners.maxOf { it.second }
        corners.map { (x, y) -> (x - left) / (right - left) * 2 - 1 to (y - top) / (bottom - top) * 2 - 1 }
    }
    val isBox: Boolean get() = this == RECTANGLE || this == LINE
}

private fun at(degrees: Double, radius: Double) = radius * cos(degrees * PI / 180) to radius * sin(degrees * PI / 180)

/** A plain shape in one colour, drawn at the size it has on the watch. */
data class Shape(
    val kind: ShapeKind,
    val color: Int,
    val width: Int = kind.width,
    val height: Int = kind.height,
    /** Thickness of the outline in pixels, or null when the shape is filled. */
    val outline: Int? = null,
    val opacity: Float = 1f,
    /** How round the corners of a box are, up to 1 for half circles. */
    val rounding: Float = 0f,
    /** Degrees clockwise. */
    val turn: Int = 0,
) {
    private val cos = cos(turn * PI / 180)
    private val sin = sin(turn * PI / 180)
    private val boxWidth: Int get() = ceil(abs(width * cos) + abs(height * sin) - 1e-6).toInt().coerceAtLeast(1)
    private val boxHeight: Int get() = ceil(abs(width * sin) + abs(height * cos) - 1e-6).toInt().coerceAtLeast(1)

    /** The room it takes once it is turned, around a point. */
    fun boxAt(centerX: Int, centerY: Int) = Box(centerX - boxWidth / 2, centerY - boxHeight / 2, boxWidth, boxHeight)

    fun render(): RgbaImage {
        val out = RgbaImage(boxWidth, boxHeight)
        val points = kind.corners.map { (x, y) -> x * width / 2 to y * height / 2 }
        for (y in 0 until out.height) for (x in 0 until out.width) {
            val px = x + 0.5 - out.width / 2.0
            val py = y + 0.5 - out.height / 2.0
            val edge = distance(px * cos + py * sin, py * cos - px * sin, points)
            // Inside the edge, and outside the hole.
            val d = if (outline == null) edge else max(edge, -edge - outline)
            val alpha = ((0.5 - d).coerceIn(0.0, 1.0) * opacity * 255).toInt()
            if (alpha > 0) out[x, y] = argbOf(alpha, color.r, color.g, color.b)
        }
        return out
    }

    /** To the edge in pixels, negative inside. */
    private fun distance(x: Double, y: Double, points: List<Pair<Double, Double>>): Double {
        val a = width / 2.0; val b = height / 2.0
        if (kind == ShapeKind.CIRCLE) {
            val k = hypot(x / a, y / b)
            val slope = hypot(x / (a * a), y / (b * b))
            return if (slope < 1e-9) -min(a, b) else k * (k - 1) / slope
        }
        if (kind.isBox) {
            val radius = min(a, b) * rounding
            val dx = abs(x) - a + radius; val dy = abs(y) - b + radius
            return hypot(max(dx, 0.0), max(dy, 0.0)) + min(max(dx, dy), 0.0) - radius
        }
        var nearest = Double.MAX_VALUE
        var inside = false
        var j = points.lastIndex
        for (i in points.indices) {
            val (ax, ay) = points[i]; val (bx, by) = points[j]
            val ex = bx - ax; val ey = by - ay
            val t = (((x - ax) * ex + (y - ay) * ey) / (ex * ex + ey * ey)).coerceIn(0.0, 1.0)
            val dx = x - ax - ex * t; val dy = y - ay - ey * t
            nearest = min(nearest, dx * dx + dy * dy)
            if ((ay > y) != (by > y) && x < ex * (y - ay) / ey + ax) inside = !inside
            j = i
        }
        return if (inside) -sqrt(nearest) else sqrt(nearest)
    }
}

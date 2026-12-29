package dev.faceforge.core

/** A picture the user added, or the pictures of a GIF. All have the same size. */
class Clip(val original: List<RgbaImage>, val fps: Int = 0, val cutOut: Boolean = false) {
    /** What to draw: the originals, or the same without their background. */
    val frames: List<RgbaImage> = if (cutOut) inParallel(original.size) { Cutout.removeBackground(original[it]) } else original
    val first: RgbaImage get() = frames.first()
    val moves: Boolean get() = frames.size > 1
    fun withCutOut(on: Boolean) = if (on == cutOut) this else Clip(original, fps, on)
}

/** A picture placed on the face, or a [shape] drawn there. */
data class ImageLayer(val id: String, val box: Box, val clip: Clip, /** As for a [TouchTarget]. */ val showsWith: String? = null, val shape: Shape? = null) {
    val label: String get() = (shape?.kind?.label ?: if (clip.moves) "GIF" else "Image") + " " + id.removePrefix("image")

    /** With another shape around the same point, or around a new one. */
    fun with(shape: Shape, centerX: Int = box.centerX, centerY: Int = box.centerY) =
        if (shape == this.shape) copy(box = shape.boxAt(centerX, centerY)) else copy(box = shape.boxAt(centerX, centerY), clip = Clip(listOf(shape.render())), shape = shape)

    companion object {
        fun of(id: String, shape: Shape, centerX: Int, centerY: Int, showsWith: String? = null) =
            ImageLayer(id, shape.boxAt(centerX, centerY), Clip(listOf(shape.render())), showsWith, shape)
    }
}

/** A picture used as a hand. */
data class HandPicture(
    val clip: Clip,
    /** Quarter turns clockwise that make it point up. */
    val turns: Int = 0,
    /** Where it turns, from 0 at the tip to 1 at the other end. Null leaves it to the shape. */
    val pivot: Double? = null,
    /** The hand in the screenshot that it takes the place of. */
    val replaces: HandPose? = null,
) {
    /** Pointing up, without empty edges. */
    val upright: RgbaImage by lazy { clip.first.trimmed().turned(turns) }
    private val limb by lazy { Limb.of(upright) }

    /** Bent or leaning, such as the arm of a figure. It ends where it turns; an ordinary hand often has a tail. */
    val isArm: Boolean get() = limb != null
    val turningPoint: Double get() = pivot ?: if (isArm) 1.0 else 0.85

    /** The other way up when the wide end, the glove, points down. */
    fun gloveUp(): HandPicture {
        val half = upright.argb.size / 2
        val top = upright.argb.take(half).count { it.a >= 128 }
        val bottom = upright.argb.drop(half).count { it.a >= 128 }
        return if (isArm && bottom > top * 1.25) copy(turns = turns + 2) else this
    }

    /** With the tip [length] above the point it turns on. */
    fun sprite(length: Int): HandSprite {
        limb?.let { return it.sprite(length, turningPoint) }
        val height = (length / turningPoint).toInt().coerceAtLeast(2)
        val width = (upright.width.toLong() * height / upright.height).toInt().coerceAtLeast(1) or 1 // the watch wants an odd width
        return HandSprite(upright.resized(width, height), width / 2, length.coerceAtMost(height))
    }
}

/** What lies behind everything, in place of the cleaned screenshot. */
class Backdrop(
    /** Whole screens. */
    val frames: List<RgbaImage>,
    val fps: Int,
    /** The face is made from these very pictures, so text found in them is drawn again by the watch. */
    val isSource: Boolean,
)

object Cutout {
    private const val SAME = 40

    /** The plain colour around a picture, or null when its edges are see-through already. */
    fun edgeColor(image: RgbaImage): Int? {
        val edge = buildList {
            for (x in 0 until image.width) { add(image[x, 0]); add(image[x, image.height - 1]) }
            for (y in 0 until image.height) { add(image[0, y]); add(image[image.width - 1, y]) }
        }
        if (edge.count { it.a < 128 } * 4 > edge.size) return null
        return edge.groupingBy { it and 0xF0F0F0 }.eachCount().maxBy { it.value }.key.let { usual -> edge.first { it and 0xF0F0F0 == usual } }
    }

    /** Makes everything see-through that has the colour of the edge and touches it. */
    fun removeBackground(image: RgbaImage): RgbaImage {
        val paper = edgeColor(image) ?: return image
        val w = image.width
        val gone = BooleanArray(image.argb.size)
        val open = IntArray(image.argb.size)
        var count = 0
        fun visit(i: Int) { if (!gone[i] && (image.argb[i].a < 16 || colorDistance(image.argb[i], paper) < SAME)) { gone[i] = true; open[count++] = i } }
        for (x in 0 until w) { visit(x); visit((image.height - 1) * w + x) }
        for (y in 0 until image.height) { visit(y * w); visit(y * w + w - 1) }
        while (count > 0) {
            val i = open[--count]
            if (i % w > 0) visit(i - 1)
            if (i % w < w - 1) visit(i + 1)
            if (i >= w) visit(i - w)
            if (i < gone.size - w) visit(i + w)
        }
        val out = image.copy()
        for (i in gone.indices) {
            if (gone[i]) { out.argb[i] = 0; continue }
            val edge = (i % w > 0 && gone[i - 1]) || (i % w < w - 1 && gone[i + 1]) || (i >= w && gone[i - w]) || (i < gone.size - w && gone[i + w])
            if (!edge) continue
            // A rim pixel is a blend with the paper: take the paper out of it.
            val c = image.argb[i]
            val part = (colorDistance(c, paper) / 160.0).coerceIn(0.2, 1.0)
            fun own(v: Int, p: Int) = ((v - (1 - part) * p) / part).toInt()
            out.argb[i] = argbOf((c.a * part).toInt(), own(c.r, paper.r), own(c.g, paper.g), own(c.b, paper.b))
        }
        return out
    }
}

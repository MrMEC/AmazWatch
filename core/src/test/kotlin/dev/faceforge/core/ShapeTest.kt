package dev.faceforge.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShapeTest {
    private val spec = DeviceSpec.GTR_4
    private val glyphs = GlyphRenderer { _, height, element, cell, room -> RgbaImage(cell ?: 20, height + 2 * room).also { it.argb.fill(element.color) } }
    private val red = 0xFFFF0000.toInt()

    @Test fun fillsItsBox() {
        for (kind in ShapeKind.entries) {
            val picture = Shape(kind, red).render()
            assertEquals(kind.width to kind.height, picture.width to picture.height)
            assertEquals(red, picture[picture.width / 2, picture.height / 2], "$kind")
            // Every side of the box is touched.
            fun seen(x: Int, y: Int) = picture[x, y] ushr 24 > 0
            assertTrue((0 until picture.width).any { seen(it, 0) } && (0 until picture.width).any { seen(it, picture.height - 1) }, "$kind")
            assertTrue((0 until picture.height).any { seen(0, it) } && (0 until picture.height).any { seen(picture.width - 1, it) }, "$kind")
        }
        assertEquals(0, Shape(ShapeKind.CIRCLE, red).render()[0, 0])
        assertEquals(red, Shape(ShapeKind.RECTANGLE, red).render()[0, 0])
        assertEquals(0, Shape(ShapeKind.RECTANGLE, red, rounding = 1f).render()[0, 0])
    }

    @Test fun outlineLeavesAHole() {
        for (kind in ShapeKind.entries - ShapeKind.LINE) {
            val picture = Shape(kind, red, outline = 8).render()
            assertEquals(0, picture[picture.width / 2, picture.height / 2], "$kind")
            assertTrue(picture.argb.any { it == red }, "$kind")
        }
    }

    @Test fun turnsAroundItsMiddle() {
        val line = ImageLayer.of("image1", Shape(ShapeKind.LINE, red), 233, 200)
        val up = line.with(line.shape!!.copy(turn = 90))
        assertEquals(listOf(6, 200), listOf(up.box.w, up.box.h))
        assertEquals(233 to 200, up.box.centerX to up.box.centerY)
        assertEquals(127, Shape(ShapeKind.CIRCLE, red, opacity = 0.5f).render()[65, 65] ushr 24)
    }

    @Test fun goesOnTheWatchAndNeverFlips() {
        val black = RgbaImage(466, 466).apply { argb.fill(RgbaImage.BLACK) }
        val clock = TextElement("time", null, Box(190, 210, 80, 30), -1)
        val shape = ImageLayer.of("image1", Shape(ShapeKind.RECTANGLE, red), 120, 225)
        val alone = WatchfaceLayout("Shapes", listOf(clock), images = listOf(shape), backdrop = Backdrop(listOf(black), 0, true))
        assertFalse(alone.canFlip)
        fun shown(l: WatchfaceLayout, hour: Int) = PreviewRenderer.render(l, FaceBuilder(spec, glyphs).build(black, l, true, -1), spec, hour, 9)
        assertEquals(red, shown(alone, 10)[60, 225])
        assertEquals(red, shown(alone, 10)[195, 225])
        assertEquals(-1, shown(alone.movedToEnd("image1", top = false), 10)[195, 225])
        val picture = ImageLayer("image2", Box(20, 350, 40, 40), Clip(listOf(RgbaImage(40, 40).apply { argb.fill(-1) })))
        val flipping = alone.copy(images = listOf(shape, picture), flipByTime = true)
        assertEquals(red, shown(flipping, 2)[60, 225])
        assertEquals(RgbaImage.BLACK, shown(flipping, 2)[30, 370])
    }
}

package dev.faceforge.core

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import javax.imageio.metadata.IIOMetadataNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GifTest {
    private val spec = DeviceSpec.GTR_4
    private val glyphs = GlyphRenderer { _, height, element, cell, room -> RgbaImage(cell ?: 20, height + 2 * room).also { it.argb.fill(element.color) } }

    /** Written by Java's own GIF writer. */
    private fun gif(pictures: List<BufferedImage>, delay: Int, after: String = "none", interlaced: Boolean = false): ByteArray {
        val bytes = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("gif").next()
        ImageIO.createImageOutputStream(bytes).use { out ->
            writer.output = out
            writer.prepareWriteSequence(null)
            for (picture in pictures) {
                val meta = writer.getDefaultImageMetadata(ImageTypeSpecifier(picture), null)
                val root = meta.getAsTree(meta.nativeMetadataFormatName) as IIOMetadataNode
                fun node(name: String) = root.getElementsByTagName(name).let { if (it.length > 0) it.item(0) as IIOMetadataNode else IIOMetadataNode(name).also(root::appendChild) }
                node("GraphicControlExtension").apply {
                    setAttribute("disposalMethod", after); setAttribute("userInputFlag", "FALSE"); setAttribute("delayTime", "${delay / 10}")
                    if (getAttribute("transparentColorFlag").isEmpty()) { setAttribute("transparentColorFlag", "FALSE"); setAttribute("transparentColorIndex", "0") }
                }
                node("ImageDescriptor").setAttribute("interlaceFlag", if (interlaced) "TRUE" else "FALSE")
                meta.setFromTree(meta.nativeMetadataFormatName, root)
                writer.writeToSequence(IIOImage(picture, null, meta), null)
            }
            writer.endWriteSequence()
        }
        return bytes.toByteArray()
    }

    /** A ball crossing a sky with the time written on it. */
    private fun scene(step: Int, of: Int, size: Int = 466, type: Int = BufferedImage.TYPE_INT_RGB) = BufferedImage(size, size, type).also { image ->
        val g = image.createGraphics()
        g.color = Color(20, 40, 90); g.fillRect(0, 0, size, size)
        g.color = Color.ORANGE; g.fillOval(size / 5 + step * size * 2 / 5 / of, size / 2, size / 6, size / 6)
        g.color = Color.WHITE; g.fillRect(size / 3, size / 5, size / 3, size / 12)
    }
    private fun BufferedImage.rgba() = RgbaImage(width, height, getRGB(0, 0, width, height, null, 0, width))
    private fun read(file: ByteArray) = mutableListOf<RgbaImage>().also { list -> GifReader(file).read { _, image -> list += image.copy() } }

    @Test fun readsEveryPicture() {
        for (interlaced in listOf(false, true)) {
            val pictures = (0 until 6).map { scene(it, 6, 301) }
            val file = gif(pictures, 80, interlaced = interlaced)
            assertEquals(List(6) { 80 }, GifReader(file).delays)
            read(file).forEachIndexed { i, image -> assertTrue(image.argb.contentEquals(pictures[i].rgba().argb), "picture $i, interlaced $interlaced") }
        }
    }

    @Test fun keepsOrClearsWhatWasDrawnBefore() {
        fun dot(x: Int) = BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB).also { it.createGraphics().apply { color = Color.RED; fillRect(x, 10, 5, 5) } }
        fun second(after: String) = read(gif(listOf(dot(5), dot(25)), 100, after))[1]
        assertEquals(255, second("doNotDispose")[6, 12].a)
        assertEquals(0, second("restoreToBackgroundColor")[6, 12].a)
        assertEquals(0, second("restoreToPrevious")[6, 12].a)
        assertEquals(255, second("restoreToPrevious")[26, 12].a)
    }

    @Test fun keepsTheSpeed() {
        fun plan(count: Int, delay: Int) = GifReader(gif(List(count) { scene(it, count, 16) }, delay)).plan()
        plan(12, 100).let { assertEquals(10, it.fps); assertEquals((0 until 12).toList(), it.picks); assertTrue(!it.shortened) }
        plan(100, 20).let { assertEquals(15, it.fps); assertEquals(30, it.picks.size); assertTrue(!it.shortened && it.picks.last() > 95) }
        plan(40, 100).let { assertEquals(9, it.fps); assertEquals(36, it.picks.size); assertTrue(!it.shortened && it.picks.last() >= 38) }
        plan(200, 100).let { assertEquals(8, it.fps); assertEquals(36, it.picks.size); assertTrue(it.shortened && it.picks.last() in 43..45, "${it.picks}") }
        plan(3, 1000).let { assertEquals(1, it.fps); assertEquals(listOf(0, 1, 2), it.picks) }
        plan(2, 0).let { assertEquals(10, it.fps); assertEquals(listOf(0, 1), it.picks) }
    }

    @Test fun survivesDamagedFiles() {
        val file = gif((0 until 3).map { scene(it, 3, 60) }, 100)
        for (end in 0 until file.size) runCatching { read(file.copyOf(end)) }.exceptionOrNull()?.let { assertTrue(it is java.io.IOException, "$end: $it") }
        val random = java.util.Random(1)
        repeat(2000) {
            val bad = file.copyOf().also { b -> repeat(4) { b[13 + random.nextInt(b.size - 13)] = random.nextInt().toByte() } }
            runCatching { GifReader(bad).let { r -> r.plan(); r.read { _, _ -> } } }.exceptionOrNull()?.let { assertTrue(it is java.io.IOException, "$it") }
        }
    }

    @Test fun buildsAMovingFace() {
        val pictures = (0 until 10).map { scene(it, 10).rgba() }
        val box = Box(155, 93, 156, 39)
        val layout = WatchfaceLayout("Moving", listOf(TextElement("time", null, box, 0xFF00FF00.toInt(), read = "10:09")), backdrop = Backdrop(pictures, 10, isSource = true))
        val assets = FaceBuilder(spec, glyphs).build(pictures[0], layout, true, -1)
        val motion = assertNotNull(assets.motion)
        assertTrue(colorDistance(assets.background[233, 110], 0xFF14285A.toInt()) < 12, "the old time is gone")
        assertTrue(motion.y in 230..236 && motion.frames[0].width < 280 && motion.frames[0].height < 82, "only the ball's path is stored")
        val moving = pictures.indices.map { PreviewRenderer.render(layout, assets, spec, time = it / 10.0) }
        for (i in listOf(0, 4, 9)) {
            val truth = pictures[i].circularMasked()
            assertTrue((240 until 466).all { y -> (0 until 466).all { x -> colorDistance(truth[x, y], moving[i][x, y]) <= 8 } }, "picture $i")
        }
        // The ball leaves no trace where it was in the first picture.
        assertEquals(moving[9][20, 270], moving[9][105, 270])
        val zip = ZpkPackager(WatchfaceProjectGenerator(spec), spec).build(layout, assets, 7_000_001, 1_798_236_461).deviceZip
        val files = ZipInputStream(ByteArrayInputStream(zip)).use { z -> generateSequence { z.nextEntry }.associate { it.name to z.readBytes() } }
        val script = files.getValue("watchface/index.js").decodeToString()
        assertTrue(listOf("IMG_ANIM", "anim_path: 'anim'", "anim_prefix: 'bg'", "anim_size: 10", "anim_fps: 10").all { it in script })
        assertEquals((0 until 10).map { "assets/anim/bg_$it.png" }, files.keys.filter { "anim" in it })
        assertTrue(files.filterKeys { "anim" in it }.values.all { it[2].toInt() == 1 }, "stored with a palette")
        assertTrue("\"hightCost\": 1" in files.getValue("app.json").decodeToString())
        File(System.getProperty("faceforge.out") ?: "build/sample-face", "moving").let { out ->
            WatchfaceProjectGenerator(spec).writeProject(layout, assets, 7_000_001, out)
            assertTrue(File(out, "assets/default/anim/bg_9.png").exists())
        }
    }

    private fun solid(w: Int, h: Int, color: Int) = RgbaImage(w, h).also { it.argb.fill(color) }

    @Test fun layersOverlapInTheirOrder() {
        val red = 0xFFFF0000.toInt(); val blue = 0xFF0000FF.toInt()
        val still = ImageLayer("image1", Box(180, 180, 100, 100), Clip(listOf(solid(50, 50, red))))
        val gif = ImageLayer("image2", Box(200, 200, 300, 300), Clip(List(4) { solid(30, 30, argbOf(255, 0, it, 255)) }, 5))
        val clock = TextElement("time", null, Box(190, 210, 80, 30), 0xFF00FF00.toInt())
        val hand = HandPicture(Clip(listOf(solid(10, 100, -1))), pivot = 0.8)
        val hands = AnalogHands(233, 233, null, HandPose(54.0, 160, 5, picture = hand), null)
        val black = solid(466, 466, RgbaImage.BLACK)
        val layout = WatchfaceLayout("Layers", listOf(clock), hands, images = listOf(still, gif), backdrop = Backdrop(listOf(black), 0, true))
        assertEquals(listOf("time", "hand_minute", "image1", "image2"), layout.layers)
        fun shown(l: WatchfaceLayout) = PreviewRenderer.render(l, FaceBuilder(spec, glyphs).build(black, l, true, -1), spec)
        assertEquals(blue, shown(layout)[233, 225])
        val back = layout.moved("image2", up = false)
        assertEquals(listOf("time", "hand_minute", "image2", "image1"), back.layers)
        assertEquals(red, shown(back)[233, 225])
        val clockUp = (1..3).fold(back) { l, _ -> l.moved("time", up = true) }
        assertEquals("time", clockUp.layers.last())
        assertEquals(0xFF00FF00.toInt(), shown(clockUp)[233, 225])
        assertEquals(clockUp, clockUp.moved("time", up = true))
        // A new value goes under the hands, and a deleted layer is forgotten.
        val more = clockUp.copy(texts = clockUp.texts + clock.copy(id = "steps", kind = ComplicationKind.STEPS), images = listOf(still))
        assertEquals(listOf("steps", "hand_minute", "image1", "time"), more.layers)

        val sprite = hand.sprite(160)
        assertEquals(listOf(200, 160, 21), listOf(sprite.image.height, sprite.pivotY, sprite.image.width))
        val packages = ZpkPackager(WatchfaceProjectGenerator(spec), spec).build(clockUp, FaceBuilder(spec, glyphs).build(black, clockUp, true, -1), 7_000_002, 1_798_236_461)
        val files = ZipInputStream(ByteArrayInputStream(packages.deviceZip)).use { z -> generateSequence { z.nextEntry }.associate { it.name to z.readBytes() } }
        val script = files.getValue("watchface/index.js").decodeToString()
        val places = listOf("hand_minute.png", "anim_prefix: 'image2'", "src: 'image1.png'", "time_0.png").map(script::indexOf)
        assertTrue(places.all { it > 0 } && places == places.sorted(), "$places")
        assertEquals(266, TgaDecoder.decode(files.getValue("assets/anim/image2_3.png")).width) // cut off at the edge of the screen
        assertTrue("assets/image1.png" in files && "assets/anim/image1_0.png" !in files)
    }

    @Test fun aHandPictureTakesThePlaceOfTheOldHand() {
        val shot = solid(466, 466, 0xFF203040.toInt()).also { for (y in 80 until 233) for (x in 228..238) it[x, y] = -1 }
        val old = HandPose(0.0, 153, 6)
        val picture = HandPicture(Clip(listOf(solid(100, 10, 0xFFFF0000.toInt()))), turns = 3, replaces = old)
        val layout = WatchfaceLayout("Hand", hands = AnalogHands(233, 233, null, old.copy(picture = picture), null))
        val face = PreviewRenderer.render(layout, FaceBuilder(spec, glyphs).build(shot, layout, true, -1), spec, 6, 15, 0)
        assertTrue(colorDistance(face[233, 120], 0xFF203040.toInt()) < 20, "the old hand is gone")
        assertEquals(0xFFFF0000.toInt(), face[330, 233])
    }

    /** A bent black sleeve with a white glove, leaning as in a drawing, and where its shoulder ends. */
    private fun arm(mirrored: Boolean) = BufferedImage(220, 160, BufferedImage.TYPE_INT_ARGB).also { it.createGraphics().apply {
        if (mirrored) { translate(220, 0); scale(-1.0, 1.0) }
        stroke = java.awt.BasicStroke(16f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_ROUND)
        color = Color.BLACK; draw(java.awt.geom.QuadCurve2D.Double(20.0, 130.0, 90.0, 130.0, 130.0, 80.0))
        color = Color.WHITE; fillOval(115, 40, 55, 55); fillRect(150, 30, 50, 16)
    } }.rgba()

    @Test fun anArmTurnsOnItsShoulderInOnePlace() {
        val body = solid(466, 466, 0).also { i -> // a round pink head on a narrow blue neck, and a wide blue body
            for (y in 0 until 466) for (x in 0 until 466) {
                if (x in 205..261 && y in 215..250 || x in 190..276 && y in 250..330) i[x, y] = 0xFF2040C0.toInt()
                if ((x - 233) * (x - 233) + (y - 160) * (y - 160) < 65 * 65) i[x, y] = 0xFFFFB0B0.toInt()
            }
        }
        val dial = solid(466, 466, 0xFF606060.toInt())
        for (mirrored in listOf(false, true)) {
            val shape = arm(mirrored)
            val picture = HandPicture(Clip(listOf(shape)), turns = 3).gloveUp()
            assertTrue(picture.isArm)
            val hands = AnalogHands(233, 233, HandPose(0.0, 120, 7, picture = picture), HandPose(0.0, 170, 7, picture = picture), null)
            val layout = WatchfaceLayout("Arms", hands = hands, images = listOf(ImageLayer("image1", Box(0, 0, 466, 466), Clip(listOf(body)))),
                backdrop = Backdrop(listOf(dial), 0, false), order = listOf("image1", "hand_hour", "hand_minute"))
            val assets = FaceBuilder(spec, glyphs).build(dial, layout, true, -1)
            // The shoulder: everything close to where it turns is sleeve, and nothing of it sticks out on the other side.
            val sprite = assets.hands!!.minute!!
            assertTrue((-2..2).all { d -> sprite.image[sprite.pivotX + d, sprite.pivotY].let { it.a > 200 && it.r < 40 } })
            assertTrue(sprite.image.height - sprite.pivotY < 14, "the arm ends at the centre: ${sprite.image.height - sprite.pivotY}")
            assertTrue(sprite.pivotY in 166..174 && sprite.image.width % 2 == 1)
            for (minute in 0 until 60 step 5) {
                val face = PreviewRenderer.render(layout, assets, spec, 6, minute, 0)
                assertTrue(face[233, 233].let { it.r < 40 && it.b < 40 }, "the shoulder is at the centre at $minute")
            }
            // At noon the minute hand is in front of the face and the hour hand behind it.
            val noon = PreviewRenderer.render(layout, assets, spec, 12, 30, 0)
            val before = PreviewRenderer.render(layout, assets, spec, 6, 0, 0)
            fun face(p: RgbaImage) = (110..200).sumOf { y -> (180..286).count { x -> p[x, y] == 0xFFFFB0B0.toInt() } }
            assertEquals(face(body), face(noon))
            assertTrue(face(before) < face(body) - 500)
            val files = WatchfaceProjectGenerator(spec).deviceFiles(layout, assets, 7_000_003, 1_798_236_461)
            val script = files.getValue("watchface/index.js").decodeToString()
            assertTrue("minute_centerX: 233" in script && "minute_posX: ${sprite.pivotX}," in script && "minute_posY: ${sprite.pivotY}," in script)
            assertTrue(script.indexOf("hand_hour.png") < script.indexOf("src: 'head.png'") && script.indexOf("src: 'head.png'") < script.indexOf("hand_minute.png"))
            assertEquals(null, FaceBuilder(spec, glyphs).build(dial, layout.copy(hourBehindHead = false), true, -1).head)
        }
        assertTrue(!HandPicture(Clip(listOf(solid(10, 100, -1)))).isArm)
    }

    @Test fun facesTheOtherWayForHalfOfTheDay() {
        val red = 0xFFFF0000.toInt(); val gray = 0xFF606060.toInt()
        // Moves, and is red on its left side only.
        val frames = List(3) { n -> solid(100, 100, 0xFF0000FF.toInt()).also { for (y in 0 until 100) for (x in 0 until 30 + n) it[x, y] = red } }
        val dial = solid(466, 466, gray).also { for (y in 200..260) for (x in 20..40) it[x, y] = red }
        val picture = HandPicture(Clip(listOf(arm(false))), turns = 3).gloveUp()
        val time = TextElement("time", null, Box(60, 330, 80, 30), 0xFF00FF00.toInt())
        val layout = WatchfaceLayout(
            "Flip", listOf(time), AnalogHands(230, 233, HandPose(0.0, 120, 7, picture = picture), HandPose(0.0, 170, 7, picture = picture), null),
            images = listOf(ImageLayer("image1", Box(100, 280, 100, 100), Clip(frames, 5))), backdrop = Backdrop(listOf(dial), 0, false), flipByTime = true,
            order = listOf("image1", "time", "hand_hour", "hand_minute"),
        )
        assertEquals((0..5) + (12..17), (0..23).filter(layout::flippedAt))
        assertTrue(!layout.copy(flipByTime = false).flippedAt(1) && !WatchfaceLayout("Text", listOf(time), flipByTime = true).flips)
        val assets = FaceBuilder(spec, glyphs).build(dial, layout, true, -1)
        fun at(hour: Int, l: WatchfaceLayout = layout) = PreviewRenderer.render(l, assets, spec, hour, 0, 0)
        val evening = at(18); val noon = at(12)
        assertTrue(at(18, layout.copy(flipByTime = false)).argb.contentEquals(evening.argb))
        // The image goes to the other side of the center at 230, the dial and the time stay.
        assertEquals(red, evening[105, 290]); assertEquals(red, noon[460 - 105, 290]); assertEquals(gray, noon[105, 290])
        assertEquals(red, noon[30, 230]); assertEquals(evening[70, 345], noon[70, 345])
        val turned = at(12, layout.copy(flipBackground = true))
        assertEquals(red, turned[430, 230]); assertEquals(gray, turned[30, 230])
        // The minute hand still points up, turned over.
        val asMade = at(12, layout.copy(flipByTime = false))
        for (y in 70..220) for (x in 100..360) assertEquals(asMade[x, y] == gray, noon[460 - x, y] == gray, "$x $y")

        fun files(l: WatchfaceLayout) = WatchfaceProjectGenerator(spec).deviceFiles(l, assets, 7_000_004, 1_798_236_461)
        val made = files(layout)
        val script = made.getValue("watchface/index.js").decodeToString()
        assertTrue(listOf("image1_flipped_2", "image1_2").all { "assets/anim/$it.png" in made } && "assets/hand_minute_flipped.png" in made && "assets/bg_flipped.png" !in made)
        val order = listOf("anim_prefix: 'image1'", "anim_prefix: 'image1_flipped'", "time_0.png", "'hand_hour.png'", "'hand_hour_flipped.png'", "'hand_minute.png'", "'hand_minute_flipped.png'").map(script::indexOf)
        assertTrue(order.all { it > 0 } && order == order.sorted(), "$order")
        assertTrue("const made = [made_image1, made_hourNORMAL, made_hourAOD, made_minuteNORMAL, made_minuteAOD]" in script, script)
        assertTrue("assets/bg_flipped.png" in files(layout.copy(flipBackground = true)))
        assertTrue(files(layout.copy(flipByTime = false)).let { off -> off.keys.none { "flipped" in it } && "flip" !in off.getValue("watchface/index.js").decodeToString() })
        File(System.getProperty("faceforge.out") ?: "build/sample-face", "flip").let { WatchfaceProjectGenerator(spec).writeProject(layout, assets, 7_000_004, it) }
    }

    @Test fun removesThePlainPaperAroundAPicture() {
        val image = BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().apply {
            setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
            color = Color.WHITE; fillRect(0, 0, 100, 100); color = Color(30, 30, 160); fillOval(20, 10, 40, 80); color = Color.WHITE; fillRect(35, 40, 10, 10)
        } }.rgba()
        val cut = Cutout.removeBackground(image)
        assertEquals(0, cut[2, 2].a); assertEquals(255, cut[40, 30].a)
        assertEquals(-1, cut[40, 45]) // white inside the shape stays
        assertTrue(cut.argb.none { it.a in 1..254 && it.r > 120 }, "no light rim")
        assertTrue(cut.trimmed().let { it.width in 40..42 && it.height in 80..82 })
        assertEquals(null, Cutout.edgeColor(cut))
        val turned = RgbaImage(2, 1, intArrayOf(-1, 0)).turned(1)
        assertEquals(listOf(1, 2, -1), listOf(turned.width, turned.height, turned[0, 0]))
        assertTrue(cut.turned(1).turned(3).argb.contentEquals(cut.argb))
    }

    @Test fun aStillGifHasNoMotion() = assertEquals(null, Motion.of(List(3) { scene(0, 3).rgba() }, 10))
}

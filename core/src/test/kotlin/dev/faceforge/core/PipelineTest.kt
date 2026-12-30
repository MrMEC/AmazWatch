package dev.faceforge.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Runs the whole pipeline on a synthetic face whose true geometry is known. */
class PipelineTest {
    private val spec = DeviceSpec.GTR_4
    private val dark = 0xFF202420.toInt()
    private val out = File(System.getProperty("faceforge.out") ?: "build/sample-face")

    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "fonts/build.py").exists() }

    private val awt = GlyphRenderer { text, height, element, cell, room ->
        val font = Font(if (element.font == FontStyle.MONO) Font.MONOSPACED else Font.SANS_SERIF, Font.BOLD, (height * 1.3).toInt())
        val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics().apply { this.font = font }
        val w = cell ?: probe.fontMetrics.stringWidth(text).coerceAtLeast(1)
        val image = BufferedImage(w, height + 2 * room, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            this.font = font
            this.color = Color(element.color)
            drawString(text, (w - fontMetrics.stringWidth(text)) / 2, room + height * 97 / 100)
        }
        RgbaImage(w, height + 2 * room, image.getRGB(0, 0, w, height + 2 * room, null, 0, w))
    }

    private fun dial(hour: Int, minute: Int, second: Int, drawHands: Boolean = true): RgbaImage {
        val image = BufferedImage(466, 466, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0x10, 0x22, 0x3A); g.fillRect(0, 0, 466, 466)
        g.color = Color(0x2A, 0x44, 0x66); g.stroke = BasicStroke(3f); g.drawOval(83, 83, 300, 300)
        fun line(deg: Double, from: Double, to: Double, width: Float, c: Color) {
            val t = deg * PI / 180
            g.color = c; g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.drawLine((233 + from * sin(t)).toInt(), (233 - from * cos(t)).toInt(), (233 + to * sin(t)).toInt(), (233 - to * cos(t)).toInt())
        }
        for (i in 0 until 12) line(i * 30.0, 200.0, 220.0, 5f, Color.WHITE)
        if (drawHands) {
            line((hour % 12 + minute / 60.0) * 30, -20.0, 105.0, 13f, Color(0xEE, 0xEE, 0xEE))
            line(minute * 6.0, -20.0, 165.0, 9f, Color(0xEE, 0xEE, 0xEE))
            line(second * 6.0, -35.0, 180.0, 3f, Color(0xFF, 0x55, 0x22))
        }
        return RgbaImage(466, 466, image.getRGB(0, 0, 466, 466, null, 0, 466))
    }

    @Test fun findsHandsAtManyTimes() {
        var good = 0
        val times = listOf(Triple(10, 9, 36), Triple(1, 50, 20), Triple(4, 37, 0), Triple(7, 5, 48), Triple(8, 22, 55), Triple(2, 45, 30), Triple(11, 32, 12))
        for ((h, m, s) in times) {
            val found = HandDetector.detect(dial(h, m, s), 233, 233)
            val ok = found != null &&
                HandDetector.angleGap(found.hour!!.angle, (h % 12 + m / 60.0) * 30) < 3 &&
                HandDetector.angleGap(found.minute!!.angle, m * 6.0) < 3 &&
                found.second != null && HandDetector.angleGap(found.second!!.angle, s * 6.0) < 3
            println("%02d:%02d:%02d -> %s %s".format(h, m, s, if (ok) "ok" else "MISS", found))
            if (ok) good++
        }
        assertEquals(times.size, good)
    }

    @Test fun cleaningRemovesHandsAndKeepsDial() {
        val shot = dial(10, 9, 36)
        val hands = assertNotNull(HandDetector.detect(shot, 233, 233))
        val assets = FaceBuilder(spec, awt).build(shot, WatchfaceLayout("t", hands = hands), true, -1)
        val truth = dial(10, 9, 36, drawHands = false).circularMasked()
        val wrong = truth.argb.indices.count { colorDistance(truth.argb[it], assets.background.argb[it]) > 40 }
        println("background pixels that differ from the true empty dial: $wrong of ${truth.argb.size}")
        assertTrue(wrong < 500)
    }

    /** A figure in the middle of the dial. Its arms, black sleeves with white gloves, show ten past ten. */
    private fun figure(arms: Boolean = true, face: Boolean = false): RgbaImage {
        val image = BufferedImage(466, 466, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color.BLACK; g.fillRect(0, 0, 466, 466)
        g.paint = java.awt.RadialGradientPaint(233f, 233f, 200f, floatArrayOf(0f, 1f), arrayOf(Color(120, 120, 120), Color.BLACK))
        g.fillOval(33, 33, 400, 400)
        for (side in listOf(-1, 1)) if (arms) {
            g.color = Color.BLACK; g.stroke = BasicStroke(15f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(java.awt.geom.QuadCurve2D.Double(233.0 + side * 20, 225.0, 233.0 + side * 60, 222.0, 233.0 + side * 88, 200.0))
            g.stroke = BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            val glove = java.awt.geom.Area(java.awt.geom.Ellipse2D.Double(233.0 + side * 98 - 21, 166.0, 42.0, 42.0))
            glove.add(java.awt.geom.Area(BasicStroke(11f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(java.awt.geom.Line2D.Double(233.0 + side * 98, 180.0, 233.0 + side * 130, 153.0))))
            g.draw(glove); g.color = Color.WHITE; g.fill(glove)
        }
        fun part(color: Color, x: Int, y: Int, w: Int, h: Int) { g.color = Color.BLACK; g.fillOval(x - 3, y - 3, w + 6, h + 6); g.color = color; g.fillOval(x, y, w, h) }
        part(Color(0xD0, 0x28, 0x28), 195, 200, 76, 110)
        part(Color(0xF0, 0xC8, 0x90), 188, 115, 90, 95)
        part(Color(0xF0, 0xB8, 0x30), 165, 330, 62, 32); part(Color(0xF0, 0xB8, 0x30), 239, 330, 62, 32)
        if (face) { part(Color(0xFA, 0xFC, 0xF2), 160, 145, 80, 60); g.color = Color(14, 17, 10); g.fillOval(140, 176, 20, 20) }
        g.color = Color(0x80, 0x48, 0x20); g.fillRect(205, 290, 24, 48); g.fillRect(238, 290, 24, 48)
        return RgbaImage(466, 466, image.getRGB(0, 0, 466, 466, null, 0, 466))
    }

    @Test fun cutsOutTheArmsOfAFigure() {
        val shot = figure()
        val hands = assertNotNull(FigureHandFinder.find(shot, 233, 233))
        assertTrue(HandDetector.angleGap(hands.hour!!.angle, 301.0) < 6 && HandDetector.angleGap(hands.minute!!.angle, 59.0) < 6, "$hands")
        val layout = WatchfaceLayout("Figure", hands = hands)
        val assets = FaceBuilder(spec, awt).build(shot, layout, liftHandsFromPhoto = true, handColor = -1)
        out.mkdirs()
        File(out, "figure.png").writeBytes(shot.toPng())
        File(out, "figure-empty.png").writeBytes(assets.background.toPng())
        File(out, "figure-face.png").writeBytes(PreviewRenderer.render(layout, assets, spec, 7, 20, 0).toPng())
        val truth = figure(arms = false).circularMasked()
        val wrong = truth.argb.indices.count { colorDistance(truth.argb[it], assets.background.argb[it]) > 40 }
        println("pixels that differ from the figure without arms: $wrong")
        assertTrue(wrong < 250, "the arms are gone from the picture: $wrong")
        // At half past six the minute hand points straight down, glove included.
        val turned = PreviewRenderer.render(layout, assets, spec, 6, 30, 0)
        val glove = (330..385).count { y -> (215..251).count { x -> turned[x, y].let { it.r > 240 && it.g > 240 && it.b > 240 } } > 4 }
        assertTrue(glove > 25, "the glove is at six o'clock: $glove")
        assertTrue(assets.hands!!.hour!!.pivotY < assets.hands.minute!!.pivotY, "the hour hand is the short one")
        assertEquals(null, FigureHandFinder.find(figure(arms = false), 233, 233))
        assertEquals(null, FigureHandFinder.find(dial(10, 9, 36), 233, 233))
    }

    @Test fun oneTapSelectsAWholeHand() {
        val shot = figure()
        val wand = MagicWand(shot, 233, 233)
        fun Mask.count() = bits.count { it }
        // Wherever the finger lands on the glove, the same glove comes with its outline and its arm.
        val right = listOf(331 to 187, 352 to 162, 340 to 200, 345 to 169).map { (x, y) -> assertNotNull(wand.select(x, y)) }
        for (area in right) {
            assertTrue(area[331, 187] && area[358, 157] && area[285, 220] && !area[285, 185] && !area[233, 250] && !area[233, 160], "glove and arm, no body")
            assertTrue(area.bits.indices.count { area.bits[it] != right[0].bits[it] } < 60, "every spot gives the same area")
        }
        val minute = assertNotNull(wand.hand(right[0], null))
        assertTrue(HandDetector.angleGap(minute.angle, 59.0) < 6 && minute.cut!!.width in 10..20, "$minute ${minute.cut!!.width}")
        // On the arm: the arm, but not the body it runs into.
        val arm = assertNotNull(wand.select(290, 221))
        assertTrue(arm[300, 218] && !arm[331, 187] && !arm[233, 250] && arm.count() < 2500, "${arm.count()}")
        assertEquals(null, wand.select(60, 233))
        // The dial behind it closes.
        val left = assertNotNull(wand.select(135, 187))
        val hour = assertNotNull(wand.hand(left, minute.cut))
        assertTrue(HandDetector.angleGap(hour.angle, 301.0) < 6)
        val layout = WatchfaceLayout("Figure", hands = AnalogHands(233, 233, hour, minute, null))
        val assets = FaceBuilder(spec, awt).build(shot, layout, liftHandsFromPhoto = true, handColor = -1)
        val truth = figure(arms = false).circularMasked()
        val wrong = truth.argb.indices.count { colorDistance(truth.argb[it], assets.background.argb[it]) > 40 }
        assertTrue(wrong < 250, "the arms are gone from the picture: $wrong")
    }

    @Test fun aTapOnAGloveLeavesTheFaceBehindIt() {
        // A nose lies over the left glove, a cream face touches it, and two fingers are drawn with thin lines.
        val shot = figure(face = true)
        out.mkdirs(); File(out, "figure-face-behind.png").writeBytes(shot.toPng())
        val area = assertNotNull(MagicWand(shot, 233, 233).select(128, 190))
        assertTrue(area[135, 200] && area[108, 157], "the glove and its finger")
        assertTrue(!area[150, 186], "not the nose")
        assertTrue(!area[200, 160], "not the face")
        val hand = assertNotNull(MagicWand(shot, 233, 233).hand(area, null))
        assertTrue(assertNotNull(hand.cut?.hidden)[150, 186], "the bite of the nose is filled in")
    }

    @Test fun doesNotTakeAnHourOnTheDialForTheDay() {
        fun word(text: String, x: Int, y: Int, w: Int, h: Int) = TextHit(text, Box(x, y, w, h))
        val hits = listOf(TextHit("10 L", Box(50, 117, 80, 40), listOf(word("10", 50, 117, 50, 40), word("L", 110, 117, 20, 40))), word("MON, FEB 17", 282, 225, 108, 14))
        val date = TextClassifier.classify(hits, spec).single()
        assertEquals(ComplicationKind.DATE to "^EEE, MMM d", date.kind to date.pattern)
    }

    @Test fun seesNoProgressBarsInAFigure() {
        val shot = figure()
        val hands = assertNotNull(FigureHandFinder.find(shot, 233, 233))
        fun arc(x: Int, y: Int, radius: Int, start: Int, sweep: Int) = MeterFinder.Found(MeterShape.Arc(x, y, radius, start, sweep, 9), -1, 0, 0.5)
        val sleeve = arc(293, 235, 24, 235, 243)
        val rim = arc(233, 233, 215, 0, 360)
        assertEquals(listOf(rim), FigureHandFinder.besideFigure(shot, hands, listOf(sleeve, rim)))
    }

    @Test fun doesNotInventHandsOnAnEmptyDial() {
        val face = dial(0, 0, 0, drawHands = false)
        for (y in 180..230) for (x in 150..316) if ((x / 9) % 2 == 0) face[x, y] = -1 // digit-like bars
        assertEquals(null, HandDetector.detect(face, 233, 233))
    }

    @Test fun classifiesText() {
        val hits = listOf(
            TextHit("10:09", Box(120, 150, 220, 80)), TextHit("FRI 25 DEC", Box(150, 260, 160, 24)),
            TextHit("85%", Box(80, 320, 50, 22)), TextHit("8,250", Box(210, 340, 60, 22)),
            TextHit("72", Box(330, 320, 30, 22)), TextHit("12", Box(220, 12, 30, 24)),
        )
        val kinds = TextClassifier.classify(hits, spec).map { it.kind }.toSet()
        assertEquals(
            setOf(null, ComplicationKind.WEEKDAY, ComplicationKind.DAY, ComplicationKind.MONTH, ComplicationKind.BATTERY, ComplicationKind.STEPS, ComplicationKind.HEART_RATE),
            kinds,
        )
    }

    /** Angular digits like those text recognition fails to read, drawn as thick strokes on a 5 x 9 grid. */
    private fun blockClock(ink: Color, paper: Color, colon: Boolean = true): Pair<RgbaImage, Box> {
        val image = BufferedImage(466, 466, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.color = paper; g.fillRect(0, 0, 466, 466)
        g.color = ink
        g.drawRect(60, 140, 340, 130) // a frame around it, as on many faces
        val bars = mapOf('0' to "abcdef", '1' to "bc", '2' to "abged", '6' to "acdefg")
        var x = 100
        for (c in "10:26") {
            if (c == ':') {
                if (colon) { g.fillRect(x, 188, 16, 16); g.fillRect(x, 222, 16, 16) }
                x += 28; continue
            }
            for (bar in bars.getValue(c)) when (bar) {
                'a' -> g.fillRect(x, 165, 52, 15); 'g' -> g.fillRect(x, 197, 52, 15); 'd' -> g.fillRect(x, 230, 52, 15)
                'b' -> g.fillRect(x + 37, 165, 15, 45); 'c' -> g.fillRect(x + 37, 200, 15, 45)
                'f' -> g.fillRect(x, 165, 15, 45); 'e' -> g.fillRect(x, 200, 15, 45)
            }
            x += 62
        }
        return RgbaImage(466, 466, image.getRGB(0, 0, 466, 466, null, 0, 466)) to Box(137, 165, x - 10 - 137, 80)
    }

    @Test fun findsAClockNobodyCouldRead() {
        for ((ink, paper) in listOf(Color.BLACK to Color.WHITE, Color.WHITE to Color.BLACK, Color(0xE0, 0x20, 0x20) to Color.BLACK, Color.BLACK to Color(0xFF, 0xD0, 0))) {
            val (image, box) = blockClock(ink, paper)
            val found = assertNotNull(ClockFinder.find(image))
            assertEquals(box, found.box)
            // Text recognition saw only the date and one half of the time.
            val hits = listOf(TextHit("FRI 18", Box(180, 100, 80, 24)), TextHit("26", Box(260, 165, 110, 80)))
            val guesses = TextClassifier.classify(hits, spec, found)
            assertEquals(box, guesses.single { it.kind == null }.box)
            assertTrue(guesses.single { it.kind == ComplicationKind.DAY }.box.h < 30)
            assertTrue(colorDistance(ink.rgb, ColorPicker.textColor(image, box)) < 30, "wrong text colour")
        }
    }

    @Test fun seesNoHandsInTheDigits() {
        val (image, box) = blockClock(Color.BLACK, Color.WHITE)
        assertEquals(null, HandDetector.detect(image, 233, 233, listOf(box)))
        assertEquals(null, HandDetector.detect(image, 233, 265, listOf(box))) // clock above the middle
    }

    @Test fun recognisesTheFontOfAClock() {
        val image = BufferedImage(466, 466, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0xC8, 0xD0, 0xC0); g.fillRect(0, 0, 466, 466)
        g.color = Color(0x20, 0x24, 0x20)
        g.font = Font.createFont(Font.TRUETYPE_FONT, File(root, "fonts/DSEG7Classic-Bold.ttf")).deriveFont(80f)
        g.drawString("10:26", 80, 250)
        val shot = RgbaImage(466, 466, image.getRGB(0, 0, 466, 466, null, 0, 466))
        val box = assertNotNull(ClockFinder.find(shot)).box
        val clock = TextElement("time", null, box, ColorPicker.textColor(shot, box))
        val matched = FontMatcher(File(root, "app/src/main/assets/fonts.bin").inputStream()).match(shot, listOf(clock)).single()
        assertEquals("DSEG7Classic-Bold", matched.typeface)
    }

    @Test fun readsValuesByTheirCaptions() {
        fun word(text: String, x: Int, y: Int, w: Int, h: Int) = TextHit(text, Box(x, y, w, h))
        val hits = listOf(
            word("60", 80, 292, 30, 18), word("BPM", 115, 302, 20, 7), word("HEART RATE", 80, 320, 54, 7),
            word("49°/o", 164, 292, 52, 18), word("1979", 164, 354, 58, 18), word("STEPS", 164, 382, 28, 7), word("20", 330, 292, 28, 18), word("WEATHER", 330, 319, 42, 7),
        )
        val found = TextClassifier.classify(hits, spec).associate { it.kind to it.text }
        assertEquals(
            mapOf<ComplicationKind?, String>(
                ComplicationKind.HEART_RATE to "60", ComplicationKind.BATTERY to "49", ComplicationKind.STEPS to "1979", ComplicationKind.TEMPERATURE to "20",
            ),
            found,
        )
    }

    /** A dark sports face with many small values, a two-tone clock and a battery level in dots along a curve. */
    private fun sportsFace(): RgbaImage {
        val image = BufferedImage(466, 466, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0x12, 0x12, 0x12); g.fillRect(0, 0, 466, 466)
        // The app's own font, because every computer has others.
        val font = Font.createFont(Font.TRUETYPE_FONT, File(root, "app/src/main/res/font/roboto.ttf")).deriveFont(10f)
        fun text(what: String, x: Int, y: Int, height: Int, color: Color) {
            val lines = java.awt.font.FontRenderContext(null, true, true)
            val size = 100f * height / font.deriveFont(100f).createGlyphVector(lines, "0").visualBounds.height.toFloat()
            g.font = font.deriveFont(size); g.color = color; g.drawString(what, x, y + height)
        }
        val grey = Color(0xC8, 0xC8, 0xC8); val orange = Color(0xE0, 0x80, 0x20)
        text("KM", 135, 52, 13, orange); text("6.5", 175, 48, 18, grey); text("4", 262, 48, 18, grey); text("MI", 294, 52, 13, orange)
        text("8523", 196, 85, 26, grey); text("LON", 345, 88, 13, orange); text("18:49", 70, 118, 22, grey); text("10:09", 325, 118, 22, grey)
        g.paint = java.awt.LinearGradientPaint(0f, 160f, 0f, 260f, floatArrayOf(0f, 0.4f, 0.41f, 1f), arrayOf(Color(255, 100, 30), Color(255, 150, 90), Color(150, 60, 0), Color(255, 85, 0)))
        for ((x, digit) in listOf(60 to "bc", 140 to "abcdef", 250 to "abcdef", 330 to "abcfgd")) for (bar in digit) when (bar) {
            'a' -> g.fillRect(x, 160, 64, 18); 'g' -> g.fillRect(x, 201, 64, 18); 'd' -> g.fillRect(x, 242, 64, 18)
            'b' -> g.fillRect(x + 46, 160, 18, 55); 'c' -> g.fillRect(x + 46, 205, 18, 55); 'f' -> g.fillRect(x, 160, 18, 55); 'e' -> g.fillRect(x, 205, 18, 55)
        }
        g.fillRect(219, 198, 16, 16); g.fillRect(219, 220, 16, 16)
        text("WED", 120, 290, 18, grey); text("28", 215, 286, 25, grey); text("FEB", 300, 290, 18, grey)
        g.color = orange; g.fillRect(187, 298, 14, 3); g.fillRect(270, 298, 14, 3)
        for (i in 0 until 10) {
            val a = (207 - 6 * i) * PI / 180
            val x = 233 + 186 * sin(a); val y = 233 - 186 * cos(a)
            g.color = Color(0x80, 0x80, 0x80); g.stroke = BasicStroke(2f)
            if (i < 7) g.fill(java.awt.geom.Ellipse2D.Double(x - 7, y - 7, 14.0, 14.0)) else g.draw(java.awt.geom.Ellipse2D.Double(x - 6, y - 6, 12.0, 12.0))
        }
        return RgbaImage(466, 466, image.getRGB(0, 0, 466, 466, null, 0, 466)).circularMasked()
    }

    @Test fun findsEveryValueOnASportsFace() {
        val fonts = FontMatcher(File(root, "app/src/main/assets/fonts.bin").inputStream())
        val shot = sportsFace()
        out.mkdirs(); File(out, "sports.png").writeBytes(shot.toPng())
        val clock = assertNotNull(ClockFinder.find(shot))
        assertTrue(clock.box.h in 98..102 && clock.box.w > 270, "$clock")
        // Text recognition missed most of it, cut a digit off, and took the clock for the day.
        val read = listOf(TextHit("8:49", Box(86, 116, 50, 26)), TextHit("10", Box(100, 160, 180, 100)), TextHit("KM", Box(135, 52, 25, 13)), TextHit("MI", Box(294, 52, 18, 13)), TextHit("LON", Box(345, 88, 32, 13)), TextHit("STEPS", Box(210, 116, 50, 13)))
        val guesses = TextClassifier.classify(ShapeReader.join(read, ShapeReader(fonts).read(shot)), spec, clock)
        fun text(kind: ComplicationKind) = guesses.firstOrNull { it.kind == kind }?.text
        assertEquals(clock.box, guesses.single { it.kind == null }.box)
        assertEquals("28", text(ComplicationKind.DAY)); assertEquals("8523", text(ComplicationKind.STEPS))
        assertEquals("6.5", text(ComplicationKind.DISTANCE)); assertEquals("4", text(ComplicationKind.MILES))
        assertEquals("18:49", text(ComplicationKind.SUNSET)); assertEquals("10:09", text(ComplicationKind.SECOND_TIME))
        assertEquals("Europe/London", guesses.single { it.kind == ComplicationKind.SECOND_TIME }.zone)
        assertTrue(text(ComplicationKind.WEEKDAY) == "WED" && text(ComplicationKind.MONTH) == "FEB")

        val dots = MeterFinder.find(shot, guesses.map { it.box }).single()
        assertEquals(10, (dots.shape as MeterShape.Blocks).cells.size)
        assertEquals(70, Math.round(dots.filled * 100).toInt())

        val texts = guesses.map { TextElement(it.kind?.name?.lowercase() ?: "time", it.kind, it.box, ColorPicker.textColor(shot, it.box), read = it.text, zone = it.zone, shades = ColorPicker.shades(shot, it.box), found = it.box) }
        val time = texts.first { it.kind == null }
        assertTrue(time.shades.isNotEmpty() && texts.filter { it.kind != null }.all { it.shades.isEmpty() }, "only the clock has two tones")
        val layout = WatchfaceLayout("Sports", texts, meters = MeterLinker.link(listOf(dots), texts, spec).meters)
        val assets = FaceBuilder(spec, awt).build(shot, layout, true, -1)
        File(out, "sports-face.png").writeBytes(PreviewRenderer.render(layout, assets, spec).toPng())
        val zero = assets.glyphs.getValue("time").digits[0]
        fun strongest(y: Int) = (0 until zero.width).map { zero[it, y] }.maxBy { it.a }
        assertTrue(colorDistance(strongest(zero.height * 35 / 100), strongest(zero.height / 2)) > 60, "the digits keep both tones")
        // Its colon has the dots of the picture, which start 38 rows down.
        val colon = assertNotNull(assets.glyphs.getValue("time").colon)
        assertTrue((0 until 36).all { y -> (0 until colon.width).all { colon[it, y].a < 60 } } && (0 until colon.width).any { colon[it, 45].a > 200 })
        val script = String(WatchfaceProjectGenerator(spec).deviceFiles(layout, assets, 7_000_001, 0).getValue("watchface/index.js"))
        listOf("hmSensor.id.DISTANCE", "toFixed(1)", "toFixed(0)", "hmUI.data_type.SUN_SET", "zone_second_time").forEach { assertTrue(it in script, it) }
        assertTrue(script.lines().none { it.trim().startsWith("[") || it.trim().startsWith("(") && !it.trim().startsWith("(() =>") }, "the script has no semicolons")
    }

    @Test fun tellsSmallTimesApart() {
        val clock = TextHit("10:09", Box(100, 180, 260, 90))
        fun kind(text: String, vararg near: TextHit) = TextClassifier.classify(listOf(clock, TextHit(text, Box(180, 330, 60, 20))) + near, spec).firstOrNull { it.kind != null }
        assertEquals(ComplicationKind.SUNRISE, kind("06:41")?.kind)
        assertEquals(ComplicationKind.SUNSET, kind("18:52")?.kind)
        assertEquals(ComplicationKind.SECOND_TIME, kind("15:09")?.kind)
        assertEquals("Asia/Tokyo", kind("18:09", TextHit("TOKYO", Box(180, 355, 60, 14)))?.zone)
        assertEquals(null, kind("8:05", TextHit("SLEEP", Box(120, 330, 55, 20))))
    }

    @Test fun knowsTheTimeInOtherPlaces() {
        val from = java.time.Instant.parse("2026-12-27T12:00:00Z")
        val london = City.offsets("Europe/London", from)
        assertEquals(0L to 0, london.first())
        assertEquals(java.time.Instant.parse("2027-03-28T01:00:00Z").epochSecond to 60, london[1])
        assertEquals(listOf(0L to 330), City.offsets("Asia/Kolkata", from))
        City.entries.forEach { City.offsets(it.zone, from) }
    }

    @Test fun ignoresDashesBesideAValue() {
        fun letters(text: String, vararg x: Int) = text.mapIndexed { i, c -> TextHit(c.toString(), Box(x[i], 322, 14, 30)) }
        assertEquals(listOf("28"), TextHit.words(letters("-28-", 186, 213, 233, 262)).map { it.text })
        assertEquals(listOf("-5"), TextHit.words(letters("-5", 186, 203)).map { it.text })
    }

    @Test fun separatesValuesThatWereReadAsOne() {
        // As ML Kit read the two on a face with a heart rate of 60 beside a battery level of 49%.
        val at = listOf(82, 96, 164, 178, 195)
        val words = TextHit.words("6049%".mapIndexed { i, c -> TextHit(c.toString(), Box(at[i], 292, 12, 18)) })
        assertEquals(listOf("60", "49%"), words.map { it.text })
        val hits = listOf(TextHit("6049%", Box(82, 292, 132, 18), words), TextHit("HEART RATE", Box(79, 318, 47, 8)))
        val found = TextClassifier.classify(hits, spec)
        assertEquals(setOf(ComplicationKind.HEART_RATE, ComplicationKind.BATTERY), found.map { it.kind }.toSet())
        assertEquals(Box(164, 292, 43, 18), found.first { it.kind == ComplicationKind.BATTERY }.box)
    }

    @Test fun makesProgressBarsWork() {
        val image = BufferedImage(466, 466, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val lit = Color(0xFA, 0x5C, 0x12)
        val unlit = Color(0xDD, 0xDE, 0xE1)
        g.color = Color(0xF6, 0xF7, 0xFA); g.fillRect(0, 0, 466, 466)
        for (i in 0 until 14) { g.color = if (i < 7) lit else unlit; g.fillRect(163 + i * 11, 317, 8, 10) }
        for (row in 0 until 6) for (i in 0 until 6) { g.color = if (row == 0 || row == 1 && i == 0) lit else unlit; g.fillRect(270 + i * 7, 390 - row * 7, 4, 4) }
        g.color = unlit; g.fillRoundRect(100, 120, 200, 8, 8, 8); g.color = lit; g.fillRoundRect(100, 120, 120, 8, 8, 8); g.fillRect(110, 120, 110, 8)
        g.stroke = java.awt.BasicStroke(3f); g.color = unlit; g.drawOval(45, 45, 376, 376); g.color = lit; g.drawArc(45, 45, 376, 376, 90, -90)
        val shot = RgbaImage(466, 466, image.getRGB(0, 0, 466, 466, null, 0, 466))
        fun value(kind: ComplicationKind, x: Int, y: Int, read: String, sure: Float = 0.8f) =
            TextElement(kind.name.lowercase(), kind, Box(x, y, 50, 18), dark, read = read, confidence = sure)

        val found = MeterFinder.find(shot)
        // The battery level was read without its sign, so it looked like a heart rate.
        val texts = listOf(value(ComplicationKind.HEART_RATE, 164, 292, "49", 0.45f), value(ComplicationKind.STEPS, 164, 370, "1,979"), value(ComplicationKind.CALORIES, 100, 95, "240"))
        val linked = MeterLinker.link(found, texts, spec)
        assertEquals(setOf(ComplicationKind.BATTERY, ComplicationKind.STEPS, ComplicationKind.CALORIES), linked.texts.map { it.kind }.toSet())
        assertEquals(
            mapOf(ComplicationKind.BATTERY to 50, ComplicationKind.STEPS to 19, ComplicationKind.CALORIES to 60, null to 25),
            linked.meters.associate { it.kind to Math.round(it.filled * 100).toInt() },
        )

        val layout = WatchfaceLayout("Bars", linked.texts, meters = linked.meters)
        val assets = FaceBuilder(spec, awt).build(shot, layout, liftHandsFromPhoto = false, handColor = dark)
        assertTrue(colorDistance(assets.background[166, 322], unlit.rgb) < 12, "the battery bar is emptied")
        assertTrue(colorDistance(assets.background[233 + 133, 233 - 133], unlit.rgb) < 40, "the ring is emptied")
        val full = assets.meters.getValue(linked.meters.first { it.kind == ComplicationKind.BATTERY }.id)
        assertEquals(14, full.frames.size)
        assertTrue(colorDistance(full.frames.last()[full.frames.last().width - 5, 6], lit.rgb) < 12, "the last picture is full")
        val script = String(WatchfaceProjectGenerator(spec).deviceFiles(layout, assets, 7_000_001, 0).getValue("watchface/index.js"))
        listOf("type: hmUI.data_type.BATTERY", "type: hmUI.data_type.STEP", "image_length: 36", "hmUI.widget.ARC_PROGRESS", "clock.second").forEach { assertTrue(it in script, it) }
    }

    @Test fun findsAClockWithoutAColon() {
        val (image, box) = blockClock(Color.WHITE, Color.BLACK, colon = false)
        val found = assertNotNull(ClockFinder.find(image))
        assertEquals(box, found.box)
        assertTrue(found.confidence < 0.6f)
    }

    @Test fun seesNoClockOnAnAnalogDial() = assertEquals(null, ClockFinder.find(dial(10, 9, 36)))

    @Test fun acceptsATimeReadWithLetters() {
        fun isClock(text: String) = TextClassifier.classify(listOf(TextHit(text, Box(120, 150, 220, 80))), spec).any { it.kind == null }
        assertTrue(listOf("10:26", "1O:26", "I0:2G", "10;26").all(::isClock))
        assertTrue(listOf("10:88", "SO:LD", "1,979").none(::isClock))
    }

    @Test fun usesExactWordPlaces() {
        val weekday = Box(300, 225, 38, 18)
        val day = Box(346, 225, 25, 18)
        val line = TextHit("FRI 25", Box(300, 225, 71, 18), listOf(TextHit("FRI", weekday), TextHit("25", day)))
        assertEquals(
            mapOf(ComplicationKind.WEEKDAY to weekday, ComplicationKind.DAY to day),
            TextClassifier.classify(listOf(line), spec).associate { it.kind!! to it.box },
        )
    }

    @Test fun movesBoxesToTheLetters() {
        val image = RgbaImage(200, 60).apply { argb.fill(argbOf(255, 16, 34, 58)) }
        fun letter(from: Int, to: Int) { for (y in 20 until 40) for (x in from until to) image[x, y] = -1 }
        letter(40, 48); letter(51, 59); letter(62, 66)  // F R I
        letter(76, 84); letter(87, 95)                  // 2 5
        val cutOff = Box(47, 20, 25, 20)
        val day = Box(72, 20, 23, 20)
        val both = listOf(cutOff, day)
        assertEquals(Box(40, 20, 26, 20), TextBoxSnapper.snap(image, cutOff, both))
        assertEquals(Box(76, 20, 19, 20), TextBoxSnapper.snap(image, day, both))
        // Touching something long, such as a hand: leave that edge alone.
        letter(0, 40)
        assertEquals(47, TextBoxSnapper.snap(image, cutOff, both).x)
    }

    @Test fun keepsTheWholeWordWhenAHandCutsIn() {
        val image = RgbaImage(200, 60).apply { argb.fill(argbOf(255, 16, 34, 58)) }
        for (y in 20 until 40) for (x in 40 until 90) if (x % 10 < 6) image[x, y] = argbOf(255, 80, 220, 130)
        for (y in 0 until 60) for (x in 78 until 200) if (x - 78 > y / 2) image[x, y] = -1 // white hand
        val box = Box(40, 20, 48, 20)
        assertTrue(TextBoxSnapper.snap(image, box).let { it.x <= 41 && it.w >= 44 })
    }

    @Test fun followsAHandBehindText() {
        // The second hand at 36 s passes under the digital time.
        val found = assertNotNull(HandDetector.detect(dial(10, 9, 36), 233, 233, listOf(Box(150, 290, 166, 44))))
        val second = assertNotNull(found.second)
        assertTrue(HandDetector.angleGap(second.angle, 216.0) < 3 && second.length > 165)
    }

    @Test fun doesNotLiftTextBesideAHand() {
        val shot = dial(10, 9, 36)
        // Green text touching the side of the minute hand (54 degrees) halfway out.
        val box = Box(300, 194, 40, 14)
        for (y in box.y until box.y + box.h) for (x in box.x until box.x + box.w)
            if (colorDistance(shot[x, y], argbOf(255, 0x10, 0x22, 0x3A)) < 14) shot[x, y] = argbOf(255, 0, 255, 0)
        val text = TextElement("battery", ComplicationKind.BATTERY, box, argbOf(255, 0, 255, 0))
        val assets = FaceBuilder(spec, awt).build(shot, WatchfaceLayout("t", listOf(text), HandDetector.detect(dial(10, 9, 36), 233, 233)), true, -1)
        val green = assets.hands!!.minute!!.image.argb.count { (it ushr 24) > 60 && it.g > it.r + 60 }
        assertTrue(green < 25, "$green green pixels were lifted with the hand")
    }

    /** Answers like the watch: checks the size and checksum it was promised, and misses one packet. */
    private class FakeWatch(val chunk: Int = 1000, val refuse: ByteArray? = null) : FaceTransfer.Link {
        override val packetSize = 244
        var received = ByteArray(0)
        var installed = false
        private var size = 0
        private var crc = 0
        private var hiccup = true
        private val replies = ArrayDeque<ByteArray>()
        private fun le(b: ByteArray, at: Int, n: Int) = (0 until n).sumOf { (b[at + it].toLong() and 0xFF) shl (8 * it) }.toInt()
        private fun ok(command: Int, vararg more: Int) { replies += (listOf(0x10, command, 1) + more.toList()).map { it.toByte() }.toByteArray() }

        override fun command(bytes: ByteArray) {
            if (refuse != null && refuse[1] == bytes[0]) { replies += refuse; return }
            when (val command = bytes[0].toInt() and 0xFF) {
                0xD0 -> { replies += byteArrayOf(0x10, 0x55, 1); ok(command, 0, chunk and 0xFF, chunk shr 8) }
                0xD2 -> {
                    check(bytes.size == 14 && bytes[1].toInt() == 8 && le(bytes, 10, 2) == chunk)
                    size = le(bytes, 2, 4); crc = le(bytes, 6, 4); ok(command)
                }
                0xD5 -> { check(java.util.zip.CRC32().apply { update(received) }.value.toInt() == crc); ok(command) }
                0xD6 -> { installed = true; ok(command) }
                else -> ok(command)
            }
        }
        override fun data(bytes: ByteArray) {
            check(bytes.size <= packetSize)
            received += bytes
            if (received.size % chunk != 0 && received.size != size) return
            if (hiccup && received.size >= 2 * chunk) { hiccup = false; received = received.copyOf(chunk) }
            replies += byteArrayOf(0x10, 0xD4.toByte()) + ByteArray(4) { (received.size ushr (8 * it)).toByte() }
        }
        override fun reply() = replies.removeFirst()
    }

    @Test fun sendsAFaceOverBluetooth() {
        for (size in listOf(100, 1000, 70_123)) {
            val file = ByteArray(size) { (it * 7).toByte() }
            val watch = FakeWatch()
            val steps = mutableListOf<Float>()
            FaceTransfer(watch).send(file, steps::add)
            assertTrue(watch.installed && file.contentEquals(watch.received))
            assertEquals(1f, steps.last())
        }
    }

    @Test fun explainsWhyTheWatchRefused() {
        fun message(vararg reply: Int) = runCatching {
            FaceTransfer(FakeWatch(refuse = reply.map { it.toByte() }.toByteArray())).send(ByteArray(10))
        }.exceptionOrNull()?.message.orEmpty()
        assertTrue("battery" in message(0x10, 0xD2, 0x22))
        assertTrue("full" in message(0x10, 0xD3, 0x47))
        assertTrue("10 d2 05" in message(0x10, 0xD2, 0x05))
    }

    @Test fun servesTheFaceToTheSamePhone() {
        val events = java.util.concurrent.LinkedBlockingQueue<FaceServer.Event>()
        fun next() = events.poll(5, java.util.concurrent.TimeUnit.SECONDS)
        val zpk = ByteArray(300_000) { it.toByte() }
        FaceServer(zpk, events::add).use { server ->
            assertTrue(server.installLink.startsWith("zpkd1://127.0.0.1:"))
            val url = server.installLink.replace("zpkd1://", "http://")
            assertTrue(zpk.contentEquals(java.net.URI("$url?from=zepp").toURL().openStream().use { it.readBytes() }))
            assertEquals(FaceServer.Event.SENT, next())
            val other = java.net.URI(url.substringBeforeLast('/') + "/secret").toURL().openConnection() as java.net.HttpURLConnection
            assertEquals(404, other.responseCode)
            runCatching { java.net.URI(url.replace("http://", "https://")).toURL().openStream() }
            assertEquals(FaceServer.Event.WANTS_HTTPS, next())
        }
    }

    @Test fun tgaMatchesOfficialHeader() {
        // Header captured from Zepp's own packager for a 20 x 10 image with alpha.
        val bytes = TgaEncoder.encode(RgbaImage(20, 10), premultiplied = false)
        assertEquals("2e010100000001200000000020000a000820534f4d48140000000100", bytes.take(28).joinToString("") { "%02x".format(it) })
        assertEquals(1408, bytes.size)
        assertEquals(447424, TgaEncoder.encode(RgbaImage(466, 466).circularMasked(), premultiplied = true).size)
    }

    @Test fun duplicatesAFace() {
        val about = """{"app":{"appId":1119147,"appName":"A \"b\""},"i18n":{"en-US":{"appName":"A"}}}""".toByteArray()
        val device = ZpkPackager.zip(linkedMapOf("app.json" to about, "assets/a.png" to byteArrayOf(1, 2, 3)))
        val original = ZpkPackager.open(ZpkPackager.zip(linkedMapOf("device.zip" to device, "app-side.zip" to ZpkPackager.zip(mapOf("app.json" to about)))))
        val copy = ZpkPackager.copyOf(original, 7_000_001, "It's \$1 \"copy\"")
        fun files(zip: ByteArray) = java.util.zip.ZipInputStream(zip.inputStream()).use { z -> generateSequence { z.nextEntry }.associate { it.name to z.readBytes() } }
        val wanted = """{"app":{"appId":7000001,"appName":"It's ${'$'}1 \"copy\""},"i18n":{"en-US":{"appName":"It's ${'$'}1 \"copy\""}}}"""
        assertEquals(wanted, String(files(copy.deviceZip).getValue("app.json")))
        assertEquals(wanted, String(files(files(copy.zpk).getValue("app-side.zip")).getValue("app.json")))
        assertEquals(listOf<Byte>(1, 2, 3), files(copy.deviceZip).getValue("assets/a.png").toList())
    }

    @Test fun readsPicturesFromAFace() {
        val solid = RgbaImage(20, 10).also { for (i in it.argb.indices) it.argb[i] = if (i % 20 < 7) 0xFFFF0000.toInt() else 0xFF0000FF.toInt() }
        val clear = solid.copy().also { it[3, 4] = 0 }
        for (image in listOf(solid, clear)) {
            val read = TgaDecoder.decode(TgaEncoder.encode(image, premultiplied = true))
            assertEquals(listOf(20, 10), listOf(read.width, read.height))
            assertTrue(image.argb.contentEquals(read.argb))
        }
        val packages = ZpkPackager.open(ZpkPackager.zip(mapOf("app.json" to """{"app":{"icon":"a.png"}}""".toByteArray(), "assets/a.png" to TgaEncoder.encode(solid, true))))
        assertTrue(solid.argb.contentEquals(assertNotNull(ZpkPackager.picture(packages)).argb))
    }

    @Test fun multipliesColourByAlphaForGtr4() {
        // Zepp's packager turns red at alpha 136 into 136,0,0,136 for the GTR 4 and 255,0,0,136 for the Active 2.
        val image = RgbaImage(16, 1).apply { this[0, 0] = argbOf(136, 255, 0, 0) }
        fun entry(premultiplied: Boolean) = TgaEncoder.encode(image, premultiplied).drop(68).take(4).map { it.toInt() and 0xFF }
        assertEquals(listOf(136, 0, 0, 136), entry(true))
        assertEquals(listOf(255, 0, 0, 136), entry(false))
    }

    @Test fun writesCompleteFace() {
        val shot = dial(10, 9, 36)
        val layout = WatchfaceLayout(
            name = "AmazWatch Sample",
            texts = listOf(
                TextElement("time", null, Box(150, 290, 166, 44), 0xFFFFFFFF.toInt()),
                TextElement("battery", ComplicationKind.BATTERY, Box(110, 180, 50, 20), 0xFF66DD88.toInt()),
                TextElement("steps", ComplicationKind.STEPS, Box(200, 350, 66, 20), 0xFFFFCC44.toInt()),
                TextElement("temp", ComplicationKind.TEMPERATURE, Box(205, 120, 50, 22), 0xFFFFFFFF.toInt()),
                TextElement("heart", ComplicationKind.HEART_RATE, Box(140, 225, 40, 20), 0xFFFF6666.toInt()),
                TextElement("weekday", ComplicationKind.WEEKDAY, Box(300, 225, 40, 18), 0xFFFFFFFF.toInt()),
                TextElement("day", ComplicationKind.DAY, Box(345, 225, 26, 18), 0xFFFFFFFF.toInt()),
                TextElement("month", ComplicationKind.MONTH, Box(300, 200, 40, 18), 0xFFFFFFFF.toInt()),
            ),
            hands = HandDetector.detect(shot, 233, 233),
        )
        val assets = FaceBuilder(spec, awt).build(shot, layout, true, -1)
        val generator = WatchfaceProjectGenerator(spec)
        val id = WatchfaceProjectGenerator.appIdFor("sample")
        assertTrue(id in 7_000_000..8_999_999)
        assertEquals("\"a \\\"b\\\"\"", WatchfaceProjectGenerator.quote("a \"b\""))
        generator.writeProject(layout, assets, id, File(out, "project"))
        val packages = ZpkPackager(generator, spec).build(layout, assets, id, 1_798_236_461)
        File(out, "face.zpk").writeBytes(packages.zpk)
        File(out, "face.zab").writeBytes(packages.zab!!)
        File(out, "device.zip").writeBytes(packages.deviceZip)
        fun wrapped(name: String, file: ByteArray) = java.io.ByteArrayOutputStream().also { bytes ->
            java.util.zip.ZipOutputStream(bytes).use { it.putNextEntry(java.util.zip.ZipEntry(name)); it.write(file) }
        }.toByteArray()
        for (file in listOf(packages.zpk, packages.deviceZip, wrapped("face/My face.zpk", packages.zpk), wrapped("face.zip", packages.deviceZip))) {
            val opened = ZpkPackager.open(file)
            assertTrue(opened.deviceZip.contentEquals(packages.deviceZip))
            assertTrue(ZpkPackager.open(opened.zpk).deviceZip.contentEquals(packages.deviceZip))
        }
        assertTrue(runCatching { ZpkPackager.open("<html>".toByteArray()) }.isFailure)
        assertTrue(runCatching { ZpkPackager.open(wrapped("readme.txt", byteArrayOf(1))) }.isFailure)
        File(out, "input.png").writeBytes(shot.toPng())
        File(out, "cleaned.png").writeBytes(assets.background.toPng())
        File(out, "preview.png").writeBytes(PreviewRenderer.render(layout, assets, spec).toPng())
        File(out, "preview_4_40.png").writeBytes(PreviewRenderer.render(layout, assets, spec, 4, 40, 5).toPng())
    }

    @Test fun showsTheHourWithOrWithoutAZero() {
        val shot = dial(10, 9, 36)
        fun made(zero: Boolean): Pair<String, Motion> {
            val time = TextElement("time", null, Box(150, 290, 166, 44), -1, leadingZero = zero)
            val layout = WatchfaceLayout("Zero", texts = listOf(time))
            val assets = FaceBuilder(spec, awt).build(shot, layout, true, -1)
            val dir = File(out, "zero-$zero")
            WatchfaceProjectGenerator(spec).writeProject(layout, assets, 7_000_000, dir)
            val script = dir.walk().first { it.name == "index.js" && it.parentFile.name == "watchface" }.readText()
            return script to PreviewRenderer.text(time, assets)!!
        }
        val (padded, wide) = made(true)
        val (plain, narrow) = made(false)
        assertTrue("hour_zero: 1" in padded && "hour_align: hmUI.align.LEFT" in padded)
        // Both the normal and the always-on time, each for hours of one and of two digits.
        assertEquals(4, Regex("hour_zero: 0").findAll(plain).count())
        assertEquals(4, Regex("hour_align: hmUI.align.RIGHT").findAll(plain).count())
        assertTrue(plain.lines().none { it.trim().startsWith("[") }, "the script has no semicolons")
        assertEquals(wide.x + wide.frames.first().width / 2, narrow.x + narrow.frames.first().width / 2)
        assertTrue(narrow.frames.first().width < wide.frames.first().width)
    }

    @Test fun showsAnyTimeAndDate() {
        val kinds = listOf(null, ComplicationKind.DAY, ComplicationKind.MONTH, ComplicationKind.WEEKDAY)
        val texts = kinds.mapIndexed { i, kind -> TextElement("text$i", kind, Box(150, 100 + i * 60, 166, 44), -1, leadingZero = false, align = Align.RIGHT) }
        val layout = WatchfaceLayout("Clock", texts = texts)
        val assets = FaceBuilder(spec, awt).build(dial(10, 9, 36), layout, true, -1)
        fun shown(i: Int, hour: Int, date: java.time.LocalDate) = PreviewRenderer.text(texts[i], assets, hour, 5, date)!!
        val monday = java.time.LocalDate.of(2027, 2, 1)
        assertTrue(shown(3, 0, monday).frames[0].argb.contentEquals(assets.glyphs.getValue("text3").words[0].argb))
        assertTrue(shown(2, 0, monday).frames[0].argb.contentEquals(assets.glyphs.getValue("text2").words[1].argb))
        val digit = assets.glyphs.getValue("text1").digits
        assertTrue(shown(1, 0, monday).frames[0].part(0, 0, digit[0].width, digit[0].height).argb.contentEquals(digit[0].argb), "the watch pads the day")
        // Two digits need the room that one leaves empty.
        assertEquals(digit[0].width, shown(0, 14, monday).frames[0].width - shown(0, 3, monday).frames[0].width)
        assertEquals(digit[0].width, shown(0, 3, monday).x - shown(0, 14, monday).x)
    }

    @Test fun keepsTheTimeOnItsSide() {
        val box = Box(100, 200, 260, 44)
        for (align in Align.entries) {
            val time = TextElement("time", null, box, -1, leadingZero = false, align = align)
            val assets = FaceBuilder(spec, awt).build(dial(10, 9, 36), WatchfaceLayout("Side", texts = listOf(time)), true, -1)
            for (hour in listOf(9, 10)) {
                val shown = PreviewRenderer.text(time, assets, hour, 9)!!
                val width = shown.frames.first().width
                val (left, right) = shown.x - box.x to box.x + box.w - shown.x - width
                when (align) {
                    Align.LEFT -> assertEquals(0, left)
                    Align.CENTER -> assertTrue(left - right in -1..1)
                    Align.RIGHT -> assertEquals(0, right)
                }
                // The watch puts a single digit in the second of the two places.
                val p = ClockPlacement.of(time, assets.glyphs.getValue("time"), hour < 10)
                assertEquals(shown.x, if (hour < 10) p.hourX + assets.glyphs.getValue("time").digits.first().width else p.hourX)
            }
        }
    }

    @Test fun keepsAmBesideTheColon() {
        val time = TextElement("time", null, Box(100, 200, 260, 60), -1, leadingZero = false)
        val inside = TextElement("half", ComplicationKind.AM_PM, Box(220, 202, 20, 12), -1)
        for (half in listOf(inside, inside.copy(box = Box(220, 280, 20, 12)))) {
            val layout = WatchfaceLayout("Half", texts = listOf(time, half))
            val assets = FaceBuilder(spec, awt).build(dial(10, 9, 36), layout, true, -1)
            fun at(hour: Int, text: TextElement) = PreviewRenderer.text(text, assets, hour, 9, layout = layout)!!.x
            val set = assets.glyphs.getValue("time")
            val colon = ClockPlacement.of(time, set, true).colonX + set.colon!!.width / 2
            val word = assets.glyphs.getValue("half").words.first().width
            assertTrue(at(9, half) < at(10, half) || half != inside)
            if (half == inside) assertTrue(at(9, half) + word / 2 - colon in -1..1) else assertEquals(at(10, half), at(9, half))
            val dir = File(out, "half-${half == inside}")
            WatchfaceProjectGenerator(spec).writeProject(layout, assets, 7_000_000, dir)
            val script = dir.walk().first { it.name == "index.js" && it.parentFile.name == "watchface" }.readText()
            assertEquals(if (half == inside) 2 else 1, Regex("am_x").findAll(script).count())
            assertEquals(half == inside, "narrow_half]" in script)
        }
    }

    @Test fun readsWrittenDates() {
        fun read(line: String) = DatePattern.read(line)?.pattern?.text
        assertEquals("EEEE, MMMM d", read("Monday, October 17"))
        assertEquals("EEEE, MMMM d", read("Monclay,October17"))
        assertEquals("EEE d MMM", read("Tue 5 May"))
        assertEquals("^EEE, MMM dd", read("MON, FEB 07"))
        assertEquals("d MMMM yyyy", read("17 October 2022"))
        assertEquals("EEEE", read("Wednesday"))
        for (other in listOf("10:09", "865 KCAL", "50", "PM", "Monday run", "17 38")) assertEquals(null, read(other))
        assertEquals(false, DatePattern.read("FRI 25 DEC")!!.isWritten)
        for (pattern in DatePattern.CHOICES) assertEquals(pattern, read(DatePattern(pattern).write(java.time.LocalDate.of(2026, 9, 16))))
        val (sundays, mondays) = DatePattern.read("Monday, October 17")!!.weeks()
        assertTrue(43 in sundays && 42 in mondays && 43 !in mondays)
    }

    @Test fun tellsValuesByTheirIconsAndPlace() {
        fun word(text: String, x: Int, y: Int, w: Int, h: Int) = TextHit(text, Box(x, y, w, h))
        val icons = mapOf(141 to IconKind.WATCH, 295 to IconKind.PHONE, 262 to IconKind.FLAME, 370 to IconKind.CALENDAR)
        val hits = listOf(
            word("50", 141, 89, 32, 20), word("50", 295, 89, 33, 20), word("Monday, October 17", 98, 125, 272, 28), word("10:09", 78, 164, 314, 91), word("PM", 32, 232, 34, 19),
            word("38", 400, 233, 26, 19), word("2567", 54, 320, 56, 19), word("22°C", 155, 320, 55, 18), word("865", 262, 320, 43, 19), word("43", 370, 320, 28, 19),
        )
        val found = TextClassifier.classify(hits, spec, ClockFinder.Found(Box(78, 164, 314, 91), 0.95f)) { box -> icons[box.x]?.let { IconFinder.Icon(it, Box(if (it == IconKind.WATCH) box.x + 37 else box.x, box.y, 14, 20), it == IconKind.WATCH) } }
        assertEquals(
            setOf(null, ComplicationKind.BATTERY, ComplicationKind.DATE, ComplicationKind.AM_PM, ComplicationKind.SECONDS, ComplicationKind.STEPS, ComplicationKind.TEMPERATURE, ComplicationKind.CALORIES, ComplicationKind.WEEK),
            found.map { it.kind }.toSet(),
        )
        fun one(kind: ComplicationKind) = found.single { it.kind == kind }.let { it.fill(TextElement("x", it.kind, it.box, -1)) }
        assertEquals(141, one(ComplicationKind.BATTERY).box.x)
        assertEquals(Align.RIGHT to false, one(ComplicationKind.BATTERY).let { it.align to it.percent })
        assertEquals("EEEE, MMMM d", one(ComplicationKind.DATE).pattern)
        // An icon under the day belongs to something else.
        val line = TextClassifier.classify(listOf(word("WED", 124, 328, 46, 19), word("28", 213, 322, 36, 31), word("FEB", 301, 327, 33, 20)), spec) { box -> if (box.x == 213) IconFinder.Icon(IconKind.BATTERY, Box(222, 360, 18, 32), false) else null }
        assertEquals("28", line.single { it.kind == ComplicationKind.DAY }.text)
        assertTrue(one(ComplicationKind.WEEK).weekFromSunday && one(ComplicationKind.TEMPERATURE).unitLetter)
    }

    @Test fun knowsIcons() {
        // A drop with a hole, a round watch between two straps, and a phone.
        fun draw(shape: java.awt.Graphics2D.() -> Unit): RgbaImage {
            val image = BufferedImage(466, 466, BufferedImage.TYPE_INT_ARGB)
            image.createGraphics().apply {
                setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                color = Color.BLACK; fillRect(0, 0, 466, 466); color = Color(0x40, 0xA0, 0xF0); shape()
            }
            return RgbaImage(466, 466, image.getRGB(0, 0, 466, 466, null, 0, 466))
        }
        val watch = draw { fillRect(205, 100, 14, 6); fillRect(205, 118, 14, 6); fillOval(202, 103, 19, 19); color = Color.BLACK; fillOval(205, 106, 13, 13) }
        val phone = draw { fillRoundRect(204, 100, 16, 24, 4, 4); color = Color.BLACK; fillRect(206, 103, 12, 16) }
        val value = Box(165, 102, 32, 20)
        assertEquals(IconKind.WATCH to true, IconFinder.beside(watch, value)?.let { it.kind to it.aside })
        assertEquals(IconKind.PHONE, IconFinder.beside(phone, value)?.kind)
        assertEquals(null, IconFinder.beside(draw { }, value))
    }

    @Test fun keepsAWrittenDateTogether() {
        val date = TextElement("date", ComplicationKind.DATE, Box(98, 125, 272, 22), -1, found = Box(98, 125, 272, 22), read = "Monday, October 17")
        val time = TextElement("time", null, Box(78, 164, 314, 91), -1, leadingZero = false)
        val seconds = TextElement("seconds", ComplicationKind.SECONDS, Box(400, 233, 26, 19), -1)
        val layout = WatchfaceLayout("Date", texts = listOf(date, time, seconds, TextElement("week", ComplicationKind.WEEK, Box(370, 320, 28, 19), -1)))
        val shot = RgbaImage(466, 466, IntArray(466 * 466) { RgbaImage.BLACK })
        for (y in 147..153) for (x in 160..163) shot[x, y] = -1 // the tail of a "y"
        for (y in 130..147) for (x in 160..163) shot[x, y] = -1
        val assets = FaceBuilder(spec, awt).build(shot, layout, false, -1)
        assertTrue((140..160).all { y -> (150..170).all { x -> assets.background[x, y].g < 20 } })
        val shown = PreviewRenderer.text(date, assets)!!
        assertTrue(kotlin.math.abs(shown.x + shown.frames.first().width / 2 - date.box.centerX) <= 1)
        assertEquals(listOf(7, 12, 31), assets.glyphs.getValue("date").parts.map { it.size })
        // However wide its font, the time stays clear of what is beside it.
        val tight = layout.copy(texts = layout.texts.map { if (it.id == "seconds") it.copy(box = it.box.copy(x = 340)) else it })
        val fitted = FaceBuilder(spec, awt).build(shot, tight.copy(texts = tight.texts.map { if (it.kind == null) it.copy(box = Box(130, 164, 200, 91)) else it }), false, -1).glyphs.getValue("time")
        assertTrue(fitted.digits.first().width * 4 + fitted.colon!!.width <= 220)
        // With one digit less, the time gets shorter on both sides, and the seconds follow it.
        fun at(hour: Int) = PreviewRenderer.text(seconds, assets, hour, layout = layout)!!.x
        assertTrue(at(9) < at(10))
        val dir = File(out, "date")
        WatchfaceProjectGenerator(spec).writeProject(layout, assets, 7_000_000, dir)
        val script = dir.walk().first { it.name == "index.js" && it.parentFile.name == "watchface" }.readText()
        assertTrue("narrow_seconds]" in script && "dateWrite" in script && "getUTCFullYear" in script)
        assertTrue(script.lines().none { it.trim().startsWith("[") || it.trim().startsWith("(") })
    }

    @Test fun givesTheWholeFaceOneFont() {
        val texts = listOf(TextElement("time", null, Box(0, 0, 90, 30), -1, typeface = "A@400"), TextElement("steps", ComplicationKind.STEPS, Box(0, 0, 90, 30), -1, typeface = "B@700", caption = "STEPS", captionStyle = CaptionStyle(typeface = "C@400")))
        val layout = WatchfaceLayout("Font", texts = texts)
        assertEquals(null, layout.commonFont)
        assertEquals("D@400" to FontStyle.SANS, layout.inFont("D@400", null).commonFont)
        assertEquals(null to FontStyle.MONO, layout.inFont(null, FontStyle.MONO).commonFont)
    }

    @Test fun marksDoNotGlowIntoTheFilledArea() {
        val image = RgbaImage(466, 466, IntArray(466 * 466) { argbOf(255, 14, 14, 14) })
        // A white mark with a soft edge, right beside the text.
        for (y in 224..240) for (x in 398..430) {
            val soft = y in 224..225 || y in 239..240 || x in 398..399
            image[x, y] = if (soft) argbOf(255, 44, 44, 44) else -1
        }
        val clean = Inpainter.fillSmooth(image, Mask(466, 466).apply { addBox(Box(100, 160, 296, 150), 0) }, Leftovers.beside(image, Mask(466, 466).apply { addBox(Box(100, 160, 296, 150), 0) }))
        assertTrue((100 until 396).all { x -> (160 until 310).all { y -> clean[x, y].r <= 18 } })
    }

    @Test fun keepsALabelBehindItsValue() {
        val battery = TextElement("battery", ComplicationKind.BATTERY, Box(200, 300, 60, 24), -1)
        val named = battery.captioned("Battery")
        assertEquals("BATTERY", named.caption)
        assertTrue(named.box.w > 150 && named.box.centerX - battery.box.centerX in -1..1)
        assertTrue(named.captioned("").box.w - battery.box.w in -2..2)
        val walked = TextElement("miles", ComplicationKind.MILES, Box(200, 200, 60, 24), -1).captioned("MI")
        val layout = WatchfaceLayout("Label", texts = listOf(named, walked))
        val assets = FaceBuilder(spec, awt).build(dial(10, 9, 36), layout, true, -1)
        val short = PreviewRenderer.text(named, assets, value = "8%")!!
        val long = PreviewRenderer.text(named, assets, value = "100%")!!
        val digit = assets.glyphs.getValue("battery").digits.first().width
        assertEquals(2 * digit, long.frames[0].width - short.frames[0].width)
        for (shown in listOf(short, long)) assertTrue(shown.x + shown.frames[0].width / 2 - named.box.centerX in -1..1, "it stays centered")
        // "4.1 MI" has its point, and the words once.
        val glyphs = assets.glyphs.getValue("miles")
        assertEquals(2 * glyphs.digits.first().width + glyphs.colon!!.width + glyphs.unit!!.width, PreviewRenderer.text(walked, assets)!!.frames[0].width)
        val dir = File(out, "label")
        WatchfaceProjectGenerator(spec).writeProject(layout, assets, 7_000_000, dir)
        val script = dir.walk().first { it.name == "index.js" && it.parentFile.name == "watchface" }.readText()
        assertTrue("toFixed(1) + 'u')" in script)
        assertTrue("unit_en: 'battery_unit.png'" in script && "unit_en: 'miles_unit.png'" in script)
    }

    @Test fun showsTheTemperatureInEitherUnit() {
        for (fahrenheit in listOf(true, false)) for (caption in listOf("", "TEMP")) {
            val text = TextElement("temperature", ComplicationKind.TEMPERATURE, Box(180, 200, 60, 30), -1, fahrenheit = fahrenheit).captioned(caption)
            val layout = WatchfaceLayout("Air", texts = listOf(text))
            val assets = FaceBuilder(spec, awt).build(dial(10, 9, 36), layout, true, -1)
            assertEquals(if (fahrenheit) "70°" else "21°", text.sample)
            val dir = File(out, "air-$fahrenheit-${caption.length}")
            WatchfaceProjectGenerator(spec).writeProject(layout, assets, 7_000_000, dir)
            val script = dir.walk().first { it.name == "index.js" && it.parentFile.name == "watchface" }.readText()
            assertEquals(1, Regex("type: hmUI.data_type.WEATHER_CURRENT").findAll(script).count())
            assertTrue(script.lines().none { it.trim().startsWith("[") || it.trim().startsWith("(") })
        }
    }

    /** Every kind of part takes its turn, so the script must be able to show and hide each of them. */
    @Test fun cyclesThroughAnything() {
        val kinds = listOf<ComplicationKind?>(null) + ComplicationKind.entries
        for (zero in listOf(false, true)) for (flip in listOf(false, true)) {
            val texts = kinds.map { kind -> TextElement(kind?.name?.lowercase() ?: "time", kind, Box(170, 300, 120, 30), -1, leadingZero = zero).let { if (kind == ComplicationKind.TEXT) it.copy(id = "text_1").worded("Happy days") else it } } +
                TextElement("text_2", ComplicationKind.TEXT, Box(200, 60, 60, 24), -1, align = Align.LEFT).worded("Hi, Jo's \n1") +
                TextElement("steps_2", ComplicationKind.CALORIES, Box(200, 20, 60, 24), -1, curve = TextCurve(233, 233, false))
            val picture = Clip(listOf(RgbaImage(40, 20, IntArray(800) { argbOf(255, 200, 30, if (it % 40 < 20) 30 else 200) })), 0, false)
            val full = Clip(listOf(RgbaImage(466, 466)), 0, false)
            val images = listOf(ImageLayer("image1", Box(60, 60, 40, 20), picture), ImageLayer("image2", Box(0, 0, 466, 466), full))
            val order = (texts.map { it.id } + images.map { it.id })
            val start = WatchfaceLayout("All", texts = texts, images = images, flipByTime = flip, targets = listOf(TouchTarget("target_1", Box(200, 100, 90, 90), null)))
            val apart = order.fold(start) { all, id -> all.cycled("target_1", id) }
            assertEquals(order, apart.steps(apart.targets[0]).map { it.id })
            assertEquals("Hi, Jo's 1", apart.step("text_2")!!.label)
            val layout = apart.inOnePlace(apart.targets[0])
            assertEquals(texts.last().box to images[1].box, layout.texts.last().box to layout.images[1].box, "what fits in one place only stays there")
            assertEquals(layout.texts[0].box.centerX to layout.texts[0].box.centerY, layout.images[0].box.centerX to layout.images[0].box.centerY)
            val moved = layout.replacing(layout.images[0].let { it.copy(box = it.box.copy(x = it.box.x + 9)) })
            assertEquals(layout.texts[0].box.centerX + 9, moved.texts[0].box.centerX)
            assertEquals(layout.images[1].box, moved.images[1].box)
            var shown = emptyMap<String, String>()
            for (id in order) {
                assertEquals(listOf(id), layout.showing(shown).let { l -> l.texts.map { it.id } + l.images.map { it.id } })
                shown = layout.next(layout.targets[0], shown)
            }
            val assets = FaceBuilder(spec, awt).build(dial(10, 9, 36), layout, true, -1)
            for (text in texts) assertTrue(PreviewRenderer.text(text, assets)!!.frames[0].argb.any { it.a > 200 }, text.id)
            val dir = File(out, "all-$zero-$flip")
            WatchfaceProjectGenerator(spec).writeProject(layout, assets, 7_000_000, dir)
            val script = dir.walk().first { it.name == "index.js" && it.parentFile.name == "watchface" }.readText()
            assertTrue(script.lines().none { it.trim().startsWith("[") || it.trim().startsWith("(") })
            val names = Regex("^  const (\\w+) =", RegexOption.MULTILINE).findAll(script).map { it.groupValues[1] }.toList()
            assertEquals(names.distinct(), names)
        }
    }

    @Test fun leavesThePictureWhereTextsComeTogether() {
        // Stripes, which a smooth fill would blur.
        val picture = RgbaImage(466, 466, IntArray(466 * 466) { if (it % 466 / 6 % 2 == 0) argbOf(255, 40, 90, 160) else argbOf(255, 220, 220, 210) })
        val before = picture.circularMasked()
        val steps = Box(210, 330, 40, 20)
        val clock = Box(120, 120, 220, 70)
        val texts = listOf(
            TextElement("steps", ComplicationKind.STEPS, steps, -1, found = steps), TextElement("time", null, clock, -1, found = clock),
            TextElement("date", ComplicationKind.DATE, Box(140, 330, 200, 20), -1), TextElement("text_1", ComplicationKind.TEXT, Box(150, 250, 90, 20), -1).worded("Hello"),
        )
        val start = WatchfaceLayout("Wipe", texts = texts, targets = listOf(TouchTarget("target_1", Box(200, 300, 90, 90), null)))
        val cycled = listOf("steps", "time", "date").fold(start) { all, id -> all.cycled("target_1", id) }.let { it.inOnePlace(it.targets[0]) }
        // The clock comes first, but still in the place of the steps.
        val other = cycled.copy(targets = cycled.targets.map { it.copy(cycle = listOf("time", "date", "steps")) })
        for (layout in listOf(cycled, other)) {
            val clean = FaceBuilder(spec, awt).build(picture, layout, true, -1).background
            val changed = clean.argb.indices.filter { colorDistance(clean.argb[it], before.argb[it]) > 12 }.map { it % 466 to it / 466 }
            fun Box.near(x: Int, y: Int) = x in this.x - 10..this.x + w + 10 && y in this.y - 10..this.y + h + 10
            assertTrue(changed.any { (x, y) -> clock.near(x, y) } && changed.any { (x, y) -> steps.near(x, y) })
            assertTrue(changed.all { (x, y) -> clock.near(x, y) || steps.near(x, y) })
        }
    }

    @Test fun cyclesThroughValues() {
        val kinds = listOf(ComplicationKind.BATTERY, ComplicationKind.STEPS, ComplicationKind.TEMPERATURE)
        val texts = kinds.mapIndexed { i, kind -> TextElement(kind.name.lowercase(), kind, Box(100 + i * 90, 300, 80, 30), -1).captioned(if (i == 1) "STEPS" else "").captioned(CaptionStyle(before = true)) }
        val bar = Meter("meter0", ComplicationKind.BATTERY, MeterShape.Bar(Box(100, 340, 80, 8), false), -1, -0x1000000, 0.5)
        val icon = ImageLayer("image1", Box(60, 60, 20, 20), Clip(listOf(RgbaImage(20, 20, IntArray(400) { argbOf(255, 200, 30, 30) })), 0, false), showsWith = "steps")
        val start = WatchfaceLayout(
            "Cycle", texts = texts, meters = listOf(bar), images = listOf(icon), hands = AnalogHands(233, 233, HandPose(300.0, 100, 6), HandPose(60.0, 150, 4), null),
            targets = listOf(
                TouchTarget("target_1", Box(200, 100, 90, 90), null), TouchTarget("target_2", Box(10, 200, 50, 50), WatchApp.BATTERY),
                TouchTarget("target_3", Box(190, 290, 80, 50), WatchApp.WORKOUT), TouchTarget("target_4", Box(400, 200, 50, 50), WatchApp.ALARM),
            ),
        )
        assertEquals(start, start.showing())
        val layout = texts.fold(start) { all, text -> all.cycled("target_1", text.id) }
        assertEquals(listOf(null, "battery", "steps", null), layout.targets.map { it.showsWith })
        fun ids(shown: Map<String, String>) = layout.showing(shown).let { l -> (l.texts.map { it.id } + l.meters.map { it.id } + l.images.map { it.id } + l.targets.map { it.id }) }
        val first = ids(emptyMap())
        assertEquals(listOf("battery", "meter0", "target_1", "target_2", "target_4"), first)
        var shown = layout.next(layout.targets[0], emptyMap())
        assertEquals(listOf("steps", "image1", "target_1", "target_3", "target_4"), ids(shown))
        shown = layout.next(layout.targets[0], shown)
        assertEquals(listOf("temperature", "target_1", "target_4"), ids(shown))
        assertEquals(first, ids(layout.next(layout.targets[0], shown)))
        assertTrue(layout.isComposed && layout.showing().isComposed && layout.showing(shown).isComposed)
        val together = layout.inOnePlace(layout.targets[0])
        assertEquals(1, together.texts.map { it.box.centerX }.distinct().size)
        assertEquals(together.texts[1].box.x - layout.texts[1].box.x, together.targets[2].box.x - 190)
        // Values that share a place move together, with what opens their apps.
        val steps = together.texts[1]
        val dragged = together.replacing(steps.copy(box = steps.box.copy(x = steps.box.x + 15, y = steps.box.y - 7)))
        assertEquals(1, dragged.texts.map { it.box.centerX to it.box.centerY }.distinct().size)
        for (i in 1..2) assertEquals(15 to -7, dragged.targets[i].box.x - together.targets[i].box.x to dragged.targets[i].box.y - together.targets[i].box.y)
        assertEquals(together.targets[0], dragged.targets[0])
        assertEquals(3, together.apart(together.targets[0]).texts.map { it.box.centerY }.distinct().size)
        val found = together.copy(texts = together.texts.map { it.copy(found = layout.texts.first { t -> t.id == it.id }.box) })
        assertEquals(layout.texts.map { it.box.centerX to it.box.centerY }, found.apart(found.targets[0]).texts.map { it.box.centerX to it.box.centerY })
        val less = found.withoutStep("target_1", "steps")
        assertEquals(listOf("battery", "temperature"), less.targets[0].cycle)
        assertEquals(layout.texts[1].box.centerX, less.texts[1].box.centerX)
        assertEquals(layout.targets[2].box, less.targets[2].box)
        // The area lies on the values, or beside what opens an app there.
        val value = Box(200, 300, 60, 30)
        assertEquals(Box(185, 270, 90, 90), start.copy(targets = emptyList()).roomFor(value, 90, 466))
        val busy = start.copy(targets = listOf(TouchTarget("target_9", Box(185, 285, 90, 60), WatchApp.BATTERY)))
        assertTrue(busy.roomFor(value, 90, 466).let { it.y >= 345 || it.y + it.h <= 285 })
        for (flip in listOf(false, true)) {
            val face = together.copy(flipByTime = flip)
            val assets = FaceBuilder(spec, awt).build(dial(10, 9, 36), face, true, -1)
            assertTrue(PreviewRenderer.render(face, assets, spec).argb.contentEquals(PreviewRenderer.render(face.showing().copy(targets = emptyList()), assets, spec).argb))
            val barred = dial(10, 9, 36).also { for (y in 340 until 348) for (x in 100 until 180) it[x, y] = argbOf(255, 250, 20, if (x < 140) 20 else 250) }
            fun left(layout: WatchfaceLayout) = FaceBuilder(spec, awt).build(barred, layout, true, -1).background.let { b -> (100 until 180).count { b[it, 344].r > 200 && b[it, 344].g < 90 } }
            assertTrue(left(start.copy(meters = listOf(bar.copy(lit = argbOf(255, 250, 20, 20), unlit = argbOf(255, 250, 20, 250))))) > 60, "an ordinary bar stays when empty")
            assertEquals(0, left(face.copy(meters = listOf(bar.copy(lit = argbOf(255, 250, 20, 20), unlit = argbOf(255, 250, 20, 250))))), "nothing of a cycled bar stays behind")
            val dir = File(out, "cycle-$flip")
            WatchfaceProjectGenerator(spec).writeProject(face, assets, 7_000_000, dir)
            val script = dir.walk().first { it.name == "index.js" && it.parentFile.name == "watchface" }.readText()
            assertTrue(script.lines().none { it.trim().startsWith("[") || it.trim().startsWith("(") })
        }
    }

    @Test fun opensAppsFromTouchTargets() {
        val targets = WatchApp.entries.mapIndexed { i, app -> TouchTarget("target_$i", Box(i * 10, 60 + i, 90, 50 + i), app) }
        val text = TextElement("steps", ComplicationKind.STEPS, Box(180, 200, 90, 30), -1)
        val plain = WatchfaceLayout("Touch", texts = listOf(text))
        val layout = plain.copy(targets = targets)
        val assets = FaceBuilder(spec, awt).build(dial(10, 9, 36), layout, true, -1)
        assertTrue(PreviewRenderer.render(plain, assets, spec).argb.contentEquals(PreviewRenderer.render(layout, assets, spec).argb), "nothing to see")
        val dir = File(out, "touch")
        WatchfaceProjectGenerator(spec).writeProject(layout, assets, 7_000_000, dir)
        val script = dir.walk().first { it.name == "index.js" && it.parentFile.name == "watchface" }.readText()
        for (app in WatchApp.entries) assertTrue((app.dataType == null) != (app.screen == null) && (app.screen?.let { "url: '$it'" } ?: "type: hmUI.data_type.${app.dataType}") in script, app.label)
        assertTrue(script.lastIndexOf("widget.TEXT_IMG") < script.indexOf("widget.IMG_CLICK"), "above the values")
        for ((target, picture) in targets.map { it to WatchfaceProjectGenerator(spec).imageFiles(layout, assets)["${it.id}.png"] }) {
            assertEquals(target.app?.screen != null, picture != null)
            if (picture != null) assertTrue(picture.width == target.box.w && picture.height == target.box.h && picture.argb.all { it == 0 })
        }
        assertEquals(1, Regex("data:user.hd.step").findAll(dir.walk().first { it.name == "app.json" }.readText()).count())
    }

    @Test fun keepsALabelBeforeItsValue() {
        val red = argbOf(255, 230, 30, 30)
        val style = CaptionStyle(before = true, size = 0.5f, color = red)
        val kinds = ComplicationKind.entries.filter { TextElement("x", it, Box(0, 0, 9, 9), -1).takesCaption }
        for (align in Align.entries) {
            val texts = kinds.mapIndexed { i, kind -> TextElement("text$i", kind, Box(180, 20 + i * 36, 60, 24), -1, align = align).captioned("LABEL").captioned(style) }
            val layout = WatchfaceLayout("Front", texts = texts)
            val assets = FaceBuilder(spec, awt).build(dial(10, 9, 36), layout, true, -1)
            for (text in texts) {
                val set = assets.glyphs.getValue(text.id)
                val front = set.front!!
                assertEquals(set.digits.first().height, front.height)
                val inked = (0 until front.height).filter { y -> (0 until front.width).any { x -> front[x, y].a > 100 } }
                assertTrue(inked.first() >= front.height / 2 - 1 && inked.last() >= front.height - 3, "half as high, on the line of the digits")
                assertTrue(front.argb.filter { it.a > 200 }.all { colorDistance(it, red) < 10 })
                val shown = PreviewRenderer.text(text, assets)!!
                assertTrue(text.startOf(shown.frames[0].width) == shown.x)
            }
            val dir = File(out, "front-$align")
            WatchfaceProjectGenerator(spec).writeProject(layout, assets, 7_000_000, dir)
            val script = dir.walk().first { it.name == "index.js" && it.parentFile.name == "watchface" }.readText()
            assertEquals(if (align == Align.LEFT) 0 else 6, Regex("Place = ").findAll(script).count())
            assertTrue(script.lines().none { "+ 'u'" in it && "Converted" !in it } && script.lines().none { it.trim().startsWith("[") || it.trim().startsWith("(") })
        }
    }

    @Test fun findsALabelBehindAValue() {
        val value = Box(127, 390, 62, 24)
        fun line(word: String, at: Box) = listOf(TextHit("86% $word", Box(127, 388, 200, 28), listOf(TextHit("86%", value), TextHit(word, at))))
        val beside = Box(200, 389, 130, 25)
        assertEquals("BATTERY" to beside, TextClassifier.captionBehind(ComplicationKind.BATTERY, value, line("BATTERY", beside)))
        assertEquals(null, TextClassifier.captionBehind(ComplicationKind.BATTERY, value, line("STEPS", beside)))
        assertEquals(null, TextClassifier.captionBehind(ComplicationKind.BATTERY, value, line("BATTERY", Box(195, 400, 50, 10))), "small print stays in the picture")
        assertEquals(null, TextClassifier.captionBehind(ComplicationKind.BATTERY, value, line("BATTERY", Box(127, 420, 130, 25))), "a line below is no part of it")
    }

    @Test fun wipesOutTextThatWasMoved() = listOf(Font.SANS_SERIF, Font.SERIF, Font.MONOSPACED).forEach { family ->
        val font = Font(family, Font.BOLD, 26)
        val lines = java.awt.font.FontRenderContext(null, true, false)
        /** Where the letters are, which differs from one computer's fonts to another's. */
        fun boxOf(text: String, x: Int, y: Int) = font.createGlyphVector(lines, text).getPixelBounds(lines, x.toFloat(), y.toFloat()).let { Box(it.x, it.y, it.width, it.height) }
        val day = TextElement("day", ComplicationKind.DAY, boxOf("18", 170, 115), -1)
        val month = TextElement("month", ComplicationKind.MONTH, boxOf("DEC", 262, 115), -1)
        val number = boxOf("20", 330, 315)
        val sign = Box(number.x + number.w + 3, number.y, 6, 6)
        fun face(text: Boolean): RgbaImage {
            val image = BufferedImage(466, 466, BufferedImage.TYPE_INT_ARGB)
            val g = image.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = Color(0xF2, 0xF4, 0xF8); g.fillRect(0, 0, 466, 466)
            g.color = Color.BLACK; g.font = font
            if (text) { g.drawString("18", 170, 115); g.drawString("DEC", 262, 115); g.drawString("20", 330, 315); g.drawOval(sign.x, sign.y, sign.w - 1, sign.h - 1) }
            return RgbaImage(466, 466, image.getRGB(0, 0, 466, 466, null, 0, 466)).circularMasked()
        }
        val empty = face(false)
        fun left(day: TextElement, degrees: Box): Int {
            val texts = listOf(day, month, TextElement("temp", ComplicationKind.TEMPERATURE, degrees, -1))
            val clean = FaceBuilder(spec, awt).build(face(true), WatchfaceLayout("Moved", texts = texts), true, -1).background
            return clean.argb.indices.count { colorDistance(clean.argb[it], empty.argb[it]) > 12 }
        }
        val whole = number.copy(w = sign.x + sign.w - number.x)
        assertEquals(0, left(day, whole), family)
        // Moved away, and a box that covers only a part of the number and none of its sign.
        assertEquals(0, left(day.copy(box = day.box.copy(x = 110, y = 180), found = day.box), whole), family)
        assertEquals(0, left(day.copy(box = day.box.copy(x = day.box.x - 6, w = day.box.w * 4 / 5)), number), family)
    }

    @Test fun keepsOuterWordsOfADateAwayFromTheDay() {
        fun text(kind: ComplicationKind, x: Int, w: Int) = TextElement(kind.name, kind, Box(x, 95, w, 20), -1)
        val date = listOf(text(ComplicationKind.WEEKDAY, 165, 41), text(ComplicationKind.DAY, 214, 27), text(ComplicationKind.MONTH, 251, 52))
        assertEquals(listOf(Align.RIGHT, Align.CENTER, Align.LEFT), alignedDate(date).map { it.align })
        assertEquals(listOf(Align.CENTER), alignedDate(date.take(1)).map { it.align })
    }

    @Test fun readsFontNames() {
        fun read(path: String) = FontFile.read(java.io.File("../$path").takeIf { it.exists() }?.readBytes() ?: java.io.File(path).readBytes(), "file")
        assertEquals(FontFile("Press Start 2P", false), read("app/src/main/assets/watchfonts/Press Start 2P@400.ttf"))
        assertEquals(FontFile("Quantico Bold", false), read("app/src/main/assets/watchfonts/Quantico@700.ttf"))
        assertEquals(FontFile("Lora", true), read("app/src/main/assets/appfonts/Lora.ttf"))
        val whole = java.io.File("app/src/main/assets/appfonts/Lora.ttf").let { if (it.exists()) it else java.io.File("../$it") }.readBytes()
        assertEquals(null, FontFile.read("not a font at all".toByteArray(), "file"))
        assertEquals(null, FontFile.read(ByteArray(0), "file"))
        assertEquals(null, FontFile.read(whole.copyOf(60), "file"))
    }

    private fun drawn(paint: java.awt.Graphics2D.() -> Unit): RgbaImage {
        val image = BufferedImage(466, 466, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply { setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); color = Color.BLACK; fillRect(0, 0, 466, 466) }.paint()
        return RgbaImage(466, 466, image.getRGB(0, 0, 466, 466, null, 0, 466))
    }

    @Test fun findsHoursAndMinutesThatStandApart() {
        fun kinds(vararg hits: TextHit) = TextClassifier.classify(hits.toList(), spec).associate { it.kind to it.text }
        val above = kinds(TextHit("09", Box(176, 130, 118, 95)), TextHit("57", Box(176, 246, 118, 95)), TextHit("PM", Box(329, 199, 36, 20)), TextHit("39", Box(332, 254, 30, 20)), TextHit("169", Box(90, 222, 49, 24)), TextHit("BPM", Box(99, 206, 27, 10)))
        assertEquals(mapOf<ComplicationKind?, String>(ComplicationKind.HOUR to "09", ComplicationKind.MINUTE to "57", ComplicationKind.AM_PM to "PM", ComplicationKind.SECONDS to "39", ComplicationKind.HEART_RATE to "169"), above.filterKeys { it != null })
        val beside = kinds(TextHit("09", Box(37, 107, 186, 156)), TextHit("57", Box(239, 107, 117, 93)), TextHit("09", Box(378, 150, 46, 41)), TextHit("DEC", Box(186, 55, 69, 27)), TextHit("27", Box(265, 42, 50, 40)))
        assertEquals(listOf("09", "57", "09", "DEC", "27"), listOf(ComplicationKind.HOUR, ComplicationKind.MINUTE, ComplicationKind.SECONDS, ComplicationKind.MONTH, ComplicationKind.DAY).map { beside[it] })
        // A time on one line needs no halves, and neither do the numerals of a dial.
        assertTrue(kinds(TextHit("10:26", Box(100, 180, 260, 90)), TextHit("12", Box(200, 60, 70, 55))).keys.none { it?.isTime == true })
        assertTrue(kinds(TextHit("12", Box(197, 30, 75, 55)), TextHit("6", Box(209, 392, 50, 55)), TextHit("9", Box(30, 211, 50, 55))).keys.none { it?.isTime == true })
    }

    @Test fun findsTheHighOfTheDayAndLabelledSeconds() {
        val hits = listOf(TextHit("09:55", Box(90, 175, 285, 60)), TextHit("84\u00b0F", Box(104, 89, 96, 25)), TextHit("86\u00b0F", Box(274, 89, 96, 25)), TextHit("TODAY'S", Box(284, 53, 68, 12)), TextHit("HIGH", Box(298, 66, 40, 13)),
            TextHit("27 DEC", Box(158, 132, 130, 20), listOf(TextHit("27", Box(158, 132, 45, 20)), TextHit("DEC", Box(219, 132, 68, 20)))), TextHit("SEC. 29", Box(330, 132, 98, 20), listOf(TextHit("SEC.", Box(330, 138, 37, 12)), TextHit("29", Box(382, 132, 45, 20)))))
        val found = TextClassifier.classify(hits, spec).associateBy { it.kind }
        assertEquals(Box(274, 89, 96, 25), found[ComplicationKind.HIGH]?.box)
        assertEquals(Box(104, 89, 96, 25), found[ComplicationKind.TEMPERATURE]?.box)
        assertEquals("27", found[ComplicationKind.DAY]?.text); assertEquals("29", found[ComplicationKind.SECONDS]?.text)
    }

    @Test fun survivesTextWithoutAnySize() {
        val shot = dial(10, 9, 35)
        for (box in listOf(Box(100, 100, 0, 20), Box(100, 100, 20, 0), Box(465, 100, 0, 0))) {
            ColorPicker.textColor(shot, box); ColorPicker.shades(shot, box); TextBoxSnapper.snap(shot, box); TextBoxSnapper.snapLine(shot, box); IconFinder.beside(shot, box)
            TextClassifier.classify(listOf(TextHit("SEC.", Box(90, 100, 40, 12), listOf(TextHit("SEC", Box(90, 100, 36, 12)), TextHit(".", box)))), spec)
        }
        assertTrue(CurvedText.sheets(RgbaImage(466, 466).also { it.argb.fill(RgbaImage.BLACK) }, 233, 233).isEmpty())
    }

    @Test fun findsThePlaceOfCurvedTextAgain() {
        for (degrees in listOf(-60, 45, 140, 215)) {
            val x = 233 + (170 * sin(degrees * PI / 180)).toInt(); val y = 233 - (170 * cos(degrees * PI / 180)).toInt()
            val shot = drawn { color = Color.WHITE; fillOval(x - 5, y - 5, 11, 11) }
            val places = CurvedText.sheets(shot, 233, 233).flatMap { sheet -> ClockFinder.shapes(466, 466, 0) { sheet.image.argb[it].r > 120 }.filter { it.w in 9..13 && it.h in 9..13 }.mapNotNull { sheet.place(Box(it.left, it.top, it.w, it.h))?.first } }
            assertTrue(places.isNotEmpty() && places.all { kotlin.math.abs(it.centerX - x) <= 2 && kotlin.math.abs(it.centerY - y) <= 2 }, "$degrees: $x,$y $places")
        }
        val pm = Box(434, 180, 14, 40)
        for (turned in listOf(90, 270)) {
            val shot = drawn { color = Color.WHITE; fillRect(pm.x, pm.y, pm.w, pm.h) }
            val upright = CurvedText.sideways(shot, turned)
            val at = ClockFinder.shapes(466, 466, 0) { upright.argb[it].r > 120 }.single().let { Box(it.left, it.top, it.w, it.h) }
            assertTrue(at.w == pm.h && CurvedText.fromSideways(at, turned, shot) == pm, "$turned $at")
        }
    }

    @Test fun findsABarAlongTheRim() {
        val shot = drawn {
            stroke = BasicStroke(16f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            fun arc(from: Double, sweep: Double, c: Color) { color = c; draw(java.awt.geom.Arc2D.Double(34.0, 34.0, 398.0, 398.0, 90 - from, -sweep, java.awt.geom.Arc2D.OPEN)) }
            arc(293.0, 48.0, Color(18, 80, 36)); arc(293.0, 34.0, Color(48, 209, 88))
        }
        val bar = MeterFinder.find(shot).single()
        val arc = bar.shape as MeterShape.Arc
        assertTrue(arc.radius in 197..201 && kotlin.math.abs((arc.start + 720) % 360 - 293) <= 5 && arc.sweep in 43..55, "$arc")
        assertTrue(bar.filled in 0.6..0.8, "${bar.filled}")
    }

    @Test fun wipesTextOffAPanelWithoutBlurringItsEdge() {
        val box = Box(150, 150, 120, 30)
        fun face(text: Boolean) = drawn {
            color = Color(12, 209, 253); fillRect(130, 145, 160, 40)
            color = Color.BLACK
            if (text) for (i in 0 until 5) { fillRect(box.x + 25 * i, box.y, 9, box.h); fillRect(box.x + 25 * i, box.y, 20, 8) }
        }
        val shot = face(true)
        val clean = FaceBuilder(spec, awt).build(shot, WatchfaceLayout("Panel", texts = listOf(TextElement("steps", ComplicationKind.STEPS, box, ColorPicker.textColor(shot, box), found = box))), true, -1).background
        val empty = face(false).circularMasked()
        assertEquals(0, clean.argb.indices.count { colorDistance(clean.argb[it], empty.argb[it]) > 16 })
    }

    @Test fun showsHoursAndMinutesOnTheirOwn() {
        val texts = listOf(TextElement("hour", ComplicationKind.HOUR, Box(176, 130, 118, 95), -1, leadingZero = false), TextElement("minute", ComplicationKind.MINUTE, Box(176, 246, 118, 95), -1),
            TextElement("high", ComplicationKind.HIGH, Box(200, 60, 60, 22), -1, fahrenheit = true))
        val layout = WatchfaceLayout("Halves", texts)
        val assets = FaceBuilder(spec, awt).build(dial(10, 9, 35, drawHands = false), layout, true, -1)
        val script = String(WatchfaceProjectGenerator(spec).deviceFiles(layout, assets, 7_000_002, 0).getValue("watchface/index.js"))
        val times = script.split("createWidget(").filter { it.startsWith("hmUI.widget.IMG_TIME") }
        assertTrue(times.isNotEmpty() && times.none { "hour_array" in it && "minute_array" in it }, "both stand on their own")
        listOf("show_level: NORMAL", "show_level: AOD").forEach { level -> assertTrue(times.any { "minute_array" in it && level in it } && times.any { "hour_array" in it && level in it }, level) }
        assertTrue("getForecastWeather" in script && "today.high" in script)
        assertTrue(script.lines().none { it.trim().startsWith("[") || it.trim().startsWith("(") && !it.trim().startsWith("(() =>") }, "the script has no semicolons")
    }

    @Test fun trustsShapesWhereTheReaderRanValuesTogether() {
        fun shape(text: String, box: Box) = TextHit(text, box, byShape = true)
        fun joined(read: List<TextHit>, vararg shapes: TextHit) = ShapeReader.join(read, shapes.toList()).map { it.text }.sorted()
        val hours = shape("09", Box(40, 107, 179, 157)); val minutes = shape("57", Box(249, 112, 99, 87))
        // Both as one number, and one of them cut off.
        assertEquals(listOf("09", "57"), joined(listOf(TextHit("0957", Box(30, 93, 335, 170)), TextHit("09", Box(103, 90, 164, 182))), hours, minutes))
        // An icon taken for a digit.
        assertEquals(listOf("2634"), joined(listOf(TextHit("26344", Box(243, 300, 88, 45))), shape("2634", Box(234, 306, 88, 37))))
        // A digit that the shapes missed counts.
        assertEquals(listOf("1979"), joined(listOf(TextHit("1979", Box(100, 100, 60, 20))), shape("979", Box(112, 100, 48, 20))))
        assertEquals(listOf("49%"), joined(listOf(TextHit("49%", Box(100, 100, 60, 20))), shape("49", Box(100, 100, 40, 20))))
        assertEquals(listOf("9%", "84\u00b0F", "84\u00b0F", "100F", "86\u00b0F", "100%", "TODAY", "1000"), listOf("9o/o", "84oF", "846F", "100F", "86 oF", "1000/0", "TODAY", "1000").map(TextHit::signs))
    }

    @Test fun showsCurvedNumbersOneByOne() {
        val fonts = FontMatcher(File(root, "app/src/main/assets/fonts.bin").inputStream())
        val face = drawn {
            color = Color.WHITE; font = Font.createFont(Font.TRUETYPE_FONT, File(root, "app/src/main/assets/watchfonts/Quantico@700.ttf")).deriveFont(22f)
            rotate(-0.8, 233.0, 233.0); drawString("3,457", 205, 70)
        }
        val sheets = CurvedText.sheets(face, 233, 233)
        val shapes = sheets.map { ShapeReader(fonts).read(it.image) }
        val close = assertNotNull(CurvedText.closeUps(sheets, shapes))
        assertTrue(close.image.width > 100 && close.image.height > 30)
        // Whatever is read on the picture goes back to where it stands on its sheet.
        val digits = ClockFinder.shapes(close.image.width, close.image.height, 0) { close.image.argb[it].r > 120 }.filter { it.h > 8 }.sortedBy { it.top }.take(4)
        val seen = TextHit("3,457", Box(digits.minOf { it.left }, digits.minOf { it.top }, digits.maxOf { it.right } - digits.minOf { it.left } + 1, digits.maxOf { it.bottom } - digits.minOf { it.top } + 1))
        val back = sheets.indices.flatMap { close.on(it, listOf(seen)) }.single()
        val part = shapes.flatten().first { it.text.length > 1 }.box
        assertTrue(part.x >= back.box.x && part.x + part.w <= back.box.x + back.box.w && part.y >= back.box.y && part.y + part.h <= back.box.y + back.box.h, "$part ${back.box}")
        val steps = CurvedText.find(face, sheets.mapIndexed { i, sheet -> sheet to CurvedText.joined(sheet, close.on(i, listOf(seen)), shapes[i]) }, TextElement("", null, Box(0, 0, 1, 1), 0)).single()
        assertEquals(ComplicationKind.STEPS, steps.kind); assertTrue(steps.curve!!.turn(steps.box) in -52.0..-40.0, "${steps.curve?.turn(steps.box)}")
    }

    @Test fun readsWhatAHandLiesOver() {
        val fonts = FontMatcher(File(root, "app/src/main/assets/fonts.bin").inputStream())
        val font = Font.createFont(Font.TRUETYPE_FONT, File(root, "app/src/main/assets/watchfonts/Quantico@700.ttf"))
        val face = drawn {
            fun middle(text: String, size: Float, y: Int) { this.font = font.deriveFont(size); drawString(text, 233 - fontMetrics.stringWidth(text) / 2, y) }
            color = Color(28, 28, 30); fillOval(65, 175, 116, 116); fillOval(285, 175, 116, 116)
            color = Color.WHITE; middle("10:09:30", 40f, 130); middle("19", 48f, 385)
            color = Color(230, 50, 50); middle("TUE", 26f, 335)
            fun hand(degrees: Double, from: Int, to: Int, width: Float) {
                val x = sin(Math.toRadians(degrees)); val y = -cos(Math.toRadians(degrees))
                stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                draw(java.awt.geom.Line2D.Double(233 + from * x, 233 + from * y, 233 + to * x, 233 + to * y))
            }
            color = Color.WHITE; hand(304.5, 0, 120, 14f); hand(57.0, 0, 195, 14f)
            color = Color(230, 50, 50); hand(180.0, -38, 220, 3f)
        }
        val clock = assertNotNull(ClockFinder.find(face))
        assertNotNull(clock.seconds); assertTrue(clock.box.x + clock.box.w < clock.seconds!!.x, "$clock")
        val first = TextClassifier.classify(listOf(TextHit("10:09:30", Box(clock.box.x, clock.box.y, clock.seconds!!.x + clock.seconds!!.w - clock.box.x, clock.box.h))), spec, clock)
        assertEquals(setOf(null, ComplicationKind.SECONDS), first.map { it.kind }.toSet())
        val hands = assertNotNull(HandDetector.detect(face, 233, 233, first.map { it.box }))
        val second = assertNotNull(hands.second)
        assertTrue(second.halfWidth <= 2 && second.tail in 35..42, "$second")
        val clear = assertNotNull(Inpainter.withoutHands(face, hands))
        val under = TextClassifier.classify(ShapeReader.join(emptyList(), ShapeReader(fonts).read(clear)) { null }, spec, ClockFinder.find(clear))
        val all = TextClassifier.merged(first, under, hands, spec, { it.kind }, { it.box }, { it.confidence })
        assertEquals(setOf(null, ComplicationKind.SECONDS, ComplicationKind.WEEKDAY, ComplicationKind.DAY), all.map { it.kind }.toSet())
    }

    @Test fun leavesNoTraceOfHands() {
        fun chrono(hands: Boolean) = drawn {
            fun line(degrees: Double, from: Int, to: Int, width: Float) {
                val x = sin(Math.toRadians(degrees)); val y = -cos(Math.toRadians(degrees))
                stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                draw(java.awt.geom.Line2D.Double(233 + from * x, 233 + from * y, 233 + to * x, 233 + to * y))
            }
            color = Color(28, 28, 30); fillOval(65, 175, 116, 116); fillOval(285, 175, 116, 116); fillOval(175, 285, 116, 116)
            color = Color.WHITE; for (h in 0 until 12) line(h * 30.0, 208, 222, 4f)
            if (hands) {
                line(304.5, 0, 34, 6f); line(57.0, 0, 34, 6f); line(304.5, 34, 120, 14f); line(57.0, 34, 195, 14f)
                color = Color(230, 50, 50); line(180.0, -38, 214, 3f); fillOval(228, 228, 10, 10)
            }
        }.circularMasked()
        val face = chrono(true)
        val hands = assertNotNull(HandDetector.detect(face, 233, 233))
        val assets = FaceBuilder(spec, awt).build(face, WatchfaceLayout("Chrono", emptyList(), hands), true, -1)
        val empty = chrono(false)
        val left = (0 until 466 * 466).count { colorDistance(assets.background.argb[it], empty.argb[it]) > 16 && hypot(it % 466 - 233.0, it / 466 - 233.0) > 14 }
        assertTrue(left < 60, "$left pixels differ from the empty dial")
        // Nothing of the red hand is left on the white ones, and it keeps its tail.
        for (sprite in listOf(assets.hands!!.hour!!, assets.hands!!.minute!!)) assertEquals(0, sprite.image.argb.count { it.a > 60 && it.r > it.g + 60 })
        val second = assets.hands!!.second!!
        assertTrue(second.image[second.pivotX, second.pivotY + 30].a > 200)
    }

    @Test fun opensTheAppOfAnIconOnItsOwn() {
        val heart = drawn {
            color = Color(30, 30, 32); fillOval(280, 175, 116, 116)
            color = Color(230, 50, 50); fillOval(305, 205, 36, 36); fillOval(335, 205, 36, 36)
            fillPolygon(intArrayOf(308, 368, 338), intArrayOf(232, 232, 268), 3)
        }
        val target = IconFinder.buttons(heart, emptyList()).single()
        assertEquals(WatchApp.HEART_RATE, target.app); assertTrue(target.holds(338, 235))
        assertEquals(emptyList(), IconFinder.buttons(heart, listOf(Box(300, 200, 80, 70))))
    }

    @Test fun seesAPercentSign() {
        for (size in listOf(18f, 24f)) for ((sign, isPercent) in listOf("%" to true, "S" to false, "8" to false, "B" to false, "" to false)) {
            val font = Font.createFont(Font.TRUETYPE_FONT, File(root, "app/src/main/assets/watchfonts/Quantico@700.ttf")).deriveFont(size)
            val number = font.createGlyphVector(java.awt.font.FontRenderContext(null, true, false), "85").getPixelBounds(null, 100f, 100f).let { Box(it.x, it.y, it.width, it.height) }
            val shot = drawn { color = Color(70, 160, 190); this.font = font; drawString("85$sign", 100, 100) }
            assertEquals(isPercent, CurvedText.percentBehind(shot, number) != null, "85$sign at $size")
        }
    }
}

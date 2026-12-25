package dev.faceforge.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Runs the whole pipeline on a synthetic face whose true geometry is known. */
class PipelineTest {
    private val spec = DeviceSpec.GTR_4
    private val out = File(System.getProperty("faceforge.out") ?: "build/sample-face")

    private val awt = GlyphRenderer { text, height, color, style, cell ->
        val font = Font(if (style == FontStyle.MONO) Font.MONOSPACED else Font.SANS_SERIF, Font.BOLD, (height * 1.3).toInt())
        val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics().apply { this.font = font }
        val w = cell ?: probe.fontMetrics.stringWidth(text).coerceAtLeast(1)
        val image = BufferedImage(w, height, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            this.font = font
            this.color = Color(color)
            drawString(text, (w - fontMetrics.stringWidth(text)) / 2, height * 97 / 100)
        }
        RgbaImage(w, height, image.getRGB(0, 0, w, height, null, 0, w))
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

    @Test fun tgaMatchesOfficialHeader() {
        // Header captured from Zepp's own packager for a 20 x 10 image with alpha.
        val bytes = TgaEncoder.encode(RgbaImage(20, 10), premultiplied = false)
        assertEquals("2e010100000001200000000020000a000820534f4d48140000000100", bytes.take(28).joinToString("") { "%02x".format(it) })
        assertEquals(1408, bytes.size)
        assertEquals(447424, TgaEncoder.encode(RgbaImage(466, 466).circularMasked(), premultiplied = true).size)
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
        File(out, "face.zab").writeBytes(packages.zab)
        File(out, "device.zip").writeBytes(packages.deviceZip)
        File(out, "input.png").writeBytes(shot.toPng())
        File(out, "cleaned.png").writeBytes(assets.background.toPng())
        File(out, "preview.png").writeBytes(PreviewRenderer.render(layout, assets, spec).toPng())
        File(out, "preview_4_40.png").writeBytes(PreviewRenderer.render(layout, assets, spec, 4, 40, 5).toPng())
    }
}

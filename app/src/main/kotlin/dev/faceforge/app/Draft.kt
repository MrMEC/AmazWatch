package dev.faceforge.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.faceforge.core.AnalogHands
import dev.faceforge.core.Backdrop
import dev.faceforge.core.Align
import dev.faceforge.core.Box
import dev.faceforge.core.CaptionStyle
import dev.faceforge.core.Clip
import dev.faceforge.core.ComplicationKind
import dev.faceforge.core.DatePattern
import dev.faceforge.core.FontStyle
import dev.faceforge.core.HandCut
import dev.faceforge.core.HandPicture
import dev.faceforge.core.HandPose
import dev.faceforge.core.ImageLayer
import dev.faceforge.core.Mask
import dev.faceforge.core.Meter
import dev.faceforge.core.MeterShape
import dev.faceforge.core.RgbaImage
import dev.faceforge.core.Shape
import dev.faceforge.core.ShapeKind
import dev.faceforge.core.TextCurve
import dev.faceforge.core.TextElement
import dev.faceforge.core.TouchTarget
import dev.faceforge.core.WatchApp
import dev.faceforge.core.WatchfaceLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.BitSet

/** Everything the editor needs to open a made face again. Kept with the face in My Faces. */
class Draft(val picture: RgbaImage, val layout: WatchfaceLayout, val liftHands: Boolean, val handColor: Int) {

    fun toBytes(): ByteArray {
        val png = ByteArrayOutputStream().also { picture.toBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return JSONObject().put("picture", base64(png)).put("layout", layout.toJson()).put("liftHands", liftHands).put("handColor", handColor)
            .toString().toByteArray()
    }

    companion object {
        fun renamed(bytes: ByteArray, name: String): ByteArray =
            JSONObject(String(bytes)).apply { getJSONObject("layout").put("name", name) }.toString().toByteArray()

        fun of(bytes: ByteArray): Draft {
            val json = JSONObject(String(bytes))
            val png = bytes(json.getString("picture"))
            val options = BitmapFactory.Options().apply { inScaled = false }
            val picture = requireNotNull(BitmapFactory.decodeByteArray(png, 0, png.size, options)) { "The saved picture is damaged." }
            return Draft(picture.toRgba(), layout(json.getJSONObject("layout")), json.getBoolean("liftHands"), json.getInt("handColor"))
        }
    }
}

private fun base64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
private fun bytes(text: String): ByteArray = Base64.getDecoder().decode(text)

private fun <T> JSONArray.all(item: JSONArray.(Int) -> T): List<T> = (0 until length()).map { item(it) }
private fun JSONObject.kind() = if (isNull("kind")) null else ComplicationKind.valueOf(getString("kind"))

private fun WatchfaceLayout.toJson(): JSONObject = JSONObject()
    .put("name", name).put("alwaysOn", alwaysOnDisplay).put("hourBehindHead", hourBehindHead)
    .put("flipByTime", flipByTime).put("flipBackground", flipBackground)
    .put("images", JSONArray(images.map { JSONObject().put("id", it.id).put("box", it.box.toJson()).put("clip", if (it.shape == null) it.clip.toJson() else null).put("shape", it.shape?.toJson()).put("showsWith", it.showsWith) }))
    .put("backdrop", backdrop?.let { JSONObject().put("frames", frames(it.frames)).put("fps", it.fps).put("isSource", it.isSource) })
    .put("order", JSONArray(order))
    .put("targets", JSONArray(targets.map { JSONObject().put("id", it.id).put("box", it.box.toJson()).put("app", it.app?.name).put("cycle", JSONArray(it.cycle)).put("samePlace", it.samePlace).put("showsWith", it.showsWith) }))
    .put("texts", JSONArray(texts.map { it.toJson() })).put("meters", JSONArray(meters.map { it.toJson() }))
    .put("hands", hands?.let {
        JSONObject().put("x", it.centerX).put("y", it.centerY)
            .put("hour", it.hour?.toJson()).put("minute", it.minute?.toJson()).put("second", it.second?.toJson())
    })

private fun layout(json: JSONObject) = WatchfaceLayout(
    json.getString("name"), json.getJSONArray("texts").all { text(getJSONObject(it)) },
    json.optJSONObject("hands")?.let {
        AnalogHands(it.getInt("x"), it.getInt("y"), it.optJSONObject("hour")?.let(::pose), it.optJSONObject("minute")?.let(::pose), it.optJSONObject("second")?.let(::pose))
    },
    json.getJSONArray("meters").all { meter(getJSONObject(it)) }, json.getBoolean("alwaysOn"),
    // Drafts from before build 26 have none of these.
    json.optJSONArray("images")?.all { image(getJSONObject(it)) }.orEmpty(),
    json.optJSONObject("backdrop")?.let { Backdrop(frames(it.getJSONArray("frames")), it.getInt("fps"), it.getBoolean("isSource")) },
    json.optJSONArray("order")?.all { getString(it) }.orEmpty(),
    json.optBoolean("hourBehindHead", true), json.optBoolean("flipByTime"), json.optBoolean("flipBackground"),
    json.optJSONArray("targets")?.all { target(getJSONObject(it)) }.orEmpty(),
)

private fun image(json: JSONObject): ImageLayer {
    val id = json.getString("id"); val box = box(json.getJSONArray("box")); val showsWith = json.optString("showsWith").ifEmpty { null }
    val shape = json.optJSONObject("shape")?.let(::shape) ?: return ImageLayer(id, box, clip(json.getJSONObject("clip")), showsWith)
    return ImageLayer.of(id, shape, box.centerX, box.centerY, showsWith)
}

private fun Shape.toJson() = JSONObject()
    .put("kind", kind.name).put("color", color).put("width", width).put("height", height).put("outline", outline)
    .put("opacity", opacity.toDouble()).put("rounding", rounding.toDouble()).put("turn", turn)

private fun shape(json: JSONObject) = Shape(
    ShapeKind.valueOf(json.getString("kind")), json.getInt("color"), json.getInt("width"), json.getInt("height"),
    if (json.has("outline")) json.getInt("outline") else null, json.getDouble("opacity").toFloat(), json.getDouble("rounding").toFloat(), json.getInt("turn"),
)

private fun target(json: JSONObject) = TouchTarget(
    json.getString("id"), box(json.getJSONArray("box")), json.optString("app").ifEmpty { null }?.let(WatchApp::valueOf),
    json.optJSONArray("cycle")?.all { getString(it) }.orEmpty(), json.optString("showsWith").ifEmpty { null }, json.optBoolean("samePlace"),
)

private fun frames(list: List<RgbaImage>) = JSONArray(list.map { image ->
    // Without loss, so that pictures of a GIF stay equal where nothing moves.
    base64(ByteArrayOutputStream().also { image.toBitmap().compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 0, it) }.toByteArray())
})

private fun frames(json: JSONArray): List<RgbaImage> = json.all { i ->
    val file = bytes(getString(i))
    val options = BitmapFactory.Options().apply { inScaled = false }
    requireNotNull(BitmapFactory.decodeByteArray(file, 0, file.size, options)) { "The saved picture is damaged." }.toRgba()
}

private fun Clip.toJson() = JSONObject().put("frames", frames(original)).put("fps", fps).put("cutOut", cutOut)
private fun clip(json: JSONObject) = Clip(frames(json.getJSONArray("frames")), json.getInt("fps"), json.getBoolean("cutOut"))

private fun HandPicture.toJson(): JSONObject = JSONObject().put("clip", clip.toJson()).put("turns", turns).put("turningPoint", pivot).put("replaces", replaces?.toJson())
private fun handPicture(json: JSONObject): HandPicture =
    HandPicture(clip(json.getJSONObject("clip")), json.getInt("turns"), json.optDouble("turningPoint").takeUnless { it.isNaN() }, json.optJSONObject("replaces")?.let(::pose)).let { hand ->
        // Older drafts counted along the edge of the picture, so an arm never turned on its own end.
        val old = json.optDouble("pivot")
        if (old.isNaN() || old == 0.85 || hand.isArm) hand else hand.copy(pivot = old)
    }

private fun Box.toJson() = JSONArray(listOf(x, y, w, h))
private fun box(json: JSONArray) = Box(json.getInt(0), json.getInt(1), json.getInt(2), json.getInt(3))

private fun TextElement.toJson() = JSONObject()
    .put("id", id).put("kind", kind?.name).put("box", box.toJson()).put("color", color).put("font", font.name).put("confidence", confidence.toDouble())
    .put("typeface", typeface).put("typefaces", JSONArray(typefaces)).put("read", read).put("align", align.name).put("leadingZero", leadingZero).put("found", found?.toJson()).put("edited", edited)
    .put("shades", JSONArray(shades)).put("zone", zone).put("caption", caption).put("fahrenheit", fahrenheit)
    .put("words", words).put("curve", curve?.toJson()).put("foundCurve", foundCurve?.toJson()).put("turned", turned)
    .put("unitLetter", unitLetter).put("percent", percent).put("pattern", pattern).put("weekFromSunday", weekFromSunday)
    .put("captionStyle", captionStyle.let { JSONObject().put("before", it.before).put("size", it.size.toDouble()).put("color", it.color).put("font", it.font?.name).put("typeface", it.typeface) })

private fun text(json: JSONObject) = TextElement(
    json.getString("id"), json.kind(), box(json.getJSONArray("box")), json.getInt("color"), FontStyle.valueOf(json.getString("font")),
    json.getDouble("confidence").toFloat(), json.optString("typeface").ifEmpty { null }, json.getJSONArray("typefaces").all { getString(it) },
    json.getString("read"),
    // Drafts of build 28 and earlier only know the left side.
    if (json.has("align")) Align.valueOf(json.getString("align")) else if (json.optBoolean("fromLeft")) Align.LEFT else Align.CENTER,
    json.optBoolean("leadingZero", true), json.optJSONArray("found")?.let(::box), json.optBoolean("edited"),
    json.optJSONArray("shades")?.all { getInt(it) }.orEmpty(), json.optString("zone").ifEmpty { null }, json.optString("caption"),
    json.optJSONObject("captionStyle")?.let {
        CaptionStyle(
            it.getBoolean("before"), it.getDouble("size").toFloat(), if (it.has("color")) it.getInt("color") else null,
            it.optString("font").ifEmpty { null }?.let(FontStyle::valueOf), it.optString("typeface").ifEmpty { null },
        )
    } ?: CaptionStyle(),
    // Drafts of build 40 and earlier don't know the unit.
    json.optBoolean("fahrenheit", prefersFahrenheit()),
    json.optBoolean("unitLetter"), json.optBoolean("percent", true), json.optString("pattern").ifEmpty { DatePattern.DEFAULT }, json.optBoolean("weekFromSunday"),
    json.optJSONArray("curve")?.let(::curve), json.optJSONArray("foundCurve")?.let(::curve), json.optInt("turned"), json.optString("words"),
)

private fun TextCurve.toJson() = JSONArray(listOf(centerX, centerY, if (inward) 1 else 0))
private fun curve(json: JSONArray) = TextCurve(json.getInt(0), json.getInt(1), json.getInt(2) == 1)

private fun HandPose.toJson(): JSONObject = JSONObject()
    .put("angle", angle).put("length", length).put("halfWidth", halfWidth).put("tail", tail).put("cut", cut?.toJson()).put("size", size).put("picture", picture?.toJson())
    .put("from", from).put("outline", outline)

private fun pose(json: JSONObject): HandPose = HandPose(
    json.getDouble("angle"), json.getInt("length"), json.getInt("halfWidth"), json.getInt("tail"), json.optJSONObject("cut")?.let(::cut), json.getDouble("size"),
    json.optJSONObject("picture")?.let(::handPicture), json.optInt("from"), if (json.has("outline")) json.getInt("outline") else null,
)

private fun HandCut.toJson() = JSONObject()
    .put("pixels", pixels.toJson()).put("x", rootX).put("y", rootY).put("width", width).put("color", color)
    .put("hidden", hidden?.toJson()).put("hiddenColor", hiddenColor)

private fun cut(json: JSONObject) = HandCut(
    mask(json.getJSONObject("pixels")), json.getInt("x"), json.getInt("y"), json.getInt("width"), json.getInt("color"),
    json.optJSONObject("hidden")?.let(::mask), json.getInt("hiddenColor"),
)

private fun Mask.toJson(): JSONObject {
    val set = BitSet(bits.size)
    bits.forEachIndexed { i, on -> if (on) set.set(i) }
    return JSONObject().put("width", width).put("height", height).put("bits", base64(set.toByteArray()))
}

private fun mask(json: JSONObject) = Mask(json.getInt("width"), json.getInt("height")).also { mask ->
    val set = BitSet.valueOf(bytes(json.getString("bits")))
    for (i in mask.bits.indices) mask.bits[i] = set[i]
}

private fun Meter.toJson() = JSONObject()
    .put("id", id).put("kind", kind?.name).put("lit", lit).put("unlit", unlit).put("filled", filled).put("confidence", confidence.toDouble())
    .apply {
        when (val s = shape) {
            is MeterShape.Blocks -> put("blocks", JSONArray(s.cells.map { it.toJson() }))
            is MeterShape.Bar -> put("bar", s.box.toJson()).put("vertical", s.vertical)
            is MeterShape.Arc -> put("arc", JSONArray(listOf(s.centerX, s.centerY, s.radius, s.start, s.sweep, s.width, s.stripes, if (s.round) 1 else 0)))
        }
    }

private fun meter(json: JSONObject): Meter {
    val shape = json.optJSONArray("blocks")?.let { MeterShape.Blocks(it.all { i -> box(getJSONArray(i)) }) }
        ?: json.optJSONArray("bar")?.let { MeterShape.Bar(box(it), json.getBoolean("vertical")) }
        ?: json.getJSONArray("arc").all { getInt(it) }.let { MeterShape.Arc(it[0], it[1], it[2], it[3], it[4], it[5], it.getOrElse(6) { 0 }, it.getOrElse(7) { 0 } == 1) }
    return Meter(
        json.getString("id"), json.kind(), shape, json.getInt("lit"), json.getInt("unlit"), json.getDouble("filled"), json.getDouble("confidence").toFloat(),
    )
}

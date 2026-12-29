package dev.faceforge.core

import kotlin.math.abs
import java.io.File

/** Every image a face needs, keyed by the ids used in [WatchfaceLayout]. */
class FaceAssets(
    val background: RgbaImage,
    /** Key: [TextElement.id]. */
    val glyphs: Map<String, GlyphSet>,
    val hands: HandSprites? = null,
    /** Key: [Meter.id]. */
    val meters: Map<String, MeterPainter.Painted> = emptyMap(),
    /** Plays over [background], under everything else. */
    val motion: Motion? = null,
    /** Key: [ImageLayer.id]. */
    val images: Map<String, Motion> = emptyMap(),
    /** The head of the figure once more, right above the hour hand. */
    val head: Motion? = null,
    val headInBackground: Boolean = false,
) {
    val moves: Boolean get() = motion != null || head?.moves == true || images.values.any { it.moves }

    /** How the face looks while it is flipped. Text and bars stay as they are, to be read, and so do shapes, which often lie behind them. */
    fun mirrored(layout: WatchfaceLayout, screen: Int): FaceAssets {
        val axis = layout.flipAxis(screen)
        val back = layout.flipBackground
        val behind = if (!back) background else RgbaImage(screen, screen).apply { argb.fill(RgbaImage.BLACK) }.also { out ->
            Motion(listOf(background), 0, 0, 0).mirrored(axis, screen)?.let { out.draw(it.frames.first(), it.x, it.y) }
        }
        val shapes = layout.images.filter { it.shape != null }.map { it.id }
        return FaceAssets(
            behind, glyphs, hands?.let { HandSprites(it.hour?.mirrored(), it.minute?.mirrored(), it.second?.mirrored()) }, meters,
            if (back) motion?.mirrored(axis, screen) else motion,
            images.mapNotNull { (id, motion) -> (if (id in shapes) motion else motion.mirrored(axis, screen))?.let { id to it } }.toMap(),
            if (headInBackground && !back) head else head?.mirrored(axis, screen), headInBackground,
        )
    }
}

/**
 * Turns a layout plus images into a Zepp OS watchface.
 *
 * Two outputs from the same data:
 *  - [writeProject]  a source folder you can open in the Zeus CLI or edit by hand
 *  - [deviceFiles]   the already-compiled files the watch expects (see [ZpkPackager])
 *
 * Folder layout. Watchfaces use `watchface/index.js`; `page/index.js` is only for mini APPS and
 * a face that has one instead will not start:
 *
 *     app.json
 *     app.js
 *     watchface/index.js
 *     assets/default/bg.png, preview.png, time_0.png ...
 *     assets/default/anim/bg_0.png ...    the pictures of an animation
 */
class WatchfaceProjectGenerator(private val spec: DeviceSpec = DeviceSpec.GTR_4) {

    fun writeProject(layout: WatchfaceLayout, assets: FaceAssets, appId: Int, directory: File) {
        directory.deleteRecursively()
        val images = File(directory, "assets/$TARGET").apply { mkdirs() }
        File(directory, "watchface").mkdirs()
        File(directory, "app.json").writeText(sourceAppJson(layout, appId, assets.moves))
        File(directory, "app.js").writeText("App({\n$APP_BODY\n})\n")
        File(directory, "watchface/index.js").writeText("WatchFace({\n${faceBody(layout, assets)}\n})\n")
        imageFiles(layout, assets).forEach { (name, image) -> File(images, name).apply { parentFile.mkdirs() }.writeBytes(image.toPng()) }
    }

    /** Files for device.zip, in the exact shape Zepp's own packager produces. */
    fun deviceFiles(layout: WatchfaceLayout, assets: FaceAssets, appId: Int, timestampSeconds: Long): Map<String, ByteArray> {
        val files = linkedMapOf<String, ByteArray>()
        files["app.json"] = deviceAppJson(layout, appId, timestampSeconds, assets.moves).toByteArray()
        files["app.js"] = wrap(
            """
            __${'$'}${'$'}app${'$'}${'$'}__.__globals__ = {
              lang: new DeviceRuntimeCore.HmUtils.Lang(DeviceRuntimeCore.HmUtils.getLanguage()),
              px: DeviceRuntimeCore.HmUtils.getPx(${spec.screenSize})
            };
            __${'$'}${'$'}app${'$'}${'$'}__.__globals__.gettext = DeviceRuntimeCore.HmUtils.gettextFactory({}, __${'$'}${'$'}app${'$'}${'$'}__.__globals__.lang, 'en-US');
            """.trimIndent() + "\n__\$\$app\$\$__.app = DeviceRuntimeCore.App({\n$APP_BODY\n});",
        ).toByteArray()
        files["watchface/index.js"] = wrap(
            "const __\$\$module\$\$__ = __\$\$app\$\$__.current;\n" +
                "const h = new DeviceRuntimeCore.WidgetFactory(new DeviceRuntimeCore.HmDomApi(__\$\$app\$\$__, __\$\$module\$\$__));\n" +
                "__\$\$module\$\$__.module = DeviceRuntimeCore.WatchFace({\n${faceBody(layout, assets)}\n});",
        ).toByteArray()
        val images = imageFiles(layout, assets).toList()
        val encoded = inParallel(images.size) { i ->
            val (name, image) = images[i]
            TgaEncoder.encode(image, spec.premultipliedImages, indexed = name.startsWith("${Motion.FOLDER}/") || !image.isOpaque)
        }
        images.forEachIndexed { i, (name, _) -> files["assets/$name"] = encoded[i] }
        return files
    }

    // ---------------------------------------------------------------- app.json

    private fun appBlock(layout: WatchfaceLayout, appId: Int) = """
        "configVersion": "v2",
        "app": {
          "appId": $appId,
          "appName": ${quote(layout.name)},
          "appType": "watchface",
          "version": { "code": 1, "name": "1.0.0" },
          "icon": "preview.png",
          "vender": "AmazWatch",
          "description": "Made with AmazWatch"
        },
        "permissions": [${((layout.texts.map { it.kind } + layout.meters.map { it.kind }).map { it?.permission } + layout.targets.map { it.app?.permission }).filterNotNull().distinct().joinToString { quote(it) }}],
        "runtime": {
          "apiVersion": { "compatible": "${spec.apiCompatible}", "target": "${spec.apiTarget}", "minVersion": "${spec.apiMin}" }
        },
        "i18n": { "en-US": { "appName": ${quote(layout.name)} } },
        "defaultLanguage": "en-US"
    """.trimIndent().prependIndent("  ")

    private fun moduleBlock(layout: WatchfaceLayout, animated: Boolean) = """
        "module": {
          "watchface": { "path": "watchface/index", "main": 1, "editable": 0, "lockscreen": ${if (layout.alwaysOnDisplay) 1 else 0}, "hightCost": ${if (animated) 1 else 0} }
        },
        "platforms": [
          ${spec.deviceSources.joinToString(",\n          ") { "{ \"name\": ${quote(spec.name)}, \"deviceSource\": $it }" }}
        ],
        "designWidth": ${spec.screenSize}
    """.trimIndent() // "hightCost" is Zepp's own spelling. Its animated sample face sets it.

    fun sourceAppJson(layout: WatchfaceLayout, appId: Int, animated: Boolean = false): String =
        "{\n${appBlock(layout, appId)},\n  \"targets\": {\n    \"$TARGET\": {\n${moduleBlock(layout, animated).prependIndent("      ")}\n    }\n  }\n}\n"

    /** The packager flattens the chosen target into the root of app.json. */
    fun deviceAppJson(layout: WatchfaceLayout, appId: Int, timestampSeconds: Long, animated: Boolean = false): String =
        "{\n${appBlock(layout, appId)},\n${moduleBlock(layout, animated).prependIndent("  ")},\n" +
            "  \"packageInfo\": { \"mode\": \"production\", \"timeStamp\": $timestampSeconds, \"expiredTime\": 172800, \"zpm\": \"3.5.0\" }\n}\n"

    // ---------------------------------------------------------------- assets

    fun imageFiles(layout: WatchfaceLayout, assets: FaceAssets): Map<String, RgbaImage> {
        val out = linkedMapOf<String, RgbaImage>()
        out["bg.png"] = assets.background
        out["preview.png"] = PreviewRenderer.render(layout, assets, spec).scaledTo(spec.previewSize, spec.previewSize)
        fun put(id: String, motion: Motion) {
            if (motion.moves) motion.frames.forEachIndexed { i, image -> out["${Motion.FOLDER}/${id}_$i.png"] = image } else out["$id.png"] = motion.frames.first()
        }
        for ((id, motion) in motions(assets)) put(id, motion)
        assets.hands?.let { h ->
            h.hour?.let { out["hand_hour.png"] = it.image }
            h.minute?.let { out["hand_minute.png"] = it.image }
            h.second?.let { out["hand_second.png"] = it.image }
        }
        flipped(layout, assets)?.let { other ->
            if (!other.background.argb.contentEquals(assets.background.argb)) out["bg$FLIPPED.png"] = other.background
            for ((id, motion) in motions(other)) if (!motion.looksLike(motions(assets).getValue(id))) put(id + FLIPPED, motion)
            for ((name, sprite) in sprites(other)) if (!sprite.looksLike(sprites(assets).getValue(name))) out["hand_$name$FLIPPED.png"] = sprite.image
        }
        for (meter in layout.meters) assets.meters[meter.id]?.frames?.forEachIndexed { i, image -> out["${meter.id}_$i.png"] = image }
        for (element in layout.texts) {
            val set = glyphsFor(element, assets)
            set.digits.forEachIndexed { i, image -> out["${element.id}_$i.png"] = image }
            set.words.forEachIndexed { i, image -> out["${element.id}_word_$i.png"] = image }
            set.parts.forEachIndexed { part, words -> words.forEachIndexed { i, image -> out["${element.id}_${part}_$i.png"] = image } }
            set.colon?.let { out["${element.id}_colon.png"] = it }
            set.unit?.let { out["${element.id}_unit.png"] = it }
            set.front?.let { out["${element.id}_front.png"] = it }
            set.minus?.let { out["${element.id}_minus.png"] = it }
            set.noData?.let { out["${element.id}_none.png"] = it }
        }
        if (layout.texts.any { it.curve != null }) out["$BLANK.png"] = RgbaImage(2, 2)
        for (target in layout.targets) if (target.app?.screen != null || target.app == null) out["${target.id}.png"] = RgbaImage(target.box.w, target.box.h)
        return out
    }

    /** What shows while the face is flipped, or null when it never is. */
    private fun flipped(layout: WatchfaceLayout, assets: FaceAssets) = if (layout.flips) assets.mirrored(layout, spec.screenSize) else null

    private fun motions(assets: FaceAssets): Map<String, Motion> = assets.images + listOfNotNull(assets.motion?.let { BACKGROUND to it }, assets.head?.let { HEAD to it })
    private fun sprites(assets: FaceAssets): Map<String, HandSprite> =
        listOfNotNull(assets.hands?.hour?.let { "hour" to it }, assets.hands?.minute?.let { "minute" to it }, assets.hands?.second?.let { "second" to it }).toMap()
    private fun HandSprite.looksLike(other: HandSprite) = pivotX == other.pivotX && image.argb.contentEquals(other.image.argb)

    private fun glyphsFor(element: TextElement, assets: FaceAssets): GlyphSet =
        requireNotNull(assets.glyphs[element.id]) { "No glyph images were made for ${element.label}" }

    // ---------------------------------------------------------------- watchface/index.js

    private fun faceBody(layout: WatchfaceLayout, assets: FaceAssets): String {
        val js = StringBuilder()
        js.line("build() {")
        js.line("  const NORMAL = hmUI.show_level.ONLY_NORMAL")
        // Zepp's docs spell this ONAL_AOD; other working faces use ONLY_AOD. Accept either.
        js.line("  const AOD = hmUI.show_level.ONAL_AOD || hmUI.show_level.ONLY_AOD")
        js.steps(layout)
        val other = flipped(layout, assets)
        /** Names of the widgets as made, and of their mirrored twins. */
        val made = mutableListOf<String>()
        val twins = mutableListOf<String>()
        fun background(file: String, name: String?) =
            js.widget("IMG", "x: 0", "y: 0", "w: ${spec.screenSize}", "h: ${spec.screenSize}", "src: '$file.png'", "show_level: NORMAL", name = name)
        /** Makes a widget, and a second one when it looks different while the face is flipped. */
        fun both(id: String, twin: Boolean, make: (suffix: String, name: String?) -> Unit) {
            if (!twin) return make("", "made_$id".takeIf { layout.ownerOf(id) != null })
            made += "made_$id"; twins += "flipped_$id"
            make("", made.last()); make(FLIPPED, twins.last())
        }
        fun image(id: String, motion: Motion) {
            val twin = other?.let { motions(it)[id] }
            if (other != null && twin == null) { made += "made_$id"; return js.image(id, motion, made.last()) } // flipped, it is off the screen
            both(id, twin != null && !twin.looksLike(motion)) { suffix, name -> js.image(id + suffix, if (suffix.isEmpty()) motion else twin!!, name) }
        }
        both("back", other != null && !other.background.argb.contentEquals(assets.background.argb)) { suffix, name -> background("bg$suffix", name) }
        assets.motion?.let { image(BACKGROUND, it) }

        val hands = layout.hands
        fun hand(name: String, sprite: HandSprite?, always: Boolean) {
            if (hands == null || sprite == null) return
            val twin = other?.let { sprites(it)[name] } ?: sprite
            for (level in if (always && layout.alwaysOnDisplay) listOf("NORMAL", "AOD") else listOf("NORMAL")) {
                both(name + level, !twin.looksLike(sprite)) { suffix, id -> js.hand(name, hands, if (suffix.isEmpty()) sprite else twin, level, suffix, id) }
            }
        }
        // What is made later lies on top.
        for (id in layout.layers) {
            when (id) {
                WatchfaceLayout.HOUR -> hand("hour", assets.hands?.hour, always = true)
                WatchfaceLayout.MINUTE -> hand("minute", assets.hands?.minute, always = true)
                WatchfaceLayout.SECOND -> hand("second", assets.hands?.second, always = false)
                else -> {
                    layout.meters.firstOrNull { it.id == id }?.let { meter -> assets.meters[id]?.let { js.meter(meter, it) } }
                    layout.texts.firstOrNull { it.id == id }?.let { js.text(it, glyphsFor(it, assets), layout.alwaysOnDisplay, ClockPlacement.shift(layout, assets, it), named = layout.ownerOf(id) != null) }
                    assets.images[id]?.let { image(id, it) }
                }
            }
            if (id == WatchfaceLayout.HOUR) assets.head?.let { image(HEAD, it) }
        }
        // What opens an app lies on top, so it can be inside an area that goes through values.
        layout.targets.sortedBy { it.app != null }.forEach { js.target(it) }
        js.flip(made, twins, layout)
        val fits = js.fit(layout, assets)
        js.distances(layout.texts)
        js.temperatures(layout)
        js.fronts(layout.texts, assets)
        js.secondTimes(layout.texts)
        js.weeks(layout.texts)
        js.seconds(layout.meters.filter { it.kind == null }, assets)
        js.present(layout, assets, made, fits)
        js.line("},")
        js.append("onDestroy() {}")
        return js.toString()
    }

    /** Shows the pictures as made or their mirrored twins. Both are on the watch, because it cannot mirror a picture itself. */
    private fun StringBuilder.flip(made: List<String>, twins: List<String>, layout: WatchfaceLayout) {
        if (made.isEmpty()) return
        line("  const today = hmSensor.createSensor(hmSensor.id.TIME)")
        fun ownerOf(name: String) = layout.ownerOf(name.substringAfter('_'))
        line("  const made = ${made.filter { ownerOf(it) == null }.joinToString(", ", "[", "]")}")
        line("  const flipped = ${twins.filter { ownerOf(it) == null }.joinToString(", ", "[", "]")}")
        line("  const flip = () => {")
        line("    const on = today.hour % 12 < ${WatchfaceLayout.FLIP_UNTIL}")
        line("    made.forEach(w => w.setProperty(hmUI.prop.VISIBLE, !on))")
        line("    flipped.forEach(w => w.setProperty(hmUI.prop.VISIBLE, on))")
        for (name in made + twins) ownerOf(name)?.let { line("    $name.setProperty(hmUI.prop.VISIBLE, ${if (name in made) "!on" else "on"} && showing.${it.id})") }
        line("  }")
        line("  flip()")
        // Also while the screen is dimmed, where the hands stay visible.
        line("  today.addEventListener && today.addEventListener(today.event.MINUTEEND, flip)")
        widget("WIDGET_DELEGATE", "resume_call: flip")
    }

    private fun StringBuilder.image(id: String, motion: Motion, name: String?) {
        if (!motion.moves) return widget("IMG", "x: ${motion.x}", "y: ${motion.y}", "src: '$id.png'", "show_level: NORMAL", name = name)
        // The watch looks for <anim_path>/<anim_prefix>_<number>.<anim_ext>, counting from 0.
        widget(
            "IMG_ANIM", "x: ${motion.x}", "y: ${motion.y}", "anim_path: '${Motion.FOLDER}'", "anim_prefix: '$id'", "anim_ext: 'png'",
            "anim_fps: ${motion.fps}", "anim_size: ${motion.frames.size}",
            "repeat_count: 0", "anim_repeat: true", "anim_status: hmUI.anim_status.START", "display_on_restart: true", "show_level: NORMAL", name = name,
        )
    }

    private fun StringBuilder.target(target: TouchTarget) {
        val place = target.box.let { arrayOf("x: ${it.x}", "y: ${it.y}", "w: ${it.w}", "h: ${it.h}") }
        if (target.app != null && target.app.screen == null) {
            return widget("IMG_CLICK", *place, "type: hmUI.data_type.${target.app.dataType}", "show_level: NORMAL", name = target.id)
        }
        val action = if (target.app == null) "next_${target.id} && next_${target.id}()" else "hmApp.startApp({ url: '${target.app.screen}', native: true })"
        // A button needs pictures. These are empty, so the face looks the same with it.
        widget(
            "BUTTON", *place, "text: ''", "normal_src: '${target.id}.png'", "press_src: '${target.id}.png'",
            "click_func: () => { $action }", "show_level: NORMAL", name = target.id,
        )
    }

    /** Which value of each cycle shows. The watch makes the face anew after an app closes, so it is kept outside of the face. */
    private fun StringBuilder.steps(layout: WatchfaceLayout) {
        val cycles = layout.targets.filter { it.app == null }
        if (cycles.isEmpty()) return
        line("  const showing = {}")
        line("  const saved = typeof hmFS !== 'undefined' && hmFS.SysProGetInt && hmFS.SysProSetInt ? hmFS : null")
        for (target in cycles) {
            val id = target.id
            val steps = layout.steps(target)
            if (steps.size < 2) { line("  const next_$id = null"); continue }
            line("  const steps_$id = ${steps.joinToString(", ", "[", "]") { "'${it.id}'" }}")
            line("  let at_$id = Math.abs(saved && saved.SysProGetInt('amazwatch_$id') || 0) % ${steps.size}")
            line("  const mark_$id = () => steps_$id.forEach((step, i) => { showing[step] = i === at_$id })")
            line("  const next_$id = () => {")
            line("    at_$id = (at_$id + 1) % ${steps.size}")
            line("    saved && saved.SysProSetInt('amazwatch_$id', at_$id)")
            line("    mark_$id()")
            line("    present()")
            line("  }")
            line("  mark_$id()")
        }
    }

    /** Shows the parts of the values that are on, and hides those of the others. */
    private fun StringBuilder.present(layout: WatchfaceLayout, assets: FaceAssets, made: List<String>, fits: Boolean) {
        if (layout.cycles.isEmpty()) return
        line("  const present = () => {")
        fun show(name: String, owner: Step?) { if (owner != null) line("    $name.setProperty(hmUI.prop.VISIBLE, showing.${owner.id})") }
        for (text in layout.texts) {
            val owner = layout.ownerOf(text.id)
            when {
                text.kind?.isTemperature == true && text.curve == null -> Unit
                text.hasHours -> if (!hasTwoClocks(text, assets)) {
                    show(clockName(text, "", "NORMAL"), owner)
                    if (glyphsFor(text, assets).colon != null) show(clockName(text, "", "NORMAL") + "Colon", owner)
                }
                text.kind == ComplicationKind.MINUTE -> show("${text.id}Widget", owner)
                ClockPlacement.shift(layout, assets, text) != 0 -> Unit
                text.kind in UNNAMED && text.curve == null -> show("${text.id}Widget", owner)
                else -> show(text.id, owner)
            }
            if (text.hasCaption && text.captionStyle.before) show("${text.id}Front", owner)
        }
        layout.meters.filter { it.id in assets.meters }.forEach { show(it.id, layout.ownerOf(it.id)) }
        layout.images.forEach { if ("made_${it.id}" !in made) show("made_${it.id}", layout.ownerOf(it.id)) }
        layout.targets.forEach { show(it.id, layout.ownerOf(it.id)) }
        if (layout.texts.any { it.kind?.isTemperature == true && it.curve == null }) line("    degrees()")
        if (made.isNotEmpty()) line("    flip()")
        if (fits) line("    fit()")
        line("  }")
        line("  present()")
        widget("WIDGET_DELEGATE", "resume_call: present")
    }

    private fun StringBuilder.text(element: TextElement, set: GlyphSet, always: Boolean, shift: Int, /** [present] shows and hides it. */ named: Boolean): Unit = when (element.kind) {
        null -> {
            clock(element, set, "NORMAL", named)
            if (always) clock(element, set, "AOD", false) else Unit
        }
        ComplicationKind.HOUR, ComplicationKind.MINUTE -> for (level in if (always) listOf("NORMAL", "AOD") else listOf("NORMAL")) {
            if (element.kind == ComplicationKind.HOUR) clock(element, set, level, named && level == "NORMAL") else minutes(element, set, level, "${element.id}Widget".takeIf { named && level == "NORMAL" })
        }
        else -> if (element.curve != null) curved(element, element.curve, set) else straight(element, set, shift, named)
    }

    private fun StringBuilder.straight(element: TextElement, set: GlyphSet, shift: Int, named: Boolean): Unit = when (element.kind) {
        null, ComplicationKind.HOUR, ComplicationKind.MINUTE -> Unit
        ComplicationKind.DAY -> day(element, set, named)
        ComplicationKind.MONTH -> month(element, set, named)
        ComplicationKind.WEEKDAY -> weekday(element, set, named)
        ComplicationKind.AM_PM -> amPm(element, set, shift, named)
        ComplicationKind.SECONDS -> secondsOf(element, set, shift, named)
        ComplicationKind.DATE -> date(element, set)
        ComplicationKind.TEXT -> {
            val words = set.words.first()
            widget("IMG", "x: ${element.startOf(words.width)}", "y: ${element.box.centerY - words.height / 2}", "src: '${element.id}_word_0.png'", "show_level: NORMAL", name = element.id)
        }
        else -> sensorNumber(element, element.kind, set)
    }

    /** Bars that show a value update themselves; those for the seconds are left to [seconds]. */
    private fun StringBuilder.meter(meter: Meter, painted: MeterPainter.Painted) {
        val source = meter.kind?.let { "type: hmUI.data_type.${it.dataType}" }
        val shape = meter.shape
        if (shape is MeterShape.Arc && shape.stripes == 0) {
            widget("ARC_PROGRESS", *arc(shape, meter).toTypedArray(), source ?: "level: 0", "show_level: NORMAL", name = meter.id)
        } else {
            val first = painted.frames.first()
            val count = painted.frames.size
            widget(
                "IMG_LEVEL", "x: ${painted.x}", "y: ${painted.y}", "w: ${first.width}", "h: ${first.height}",
                "image_array: ${files(meter.id, count)}", "image_length: $count", source ?: "level: 1", "show_level: NORMAL", name = meter.id,
            )
        }
    }

    private fun arc(shape: MeterShape.Arc, meter: Meter) = listOf(
        "center_x: ${shape.centerX}", "center_y: ${shape.centerY}", "radius: ${shape.radius}",
        "start_angle: ${shape.start - if (shape.start > 180) 360 else 0}", "end_angle: ${shape.start - (if (shape.start > 180) 360 else 0) + shape.sweep}",
        "line_width: ${shape.width}", "color: 0x%06x".format(meter.lit and 0xFFFFFF),
    )

    private fun StringBuilder.seconds(meters: List<Meter>, assets: FaceAssets) {
        if (meters.isEmpty()) return
        line("  const clock = hmSensor.createSensor(hmSensor.id.TIME)")
        line("  const tick = () => {")
        for (meter in meters) {
            val shape = meter.shape
            if (shape is MeterShape.Arc && shape.stripes == 0) {
                line("    ${meter.id}.setProperty(hmUI.prop.MORE, { ${arc(shape, meter).joinToString()}, level: Math.round(clock.second / 0.6) })")
            } else {
                val count = assets.meters[meter.id]?.frames?.size ?: continue
                line("    ${meter.id}.setProperty(hmUI.prop.LEVEL, Math.max(1, Math.ceil(clock.second / 60 * $count)))")
            }
        }
        line("  }")
        // Only while the face is in view, to save power.
        line("  let ticking = null")
        line("  const stop = () => { if (ticking !== null) timer.stopTimer(ticking); ticking = null }")
        widget(
            "WIDGET_DELEGATE",
            "resume_call: () => { stop(); tick(); ticking = timer.createTimer(1000, 1000, tick, {}) }", "pause_call: stop",
        )
    }

    /**
     * An hour of one digit makes the time shorter. The watch can only keep one end of it in place, so to center it or
     * keep it to the left there are two clocks, and [fit] shows the one for the hour.
     */
    private fun StringBuilder.clock(element: TextElement, set: GlyphSet, level: String, named: Boolean) {
        val wide = ClockPlacement.of(element, set, single = false)
        val narrow = ClockPlacement.of(element, set, single = true)
        if (element.leadingZero || wide == narrow) return clock(element, set, level, wide, clockName(element, "", level).takeIf { named })
        clock(element, set, level, wide, clockName(element, "wide", level))
        clock(element, set, level, narrow, clockName(element, "narrow", level))
    }

    /** The hours of a clock whose minutes stand apart can be on a face along with a whole one. */
    private fun clockName(element: TextElement, width: String, level: String) = if (element.kind == null) "${width.ifEmpty { "clock" }}$level" else "${width.ifEmpty { "clock" }}_${element.id}_$level"

    private fun hasTwoClocks(element: TextElement, assets: FaceAssets) =
        !element.leadingZero && glyphsFor(element, assets).let { ClockPlacement.of(element, it, single = true) != ClockPlacement.of(element, it, single = false) }

    private fun StringBuilder.clock(element: TextElement, set: GlyphSet, level: String, p: ClockPlacement, name: String?) {
        val digits = files(element.id, 10)
        widget(
            "IMG_TIME",
            // Without a zero, aligning to the right keeps a single digit beside the colon.
            "hour_zero: ${if (element.leadingZero) 1 else 0}", "hour_startX: ${p.hourX}", "hour_startY: ${p.y}", "hour_array: $digits", "hour_space: 0", "hour_align: hmUI.align.${if (element.leadingZero) "LEFT" else "RIGHT"}",
            *(if (element.kind != null) emptyArray() else minutes(digits, p.minuteX, p.y)),
            "show_level: $level", name = name,
        )
        if (set.colon != null) widget("IMG", "x: ${p.colonX}", "y: ${p.y}", "src: '${element.id}_colon.png'", "show_level: $level", name = name?.plus("Colon"))
    }

    private fun minutes(digits: String, x: Int, y: Int) = arrayOf(
        "minute_zero: 1", "minute_startX: $x", "minute_startY: $y", "minute_array: $digits", "minute_space: 0",
        "minute_follow: 0", "minute_align: hmUI.align.LEFT",
    )

    /** The minutes on their own. */
    private fun StringBuilder.minutes(element: TextElement, set: GlyphSet, level: String, name: String?) {
        val digit = set.digits.first()
        widget("IMG_TIME", *minutes(files(element.id, 10), element.startOf(digit.width * 2), element.box.centerY - digit.height / 2), "show_level: $level", name = name)
    }

    /** Shows the clock that fits the hour. If a watch ever skips this, the time is still right, only half a digit aside. */
    private fun StringBuilder.fit(layout: WatchfaceLayout, assets: FaceAssets): Boolean {
        val two = layout.texts.filter { it.hasHours && hasTwoClocks(it, assets) }
        val moved = layout.texts.filter { ClockPlacement.shift(layout, assets, it) != 0 }
        // Aligned to the right, only what stands to the left of the time moves.
        if (two.isEmpty() && moved.isEmpty()) return false
        val levels = if (layout.alwaysOnDisplay) listOf("NORMAL", "AOD") else listOf("NORMAL")
        /** Names of widgets, each with the part of a cycle that it belongs to. A dimmed screen always has its clock. */
        fun all(width: String) = two.flatMap { clock ->
            levels.flatMap { level ->
                val name = clockName(clock, width, level)
                listOfNotNull(name, if (glyphsFor(clock, assets).colon != null) "${name}Colon" else null).map { it to layout.ownerOf(clock.id).takeIf { level == "NORMAL" } }
            }
        } + moved.map { "${width}_${it.id}" to layout.ownerOf(it.id) }
        fun widgets(width: String) = all(width).filter { it.second == null }.joinToString(", ", "[", "]") { it.first }
        line("  const now = hmSensor.createSensor(hmSensor.id.TIME)")
        // By name, because a line that starts with a bracket would belong to the one before it.
        line("  const wide = ${widgets("wide")}")
        line("  const narrow = ${widgets("narrow")}")
        line("  const fit = () => {")
        line("    const hour = hmSetting.getTimeFormat() === 0 ? now.hour % 12 || 12 : now.hour")
        line("    wide.forEach(w => w.setProperty(hmUI.prop.VISIBLE, hour > 9))")
        line("    narrow.forEach(w => w.setProperty(hmUI.prop.VISIBLE, hour < 10))")
        for ((width, on) in listOf("wide" to "hour > 9", "narrow" to "hour < 10")) for ((name, owner) in all(width)) {
            if (owner != null) line("    $name.setProperty(hmUI.prop.VISIBLE, $on && showing.${owner.id})")
        }
        line("  }")
        line("  fit()")
        widget(
            "WIDGET_DELEGATE",
            "resume_call: () => { fit(); now.addEventListener && now.addEventListener(now.event.MINUTEEND, fit) }",
            "pause_call: () => { now.removeEventListener && now.removeEventListener(now.event.MINUTEEND, fit) }",
        )
        return true
    }

    private fun StringBuilder.sensorNumber(element: TextElement, kind: ComplicationKind, set: GlyphSet) {
        val box = element.box
        val height = set.digits.first().height
        // Room for the longest value: "100%" or "12345" is wider than what the screenshot showed.
        val width = maxOf(box.w, set.digits.first().width * (if (kind == ComplicationKind.STEPS) 5 else 4) + (set.unit?.width ?: 0))
        val front = set.front?.width ?: 0
        // The sample's place, until the script knows the value. Times always have the same length.
        val start = element.startOf(front + sampleWidth(element, kind, set))
        // Nothing tells the script the temperature, so that one starts right behind its caption.
        val follows = front > 0 && (kind.isTemperature || kind == ComplicationKind.WEEK || element.align == Align.LEFT)
        val align = if (follows) Align.LEFT else element.align
        val x = if (follows) start + front else element.startOf(width) + if (align == Align.CENTER) front / 2 else 0
        if (front > 0) widget("IMG", "x: $start", "y: ${box.centerY - height / 2}", "src: '${element.id}_front.png'", "show_level: NORMAL", name = "${element.id}Front")
        val options = mutableListOf(
            "x: $x", "y: ${box.centerY - height / 2}", "w: $width", "h: $height",
            kind.dataType?.let { "type: hmUI.data_type.$it" } ?: "text: ''", // the script fills it in
            "font_array: ${files(element.id, 10)}", "h_space: 0", "align_h: hmUI.align.${if (align == Align.CENTER) "CENTER_H" else align.name}",
        )
        if (set.unit != null) options += listOf("unit_en", "unit_sc", "unit_tc").map { "$it: '${element.id}_unit.png'" }
        if (set.unit != null && (kind.isTemperature || element.hasCaption)) {
            options += listOf("imperial_unit_en", "imperial_unit_sc", "imperial_unit_tc").map { "$it: '${element.id}_unit.png'" }
        }
        if (set.minus != null) options += "negative_image: '${element.id}_minus.png'"
        if (set.colon != null) options += "dot_image: '${element.id}_colon.png'"
        if (kind == ComplicationKind.SUNRISE || kind == ComplicationKind.SUNSET) options += "padding: true"
        if (set.noData != null) options += "invalid_image: '${element.id}_none.png'"
        options += "show_level: NORMAL"
        widget("TEXT_IMG", *options.toTypedArray(), name = element.id)
        // The watch only shows the unit of its own settings. This one takes over when the face has the other unit.
        if (kind.isTemperature) widget("TEXT_IMG", *options.map { if (it.startsWith("type: ")) "text: ''" else it }.toTypedArray(), name = "${element.id}Converted")
    }

    /**
     * Along a circle every character is a picture of its own, turned around the center of the dial. The watch cannot do that
     * for a value, so the script writes it.
     */
    private fun StringBuilder.curved(element: TextElement, curve: TextCurve, set: GlyphSet) {
        val id = element.id
        val kind = element.kind ?: return
        val radius = curve.radius(element.box)
        // Every sign by the letter that stands for it: its picture, its size and the half of its width.
        val signs = set.digits.mapIndexed { i, image -> Triple("$i", "$i", image) } +
            listOfNotNull(set.colon?.let { Triple(".", "colon", it) }, set.unit?.let { Triple("u", "unit", it) }, set.minus?.let { Triple("-", "minus", it) }, set.noData?.let { Triple("n", "none", it) })
        // Upright at the top of the circle, or at the bottom of it, before it is turned.
        val middle = curve.centerY + if (curve.inward) radius else -radius
        line("  const ${id}Signs = {")
        for ((sign, file, image) in signs) line("    '$sign': { src: '${id}_$file.png', width: ${image.width}, x: ${curve.centerX - image.width / 2}, y: ${Math.round(middle - image.height / 2.0)} },")
        line("  }")
        val sensor = when (kind) {
            ComplicationKind.CALORIES -> "CALORIE"
            ComplicationKind.STEPS -> "STEP"
            ComplicationKind.HEART_RATE -> "HEART"
            ComplicationKind.TEMPERATURE -> "WEATHER"
            ComplicationKind.DISTANCE, ComplicationKind.MILES -> "DISTANCE"
            ComplicationKind.DAY -> "TIME"
            else -> "BATTERY"
        }
        line("  const ${id}Source = hmSensor.createSensor(hmSensor.id.$sensor)")
        line("  const ${id}Text = () => {")
        line("    const now = ${id}Source ? ${id}Source.${if (kind == ComplicationKind.HEART_RATE) "last" else if (kind == ComplicationKind.DAY) "day" else "current"} : null")
        when (kind) {
            ComplicationKind.TEMPERATURE -> {
                line("    if (now === null || now === undefined || now === '' || isNaN(now)) return 'n'")
                line("    const imperial = hmSetting.getTemperatureUnit && hmSetting.getTemperatureUnit() === 1")
                line("    return Math.round(${if (element.fahrenheit) "imperial ? now : now * 9 / 5 + 32" else "imperial ? (now - 32) * 5 / 9 : now"}) + 'u'")
            }
            ComplicationKind.HEART_RATE -> line("    return now ? String(now) : 'n'")
            ComplicationKind.DISTANCE, ComplicationKind.MILES -> line("    return ((now || 0) / ${perUnit(element)}).toFixed(${if (element.wholeNumber) 0 else 1})")
            ComplicationKind.DAY -> line("    return (now < 10 ? '0' : '') + now")
            // A point stands for the comma between thousands.
            ComplicationKind.STEPS -> line("    return String(now || 0)" + if (element.grouped) ".replace(/(\\d)(?=(\\d{3})+\$)/g, '\$1.')" else "")
            else -> line("    return String(now || 0)${if (set.unit != null) " + 'u'" else ""}")
        }
        line("  }")
        val places = when (kind) { ComplicationKind.STEPS -> if (element.grouped) 7 else 6; ComplicationKind.DAY -> 2; ComplicationKind.CALORIES, ComplicationKind.TEMPERATURE, ComplicationKind.DISTANCE, ComplicationKind.MILES -> 5; else -> 4 }
        val screen = "x: 0, y: 0, w: ${spec.screenSize}, h: ${spec.screenSize}"
        line("  const ${id}Parts = ${(0 until places).joinToString(", ", "[", "]")}.map(() => hmUI.createWidget(hmUI.widget.IMG, { $screen, src: '$BLANK.png', show_level: NORMAL }))")
        line("  const $id = { setProperty: (property, value) => ${id}Parts.forEach(part => part.setProperty(property, value)) }")
        line("  const ${id}Write = () => {")
        line("    const signs = ${id}Text().split('').map(letter => ${id}Signs[letter]).filter(sign => sign)")
        line("    const total = signs.reduce((sum, sign) => sum + sign.width, 0)")
        val half = element.box.w / 2.0
        line("    let along = ${when (element.align) { Align.LEFT -> "-$half"; Align.CENTER -> "-total / 2"; Align.RIGHT -> "$half - total" }}")
        line("    ${id}Parts.forEach((part, i) => {")
        line("      const sign = signs[i]")
        line("      if (!sign) { part.setProperty(hmUI.prop.MORE, { $screen, pos_x: 0, pos_y: 0, center_x: ${curve.centerX}, center_y: ${curve.centerY}, angle: 0, src: '$BLANK.png' }) }")
        line("      else {")
        // Degrees for each pixel along the circle.
        val turn = "%.5f".format(java.util.Locale.ROOT, 180 / Math.PI / radius)
        line("        const angle = ${"%.2f".format(java.util.Locale.ROOT, curve.turn(element.box))} ${if (curve.inward) "-" else "+"} (along + sign.width / 2) * $turn")
        line("        part.setProperty(hmUI.prop.MORE, { $screen, pos_x: sign.x, pos_y: sign.y, center_x: ${curve.centerX}, center_y: ${curve.centerY}, angle: angle, src: sign.src })")
        line("        along += sign.width")
        line("      }")
        line("    })")
        line("  }")
        line("  ${id}Write()")
        val event = when (kind) { ComplicationKind.HEART_RATE -> "${id}Source.event.LAST"; ComplicationKind.DAY -> "${id}Source.event.DAYCHANGE"; else -> "hmSensor.event.CHANGE" }
        line("  ${id}Source && ${id}Source.addEventListener && ${id}Source.addEventListener($event, ${id}Write)")
        widget("WIDGET_DELEGATE", "resume_call: ${id}Write")
    }

    private fun sampleWidth(element: TextElement, kind: ComplicationKind, set: GlyphSet): Int {
        val sample = if (element.wholeNumber) element.sample.substringBefore('.') else element.sample
        return sample.sumOf { c -> if (c.isDigit()) set.digits.first().width else if (c in ".:") set.colon?.width ?: 0 else 0 } + (set.unit?.width ?: 0)
    }

    /** Keeps the caption right before a number that is centered or keeps to the right, and so starts elsewhere when it gets longer. */
    private fun StringBuilder.fronts(texts: List<TextElement>, assets: FaceAssets) {
        for (text in texts) {
            val set = glyphsFor(text, assets)
            val front = set.front?.width ?: continue
            if (text.align == Align.LEFT) continue
            val distance = "((${text.id}Sensor && ${text.id}Sensor.current || 0) / ${perUnit(text)}).toFixed(${if (text.wholeNumber) 0 else 1})"
            val (sensor, value) = when (text.kind) {
                ComplicationKind.BATTERY -> "BATTERY" to "current"
                ComplicationKind.STEPS -> "STEP" to "current"
                ComplicationKind.CALORIES -> "CALORIE" to "current"
                ComplicationKind.HEART_RATE -> "HEART" to "last"
                ComplicationKind.DISTANCE, ComplicationKind.MILES -> "DISTANCE" to "current"
                else -> continue
            }
            val away = text.kind == ComplicationKind.DISTANCE || text.kind == ComplicationKind.MILES
            val digit = set.digits.first().width
            line("  const ${text.id}Sensor = hmSensor.createSensor(hmSensor.id.$sensor)")
            line("  const ${text.id}Place = () => {")
            line("    const value = ${if (away) distance else "String(${text.id}Sensor && ${text.id}Sensor.$value || 0)"}")
            line("    let width = value.replace('.', '').length * $digit + ${set.unit?.width ?: 0}")
            if (away && !text.wholeNumber) line("    width += ${set.colon?.width ?: 0}")
            if (text.kind == ComplicationKind.HEART_RATE) line("    if (value === '0') width = ${set.noData?.width ?: digit}")
            val x = if (text.align == Align.RIGHT) "${text.box.x + text.box.w - front} - width" else "Math.round(${text.box.centerX} - (width + $front) / 2)"
            line("    ${text.id}Front.setProperty(hmUI.prop.X, $x)")
            line("  }")
            line("  ${text.id}Place()")
            val event = if (text.kind == ComplicationKind.HEART_RATE) "${text.id}Sensor.event.LAST" else "hmSensor.event.CHANGE"
            line("  ${text.id}Sensor && ${text.id}Sensor.addEventListener && ${text.id}Sensor.addEventListener($event, ${text.id}Place)")
            widget("WIDGET_DELEGATE", "resume_call: ${text.id}Place")
        }
    }

    private fun perUnit(text: TextElement) = if (text.kind == ComplicationKind.MILES) "1609.344" else "1000"

    /** In a text from the script, the letter u stands for the picture with the unit. */
    private val TextElement.behind get() = if (!hasCaption || captionStyle.before) "" else " + 'u'"

    /** By hand, because the watch itself only offers one unit, that of its settings. */
    private fun StringBuilder.distances(texts: List<TextElement>) {
        val shown = texts.filter { it.curve == null && (it.kind == ComplicationKind.DISTANCE || it.kind == ComplicationKind.MILES) }
        if (shown.isEmpty()) return
        line("  const walked = hmSensor.createSensor(hmSensor.id.DISTANCE)")
        line("  const measure = () => {")
        for (text in shown) {
            line("    ${text.id}.setProperty(hmUI.prop.TEXT, ((walked.current || 0) / ${perUnit(text)}).toFixed(${if (text.wholeNumber) 0 else 1})${text.behind})")
        }
        line("  }")
        line("  measure()")
        line("  walked.addEventListener && walked.addEventListener(hmSensor.event.CHANGE, measure)")
        widget("WIDGET_DELEGATE", "resume_call: measure")
    }

    /** In the unit chosen for the face. Without a temperature or a unit from the watch, the watch's own text stays. */
    private fun StringBuilder.temperatures(layout: WatchfaceLayout) {
        val shown = layout.texts.filter { it.kind?.isTemperature == true && it.curve == null }
        if (shown.isEmpty()) return
        line("  const sky = hmSensor.createSensor(hmSensor.id.WEATHER)")
        line("  const degrees = () => {")
        line("    const unit = hmSetting.getTemperatureUnit ? hmSetting.getTemperatureUnit() : null") // 1 is Fahrenheit
        line("    const known = value => typeof unit === 'number' && value !== null && value !== undefined && value !== '' && !isNaN(value)")
        if (shown.any { it.kind != ComplicationKind.TEMPERATURE }) {
            line("    const forecast = sky && sky.getForecastWeather ? sky.getForecastWeather() : null")
            line("    const today = forecast && forecast.forecastData && forecast.forecastData.data && forecast.forecastData.data[0] || {}")
        }
        for (text in shown) {
            val now = "now_${text.id}"
            val converted = if (text.fahrenheit) "$now * 9 / 5 + 32" else "($now - 32) * 5 / 9"
            line("    const $now = ${when (text.kind) { ComplicationKind.HIGH -> "today.high"; ComplicationKind.LOW -> "today.low"; else -> "sky ? sky.current : null" }}")
            line("    const swap_${text.id} = known($now) && unit ${if (text.fahrenheit) "!==" else "==="} 1")
            line("    if (swap_${text.id}) ${text.id}Converted.setProperty(hmUI.prop.TEXT, Math.round($converted) + 'u')")
            val on = if (layout.ownerOf(text.id) != null) " && showing.${text.id}" else ""
            line("    ${text.id}Converted.setProperty(hmUI.prop.VISIBLE, swap_${text.id}$on)")
            line("    ${text.id}.setProperty(hmUI.prop.VISIBLE, !swap_${text.id}$on)")
        }
        line("  }")
        line("  degrees()")
        line("  sky && sky.addEventListener && sky.addEventListener(hmSensor.event.CHANGE, degrees)")
        widget("WIDGET_DELEGATE", "resume_call: degrees")
    }

    /** The time elsewhere, from a list of when its clocks change. */
    private fun StringBuilder.secondTimes(texts: List<TextElement>) {
        val shown = texts.filter { it.kind == ComplicationKind.SECOND_TIME }
        if (shown.isEmpty()) return
        line("  const world = hmSensor.createSensor(hmSensor.id.TIME)")
        line("  const abroad = offsets => {")
        line("    const seconds = Math.floor(world.utc / 1000)")
        line("    let offset = 0")
        line("    offsets.forEach(o => { if (seconds >= o[0]) offset = o[1] })")
        line("    const minutes = ((Math.floor(seconds / 60) + offset) % 1440 + 1440) % 1440")
        line("    const hour = Math.floor(minutes / 60)")
        line("    const pad = n => (n < 10 ? '0' : '') + n")
        line("    return pad(hmSetting.getTimeFormat() === 0 ? hour % 12 || 12 : hour) + '.' + pad(minutes % 60)") // the point is drawn as a colon
        line("  }")
        for (text in shown) {
            line("  const zone_${text.id} = ${City.offsets(text.zone ?: City.UTC.zone).joinToString(", ", "[", "]") { (from, offset) -> "[$from, $offset]" }}")
        }
        line("  const travel = () => {")
        for (text in shown) line("    ${text.id}.setProperty(hmUI.prop.TEXT, abroad(zone_${text.id})${text.behind})")
        line("  }")
        line("  travel()")
        line("  world.addEventListener && world.addEventListener(world.event.MINUTEEND, travel)")
        widget("WIDGET_DELEGATE", "resume_call: travel")
    }

    /** Only shows while the watch uses the 12-hour clock. */
    private fun StringBuilder.amPm(element: TextElement, set: GlyphSet, shift: Int, named: Boolean) {
        if (shift == 0) return amPm(element, set, 0, "${element.id}Widget".takeIf { named })
        amPm(element, set, 0, "wide_${element.id}")
        amPm(element, set, shift, "narrow_${element.id}") // [fit] shows one of them
    }

    private fun StringBuilder.amPm(element: TextElement, set: GlyphSet, shift: Int, name: String?) {
        val word = set.words.first()
        val x = element.startOf(word.width) + shift
        val y = element.box.centerY - word.height / 2
        widget(
            "IMG_TIME",
            *listOf("am", "pm").flatMapIndexed { i, half ->
                listOf("${half}_x: $x", "${half}_y: $y") + listOf("sc", "tc", "en").map { "${half}_${it}_path: '${element.id}_word_$i.png'" }
            }.toTypedArray(),
            "show_level: NORMAL", name = name,
        )
    }

    private fun StringBuilder.secondsOf(element: TextElement, set: GlyphSet, shift: Int, named: Boolean) {
        val digit = set.digits.first()
        fun make(shift: Int, name: String?) = widget(
            "IMG_TIME",
            "second_zero: 1", "second_startX: ${element.startOf(digit.width * 2) + shift}", "second_startY: ${element.box.centerY - digit.height / 2}",
            "second_array: ${files(element.id, 10)}", "second_space: 0", "second_align: hmUI.align.LEFT", "show_level: NORMAL", name = name,
        )
        if (shift == 0) return make(0, "${element.id}Widget".takeIf { named })
        make(0, "wide_${element.id}")
        make(shift, "narrow_${element.id}") // [fit] shows one of them
    }

    /** A date written out. The watch only knows places for each part of it, so the script puts them beside each other. */
    private fun StringBuilder.date(element: TextElement, set: GlyphSet) {
        val id = element.id
        val parts = DatePattern(element.pattern).parts
        if (parts.isEmpty()) return
        val height = set.parts.first().first().height
        line("  const ${id}Time = hmSensor.createSensor(hmSensor.id.TIME)")
        line("  const ${id}Widths = ${set.parts.joinToString(", ", "[", "]") { words -> words.joinToString(", ", "[", "]") { "${it.width}" } }}")
        val now = parts.joinToString(", ", "[", "]") { part ->
            when (part.token[0]) {
                'E' -> "${id}Time.week - 1"
                'M' -> "${id}Time.month - 1"
                'y' -> "Math.max(0, Math.min(${part.words.size - 1}, ${id}Time.year - ${DatePattern.FIRST_YEAR}))"
                else -> "${id}Time.day - 1"
            }
        }
        line("  const ${id}Places = () => {")
        line("    const now = $now")
        line("    const widths = now.map((word, part) => ${id}Widths[part][word])")
        line("    const total = widths.reduce((sum, width) => sum + width, 0)")
        val start = when (element.align) {
            Align.LEFT -> "${element.box.x}"
            Align.CENTER -> "Math.round(${element.box.centerX} - total / 2)"
            Align.RIGHT -> "${element.box.x + element.box.w} - total"
        }
        line("    let x = $start")
        line("    return now.map((word, part) => {")
        line("      const place = { x: x, y: ${element.box.centerY - height / 2}, w: widths[part], h: $height, src: '${id}_' + part + '_' + word + '.png' }")
        line("      x += widths[part]")
        line("      return place")
        line("    })")
        line("  }")
        // Made in the right place already, so that only midnight needs a change.
        line("  const ${id}Parts = ${id}Places().map(p => hmUI.createWidget(hmUI.widget.IMG, { x: p.x, y: p.y, w: p.w, h: p.h, src: p.src, show_level: NORMAL }))")
        line("  const $id = { setProperty: (property, value) => ${id}Parts.forEach(part => part.setProperty(property, value)) }")
        line("  const ${id}Write = () => ${id}Places().forEach((place, part) => ${id}Parts[part].setProperty(hmUI.prop.MORE, place))")
        line("  ${id}Time.addEventListener && ${id}Time.addEventListener(${id}Time.event.DAYCHANGE, ${id}Write)")
        widget("WIDGET_DELEGATE", "resume_call: ${id}Write")
    }

    /** The watch has no number of the week, so the script counts it. See [DatePattern.week]. */
    private fun StringBuilder.weeks(texts: List<TextElement>) {
        val text = texts.firstOrNull { it.kind == ComplicationKind.WEEK } ?: return
        line("  const year = hmSensor.createSensor(hmSensor.id.TIME)")
        line("  const count = () => {")
        line("    const day = Date.UTC(year.year, year.month - 1, year.day) / 86400000")
        if (text.weekFromSunday) {
            line("    const first = Date.UTC(year.year, 0, 1) / 86400000")
            line("    const number = Math.floor((day - first + ((year.week - day + first) % 7 + 7) % 7) / 7) + 1")
        } else {
            line("    const thursday = day + 4 - year.week")
            line("    const number = Math.floor((thursday - Date.UTC(new Date(thursday * 86400000).getUTCFullYear(), 0, 1) / 86400000) / 7) + 1")
        }
        line("    ${text.id}.setProperty(hmUI.prop.TEXT, String(number)${text.behind})")
        line("  }")
        line("  count()")
        line("  year.addEventListener && year.addEventListener(year.event.DAYCHANGE, count)")
        widget("WIDGET_DELEGATE", "resume_call: count")
    }

    private fun StringBuilder.day(element: TextElement, set: GlyphSet, named: Boolean) {
        val digit = set.digits.first()
        val digits = files(element.id, 10)
        widget(
            "IMG_DATE",
            "day_startX: ${element.startOf(digit.width * 2)}", "day_startY: ${element.box.centerY - digit.height / 2}",
            "day_sc_array: $digits", "day_tc_array: $digits", "day_en_array: $digits",
            "day_zero: 1", "day_space: 0", "day_align: hmUI.align.LEFT", "day_is_character: false", "show_level: NORMAL", name = "${element.id}Widget".takeIf { named },
        )
    }

    private fun StringBuilder.month(element: TextElement, set: GlyphSet, named: Boolean) {
        val word = set.words.first()
        val names = files("${element.id}_word", 12)
        widget(
            "IMG_DATE",
            "month_startX: ${element.startOf(word.width)}", "month_startY: ${element.box.centerY - word.height / 2}",
            "month_sc_array: $names", "month_tc_array: $names", "month_en_array: $names",
            "month_is_character: true", "show_level: NORMAL", name = "${element.id}Widget".takeIf { named },
        )
    }

    private fun StringBuilder.weekday(element: TextElement, set: GlyphSet, named: Boolean) {
        val word = set.words.first()
        val names = files("${element.id}_word", 7)
        widget(
            "IMG_WEEK",
            "x: ${element.startOf(word.width)}", "y: ${element.box.centerY - word.height / 2}",
            "week_en: $names", "week_tc: $names", "week_sc: $names", "show_level: NORMAL", name = "${element.id}Widget".takeIf { named },
        )
    }

    private fun StringBuilder.hand(name: String, hands: AnalogHands, sprite: HandSprite, level: String, suffix: String, id: String?) {
        widget(
            "TIME_POINTER",
            "${name}_centerX: ${hands.centerX}", "${name}_centerY: ${hands.centerY}",
            "${name}_posX: ${sprite.pivotX}", "${name}_posY: ${sprite.pivotY}",
            "${name}_path: 'hand_$name$suffix.png'", "show_level: $level", name = id,
        )
    }

    private fun files(prefix: String, count: Int) = (0 until count).joinToString(", ", "[", "]") { "'${prefix}_$it.png'" }

    private fun StringBuilder.line(text: String) { append(text).append('\n') }

    private fun StringBuilder.widget(type: String, vararg options: String, name: String? = null) {
        line("  ${if (name == null) "" else "const $name = "}hmUI.createWidget(hmUI.widget.$type, {")
        options.forEach { line("    $it,") }
        line("  })")
    }

    /** Loader code every bundled script carries; the watch runtime expects these names. */
    private fun wrap(body: String): String = """
        |try {
        |(() => {
        |const __${'$'}${'$'}app${'$'}${'$'}__ = __${'$'}${'$'}hmAppManager${'$'}${'$'}__.currentApp;
        |$body
        |})();
        |} catch (e) {
        |  console.log('Mini Program Error', e);
        |  e && e.stack && e.stack.split(/\n/).forEach(i => console.log('error stack', i));
        |}
        |""".trimMargin()

    companion object {
        const val TARGET = "default"
        private const val BACKGROUND = "bg"
        private const val HEAD = "head"
        private const val BLANK = "blank"
        /** Their widgets only get a name when they need one. A curved day has a name of its own. */
        private val UNNAMED = setOf(ComplicationKind.DAY, ComplicationKind.MONTH, ComplicationKind.WEEKDAY, ComplicationKind.AM_PM, ComplicationKind.SECONDS)
        private const val FLIPPED = "_flipped"
        private const val APP_BODY = "  globalData: {},\n  onCreate() {},\n  onDestroy() {}"

        /** Stable per-face id, so re-installing an edited face replaces the old one. */
        fun appIdFor(projectKey: String): Int = 7_000_000 + (projectKey.hashCode().toLong() and 0xFFFFFFFFL).mod(2_000_000L).toInt()

        fun quote(value: String): String = buildString {
            append('"')
            for (c in value) when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
            append('"')
        }
    }
}

/** Where the parts of "10:09" go. Shared by the script and the preview so they always agree. */
data class ClockPlacement(val hourX: Int, val colonX: Int, val minuteX: Int, val y: Int) {
    companion object {
        /** [single] is for hours of one digit, which take the second of the two places. */
        fun of(element: TextElement, set: GlyphSet, single: Boolean): ClockPlacement {
            val digit = set.digits.first()
            val colon = set.colon?.width ?: 0
            // Without the minutes when these stand elsewhere.
            val rest = if (element.kind == null) digit.width * 2 + colon else 0
            val left = if (single) element.startOf(digit.width + rest) - digit.width else element.startOf(digit.width * 2 + rest)
            return ClockPlacement(left, left + digit.width * 2, left + digit.width * 2 + colon, element.box.centerY - digit.height / 2)
        }

        /**
         * How far [element] moves at hours of one digit: AM, PM and the seconds stay as close to the time as they are at other hours,
         * and between the digits when they are drawn at the colon.
         */
        fun shift(layout: WatchfaceLayout, assets: FaceAssets, element: TextElement): Int {
            val clock = layout.texts.firstOrNull { it.kind == null } ?: return 0
            if (element.kind != ComplicationKind.AM_PM && element.kind != ComplicationKind.SECONDS || clock.leadingZero) return 0
            if (element.box.centerY !in clock.box.y..clock.box.y + clock.box.h) return 0
            val set = assets.glyphs[clock.id] ?: return 0
            val wide = of(clock, set, single = false)
            val narrow = of(clock, set, single = true)
            val near = clock.box.h * 3 / 5
            if (clock.box.x - element.box.x - element.box.w in -near / 4..near) return narrow.hourX + set.digits.first().width - wide.hourX
            if (element.box.x - clock.box.x - clock.box.w in -near / 4..near) return narrow.minuteX - wide.minuteX
            val word = assets.glyphs[element.id]?.words?.firstOrNull() ?: return 0
            val half = (set.colon?.width ?: 0) / 2
            val center = element.startOf(word.width) + word.width / 2
            if (wide == narrow || abs(center - wide.colonX - half) > set.digits.first().width) return 0
            return narrow.colonX + half - center
        }
    }
}

package dev.faceforge.app

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import dev.faceforge.core.City
import dev.faceforge.core.ComplicationKind
import dev.faceforge.core.FaceAssets
import dev.faceforge.core.GifReader
import dev.faceforge.core.MeterShape
import dev.faceforge.core.PreviewRenderer
import dev.faceforge.core.WatchfaceLayout
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** Fast forward goes once around the dial, 12 hours, in 24 seconds. */
private const val FAST = 12 * 3600 / 24

/** What the clock shows. [second] is apart from [time], because in fast forward the real one would only flicker. */
private class Moment(val time: LocalDateTime, val second: Float, /** Seconds since the preview opened, for GIFs. */ val running: Float)

/** A made face that can show any time. Values other than the time and date are samples. */
class LiveFace(private val layout: WatchfaceLayout, private val assets: FaceAssets) {
    private val parts = EditorParts.of(layout, assets)
    private val clips = layout.images.map { it.clip }.distinct().associateWith { clip -> clip.frames.map { it.toBitmap().asImageBitmap() } }
    val moves = parts.motion != null || layout.images.any { it.clip.moves }

    val hasTargets = layout.targets.isNotEmpty()

    /** What a tap leads to: the values that show then, and words that say what the watch does. */
    class Tap(val shown: Map<String, String>, val says: String?)

    /** At a point of the screen, from 0 to 1. As on the watch, what opens an app lies on top. */
    fun tapped(x: Float, y: Float, shown: Map<String, String>): Tap {
        val size = assets.background.width
        val hit = layout.showing(shown).targets.filter { it.holds((x * size).toInt(), (y * size).toInt()) }
        hit.lastOrNull { it.app != null }?.let { return Tap(shown, it.label) }
        val cycle = hit.lastOrNull() ?: return Tap(shown, null)
        val next = layout.next(cycle, shown)
        return Tap(next, layout.current(cycle, next)?.let { "Shows ${it.label}" })
    }

    fun outline(scope: DrawScope, shown: Map<String, String>, measurer: TextMeasurer, labelSize: TextUnit) =
        with(scope) { drawTargets(layout.showing(shown), null, size.width / assets.background.width, measurer, labelSize) }

    /** The last picture made for each part, with what it says. */
    private val made = HashMap<String, Pair<Any, EditorParts.Piece?>>()

    private fun piece(id: String, says: Any, make: () -> EditorParts.Piece?): EditorParts.Piece? =
        (made[id]?.takeIf { it.first == says } ?: (says to make()).also { made[id] = it }).second

    fun draw(scope: DrawScope, time: LocalDateTime, second: Float, running: Float, twelveHours: Boolean, shown: Map<String, String>) {
        val hour = if (twelveHours) (time.hour + 11) % 12 + 1 else time.hour
        val pieces = parts.pieces.toMutableMap()
        fun put(id: String, says: Any, make: () -> EditorParts.Piece?) { piece(id, says, make)?.let { pieces[id] = it } }
        for (text in layout.texts) {
            val says: Any = when (text.kind) {
                null, ComplicationKind.HOUR, ComplicationKind.MINUTE -> hour * 60 + time.minute
                ComplicationKind.DAY, ComplicationKind.MONTH, ComplicationKind.WEEKDAY, ComplicationKind.DATE, ComplicationKind.WEEK -> time.toLocalDate()
                ComplicationKind.SECONDS -> second.toInt() to (hour < 10)
                ComplicationKind.AM_PM -> time.hour / 12 to (hour < 10)
                ComplicationKind.SECOND_TIME -> time.hour * 60 + time.minute
                else -> continue
            }
            val value = when (text.kind) {
                ComplicationKind.SECONDS -> "%02d".format(Locale.ROOT, second.toInt())
                ComplicationKind.AM_PM -> if (time.hour < 12) "AM" else "PM"
                ComplicationKind.SECOND_TIME -> time.atZone(ZoneId.systemDefault()).withZoneSameInstant(ZoneId.of(text.zone ?: City.UTC.zone))
                    .let { "%02d:%02d".format(Locale.ROOT, if (twelveHours) (it.hour + 11) % 12 + 1 else it.hour, it.minute) }
                else -> null
            }
            put(text.id, says) { PreviewRenderer.text(text, assets, hour, time.minute, time.toLocalDate(), value, layout)?.piece(text.box.x, text.box.y) }
        }
        for (meter in layout.meters) if (meter.kind == null && (meter.shape as? MeterShape.Arc)?.stripes != 0) {
            put(meter.id, second.toInt()) { PreviewRenderer.meter(meter, assets, second.toInt())?.piece() }
        }
        val minutes = time.minute + time.second / 60.0
        val turned = layout.showing(shown).copy(
            hands = layout.hands?.let {
                it.copy(
                    hour = it.hour?.copy(angle = (time.hour % 12 + minutes / 60) * 30),
                    minute = it.minute?.copy(angle = minutes * 6),
                    second = it.second?.copy(angle = second * 6.0),
                )
            },
        )
        with(scope) { drawParts(turned, parts, running, size.width / assets.background.width, pieces, second, layout.flippedAt(time.hour)) { clips.getValue(it) } }
    }
}

/** The time now, or running ahead from it while [fast]. */
@Composable
private fun rememberMoment(fast: Boolean, moves: Boolean): State<Moment> {
    val opened = remember { System.nanoTime() }
    fun running() = (System.nanoTime() - opened) / 1e9f
    fun now() = LocalDateTime.now().let { Moment(it, it.second.toFloat(), running()) }
    return produceState(remember { now() }, fast, moves) {
        if (fast) {
            val from = LocalDateTime.now()
            val start = withFrameNanos { it }
            while (true) withFrameNanos { frame ->
                val passed = frame - start
                value = Moment(from.plusNanos(passed * FAST), ((from.second + passed / 1e9 * 60) % 60).toFloat(), running())
            }
        }
        while (true) {
            value = now()
            val untilNext = 1000L - value.time.nano / 1_000_000
            delay(if (moves) minOf(untilNext, 1000L / GifReader.MAX_FPS) else untilNext)
        }
    }
}

/** A face in its watch at the current time, with a button that turns the hands quickly around the clock. A tap does what it will on the watch; while [testing], the places for that are outlined. */
@Composable
fun ColumnScope.LivePicture(face: LiveFace, modifier: Modifier, testing: Boolean = false) {
    var fast by remember(face) { mutableStateOf(false) }
    var shown by remember(face) { mutableStateOf(emptyMap<String, String>()) }
    var says by remember(face) { mutableStateOf(if (testing && face.hasTargets) "Tap an outlined area" else null) }
    var outlined by remember(face) { mutableStateOf(testing) }
    val measurer = rememberTextMeasurer()
    val labelSize = MaterialTheme.typography.labelSmall.fontSize
    val moment = rememberMoment(fast, face.moves)
    val twelveHours = !DateFormat.is24HourFormat(LocalContext.current)
    WatchPicture(null, modifier) {
        Canvas(Modifier.fillMaxSize().pointerInput(face) { detectTapGestures { p ->
            val tap = face.tapped(p.x / size.width, p.y / size.height, shown)
            shown = tap.shown
            tap.says?.let { says = it }
        } }.semantics { contentDescription = "Preview of the watch face" }) {
            moment.value.let { face.draw(this, it.time, it.second, it.running, twelveHours, shown) }
            if (outlined && face.hasTargets) face.outline(this, shown, measurer, labelSize)
        }
    }
    says?.let { Text(it, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium) }
    Row(Modifier.align(Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        OutlinedButton(onClick = { fast = !fast }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
            Icon(painterResource(if (fast) R.drawable.ic_stop else R.drawable.ic_fast_forward), null, Modifier.size(ButtonDefaults.IconSize))
            Text(if (fast) "Stop" else "Fast forward", Modifier.padding(start = 8.dp))
        }
        if (face.hasTargets) FilterChip(outlined, { outlined = !outlined }, { Text("Tap areas") })
    }
}

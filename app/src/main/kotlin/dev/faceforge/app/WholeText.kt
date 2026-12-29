package dev.faceforge.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified

/**
 * The only text the app should use, in place of Material's own: it never breaks a word. Text that does not fit gets
 * smaller first, and after that loses whole words at its end.
 */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
) {
    val measurer = rememberTextMeasurer(0)
    var fit by remember(text, style, maxLines) { mutableStateOf(Fit(text, 1f, Constraints.Infinity)) }
    var settled by remember(text, style, maxLines) { mutableStateOf(false) }
    val shown = fit
    androidx.compose.material3.Text(
        fit.text, modifier.drawWithContent { if (settled) drawContent() }, color, style = style.scaled(fit.scale), textAlign = textAlign,
        overflow = TextOverflow.Clip, maxLines = maxLines, minLines = minLines,
        onTextLayout = { result ->
            // The room can change while the text stays, such as when a back arrow appears beside a title.
            val width = result.layoutInput.constraints.maxWidth
            val changed = fit.width != width && (!result.isWhole() || fit.text != text || fit.scale < 1f)
            if (changed) fit = fit(measurer, text, style, maxLines, width)
            // What is on screen already is not laid out again, so nothing else would make it visible.
            settled = !changed || (fit.text == shown.text && fit.scale == shown.scale)
        },
    )
}

private data class Fit(val text: String, val scale: Float, /** What it was made to fit. */ val width: Int)

private fun fit(measurer: TextMeasurer, text: String, style: TextStyle, maxLines: Int, width: Int): Fit {
    fun works(shown: String, scale: Float) =
        measurer.measure(AnnotatedString(shown), style.scaled(scale), maxLines = maxLines, constraints = Constraints(maxWidth = width)).isWhole()
    fun shrunk(shown: String, least: Int) = (95 downTo least step 5).map { it / 100f }.firstOrNull { works(shown, it) }
    if (works(text, 1f)) return Fit(text, 1f, width)
    shrunk(text, 75)?.let { return Fit(text, it, width) }
    val words = text.split(' ')
    if (maxLines < Int.MAX_VALUE) for (count in words.size - 1 downTo 1) {
        val shorter = words.take(count).joinToString(" ") + "…"
        if (works(shorter, 0.75f)) return Fit(shorter, 0.75f, width)
    }
    return Fit(text, shrunk(text, 30) ?: 0.3f, width) // one very long word
}

/** Keeps the height of the lines, so cards beside each other stay equally tall. */
private fun TextStyle.scaled(scale: Float) = if (scale == 1f || !fontSize.isSpecified) this else copy(fontSize = fontSize * scale)

private fun TextLayoutResult.isWhole(): Boolean {
    if (multiParagraph.didExceedMaxLines) return false
    val text = layoutInput.text.text
    return (0 until lineCount - 1).none { line ->
        val next = getLineEnd(line)
        next in 1 until text.length && text[next - 1].isLetterOrDigit() && text[next].isLetterOrDigit()
    }
}

/** Chips on one line that scrolls. It reaches past the page margin of [edge] to the side of the screen, so nothing is cut off before it. */
@Composable
fun ChipRow(edge: Dp = 16.dp, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.layout { measurable, constraints ->
            val extra = edge.roundToPx() * 2
            val row = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra))
            layout(constraints.maxWidth, row.height) { row.place(-extra / 2, 0) }
        }.horizontalScroll(rememberScrollState()).padding(horizontal = edge),
        horizontalArrangement = Arrangement.spacedBy(8.dp), content = content,
    )
}

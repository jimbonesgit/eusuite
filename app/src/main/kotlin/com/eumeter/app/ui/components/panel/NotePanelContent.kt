package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.gesture.PanelGestureEvent
import com.eumeter.app.ui.gesture.panelGestures
import com.eumeter.app.ui.screens.note.HR_LINE
import com.eumeter.app.ui.screens.note.NUMBERED_LINE
import com.eumeter.app.ui.screens.note.QUOTE_LINE
import com.eumeter.app.ui.screens.note.TASK_LINE
import com.eumeter.app.ui.screens.note.BULLET_LINE
import com.eumeter.app.ui.screens.note.isTaskChecked
import com.eumeter.app.ui.screens.note.renderInlineSpans
import com.eumeter.app.ui.util.completeColor
import com.eumeter.app.ui.util.contrastingContentColor
import com.eumeter.app.ui.util.label
import org.json.JSONObject

@Composable
fun NotePanelContent(
    metric: Metric,
    latestEntry: MetricEntry?,
    onOpenNote: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val surfaceColor = metric.completeColor()
    val contentColor = contrastingContentColor(surfaceColor)

    // "Show note preview" — the NOTE analogue of showValue on other metrics.
    val showPreview = remember(metric.config) {
        runCatching { JSONObject(metric.config ?: "{}").optBoolean("showValue", true) }
            .getOrDefault(true)
    }
    val previewLines = remember(latestEntry?.valueText, showPreview) {
        if (showPreview) parsePreview(latestEntry?.valueText) else emptyList()
    }

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .panelGestures(key = metric.id to "note") { event ->
                when (event) {
                    is PanelGestureEvent.Tap      -> onOpenNote()
                    is PanelGestureEvent.EditMode -> onLongPress()
                    else                          -> Unit
                }
            },
    ) {
        // Same scroll containment as compound panels: the note scrolls inside
        // its own tile, and leftover scroll never leaks to the home column.
        val scrollState = rememberScrollState()
        val noScrollPropagation = remember {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset = available
            }
        }
        Box(Modifier.fillMaxSize().nestedScroll(noScrollPropagation)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                // Metric name at top
                Text(
                    text     = metric.label(),
                    style    = MaterialTheme.typography.labelMedium,
                    color    = contentColor.copy(alpha = 0.75f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (previewLines.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    previewLines.forEach { line ->
                        when (line) {
                            is PreviewLine.Heading -> Text(
                                text       = line.text,
                                style      = if (line.big) MaterialTheme.typography.bodyMedium
                                             else MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color      = contentColor.copy(alpha = 0.9f),
                                modifier   = Modifier.padding(top = 3.dp, bottom = 1.dp),
                            )
                            is PreviewLine.CheckItem -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                            ) {
                                Text(
                                    text  = if (line.checked) "☑" else "☐",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = contentColor.copy(alpha = 0.85f),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text     = line.text,
                                    style    = MaterialTheme.typography.bodySmall,
                                    color    = contentColor.copy(alpha = if (line.checked) 0.5f else 0.85f),
                                )
                            }
                            is PreviewLine.Marked -> Row(
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                            ) {
                                Text(
                                    text  = line.marker,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = contentColor.copy(alpha = 0.85f),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text      = line.text,
                                    style     = MaterialTheme.typography.bodySmall,
                                    fontStyle = if (line.italic) FontStyle.Italic else null,
                                    color     = contentColor.copy(alpha = if (line.italic) 0.7f else 0.85f),
                                )
                            }
                            is PreviewLine.Rule -> HorizontalDivider(
                                color    = contentColor.copy(alpha = 0.3f),
                                modifier = Modifier.padding(vertical = 3.dp),
                            )
                            is PreviewLine.Plain -> Text(
                                text     = line.text,
                                style    = MaterialTheme.typography.bodySmall,
                                color    = contentColor.copy(alpha = 0.85f),
                                modifier = Modifier.padding(vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private sealed interface PreviewLine {
    data class Heading(val text: AnnotatedString, val big: Boolean) : PreviewLine
    data class CheckItem(val checked: Boolean, val text: AnnotatedString) : PreviewLine
    data class Marked(val marker: String, val text: AnnotatedString, val italic: Boolean = false) : PreviewLine
    data object Rule : PreviewLine
    data class Plain(val text: AnnotatedString) : PreviewLine
}

/**
 * The full document, one rendered row per non-blank line, in document order —
 * bullets get bullets, checkboxes get boxes, **bold** is bold. The tile
 * scrolls, so nothing needs to be sampled or capped anymore.
 * "## " page headings are tabs in the editor, not content; they are skipped.
 */
private fun parsePreview(markdown: String?): List<PreviewLine> {
    if (markdown.isNullOrBlank()) return emptyList()

    return markdown.lines()
        .filter { it.isNotBlank() }
        .filterNot { it.startsWith("## ") }
        .map { line ->
            val task = TASK_LINE.matchEntire(line)
            when {
                line.startsWith("# ")   -> PreviewLine.Heading(renderInlineSpans(line.removePrefix("# ").trim()), big = true)
                line.startsWith("### ") -> PreviewLine.Heading(renderInlineSpans(line.removePrefix("### ").trim()), big = false)
                task != null            -> PreviewLine.CheckItem(task.isTaskChecked(), renderInlineSpans(task.groupValues[3]))
                HR_LINE.matches(line)   -> PreviewLine.Rule
                BULLET_LINE.matches(line) -> PreviewLine.Marked(
                    "•", renderInlineSpans(BULLET_LINE.matchEntire(line)!!.groupValues[2]),
                )
                NUMBERED_LINE.matches(line) -> {
                    val m = NUMBERED_LINE.matchEntire(line)!!
                    PreviewLine.Marked("${m.groupValues[2]}.", renderInlineSpans(m.groupValues[3]))
                }
                QUOTE_LINE.matches(line) -> PreviewLine.Marked(
                    "▍", renderInlineSpans(QUOTE_LINE.matchEntire(line)!!.groupValues[1]), italic = true,
                )
                else -> PreviewLine.Plain(renderInlineSpans(line))
            }
        }
}

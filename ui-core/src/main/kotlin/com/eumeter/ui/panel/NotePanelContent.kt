package com.eumeter.ui.panel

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
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.note.HR_LINE
import com.eumeter.ui.note.NUMBERED_LINE
import com.eumeter.ui.note.QUOTE_LINE
import com.eumeter.ui.note.TASK_LINE
import com.eumeter.ui.note.BULLET_LINE
import com.eumeter.ui.note.isTaskChecked
import com.eumeter.ui.note.renderInlineSpans
import com.eumeter.ui.trackPanelOrigin
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import androidx.compose.ui.graphics.lerp as colorLerp
import com.eumeter.ui.util.label
import org.json.JSONObject

@Composable
fun NotePanelContent(
    metric: PanelMetric,
    latestEntry: PanelEntry?,
    displayConfig: String = "{}",
    goalSaturation: Float? = null,
    onOpenNote: () -> Unit,
    onLongPress: () -> Unit,
    onViewData : () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // Default colouration: unlit while the note is empty (nothing this
    // period), lit once it has content — a goal, when set, takes over with
    // the same continuous lerp every other panel uses. Users with their own
    // ideas can pin it always-lit or always-unlit in the metric's settings.
    val colourMode = remember(metric.config, metric.inputType) {
        runCatching { org.json.JSONObject(metric.config ?: "{}").optString("noteColourMode", "") }
            .getOrDefault("")
            .ifBlank {
                // To-do lists default to progress illumination — that's their point.
                if (metric.inputType == PanelInputType.TODO) "checkProgress" else "auto"
            }
    }
    val hasContent = latestEntry != null && !latestEntry.isReset &&
        !latestEntry.valueText.isNullOrBlank()
    // Checklist modes: markdown task lines ("- [ ]"/"- [x]") drive the
    // colour — done/total pair, or null when the current content has no
    // tasks (falls through to auto so an un-listed note isn't punished).
    val checklist: Pair<Int, Int>? = remember(latestEntry?.valueText, latestEntry?.isReset, colourMode) {
        if (colourMode != "checkDone" && colourMode != "checkProgress") null
        else {
            val tasks = (latestEntry?.takeIf { !it.isReset }?.valueText.orEmpty())
                .lines().mapNotNull { TASK_LINE.matchEntire(it) }
            if (tasks.isEmpty()) null
            else tasks.count { it.isTaskChecked() } to tasks.size
        }
    }
    // "length" mode: illumination follows how much is written this period —
    // dim while empty, fully lit at the configured character target.
    val lengthFrac: Float? = remember(latestEntry?.valueText, latestEntry?.isReset, colourMode, metric.config) {
        if (colourMode != "length") null
        else {
            val target = runCatching {
                JSONObject(metric.config ?: "{}").optInt("noteLengthFull", 500)
            }.getOrDefault(500).coerceAtLeast(1)
            val len = latestEntry?.takeIf { !it.isReset }?.valueText
                ?.lineSequence()
                // Page headings are structure (editor tabs), not writing.
                ?.filterNot { it.startsWith("## ") }
                ?.sumOf { it.trim().length } ?: 0
            (len.toFloat() / target).coerceIn(0f, 1f)
        }
    }
    val surfaceColor = when {
        colourMode == "lit"    -> metric.completeColor()
        colourMode == "unlit"  -> metric.incompleteColor()
        lengthFrac != null     ->
            colorLerp(metric.incompleteColor(), metric.completeColor(), lengthFrac)
        checklist != null && colourMode == "checkDone" ->
            // Bright the moment every box is ticked; unlit until then.
            if (checklist.first == checklist.second) metric.completeColor()
            else metric.incompleteColor()
        checklist != null && colourMode == "checkProgress" ->
            // Partial illumination by progress: 3 of 4 ticked = 75% lit.
            colorLerp(
                metric.incompleteColor(), metric.completeColor(),
                checklist.first.toFloat() / checklist.second,
            )
        goalSaturation != null -> colorLerp(metric.incompleteColor(), metric.completeColor(), goalSaturation)
        hasContent             -> metric.completeColor()
        else                   -> metric.incompleteColor()
    }
    val contentColor = contrastingContentColor(surfaceColor)

    // "Show note preview" — the NOTE analogue of showValue on other metrics.
    val showPreview = remember(metric.config) {
        runCatching { JSONObject(metric.config ?: "{}").optBoolean("showValue", true) }
            .getOrDefault(true)
    }
    // A RESET row is the cleared state, not content: its text (if any) is
    // the reset value, never the last period's writing. Everything else in
    // this panel already tests `isReset` — the preview did not, so a note
    // that had just rolled over still showed the previous period's text.
    val previewLines = remember(latestEntry?.valueText, latestEntry?.isReset, showPreview) {
        if (showPreview) parsePreview(latestEntry?.takeIf { !it.isReset }?.valueText)
        else emptyList()
    }

    // The editor GROWS out of this panel — record where it sits on screen.
    val panelOrigin = remember { com.eumeter.ui.PanelOrigin() }
    // Middle-click: the host decides what "aside" means (a new tab on the
    // desktop); with nothing injected the press is simply consumed.
    val altOpen = com.eumeter.ui.cabinet.LocalAltOpen.current
    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .trackPanelOrigin(panelOrigin)
            .panelGestures(key = metric.id to "note") { event ->
                when (event) {
                    is PanelGestureEvent.Tap      -> { panelOrigin.capture(); onOpenNote() }
                    is PanelGestureEvent.EditMode -> onLongPress()
                    is PanelGestureEvent.DoubleTap -> onViewData()
                    is PanelGestureEvent.AltOpen  -> altOpen?.invoke(com.eumeter.ui.cabinet.AltOpenTarget.Note(metric.id))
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
        // ONLY A TILE WITH MORE THAN IT SHOWS KEEPS THE SWIPE (Jim,
        // 2026-09-24). A note whose text fits — or that shows no preview —
        // took every swipe that landed on it and did nothing with it, so the
        // page would not scroll or turn there while every other panel let it.
        // maxValue is known after the first layout; until then (and whenever
        // it is 0) the swipe goes straight through to the page.
        val overflows = scrollState.maxValue > 0
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.fillMaxSize()
                .then(if (overflows) Modifier.nestedScroll(noScrollPropagation) else Modifier),
        ) {
            // A ONE-ROW TILE HOLDS ONE LINE of name: two were cut through at
            // the bottom edge (2026-10-31 screenshot, "detailed reports").
            val nameLines = if (maxHeight < 64.dp) 1 else 2
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState, enabled = overflows)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                // Metric name at top
                PanelName(
                    text     = metric.label(),
                    style    = MaterialTheme.typography.labelMedium,
                    displayConfig = displayConfig,
                    color    = contentColor.copy(alpha = 0.75f),
                    maxLines = nameLines,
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
 * How many lines a tile's preview renders, at most. Every preview line is
 * its own Text node — composed, measured, recorded and synced to the render
 * thread whether or not it is inside the tile's clip — and a several-page
 * standing note made thousands of them per tile, so a home with a few such
 * notes cost seconds per frame (the measured 1.8 s cold build on Jim's
 * phone was mostly this). Sixty lines is more than the tallest tile shows;
 * the tile still scrolls within them, and a tap opens the whole note.
 */
const val PREVIEW_MAX_LINES = 60

/**
 * The document's head, one rendered row per non-blank line, in document
 * order — bullets get bullets, checkboxes get boxes, **bold** is bold —
 * capped at [PREVIEW_MAX_LINES]; the tile scrolls within them.
 * "## " page headings are tabs in the editor, not content; they are skipped.
 */
private fun parsePreview(markdown: String?): List<PreviewLine> {
    if (markdown.isNullOrBlank()) return emptyList()

    return markdown.lineSequence()
        .filter { it.isNotBlank() }
        // "## " page headings are editor tabs, not content. A note whose
        // pages are all named but empty is an EMPTY note, and must render
        // as nothing at all — not as a run of blank rows that pushes the
        // panel open with dead space above the writing.
        .filterNot { it.trimEnd().startsWith("## ") }
        // A heading marker with no words after it ("# ", "### ") is an
        // empty optional title. It reserves a line and shows nothing —
        // exactly the dead space at the top of most note panels.
        .filterNot { line ->
            val t = line.trim()
            t.all { it == '#' } || (t.startsWith("#") && t.dropWhile { it == '#' }.isBlank())
        }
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
        .take(PREVIEW_MAX_LINES)
        .toList()
}

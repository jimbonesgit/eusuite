package com.eumeter.ui.panel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.note.TodoDocRow
import com.eumeter.ui.note.TodoHeadingRow
import com.eumeter.ui.note.TodoTaskRow
import com.eumeter.ui.note.TodoTextRow
import com.eumeter.ui.note.parseTodoRows
import com.eumeter.ui.trackPanelOrigin
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import androidx.compose.ui.graphics.lerp as colorLerp
import org.json.JSONObject

/**
 * A to-do list IS a to-do list from the very first glance: the WHOLE document
 * scrolls inside the tile in its own order — headings, notes, open tasks with
 * tappable tick circles, and done tasks shown as themselves (struck through,
 * tappable to un-tick) rather than a count. Tap anywhere else to open the
 * task editor.
 */
@Composable
fun TodoPanelContent(
    metric        : PanelMetric,
    latestEntry   : PanelEntry?,
    goalSaturation: Float? = null,
    onToggleTask  : (metricId: Long, lineIndex: Int) -> Unit,
    onOpenTodo    : () -> Unit,
    onLongPress   : () -> Unit,
    onViewData    : () -> Unit = {},
    modifier      : Modifier = Modifier,
) {
    val text  = latestEntry?.takeIf { !it.isReset }?.valueText.orEmpty()
    val rows: List<TodoDocRow> = remember(text) { parseTodoRows(text.lines()) }
    val tasks = rows.filterIsInstance<TodoTaskRow>()
    val done  = tasks.count { it.checked }

    // Colour: progress by default (a to-do list's point); modes overridable.
    val colourMode = remember(metric.config) {
        runCatching { JSONObject(metric.config ?: "{}").optString("noteColourMode", "") }
            .getOrDefault("").ifBlank { "checkProgress" }
    }
    val surfaceColor = when {
        colourMode == "lit"    -> metric.completeColor()
        colourMode == "unlit"  -> metric.incompleteColor()
        tasks.isNotEmpty() && colourMode == "checkDone" ->
            if (done == tasks.size) metric.completeColor() else metric.incompleteColor()
        tasks.isNotEmpty() && colourMode == "checkProgress" ->
            colorLerp(metric.incompleteColor(), metric.completeColor(), done.toFloat() / tasks.size)
        goalSaturation != null -> colorLerp(metric.incompleteColor(), metric.completeColor(), goalSaturation)
        else                   -> metric.incompleteColor()
    }
    val contentColor = contrastingContentColor(surfaceColor)

    // The editor GROWS out of this panel — record where it sits on screen.
    val panelOrigin = remember { com.eumeter.ui.PanelOrigin() }
    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .trackPanelOrigin(panelOrigin)
            .panelGestures(key = metric.id to "todo") { event ->
                when (event) {
                    is PanelGestureEvent.Tap       -> { panelOrigin.capture(); onOpenTodo() }
                    is PanelGestureEvent.DoubleTap -> onViewData()
                    is PanelGestureEvent.EditMode  -> onLongPress()
                    else                           -> Unit
                }
            },
    ) {
        // Same scroll containment as note panels: the list scrolls inside its
        // own tile, and leftover scroll never leaks to the home column.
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
        Box(
            Modifier.fillMaxSize()
                .then(if (overflows) Modifier.nestedScroll(noScrollPropagation) else Modifier),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState, enabled = overflows)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text     = metric.name,
                    style    = MaterialTheme.typography.labelMedium,
                    color    = contentColor.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                if (tasks.isEmpty()) {
                    Text(
                        text  = "No tasks yet — tap to add",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.6f),
                    )
                }
                // Rendered rows are capped like a note tile's preview lines
                // (see PREVIEW_MAX_LINES): every row is a node whether or not
                // the tile shows it. Progress above still counts every task.
                rows.take(PREVIEW_MAX_LINES).forEach { row ->
                    when (row) {
                        is TodoHeadingRow -> Text(
                            text       = row.text,
                            style      = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color      = contentColor.copy(alpha = 0.9f),
                            modifier   = Modifier.padding(top = 5.dp, bottom = 1.dp),
                        )
                        is TodoTextRow -> Text(
                            text  = row.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.65f),
                            modifier = Modifier.padding(vertical = 1.dp),
                        )
                        is TodoTaskRow -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier          = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp),
                        ) {
                            // ONLY the circle ticks; the label falls through to
                            // the tile tap (open the editor) like everything
                            // else — a tap on the words must never flip state.
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier         = Modifier
                                    .size(24.dp)
                                    .clickable { onToggleTask(metric.id, row.lineIndex) },
                            ) {
                                Icon(
                                    imageVector        = if (row.checked) Icons.Outlined.CheckCircle
                                                         else Icons.Outlined.Circle,
                                    contentDescription = if (row.checked) "Mark not done" else "Mark done",
                                    tint               = contentColor.copy(alpha = if (row.checked) 0.55f else 0.75f),
                                    modifier           = Modifier.size(16.dp),
                                )
                            }
                            Spacer(Modifier.size(4.dp))
                            Text(
                                text           = row.label,
                                style          = MaterialTheme.typography.bodySmall,
                                color          = contentColor.copy(alpha = if (row.checked) 0.55f else 1f),
                                textDecoration = if (row.checked) TextDecoration.LineThrough else null,
                                maxLines       = 2,
                                overflow       = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

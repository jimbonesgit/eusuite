package com.eumeter.ui.filesmanager

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuShapes
import com.eumeter.look.EuSort

/** What sits after the columns on each row: the rename's place (36), the star's (32) and the ⋮ (44), and the row's end (4). */
internal val ROW_TRAIL = 116.dp

/**
 * THE COLUMNS' HEADINGS (ListColumns): a click sorts by that column (again: the other way round), the arrow
 * shows which and which way; the line at a column's right edge drags it wider or narrower.
 * [lead]: the room before Name on each row (its padding and picture), so the headings stand over their columns.
 * [room]: what the window has for the columns together; past it the list scrolls sideways (BrowseList).
 */
@Composable
internal fun ColumnHeads(sort: EuSort<SortBy>, widths: Map<ListColumns.Col, Int>, drawn: ColumnsDrawn, room: Int, lead: Dp,
                         onSort: (ListColumns.Col) -> Unit,
                         /** While an edge is dragged: the widths as they are just now (the rows follow), and null once it is let go. */
                         onLive: (Map<ListColumns.Col, Int>?) -> Unit = {},
                         /** The pointer over an edge ([FilesHost.widthCursor]). */
                         cursor: androidx.compose.ui.input.pointer.PointerIcon? = null,
                         /** What a column is called here (Gathered.label). */
                         labelOf: (ListColumns.Col) -> String = { it.label },
                         /** What stands over the rows' circles: the one that ticks them all. */
                         tickAll: @Composable () -> Unit = {},
                         onWidths: (Map<ListColumns.Col, Int>) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // (a heading's words stand 8 dp in, as its column's do: Name's, which has no such margin, starts that much before it)
            Box(Modifier.width(TICK_GUTTER), contentAlignment = Alignment.Center) { tickAll() }
            Spacer(Modifier.width(lead - TICK_GUTTER - 8.dp))
            for (c in drawn.cols) {
                val on = sort.key == c.sort
                Row(Modifier.width(drawn.of(c).dp + if (c == ListColumns.Col.NAME) 8.dp else 0.dp).height(32.dp).clip(EuShapes.Small)
                    .clickable { onSort(c) }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(labelOf(c), style = MaterialTheme.typography.labelMedium, fontWeight = if (on) FontWeight.SemiBold else null,
                        color = if (on) MaterialTheme.colorScheme.onSurface else muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    if (on) Icon(if (sort.ascending) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
                        if (sort.ascending) "Sorted up" else "Sorted down", tint = muted, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                }
            }
        }
        // THE EDGES, over the headings: a press on one is the edge's alone (Jim, 2026-12-17: "there is cleraly one and only one
        // function intended"). Nothing under it sorts, and what is around it sees the press taken (BrowseContents' rubber band).
        var x = lead
        for (c in drawn.cols) {
            x += drawn.of(c).dp
            androidx.compose.runtime.key(c) {
                ColumnEdge(c, widths, room, drawn.cols, cursor, onLive, onWidths, Modifier.offset(x = x - 8.dp).width(16.dp).height(32.dp)) }
        }
    }
    HorizontalDivider()
}

/**
 * The right edge of column [c]: dragged, it goes where the pointer goes; a double click gives the columns at it their usual
 * widths back. It straddles the line, is lit under the pointer, and the pointer says it drags.
 */
@Composable
private fun ColumnEdge(c: ListColumns.Col, widths: Map<ListColumns.Col, Int>, room: Int, cols: List<ListColumns.Col>,
                       cursor: androidx.compose.ui.input.pointer.PointerIcon?, onLive: (Map<ListColumns.Col, Int>?) -> Unit,
                       onWidths: (Map<ListColumns.Col, Int>) -> Unit, modifier: Modifier) {
    val density = LocalDensity.current
    val now by rememberUpdatedState(widths)
    val keep by rememberUpdatedState(onWidths)
    val live by rememberUpdatedState(onLive)
    val over = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val lit by over.collectIsHoveredAsState()
    var held by remember { mutableStateOf(false) }
    Box(modifier.hoverable(over)
        .then(if (cursor != null) Modifier.pointerHoverIcon(cursor) else Modifier)
        .pointerInput(c, room, cols) {
            var upAt = 0L
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                // (the right button is nobody's here: it neither drags nor opens the folder's menu)
                down.consume()
                val start = now
                var moved = 0f
                var at: Map<ListColumns.Col, Int>? = null
                held = true
                try {
                    while (true) {
                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) { ch.consume(); break }
                        moved += ch.position.x - ch.previousPosition.x
                        ch.consume()
                        val d = with(density) { moved.toDp().value }.toInt()
                        if (at != null || kotlin.math.abs(d) >= 2) { at = ListColumns.resized(start, c, d, room, cols); live(at) }
                    }
                    val t = System.currentTimeMillis()
                    if (at != null) keep(at!!)
                    else if (t - upAt <= ClickRules.WINDOW) keep(ListColumns.reset(now, c, room, cols))
                    upAt = t
                } finally { held = false; live(null) }
            }
        }) {
        val on = lit || held
        Box(Modifier.align(Alignment.Center).width(if (on) 3.dp else 1.dp).height(if (on) 24.dp else 16.dp)
            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
    }
}

/** The bar under a list wider than its window: drag it, or press beside it, to see the rest. Its press is its own. */
@Composable
internal fun SidewaysBar(state: androidx.compose.foundation.ScrollState) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
        val view = constraints.maxWidth.toFloat()
        val least = with(LocalDensity.current) { 40.dp.toPx() }
        fun thumb() = (view * view / (view + state.maxValue)).coerceIn(minOf(least, view), view)
        fun at() = if (state.maxValue == 0) 0f else (view - thumb()) * state.value / state.maxValue
        var held by remember { mutableStateOf(false) }
        Box(Modifier.matchParentSize().pointerInput(state, view) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                held = true
                try {
                    fun by(px: Float) { val travel = view - thumb(); if (travel > 0f) state.dispatchRawDelta(px * state.maxValue / travel) }
                    // beside the thumb: it comes to the pointer, and goes on with it
                    if (down.position.x < at() || down.position.x > at() + thumb()) by(down.position.x - at() - thumb() / 2)
                    while (true) {
                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        val d = ch.position.x - ch.previousPosition.x
                        ch.consume()
                        if (!ch.pressed) break
                        by(d)
                    }
                } finally { held = false }
            }
        }) {
            Box(Modifier.align(Alignment.CenterStart).offset { androidx.compose.ui.unit.IntOffset(at().toInt(), 0) }
                .width(with(LocalDensity.current) { thumb().toDp() }).height(6.dp).clip(EuShapes.Pill)
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (held) 0.7f else 0.35f)))
        }
    }
}

/** A link's mark: a small chain over the corner of its picture (GNOME's link emblem). */
@Composable
internal fun LinkMark(modifier: Modifier = Modifier) {
    Box(modifier.size(16.dp).clip(EuShapes.Pill).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Link, "Link", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
    }
}

/**
 * WHO MAY READ, CHANGE AND RUN [item] (GNOME's Properties › Permissions), in the Details ask: the owner and
 * group, the nine switches, and each change with its Undo. Nothing at all where the host has no permissions.
 */
@Composable
internal fun PermsBlock(lib: FilesHost, prefs: UiPrefs, item: Item) {
    var perms by remember(item) { mutableStateOf<Perms?>(null) }
    androidx.compose.runtime.LaunchedEffect(item) {
        perms = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { lib.permissions(item) }.getOrNull() }
    }
    val p = perms ?: return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    fun set(to: Perms, fromRedo: Boolean = false) {
        val before = p
        lib.setPermissions(item, to.mode) { ok ->
            if (!ok) return@setPermissions
            perms = to
            prefs.did("Changed who may use “${item.name}”", redo = { lib.setPermissions(item, to.mode) { ok2 -> if (ok2) perms = to } }, fromRedo = fromRedo) {
                lib.setPermissions(item, before.mode) { ok2 -> if (ok2) perms = before }
            }
        }
    }
    androidx.compose.foundation.layout.Column(Modifier.padding(top = 12.dp)) {
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text("Owner ${p.owner} · group ${p.group} · ${p.text} (${p.octal})", style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(112.dp))
            for (c in Perms.Can.entries) Text(when (c) { Perms.Can.READ -> "Read"; Perms.Can.WRITE -> "Change"; Perms.Can.RUN -> if (item.isDir) "Open" else "Run" },
                style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.width(64.dp))
        }
        for (w in Perms.Who.entries) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(w.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(112.dp))
            for (c in Perms.Can.entries) Box(Modifier.width(64.dp)) {
                androidx.compose.material3.Checkbox(checked = p.has(w, c), onCheckedChange = { on -> set(p.with(w, c, on)) })
            }
        }
    }
}

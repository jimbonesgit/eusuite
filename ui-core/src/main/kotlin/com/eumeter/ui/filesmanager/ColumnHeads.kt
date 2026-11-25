package com.eumeter.ui.filesmanager

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.eumeter.look.EuSort

/** What sits after the columns on each row: the rename's place (36), the star's (32) and the ⋮ (44), and the row's end (4). */
internal val ROW_TRAIL = 116.dp

/**
 * THE COLUMNS' HEADINGS (ListColumns): a click sorts by that column (again: the other way round), the arrow
 * shows which and which way; the line at a column's left edge drags it wider or narrower (Name takes the rest).
 * [lead]: the room before Name on each row (its padding and picture), so the headings stand over their columns.
 */
@Composable
internal fun ColumnHeads(sort: EuSort<SortBy>, widths: Map<ListColumns.Col, Int>, totalDp: Int, lead: Dp,
                         onSort: (ListColumns.Col) -> Unit,
                         /** While an edge is dragged: the widths as they are just now (the rows follow), and null once it is let go. */
                         onLive: (Map<ListColumns.Col, Int>?) -> Unit = {},
                         /** The pointer over an edge ([FilesHost.widthCursor]). */
                         cursor: androidx.compose.ui.input.pointer.PointerIcon? = null,
                         onWidths: (Map<ListColumns.Col, Int>) -> Unit) {
    val density = LocalDensity.current
    val now = widths
    val nowState by rememberUpdatedState(now)
    val keep by rememberUpdatedState(onWidths)
    val live by rememberUpdatedState(onLive)
    val room = totalDp - lead.value.toInt() - ROW_TRAIL.value.toInt()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable fun head(c: ListColumns.Col, modifier: Modifier) {
        val on = sort.key == c.sort
        Row(modifier.clip(RoundedCornerShape(6.dp)).clickable { onSort(c) }.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(c.label, style = MaterialTheme.typography.labelMedium, fontWeight = if (on) FontWeight.SemiBold else null,
                color = if (on) MaterialTheme.colorScheme.onSurface else muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            if (on) Icon(if (sort.ascending) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
                if (sort.ascending) "Sorted up" else "Sorted down", tint = muted, modifier = Modifier.padding(start = 4.dp).size(14.dp))
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(lead - 8.dp))
        head(ListColumns.Col.NAME, Modifier.weight(1f))
        for (c in ListColumns.SIZED) {
            val w = (now[c] ?: c.defaultWidth).dp
            Box(Modifier.width(w).height(32.dp)) {
                head(c, Modifier.fillMaxWidth())
                // the column's left edge: drag it (leftwards = wider), a double click gives it its usual width back. It straddles
                // the line, is lit under the pointer, and the pointer says it drags (it was 8 dp with nothing to show it).
                val over = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val lit by over.collectIsHoveredAsState()
                var held by remember { mutableStateOf(false) }
                Box(Modifier.align(Alignment.CenterStart).offset(x = (-8).dp).width(16.dp).fillMaxHeight().zIndex(1f)
                    .hoverable(over)
                    .then(if (cursor != null) Modifier.pointerHoverIcon(cursor) else Modifier)
                    .pointerInput(c, room) {
                        var upAt = 0L
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            // a press on the edge is the edge's: it never sorts by the heading under it
                            down.consume()
                            val start = nowState
                            var moved = 0f
                            var at: Map<ListColumns.Col, Int>? = null
                            held = true
                            try {
                                while (true) {
                                    val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) { ch.consume(); break }
                                    moved += ch.position.x - ch.previousPosition.x
                                    ch.consume()
                                    val dDp = with(density) { (-moved).toDp().value }.toInt()
                                    if (at != null || kotlin.math.abs(dDp) >= 2) { at = ListColumns.resized(start, c, dDp, room); live(at) }
                                }
                                val now = System.currentTimeMillis()
                                if (at != null) keep(at!!)
                                else if (now - upAt <= ClickRules.WINDOW) keep(nowState + (c to c.defaultWidth))
                                upAt = now
                            } finally { held = false; live(null) }
                        }
                    }) {
                    val on = lit || held
                    Box(Modifier.align(Alignment.Center).width(if (on) 3.dp else 1.dp).height(if (on) 24.dp else 16.dp)
                        .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                }
            }
        }
        Spacer(Modifier.width(ROW_TRAIL))
    }
    HorizontalDivider()
}

/** A link's mark: a small chain over the corner of its picture (GNOME's link emblem). */
@Composable
internal fun LinkMark(modifier: Modifier = Modifier) {
    Box(modifier.size(16.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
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

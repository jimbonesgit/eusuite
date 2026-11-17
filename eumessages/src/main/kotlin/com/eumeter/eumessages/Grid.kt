package com.eumeter.eumessages

import androidx.compose.material3.IconButton
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Add
import com.eumeter.ui.files.EuLabel
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val COLUMNS = 4

/** A tile with what it stands for looked up: its conversation, or the conversations of its group. */
private class Placed(val tile: Tile, val conv: Conv?, val members: List<Conv>)

/**
 * THE GRID — eumeter's panel grid, for people (Jim, 2026-11-14: "arrange
 * social relationships and chats in a style similar to eumeter grid … list
 * view sort by newest always available"). The list ranks people by who
 * spoke last; the grid is where the person puts them: who is close, who
 * sits together. A tile is a conversation or one of the person's groups, in
 * one of three sizes; it is moved by holding and dragging, as a panel is.
 *
 * A tile's face is as bright as the conversation is recent (full this week,
 * fading over three months) — the only signal on it besides an unread
 * count. Nothing here ranks or scores anyone.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GridHome(store: Store, open: (Long) -> Unit, openSpace: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val placed = loaded(store, initial = null as List<Placed>?) {
        store.tiles().mapNotNull { t ->
            if (t.kind == "conv") store.conv(t.ref.toLongOrNull() ?: -1)?.takeIf { store.shows(it.kind) }?.let { Placed(t, it, emptyList()) }
            else store.convsIn(t.ref).takeIf { it.isNotEmpty() }?.let { Placed(t, null, it) }
        }
    } ?: return
    var arranging by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(-1L) }
    var drag by remember { mutableStateOf(Offset.Zero) }
    val bounds = remember { HashMap<Long, Rect>() }
    BackHandler(arranging) { arranging = false }

    if (placed.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Your people, where you put them", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(
                "The list shows whoever wrote last. Here you choose who is on the page and where: hold a tile to move it, make the ones that matter bigger.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            FilledTonalButton(onClick = { adding = true }) { EuLabel("Choose who goes here") }
        }
    } else Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState(), enabled = dragging < 0)) {
            Layout(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                content = {
                    for (p in placed) {
                        val id = p.tile.id
                        Box(
                            Modifier.zIndex(if (dragging == id) 1f else 0f)
                                .graphicsLayer { if (dragging == id) { translationX = drag.x; translationY = drag.y; scaleX = 1.06f; scaleY = 1.06f; alpha = 0.92f } }
                                .then(
                                    if (arranging) Modifier.pointerInput(id, placed.size) {
                                        detectDragGestures(
                                            onDragStart = { dragging = id; drag = Offset.Zero },
                                            onDrag = { change, amount -> change.consume(); drag += amount },
                                            onDragCancel = { dragging = -1 },
                                            onDragEnd = {
                                                // dropped on another tile: it takes that tile's place and the rest make room
                                                val centre = (bounds[id]?.center ?: Offset.Zero) + drag
                                                val over = placed.indexOfFirst { it.tile.id != id && bounds[it.tile.id]?.contains(centre) == true }
                                                val lowest = bounds.values.maxOfOrNull { it.bottom } ?: 0f
                                                val target = if (over >= 0) over else if (centre.y > lowest) placed.size else -1
                                                dragging = -1
                                                if (target >= 0) scope.launch(Dispatchers.IO) { store.moveTile(id, target) }
                                            },
                                        )
                                    } else Modifier
                                ),
                        ) {
                            TileFace(
                                store, p, arranging,
                                onTap = { if (!arranging) { if (p.conv != null) open(p.conv.id) else openSpace(p.tile.ref) } },
                                onHold = { arranging = true },
                                onRemove = { scope.launch(Dispatchers.IO) { store.removeTile(id) } },
                                onResize = { scope.launch(Dispatchers.IO) { store.setTileSize(id, when (p.tile.size) { 1 -> 2; 2 -> 4; else -> 1 }) } },
                            )
                        }
                    }
                },
            ) { measurables, constraints ->
                val gap = 10.dp.roundToPx()
                val cellW = (constraints.maxWidth - gap * (COLUMNS - 1)) / COLUMNS
                val cellH = (cellW * 1.2f).toInt()
                // each tile goes in the first free place that holds it, reading left to right, top to bottom
                val rows = ArrayList<BooleanArray>()
                fun free(r: Int, c: Int, w: Int, h: Int): Boolean {
                    if (c + w > COLUMNS) return false
                    for (y in r until r + h) for (x in c until c + w) if (rows.getOrNull(y)?.get(x) == true) return false
                    return true
                }
                val spots = placed.map { p ->
                    val (w, h) = when (p.tile.size) { 2 -> 2 to 1; 4 -> 2 to 2; else -> 1 to 1 }
                    var r = 0; var c = 0
                    search@ while (true) { c = 0; while (c < COLUMNS) { if (free(r, c, w, h)) break@search; c++ }; r++ }
                    while (rows.size < r + h) rows.add(BooleanArray(COLUMNS))
                    for (y in r until r + h) for (x in c until c + w) rows[y][x] = true
                    intArrayOf(c, r, w, h)
                }
                val placeables = measurables.mapIndexed { i, m ->
                    val s = spots[i]
                    m.measure(Constraints.fixed(cellW * s[2] + gap * (s[2] - 1), cellH * s[3] + gap * (s[3] - 1)))
                }
                layout(constraints.maxWidth, (rows.size * (cellH + gap) - gap).coerceAtLeast(0)) {
                    placeables.forEachIndexed { i, pl ->
                        val s = spots[i]
                        val x = s[0] * (cellW + gap); val y = s[1] * (cellH + gap)
                        bounds[placed[i].tile.id] = Rect(x.toFloat(), y.toFloat(), (x + pl.width).toFloat(), (y + pl.height).toFloat())
                        pl.place(x, y)
                    }
                }
            }
        }
        if (arranging) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Drag to move. A tile dropped on another takes its place.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = { adding = true }) { Icon(Icons.Outlined.Add, "Add to the grid") }
            IconButton(onClick = { arranging = false }) { Icon(Icons.Outlined.Check, "Done", tint = MaterialTheme.colorScheme.primary) }
        }
    }
    if (adding) TilePicker(store) { adding = false }
}

/** How bright a face is: full within a week of the last message, fading to just over half at three months. */
private fun warmth(lastTime: Long): Float {
    if (lastTime <= 0) return 0.55f
    val days = (System.currentTimeMillis() - lastTime) / 86_400_000f
    return (1f - ((days - 7f) / 83f).coerceIn(0f, 1f) * 0.45f)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TileFace(store: Store, p: Placed, arranging: Boolean, onTap: () -> Unit, onHold: () -> Unit, onRemove: () -> Unit, onResize: () -> Unit) {
    val context = LocalContext.current
    val c = p.conv
    val unread = c?.unread ?: p.members.sumOf { it.unread }
    val colors = MaterialTheme.colorScheme
    val tint = parseColor(c?.color)
    val shape = RoundedCornerShape(12.dp)
    val title = c?.title ?: p.tile.ref
    Box(
        Modifier.fillMaxSize().clip(shape)
            .background((tint ?: colors.surfaceVariant).copy(alpha = if (tint != null) 0.20f else 0.80f))
            .then(if (unread > 0) Modifier.border(1.dp, accentBrush(), shape) else Modifier.border(1.dp, colors.outlineVariant, shape))
            .then(if (arranging) Modifier else Modifier.combinedClickable(onClick = onTap, onLongClick = onHold)),
    ) {
        val bright = Modifier.alpha(warmth(c?.lastTime ?: (p.members.maxOfOrNull { it.lastTime } ?: 0)))
        when {
            // a group: its first few faces together, and its name
            c == null -> Column(Modifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Row(bright, horizontalArrangement = Arrangement.spacedBy((-8).dp)) { for (m in p.members.take(if (p.tile.size == 1) 2 else 4)) Face(store, m, if (p.tile.size == 1) 30 else 38, badge = false) }
                Spacer(Modifier.height(6.dp))
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (unread > 0) FontWeight.SemiBold else FontWeight.Normal)
                if (p.tile.size != 1) Text("${p.members.size} conversations", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            p.tile.size == 1 -> Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(bright) { Face(store, c, 50, badge = true) }
                Spacer(Modifier.height(5.dp))
                Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (unread > 0) FontWeight.SemiBold else FontWeight.Normal)
            }
            p.tile.size == 2 -> Row(Modifier.fillMaxSize().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(bright) { Face(store, c, 50, badge = true) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (unread > 0) FontWeight.SemiBold else FontWeight.Normal)
                    Text(c.lastText.replace('\n', ' '), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                }
            }
            else -> Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(bright) { Face(store, c, 44, badge = true) }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (unread > 0) FontWeight.SemiBold else FontWeight.Normal)
                        Text(shortWhen(context, c.lastTime), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text((if (c.lastOut) "You: " else "") + c.lastText, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis, color = if (unread > 0) colors.onSurface else colors.onSurfaceVariant)
            }
        }
        if (unread > 0 && !arranging) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).clip(CircleShape).background(accentBrush()).padding(horizontal = 6.dp, vertical = 1.dp)) {
            Text(unread.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = onAccent())
        }
        if (arranging) {
            Box(Modifier.align(Alignment.TopStart).padding(4.dp).size(26.dp).clip(CircleShape).background(colors.background.copy(alpha = 0.85f)).clickable(onClick = onRemove), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, "Take off the grid", Modifier.size(15.dp))
            }
            Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clip(CircleShape).background(colors.background.copy(alpha = 0.85f)).clickable(onClick = onResize), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.OpenInFull, "Change size", Modifier.size(14.dp))
            }
        }
    }
}

/** Choosing what goes on the grid: the person's groups first, then conversations, the most recent first (never A–Z). A tap puts one on or takes it off. */
@Composable
private fun TilePicker(store: Store, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val on = loaded(store, initial = emptyList()) { store.tiles() }
    val spaces = loaded(store, initial = emptyList()) { store.spaces() }
    val convs = loaded(store, initial = emptyList()) { store.conversations(null, "", archived = false, unreadOnly = false).map { it.conv } }
    @Composable
    fun Line(kind: String, ref: String, label: String, face: @Composable () -> Unit) {
        val tile = on.firstOrNull { it.kind == kind && it.ref == ref }
        Row(
            Modifier.fillMaxWidth().clickable { scope.launch(Dispatchers.IO) { if (tile != null) store.removeTile(tile.id) else store.addTile(kind, ref) } }.padding(vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            face(); Spacer(Modifier.width(12.dp))
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (tile != null) Text("On the grid", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("On the grid") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(spaces, key = { "s$it" }) { sp -> Line("space", sp, sp) { Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) } }
                items(convs, key = { it.id }) { c -> Line("conv", c.id.toString(), c.title) { Face(store, c, 38, badge = true) } }
            }
        },
        confirmButton = { TextButton(close) { EuLabel("Done") } },
    )
}

package com.eumeter.eumessages

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.ui.grid.EditTileLook
import com.eumeter.ui.grid.GridEdit
import com.eumeter.ui.grid.PagedTile
import com.eumeter.ui.grid.PagedTileGrid
import com.eumeter.ui.grid.rememberGridUndo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** A tile with what it stands for looked up: its conversation, or the conversations of its group. */
private class Placed(val tile: Tile, val conv: Conv?, val members: List<Conv>)

/** What the screen around the grid shares with it: whether it is being arranged, and whether the picker is open
 *  (eumeter's home has Done and its ways in the header, not on the grid: [com.eumeter.ui.grid.EditDoneButton]). */
@Stable
class GridHomeState {
    var arranging by mutableStateOf(false)
    var adding by mutableStateOf(false)
    /** The page on screen (eumeter's pages). */
    var page by mutableIntStateOf(0)
}

/**
 * THE GRID — eumeter's home grid, for people (Jim, 2026-11-14: "arrange
 * social relationships and chats in a style similar to eumeter grid";
 * 2026-11-20: "why are not all the grids sharing the code. the whole point
 * is its a familiar interface").
 *
 * This file is only eumessages' ADAPTER, as eumeter's phone has
 * EditPanelGrid, its desktop HomeEditGrid and eufiles ArrangedGrid: the
 * grid itself is ui-core's, the same files compiled here (build.gradle.kts):
 * [PagedTileGrid] puts eumeter's pieces together as eumeter's home does —
 * - pages side by side under eumeter's page dots, each shown by
 *   PanelGridLayout: 8 columns of 36 dp rows, 8 dp gaps, so tiles look, size
 *   and stand as eumeter's do;
 * - a HOLD (on a tile, or on empty space) is eumeter's way into EDIT MODE,
 *   ui-core's EditTileGrid: drag to move (neighbours bump aside, shown while
 *   the drag is in hand), drag a corner to resize, hold at the edge to carry
 *   a tile to the next page (or a new one), the ✕ takes a tile off the grid,
 *   a hold picks and the pick bar sizes the picked together; the undo chip
 *   takes the last change back; a tap on empty space puts the picked down,
 *   then leaves — and so does Done, in the bar above, where eumeter's home
 *   has it ([GridHomeState]).
 * Every placement question is eumeter's rules ([com.eumeter.ui.grid.GridEdit],
 * through [TilePlacement]); what changes is written to eumessages' store.
 *
 * A tile's face is as bright as the conversation is recent (full this week,
 * fading over three months) — the only signal on it besides an unread
 * count. Nothing here ranks or scores anyone.
 */
@Composable
fun GridHome(store: Store, state: GridHomeState, open: (Long) -> Unit, openSpace: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val placed = loaded(store, initial = null as List<Placed>?) {
        store.tiles().mapNotNull { t ->
            if (t.kind == "conv") store.conv(t.ref.toLongOrNull() ?: -1)?.takeIf { store.shows(it.kind) }?.let { Placed(t, it, emptyList()) }
            else store.convsIn(t.ref).takeIf { it.isNotEmpty() }?.let { Placed(t, null, it) }
        }
    } ?: return
    // where every shown tile stands (a tile without a cell yet takes the first free place)
    val cells = remember(placed) { TilePlacement.place(placed.map { it.tile }) }
    val undo = rememberGridUndo()
    BackHandler(state.arranging) { state.arranging = false }
    /** Tiles to new cells, and the undo that puts them back where they stood. */
    fun write(changes: Map<Long, TilePlacement.Cell>, undoLabel: String) {
        if (changes.isEmpty()) return
        val before = changes.keys.mapNotNull { id -> cells[id]?.let { id to it } }.toMap()
        scope.launch(Dispatchers.IO) { store.setTileCells(changes) }
        undo.offer(undoLabel) { scope.launch(Dispatchers.IO) { store.setTileCells(before) } }
    }
    fun remove(id: Long) { scope.launch(Dispatchers.IO) { store.removeTile(id) } }

    if (placed.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Your people, where you put them", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(
                "The list shows whoever wrote last. Here you choose who is on the page and where: hold to arrange, as on eumeter's home.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            FilledTonalButton(onClick = { state.adding = true }) { EuLabel("Choose who goes here") }
        }
        if (state.adding) TilePicker(store, state.page) { state.adding = false }
        return
    }

    val byId = remember(placed) { placed.associateBy { it.tile.id } }
    val tiles = remember(placed, cells) {
        placed.mapNotNull { p -> cells[p.tile.id]?.let { c -> PagedTile(p, c.page, GridEdit.Box(p.tile.id, c.col, c.row, c.colSpan, c.rowSpan, isSpacer = true)) } }
    }
    PagedTileGrid(
        tiles = tiles,
        currentPage = state.page,
        onPageChange = { state.page = it },
        editing = state.arranging,
        onEdit = { state.arranging = true },
        onDone = { state.arranging = false },
        face = { p ->
            TileFace(
                store, p, cells.getValue(p.tile.id), arranging = false,
                onTap = { if (p.conv != null) open(p.conv.id) else openSpace(p.tile.ref) },
                onHold = { state.arranging = true },
            )
        },
        editLook = { p -> EditTileLook(label = p.conv?.title ?: p.tile.ref, face = { TileFace(store, p, cells.getValue(p.tile.id), arranging = true, onTap = {}, onHold = {}) }) },
        onMove = { id, c, r -> write(TilePlacement.dropped(cells, id, c, r), "Undo move") },
        onResize = { id, cs, rs, pushes -> write(TilePlacement.resized(cells, id, cs, rs, pushes), "Undo resize") },
        onSizeAll = { ids, cs, rs -> write(TilePlacement.resizedAll(cells, ids, cs, rs), if (ids.size == 1) "Undo resize" else "Undo resize (${ids.size})") },
        onMoveToPage = { id, dir ->
            val ch = TilePlacement.movedToPage(cells, id, dir)
            write(ch, "Undo move")
            ch[id]?.let { state.page = it.page }
        },
        onRemove = { id -> if (byId.containsKey(id)) remove(id) },
    )
    if (state.adding) TilePicker(store, state.page) { state.adding = false }
}

/** How bright a face is: full within a week of the last message, fading to just over half at three months. */
private fun warmth(lastTime: Long): Float {
    if (lastTime <= 0) return 0.55f
    val days = (System.currentTimeMillis() - lastTime) / 86_400_000f
    return (1f - ((days - 7f) / 83f).coerceIn(0f, 1f) * 0.45f)
}

/** What a tile of [c]'s size can show: a name only, a face and name, a face beside a line, or the last message too. */
private enum class FaceSize { NAME, FACE, WIDE, FULL }

private fun faceSize(c: TilePlacement.Cell): FaceSize = when {
    c.rowSpan <= 1 -> FaceSize.NAME
    c.colSpan >= 4 && c.rowSpan >= 5 -> FaceSize.FULL
    c.colSpan >= 4 -> FaceSize.WIDE
    else -> FaceSize.FACE
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TileFace(store: Store, p: Placed, cell: TilePlacement.Cell, arranging: Boolean, onTap: () -> Unit, onHold: () -> Unit) {
    val context = LocalContext.current
    val c = p.conv
    val unread = c?.unread ?: p.members.sumOf { it.unread }
    val colors = MaterialTheme.colorScheme
    val tint = parseColor(c?.color)
    val shape = RoundedCornerShape(12.dp)
    val title = c?.title ?: p.tile.ref
    val size = faceSize(cell)
    val small = cell.rowSpan <= 2 || cell.colSpan <= 1
    Box(
        Modifier.fillMaxSize().clip(shape)
            .background((tint ?: colors.surfaceVariant).copy(alpha = if (tint != null) 0.20f else 0.80f))
            .then(if (unread > 0) Modifier.border(1.dp, accentBrush(), shape) else Modifier.border(1.dp, colors.outlineVariant, shape))
            .then(if (arranging) Modifier else Modifier.combinedClickable(onClick = onTap, onLongClick = onHold)),
    ) {
        val bright = Modifier.alpha(warmth(c?.lastTime ?: (p.members.maxOfOrNull { it.lastTime } ?: 0)))
        val weight = if (unread > 0) FontWeight.SemiBold else FontWeight.Normal
        when {
            size == FaceSize.NAME -> Text(title, Modifier.align(Alignment.CenterStart).padding(horizontal = 8.dp), style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = weight)
            // a group: its first few faces together, and its name
            c == null -> Column(Modifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Row(bright, horizontalArrangement = Arrangement.spacedBy((-8).dp)) { for (m in p.members.take(if (size == FaceSize.FACE) 2 else 4)) Face(store, m, if (small) 26 else 34, badge = false) }
                Spacer(Modifier.height(6.dp))
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = weight)
                if (size != FaceSize.FACE) Text("${p.members.size} conversations", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            size == FaceSize.FACE -> Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(bright) { Face(store, c, if (small) 30 else 46, badge = true) }
                Spacer(Modifier.height(4.dp))
                Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = weight)
            }
            size == FaceSize.WIDE -> Row(Modifier.fillMaxSize().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(bright) { Face(store, c, if (small) 32 else 46, badge = true) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = weight)
                    Text(c.lastText.replace('\n', ' '), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                }
            }
            else -> Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(bright) { Face(store, c, 44, badge = true) }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = weight)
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
    }
}

/** Choosing what goes on the grid: the person's groups first, then conversations, the most recent first (never A–Z). A tap puts one on or takes it off. */
@Composable
private fun TilePicker(store: Store, page: Int, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val on = loaded(store, initial = emptyList()) { store.tiles() }
    val spaces = loaded(store, initial = emptyList()) { store.spaces() }
    val convs = loaded(store, initial = emptyList()) { store.conversations(null, "", archived = false, unreadOnly = false).map { it.conv } }
    @Composable
    fun Line(kind: String, ref: String, label: String, face: @Composable () -> Unit) {
        val tile = on.firstOrNull { it.kind == kind && it.ref == ref }
        Row(
            Modifier.fillMaxWidth().clickable { scope.launch(Dispatchers.IO) { if (tile != null) store.removeTile(tile.id) else store.addTile(kind, ref, page) } }.padding(vertical = 7.dp),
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

package com.eumeter.euclock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.eumeter.ui.filesmanager.FolderLayout
import com.eumeter.ui.grid.EditTileLook
import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.GridEdit
import com.eumeter.ui.grid.PagedTile
import com.eumeter.ui.grid.PagedTileGrid
import com.eumeter.ui.grid.rememberGridUndo

/** Whether a grid is being arranged, and the page on screen (the bar above shows Done while arranging). */
@Stable
class ClockGridState {
    var arranging by mutableStateOf(false)
    var page by mutableIntStateOf(0)
}

/** A stopwatch's or timer's tile until resized: half the grid's width, three of eumeter's rows tall. */
private const val SPAN = 4
private const val ROWS = 3

/**
 * Where every key stands: the arranged ones at their cells, and any new one
 * (never arranged) at the first free cell of page 0 at the usual tile size —
 * written back, so a tile, once shown, keeps its place as on eumeter's home.
 */
internal fun placeAll(keys: List<String>, arranged: Map<String, FolderLayout.Cell>, span: Int = SPAN, rows: Int = ROWS): Map<String, FolderLayout.Cell> {
    val known = arranged.filterKeys { it in keys.toHashSet() }
    val out = LinkedHashMap(known)
    val occupied = HashSet<Pair<Int, Int>>()
    known.values.filter { it.page == 0 }.forEach { c -> for (dr in 0 until c.rowSpan) for (dc in 0 until c.colSpan) occupied += (c.col + dc) to (c.row + dr) }
    for (k in keys) {
        if (k in out) continue
        val (col, row) = GridEdit.firstFreeCell(span.coerceAtMost(GRID_COLUMNS), rows, occupied)
        val c = FolderLayout.Cell(col, row, span, rows, 0)
        out[k] = c
        for (dr in 0 until rows) for (dc in 0 until span) occupied += (col + dc) to (row + dr)
    }
    return FolderLayout.place(keys, out)
}

/**
 * WHAT IS WRITTEN BACK: [after] for the tiles shown, and the place of every
 * tile NOT shown just now kept as it was ([stored]) — a timer of eumeter's
 * while eumeter is away (the desktop's eumeter closed), one listed a moment
 * late — so it comes back where the person put it. Before 2026-11-26 every
 * write kept only the tiles on screen, and any tile missing for a moment lost
 * its place for good. Only [forget] goes: tiles that are not the person's
 * arrangement (a one-off from outside, gone when done) or that were deleted.
 */
internal fun keptWith(stored: Map<String, FolderLayout.Cell>, shown: Set<String>, after: Map<String, FolderLayout.Cell>, forget: Set<String>): Map<String, FolderLayout.Cell> {
    val out = LinkedHashMap<String, FolderLayout.Cell>()
    stored.forEach { (k, c) -> if (k !in shown && k !in forget) out[k] = c }
    out.putAll(after)
    return out
}

/**
 * THE STOPWATCHES' AND THE TIMERS' GRID — eumeter's home grid (FAMILY_UI §13),
 * nothing of eutime's own: ui-core's [PagedTileGrid] (pages under eumeter's
 * dots, a hold on empty space to arrange, eumeter's edit mode with its bump
 * preview, pick bar and undo chip) and eufiles' placement rules
 * ([FolderLayout]). This is only the adapter: [items] by [keyOf], the
 * arrangement read and kept by the host ([layout] / [keep], this device's).
 * A tile takes its own taps ([face]); a hold on it arranges too.
 */
@Composable
fun <T> ClockGrid(
    items: List<T>,
    keyOf: (T) -> String,
    labelOf: (T) -> String,
    layout: String?,
    keep: (String?) -> Unit,
    state: ClockGridState,
    onPhone: Boolean,
    modifier: Modifier = Modifier,
    /** Taken off the grid in arranging (the host asks, and deletes): null = no Remove. */
    onRemove: ((T) -> Unit)? = null,
    /** A tile that isn't part of the arrangement: its place is forgotten once it has gone. */
    fleeting: (T) -> Boolean = { false },
    /** A tile's size until resized, in the grid's columns and rows (eumusic's players are wide). */
    span: Int = SPAN,
    rows: Int = ROWS,
    face: @Composable (T, FolderLayout.Cell) -> Unit,
) {
    val keys = remember(items) { items.map(keyOf) }
    val shown = remember(keys) { keys.toHashSet() }
    // fleeting tiles seen on screen, and tiles removed here: their places are not kept once they have gone
    val forget = remember { HashSet<String>() }
    items.forEach { if (fleeting(it)) forget += keyOf(it) }
    var stored by remember { mutableStateOf(FolderLayout.decode(layout)) }
    val placed = remember(keys, stored) { placeAll(keys, stored, span, rows) }
    fun written(after: Map<String, FolderLayout.Cell>) = keptWith(stored, shown, after, forget)
    // a new tile's place is written the first time it is shown (a fleeting one's is not: it is worked out each time, and
    // only moving it by hand writes it — so a one-off that ends while this grid isn't on screen leaves nothing behind)
    androidx.compose.runtime.LaunchedEffect(placed) {
        if (placed.keys.any { it !in stored && it !in forget }) {
            val w = written(placed.filterKeys { it !in forget || it in stored }); stored = w; keep(FolderLayout.encode(w))
        }
    }
    val undo = rememberGridUndo()
    val byKey = remember(items) { items.associateBy(keyOf) }
    fun change(after: Map<String, FolderLayout.Cell>, undoLabel: String) {
        val before = stored
        val w = written(after)
        stored = w; keep(FolderLayout.encode(w))
        undo.offer(undoLabel) { stored = before; keep(FolderLayout.encode(before)) }
    }
    val tiles = remember(items, placed) {
        FolderLayout.boxes(keys, placed).map { b -> val k = keys[b.id.toInt()]; PagedTile(byKey.getValue(k), placed.getValue(k).page, b) }
    }
    fun keyAt(id: Long) = keys.getOrNull(id.toInt())
    PagedTileGrid(
        tiles = tiles,
        currentPage = state.page,
        onPageChange = { state.page = it },
        editing = state.arranging,
        onEdit = { state.arranging = true },
        onDone = { state.arranging = false },
        face = { t -> face(t, placed.getValue(keyOf(t))) },
        editLook = { t -> EditTileLook(label = labelOf(t), face = { face(t, placed.getValue(keyOf(t))) }) },
        onMove = { id, c, r -> keyAt(id)?.let { k -> change(FolderLayout.dropped(keys, placed, k, c, r), "Undo move") } },
        onResize = { id, cs, rs, pushes -> keyAt(id)?.let { k -> change(FolderLayout.resized(keys, placed, k, cs, rs, pushes), "Undo resize") } },
        onSizeAll = { ids, cs, rs -> change(FolderLayout.resizedAll(keys, placed, ids.mapNotNull { keyAt(it) }, cs, rs), "Undo resize") },
        onMoveToPage = { id, dir -> keyAt(id)?.let { k -> val after = FolderLayout.movedToPage(keys, placed, k, dir); change(after, "Undo move"); after[k]?.let { state.page = it.page } } },
        modifier = modifier,
        onRemove = onRemove?.let { rm -> { id: Long -> keyAt(id)?.let { k -> forget += k; byKey[k]?.let(rm) } } },
        undo = undo,
        compactDots = onPhone,
        pickHint = "Hold a tile to pick it too.",
    )
}

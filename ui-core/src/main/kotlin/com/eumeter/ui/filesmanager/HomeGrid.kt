package com.eumeter.ui.filesmanager

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.grid.EditPickBar
import com.eumeter.ui.grid.EditTileGrid
import com.eumeter.ui.grid.EditTileLook
import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.contentRowTops
import com.eumeter.ui.grid.spreadRowTops
import com.eumeter.ui.grid.GridEdit
import com.eumeter.ui.grid.GridUndoState
import com.eumeter.ui.grid.PanelGridItem
import com.eumeter.ui.grid.PanelGridLayout
import com.eumeter.ui.grid.UndoChip
import com.eumeter.ui.model.PanelBox

// ──────────────────────────────────────────────────────────────────────────────
// EUFILES' HOME AS TILES (Jim, 2026-11-23; docs/GRID_PRINCIPLE.md).
//
// Home is a SUGGESTED arrangement (HomeLayout) the person may change: move a
// part, make it narrower or wider, take it off, put it back, add a tile for any
// folder or file, and go back to the suggestion. It is DRAWN by the family's
// grid (ui-core PanelGridLayout, content rows: a tile is as tall as what it
// says) and ARRANGED in eumeter's edit mode (EditTileGrid, EditPickBar,
// UndoChip, EditDoneButton — nothing of eufiles' own) AS HOME ITSELF (Jim,
// 2026-11-23: "grids should always maintain sizes and relative placements on
// arrange mode"): every tile drawn as it is when looked at, at that size and in
// that place. The same way euweather's place page is (its shared/Arrange.kt).
//
// Arranging is entered from ⋮ › Arrange this page, or by a hold (a right-click)
// wherever home has no other use for it (ui-core arrangeOnHold): the space
// between and under the tiles, headings, a tile's padding. A row, a chip or a
// button takes its own press.
// ──────────────────────────────────────────────────────────────────────────────

/** Home's tiles where the arrangement puts them ([HomeLayout.drawn]); [tile] draws one (nothing at all, for a part with nothing to say just now). */
@Composable
internal fun HomeTiles(cells: Map<String, FolderLayout.Cell>, heights: MutableMap<String, Int>? = null, tile: @Composable (key: String, cell: FolderLayout.Cell) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val drawn = remember(cells, maxWidth) { HomeLayout.drawn(cells, maxWidth.value).entries.toList() }
        PanelGridLayout(
            items = drawn.mapIndexed { i, (k, c) ->
                PanelGridItem(PanelBox(id = i.toLong(), gridCol = c.col, gridRow = c.row, gridColSpan = c.colSpan, gridRowSpan = c.rowSpan)) {
                    // (how tall it stands is noted: arranging begins from it)
                    key(k) { Column(if (heights == null) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().onSizeChanged { heights[k] = it.height }) { tile(k, c) } }
                }
            },
            modifier = Modifier.fillMaxWidth(), columnGap = 0.dp, rowGap = 0.dp, contentRows = true,
        )
    }
}

/**
 * A tile's face on the arranging grid: the tile itself, measured as tall as it wants (whatever the frame it is
 * shown in) and that height noted — the grid's rows follow it. A tile with nothing to say just now is shown by its
 * name, so it can still be moved and taken off.
 */
@Composable
private fun ArrangeHomeFace(k: String, c: FolderLayout.Cell, title: String, heights: MutableMap<String, Int>, tile: @Composable (String, FolderLayout.Cell) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().align(Alignment.TopStart).wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { heights[k] = it.height }) { tile(k, c) }
        if ((heights[k] ?: 0) == 0) Text(title, Modifier.align(Alignment.Center), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/**
 * A SHORTCUT: a tile for a folder or a file the person put on home. A tap
 * opens it (a folder here, a file with its app); a middle click opens a
 * folder in a new tab. As tall as its rows on the grid (eumeter's 36 dp rows
 * and 8 dp gaps).
 */
@Composable
internal fun HomePin(lib: FilesHost, pin: Bookmark, rows: Int, onBrowse: (Loc) -> Unit, onNewTab: ((Loc) -> Unit)? = null) {
    val item = Item(pin.loc, pin.label, pin.isDir, mime = if (pin.isDir) null else java.net.URLConnection.guessContentTypeFromName(pin.label))
    val newTab by rememberUpdatedState(onNewTab)
    val h = GRID_ROW * rows + GRID_GAP * (rows - 1)
    BoxWithConstraints(Modifier.fillMaxWidth().height(h + GRID_GAP).padding(GRID_GAP / 2).clip(MaterialTheme.shapes.medium)
        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .pointerInput(pin.loc) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if (e.type == PointerEventType.Press && e.buttons.isTertiaryPressed && pin.isDir && newTab != null) { e.changes.forEach { it.consume() }; newTab?.invoke(pin.loc) }
                }
            }
        }
        .clickable(role = Role.Button) { if (pin.isDir) onBrowse(pin.loc) else openOrPick(lib, item) }.padding(6.dp), contentAlignment = Alignment.Center) {
        // one row tall, or wide and low: the picture beside the name; else the picture over it
        val boxH = maxHeight; val boxW = maxWidth
        if (boxH < 64.dp || boxW >= boxH * 2.5f) Row(verticalAlignment = Alignment.CenterVertically) {
            val thumb = minOf(boxH, 40.dp)
            ItemThumb(lib, item, thumb, iconSize = thumb * 0.6f)
            Spacer(Modifier.width(8.dp))
            Text(pin.label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val thumb = minOf(boxH - 34.dp, boxW).coerceIn(16.dp, 96.dp)
            ItemThumb(lib, item, thumb, iconSize = thumb * 0.6f)
            Spacer(Modifier.height(4.dp))
            Text(pin.label, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/**
 * HOME BEING ARRANGED: its tiles on eumeter's grid, each drawn by [face] as home
 * draws it, at the size and place it has there ([heights], [scroll]: home's
 * own; by name on even rows while [face] is null). Drag to move
 * (what is covered steps aside), drag a corner to resize within the tile's
 * limits, ✕ to take off, tap to pick (the pick bar); a tap on empty space
 * puts the picked down, then leaves ([onDone]). Under the grid: the parts
 * that are not on home, to put back, how a shortcut is added, and the way
 * back to the suggested arrangement. Every change can be taken back ([undo]).
 */
@Composable
internal fun ArrangeHome(
    lib: FilesHost, prefs: UiPrefs, undo: GridUndoState, onDone: () -> Unit,
    heights: MutableMap<String, Int>? = null, scroll: ScrollState? = null, face: (@Composable (String, FolderLayout.Cell) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    var picked by remember { mutableStateOf(setOf<Long>()) }
    val parts = prefs.homeParts()
    val cells = prefs.homeCells
    val keys = remember(cells) { HomeLayout.order(cells) }
    fun keyAt(id: Long) = keys.getOrNull(id.toInt())
    fun titleOf(k: String) = when (val p = HomeLayout.Part.of(k)) {
        HomeLayout.Part.DEVICE -> "This " + lib.deviceNoun
        null -> prefs.homePins.firstOrNull { HomeLayout.pinKey(it.loc) == k }?.label ?: "Shortcut"
        else -> p.title
    }
    fun change(after: Map<String, FolderLayout.Cell>, label: String) {
        val before = prefs.homeKept
        if (after == cells) return
        prefs.keepHome(after)
        undo.offer(label) { prefs.restoreHome(before) }
    }
    val done = { if (picked.isNotEmpty()) picked = emptySet() else onDone() }
    // New objects whenever the cells change: the edit grid reads a tile's box again only for a new list.
    class Placed(val key: String, val box: GridEdit.Box)
    val placed = remember(cells) {
        keys.mapIndexedNotNull { i, k -> cells[k]?.let { c -> Placed(k, GridEdit.Box(i.toLong(), c.col, c.row, c.colSpan, c.rowSpan, isSpacer = true)) } }
    }
    // WHERE THE ROWS STAND, with faces: the tiles' own heights, as home draws them (ui-core contentRowTops — the
    // drawing's own arithmetic). A tile not measured yet stands as tall as its rows; one with nothing to say keeps
    // a finger's height, to be taken hold of.
    val density = LocalDensity.current
    val rowTops: List<Float>? = if (face == null || heights == null) null else {
        val rowPx = with(density) { (GRID_ROW + GRID_GAP).roundToPx() }
        val leastPx = with(density) { 44.dp.roundToPx() }
        val tall = placed.map { p -> (heights[p.key] ?: (p.box.rowSpan * rowPx)).coerceAtLeast(leastPx) }
        remember(placed, tall) {
            val rowOf = IntArray(placed.size) { placed[it].box.row }
            val spanOf = IntArray(placed.size) { placed[it].box.rowSpan }
            spreadRowTops(contentRowTops(rowOf, spanOf, tall.toIntArray(), 0), rowOf, spanOf)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // home's own width when its faces are shown (home has no side margins); the plan keeps eumeter's 12 dp
        val margin = if (rowTops == null) 12.dp else 0.dp
        val widthDp = (maxWidth - margin * 2).value
        fun remove(id: Long) { val k = keyAt(id); picked = emptySet(); k?.let { change(HomeLayout.removed(cells, parts, it), "Undo remove") } }
        Box(Modifier.fillMaxSize().padding(horizontal = margin)) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll ?: rememberScrollState())) {
                EditTileGrid(
                    items = placed,
                    boxOf = { it.box },
                    lookOf = { p ->
                        if (rowTops == null || face == null || heights == null) EditTileLook(label = titleOf(p.key))
                        else EditTileLook(label = titleOf(p.key), face = { cells[p.key]?.let { c -> ArrangeHomeFace(p.key, c, titleOf(p.key), heights, face) } })
                    },
                    onMove = { id, c, r, _, _ -> keyAt(id)?.let { change(HomeLayout.moved(cells, parts, it, c, r), "Undo move") } },
                    onDisplace = { id, c, r, _, _ -> keyAt(id)?.let { change(HomeLayout.moved(cells, parts, it, c, r), "Undo move") } },
                    onRemove = ::remove,
                    onOpenSettings = null,
                    onResizeWithPush = { id, _, _, cs, rs, _ -> keyAt(id)?.let { change(HomeLayout.resized(cells, parts, it, cs, rs, widthDp), "Undo resize") } },
                    picked = picked,
                    onTogglePick = { id -> picked = if (id in picked) picked - id else picked + id },
                    onDeadSpaceTap = done,
                    secondaryIsHold = true,
                    // the corner shows only what the tile may be (a part as tall as it is, a shortcut within its rows)
                    spanLimit = { id, cs, rs -> keyAt(id)?.let { k -> cs.coerceIn(HomeLayout.minCols(k, widthDp), GRID_COLUMNS) to HomeLayout.rowsFor(k, rs) } ?: (cs to rs) },
                    // home's own geometry: no gaps of the grid's (the tiles bring their air), rows as tall as the tiles
                    gap = if (rowTops == null) 8.dp else 0.dp,
                    rowTops = rowTops,
                )
                // what is not on home, to put back (nothing is said while everything is on it)
                val off = HomeLayout.off(cells, parts)
                if (off.isNotEmpty()) {
                    Text("Not on home", Modifier.padding(start = 8.dp, top = 4.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    for (p in off) Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button, onClickLabel = "Put ${titleOf(p.key)} back on home") { picked = emptySet(); change(HomeLayout.added(cells, parts, p.key), "Undo") }
                            .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Add, null, tint = scheme.primary, modifier = Modifier.padding(end = 12.dp).size(18.dp))
                        Text(titleOf(p.key), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                    }
                }
                Text("To add a tile for a folder or a file: its ⋮ › Put on eufiles' home.", Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                TextButton(onClick = { picked = emptySet(); val before = prefs.homeKept; prefs.restoreHome(null); undo.offer("Undo") { prefs.restoreHome(before) } },
                    enabled = prefs.homeKept != null) {
                    // (a sentence, not a one-word label: it may wrap on a narrow phone with large text rather than be cut)
                    Text("Back to the suggested arrangement")
                }
                // below it all, as on eumeter's home: a tap on nothing is the way out
                Spacer(Modifier.fillMaxWidth().height(160.dp).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = done))
            }
        }
        val pickedBoxes = placed.map { it.box }.filter { it.id in picked }
        val u = undo.current
        if (pickedBoxes.isNotEmpty()) EditPickBar(
            picked = pickedBoxes,
            onCancel = { picked = emptySet() },
            onSettings = null,
            onRemove = ::remove,
            onSize = { cs, rs ->
                var now = cells
                for (b in pickedBoxes) keyAt(b.id)?.let { now = HomeLayout.resized(now, parts, it, cs, rs, widthDp) }
                change(now, "Undo resize")
            },
            onNewDrawer = null,
            hint = "Hold a tile to pick it too.",
            undoLabel = u?.label,
            onUndo = { undo.take() },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        else if (u != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp)) {
            UndoChip(u.label, onClick = { undo.take() }, onDismiss = { undo.dismiss() })
        }
    }
}

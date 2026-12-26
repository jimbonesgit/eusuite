package com.eumeter.ui.filesmanager

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.ui.grid.EditTileLook
import com.eumeter.ui.grid.GridUndoState
import com.eumeter.ui.grid.PagedTile
import com.eumeter.ui.grid.PagedTileGrid
import com.eumeter.ui.grid.TileGridScrolls

/** eumeter's home grid: a row, and the gap between rows and columns (PanelGridLayout's, EditTileGrid's). */
internal val GRID_ROW = 36.dp
internal val GRID_GAP = 8.dp

/**
 * THE ARRANGED GRID ([FolderLayout]) — a folder on eumeter's home grid, shown
 * and arranged by the very code eumeter's home is (:ui-core grid/TilePages:
 * PanelGridLayout pages under eumeter's page dots, EditTileGrid to arrange).
 *
 * Ordinarily the tiles take their own taps ([tile] carries them) and only the
 * rows near the screen are drawn (PanelGridLayout's lazy mode), so a folder
 * of thousands of photos scrolls; a HOLD ON EMPTY SPACE starts arranging
 * ([onArrange]). Pages are eumeter's: swipe between them, the dots above
 * when there is more than one ([page] is the one shown, [onPage] follows).
 *
 * While [arranging] it is EUMETER'S EDIT MODE: drag a tile to move it
 * (neighbours bump aside, shown while the drag is in hand), drag its corner
 * to resize it, hold it at the edge to carry it to the next page (or a new
 * one), tap to pick (a hold picks too) and size the picked together on the
 * pick bar; the gear is the tile's menu ([onTileMenu]); a tap on empty space
 * puts the picked down, then leaves ([onDone]). Each change is handed up as
 * the arrangement to store ([onChange]) with words for it and for its undo
 * ([undo]'s chip, as on eumeter's home).
 *
 * [nameOf] is the arrangement key (a name within the folder); [placed] says
 * where every tile goes.
 */
@Composable
internal fun ArrangedGrid(
    items: List<Item>,
    keyOf: (Item) -> String,
    nameOf: (Item) -> String,
    placed: Map<String, FolderLayout.Cell>,
    arranging: Boolean,
    scrolls: TileGridScrolls,
    page: Int,
    onPage: (Int) -> Unit,
    undo: GridUndoState,
    onArrange: () -> Unit,
    onDone: () -> Unit,
    onChange: (after: Map<String, FolderLayout.Cell>, what: String, undoLabel: String) -> Unit,
    onTileMenu: (Item) -> Unit,
    /** The phone (its page dots' spacing); the desktop's are spaced for a pointer. */
    onPhone: Boolean,
    modifier: Modifier = Modifier,
    tile: @Composable (Item) -> Unit,
) {
    val order = remember(items) { items.map(nameOf) }
    val boxes = remember(order, placed) { FolderLayout.boxes(order, placed) }
    val tiles = remember(items, boxes, placed) {
        boxes.map { b -> val i = items[b.id.toInt()]; PagedTile(i, placed[nameOf(i)]?.page ?: 0, b) }
    }
    fun nameAt(id: Long) = order.getOrNull(id.toInt())
    fun itemAt(id: Long) = items.getOrNull(id.toInt())
    Box(modifier.fillMaxSize()) {
    PagedTileGrid(
        tiles = tiles,
        currentPage = page,
        onPageChange = onPage,
        editing = arranging,
        onEdit = onArrange,
        // a right click there is the folder's menu, which has "Arrange tiles": it used to open the menu AND start arranging
        // under it (Jim, 2026-12-17: "there is cleraly one and only one function intended")
        rightClickArranges = false,
        onDone = onDone,
        face = { i -> tile(i) },
        editLook = { i -> EditTileLook(label = i.name, face = { tile(i) }) },
        onMove = { id, c, r -> nameAt(id)?.let { n -> onChange(FolderLayout.dropped(order, placed, n, c, r), "Moved “$n”", "Undo move") } },
        onResize = { id, cs, rs, pushes ->
            nameAt(id)?.let { n -> onChange(FolderLayout.resized(order, placed, n, cs, rs, pushes), "Resized “$n”", "Undo resize") }
        },
        onSizeAll = { ids, cs, rs ->
            val names = ids.mapNotNull(::nameAt)
            onChange(FolderLayout.resizedAll(order, placed, names, cs, rs),
                if (names.size == 1) "Resized “${names[0]}”" else "Resized ${names.size}",
                if (names.size == 1) "Undo resize" else "Undo resize (${names.size})")
        },
        onMoveToPage = { id, dir ->
            nameAt(id)?.let { n ->
                val after = FolderLayout.movedToPage(order, placed, n, dir)
                onChange(after, "Moved “$n” to another page", "Undo move")
                after[n]?.let { onPage(it.page) }
            }
        },
        onSettings = { id -> itemAt(id)?.let(onTileMenu) },
        undo = undo,
        lazy = true,
        scrolls = scrolls,
        compactDots = onPhone,
    )
    // (the page in view scrolls by itself: its bar, where a mouse is used)
    EdgeBar(scrolls.of(page))
    }
}

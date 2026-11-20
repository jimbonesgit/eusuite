package com.eumeter.ui.filesmanager

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.ui.grid.EditPickBar
import com.eumeter.ui.grid.EditTileGrid
import com.eumeter.ui.grid.EditTileLook
import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.GridEdit

/** eumeter's home grid: a row, and the gap between rows and columns (PanelGridLayout's, EditTileGrid's). */
internal val GRID_ROW = 36.dp
internal val GRID_GAP = 8.dp
/** The grid never spreads wider than this (eumeter's home is one page wide on the desktop too). */
internal val ARRANGED_MAX_WIDTH = 720.dp

/**
 * THE ARRANGED GRID ([FolderLayout]) — a folder on eumeter's home grid.
 *
 * Ordinarily it is drawn in bands of rows ([FolderLayout.bands]), lazily, so a
 * folder of thousands of photos scrolls like a list; the tiles take their own
 * taps ([tile] carries them), and a HOLD ON EMPTY SPACE starts arranging
 * ([onArrange]).
 *
 * While [arranging] it is EUMETER'S EDIT MODE, the same code
 * (:ui-core grid/EditTileGrid): drag a tile to move it (neighbours bump aside,
 * shown while the drag is in hand), drag its corner to resize it, tap to pick
 * (a hold picks too) and size the picked together on the pick bar; the gear
 * is the tile's menu ([onTileMenu]); a tap on empty space puts the picked down,
 * then leaves ([onDone]). Each change is handed up as the arrangement to store
 * ([onChange]) with words for its undo.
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
    state: LazyListState,
    onArrange: () -> Unit,
    onDone: () -> Unit,
    onChange: (after: Map<String, FolderLayout.Cell>, what: String) -> Unit,
    onTileMenu: (Item) -> Unit,
    modifier: Modifier = Modifier,
    tile: @Composable (Item) -> Unit,
) {
    val density = LocalDensity.current
    val strideDp = GRID_ROW + GRID_GAP
    val stridePx = with(density) { strideDp.toPx() }
    val editScroll = rememberScrollState()
    val bands = remember(placed) { FolderLayout.bands(placed) }

    // ENTERING AND LEAVING keep the folder where it was: the lazy bands and the
    // edit grid's plain scroll measure the same rows.
    var entered by remember { mutableStateOf(arranging) }
    LaunchedEffect(arranging) {
        if (arranging == entered) return@LaunchedEffect
        entered = arranging
        if (arranging) {
            val band = bands.getOrNull(state.firstVisibleItemIndex)
            val px = (band?.first ?: 0) * stridePx + state.firstVisibleItemScrollOffset
            repeat(3) { if (editScroll.maxValue == 0) withFrameNanos { } }
            editScroll.scrollTo(px.toInt())
        } else {
            val row = (editScroll.value / stridePx).toInt()
            val b = bands.indexOfFirst { row in it }.takeIf { it >= 0 } ?: 0
            val off = (editScroll.value - (bands.getOrNull(b)?.first ?: 0) * stridePx).toInt().coerceAtLeast(0)
            runCatching { state.scrollToItem(b, off) }
        }
    }

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val w = minOf(maxWidth - 24.dp, ARRANGED_MAX_WIDTH).coerceAtLeast(0.dp)
        val cellW = (w - GRID_GAP * (GRID_COLUMNS - 1)) / GRID_COLUMNS
        fun x(c: FolderLayout.Cell): Dp = (cellW + GRID_GAP) * c.col
        fun width(c: FolderLayout.Cell): Dp = cellW * c.colSpan + GRID_GAP * (c.colSpan - 1)
        fun height(c: FolderLayout.Cell): Dp = GRID_ROW * c.rowSpan + GRID_GAP * (c.rowSpan - 1)

        if (!arranging) {
            val byBand = remember(items, placed, bands) {
                val bandOfRow = IntArray(FolderLayout.rows(placed))
                bands.forEachIndexed { b, r -> for (row in r) bandOfRow[row] = b }
                items.groupBy { i -> placed[nameOf(i)]?.row?.let { bandOfRow.getOrNull(it) } ?: -1 }
            }
            val nowArrange by rememberUpdatedState(onArrange)
            // a HOLD ON EMPTY SPACE arranges (a hold on a tile is the tile's own: it selects).
            // [tilesHere]: the tiles' rectangles in this band, in dp (left, top, width, height).
            fun Modifier.holdToArrange(tilesHere: List<List<Dp>>) = pointerInput(tilesHere) {
                detectTapGestures(onLongPress = { p ->
                    val onTile = tilesHere.any { (l, t, tw, th) ->
                        p.x >= l.toPx() && p.x <= (l + tw).toPx() && p.y >= t.toPx() && p.y <= (t + th).toPx()
                    }
                    if (!onTile) nowArrange()
                })
            }
            LazyColumn(Modifier.width(w).fillMaxHeight(), state = state) {
                items(bands.size, key = { it }) { b ->
                    val range = bands[b]
                    val here = byBand[b].orEmpty()
                    val rects = here.mapNotNull { i -> placed[nameOf(i)]?.let { c -> listOf(x(c), strideDp * (c.row - range.first), width(c), height(c)) } }
                    Box(Modifier.fillMaxWidth().height(strideDp * (range.last - range.first + 1)).holdToArrange(rects)) {
                        here.forEach { i ->
                            val c = placed[nameOf(i)] ?: return@forEach
                            key(keyOf(i)) {
                                Box(Modifier.offset(x = x(c), y = strideDp * (c.row - range.first)).size(width(c), height(c))) { tile(i) }
                            }
                        }
                    }
                }
                item { Box(Modifier.fillMaxWidth().height(160.dp).holdToArrange(emptyList())) }
            }
        } else {
            // ── EDIT MODE: eumeter's, the same code ──
            val order = remember(items) { items.map(nameOf) }
            val boxes = remember(order, placed) { FolderLayout.boxes(order, placed) }
            val tiles = remember(items, boxes) { boxes.map { b -> items[b.id.toInt()] to b } }
            var picked by remember { mutableStateOf<Set<Long>>(emptySet()) }
            var viewH by remember { mutableIntStateOf(0) }
            // only the rows on screen are drawn (with a margin); every tile still counts for placement
            val window by remember { derivedStateOf {
                val top = (editScroll.value / stridePx).toInt() / 8 * 8
                (top - 8)..(top + (viewH / stridePx).toInt() + 16)
            } }
            fun nameAt(id: Long) = order.getOrNull(id.toInt())
            val done = { if (picked.isNotEmpty()) picked = emptySet() else onDone() }
            Box(Modifier.width(w).fillMaxHeight().onSizeChanged { viewH = it.height }) {
                Column(Modifier.fillMaxSize().verticalScroll(editScroll)) {
                    EditTileGrid(
                        items = tiles,
                        boxOf = { it.second },
                        lookOf = { (i, _) -> EditTileLook(label = i.name, face = { tile(i) }) },
                        onMove = { id, c, r, _, _ -> nameAt(id)?.let { n -> onChange(FolderLayout.dropped(order, placed, n, c, r), "Moved “$n”") } },
                        onDisplace = { id, c, r, _, _ -> nameAt(id)?.let { n -> onChange(FolderLayout.dropped(order, placed, n, c, r), "Moved “$n”") } },
                        onRemove = null,
                        onOpenSettings = { id -> tiles.firstOrNull { it.second.id == id }?.let { onTileMenu(it.first) } },
                        onResizeWithPush = { id, _, _, cs, rs, pushes ->
                            nameAt(id)?.let { n -> onChange(FolderLayout.resized(order, placed, n, cs, rs, pushes), "Resized “$n”") }
                        },
                        picked = picked,
                        onTogglePick = { id -> picked = if (id in picked) picked - id else picked + id },
                        onDeadSpaceTap = done,
                        rowWindow = window,
                    )
                    // below the grid, as on eumeter's home: a tap on nothing is the way out
                    Spacer(Modifier.fillMaxWidth().height(160.dp).clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = done))
                }
                val pickedBoxes = boxes.filter { it.id in picked }
                if (pickedBoxes.isNotEmpty()) EditPickBar(
                    picked = pickedBoxes,
                    onCancel = { picked = emptySet() },
                    onSettings = { id -> tiles.firstOrNull { it.second.id == id }?.let { onTileMenu(it.first) } },
                    onRemove = null,
                    onSize = { cs, rs ->
                        val names = pickedBoxes.mapNotNull { nameAt(it.id) }
                        onChange(FolderLayout.resizedAll(order, placed, names, cs, rs),
                            if (names.size == 1) "Resized “${names[0]}”" else "Resized ${names.size}")
                    },
                    onNewDrawer = null,
                    hint = "Hold a tile to pick it too.",
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

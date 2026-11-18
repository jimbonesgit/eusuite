package com.eumeter.ui.filesmanager

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.GridEdit
import kotlin.math.floor
import kotlin.math.roundToInt

/** A row of the arranged grid: a tile's height. */
internal val ARRANGED_ROW = 132.dp
/** The grid never spreads wider than this (eumeter's home is one page wide on the desktop too). */
internal val ARRANGED_MAX_WIDTH = 720.dp

/**
 * THE ARRANGED GRID ([FolderLayout]): rows of eumeter's eight-column grid,
 * drawn lazily (a folder of thousands of photos scrolls like a list), each
 * tile at its cell.
 *
 * In [arranging] mode — eumeter's edit mode — a press on a tile picks it up,
 * a drag carries it (the grid scrolls at its edges), and the cell it would
 * land in is outlined; letting go is [onMove]. Outside it, the tiles take
 * their ordinary taps (the [tile] composable carries them).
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
    onMove: (name: String, to: FolderLayout.Cell) -> Unit,
    modifier: Modifier = Modifier,
    tile: @Composable (Item) -> Unit,
) {
    val byRow = remember(items, placed) { items.groupBy { placed[nameOf(it)]?.row ?: -1 } }
    val rows = FolderLayout.rows(placed) + if (arranging) 3 else 0     // room below the last row to drop into
    val density = LocalDensity.current
    val rowPx = with(density) { ARRANGED_ROW.toPx() }

    var dragging by remember { mutableStateOf<String?>(null) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var heightPx by remember { mutableStateOf(0) }
    val nowItems by rememberUpdatedState(items)
    val nowPlaced by rememberUpdatedState(placed)
    val nowMove by rememberUpdatedState(onMove)
    if (!arranging && dragging != null) dragging = null

    fun scrolled() = state.firstVisibleItemIndex * rowPx + state.firstVisibleItemScrollOffset

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val w = if (maxWidth < ARRANGED_MAX_WIDTH) maxWidth else ARRANGED_MAX_WIDTH
        val cellW = w / GRID_COLUMNS
        val cellPx = with(density) { cellW.toPx() }
        fun landing(): FolderLayout.Cell {
            val (c, r) = GridEdit.landingCell(pointer.x - grab.x, pointer.y - grab.y + scrolled(), cellPx, rowPx, FolderLayout.SPAN)
            return FolderLayout.Cell(c, r)
        }
        Box(Modifier.width(w).fillMaxHeight().onSizeChanged { heightPx = it.height }
            .pointerInput(arranging) {
                if (!arranging) return@pointerInput
                // Watched BEFORE the rows see it (Initial pass), so a carried tile never scrolls the grid instead:
                // a mouse picks a tile up at once; a finger after a short hold, so a swipe still scrolls.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val y0 = down.position.y + scrolled()
                    val r = floor(y0 / rowPx).toInt(); val c = floor(down.position.x / cellPx).toInt()
                    val hit = nowItems.firstOrNull { i -> nowPlaced[nameOf(i)]?.let { it.row == r && c >= it.col && c < it.col + FolderLayout.SPAN } == true }
                        ?: return@awaitEachGesture
                    if (down.type != PointerType.Mouse) {
                        val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed || (ch.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                            }
                            true
                        }
                        if (ended != null) return@awaitEachGesture   // lifted or moved off: a tap, or a scroll
                    }
                    val at = nowPlaced.getValue(nameOf(hit))
                    dragging = nameOf(hit); pointer = down.position
                    grab = Offset(down.position.x - at.col * cellPx, y0 - at.row * rowPx)
                    while (true) {
                        val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) { dragging?.let { n -> nowMove(n, landing()) }; break }
                        pointer += ch.positionChange(); ch.consume()
                    }
                    dragging = null
                }
            }) {
            LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 48.dp)) {
                items(rows, key = { it }) { r ->
                    Box(Modifier.fillMaxWidth().height(ARRANGED_ROW)) {
                        byRow[r]?.forEach { i ->
                            val c = placed[nameOf(i)] ?: return@forEach
                            androidx.compose.runtime.key(keyOf(i)) {
                                Box(Modifier.offset(x = cellW * c.col).width(cellW * FolderLayout.SPAN).fillMaxHeight()
                                    .alpha(if (dragging == nameOf(i)) 0.25f else 1f)) { tile(i) }
                            }
                        }
                    }
                }
            }
            // the carried tile, and where it would land
            val d = dragging
            if (d != null) {
                val landing = landing()
                val top = (landing.row * rowPx - scrolled()).roundToInt()
                Box(Modifier.offset { IntOffset((landing.col * cellPx).roundToInt(), top) }
                    .size(cellW * FolderLayout.SPAN, ARRANGED_ROW)
                    .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)))
                items.firstOrNull { nameOf(it) == d }?.let { i ->
                    Surface(shape = RoundedCornerShape(12.dp), shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.offset { IntOffset((pointer.x - grab.x).roundToInt(), (pointer.y - grab.y).roundToInt()) }
                            .size(cellW * FolderLayout.SPAN, ARRANGED_ROW)) { tile(i) }
                }
                // carried to an edge: the grid scrolls under it
                LaunchedEffect(d) {
                    val edge = with(density) { 56.dp.toPx() }
                    while (dragging != null) {
                        val y = pointer.y
                        val step = when { y < edge -> -(edge - y) / 3f; y > heightPx - edge -> (y - (heightPx - edge)) / 3f; else -> 0f }
                        if (step != 0f) state.scrollBy(step)
                        kotlinx.coroutines.delay(16)
                    }
                }
            }
        }
    }
}

/** A quiet hint above the grid while arranging. */
@Composable
internal fun ArrangingHint(text: String, modifier: Modifier = Modifier) =
    androidx.compose.material3.Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 6.dp))

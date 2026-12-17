package com.eumeter.ui.grid

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.composed
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.eumeter.look.EuLabel
import com.eumeter.ui.model.PanelBox
import kotlinx.coroutines.delay
import kotlin.math.abs

// ──────────────────────────────────────────────────────────────────────────────
// PAGES OF TILES — eumeter's home, for every grid of the family (Jim,
// 2026-11-20: "the whole point is its a familiar interface").
//
// eumeter's home is pages of tiles side by side: the dots above say how many
// and which (PageIndicatorDots), a swipe turns the page (HorizontalPager), a
// page scrolls down as far as its tiles go, a HOLD enters edit mode, a drag
// held at the edge carries a tile to the next page (or a new one), and a
// change made while arranging can be taken back from the undo chip. The
// pieces are ui-core's — PanelGridLayout shows a page, EditTileGrid arranges
// it, EditPickBar and UndoChip float over it — and this file puts them
// together the way eumeter's home does, for the apps whose grid is not
// eumeter's own home (eufiles' folders, eumessages' people). An app hands in
// its tiles (page + cell + span) and writes the changes to its own store.
// ──────────────────────────────────────────────────────────────────────────────

/**
 * The page a tile carried in [direction] (±1) from page [current] lands on:
 * the next existing page that way, or a new one past the last (eumeter's
 * movePanelToAdjacentPage). [pages] are the distinct pages, in order.
 */
fun adjacentPage(pages: List<Int>, current: Int, direction: Int): Int {
    val all = pages.ifEmpty { listOf(current) }
    return if (direction > 0) all.firstOrNull { it > current } ?: (maxOf(all.max(), current) + 1)
    else all.lastOrNull { it < current } ?: (minOf(all.min(), current) - 1)
}

/** The page to show when [current] is gone (its last tile moved away): the nearest one, as eumeter's home. */
fun nearestPage(pages: List<Int>, current: Int): Int =
    if (current in pages || pages.isEmpty()) current else pages.minBy { abs(it - current) }

/**
 * THE PAGES: eumeter's dots over eumeter's pager. The dots show only when
 * there is more than one page (a single page has none, as on eumeter's home);
 * [currentPage] follows the swipe as it settles ([onPageChange]) and a change
 * from outside (a dot, a tile carried over the edge) turns the pager.
 * [page] draws one page (its own vertical scroll inside). [compactDots]: the
 * phone's dot spacing (PageIndicatorDots), off for a pointer.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TilePager(
    pages: List<Int>,
    currentPage: Int,
    onPageChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compactDots: Boolean = true,
    page: @Composable (Int) -> Unit,
) {
    val list = pages.ifEmpty { listOf(0) }
    val latest by rememberUpdatedState(list)
    val onChange by rememberUpdatedState(onPageChange)
    val pagerState = rememberPagerState(initialPage = list.indexOf(currentPage).coerceAtLeast(0)) { latest.size }
    // a page emptied (its last tile carried away): the nearest page
    LaunchedEffect(currentPage, list) { if (currentPage !in list) onChange(nearestPage(list, currentPage)) }
    // turned from outside (a dot, a tile carried over the edge): the pager follows
    LaunchedEffect(currentPage, list) {
        val idx = list.indexOf(currentPage)
        if (idx >= 0 && idx != pagerState.currentPage) pagerState.animateScrollToPage(idx)
    }
    // a swipe settles: the page follows
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { idx -> latest.getOrNull(idx)?.let(onChange) }
    }
    Column(modifier) {
        if (list.size > 1) {
            PageIndicatorDots(
                pages = list,
                // driven by the pager, not the settled page, so the dots hand over mid-swipe (eumeter's home)
                currentPage = list.getOrNull(pagerState.currentPage) ?: currentPage,
                onSelect = onChange,
                modifier = Modifier.zIndex(2f).padding(top = 2.dp, bottom = 5.dp),
                compact = compactDots,
            )
            Spacer(Modifier.height(3.dp))
        } else Spacer(Modifier.height(8.dp))
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) { idx -> latest.getOrNull(idx)?.let { page(it) } }
    }
}

/**
 * EDIT MODE'S WAY OUT, as eumeter's home header has it in place of its
 * buttons while arranging: tonal (leaving is the mode's main act, not a
 * weighty commit, FAMILY_UI §10), the check and the word, 38 dp tall.
 */
@Composable
fun EditDoneButton(onDone: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(
        onClick = onDone,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
        modifier = modifier.height(38.dp),
    ) {
        Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        EuLabel("Done")
    }
}

/** A tile on a paged grid: what it is, the page it stands on, and its cell and span there (its id is [box]'s). */
class PagedTile<T>(val item: T, val page: Int, val box: GridEdit.Box)

/** A layout change that can be taken back, as eumeter's home offers it while arranging. */
class GridUndo(val label: String, val run: () -> Unit)

/** The undo on offer: the newest change only, gone after ten seconds or once taken (eumeter's layout undo). */
@Stable
class GridUndoState {
    var current by mutableStateOf<GridUndo?>(null)
        private set
    fun offer(label: String, run: () -> Unit) { current = GridUndo(label, run) }
    fun take() { val u = current ?: return; current = null; u.run() }
    fun dismiss() { current = null }
}

@Composable
fun rememberGridUndo(): GridUndoState {
    val state = remember { GridUndoState() }
    LaunchedEffect(state.current) {
        val u = state.current ?: return@LaunchedEffect
        delay(10_000)
        if (state.current === u) state.dismiss()
    }
    return state
}

/** Each page's vertical scroll, kept across edit mode and back (the same rows stay on screen) and readable by the host. */
@Stable
class TileGridScrolls {
    private val byPage = HashMap<Int, ScrollState>()
    fun of(page: Int): ScrollState = byPage.getOrPut(page) { ScrollState(0) }
    /** [page] begins scrolled to [value] (a screen come back to: drawn there from its first frame, not jumped to after). */
    fun startAt(page: Int, value: Int): TileGridScrolls { if (value > 0 && page !in byPage) byPage[page] = ScrollState(value); return this }
}

@Composable
fun rememberTileGridScrolls(): TileGridScrolls = remember { TileGridScrolls() }

// ──────────────────────────────────────────────────────────────────────────────
// A HOLD ARRANGES, WHEREVER THE SCREEN LOOKS FREE (Jim, 2026-11-23:
// "entering arrange mode … was hard when pretending to be naive user long
// holding spaces that seem available"; docs/GRID_PRINCIPLE.md, the hold rule).
//
// The rule is about the PRESS, not about a list of places: a hold arranges
// when nothing under the finger has a use for it. Whatever has one says so in
// one of two ways —
//  · it takes the press (a chip, a button, a row, a slider, a graph that is
//    tapped and scrubbed: Compose's own detectors consume it), or
//  · it is marked [ownsHold] (words a hold selects, a map a hold pins): a hold
//    there is that part's, though it lets the press pass.
// Everything else — margins, the gaps between tiles, a tile's own padding,
// its headings and labels, the space under the page — arranges. A press that
// travels (a scroll, a swipe to the next page) is not a hold.
// ──────────────────────────────────────────────────────────────────────────────

/** The press some part of the screen has claimed for a hold of its own ([ownsHold]). */
private object HoldClaim { var downAt = Long.MIN_VALUE }

/** This part has a hold of its own (words that a hold selects): a hold here never arranges ([arrangeOnHold]). */
fun Modifier.ownsHold(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent()
            e.changes.firstOrNull { it.changedToDownIgnoreConsumed() }?.let { HoldClaim.downAt = it.uptimeMillis }
        }
    }
}

/**
 * A hold anywhere inside that nothing there has a use for calls [onArrange]
 * (see the rule above); so does a right-click, the mouse's hold. [free] may
 * rule a point out (a tile whose hold is its own to answer).
 */
fun Modifier.arrangeOnHold(
    enabled: Boolean = true,
    free: (Offset) -> Boolean = { true },
    /** False where a right click there has a menu of its own (eufiles'): it is that alone. */
    rightClick: Boolean = true,
    onArrange: () -> Unit,
): Modifier = composed {
    if (!enabled) return@composed this
    val arrange by rememberUpdatedState(onArrange)
    val isFree by rememberUpdatedState(free)
    val haptics = LocalHapticFeedback.current
    pointerInput(Unit) {
        awaitEachGesture {
            var down: PointerInputChange? = null
            var secondary = false
            while (down == null) {
                val e = awaitPointerEvent()
                val ch = e.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: continue
                // taken by what is under it, claimed by it, or on a tile that answers its own hold
                if (ch.isConsumed || HoldClaim.downAt == ch.uptimeMillis || !isFree(ch.position)) return@awaitEachGesture
                down = ch
                secondary = e.buttons.isSecondaryPressed
            }
            if (secondary) { if (rightClick) arrange(); return@awaitEachGesture }
            val first = down ?: return@awaitEachGesture
            val start = first.position
            val id = first.id
            val moved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var gone = false
                while (!gone) {
                    val e = awaitPointerEvent()
                    val ch = e.changes.firstOrNull { it.id == id }
                    gone = ch == null || !ch.pressed || ch.isConsumed || (ch.position - start).getDistance() > viewConfiguration.touchSlop
                }
                true
            }
            if (moved == null) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                arrange()
                // the lift that follows is not a tap on whatever is there by then
                while (true) {
                    val e = awaitPointerEvent()
                    e.changes.forEach { it.consume() }
                    if (e.changes.none { it.pressed }) break
                }
            }
        }
    }
}

/**
 * A right click NOTHING INSIDE TOOK: the empty space's own. A thing inside that answered it (its menu, Modifier.mouseButtons) has
 * had the press, and it is never two things (Jim, 2026-12-17: "mouse clicks or taps being taken as more than one thing
 * when there is cleraly one and only one function intended").
 */
@Composable
fun Modifier.freeRightClick(run: (Offset) -> Unit): Modifier {
    val now by rememberUpdatedState(run)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Main)
                if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Press && e.buttons.isSecondaryPressed && e.changes.none { it.isConsumed }) {
                    e.changes.forEach { it.consume() }; now(e.changes.first().position)
                }
            }
        }
    }
}

/** eumeter's home is one page wide on the desktop too: a grid never spreads wider than this. */
val TILE_GRID_MAX_WIDTH = 720.dp

/**
 * A GRID OF TILES IN PAGES, as eumeter's home: [TilePager] over pages each
 * shown by [PanelGridLayout] and arranged by [EditTileGrid].
 *
 * Ordinarily every tile is its own [face] (taking its own taps); a HOLD on
 * empty space, or a right-click there, enters edit mode ([onEdit]) — a hold
 * on a tile is the tile's own to answer (eumeter's tiles enter edit mode).
 * Empty space is ALL of it ([arrangeOnHold]): the gaps between tiles, the
 * margins beside the grid, everything under the last tile to the foot of
 * the screen.
 * While [editing]: drag to move (neighbours bump aside while the drag is in
 * hand), drag a corner to resize, hold at the grid's edge to carry the tile
 * to the next page ([onMoveToPage]), tap (or hold, or right-click) to pick and
 * size the picked together on [EditPickBar]; a tap on empty space puts the
 * picked down, then leaves ([onDone]). [undo]'s chip floats over the grid
 * while arranging, as on eumeter's home (inside the pick bar while tiles are
 * picked). [lazy]: only the rows near the screen are drawn (thousands of
 * tiles), every tile still counts for placement.
 */
@Composable
fun <T> PagedTileGrid(
    tiles: List<PagedTile<T>>,
    currentPage: Int,
    onPageChange: (Int) -> Unit,
    editing: Boolean,
    onEdit: () -> Unit,
    onDone: () -> Unit,
    face: @Composable (T) -> Unit,
    editLook: (T) -> EditTileLook,
    onMove: (id: Long, col: Int, row: Int) -> Unit,
    onResize: (id: Long, colSpan: Int, rowSpan: Int, pushes: List<Triple<Long, Int, Int>>) -> Unit,
    onSizeAll: (ids: List<Long>, colSpan: Int, rowSpan: Int) -> Unit,
    onMoveToPage: ((id: Long, direction: Int) -> Unit)?,
    modifier: Modifier = Modifier,
    onRemove: ((Long) -> Unit)? = null,
    onSettings: ((Long) -> Unit)? = null,
    undo: GridUndoState? = null,
    lazy: Boolean = false,
    scrolls: TileGridScrolls = rememberTileGridScrolls(),
    maxWidth: Dp = TILE_GRID_MAX_WIDTH,
    pickHint: String = "Hold a tile to pick it too.",
    /** The phone's dot spacing (false where a pointer clicks the dots: the desktop). */
    compactDots: Boolean = true,
    /** Does a right click on empty space arrange ([arrangeOnHold])? */
    rightClickArranges: Boolean = true,
) {
    var picked by remember { mutableStateOf<Set<Long>>(emptySet()) }
    if (!editing && picked.isNotEmpty()) picked = emptySet()
    val done = { if (picked.isNotEmpty()) picked = emptySet() else onDone() }
    val pages = remember(tiles) { tiles.map { it.page }.distinct().sorted() }
    val density = LocalDensity.current
    val strideDp = 36.dp + 8.dp
    val stridePx = with(density) { strideDp.toPx() }
    val gapPx = with(density) { 8.dp.toPx() }
    val edit by rememberUpdatedState(onEdit)

    Box(modifier.fillMaxSize()) {
        TilePager(pages, currentPage, onPageChange, Modifier.fillMaxSize(), compactDots = compactDots) { page ->
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val w = minOf(this.maxWidth - 24.dp, maxWidth).coerceAtLeast(0.dp)
                val viewPx = constraints.maxHeight
                val scroll = scrolls.of(page)
                val here = remember(tiles, page) { tiles.filter { it.page == page } }
                // only the rows on screen are drawn (with a margin); every tile still counts for placement
                val window by remember(lazy, viewPx, scroll) { derivedStateOf {
                    if (!lazy) null else {
                        val top = (scroll.value / stridePx).toInt() / 8 * 8
                        (top - 8)..(top + (viewPx / stridePx).toInt() + 16)
                    }
                } }
                val boxes = remember(here) { here.map { it.box } }
                val widthPx = with(density) { w.toPx() }
                val leftPx = (constraints.maxWidth - widthPx) / 2f
                val cellW = (widthPx - gapPx * (GRID_COLUMNS - 1)) / GRID_COLUMNS
                // (a point of the whole page area: is a tile under it?)
                fun onTile(p: Offset): Boolean {
                    val x = p.x - leftPx; val y = p.y + scroll.value
                    return boxes.any { b ->
                        val l = b.col * (cellW + gapPx); val t = b.row * stridePx
                        x >= l && x <= l + b.colSpan * cellW + (b.colSpan - 1) * gapPx &&
                            y >= t && y <= t + b.rowSpan * stridePx - gapPx
                    }
                }
                // a HOLD (or a right-click) on empty space arranges, as on eumeter's home: between the
                // tiles, beside the grid, under it to the foot of the screen
                Box(Modifier.fillMaxSize().arrangeOnHold(enabled = !editing, free = { !onTile(it) }, rightClick = rightClickArranges) { edit() }, contentAlignment = Alignment.TopCenter) {
                Column(Modifier.width(w).fillMaxHeight().verticalScroll(scroll)) {
                    if (!editing) {
                        PanelGridLayout(
                            items = here.map { t ->
                                PanelGridItem(PanelBox(id = t.box.id, gridCol = t.box.col, gridRow = t.box.row,
                                    gridColSpan = t.box.colSpan, gridRowSpan = t.box.rowSpan, gridPage = page)) { face(t.item) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            rowWindow = window,
                        )
                        Spacer(Modifier.fillMaxWidth().height(160.dp))
                    } else {
                        EditTileGrid(
                            items = here,
                            boxOf = { it.box },
                            lookOf = { editLook(it.item) },
                            onMove = { id, c, r, _, _ -> onMove(id, c, r) },
                            onDisplace = { id, c, r, _, _ -> onMove(id, c, r) },
                            onRemove = onRemove?.let { rm -> { id: Long -> picked = picked - id; rm(id) } },
                            onOpenSettings = onSettings,
                            onResizeWithPush = { id, _, _, cs, rs, pushes -> onResize(id, cs, rs, pushes) },
                            onMoveToPage = onMoveToPage,
                            picked = picked,
                            onTogglePick = { id -> picked = if (id in picked) picked - id else picked + id },
                            onDeadSpaceTap = done,
                            rowWindow = window,
                            // a right-click is the mouse's hold (no touch has a second button, so the phone is untouched)
                            secondaryIsHold = true,
                        )
                        // below the grid, as on eumeter's home: a tap on nothing is the way out
                        Spacer(Modifier.fillMaxWidth().height(160.dp).clickable(
                            interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = done))
                    }
                }
                }
            }
        }
        // THE UNDO OUTLIVES DONE (walkthrough 2026-11-21): a change made just
        // before leaving edit mode keeps its chip for the rest of its ten
        // seconds, on every grid alike (eumeter's home, the desktop's, here).
        run {
            val pickedBoxes = if (editing) tiles.map { it.box }.filter { it.id in picked } else emptyList()
            val u = undo?.current
            if (pickedBoxes.isNotEmpty()) EditPickBar(
                picked = pickedBoxes,
                onCancel = { picked = emptySet() },
                onSettings = onSettings,
                onRemove = onRemove?.let { rm -> { id: Long -> picked = picked - id; rm(id) } },
                onSize = { cs, rs -> onSizeAll(pickedBoxes.map { it.id }, cs, rs) },
                onNewDrawer = null,
                hint = pickHint,
                undoLabel = u?.label,
                onUndo = { undo?.take() },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            // a change still fresh with nothing picked (or after Done): its undo stays at hand (eumeter's home)
            else if (u != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp).zIndex(50f)) {
                UndoChip(u.label, onClick = { undo?.take() }, onDismiss = { undo?.dismiss() })
            }
        }
    }
}

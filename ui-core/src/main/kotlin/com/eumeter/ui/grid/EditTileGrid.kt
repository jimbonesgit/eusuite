package com.eumeter.ui.grid

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.eumeter.look.EuLabel
import com.eumeter.ui.gesture.GestureSpec
import kotlin.math.abs
import kotlin.math.roundToInt

// ──────────────────────────────────────────────────────────────────────────────
// EDIT MODE — ONE GRID FOR THE FAMILY (2026-11-20).
//
// This is eumeter's home edit grid, moved here out of the phone's HomeScreen
// unchanged so that every app that arranges tiles arranges them with the SAME
// code (Jim: "match eumeter" means the same code, not an imitation). eumeter
// adapts its panels to it in the app (HomeScreen's EditPanelGrid); eufiles
// adapts its files and folders (filesmanager/FolderLayout).
//
// Edit-mode grid: ONE pointerInput at the root handles all gestures.
// Tiles are purely visual (no nested pointerInputs to fight). On DOWN we
// manually hit-test which tile and which zone (settings pill / remove pill
// / resize pill / tile body) was touched, then dispatch.
//
// Drag-to-move uses ABSOLUTE finger tracking with a grab-offset so the
// widget stays anchored to the finger — Android-homescreen feel.
//
// The placement questions are GridEdit's (one implementation, tested). The
// geometry and the tuning are eumeter's: 8 columns, 36 dp rows, 8 dp gaps,
// GestureSpec's slops and dwells.
// ──────────────────────────────────────────────────────────────────────────────

/** A hold this long on a tile, released without a drag, PICKS it (eumeter's edit mode). */
const val PICK_HOLD_MS = 450L

/** Edit-mode pills by tile shape: CORNERS = gear, X, resize; ROW/COLUMN = a
 *  two-cell strip with gear and resize at its ends (delete via the pick bar);
 *  NONE = a single cell, all controls in the pick bar. */
enum class EditPills { CORNERS, ROW, COLUMN, NONE }

fun editPillsFor(colSpan: Int, rowSpan: Int): EditPills = when {
    colSpan > 1 && rowSpan > 1 -> EditPills.CORNERS
    colSpan > 1                -> EditPills.ROW
    rowSpan > 1                -> EditPills.COLUMN
    else                       -> EditPills.NONE
}

/** What a tile shows in edit mode. [face] is the tile's own face, drawn inert
 *  under the edit chrome; without one, [label] is written on a plain tile. */
class EditTileLook(
    val label: String,
    /** A tile that holds others (a drawer): secondary outline, the count badge. */
    val isCompound: Boolean = false,
    /** A fixed fill (a spacer's colour) in place of the face. */
    val background: Color? = null,
    /** The count on the faceless compound's badge. */
    val badgeCount: Int = 0,
    val face: (@Composable () -> Unit)? = null,
)

/** An undo offered on the grid, anchored to the tile it concerns. [below]:
 *  under the tile (a merge, a drawer drop); otherwise centred on it (where a
 *  removed tile stood). */
class EditUndo(
    val label: String,
    val anchor: GridEdit.Box,
    val below: Boolean,
    val onClick: () -> Unit,
    val onDismiss: () -> Unit,
)

/**
 * THE EDIT GRID. [items] are one page's top-level tiles; [boxOf] says where
 * each stands (and what it is to the placement rules); [lookOf] what it shows.
 *
 * A null [onRemove] / [onOpenSettings] means tiles wear no ✕ / gear (and the
 * corner is plain tile); a null [onMoveToPage] means there are no pages to
 * carry a tile to. [opensFolder]: a tap opens the tile's folder popup
 * ([folderPopup], anchored under [folderAnchor]) instead of picking it.
 * [rowWindow], when given, limits the tiles DRAWN to those meeting these rows
 * (a folder of thousands of files); every tile still counts for placement.
 */
@Composable
fun <T> EditTileGrid(
    items            : List<T>,
    boxOf            : (T) -> GridEdit.Box,
    lookOf           : (T) -> EditTileLook,
    onMove           : (id: Long, col: Int, row: Int, colSpan: Int, rowSpan: Int) -> Unit,
    onDisplace       : (movingId: Long, newCol: Int, newRow: Int, newColSpan: Int, newRowSpan: Int) -> Unit,
    onCompound       : (movingId: Long, targetId: Long) -> Unit = { _, _ -> },
    onRemove         : ((id: Long) -> Unit)?,
    onOpenSettings   : ((id: Long) -> Unit)?,
    onResizeWithPush : (panelId: Long, pcol: Int, prow: Int, finCs: Int, finRs: Int, pushes: List<Triple<Long, Int, Int>>) -> Unit = { _, _, _, _, _, _ -> },
    onMoveToPage     : ((id: Long, direction: Int) -> Unit)? = null,
    /** Is there a page on that side (-1, +1)? Letting go at the edge goes to one that exists; a new one takes a hold. */
    hasPageBeside    : (direction: Int) -> Boolean = { false },
    /** A tile was dropped on a door — the caller's informed flow. */
    onDropOnDoor     : (panelId: Long, doorPanelId: Long) -> Unit = { _, _ -> },
    onEdgeHover      : (Int?) -> Unit = {},
    opensFolder      : (T) -> Boolean = { false },
    externalDragId   : Long? = null,
    /** The bump preview of the drag [externalDragId] names (or the bump its
     *  drop just made, while that settles) — this grid draws the tiles. */
    externalBump     : List<GridBump> = emptyList(),
    picked           : Set<Long> = emptySet(),
    onTogglePick     : (Long) -> Unit = {},
    onPutPickedInto  : (drawerPanelId: Long) -> Unit = {},
    onDeadSpaceTap   : () -> Unit = {},
    openFolderId     : Long? = null,
    onOpenFolder     : (Long) -> Unit = {},
    onCloseFolder    : () -> Unit = {},
    /** Where the open folder's popup hangs from (the top-level tile holding it). */
    folderAnchor     : GridEdit.Box? = null,
    folderPopup      : (@Composable (Modifier) -> Unit)? = null,
    undos            : List<EditUndo> = emptyList(),
    /** Drawn over a tile, inside its box (eumeter: a super-room window's border). */
    tileOverlay      : @Composable BoxScope.(T) -> Unit = {},
    rowWindow        : IntRange? = null,
    /** THE POINTER DIALECT (desktop): a secondary-button press on a tile is
     *  that pointer's HOLD — it picks the tile on release, as a held finger
     *  does, and never drags, resizes or presses a pill (outside edit mode a
     *  right-click is already the hold: PanelGestures). Off, every button is
     *  the one finger the phone has. */
    secondaryIsHold  : Boolean = false,
    /** The gap between cells (eumeter's 8 dp). A page of content, whose tiles
     *  bring their own air, passes none. */
    gap              : Dp = 8.dp,
    /** A PAGE OF CONTENT (docs/GRID_PRINCIPLE.md): where each grid row begins,
     *  in pixels, when the tiles are as tall as what they say ([GridRows],
     *  [contentRowTops]) — the tiles are then arranged at the size and place
     *  they have when looked at. Null: eumeter's even 36 dp rows. */
    rowTops          : List<Float>? = null,
    /** The span a tile may take while its corner is dragged (an app's own
     *  limits: never narrower than it can be read, never taller than it may
     *  be). The drag shows only what the drop will keep. Null: any span. */
    spanLimit        : ((id: Long, colSpan: Int, rowSpan: Int) -> Pair<Int, Int>)? = null,
    /** Which tiles wear the gear, where there is one ([onOpenSettings]). */
    hasSettings      : (T) -> Boolean = { true },
    modifier         : Modifier = Modifier,
) {
    val density      = LocalDensity.current
    val haptics      = LocalHapticFeedback.current
    val gapPx        = with(density) { gap.toPx() }
    val cellHeightPx = with(density) { 36.dp.toPx() }
    // Page-edge drop zone width — drops here move the panel to the adjacent page.
    val pageEdgePx   = with(density) { GestureSpec.PAGE_FLIP_EDGE_DP.toPx() }
    // 28dp pill + 4dp padding from corner edge (with a little slack)
    val pillZonePx   = with(density) { 36.dp.toPx() }
    // Drift thresholds — pulled from GestureSpec so they scale with density
    // and stay consistent with the rest of the gesture system (see §3 invariants).
    val tapSlopPx    = with(density) { GestureSpec.TAP_MAX_DRIFT_DP.toPx() }
    val dragSlopPx   = with(density) { GestureSpec.DRAG_ACTIVATE_DP.toPx() }

    // Keep gesture lambda's view of the tile list fresh without restarting the coroutine.
    val boxes            = remember(items) { items.map(boxOf) }
    val itemsLatest      by rememberUpdatedState(newValue = items)
    val boxesLatest      by rememberUpdatedState(newValue = boxes)
    val openFolderLatest by rememberUpdatedState(newValue = openFolderId)
    val opensFolderLatest by rememberUpdatedState(newValue = opensFolder)
    val spanLimitLatest  by rememberUpdatedState(newValue = spanLimit)
    val hasSettingsLatest by rememberUpdatedState(newValue = hasSettings)
    // (the gesture outlives a recomposition: a host that says "this page" in it would answer for a page long left)
    val pageBesideLatest by rememberUpdatedState(newValue = hasPageBeside)
    val moveToPageLatest by rememberUpdatedState(newValue = onMoveToPage)
    val pageCarry        = onMoveToPage != null
    val canRemove        = onRemove != null
    val canSettings      = onOpenSettings != null

    // ── Drag-to-move state ────────────────────────────────────────────────
    var dragId      by remember { mutableStateOf<Long?>(null) }
    var dragColSpan by remember { mutableStateOf(1) }
    var dragRowSpan by remember { mutableStateOf(1) }
    var dragGrabX   by remember { mutableStateOf(0f) }   // finger offset from tile top-left
    var dragGrabY   by remember { mutableStateOf(0f) }
    var fingerX     by remember { mutableStateOf(0f) }   // current finger position (canvas-local)
    var fingerY     by remember { mutableStateOf(0f) }
    var dragHeightPx by remember { mutableStateOf(0f) }  // the dragged tile's own height (rows may be uneven)
    // The bump a DISPLACE drop just made, held on screen until the store
    // brings the tile's new cell — see BUMP_SETTLE_MS.
    var settlingBump by remember { mutableStateOf<List<GridBump>>(emptyList()) }
    // The cell each settling tile stood on when it was bumped: once the store
    // has put it anywhere else, the write has landed and the slide is over
    // (an app's store may tidy the page as it writes, so "anywhere else" and
    // not only "the previewed cell").
    var settlingFrom by remember { mutableStateOf<Map<Long, Pair<Int, Int>>>(emptyMap()) }
    var settlingIsResize by remember { mutableStateOf(false) }
    LaunchedEffect(settlingBump) {
        if (settlingBump.isNotEmpty()) {
            kotlinx.coroutines.delay(BUMP_SETTLE_MS)
            settlingBump = emptyList()
        }
    }
    val pickedLatest by rememberUpdatedState(newValue = picked)

    // ── Resize state ──────────────────────────────────────────────────────
    var resizeId       by remember { mutableStateOf<Long?>(null) }
    var resizeColSpan  by remember { mutableStateOf(1) }
    var resizeRowSpan  by remember { mutableStateOf(1) }
    // RESIZING PUSHES WHILE IT IS DRAGGED (Jim, 2026-11-23: "dragging to
    // move tiles does displace well, drag to resize just blocks"): the tiles
    // the growing corner covers slide down as it grows and back as it comes
    // back — GridEdit.resizePushesFor, the release's own call.
    var resizeBump     by remember { mutableStateOf<List<GridBump>>(emptyList()) }
    // The tile as it stood when its corner was taken, and whether the corner
    // has been let go: the new size is held until the store brings it (or a
    // moment passes), so the tile does not blink back to its old size.
    var resizeFrom     by remember { mutableStateOf<GridEdit.Box?>(null) }
    var resizeSettling by remember { mutableStateOf(false) }
    LaunchedEffect(resizeSettling) {
        if (resizeSettling) {
            kotlinx.coroutines.delay(BUMP_SETTLE_MS)
            if (resizeSettling) { resizeSettling = false; resizeId = null }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val widthPx     = with(density) { maxWidth.toPx() }
        val cellWidthPx = (widthPx - gapPx * (GRID_COLUMNS - 1)) / GRID_COLUMNS
        val colStride   = cellWidthPx + gapPx
        val rowStride   = cellHeightPx + gapPx
        // Where the rows stand: even (eumeter's), or as the content makes them.
        val rows        = remember(rowTops, rowStride, cellHeightPx, gapPx) { GridRows(rowTops, rowStride, cellHeightPx, gapPx) }
        val rowsLatest  by rememberUpdatedState(newValue = rows)
        // The pills a tile wears: by its span — and, where rows are as tall as
        // their content, by the height it really has: a tile of several rows
        // that stands lower than two pills (a row of chips) wears a row's.
        val twoPillsPx = with(density) { 68.dp.toPx() }
        fun pillsOf(b: GridEdit.Box, r: GridRows): EditPills {
            val bySpan = editPillsFor(b.colSpan, b.rowSpan)
            return if (r.isEven || r.height(b.row, b.rowSpan) >= twoPillsPx) bySpan
            else if (bySpan == EditPills.CORNERS) EditPills.ROW
            else if (bySpan == EditPills.COLUMN) EditPills.NONE
            else bySpan
        }
        // The dragged tile's centre, as the placement rules read it (on even rows).
        fun dragCentre(): Pair<Float, Float> {
            val r = rowsLatest
            return if (r.isEven) GridEdit.tileCentre(fingerX, fingerY, dragGrabX, dragGrabY, dragColSpan, dragRowSpan, cellWidthPx, cellHeightPx, gapPx)
            else (fingerX - dragGrabX + (dragColSpan * cellWidthPx + (dragColSpan - 1) * gapPx) / 2f) to
                r.even(fingerY - dragGrabY + dragHeightPx / 2f)
        }

        // Canvas height = enough for existing tiles + 2 rows slack for drop targets.
        val maxRowEnd      = boxes.maxOfOrNull { it.row + it.rowSpan } ?: 4
        val canvasRows     = maxRowEnd + 2
        // ROOM FOR THE FOLDER POPUP. The popup anchors BELOW its panel as a
        // child of this canvas Box — and Compose never hit-tests a child
        // outside its parent's bounds. A compound on the grid's bottom rows
        // hung its popup past the canvas edge: fully drawn, completely
        // untouchable — reorder, gear, detach all dead (Jim). The grid
        // growing downward is what turned this on: every new panel pushed
        // the compounds nearer the edge. While a folder is open the canvas
        // extends far enough that the popup always lies inside it (the
        // extra space is just scrollable emptiness below the grid).
        val canvasHeightDp = with(density) { (rows.top(maxRowEnd) + (canvasRows - maxRowEnd) * rowStride).toDp() } +
            (if (openFolderId != null) 640.dp else 0.dp)

        // Ghost (landing target) cell — recomputes only when finger crosses a cell boundary.
        var leaving by remember { mutableStateOf(false) }
        val ghost by remember(colStride, rowStride) {
            derivedStateOf {
                val id = dragId ?: return@derivedStateOf null
                // at a lit edge it goes to the page there: no place is drawn for it on this one
                if (leaving) return@derivedStateOf null
                val wx = fingerX - dragGrabX
                val wy = fingerY - dragGrabY
                val gc = (wx / colStride).roundToInt().coerceIn(0, GRID_COLUMNS - dragColSpan)
                val gr = (rowsLatest.even(wy) / rowStride).roundToInt().coerceAtLeast(0)
                val (px, py) = dragCentre()
                Triple(gc, gr, GridEdit.ghostStateFor(id, gc, gr, dragColSpan, dragRowSpan, boxesLatest, px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx))
            }
        }

        // Compound target — the tile the drag would merge into on release.
        val compoundTargetId by remember {
            derivedStateOf {
                val g = ghost ?: return@derivedStateOf null
                val (gc, gr, gs) = g
                if (gs != GridEdit.GhostState.COMPOUND) return@derivedStateOf null
                val (px, py) = dragCentre()
                GridEdit.dropTargetFor(
                    dragId ?: return@derivedStateOf null, gc, gr, dragColSpan, dragRowSpan, boxesLatest,
                    px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
                )
            }
        }

        // THE BUMP PREVIEW (Jim, 2026-09-30: "live movement options before
        // dropping to show where things go like android home screen"): the
        // neighbour a DISPLACE drop would bump, and the cell it would land
        // in, shown while the drag is still in hand. Keyed on the ghost, so
        // it is asked again only when the landing cell or its state changes
        // — not per pixel.
        // After a beat (DISPLACE_DWELL_MS): the covered tiles stay put
        // while the finger is still deciding between a join and a bump.
        var liveBump by remember { mutableStateOf<List<GridBump>>(emptyList()) }
        LaunchedEffect(ghost, items) {
            val g  = ghost
            val id = dragId
            if (g == null || id == null || g.third != GridEdit.GhostState.DISPLACE) { liveBump = emptyList(); return@LaunchedEffect }
            if (liveBump.isEmpty()) kotlinx.coroutines.delay(GestureSpec.DISPLACE_DWELL_MS)
            liveBump = bumpFor(id, g.first, g.second, dragColSpan, dragRowSpan, boxes)
        }

        // Pulsing glow animation shown on the compound target tile.
        // (only while there is one: an endless animation keeps the whole screen being drawn again, seen or not)
        val compoundGlowAlpha = if (compoundTargetId == null) 0f else rememberInfiniteTransition(label = "compoundGlow").animateFloat(
            initialValue   = 0.25f,
            targetValue    = 0.75f,
            animationSpec  = infiniteRepeatable(
                animation    = tween(durationMillis = 600),
                repeatMode   = RepeatMode.Reverse,
            ),
            label = "compoundGlowAlpha",
        ).value

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(canvasHeightDp),
        ) {
            // ── 1. Visual tiles (no pointerInputs; root gesture surface handles all input) ──
            itemsLatest.forEachIndexed { index, item ->
                val box = boxesLatest.getOrNull(index) ?: boxOf(item)
                // (a corner let go: the dragged size, until the store has changed the tile)
                val resizing = resizeId == box.id && !(resizeSettling && box != resizeFrom)
                val effective = if (resizing) box.copy(colSpan = resizeColSpan, rowSpan = resizeRowSpan) else box
                val isDragging = dragId == box.id || externalDragId == box.id
                if (rowWindow != null && !isDragging &&
                    (effective.row > rowWindow.last || effective.row + effective.rowSpan - 1 < rowWindow.first)) return@forEachIndexed
                // Keyed by id only when windowed (tiles come and go with the
                // scroll); eumeter's whole-page grid composes as it always did.
                KeyedIf(rowWindow != null, box.id) {
                val tileW = effective.colSpan * cellWidthPx + (effective.colSpan - 1) * gapPx
                // As tall as its rows stand — and, its corner in hand, a row more or less per row dragged.
                val tileH = (rows.height(box.row, box.rowSpan) + (effective.rowSpan - box.rowSpan) * rowStride)
                    .coerceAtLeast(minOf(cellHeightPx, rows.height(box.row, box.rowSpan)))
                // Drawing only: the bumped tile slides to its previewed cell
                // and back; its stored cell is not touched until release.
                val moveBump = liveBump.firstOrNull { it.id == box.id }
                val sizeBump = if (moveBump != null) null else resizeBump.firstOrNull { it.id == box.id }
                val settling = settlingBump.firstOrNull {
                    it.id == box.id && (settlingFrom[box.id].let { f -> f == null || f == (box.col to box.row) } || (it.col == box.col && it.row == box.row))
                }
                val bumpSlide = rememberBumpSlide(
                    box.id,
                    moveBump ?: sizeBump
                        ?: externalBump.firstOrNull { it.id == box.id }
                        ?: settling,
                    effective.col, effective.row, colStride, rowStride,
                    // Uneven rows: a moved tile slides to where its new row stands; a tile pushed by a
                    // growing corner slides as far as the corner grew (its new row has no place yet).
                    rowTop = when {
                        rows.isEven -> null
                        sizeBump != null || (moveBump == null && settling != null && settlingIsResize) -> { r -> rows.top(box.row) + (r - box.row) * rowStride }
                        else -> rows::top
                    },
                )

                Box(
                    modifier = Modifier.offset {
                        IntOffset(
                            (effective.col * colStride).roundToInt(),
                            rows.top(effective.row).roundToInt(),
                        ) + bumpSlide()
                    },
                ) {
                    EditTileFrame(
                        look                = if (isDragging) null else lookOf(item),
                        widthPx             = tileW,
                        heightPx            = tileH,
                        isOriginPlaceholder = isDragging,
                        isCompoundTarget    = (!isDragging && compoundTargetId == box.id),
                        compoundGlowAlpha   = if (!isDragging && compoundTargetId == box.id) compoundGlowAlpha else 0f,
                        pills               = if (rows.isEven) editPillsFor(effective.colSpan, effective.rowSpan) else pillsOf(box, rows),
                        picked              = box.id in picked,
                        showSettings        = canSettings && hasSettings(item),
                        showRemove          = canRemove,
                    )
                    tileOverlay(item)
                }
                }
            }

            // ── 2. Landing ghost outline (only during drag) ───────────────────
            val g = ghost
            if (g != null) {
                val (gc0, gr0, gs) = g
                // A JOIN OUTLINES WHAT IT JOINS (Jim, 2026-10-31: "add to
                // drawer seems centered on bottom right of panel … weirdly
                // uncentered"): the moving tile's landing cell sat in one
                // corner of a bigger drawer; the drawer itself is the target.
                val joinTgt = if (gs == GridEdit.GhostState.COMPOUND || gs == GridEdit.GhostState.ROOM_DROP)
                    dragCentre().let { (px, py) ->
                        GridEdit.dropTargetFor(
                            dragId ?: -1L, gc0, gr0, dragColSpan, dragRowSpan, boxesLatest,
                            px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
                        )
                    }?.let { t -> boxesLatest.firstOrNull { it.id == t } }
                else null
                EditGhostOutline(
                    state = gs,
                    col = joinTgt?.col ?: gc0, row = joinTgt?.row ?: gr0,
                    colSpan = joinTgt?.colSpan ?: dragColSpan, rowSpan = joinTgt?.rowSpan ?: dragRowSpan,
                    colStride = colStride, rowStride = rowStride, cellWidthPx = cellWidthPx, cellHeightPx = cellHeightPx, gapPx = gapPx,
                    // uneven rows: where the row stands; as tall as what is joined, or as the dragged tile is
                    topPx = if (rows.isEven) null else rows.top(joinTgt?.row ?: gr0),
                    heightPx = if (rows.isEven) null else joinTgt?.let { rows.height(it.row, it.rowSpan) } ?: dragHeightPx,
                )
            }

            // ── 3. Floating tile (follows finger; rendered on top) ───────────
            val floatId = dragId
            if (floatId != null) {
                val floatIndex = boxesLatest.indexOfFirst { it.id == floatId }
                val floatItem = itemsLatest.getOrNull(floatIndex)
                if (floatIndex >= 0 && floatItem != null) {
                    val floatW = dragColSpan * cellWidthPx + (dragColSpan - 1) * gapPx
                    val floatH = if (rows.isEven) dragRowSpan * cellHeightPx + (dragRowSpan - 1) * gapPx else dragHeightPx
                    EditTileFrame(
                        look                = lookOf(floatItem),
                        widthPx             = floatW,
                        heightPx            = floatH,
                        isOriginPlaceholder = false,
                        isFloating          = true,
                        showSettings        = canSettings && hasSettings(floatItem),
                        showRemove          = canRemove,
                        modifier            = Modifier
                            .offset {
                                IntOffset(
                                    (fingerX - dragGrabX).roundToInt(),
                                    (fingerY - dragGrabY).roundToInt(),
                                )
                            }
                            .zIndex(20f)
                            .shadow(elevation = 16.dp, shape = MaterialTheme.shapes.medium),
                    )
                }
            }

            // Page-edge drop zones are drawn by the host (full height),
            // driven by onEdgeHover.

            // ── 4. Gesture surface (LAST sibling = topmost, gets pointer events first) ──
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(30f)
                    .pointerInput(colStride, rowStride) {
                        // ── Normal gesture loop ─────────────────────────────────────────
                        awaitEachGesture {
                            // awaitFirstDown hears only a mouse's PRIMARY button;
                            // the pointer dialect needs the secondary press too.
                            val down = if (secondaryIsHold) awaitPrimaryOrSecondaryDown()
                                else awaitFirstDown(requireUnconsumed = false)
                            val secondaryHold = secondaryIsHold && currentEvent.buttons.isSecondaryPressed
                            val dx   = down.position.x
                            val dy   = down.position.y
                            val list = boxesLatest

                            // If a folder is open, any touch that reaches this gesture surface
                            // (i.e. was NOT consumed by the folder popup above) closes the folder.
                            if (openFolderLatest != null) {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    ch.consume()
                                    if (!ch.pressed) { onCloseFolder(); break }
                                }
                                return@awaitEachGesture
                            }

                            // Hit-test: find the tile under the finger (if any).
                            val hitIndex = list.indexOfFirst { p ->
                                val tx = p.col * colStride
                                val ty = rowsLatest.top(p.row)
                                val tw = p.colSpan * cellWidthPx + (p.colSpan - 1) * gapPx
                                val th = rowsLatest.height(p.row, p.rowSpan)
                                dx >= tx && dx <= tx + tw && dy >= ty && dy <= ty + th
                            }
                            if (hitIndex < 0 && secondaryHold) {
                                // A right-click on dead space means nothing here
                                // (outside edit mode it is what opens it).
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    ch.consume()
                                    if (!ch.pressed) break
                                }
                                return@awaitEachGesture
                            }
                            if (hitIndex < 0) {
                                // Dead space — tap exits edit mode; do NOT consume drag events
                                // so vertical drags propagate to the outer verticalScroll and
                                // the user can scroll to tiles below the fold.
                                var isTap = true
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if ((ch.position - down.position).getDistance() > tapSlopPx) isTap = false
                                    if (!ch.pressed) {
                                        if (isTap) { ch.consume(); onDeadSpaceTap() }
                                        break
                                    }
                                }
                                return@awaitEachGesture
                            }
                            val hit = list[hitIndex]
                            val hitItem = itemsLatest.getOrNull(hitIndex)

                            val tileX = hit.col * colStride
                            val tileY = rowsLatest.top(hit.row)
                            val tileW = hit.colSpan * cellWidthPx + (hit.colSpan - 1) * gapPx
                            val tileH = rowsLatest.height(hit.row, hit.rowSpan)
                            val localX = dx - tileX
                            val localY = dy - tileY

                            // Clamp pill zones to half-tile so they NEVER overlap on small
                            // tiles — without this, a narrow tile's top-right corner would
                            // satisfy both inSettings and inRemove and the when{} order would
                            // silently pick the wrong one.
                            val pillW = minOf(pillZonePx, tileW / 2f)
                            val pillH = minOf(pillZonePx, tileH / 2f)
                            // A ONE-ROW or ONE-COLUMN tile wears no pills — three
                            // 28 dp pills never fit a 36 dp cell (Jim, 2026-10-29:
                            // "tiny ones don't see the gear and X and arrows").
                            // Its controls are the pick bar: tap it, act below.
                            // A 2×1 (or 1×2) has room for two: gear and resize at the
                            // ends of its long side; X stays in the pick bar (Jim,
                            // 2026-10-30: "they can fit the drag arrows and gears, just
                            // then tap for delete").
                            val pillMode = pillsOf(hit, rowsLatest)
                            val inSettings = canSettings && (hitItem == null || hasSettingsLatest(hitItem)) && when (pillMode) {
                                EditPills.CORNERS -> localX < pillW && localY < pillH
                                EditPills.ROW     -> localX < pillW
                                EditPills.COLUMN  -> localY < pillH
                                EditPills.NONE    -> false
                            }
                            val inRemove   = canRemove && pillMode == EditPills.CORNERS && localX > tileW - pillW && localY < pillH
                            val inResize   = when (pillMode) {
                                EditPills.CORNERS -> localX > tileW - pillW && localY > tileH - pillH
                                EditPills.ROW     -> localX > tileW - pillW
                                EditPills.COLUMN  -> localY > tileH - pillH
                                EditPills.NONE    -> false
                            }

                            down.consume()

                            when {
                                secondaryHold -> {
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        if (!ch.pressed) { onTogglePick(hit.id); break }
                                    }
                                }
                                inSettings -> {
                                    var click = true
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        if ((ch.position - down.position).getDistance() > tapSlopPx) click = false
                                        if (!ch.pressed) { if (click) onOpenSettings?.invoke(hit.id); break }
                                    }
                                }
                                inRemove -> {
                                    var click = true
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        if ((ch.position - down.position).getDistance() > tapSlopPx) click = false
                                        if (!ch.pressed) { if (click) onRemove?.invoke(hit.id); break }
                                    }
                                }
                                inResize -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val pid     = hit.id
                                    val pcol    = hit.col
                                    val prow    = hit.row
                                    val startCs = hit.colSpan
                                    val startRs = hit.rowSpan
                                    resizeSettling = false
                                    resizeBump    = emptyList()
                                    settlingBump  = emptyList()
                                    resizeFrom    = hit
                                    resizeId      = pid
                                    resizeColSpan = startCs
                                    resizeRowSpan = startRs
                                    var accX = 0f
                                    var accY = 0f
                                    var released = false
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        val d = ch.position - ch.previousPosition
                                        accX += d.x
                                        accY += d.y
                                        // Any size the app allows — what it covers is pushed
                                        // down, shown while the corner is still in hand.
                                        var cs = (startCs + (accX / colStride).roundToInt()).coerceIn(1, GRID_COLUMNS - pcol)
                                        var rs = (startRs + (accY / rowStride).roundToInt()).coerceIn(1, 16)
                                        spanLimitLatest?.invoke(pid, cs, rs)?.let { (c, r) ->
                                            cs = c.coerceIn(1, GRID_COLUMNS - pcol); rs = r.coerceAtLeast(1)
                                        }
                                        if (cs != resizeColSpan || rs != resizeRowSpan) {
                                            resizeColSpan = cs
                                            resizeRowSpan = rs
                                            resizeBump = if (cs == startCs && rs == startRs) emptyList()
                                                else GridEdit.resizePushesFor(pid, pcol, prow, cs, rs, boxesLatest).map { (i, c, r) -> GridBump(i, c, r) }
                                        }
                                        if (!ch.pressed) {
                                            released = true
                                            val finCs = resizeColSpan
                                            val finRs = resizeRowSpan
                                            if (finCs != startCs || finRs != startRs) {
                                                val pushes = GridEdit.resizePushesFor(pid, pcol, prow, finCs, finRs, boxesLatest)
                                                // The pushed tiles and the new size stay as shown
                                                // while the write comes round.
                                                settlingFrom = boxesLatest.associate { it.id to (it.col to it.row) }
                                                settlingIsResize = true
                                                settlingBump = pushes.map { (i, c, r) -> GridBump(i, c, r) }
                                                resizeBump = emptyList()
                                                resizeSettling = true
                                                onResizeWithPush(pid, pcol, prow, finCs, finRs, pushes)
                                            } else { resizeBump = emptyList(); resizeId = null }
                                            break
                                        }
                                    }
                                    // (the gesture was taken away mid-drag: nothing is resized)
                                    if (!released) { resizeBump = emptyList(); resizeId = null }
                                }
                                else -> {
                                    // Tap vs drag — uniform for ALL tiles. A drag begins only
                                    // once the finger travels DRAG_ACTIVATE_DP (a sustained,
                                    // deliberate drag); a quick tap opens the folder (compound)
                                    // or picks (single). A tap must NEVER relocate a
                                    // tile — starting the drag on touch-down meant a stray tap
                                    // near the screen edge teleported the panel to a new page.
                                    val isCompoundPanel = hitItem != null && opensFolderLatest(hitItem)
                                    // A ONE-ROW OR ONE-COLUMN DRAWER carries no corner
                                    // pills, so a tap PICKS it like every other small
                                    // tile — its size and remove are on the pick bar
                                    // (Jim, 2026-10-31: "tiny drawers don't have the
                                    // same resize and delete options other do"); a
                                    // second tap opens it.
                                    val tinyDrawer = isCompoundPanel &&
                                        (hit.colSpan == 1 || hit.rowSpan == 1)
                                    var startDrag = false
                                    var lastX = dx
                                    var lastY = dy
                                    val downAt = System.currentTimeMillis()
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                                        ch.consume()
                                        lastX = ch.position.x
                                        lastY = ch.position.y
                                        val drift = (ch.position - down.position).getDistance()
                                        if (!ch.pressed) {
                                            if (drift < dragSlopPx) {
                                                // PICKING (Jim, 2026-10-29: "take a whole
                                                // bunch of tiny icons and arrange them into
                                                // drawers … in one sitting"): a tap picks a
                                                // tile; a HOLD picks any tile, a drawer
                                                // too; a tap on a drawer while picking puts
                                                // the picked in; with nothing picked it
                                                // opens the drawer as it always did.
                                                val id = hit.id
                                                val held = System.currentTimeMillis() - downAt >= PICK_HOLD_MS
                                                val picking = pickedLatest.isNotEmpty()
                                                when {
                                                    held -> onTogglePick(id)
                                                    isCompoundPanel && picking && id !in pickedLatest -> onPutPickedInto(id)
                                                    tinyDrawer && pickedLatest == setOf(id) -> { onTogglePick(id); onOpenFolder(id) }
                                                    tinyDrawer && !picking -> onTogglePick(id)
                                                    // The small menu first, as always; its "Open drawer"
                                                    // goes in, still editing (Jim, 2026-10-31: "first
                                                    // bring up that menu … not automatically jump right in").
                                                    isCompoundPanel && !picking ->
                                                        if (openFolderLatest == id) onCloseFolder() else onOpenFolder(id)
                                                    else -> onTogglePick(id)
                                                }
                                            }
                                            return@awaitEachGesture
                                        }
                                        if (drift >= dragSlopPx) { startDrag = true; break }
                                    }
                                    if (!startDrag) return@awaitEachGesture

                                    // ── Drag-to-move (sustained drag confirmed) ──
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val pid  = hit.id
                                    val pcs  = hit.colSpan
                                    val prs  = hit.rowSpan
                                    leaving     = false
                                    dragId      = pid
                                    settlingBump = emptyList()
                                    onEdgeHover(0)
                                    dragColSpan = pcs
                                    dragRowSpan = prs
                                    dragGrabX   = localX
                                    dragGrabY   = localY
                                    dragHeightPx = tileH
                                    fingerX     = lastX
                                    fingerY     = lastY
                                    // Launcher-style page carry: dwelling at a screen edge moves
                                    // the tile to the adjacent page (creating it if needed) and
                                    // the pager slides there. This page's grid slides out with
                                    // the gesture, so the drag ends on the flip — re-grab the
                                    // tile on the new page to fine-tune. Letting go at the lit
                                    // edge goes to a page that exists (below).
                                    var edgeDir    = 0
                                    var edgeFlipAt = Long.MAX_VALUE
                                    var edgeAnchorX = 0f
                                    var edgeAnchorY = 0f
                                    while (true) {
                                        val ev = if (edgeDir != 0) {
                                            val remaining = edgeFlipAt - System.currentTimeMillis()
                                            if (remaining <= 0L) {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                dragId = null
                                                moveToPageLatest?.invoke(pid, edgeDir)
                                                break
                                            } else {
                                                try {
                                                    withTimeout(remaining) { awaitPointerEvent() }
                                                } catch (_: androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException) {
                                                    null
                                                }
                                            }
                                        } else awaitPointerEvent()
                                        if (ev == null) continue
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        fingerX = ch.position.x
                                        fingerY = ch.position.y
                                        val dir = if (!pageCarry) 0 else edgePushed(
                                            fingerX, dx, fingerX - dragGrabX, tileW, widthPx, pageEdgePx, density.density,
                                        )
                                        // A flip needs a STILL finger at the edge.
                                        val stirred = dir != 0 && dir == edgeDir &&
                                            kotlin.math.hypot(fingerX - edgeAnchorX, fingerY - edgeAnchorY) > tapSlopPx
                                        if (dir != edgeDir || stirred) {
                                            edgeDir    = dir
                                            edgeAnchorX = fingerX; edgeAnchorY = fingerY
                                            edgeFlipAt = if (dir != 0)
                                                System.currentTimeMillis() + GestureSpec.PAGE_FLIP_DWELL_MS
                                            else Long.MAX_VALUE
                                        }
                                        onEdgeHover(dir)
                                        leaving = dir != 0 && pageBesideLatest(dir)
                                        // LET GO AT THE LIT EDGE: it goes to the page that is there, without the
                                        // wait. Where there is none it lands here; a new page is made by holding.
                                        if (!ch.pressed && leaving) {
                                            dragId = null
                                            moveToPageLatest?.invoke(pid, dir)
                                            break
                                        }
                                        if (!ch.pressed) {
                                            val wx = fingerX - dragGrabX
                                            val wy = fingerY - dragGrabY
                                            val landCol = (wx / colStride).roundToInt()
                                                .coerceIn(0, GRID_COLUMNS - pcs)
                                            val landRow = (rowsLatest.even(wy) / rowStride).roundToInt()
                                                .coerceAtLeast(0)
                                            val (px, py) = dragCentre()
                                            val gs = GridEdit.ghostStateFor(pid, landCol, landRow, pcs, prs, boxesLatest, px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)
                                            dragId = null
                                            // The tile's coords may have changed mid-drag (edge
                                            // flips re-home it on the new page) — compare against
                                            // its CURRENT position, not the drag-start snapshot.
                                            val cur = boxesLatest.firstOrNull { it.id == pid }
                                            when (gs) {
                                                GridEdit.GhostState.VALID -> {
                                                    if (cur == null || landCol != cur.col || landRow != cur.row) {
                                                        onMove(pid, landCol, landRow, pcs, prs)
                                                    }
                                                }
                                                GridEdit.GhostState.DISPLACE -> {
                                                    // The bumped tiles stay where the preview
                                                    // slid them while the write comes round.
                                                    settlingFrom = boxesLatest.associate { it.id to (it.col to it.row) }
                                                    settlingIsResize = false
                                                    settlingBump = bumpFor(pid, landCol, landRow, pcs, prs, boxesLatest)
                                                    onDisplace(pid, landCol, landRow, pcs, prs)
                                                }
                                                GridEdit.GhostState.COMPOUND -> {
                                                    val tgt = GridEdit.dropTargetFor(pid, landCol, landRow, pcs, prs, boxesLatest, px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)
                                                    if (tgt != null) onCompound(pid, tgt)
                                                }
                                                // Dropped on a DOOR: hand up — the
                                                // informed add-to-room flow owns it.
                                                GridEdit.GhostState.ROOM_DROP -> {
                                                    val tgt = GridEdit.dropTargetFor(pid, landCol, landRow, pcs, prs, boxesLatest, px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)
                                                    if (tgt != null) onDropOnDoor(pid, tgt)
                                                }
                                                GridEdit.GhostState.INVALID -> { /* snap back */ }
                                            }
                                            break
                                        }
                                    }
                                    onEdgeHover(null)
                                }
                            }
                        }
                    },
            )

            // ── 5. Undos — anchored to what they undo ─────────────────────────
            // NEVER SQUEEZED (Jim, 2026-10-30: "undo button too small, invisible
            // text when icon is tiny"): the chip keeps its own size whatever it
            // is anchored to — a 1×1 is narrower than the word "Undo" — centred
            // on its anchor and nudged inward so it never leaves the grid.
            undos.forEach { u ->
                key(u.label) {
                    val b = u.anchor
                    val w = b.colSpan * cellWidthPx + (b.colSpan - 1) * gapPx
                    val h = rows.height(b.row, b.rowSpan)
                    Box(
                        Modifier.zIndex(40f).anchoredUndo(
                            b.col * colStride,
                            if (u.below) rows.top(b.row) + h + gapPx else rows.top(b.row),
                            w, if (u.below) 0f else h, widthPx,
                        ),
                    ) { UndoChip(u.label, onClick = u.onClick, onDismiss = u.onDismiss) }
                }
            }

            // ── 6. Edit-mode folder popup — anchored below the open compound tile ───
            val anchor = folderAnchor
            if (openFolderId != null && anchor != null && folderPopup != null) {
                val fpLeft = anchor.col * colStride
                val fpTop  = rows.top(anchor.row)
                val fpH    = rows.height(anchor.row, anchor.rowSpan)
                val popupWidthPx = with(density) { 280.dp.toPx() }
                    .coerceAtMost(widthPx - with(density) { 32.dp.toPx() })
                val popupLeftPx = fpLeft
                    .coerceAtMost(widthPx - popupWidthPx)
                    .coerceAtLeast(0f)
                folderPopup(
                    Modifier
                        .offset { IntOffset(popupLeftPx.roundToInt(), (fpTop + fpH + gapPx).roundToInt()) }
                        .width(with(density) { popupWidthPx.toDp() })
                        .zIndex(40f),
                )
            }
        }
    }
}

/** The first press of a finger, a pen, or a mouse's primary OR secondary
 *  button (awaitFirstDown ignores every mouse button but the primary). */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitPrimaryOrSecondaryDown(): androidx.compose.ui.input.pointer.PointerInputChange {
    while (true) {
        val ev = awaitPointerEvent()
        val mouse = ev.changes.any { it.type == androidx.compose.ui.input.pointer.PointerType.Mouse }
        if (mouse && !ev.buttons.isPrimaryPressed && !ev.buttons.isSecondaryPressed) continue
        ev.changes.firstOrNull { it.changedToDownIgnoreConsumed() }?.let { return it }
    }
}

/** [content] under [key] when [keyed], else positionally. */
@Composable
private fun KeyedIf(keyed: Boolean, id: Any, content: @Composable () -> Unit) {
    if (keyed) key(id) { content() } else content()
}

/**
 * The live bump preview's question: which tiles a drop at (col,row) would
 * bump aside, and the cells they would land in. It is the release's own
 * call — GridEdit.displacementsFor — over the same tiles, so what slides
 * aside during the drag is what the drop does. EVERY covered tile moves
 * (Jim, 2026-10-29: "only one thing will move displace but if it's over
 * other they won't each displace").
 */
fun bumpFor(
    movingId : Long,
    col      : Int, row     : Int,
    colSpan  : Int, rowSpan : Int,
    boxes    : List<GridEdit.Box>,
): List<GridBump> = GridEdit.displacementsFor(movingId, col, row, colSpan, rowSpan, boxes)
    .map { (id, c, r) -> GridBump(id, c, r) }

/** Where a drag would land: outlined in the colour of what the drop means. */
@Composable
fun EditGhostOutline(
    state: GridEdit.GhostState,
    col: Int, row: Int, colSpan: Int, rowSpan: Int,
    colStride: Float, rowStride: Float, cellWidthPx: Float, cellHeightPx: Float, gapPx: Float,
    /** Uneven rows ([GridRows]): where the outline begins and how tall it is; null = from the row and span. */
    topPx: Float? = null, heightPx: Float? = null,
) {
    val density = LocalDensity.current
    val ghostW = colSpan * cellWidthPx + (colSpan - 1) * gapPx
    val ghostH = heightPx ?: (rowSpan * cellHeightPx + (rowSpan - 1) * gapPx)
    val ghostColor = when (state) {
        GridEdit.GhostState.VALID     -> MaterialTheme.colorScheme.primary
        GridEdit.GhostState.DISPLACE  -> MaterialTheme.colorScheme.secondary
        GridEdit.GhostState.COMPOUND  -> MaterialTheme.colorScheme.tertiary
        // A door under the drag: release = into the room.
        GridEdit.GhostState.ROOM_DROP -> MaterialTheme.colorScheme.tertiary
        GridEdit.GhostState.INVALID   -> MaterialTheme.colorScheme.error
    }
    Box(
        modifier = Modifier
            .offset { IntOffset((col * colStride).roundToInt(), (topPx ?: (row * rowStride)).roundToInt()) }
            .width(with(density) { ghostW.toDp() })
            .height(with(density) { ghostH.toDp() })
            .zIndex(15f)
            .border(width = 2.dp, color = ghostColor, shape = MaterialTheme.shapes.medium)
            .clip(MaterialTheme.shapes.medium)
            .background(ghostColor.copy(alpha = 0.15f)),
    )
}

/**
 * A tile in edit mode, visual only (NO pointerInputs — the grid's gesture
 * surface handles input): the tile's face (or its label), the outline that
 * says "edit mode", the pills its shape carries, the pick tint, the join glow.
 * [look] null with [isOriginPlaceholder]: the dashed place a dragged tile left.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun EditTileFrame(
    look                : EditTileLook?,
    widthPx             : Float,
    heightPx            : Float,
    isOriginPlaceholder : Boolean,
    isFloating          : Boolean = false,
    isCompoundTarget    : Boolean = false,
    compoundGlowAlpha   : Float   = 0f,
    /** Which pills the tile wears — see [editPillsFor]. */
    pills               : EditPills = EditPills.CORNERS,
    /** Picked for the edit-mode bar. */
    picked              : Boolean = false,
    showSettings        : Boolean = true,
    showRemove          : Boolean = true,
    modifier            : Modifier = Modifier,
) {
    val density  = LocalDensity.current
    val widthDp  = with(density) { widthPx.toDp() }
    val heightDp = with(density) { heightPx.toDp() }

    if (isOriginPlaceholder || look == null) {
        Box(
            modifier = modifier
                .width(widthDp)
                .height(heightDp)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    shape = MaterialTheme.shapes.medium,
                ),
        )
        return
    }

    val isCompound = look.isCompound
    // The face the home shows, when there is one to show: no generic label,
    // no badge — the outline alone says "edit mode".
    val face = if (look.background != null) null else look.face

    Box(
        modifier = modifier
            .width(widthDp)
            .height(heightDp)
            .clip(MaterialTheme.shapes.medium)
            .background(
                when {
                    look.background != null -> look.background
                    face != null     -> Color.Transparent
                    isFloating       -> MaterialTheme.colorScheme.surfaceContainerHighest
                    else             -> MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ),
    ) {
        if (face != null) Box(Modifier.matchParentSize()) { face() }
        if (picked) Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)))
        // THE BOUNDARY, over the face.
        Box(
            Modifier.matchParentSize().border(
                width = if (picked) 3.dp else 2.dp,
                color = when {
                    picked     -> MaterialTheme.colorScheme.tertiary
                    isCompound -> MaterialTheme.colorScheme.secondary
                    else       -> MaterialTheme.colorScheme.primary
                },
                shape = MaterialTheme.shapes.medium,
            ),
        )
        if (face == null) Column(
            modifier            = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val label = look.label
            // A tiny tile cannot fit its name: once PICKED (a tap) it scrolls
            // by; every tiny name scrolling at once was "too visually noisy"
            // (Jim, 2026-10-29).
            if (pills == EditPills.CORNERS) Text(
                text      = label,
                style     = MaterialTheme.typography.bodyMedium,
                color     = MaterialTheme.colorScheme.onSurface,
                maxLines  = 3,
                textAlign = TextAlign.Center,
            ) else Text(
                text      = label,
                style     = MaterialTheme.typography.labelSmall,
                color     = MaterialTheme.colorScheme.onSurface,
                maxLines  = 1,
                softWrap  = false,
                overflow  = TextOverflow.Ellipsis,
                modifier  = Modifier
                    .padding(
                        horizontal = if (pills == EditPills.ROW) 20.dp else 0.dp,
                        vertical   = if (pills == EditPills.COLUMN) 26.dp else 0.dp,
                    )
                    .then(if (picked) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier),
            )
        }

        if (pills == EditPills.ROW || pills == EditPills.COLUMN) {
        if (showSettings) EditPill(
            modifier       = Modifier.align(if (pills == EditPills.ROW) Alignment.CenterStart else Alignment.TopCenter).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            iconTint       = MaterialTheme.colorScheme.onSecondaryContainer,
            icon           = Icons.Outlined.Settings,
            contentDesc    = "Tile settings",
        )
        EditPill(
            modifier       = Modifier.align(if (pills == EditPills.ROW) Alignment.CenterEnd else Alignment.BottomCenter).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            iconTint       = MaterialTheme.colorScheme.onPrimary,
            icon           = Icons.Outlined.OpenInFull,
            contentDesc    = "Resize tile",
        )
        }

        if (pills == EditPills.CORNERS) {
        if (showSettings) EditPill(
            modifier       = Modifier.align(Alignment.TopStart).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            iconTint       = MaterialTheme.colorScheme.onSecondaryContainer,
            icon           = Icons.Outlined.Settings,
            contentDesc    = "Tile settings",
        )
        if (showRemove) EditPill(
            modifier       = Modifier.align(Alignment.TopEnd).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.errorContainer,
            iconTint       = MaterialTheme.colorScheme.onErrorContainer,
            icon           = Icons.Outlined.Close,
            contentDesc    = "Remove tile",
        )
        EditPill(
            modifier       = Modifier.align(Alignment.BottomEnd).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            iconTint       = MaterialTheme.colorScheme.onPrimary,
            icon           = Icons.Outlined.OpenInFull,
            contentDesc    = "Resize tile",
        )
        }

        // Drawer badge — folder icon + count at bottom-start
        if (face == null && isCompound && pills == EditPills.CORNERS) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .shadow(elevation = 3.dp, shape = MaterialTheme.shapes.extraSmall)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    imageVector        = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint               = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier           = Modifier.size(10.dp),
                )
                Text(
                    text  = "${look.badgeCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

        // Compound-merge glow overlay — pulses when a drag is centered over this tile.
        if (isCompoundTarget && compoundGlowAlpha > 0f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = compoundGlowAlpha * 0.35f))
                    .border(
                        width = 2.dp,
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = compoundGlowAlpha),
                        shape = MaterialTheme.shapes.medium,
                    ),
            )
        }
    }
}

/** One edit-mode pill: a 28 dp disc with its 14 dp glyph. */
@Composable
fun EditPill(
    modifier       : Modifier,
    containerColor : Color,
    iconTint       : Color,
    icon           : ImageVector,
    contentDesc    : String,
) {
    Box(
        modifier         = modifier
            .clip(CircleShape)
            .background(containerColor)
            .size(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector        = icon,
            contentDescription = contentDesc,
            tint               = iconTint,
            modifier           = Modifier.size(14.dp),
        )
    }
}

/**
 * An undo, at its own size (never the size of what it undoes): THE FAMILY'S
 * CHIP (eu-look `EuChip`, docs/FAMILY_UI.md §14), the one a recorded metric
 * raises. A tap takes the act back; swiped sideways, it goes.
 */
@Composable
fun UndoChip(label: String, onClick: () -> Unit, onDismiss: () -> Unit) =
    com.eumeter.look.EuChip(text = label, onDismiss = onDismiss, onText = onClick)

/** Places its content at its OWN measured size, centred on the anchor box
 *  ([x],[y],[w],[h] in px) and kept inside 0‥[gridW] horizontally. */
fun Modifier.anchoredUndo(x: Float, y: Float, w: Float, h: Float, gridW: Float): Modifier =
    layout { measurable, _ ->
        // bounded by the grid: the chip's words give way (ellipsis) within it, and a
        // Row's weighted text measured against an unbounded width would get none
        val pl = measurable.measure(Constraints(maxWidth = gridW.roundToInt().coerceAtLeast(1)))
        layout(0, 0) {
            val px = (x + w / 2f - pl.width / 2f).coerceIn(0f, (gridW - pl.width).coerceAtLeast(0f))
            val py = if (h > 0f) y + h / 2f - pl.height / 2f else y
            pl.place(px.roundToInt(), py.roundToInt())
        }
    }

/**
 * THE PICK BAR (Jim, 2026-10-29: arranging "a whole bunch of tiny icons
 * … into drawers and arrangements of different sizes and shapes in one
 * sitting"). Picked tiles get their controls here — the gear and X a
 * one-row tile cannot carry, a size, a new drawer holding them all;
 * (page arrows dropped 2026-10-30: "confusing, not symmetric, not even
 * really needed" — a drag to the edge turns the page); a tap on a drawer on the grid puts them in.
 * The caller's [modifier] carries its placement (and the system-bar inset).
 */
@Composable
fun EditPickBar(
    picked     : List<GridEdit.Box>,
    onCancel   : () -> Unit,
    onSettings : ((Long) -> Unit)?,
    onRemove   : ((Long) -> Unit)?,
    onSize     : (colSpan: Int, rowSpan: Int) -> Unit,
    onNewDrawer: (() -> Unit)?,
    hint       : String = "Tap a drawer to put them in. Hold a tile to pick it too.",
    undoLabel  : String? = null,
    onUndo     : () -> Unit = {},
    modifier   : Modifier = Modifier,
) {
    val one = picked.singleOrNull()
    Surface(
        shape           = MaterialTheme.shapes.large,
        tonalElevation  = 6.dp,
        shadowElevation = 6.dp,
        modifier        = modifier
            .padding(bottom = 96.dp, start = 16.dp, end = 16.dp)
            .zIndex(50f),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (one != null) "1 picked" else "${picked.size} picked",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                // The same pills the bigger tiles wear in their corners.
                if (one != null) {
                    if (onSettings != null) EditPill(
                        modifier       = Modifier.padding(horizontal = 6.dp).clickable { onSettings(one.id) },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconTint       = MaterialTheme.colorScheme.onSecondaryContainer,
                        icon           = Icons.Outlined.Settings,
                        contentDesc    = "Tile settings",
                    )
                    if (onRemove != null) EditPill(
                        modifier       = Modifier.padding(horizontal = 6.dp).clickable { onRemove(one.id) },
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        iconTint       = MaterialTheme.colorScheme.onErrorContainer,
                        icon           = Icons.Outlined.Close,
                        contentDesc    = "Remove tile",
                    )
                }
                if (undoLabel != null) IconButton(onClick = onUndo) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo")
                }
                IconButton(onClick = onCancel) { Icon(Icons.Outlined.Close, contentDescription = "Put down") }
            }
            // ONE SIZE FOR ALL PICKED (Jim, 2026-10-30: "make all 2x2").
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment     = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                EditPill(
                    modifier       = Modifier.padding(end = 2.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    iconTint       = MaterialTheme.colorScheme.onPrimary,
                    icon           = Icons.Outlined.OpenInFull,
                    contentDesc    = "Size",
                )
                listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 4 to 1, 4 to 2, 4 to 4).forEach { (cs, rs) ->
                    FilterChip(
                        selected = picked.all { it.colSpan == cs && it.rowSpan == rs },
                        onClick  = { onSize(cs, rs) },
                        label    = { EuLabel("$cs×$rs") },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (onNewDrawer != null) TextButton(onClick = onNewDrawer) { EuLabel("New drawer") }
            }
        }
    }
}

/**
 * The side edge a carried tile is being pushed over: -1, +1, or 0 for none. ONE RULE for the phone's two drags and the
 * computer's. The finger is at the edge ([zone]) AND the tile hangs a quarter of itself off the page, or the finger has
 * carried it right to the edge; so a small tile set down in the last column lies there and lights nothing ("snap
 * jumping to next page over triggers far too easily", Jim, 2026-10-29), and what lights up is what happens on letting
 * go (Jim, 2027-01-01: let go at the lit edge, the tile only ever landed on the page it was on).
 * All in px; [startX] is where the finger took the tile, [dp] one dp.
 */
fun edgePushed(fingerX: Float, startX: Float, tileLeft: Float, tileWidth: Float, pageWidth: Float, zone: Float, dp: Float): Int {
    fun pushed(toEdge: Float, hangs: Float, carried: Float) =
        toEdge < zone && (hangs >= tileWidth / 4f || (toEdge < 6 * dp && carried > 12 * dp))
    return when {
        pushed(fingerX, -tileLeft, startX - fingerX) -> -1
        pushed(pageWidth - fingerX, tileLeft + tileWidth - pageWidth, fingerX - startX) -> +1
        else -> 0
    }
}

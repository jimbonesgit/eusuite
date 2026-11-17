package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.Icons
import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.PanelOps
import com.eumeter.ui.grid.BUMP_SETTLE_MS
import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.GridBump
import com.eumeter.ui.grid.GridEdit
import com.eumeter.ui.grid.rememberBumpSlide
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.util.label
import kotlin.math.roundToInt

/**
 * EDIT MODE, on the desktop — the phone's edit grid, in the mouse dialect.
 *
 * The interactions are the phone's, one for one (Jim: "all the gestures
 * and interaction phone has in edit mode can't be lost … preserved across
 * devices"): drag a tile to MOVE it; drop overlapping a neighbour's edge to
 * BUMP it aside (it slides to where it will land while the drag is still in
 * hand — BumpPreview); drop dead-centre on a panel to make a COMPOUND; drop
 * on a room's DOOR to open the informed add-to-room flow; drag the corner handle
 * to RESIZE (overlapped panels are pushed to free cells); dwell at a side
 * edge mid-drag to carry the panel to the adjacent PAGE; ✕ removes; a tap
 * on dead space leaves edit mode. Every placement question is answered by
 * the SHARED rules (:ui-core GridEdit), so a drop lands exactly where it
 * would land on the phone.
 */
@Composable
internal fun EditGridPane(
    store: DesktopStore,
    /** Top-level panels of the page being edited. */
    panels: List<PanelWithContent>,
    /** panelId → display label. */
    labels: Map<Long, String>,
    /** panelId → (roomUid, roomName) for door panels. */
    doorRooms: Map<Long, Pair<String, String>>,
    /** panelId → drawerUid for drawer/cabinet door panels. */
    doorDrawers: Map<Long, String> = emptyMap(),
    /** A single note dropped on a drawer door is FILED there. */
    onDropOnDrawer: (panelId: Long, drawerUid: String, doorPanelId: Long) -> Unit = { _, _, _ -> },
    /** panelId → what a room-drop would carry. */
    carriedFor: (Long) -> CarriedPanel?,
    onDropOnDoor: (CarriedPanel, doorPanelId: Long, roomUid: String, roomName: String) -> Unit,
    onMoveToPage: (panelId: Long, direction: Int) -> Unit,
    /** Un-nest a child panel (a door included) back onto the grid. */
    onDetachChild: (childId: Long) -> Unit,
    /** Pull one metric out of a compound to its own panel. */
    onExtractMetric: (panelId: Long, metricId: Long) -> Unit,
    /** The \u2715 pill. The caller decides whether removal needs a confirm
     *  (a shared room's door does — the phone asks too). */
    onRemove: (panelId: Long) -> Unit,
    /** The gear pill (top-left, as on the phone): the panel's settings — a
     *  single metric's editor, a compound's panel settings, a door's own. */
    onOpenSettings: (panelId: Long) -> Unit = {},
    /** The folder popup's per-row gear: a metric's editor, a child panel's settings. */
    onEditMetric: (metricId: Long) -> Unit = {},
    onEditChildPanel: (childId: Long) -> Unit = {},
    /** The folder popup's "+ Add metric": a new metric straight into this compound. */
    onAddMetric: (panelId: Long) -> Unit = {},
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gapPx = with(density) { 8.dp.toPx() }
    val cellHeightPx = with(density) { 36.dp.toPx() }
    val pageEdgePx = with(density) { 28.dp.toPx() }
    val pillPx = with(density) { 30.dp.toPx() }
    val tapSlopPx = with(density) { com.eumeter.ui.gesture.GestureSpec.TAP_MAX_DRIFT_DP.toPx() }

    val panelsLatest by rememberUpdatedState(panels)

    var dragId by remember { mutableStateOf<Long?>(null) }
    var dragColSpan by remember { mutableStateOf(1) }
    var dragRowSpan by remember { mutableStateOf(1) }
    var dragGrabX by remember { mutableStateOf(0f) }
    var dragGrabY by remember { mutableStateOf(0f) }
    var pointerX by remember { mutableStateOf(0f) }
    var pointerY by remember { mutableStateOf(0f) }
    var resizeId by remember { mutableStateOf<Long?>(null) }
    /** Compound whose folder popup is open (tap a compound tile). */
    var folderId by remember { mutableStateOf<Long?>(null) }
    var resizeCs by remember { mutableStateOf(1) }
    var resizeRs by remember { mutableStateOf(1) }
    /** The bump a DISPLACE drop just made, held on screen until the store's
     *  next revision brings the tile's new cell — see [BUMP_SETTLE_MS]. */
    var settlingBump by remember { mutableStateOf<List<GridBump>>(emptyList()) }
    LaunchedEffect(settlingBump) {
        if (settlingBump.isNotEmpty()) {
            kotlinx.coroutines.delay(BUMP_SETTLE_MS)
            settlingBump = emptyList()
        }
    }

    fun boxesNow(): List<GridEdit.Box> = panelsLatest.map { pwm ->
        val p = pwm.panel
        GridEdit.Box(
            id = p.id, col = p.gridCol, row = p.gridRow,
            colSpan = p.gridColSpan, rowSpan = p.gridRowSpan,
            isSpacer = pwm.metrics.isEmpty() && runCatching {
                org.json.JSONObject(p.displayConfig).optBoolean("spacer", false)
            }.getOrDefault(false),
            isDoor = (pwm.panel.id in doorRooms || pwm.panel.id in doorDrawers) &&
                pwm.metrics.isEmpty() && pwm.childPanels.isEmpty(),
            // A compound holding a nested door: doorRooms maps it to the
            // nested door's room, and its centre drop offers that room too.
            doorInside = (pwm.panel.id in doorRooms || pwm.panel.id in doorDrawers) &&
                !(pwm.metrics.isEmpty() && pwm.childPanels.isEmpty()),
        )
    }

    // No banner row in the scroll flow: it pushed the whole grid down by
    // its own height the instant edit mode opened, so a right-click
    // "changed where the scroll level is" (Jim, 2026-09-23). The banner
    // now floats over the viewport — see [EditGridBanner].
    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val widthPx = with(density) { maxWidth.toPx() }
            val cellWidthPx = (widthPx - gapPx * (GRID_COLUMNS - 1)) / GRID_COLUMNS
            val colStride = cellWidthPx + gapPx
            val rowStride = cellHeightPx + gapPx
            val maxRowEnd = panels.maxOfOrNull { it.panel.gridRow + it.panel.gridRowSpan } ?: 4
            val canvasHeight = with(density) { ((maxRowEnd + 2) * rowStride).toDp() }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(canvasHeight)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val dx = down.position.x
                            val dy = down.position.y
                            val hit = panelsLatest.firstOrNull { pwm ->
                                val p = pwm.panel
                                val tx = p.gridCol * colStride
                                val ty = p.gridRow * rowStride
                                val tw = p.gridColSpan * cellWidthPx + (p.gridColSpan - 1) * gapPx
                                val th = p.gridRowSpan * cellHeightPx + (p.gridRowSpan - 1) * gapPx
                                dx >= tx && dx <= tx + tw && dy >= ty && dy <= ty + th
                            }
                            if (hit == null) {
                                // Dead space: a tap leaves edit mode; drags are
                                // NOT consumed so the outer scroll still works.
                                var isTap = true
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if ((ch.position - down.position).getDistance() > tapSlopPx) isTap = false
                                    if (!ch.pressed) {
                                        if (isTap) { ch.consume(); onExit() }
                                        break
                                    }
                                }
                                return@awaitEachGesture
                            }

                            val p = hit.panel
                            val tileX = p.gridCol * colStride
                            val tileY = p.gridRow * rowStride
                            val tileW = p.gridColSpan * cellWidthPx + (p.gridColSpan - 1) * gapPx
                            val tileH = p.gridRowSpan * cellHeightPx + (p.gridRowSpan - 1) * gapPx
                            val localX = dx - tileX
                            val localY = dy - tileY
                            val pillW = minOf(pillPx, tileW / 2f)
                            val pillH = minOf(pillPx, tileH / 2f)
                            val inSettings = localX < pillW && localY < pillH
                            val inRemove = localX > tileW - pillW && localY < pillH
                            val inResize = localX > tileW - pillW && localY > tileH - pillH
                            down.consume()

                            when {
                                inSettings -> {
                                    var click = true
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        if ((ch.position - down.position).getDistance() > tapSlopPx) click = false
                                        if (!ch.pressed) {
                                            if (click) onOpenSettings(p.id)
                                            break
                                        }
                                    }
                                }
                                inRemove -> {
                                    var click = true
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        if ((ch.position - down.position).getDistance() > tapSlopPx) click = false
                                        if (!ch.pressed) {
                                            if (click) onRemove(p.id)
                                            break
                                        }
                                    }
                                }

                                inResize -> {
                                    val startCs = p.gridColSpan
                                    val startRs = p.gridRowSpan
                                    resizeId = p.id
                                    resizeCs = startCs
                                    resizeRs = startRs
                                    var accX = 0f
                                    var accY = 0f
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        val d = ch.position - ch.previousPosition
                                        accX += d.x
                                        accY += d.y
                                        resizeCs = (startCs + (accX / colStride).roundToInt())
                                            .coerceIn(1, GRID_COLUMNS - p.gridCol)
                                        resizeRs = (startRs + (accY / rowStride).roundToInt())
                                            .coerceIn(1, 16)
                                        if (!ch.pressed) {
                                            val finCs = resizeCs
                                            val finRs = resizeRs
                                            resizeId = null
                                            if (finCs != startCs || finRs != startRs) {
                                                // Same rule as the phone: any
                                                // size is allowed; overlapped
                                                // panels are pushed to free
                                                // cells (shared GridEdit).
                                                PanelOps.resizeWithPush(store, p.id, finCs, finRs)
                                            }
                                            break
                                        }
                                    }
                                }

                                else -> {
                                    // Drag to move — a real drag, not a tap.
                                    var moved = false
                                    var edgeDir = 0
                                    var edgeFlipAt = Long.MAX_VALUE
                                    dragColSpan = p.gridColSpan
                                    dragRowSpan = p.gridRowSpan
                                    dragGrabX = localX
                                    dragGrabY = localY
                                    while (true) {
                                        val ev = if (edgeDir != 0) {
                                            val remaining = edgeFlipAt - System.currentTimeMillis()
                                            if (remaining <= 0L) {
                                                dragId = null
                                                onMoveToPage(p.id, edgeDir)
                                                break
                                            }
                                            try {
                                                withTimeout(remaining) { awaitPointerEvent() }
                                            } catch (_: androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException) {
                                                null
                                            }
                                        } else awaitPointerEvent()
                                        if (ev == null) continue
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        // Root pointerInput: positions are
                                        // canvas-local.
                                        pointerX = ch.position.x
                                        pointerY = ch.position.y
                                        if (!moved &&
                                            (ch.position - down.position).getDistance() > tapSlopPx
                                        ) {
                                            moved = true
                                            dragId = p.id
                                            settlingBump = emptyList()
                                        }
                                        val dir = when {
                                            pointerX < pageEdgePx -> -1
                                            pointerX > widthPx - pageEdgePx -> +1
                                            else -> 0
                                        }
                                        if (dir != edgeDir) {
                                            edgeDir = dir
                                            edgeFlipAt = if (dir != 0) {
                                                System.currentTimeMillis() +
                                                    com.eumeter.ui.gesture.GestureSpec.PAGE_FLIP_DWELL_MS
                                            } else Long.MAX_VALUE
                                        }
                                        if (!ch.pressed) {
                                            if (moved) {
                                                val wx = pointerX - dragGrabX
                                                val wy = pointerY - dragGrabY
                                                val (landCol, landRow) = GridEdit.landingCell(
                                                    wx, wy, colStride, rowStride, dragColSpan,
                                                )
                                                val boxes = boxesNow()
                                                // The drop reads where the TILE is, not where
                                                // the pointer holds it (Jim, 2026-11-06).
                                                val (px, py) = GridEdit.tileCentre(pointerX, pointerY, dragGrabX, dragGrabY, dragColSpan, dragRowSpan, cellWidthPx, cellHeightPx, gapPx)
                                                val gs = GridEdit.ghostStateFor(
                                                    p.id, landCol, landRow, dragColSpan, dragRowSpan,
                                                    boxes, px, py,
                                                    colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
                                                )
                                                // The panel a merge / door drop means: the
                                                // one under the tile's CENTRE (any size,
                                                // whatever else the footprint covers).
                                                val tgt = GridEdit.dropTargetFor(
                                                    p.id, landCol, landRow, dragColSpan, dragRowSpan, boxes,
                                                    px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
                                                )
                                                when (gs) {
                                                    GridEdit.GhostState.VALID ->
                                                        PanelOps.move(store, p.id, landCol, landRow)
                                                    GridEdit.GhostState.DISPLACE -> {
                                                        // The bumped tiles stay where the
                                                        // preview slid them while the write
                                                        // comes round.
                                                        settlingBump = PanelOps.displacementLandings(
                                                            store, p.id, landCol, landRow,
                                                        ).map { (id, c, r) -> GridBump(id, c, r) }
                                                        PanelOps.moveWithDisplacement(store, p.id, landCol, landRow)
                                                    }
                                                    GridEdit.GhostState.COMPOUND ->
                                                        tgt?.let { PanelOps.mergePanelInto(store, p.id, it) }
                                                    GridEdit.GhostState.ROOM_DROP -> {
                                                        val room = tgt?.let { doorRooms[it] }
                                                        val carried = carriedFor(p.id)
                                                        if (room != null && carried != null) {
                                                            tgt?.let { d -> onDropOnDoor(carried, d, room.first, room.second) }
                                                        } else if (room == null) {
                                                            tgt?.let { d -> doorDrawers[d]?.let { onDropOnDrawer(p.id, it, d) } }
                                                        }
                                                    }
                                                    GridEdit.GhostState.INVALID -> Unit // snap back
                                                }
                                            } else if (hit.metrics.size > 1 ||
                                                hit.childPanels.isNotEmpty() ||
                                                com.eumeter.ui.model.DrawerPanel.isDrawer(hit.panel.displayConfig)
                                            ) {
                                                // A TAP (no drag) on a compound
                                                // opens its folder popup — the
                                                // phone's edit-mode tap — so
                                                // nested doors and metrics can
                                                // be pulled back out.
                                                folderId = p.id
                                            }
                                            dragId = null
                                            break
                                        }
                                    }
                                    dragId = null
                                }
                            }
                        }
                    },
            ) {
                // Where the drag in hand would land, and as what — worked
                // out once per pointer move, for the bump preview here and
                // the ghost below.
                val dragNow = dragId
                val landing = if (dragNow == null) null else {
                    val (gc, gr) = GridEdit.landingCell(
                        pointerX - dragGrabX, pointerY - dragGrabY,
                        colStride, rowStride, dragColSpan,
                    )
                    val (px, py) = GridEdit.tileCentre(pointerX, pointerY, dragGrabX, dragGrabY, dragColSpan, dragRowSpan, cellWidthPx, cellHeightPx, gapPx)
                    Triple(
                        gc, gr,
                        GridEdit.ghostStateFor(
                            dragNow, gc, gr, dragColSpan, dragRowSpan, boxesNow(),
                            px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
                        ),
                    )
                }
                // THE BUMP PREVIEW (Jim, 2026-09-30: "live movement options
                // before dropping to show where things go like android home
                // screen"). The neighbour a DISPLACE drop would bump, and the
                // cell it would land in — the release's own two questions
                // (displaceTargetFor, then PanelOps.displacementLanding), so
                // the preview and the drop cannot disagree. Keyed on the
                // landing: asked again when the cell or its state changes,
                // not per pixel.
                // After a beat (DISPLACE_DWELL_MS), as on the phone: the
                // covered panels stay put while the drag may still be a join.
                var liveBump by remember { mutableStateOf<List<GridBump>>(emptyList()) }
                LaunchedEffect(dragNow, landing, panels) {
                    if (dragNow == null || landing == null ||
                        landing.third != GridEdit.GhostState.DISPLACE
                    ) { liveBump = emptyList(); return@LaunchedEffect }
                    if (liveBump.isEmpty()) kotlinx.coroutines.delay(com.eumeter.ui.gesture.GestureSpec.DISPLACE_DWELL_MS)
                    liveBump = PanelOps.displacementLandings(
                        store, dragNow, landing.first, landing.second,
                    ).map { (id, c, r) -> GridBump(id, c, r) }
                }

                // ── Tiles ───────────────────────────────────────────────
                panelsLatest.forEach { pwm ->
                    val p = pwm.panel
                    val cs = if (resizeId == p.id) resizeCs else p.gridColSpan
                    val rs = if (resizeId == p.id) resizeRs else p.gridRowSpan
                    val tw = cs * cellWidthPx + (cs - 1) * gapPx
                    val th = rs * cellHeightPx + (rs - 1) * gapPx
                    val isDragging = dragId == p.id
                    val bumpSlide = rememberBumpSlide(
                        p.id, liveBump.firstOrNull { it.id == p.id } ?: settlingBump.firstOrNull { it.id == p.id },
                        p.gridCol, p.gridRow, colStride, rowStride,
                    )
                    // Bare doors get the door face; a compound that merely
                    // HOLDS a door keeps its own label.
                    val door = if (pwm.metrics.isEmpty() && pwm.childPanels.isEmpty()) {
                        doorRooms[p.id]
                    } else null
                    Surface(
                        color = if (door != null) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    (p.gridCol * colStride).roundToInt(),
                                    (p.gridRow * rowStride).roundToInt(),
                                ) + bumpSlide()
                            }
                            .width(with(density) { tw.toDp() })
                            .height(with(density) { th.toDp() })
                            .then(
                                if (isDragging) Modifier.border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline,
                                    MaterialTheme.shapes.medium,
                                ) else Modifier,
                            ),
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            Text(
                                door?.second ?: labels[p.id] ?: "",
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.Center).padding(4.dp),
                            )
                            // ⚙ settings — top-left pill, as on the phone.
                            Text(
                                "⚙",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                            )
                            // ✕ remove — top-right pill, as on the phone.
                            Text(
                                "✕",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                            )
                            // ⤡ resize — bottom-right pill.
                            Text(
                                "⤡",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                            )
                        }
                    }
                }

                // ── Landing ghost ───────────────────────────────────────
                val id = dragNow
                if (id != null && landing != null) {
                    val (gc, gr, gs) = landing
                    val ghostColor = when (gs) {
                        GridEdit.GhostState.VALID -> MaterialTheme.colorScheme.primary
                        GridEdit.GhostState.DISPLACE -> MaterialTheme.colorScheme.secondary
                        GridEdit.GhostState.COMPOUND -> GoldBright
                        GridEdit.GhostState.ROOM_DROP -> GoalSatisfied
                        GridEdit.GhostState.INVALID -> MaterialTheme.colorScheme.error
                    }
                    val gw = dragColSpan * cellWidthPx + (dragColSpan - 1) * gapPx
                    val gh = dragRowSpan * cellHeightPx + (dragRowSpan - 1) * gapPx
                    Box(
                        Modifier
                            .offset {
                                IntOffset(
                                    (gc * colStride).roundToInt(),
                                    (gr * rowStride).roundToInt(),
                                )
                            }
                            .width(with(density) { gw.toDp() })
                            .height(with(density) { gh.toDp() })
                            .zIndex(15f)
                            .border(2.dp, ghostColor, MaterialTheme.shapes.medium)
                            .clip(MaterialTheme.shapes.medium)
                            .background(ghostColor.copy(alpha = 0.15f)),
                    )
                    // Floating label following the pointer.
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(6.dp),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    (pointerX - dragGrabX).roundToInt(),
                                    (pointerY - dragGrabY).roundToInt(),
                                )
                            }
                            .zIndex(20f),
                    ) {
                        Text(
                            labels[id] ?: "",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        // ── Folder popup — what a compound holds, each row extractable ──
        val fpwm = folderId?.let { fid -> panelsLatest.firstOrNull { it.panel.id == fid } }
        if (fpwm != null) {
            // The popup closes itself when the compound stops being one.
            AlertDialog(
                onDismissRequest = { folderId = null },
                title = {
                    Text(labels[fpwm.panel.id].orEmpty().ifBlank { "Drawer" })
                },
                text = {
                    // A big compound lists many rows — they scroll, the
                    // Done button stays.
                    Column(
                        Modifier
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            "Pull out returns an item to its own tile on the grid.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        fpwm.metrics.forEach { m ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    m.label(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                // Gear — the phone's row gear: this metric's editor.
                                TextButton(
                                    onClick = { folderId = null; onEditMetric(m.id) },
                                    modifier = Modifier.handCursor(),
                                ) { Icon(Icons.Outlined.Settings, contentDescription = "Settings", modifier = Modifier.size(18.dp)) }
                                // The phone refuses to empty a panel: the
                                // last metric stays unless children remain.
                                if (fpwm.metrics.size > 1) {
                                    TextButton(
                                        onClick = {
                                            onExtractMetric(fpwm.panel.id, m.id)
                                        },
                                        modifier = Modifier.handCursor(),
                                    ) { EuLabel("Pull out \u2197") }
                                }
                            }
                        }
                        fpwm.childPanels.forEach { c ->
                            val isDoor = c.metrics.isEmpty() && runCatching {
                                org.json.JSONObject(c.panel.displayConfig)
                                    .optLong("roomDoorFor", -1L) > 0
                            }.getOrDefault(false)
                            val name = runCatching {
                                org.json.JSONObject(c.panel.displayConfig)
                                    .optString("panelName", "")
                            }.getOrDefault("").ifBlank {
                                c.metrics.firstOrNull()?.label()
                                    ?: if (isDoor) "Room door" else "Tile"
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    if (isDoor) "\u2302 $name" else name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                // Gear — the phone's row gear: this child's panel settings.
                                TextButton(
                                    onClick = { folderId = null; onEditChildPanel(c.panel.id) },
                                    modifier = Modifier.handCursor(),
                                ) { Icon(Icons.Outlined.Settings, contentDescription = "Settings", modifier = Modifier.size(18.dp)) }
                                TextButton(
                                    onClick = { onDetachChild(c.panel.id) },
                                    modifier = Modifier.handCursor(),
                                ) { EuLabel("Pull out \u2197") }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { folderId = null },
                        modifier = Modifier.handCursor(),
                    ) { EuLabel("Close") }
                },
                dismissButton = {
                    // The phone's footer: a new metric made straight into this compound.
                    TextButton(
                        onClick = { val pid = fpwm.panel.id; folderId = null; onAddMetric(pid) },
                        modifier = Modifier.handCursor(),
                    ) { EuLabel("+ Add metric") }
                },
            )
        }
    }
}


/**
 * The edit-mode banner — hint + Done — as a FLOATING strip the host pins to
 * the viewport (bottom centre), outside the scroll container, so entering
 * and leaving edit mode never moves the grid under the pointer.
 */
@Composable
internal fun EditGridBanner(onExit: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.material3.Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shadowElevation = 2.dp,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 4.dp),
        ) {
            Text(
                "Editing — drag to move · centre-drop makes a compound · " +
                    "drop on a room door adds to that room · corner handle resizes",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            // edit mode's main act: tonal, as on the phone (FAMILY_UI §10)
            FilledTonalButton(onClick = onExit, modifier = Modifier.padding(start = 8.dp).handCursor()) {
                Text("Done", maxLines = 1, softWrap = false)
            }
        }
    }
}

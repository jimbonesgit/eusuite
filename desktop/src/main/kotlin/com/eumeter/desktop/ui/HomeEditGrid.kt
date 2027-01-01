package com.eumeter.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.PanelOps
import com.eumeter.look.EuLabel
import com.eumeter.ui.grid.EditTileGrid
import com.eumeter.ui.grid.EditTileLook
import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.GridEdit
import com.eumeter.ui.grid.GridUndoState
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.liveMetrics
import com.eumeter.ui.util.label

// ──────────────────────────────────────────────────────────────────────────────
// EDIT MODE ON THE DESKTOP = THE PHONE'S EDIT GRID (2026-11-20).
//
// The grid itself is :ui-core's EditTileGrid — the very code the phone and
// eufiles arrange with (Jim: "desktop yeah shared stuff where we can").
// This file is only the desktop's ADAPTER, as the phone's EditPanelGrid is
// the app's: its panels as GridEdit boxes and edit looks, its writes
// through PanelOps (freeSlot placement, bands — all unchanged), its folder
// card. The pointer dialect is a parameter of the shared grid, never a fork:
// a right-click on a tile is the mouse's hold (secondaryIsHold).
// ──────────────────────────────────────────────────────────────────────────────

/** The GridEdit box of a desktop panel: doors and spacers known to the drop rules. */
internal fun PanelWithContent.editBox(
    doorRooms: Map<Long, Pair<String, String>>,
    doorDrawers: Map<Long, String>,
): GridEdit.Box {
    val p = panel
    val hasDoor = p.id in doorRooms || p.id in doorDrawers
    val bare = metrics.isEmpty() && childPanels.isEmpty()
    return GridEdit.Box(
        id = p.id, col = p.gridCol, row = p.gridRow,
        colSpan = p.gridColSpan, rowSpan = p.gridRowSpan,
        isSpacer = metrics.isEmpty() && runCatching {
            org.json.JSONObject(p.displayConfig).optBoolean("spacer", false)
        }.getOrDefault(false),
        isDoor = hasDoor && bare,
        // A compound holding a nested door: doorRooms maps it to the
        // nested door's room, and its centre drop offers that room too.
        doorInside = hasDoor && !bare,
    )
}

/**
 * What a panel shows in edit mode — the phone's editLook, over the desktop's
 * panels: its own face drawn inert (none for a spacer — its colour, or the
 * word); without a face, its name, or its metrics'. A bare door is named
 * by its room.
 */
internal fun PanelWithContent.editLook(
    doorRoomName: String?,
    face: (@Composable (PanelWithContent) -> Unit)?,
): EditTileLook {
    val pwm = this
    val cfg = com.eumeter.ui.model.ConfigCache.parse(pwm.panel.displayConfig)
    val live = pwm.liveMetrics()
    val isCompound = pwm.metrics.size > 1 || cfg.optBoolean(com.eumeter.ui.model.DrawerPanel.KEY, false)
    val isSpacer = pwm.metrics.isEmpty() && cfg.optBoolean("spacer", false)
    val spacerBg: Color? = if (isSpacer) {
        com.eumeter.ui.util.parseColorOrDefault(cfg.optString("spacerColor", ""), Color.Unspecified)
            .takeIf { it != Color.Unspecified }
    } else null
    val panelName = cfg.optString("panelName", "")
    val label = when {
        isSpacer -> "Spacer"
        panelName.isNotBlank() -> panelName
        doorRoomName != null && pwm.metrics.isEmpty() && pwm.childPanels.isEmpty() -> doorRoomName
        else -> live.joinToString(separator = " · ") { it.label() }.ifBlank { "Tile" }
    }
    val shownFace = if (isSpacer || face == null) null else face
    return EditTileLook(
        label = label,
        isCompound = isCompound,
        background = spacerBg,
        badgeCount = pwm.metrics.size,
        face = shownFace?.let { f ->
            {
                CompositionLocalProvider(com.eumeter.ui.widget.LocalPanelInert provides true) { f(pwm) }
            }
        },
    )
}

/**
 * EDIT MODE, on the desktop — the shared edit grid with the desktop's writes.
 * Drag to MOVE; drop over a neighbour's edge to BUMP it (previewed while the
 * drag is in hand); drop dead-centre to make a COMPOUND; drop on a room's or
 * cabinet's DOOR for the informed flow; the corner pill RESIZES (overlapped
 * panels pushed aside); dwell at a side edge to carry the panel to the next
 * PAGE; tap (or right-click, or hold) PICKS for the pick bar; a tap on a
 * compound opens its folder card; a tap on dead space puts picks down, then
 * leaves edit mode. Every placement question is GridEdit's.
 */
@Composable
internal fun HomeEditGrid(
    store: DesktopStore,
    /** Top-level panels of the page being edited. */
    panels: List<PanelWithContent>,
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
    hasPageBeside: (direction: Int) -> Boolean = { false },
    /** The side edge a carried tile is over (-1, +1), 0 over the page, null when nothing is carried. */
    onEdgeHover: (Int?) -> Unit = {},
    /** Un-nest a child panel (a door included) back onto the grid. */
    onDetachChild: (childId: Long) -> Unit,
    /** Pull one metric out of a compound to its own panel. */
    onExtractMetric: (panelId: Long, metricId: Long) -> Unit,
    /** The ✕ pill. The caller decides whether removal needs a confirm. */
    onRemove: (panelId: Long) -> Unit,
    /** The gear pill: the panel's settings. */
    onOpenSettings: (panelId: Long) -> Unit = {},
    /** The folder card's per-row gear: a metric's editor, a child panel's settings. */
    onEditMetric: (metricId: Long) -> Unit = {},
    onEditChildPanel: (childId: Long) -> Unit = {},
    /** The folder card's "+ Add metric": a new metric straight into this compound. */
    onAddMetric: (panelId: Long) -> Unit = {},
    /** Picked tiles (the pick bar's), held by the host. */
    picked: Set<Long> = emptySet(),
    onPickedChange: (Set<Long>) -> Unit = {},
    onExit: () -> Unit,
    /** The panel's own face, drawn inert under the edit chrome (null: its name). */
    face: (@Composable (PanelWithContent) -> Unit)? = null,
    /** The layout undo (ui-core's, as on the phone and every family grid): offered after a move or resize. */
    undo: GridUndoState? = null,
    /** THE PHONE'S ANCHORED UNDOS — a merge's, a removal's, a drawer drop's — drawn on the grid where they happened. */
    undos: List<com.eumeter.ui.grid.EditUndo> = emptyList(),
    /** A centre-drop merge was made into [targetId]; [undo] takes it back (the phone's "Undo merge"). */
    onMerged: (targetId: Long, undo: () -> Unit) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val offer: (String, () -> Unit) -> Unit = { label, run -> undo?.offer(label, run) }
    /** Compound whose folder card is open (a tap on a compound tile). */
    var folderId by remember { mutableStateOf<Long?>(null) }
    // The card closes itself when the compound leaves the page.
    val folderPwm = folderId?.let { fid -> panels.firstOrNull { it.panel.id == fid } }

    EditTileGrid(
        items = panels,
        boxOf = { it.editBox(doorRooms, doorDrawers) },
        lookOf = { pwm -> pwm.editLook(doorRooms[pwm.panel.id]?.second, face) },
        onMove = { id, c, r, _, _ -> PanelOps.undoable(store, id, "Undo move", offer) { PanelOps.move(store, id, c, r) } },
        onDisplace = { id, c, r, _, _ -> PanelOps.undoable(store, id, "Undo move", offer) { PanelOps.moveWithDisplacement(store, id, c, r) } },
        onCompound = { moving, target ->
            // the two as they stood, so the phone's "Undo merge" can put them back
            val before = PanelOps.rowsSnapshot(store, listOf(moving, target))
            if (PanelOps.mergePanelInto(store, moving, target)) onMerged(target) {
                com.eumeter.desktop.store.RemovedPanels.quietly(store) { PanelOps.restoreRows(store, before) }
            }
        },
        onRemove = onRemove,
        onOpenSettings = onOpenSettings,
        // Same rule as the phone (GridEdit.resizePushesFor), asked again of
        // the stored layout by PanelOps at the moment of the write.
        onResizeWithPush = { id, _, _, cs, rs, _ ->
            PanelOps.undoable(store, id, "Undo resize", offer) { PanelOps.resizeWithPush(store, id, cs, rs) }
        },
        onMoveToPage = onMoveToPage,
        hasPageBeside = hasPageBeside,
        onEdgeHover = onEdgeHover,
        onDropOnDoor = { pid, doorId ->
            val room = doorRooms[doorId]
            val carried = carriedFor(pid)
            if (room != null) {
                if (carried != null) onDropOnDoor(carried, doorId, room.first, room.second)
            } else doorDrawers[doorId]?.let { onDropOnDrawer(pid, it, doorId) }
        },
        opensFolder = { hit ->
            hit.metrics.size > 1 || hit.childPanels.isNotEmpty() ||
                com.eumeter.ui.model.DrawerPanel.isDrawer(hit.panel.displayConfig)
        },
        picked = picked,
        onTogglePick = { id -> onPickedChange(if (id in picked) picked - id else picked + id) },
        onPutPickedInto = { target ->
            picked.filter { it != target }.forEach { PanelOps.mergePanelInto(store, it, target) }
            onPickedChange(emptySet())
        },
        onDeadSpaceTap = { if (picked.isNotEmpty()) onPickedChange(emptySet()) else onExit() },
        openFolderId = folderPwm?.panel?.id,
        onOpenFolder = { folderId = it },
        onCloseFolder = { folderId = null },
        folderAnchor = folderPwm?.editBox(doorRooms, doorDrawers),
        folderPopup = folderPwm?.let { f -> { mod ->
            FolderCard(
                pwm = f,
                onClose = { folderId = null },
                onExtractMetric = { mid -> onExtractMetric(f.panel.id, mid) },
                onEditMetric = { mid -> folderId = null; onEditMetric(mid) },
                onEditChildPanel = { cid -> folderId = null; onEditChildPanel(cid) },
                onDetachChild = onDetachChild,
                onAddMetric = { folderId = null; onAddMetric(f.panel.id) },
                modifier = mod,
            )
        } },
        secondaryIsHold = true,
        undos = undos,
        modifier = modifier,
    )
}

/** The shared pick bar, wired to the desktop's writes. */
@Composable
internal fun HomeEditPickBar(
    store: DesktopStore,
    panels: List<PanelWithContent>,
    picked: Set<Long>,
    onPickedChange: (Set<Long>) -> Unit,
    onSettings: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    /** The layout undo: its words and its arrow in the bar, as on the phone (EditPickBar's undoLabel). */
    undo: GridUndoState? = null,
    modifier: Modifier = Modifier,
) {
    val pickedPanels = panels.filter { it.panel.id in picked }
    if (pickedPanels.isEmpty()) return
    com.eumeter.ui.grid.EditPickBar(
        picked = pickedPanels.map { it.editBox(emptyMap(), emptyMap()) },
        onCancel = { onPickedChange(emptySet()) },
        onSettings = { onPickedChange(emptySet()); onSettings(it) },
        onRemove = { onRemove(it); onPickedChange(emptySet()) },
        onSize = { cs, rs ->
            // The phone's resizePanelsTo: top to bottom, each kept inside
            // the grid, each pushing what it now overlaps — and its undo
            // ("Undo resize (3)"), the surface as it stood.
            val n = pickedPanels.size
            PanelOps.undoable(store, pickedPanels.first().panel.id, if (n == 1) "Undo resize" else "Undo resize ($n)",
                { label, run -> undo?.offer(label, run) }) {
                pickedPanels.sortedWith(compareBy({ it.panel.gridRow }, { it.panel.gridCol })).forEach { pwm ->
                    val p = pwm.panel
                    val col = p.gridCol.coerceAtMost(GRID_COLUMNS - cs).coerceAtLeast(0)
                    if (col != p.gridCol) PanelOps.move(store, p.id, col, p.gridRow)
                    PanelOps.resizeWithPush(store, p.id, cs, rs)
                }
            }
        },
        onNewDrawer = { PanelOps.newDrawerWith(store, picked.toList()); onPickedChange(emptySet()) },
        undoLabel = undo?.current?.label,
        onUndo = { undo?.take() },
        modifier = modifier,
    )
}

/**
 * What a compound holds, each row extractable — hung under its tile by the
 * shared grid (the phone's place for it). The rows are the desktop's own.
 */
@Composable
private fun FolderCard(
    pwm: PanelWithContent,
    onClose: () -> Unit,
    onExtractMetric: (metricId: Long) -> Unit,
    onEditMetric: (metricId: Long) -> Unit,
    onEditChildPanel: (childId: Long) -> Unit,
    onDetachChild: (childId: Long) -> Unit,
    onAddMetric: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.medium
    Box(
        modifier
            .shadow(elevation = 8.dp, shape = shape, clip = false)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            // Clicks inside never fall through to the grid (which closes the card).
            .pointerInput(Unit) {
                awaitEachGesture { awaitFirstDown(requireUnconsumed = false).also { it.consume() } }
            },
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            val name = runCatching {
                org.json.JSONObject(pwm.panel.displayConfig).optString("panelName", "")
            }.getOrDefault("")
            Text(
                name.ifBlank { "Drawer" },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Pull out returns an item to its own tile on the grid.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // A big compound lists many rows — they scroll, the footer stays.
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                pwm.metrics.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(m.label(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onEditMetric(m.id) }, modifier = Modifier.handCursor()) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings", modifier = Modifier.size(18.dp))
                        }
                        // The phone refuses to empty a panel: the last
                        // metric stays unless children remain.
                        if (pwm.metrics.size > 1) {
                            TextButton(onClick = { onExtractMetric(m.id) }, modifier = Modifier.handCursor()) {
                                EuLabel("Pull out ↗")
                            }
                        }
                    }
                }
                pwm.childPanels.forEach { c ->
                    val cfg = runCatching { org.json.JSONObject(c.panel.displayConfig) }.getOrDefault(org.json.JSONObject())
                    val isDoor = c.metrics.isEmpty() && cfg.optLong("roomDoorFor", -1L) > 0
                    val childName = cfg.optString("panelName", "").ifBlank {
                        c.metrics.firstOrNull()?.label() ?: if (isDoor) "Room door" else "Tile"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (isDoor) "⌂ $childName" else childName,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onEditChildPanel(c.panel.id) }, modifier = Modifier.handCursor()) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings", modifier = Modifier.size(18.dp))
                        }
                        TextButton(onClick = { onDetachChild(c.panel.id) }, modifier = Modifier.handCursor()) {
                            EuLabel("Pull out ↗")
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                // The phone's footer: a new metric made straight into this compound.
                TextButton(onClick = onAddMetric, modifier = Modifier.handCursor()) { EuLabel("+ Add metric") }
                Box(Modifier.weight(1f))
                TextButton(onClick = onClose, modifier = Modifier.handCursor()) { EuLabel("Close") }
            }
        }
    }
}

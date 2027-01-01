@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.eumeter.desktop.ui

import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import com.eumeter.ui.widget.inDrawer
import kotlinx.coroutines.flow.first
import com.eumeter.desktop.model.renderId

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.focusable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll as hScrollModifier
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Folder
import com.eumeter.ui.cabinet.fileSearchItems
import com.eumeter.ui.grid.freeRightClick
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Search
import com.eumeter.ui.cabinet.DrawerListItem
import com.eumeter.ui.cabinet.RowAction
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.eumeter.desktop.model.showAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.PanelOps
import com.eumeter.desktop.store.Prefs
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.liveMetrics
import com.eumeter.ui.util.label
import com.eumeter.ui.model.onPage
import com.eumeter.ui.model.onSurface
import com.eumeter.ui.model.pagesOf
import com.eumeter.ui.model.resolvePage
import com.eumeter.ui.panel.PanelCard
import com.eumeter.ui.panel.SliderOverlay
import com.eumeter.ui.model.SliderState
import com.eumeter.ui.model.latestEntryOf
import com.eumeter.ui.note.toggleTaskLine
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.eumeter.ui.grid.PageEdgeZones
import com.eumeter.ui.grid.PageIndicatorDots
import com.eumeter.ui.grid.PanelGridItem
import com.eumeter.ui.grid.PanelGridLayout
import org.json.JSONObject
import com.eumeter.look.desk.dragOut

/**
 * The desktop home grid (SYNC_ENGINE_SPEC.md §7): renders THIS device's
 * adopted layout. First visit auto-adopts the most recently updated other
 * device's layout — a new device starts from the familiar arrangement — and
 * from that moment the copy is local: the phone rearranging never touches it.
 * "Layout ▾" re-imports on demand.
 */
@Composable
fun HomeGridScreen(store: DesktopStore) = LayoutGridScreen(store, roomStore = null)

/**
 * The grid, for the main home OR for one room's interior — the SAME
 * renderer, so the two can never drift apart in behaviour. [roomStore],
 * when given, is the open room's own store: its layout rows come from that
 * room's folder, where every participant's arrangement lives.
 *
 * The PANELS themselves are drawn by :ui-core's PanelCard — the same code
 * the phone runs. This screen's job is only the part that is genuinely
 * desktop's: which layout to adopt, and desktop-shaped paging controls.
 *
 * Adoption differs in exactly one way, and only because of who the
 * candidates are. On the main record the only layouts present are your own
 * devices', so the first one is adopted automatically — there is no
 * ambiguity about whose it is. A shared room's folder holds OTHER PEOPLE's
 * arrangements, so nothing is applied without being chosen... unless every
 * offer happens to be from your own devices, in which case the home rule
 * applies and it is adopted for you. One rule: adopt silently when it can
 * only be you, ask the moment it could be someone else.
 */
@Composable
fun LayoutGridScreen(
    store: DesktopStore,
    roomStore: DesktopStore?,
    /** Enter the room behind a door panel — a room, not its history. */
    onEnterRoom: (roomUid: String, name: String) -> Unit = { _, _ -> },
    /** Open a standing note / to-do in its editor. */
    onOpenNote: (metricUid: String) -> Unit = {},
    /** Open a room's RECORD (its sessions and entries) rather than entering it. */
    onViewRoomData: (roomUid: String) -> Unit = {},
    /** Take the survey behind a survey panel. */
    onTakeSurvey: (surveyId: Long) -> Unit = {},
    /** Open one metric's history. */
    onViewMetric: (metricUid: String) -> Unit = {},
    /** Open Settings — the rail has a tab for it, but the phone puts a gear
     *  in this row and the two should not disagree about where it is. */
    onOpenSettings: () -> Unit = {},
    /** What this tab should CALL itself while a sub-screen (the metric
     *  editor, a reminder manager) is open over the grid; null = plain. */
    onOpenTitleChanged: (String?) -> Unit = {},
    /** What is OPEN over the grid, as a restorable token — "reminders:<uid>"
     *  or "editor:<uid>" — so the workspace can reopen it after a restart;
     *  null = just the grid. [initialDeep] is the token to reopen once. */
    onDeepChanged: (String?) -> Unit = {},
    initialDeep: String? = null,
    onConsumedDeep: () -> Unit = {},
    /**
     * The home controls live in the GREETING STRIP now (App.kt), beside the
     * sync circle, exactly as the phone has them — one row of icons rather
     * than two. They still act on this screen's own state, so the strip
     * raises these flags and this screen owns what they mean.
     */
    openNewMetric: Boolean = false,
    onNewMetricHandled: () -> Unit = {},
    openLayoutMenu: Boolean = false,
    onLayoutMenuHandled: () -> Unit = {},
    /** HOME AS A CABINET (§17.6): the strip's magnifier searches the whole record. */
    openSearch: Boolean = false,
    onSearchHandled: () -> Unit = {},
    /** Bumped by the Home button: fold the search away, show the grid. */
    homeResetTick: Int = 0,
    /** What was just recorded, so the grid can acknowledge it and offer
     *  the way back out. Null = nothing to show. */
    recent: com.eumeter.desktop.store.RecentActions? = null,
    /** Open (or reuse) the STORE of a room this grid shows a door to —
     *  the add-to-room flow writes the window/move into that room's own
     *  arrangement without navigating into it. */
    onResolveRoomStore: (roomUid: String, roomName: String) -> DesktopStore? = { _, _ -> null },
    /** Test hook: the page the grid is showing, each time it changes. */
    onPageShown: (Int) -> Unit = {},
    /** The drawer whose surface to show (FILING_CABINET_SPEC.md §8); null = the grid itself. */
    drawerUid: String? = null,
    onEnterDrawer: (drawerUid: String) -> Unit = {},
    onLeaveDrawer: () -> Unit = {},
    /** Out of every drawer at once, back to the record's own grid. */
    onGoHome: () -> Unit = {},
    /** MIDDLE-CLICK: open aside — in a new workspace tab, without leaving this one. */
    onOpenNoteAside: (metricUid: String, name: String) -> Unit = { _, _ -> },
    /**
     * THE PLACE'S PICTURE, HANDED UP (Jim, 2026-11-08: the background
     * "should be covered but continued below the eumeter button bar"): the
     * window shell draws it behind its greeting strip and tab strip as well
     * as this grid, so the file to show (null = none) is reported here while
     * this screen stands. Null means draw it here, under the grid alone.
     */
    onBackdrop: ((java.io.File?) -> Unit)? = null,
    /** An inner view of home (the reminder manager) publishes its way out, so the
     *  strip's Back and Home show and work there (Jim, 2026-11-09: "no home,
     *  no back button, no way to get home"). */
    onInnerBackChange: ((() -> Unit)?) -> Unit = {},
    onEnterDrawerAside: (drawerUid: String, name: String) -> Unit = { _, _ -> },
    /** The survey builder, for "+ Create new survey" / "+ New survey". */
    onCreateSurvey: () -> Unit = {},
    /**
     * EDIT MODE'S DONE IS IN THE HEADER, as on the phone (FAMILY_UI §13): the
     * window's strip (App.kt) shows ui-core's EditDoneButton in place of
     * home's buttons while this is true, and bumps [editDoneTick] when it is
     * pressed. Null: no strip hosts it (a test harness) — the grid's own
     * ways out (Esc, a click on nothing) still leave.
     */
    onEditModeChange: ((Boolean) -> Unit)? = null,
    editDoneTick: Int = 0,
    /** The header's ORGANISE (beside Done, as on the phone): bumped to open the layer's organiser. */
    organiseTick: Int = 0,
) {
    val inRoom = roomStore != null
    // Hold-to-slide and type-a-value both open over the whole surface, so
    // their state lives here rather than inside a panel: a panel that owned
    // it would be unmounted by the very recomposition its own capture causes.
    var slider by remember { mutableStateOf<SliderState?>(null) }
    // Entry pop-ups are TAB-CONFINED overlays (TabOverlay), not window
    // dialogs, and their state is saveable: switch to another tab and come
    // back, the entry box is still standing (Jim).
    var manualEntry by androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = ManualEntrySaver,
    ) { mutableStateOf<ManualEntry?>(null) }
    var stringEntry by androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = StringEntrySaver,
    ) { mutableStateOf<StringEntry?>(null) }
    // EDIT MODE — the phone's own edit grid (:ui-core EditTileGrid, via
    // HomeEditGrid). Hold or right-click a panel to enter; drag to move,
    // bump, compound, drop on a door for the informed add-to-room flow,
    // corner-resize, ✕ remove, click/right-click to pick; Esc / Done /
    // dead-space tap leaves.
    var editMode by remember(inRoom) { mutableStateOf(false) }
    /** Tiles picked for the edit-mode pick bar; put down when edit mode ends. */
    var editPicked by remember(inRoom) { mutableStateOf(emptySet<Long>()) }
    /** THE LAYOUT UNDO — the phone's chip, on ui-core's code (GridUndoState): the newest move,
     *  resize, pick-bar size or page carry, for ten seconds; gone when edit mode ends (the phone's exitEditMode). */
    val layoutUndo = com.eumeter.ui.grid.rememberGridUndo()
    /**
     * THE PHONE'S ANCHORED UNDOS (FAMILY_UI §13), on the edit grid where the act happened: a merge's
     * under the drawer it made (three seconds), a removal's where the tile stood and a drawer drop's
     * under the drawer (eight) — the phone's undoPanelId / lastRemovedPanel / lastDrawerDrop.
     */
    var mergeUndo by remember { mutableStateOf<AnchoredUndo?>(null) }
    var removeUndo by remember { mutableStateOf<AnchoredUndo?>(null) }
    var drawerUndo by remember { mutableStateOf<AnchoredUndo?>(null) }
    LaunchedEffect(mergeUndo) { if (mergeUndo != null) { kotlinx.coroutines.delay(3_000L); mergeUndo = null } }
    LaunchedEffect(removeUndo) { if (removeUndo != null) { kotlinx.coroutines.delay(8_000L); removeUndo = null } }
    LaunchedEffect(drawerUndo) { if (drawerUndo != null) { kotlinx.coroutines.delay(8_000L); drawerUndo = null } }
    LaunchedEffect(editMode) {
        // The layout undo outlives Done (the phone's, every grid's): its chip runs its ten seconds out.
        if (!editMode) { editPicked = emptySet(); mergeUndo = null; removeUndo = null; drawerUndo = null }
    }
    // the header's Done (App.kt's strip): told when edit mode starts and ends, and pressed through the tick
    val reportEdit by androidx.compose.runtime.rememberUpdatedState(onEditModeChange)
    LaunchedEffect(editMode) { reportEdit?.invoke(editMode) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { reportEdit?.invoke(false) } }
    /** ORGANISE (ui-core's OrganiseSheet, the phone's): open, and the drawer it is focused on (null = the whole layer). */
    var organiseOpen by remember { mutableStateOf(false) }
    var organiseFocus by remember { mutableStateOf<Long?>(null) }
    var seenOrganiseTick by remember { mutableStateOf(organiseTick) }
    LaunchedEffect(organiseTick) { if (organiseTick != seenOrganiseTick) { seenOrganiseTick = organiseTick; organiseFocus = null; organiseOpen = true } }
    var seenDoneTick by remember { mutableStateOf(editDoneTick) }
    LaunchedEffect(editDoneTick) { if (editDoneTick != seenDoneTick) { seenDoneTick = editDoneTick; editMode = false } }
    /** A drop on a door, awaiting the informed flow. */
    var roomDrop by remember { mutableStateOf<RoomDropAsk?>(null) }
    /** A drop on a cabinet door: move in, or make a drawer of the two (asked, Jim 2026-11-06). */
    var drawerDrop by remember { mutableStateOf<DrawerDropAsk?>(null) }
    /** A shared room's door about to be removed: (panelId, roomName). */
    var doorRemoveAsk by remember { mutableStateOf<Pair<Long, String>?>(null) }
    // THE ASK before a removal that would ARCHIVE something — the phone's
    // HomeViewModel.ArchiveAsk, here: (store, panel, the metric uids that
    // would then live nowhere on this grid). A pure window/door goes at once.
    var removeArchiveAsk by remember { mutableStateOf<Triple<DesktopStore, Long, List<String>>?>(null) }
    /** The last door of an EMPTY cabinet: (store, panel, cabinet name) — the door alone, or the cabinet too? */
    var removeCabinetDoorAsk by remember { mutableStateOf<Triple<DesktopStore, Long, String>?>(null) }
    /** A DRAWER WITH THINGS IN IT about to go (the phone's DrawerRemoveAsk): (store, panel, name to count). */
    var drawerRemoveAsk by remember { mutableStateOf<Triple<DesktopStore, Long, Pair<String, Int>>?>(null) }
    fun offerRemoveUndo(
        s: DesktopStore, box: com.eumeter.ui.grid.GridEdit.Box, snap: JSONObject, shelfBefore: Set<String>,
        unpanelled: List<String>, archived: List<JSONObject>, revivedCabinet: String? = null,
    ) {
        val written = com.eumeter.desktop.store.RemovedPanels.uids(s) - shelfBefore
        removeUndo = AnchoredUndo("Undo remove", box, below = false) {
            revivedCabinet?.let { u -> s.editRow(com.eumeter.desktop.model.T.DRAWERS, u) { put("deletedAt", JSONObject.NULL) } }
            com.eumeter.desktop.store.Prefs.clearUnpanelled(unpanelled.toSet())
            archived.forEach { w -> com.eumeter.desktop.store.Ops.setMetricArchived(s, w, false) }
            com.eumeter.desktop.store.RemovedPanels.quietly(s) { com.eumeter.desktop.store.PanelOps.restoreSubtree(s, snap) }
            com.eumeter.desktop.store.RemovedPanels.retire(s, written)
        }
    }
    /** The last door of an empty cabinet, answered: off the grid (the cabinet kept) or with its cabinet — either undoable, as on the phone. */
    fun removeDoorUndoable(s: DesktopStore, pid: Long, deleteCabinet: Boolean) {
        val cabinetUid = if (deleteCabinet) com.eumeter.desktop.store.CabinetOps.emptyCabinetBehind(s, pid)?.first else null
        val snap = if (editMode) com.eumeter.desktop.store.PanelOps.subtreeSnapshot(s, pid) else null
        val box = com.eumeter.desktop.store.PanelOps.boxOf(s, pid)
        val shelfBefore = com.eumeter.desktop.store.RemovedPanels.uids(s)
        com.eumeter.desktop.store.PanelOps.removePanel(s, pid, deleteEmptyCabinet = deleteCabinet)
        if (snap != null && box != null) offerRemoveUndo(s, box, snap, shelfBefore, emptyList(), emptyList(), revivedCabinet = cabinetUid)
    }
    fun removePanelAsking(s: DesktopStore, pid: Long, drawerAnswered: Boolean = false) {
        // THE LAST DOOR OF AN EMPTY CABINET ASKS (Jim, 2026-11-07): the same
        // ✕ means "off my grid for now" or "I never wanted this cabinet".
        com.eumeter.desktop.store.CabinetOps.emptyCabinetBehind(s, pid)?.let { (_, name) ->
            removeCabinetDoorAsk = Triple(s, pid, name)
            return
        }
        // A DRAWER WITH THINGS IN IT ASKS, and goes on the shelf (Jim,
        // 2026-11-09: a drawer "just disappeared … should have checked
        // before deleting all and apps within like that"): the phone's
        // DrawerRemoveAsk — keep the contents out on the grid, cancel, or
        // remove all — and whatever goes is snapshotted whole, so the
        // gear's "Removed drawers" can put it back as it was.
        val layout = s.ownLayoutOrRoom()
        val panelRows = com.eumeter.desktop.store.PanelOps.panelsOf(layout)
        val rootRow = panelRows.firstOrNull { it.optLong("id") == pid }
        val rootCfg = runCatching { JSONObject(rootRow?.optString("displayConfig", "{}") ?: "{}") }.getOrDefault(JSONObject())
        val rootLinks = layout?.optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
            .filter { it.optLong("panelId") == pid }.sortedBy { it.optInt("position", 0) }
        val rootKids = panelRows.filter { (it.opt("parentPanelId") as? Number)?.toLong() == pid }
        val drawerLike = rootRow != null && (rootKids.isNotEmpty() || rootLinks.size > 1 || com.eumeter.ui.model.DrawerPanel.isDrawer(rootCfg.toString()))
        val drawerCount = rootLinks.size + rootKids.size
        val drawerName = rootCfg.optString("panelName", "").ifBlank {
            rootLinks.firstOrNull()?.optString("metricUid")?.let { mu -> s.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == mu }?.optString("name") }
                ?.ifBlank { null } ?: "Drawer"
        }
        if (drawerLike && drawerCount > 0 && !drawerAnswered) {
            drawerRemoveAsk = Triple(s, pid, drawerName to drawerCount)
            return
        }
        val orphans = com.eumeter.desktop.store.PanelOps.orphansIfRemoved(s, pid)
        // Only real content is asked about (the phone's rule, 2026-10-30): an
        // app/widget is no metric — the program is still there — so its row
        // goes quietly with its panel.
        val rows = s.rows(com.eumeter.desktop.model.T.METRICS).filter { it.optString("uid") in orphans }
        val (widgets, real) = rows.partition { it.optString("inputType") == "WIDGET" }
        // REMOVING A PANEL NEVER ARCHIVES, NEVER ASKS (Jim, 2026-11-07; the
        // phone's reviewOrphans): the thing stays housed where it is with no
        // panel, listed under the gear's "No panel here" with Put here /
        // Archive / Open. App tiles alone go quietly to the archive.
        val snap = if (editMode) com.eumeter.desktop.store.PanelOps.subtreeSnapshot(s, pid) else null
        val box = com.eumeter.desktop.store.PanelOps.boxOf(s, pid)
        val shelfBefore = com.eumeter.desktop.store.RemovedPanels.uids(s)
        com.eumeter.desktop.store.Prefs.markUnpanelled(real.map { it.optString("uid") })
        com.eumeter.desktop.store.PanelOps.removePanel(s, pid)
        // The record's `removedPanels` shelf notes what went (DesktopStore.recordRemovedPanels, on the layout write).
        widgets.forEach { com.eumeter.desktop.store.Ops.setMetricArchived(s, it, true) }
        // THE PHONE'S "Undo remove", where the tile stood: the tile back with all it held, its
        // things off "No panel here", the app tiles back from the archive, the shelf row retired.
        if (snap != null && box != null) offerRemoveUndo(s, box, snap, shelfBefore, real.map { it.optString("uid") }, widgets)
    }
    /** Compound quick-access overlay — the phone's tap-a-compound view.
     *  A stack, because a child compound opens one level deeper. Saveable,
     *  so it survives a workspace switch: open a folder, check another tab,
     *  come back and tap the final metric (Jim). */
    var accessStack by androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = AccessStackSaver,
    ) { mutableStateOf<List<Long>>(emptyList()) }
    com.eumeter.ui.LocalDismissHandler.current.Register(accessStack.isNotEmpty()) {
        accessStack = accessStack.dropLast(1)
    }
    com.eumeter.ui.LocalDismissHandler.current.Register(manualEntry != null) { manualEntry = null }
    com.eumeter.ui.LocalDismissHandler.current.Register(stringEntry != null) { stringEntry = null }
    com.eumeter.ui.LocalDismissHandler.current.Register(editMode || roomDrop != null) {
        if (roomDrop != null) roomDrop = null else editMode = false
    }
    /** The gear on a tile in edit mode: which panel's settings are open. */
    var settingsPanelId by remember { mutableStateOf<Long?>(null) }
    /** "New room" from the add chooser: the room settings dialog, creating. */
    var creatingRoom by remember { mutableStateOf(false) }
    // THE EDITOR'S DRAFT SURVIVES A TAB SWITCH — see EditorDrafts. The id is
    // saveable (so this tab finds its draft again); the draft itself is not
    // in the composition at all.
    val draftKey = androidx.compose.runtime.saveable.rememberSaveable { "home:" + java.util.UUID.randomUUID() }
    val draft = remember(draftKey) { EditorDrafts.of(draftKey) }
    /** "+ Add metric" in a compound's folder: the new metric joins THIS panel. */
    var editorTargetPanel by draft.targetPanel
    com.eumeter.ui.LocalDismissHandler.current.Register(creatingRoom) { creatingRoom = false }
    /** The reminder manager (metric uid) a tap on a reminder panel opened.
     *  Saveable: switching tabs and back must land on the manager again,
     *  not on the grid with the manager silently gone (Jim: "a ghost"). */
    var reminderManagerUid by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    /** The metric editor over this surface: the live form, the uid being
     *  edited (null = creating), and the type the add menu locked. */
    var editorForm by draft.form
    var editorUid by draft.uid
    var editorLocked by draft.locked
    com.eumeter.ui.LocalDismissHandler.current.Register(settingsPanelId != null) { settingsPanelId = null }
    com.eumeter.ui.LocalDismissHandler.current.Register(reminderManagerUid != null) { reminderManagerUid = null }
    LaunchedEffect(reminderManagerUid) {
        onInnerBackChange(if (reminderManagerUid != null) ({ reminderManagerUid = null }) else null)
    }
    DisposableEffect(Unit) { onDispose { onInnerBackChange(null) } }
    com.eumeter.ui.LocalDismissHandler.current.Register(editorForm != null) {
        editorForm = null; editorUid = null; editorLocked = null
    }
    fun openEditor(uid: String) {
        val row = (roomStore ?: store).row(com.eumeter.desktop.model.T.METRICS, uid) ?: return
        val type = runCatching { com.eumeter.ui.model.PanelInputType.valueOf(row.optString("inputType")) }
            .getOrDefault(com.eumeter.ui.model.PanelInputType.BOOLEAN)
        editorUid = uid
        editorLocked = null
        editorForm = com.eumeter.ui.model.metricFormOf(
            name = row.optString("name"),
            inputType = type,
            config = row.strOrNull("config"),
            unit = row.strOrNull("unit"),
            icon = row.strOrNull("icon"),
            completeColorHex = row.strOrNull("completeColorHex"),
            incompleteColorHex = row.strOrNull("incompleteColorHex"),
            description = row.strOrNull("description"),
            groupTag = row.strOrNull("groupTag"),
            tags = row.strOrNull("tags"),
            surveyId = row.lngOrNull("surveyId"),
            editLockMode = row.strOrNull("editLockMode"),
            editGraceMinutes = row.optInt("editGraceMinutes", 5),
        )
    }
    fun openCreate(locked: com.eumeter.ui.model.PanelInputType?) {
        editorUid = null
        editorTargetPanel = null
        editorLocked = locked
        editorForm = (locked?.let { com.eumeter.ui.model.MetricForm(inputType = it).withTypeDefaults() }
            ?: com.eumeter.ui.model.MetricForm())
    }
    // MEMOISED on the store's revision: otherLayouts() copies, filters and
    // sorts the layouts table, and this composable recomposes on every
    // tick of the scaffold (timers, eusync polls). Once per change is the
    // right number of times.
    val layoutRev by (if (inRoom) roomStore!!.revision else store.revision).collectAsState()
    val own = remember(layoutRev, inRoom) {
        // (a copy of the whole layout, read for looking only: made once per change, not at every return home)
        LastSeen.layout(if (inRoom) roomStore!! else store, layoutRev) { if (inRoom) roomStore!!.ownRoomLayout() else store.ownLayout() }
    }
    val others = remember(layoutRev, inRoom) { if (inRoom) roomStore!!.otherRoomLayouts() else store.otherLayouts() }
    // Only auto-adopt when every offer is one of YOUR OWN devices.
    val ownWriters = remember(others.size) {
        store.rows("writers")
            .filter { it.optString("userUid").isNotBlank() && it.optString("userUid") == store.userUid }
            .map { it.optString("writerId") }.toSet()
    }
    // THE MAIN RECORD HOLDS ONLY THIS PERSON'S DEVICES (SYNC_ENGINE_SPEC
    // §10), so for HOME a layout row is an own device unless the registry
    // names a DIFFERENT person for it. Gating on the registry's positive
    // list meant a device whose writer row had not arrived (or carried no
    // userUid) was never followed — the phone's rule, mirrored.
    val foreignWriters = remember(others.size) {
        store.rows("writers")
            .filter { it.optString("userUid").isNotBlank() && it.optString("userUid") != store.userUid }
            .map { it.optString("writerId") }.toSet()
    }
    // DOES THIS SURFACE FOLLOW? Home: the Settings switch, own devices only
    // (home is never shared). A room: its own switch (config followLayout,
    // absent = on) — and it follows ANY PARTICIPANT's newest arrangement,
    // not just your own devices: the room looks the same wherever the
    // change came from (Jim). Off, arrangements are personal copies.
    // Memoised: this composable recomposes on every scaffold tick (a running
    // timer repaints once a second), and this parsed the room's config each time.
    val roomFollows = remember(layoutRev, inRoom) {
        inRoom && (roomStore!!.rows(com.eumeter.desktop.model.T.ROOMS)
            .firstOrNull { it.optString("uid") == roomStore.roomUid }
            ?.let { runCatching { org.json.JSONObject(it.optString("config").ifBlank { "{}" }).optBoolean("followLayout", true) }.getOrDefault(true) }
            ?: true)
    }
    val allOffersAreMine = others.isNotEmpty() &&
        (!inRoom || roomFollows || others.all { it.optString("writerId") in ownWriters })

    LaunchedEffect(own == null, others.size, allOffersAreMine) {
        if (own == null && allOffersAreMine) {
            if (inRoom) roomStore!!.adoptRoomLayout(others.first()) else store.adoptLayout(others.first())
        }
    }
    if (own == null) {
        // A COLUMN, not siblings in the parent Box — the hint and the
        // offer buttons drew on top of each other (Jim, 2026-09-15).
        Column(Modifier.fillMaxWidth()) {
        EmptyHint(
            when {
                others.isEmpty() && inRoom ->
                    "No arrangement for this room yet: arrange it on your phone and sync, " +
                        "or take a copy of someone else's from “Layout ▾”."
                others.isEmpty() ->
                    "No layout in the folder yet: arrange the home screen on your phone and run a backup."
                !allOffersAreMine ->
                    "Others have arranged this room. This room keeps its own arrangement per device " +
                        "(room settings): take a copy of one below, or arrange it yourself."
                else -> "adopting your layout…"
            },
        )
        if (own == null && !allOffersAreMine && others.isNotEmpty()) {
            RoomLayoutOffers(store, roomStore!!, others)
        }
        }
        return
    }

    val adapter = remember(store, roomStore) { HomeAdapter(roomStore ?: store, roomsStore = store) }
    // Observe the store's revision HERE, where the panels are actually built.
    // A parent that merely reads the revision does not make this recompute —
    // Compose re-runs the function that read the state, and that has to be
    // this one, or a logged value never repaints its panel.
    val contentStore = roomStore ?: store
    val revision by contentStore.revision.collectAsState()

    // AUTO-FOLLOW (Jim): one-directional "keep this grid matching my
    // phone's". Merging layouts is overcomplication and divergence stays
    // first-class — but when following is ON, any NEWER layout row from
    // the followed device is adopted on sight: the same one-time copy the
    // menu item performs, done automatically each time the source changes.
    // Local rearranging still works between the source's changes; the next
    // change overwrites it, which is what following means. Main grid only —
    // a room's arrangement is a personal view of a shared space.
    var followWriter by remember { mutableStateOf(Prefs.followLayoutWriter()) }
    if (!inRoom) {
        LaunchedEffect(revision, followWriter) {
            val src = followWriter ?: return@LaunchedEffect
            val row = others.firstOrNull { it.optString("writerId") == src }
                ?: return@LaunchedEffect
            val stamp = com.eumeter.app.domain.sync.MergeCore.stampOf(row)
            if (stamp > Prefs.followedLayoutStamp()) {
                store.adoptLayout(row)
                Prefs.setFollowedLayoutStamp(stamp)
            }
        }
    }
    // FOLLOW THE NEWEST of your own devices (Settings → "Keep panel layout
    // and colours in step"), home and rooms alike — the phone's rule,
    // with the same three guards: own device, newer than ours, and a
    // DIFFERENT arrangement (LayoutFingerprint), which is what stops two
    // following devices adopting each other's re-stamped copies forever.
    LaunchedEffect(layoutRev, others.size) {
        // FOLLOWING IS THE DEFAULT (Jim): the home screen by the Settings
        // switch, each room by its own switch in room settings — "keep this
        // room's appearance in step across devices", on unless turned off.
        val follows = if (!inRoom) Prefs.followLayouts() else roomFollows
        if (!follows) return@LaunchedEffect
        // Home: your own devices. A room: any participant — the newest wins.
        val newest = (if (inRoom) others.firstOrNull()
                      else others.firstOrNull { it.optString("writerId") !in foreignWriters })
            ?: return@LaunchedEffect
        val surface = if (inRoom) roomStore!!.roomUid else "home"
        val sig = com.eumeter.app.domain.sync.LayoutFingerprint.of(newest)
        if (sig == Prefs.followedLayoutSig(surface)) return@LaunchedEffect
        val mine = own?.let { com.eumeter.app.domain.sync.MergeCore.stampOf(it) } ?: 0L
        if (com.eumeter.app.domain.sync.MergeCore.stampOf(newest) <= mine) return@LaunchedEffect
        if (own != null && com.eumeter.app.domain.sync.LayoutFingerprint.of(own) == sig) return@LaunchedEffect
        if (inRoom) roomStore!!.adoptRoomLayout(newest) else store.adoptLayout(newest)
        Prefs.setFollowedLayoutSig(surface, sig)
    }

    // Filing first (the phone's RepairCabinetsUseCase): default cabinet,
    // every note filed, filing panels in OUR layout, doors for new drawers.
    LaunchedEffect(revision) {
        runCatching { com.eumeter.desktop.store.CabinetOps.ensure(contentStore) }
    }
    // A tile whose look follows the clock alone (time left, freshness) is
    // redrawn once a minute, as the phone does; with no such tile nothing ticks.
    var lookTick by remember { mutableStateOf(0) }
    val allPanels = remember(revision, own, lookTick) {
        if (lookTick == 0 && own != null) LastSeen.tiles(contentStore, revision) { adapter.panels(own) } else adapter.panels(own)
    }
    val looksFollowTime = remember(allPanels) { com.eumeter.ui.model.tilesMoveWithTime(allPanels) }
    LaunchedEffect(looksFollowTime) {
        if (looksFollowTime) while (true) { kotlinx.coroutines.delay(60_000); lookTick++ }
    }
    // Sessions running in any room, on any device — read off the room
    // folders in the background (docs/SESSIONS_ACROSS_DEVICES.md).
    val runningSessions by androidx.compose.runtime.produceState(LastSeen.sessionsOf(store), store) {
        while (true) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.eumeter.desktop.store.SessionsHere.runningByRoom(store) }.getOrDefault(value)
            }
            LastSeen.sawSessions(store, value)
            kotlinx.coroutines.delay(15_000L)
        }
    }
    val doorInfo = remember(revision, runningSessions) { adapter.roomDoorInfo(runningSessions) }
    val drawerInfo = remember(revision) { adapter.drawerDoorInfo() }
    val drawerRows = remember(revision) { com.eumeter.desktop.store.CabinetOps.drawersLive(contentStore) }
    val roomUidById = remember(revision) { adapter.roomUidById() }
    val metricUidById = remember(revision) { adapter.metricUidById() }
    // The phone's log flash: captures report to CaptureFlash by metric uid;
    // panels light by id — instant feedback right where the tap landed.
    val flashUids by com.eumeter.desktop.store.CaptureFlash.flashing.collectAsState()
    val recentlyLoggedIds = remember(flashUids, metricUidById) {
        metricUidById.entries.filter { it.value in flashUids }.map { it.key }.toSet()
    }

    // Surface, visibility and pages are the SHARED rules' answers — asking
    // them again here is exactly how this screen drifted from the phone.
    // Inside a room, the panels come from THAT ROOM'S record, where they
    // carry the room's own id — filtering for roomId == null there found
    // nothing, which is why using a room arrangement did nothing at all.
    val surfaceRoomId = remember(revision, inRoom) {
        if (inRoom) {
            roomStore!!.rows(com.eumeter.desktop.model.T.ROOMS)
                .firstOrNull { it.optString("uid") == roomStore.roomUid }
                ?.lngOrNull("id")
        } else null
    }
    // Once per panel set, not per recomposition: onSurface reads every
    // panel's parsed display config, and this body re-runs on each timer
    // tick, flash and hover change.
    val surfacePanels = remember(allPanels, surfaceRoomId, drawerUid) {
        allPanels.onSurface(roomId = surfaceRoomId, drawerUid = drawerUid)
    }
    val pages = remember(surfacePanels) { pagesOf(surfacePanels) }
    // WHERE YOU WERE, kept. AnimatedContent throws a departing page's
    // composition away, which reset every compound panel to its front page
    // the moment you swiped away and back (Jim: they should remain where
    // they were; only a deliberate trip through the home button resets).
    // A saveable holder keyed on the page keeps each page's remembered
    // state — compound pager positions included — across page switches.
    val pageStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    // SAVEABLE, and not reset by a layout write: the page you were on is
    // where back (and a tab switch) returns you, as on the phone. It used
    // to be keyed on the layout's stamp, so any panel edit — or another
    // device's arrangement arriving — threw you to page one. resolvePage
    // clamps it if the page no longer exists.
    // (kept, too, across a restart in the tab's saved entry: TabKeep)
    var preferredPage by rememberKeptInt("home:page")
    val page = resolvePage(pages, preferredPage)
    LaunchedEffect(page) { onPageShown(page) }
    // A PAGE IS A PAGE (HomeGutters.kt): one page on screen at a chosen
    // width, never stretched into slabs across a wide window. The width
    // the window has to spare becomes two gutters — the page arrows, and
    // the drag handle that sets the page width. Every flip goes through
    // flipPage: one page per step.
    var chosenPageWidth by remember { mutableStateOf(com.eumeter.desktop.store.Prefs.homePageWidth().dp) }
    val canFlip = pages.size > 1
    /** A tile being carried: the side edge it is over, 0 over the page, null when none is (PageEdgeZones). */
    var carryEdge by remember { mutableStateOf<Int?>(null) }
    // LIVE STATE, NOT THE COMPOSITION'S SNAPSHOT. This function is handed
    // to gesture nodes that keep the FIRST lambda they were given while
    // the grid box sits inside a BoxWithConstraints; `page` captured at
    // composition therefore stayed at its first value, so every push
    // computed "the page after 0" — on a home with pages -1, 0, 4 that is
    // the LAST page rightward and the FIRST leftward, from anywhere
    // (Jim, 2026-09-23, four reports; the probe log showed
    // `page=0` on every flip while `preferred` had long moved).
    // Reading the state objects here gives the current page every time.
    val pagesLive by androidx.compose.runtime.rememberUpdatedState(pages)
    fun flipPage(direction: Int) {
        val ps = pagesLive
        val current = resolvePage(ps, preferredPage)
        val i = ps.indexOf(current)
        val next = ps.getOrNull(i + direction)
        SwipeProbeLog.log("flipPage dir=$direction page=$current idx=$i pages=$ps -> $next")
        next?.let { preferredPage = it }
    }
    var layoutMenu by remember { mutableStateOf(false) }
    // The add chooser (the phone's Add dialog): every kind gets its own door.
    var addChooser by remember { mutableStateOf(false) }
    var addPickMetric by remember { mutableStateOf(false) }
    /** Housed on this surface with no panel or door on it (the phone's HomeViewModel.noPanelHere). */
    data class NoPanelItem(val key: String, val name: String, val kind: String, val metricUid: String? = null, val metricId: Long? = null, val drawerUid: String? = null, val roomUid: String? = null) {
        val isNote get() = kind == "note" || kind == "to-do"
        val isRoom get() = roomUid != null
    }
    val noPanelHere = remember(revision, surfacePanels, drawerRows) {
        val recordRoomUid = contentStore.roomUid.takeIf { contentStore.roomMode && it.isNotBlank() }
        val metricIdsHere = HashSet<Long>()
        val cabinetDoorsHere = HashSet<String>()
        val roomDoorsHere = HashSet<Long>()
        fun walk(p: com.eumeter.ui.model.PanelWithContent) {
            p.metrics.forEach { metricIdsHere += it.id }
            runCatching { org.json.JSONObject(p.panel.displayConfig) }.getOrNull()?.let { o ->
                o.optString("drawerDoorFor", "").takeIf { it.isNotBlank() }?.let { cabinetDoorsHere += it }
                o.optLong("roomDoorFor", -1L).takeIf { it > 0 }?.let { roomDoorsHere += it }
            }
            p.childPanels.forEach { walk(it) }
        }
        surfacePanels.forEach { walk(it) }
        val out = ArrayList<NoPanelItem>()
        drawerRows
            .filter { d -> d.strOrNull("parentUid") == drawerUid && (drawerUid != null || d.strOrNull("roomUid") == recordRoomUid) }
            .filter { d -> d.optString("uid") !in cabinetDoorsHere && !com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(d.optString("uid"), d.strOrNull("roomUid")) }
            .sortedBy { it.optString("name").lowercase() }
            .forEach { d -> out += NoPanelItem("cabinet:" + d.optString("uid"), d.optString("name"), "cabinet", drawerUid = d.optString("uid")) }
        if (drawerUid == null) {
            val roomIdByUid = roomUidById.entries.associate { (id, uid) -> uid to id }
            store.rows(com.eumeter.desktop.model.T.ROOMS)
                .filter { r -> r.isLive && !r.optBoolean("isArchived") && (r.strOrNull("parentRoomUid") ?: "").ifBlank { null } == recordRoomUid }
                .filter { r -> roomIdByUid[r.optString("uid")]?.let { it !in roomDoorsHere } ?: true }
                .sortedBy { it.optString("name").lowercase() }
                .forEach { r -> out += NoPanelItem("room:" + r.optString("uid"), r.optString("name"), "room", roomUid = r.optString("uid")) }
        }
        contentStore.rows(com.eumeter.desktop.model.T.METRICS)
            .filter { m -> m.isLive && !m.optBoolean("isArchived") }
            // Apps included (Jim, 2026-11-09): an app that lost its panel is found here, as on the phone.
            .filter { m -> m.optString("inputType") !in setOf("SPACER", "ROOM") }
            .filter { m -> m.lngOrNull("id")?.let { it !in metricIdsHere } ?: true }
            .filter { m -> com.eumeter.desktop.store.CabinetOps.drawerUidOf(m) == drawerUid }
            .sortedBy { com.eumeter.desktop.store.TapLog.labelOf(it).lowercase() }
            .forEach { m ->
                val isNote = com.eumeter.desktop.store.CabinetOps.isNote(m)
                val type = runCatching { com.eumeter.ui.model.PanelInputType.valueOf(m.optString("inputType")) }.getOrNull()
                val kind = when {
                    isNote -> if (m.optString("inputType") == "TODO") "to-do" else "note"
                    m.optString("inputType") == "WIDGET" -> "app"
                    else -> type?.let { typeLabel(it) } ?: m.optString("inputType")
                }
                out += NoPanelItem("metric:" + m.optString("uid"), com.eumeter.desktop.store.TapLog.labelOf(m), kind, metricUid = m.optString("uid"), metricId = m.lngOrNull("id"))
            }
        out
    }
    var noPanelOpen by remember { mutableStateOf(false) }
    /** REMOVED PANELS (Jim, 2026-11-09): the record's synced shelf — what
     *  left any device's grid with content; Restore puts it back here. */
    LaunchedEffect(Unit) { runCatching { com.eumeter.desktop.store.RemovedPanels.importLegacyShelf(store) } }
    val removedPanels = remember(revision) {
        com.eumeter.desktop.store.RemovedPanels.live(store).map {
            com.eumeter.ui.cabinet.RemovedPanelItem(it.optString("uid"), com.eumeter.app.domain.sync.LayoutDiff.shownName(it), com.eumeter.app.domain.sync.LayoutDiff.shownKind(it), it.optInt("count"), it.optLong("removedAt"))
        }
    }
    var removedOpen by remember { mutableStateOf(false) }
    /** ARCHIVE from a chooser, after its ask: the device mark lifts, every
     *  panel of it goes, the row is archived (Jim, 2026-11-07). */
    fun archiveMetric(uid: String) {
        com.eumeter.desktop.store.Prefs.clearUnpanelled(listOf(uid))
        contentStore.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == uid }?.let { m ->
            com.eumeter.desktop.store.Ops.removePanelsOf(contentStore, uid)
            com.eumeter.desktop.store.Ops.setMetricArchived(contentStore, m, true)
        }
    }

    /** DELETE from the "No panel here" list (Jim, 2026-11-08), after its
     *  ask — the phone's HomeViewModel.deleteFromNoPanel. */
    fun deleteFromNoPanel(item: NoPanelItem) {
        item.metricUid?.let { uid ->
            com.eumeter.desktop.store.Prefs.clearUnpanelled(listOf(uid))
            contentStore.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == uid }
                ?.let { m -> com.eumeter.desktop.store.Ops.deleteMetricPermanently(contentStore, m) }
            return
        }
        item.drawerUid?.let { com.eumeter.desktop.store.CabinetOps.deleteDrawer(contentStore, it) }
    }

    fun putHere(item: NoPanelItem) {
        item.metricUid?.let { uid ->
            com.eumeter.desktop.store.Prefs.clearUnpanelled(listOf(uid))
            com.eumeter.desktop.store.PanelOps.addPanelForMetric(contentStore, uid, item.metricId, page = page, drawerUid = drawerUid)
            return
        }
        item.drawerUid?.let { uid ->
            com.eumeter.desktop.store.PanelOps.addDoorPanel(contentStore, com.eumeter.desktop.store.CabinetOps.doorConfig(uid, item.name), drawerUid)
            return
        }
        item.roomUid?.let { uid -> com.eumeter.desktop.store.PanelOps.addDoorForRoom(contentStore, uid, item.name, drawerUid) }
    }
    // Inside a cabinet the picker has two meanings (§17.5): PUT something
    // in this cabinet (the housing row moves) or JUST A WINDOW here.
    var addHouseHere by remember { mutableStateOf(false) }
    var addSuperRoom by remember { mutableStateOf(false) }
    var newDrawer by remember { mutableStateOf(false) }
    /** "New drawer": the name prompt for an empty compound panel (DrawerPanel). */
    var newCompound by remember { mutableStateOf(false) }
    var newWidget by remember { mutableStateOf(false) }
    // "+ › More › A routine": which routine becomes a tile (ui-core RoutinePickDialog).
    var routinePickOpen by remember { mutableStateOf(false) }
    var filePickOpen by remember { mutableStateOf(false) }
    // ANOTHER FAMILY APP ASKS TO PUT ONE OF ITS THINGS HERE (its `pin` over
    // eumeter's family socket, FamilyDoor): asked once, then a LINK tile on
    // the surface being looked at. And eumeter's own links (eu://eumeter/…)
    // open here: a note in its editor, anything else in its history.
    var pinAsk by remember { mutableStateOf<com.eumeter.common.EuLink?>(null) }
    val euPage = LocalEuPage.current
    androidx.compose.runtime.DisposableEffect(contentStore) {
        val pin: (com.eumeter.common.EuLink) -> Boolean = { pinAsk = it; true }
        val open: (com.eumeter.common.EuLink) -> Boolean = { link ->
            val row = contentStore.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == link.id }
            val noteLike = row?.optString("inputType") in setOf("NOTE", "TODO")
            when {
                // a new metric, made the normal way (eutime's "New metric in eumeter…"): the add chooser, nothing made by the link
                link.kind == "metric" && link.params["do"] == "new" -> { addChooser = true; true }
                // "What is recorded" (eu://eumeter/page/tracked — eusync's line to it): a page, nothing changed by opening it
                link.kind == com.eumeter.ui.tracked.Tracked.LINK_KIND && link.id == com.eumeter.ui.tracked.Tracked.LINK_ID -> {
                    DesktopTrackedOpen.open = true; onOpenSettings(); true
                }
                row == null -> false
                // as the phone (MainActivity): do=edit is eumeter's own editor for it (eutime's "Edit in
                // eumeter"), do=reminders a reminder's manager ("Manage in eumeter"); otherwise as before
                link.params["do"] == "edit" && !noteLike -> { openEditor(link.id); true }
                link.params["do"] == "reminders" && row.optString("inputType").equals("REMINDER", true) -> { reminderManagerUid = link.id; true }
                // eufiles' "Versions" (docs/EUFILES_RECORD_OPS.md §7.5): its history, every version — never the editor
                link.params["do"] == "versions" -> { onViewMetric(link.id); true }
                link.kind == "note" || noteLike -> { onOpenNote(link.id); true }
                else -> { onViewMetric(link.id); true }
            }
        }
        euPage?.openLink = open
        // a tab lent to another app answers only its own link tiles: the family's asks are the strip's window's
        if (euPage?.lent != null) return@DisposableEffect onDispose { if (euPage.openLink === open) euPage.openLink = null }
        com.eumeter.desktop.FamilyDoor.onPin = pin
        com.eumeter.desktop.FamilyDoor.onOpen = open
        onDispose {
            if (euPage?.openLink === open) euPage.openLink = null
            if (com.eumeter.desktop.FamilyDoor.onPin === pin) com.eumeter.desktop.FamilyDoor.onPin = null
            if (com.eumeter.desktop.FamilyDoor.onOpen === open) com.eumeter.desktop.FamilyDoor.onOpen = null
        }
    }
    // A link from outside eumeter: the window opened a new tab for it (FamilyDoor.newTab) and it is taken here,
    // by the home grid that tab shows, and opened as this grid's own links open.
    val handedLink = com.eumeter.desktop.FamilyDoor.handed.value
    androidx.compose.runtime.LaunchedEffect(handedLink, contentStore) {
        val link = handedLink ?: return@LaunchedEffect
        if (euPage?.lent != null) return@LaunchedEffect
        com.eumeter.desktop.FamilyDoor.handed.value = null
        com.eumeter.desktop.FamilyDoor.onOpen?.invoke(link)
    }
    // "Import a folder of notes here" — the in-cabinet import; its result
    // shows as one line under the breadcrumb until clicked away.
    var importNote by remember { mutableStateOf<String?>(null) }
    val importScope = rememberCoroutineScope()
    // The classic view and its sort are device preferences (Prefs). Each
    // cabinet remembers its OWN last view (Jim, 2026-11-06); one never
    // toggled opens as the device-wide choice.
    var listView by remember(drawerUid) { mutableStateOf(com.eumeter.desktop.store.Prefs.cabinetListViewFor(drawerUid)) }
    var cabinetSort by remember { mutableStateOf(com.eumeter.desktop.store.Prefs.cabinetSort()) }
    var openedTick by remember { mutableStateOf(0) }
    val cabinetOpened = remember(openedTick, drawerUid, revision) { com.eumeter.desktop.store.Prefs.cabinetOpened() }
    fun markOpened(key: String) { com.eumeter.desktop.store.Prefs.markCabinetOpened(key); openedTick++ }
    // openedTick as well: trashing a file changes no row, so the row menu
    // nudges it to get the list re-read.
    val drawerFiles = remember(revision, drawerUid, openedTick) {
        drawerUid?.let { com.eumeter.desktop.store.CabinetFiles.filesIn(contentStore, it) } ?: emptyList()
    }
    // SEARCH WITHIN THIS CABINET (Jim) — the phone's, literally: the
    // breadcrumb's magnifier opens a field under it and the surface becomes
    // the results, names first, then the notes whose text matches, for
    // everything under the drawer you stand in. Nothing typed shows the
    // notes opened lately. Leaving the drawer closes it.
    var cabinetSearch by androidx.compose.runtime.saveable.rememberSaveable(drawerUid) { mutableStateOf(false) }
    var cabinetQuery by androidx.compose.runtime.saveable.rememberSaveable(drawerUid) { mutableStateOf("") }
    val searchEntries = remember(revision, drawerUid, cabinetSearch, drawerFiles) {
        when {
            !cabinetSearch -> emptyList()
            drawerUid != null -> com.eumeter.desktop.store.CabinetOps.searchEntries(contentStore, drawerUid, drawerFiles)
            else -> com.eumeter.desktop.store.CabinetOps.searchHomeEntries(contentStore) +
                // "What is recorded" (docs/TRACKED.md): found by search from home, not from inside a room
                listOfNotNull(if (inRoom) null else com.eumeter.ui.cabinet.SearchEntry(
                    key = com.eumeter.ui.tracked.Tracked.SEARCH_KEY, kind = DrawerListItem.Kind.PANEL,
                    name = com.eumeter.ui.tracked.Tracked.TITLE, text = com.eumeter.ui.tracked.Tracked.SEARCH_WORDS, place = "Settings",
                ))
        }
    }
    // HOME AS A LIST (§17.6): a device preference behind the gear.
    var homeListView by remember { mutableStateOf(com.eumeter.desktop.store.Prefs.homeListView()) }
    // FILES BY NAME (eufiles' folder lists): every device's from home; inside a cabinet, only the folder it shows
    val searchCatalog by androidx.compose.runtime.produceState(com.eumeter.ui.files.core.Catalog(emptyList()), cabinetSearch) {
        if (cabinetSearch) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { desktopFileCatalog() }
    }
    val fileHits = remember(cabinetQuery, searchCatalog, drawerUid) {
        val q = cabinetQuery.trim()
        if (q.isEmpty()) emptyList() else if (drawerUid == null) searchCatalog.fileSearchItems(q)
        else com.eumeter.desktop.store.CabinetOps.chain(drawerUid, drawerRows).lastOrNull()
            ?.let { com.eumeter.ui.files.core.FolderLink.parse(if (it.isNull("folderLink")) null else it.optString("folderLink")) }
            ?.let { searchCatalog.fileSearchItems(q, it) } ?: emptyList()
    }
    // What this computer opens often and lately comes first (SearchRank).
    val searchUses = remember(openedTick, cabinetSearch) { com.eumeter.desktop.store.Prefs.cabinetUses() }
    val searchResult = remember(cabinetQuery, searchEntries, searchUses) {
        com.eumeter.ui.cabinet.CabinetSearch.run(cabinetQuery, searchEntries, uses = searchUses)
    }
    val recentNotes = remember(revision, openedTick) { com.eumeter.desktop.store.CabinetOps.recentNotes(contentStore) }
    // THE ROW MENU — right-click a row in the list or a search hit: Open,
    // Rename, Move to…, Delete. The door's gear already had rename and
    // delete; this is the same set reached the way a file manager reaches
    // it, and the one place a file can be removed (to the cabinet's
    // .trash, §8). Middle-click opens aside.
    var renameItem by remember { mutableStateOf<DrawerListItem?>(null) }
    var moveItem by remember { mutableStateOf<DrawerListItem?>(null) }
    var moveDests by remember { mutableStateOf<List<com.eumeter.ui.cabinet.WindowDestination>>(emptyList()) }
    var deleteItem by remember { mutableStateOf<DrawerListItem?>(null) }
    var recentOpen by remember { mutableStateOf(false) }
    // A note row's key is "note:<id>" from the list and "note:<uid>" from
    // search and recents; a file's is "file:<name>" or "file:<path>".
    fun noteUidOf(item: DrawerListItem): String? {
        val raw = item.key.removePrefix("note:")
        return raw.toLongOrNull()?.let { metricUidById[it] } ?: raw.takeIf { it.isNotBlank() }
    }
    /** The metric behind a row — a note, a housed metric hit, or a single-metric panel. */
    fun rowMetricUid(item: DrawerListItem): String? = when {
        item.key.startsWith("note:") -> noteUidOf(item)
        item.key.startsWith("metric:") -> item.key.removePrefix("metric:").takeIf { it.isNotBlank() }
        item.key.startsWith("panel:") -> item.key.removePrefix("panel:").toLongOrNull()?.let { pid ->
            allPanels.firstOrNull { it.panel.id == pid }?.takeIf { it.childPanels.isEmpty() }
                ?.liveMetrics()?.singleOrNull()?.let { metricUidById[it.id] }
        }
        else -> null
    }
    fun fileOf(item: DrawerListItem): com.eumeter.desktop.store.CabinetFiles.Entry? {
        val raw = item.key.removePrefix("file:")
        return drawerFiles.firstOrNull { it.name == raw || it.file.absolutePath == raw }
    }
    fun openListItem(item: DrawerListItem) {
        when (item.kind) {
            DrawerListItem.Kind.CABINET,
            DrawerListItem.Kind.DRAWER -> onEnterDrawer(item.key.removePrefix("drawer:"))
            DrawerListItem.Kind.NOTE -> noteUidOf(item)?.let(onOpenNote)
            DrawerListItem.Kind.PANEL -> when {
                // the "What is recorded" page, found by search (docs/TRACKED.md)
                item.key == com.eumeter.ui.tracked.Tracked.SEARCH_KEY -> { DesktopTrackedOpen.open = true; onOpenSettings() }
                item.key.startsWith("room:") -> item.key.removePrefix("room:").toLongOrNull()?.let { rid ->
                    roomUidById[rid]?.let { onEnterRoom(it, doorInfo[rid]?.name ?: "room") }
                }
                // A housed metric (search) or a metric panel (list): its data view.
                else -> rowMetricUid(item)?.let { uid -> markOpened("metric:$uid"); onViewMetric(uid) }
            }
            DrawerListItem.Kind.FILE -> com.eumeter.ui.filesmanager.EFileKey.parse(item.key)?.let { (dev, uid, path) ->
                openInEufilesDesktop(dev, uid, path)
            } ?: fileOf(item)?.let {
                markOpened("file:${it.file.absolutePath}")
                com.eumeter.desktop.store.CabinetFiles.openExternally(it.file)
            }
        }
    }
    fun altOpenItem(item: DrawerListItem) {
        when (item.kind) {
            DrawerListItem.Kind.CABINET,
            DrawerListItem.Kind.DRAWER -> onEnterDrawerAside(item.key.removePrefix("drawer:"), item.name)
            DrawerListItem.Kind.NOTE -> noteUidOf(item)?.let { onOpenNoteAside(it, item.name) }
            else -> openListItem(item)
        }
    }
    fun cabinetActions(item: DrawerListItem): List<RowAction> = buildList {
        add(RowAction("Open") { openListItem(item) })
        when (item.kind) {
            DrawerListItem.Kind.CABINET, DrawerListItem.Kind.DRAWER -> {
                val uid = item.key.removePrefix("drawer:")
                add(RowAction("Open in new tab") { altOpenItem(item) })
                add(RowAction("Rename\u2026") { renameItem = item })
                if (item.kind == DrawerListItem.Kind.DRAWER) {
                    add(RowAction("Move to\u2026") {
                        moveDests = com.eumeter.desktop.store.CabinetOps.drawerDestinations(contentStore, uid); moveItem = item
                    })
                }
                val row = drawerRows.firstOrNull { it.optString("uid") == uid }
                val system = row != null && com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(
                    uid, row.optString("roomUid").takeIf { it.isNotBlank() },
                )
                if (!system) {
                    add(RowAction("Delete", destructive = true) {
                        // Empty: gone at once. Anything inside: asked first.
                        if (com.eumeter.desktop.store.CabinetOps.drawerContents(contentStore, uid) == 0) {
                            com.eumeter.desktop.store.CabinetOps.deleteDrawer(contentStore, uid)
                        } else deleteItem = item
                    })
                }
            }
            DrawerListItem.Kind.NOTE -> {
                val uid = noteUidOf(item) ?: return@buildList
                add(RowAction("Open in new tab") { altOpenItem(item) })
                add(RowAction("Rename\u2026") { renameItem = item })
                add(RowAction("Move to\u2026") {
                    moveDests = com.eumeter.desktop.store.CabinetOps.fileDestinations(
                        contentStore,
                        contentStore.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == uid }
                            ?.let { com.eumeter.desktop.store.CabinetOps.drawerUidOf(it) },
                    )
                    moveItem = item
                })
                // Delete = archive, asked first (the phone's rule).
                add(RowAction("Delete", destructive = true) { deleteItem = item })
            }
            DrawerListItem.Kind.FILE -> add(RowAction("Delete", destructive = true) { deleteItem = item })
            // A metric row (§17): housed things move like notes do.
            DrawerListItem.Kind.PANEL -> rowMetricUid(item)?.let { uid ->
                add(RowAction("Rename\u2026") { renameItem = item })
                add(RowAction("Move to\u2026") {
                    moveDests = com.eumeter.desktop.store.CabinetOps.fileDestinations(
                        contentStore,
                        contentStore.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == uid }
                            ?.let { com.eumeter.desktop.store.CabinetOps.drawerUidOf(it) },
                    )
                    moveItem = item
                })
            }
        }
    }
    var confirmAdopt by remember { mutableStateOf<JSONObject?>(null) }

    // CTRL+F: this surface's own search (a cabinet's, or everything). Not
    // while a line is being typed over the grid; an open search takes the keyboard back.
    var searchFocusAsks by remember { mutableStateOf(0) }
    val windowKeys = LocalWindowKeys.current
    FindTarget {
        if (cabinetSearch) searchFocusAsks++
        else if (!windowKeys.textInputActive) cabinetSearch = true
    }
    // The strip's + and gear act on THIS screen. Raised there, handled here.
    androidx.compose.runtime.LaunchedEffect(openSearch) {
        if (openSearch) { cabinetSearch = true; onSearchHandled() }
    }
    // The Home button: the grid, not the search you came through. Only a
    // PRESS of it counts — a tick that moved since this screen last saw it.
    // (It was `homeResetTick > 0`: once Home had been pressed at all, every
    // return to Home ran it, so the top bar's search from a standing note
    // opened the search and closed it in the same frame — "it just takes you
    // home", tester 2026-11-27.) The tick seen is saved with the tab's state,
    // so a press made while Home was not on screen still folds a search away.
    var homeResetSeen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(homeResetTick) }
    androidx.compose.runtime.LaunchedEffect(homeResetTick) {
        if (homeResetTick != homeResetSeen) { homeResetSeen = homeResetTick; cabinetSearch = false; cabinetQuery = "" }
    }
    androidx.compose.runtime.LaunchedEffect(openNewMetric) {
        if (openNewMetric) { addPickMetric = false; addSuperRoom = false; addHouseHere = false; addChooser = true; onNewMetricHandled() }
    }
    androidx.compose.runtime.LaunchedEffect(openLayoutMenu) {
        if (openLayoutMenu) { layoutMenu = true; onLayoutMenuHandled() }
    }

    /** Metric row for an id — the capture is stamped against its uid. */
    fun metricRow(metricId: Long): JSONObject? =
        contentStore.rows(com.eumeter.desktop.model.T.METRICS)
            .firstOrNull { it.renderId == metricId }

    // THE METRIC EDITOR over this surface — create (from the add chooser)
    // and edit (the gear on a tile, the reminder manager's gear). The
    // phone navigates to a screen and comes back home; this stands in.
    // NAME THE TAB for what is open over the grid. A reminder manager or an
    // editor that showed nothing in the workspace strip was the "ghost".
    val openTitle: String? = when {
        editorForm != null -> editorForm!!.name.ifBlank { if (editorUid == null) "New metric" else "Metric" }
        reminderManagerUid != null ->
            contentStore.row(com.eumeter.desktop.model.T.METRICS, reminderManagerUid!!)
                ?.optString("name")?.ifBlank { null } ?: "Reminders"
        else -> null
    }
    // NO CLEAR ON DISPOSE. The screen is torn down on every workspace
    // switch, and clearing here erased the title of the tab just LEFT, so
    // it fell back to "Home" (Jim, 2026-09-24). The scaffold ties each
    // title to the screen that set it instead.
    androidx.compose.runtime.LaunchedEffect(openTitle) { onOpenTitleChanged(openTitle) }
    // REOPENED AFTER A RESTART: the manager or editor this tab held.
    androidx.compose.runtime.LaunchedEffect(initialDeep) {
        val d = initialDeep ?: return@LaunchedEffect
        val uid = d.substringAfter(':')
        // WAIT FOR THE RECORD TO HOLD IT. The manager below drops a uid it
        // cannot find, so restoring before the store (a room's especially)
        // had loaded opened nothing and saved "nothing open" straight back.
        val src = roomStore ?: store
        kotlinx.coroutines.withTimeoutOrNull(10_000L) {
            androidx.compose.runtime.snapshotFlow { src.revision.value }
                .first { src.row(com.eumeter.desktop.model.T.METRICS, uid) != null }
        }
        when {
            d.startsWith("reminders:") -> reminderManagerUid = uid
            d.startsWith("editor:") -> openEditor(uid)
        }
        onConsumedDeep()
    }
    val deep: String? = when {
        editorForm != null && editorUid != null -> "editor:$editorUid"
        reminderManagerUid != null -> "reminders:$reminderManagerUid"
        else -> null
    }
    androidx.compose.runtime.LaunchedEffect(deep, initialDeep) { if (initialDeep == null) onDeepChanged(deep) }
    editorForm?.let { form ->
        val existing = editorUid?.let { contentStore.row(com.eumeter.desktop.model.T.METRICS, it) }
        val hasEntries = remember(editorUid, revision) {
            editorUid != null && contentStore.rows(com.eumeter.desktop.model.T.ENTRIES)
                .any { it.isLive && it.optString("metricUid") == editorUid }
        }
        MetricEditorScreen(
            store = contentStore,
            form = form,
            onFormChange = { editorForm = it },
            isNew = existing == null,
            lockedType = editorLocked,
            intoCompound = editorTargetPanel != null,
            hasEntries = hasEntries,
            onViewData = editorUid?.let { uid -> { onViewMetric(uid) } },
            metricUid = editorUid,
            onCreateSurvey = onCreateSurvey,
            onCancel = { editorForm = null; editorUid = null; editorLocked = null; editorTargetPanel = null },
            onSave = {
                val saved = com.eumeter.desktop.store.Ops.saveMetricForm(contentStore, form, existing)
                val target = editorTargetPanel
                if (existing == null && target != null) {
                    // The phone's targetPanelId: the new metric joins the compound.
                    val current = allPanels.firstOrNull { it.panel.id == target }?.liveMetrics()
                        ?.mapNotNull { metricUidById[it.id] }.orEmpty()
                    com.eumeter.desktop.store.PanelOps.setMetrics(
                        contentStore, target, current + saved.optString("uid"),
                        (current + saved.optString("uid")).associateWith { u ->
                            if (u == saved.optString("uid")) saved.optLong("id")
                            else metricUidById.entries.firstOrNull { it.value == u }?.key ?: 0L
                        },
                    )
                } else if (existing == null) {
                    // HOUSING (§17): anything made inside a cabinet is housed
                    // there, any type, and this panel is its filing panel. A
                    // NOTE made on a floor is Unsorted until it is put in a
                    // cabinet (§17.9) — "New notes go to" decides, Home being
                    // an explicit choice; a room's floor means the room's
                    // Unsorted. Its floor panel is then a window and the
                    // repair supplies the filing panel.
                    val noteLike = form.inputType == com.eumeter.ui.model.PanelInputType.NOTE ||
                        form.inputType == com.eumeter.ui.model.PanelInputType.TODO
                    val house: String? = when {
                        drawerUid != null -> drawerUid
                        noteLike -> {
                            val key = if (inRoom) com.eumeter.ui.cabinet.FilingKeys.UNSORTED
                                      else com.eumeter.desktop.store.Prefs.newNotesGoTo()
                            com.eumeter.desktop.store.CabinetOps.resolveDestination(contentStore, key)
                        }
                        else -> null
                    }
                    if (house != null) {
                        contentStore.editRow(com.eumeter.desktop.model.T.METRICS, saved.optString("uid")) {
                            val cfg = runCatching { org.json.JSONObject(optString("config", "{}")) }
                                .getOrDefault(org.json.JSONObject())
                            put("config", cfg.put("drawerUid", house).toString())
                        }
                    }
                    com.eumeter.desktop.store.PanelOps.addPanelForMetric(
                        contentStore, saved.optString("uid"), saved.lngOrNull("id"),
                        page = page, drawerUid = drawerUid,
                    )
                }
                editorForm = null; editorUid = null; editorLocked = null; editorTargetPanel = null
            },
        )
        return
    }
    // THE REMINDER MANAGER — a tap on a reminder panel opens the whole set.
    reminderManagerUid?.let { uid ->
        val metric = contentStore.row(com.eumeter.desktop.model.T.METRICS, uid)
        if (metric == null) {
            reminderManagerUid = null
        } else {
            ReminderManagerPane(
                store = contentStore,
                metric = metric,
                onBack = { reminderManagerUid = null },
                // The editor opens OVER the manager and Save/Cancel land
                // back in it — not on Home (Jim).
                onOpenSettings = { openEditor(uid) },
            )
            return
        }
    }

    // The Box is the overlay plane: everything TabOverlay draws (compound
    // quick access, value/text entry) stacks over the grid INSIDE this
    // tab's area, leaving the workspace strip above it live.
    // MIDDLE-CLICK ON A NOTE OR DOOR = open aside, in a new workspace tab.
    // Injected here rather than threaded through PanelCard's variants: the
    // panels are shared with the phone, which has no middle button.
    // WIDGETS: phone-only ones ghosted here until linked (DesktopWidgets.kt).
    val widgetHost = remember(contentStore) { DesktopWidgetHost(contentStore, openHere = { euPage?.openLink ?: com.eumeter.desktop.FamilyDoor.onOpen }) }
    // The shade switches' lit state follows the computer: every few seconds,
    // and at once when eumeter's window comes back to the front.
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(widgetHost, windowFocused) {
        while (true) { widgetHost.refreshSwitches(); widgetHost.refreshFamily(); kotlinx.coroutines.delay(if (windowFocused) 5_000L else 20_000L) }
    }
    DesktopWidgetDialogs(widgetHost)
    val widgetRev by store.revision.collectAsState()
    val widgetDefaults = remember(widgetRev) { com.eumeter.desktop.store.RecordSettings.widgetDefaults(store) }
    androidx.compose.runtime.CompositionLocalProvider(
        com.eumeter.ui.widget.LocalWidgetHost provides widgetHost,
        com.eumeter.ui.widget.LocalWidgetDefaults provides widgetDefaults,
        // Hidden only outside edit mode: arranging is never done blind.
        com.eumeter.ui.widget.LocalHideUnlinked provides (!UnlinkedApps.show && !editMode),
        com.eumeter.ui.cabinet.LocalAltOpen provides { target ->
            when (target) {
                is com.eumeter.ui.cabinet.AltOpenTarget.Note ->
                    metricUidById[target.metricId]?.let { uid ->
                        onOpenNoteAside(
                            uid,
                            contentStore.rows(com.eumeter.desktop.model.T.METRICS)
                                .firstOrNull { it.optString("uid") == uid }
                                ?.let { com.eumeter.desktop.store.CabinetOps.noteName(it) } ?: "note",
                        )
                    }
                is com.eumeter.ui.cabinet.AltOpenTarget.Drawer ->
                    onEnterDrawerAside(target.drawerUid, drawerInfo[target.drawerUid]?.name ?: "cabinet")
            }
        },
    ) {
    Box(Modifier.fillMaxSize()) {
    // THE PLACE'S PICTURE (Jim, 2026-11-06), the phone's HomeBackdrop: the
    // store's own file — the record's, or this room's — under the grid, and
    // under a cabinet's grid. Never under search results or a list view,
    // whose words sit on the theme's colours (the phone's rule).
    val backgroundFile by contentStore.backgroundFile.collectAsState()
    val backdropShown = backgroundFile != null && !cabinetSearch && !listView
    if (onBackdrop == null) backgroundFile?.let { HomeBackdrop(it, shown = backdropShown) }
    else {
        val shellFile = if (backdropShown) backgroundFile else null
        LaunchedEffect(shellFile) { onBackdrop(shellFile) }
        DisposableEffect(Unit) { onDispose { onBackdrop(null) } }
    }
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
        // SESSIONS STILL RUNNING while you are on the main home: one line each, as on the phone (T86)
        if (!inRoom && drawerUid == null) runningSessions.forEach { (uid, sess) ->
            if (!sess.optBoolean(com.eumeter.desktop.store.SessionsHere.MINE)) return@forEach
            val room = store.row(com.eumeter.desktop.model.T.ROOMS, uid)?.takeIf { it.isLive && !it.optBoolean("isArchived") } ?: return@forEach
            val accent = runCatching { com.eumeter.ui.util.parseColorOrNull(JSONObject(room.optString("config")).optString("bannerColorHex")) }.getOrNull()
            com.eumeter.ui.room.RunningSessionStrip(
                room.optString("name").ifBlank { "room" }, sess.has("pauseStartedAt") && !sess.isNull("pauseStartedAt"),
                sess.optString(com.eumeter.desktop.store.SessionsHere.WHERE).ifBlank { null }, accent ?: MaterialTheme.colorScheme.primary, "click",
            ) { onEnterRoom(uid, room.optString("name").ifBlank { "room" }) }
        }
        // Inside a drawer: where you are, and the way out.
        if (drawerUid != null) {
            val chain = com.eumeter.desktop.store.CabinetOps.chain(drawerUid, drawerRows)
            val cabLink = com.eumeter.ui.files.core.FolderLink.parse(chain.lastOrNull()?.let { if (it.isNull("folderLink")) null else it.optString("folderLink") })
            var folderPickerOpen by remember(drawerUid) { mutableStateOf(false) }
            var folderPanelOpen by remember(drawerUid) { mutableStateOf(false) }
            // every device's folder lists (eufiles writes them into the eumeter folder)
            val fileCatalog by androidx.compose.runtime.produceState(com.eumeter.ui.files.core.Catalog(emptyList()), drawerUid, folderPickerOpen) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { desktopFileCatalog() }
            }
            androidx.compose.material3.Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    androidx.compose.material3.IconButton(onClick = onLeaveDrawer) {
                        androidx.compose.material3.Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                    // HOME, beside back. The window's own home control is
                    // part of the header that a drawer surface replaces, so
                    // deep in a cabinet the only way out was back, back,
                    // back (Jim). Same pair the phone's breadcrumb carries.
                    androidx.compose.material3.IconButton(
                        onClick = onGoHome,
                        modifier = Modifier.handCursor(),
                    ) {
                        androidx.compose.material3.Icon(
                            Icons.Outlined.Home,
                            contentDescription = "Home",
                        )
                    }
                    Text(
                        text = chain.joinToString("  ›  ") { it.optString("name") }.ifBlank { "cabinet" },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    // Search within this cabinet and everything under it.
                    androidx.compose.material3.IconButton(
                        onClick = { cabinetSearch = true },
                        modifier = Modifier.handCursor(),
                    ) {
                        androidx.compose.material3.Icon(Icons.Outlined.Search, contentDescription = "Search this cabinet")
                    }
                    // An ICON for the view it switches to, not the word
                    // (Jim): the grid glyph while you look at the list,
                    // the list glyph while you look at the grid.
                    com.eumeter.ui.note.LabelTooltip(com.eumeter.look.euViewToggleLabel(listView)) {
                        com.eumeter.look.EuViewToggle(
                            listView,
                            onChange = { listView = it; com.eumeter.desktop.store.Prefs.setCabinetListViewFor(drawerUid, it) },
                            modifier = Modifier.handCursor(),
                        )
                    }
                    // A FOLDER SHOWN IN THIS CABINET (folderLink): choose or change it.
                    com.eumeter.ui.note.LabelTooltip(if (cabLink != null) "Change the folder shown here" else "Show a folder's files here") {
                        androidx.compose.material3.IconButton(onClick = { folderPickerOpen = true }, modifier = Modifier.handCursor()) {
                            androidx.compose.material3.Icon(Icons.Outlined.Folder, contentDescription = "Show a folder's files here")
                        }
                    }
                }
            }
            cabLink?.let { l ->
                com.eumeter.ui.filesmanager.LinkedFolderStrip(fileCatalog, l, onClick = { folderPanelOpen = true }, modifier = Modifier.padding(bottom = 6.dp))
                if (folderPanelOpen) com.eumeter.ui.filesmanager.LinkedFolderPanel(fileCatalog, l,
                    onOpenFile = { inv, e -> openInEufilesDesktop(inv.source.deviceId, inv.source.uid, e.path) }, onDismiss = { folderPanelOpen = false })
            }
            if (folderPickerOpen) com.eumeter.ui.filesmanager.FolderLinkPicker(fileCatalog, cabLink,
                onPick = { l -> folderPickerOpen = false; com.eumeter.desktop.store.CabinetOps.setFolderLink(contentStore, drawerUid, l?.toJson()) },
                onDismiss = { folderPickerOpen = false })
            if (cabinetSearch) {
                com.eumeter.ui.cabinet.CabinetSearchField(
                    query = cabinetQuery,
                    onQueryChange = { cabinetQuery = it },
                    onClose = { cabinetSearch = false; cabinetQuery = "" },
                    placeholder = "Search " + (chain.lastOrNull()?.optString("name")?.ifBlank { null } ?: "this cabinet"),
                    focusAsks = searchFocusAsks,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            } else if (drawerFiles.isNotEmpty() && !listView) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        .hScrollModifier(rememberScrollState()),
                ) {
                    drawerFiles.forEach { f ->
                        androidx.compose.material3.AssistChip(
                            onClick = { com.eumeter.desktop.store.CabinetFiles.openExternally(f.file) },
                            label = { Text(f.name, maxLines = 1) },
                            // a cabinet's file goes out of the window as a copy: into a folder, a mail, another program
                            modifier = Modifier.dragOut("eumeter") { _, _ -> f.file.takeIf { it.isFile }?.let { com.eumeter.desk.DragOut.files(listOf(it), copyOnly = true) } },
                        )
                    }
                }
            }
        }
        // The row menu's dialogs.
        renameItem?.let { item ->
            var name by remember(item.key) { mutableStateOf(item.name) }
            com.eumeter.look.EuFieldBox(
                onDismissRequest = { renameItem = null },
                title = "Rename",
                content = { _ ->
                    com.eumeter.look.EuOutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = name.isNotBlank(),
                        onClick = {
                            when (item.kind) {
                                DrawerListItem.Kind.NOTE, DrawerListItem.Kind.PANEL -> rowMetricUid(item)?.let {
                                    com.eumeter.desktop.store.CabinetOps.renameNote(contentStore, it, name)
                                }
                                else -> com.eumeter.desktop.store.CabinetOps.renameDrawer(
                                    contentStore, item.key.removePrefix("drawer:"), name,
                                )
                            }
                            renameItem = null
                        },
                    ) { EuLabel("Save") }
                },
                dismissButton = { TextButton(onClick = { renameItem = null }) { EuLabel("Cancel") } },
            )
        }
        moveItem?.let { item ->
            val isNote = item.kind == DrawerListItem.Kind.NOTE || item.kind == DrawerListItem.Kind.PANEL
            com.eumeter.ui.cabinet.WindowDestinationDialog(
                title = "Move \u201C${item.name}\u201D to\u2026",
                destinations = moveDests,
                blurb = if (isNote) "Its tile moves with it; any windows stay where they are."
                        else "The cabinet and everything in it move; its cabinet door follows onto the new parent's surface.",
                onPick = { d ->
                    if (isNote) {
                        rowMetricUid(item)?.let { uid ->
                            com.eumeter.desktop.store.CabinetOps.fileAt(contentStore, uid, d.key)?.let { importNote = "Now in $it" }
                        }
                    } else {
                        com.eumeter.ui.cabinet.FilingKeys.drawerUidOf(d.key)?.let {
                            com.eumeter.desktop.store.CabinetOps.moveDrawer(contentStore, item.key.removePrefix("drawer:"), it)
                        }
                    }
                    moveItem = null
                },
                onDismiss = { moveItem = null },
            )
        }
        deleteItem?.let { item ->
            val isFile = item.kind == DrawerListItem.Kind.FILE
            val isNote = item.kind == DrawerListItem.Kind.NOTE
            val inside = if (isFile || isNote) 0
            else com.eumeter.desktop.store.CabinetOps.drawerContents(contentStore, item.key.removePrefix("drawer:"))
            AlertDialog(
                onDismissRequest = { deleteItem = null },
                title = { Text("Delete \u201C${item.name}\u201D?") },
                text = {
                    Text(
                        when {
                            isFile -> "The file moves to the cabinet's .trash folder in the record."
                            isNote -> "It goes to the archive: every word and every version is kept, and Manage \u203A Archived brings it back to where it was."
                            else -> "Everything inside, $inside thing${if (inside == 1) "" else "s"} (notes, metrics, cabinets), is archived (history kept); the cabinet and its cabinet doors are removed."
                        },
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (isNote) {
                            noteUidOf(item)?.let { uid ->
                                contentStore.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == uid }?.let { m ->
                                    com.eumeter.desktop.store.Ops.removePanelsOf(contentStore, uid)
                                    com.eumeter.desktop.store.Ops.setMetricArchived(contentStore, m, true)
                                }
                            }
                        } else if (isFile) {
                            val f = fileOf(item)
                            val ok = f != null && drawerUid != null &&
                                com.eumeter.desktop.store.CabinetFiles.trash(contentStore, drawerUid, f.file)
                            importNote = if (ok) "${item.name} moved to .trash" else "Could not delete ${item.name}"
                            openedTick++  // the file list is keyed on revision; a trashed file changes none, so nudge it
                        } else {
                            com.eumeter.desktop.store.CabinetOps.deleteDrawer(contentStore, item.key.removePrefix("drawer:"))
                        }
                        deleteItem = null
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                },
                dismissButton = { TextButton(onClick = { deleteItem = null }) { EuLabel("Cancel") } },
            )
        }
        if (recentOpen) {
            AlertDialog(
                onDismissRequest = { recentOpen = false },
                title = { Text("Recent notes") },
                text = {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        com.eumeter.ui.cabinet.CabinetSearchResults(
                            result = com.eumeter.ui.cabinet.CabinetSearchResult.NONE,
                            recent = recentNotes,
                            onOpen = { item -> recentOpen = false; noteUidOf(item)?.let(onOpenNote) },
                            onAltOpen = { item -> noteUidOf(item)?.let { onOpenNoteAside(it, item.name) } },
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { recentOpen = false }) { EuLabel("Close") } },
            )
        }
        // JUST THE PAGE DOTS. The +, sync and gear used to sit at the end of
        // this line, which meant the sync circle appeared TWICE on screen —
        // once here and once in the greeting strip above — and gave the home
        // area two rows of chrome where the phone has one. They now live in
        // the greeting strip beside the sync that was already there.
        //
        // With nothing but dots left, this row only needs their height, and
        // on a single-page grid it collapses away entirely rather than
        // holding a band of empty space above every panel.
        importNote?.let { note ->
            Text(
                note,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp).clickable { importNote = null },
            )
        }
        // Page dots belong to the SPATIAL view only — a list has no pages,
        // and the strip above it read as a reorder handle.
        if (canFlip && !(listView && drawerUid != null)) {
            // MOUSE NAVIGATION on the dots (Jim): the wheel flips pages
            // while the cursor is over this row, and hovering reveals
            // \u2039 \u203a at its ends for clicking.
            var dotsHovered by remember { mutableStateOf(false) }
            Box(
                Modifier.fillMaxWidth().height(22.dp)
                    // SIDESCROLL WORKS HERE TOO. pageSwipe wraps the grid
                    // below, so a two-finger push over this band — the one
                    // strip of the screen that is ABOUT paging — was the one
                    // place the gesture did nothing (Jim). It costs one
                    // modifier to make the dots answer the same gesture as
                    // the grid, and there was never a reason for them not to.
                    .pageSwipe(enabled = true, onFlip = ::flipPage)
                    .onPointerEvent(PointerEventType.Enter) { dotsHovered = true }
                    .onPointerEvent(PointerEventType.Exit) { dotsHovered = false }
                    .onPointerEvent(PointerEventType.Scroll) { ev ->
                        // (a sideways one has turned its page already: pageSwipe, above)
                        val d = ev.changes.firstOrNull()?.takeIf { !it.isConsumed }?.scrollDelta ?: return@onPointerEvent
                        val delta = if (kotlin.math.abs(d.y) >= kotlin.math.abs(d.x)) d.y else d.x
                        if (delta != 0f) {
                            ev.changes.forEach { it.consume() }
                            flipPage(if (delta > 0f) 1 else -1)
                        }
                    },
            ) {
                PageIndicatorDots(
                    pages = pages,
                    currentPage = page,
                    onSelect = { preferredPage = it },
                    modifier = Modifier.align(Alignment.Center),
                )
                if (dotsHovered) {
                    androidx.compose.material3.Icon(
                        androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = "Previous page",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterStart)
                            .padding(start = 12.dp)
                            .handCursor()
                            .clickable { flipPage(-1) }
                            .size(20.dp),
                    )
                    androidx.compose.material3.Icon(
                        androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = "Next page",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterEnd)
                            .padding(end = 12.dp)
                            .handCursor()
                            .clickable { flipPage(1) }
                            .size(20.dp),
                    )
                }
            }
        } else {
            Spacer(Modifier.height(4.dp))
        }
        // WHAT JUST HAPPENED lives behind the header's history icon now
        // (Jim: the standing list unrolled over the panels the moment
        // anything was recorded — too in-your-face). Same lines, same
        // Edit/Undo/clear, opened on click instead of shown face-forward.
        // The gear's menu, anchored where the strip's gear is — top right.
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.align(Alignment.TopEnd)) {
                com.eumeter.look.EuMenu(expanded = layoutMenu, onDismissRequest = { layoutMenu = false }) {
                    // THE FAMILY'S GEAR (docs/FAMILY_UI.md §6): quick settings
                    // first, the ways in that already lived here after them,
                    // "Open settings" last under its divider.
                    val eusyncHere = remember(layoutMenu) { com.eumeter.desktop.store.EusyncCall.installed() }
                    com.eumeter.look.EuGearMenuItems(
                        close = { layoutMenu = false },
                        onOpenSettings = onOpenSettings,
                        style = MaterialTheme.typography.labelLarge,
                    ) {
                    // What the sync arrow beside the gear asks for (Settings › Sync).
                    // eusync is named only where it is installed (never a prompt).
                    // HOW HOME IS SHOWN, the family's view item (FAMILY_UI.md §12,
                    // Jim 2026-11-20 "same icons everywhere"): the list and
                    // grid glyphs, the chosen one lit — the phone's gear too.
                    if (!inRoom) View(listView = homeListView, label = "Home") {
                        homeListView = it
                        com.eumeter.desktop.store.Prefs.setHomeListView(it)
                    }
                    if (!inRoom && eusyncHere) {
                        var syncMode by remember { mutableStateOf(Prefs.syncMode()) }
                        Choice("Sync button", listOf("Quick sync", "Full check"), if (syncMode == "full") 1 else 0) {
                            syncMode = if (it == 1) "full" else "quick"
                            Prefs.setSyncMode(syncMode)
                        }
                    }
                    // THE CLOCK, BACK BY HAND (docs/ROUTINES.md §11.4): only while a
                    // routine or a room's rule hides it — the phone's entry.
                    if (com.eumeter.ui.time.ClockHide.hidden) Action("Show the clock") { com.eumeter.ui.time.ClockHide.showAgain() }
                    // ARRANGE, findable. Hold or right-click a panel gets
                    // there, and so does a right-click on dead space — but
                    // a gesture nobody told you about is not a door. The
                    // gear is where a person looks for "how do I change
                    // this", so edit mode is named here too.
                    com.eumeter.look.EuMenuItem(
                        text = { EuLabel("Arrange tiles") },
                        onClick = {
                            layoutMenu = false
                            slider = null
                            manualEntry = null
                            editMode = true
                        },
                    )
                    androidx.compose.material3.HorizontalDivider()
                    // ROUTINES (Jim, 2026-11-22: "manage routines should be with
                    // manage surveys manages tags etc in eumeter gear drop-down.
                    // Very key"). Metrics, surveys and tags are tabs on a
                    // computer; routines have none, so this is their door from
                    // home: the list Settings › Routines opens. The main record's.
                    if (!inRoom) com.eumeter.look.EuMenuItem(
                        text = { EuLabel("Manage routines") },
                        onClick = { layoutMenu = false; DesktopRoutineOpen.list = true; onOpenSettings() },
                    )
                    // RECENT NOTES, buried on purpose (Jim: not in your
                    // face, but somewhere to look for the note you just had
                    // open). Same entry as the phone's gear menu.
                    com.eumeter.look.EuMenuItem(
                        text = { EuLabel("Recent notes") },
                        onClick = { layoutMenu = false; recentOpen = true },
                    )
                    // WHAT IS HERE WITH NO PANEL (Jim, 2026-11-07), the
                    // phone's entry: only while there is something to list.
                    if (noPanelHere.isNotEmpty()) com.eumeter.look.EuMenuItem(
                        text = { EuLabel("No tile here") },
                        onClick = { layoutMenu = false; noPanelOpen = true },
                    )
                    // WHAT LEFT A GRID WITH CONTENT — on any device — comes
                    // back from here, whole (Jim, 2026-11-09). Only while there is something.
                    if (!inRoom && removedPanels.isNotEmpty()) com.eumeter.look.EuMenuItem(
                        text = { EuLabel("Removed tiles") },
                        onClick = { layoutMenu = false; removedOpen = true },
                    )
                    Divider()
                    // Other devices' arrangements: one line, as on the phone; the devices under it when it is opened.
                    var layoutsOpen by remember { mutableStateOf(false) }
                    com.eumeter.look.EuMenuItem(
                        text = { EuLabel(if (inRoom) "Use someone's arrangement…" else "Import a layout…") },
                        onClick = { layoutsOpen = !layoutsOpen },
                    )
                    if (layoutsOpen) {
                    others.forEach { other ->
                        com.eumeter.look.EuMenuItem(
                            text = {
                                // In a room these are PEOPLE's arrangements
                                // of a shared space, not a device's copy of
                                // your own grid — the confirm dialog already
                                // makes that distinction, so the menu that
                                // opens it should not contradict it.
                                Text(
                                    (if (inRoom) "Use " else "Import layout from ") +
                                        store.displayNameFor(other.optString("writerId")) +
                                        (if (inRoom) "'s arrangement" else "") +
                                        " · ${showAt(other.optLong("updatedAt"), null)}",
                                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                )
                            },
                            onClick = { layoutMenu = false; confirmAdopt = other },
                        )
                    }
                    if (others.isEmpty()) {
                        com.eumeter.look.EuMenuItem(
                            text = {
                                Text(
                                    if (inRoom) "Nobody else has arranged this room yet"
                                    else "No other device layouts yet",
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                )
                            },
                            onClick = {},
                        )
                    }
                    // AUTO-FOLLOW toggle, one per device (main grid only).
                    // Import is a one-time copy; this is the standing order.
                    if (!inRoom && others.isNotEmpty()) {
                        androidx.compose.material3.HorizontalDivider()
                        others.forEach { other ->
                            val wid = other.optString("writerId")
                            val on = followWriter == wid
                            com.eumeter.look.EuMenuItem(
                                text = {
                                    Text(
                                        (if (on) "Following " else "Auto-follow ") +
                                            store.displayNameFor(wid) +
                                            (if (on) " · tap to stop" else "'s layout"),
                                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                onClick = {
                                    layoutMenu = false
                                    val next = if (on) null else wid
                                    Prefs.setFollowLayoutWriter(next)
                                    followWriter = next
                                },
                            )
                        }
                    }
                    }
                    // EUSYNC, ONE CLICK AWAY (Jim, 2026-09-30: "should have
                    // open eusync there right away accessible, not just
                    // through settings"). Only where eusync is installed —
                    // someone keeping everything local is never shown it.
                    if (eusyncHere) {
                        androidx.compose.material3.HorizontalDivider()
                        com.eumeter.look.EuMenuItem(
                            text = { EuLabel("Open eusync") },
                            onClick = { layoutMenu = false; com.eumeter.desktop.store.EusyncCall.open() },
                        )
                    }
                    // Settings itself, last — the gear must still be the way
                    // to Settings, or moving it here would have taken a door
                    // away rather than tidying one. EuGearMenuItems adds
                    // "Open settings" under its divider.
                    }
                }
            }
        }
        // ── Add chooser dialog — the phone's, ported ─────────────────────
        if (addChooser) {
            AlertDialog(
                onDismissRequest = { addChooser = false },
                title            = { Text(if (addPickMetric && addHouseHere) "Refile here: pick what" else if (addPickMetric) "Something you have: pick what" else "Add") },
                text             = {
                    // The picker scrolls itself; only the option list needs
                    // the outer scroll (two same-direction scrolls nest badly).
                    val chooserScroll = rememberScrollState()
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .heightIn(max = 480.dp)
                            .then(if (addPickMetric) Modifier else Modifier.verticalScroll(chooserScroll)),
                    ) {
                        if (!addPickMetric) {
                            // Each kind gets its OWN DOOR: the create form then
                            // opens already being that thing, and the "New
                            // metric" form only ever shows measurement types.
                            @Composable
                            fun addOption(label: String, hint: String, keepOpen: Boolean = false, onPick: () -> Unit) {
                                TextButton(
                                    onClick  = { if (!keepOpen) addChooser = false; onPick() },
                                    modifier = Modifier.fillMaxWidth().handCursor(),
                                ) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Text(label, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            text  = hint,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            // THE ORDER IS JIM'S (2026-09-23), the phone's
                            // chooser verbatim: the things you make, then the
                            // places, then the windows and gaps, then what
                            // only a cabinet offers.
                            addOption(
                                "New metric",
                                "Define something new to measure" +
                                    (if (inRoom) ". It belongs to this room" else ""),
                            ) { openCreate(null) }
                            addOption(
                                "New standing note",
                                "A living document you keep editing, full history kept" +
                                    (if (drawerUid != null) ", housed in this cabinet" else ". Unsorted until you put it in a cabinet"),
                            ) { openCreate(com.eumeter.ui.model.PanelInputType.NOTE) }
                            addOption(
                                "New to-do list",
                                "A standing note of tasks: tick them off, finished ones sweep out" +
                                    (if (drawerUid != null) ", housed in this cabinet" else ". Unsorted until you put it in a cabinet"),
                            ) { openCreate(com.eumeter.ui.model.PanelInputType.TODO) }
                            addOption(
                                "New reminder",
                                "A nudge as a plain notification (one-off or on a cycle), or a manager for a whole set",
                            ) { openCreate(com.eumeter.ui.model.PanelInputType.REMINDER) }
                            addOption(
                                "New alarm",
                                "Rings on your schedule and records what happened",
                            ) { openCreate(com.eumeter.ui.model.PanelInputType.ALARM) }
                            addOption(
                                "New timer",
                                "A countdown or a stopwatch: click to start, a notification when it finishes, every run recorded",
                            ) { openCreate(com.eumeter.ui.model.PanelInputType.TIMER) }
                            addOption(
                                "New drawer",
                                "An empty compound tile that slides open: drop tiles on it to fill it",
                            ) { newCompound = true }
                            addOption(
                                "New cabinet",
                                if (drawerUid != null) "A cabinet inside this one: notes, metrics and cabinets all the way down"
                                else "A cabinet for notes and metrics: a fresh one, or where an imported vault lands",
                            ) { newDrawer = true }
                            addOption(
                                "New room",
                                // Mobile's wording, verbatim — see HomeScreen.kt
                                // there: entering never starts a session, and
                                // sessions are a per-room default you can
                                // switch off.
                                "A separate homescreen you enter, with its own tiles, " +
                                    "and optional sessions you start yourself",
                            ) { creatingRoom = true }
                            // A window onto a CABINET is its door — the same
                            // act as a window onto a metric, so the picker
                            // offers cabinets too; no separate "door" entry.
                            addOption(
                                "Something you have",
                                "A cabinet door, room door or window to a metric or note you already have" +
                                    (if (noPanelHere.isNotEmpty()) ": ${noPanelHere.size} here with no tile yet come first" else "") +
                                    ". It stays housed where it is.",
                                keepOpen = true,
                            ) { addHouseHere = false; addPickMetric = true }
                            addOption(
                                "New widget",
                                "Flashlight, a program, a website, an app drawer, or a phone app, faded here until linked",
                            ) { newWidget = true }
                            // SLEEK UNTIL ASKED (the phone's): the rarer four
                            // — a file, a spacer, refiling and importing —
                            // wait behind one "More", in the decided order.
                            var addMore by remember { mutableStateOf(false) }
                            TextButton(onClick = { addMore = !addMore }, modifier = Modifier.handCursor()) {
                                Text(if (addMore) "Less" else "More", style = MaterialTheme.typography.labelLarge)
                                Icon(
                                    if (addMore) androidx.compose.material.icons.Icons.Outlined.KeyboardArrowUp
                                    else androidx.compose.material.icons.Icons.Outlined.KeyboardArrowDown,
                                    contentDescription = null, modifier = Modifier.size(18.dp),
                                )
                            }
                            if (addMore) {
                            addOption(
                                "A file",
                                "Any file on any of your devices: clicking it opens it through eufiles",
                            ) { filePickOpen = true }
                            // A ROUTINE ON HOME (Jim, 2026-11-21; the phone's): a tile that runs it now.
                            addOption(
                                "A routine",
                                "A tile that runs one of your routines when clicked, and says when it last ran",
                            ) { routinePickOpen = true }
                            // A TILE THAT ONLY SHOWS (Jim, 2026-12-04; the phone's): its look is set in its settings.
                            addOption(
                                "An information tile",
                                "Shows, never asks: its colour or bar follows your goals and other tiles",
                            ) {
                                val spec = com.eumeter.ui.widget.WidgetSpec(com.eumeter.ui.widget.WidgetKind.INFO)
                                val m = com.eumeter.desktop.store.Ops.createMetric(contentStore, "Information", "WIDGET")
                                contentStore.editRow(com.eumeter.desktop.model.T.METRICS, m.optString("uid")) { put("config", spec.toConfig()) }
                                val row = contentStore.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == m.optString("uid") }
                                com.eumeter.desktop.store.PanelOps.addPanelForMetric(
                                    contentStore, m.optString("uid"), row?.optLong("id"), colSpan = 1, rowSpan = 1, drawerUid = drawerUid,
                                )
                            }
                            addOption(
                                "New spacer",
                                "A blank tile for visual spacing: holds no data",
                            ) { openCreate(com.eumeter.ui.model.PanelInputType.SPACER) }
                            // ON EVERY SURFACE (Jim): a cabinet, a room's
                            // home, home. The housing row moves (§17.5) —
                            // plain, because the stakes are low. The store
                            // IS the record, so it is always the same one.
                            run {
                                val here = when {
                                    drawerUid != null -> "into this cabinet"
                                    inRoom -> "to this room's home"
                                    else -> "to home"
                                }
                                addOption(
                                    "Refile items here",
                                    "Move something you already have $here: it becomes where it lives. Its tile comes along; any windows stay.",
                                    keepOpen = true,
                                ) { addHouseHere = true; addPickMetric = true }
                                addOption(
                                    "Import a folder of notes here",
                                    (if (drawerUid != null) "Copy a vault or folder of markdown into this cabinet: "
                                     else "Copy a vault or folder of markdown into a new cabinet here: ") +
                                        "every note housed where its folder was. One-time; the source is never touched.",
                                ) {
                                    importScope.launch {
                                        val path = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { pickFolderNative() }
                                            ?: return@launch
                                        // SAY HOW BIG IT IS, FIRST. A vault import
                                        // writes a note metric and a panel per file
                                        // and every one of them has to reach the
                                        // other devices; a big one makes the phone
                                        // slow for a while, and being told after
                                        // the fact is no use (2026-09-10).
                                        val counted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            runCatching {
                                                java.io.File(path).walkTopDown()
                                                    .count { it.isFile && it.name.endsWith(".md", true) }
                                            }.getOrDefault(0)
                                        }
                                        importNote = "Importing $counted notes… " +
                                            (if (counted >= 100)
                                                "a large vault: this syncs to your other devices, " +
                                                    "which will be slow until it lands."
                                            else "")
                                        val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            runCatching {
                                                com.eumeter.desktop.store.CabinetFiles.importFolder(contentStore, java.io.File(path), drawerUid)
                                            }
                                        }
                                        importNote = r.fold(
                                            { "Imported ${it.notes} notes, ${it.drawers} cabinets, ${it.files} other files" +
                                                (if (it.skippedNotes > 0) " · ${it.skippedNotes} already here" else "") },
                                            { "Import failed: ${it.message}" },
                                        )
                                    }
                                }
                            }
                            }
                        } else {
                            if (inRoom) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(
                                        selected = !addSuperRoom,
                                        onClick  = { addSuperRoom = false },
                                        label    = { EuLabel("In this room") },
                                    )
                                    FilterChip(
                                        selected = addSuperRoom,
                                        onClick  = { addSuperRoom = true },
                                        label    = { EuLabel("Personal record") },
                                    )
                                }
                                Text(
                                    text  = if (addSuperRoom)
                                        "PERSONAL RECORD, not room data. The metric stays in your personal record; " +
                                            "this tile is only a window to it from inside the room. Everything " +
                                            "recorded through it goes to your general log and backup, never into " +
                                            "this room's record. Sessions ignore it: no gate, no clean-slate " +
                                            "reset, no session link. It looks visibly different so it never " +
                                            "passes for room data."
                                    else
                                        "In this room: the metric becomes part of this room: its data belongs " +
                                            "to the room's record, in the app and in the backup.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (addSuperRoom) MaterialTheme.colorScheme.error
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val source = if (inRoom && addSuperRoom) store else contentStore
                            val candidates = source.rows(com.eumeter.desktop.model.T.METRICS)
                                .filter {
                                    it.isLive && !it.optBoolean("isArchived") &&
                                        it.optString("inputType") != "SPACER" && it.optString("inputType") != "WIDGET" &&
                                        it.optString("inputType") != "ROOM"
                                }
                            val srcDrawers = com.eumeter.desktop.store.CabinetOps.drawersLive(source)
                            val byKey = candidates.associateBy { it.optString("uid") }
                            val noPanelKeys = noPanelHere.map { it.key }.toSet()
                            val pickItems = candidates.map { m ->
                                val type = runCatching {
                                    com.eumeter.ui.model.PanelInputType.valueOf(m.optString("inputType"))
                                }.getOrNull()
                                val isNote = com.eumeter.desktop.store.CabinetOps.isNote(m)
                                com.eumeter.ui.cabinet.PickItem(
                                    key = m.optString("uid"),
                                    name = com.eumeter.desktop.store.TapLog.labelOf(m),
                                    kind = if (isNote) (if (m.optString("inputType") == "TODO") "to-do" else "note")
                                           else (type?.let { typeLabel(it) } ?: m.optString("inputType")),
                                    where = if (isNote) com.eumeter.desktop.store.CabinetOps.drawerUidOf(m)
                                        ?.let { du -> com.eumeter.desktop.store.CabinetOps.chain(du, srcDrawers).joinToString(" \u203a ") { it.optString("name") } }
                                        .orEmpty() else "",
                                    isNote = isNote,
                                    noPanelHere = !addHouseHere && ("metric:" + m.optString("uid")) in noPanelKeys,
                                )
                            }
                            // Cabinets of this record, for a WINDOW (a door):
                            // never as something to refile, never from the
                            // personal record inside a room, never the one
                            // you are standing in.
                            val cabinetItems = if (addHouseHere || (inRoom && addSuperRoom)) emptyList() else drawerRows
                                .filter { it.optString("uid") != drawerUid }
                                .map { d ->
                                    com.eumeter.ui.cabinet.PickItem(
                                        key = "cabinet:" + d.optString("uid"),
                                        name = d.optString("name"),
                                        kind = "cabinet",
                                        where = com.eumeter.desktop.store.CabinetOps.chain(d.optString("uid"), drawerRows)
                                            .dropLast(1).joinToString(" \u203a ") { it.optString("name") },
                                        isCabinet = true,
                                        noPanelHere = ("cabinet:" + d.optString("uid")) in noPanelKeys,
                                    )
                                }
                            val roomItems = if (addHouseHere || (inRoom && addSuperRoom)) emptyList() else noPanelHere
                                .filter { it.isRoom }
                                .map { r -> com.eumeter.ui.cabinet.PickItem(key = r.key, name = r.name, kind = "room", isRoom = true, noPanelHere = true) }
                            com.eumeter.ui.cabinet.ExistingItemPicker(
                                choices = cabinetItems + roomItems + pickItems,
                                onPick = { item ->
                                    if (item.isCabinet) {
                                        val uid = item.key.removePrefix("cabinet:")
                                        com.eumeter.desktop.store.PanelOps.addDoorPanel(
                                            contentStore,
                                            com.eumeter.desktop.store.CabinetOps.doorConfig(uid, item.name),
                                            drawerUid,
                                        )
                                        addChooser = false
                                        return@ExistingItemPicker
                                    }
                                    if (item.isRoom) {
                                        noPanelHere.firstOrNull { it.key == item.key }?.let { putHere(it) }
                                        addChooser = false
                                        return@ExistingItemPicker
                                    }
                                    val m = byKey[item.key] ?: return@ExistingItemPicker
                                    if (addHouseHere) {
                                        // Null = this record's home (§16).
                                        com.eumeter.desktop.store.CabinetOps.moveNoteToDrawer(contentStore, m.optString("uid"), drawerUid)
                                    } else {
                                        com.eumeter.desktop.store.Prefs.clearUnpanelled(listOf(m.optString("uid")))
                                        com.eumeter.desktop.store.PanelOps.addPanelForMetric(
                                            contentStore, m.optString("uid"), m.lngOrNull("id"),
                                            page = page, drawerUid = drawerUid,
                                            displayConfig = if (inRoom && addSuperRoom) "{\"superRoom\":true}" else "{}",
                                        )
                                    }
                                    addChooser = false
                                },
                                maxHeight = 400.dp,
                                // Seen here something you meant to be rid of: archive it, after the ask.
                                onArchive = { item -> byKey[item.key]?.let { archiveMetric(it.optString("uid")) } },
                            )
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { addChooser = false }) { EuLabel("Cancel") }
                },
            )
        }
        if (creatingRoom) {
            // CONTAINMENT, as on the phone: a room made inside a room lives
            // INSIDE it — its row in the main record carries parentRoomUid,
            // its folder nests in the parent's, and its door sits on the
            // surface it was made from. Then we enter it.
            RoomSettingsDialog(
                store = store,
                room = null,
                parent = roomStore?.let { rs -> rs.roomUid to rs.folder },
                onCreateSurvey = onCreateSurvey,
                onSaved = { creatingRoom = false },
                onCreated = { uid, _, name ->
                    creatingRoom = false
                    com.eumeter.desktop.store.PanelOps.addDoorForRoom(contentStore, uid, name, drawerUid)
                    onEnterRoom(uid, name)
                },
                onDismiss = { creatingRoom = false },
            )
        }
        // ── The gear's settings, routed as on the phone ─────────────────────
        settingsPanelId?.let { settingsId ->
            fun find(id: Long, list: List<PanelWithContent>): PanelWithContent? {
                for (pwm in list) {
                    if (pwm.panel.id == id) return pwm
                    val found = find(id, pwm.childPanels)
                    if (found != null) return found
                }
                return null
            }
            val targetPwm = find(settingsId, allPanels)
            val doorRoomId = targetPwm?.takeIf { it.metrics.isEmpty() }?.let {
                runCatching {
                    org.json.JSONObject(it.panel.displayConfig).optLong("roomDoorFor", -1L).takeIf { id -> id > 0 }
                }.getOrNull()
            }
            val doorDrawerUid = targetPwm?.takeIf { it.metrics.isEmpty() }?.let {
                runCatching {
                    org.json.JSONObject(it.panel.displayConfig).optString("drawerDoorFor", "")
                }.getOrDefault("").takeIf { u -> u.isNotBlank() }
            }
            val live = targetPwm?.liveMetrics().orEmpty()
            when {
                targetPwm == null -> settingsPanelId = null
                doorDrawerUid != null -> DrawerSettingsDialog(
                    drawer = drawerRows.firstOrNull { it.optString("uid") == doorDrawerUid },
                    isDefault = com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(
                        doorDrawerUid,
                        drawerRows.firstOrNull { it.optString("uid") == doorDrawerUid }
                            ?.optString("roomUid")?.takeIf { it.isNotBlank() },
                    ),
                    drawersInside = run {
                        val byParent = drawerRows.groupBy { it.optString("parentUid", "") }
                        var n = 0
                        val queue = ArrayDeque(listOf(doorDrawerUid))
                        while (queue.isNotEmpty()) {
                            val u = queue.removeFirst()
                            byParent[u].orEmpty().forEach { n++; queue.addLast(it.optString("uid")) }
                        }
                        n
                    },
                    onRename = { com.eumeter.desktop.store.CabinetOps.renameDrawer(contentStore, doorDrawerUid, it); settingsPanelId = null },
                    onDelete = { com.eumeter.desktop.store.CabinetOps.deleteDrawer(contentStore, doorDrawerUid); settingsPanelId = null },
                    onRemoveDoor = { removePanelAsking(contentStore, settingsId); settingsPanelId = null },
                    onDismiss = { settingsPanelId = null },
                )
                doorRoomId != null -> {
                    // The room behind the door: the phone's RoomSettingsDialog,
                    // on this record's room row and the room's own folder.
                    val roomUid = roomUidById[doorRoomId]
                    // Room rows live in the MAIN record (nested ones included).
                    val roomRow = roomUid?.let { store.row(com.eumeter.desktop.model.T.ROOMS, it) }
                    if (roomRow == null) {
                        settingsPanelId = null
                    } else {
                        val roomName = roomRow.optString("name").ifBlank { "room" }
                        val rs = remember(roomUid) { onResolveRoomStore(roomUid, roomName) }
                        val shared = remember(roomUid) {
                            com.eumeter.desktop.store.RoomOps.looksShared(contentStore, roomUid) ||
                                com.eumeter.desktop.store.EusyncCall.carryOf(roomName) != null
                        }
                        RoomSettingsDialog(
                            store = store,
                            room = roomRow,
                            roomStore = rs,
                            isShared = shared,
                            onCreateSurvey = onCreateSurvey,
                            onSaved = { settingsPanelId = null },
                            onDismiss = { settingsPanelId = null },
                            onArchive = { com.eumeter.desktop.store.RoomOps.archiveRoom(store, roomUid, contentStore) },
                            onDelete = { com.eumeter.desktop.store.RoomOps.deleteRoom(store, roomUid, contentStore) },
                        )
                    }
                }
                live.size == 1 && targetPwm.childPanels.isEmpty() &&
                    !com.eumeter.ui.model.DrawerPanel.isDrawer(targetPwm.panel.displayConfig) -> {
                    // Single-metric panel — editing IS metric editing.
                    val uid = metricUidById[live[0].id]
                    settingsPanelId = null
                    if (uid != null) openEditor(uid)
                }
                else -> PanelSettingsDialog(
                    panelWithMetrics = targetPwm,
                    allMetrics = allPanels.flatMap { it.liveMetrics() }.distinctBy { it.id },
                    onDismiss = { settingsPanelId = null },
                    onDisplayConfigChange = { cfg ->
                        com.eumeter.desktop.store.PanelOps.setDisplayConfig(contentStore, targetPwm.panel.id, cfg)
                    },
                    onDelete = { removePanelAsking(contentStore, targetPwm.panel.id) },
                    onDuplicate = { com.eumeter.desktop.store.PanelOps.duplicatePanel(contentStore, targetPwm.panel.id) },
                )
            }
        }
        if (filePickOpen) {
            val cat by androidx.compose.runtime.produceState(com.eumeter.ui.files.core.Catalog(emptyList())) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { desktopFileCatalog() }
            }
            com.eumeter.ui.filesmanager.FilePickerFlow(cat, onPick = { inv, e ->
                filePickOpen = false
                val spec = com.eumeter.ui.widget.fileWidgetSpec(inv, e)
                val m = com.eumeter.desktop.store.Ops.createMetric(contentStore, e.name, "WIDGET")
                contentStore.editRow(com.eumeter.desktop.model.T.METRICS, m.optString("uid")) { put("config", spec.toConfig()) }
                val row = contentStore.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == m.optString("uid") }
                com.eumeter.desktop.store.PanelOps.addPanelForMetric(
                    contentStore, m.optString("uid"), row?.optLong("id"), colSpan = 1, rowSpan = 1, drawerUid = drawerUid,
                )
            }, onDismiss = { filePickOpen = false })
        }
        pinAsk?.let { link ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { pinAsk = null },
                title = { Text("Add to your home?") },
                text = { Text("${link.title()}, from ${link.app}, on the page you are on.") },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        // eutime's "Put on home" for an alarm, timer or reminder that is a metric of this record: its OWN
                        // tile (the same thing, never a second one; taking the tile off again leaves it in eutime)
                        if (com.eumeter.desktop.store.ClockDesk.placePinned(contentStore, link, page, drawerUid)) { pinAsk = null; return@TextButton }
                        val pkg = com.eumeter.common.EuApps.byName(link.app)?.androidPackage.orEmpty()
                        val spec = com.eumeter.ui.widget.WidgetSpec(com.eumeter.ui.widget.WidgetKind.LINK, packageName = pkg, url = link.format())
                        val m = com.eumeter.desktop.store.Ops.createMetric(contentStore, link.title(), "WIDGET")
                        contentStore.editRow(com.eumeter.desktop.model.T.METRICS, m.optString("uid")) { put("config", spec.toConfig()) }
                        val row = contentStore.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == m.optString("uid") }
                        com.eumeter.desktop.store.PanelOps.addPanelForMetric(
                            contentStore, m.optString("uid"), row?.optLong("id"), colSpan = 1, rowSpan = 1, drawerUid = drawerUid,
                        )
                        pinAsk = null
                    }) { Text("Add", maxLines = 1, softWrap = false) }
                },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { pinAsk = null }) { Text("Cancel", maxLines = 1, softWrap = false) } },
            )
        }
        if (routinePickOpen) com.eumeter.ui.routine.RoutinePickDialog(
            routines = remember(routinePickOpen) { com.eumeter.desktop.store.DesktopRoutines.routines(store) },
            onPick = { r ->
                // A WIDGET metric (no data) and its 2×1 panel on this surface — the phone's routine tile.
                val spec = com.eumeter.ui.widget.WidgetSpec(com.eumeter.ui.widget.WidgetKind.ROUTINE, routineUid = r.uid)
                val m = com.eumeter.desktop.store.Ops.createMetric(contentStore, r.name.ifBlank { "Routine" }, "WIDGET")
                contentStore.editRow(com.eumeter.desktop.model.T.METRICS, m.optString("uid")) { put("config", spec.toConfig()) }
                val row = contentStore.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == m.optString("uid") }
                com.eumeter.desktop.store.PanelOps.addPanelForMetric(
                    contentStore, m.optString("uid"), row?.optLong("id"), colSpan = 2, rowSpan = 1, drawerUid = drawerUid,
                )
                routinePickOpen = false
            },
            onDismiss = { routinePickOpen = false },
        )
        if (newWidget) DesktopNewWidgetDialog(
            onCreate = { name, spec ->
                // A WIDGET metric (no data) and its 1×1 panel on this surface.
                val m = com.eumeter.desktop.store.Ops.createMetric(contentStore, name.ifBlank { spec.kind.title }, "WIDGET")
                contentStore.editRow(com.eumeter.desktop.model.T.METRICS, m.optString("uid")) { put("config", spec.toConfig()) }
                val row = contentStore.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == m.optString("uid") }
                com.eumeter.desktop.store.PanelOps.addPanelForMetric(
                    contentStore, m.optString("uid"), row?.optLong("id"), colSpan = 1, rowSpan = 1, drawerUid = drawerUid,
                )
                newWidget = false
            },
            onDismiss = { newWidget = false },
        )
        if (newCompound) {
            var name by remember { mutableStateOf("") }
            com.eumeter.look.EuFieldBox(
                onDismissRequest = { newCompound = false },
                title = "New drawer",
                content = { _ ->
                    com.eumeter.look.EuOutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        enabled = name.isNotBlank(),
                        onClick = {
                            // An empty compound on this surface (§17.2), kept
                            // a drawer by its flag while it holds nothing.
                            com.eumeter.desktop.store.PanelOps.addDoorPanel(
                                contentStore, com.eumeter.ui.model.DrawerPanel.config(name), drawerUid,
                            )
                            newCompound = false
                        },
                    ) { EuLabel("Save") }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { newCompound = false }) { EuLabel("Cancel") }
                },
            )
        }
        if (newDrawer) {
            var name by remember { mutableStateOf("") }
            com.eumeter.look.EuFieldBox(
                onDismissRequest = { newDrawer = false },
                title = "New cabinet",
                content = { _ ->
                    com.eumeter.look.EuOutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        enabled = name.isNotBlank(),
                        onClick = {
                            val d = com.eumeter.desktop.store.CabinetOps.createDrawer(contentStore, name, drawerUid)
                            com.eumeter.desktop.store.PanelOps.addDoorPanel(
                                contentStore,
                                com.eumeter.desktop.store.CabinetOps.doorConfig(d.optString("uid"), d.optString("name")),
                                drawerUid,
                            )
                            com.eumeter.desktop.store.Prefs.markDrawersSeen(
                                com.eumeter.desktop.store.Prefs.seenDrawerUids() + d.optString("uid"),
                            )
                            newDrawer = false
                        },
                    ) { EuLabel("Save") }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { newDrawer = false }) { EuLabel("Cancel") }
                },
            )
        }

        PageArrowKeys(enabled = canFlip, onFlip = ::flipPage)

        val gridScroll = rememberKeptScrollState("home:grid")
        // ARROW KEYS SCROLL THE GRID. On a desktop the keyboard is right
        // there, and a page that only moves by wheel or drag feels broken.
        // Up/Down step, Page Up/Down jump, Home/End go to the ends.
        val gridFocus = remember { androidx.compose.ui.focus.FocusRequester() }
        // Edit mode's ✕ (a tile's pill, or the pick bar's).
        fun editRemove(pid: Long) {
            // Removing a SHARED room's door is never a silent
            // act — the phone prompts, so this does too.
            val pwm = surfacePanels.firstOrNull { it.panel.id == pid }
            if (pwm != null && pwm.metrics.isEmpty() &&
                pwm.childPanels.isEmpty()
            ) {
                val rid = doorRoomIdIn(pwm)
                val uid = rid?.let { roomUidById[it] }
                if (uid != null) {
                    val dir = roomFolderFor(store, uid)
                    val shared = dir?.let {
                        roomLooksShared(it, store.userUid)
                    } ?: true
                    if (shared) {
                        doorRemoveAsk =
                            pid to (doorInfo[rid]?.name ?: "room")
                        return
                    }
                }
            }
            removePanelAsking(contentStore, pid)
        }
        val gridScope = rememberCoroutineScope()
        LaunchedEffect(Unit) { runCatching { gridFocus.requestFocus() } }
        // Gutters only where there are pages: a cabinet's list and a search
        // are not paged, and take the whole width as before.
        val paged = !(listView && drawerUid != null) && !cabinetSearch
        // MEASURED IN LAYOUT, not reported back a frame later. With the
        // width arriving through onSizeChanged the first frame of every
        // Home had no gutters — the page filled the window, then snapped
        // to its width (Jim: "the snap is visible. its bad"). Here the
        // width is known before the content is composed, so the first
        // frame is already the right one.
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.fillMaxSize()
                // RIGHT-CLICK ANYWHERE ON THE HOME = ARRANGE. A right-click
                // on a panel already opened edit mode (the pointer
                // dialect's rule), but a right-click on the space between
                // panels did nothing — and that is where a mouse goes to
                // ask "what can I do here?". One home, one answer (Jim:
                // "right click is wasted here, could be used to jump to
                // edit mode"). Seen on the Main pass, after the panels:
                // a panel's own right-click has entered edit by then and
                // this is a no-op; dead space enters it here.
                // ONLY DEAD SPACE: a row of the list or of a search answers a
                // right click with its own menu, and the same press used to
                // start arranging under it as well (2026-12-17).
                .freeRightClick {
                    if (!editMode &&
                        accessStack.isEmpty() && roomDrop == null
                    ) {
                        slider = null
                        manualEntry = null
                        editMode = true
                    }
                },
        ) {
            val windowWidth = maxWidth
            val windowHeight = maxHeight
            val pageWidth = pageWidthFor(windowWidth, chosenPageWidth)
            val gutter = if (paged) gutterFor(windowWidth, pageWidth) else 0.dp
            val pagesHeight = ((surfacePanels.maxOfOrNull { it.panel.gridRow + it.panel.gridRowSpan } ?: 0) * 44).dp
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(gridFocus)
                    .focusable()
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        // A text field with the keyboard keeps Home/End and the arrows.
                        if (windowKeys.textInputActive) return@onPreviewKeyEvent false
                        val step = 120f
                        val page = 600f
                        val by = when (e.key) {
                            Key.DirectionUp -> -step
                            Key.DirectionDown -> step
                            Key.PageUp -> -page
                            Key.PageDown -> page
                            else -> 0f
                        }
                        when {
                            by != 0f -> {
                                gridScope.launch { gridScroll.animateScrollBy(by) }
                                true
                            }
                            e.key == Key.MoveHome -> {
                                gridScope.launch { gridScroll.animateScrollTo(0) }
                                true
                            }
                            e.key == Key.MoveEnd -> {
                                gridScope.launch {
                                    gridScroll.animateScrollTo(gridScroll.maxValue)
                                }
                                true
                            }
                            else -> false
                        }
                    }
                    // pageSwipe FIRST: modifier order is outside-in, so this
                    // node wraps the scroll container rather than sitting
                    // inside it. Listening on the Initial pass is not enough
                    // on its own — an inner node never gets the event before
                    // the scroller that encloses it.
                    .pageSwipe(enabled = canFlip, onFlip = ::flipPage)
                    .verticalScroll(gridScroll)
                    // Inset by the gutters; 12dp at the end for the scrollbar.
                    .padding(start = gutter, end = maxOf(gutter, 12.dp))
                    // EVERY PAGE SCROLLS AS FAR AS THE LOWEST ONE, as the phone's do (Jim, 2027-01-01)
                    .heightIn(min = if (paged) pagesHeight else 0.dp),
            ) {
                // PanelGridLayout is the phone's own grid: 8 columns, 36dp
                // rows, 8dp gaps, spans measured in cells. Positioning panels
                // by hand here — square cells, no gaps — is what made the
                // grid look nothing like the phone's.
                // The page CHANGES, so it should be seen to change: a cut
                // between two arrangements reads as a redraw glitch, a slide
                // reads as the same grid moving. Direction follows the flip.
                if (editMode) {
                    val pagePanels = surfacePanels.onPage(page)
                    HomeEditGrid(
                        store = contentStore,
                        panels = pagePanels,
                        // The panel's own face, inert, as the phone shows it.
                        face = { pwm ->
                            HomePanel(
                                store = contentStore,
                                pwm = pwm,
                                doorInfo = doorInfo,
                                drawerInfo = drawerInfo,
                            )
                        },
                        picked = editPicked,
                        onPickedChange = { editPicked = it },
                        doorRooms = pagePanels.mapNotNull { pwm ->
                            // The panel's own door, or a nested door child's —
                            // a compound holding a door offers its room too.
                            val roomId = doorRoomIdIn(pwm) ?: return@mapNotNull null
                            val uid = roomUidById[roomId] ?: return@mapNotNull null
                            pwm.panel.id to (uid to (doorInfo[roomId]?.name ?: "room"))
                        }.toMap(),
                        doorDrawers = pagePanels.mapNotNull { pwm ->
                            // The panel's own cabinet door, or the first one nested
                            // in it — a drawer holding a door offers its cabinet too
                            // (the phone's doorDrawerUidOf).
                            fun own(p: com.eumeter.ui.model.PanelWithContent): String? = runCatching {
                                org.json.JSONObject(p.panel.displayConfig).optString("drawerDoorFor", "")
                            }.getOrDefault("").takeIf { it.isNotBlank() }
                            fun inside(p: com.eumeter.ui.model.PanelWithContent): String? =
                                p.childPanels.firstNotNullOfOrNull { c -> own(c) ?: inside(c) }
                            val uid = own(pwm) ?: inside(pwm) ?: return@mapNotNull null
                            pwm.panel.id to uid
                        }.toMap(),
                        onDropOnDrawer = { pid, uid, doorId ->
                            // §17.5: the THING moves in — but ASKED first
                            // (Jim, 2026-11-06): a note dropped on a window
                            // onto a cabinet moved into a cabinet it could not
                            // be seen from here. Move in, or make a drawer of
                            // the door and the thing where the door stands.
                            val pwm = pagePanels.firstOrNull { it.panel.id == pid }
                            val target = pagePanels.firstOrNull { it.panel.id == doorId }
                            val cabinet = drawerRows.firstOrNull { it.optString("uid") == uid }
                            drawerDrop = DrawerDropAsk(
                                panelId = pid, drawerUid = uid, doorPanelId = doorId,
                                cabinetName = cabinet?.optString("name") ?: "the cabinet",
                                thingName = pwm?.liveMetrics()?.singleOrNull()?.takeIf { pwm.childPanels.isEmpty() }?.label() ?: "this tile",
                                doorInsideDrawer = target != null && !(target.metrics.isEmpty() && target.childPanels.isEmpty()),
                            )
                        },
                        carriedFor = carriedFor@{ pid ->
                            val pwm = pagePanels.firstOrNull { it.panel.id == pid }
                                ?: return@carriedFor null
                            val uids = pwm.liveMetrics().mapNotNull { metricUidById[it.id] }
                            // A compound holding only child panels still has a
                            // real compound option — carry it with no metrics.
                            if (uids.isEmpty() && pwm.childPanels.isEmpty()) return@carriedFor null
                            CarriedPanel(
                                panelId = pid,
                                label = pwm.liveMetrics().firstOrNull()?.label() ?: "tile",
                                metricUids = uids,
                                singleMetricUid = uids.singleOrNull(),
                            )
                        },
                        onDropOnDoor = { c, doorId, uid, name ->
                            // Rooms only exist on the main grid; inside a
                            // room there are no doors to drop on.
                            if (!inRoom) {
                                val tgt = pagePanels.firstOrNull { it.panel.id == doorId }
                                roomDrop = RoomDropAsk(
                                    carried = c,
                                    doorPanelId = doorId,
                                    roomUid = uid,
                                    roomName = name,
                                    targetIsPureDoor = tgt != null &&
                                        tgt.metrics.isEmpty() && tgt.childPanels.isEmpty(),
                                )
                            }
                        },
                        onMoveToPage = { pid, dir ->
                            com.eumeter.desktop.store.PanelOps.undoable(contentStore, pid, "Undo move", layoutUndo::offer) {
                                // the page follows the tile, as on the phone
                                com.eumeter.desktop.store.PanelOps.carryToPage(contentStore, pid, pagesLive, dir)?.let { preferredPage = it }
                            }
                        },
                        hasPageBeside = { dir -> pages.any { if (dir > 0) it > page else it < page } },
                        onEdgeHover = { carryEdge = it },
                        onRemove = ::editRemove,
                        onDetachChild = { childId ->
                            com.eumeter.desktop.store.PanelOps.detachChild(contentStore, childId)
                        },
                        onExtractMetric = { pid, metricId ->
                            metricUidById[metricId]?.let { uid ->
                                com.eumeter.desktop.store.PanelOps.splitMetricOut(contentStore, pid, uid)
                            }
                        },
                        onOpenSettings = { pid -> settingsPanelId = pid },
                        // The folder popup's per-row gear and "+ Add metric" —
                        // the phone's rows, on the desktop's dialog.
                        onEditMetric = { metricId -> metricUidById[metricId]?.let { openEditor(it) } },
                        onEditChildPanel = { childId -> settingsPanelId = childId },
                        onAddMetric = { pid -> openCreate(null); editorTargetPanel = pid },
                        onExit = { editMode = false },
                        undo = layoutUndo,
                        onMerged = { target, run ->
                            com.eumeter.desktop.store.PanelOps.boxOf(contentStore, target)?.let { b ->
                                mergeUndo = AnchoredUndo("Undo merge", b, below = true, anchorId = target, run = run)
                            }
                        },
                        // the phone's anchored undos, each following its tile (its box looked up afresh)
                        undos = listOfNotNull(
                            mergeUndo?.let { it to { mergeUndo = null } },
                            removeUndo?.let { it to { removeUndo = null } },
                            drawerUndo?.let { it to { drawerUndo = null } },
                        ).map { (u, clear) ->
                            val box = u.anchorId?.let { id -> pagePanels.firstOrNull { it.panel.id == id }?.panel?.let { p ->
                                com.eumeter.ui.grid.GridEdit.Box(id, p.gridCol, p.gridRow, p.gridColSpan, p.gridRowSpan)
                            } } ?: u.box
                            com.eumeter.ui.grid.EditUndo(u.label, box, below = u.below, onClick = { clear(); u.run() }, onDismiss = clear)
                        },
                    )
                } else if (cabinetSearch) {
                    // SEARCHING: the results stand in for the surface — a
                    // cabinet's, or the whole record from home (§17.6).
                    // IN A COLUMN: the surrounding Box stacks its children,
                    // so the field and the results were drawn on top of one
                    // another (Jim: "things overlap each other").
                    Column(Modifier.fillMaxWidth()) {
                    if (drawerUid == null) {
                        com.eumeter.ui.cabinet.CabinetSearchField(
                            query = cabinetQuery,
                            onQueryChange = { cabinetQuery = it },
                            onClose = { cabinetSearch = false; cabinetQuery = "" },
                            placeholder = "Search everything",
                            focusAsks = searchFocusAsks,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    com.eumeter.ui.cabinet.CabinetSearchResults(
                        result = searchResult,
                        recent = recentNotes,
                        onOpen = ::openListItem,
                        actionsFor = ::cabinetActions,
                        onAltOpen = ::altOpenItem,
                        modifier = Modifier.fillMaxWidth(),
                        fileHits = fileHits,
                    )
                    }
                } else if ((listView && drawerUid != null) || (homeListView && drawerUid == null && !inRoom)) {
                    // THE CLASSIC VIEW: the same surface as a list — a cabinet's, or home's (§17.6).
                    com.eumeter.ui.cabinet.DrawerListView(
                        items = buildList {
                            surfacePanels.forEach { pwm ->
                                val cfg = runCatching { org.json.JSONObject(pwm.panel.displayConfig) }
                                    .getOrDefault(org.json.JSONObject())
                                val dUid = cfg.optString("drawerDoorFor", "").takeIf { it.isNotBlank() }
                                val rId = cfg.optLong("roomDoorFor", -1L).takeIf { it > 0 }
                                val single = pwm.liveMetrics().singleOrNull()?.takeIf { pwm.childPanels.isEmpty() }
                                when {
                                    dUid != null && pwm.metrics.isEmpty() -> {
                                        val info = drawerInfo[dUid]
                                        add(com.eumeter.ui.cabinet.DrawerListItem(
                                            key = "drawer:$dUid",
                                            kind = if (info?.isCabinet == true) com.eumeter.ui.cabinet.DrawerListItem.Kind.CABINET
                                            else com.eumeter.ui.cabinet.DrawerListItem.Kind.DRAWER,
                                            name = info?.name ?: cfg.optString("panelName", "Cabinet"),
                                            detail = "cabinet",
                                            modifiedAt = drawerRows.firstOrNull { it.optString("uid") == dUid }
                                                ?.optLong("updatedAt")?.takeIf { it > 0L },
                                            openedAt = cabinetOpened["drawer:$dUid"],
                                            count = info?.count,
                                        ))
                                    }
                                    rId != null && pwm.metrics.isEmpty() -> add(com.eumeter.ui.cabinet.DrawerListItem(
                                        key = "room:$rId", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.PANEL,
                                        name = doorInfo[rId]?.name ?: "Room", detail = "room",
                                        openedAt = roomUidById[rId]?.let { cabinetOpened["room:$it"] },
                                    ))
                                    single != null && single.inputType.isNoteLike -> {
                                        // A note's "modified" is its latest version; its size,
                                        // that version's text (a reset is an empty page).
                                        val latest = pwm.latestEntries[single.id]?.takeIf { !it.isReset }
                                        val uid = metricUidById[single.id]
                                        add(com.eumeter.ui.cabinet.DrawerListItem(
                                            key = "note:${single.id}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.NOTE,
                                            name = single.label(),
                                            detail = if (single.inputType == com.eumeter.ui.model.PanelInputType.TODO) "to-do" else "note",
                                            modifiedAt = latest?.timestamp,
                                            openedAt = uid?.let { cabinetOpened["note:$it"] },
                                            sizeBytes = latest?.valueText?.toByteArray(Charsets.UTF_8)?.size?.toLong() ?: 0L,
                                        ))
                                    }
                                    cfg.optBoolean("spacer", false) -> Unit
                                    else -> add(com.eumeter.ui.cabinet.DrawerListItem(
                                        key = "panel:${pwm.panel.id}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.PANEL,
                                        // The drawer's own name whenever the panel IS a drawer (Jim, 2026-11-09).
                                        name = cfg.optString("panelName", "").takeIf {
                                            it.isNotBlank() && (cfg.optBoolean(com.eumeter.ui.model.DrawerPanel.KEY, false) || pwm.childPanels.isNotEmpty() || pwm.liveMetrics().size > 1)
                                        }
                                            ?: pwm.liveMetrics().firstOrNull()?.label() ?: cfg.optString("panelName", "Tile"),
                                        detail = when {
                                            cfg.optBoolean(com.eumeter.ui.model.DrawerPanel.KEY, false) ->
                                                "drawer" + (if (pwm.liveMetrics().isNotEmpty()) " · ${pwm.liveMetrics().size} metrics" else "")
                                            pwm.liveMetrics().size > 1 -> "${pwm.liveMetrics().size} metrics"
                                            else -> "metric"
                                        },
                                        modifiedAt = pwm.liveMetrics().mapNotNull { pwm.latestEntries[it.id]?.timestamp }.maxOrNull(),
                                    ))
                                }
                            }
                            drawerFiles.forEach { f ->
                                add(com.eumeter.ui.cabinet.DrawerListItem(
                                    key = "file:${f.name}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.FILE,
                                    name = f.name,
                                    detail = f.name.substringAfterLast('.', "").lowercase().ifBlank { "file" },
                                    modifiedAt = f.file.lastModified().takeIf { it > 0L },
                                    openedAt = cabinetOpened["file:${f.file.absolutePath}"],
                                    sizeBytes = f.size,
                                ))
                            }
                        },
                        sort = cabinetSort.first,
                        ascending = cabinetSort.second,
                        onSortChange = { col, asc ->
                            cabinetSort = col to asc
                            com.eumeter.desktop.store.Prefs.setCabinetSort(col, asc)
                        },
                        onOpen = ::openListItem,
                        actionsFor = ::cabinetActions,
                        // A CABINET'S FILE CAN BE DRAGGED OUT OF THE WINDOW (Jim, 2026-12-22), as a copy: the cabinet
                        // keeps its own. The family's one starter (eu-look dragOut, eu-desk DragOut): it begins once
                        // the pointer has really moved, so a click still opens the file.
                        rowModifier = { item ->
                            val file = if (item.kind == com.eumeter.ui.cabinet.DrawerListItem.Kind.FILE) fileOf(item)?.file else null
                            if (file == null) Modifier
                            else Modifier.dragOut("eumeter") { _, _ -> file.takeIf { it.isFile }?.let { com.eumeter.desk.DragOut.files(listOf(it), copyOnly = true) } }
                        },
                        onAltOpen = ::altOpenItem,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        val forward = targetState > initialState
                        val enter = slideInHorizontally(tween(220)) { w -> if (forward) w else -w }
                        val exit = slideOutHorizontally(tween(220)) { w -> if (forward) -w else w }
                        enter togetherWith exit
                    },
                    label = "homePage",
                ) { shownPage ->
                pageStateHolder.SaveableStateProvider(shownPage) {
                val onThisPage = surfacePanels.onPage(shownPage)
                val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 44.dp.toPx() }
                val viewPx = with(androidx.compose.ui.platform.LocalDensity.current) { windowHeight.toPx() }
                val rows = com.eumeter.ui.grid.rememberArrivingRows(onThisPage.maxOfOrNull { it.panel.gridRow + it.panel.gridRowSpan } ?: 0) {
                    (gridScroll.value / rowPx).toInt() - 1..((gridScroll.value + viewPx) / rowPx).toInt() + 1
                }
                PanelGridLayout(
                    rowWindow = rows,
                    items = onThisPage.map { pwm ->
                        PanelGridItem(
                            panel = pwm.panel,
                            content = {
                                HomePanel(
                                    store = contentStore,
                                    onRemovePanel = { removePanelAsking(contentStore, it) },
                                    pwm = pwm,
                                    doorInfo = doorInfo,
                                    onEnterDrawer = onEnterDrawer,
                                    drawerInfo = drawerInfo,
                                    onLongPress = {
                                        // Entering edit and a capture overlay
                                        // must never stand together: the
                                        // numeric hold opens its slider on
                                        // the way to the edit hold. Edit
                                        // wins; nothing was logged (release
                                        // without drag = OverlayCancel).
                                        slider = null
                                        manualEntry = null
                                        editMode = true
                                    },
                                    onEnterRoom = { roomId ->
                                        val uid = roomUidById[roomId] ?: return@HomePanel
                                        onEnterRoom(uid, doorInfo[roomId]?.name ?: "room")
                                    },
                                    onOpenNote = { metricId ->
                                        metricUidById[metricId]?.let(onOpenNote)
                                    },
                                    onOpenReminders = { metricId ->
                                        metricUidById[metricId]?.let { reminderManagerUid = it }
                                    },
                                    onViewRoomData = { roomId ->
                                        roomUidById[roomId]?.let(onViewRoomData)
                                    },
                                    onSliderActivate = { metricId, value, min, max, isInteger, unit ->
                                        slider = SliderState(metricId, value, min, max, isInteger, unit)
                                    },
                                    onManualEntry = { metricId, isInteger, unit, current ->
                                        manualEntry = ManualEntry(metricId, isInteger, unit, current)
                                    },
                                    onStringEntry = { metricId, label ->
                                        stringEntry = StringEntry(metricId, label)
                                    },
                                    onTakeSurvey = onTakeSurvey,
                                    onViewMetric = onViewMetric,
                                    recent = recent,
                                    recentlyLoggedMetricIds = recentlyLoggedIds,
                                    // The phone's compound tap: quick access
                                    // to the subpanels. Edit mode owns taps
                                    // while it is active.
                                    onCompoundTap = {
                                        if (!editMode) accessStack = listOf(pwm.panel.id)
                                    },
                                )
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                }
                }
                }
            }
            // THE GUTTERS: page arrows and the page-width handle, over the
            // inset the scroll content leaves for them. Full viewport
            // height, so the arrow is always where the hand expects it.
            if (gutter > 0.dp) {
                val pageIdx = pages.indexOf(page)
                val resize = { by: androidx.compose.ui.unit.Dp ->
                    chosenPageWidth = (chosenPageWidth + by).coerceIn(
                        com.eumeter.desktop.store.Prefs.HOME_PAGE_MIN.dp,
                        com.eumeter.desktop.store.Prefs.HOME_PAGE_MAX.dp,
                    )
                }
                val resizeEnd = {
                    com.eumeter.desktop.store.Prefs.setHomePageWidth(chosenPageWidth.value.toInt())
                }
                PageGutter(
                    width = gutter, direction = -1, hasPage = pageIdx > 0,
                    onFlip = ::flipPage, onResize = resize, onResizeEnd = resizeEnd,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
                PageGutter(
                    width = gutter, direction = +1, hasPage = pageIdx in 0 until pages.lastIndex,
                    onFlip = ::flipPage, onResize = resize, onResizeEnd = resizeEnd,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
            // where a carried tile would go: the gutters are the two edges
            if (editMode) PageEdgeZones(
                carryEdge, hasPrevious = pages.any { it < page }, hasNext = pages.any { it > page }, width = maxOf(gutter, 20.dp),
            )
            androidx.compose.foundation.VerticalScrollbar(
                androidx.compose.foundation.rememberScrollbarAdapter(gridScroll),
                Modifier.align(Alignment.CenterEnd),
            )
            // DONE IS IN THE HEADER (App.kt's strip, ui-core's EditDoneButton), as on
            // the phone; the floating banner that held it here is gone (FAMILY_UI §11).
            // THE PICK BAR (the phone's), while tiles are picked: its undo in it.
            if (editMode && editPicked.isNotEmpty()) HomeEditPickBar(
                store = contentStore,
                panels = surfacePanels.onPage(page),
                picked = editPicked,
                onPickedChange = { editPicked = it },
                onSettings = { settingsPanelId = it },
                onRemove = ::editRemove,
                undo = layoutUndo,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = pageWidth),
            )
            // Picks put down with a layout change still fresh: its undo stays at hand (the phone's chip, its place).
            else layoutUndo.current?.let { u ->
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp).zIndex(50f)) {
                    com.eumeter.ui.grid.UndoChip(u.label, onClick = { layoutUndo.take() }, onDismiss = { layoutUndo.dismiss() })
                }
            }
        }
    }

    // ── Compound quick access — the phone's tap-a-compound overlay ─────
    // Every tile is the full live panel (same renderer, same controls), so
    // a subpanel is tapped/logged here exactly as it would be on the grid.
    // ── ORGANISE: the layer seen whole — the phone's sheet and model (ui-core
    // com.eumeter.ui.organise), its moves written by OrganiseOps. ──
    if (organiseOpen) {
        val surfaceName = when {
            drawerUid != null -> drawerRows.firstOrNull { it.optString("uid") == drawerUid }?.optString("name")?.ifBlank { null } ?: "this cabinet"
            inRoom -> "this room"
            else -> "Home"
        }
        val apps = remember { DesktopApps.list().map { com.eumeter.ui.organise.OrgApp(it.exec, it.name) } }
        val elsewhere = remember(allPanels, drawerUid, drawerRows) {
            // The record's other surfaces in this layout — home and its cabinets — in reading order.
            com.eumeter.ui.organise.orgElsewhere(
                allPanels.filter { it.panel.parentPanelId == null && it.panel.drawerUid != drawerUid }
                    .sortedWith(compareBy({ it.panel.drawerUid ?: "" }, { it.panel.gridPage }, { it.panel.gridRow }, { it.panel.gridCol }))
                    .mapNotNull { top ->
                        val name = top.panel.drawerUid?.let { u -> drawerRows.firstOrNull { it.optString("uid") == u }?.optString("name") ?: return@mapNotNull null }
                            ?: if (inRoom) "this room" else "Home"
                        com.eumeter.ui.organise.OrgOtherPanel(name, top, sameRecord = true)
                    },
                appOf = { m -> com.eumeter.ui.organise.orgProgramOf(m) },
            )
        }
        val orgItems = remember(surfacePanels, apps, elsewhere, doorInfo, drawerInfo) {
            com.eumeter.ui.organise.buildOrgItems(surfacePanels, apps, elsewhere, appOf = { m -> com.eumeter.ui.organise.orgProgramOf(m) }) { door ->
                val o = runCatching { org.json.JSONObject(door.panel.displayConfig) }.getOrNull()
                o?.optLong("roomDoorFor", -1L)?.takeIf { it > 0 }?.let { doorInfo[it]?.name ?: "Room door" }
                    ?: o?.optString("drawerDoorFor", "")?.takeIf { it.isNotBlank() }?.let { drawerInfo[it]?.name ?: "Cabinet door" }
                    ?: "Door"
            }
        }
        val ops = com.eumeter.desktop.store.OrganiseOps(contentStore, { metricUidById[it] }, drawerUid, page)
        com.eumeter.ui.organise.OrganiseSheet(
            items = orgItems,
            drawers = remember(surfacePanels) { com.eumeter.ui.organise.orgDrawers(surfacePanels) },
            surfaceName = surfaceName,
            focusDrawerId = organiseFocus,
            onPut = { list, target, move -> ops.put(list, target, move) },
            onRemove = { list -> ops.remove(list) },
            onApply = { d, ins, outs -> ops.apply(d, ins, outs) },
            onDismiss = { organiseOpen = false },
            // a program's own icon, from its menu entry
            appIcon = { exec -> remember(exec) { DesktopApps.byExec(exec).let { p -> (com.eumeter.common.EuApps.forTarget(exec) ?: FamilyMarks.appOf(p))?.let { FamilyMarks.of(it) } ?: p?.icon?.let { DesktopIcons.load(it) } } } },
        )
    }

    val accessTarget = accessStack.lastOrNull()?.let { findPanelIn(allPanels, it) }
    if (accessTarget != null) {
        val accessTitle = runCatching {
            org.json.JSONObject(accessTarget.panel.displayConfig).optString("panelName", "")
        }.getOrDefault("").ifBlank {
            com.eumeter.ui.util.groupLabel(accessTarget.metrics) ?: "Drawer"
        }
        TabOverlay(
            title = accessTitle,
            onDismiss = { accessStack = accessStack.dropLast(1) },
            buttons = {
                // "+": things into this drawer — Organise, focused on it (the phone's drawer view's +)
                if (com.eumeter.ui.organise.isDrawerLike(accessTarget)) com.eumeter.ui.note.LabelTooltip("Add to this drawer") {
                    androidx.compose.material3.IconButton(
                        onClick = { organiseFocus = accessTarget.panel.id; organiseOpen = true },
                        modifier = Modifier.handCursor(),
                    ) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.Add, contentDescription = "Add to this drawer") }
                }
                if (accessStack.size > 1) {
                    TextButton(
                        onClick = { accessStack = accessStack.dropLast(1) },
                        modifier = Modifier.handCursor(),
                    ) { EuLabel("Back") }
                }
                TextButton(
                    onClick = { accessStack = emptyList() },
                    modifier = Modifier.handCursor(),
                ) { EuLabel("Close") }
            },
        ) {
            // Inside a drawer things are named (WidgetDefaults.inDrawer).
            androidx.compose.runtime.CompositionLocalProvider(
                com.eumeter.ui.widget.LocalWidgetDefaults provides com.eumeter.ui.widget.LocalWidgetDefaults.current.inDrawer(),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val entries: List<Any> = remember(accessTarget) {
                        buildList {
                            accessTarget.metrics.forEach { m ->
                                add((accessTarget.metricPositions[m.id] ?: Int.MAX_VALUE) to (m as Any))
                            }
                            accessTarget.childPanels.forEach { c ->
                                add(c.panel.positionInParent to (c as Any))
                            }
                        }.sortedBy { it.first }.map { it.second }
                    }
                    entries.chunked(2).forEach { rowItems ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { item ->
                                // Spread out of the drawer: each thing a folder, its tab on top.
                                com.eumeter.ui.panel.FolderTabbed(Modifier.weight(1f).height(93.dp)) {
                                    when (item) {
                                        is com.eumeter.ui.model.PanelMetric -> HomePanel(
                                            store = contentStore,
                                            onRemovePanel = { removePanelAsking(contentStore, it) },
                                            pwm = accessTarget.copy(
                                                // The drawer's own icon stays on the drawer.
                                                panel = accessTarget.panel.copy(
                                                    displayConfig = com.eumeter.ui.panel.PanelIcon.forContents(accessTarget.panel.displayConfig),
                                                ),
                                                metrics = listOf(item),
                                                childPanels = emptyList(),
                                            ),
                                            doorInfo = doorInfo,
                                            onOpenNote = { metricId ->
                                                metricUidById[metricId]?.let(onOpenNote)
                                            },
                                            onOpenReminders = { metricId ->
                                                accessStack = emptyList()
                                                metricUidById[metricId]?.let { reminderManagerUid = it }
                                            },
                                            onSliderActivate = { metricId, value, min, max, isInteger, unit ->
                                                slider = SliderState(metricId, value, min, max, isInteger, unit)
                                            },
                                            onManualEntry = { metricId, isInteger, unit, current ->
                                                manualEntry = ManualEntry(metricId, isInteger, unit, current)
                                            },
                                            onStringEntry = { metricId, label ->
                                                stringEntry = StringEntry(metricId, label)
                                            },
                                            onTakeSurvey = onTakeSurvey,
                                            onViewMetric = onViewMetric,
                                            recent = recent,
                                            recentlyLoggedMetricIds = recentlyLoggedIds,
                                        )
                                        is com.eumeter.ui.model.PanelWithContent -> HomePanel(
                                            store = contentStore,
                                            onRemovePanel = { removePanelAsking(contentStore, it) },
                                            pwm = item,
                                            doorInfo = doorInfo,
                                            onEnterDrawer = { uid -> accessStack = emptyList(); onEnterDrawer(uid) },
                                            drawerInfo = drawerInfo,
                                            // A child compound opens a level
                                            // deeper; a nested door ENTERS.
                                            onCompoundTap = {
                                                accessStack = accessStack + item.panel.id
                                            },
                                            onEnterRoom = { roomId ->
                                                val uid = roomUidById[roomId]
                                                if (uid != null) {
                                                    accessStack = emptyList()
                                                    onEnterRoom(uid, doorInfo[roomId]?.name ?: "room")
                                                }
                                            },
                                            onOpenNote = { metricId ->
                                                metricUidById[metricId]?.let(onOpenNote)
                                            },
                                            onOpenReminders = { metricId ->
                                                accessStack = emptyList()
                                                metricUidById[metricId]?.let { reminderManagerUid = it }
                                            },
                                            onSliderActivate = { metricId, value, min, max, isInteger, unit ->
                                                slider = SliderState(metricId, value, min, max, isInteger, unit)
                                            },
                                            onManualEntry = { metricId, isInteger, unit, current ->
                                                manualEntry = ManualEntry(metricId, isInteger, unit, current)
                                            },
                                            onStringEntry = { metricId, label ->
                                                stringEntry = StringEntry(metricId, label)
                                            },
                                            onTakeSurvey = onTakeSurvey,
                                            onViewMetric = onViewMetric,
                                            recent = recent,
                                            recentlyLoggedMetricIds = recentlyLoggedIds,
                                        )
                                    }
                                }
                            }
                            if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    doorRemoveAsk?.let { (pid, name) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { doorRemoveAsk = null },
            title = { Text("Remove the room door to \u201c$name\u201d?") },
            text = {
                Text(
                    "This room is shared. Removing the room door only tidies " +
                        "YOUR grid: you stay in the room and keep syncing " +
                        "it; the door tile just leaves this layout.",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        removePanelAsking(store, pid)
                        doorRemoveAsk = null
                    },
                    modifier = Modifier.handCursor(),
                ) { EuLabel("Remove the room door") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { doorRemoveAsk = null },
                    modifier = Modifier.handCursor(),
                ) { EuLabel("Cancel") }
            },
        )
    }

    removeArchiveAsk?.let { (s, pid, uids) ->
        val rows = s.rows(com.eumeter.desktop.model.T.METRICS).filter { it.optString("uid") in uids }
        val names = rows.map { it.optString("name").ifBlank { "untitled" } }
        val what = names.joinToString("\u201D, \u201C", prefix = "\u201C", postfix = "\u201D")
        val many = names.size > 1
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { removeArchiveAsk = null },
            title = { Text(if (many) "Archive these?" else "Archive this?") },
            text = {
                Text(
                    "$what ${if (many) "live" else "lives"} nowhere else on this grid: this tile is the only place. " +
                        "Removing it moves ${if (many) "them" else "it"} to the archive: every word and every entry is kept, " +
                        "and ${if (many) "they come" else "it comes"} back from Metrics \u203A Archived.",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        com.eumeter.desktop.store.PanelOps.removePanel(s, pid)
                        rows.forEach { com.eumeter.desktop.store.Ops.setMetricArchived(s, it, true) }
                        removeArchiveAsk = null
                    },
                    modifier = Modifier.handCursor(),
                ) { Text("Archive", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { removeArchiveAsk = null }, modifier = Modifier.handCursor()) { EuLabel("Cancel") }
            },
        )
    }

    // NO PANEL HERE (Jim, 2026-11-07), the phone's dialog: a click opens
    // it; + puts a panel or door back here; the archive box is the explicit
    // act the removal no longer performs.
    if (noPanelOpen) {
        if (noPanelHere.isEmpty()) noPanelOpen = false
        AlertDialog(
            onDismissRequest = { noPanelOpen = false },
            title = { Text("No tile here") },
            text = {
                val byKey = remember(noPanelHere) { noPanelHere.associateBy { it.key } }
                com.eumeter.ui.cabinet.NoPanelList(
                    items = noPanelHere.map {
                        com.eumeter.ui.cabinet.PickItem(
                            key = it.key, name = it.name, kind = it.kind, isNote = it.isNote,
                            isCabinet = it.drawerUid != null, isRoom = it.isRoom,
                        )
                    },
                    onOpen = { p ->
                        val item = byKey[p.key] ?: return@NoPanelList
                        val uid = item.metricUid
                        when {
                            uid != null && item.isNote -> { noPanelOpen = false; onOpenNote(uid) }
                            uid != null -> { noPanelOpen = false; onViewMetric(uid) }
                            else -> putHere(item)
                        }
                    },
                    onPut = { p -> byKey[p.key]?.let { putHere(it) } },
                    onArchive = { p -> byKey[p.key]?.metricUid?.let { archiveMetric(it) } },
                    onDelete = { p -> byKey[p.key]?.let { deleteFromNoPanel(it) } },
                )
            },
            confirmButton = { TextButton(onClick = { noPanelOpen = false }, modifier = Modifier.handCursor()) { EuLabel("Done") } },
        )
    }

    removeCabinetDoorAsk?.let { (s, pid, name) ->
        AlertDialog(
            onDismissRequest = { removeCabinetDoorAsk = null },
            title = { Text("Remove the cabinet door to \u201C$name\u201D?") },
            text = {
                Text(
                    "The cabinet is empty and this is its only door. Remove just the cabinet door and the cabinet stays, " +
                        "out of view until you put a door or window to it out again. Delete the cabinet too and it " +
                        "leaves every list.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    removeCabinetDoorAsk = null
                    removeDoorUndoable(s, pid, deleteCabinet = false)
                }, modifier = Modifier.handCursor()) { EuLabel("Remove cabinet door") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { removeCabinetDoorAsk = null }, modifier = Modifier.handCursor()) { EuLabel("Cancel") }
                    TextButton(onClick = {
                        removeCabinetDoorAsk = null
                        removeDoorUndoable(s, pid, deleteCabinet = true)
                    }, modifier = Modifier.handCursor()) { Text("Delete cabinet", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                }
            },
        )
    }

    // THE ASK before removing a DRAWER with things in it — the phone's
    // DrawerRemoveAsk, verbatim (Jim, 2026-11-09).
    drawerRemoveAsk?.let { (s, pid, nameCount) ->
        val (name, count) = nameCount
        AlertDialog(
            onDismissRequest = { drawerRemoveAsk = null },
            title = { Text("Remove \u201C$name\u201D?") },
            text = {
                Text(
                    "It holds $count thing${if (count == 1) "" else "s"}. Keep them and they go where the drawer was; " +
                        "remove them too and they can come back from the gear's Removed drawers.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    drawerRemoveAsk = null
                    com.eumeter.desktop.store.PanelOps.spillContents(s, pid)
                }, modifier = Modifier.handCursor()) { EuLabel("Keep contents") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { drawerRemoveAsk = null }, modifier = Modifier.handCursor()) { EuLabel("Cancel") }
                    TextButton(onClick = {
                        drawerRemoveAsk = null
                        removePanelAsking(s, pid, drawerAnswered = true)
                    }, modifier = Modifier.handCursor()) { Text("Remove all", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                }
            },
        )
    }
    // REMOVED PANELS: the record's shelf; Restore puts one back as it was.
    if (removedOpen) {
        if (removedPanels.isEmpty()) removedOpen = false
        AlertDialog(
            onDismissRequest = { removedOpen = false },
            title = { Text("Removed tiles") },
            text = { com.eumeter.ui.cabinet.RemovedPanelsList(items = removedPanels, onRestore = { com.eumeter.desktop.store.RemovedPanels.restore(store, it.id) }) },
            confirmButton = { TextButton(onClick = { removedOpen = false }, modifier = Modifier.handCursor()) { EuLabel("Done") } },
        )
    }

    drawerDrop?.let { ask ->
        AlertDialog(
            onDismissRequest = { drawerDrop = null },
            title = { Text("Into \u201C${ask.cabinetName}\u201D?") },
            text = {
                Text(
                    if (ask.doorInsideDrawer)
                        "Move ${ask.thingName} into the cabinet (it will show there, not here), " +
                            "or put it in this drawer beside the cabinet door, where it stays."
                    else
                        "Move ${ask.thingName} into the cabinet (it will show there, not here), " +
                            "or make a drawer here holding the cabinet door and ${ask.thingName}, so both stay in view.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    drawerDrop = null
                    // The drop as it always was: a single metric of any type
                    // is housed there; a drawer (compound), spacer or room
                    // door slides onto the surface, housing every metric it
                    // holds. Same record always (the store IS the record).
                    val pwm = allPanels.firstOrNull { it.panel.id == ask.panelId }
                    val single = pwm?.liveMetrics()?.singleOrNull()?.takeIf { pwm.childPanels.isEmpty() }
                    val metricUid = single?.let { metricUidById[it.id] }
                    if (metricUid != null) {
                        com.eumeter.desktop.store.CabinetOps.moveNoteToDrawer(contentStore, metricUid, ask.drawerUid)
                    } else if (pwm != null) {
                        com.eumeter.desktop.store.CabinetOps.housePanelInDrawer(
                            contentStore, ask.panelId, ask.drawerUid, pwm.liveMetrics().mapNotNull { metricUidById[it.id] },
                        )
                    }
                }) { EuLabel("Move in") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { drawerDrop = null }) { EuLabel("Cancel") }
                    TextButton(onClick = {
                        drawerDrop = null
                        // The phone's answer: a drawer WHERE THE DOOR STOOD,
                        // holding the door and the thing (newDrawerWith) — or,
                        // when the door already sits in a drawer, the thing
                        // joins that drawer.
                        // The phone's "Undo drawer" under it: the door and the thing back as they were.
                        val before = com.eumeter.desktop.store.PanelOps.rowsSnapshot(contentStore, listOf(ask.doorPanelId, ask.panelId))
                        val made = if (ask.doorInsideDrawer) {
                            if (com.eumeter.desktop.store.PanelOps.mergePanelInto(contentStore, ask.panelId, ask.doorPanelId)) null else return@TextButton
                        } else com.eumeter.desktop.store.PanelOps.newDrawerWith(contentStore, listOf(ask.doorPanelId, ask.panelId)) ?: return@TextButton
                        val anchorId = made ?: ask.doorPanelId
                        val box = com.eumeter.desktop.store.PanelOps.boxOf(contentStore, anchorId)
                        if (editMode && box != null) drawerUndo = AnchoredUndo("Undo drawer", box, below = true, anchorId = anchorId) {
                            com.eumeter.desktop.store.RemovedPanels.quietly(contentStore) {
                                com.eumeter.desktop.store.PanelOps.restoreRows(contentStore, before, drop = setOfNotNull(made))
                            }
                        }
                    }) { EuLabel(if (ask.doorInsideDrawer) "Into the drawer" else "Make a drawer") }
                }
            },
        )
    }

    roomDrop?.let { ask ->
        AddToRoomDialog(
            store = store,
            carried = ask.carried,
            roomUid = ask.roomUid,
            roomName = ask.roomName,
            roomDir = roomFolderFor(store, ask.roomUid),
            resolveRoomStore = onResolveRoomStore,
            onCompound = {
                // Join on the home grid — nothing enters the room. On a
                // bare door the DOOR nests into the dropped panel (nesting
                // into a door would hide it behind its own face); on a
                // door-holding compound the dropped panel joins it.
                if (ask.targetIsPureDoor) {
                    com.eumeter.desktop.store.PanelOps.mergePanelInto(
                        store, ask.doorPanelId, ask.carried.panelId,
                    )
                } else {
                    com.eumeter.desktop.store.PanelOps.mergePanelInto(
                        store, ask.carried.panelId, ask.doorPanelId,
                    )
                }
                roomDrop = null
            },
            onDone = { roomDrop = null },
            onDismiss = { roomDrop = null },
        )
    }

    confirmAdopt?.let { source ->
        val who = store.displayNameFor(source.optString("writerId"))
        ConfirmDialog(
            title = if (inRoom) "Use $who's arrangement of this room?"
                else "Import layout from $who?",
            body = if (inRoom) {
                "Replaces how YOU see this room. Nothing recorded changes, and " +
                    "$who's own view is untouched: a one-time copy, independent " +
                    "from here."
            } else {
                "Replaces this device's current arrangement with that device's. " +
                    "A one-time copy: the grids stay independent afterwards."
            },
            confirmLabel = if (inRoom) "Use it" else "Import",
            weighty = true,
            onDismiss = { confirmAdopt = null },
            onConfirm = {
                if (inRoom) roomStore!!.adoptRoomLayout(source) else store.adoptLayout(source)
                confirmAdopt = null
            },
        )
    }

    // The SAME overlay the phone opens on a hold. Releasing commits; Escape
    // (LocalDismissHandler) cancels without logging, matching back on mobile.
    slider?.let { s ->
        SliderOverlay(
            state = s,
            onChange = { v -> slider = s.copy(value = v) },
            onCancel = { slider = null },
            onCommit = {
                metricRow(s.metricId)?.let { row ->
                    val entry = if (s.isInteger) {
                        Ops.logEntry(contentStore, row, valueInt = com.eumeter.ui.panel.sliderOverlayWhole(s.value))
                    } else {
                        Ops.logEntry(contentStore, row, valueNumeric = com.eumeter.ui.panel.sliderOverlayNumeric(s.value))
                    }
                    registerCapture(
                        recent, contentStore, row, entry,
                        if (s.isInteger) com.eumeter.ui.panel.sliderOverlayWhole(s.value).toString()
                        else trimNum(com.eumeter.ui.panel.sliderOverlayNumeric(s.value)),
                    )
                }
                slider = null
            },
        )
    }

    manualEntry?.let { m ->
        ManualEntryOverlay(
            entry = m,
            onDismiss = { manualEntry = null },
            onCommit = { text ->
                val row = metricRow(m.metricId)
                if (row != null) {
                    if (m.isInteger) text.trim().toLongOrNull()?.let { v ->
                        registerCapture(
                            recent, contentStore, row,
                            Ops.logEntry(contentStore, row, valueInt = v), "$v",
                        )
                    }
                    else text.trim().toDoubleOrNull()?.let { v ->
                        registerCapture(
                            recent, contentStore, row,
                            Ops.logEntry(contentStore, row, valueNumeric = v), trimNum(v),
                        )
                    }
                }
                manualEntry = null
            },
        )
    }

    // Write-a-line entry for a string panel — hoisted out of the shared
    // panel's window dialog into the same tab-confined overlay.
    stringEntry?.let { s ->
        StringEntryOverlay(
            entry = s,
            onDismiss = { stringEntry = null },
            onCommit = { text ->
                metricRow(s.metricId)?.let { row ->
                    registerCapture(
                        recent, contentStore, row,
                        Ops.logEntry(contentStore, row, valueText = text),
                    )
                }
                stringEntry = null
            },
        )
    }
    }
    }  // LocalAltOpen
}

/** A pending "type the value in" capture, opened from a numeric panel. */
internal data class ManualEntry(
    val metricId: Long,
    val isInteger: Boolean,
    val unit: String,
    val current: String,
)

/** A pending "write a line" capture, opened from a string panel. */
internal data class StringEntry(
    val metricId: Long,
    val label: String,
)

// Savers for the tab-confined entry state: the workspace holder only keeps
// rememberSaveable state, and these must survive a tab switch (Jim: leave
// the pop-up open, flick to another tab, come back, finish the capture).
internal val AccessStackSaver = androidx.compose.runtime.saveable.listSaver<List<Long>, Long>(
    save = { it },
    restore = { it },
)
internal val ManualEntrySaver = androidx.compose.runtime.saveable.listSaver<ManualEntry?, Any>(
    save = { e -> if (e == null) emptyList() else listOf(e.metricId, e.isInteger, e.unit, e.current) },
    restore = { l ->
        if (l.isEmpty()) null
        else ManualEntry(l[0] as Long, l[1] as Boolean, l[2] as String, l[3] as String)
    },
)
internal val StringEntrySaver = androidx.compose.runtime.saveable.listSaver<StringEntry?, Any>(
    save = { e -> if (e == null) emptyList() else listOf(e.metricId, e.label) },
    restore = { l -> if (l.isEmpty()) null else StringEntry(l[0] as Long, l[1] as String) },
)

/**
 * Type a value straight in, as a tab-confined [TabOverlay].
 *
 * The phone offers this behind a hold because typing on glass is a chore;
 * on a machine with a keyboard it is often the fastest capture there is, so
 * the field takes focus immediately and Enter commits. Only a value this
 * metric can actually store may be committed — an integer metric silently
 * storing 2.7 would be a data bug, not a typo. The typed text is saveable:
 * a workspace switch and back keeps the draft.
 */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.ManualEntryOverlay(
    entry: ManualEntry,
    onDismiss: () -> Unit,
    onCommit: (String) -> Unit,
) {
    var text by androidx.compose.runtime.saveable.rememberSaveable(entry) {
        mutableStateOf(entry.current)
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(entry) { runCatching { focus.requestFocus() } }
    val valid = text.isBlank() || (
        if (entry.isInteger) text.trim().toLongOrNull() != null
        else text.trim().toDoubleOrNull() != null
    )
    val canCommit = text.isNotBlank() && valid
    TabOverlay(
        title = "Enter value",
        onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onDismiss, modifier = Modifier.handCursor()) { EuLabel("Cancel") }
            FilledTonalButton(
                onClick = { onCommit(text) },
                enabled = canCommit,
                modifier = Modifier.handCursor(),
            ) { EuLabel("Log") }
        },
    ) {
        com.eumeter.look.EuOutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            isError = !valid,
            supportingText = if (!valid) {
                { Text(if (entry.isInteger) "Whole number" else "Number") }
            } else if (entry.unit.isNotBlank()) {
                { Text(entry.unit) }
            } else null,
            modifier = Modifier
                .focusRequester(focus)
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && canCommit) {
                        onCommit(text); true
                    } else false
                },
        )
    }
}

/**
 * Write a line for a string metric — the shared panel's entry dialog,
 * hoisted into a tab-confined [TabOverlay]. Same field shape as the phone's
 * (multi-line, up to 4 lines); Save commits, and the draft survives a
 * workspace switch.
 */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.StringEntryOverlay(
    entry: StringEntry,
    onDismiss: () -> Unit,
    onCommit: (String) -> Unit,
) {
    var text by androidx.compose.runtime.saveable.rememberSaveable(entry) { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(entry) { runCatching { focus.requestFocus() } }
    val canCommit = text.isNotBlank()
    TabOverlay(
        title = entry.label,
        onDismiss = onDismiss,
        buttons = {
            TextButton(onClick = onDismiss, modifier = Modifier.handCursor()) { EuLabel("Cancel") }
            FilledTonalButton(
                onClick = { onCommit(text.trim()) },
                enabled = canCommit,
                modifier = Modifier.handCursor(),
            ) { EuLabel("Save") }
        },
    ) {
        com.eumeter.look.EuOutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = false,
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                // Multi-line: Enter makes a new line, Ctrl+Enter commits —
                // the desktop convention every composer here follows.
                .onCommitKey(enabled = canCommit) { onCommit(text.trim()) },
        )
    }
}

/**
 * One panel, drawn by the SHARED renderer.
 *
 * Everything the phone shows on a panel — its type's own control, the
 * two-slot colour, goal saturation, spacer fill, room banner — comes from
 * PanelCard. What is wired here is only what a capture MEANS on this
 * device: logging through the desktop's own store.
 */
@Composable
internal fun HomePanel(
    store: DesktopStore,
    pwm: PanelWithContent,
    doorInfo: Map<Long, com.eumeter.ui.model.RoomDoorInfo>,
    onEnterRoom: (roomId: Long) -> Unit = {},
    onOpenNote: (metricId: Long) -> Unit = {},
    /** A tap on a reminder panel: its manager, the set behind the door. */
    onOpenReminders: (metricId: Long) -> Unit = {},
    onViewRoomData: (roomId: Long) -> Unit = {},
    onSliderActivate: (metricId: Long, value: Float, min: Float, max: Float, isInteger: Boolean, unit: String) -> Unit =
        { _, _, _, _, _, _ -> },
    onManualEntry: (metricId: Long, isInteger: Boolean, unit: String, current: String) -> Unit =
        { _, _, _, _ -> },
    /** String panels ask the host for text — an in-tab overlay here, in
     *  place of the shared panel's own window-modal dialog. */
    onStringEntry: ((metricId: Long, label: String) -> Unit)? = null,
    onTakeSurvey: (surveyId: Long) -> Unit = {},
    /** Double-tap a panel to see that metric's history. */
    onViewMetric: (metricUid: String) -> Unit = {},
    /** Hold (or right-click): the pick-up gesture for add-to-room. */
    onLongPress: () -> Unit = {},
    /** Remove this panel — the host asks first when that would archive something. */
    onRemovePanel: (panelId: Long) -> Unit = { PanelOps.removePanel(store, it) },
    /** Tap on a compound's front face: quick access to its subpanels. */
    onCompoundTap: () -> Unit = {},
    /** The home strip's recent list — every capture made through this
     *  panel reports there, with Undo, like the phone's chips. */
    recent: com.eumeter.desktop.store.RecentActions? = null,
    /** Metrics to render with the just-logged flash (the phone's pulse). */
    recentlyLoggedMetricIds: Set<Long> = emptySet(),
    /** Drawer doors: enter the drawer's surface; names and counts for the tiles. */
    onEnterDrawer: (drawerUid: String) -> Unit = {},
    drawerInfo: Map<String, com.eumeter.ui.model.DrawerDoorInfo> = emptyMap(),
    modifier: Modifier = Modifier,
) {
    // The renderer wants live metrics only; archived ones took their panel
    // off the screen already (shared rule), and a partly-archived panel
    // shows just what is still live.
    val visible = remember(pwm) { pwm.copy(metrics = pwm.liveMetrics()) }

    /** Row for a metric id, so a capture can be stamped against its uid. */
    fun rowOf(metricId: Long): JSONObject? =
        store.rows(com.eumeter.desktop.model.T.METRICS)
            .firstOrNull { it.renderId == metricId }

    // NOTHING RECORDS IN A ROOM UNTIL A SESSION RUNS, as on the phone: the press asks for one instead (SessionGate)
    val gate = LocalSessionGate.current
    fun gated(act: () -> Unit) { if (com.eumeter.desktop.store.SessionsHere.gateOk(store)) act() else gate?.nudge(store) }

    PanelCard(
        panelWithMetrics = visible,
        allMetrics = visible.metrics,
        onCompoundTap = onCompoundTap,
        recentlyLoggedMetricIds = recentlyLoggedMetricIds,
        // Double-tapping a panel opens what it has recorded — the phone's own
        // second gesture on a panel, and the fastest route to a metric's shape.
        onViewMetric = { metricId ->
            rowOf(metricId)?.let { onViewMetric(it.optString("uid")) }
        },
        // ALARMS, deliberately partial — and honest about it.
        //
        // The panel already draws an alarm's schedule and its next ring from
        // shared code, and the armed switch is a config edit like any other,
        // so both work here. What desktop does NOT do is RING: that needs a
        // wake-capable scheduler and a notification surface, which is real
        // machinery for something a phone is simply better placed to do —
        // it is the device that is with you. The editor says so in as many
        // words rather than leaving a switch that quietly does nothing.
        //
        // Respond/dismiss/snooze stay unwired for the same reason: they are
        // answers to a ring that never happens here, and a button that
        // records a response to nothing would be worse than no button.
        onAlarmToggle = { metricId ->
            rowOf(metricId)?.let { metric ->
                val cfg = runCatching {
                    JSONObject(metric.optString("config").ifBlank { "{}" })
                }.getOrDefault(JSONObject())
                cfg.put("alarmsOn", !cfg.optBoolean("alarmsOn", true))
                store.editRow(com.eumeter.desktop.model.T.METRICS, metric.optString("uid")) {
                    put("config", cfg.toString())
                }
            }
        },
        // A click on the panel's time chip: move the alarm's time and arm
        // it — the same config edit the phone makes; an alarm still wearing
        // its automatic name ("Alarm 07:30") is renamed to follow. (The
        // hold and right-click are edit mode here, as on every panel.)
        onAlarmSetTime = { metricId, time ->
            rowOf(metricId)?.let { metric ->
                val config = metric.optString("config").ifBlank { null }
                com.eumeter.ui.time.configWithAlarmTime(config, time, arm = true)?.let { next ->
                    val name = metric.optString("name")
                    val renamed = if (com.eumeter.ui.time.isAutoAlarmName(name, config)) {
                        com.eumeter.desktop.store.Ops.freeMetricName(
                            store,
                            com.eumeter.ui.time.alarmAutoName(com.eumeter.ui.time.alarmFirstTime(next)),
                            exceptUid = metric.optString("uid"),
                        )
                    } else name
                    store.editRow(com.eumeter.desktop.model.T.METRICS, metric.optString("uid")) {
                        put("config", next)
                        put("name", renamed)
                    }
                }
            }
        },
        onToggleReminder = { metricId, index ->
            rowOf(metricId)?.let { metric ->
                com.eumeter.ui.panel.configWithReminderToggled(
                    metric.optString("config").ifBlank { null }, index,
                )?.let { next ->
                    store.editRow(com.eumeter.desktop.model.T.METRICS, metric.optString("uid")) {
                        put("config", next)
                    }
                }
            }
        },
        // THE PANEL'S CONTRACT (BooleanPanelContent, and the phone's
        // tapBoolean): the argument is the EXPLICIT value to log — split
        // halves pass false/true, a timestamped toggle passes its fixed
        // tapMeans value — and null means "toggle the latest". Negating it
        // as if it were "current" ran every split and timestamped tap
        // BACKWARDS on desktop, and a null toggle could only ever log true.
        onTapBoolean = { metricId, explicitValue -> gated {
            rowOf(metricId)?.let { row ->
                val next = explicitValue
                    ?: !(visible.latestEntries[metricId]?.valueBool ?: false)
                val entry = Ops.logEntry(store, row, valueBool = next)
                registerCapture(recent, store, row, entry, if (next) "\u2192 yes" else "\u2192 no")
            }
        } },
        // THE PHONE'S TAP PATH, whole: TapLog coalesces a 50ms burst into
        // ONE entry (so the strip's Undo takes the burst back at once —
        // the reason mobile joins them) and owns the accumulate-vs-running
        // rule: accumulate logs JUST the increment, running logs latest +
        // increment with latest re-read at commit.
        onTapIncrement = { metricId, current, increment -> gated {
            rowOf(metricId)?.let { row ->
                com.eumeter.desktop.store.TapLog.tapNumeric(store, row, current, increment) { entry, acc ->
                    registerCapture(recent, store, row, entry, "+" + trimNum(acc))
                }
            }
        } },
        onTapIncrementInt = { metricId, current, increment -> gated {
            rowOf(metricId)?.let { row ->
                com.eumeter.desktop.store.TapLog.tapInt(store, row, current, increment) { entry, acc ->
                    registerCapture(recent, store, row, entry, "+$acc")
                }
            }
        } },
        onLogString = { metricId, text -> gated {
            rowOf(metricId)?.let { row ->
                registerCapture(recent, store, row, Ops.logEntry(store, row, valueText = text))
            }
        } },
        onLogChoice = { metricId, choice -> gated {
            rowOf(metricId)?.let { row ->
                registerCapture(
                    recent, store, row,
                    Ops.logEntry(store, row, valueText = choice), "\u00b7 $choice",
                )
            }
        } },
        onSliderRelease = { metricId, value -> gated {
            rowOf(metricId)?.let { row ->
                registerCapture(
                    recent, store, row,
                    Ops.logEntry(store, row, valueNumeric = value), trimNum(value),
                )
            }
        } },
        onSliderReleaseInt = { metricId, value -> gated {
            rowOf(metricId)?.let { row ->
                registerCapture(
                    recent, store, row,
                    Ops.logEntry(store, row, valueInt = value), "$value",
                )
            }
        } },
        // Hold a numeric panel to open the value slider — the same gesture the
        // phone uses, reaching the same overlay. The dialect makes the timings
        // suit a mouse (PointerDialect.Mouse); the meaning is identical.
        onSliderActivate = { m, v, lo, hi, i, u -> gated { onSliderActivate(m, v, lo, hi, i, u) } },
        // Typing a value straight in. On a machine with a keyboard this is
        // often the FASTEST capture there is, so leaving it unwired cost the
        // desktop its most natural input.
        onManualEntry = { m, i, u, c -> gated { onManualEntry(m, i, u, c) } },
        onStringEntry = onStringEntry?.let { ask -> { m, l -> gated { ask(m, l) } } },
        // Rearranging YOUR grid. A layout is one device's own view — offered
        // to other devices, never imposed — so these change this desktop's
        // arrangement and leave the phone's untouched, exactly as the phone
        // rearranging leaves this one alone.
        onSizeChange = { colSpan, rowSpan ->
            PanelOps.resize(store, visible.panel.id, colSpan, rowSpan)
        },
        onMetricsChange = { metricIds ->
            // The layout travels between devices, where a numeric metric id
            // means nothing — so the link is written by uid as well.
            val uidOf = store.rows(com.eumeter.desktop.model.T.METRICS)
                .filter { it.isLive }
                .associate { it.optLong("id") to it.optString("uid") }
            PanelOps.setMetrics(
                store = store,
                panelId = visible.panel.id,
                metricUidsInOrder = metricIds.mapNotNull { uidOf[it] },
                idOfUid = uidOf.entries.associate { (id, uid) -> uid to id },
            )
        },
        onDisplayConfigChange = { cfg ->
            PanelOps.setDisplayConfig(store, visible.panel.id, cfg)
        },
        // Removing a panel is a DISPLAY decision: the metric and every entry
        // it ever recorded stay exactly where they are.
        onDelete = { onRemovePanel(visible.panel.id) },
        // The phone's wiring verbatim (logIntValue): durations are whole
        // seconds in valueInt.
        onLogDuration = { metricId, secs -> gated {
            rowOf(metricId)?.let { row ->
                registerCapture(
                    recent, store, row,
                    Ops.logEntry(store, row, valueInt = secs), "${secs}s",
                )
            }
        } },
        // A tap on a door ENTERS the room. Leaving this unwired is what
        // made doors inert, and routing it at the app level to the log is
        // what made them open a history instead of a room.
        onOpenRoom = onEnterRoom,
        // Double-tap a door opens the room's RECORD rather than entering it —
        // the phone's distinction between visiting a room and reading it.
        onViewRoomData = onViewRoomData,
        // A survey panel opens its survey to be taken — the whole reason the
        // panel exists, and inert on this device until now.
        onTakeSurvey = { id -> gated { onTakeSurvey(id) } },
        // Standing notes and to-do lists open their editor, as on the phone.
        onOpenNote = { id -> gated { onOpenNote(id) } },
        // A reminder panel opens its manager, as on the phone.
        onOpenReminders = { id -> gated { onOpenReminders(id) } },
        // Ticking a task from the panel is a real edit, not a shortcut to the
        // editor: flip the line in place and append the result as a new
        // version. Ancestry matters — without a parent this version would be a
        // chain root that no concurrent edit from the phone could merge with.
        onToggleTodo = { metricId, lineIndex -> gated {
            val metric = rowOf(metricId)
            val latest = visible.latestEntryOf(metricId)?.takeIf { !it.isReset }
            if (metric != null && latest != null) {
                val lines = latest.valueText.orEmpty().lines().toMutableList()
                val flipped = lines.getOrNull(lineIndex)?.let { toggleTaskLine(it) }
                if (flipped != null) {
                    lines[lineIndex] = flipped
                    Ops.appendStandingVersion(
                        store   = store,
                        metric  = metric,
                        text    = lines.joinToString("\n"),
                        parents = listOfNotNull(latest.uid),
                    )
                }
            }
        } },
        roomDoorInfo = { roomId -> doorInfo[roomId] },
        onOpenDrawer = onEnterDrawer,
        drawerDoorInfo = { uid -> drawerInfo[uid] },
        onLongPress = onLongPress,
        modifier = modifier,
    )
}

/** The offers list shown when a room has other people's arrangements but
 *  none of your own yet — choosing is the point, so it is not hidden in a
 *  menu at the moment you have nothing. */
@Composable
private fun RoomLayoutOffers(
    store: DesktopStore,
    roomStore: DesktopStore,
    others: List<JSONObject>,
) {
    var confirm by remember { mutableStateOf<JSONObject?>(null) }
    Column(Modifier.padding(16.dp)) {
        others.forEach { other ->
            FilledTonalButton(
                onClick = { confirm = other },
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Text(
                    "Use ${store.displayNameFor(other.optString("writerId"))}'s arrangement" +
                        " · ${showAt(other.optLong("updatedAt"), null)}",
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    confirm?.let { source ->
        ConfirmDialog(
            title = "Use ${store.displayNameFor(source.optString("writerId"))}'s arrangement?",
            body = "Sets how you see this room. Nothing recorded changes, and their " +
                "own view is untouched: a one-time copy, independent from here.",
            confirmLabel = "Use it",
            weighty = true,
            onDismiss = { confirm = null },
            onConfirm = { roomStore.adoptRoomLayout(source); confirm = null },
        )
    }
}

/**
 * The greeting follows the app's LOGICAL day: before the day-change time it
 * is still last night, so it never says "Good morning" at 2am.
 *
 * Ported from the phone verbatim, including that rule — the two should
 * greet you the same way at the same moment.
 */
internal fun timeAwareGreeting(dayChangeTime: String = "04:00"): String {
    val cal = java.util.Calendar.getInstance()
    val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
    val resetMin = dayChangeTime.split(":").let {
        (it.getOrNull(0)?.trim()?.toIntOrNull() ?: 4) * 60 +
            (it.getOrNull(1)?.trim()?.toIntOrNull() ?: 0)
    }
    val hour = nowMin / 60
    return when {
        nowMin < resetMin -> "Good night"
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        hour < 21 -> "Good evening"
        else -> "Good night"
    }
}

internal fun todayDateString(): String =
    java.text.SimpleDateFormat("EEEE yyyy/MM/dd", java.util.Locale.getDefault())
        .format(java.util.Date())

/**
 * The last few things recorded, newest first, each still undoable.
 *
 * Deliberately quiet: one line per capture, no surface of its own, and it
 * disappears entirely when there is nothing to say. It is an acknowledgement,
 * not a second Log — the Log is one click away and holds everything.
 */
@Composable
internal fun RecentActionsStrip(recent: com.eumeter.desktop.store.RecentActions) {
    val entries by recent.entries.collectAsState()
    var editing by remember {
        mutableStateOf<com.eumeter.desktop.store.RecentActions.Entry?>(null)
    }
    editing?.let { e ->
        RecentEditDialog(
            e,
            onSaved = { at, label -> recent.edited(e.id, at, label) },
            onDeleted = { if (e.uids.size == 1) recent.deleted(e.id) },
        ) { editing = null }
    }
    if (entries.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        entries.forEach { e ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    com.eumeter.look.EuClock.time(remember(e.shownAt) {
                        java.text.SimpleDateFormat("HH:mm").format(java.util.Date(e.shownAt))
                    }),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text(
                    if (e.undone) "${e.label} · undone" else "${e.label} · recorded",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (e.undone) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                // Undone lines keep their place but lose their buttons: the
                // record already says what happened, and a second press
                // would have nothing left to do.
                if (!e.undone) {
                    // EDIT, not just undo. Undo is the blunt answer ("that
                    // shouldn't be there"); most of the time what you
                    // actually want is to add the note or tag you meant to
                    // put on it, or fix the time. The phone offers both from
                    // its chip, and so should this.
                    androidx.compose.material3.TextButton(
                        onClick = { editing = e },
                        modifier = Modifier.handCursor(),
                    ) {
                        Text("Edit", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    androidx.compose.material3.TextButton(
                        onClick = { recent.undo(e.id) },
                        modifier = Modifier.handCursor(),
                    ) {
                        Text("Undo", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        androidx.compose.material3.TextButton(
            onClick = { recent.clear() },
            modifier = Modifier.handCursor(),
        ) {
            Text(
                "Clear",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}


/**
 * Edit a just-recorded capture, straight from the acknowledgement line.
 *
 * The same dialog the Log uses — value, note, tags, recorded time, delete —
 * because "I meant to tag that" should not require finding the entry again
 * in a list of everything.
 */
@Composable
private fun RecentEditDialog(
    e: com.eumeter.desktop.store.RecentActions.Entry,
    /** The row was saved: its recorded time now, and a fresh label when the
     *  score the label shows was changed. */
    onSaved: (recordedAt: Long?, label: String?) -> Unit,
    onDeleted: () -> Unit,
    onClose: () -> Unit,
) {
    val store = e.store
    val row = store.row(e.table, e.uid) ?: return onClose()
    val textField = when (e.table) {
        com.eumeter.desktop.model.T.PULSES, com.eumeter.desktop.model.T.ENTRIES -> "note"
        com.eumeter.desktop.model.T.NOTES, com.eumeter.desktop.model.T.AUDIO -> "text"
        else -> null
    }
    val pulseScore = if (e.table == com.eumeter.desktop.model.T.PULSES) {
        row.optInt("score")
    } else null
    EditCaptureDialog(
        knownTags = store.tags(),
        onCreateTag = { store.addTag(it) },
        title = e.label,
        textLabel = textField?.let { "note" },
        initialText = textField?.let { row.optString(it) } ?: "",
        initialTags = row.optString("tags"),
        valueLabel = if (pulseScore != null) "score (1–100)" else null,
        initialValue = pulseScore?.toString() ?: "",
        initialTimestamp = row.timestampMs.takeIf { it > 0L },
        tzOffsetMin = row.intOrNull("tzOffsetMin"),
        onDismiss = onClose,
        onDelete = { store.tombstone(e.table, e.uid); onDeleted(); onClose() },
        onSave = { text, tags, value, timestamp ->
            store.editRow(e.table, e.uid) {
                if (textField != null) {
                    when {
                        text.isNotBlank() -> put(textField, text)
                        // notes.text is REQUIRED — a blank note is a delete,
                        // not an empty field.
                        e.table != com.eumeter.desktop.model.T.NOTES ->
                            put(textField, org.json.JSONObject.NULL)
                    }
                }
                if (tags.isBlank()) put("tags", org.json.JSONObject.NULL)
                else put("tags", tags)
                if (pulseScore != null) {
                    value.trim().toIntOrNull()?.let { put("score", it.coerceIn(1, 100)) }
                }
                timestamp?.takeIf { it > 0L }?.let { put("timestamp", it) }
            }
            // The list shows the entry, not the row: tell it what changed,
            // or the line keeps the old time though the record moved.
            val newScore = if (pulseScore != null) value.trim().toIntOrNull()?.coerceIn(1, 100) else null
            val relabel = if (newScore != null && newScore != pulseScore && e.label.endsWith(" $pulseScore"))
                e.label.removeSuffix(" $pulseScore") + " $newScore" else null
            onSaved(timestamp?.takeIf { it > 0L }, relabel)
            onClose()
        },
    )
}

/** A panel dropped on a door (or a door-holding compound), pending the ask. */
/** One of the phone's anchored undos on the edit grid: its words, where it sits, and the taking back. */
private class AnchoredUndo(
    val label: String,
    val box: com.eumeter.ui.grid.GridEdit.Box,
    val below: Boolean,
    /** The panel it follows on the grid (its box looked up afresh); null: stays at [box]. */
    val anchorId: Long? = null,
    val run: () -> Unit,
)

private data class DrawerDropAsk(
    val panelId: Long,
    val drawerUid: String,
    val doorPanelId: Long,
    val cabinetName: String,
    val thingName: String,
    /** The target is a drawer holding the door, not the bare door. */
    val doorInsideDrawer: Boolean = false,
)

/**
 * The phone's HomeBackdrop: the picture under the grid, cropped to fill,
 * under a wash of the theme's background so the tiles still read. Decoded
 * once per file (downsampled to 2400 px like the phone) and kept while
 * composed; [shown] false draws nothing but keeps the bitmap.
 */
@Composable
internal fun HomeBackdrop(file: java.io.File, shown: Boolean) {
    val bitmap by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file.absolutePath) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val src = javax.imageio.ImageIO.read(file) ?: return@runCatching null
                val max = maxOf(src.width, src.height).coerceAtLeast(1)
                val scaled = if (max > 2_400) {
                    val k = 2_400f / max
                    val w = (src.width * k).toInt().coerceAtLeast(1)
                    val h = (src.height * k).toInt().coerceAtLeast(1)
                    java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB).also { out ->
                        val g = out.createGraphics()
                        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                        g.drawImage(src, 0, 0, w, h, null)
                        g.dispose()
                    }
                } else src
                scaled.toComposeImageBitmap()
            }.getOrNull()
        }
    }
    if (!shown) return
    bitmap?.let { bmp ->
        androidx.compose.foundation.Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.45f)))
    }
}

private data class RoomDropAsk(
    val carried: CarriedPanel,
    val doorPanelId: Long,
    val roomUid: String,
    val roomName: String,
    /** Bare door vs compound-with-door — decides the compound direction. */
    val targetIsPureDoor: Boolean,
)

/** The room id behind a panel: its own door config, or a nested door child's. */
private fun doorRoomIdIn(pwm: com.eumeter.ui.model.PanelWithContent): Long? {
    runCatching {
        org.json.JSONObject(pwm.panel.displayConfig)
            .optLong("roomDoorFor", -1L).takeIf { it > 0 }
    }.getOrNull()?.let { return it }
    pwm.childPanels.forEach { c -> doorRoomIdIn(c)?.let { return it } }
    return null
}

/** A panel by id, searching nested children too — the phone's findPanelAnywhere. */
private fun findPanelIn(
    panels: List<com.eumeter.ui.model.PanelWithContent>,
    id: Long,
): com.eumeter.ui.model.PanelWithContent? {
    panels.forEach { pwm ->
        if (pwm.panel.id == id) return pwm
        findPanelIn(pwm.childPanels, id)?.let { return it }
    }
    return null
}

/** One capture line for the strip: label + optional detail, coalescing by
 *  metric so a burst shares one Undo (the phone's chip rule). */
internal fun registerCapture(
    recent: com.eumeter.desktop.store.RecentActions?,
    store: DesktopStore,
    metricRow: org.json.JSONObject,
    entry: org.json.JSONObject,
    detail: String? = null,
) {
    com.eumeter.desktop.store.CaptureFlash.flash(metricRow.optString("uid"))
    recent?.add(
        com.eumeter.desktop.store.TapLog.labelOf(metricRow) +
            (detail?.let { " $it" } ?: ""),
        com.eumeter.desktop.model.T.ENTRIES,
        entry.optString("uid"),
        store,
        coalesceKey = "m:" + metricRow.optString("uid"),
    )
}

internal fun trimNum(v: Double): String =
    if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()


/** Every device's folder lists, from the eumeter folder (where eufiles writes them). */
private fun desktopFileCatalog(): com.eumeter.ui.files.core.Catalog {
    val root = com.eumeter.desktop.store.Prefs.folderPath?.let { java.io.File(it) }?.takeIf { it.isDirectory }
        ?: return com.eumeter.ui.files.core.Catalog(emptyList())
    val access = object : com.eumeter.ui.files.core.RecordAccess {
        override fun open(rel: String) = java.io.File(root, rel).takeIf { it.isFile }?.inputStream()
        override fun list(rel: String) = java.io.File(root, rel).listFiles()?.map {
            com.eumeter.ui.files.core.RecordAccess.Child(it.name, it.isDirectory, it.length(), it.lastModified()) }
    }
    return com.eumeter.ui.files.core.Catalog(runCatching { com.eumeter.ui.files.core.RecordView.inventories(access) }.getOrDefault(emptyList()))
}

/** A linked folder's file goes to eufiles (it opens it here, offers the backup copy, or says which device has it). */
private fun openInEufilesDesktop(deviceId: String, folderUid: String, path: String) {
    val bin = com.eumeter.desk.FamilyOpen.program("eufiles")
    if (bin == null) { java.awt.Toolkit.getDefaultToolkit().beep(); return }
    runCatching { ProcessBuilder(bin.absolutePath, "--place=$deviceId:$folderUid:$path").start() }
}

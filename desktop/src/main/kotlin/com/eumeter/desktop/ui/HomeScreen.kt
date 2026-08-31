package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.focusable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.PanelOps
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
import androidx.compose.material3.Button
import com.eumeter.ui.grid.PageIndicatorDots
import com.eumeter.ui.grid.PanelGridItem
import com.eumeter.ui.grid.PanelGridLayout
import org.json.JSONObject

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
    /** Running timers, and the controls that drive them. */
    timerStates: Map<Long, com.eumeter.ui.model.TimerState> = emptyMap(),
    onTimerStart: (metricId: Long, targetMs: Long?) -> Unit = { _, _ -> },
    onTimerStop: (metricId: Long) -> Unit = {},
    onTimerCancel: (metricId: Long) -> Unit = {},
    onTimerTap: (metricId: Long) -> Unit = {},
    /** Open one metric's history. */
    onViewMetric: (metricUid: String) -> Unit = {},
    /** Open Settings — the rail has a tab for it, but the phone puts a gear
     *  in this row and the two should not disagree about where it is. */
    onOpenSettings: () -> Unit = {},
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
    /** What was just recorded, so the grid can acknowledge it and offer
     *  the way back out. Null = nothing to show. */
    recent: com.eumeter.desktop.store.RecentActions? = null,
    /** Open (or reuse) the STORE of a room this grid shows a door to —
     *  the add-to-room flow writes the window/move into that room's own
     *  arrangement without navigating into it. */
    onResolveRoomStore: (roomUid: String, roomName: String) -> DesktopStore? = { _, _ -> null },
) {
    val inRoom = roomStore != null
    // Hold-to-slide and type-a-value both open over the whole surface, so
    // their state lives here rather than inside a panel: a panel that owned
    // it would be unmounted by the very recomposition its own capture causes.
    var slider by remember { mutableStateOf<SliderState?>(null) }
    var manualEntry by remember { mutableStateOf<ManualEntry?>(null) }
    // EDIT MODE — the phone's, in the mouse dialect (EditGridPane). Hold
    // or right-click a panel to enter; drag to move, bump, compound, drop
    // on a door for the informed add-to-room flow, corner-resize, ✕
    // remove; Esc / Done / dead-space tap leaves.
    var editMode by remember(inRoom) { mutableStateOf(false) }
    /** A drop on a door, awaiting the informed flow. */
    var roomDrop by remember { mutableStateOf<RoomDropAsk?>(null) }
    /** A shared room's door about to be removed: (panelId, roomName). */
    var doorRemoveAsk by remember { mutableStateOf<Pair<Long, String>?>(null) }
    com.eumeter.ui.LocalDismissHandler.current.Register(editMode || roomDrop != null) {
        if (roomDrop != null) roomDrop = null else editMode = false
    }
    val own = if (inRoom) roomStore!!.ownRoomLayout() else store.ownLayout()
    val others = if (inRoom) roomStore!!.otherRoomLayouts() else store.otherLayouts()
    // Only auto-adopt when every offer is one of YOUR OWN devices.
    val ownWriters = remember(others.size) {
        store.rows("writers")
            .filter { it.optString("userUid").isNotBlank() && it.optString("userUid") == store.userUid }
            .map { it.optString("writerId") }.toSet()
    }
    val allOffersAreMine = others.isNotEmpty() &&
        (!inRoom || others.all { it.optString("writerId") in ownWriters })

    LaunchedEffect(own == null, others.size, allOffersAreMine) {
        if (own == null && allOffersAreMine) {
            if (inRoom) roomStore!!.adoptRoomLayout(others.first()) else store.adoptLayout(others.first())
        }
    }
    if (own == null) {
        EmptyHint(
            when {
                others.isEmpty() && inRoom ->
                    "No arrangement for this room yet — arrange it on your phone and sync, " +
                        "or take a copy of someone else's from “Layout ▾”."
                others.isEmpty() ->
                    "No layout in the folder yet — arrange the home screen on your phone and run a backup."
                !allOffersAreMine ->
                    "Others have arranged this room. Take a copy of one from “Layout ▾” — " +
                        "or arrange it yourself; layouts are personal and drift freely."
                else -> "adopting your layout…"
            },
        )
        if (own == null && !allOffersAreMine && others.isNotEmpty()) {
            RoomLayoutOffers(store, roomStore!!, others)
        }
        return
    }

    val adapter = remember(store, roomStore) { HomeAdapter(roomStore ?: store) }
    // Observe the store's revision HERE, where the panels are actually built.
    // A parent that merely reads the revision does not make this recompute —
    // Compose re-runs the function that read the state, and that has to be
    // this one, or a logged value never repaints its panel.
    val contentStore = roomStore ?: store
    val revision by contentStore.revision.collectAsState()
    val allPanels = remember(revision, own) { adapter.panels(own) }
    val doorInfo = remember(revision) { adapter.roomDoorInfo() }
    val roomUidById = remember(revision) { adapter.roomUidById() }
    val metricUidById = remember(revision) { adapter.metricUidById() }

    // Surface, visibility and pages are the SHARED rules' answers — asking
    // them again here is exactly how this screen drifted from the phone.
    // Inside a room, the panels come from THAT ROOM'S record, where they
    // carry the room's own id — filtering for roomId == null there found
    // nothing, which is why using a room arrangement did nothing at all.
    val surfaceRoomId = if (inRoom) {
        roomStore!!.rows(com.eumeter.desktop.model.T.ROOMS)
            .firstOrNull { it.optString("uid") == roomStore.roomUid }
            ?.lngOrNull("id")
    } else null
    val surfacePanels = allPanels.onSurface(roomId = surfaceRoomId)
    val pages = pagesOf(surfacePanels)

    var preferredPage by remember(own.optLong("updatedAt")) { mutableStateOf(0) }
    val page = resolvePage(pages, preferredPage)
    var layoutMenu by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var confirmAdopt by remember { mutableStateOf<JSONObject?>(null) }

    // The strip's + and gear act on THIS screen. Raised there, handled here.
    androidx.compose.runtime.LaunchedEffect(openNewMetric) {
        if (openNewMetric) { creating = true; onNewMetricHandled() }
    }
    androidx.compose.runtime.LaunchedEffect(openLayoutMenu) {
        if (openLayoutMenu) { layoutMenu = true; onLayoutMenuHandled() }
    }

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
        // JUST THE PAGE DOTS. The +, sync and gear used to sit at the end of
        // this line, which meant the sync circle appeared TWICE on screen —
        // once here and once in the greeting strip above — and gave the home
        // area two rows of chrome where the phone has one. They now live in
        // the greeting strip beside the sync that was already there.
        //
        // With nothing but dots left, this row only needs their height, and
        // on a single-page grid it collapses away entirely rather than
        // holding a band of empty space above every panel.
        if (pages.size > 1) {
            Box(Modifier.fillMaxWidth().height(22.dp)) {
                PageIndicatorDots(
                    pages = pages,
                    currentPage = page,
                    onSelect = { preferredPage = it },
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        } else {
            Spacer(Modifier.height(4.dp))
        }
        // WHAT JUST HAPPENED. The phone answers this with an undo chip that
        // fades after four seconds; a desktop window is large and often left
        // alone, so something that disappears while you look elsewhere is
        // worse than useless. A short standing list says the same thing and
        // stays put — and each line still offers the way back out.
        recent?.let { RecentActionsStrip(it) }
        // The gear's menu, anchored where the strip's gear is — top right.
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.align(Alignment.TopEnd)) {
                DropdownMenu(expanded = layoutMenu, onDismissRequest = { layoutMenu = false }) {
                    others.forEach { other ->
                        DropdownMenuItem(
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
                                        " · ${formatAt(other.optLong("updatedAt"), null)}",
                                )
                            },
                            onClick = { layoutMenu = false; confirmAdopt = other },
                        )
                    }
                    if (others.isEmpty()) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (inRoom) "Nobody else has arranged this room yet"
                                    else "No other device layouts yet",
                                )
                            },
                            onClick = {},
                        )
                    }
                    androidx.compose.material3.HorizontalDivider()
                    // Settings itself, last — the gear must still be the way
                    // to Settings, or moving it here would have taken a door
                    // away rather than tidying one.
                    DropdownMenuItem(
                        text = { Text("Settings") },
                        onClick = { layoutMenu = false; onOpenSettings() },
                    )
                }
            }
        }
        if (creating) {
            NewMetricDialog(
                onDismiss = { creating = false },
                onCreate = { name, type, unit ->
                    Ops.createMetric(contentStore, name, type, unit)
                    creating = false
                },
            )
        }

        PageArrowKeys(enabled = pages.size > 1) { direction ->
            val i = pages.indexOf(page)
            pages.getOrNull(i + direction)?.let { preferredPage = it }
        }

        val gridScroll = rememberScrollState()
        // ARROW KEYS SCROLL THE GRID. On a desktop the keyboard is right
        // there, and a page that only moves by wheel or drag feels broken.
        // Up/Down step, Page Up/Down jump, Home/End go to the ends.
        val gridFocus = remember { androidx.compose.ui.focus.FocusRequester() }
        val gridScope = rememberCoroutineScope()
        LaunchedEffect(Unit) { runCatching { gridFocus.requestFocus() } }
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(gridFocus)
                    .focusable()
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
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
                    .pageSwipe(
                        enabled = pages.size > 1,
                        onFlip = { direction ->
                            val i = pages.indexOf(page)
                            pages.getOrNull(i + direction)?.let { preferredPage = it }
                        },
                    )
                    .verticalScroll(gridScroll)
                    .padding(end = 12.dp),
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
                    EditGridPane(
                        store = contentStore,
                        panels = pagePanels,
                        labels = pagePanels.associate { pwm ->
                            val name = pwm.liveMetrics().firstOrNull()?.label()
                                ?: runCatching {
                                    org.json.JSONObject(pwm.panel.displayConfig)
                                        .optString("panelName", "")
                                }.getOrDefault("").ifBlank { null }
                            pwm.panel.id to (name ?: "")
                        },
                        doorRooms = pagePanels.mapNotNull { pwm ->
                            // The panel's own door, or a nested door child's —
                            // a compound holding a door offers its room too.
                            val roomId = doorRoomIdIn(pwm) ?: return@mapNotNull null
                            val uid = roomUidById[roomId] ?: return@mapNotNull null
                            pwm.panel.id to (uid to (doorInfo[roomId]?.name ?: "room"))
                        }.toMap(),
                        carriedFor = carriedFor@{ pid ->
                            val pwm = pagePanels.firstOrNull { it.panel.id == pid }
                                ?: return@carriedFor null
                            val uids = pwm.liveMetrics().mapNotNull { metricUidById[it.id] }
                            // A compound holding only child panels still has a
                            // real compound option — carry it with no metrics.
                            if (uids.isEmpty() && pwm.childPanels.isEmpty()) return@carriedFor null
                            CarriedPanel(
                                panelId = pid,
                                label = pwm.liveMetrics().firstOrNull()?.label() ?: "panel",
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
                            com.eumeter.desktop.store.PanelOps.setPage(
                                contentStore, pid, (page + dir).coerceAtLeast(0),
                            )
                        },
                        onRemove = onRemove@{ pid ->
                            // Removing a SHARED room's door is never a silent
                            // act — the phone prompts, so this does too.
                            val pwm = pagePanels.firstOrNull { it.panel.id == pid }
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
                                        return@onRemove
                                    }
                                }
                            }
                            com.eumeter.desktop.store.PanelOps.removePanel(contentStore, pid)
                        },
                        onDetachChild = { childId ->
                            com.eumeter.desktop.store.PanelOps.detachChild(contentStore, childId)
                        },
                        onExtractMetric = { pid, metricId ->
                            metricUidById[metricId]?.let { uid ->
                                com.eumeter.desktop.store.PanelOps.splitMetricOut(contentStore, pid, uid)
                            }
                        },
                        onExit = { editMode = false },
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
                PanelGridLayout(
                    items = surfacePanels.onPage(shownPage).map { pwm ->
                        PanelGridItem(
                            panel = pwm.panel,
                            content = {
                                HomePanel(
                                    store = contentStore,
                                    pwm = pwm,
                                    doorInfo = doorInfo,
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
                                    onViewRoomData = { roomId ->
                                        roomUidById[roomId]?.let(onViewRoomData)
                                    },
                                    onSliderActivate = { metricId, value, min, max, isInteger, unit ->
                                        slider = SliderState(metricId, value, min, max, isInteger, unit)
                                    },
                                    onManualEntry = { metricId, isInteger, unit, current ->
                                        manualEntry = ManualEntry(metricId, isInteger, unit, current)
                                    },
                                    onTakeSurvey = onTakeSurvey,
                                    timerStates = timerStates,
                                    onTimerStart = onTimerStart,
                                    onTimerStop = onTimerStop,
                                    onTimerCancel = onTimerCancel,
                                    onTimerTap = onTimerTap,
                                    onViewMetric = onViewMetric,
                                )
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                }
                }
            }
            androidx.compose.foundation.VerticalScrollbar(
                androidx.compose.foundation.rememberScrollbarAdapter(gridScroll),
                Modifier.align(Alignment.CenterEnd),
            )
        }
    }

    doorRemoveAsk?.let { (pid, name) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { doorRemoveAsk = null },
            title = { Text("Remove the door to \u201c$name\u201d?") },
            text = {
                Text(
                    "This room is shared. Removing the door only tidies " +
                        "YOUR grid — you stay in the room and keep syncing " +
                        "it; the door tile just leaves this layout.",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        com.eumeter.desktop.store.PanelOps.removePanel(store, pid)
                        doorRemoveAsk = null
                    },
                    modifier = Modifier.handCursor(),
                ) { Text("Remove the door") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { doorRemoveAsk = null },
                    modifier = Modifier.handCursor(),
                ) { Text("Cancel") }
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
                    "$who's own view is untouched — a one-time copy, independent " +
                    "from here."
            } else {
                "Replaces this device's current arrangement with that device's. " +
                    "A one-time copy — the grids stay independent afterwards."
            },
            confirmLabel = if (inRoom) "Use it" else "Import",
            onDismiss = { confirmAdopt = null },
            onConfirm = {
                if (inRoom) roomStore!!.adoptRoomLayout(source) else store.adoptLayout(source)
                confirmAdopt = null
            },
        )
    }

    /** Metric row for an id — the capture is stamped against its uid. */
    fun metricRow(metricId: Long): JSONObject? =
        contentStore.rows(com.eumeter.desktop.model.T.METRICS)
            .firstOrNull { it.optLong("id") == metricId }

    // The SAME overlay the phone opens on a hold. Releasing commits; Escape
    // (LocalDismissHandler) cancels without logging, matching back on mobile.
    slider?.let { s ->
        SliderOverlay(
            state = s,
            onChange = { v -> slider = s.copy(value = v) },
            onCancel = { slider = null },
            onCommit = {
                metricRow(s.metricId)?.let { row ->
                    if (s.isInteger) Ops.logEntry(contentStore, row, valueInt = s.value.toLong())
                    else Ops.logEntry(contentStore, row, valueNumeric = s.value.toDouble())
                }
                slider = null
            },
        )
    }

    manualEntry?.let { m ->
        ManualEntryDialog(
            entry = m,
            onDismiss = { manualEntry = null },
            onCommit = { text ->
                val row = metricRow(m.metricId)
                if (row != null) {
                    if (m.isInteger) text.trim().toLongOrNull()
                        ?.let { Ops.logEntry(contentStore, row, valueInt = it) }
                    else text.trim().toDoubleOrNull()
                        ?.let { Ops.logEntry(contentStore, row, valueNumeric = it) }
                }
                manualEntry = null
            },
        )
    }
}

/** A pending "type the value in" capture, opened from a numeric panel. */
internal data class ManualEntry(
    val metricId: Long,
    val isInteger: Boolean,
    val unit: String,
    val current: String,
)

/**
 * Type a value straight in.
 *
 * The phone offers this behind a hold because typing on glass is a chore;
 * on a machine with a keyboard it is often the fastest capture there is, so
 * the field takes focus immediately and Enter commits.
 */
@Composable
internal fun ManualEntryDialog(
    entry: ManualEntry,
    onDismiss: () -> Unit,
    onCommit: (String) -> Unit,
) {
    var text by remember(entry) { mutableStateOf(entry.current) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(entry) { runCatching { focus.requestFocus() } }

    // Only a value this metric can actually store may be committed — an
    // integer metric silently storing 2.7 would be a data bug, not a typo.
    val valid = text.isBlank() || (
        if (entry.isInteger) text.trim().toLongOrNull() != null
        else text.trim().toDoubleOrNull() != null
    )
    val canCommit = text.isNotBlank() && valid

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter value") },
        text = {
            OutlinedTextField(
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
        },
        confirmButton = {
            Button(onClick = { onCommit(text) }, enabled = canCommit) { Text("Log") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
    onViewRoomData: (roomId: Long) -> Unit = {},
    onSliderActivate: (metricId: Long, value: Float, min: Float, max: Float, isInteger: Boolean, unit: String) -> Unit =
        { _, _, _, _, _, _ -> },
    onManualEntry: (metricId: Long, isInteger: Boolean, unit: String, current: String) -> Unit =
        { _, _, _, _ -> },
    onTakeSurvey: (surveyId: Long) -> Unit = {},
    timerStates: Map<Long, com.eumeter.ui.model.TimerState> = emptyMap(),
    onTimerStart: (metricId: Long, targetMs: Long?) -> Unit = { _, _ -> },
    onTimerStop: (metricId: Long) -> Unit = {},
    onTimerCancel: (metricId: Long) -> Unit = {},
    onTimerTap: (metricId: Long) -> Unit = {},
    /** Double-tap a panel to see that metric's history. */
    onViewMetric: (metricUid: String) -> Unit = {},
    /** Hold (or right-click): the pick-up gesture for add-to-room. */
    onLongPress: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // The renderer wants live metrics only; archived ones took their panel
    // off the screen already (shared rule), and a partly-archived panel
    // shows just what is still live.
    val visible = remember(pwm) { pwm.copy(metrics = pwm.liveMetrics()) }

    /** Row for a metric id, so a capture can be stamped against its uid. */
    fun rowOf(metricId: Long): JSONObject? =
        store.rows(com.eumeter.desktop.model.T.METRICS)
            .firstOrNull { it.optLong("id") == metricId }

    PanelCard(
        panelWithMetrics = visible,
        allMetrics = visible.metrics,
        // Timers and stopwatches — the same panel controls the phone draws,
        // now actually attached to something that runs.
        timerStates = timerStates,
        onTimerStart = onTimerStart,
        onTimerStop = onTimerStop,
        onTimerCancel = onTimerCancel,
        onTimerTap = onTimerTap,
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
        onTapBoolean = { metricId, current ->
            rowOf(metricId)?.let { Ops.logEntry(store, it, valueBool = !(current ?: false)) }
        },
        onTapIncrement = { metricId, current, increment ->
            rowOf(metricId)?.let {
                Ops.logEntry(store, it, valueNumeric = (current ?: 0.0) + increment)
            }
        },
        onTapIncrementInt = { metricId, current, increment ->
            rowOf(metricId)?.let { Ops.logEntry(store, it, valueInt = (current ?: 0L) + increment) }
        },
        onLogString = { metricId, text ->
            rowOf(metricId)?.let { Ops.logEntry(store, it, valueText = text) }
        },
        onLogChoice = { metricId, choice ->
            rowOf(metricId)?.let { Ops.logEntry(store, it, valueText = choice) }
        },
        onSliderRelease = { metricId, value ->
            rowOf(metricId)?.let { Ops.logEntry(store, it, valueNumeric = value) }
        },
        onSliderReleaseInt = { metricId, value ->
            rowOf(metricId)?.let { Ops.logEntry(store, it, valueInt = value) }
        },
        // Hold a numeric panel to open the value slider — the same gesture the
        // phone uses, reaching the same overlay. The dialect makes the timings
        // suit a mouse (PointerDialect.Mouse); the meaning is identical.
        onSliderActivate = onSliderActivate,
        // Typing a value straight in. On a machine with a keyboard this is
        // often the FASTEST capture there is, so leaving it unwired cost the
        // desktop its most natural input.
        onManualEntry = onManualEntry,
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
        onDelete = { PanelOps.removePanel(store, visible.panel.id) },
        onLogDuration = { metricId, secs ->
            rowOf(metricId)?.let { Ops.logEntry(store, it, valueNumeric = secs.toDouble()) }
        },
        // A tap on a door ENTERS the room. Leaving this unwired is what
        // made doors inert, and routing it at the app level to the log is
        // what made them open a history instead of a room.
        onOpenRoom = onEnterRoom,
        // Double-tap a door opens the room's RECORD rather than entering it —
        // the phone's distinction between visiting a room and reading it.
        onViewRoomData = onViewRoomData,
        // A survey panel opens its survey to be taken — the whole reason the
        // panel exists, and inert on this device until now.
        onTakeSurvey = onTakeSurvey,
        // Standing notes and to-do lists open their editor, as on the phone.
        onOpenNote = onOpenNote,
        // Ticking a task from the panel is a real edit, not a shortcut to the
        // editor: flip the line in place and append the result as a new
        // version. Ancestry matters — without a parent this version would be a
        // chain root that no concurrent edit from the phone could merge with.
        onToggleTodo = { metricId, lineIndex ->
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
        },
        roomDoorInfo = { roomId -> doorInfo[roomId] },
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
            OutlinedButton(
                onClick = { confirm = other },
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Text(
                    "Use ${store.displayNameFor(other.optString("writerId"))}'s arrangement" +
                        " · ${formatAt(other.optLong("updatedAt"), null)}",
                )
            }
        }
    }
    confirm?.let { source ->
        ConfirmDialog(
            title = "Use ${store.displayNameFor(source.optString("writerId"))}'s arrangement?",
            body = "Sets how you see this room. Nothing recorded changes, and their " +
                "own view is untouched — a one-time copy, independent from here.",
            confirmLabel = "Use it",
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
    java.text.SimpleDateFormat("EEEE d MMMM", java.util.Locale.getDefault())
        .format(java.util.Date())

/**
 * Make a metric: a name and how it is captured.
 *
 * Only the two things a metric cannot exist without. Everything else —
 * goals, colours, periods, panels — is configured where it is explained,
 * rather than turned into a wizard here that would be a second, diverging
 * way to define the same thing.
 */
@Composable
private fun NewMetricDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, inputType: String, unit: String?) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("NUMERIC") }
    val types = listOf(
        "NUMERIC" to "Number",
        "INTEGER" to "Whole number",
        "BOOLEAN" to "Yes / No",
        "STRING" to "Text",
        "MULTIPLE_CHOICE" to "Multiple choice",
        "NOTE" to "Standing note",
        "TODO" to "To-do list",
        "DURATION" to "Duration",
    )
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New metric") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                androidx.compose.material3.OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "how it is captured",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                ) {
                    items(types, key = { it.first }) { (value, label) ->
                        FilterChip(
                            selected = type == value,
                            onClick = { type = value },
                            label = { Text(label) },
                        )
                    }
                }
                if (type == "NUMERIC" || type == "INTEGER" || type == "DURATION") {
                    Spacer(Modifier.height(10.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("unit (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onCreate(name.trim(), type, unit.ifBlank { null }) },
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}


/**
 * The last few things recorded, newest first, each still undoable.
 *
 * Deliberately quiet: one line per capture, no surface of its own, and it
 * disappears entirely when there is nothing to say. It is an acknowledgement,
 * not a second Log — the Log is one click away and holds everything.
 */
@Composable
private fun RecentActionsStrip(recent: com.eumeter.desktop.store.RecentActions) {
    val entries by recent.entries.collectAsState()
    var editing by remember {
        mutableStateOf<com.eumeter.desktop.store.RecentActions.Entry?>(null)
    }
    editing?.let { e ->
        RecentEditDialog(e) { editing = null }
    }
    if (entries.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        entries.forEach { e ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (e.undone) "${e.label} — undone" else "${e.label} · recorded",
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
                        Text("Edit", style = MaterialTheme.typography.labelSmall)
                    }
                    androidx.compose.material3.TextButton(
                        onClick = { recent.undo(e.id) },
                        modifier = Modifier.handCursor(),
                    ) {
                        Text("Undo", style = MaterialTheme.typography.labelSmall)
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
        onDelete = { store.tombstone(e.table, e.uid); onClose() },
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
            onClose()
        },
    )
}

/** A panel dropped on a door (or a door-holding compound), pending the ask. */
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

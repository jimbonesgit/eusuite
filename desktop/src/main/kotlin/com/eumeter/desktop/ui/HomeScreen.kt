package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.liveMetrics
import com.eumeter.ui.model.onPage
import com.eumeter.ui.model.onSurface
import com.eumeter.ui.model.pagesOf
import com.eumeter.ui.model.resolvePage
import com.eumeter.ui.panel.PanelCard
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
) {
    val inRoom = roomStore != null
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
    var confirmAdopt by remember { mutableStateOf<JSONObject?>(null) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        // ONE thin header line. Page dots centre it; the layout control is a
        // small icon at the end, because it is reached rarely and a labelled
        // button in its own row was a band of dead space above every panel.
        // (The dots were also being drawn twice — once here, once below.)
        Box(Modifier.fillMaxWidth().height(28.dp)) {
            if (pages.size > 1) {
                PageIndicatorDots(
                    pages = pages,
                    currentPage = page,
                    onSelect = { preferredPage = it },
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            Box(Modifier.align(Alignment.CenterEnd)) {
                IconButton(
                    onClick = { layoutMenu = true },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        Icons.Outlined.MoreVert,
                        contentDescription = "Layout",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(expanded = layoutMenu, onDismissRequest = { layoutMenu = false }) {
                    others.forEach { other ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Import from ${store.displayNameFor(other.optString("writerId"))}" +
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
                }
            }
        }

        PageArrowKeys(enabled = pages.size > 1) { direction ->
            val i = pages.indexOf(page)
            pages.getOrNull(i + direction)?.let { preferredPage = it }
        }

        val gridScroll = rememberScrollState()
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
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
                PanelGridLayout(
                    items = surfacePanels.onPage(page).map { pwm ->
                        PanelGridItem(
                            panel = pwm.panel,
                            content = {
                                HomePanel(
                                    store = contentStore,
                                    pwm = pwm,
                                    doorInfo = doorInfo,
                                    onEnterRoom = { roomId ->
                                        val uid = roomUidById[roomId] ?: return@HomePanel
                                        onEnterRoom(uid, doorInfo[roomId]?.name ?: "room")
                                    },
                                    onOpenNote = { metricId ->
                                        metricUidById[metricId]?.let(onOpenNote)
                                    },
                                )
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            androidx.compose.foundation.VerticalScrollbar(
                androidx.compose.foundation.rememberScrollbarAdapter(gridScroll),
                Modifier.align(Alignment.CenterEnd),
            )
        }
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
        // Editing the grid stays on the phone for now: this build renders and
        // records, it does not rearrange. Wiring these to no-ops is honest —
        // a half-working drag would be worse than none.
        onSliderActivate = { _, _, _, _, _, _ -> },
        onSizeChange = { _, _ -> },
        onMetricsChange = {},
        onDisplayConfigChange = {},
        onDelete = {},
        onLogDuration = { metricId, secs ->
            rowOf(metricId)?.let { Ops.logEntry(store, it, valueNumeric = secs.toDouble()) }
        },
        // A tap on a door ENTERS the room. Leaving this unwired is what
        // made doors inert, and routing it at the app level to the log is
        // what made them open a history instead of a room.
        onOpenRoom = onEnterRoom,
        onViewRoomData = { },
        // Standing notes and to-do lists open their editor, as on the phone.
        onOpenNote = onOpenNote,
        onToggleTodo = { metricId, _ -> onOpenNote(metricId) },
        roomDoorInfo = { roomId -> doorInfo[roomId] },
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

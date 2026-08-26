package com.eumeter.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.DesktopStore
import org.json.JSONObject

private const val GRID_COLUMNS = 8

private data class PanelInfo(
    val id: Long,
    val col: Int,
    val row: Int,
    val colSpan: Int,
    val rowSpan: Int,
    val page: Int,
    val parentId: Long?,
    val name: String?,
    val isSpacer: Boolean,
    val doorRoomUid: String?,
    val roomUid: String?,
)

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
fun LayoutGridScreen(store: DesktopStore, roomStore: DesktopStore?) {
    val layoutStore = roomStore ?: store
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

    val metricsByUid = store.rows(T.METRICS).associateBy { it.optString("uid") }
    val roomsByUid = store.rows(T.ROOMS).filter { it.isLive }.associateBy { it.optString("uid") }
    val latestByMetricUid = store.rows(T.ENTRIES)
        .filter { it.isLive && !it.optBoolean("isSummary") && !it.optBoolean("isReset") }
        .groupBy { it.strOrNull("metricUid") ?: "" }
        .mapValues { (_, rows) -> rows.maxByOrNull { it.timestampMs } }

    val panels = buildList {
        val arr = own.optJSONArray("panels") ?: return@buildList
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            add(
                PanelInfo(
                    id = p.optLong("id"),
                    col = p.optInt("gridCol"),
                    row = p.optInt("gridRow"),
                    colSpan = p.optInt("gridColSpan", 1).coerceAtLeast(1),
                    rowSpan = p.optInt("gridRowSpan", 1).coerceAtLeast(1),
                    page = p.optInt("gridPage"),
                    parentId = p.lngOrNull("parentPanelId"),
                    name = runCatching {
                        JSONObject(p.optString("displayConfig", "{}"))
                            .optString("panelName").takeIf { it.isNotBlank() }
                    }.getOrNull(),
                    isSpacer = runCatching {
                        JSONObject(p.optString("displayConfig", "{}")).optBoolean("spacer")
                    }.getOrDefault(false),
                    doorRoomUid = p.strOrNull("doorRoomUid"),
                    roomUid = p.strOrNull("roomUid"),
                ),
            )
        }
    }
    // metricUids per panel, position-ordered.
    val panelMetricUids: Map<Long, List<String>> = buildMap {
        val arr = own.optJSONArray("panelMetrics") ?: return@buildMap
        val grouped = mutableMapOf<Long, MutableList<Pair<Int, String>>>()
        for (i in 0 until arr.length()) {
            val pm = arr.optJSONObject(i) ?: continue
            val uid = pm.strOrNull("metricUid") ?: continue
            grouped.getOrPut(pm.optLong("panelId")) { mutableListOf() }
                .add(pm.optInt("position") to uid)
        }
        grouped.forEach { (pid, list) -> put(pid, list.sortedBy { it.first }.map { it.second }) }
    }
    val childrenOf: Map<Long, List<PanelInfo>> = panels.filter { it.parentId != null }
        .groupBy { it.parentId!! }

    // In a room: that room's interior. On home: the main grid only (a
    // room's panels never bleed into the home surface).
    val homePanels = if (inRoom) {
        panels.filter { it.parentId == null }
    } else {
        panels.filter { it.parentId == null && it.roomUid == null }
    }
    val pages = homePanels.map { it.page }.distinct().sorted()
    var page by remember(own.optLong("updatedAt")) { mutableStateOf(pages.firstOrNull() ?: 0) }
    var capturePanel by remember { mutableStateOf<PanelInfo?>(null) }
    var layoutMenu by remember { mutableStateOf(false) }
    var confirmAdopt by remember { mutableStateOf<JSONObject?>(null) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (pages.size > 1) {
                pages.forEach { p ->
                    FilterChip(
                        selected = page == p,
                        onClick = { page = p },
                        label = { Text("Page ${p + 1}") },
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Box {
                OutlinedButton(onClick = { layoutMenu = true }) { Text("Layout ▾") }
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
        Spacer(Modifier.height(12.dp))

        val gridScroll = rememberScrollState()
        Box(Modifier.fillMaxSize()) {
            BoxWithConstraints(
                Modifier.fillMaxSize().verticalScroll(gridScroll).padding(end = 12.dp),
            ) {
                val cell = maxWidth / GRID_COLUMNS
                val pagePanels = homePanels.filter { it.page == page && !it.isSpacer }
                val gridRows = (pagePanels.maxOfOrNull { it.row + it.rowSpan } ?: 0)
                Box(Modifier.fillMaxWidth().height(cell * gridRows)) {
                    pagePanels.forEach { panel ->
                        PanelCard(
                            panel = panel,
                            metricNames = collectPanelMetricNames(panel, panelMetricUids, childrenOf, metricsByUid),
                            latestLabel = panelMetricUids[panel.id]?.firstOrNull()
                                ?.let { latestByMetricUid[it] }?.let { latestValueOf(it) },
                            room = panel.doorRoomUid?.let { roomsByUid[it] },
                            modifier = Modifier
                                .offset(x = cell * panel.col, y = cell * panel.row)
                                .size(width = cell * panel.colSpan, height = cell * panel.rowSpan)
                                .padding(4.dp)
                                .then(if (panel.doorRoomUid == null) Modifier.handCursor() else Modifier)
                                .clickable(enabled = panel.doorRoomUid == null) { capturePanel = panel },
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

    capturePanel?.let { panel ->
        val metricRows = collectPanelMetricUids(panel, panelMetricUids, childrenOf)
            .mapNotNull { metricsByUid[it] }
            .filter { it.isLive && !it.optBoolean("isArchived") }
        AlertDialog(
            onDismissRequest = { capturePanel = null },
            title = { Text(panel.name ?: metricRows.firstOrNull()?.optString("name") ?: "Panel") },
            text = {
                Column {
                    if (metricRows.isEmpty()) Text("Nothing loggable on this panel.")
                    metricRows.forEach { metric ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                metric.optString("name"),
                                modifier = Modifier.width(160.dp),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(8.dp))
                            CaptureControl(store, metric)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { capturePanel = null }) { Text("Done") } },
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

private fun collectPanelMetricUids(
    panel: PanelInfo,
    panelMetricUids: Map<Long, List<String>>,
    childrenOf: Map<Long, List<PanelInfo>>,
): List<String> =
    (panelMetricUids[panel.id].orEmpty() +
        childrenOf[panel.id].orEmpty().flatMap { panelMetricUids[it.id].orEmpty() }).distinct()

private fun collectPanelMetricNames(
    panel: PanelInfo,
    panelMetricUids: Map<Long, List<String>>,
    childrenOf: Map<Long, List<PanelInfo>>,
    metricsByUid: Map<String, JSONObject>,
): List<String> =
    collectPanelMetricUids(panel, panelMetricUids, childrenOf)
        .mapNotNull { metricsByUid[it]?.optString("name")?.takeIf { n -> n.isNotBlank() } }

private fun latestValueOf(entry: JSONObject): String? =
    entry.strOrNull("valueText")
        ?: entry.opt("valueNumeric")?.takeIf { !entry.isNull("valueNumeric") }?.toString()
        ?: entry.opt("valueInt")?.takeIf { !entry.isNull("valueInt") }?.toString()
        ?: entry.opt("valueBool")?.takeIf { !entry.isNull("valueBool") }?.let {
            if (it == true) "✓" else "✗"
        }?.toString()

@Composable
private fun PanelCard(
    panel: PanelInfo,
    metricNames: List<String>,
    latestLabel: String?,
    room: JSONObject?,
    modifier: Modifier = Modifier,
) {
    val isDoor = panel.doorRoomUid != null
    Surface(
        color = if (isDoor) SurfaceOverlay else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = if (isDoor) BorderStroke(1.dp, AmberGlowDim) else null,
        modifier = modifier,
    ) {
        Column(Modifier.padding(8.dp)) {
            Text(
                panel.name ?: room?.optString("name") ?: metricNames.firstOrNull() ?: "—",
                style = MaterialTheme.typography.bodyMedium,
                color = if (isDoor) AmberGlow else MaterialTheme.colorScheme.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (isDoor) {
                Text("room", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                latestLabel?.let {
                    Text(it, style = MaterialTheme.typography.titleMedium, color = GoldBright,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (metricNames.size > 1) {
                    Text(
                        metricNames.drop(1).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

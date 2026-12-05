package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.CabinetOps
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.PanelOps
import com.eumeter.look.EuLabel
import com.eumeter.ui.goal.GoalBuilderDialog
import com.eumeter.ui.goal.GoalNow
import com.eumeter.ui.goal.GoalRow
import com.eumeter.ui.goal.GoalRowKind
import com.eumeter.ui.goal.ManageGoalsList
import com.eumeter.ui.goal.PANEL_GOAL_KEY
import com.eumeter.ui.goal.SimpleGoal
import com.eumeter.ui.goal.TileRule
import com.eumeter.ui.goal.goalOwnerOf
import com.eumeter.ui.goal.goalRows
import com.eumeter.ui.goal.readableGoal
import com.eumeter.ui.goal.storedGoalJson
import com.eumeter.ui.goal.withStoredGoal
import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelWithContent
import org.json.JSONObject

/*
 * MANAGE GOALS on the desktop (Jim, 2026-12-04): every goal in the record
 * in one list, beside Tags and Surveys in the rail. The list itself and the
 * builder are the shared ones (ui-core goal/); this feeds them this
 * computer's tiles in the order they live, and writes what the builder
 * returns the way the metric editor and the tile settings do.
 */

/** The record's tiles in the order they LIVE, each with its place: the list Manage goals is made from. */
object DesktopGoals {

    fun tiles(store: DesktopStore, adapter: HomeAdapter): List<Pair<PanelWithContent, String>> {
        val layout = store.ownLayoutOrRoom() ?: store.otherLayouts().maxByOrNull { it.optLong("updatedAt") }
        val built = adapter.panels(layout).associateBy { it.panel.id }
        val rows = layout?.optJSONArray("panels")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        val drawers = store.rows(T.DRAWERS).filter { it.isLive }
        val drawerByUid = drawers.associateBy { it.optString("uid") }
        // The same walk as a routine's metric picker (DesktopRoutines.choices):
        // home page by page, row by row; then each cabinet, oldest first.
        val tops = rows.filter { it.lngOrNull("parentPanelId") == null && (store.roomMode || (it.strOrNull("roomUid") == null && it.lngOrNull("roomId") == null)) }
        val byGrid = compareBy<JSONObject>({ it.optInt("gridPage") }, { it.optInt("gridRow") }, { it.optInt("gridCol") })
        val out = ArrayList<Pair<PanelWithContent, String>>()
        tops.filter { it.strOrNull("drawerUid") == null }.sortedWith(byGrid).forEach { p ->
            built[p.optLong("id")]?.let { out += it to "Home · page ${p.optInt("gridPage") + 1}" }
        }
        tops.filter { it.strOrNull("drawerUid") != null && drawerByUid.containsKey(it.optString("drawerUid")) }
            .sortedWith(
                compareBy<JSONObject>({ drawerByUid[it.optString("drawerUid")]?.optLong("createdAt") ?: Long.MAX_VALUE }, { it.optString("drawerUid") })
                    .then(byGrid),
            )
            .forEach { p -> built[p.optLong("id")]?.let { out += it to CabinetOps.placeOf(p.optString("drawerUid"), drawers) } }
        // Metrics on no tile still have goals: each on a tile of its own, last. (A metric
        // already seen above is listed once, where it lives: goalRows sees to that.)
        adapter.metricPanels().forEach { out += it to "No tile" }
        return out
    }

    /** A metric row as the editor's form, the way the editors read it. */
    fun formOf(metric: JSONObject) = com.eumeter.ui.model.metricFormOf(
        name = metric.optString("name"),
        inputType = runCatching { PanelInputType.valueOf(metric.optString("inputType")) }.getOrDefault(PanelInputType.BOOLEAN),
        config = metric.strOrNull("config"),
        unit = metric.strOrNull("unit"),
        icon = metric.strOrNull("icon"),
        completeColorHex = metric.strOrNull("completeColorHex"),
        incompleteColorHex = metric.strOrNull("incompleteColorHex"),
        description = metric.strOrNull("description"),
        groupTag = metric.strOrNull("groupTag"),
        tags = metric.strOrNull("tags"),
        surveyId = metric.lngOrNull("surveyId"),
        editLockMode = metric.strOrNull("editLockMode"),
        editGraceMinutes = metric.optInt("editGraceMinutes", 5),
    )

    /** A metric's built goal saved through the editor's own path, so the goal history is written as it is there. */
    fun saveMetricGoal(store: DesktopStore, uid: String, expr: GoalExpr?) {
        val row = store.row(T.METRICS, uid) ?: return
        Ops.saveMetricForm(store, formOf(row).copy(goalExprJson = expr?.toJson()?.toString()), row)
    }
}

/** What the builder is open on: a row, and the goal it starts from. */
private class GoalOpen(val row: GoalRow, val start: GoalExpr?)

@Composable
fun GoalsScreen(store: DesktopStore, onOpenMetric: (metricUid: String) -> Unit) {
    val revision by store.revision.collectAsState()
    val adapter = remember(store) { HomeAdapter(store) }
    val tiles = remember(revision) { DesktopGoals.tiles(store, adapter) }
    val rows = remember(tiles) { goalRows(tiles) }
    val uidById = remember(revision) { adapter.metricUidById() }
    var open by remember { mutableStateOf<GoalOpen?>(null) }
    var tileSettings by remember { mutableStateOf<Long?>(null) }
    var kept by remember { mutableStateOf(false) }

    fun tileOf(row: GoalRow): PanelWithContent? = tiles.asSequence().flatMap { allOf(it.first) }.firstOrNull { it.panel.id == row.panelId }
    fun metricOf(row: GoalRow) = tiles.asSequence().flatMap { allOf(it.first) }.flatMap { it.metrics.asSequence() }.firstOrNull { it.id == row.metricId }

    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), contentAlignment = Alignment.TopCenter) {
        ManageGoalsList(
            rows = rows,
            onOpen = { row ->
                when {
                    // Written by a newer eumeter: listed, followed, and left exactly as it is.
                    row.unreadable -> kept = true
                    row.kind == GoalRowKind.BUILT -> open = GoalOpen(row, readableGoal(storedGoalJson(metricOf(row)?.config)))
                    row.kind == GoalRowKind.TILE_GOAL -> open = GoalOpen(row, readableGoal(storedGoalJson(tileOf(row)?.panel?.displayConfig, PANEL_GOAL_KEY)))
                    // A simple goal is changed where it was set: the metric's own settings, the tile's own.
                    row.kind == GoalRowKind.SIMPLE -> uidById[row.metricId]?.let(onOpenMetric)
                    else -> tileSettings = row.panelId
                }
            },
            onBuildOn = { row ->
                val start = if (row.kind == GoalRowKind.TILE_RULE) tileOf(row)?.let { TileRule.asExpr(it) }
                else metricOf(row)?.let { SimpleGoal.asExpr(it.inputType, it.config) }
                if (start != null) open = GoalOpen(row, start)
            },
            modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
        )
    }

    open?.let { o ->
        val tile = if (o.row.panelId != null) tileOf(o.row) else null
        val metric = if (o.row.panelId == null) metricOf(o.row) else null
        when {
            tile != null -> {
                val entries = remember(revision) { adapter.entriesForGoals() }
                GoalBuilderDialog(
                    owner = remember(tile) { goalOwnerOf(tile) }, initial = o.start,
                    onDismiss = { open = null },
                    onDone = { e -> open = null; PanelOps.setDisplayConfig(store, tile.panel.id, withStoredGoal(tile.panel.displayConfig, e, PANEL_GOAL_KEY)) },
                    result = { e -> GoalNow.ofTile(tile, entries, e) },
                )
            }
            metric != null -> {
                val uid = uidById[metric.id]
                val entries = remember(revision, uid) { uid?.let { adapter.metricWithEntries(it)?.second }.orEmpty() }
                GoalBuilderDialog(
                    owner = remember(metric) { goalOwnerOf(metric) }, initial = o.start,
                    onDismiss = { open = null },
                    onDone = { e -> open = null; if (uid != null) DesktopGoals.saveMetricGoal(store, uid, e) },
                    result = { e -> GoalNow.ofMetric(metric, entries, e) },
                )
            }
            else -> open = null
        }
    }
    tileSettings?.let { id ->
        val tile = tiles.asSequence().flatMap { allOf(it.first) }.firstOrNull { it.panel.id == id }
        if (tile == null) tileSettings = null
        else PanelSettingsDialog(
            panelWithMetrics = tile,
            allMetrics = tiles.flatMap { it.first.metrics }.distinctBy { it.id },
            onDismiss = { tileSettings = null },
            onDisplayConfigChange = { cfg -> PanelOps.setDisplayConfig(store, id, cfg) },
            // The tile's settings, opened for its goal: a tile is not removed from here.
            onDelete = null,
        )
    }
    if (kept) AlertDialog(
        onDismissRequest = { kept = false },
        text = { Text("This goal was made by a newer eumeter. It is kept as it is, and still followed.") },
        confirmButton = { TextButton(onClick = { kept = false }) { EuLabel("OK") } },
    )
}

/** A tile and every tile inside it. */
private fun allOf(t: PanelWithContent): Sequence<PanelWithContent> = sequenceOf(t) + t.childPanels.asSequence().flatMap { allOf(it) }

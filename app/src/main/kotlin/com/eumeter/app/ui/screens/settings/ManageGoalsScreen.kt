package com.eumeter.app.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.eumeter.ui.goal.readableGoal
import com.eumeter.ui.goal.storedGoalJson
import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.PanelWithContent

/**
 * MANAGE GOALS: every goal in the record in one list, by where things
 * live. Same door as Manage tags and Manage surveys (Settings, and the home
 * gear's menu). The list and the builder are the shared ones; a simple goal
 * opens the metric's own settings, where it was set.
 */
@Composable
fun ManageGoalsScreen(
    onBack: () -> Unit,
    onEditMetric: (Long) -> Unit,
    viewModel: ManageGoalsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tiles = state?.tiles.orEmpty()
    var open by remember { mutableStateOf<Pair<GoalRow, GoalExpr?>?>(null) }
    var tileRule by remember { mutableStateOf<GoalRow?>(null) }
    var kept by remember { mutableStateOf(false) }

    fun all(t: PanelWithContent): Sequence<PanelWithContent> = sequenceOf(t) + t.childPanels.asSequence().flatMap { all(it) }
    fun tileOf(row: GoalRow) = tiles.asSequence().flatMap { all(it.first) }.firstOrNull { it.panel.id == row.panelId }
    fun metricOf(row: GoalRow) = tiles.asSequence().flatMap { all(it.first) }.flatMap { it.metrics.asSequence() }.firstOrNull { it.id == row.metricId }
    fun buildOn(row: GoalRow) {
        val start = if (row.kind == GoalRowKind.TILE_RULE) tileOf(row)?.let { TileRule.asExpr(it) }
        else metricOf(row)?.let { SimpleGoal.asExpr(it.inputType, it.config) }
        if (start != null) open = row to start
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
            Text("Manage goals", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        }
        HorizontalDivider()
        // Nothing is said until the record has been read: an empty list would claim there are no goals.
        state?.let { s ->
            ManageGoalsList(
                rows = s.rows,
                onOpen = { row ->
                    when {
                        // Written by a newer eumeter: listed, followed, and left exactly as it is.
                        row.unreadable -> kept = true
                        row.kind == GoalRowKind.BUILT -> open = row to readableGoal(storedGoalJson(metricOf(row)?.config))
                        row.kind == GoalRowKind.TILE_GOAL -> open = row to readableGoal(storedGoalJson(tileOf(row)?.panel?.displayConfig, PANEL_GOAL_KEY))
                        // A simple goal is changed where it was set.
                        row.kind == GoalRowKind.SIMPLE -> row.metricId?.let(onEditMetric)
                        else -> tileRule = row
                    }
                },
                onBuildOn = ::buildOn,
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }

    open?.let { (row, start) ->
        val entries = state?.entries.orEmpty()
        val tile = if (row.panelId != null) tileOf(row) else null
        val metric = if (row.panelId == null) metricOf(row) else null
        when {
            tile != null -> GoalBuilderDialog(
                owner = remember(tile) { goalOwnerOf(tile) }, initial = start,
                onDismiss = { open = null },
                onDone = { e -> open = null; viewModel.saveTileGoal(tile.panel.id, e) },
                result = { e -> GoalNow.ofTile(tile, entries, e) },
            )
            metric != null -> {
                val own = remember(entries, metric.id) { entries.filter { it.metricId == metric.id } }
                GoalBuilderDialog(
                    owner = remember(metric) { goalOwnerOf(metric) }, initial = start,
                    onDismiss = { open = null },
                    onDone = { e -> open = null; viewModel.saveMetricGoal(metric.id, e) },
                    result = { e -> GoalNow.ofMetric(metric, own, e) },
                )
            }
            else -> open = null
        }
    }
    // A tile's rule is set in the tile's own settings, on the grid it stands on; from here it can be built on.
    tileRule?.let { row ->
        AlertDialog(
            onDismissRequest = { tileRule = null },
            title = { Text(row.name) },
            text = {
                Column {
                    Text(row.words)
                    Text(
                        "The rule is changed in the tile's settings, where the tile is.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                if (row.canBuildOn) FilledTonalButton(onClick = { tileRule = null; buildOn(row) }) { EuLabel("Build on this") }
            },
            dismissButton = { TextButton(onClick = { tileRule = null }) { EuLabel("Close") } },
        )
    }
    if (kept) AlertDialog(
        onDismissRequest = { kept = false },
        text = { Text("This goal was made by a newer eumeter. It is kept as it is, and still followed.") },
        confirmButton = { TextButton(onClick = { kept = false }) { EuLabel("OK") } },
    )
}

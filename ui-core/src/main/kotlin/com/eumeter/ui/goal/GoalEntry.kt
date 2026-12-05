package com.eumeter.ui.goal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eumeter.look.EuLabel
import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.GoalResult
import com.eumeter.ui.model.toConfigJson

/*
 * WHERE A BUILT GOAL IS REACHED FROM (docs/GOAL_LOGIC_SPEC.md Part 10.9):
 * the builder in its own window, and the row a metric's (or a compound
 * tile's) settings carry for it. With a built goal the row is the goal in
 * one sentence and "Edit goal…"; without one it is a quiet "Build a goal…"
 * under the ordinary goal fields, which stay exactly as they were.
 */

/**
 * The builder as a window over whatever opened it. Nothing is changed
 * until Done: Cancel leaves the goal as it was.
 */
@Composable
fun GoalBuilderDialog(
    owner: GoalOwner,
    initial: GoalExpr?,
    onDismiss: () -> Unit,
    onDone: (GoalExpr?) -> Unit,
    result: ((GoalExpr) -> GoalResult?)? = null,
) {
    var expr by remember { mutableStateOf(initial) }
    var past by remember { mutableStateOf(listOf<GoalExpr?>()) }
    // A tap outside would throw away the work: only Cancel and Done close it.
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(
            shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp).widthIn(max = 1080.dp).fillMaxWidth().fillMaxHeight(),
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Goal", style = MaterialTheme.typography.titleMedium)
                        Text(owner.title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (past.isNotEmpty()) TextButton(onClick = { expr = past.last(); past = past.dropLast(1) }) { EuLabel("Undo") }
                    TextButton(onClick = onDismiss) { EuLabel("Cancel") }
                    FilledTonalButton(onClick = { onDone(expr) }) { EuLabel("Done") }
                }
                GoalBuilder(
                    expr, { next -> if (next != expr) { past = (past + expr).takeLast(50); expr = next } },
                    owner, Modifier.weight(1f), result,
                )
            }
        }
    }
}

/**
 * The goal row in a metric's or a tile's settings. [goalJson] is the stored
 * built goal (null = none); [seed] is the simple goal as it stands, as a
 * tree, when it can be said as one, so that "Build a goal…" starts from
 * what is already there.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalField(
    goalJson: String?,
    onChange: (GoalExpr?) -> Unit,
    owner: GoalOwner,
    modifier: Modifier = Modifier,
    seed: () -> GoalExpr? = { null },
    result: ((GoalExpr) -> GoalResult?)? = null,
    /** The way back to the fields that were there before. */
    simpleWord: String = "Use a simple goal instead",
) {
    val c = MaterialTheme.colorScheme
    var building by remember { mutableStateOf(false) }
    var start by remember { mutableStateOf<GoalExpr?>(null) }
    var confirmDrop by remember { mutableStateOf(false) }
    val expr = remember(goalJson) { readableGoal(goalJson) }

    Column(modifier.fillMaxWidth()) {
        when {
            goalJson == null -> TextButton(onClick = { start = seed() ?: GoalAtoms.starter(owner); building = true }) { EuLabel("Build a goal…") }
            expr == null -> {
                // Written by a newer eumeter: it is kept and still followed, and not opened here, where saving would lose part of it.
                Text("Goal", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                Text("This goal was made by a newer eumeter. It is kept as it is.", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { confirmDrop = true }) { EuLabel(simpleWord) }
            }
            else -> {
                val words = remember(expr, owner) { GoalEnglish.words(expr, owner) }
                Text("Goal", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                Spacer(Modifier.height(2.dp))
                SelectionContainer { Text(words.sentence, style = MaterialTheme.typography.bodyMedium, color = c.onSurface) }
                val now = remember(expr, result) { result?.invoke(expr) }
                if (now != null) {
                    Spacer(Modifier.height(8.dp))
                    GoalNowBar(now.met, now.saturation, Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { start = expr; building = true }) { EuLabel("Edit goal…") }
                    TextButton(onClick = { onChange(null) }) { EuLabel(simpleWord) }
                }
            }
        }
    }

    if (building) GoalBuilderDialog(
        owner, start, onDismiss = { building = false },
        onDone = { building = false; onChange(it) }, result = result,
    )
    if (confirmDrop) AlertDialog(
        onDismissRequest = { confirmDrop = false },
        title = { Text("Remove this goal?") },
        text = { Text("It cannot be shown here, so it cannot be put back from here.") },
        confirmButton = { TextButton(onClick = { confirmDrop = false; onChange(null) }) { EuLabel("Remove") } },
        dismissButton = { TextButton(onClick = { confirmDrop = false }) { EuLabel("Cancel") } },
    )
}

/**
 * The goal row for a metric being edited, from its form as it stands (both
 * platforms' editors hold a [com.eumeter.ui.model.MetricForm], or bridge to
 * one). The owner, the simple goal to start from and the config the goal
 * is judged with are all read from [form], so what the builder shows is the
 * metric as it would be saved now. [entries] are the metric's own, where
 * the host has them: then the row and the builder say whether the goal is
 * met.
 */
@Composable
fun MetricGoalField(
    form: com.eumeter.ui.model.MetricForm,
    onGoal: (goalExprJson: String?) -> Unit,
    modifier: Modifier = Modifier,
    metricId: Long = 0L,
    entries: List<com.eumeter.ui.model.PanelEntry>? = null,
) {
    if (!goalBuilderApplies(form.inputType)) return
    val config = remember(form) { form.toConfigJson() }
    val metric = remember(form, metricId, config) {
        com.eumeter.ui.model.PanelMetric(
            id = metricId, name = form.name.ifBlank { "This metric" }, inputType = form.inputType,
            config = config, unit = form.unit.ifBlank { null },
        )
    }
    val owner = remember(metric) { goalOwnerOf(metric) }
    GoalField(
        goalJson = form.goalExprJson,
        onChange = { e -> onGoal(e?.toJson()?.toString()) },
        owner = owner,
        modifier = modifier,
        seed = { SimpleGoal.asExpr(form.inputType, config) },
        result = entries?.let { es -> { e: GoalExpr -> GoalNow.ofMetric(metric, es, e) } },
    )
}

/** The owner of a goal built from a metric's editor: the metric as its form stands now. */
fun goalOwnerOfForm(form: com.eumeter.ui.model.MetricForm, metricId: Long = 0L): GoalOwner? {
    if (!goalBuilderApplies(form.inputType)) return null
    return goalOwnerOf(
        com.eumeter.ui.model.PanelMetric(
            id = metricId, name = form.name.ifBlank { "This metric" }, inputType = form.inputType,
            config = form.toConfigJson(), unit = form.unit.ifBlank { null },
        ),
    )
}

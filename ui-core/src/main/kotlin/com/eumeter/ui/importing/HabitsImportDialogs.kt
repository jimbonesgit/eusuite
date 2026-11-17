package com.eumeter.ui.importing

import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.sync.HabitsExport
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType

// Importing from the Habits app (Loop Habit Tracker), as both platforms
// show it: a confirm step with the counts, then progress. The reading and
// the identities live in :core-sync (HabitsExport); each platform only
// supplies its own file picker and its own way of writing rows.

/** The tag every imported habit metric carries, so they can be found as a set. */
const val HABITS_IMPORT_TAG = HabitsExport.SOURCE

/**
 * The metric an imported habit becomes, as the editor's own form — so its
 * config is exactly what the editor would write for it.
 *
 * Timestamped with no reset period and no goal: each check-in is a fact
 * about one past day. A period would make the summary and reset jobs
 * treat years of history as something still running.
 */
fun habitsImportForm(numeric: Boolean, unit: String?): MetricForm = MetricForm(
    inputType = if (numeric) PanelInputType.NUMERIC else PanelInputType.BOOLEAN,
    unit = unit.orEmpty(),
    // Loop's amounts are thousandths; whole numbers would round them away.
    allowDecimals = true,
    entryMethod = "free",
    resetMode = "none",
    entryBehavior = "timestamped",
    tags = HABITS_IMPORT_TAG,
)

data class HabitsImportProgress(
    val done: Int,
    val total: Int,
    val habits: Int = 0,
    val checkIns: Int = 0,
    val alreadyHere: Int = 0,
    val finished: Boolean = false,
    val error: String? = null,
)

/**
 * The confirm step. [plan] null = still reading; [failed] = the file was
 * not an export, or could not be read.
 */
@Composable
fun HabitsImportDialog(
    plan: HabitsExport.Plan?,
    failed: Boolean,
    onImport: (HabitsExport.Plan) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import from Habits") },
        text = {
            // The text slot does not scroll by itself; on a short screen
            // the list below would push the buttons out of reach.
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Loop Habit Tracker export (.zip)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    failed -> Text("That file is not a Loop Habit Tracker export, or could not be read. Nothing was changed.")
                    plan == null -> Text("Reading…")
                    else -> {
                        Text(
                            "${count(plan.habits.size, "habit")} · ${count(plan.checkIns, "check-in")}" +
                                (plan.firstDate?.let { " · $it to ${plan.lastDate}" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        when {
                            plan.nothingNew -> Text(
                                "Nothing new — everything in this file is already in the record.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            plan.alreadyHere > 0 -> Text(
                                "${plan.alreadyHere} already here · ${plan.fresh} new",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Column(Modifier.fillMaxWidth().heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
                            plan.habits.forEach { h ->
                                Text(HabitsExport.metricName(h.habit), style = MaterialTheme.typography.bodySmall)
                                Text(
                                    when (h.standing) {
                                        HabitsExport.Standing.DELETED -> "deleted here earlier — left out"
                                        else -> (if (h.habit.numeric) "amount" + (h.habit.unit?.let { " ($it)" } ?: "") else "yes / no") +
                                            " · ${count(h.checkIns.size, "check-in")}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            "Each habit becomes a metric of its own, kept out of home — find them under archived metrics. " +
                                "Only days you checked yourself are brought in. Nothing in the file is changed.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        plan.warnings.forEach {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = plan != null && !failed && !plan.nothingNew,
                onClick = { plan?.let(onImport) },
            ) { EuLabel("Import") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** The import's progress, and its result. */
@Composable
fun HabitsImportProgressDialog(prog: HabitsImportProgress, onClear: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (prog.finished) onClear() },
        title = { Text(if (prog.finished) (if (prog.error == null) "Imported" else "Import failed") else "Importing…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!prog.finished) {
                    LinearProgressIndicator(
                        progress = { if (prog.total > 0) prog.done.toFloat() / prog.total else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    "${count(prog.habits, "habit")} · ${count(prog.checkIns, "check-in")}" +
                        (if (prog.alreadyHere > 0) " · ${prog.alreadyHere} already here" else ""),
                    style = MaterialTheme.typography.bodySmall,
                )
                prog.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClear, enabled = prog.finished) {
                EuLabel(if (prog.finished) "Done" else "Working…")
            }
        },
    )
}

private fun count(n: Int, noun: String): String = if (n == 1) "1 $noun" else "$n ${noun}s"

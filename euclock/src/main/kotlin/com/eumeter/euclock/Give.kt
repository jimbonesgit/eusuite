package com.eumeter.euclock

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.euclock.core.Assigned
import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.LapRow
import com.eumeter.euclock.core.RunRow
import com.eumeter.look.EuLabel

/**
 * GIVING A RUN OR A LAP TO AN EUMETER METRIC (docs/EUCLOCK.md C2): through
 * eumeter's capture (`entry`, a length of time and when it ended), started
 * for a result so Android names euclock as the caller. The first time,
 * eumeter's own chooser picks the metric and asks once; its answer carries
 * the metric's uid, kept here so the next run can name it. The entry is
 * eumeter's, and eumeter decides the room it belongs to.
 */
class GiveToEumeter internal constructor(
    private val launch: (android.content.Intent, Assigned) -> Unit,
    private val installed: Boolean,
) {
    fun run(r: RunRow, a: Assigned) = send(a, r.elapsedMs / 1000, r.started, r.ended, r.name.ifBlank { "Stopwatch" },
        "euclock" + (if (r.tags.isNotEmpty()) " · " + r.tags.joinToString(", ") else ""))

    fun lap(r: RunRow, l: LapRow, uid: String, name: String) =
        send(Assigned(Assigned.lapTarget(r.id, l.n), uid, name, 0L), l.splitMs / 1000, l.at - l.splitMs, l.at,
            r.name.ifBlank { "Stopwatch" }, "euclock · lap ${l.n}")

    private fun send(a: Assigned, secs: Long, start: Long, end: Long, name: String, note: String) {
        if (!installed || secs <= 0) return
        launch(Eumeter.captureIntent(secs, start, end, a.metricUid.ifBlank { null }, name, note), a)
    }
}

@Composable
fun rememberGiveToEumeter(store: ClockStore): GiveToEumeter {
    val ctx = LocalContext.current
    val waiting = remember { mutableStateOf<Assigned?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val a = waiting.value ?: return@rememberLauncherForActivityResult
        waiting.value = null
        val uid = res.data?.getStringExtra(Eumeter.RESULT_METRIC)
        if (res.resultCode == Activity.RESULT_OK && uid != null) {
            store.assign(a.copy(metricUid = uid, metricName = res.data?.getStringExtra(Eumeter.RESULT_METRIC_NAME) ?: a.metricName, at = System.currentTimeMillis()))
        }
    }
    val installed = remember { Eumeter.installed(ctx) }
    return remember(launcher) {
        GiveToEumeter({ intent, a ->
            waiting.value = a
            runCatching { launcher.launch(intent) }.onFailure {
                waiting.value = null
                Toast.makeText(ctx, "eumeter didn't open. Is it up to date?", Toast.LENGTH_SHORT).show()
            }
        }, installed)
    }
}

/** The metric to give it to: the ones used before, or eumeter's own chooser. */
@Composable
fun AssignDialog(book: Book, title: String, onPick: (uid: String, name: String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val installed = remember { Eumeter.installed(ctx) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!installed) Text("eumeter isn't on this phone. Runs stay in euclock's history, with their tags.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    for (m in book.knownMetrics()) Text(m.metricName, style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(m.metricUid, m.metricName) }.padding(vertical = 10.dp))
                    if (book.knownMetrics().isNotEmpty()) HorizontalDivider()
                    Text("Choose in eumeter…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().clickable { onPick("", "") }.padding(vertical = 10.dp))
                    Text("A duration entry in the metric you pick. eumeter asks once.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

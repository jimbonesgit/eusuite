package com.eumeter.euclock.desktop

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuApps
import com.eumeter.common.FamilyCapture
import com.eumeter.desk.FamilySocket
import com.eumeter.euclock.core.Assigned
import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.LapRow
import com.eumeter.euclock.core.RunRow
import com.eumeter.look.EuLabel

/**
 * GIVING A RUN OR A LAP TO AN EUMETER METRIC on the desktop (docs/EUCLOCK.md
 * C2; the phone's Give.kt): `capture` on eumeter desktop's family socket
 * (eu-common FamilyCapture, `entry`: a length of time and when it ended).
 * The first time, eumeter asks in its own window and picks the metric; its
 * answer carries the metric's uid, kept here so the next run can name it.
 * Off the UI thread; [said] tells the person when eumeter isn't there.
 */
class DeskGive(private val store: DeskStore, private val said: (String) -> Unit) {
    fun run(r: RunRow, a: Assigned) = send(a, r.elapsedMs / 1000, r.started, r.ended, r.name.ifBlank { "Stopwatch" },
        "euclock" + (if (r.tags.isNotEmpty()) " · " + r.tags.joinToString(", ") else ""))

    fun lap(r: RunRow, l: LapRow, uid: String, name: String) =
        send(Assigned(Assigned.lapTarget(r.id, l.n), uid, name, 0L), l.splitMs / 1000, l.at - l.splitMs, l.at,
            r.name.ifBlank { "Stopwatch" }, "euclock · lap ${l.n}")

    private fun send(a: Assigned, secs: Long, start: Long, end: Long, name: String, note: String) {
        if (secs <= 0) return
        val req = FamilyCapture.Entry(secs, end, start, a.metricUid.ifBlank { null }, name, note).toJson(EuApps.EUCLOCK.name).put("op", FamilyCapture.OP)
        Thread({
            val reply = FamilySocket.ask(EuApps.EUMETER, req, FamilyCapture.ASK_WAIT_MS + 5_000L)
            when {
                reply == null -> said("eumeter isn't running on this computer. Start it and give the run again.")
                reply.optBoolean("ok") -> store.assign(a.copy(
                    metricUid = reply.optString(FamilyCapture.KEY_METRIC).ifBlank { a.metricUid },
                    metricName = reply.optString(FamilyCapture.KEY_METRIC_NAME).ifBlank { a.metricName },
                    at = System.currentTimeMillis(),
                ))
                reply.optString("error") == "busy" -> said("eumeter is still opening its record. Try again in a moment.")
                else -> Unit   // the person said not now
            }
        }, "euclock-give").apply { isDaemon = true }.start()
    }
}

/** The metric to give it to: the ones used before, or eumeter's own chooser. */
@Composable
fun DeskAssignDialog(book: Book, title: String, onPick: (uid: String, name: String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (m in book.knownMetrics()) Text(m.metricName, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().clickable { onPick(m.metricUid, m.metricName) }.padding(vertical = 10.dp))
                if (book.knownMetrics().isNotEmpty()) HorizontalDivider()
                Text("Choose in eumeter…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().clickable { onPick("", "") }.padding(vertical = 10.dp))
                Text("A duration entry in the metric you pick. eumeter asks once.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

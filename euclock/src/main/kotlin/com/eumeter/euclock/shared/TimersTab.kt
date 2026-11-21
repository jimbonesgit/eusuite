package com.eumeter.euclock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.TimeText
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import kotlinx.coroutines.launch

/**
 * TIMERS (docs/EUCLOCK.md §1, C4): several at once, quick presets, and
 * countdowns that RING. With eumeter installed every countdown is one of
 * eumeter's TIMER metrics and rings through eumeter's alarm path — a preset
 * tapped here is one of euclock's quick timers there (no tile), and
 * eumeter's own timers are listed to start, pause and stop. Without eumeter,
 * euclock's own engine counts and rings them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.TimersTab(
    listing: FamilyClock.Listing?, eumeter: Boolean?, ringing: Clocks,
    /** The lengths kept for one-tap starts (s), and where a new one is kept. */
    savedPresets: List<Long>, keepPresets: (List<Long>) -> Unit,
    open: (FamilyClock.Item) -> Unit,
    /** Where a countdown rings, in the words of this device. */
    ringsWhere: String = "Each rings through eumeter's alarm path when it's done.",
    /** A countdown was just started here (the phone asks for notifications the first time: a ring shows over the lock screen through one). */
    onStarted: () -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val now = rememberSecond()
    var presets by remember { mutableStateOf(savedPresets) }
    var custom by remember { mutableStateOf(false) }
    val timers = listing?.items?.filter { it.kind == FamilyClock.Kind.TIMER }.orEmpty()
    val running = timers.filter { it.run != null }.sortedBy { it.run!!.dueAt ?: Long.MAX_VALUE }
    val idle = timers.filter { it.run == null && !it.quick }

    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Start one", style = MaterialTheme.typography.titleMedium)
            Text(if (eumeter == true) ringsWhere else "Each rings when it's done. Start as many as you like.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (s in presets) SuggestionChip(onClick = { scope.launch { ringing.timer(FamilyClock.Act.QUICK, secs = s) }; onStarted() },
                    label = { EuLabel(presetWords(s)) })
                SuggestionChip(onClick = { custom = true }, label = { EuLabel("Other…") })
            }
        }
        if (running.isNotEmpty()) item { HorizontalDivider() }
        items(running, key = { it.uid }) { t -> TimerCard(t, now, ringing) }
        if (eumeter == true) {
            item {
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("eumeter's timers", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { open(FamilyClock.Item("", FamilyClock.Kind.TIMER, "", false, null)) }) { Icon(EuIcons.Add, contentDescription = "New timer in eumeter") }
                }
                if (idle.isEmpty()) Text("None waiting. Its timer tiles show here.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            items(idle, key = { it.uid }) { t ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { open(t) }, modifier = Modifier.weight(1f)) {
                        Column(Modifier.fillMaxWidth()) {
                            EuLabel(itemTitle(t), style = MaterialTheme.typography.bodyLarge)
                            EuLabel(t.summary, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                    }
                    FilledTonalButton(onClick = { scope.launch { ringing.timer(FamilyClock.Act.START, t.uid) }; onStarted() }) { EuLabel("Start") }
                }
            }
        }
    }
    if (custom) LengthDialog(
        presets = presets,
        onStart = { secs, name, keep ->
            custom = false
            scope.launch { ringing.timer(FamilyClock.Act.QUICK, secs = secs, name = name) }
            onStarted()
            if (keep) { presets = (presets + secs).distinct().sorted(); keepPresets(presets) }
        },
        onRemovePreset = { secs -> presets = presets - secs; keepPresets(presets) },
        onDismiss = { custom = false },
    )
}

@Composable
private fun TimerCard(t: FamilyClock.Item, now: Long, ringing: Clocks) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val run = t.run ?: return
    val finished = run.finishedAt != null
    Surface(shape = MaterialTheme.shapes.medium, color = if (finished) c.errorContainer else c.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            EuLabel(itemTitle(t), style = MaterialTheme.typography.titleMedium)
            val left = run.remainingMs(now)
            Text(
                if (finished) "Time is up" else if (left != null) TimeText.watch(left + 999, tenths = false) else TimeText.watch(run.elapsedMs(now), tenths = false),
                fontSize = 48.sp, fontWeight = FontWeight.Light, style = TabularFigures,
                color = if (run.paused) c.onSurfaceVariant else c.onSurface,
            )
            run.targetMs?.takeIf { it > 0 && !finished }?.let { target ->
                LinearProgressIndicator(progress = { ((left ?: 0L).toFloat() / target).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text("of ${TimeText.watch(target, tenths = false)}" + if (run.paused) " · paused" else "", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (finished) Button(onClick = { scope.launch { ringing.timer(FamilyClock.Act.STOP, t.uid) } },
                    colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError)) { EuLabel("Off") }
                else {
                    if (run.running) FilledTonalButton(onClick = { scope.launch { ringing.timer(FamilyClock.Act.PAUSE, t.uid) } }) { EuLabel("Pause") }
                    else FilledTonalButton(onClick = { scope.launch { ringing.timer(FamilyClock.Act.RESUME, t.uid) } }) { EuLabel("Resume") }
                    if (run.targetMs != null) OutlinedButton(onClick = { scope.launch { ringing.timer(FamilyClock.Act.EXTEND, t.uid, 60) } }) { EuLabel("+1 min") }
                    OutlinedButton(onClick = { scope.launch { ringing.timer(FamilyClock.Act.STOP, t.uid) } }) { EuLabel("Stop") }
                }
            }
        }
    }
}

/** A preset's words on its chip and in the kept list: "5 min", "1 h 30 min". */
private fun presetWords(s: Long) = TimeText.length(s * 1000).replace(" 00 s", "").replace(" 00 min", "")

/**
 * "Other…": a length, and optionally a NAME ("Pasta": the card, the
 * notification and the ring say it; with eumeter the quick timer carries it
 * through the seam). Kept presets are listed here too, each with the bin —
 * where they were kept is where they go (2026-11-21: one kept was kept for
 * good).
 */
@Composable
private fun LengthDialog(presets: List<Long>, onStart: (secs: Long, name: String?, keep: Boolean) -> Unit, onRemovePreset: (Long) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(false) }
    val secs = TimeText.parseLength(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("A timer for…") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Length") },
                    supportingText = { Text(secs?.let { TimeText.length(it * 1000) } ?: "Minutes, or m:ss, or h:mm:ss") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name (optional)") },
                    placeholder = { Text("Pasta") }, modifier = Modifier.fillMaxWidth())
                com.eumeter.look.EuSwitchRow("Keep it as a preset", keep, { keep = it }, about = "The length only, as a chip to start with one tap")
                if (presets.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text("Kept presets", style = MaterialTheme.typography.titleSmall)
                    for (p in presets) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        EuLabel(presetWords(p), modifier = Modifier.weight(1f))
                        IconButton(onClick = { onRemovePreset(p) }) { EuDeleteIcon("Remove the ${presetWords(p)} preset") }
                    }
                }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { secs?.let { onStart(it, name.trim().ifBlank { null }, keep) } }, enabled = secs != null) { EuLabel("Start") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

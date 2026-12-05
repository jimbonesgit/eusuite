package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.dayKeyOf
import com.eumeter.desktop.model.showAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.rowUid
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops

/** The 1–100 feeling scale — the desktop's rendition of the Pulse gesture:
 *  a slider whose color glows through the same low→mid→high arc. */
@Composable
fun PulseScreen(store: DesktopStore) {
    var score by remember { mutableStateOf(50f) }
    var note by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    // Re-read the tag list when the store changes, so a tag created from
    // the "+ tag" field is offered as a chip straight away.
    val tagRev by store.revision.collectAsState()

    val arcColor = if (score < 50f) {
        lerp(ArcLow, ArcMid, score / 50f)
    } else {
        lerp(ArcMid, ArcHigh, (score - 50f) / 50f)
    }

    // HISTORY IS OFF UNTIL ASKED FOR. This screen is for taking a reading,
    // and the phone's pulse is an overlay with no list under it at all —
    // the record is read in the Log. A list that opened by itself made the
    // capture share the screen with the thing it is not.
    var showHistory by remember { mutableStateOf(false) }

    // And when it IS asked for, it is the WHOLE record — every device, not
    // just today. The old filter was "today, here", which on a machine that
    // rarely captures pulses meant the list looked empty or looked local
    // even though the phone's readings were sitting in the same folder. The
    // number of days is a display choice; whose readings they are is not.
    val recentPulses = store.rows(T.PULSES)
        .filter { it.isLive }
        .sortedByDescending { it.timestampMs }
        .take(200)

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "${score.toInt()}",
            style = MaterialTheme.typography.displayLarge,
            color = arcColor,
        )
        Slider(
            value = score,
            onValueChange = { score = it },
            valueRange = 1f..100f,
            modifier = Modifier.widthIn(max = 560.dp),
            colors = SliderDefaults.colors(thumbColor = arcColor, activeTrackColor = arcColor),
        )
        val doLog = {
            Ops.logPulse(store, score.toInt(), note, tags)
            note = ""; tags = ""
        }
        Spacer(Modifier.height(12.dp))
        com.eumeter.look.EuOutlinedTextField(
            value = note, onValueChange = { note = it },
            label = { Text("note (optional)") },
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                .onCommitKey { doLog() },
        )
        Spacer(Modifier.height(8.dp))
        // The same tag picker every other capture surface uses — chips you
        // tap, "+ tag" for a new one. This was a bare text box, so tagging a
        // pulse here meant typing names blind in a format nothing else used.
        Column(Modifier.widthIn(max = 560.dp)) {
            TagField(
                value = tags,
                onValueChange = { tags = it },
                known = remember(store, tagRev) { store.tags() },
                onCreateTag = { store.addTag(it) },
            )
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = doLog) { EuLabel("Log pulse") }
        }
        Spacer(Modifier.height(20.dp))
        androidx.compose.material3.TextButton(
            onClick = { showHistory = !showHistory },
            modifier = Modifier.handCursor(),
        ) {
            EuLabel(if (showHistory) "Hide history" else "Show history")
        }
        if (showHistory) {
            ScrollableList(Modifier.widthIn(max = 560.dp).weight(1f)) {
                items(recentPulses, key = { it.rowUid }) { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text("${p.optInt("score")}", style = MaterialTheme.typography.titleMedium,
                            color = AmberGlow)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            // The DATE as well as the time: once the list is
                            // the whole record rather than today, "14:20" on
                            // its own says nothing about which day.
                            Text(showAt(p.timestampMs, p.intOrNull("tzOffsetMin")),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            p.strOrNull("note")?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        // WHOSE reading it is, when it was not this device's.
                        // A shared record with nothing naming the writer is
                        // what makes a list look like it is only ever yours.
                        val who = p.strOrNull("writerId")
                            ?.takeIf { it.isNotBlank() && it != store.writerId }
                            ?.let { store.displayNameFor(it) }
                        who?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

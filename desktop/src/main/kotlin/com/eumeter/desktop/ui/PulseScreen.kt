package com.eumeter.desktop.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.eumeter.desktop.model.formatAt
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

    val arcColor = if (score < 50f) {
        lerp(ArcLow, ArcMid, score / 50f)
    } else {
        lerp(ArcMid, ArcHigh, (score - 50f) / 50f)
    }

    val today = dayKeyOf(System.currentTimeMillis(), null)
    val todayPulses = store.rows(T.PULSES)
        .filter { it.isLive && dayKeyOf(it.timestampMs, it.intOrNull("tzOffsetMin")) == today }
        .sortedByDescending { it.timestampMs }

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
        OutlinedTextField(
            value = note, onValueChange = { note = it },
            label = { Text("note (optional)  ·  Ctrl+Enter logs") },
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                .onCommitKey { doLog() },
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.widthIn(max = 560.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = tags, onValueChange = { tags = it },
                label = { Text("tags") },
                modifier = Modifier.weight(1f).onCommitKey { doLog() },
                singleLine = true,
            )
            Spacer(Modifier.width(12.dp))
            Button(onClick = doLog) { Text("Log pulse") }
        }
        Spacer(Modifier.height(20.dp))
        Text("today", style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        ScrollableList(Modifier.widthIn(max = 560.dp).weight(1f)) {
            items(todayPulses, key = { it.rowUid }) { p ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text("${p.optInt("score")}", style = MaterialTheme.typography.titleMedium,
                        color = AmberGlow)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(formatAt(p.timestampMs, p.intOrNull("tzOffsetMin"), "HH:mm"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        p.strOrNull("note")?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

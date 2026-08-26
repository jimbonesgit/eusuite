package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.rowUid
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import org.json.JSONObject

private val LOGGABLE = setOf("BOOLEAN", "NUMERIC", "INTEGER", "STRING", "MULTIPLE_CHOICE")

@Composable
fun MetricsScreen(store: DesktopStore) {
    val metrics = store.rows(T.METRICS)
        .filter { it.isLive && !it.optBoolean("isArchived") && it.optString("inputType") in LOGGABLE }
        .sortedBy { it.optString("name").lowercase() }
    val latestByMetric = store.rows(T.ENTRIES)
        .filter { it.isLive && !it.optBoolean("isSummary") && !it.optBoolean("isReset") }
        .groupBy { it.optLong("metricId") }
        .mapValues { (_, rows) -> rows.maxByOrNull { it.timestampMs } }

    if (metrics.isEmpty()) {
        EmptyHint("No loggable metrics — create them on the phone; they arrive here through the folder.")
        return
    }
    ScrollableList(Modifier.fillMaxSize().padding(16.dp)) {
        items(metrics, key = { it.rowUid }) { m ->
            MetricRow(store, m, latestByMetric[m.optLong("id")])
        }
    }
}

@Composable
private fun MetricRow(store: DesktopStore, metric: JSONObject, latest: JSONObject?) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(metric.optString("name"), style = MaterialTheme.typography.bodyLarge)
                val latestLabel = latest?.let { e ->
                    val v = e.strOrNull("valueText")
                        ?: e.opt("valueNumeric")?.takeIf { !e.isNull("valueNumeric") }?.toString()
                        ?: e.opt("valueInt")?.takeIf { !e.isNull("valueInt") }?.toString()
                        ?: e.opt("valueBool")?.takeIf { !e.isNull("valueBool") }?.toString()
                    "last: ${v ?: "—"} · ${formatAt(e.timestampMs, e.intOrNull("tzOffsetMin"))}"
                } ?: "never logged"
                Text(latestLabel, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            CaptureControl(store, metric)
        }
    }
}

@Composable
internal fun CaptureControl(store: DesktopStore, metric: JSONObject) {
    when (metric.optString("inputType")) {
        "BOOLEAN" -> Row {
            OutlinedButton(onClick = { Ops.logEntry(store, metric, valueBool = false) }) { Text("✗") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { Ops.logEntry(store, metric, valueBool = true) }) { Text("✓") }
        }
        "NUMERIC", "INTEGER" -> {
            var value by remember(metric.rowUid) { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(metric.strOrNull("unit") ?: "value") },
                    modifier = Modifier.width(140.dp),
                    singleLine = true,
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = value.toDoubleOrNull() != null,
                    onClick = {
                        if (metric.optString("inputType") == "INTEGER") {
                            value.toDoubleOrNull()?.toLong()?.let { Ops.logEntry(store, metric, valueInt = it) }
                        } else {
                            value.toDoubleOrNull()?.let { Ops.logEntry(store, metric, valueNumeric = it) }
                        }
                        value = ""
                    },
                ) { Text("Log") }
            }
        }
        "STRING" -> {
            var value by remember(metric.rowUid) { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("text") },
                    modifier = Modifier.width(220.dp),
                    singleLine = true,
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = value.isNotBlank(),
                    onClick = { Ops.logEntry(store, metric, valueText = value.trim()); value = "" },
                ) { Text("Log") }
            }
        }
        "MULTIPLE_CHOICE" -> {
            val options = remember(metric.rowUid) {
                runCatching {
                    val cfg = JSONObject(metric.strOrNull("config") ?: "{}")
                    val arr = cfg.optJSONArray("options") ?: cfg.optJSONArray("choices")
                    (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optString(it) }
                }.getOrDefault(emptyList())
            }
            if (options.isEmpty()) {
                var value by remember(metric.rowUid) { mutableStateOf("") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = value, onValueChange = { value = it },
                        label = { Text("choice") }, modifier = Modifier.width(180.dp), singleLine = true,
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(enabled = value.isNotBlank(),
                        onClick = { Ops.logEntry(store, metric, valueText = value.trim()); value = "" },
                    ) { Text("Log") }
                }
            } else {
                Row {
                    options.take(5).forEach { opt ->
                        OutlinedButton(
                            onClick = { Ops.logEntry(store, metric, valueText = opt) },
                            modifier = Modifier.padding(end = 6.dp),
                        ) { Text(opt) }
                    }
                }
            }
        }
    }
}

package com.eumeter.desktop.ui

import androidx.compose.foundation.clickable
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
import com.eumeter.desktop.model.metricLabel
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.rowUid
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.effectiveEntryBehavior
import com.eumeter.ui.model.isEntryInCurrentPeriod
import org.json.JSONObject

private val LOGGABLE = setOf("BOOLEAN", "NUMERIC", "INTEGER", "STRING", "MULTIPLE_CHOICE")

@Composable
fun MetricsScreen(store: DesktopStore) {
    val metrics = store.rows(T.METRICS)
        .filter { it.isLive && !it.optBoolean("isArchived") && it.optString("inputType") in LOGGABLE }
        .sortedBy { it.metricLabel().lowercase() }
    // Take the latest entry FIRST, then reject resets — never the other way
    // round. Filtering resets out before choosing the newest skips past the
    // boundary and resurrects the value from before it, which is how a
    // cleared metric shows yesterday's total as if it still stood.
    val latestByMetric = store.rows(T.ENTRIES)
        .filter { it.isLive && !it.optBoolean("isSummary") }
        .groupBy { it.optLong("metricId") }
        .mapValues { (_, rows) ->
            rows.maxByOrNull { it.timestampMs }?.takeIf { !it.optBoolean("isReset") }
        }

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
                Text(metric.metricLabel(), style = MaterialTheme.typography.bodyLarge)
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
            // The value that STANDS now — reset-aware, so a daily tally
            // counts from zero each period rather than from yesterday.
            val standing = remember(metric.rowUid, latest?.optString("uid")) {
                latest?.takeIf { e ->
                    isEntryInCurrentPeriod(
                        metricConfig = metric.strOrNull("config"),
                        inputType = runCatching {
                            PanelInputType.valueOf(metric.optString("inputType").uppercase())
                        }.getOrDefault(PanelInputType.STRING),
                        timestamp = e.timestampMs,
                    )
                }
            }
            CaptureControl(store, metric, standing)
        }
    }
}

/**
 * Capture, as THIS metric is configured.
 *
 * A metric is not just a type — its config says how it behaves: whether a
 * number accumulates or replaces, whether a boolean is a toggle or an
 * explicit yes/no. Offering the same generic control for every metric of a
 * type ignores the settings the user chose, so a counter did not count and
 * a toggle needed two buttons.
 *
 * [current] is the value that STANDS right now (reset-aware), which is what
 * accumulation adds to and what a toggle flips.
 */
@Composable
internal fun CaptureControl(store: DesktopStore, metric: JSONObject, current: JSONObject? = null) {
    val cfg = remember(metric.rowUid) {
        runCatching { JSONObject(metric.strOrNull("config") ?: "{}") }.getOrDefault(JSONObject())
    }
    when (metric.optString("inputType")) {
        "BOOLEAN" -> {
            // "timestamped" means each tap RECORDS an occurrence, so one
            // button is the whole control. "until-changed" is a standing
            // state, so it toggles what stands.
            val behaviour = effectiveEntryBehavior(cfg, PanelInputType.BOOLEAN)
            val standing = current?.opt("valueBool") as? Boolean
            if (behaviour == "timestamped") {
                // One tap IS the record — nothing to choose.
                TapChip("✓", accent = true) { Ops.logEntry(store, metric, valueBool = true) }
            } else {
                // A standing state: the chip shows what stands and flips it.
                TapChip(
                    if (standing == true) "yes" else "no",
                    accent = standing == true,
                ) { Ops.logEntry(store, metric, valueBool = !(standing ?: false)) }
            }
        }
        "NUMERIC", "INTEGER" -> {
            var value by remember(metric.rowUid) { mutableStateOf("") }
            // Accumulating metrics COUNT: a tap adds its step to what
            // stands, which is the whole point of a tally. Non-accumulating
            // ones replace, so they only take a typed value.
            val accumulates = cfg.optBoolean("accumulate", true)
            val step = cfg.optDouble("incrementStep", 1.0).takeIf { !it.isNaN() } ?: 1.0
            val isInt = metric.optString("inputType") == "INTEGER"
            val standing = current?.let { e ->
                (e.opt("valueNumeric") as? Number)?.toDouble()
                    ?: (e.opt("valueInt") as? Number)?.toDouble()
            } ?: 0.0
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (accumulates) {
                    // A tally: the running total, and one tap to add a step.
                    Text(
                        if (isInt) "${standing.toLong()}" else trimNumber(standing),
                        style = MaterialTheme.typography.titleMedium,
                        color = GoldBright,
                    )
                    Spacer(Modifier.width(8.dp))
                    TapChip("+${if (isInt) step.toLong().toString() else trimNumber(step)}", accent = true) {
                        val next = standing + step
                        if (isInt) Ops.logEntry(store, metric, valueInt = next.toLong())
                        else Ops.logEntry(store, metric, valueNumeric = next)
                    }
                    Spacer(Modifier.width(8.dp))
                }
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

/** A compact tap target — the metrics list is a list, not a form. */
@Composable
private fun TapChip(label: String, accent: Boolean = false, onClick: () -> Unit) {
    Surface(
        color = if (accent) AmberGlow.copy(alpha = 0.18f)
        else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.handCursor().clickable { onClick() },
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (accent) AmberGlow else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

/** "3" not "3.00", "1.5" not "1.50" — a tally should read like a number. */
private fun trimNumber(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString() else "%.2f".format(v).trimEnd('0').trimEnd('.')

package com.eumeter.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.metricLabel
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.data.DataAgg
import com.eumeter.ui.data.DataBucket
import com.eumeter.ui.data.DataGrouping
import com.eumeter.ui.data.aggregate
import com.eumeter.ui.data.buildBuckets
import com.eumeter.ui.data.formatMetricValue
import com.eumeter.ui.data.isDurationLike
import com.eumeter.ui.data.MetricDataView
import com.eumeter.ui.data.dataViewFor
import com.eumeter.ui.data.goalInfoOf
import com.eumeter.ui.data.periodInfoOf
import com.eumeter.ui.data.summarise
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.util.completeColor

/**
 * One metric's history: the shape of it, not just the list.
 *
 * The bucketing, aggregation and formatting are :ui-core's, so a chart here
 * splits periods exactly where the reset engine does — a view that disagreed
 * with the metric's own boundaries would quietly misreport every total.
 *
 * The chart is drawn rather than charted. A bar per bucket is what this data
 * IS, and pulling in a charting library to draw rectangles would add a
 * dependency, a theme to fight, and a second idea of what a period means.
 */
@Composable
fun MetricDataScreen(store: DesktopStore, metricUid: String, onBack: () -> Unit) {
    val revision by store.revision.collectAsState()

    val metricRow = remember(revision, metricUid) {
        store.rows(T.METRICS).firstOrNull { it.isLive && it.optString("uid") == metricUid }
    }
    if (metricRow == null) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            TextButton(onClick = onBack, modifier = Modifier.handCursor()) { Text("← Metrics") }
            EmptyHint("That metric is no longer in this record.")
        }
        return
    }

    val type = remember(metricRow) {
        runCatching { PanelInputType.valueOf(metricRow.optString("inputType")) }
            .getOrDefault(PanelInputType.NUMERIC)
    }
    val duration = isDurationLike(type)
    val accent = remember(metricRow) {
        com.eumeter.ui.util.parseColorOrNull(metricRow.strOrNull("completeColorHex"))
            ?: com.eumeter.ui.theme.AmberGlow
    }

    // Every entry, resets and summaries excluded: this is what the user did.
    val entries = remember(revision, metricUid) {
        store.rows(T.ENTRIES)
            .filter {
                it.isLive && it.strOrNull("metricUid") == metricUid &&
                    !it.optBoolean("isReset") && !it.optBoolean("isSummary")
            }
            .map { row ->
                com.eumeter.ui.model.PanelEntry(
                    metricId = metricRow.optLong("id"),
                    timestamp = row.optLong("timestamp"),
                    valueNumeric = row.opt("valueNumeric")?.takeIf { !row.isNull("valueNumeric") }
                        ?.let { (it as? Number)?.toDouble() },
                    valueInt = row.opt("valueInt")?.takeIf { !row.isNull("valueInt") }
                        ?.let { (it as? Number)?.toLong() },
                    valueBool = row.opt("valueBool")?.takeIf { !row.isNull("valueBool") } as? Boolean,
                    valueText = row.strOrNull("valueText"),
                    tzOffsetMin = row.opt("tzOffsetMin")?.takeIf { !row.isNull("tzOffsetMin") }
                        ?.let { (it as? Number)?.toInt() },
                )
            }
            .sortedBy { it.timestamp }
    }

    val period = remember(metricRow) { periodInfoOf(metricRow.strOrNull("config")) }
    // The metric's semantics decide what its history IS — the phone's rule:
    // an event's entries are increments (bucket them), a state's value holds
    // until changed (show the series).
    val isEvent = remember(metricRow) {
        com.eumeter.ui.model.effectiveEntrySemantics(
            runCatching { org.json.JSONObject(metricRow.optString("config").ifBlank { "{}" }) }
                .getOrDefault(org.json.JSONObject()),
            type,
        ) == "event"
    }
    val goal = remember(metricRow) { goalInfoOf(metricRow.strOrNull("config")) }
    var grouping by remember(metricUid) {
        mutableStateOf(
            when {
                !isEvent -> DataGrouping.RAW
                period.hasPeriod -> DataGrouping.PERIOD
                else -> DataGrouping.DAY
            },
        )
    }
    var agg by remember(metricUid) {
        mutableStateOf(if (isEvent) DataAgg.SUM else DataAgg.AVG)
    }
    val buckets = remember(entries, grouping, period) {
        buildBuckets(entries, grouping, period = period)
    }
    val summary = remember(entries) { summarise(entries) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, modifier = Modifier.handCursor()) { Text("← Metrics") }
            Spacer(Modifier.width(8.dp))
            Text(metricRow.metricLabel(), style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(10.dp))

        if (entries.isEmpty()) {
            EmptyHint("Nothing recorded for this metric yet.")
            return@Column
        }

        // Headline figures first: the summary is what most visits are for.
        StatStrip(summary, duration, type, metricRow.strOrNull("unit"))
        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DataGrouping.entries.forEach { g ->
                // "By period" is only offered when the metric HAS periods —
                // otherwise it would silently mean the same as "by day".
                if (g == DataGrouping.PERIOD && !period.hasPeriod) return@forEach
                FilterChip(
                    selected = grouping == g,
                    onClick = { grouping = g },
                    label = { Text(g.label) },
                    modifier = Modifier.handCursor(),
                )
            }
        }
        period.describe()?.takeIf { grouping == DataGrouping.PERIOD }?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))

        // Aggregation only means something when there are numbers to combine
        // AND we are bucketing at all.
        val numeric = buckets.any { it.values.isNotEmpty() }
        if (numeric && grouping != DataGrouping.RAW) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DataAgg.entries.forEach { a ->
                    FilterChip(
                        selected = agg == a,
                        onClick = { agg = a },
                        label = { Text(a.label) },
                        modifier = Modifier.handCursor(),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // The per-type views, shared with the phone (:ui-core
        // MetricDataViews.kt) so a metric's history reads the same on both.
        MetricDataView(
            view = dataViewFor(
                isAlarm = type == PanelInputType.ALARM,
                isNumeric = type == PanelInputType.NUMERIC ||
                    type == PanelInputType.INTEGER || type == PanelInputType.DURATION,
                isBool = type == PanelInputType.BOOLEAN,
                isTextual = type == PanelInputType.STRING ||
                    type == PanelInputType.MULTIPLE_CHOICE,
                grouping = grouping,
                isEvent = isEvent,
            ),
            entries = entries,
            buckets = buckets,
            agg = agg,
            goal = goal,
            unit = metricRow.strOrNull("unit"),
            duration = duration,
        )

        if (grouping == DataGrouping.RAW) {
            Spacer(Modifier.height(12.dp))
            RawEntries(entries, duration, type)
        } else {
            Spacer(Modifier.height(10.dp))
            BucketList(buckets, agg, numeric, duration)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StatStrip(
    summary: com.eumeter.ui.data.DataSummary,
    duration: Boolean,
    type: PanelInputType,
    unit: String?,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Stat("Entries", summary.entryCount.toString())
        if (type == PanelInputType.BOOLEAN) {
            Stat("Yes", summary.yesCount.toString())
            Stat("No", (summary.entryCount - summary.yesCount).toString())
        }
        summary.total?.let { Stat("Total", formatMetricValue(it, duration) + unitSuffix(unit, duration)) }
        summary.average?.let { Stat("Average", formatMetricValue(it, duration) + unitSuffix(unit, duration)) }
        summary.min?.let { Stat("Lowest", formatMetricValue(it, duration) + unitSuffix(unit, duration)) }
        summary.max?.let { Stat("Highest", formatMetricValue(it, duration) + unitSuffix(unit, duration)) }
        summary.firstAt?.let { Stat("Since", formatAt(it, null, "yyyy-MM-dd")) }
    }
}

private fun unitSuffix(unit: String?, duration: Boolean): String =
    if (duration || unit.isNullOrBlank()) "" else " $unit"

@Composable
private fun Stat(label: String, value: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/**
 * A bar per bucket.
 *
 * Bars are drawn from a shared maximum so their HEIGHTS are comparable — the
 * one thing a chart of this kind has to get right. A bucket with no numeric
 * value still gets a slot, so gaps in the record read as gaps rather than
 * being silently closed up.
 */
@Composable
private fun BucketChart(
    buckets: List<DataBucket>,
    agg: DataAgg,
    numeric: Boolean,
    accent: Color,
    duration: Boolean,
    modifier: Modifier = Modifier,
) {
    if (buckets.isEmpty()) {
        EmptyHint("Nothing in this range.")
        return
    }
    val values = buckets.map { b ->
        if (numeric) aggregate(b, agg) else b.count.toDouble()
    }
    val top = values.filterNotNull().maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
    val grid = MaterialTheme.colorScheme.outlineVariant

    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            val n = buckets.size
            val slot = size.width / n
            val barWidth = (slot * 0.7f).coerceAtMost(48f)
            // A faint baseline, so a chart of small values still reads as
            // sitting on something rather than floating.
            drawLine(
                color = grid,
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
                strokeWidth = 1f,
            )
            values.forEachIndexed { i, v ->
                val value = v ?: return@forEachIndexed
                val h = (value / top * size.height).toFloat().coerceIn(0f, size.height)
                val x = i * slot + (slot - barWidth) / 2f
                drawRect(
                    color = accent,
                    topLeft = Offset(x, size.height - h),
                    size = androidx.compose.ui.geometry.Size(barWidth, h),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            // Only the ends are labelled: a label per bar becomes unreadable
            // the moment there are more than a handful.
            Text(buckets.first().label, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(
                "max ${formatMetricValue(top, duration)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            if (buckets.size > 1) {
                Text(buckets.last().label, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun BucketList(
    buckets: List<DataBucket>,
    agg: DataAgg,
    numeric: Boolean,
    duration: Boolean,
) {
    ScrollableList(Modifier.fillMaxSize()) {
        items(buckets.reversed()) { b ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(b.label, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.weight(1f))
                    val shown = if (numeric) {
                        aggregate(b, agg)?.let { formatMetricValue(it, duration) } ?: "—"
                    } else {
                        b.count.toString()
                    }
                    Text(shown, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "${b.count} ${if (b.count == 1) "entry" else "entries"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RawEntries(
    entries: List<com.eumeter.ui.model.PanelEntry>,
    duration: Boolean,
    type: PanelInputType,
) {
    ScrollableList(Modifier.fillMaxSize()) {
        items(entries.reversed()) { e ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        formatAt(e.timestamp, e.tzOffsetMin),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    val shown = when {
                        e.valueBool != null -> if (e.valueBool == true) "yes" else "no"
                        e.valueNumeric != null -> formatMetricValue(e.valueNumeric!!, duration)
                        e.valueInt != null -> formatMetricValue(e.valueInt!!.toDouble(), duration)
                        !e.valueText.isNullOrBlank() -> e.valueText!!
                        else -> "—"
                    }
                    Text(shown, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

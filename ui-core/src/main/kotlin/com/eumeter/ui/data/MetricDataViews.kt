package com.eumeter.ui.data

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelEntry

/**
 * The per-type data views — what a metric's history actually looks like.
 *
 * Ported from the phone's MetricDataScreen, which is the spec, and shared so
 * the desktop shows the SAME reading of the same history rather than a
 * simpler one of its own. Each view is chosen by the metric's type and
 * semantics; the choice itself is [dataViewFor].
 *
 * The distinction that runs through all of them: an EVENT metric's entries
 * are increments (the story is totals and per-period bars), while a STATE
 * metric's value holds until changed (the story is time-weighted — how long
 * each value held, never a count of how often it was typed).
 */

/** Which view a metric's history gets. */
enum class DataView {
    ALARM,
    EVENT_RAW, NUMERIC_RAW, NUMERIC_BUCKETS,
    BOOLEAN_STATE_RAW, BOOLEAN_RAW, BOOLEAN_BUCKETS,
    VALUE_TIME_SHARES, VALUE_FREQUENCIES, COUNT_BUCKETS,
    NONE,
}

/** The phone's `when` block, as a decision the desktop can share. */
fun dataViewFor(
    isAlarm: Boolean,
    isNumeric: Boolean,
    isBool: Boolean,
    isTextual: Boolean,
    grouping: DataGrouping,
    isEvent: Boolean,
): DataView {
    val raw = grouping == DataGrouping.RAW
    return when {
        isAlarm -> DataView.ALARM
        isNumeric && raw && isEvent -> DataView.EVENT_RAW
        isNumeric && raw -> DataView.NUMERIC_RAW
        isNumeric -> DataView.NUMERIC_BUCKETS
        // Until-changed booleans: counting yes-vs-no is meaningless (an
        // alternator is 50/50 BY DEFINITION) — the story is TIME in each
        // state. Event booleans keep their counts.
        isBool && raw && !isEvent -> DataView.BOOLEAN_STATE_RAW
        isBool && raw -> DataView.BOOLEAN_RAW
        isBool -> DataView.BOOLEAN_BUCKETS
        isTextual && raw && !isEvent -> DataView.VALUE_TIME_SHARES
        isTextual && raw -> DataView.VALUE_FREQUENCIES
        isTextual -> DataView.COUNT_BUCKETS
        else -> DataView.NONE
    }
}

/** Renders the view [dataViewFor] chose. */
@Composable
fun MetricDataView(
    view: DataView,
    entries: List<PanelEntry>,
    buckets: List<DataBucket>,
    agg: DataAgg,
    goal: GoalInfo?,
    unit: String?,
    duration: Boolean,
) {
    when (view) {
        DataView.ALARM -> AlarmView(entries)
        DataView.EVENT_RAW -> EventRaw(entries, duration)
        DataView.NUMERIC_RAW -> NumericRaw(entries, goal, duration)
        DataView.NUMERIC_BUCKETS -> NumericBuckets(buckets, agg, goal, unit, duration)
        DataView.BOOLEAN_STATE_RAW -> BooleanStateRaw(entries)
        DataView.BOOLEAN_RAW -> BooleanRaw(entries)
        DataView.BOOLEAN_BUCKETS -> BooleanBuckets(buckets, goal)
        DataView.VALUE_TIME_SHARES -> ValueTimeShares(entries)
        DataView.VALUE_FREQUENCIES -> ValueFrequencies(entries)
        DataView.COUNT_BUCKETS -> CountBuckets(buckets, goal)
        DataView.NONE -> Unit
    }
}

@Composable
fun StatChip(label: String, value: String, accent: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = if (accent) MaterialTheme.colorScheme.tertiary
            else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SmallCaption(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AlarmView(entries: List<PanelEntry>) {
    if (entries.isEmpty()) return
    val s = alarmStatsOf(entries)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        StatChip("rings", s.rings.toString())
        StatChip("answered", s.answered.toString())
        StatChip("missed", s.missed.toString(), accent = s.missed > 0)
        if (s.latencies.isNotEmpty()) {
            StatChip("avg response", formatDurationSecs(s.latencies.average().toLong()))
        }
    }
    // Typical turn-off clock time: mean time-of-day of (ring + latency).
    s.typicalOffMinuteOfDay?.takeIf { !com.eumeter.look.EuClock.hidden }?.let { avg ->
        Spacer(Modifier.height(8.dp))
        SmallCaption(
            "typical turn-off time %02d:%02d — each entry sits at its ring time; off = ring + response"
                .format(avg / 60, avg % 60),
        )
    }
    Spacer(Modifier.height(4.dp))
}

/**
 * Event/accumulate raw view: individual entries are increments, so per-entry
 * min/max/avg is noise — the story is the RUNNING TOTAL.
 */
@Composable
private fun EventRaw(entries: List<PanelEntry>, duration: Boolean) {
    val values = numericSeries(entries).map { it.second }
    if (values.isEmpty()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        StatChip("entries", values.size.toString())
        StatChip("total", formatMetricValue(values.sum(), duration))
        StatChip("largest", formatMetricValue(values.max(), duration))
        StatChip("avg/entry", formatMetricValue(values.average(), duration))
    }
    Spacer(Modifier.height(10.dp))
    LineChart(cumulative(values).takeLast(120), null)
    SmallCaption("running total" + if (values.size > 120) " — last 120 entries" else "")
    // WHEN IN THE WEEK (the family's one drawing, eu-look; eumessages' Mirror uses it too):
    // once there are enough to show a shape, on the clock each one happened on
    val logged = entries.loggedOnly().filter { (it.valueNumeric ?: it.valueInt?.toDouble()) != null }
    if (logged.size >= 12) {
        Spacer(Modifier.height(14.dp))
        com.eumeter.look.EuWeekHours(
            com.eumeter.look.EuWeekHoursData.of(
                logged.map { it.timestamp to (it.valueNumeric ?: it.valueInt!!.toDouble()) },
            ) { i -> logged[i].tzOffsetMin },
        )
        SmallCaption("when in the week — each square an hour, fuller where more fell")
    }
}

/** State-style raw series: every entry as a point on the line. */
@Composable
private fun NumericRaw(entries: List<PanelEntry>, goal: GoalInfo?, duration: Boolean) {
    val pairs = numericSeries(entries)
    val values = pairs.map { it.second }
    if (values.isEmpty()) return
    // State semantics: a value HOLDS until changed — the honest average is
    // time-weighted. A week at 80 then one reading of 79 is not "79.5".
    val weights = timeWeights(pairs)
    val totalMs = weights.values.sum().coerceAtLeast(1L)
    val twAvg = weights.entries.sumOf { (v, ms) -> v * ms.toDouble() } / totalMs
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        StatChip("latest", formatMetricValue(values.last(), duration))
        StatChip("avg over time", formatMetricValue(twAvg, duration))
        StatChip("min", formatMetricValue(values.min(), duration))
        StatChip("max", formatMetricValue(values.max(), duration))
        goal?.threshold?.let { t ->
            val met = values.count { v -> if (goal.over) v >= t else v <= t }
            StatChip("met goal", "$met/${values.size}", accent = true)
        }
    }
    Spacer(Modifier.height(10.dp))
    LineChart(values.takeLast(90), goal?.threshold)
    if (values.size > 90) SmallCaption("last 90 entries")
}

/** Event-style bucketed view: one bar per period, goal-aware colouring. */
@Composable
private fun NumericBuckets(
    buckets: List<DataBucket>,
    agg: DataAgg,
    goal: GoalInfo?,
    unit: String?,
    duration: Boolean,
) {
    val points = buckets.mapNotNull { b -> aggregate(b, agg)?.let { b.label to it } }
    if (points.isEmpty()) return
    val values = points.map { it.second }
    val met: List<Boolean>? = goal?.threshold?.let { t ->
        values.map { v -> if (goal.over) v >= t else v <= t }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        StatChip("periods", points.size.toString())
        StatChip("${agg.label.lowercase()}/period", formatMetricValue(values.average(), duration))
        // Descriptive, never normative: the user may be minimizing, targeting
        // a value, or anything else — "highest" is true either way.
        StatChip("highest", formatMetricValue(values.max(), duration))
        met?.let { StatChip("met goal", "${it.count { m -> m }}/${it.size}", accent = true) }
    }
    Spacer(Modifier.height(10.dp))
    BarChart(values.takeLast(60), met?.takeLast(60), goal?.threshold)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        SmallCaption(points.first().first)
        unit?.takeIf { it.isNotBlank() }?.let { SmallCaption(it) }
        SmallCaption(points.last().first)
    }
}

/**
 * Until-changed yes/no: the informative numbers are the SHARE OF TIME spent
 * in each state, how often it switches, and how long the current state has
 * held — never the alternator's tautological 50/50 count.
 */
@Composable
private fun BooleanStateRaw(entries: List<PanelEntry>) {
    val states = booleanSeries(entries)
    if (states.isEmpty()) return
    val weights = timeWeights(states)
    val yesMs = weights[true] ?: 0L
    val noMs = weights[false] ?: 0L
    val total = (yesMs + noMs).coerceAtLeast(1L)
    val switches = states.zipWithNext().count { (a, b) -> a.second != b.second }
    val current = states.last()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        StatChip("time yes", "%.0f%%".format(yesMs * 100.0 / total))
        StatChip("time no", "%.0f%%".format(noMs * 100.0 / total))
        StatChip("switches", switches.toString())
        StatChip(
            if (current.second) "yes for" else "no for",
            formatStateSpan(System.currentTimeMillis() - current.first),
            accent = true,
        )
    }
    Spacer(Modifier.height(10.dp))
    // One band, segments proportional to time in state — the actual shape of
    // the metric's life, not a dot per toggle.
    Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
        val now = System.currentTimeMillis()
        val spans = states.zipWithNext { a, b -> Triple(a.second, a.first, b.first) } +
            Triple(current.second, current.first, now)
        val windowStart = states.first().first
        spans.takeLast(80).forEach { (v, s0, e0) ->
            val w = ((e0 - s0).toFloat() / (now - windowStart).coerceAtLeast(1L)).coerceAtLeast(0.002f)
            Box(
                Modifier.weight(w).fillMaxHeight().background(
                    if (v) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                ),
            )
        }
    }
    SmallCaption("time in state, first entry → now")
}

/** Until-changed text/choice: values by SHARE OF TIME held, not tap counts. */
@Composable
private fun ValueTimeShares(entries: List<PanelEntry>) {
    val states = textSeries(entries)
    if (states.isEmpty()) return
    val weights = timeWeights(states)
    val total = weights.values.sum().coerceAtLeast(1L)
    val rows = weights.entries.sortedByDescending { it.value }
    Text(
        text = "Values by share of time",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(4.dp))
    rows.take(8).forEach { (value, ms) ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .width((80L * ms / total).coerceAtLeast(6L).toInt().dp)
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "%.0f%% · %s".format(ms * 100.0 / total, formatStateSpan(ms)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    SmallCaption("share of time each value held, first entry → now")
}

@Composable
private fun BooleanRaw(entries: List<PanelEntry>) {
    val bools = entries.sortedBy { it.timestamp }.mapNotNull { it.valueBool }
    if (bools.isEmpty()) return
    val yes = bools.count { it }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        StatChip("yes", yes.toString())
        StatChip("no", (bools.size - yes).toString())
        StatChip("yes rate", "%.0f%%".format(yes * 100.0 / bools.size))
        StatChip("current run", bools.reversed().takeWhile { it == bools.last() }.size.toString())
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        bools.takeLast(30).forEach { b ->
            Box(
                Modifier.size(10.dp).clip(CircleShape).background(
                    if (b) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                ),
            )
        }
    }
}

/** Yes-count per period; goal countTarget marks periods met. */
@Composable
private fun BooleanBuckets(buckets: List<DataBucket>, goal: GoalInfo?) {
    if (buckets.isEmpty()) return
    val values = buckets.map { it.yesCount.toDouble() }
    val met: List<Boolean>? = goal?.countTarget?.let { t -> buckets.map { it.yesCount >= t } }
        ?: buckets.map { it.yesCount > 0 }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        StatChip("periods", buckets.size.toString())
        StatChip("yes total", buckets.sumOf { it.yesCount }.toString())
        StatChip(
            if (goal?.countTarget != null) "met goal" else "periods with a yes",
            "${met?.count { it } ?: 0}/${buckets.size}",
            accent = true,
        )
    }
    Spacer(Modifier.height(10.dp))
    BarChart(values.takeLast(60), met?.takeLast(60), goal?.countTarget?.toDouble())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        SmallCaption(buckets.first().label)
        SmallCaption(buckets.last().label)
    }
}

/** Entries-per-period for text/choice metrics. */
@Composable
private fun CountBuckets(buckets: List<DataBucket>, goal: GoalInfo?) {
    if (buckets.isEmpty()) return
    val values = buckets.map { it.count.toDouble() }
    val met = goal?.countTarget?.let { t -> buckets.map { it.count >= t } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        StatChip("periods", buckets.size.toString())
        StatChip("entries", buckets.sumOf { it.count }.toString())
        met?.let { StatChip("met goal", "${it.count { m -> m }}/${it.size}", accent = true) }
    }
    Spacer(Modifier.height(10.dp))
    BarChart(values.takeLast(60), met?.takeLast(60), goal?.countTarget?.toDouble())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        SmallCaption(buckets.first().label)
        SmallCaption(buckets.last().label)
    }
}

@Composable
private fun ValueFrequencies(entries: List<PanelEntry>) {
    val counts = valueFrequencies(entries)
    if (counts.isEmpty()) return
    val maxCount = counts.first().second
    Text(
        text = "Values by frequency",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(4.dp))
    counts.take(8).forEach { (value, count) ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .width((80 * count / maxCount).coerceAtLeast(6).dp)
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (counts.size > 8) SmallCaption("+ ${counts.size - 8} more values")
}

// ── Charts ──────────────────────────────────────────────────────────────────

@Composable
fun LineChart(values: List<Double>, threshold: Double?) {
    if (values.size < 2) return
    val lineColor = MaterialTheme.colorScheme.primary
    val fillColor = lineColor.copy(alpha = 0.12f)
    val goalColor = MaterialTheme.colorScheme.tertiary
    val bg = MaterialTheme.colorScheme.surfaceContainerLow
    Canvas(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(8.dp)).background(bg)) {
        val min = minOf(values.min(), threshold ?: values.min())
        val max = maxOf(values.max(), threshold ?: values.max())
        val span = (max - min).takeIf { it > 0 } ?: 1.0
        val pad = 8.dp.toPx()
        fun y(v: Double) = pad + (1f - ((v - min) / span).toFloat()) * (size.height - 2 * pad)
        val stepX = size.width / (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v -> if (i == 0) path.moveTo(0f, y(v)) else path.lineTo(i * stepX, y(v)) }
        val fill = Path().apply {
            addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }
        drawPath(fill, fillColor)
        drawPath(path, lineColor, style = Stroke(width = 2.dp.toPx()))
        threshold?.let { t ->
            drawLine(
                color = goalColor,
                start = Offset(0f, y(t)),
                end = Offset(size.width, y(t)),
                strokeWidth = 1.5.dp.toPx(),
            )
        }
    }
}

@Composable
fun BarChart(values: List<Double>, met: List<Boolean>?, threshold: Double?) {
    if (values.isEmpty()) return
    val metColor = MaterialTheme.colorScheme.primary
    val unmetColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    val goalColor = MaterialTheme.colorScheme.tertiary
    val bg = MaterialTheme.colorScheme.surfaceContainerLow
    Canvas(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(8.dp)).background(bg)) {
        val maxV = maxOf(values.max(), threshold ?: values.max()).takeIf { it > 0 } ?: 1.0
        val pad = 8.dp.toPx()
        val slot = size.width / values.size
        val barW = (slot * 0.7f).coerceAtLeast(2f)
        values.forEachIndexed { i, v ->
            val h = ((v / maxV).toFloat() * (size.height - 2 * pad)).coerceAtLeast(2f)
            drawRoundRect(
                color = if (met?.getOrNull(i) == true || met == null) metColor else unmetColor,
                topLeft = Offset(i * slot + (slot - barW) / 2, size.height - pad - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
        }
        threshold?.let { t ->
            val y = size.height - pad - ((t / maxV).toFloat() * (size.height - 2 * pad))
            drawLine(goalColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5.dp.toPx())
        }
    }
}

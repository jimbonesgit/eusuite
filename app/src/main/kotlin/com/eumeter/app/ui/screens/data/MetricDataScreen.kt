package com.eumeter.app.ui.screens.data

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.entity.AnnotatedKind
import com.eumeter.app.data.local.entity.AnnotationEntity
import com.eumeter.app.domain.effectiveEntrySemantics
import com.eumeter.app.domain.effectiveResetMode
import com.eumeter.app.domain.periodAnchorMs
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.ui.util.label
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject

// ── View choices ──────────────────────────────────────────────────────────────
// The user picks how to see the data; semantics only choose the STARTING view.
// (Event metrics default to their reset period's bucket + Sum; state metrics
// default to the raw series + Avg when grouped. Never forced — always
// switchable, per the "let users choose" principle.)

enum class DataGrouping(val label: String) {
    RAW("Each entry"), PERIOD("By period"), DAY("By day"), WEEK("By week"), MONTH("By month")
}

/**
 * The metric's own period configuration — the EXACT anchors the reset engine
 * uses, so data views and reset boundaries can never disagree. Custom times
 * ("06:00"), weekday anchors ("THU 06:00", "MON,THU 06:00") and day-of-month
 * anchors ("1,15 06:00") all bucket precisely; rolling windows bucket by
 * their exact width.
 */
data class MetricPeriodInfo(
    val resetMode      : String,          // "fixed" | "rolling" | "none"
    val anchor         : String?,         // fixed: the raw anchor string
    val rollingWindowMs: Long?,           // rolling: exact window width
    val anchorMinutes  : Int?,            // time-of-day portion, for day splits
    val weekday        : Int?,            // single weekday anchor (Calendar.DAY_OF_WEEK)
    val dayOfMonth     : Int?,            // single day-of-month anchor
) {
    val hasPeriod: Boolean get() = resetMode == "fixed" || resetMode == "rolling"

    /** Human description of the split rule — shown so timing is never opaque. */
    fun describe(): String? = when {
        resetMode == "fixed" && anchor != null   -> "periods split at $anchor"
        resetMode == "rolling" && rollingWindowMs != null -> {
            val h = rollingWindowMs / 3_600_000.0
            if (h >= 24 && h % 24 == 0.0) "rolling ${ (h / 24).toInt() }-day window"
            else "rolling ${if (h == h.toLong().toDouble()) h.toLong().toString() else "%.1f".format(h)}h window"
        }
        else -> null
    }
}

enum class DataAgg(val label: String) { SUM("Sum"), AVG("Avg"), LAST("Last"), MIN("Min"), MAX("Max") }

/** Parsed goal context from the metric's config — display only, never gating. */
data class GoalInfo(
    val summary    : String,
    val threshold  : Double? = null,
    val over       : Boolean = true,
    val countTarget: Int?    = null,
)

@HiltViewModel
class MetricDataViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val metricRepository: MetricRepository,
    tagRepository: com.eumeter.app.domain.repository.TagRepository,
    annotationDao: AnnotationDao,
    settings: SettingsDataStore,
) : ViewModel() {

    val metricId: Long = checkNotNull(savedStateHandle["metricId"])

    private val _metric = MutableStateFlow<Metric?>(null)
    val metric: StateFlow<Metric?> = _metric.asStateFlow()

    private val _grouping = MutableStateFlow(DataGrouping.RAW)
    val grouping: StateFlow<DataGrouping> = _grouping.asStateFlow()
    fun setGrouping(g: DataGrouping) { _grouping.value = g }

    private val _agg = MutableStateFlow(DataAgg.SUM)
    val agg: StateFlow<DataAgg> = _agg.asStateFlow()
    fun setAgg(a: DataAgg) { _agg.value = a }

    /** True when this metric's entries are events (accumulate/timestamped) vs a state. */
    private val _isEvent = MutableStateFlow(false)
    val isEvent: StateFlow<Boolean> = _isEvent.asStateFlow()

    private val _periodInfo = MutableStateFlow(
        MetricPeriodInfo("none", null, null, null, null, null)
    )
    val periodInfo: StateFlow<MetricPeriodInfo> = _periodInfo.asStateFlow()

    val goal = MutableStateFlow<GoalInfo?>(null)

    init {
        viewModelScope.launch {
            val m = metricRepository.getMetricById(metricId) ?: return@launch
            _metric.value = m
            val cfg = runCatching { JSONObject(m.config ?: "{}") }.getOrDefault(JSONObject())
            val semantics = effectiveEntrySemantics(cfg, m.inputType)
            val resetMode = effectiveResetMode(cfg, m.inputType)
            _isEvent.value = semantics == "event"

            // Parse the metric's EXACT period configuration (same grammar the
            // reset engine reads) so bucketing honours custom anchors.
            val anchorRaw = cfg.optString("periodResetAnchor", "").trim().ifBlank { null }
            val parts     = anchorRaw?.split(" ").orEmpty()
            val timePart  = if (parts.size >= 2) parts[1] else parts.firstOrNull()?.takeIf { it.contains(":") }
            val anchorMin = timePart?.split(":")?.let { tp ->
                (tp.getOrNull(0)?.trim()?.toIntOrNull() ?: return@let null)?.let { h ->
                    h * 60 + (tp.getOrNull(1)?.trim()?.toIntOrNull() ?: 0)
                }
            }
            val dayPart   = if (parts.size >= 2) parts[0] else null
            val weekdayMap = mapOf(
                "MON" to Calendar.MONDAY, "TUE" to Calendar.TUESDAY, "WED" to Calendar.WEDNESDAY,
                "THU" to Calendar.THURSDAY, "FRI" to Calendar.FRIDAY,
                "SAT" to Calendar.SATURDAY, "SUN" to Calendar.SUNDAY,
            )
            val weekdays  = dayPart?.takeIf { it.any { c -> c.isLetter() } }
                ?.split(",")?.mapNotNull { weekdayMap[it.trim().uppercase()] }.orEmpty()
            val monthDays = dayPart?.takeIf { it.none { c -> c.isLetter() } }
                ?.split(",")?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
            val windowMs  = if (resetMode == "rolling")
                (cfg.optDouble("periodHours", 24.0) * 3_600_000.0).toLong() else null
            _periodInfo.value = MetricPeriodInfo(
                resetMode       = resetMode,
                anchor          = if (resetMode == "fixed") (anchorRaw ?: "04:00") else null,
                rollingWindowMs = windowMs,
                anchorMinutes   = anchorMin,
                weekday         = weekdays.singleOrNull(),
                dayOfMonth      = monthDays.singleOrNull(),
            )

            // Default view = the metric's own shape: events bucket by their
            // EXACT period; states show the raw series.
            _grouping.value = when {
                semantics != "event"                  -> DataGrouping.RAW
                _periodInfo.value.hasPeriod           -> DataGrouping.PERIOD
                else                                  -> DataGrouping.DAY
            }
            _agg.value = if (semantics == "event") DataAgg.SUM else DataAgg.AVG
            goal.value = parseGoal(cfg)
        }
    }

    private fun parseGoal(cfg: JSONObject): GoalInfo? {
        cfg.optDouble("goalValue", Double.NaN).takeIf { !it.isNaN() }?.let { v ->
            val over = cfg.optString("goalDirection", "over") != "under"
            return GoalInfo(
                summary   = (if (over) "≥ " else "≤ ") + trimNum(v),
                threshold = v,
                over      = over,
            )
        }
        cfg.optInt("goalCount", -1).takeIf { it > 0 }?.let { c ->
            return GoalInfo(summary = "$c per period", countTarget = c)
        }
        cfg.optString("goalType").takeIf { it.startsWith("record-") }?.let {
            return GoalInfo(summary = "beat your record")
        }
        return null
    }

    /** Global week start as a Calendar.DAY_OF_WEEK constant. */
    val weekStartDay: StateFlow<Int> = settings.weekStartDay
        .map { d ->
            mapOf(
                "MON" to Calendar.MONDAY, "TUE" to Calendar.TUESDAY, "WED" to Calendar.WEDNESDAY,
                "THU" to Calendar.THURSDAY, "FRI" to Calendar.FRIDAY,
                "SAT" to Calendar.SATURDAY, "SUN" to Calendar.SUNDAY,
            )[d] ?: Calendar.MONDAY
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Calendar.MONDAY)

    /** Day-change time ("04:00") as ms offset — day buckets respect it. */
    val dayOffsetMs: StateFlow<Long> = settings.dayChangeTime
        .map { t ->
            val p = t.split(":")
            ((p.getOrNull(0)?.toLongOrNull() ?: 4L) * 60 + (p.getOrNull(1)?.toLongOrNull() ?: 0L)) * 60_000L
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 4 * 3_600_000L)

    val entries: StateFlow<List<MetricEntry>> = metricRepository.observeAllEntries()
        .map { all ->
            all.filter { it.metricId == metricId && !it.isReset && !it.isSummary }
                .sortedByDescending { it.timestamp }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Reset boundary rows. They are machinery, not data — excluded from
     *  [entries] — but the standing-note final-state walk needs them to know
     *  where each period CLOSED; without them every save collapses into one
     *  "current" entry and the period history never appears. */
    val resetRows: StateFlow<List<MetricEntry>> = metricRepository.observeAllEntries()
        .map { all -> all.filter { it.metricId == metricId && it.isReset } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val annotations: StateFlow<Map<Long, AnnotationEntity>> = annotationDao.observeAll()
        .map { list ->
            list.filter { it.entryKind == AnnotatedKind.METRIC_ENTRY.name }
                .associateBy { it.entryId }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val tagRepo = tagRepository
    fun addTag(name: String) {
        viewModelScope.launch { tagRepo.insert(name) }
    }

    /** Data-view entry editor: same repository path as the log (locks
     *  respected by the UI; tombstones/identity preserved by the repo). */
    fun saveEntry(entry: com.eumeter.app.domain.model.MetricEntry) {
        viewModelScope.launch { metricRepository.updateEntry(entry) }
    }

    /** Tombstone, never erase: the row stays in the record as deleted. */
    fun deleteEntry(entry: com.eumeter.app.domain.model.MetricEntry) {
        viewModelScope.launch { metricRepository.deleteEntry(entry) }
    }
}

// ── Bucketing (pure) ──────────────────────────────────────────────────────────

data class DataBucket(
    val startMs : Long,
    val label   : String,
    val values  : List<Double>,   // numeric values in bucket (empty for text)
    val count   : Int,            // entries in bucket
    val yesCount: Int,            // BOOLEAN yes entries in bucket
)

private fun bucketStart(
    ts          : Long,
    grouping    : DataGrouping,
    dayOffsetMs : Long,
    weekStartDay: Int,
    period      : MetricPeriodInfo,
): Long {
    if (grouping == DataGrouping.PERIOD) {
        // The metric's OWN periods, computed by the exact same function the
        // reset engine uses — custom times, weekday anchors (including
        // multiple, e.g. "MON,THU 06:00"), day-of-month anchors: all exact.
        period.anchor?.let { return periodAnchorMs(it, ts) }
        period.rollingWindowMs?.let { w ->
            return ((ts - dayOffsetMs).floorDiv(w)) * w + dayOffsetMs
        }
    }
    // Explicit day/week/month views: the GLOBAL calendar — the same
    // day-change time and week-start every cross-metric view shares, so any
    // two metrics' "By day" are always directly comparable. A metric's own
    // custom anchors live exclusively in its "By period" view above.
    val cal = Calendar.getInstance().apply { timeInMillis = ts - dayOffsetMs }
    cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
    when (grouping) {
        DataGrouping.WEEK  -> {
            cal.set(Calendar.DAY_OF_WEEK, weekStartDay)
            if (cal.timeInMillis > ts - dayOffsetMs) cal.add(Calendar.DAY_OF_MONTH, -7)
        }
        DataGrouping.MONTH -> cal.set(Calendar.DAY_OF_MONTH, 1)
        else               -> Unit
    }
    return cal.timeInMillis + dayOffsetMs
}

internal fun buildBuckets(
    entries     : List<MetricEntry>,
    grouping    : DataGrouping,
    dayOffsetMs : Long,
    weekStartDay: Int,
    period      : MetricPeriodInfo,
): List<DataBucket> {
    if (grouping == DataGrouping.RAW) return emptyList()
    val subDaily = grouping == DataGrouping.PERIOD &&
        (period.rollingWindowMs ?: Long.MAX_VALUE) < 24 * 3_600_000L
    val fmt = SimpleDateFormat(
        when {
            subDaily                        -> "MMM d HH:mm"
            grouping == DataGrouping.MONTH  -> "MMM yyyy"
            else                            -> "MMM d"
        },
        Locale.getDefault(),
    )
    return entries
        .groupBy {
            // Calendar groupings honour the day the USER experienced: shift by
            // the recorded offset so travel never re-files history under the
            // wrong day. Period/raw stay absolute — they must match the reset
            // engine's actual boundaries.
            val ts = if (grouping == DataGrouping.DAY || grouping == DataGrouping.WEEK || grouping == DataGrouping.MONTH)
                com.eumeter.app.domain.recordedLocalShift(it.timestamp, it.tzOffsetMin)
            else it.timestamp
            bucketStart(ts, grouping, dayOffsetMs, weekStartDay, period)
        }
        .map { (start, es) ->
            DataBucket(
                startMs  = start,
                label    = fmt.format(Date(start)),
                values   = es.mapNotNull { it.valueNumeric ?: it.valueInt?.toDouble() },
                count    = es.size,
                yesCount = es.count { it.valueBool == true },
            )
        }
        .sortedBy { it.startMs }
}

private fun aggregate(b: DataBucket, agg: DataAgg): Double? {
    if (b.values.isEmpty()) return null
    return when (agg) {
        DataAgg.SUM  -> b.values.sum()
        DataAgg.AVG  -> b.values.average()
        DataAgg.LAST -> b.values.last()
        DataAgg.MIN  -> b.values.min()
        DataAgg.MAX  -> b.values.max()
    }
}

private fun trimNum(d: Double): String =
    if (d == Math.round(d).toDouble() && kotlin.math.abs(d) < 1e15) Math.round(d).toString()
    else "%.2f".format(d)

/** Duration metrics store seconds — show them as durations, not bare numbers. */
private fun isDurationMetric(metric: Metric): Boolean =
    metric.inputType == Metric.InputType.DURATION || metric.inputType == Metric.InputType.ALARM

private fun formatMetricValue(d: Double, duration: Boolean): String =
    if (duration) com.eumeter.app.data.time.formatDurationSecs(Math.round(d))
    else trimNum(d)

// ── Screen ────────────────────────────────────────────────────────────────────

@Composable
fun MetricDataScreen(
    onBack        : () -> Unit,
    onOpenTimeline: (Long) -> Unit,
    viewModel     : MetricDataViewModel = hiltViewModel(),
) {
    val metric      by viewModel.metric.collectAsStateWithLifecycle()
    val entries     by viewModel.entries.collectAsStateWithLifecycle()
    val resetRows   by viewModel.resetRows.collectAsStateWithLifecycle()
    val annotations by viewModel.annotations.collectAsStateWithLifecycle()
    val grouping    by viewModel.grouping.collectAsStateWithLifecycle()
    val agg         by viewModel.agg.collectAsStateWithLifecycle()
    val isEvent     by viewModel.isEvent.collectAsStateWithLifecycle()
    val goal        by viewModel.goal.collectAsStateWithLifecycle()
    val periodInfo  by viewModel.periodInfo.collectAsStateWithLifecycle()
    val dayOffsetMs by viewModel.dayOffsetMs.collectAsStateWithLifecycle()
    val m = metric ?: return

    val dateFmt     = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }
    val dateTimeFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
    val isNumeric   = m.inputType == Metric.InputType.NUMERIC || m.inputType == Metric.InputType.INTEGER ||
                      m.inputType == Metric.InputType.DURATION
    val isAlarm     = m.inputType == Metric.InputType.ALARM
    val isBool      = m.inputType == Metric.InputType.BOOLEAN
    val isTextual   = m.inputType == Metric.InputType.STRING || m.inputType == Metric.InputType.MULTIPLE_CHOICE
    val isNote      = m.inputType.isNoteLike

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        // ── Header ────────────────────────────────────────────────────────
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text       = m.label(),
                    style      = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color      = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text  = buildString {
                        append(m.inputType.displayName)
                        m.unit?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                        append(" · ${entries.size} ${if (entries.size == 1) "entry" else "entries"}")
                        goal?.let { append(" · goal ${it.summary}") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { onOpenTimeline(m.id) }) { Text("Timeline") }
        }
        entries.takeIf { it.isNotEmpty() }?.let { list ->
            Text(
                text  = "${dateFmt.format(Date(list.last().timestamp))}  →  ${dateFmt.format(Date(list.first().timestamp))}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 48.dp),
            )
        }
        Spacer(Modifier.height(10.dp))

        if (entries.isEmpty()) {
            Text(
                text  = "Nothing logged yet. Every entry lands here, in the timeline, and in your backup.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }

        // ── View choice: how to slice the data. Defaults follow the metric's
        // own semantics (events bucket by their reset period; states show the
        // raw series) — but the choice is always the user's.
        if (!isNote) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DataGrouping.entries
                    .filter { it != DataGrouping.PERIOD || periodInfo.hasPeriod }
                    .forEach { g ->
                        FilterChip(
                            selected = grouping == g,
                            onClick  = { viewModel.setGrouping(g) },
                            label    = { Text(g.label) },
                        )
                    }
            }
            // Custom timing is never opaque: say exactly how periods split.
            if (grouping == DataGrouping.PERIOD) {
                periodInfo.describe()?.let {
                    Text(
                        text  = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (grouping != DataGrouping.RAW) {
                Text(
                    text  = "global calendar — same day/week boundaries as every other metric",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isNumeric && grouping != DataGrouping.RAW) {
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DataAgg.entries.forEach { a ->
                        FilterChip(
                            selected = agg == a,
                            onClick  = { viewModel.setAgg(a) },
                            label    = { Text(a.label) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        val weekStartDay by viewModel.weekStartDay.collectAsStateWithLifecycle()
        val buckets = remember(entries, grouping, dayOffsetMs, weekStartDay, periodInfo) {
            buildBuckets(entries, grouping, dayOffsetMs, weekStartDay, periodInfo)
        }

        val duration = remember(m.config) { isDurationMetric(m) }
        val isEvent = remember(m.config, m.inputType) {
            runCatching {
                com.eumeter.app.domain.effectiveEntrySemantics(
                    org.json.JSONObject(m.config ?: "{}"), m.inputType,
                ) == "event"
            }.getOrDefault(false)
        }
        when {
            isAlarm -> AlarmView(entries)
            isNumeric && grouping == DataGrouping.RAW && isEvent -> EventRaw(entries, duration)
            isNumeric && grouping == DataGrouping.RAW -> NumericRaw(entries, goal, duration)
            isNumeric -> NumericBuckets(buckets, agg, goal, m.unit, duration)
            // Until-changed booleans: counting yes-vs-no is meaningless (an
            // alternator is 50/50 BY DEFINITION) — the story is TIME in each
            // state. Event booleans keep their counts.
            isBool && grouping == DataGrouping.RAW && !isEvent -> BooleanStateRaw(entries)
            isBool && grouping == DataGrouping.RAW -> BooleanRaw(entries)
            isBool -> BooleanBuckets(buckets, goal)
            isTextual && grouping == DataGrouping.RAW && !isEvent -> ValueTimeShares(entries)
            isTextual && grouping == DataGrouping.RAW -> ValueFrequencies(entries)
            isTextual -> CountBuckets(buckets, goal)
            else -> {}
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        // ── Standing notes: Final states vs All edits ─────────────────────
        // A resetting note's real record is one FINAL state per period (the
        // essay, the report); the every-save version trail is the working
        // history behind it. Both are one tap away; final states default.
        var noteFinalOnly by remember(m.id) { mutableStateOf(isNote) }
        if (isNote) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = noteFinalOnly,
                    onClick  = { noteFinalOnly = true },
                    label    = { Text("Final states") },
                )
                FilterChip(
                    selected = !noteFinalOnly,
                    onClick  = { noteFinalOnly = false },
                    label    = { Text("All edits") },
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        Text(
            text  = when {
                isNote && noteFinalOnly -> "Entries — one final state per period, newest first"
                isNote                  -> "Versions — every save, newest first"
                else                    -> "Entries — newest first"
            },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))

        // Final states: walk oldest→newest; each reset closes a period at the
        // LAST prior save; the newest non-reset tail is the current entry.
        val noteFinals: List<Pair<MetricEntry, String>> = if (isNote && noteFinalOnly) {
            val cfg2 = remember(m.config) {
                runCatching { org.json.JSONObject(m.config ?: "{}") }.getOrDefault(org.json.JSONObject())
            }
            val anchor2    = cfg2.optString("periodResetAnchor", "").ifBlank { null }
            val rollingMs2 = cfg2.optDouble("periodHours", Double.NaN)
                .takeIf { !it.isNaN() }?.let { (it * 3_600_000.0).toLong() }
            val ordered = (entries + resetRows).filter { !it.isSummary }.sortedBy { it.timestamp }
            buildList {
                var lastEntry: MetricEntry? = null
                for (e in ordered) {
                    if (e.isReset) {
                        lastEntry?.takeIf { !it.valueText.isNullOrBlank() }?.let { fin ->
                            add(fin to com.eumeter.app.domain.periodLabelFor(anchor2, rollingMs2, e.timestamp))
                        }
                        lastEntry = null
                    } else lastEntry = e
                }
                lastEntry?.takeIf { !it.valueText.isNullOrBlank() }?.let { add(it to "current") }
            }.asReversed()
        } else emptyList()

        val shown = if (isNote && noteFinalOnly) noteFinals.map { it.first }.take(300) else entries.take(300)
        val noteLabels = noteFinals.associate { it.first.id to it.second }
        shown.forEachIndexed { entryIdx, e ->
            if (entryIdx > 0) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                )
            }
            if (isNote && noteFinalOnly) {
                Text(
                    text  = noteLabels[e.id].orEmpty() +
                        (e.note?.takeIf { it.isNotBlank() }?.let { "  ·  $it" } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            EntryRow(
                m, e, dateTimeFmt, annotations[e.id],
                onSaveEntry   = { viewModel.saveEntry(it) },
                availableTags = viewModel.availableTagNames.collectAsStateWithLifecycle().value,
                onCreateTag   = { viewModel.addTag(it) },
                onDeleteEntry = { viewModel.deleteEntry(it) },
            )
        }
        if (entries.size > 300) {
            Text(
                text  = "Showing the latest 300 of ${entries.size} — the timeline and your backup hold everything.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(48.dp))
    }
}

// ── Numeric views ─────────────────────────────────────────────────────────────

@Composable
private fun StatChip(label: String, value: String, accent: Boolean = false) {
    Column {
        Text(
            text       = value,
            style      = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color      = if (accent) MaterialTheme.colorScheme.primary
                         else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Alarm metrics: every entry is one ring event (timestamp = ring moment,
 * valueInt = seconds to turn-off, valueText = "off"/"missed"). Summarised in
 * the terms a user thinks in: how often it rang, how often they answered, how
 * fast, and when they actually turned it off (≈ wake time).
 */
@Composable
private fun AlarmView(entries: List<MetricEntry>) {
    if (entries.isEmpty()) return
    val rings    = entries.size
    val answered = entries.filter { it.valueText == "off" || (it.valueText == null && (it.valueInt != null || it.valueNumeric != null)) }
    val missed   = rings - answered.size
    val latencies = answered.mapNotNull { it.valueInt ?: it.valueNumeric?.toLong() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        StatChip("rings", rings.toString())
        StatChip("answered", answered.size.toString())
        StatChip("missed", missed.toString(), accent = missed > 0)
        if (latencies.isNotEmpty()) {
            StatChip("avg response", com.eumeter.app.data.time.formatDurationSecs(latencies.average().toLong()))
        }
    }
    // Typical turn-off clock time: mean time-of-day of (ring + latency).
    if (latencies.isNotEmpty()) {
        val offClockMins = answered.mapNotNull { e ->
            val lat = e.valueInt ?: e.valueNumeric?.toLong() ?: return@mapNotNull null
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = e.timestamp + lat * 1000L }
            cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        }
        if (offClockMins.isNotEmpty()) {
            val avg = offClockMins.average().toInt()
            Spacer(Modifier.height(8.dp))
            SmallCaption("typical turn-off time %02d:%02d — each entry sits at its ring time; off = ring + response".format(avg / 60, avg % 60))
        }
    }
    Spacer(Modifier.height(4.dp))
}

/**
 * Event/accumulate raw view: individual entries are increments, so per-entry
 * min/max/avg is noise — the story is the RUNNING TOTAL. Chips speak in
 * totals; the chart is the cumulative sum over time.
 */
@Composable
private fun EventRaw(entries: List<MetricEntry>, duration: Boolean) {
    val values = entries.sortedBy { it.timestamp }
        .mapNotNull { it.valueNumeric ?: it.valueInt?.toDouble() }
    if (values.isEmpty()) return
    val total = values.sum()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        StatChip("entries", values.size.toString())
        StatChip("total", formatMetricValue(total, duration))
        StatChip("largest", formatMetricValue(values.max(), duration))
        StatChip("avg/entry", formatMetricValue(values.average(), duration))
    }
    Spacer(Modifier.height(10.dp))
    // Cumulative running total — each entry lifts the line by its value.
    val cumulative = ArrayList<Double>(values.size).also { acc ->
        var run = 0.0
        values.forEach { v -> run += v; acc.add(run) }
    }
    LineChart(cumulative.takeLast(120), null)
    SmallCaption("running total" + if (values.size > 120) " — last 120 entries" else "")
}

/** State-style raw series: every entry as a point on the line. */
@Composable
private fun NumericRaw(entries: List<MetricEntry>, goal: GoalInfo?, duration: Boolean = false) {
    val pairs = entries.filter { !it.isReset && !it.isSummary }.sortedBy { it.timestamp }
        .mapNotNull { e -> (e.valueNumeric ?: e.valueInt?.toDouble())?.let { e.timestamp to it } }
    val values = pairs.map { it.second }
    if (values.isEmpty()) return
    // State semantics: a value HOLDS until changed — the honest average is
    // time-weighted. A week at 80 then one reading of 79 is not "79.5".
    val weights = timeWeights(pairs)
    val totalMs = weights.values.sum().coerceAtLeast(1L)
    val twAvg   = weights.entries.sumOf { (v, ms) -> v * ms.toDouble() } / totalMs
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
private fun NumericBuckets(buckets: List<DataBucket>, agg: DataAgg, goal: GoalInfo?, unit: String?, duration: Boolean = false) {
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

/** "3d 4h" / "5h 12m" / "42m" — humanised span for state durations. */
private fun fmtSpan(ms: Long): String {
    val m = ms / 60_000
    return when {
        m >= 60 * 24 -> "${m / (60 * 24)}d ${(m % (60 * 24)) / 60}h"
        m >= 60      -> "${m / 60}h ${m % 60}m"
        else         -> "${m}m"
    }
}

/** Duration each value held, first entry → now. */
private fun <T> timeWeights(pairs: List<Pair<Long, T>>): Map<T, Long> {
    if (pairs.isEmpty()) return emptyMap()
    val now = System.currentTimeMillis()
    val out = mutableMapOf<T, Long>()
    pairs.zipWithNext().forEach { (a, b) ->
        out[a.second] = (out[a.second] ?: 0L) + (b.first - a.first).coerceAtLeast(0L)
    }
    val last = pairs.last()
    out[last.second] = (out[last.second] ?: 0L) + (now - last.first).coerceAtLeast(0L)
    return out
}

/**
 * Until-changed yes/no: the informative numbers are the SHARE OF TIME spent
 * in each state, how often it switches, and how long the current state has
 * held — never the alternator's tautological 50/50 count.
 */
@Composable
private fun BooleanStateRaw(entries: List<MetricEntry>) {
    val states = entries.filter { !it.isReset && !it.isSummary }
        .sortedBy { it.timestamp }
        .mapNotNull { e -> e.valueBool?.let { e.timestamp to it } }
    if (states.isEmpty()) return
    val weights  = timeWeights(states)
    val yesMs    = weights[true] ?: 0L
    val noMs     = weights[false] ?: 0L
    val total    = (yesMs + noMs).coerceAtLeast(1L)
    val switches = states.zipWithNext().count { (a, b) -> a.second != b.second }
    val current  = states.last()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        StatChip("time yes", "%.0f%%".format(yesMs * 100.0 / total))
        StatChip("time no", "%.0f%%".format(noMs * 100.0 / total))
        StatChip("switches", switches.toString())
        StatChip(
            if (current.second) "yes for" else "no for",
            fmtSpan(System.currentTimeMillis() - current.first),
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
                    else MaterialTheme.colorScheme.outlineVariant
                ),
            )
        }
    }
    SmallCaption("time in state, first entry → now")
}

/** Until-changed text/choice: values by SHARE OF TIME held, not tap counts. */
@Composable
private fun ValueTimeShares(entries: List<MetricEntry>) {
    val states = entries.filter { !it.isReset && !it.isSummary }
        .sortedBy { it.timestamp }
        .mapNotNull { e -> e.valueText?.takeIf { it.isNotBlank() }?.let { e.timestamp to it } }
    if (states.isEmpty()) return
    val weights = timeWeights(states)
    val total   = weights.values.sum().coerceAtLeast(1L)
    val rows    = weights.entries.sortedByDescending { it.value }
    Text(
        text  = "Values by share of time",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(4.dp))
    rows.take(8).forEach { (value, ms) ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        ) {
            Text(
                text     = value,
                style    = MaterialTheme.typography.bodyMedium,
                color    = MaterialTheme.colorScheme.onSurface,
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
                text  = "%.0f%% · %s".format(ms * 100.0 / total, fmtSpan(ms)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    SmallCaption("share of time each value held, first entry → now")
}

@Composable
private fun BooleanRaw(entries: List<MetricEntry>) {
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
                    else MaterialTheme.colorScheme.outlineVariant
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

/** Entries-per-period for text/choice metrics (satisfaction counts welcome). */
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
private fun ValueFrequencies(entries: List<MetricEntry>) {
    val counts = entries.mapNotNull { it.valueText?.takeIf { t -> t.isNotBlank() } }
        .groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }
    if (counts.isEmpty()) return
    val maxCount = counts.first().value
    Text(
        text  = "Values by frequency",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(4.dp))
    counts.take(8).forEach { (value, count) ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        ) {
            Text(
                text     = value,
                style    = MaterialTheme.typography.bodyMedium,
                color    = MaterialTheme.colorScheme.onSurface,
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
                text  = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (counts.size > 8) SmallCaption("+ ${counts.size - 8} more values")
}

// ── Charts ────────────────────────────────────────────────────────────────────

@Composable
private fun SmallCaption(text: String) {
    Text(
        text  = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LineChart(values: List<Double>, threshold: Double?) {
    if (values.size < 2) return
    val lineColor  = MaterialTheme.colorScheme.primary
    val fillColor  = lineColor.copy(alpha = 0.12f)
    val goalColor  = MaterialTheme.colorScheme.tertiary
    val bg         = MaterialTheme.colorScheme.surfaceContainerLow
    Canvas(
        Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(8.dp)).background(bg),
    ) {
        val min = minOf(values.min(), threshold ?: values.min())
        val max = maxOf(values.max(), threshold ?: values.max())
        val span = (max - min).takeIf { it > 0 } ?: 1.0
        val pad = 8.dp.toPx()
        fun y(v: Double) = pad + (1f - ((v - min) / span).toFloat()) * (size.height - 2 * pad)
        val stepX = size.width / (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v -> if (i == 0) path.moveTo(0f, y(v)) else path.lineTo(i * stepX, y(v)) }
        val fill = Path().apply { addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(fill, fillColor)
        drawPath(path, lineColor, style = Stroke(width = 2.dp.toPx()))
        threshold?.let { t ->
            drawLine(
                color = goalColor,
                start = androidx.compose.ui.geometry.Offset(0f, y(t)),
                end   = androidx.compose.ui.geometry.Offset(size.width, y(t)),
                strokeWidth = 1.5.dp.toPx(),
            )
        }
    }
}

@Composable
private fun BarChart(values: List<Double>, met: List<Boolean>?, threshold: Double?) {
    if (values.isEmpty()) return
    val metColor   = MaterialTheme.colorScheme.primary
    val unmetColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    val goalColor  = MaterialTheme.colorScheme.tertiary
    val bg         = MaterialTheme.colorScheme.surfaceContainerLow
    Canvas(
        Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(8.dp)).background(bg),
    ) {
        val maxV = maxOf(values.max(), threshold ?: values.max()).takeIf { it > 0 } ?: 1.0
        val pad = 8.dp.toPx()
        val slot = size.width / values.size
        val barW = (slot * 0.7f).coerceAtLeast(2f)
        values.forEachIndexed { i, v ->
            val h = ((v / maxV).toFloat() * (size.height - 2 * pad)).coerceAtLeast(2f)
            drawRoundRect(
                color = if (met?.getOrNull(i) == true || met == null) metColor else unmetColor,
                topLeft = androidx.compose.ui.geometry.Offset(i * slot + (slot - barW) / 2, size.height - pad - h),
                size = androidx.compose.ui.geometry.Size(barW, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
            )
        }
        threshold?.let { t ->
            val y = size.height - pad - ((t / maxV).toFloat() * (size.height - 2 * pad))
            drawLine(goalColor, androidx.compose.ui.geometry.Offset(0f, y),
                androidx.compose.ui.geometry.Offset(size.width, y), strokeWidth = 1.5.dp.toPx())
        }
    }
}

// ── Entry rows ────────────────────────────────────────────────────────────────

@Composable
private fun EntryRow(
    metric    : Metric,
    e         : MetricEntry,
    dateFmt   : SimpleDateFormat,
    annotation: AnnotationEntity?,
    onSaveEntry: ((MetricEntry) -> Unit)? = null,
    availableTags: List<String> = emptyList(),
    onCreateTag: (String) -> Unit = {},
    onDeleteEntry: ((MetricEntry) -> Unit)? = null,
) {
    var expanded by remember(e.id) { mutableStateOf(false) }
    var showEdit by remember(e.id) { mutableStateOf(false) }
    var confirmDelete by remember(e.id) { mutableStateOf(false) }
    if (confirmDelete && onDeleteEntry != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title            = { Text("Delete entry?") },
            text             = {
                Text(
                    (if (e.editLockedAt != null) "This entry is edit-locked. " else "") +
                        "Deleting marks, never erases — the row stays in your record as deleted.",
                )
            },
            confirmButton    = {
                androidx.compose.material3.TextButton(onClick = { onDeleteEntry(e); confirmDelete = false }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton    = {
                androidx.compose.material3.TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
    }
    if (showEdit && onSaveEntry != null) {
        com.eumeter.app.ui.components.EntryEditSheet(
            metric        = metric,
            entry         = e,
            availableTags = availableTags,
            onCreateTag   = onCreateTag,
            onSave        = onSaveEntry,
            onDismiss     = { showEdit = false },
        )
    }
    val isNote = metric.inputType.isNoteLike
    val duration = remember(metric.config) { isDurationMetric(metric) }
    val isAlarmRow = metric.inputType == Metric.InputType.ALARM
    val value = when {
        isAlarmRow -> when {
            e.valueText == "missed" -> "missed"
            e.valueInt != null      -> "off after " + com.eumeter.app.data.time.formatDurationSecs(e.valueInt)
            else                    -> e.valueText.orEmpty()
        }
        e.valueNumeric != null -> formatMetricValue(e.valueNumeric, duration)
        e.valueInt     != null -> if (duration) com.eumeter.app.data.time.formatDurationSecs(e.valueInt) else e.valueInt.toString()
        e.valueBool    != null -> if (e.valueBool) "yes" else "no"
        else                   -> e.valueText.orEmpty()
    }
    Column(
        Modifier
            .fillMaxWidth()
            .let { if (isNote) it.clickable { expanded = !expanded } else it }
            .padding(vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                modifier = Modifier
                    .clickable(enabled = onSaveEntry != null && metric.inputType != Metric.InputType.ALARM) { showEdit = true }
                    .padding(end = 12.dp, top = 2.dp),
                // Rendered at the RECORDED offset — the wall-clock the user
                // lived. Tap the timestamp to edit the entry (lock-aware).
                // Entries from a different zone say so explicitly:
                // "Jul 12, 14:30 (+09:00)" — offset, not an acronym (acronyms
                // are ambiguous and not derivable from a stored offset).
                text     = run {
                    val base = com.eumeter.app.domain.formatAtRecordedOffset(
                        e.timestamp, e.tzOffsetMin, "MMM d, HH:mm",
                    ).substringBeforeLast(' ')
                    val away = e.tzOffsetMin != null &&
                        e.tzOffsetMin != com.eumeter.app.domain.currentTzOffsetMin(e.timestamp)
                    if (away) "$base (${com.eumeter.app.domain.zoneShortLabel(e.tzId, e.tzOffsetMin, e.timestamp)})" else base
                },
                style    = MaterialTheme.typography.labelSmall,
                color    = if (onSaveEntry != null && metric.inputType != Metric.InputType.ALARM)
                               MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                           else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text     = value.ifBlank { "—" },
                    style    = MaterialTheme.typography.bodyMedium,
                    color    = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (isNote && !expanded) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
                e.note?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text  = "“$it”",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                annotation?.text?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text  = "✎ $it",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                e.tags?.takeIf { it.isNotBlank() }?.let { t ->
                    Text(
                        text  = t.split(" ").filter { it.isNotBlank() }.joinToString(" ") { "#$it" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                    )
                }
                if (e.isBackfill) {
                    Text(
                        text  = "added later",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            // The edit affordance is a BUTTON, not an easter egg: every entry
            // row carries it, lock icon when the entry is edit-locked (the
            // sheet asks before opening a locked one).
            if (onSaveEntry != null && metric.inputType != Metric.InputType.ALARM) {
                androidx.compose.material3.IconButton(
                    onClick  = { showEdit = true },
                    modifier = Modifier.size(34.dp),
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = if (e.editLockedAt != null) Icons.Outlined.Lock else Icons.Outlined.Edit,
                        contentDescription = "Edit entry",
                        tint = if (e.editLockedAt != null) MaterialTheme.colorScheme.onSurfaceVariant
                               else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            if (onDeleteEntry != null) {
                androidx.compose.material3.IconButton(
                    onClick  = { confirmDelete = true },
                    modifier = Modifier.size(34.dp),
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = "Delete entry",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}

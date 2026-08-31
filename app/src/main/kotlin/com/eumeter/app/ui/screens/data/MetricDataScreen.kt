package com.eumeter.app.ui.screens.data

import com.eumeter.app.ui.toPanelEntry
import com.eumeter.app.ui.toPanelInputType
import com.eumeter.ui.data.DataAgg
import com.eumeter.ui.data.DataBucket
import com.eumeter.ui.data.DataGrouping
import com.eumeter.ui.data.GoalInfo
import com.eumeter.ui.data.MetricDataView
import com.eumeter.ui.data.MetricPeriodInfo
import com.eumeter.ui.data.StatChip
import com.eumeter.ui.data.buildBuckets
import com.eumeter.ui.data.dataViewFor
import com.eumeter.ui.data.formatMetricValue
import com.eumeter.ui.data.goalInfoOf
import com.eumeter.ui.data.isDurationLike
import com.eumeter.ui.data.periodInfoOf
import com.eumeter.ui.data.trimNum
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import com.eumeter.app.ui.label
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
        MetricPeriodInfo("none", null, null)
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

            // The metric's EXACT period configuration, read by the shared
            // parser so the desktop buckets identically.
            _periodInfo.value = periodInfoOf(m.config, resetMode)

            // Default view = the metric's own shape: events bucket by their
            // EXACT period; states show the raw series.
            _grouping.value = when {
                semantics != "event"                  -> DataGrouping.RAW
                _periodInfo.value.hasPeriod           -> DataGrouping.PERIOD
                else                                  -> DataGrouping.DAY
            }
            _agg.value = if (semantics == "event") DataAgg.SUM else DataAgg.AVG
            goal.value = goalInfoOf(m.config)
        }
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
            .navigationBarsPadding()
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
            buildBuckets(entries.map { it.toPanelEntry() }, grouping, dayOffsetMs, weekStartDay, periodInfo)
        }

        val duration = remember(m.config) { isDurationLike(m.inputType.toPanelInputType()) }
        val isEvent = remember(m.config, m.inputType) {
            runCatching {
                com.eumeter.app.domain.effectiveEntrySemantics(
                    org.json.JSONObject(m.config ?: "{}"), m.inputType,
                ) == "event"
            }.getOrDefault(false)
        }
        // The per-type views live in :ui-core (MetricDataViews.kt) so the
        // desktop shows the SAME reading of the same history.
        MetricDataView(
            view = dataViewFor(
                isAlarm = isAlarm, isNumeric = isNumeric, isBool = isBool,
                isTextual = isTextual, grouping = grouping, isEvent = isEvent,
            ),
            entries = entries.map { it.toPanelEntry() },
            buckets = buckets,
            agg = agg,
            goal = goal,
            unit = m.unit,
            duration = duration,
        )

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
    val duration = remember(metric.config) { isDurationLike(metric.inputType.toPanelInputType()) }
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

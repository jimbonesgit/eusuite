package com.eumeter.app.ui.screens.data

import com.eumeter.look.EuLabel
import com.eumeter.look.euBarBleed
import com.eumeter.app.ui.toPanelEntry
import com.eumeter.app.ui.toPanelInputType
import com.eumeter.ui.data.DataAgg
import com.eumeter.ui.data.DataBehindInput
import com.eumeter.ui.data.DataBehindPage
import com.eumeter.ui.data.DataBucket
import com.eumeter.ui.data.DataFigure
import com.eumeter.ui.data.DataGrouping
import com.eumeter.ui.data.dataBehind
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.eumeter.ui.time.periodAnchorMs
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.ui.label
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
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

/** One read of a metric's rows. */
data class MetricRows(
    /** The data: live entries, newest first. */
    val entries: List<MetricEntry>,
    /** Reset boundary rows. They are machinery, not data — excluded from
     *  [entries] — but the standing-note final-state walk needs them to know
     *  where each period CLOSED; without them every save collapses into one
     *  "current" entry and the period history never appears. */
    val resets: List<MetricEntry>,
    /** [entries] as the shared (:ui-core) views read them. */
    val panelEntries: List<com.eumeter.ui.model.PanelEntry>,
)

@HiltViewModel
class MetricDataViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val metricRepository: MetricRepository,
    tagRepository: com.eumeter.app.domain.repository.TagRepository,
    annotationDao: AnnotationDao,
    settings: SettingsDataStore,
    private val undoStore: com.eumeter.app.ui.EntryUndoStore,
) : ViewModel() {

    val metricId: Long = checkNotNull(savedStateHandle["metricId"])

    /** The id names nothing (deleted elsewhere, a stale widget or link):
     *  say so instead of loading forever. */
    private val _missing = MutableStateFlow(false)
    val missing: StateFlow<Boolean> = _missing.asStateFlow()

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
            val m = metricRepository.getMetricById(metricId)
            if (m == null) { _missing.value = true; return@launch }
            _metric.value = m
            val cfg = runCatching { JSONObject(m.config ?: "{}") }.getOrDefault(JSONObject())
            val semantics = effectiveEntrySemantics(cfg, m.inputType)
                .let { if (com.eumeter.ui.data.readsAsEvents(it, isDurationLike(m.inputType.toPanelInputType()))) "event" else it }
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

    // THIS METRIC'S ROWS ONLY. The full feed materialised every live row
    // of every metric — every saved version of every note's text — on each
    // write, twice over (here and for the reset rows), and filtered it on the
    // main thread. The per-metric query reads what the screen shows.
    private val ownRows: kotlinx.coroutines.flow.Flow<List<MetricEntry>> =
        metricRepository.observeEntriesForMetric(metricId)

    /** null until the first read lands: "still loading" is a different
     *  thing from "nothing logged", and the screen must not confuse them.
     *  Split, sorted and adapted here, off the main thread, once per read. */
    val rows: StateFlow<MetricRows?> = ownRows
        .map { all ->
            val entries = all.filter { !it.isReset && !it.isSummary }
                .sortedByDescending { it.timestamp }
            MetricRows(entries, all.filter { it.isReset }, entries.map { it.toPanelEntry() })
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val annotations: StateFlow<Map<Long, AnnotationEntity>> = annotationDao.observeAll()
        .map { list ->
            list.filter { it.entryKind == AnnotatedKind.METRIC_ENTRY.name }
                .associateBy { it.entryId }
        }
        .flowOn(Dispatchers.Default)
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
        viewModelScope.launch {
            metricRepository.deleteEntry(entry)
            undoStore.deleted(entry.metricId, _metric.value?.name.orEmpty(), entry)
        }
    }
}

// ── Screen ────────────────────────────────────────────────────────────────────

@Composable
fun MetricDataScreen(
    onBack        : () -> Unit,
    onOpenTimeline: (Long) -> Unit,
    /** Home's search, opened from here (null = no search button). */
    onSearchEverything: (() -> Unit)? = null,
    viewModel     : MetricDataViewModel = hiltViewModel(),
) {
    val metric        by viewModel.metric.collectAsStateWithLifecycle()
    val missing       by viewModel.missing.collectAsStateWithLifecycle()
    val rows          by viewModel.rows.collectAsStateWithLifecycle()
    val annotations   by viewModel.annotations.collectAsStateWithLifecycle()
    val grouping      by viewModel.grouping.collectAsStateWithLifecycle()
    val agg           by viewModel.agg.collectAsStateWithLifecycle()
    val goal          by viewModel.goal.collectAsStateWithLifecycle()
    val periodInfo    by viewModel.periodInfo.collectAsStateWithLifecycle()
    val dayOffsetMs   by viewModel.dayOffsetMs.collectAsStateWithLifecycle()
    val weekStartDay  by viewModel.weekStartDay.collectAsStateWithLifecycle()
    val availableTags by viewModel.availableTagNames.collectAsStateWithLifecycle()

    // Either may still be on its way. The page draws regardless: its frame
    // first, placeholders where the data will be, then the data.
    val m       = metric
    val loaded  = rows
    val entries = loaded?.entries.orEmpty()

    val dateFmt     = remember { SimpleDateFormat(com.eumeter.common.EuDate.PATTERN, Locale.getDefault()) }
    val clockHidden = com.eumeter.look.EuClock.hidden
    val dateTimeFmt = remember(clockHidden) { SimpleDateFormat(if (clockHidden) "yyyy/MM/dd" else "yyyy/MM/dd HH:mm", Locale.getDefault()) }
    val inputType   = m?.inputType
    val isNumeric   = inputType == Metric.InputType.NUMERIC || inputType == Metric.InputType.INTEGER ||
                      inputType == Metric.InputType.DURATION || inputType == Metric.InputType.TIMER
    val isAlarm     = inputType == Metric.InputType.ALARM
    val isBool      = inputType == Metric.InputType.BOOLEAN
    val isTextual   = inputType == Metric.InputType.STRING || inputType == Metric.InputType.MULTIPLE_CHOICE
    val isNote      = inputType?.isNoteLike == true

    val panelEntries = loaded?.panelEntries.orEmpty()
    // ONE "now" for the page and for the rows behind its figures: the periods run to now (and a rolling window is
    // counted back from it), so a bar and the entries it opens must be cut at the same moment.
    val pageNow = remember(m?.id, panelEntries, grouping) { System.currentTimeMillis() }
    val buckets = remember(m?.id, panelEntries, grouping, dayOffsetMs, weekStartDay, periodInfo, pageNow) {
        // Not before the metric is here: its own grouping is not chosen yet.
        if (m == null) emptyList()
        else buildBuckets(panelEntries, grouping, dayOffsetMs, weekStartDay, periodInfo, pageNow)
    }
    val duration = remember(m?.config, inputType) {
        inputType != null && isDurationLike(inputType.toPanelInputType())
    }
    val isEvent = remember(m?.config, inputType) {
        inputType != null && runCatching {
            com.eumeter.ui.data.readsAsEvents(com.eumeter.app.domain.effectiveEntrySemantics(
                org.json.JSONObject(m?.config ?: "{}"), inputType,
            ), isDurationLike(inputType.toPanelInputType()))
        }.getOrDefault(false)
    }

    // ── Standing notes: Final states vs All edits ─────────────────────────
    // A resetting note's real record is one FINAL state per period (the
    // essay, the report); the every-save version trail is the working
    // history behind it. Both are one tap away; final states default.
    var noteFinalOnly by remember(m?.id) { mutableStateOf(isNote) }
    val finalsOnly = isNote && noteFinalOnly

    // Final states: walk oldest→newest; each reset closes a period at the
    // LAST prior save; the newest non-reset tail is the current entry.
    val noteFinals: List<Pair<MetricEntry, String>> = remember(loaded, m?.config, finalsOnly, periodInfo) {
        if (!finalsOnly || loaded == null) emptyList() else {
            // one rule for the phone and the desktop (ui-core finalStates): periods by the entry's own clock
            val ordered = (loaded.entries + loaded.resets).filter { !it.isSummary }.sortedBy { it.timestamp }
            com.eumeter.ui.time.finalStates(
                ordered, { it.timestamp }, { it.tzOffsetMin }, { it.isReset }, { !it.valueText.isNullOrBlank() },
                periodInfo.anchor, periodInfo.rollingWindowMs,
            )
        }
    }
    val shown = remember(noteFinals, entries, finalsOnly) {
        if (finalsOnly) noteFinals.map { it.first }.take(300) else entries.take(300)
    }
    val noteLabels = remember(noteFinals) { noteFinals.associate { it.first.id to it.second } }

    // The row dialogs belong to the screen, not the row: a lazy row that
    // leaves the viewport is disposed, and would take an open editor (and
    // whatever was typed in it) along.
    var editingId  by remember { mutableStateOf<Long?>(null) }
    var deletingId by remember { mutableStateOf<Long?>(null) }

    // THE ENTRIES BEHIND A FIGURE (2026-12-06): every figure, bar, square and
    // line of the view opens what it was worked out from, in the page's
    // place (ui-core DataBehind.kt chooses them, DataBehindPage shows them,
    // one page for the phone and the desktop). What was tapped is kept, not
    // the answer, so an entry edited from that list is at once the entry
    // shown. Back closes it first (the page asks through OnDismissRequest).
    val view = dataViewFor(
        isAlarm = isAlarm, isNumeric = isNumeric, isBool = isBool,
        isTextual = isTextual, grouping = grouping, isEvent = isEvent,
    )
    // The goal is judged only where a bar is the goal's own period (goalJudgedIn); the header still names it.
    val judged = com.eumeter.ui.data.goalJudgedIn(goal, isEvent, grouping, periodInfo)
    var figure by remember(m?.id) { mutableStateOf<DataFigure?>(null) }
    // Kept across the visit to the entries, so Back lands where the tap was.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val shownFigure = figure
    if (shownFigure != null && m != null) {
        val behind = remember(shownFigure, view, panelEntries, grouping, agg, judged, duration, dayOffsetMs, weekStartDay, periodInfo, pageNow) {
            dataBehind(shownFigure, DataBehindInput(view, panelEntries, grouping, agg, judged, duration, dayOffsetMs, weekStartDay, periodInfo, pageNow))
        }
        val tzIds = remember(entries) { entries.associate { it.id to it.tzId } }
        DataBehindPage(
            behind = behind,
            duration = duration,
            alarm = isAlarm,
            onBack = { figure = null },
            whenText = { e -> entryWhenText(e.timestamp, e.tzOffsetMin, tzIds[e.id]) },
            modifier = Modifier.statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp),
            barModifier = Modifier.euBarBleed(),
            annotationOf = { e -> annotations[e.id]?.text },
            // The list's own editor, for the entries the list offers it for.
            canOpen = { !isAlarm },
            onOpenEntry = { e -> editingId = e.id },
        )
    } else
    // Lazy, so only the rows on screen compose; everything above the rows is
    // an item of the same list, so the page still scrolls as one.
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        // ── Header ────────────────────────────────────────────────────────
        // There from the first frame. The texts hold their lines while
        // empty, so nothing moves when the metric and the count fill in.
        item(key = "header", contentType = "header") {
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.euBarBleed()) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text       = m?.label().orEmpty(),
                            style      = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color      = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text  = if (m == null) "" else buildString {
                                append(m.inputType.displayName)
                                m.unit?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                                // No count until the rows have landed:
                                // "0 entries" would be a false reading.
                                if (loaded != null) {
                                    append(" · ${entries.size} ${if (entries.size == 1) "entry" else "entries"}")
                                }
                                goal?.let { append(" · goal ${it.summary}") }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // SEARCH EVERYTHING from here (James, 2026-11-18): home's search,
                    // one tap away from a screen you may be done with.
                    if (onSearchEverything != null) IconButton(onClick = onSearchEverything) {
                        Icon(androidx.compose.material.icons.Icons.Outlined.Search, contentDescription = "Search everything")
                    }
                    // This metric in the log's Timeline: the log's own glyph (FAMILY_UI.md §4).
                    com.eumeter.ui.note.LabelTooltip("Timeline") {
                        IconButton(onClick = { onOpenTimeline(viewModel.metricId) }) {
                            Icon(com.eumeter.look.EuIcons.Timeline, contentDescription = "Timeline")
                        }
                    }
                }
                if (loaded == null || entries.isNotEmpty()) {
                    Text(
                        text  = if (entries.isEmpty()) "" else
                            "${dateFmt.format(Date(entries.last().timestamp))}  →  ${dateFmt.format(Date(entries.first().timestamp))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 48.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
        }

        // Still loading is not empty: quiet shapes stand where the data will be.
        if (missing) {
            item(key = "missing", contentType = "empty") {
                Text(
                    text  = "This is no longer in your record — it may have been deleted on another device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@LazyColumn
        }
        if (m == null || loaded == null) {
            item(key = "loading", contentType = "loading") { LoadingPlaceholder(chart = !isNote) }
            return@LazyColumn
        }

        if (entries.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                Text(
                    text  = "Nothing logged yet. Every entry lands here, in the timeline, and in your backup.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@LazyColumn
        }

        item(key = "views", contentType = "views") {
            Column(Modifier.fillMaxWidth()) {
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
                                    label    = { EuLabel(g.label) },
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
                                    label    = { EuLabel(a.label) },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                // The per-type views live in :ui-core (MetricDataViews.kt) so the
                // desktop shows the SAME reading of the same history.
                MetricDataView(
                    view = view,
                    entries = panelEntries,
                    buckets = buckets,
                    agg = agg,
                    goal = judged,
                    unit = m.unit,
                    duration = duration,
                    onFigure = { figure = it },
                    period = periodInfo,
                    note = com.eumeter.ui.data.goalNotJudgedNote(goal, judged, periodInfo),
                )

                Spacer(Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))

                if (isNote) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = noteFinalOnly,
                            onClick  = { noteFinalOnly = true },
                            label    = { EuLabel("Final states") },
                        )
                        FilterChip(
                            selected = !noteFinalOnly,
                            onClick  = { noteFinalOnly = false },
                            label    = { EuLabel("All edits") },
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
            }
        }

        itemsIndexed(shown, key = { _, e -> e.id }, contentType = { _, _ -> "entry" }) { entryIdx, e ->
            Column(Modifier.fillMaxWidth()) {
                if (entryIdx > 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )
                }
                if (finalsOnly) {
                    Text(
                        text  = noteLabels[e.id].orEmpty() +
                            (e.note?.takeIf { it.isNotBlank() }?.let { "  ·  $it" } ?: ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                EntryRow(
                    m, e, dateTimeFmt, annotations[e.id],
                    onEdit   = { editingId = e.id },
                    onDelete = { deletingId = e.id },
                )
            }
        }
        if (entries.size > 300) {
            item(key = "more", contentType = "more") {
                Text(
                    text  = "Showing the latest 300 of ${entries.size} — the timeline and your backup hold everything.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
        item(key = "foot", contentType = "foot") { Spacer(Modifier.height(48.dp)) }
    }

    if (m == null) return
    deletingId?.let { id -> entries.firstOrNull { it.id == id } }?.let { e ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deletingId = null },
            title            = { Text("Delete entry?") },
            text             = {
                Text(
                    (if (e.editLockedAt != null) "This entry is edit-locked. " else "") +
                        "Deleting marks, never erases — the row stays in your record as deleted, " +
                        "and you can take it back from the chip that appears.",
                )
            },
            confirmButton    = {
                androidx.compose.material3.TextButton(onClick = { viewModel.deleteEntry(e); deletingId = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton    = {
                androidx.compose.material3.TextButton(onClick = { deletingId = null }) { EuLabel("Cancel") }
            },
        )
    }
    editingId?.let { id -> entries.firstOrNull { it.id == id } }?.let { e ->
        com.eumeter.app.ui.components.EntryEditSheet(
            metric        = m,
            entry         = e,
            availableTags = availableTags,
            onCreateTag   = { viewModel.addTag(it) },
            onSave        = { viewModel.saveEntry(it) },
            onDismiss     = { editingId = null },
        )
    }
}

/** Quiet stand-ins while the page loads, shaped like what is coming — the
 *  view chips, the stats, the chart, the first rows — so a loading page
 *  never reads as an empty one. Still on purpose: no spinner, no shimmer. */
@Composable
private fun LoadingPlaceholder(chart: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(if (chart) 3 else 2) { PlaceholderBlock(Modifier.width(64.dp).height(32.dp)) }
        }
        Spacer(Modifier.height(18.dp))
        if (chart) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                repeat(4) { PlaceholderBlock(Modifier.width(56.dp).height(36.dp)) }
            }
            Spacer(Modifier.height(10.dp))
            PlaceholderBlock(Modifier.fillMaxWidth().height(96.dp))
            Spacer(Modifier.height(22.dp))
        }
        PlaceholderBlock(Modifier.width(140.dp).height(16.dp))
        Spacer(Modifier.height(10.dp))
        repeat(5) { i ->
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaceholderBlock(Modifier.width(76.dp).height(12.dp))
                Spacer(Modifier.width(12.dp))
                PlaceholderBlock(Modifier.fillMaxWidth(if (i % 2 == 0) 0.7f else 0.45f).height(16.dp))
            }
        }
    }
}

@Composable
private fun PlaceholderBlock(modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
    )
}

// ── Entry rows ────────────────────────────────────────────────────────────────

/** An entry's moment as this page writes it: at the recorded offset, and saying so when that is not this phone's. */
private fun entryWhenText(ts: Long, tzOffsetMin: Int?, tzId: String?): String {
    val base = com.eumeter.app.domain.showAtRecordedOffset(ts, tzOffsetMin, "yyyy/MM/dd HH:mm", "yyyy/MM/dd").substringBeforeLast(' ')
    val away = tzOffsetMin != null && tzOffsetMin != com.eumeter.app.domain.currentTzOffsetMin(ts)
    return if (away) "$base (${com.eumeter.app.domain.zoneShortLabel(tzId, tzOffsetMin, ts)})" else base
}

@Composable
private fun EntryRow(
    metric    : Metric,
    e         : MetricEntry,
    dateFmt   : SimpleDateFormat,
    annotation: AnnotationEntity?,
    onEdit    : (() -> Unit)? = null,
    onDelete  : (() -> Unit)? = null,
) {
    // Saveable: a lazy row forgets plain state once it scrolls away.
    var expanded by rememberSaveable(e.id) { mutableStateOf(false) }
    val isNote = metric.inputType.isNoteLike
    val duration = remember(metric.config) { isDurationLike(metric.inputType.toPanelInputType()) }
    val isAlarmRow = metric.inputType == Metric.InputType.ALARM
    val kind = metric.inputType.toPanelInputType()
    val value = if (kind == com.eumeter.ui.model.PanelInputType.REMINDER) com.eumeter.ui.data.saidEntry(kind, e.toPanelEntry()).orEmpty() else when {
        isAlarmRow -> when {
            e.valueText == "missed" -> "missed"
            e.valueInt != null      -> "off after " + com.eumeter.app.data.time.formatDurationSecs(e.valueInt)
            else                    -> e.valueText.orEmpty()
        }
        e.valueNumeric != null -> com.eumeter.ui.data.formatEntryValue(e.valueNumeric, duration)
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
                    .clickable(enabled = onEdit != null && metric.inputType != Metric.InputType.ALARM) { onEdit?.invoke() }
                    .padding(end = 12.dp, top = 2.dp),
                // Rendered at the RECORDED offset — the wall-clock the user
                // lived. Tap the timestamp to edit the entry (lock-aware).
                // Entries from a different zone say so explicitly:
                // "Jul 12, 14:30 (+09:00)" — offset, not an acronym (acronyms
                // are ambiguous and not derivable from a stored offset).
                text     = entryWhenText(e.timestamp, e.tzOffsetMin, e.tzId),
                style    = MaterialTheme.typography.labelSmall,
                color    = if (onEdit != null && metric.inputType != Metric.InputType.ALARM)
                               MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                           else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // COPYABLE — the record's own words (the log rows do the same).
            // Selection is a long press; a tap still expands a note.
            androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { androidx.compose.foundation.text.selection.SelectionContainer { Column {
                Text(
                    text     = value.ifBlank { "—" },
                    style    = MaterialTheme.typography.bodyMedium,
                    color    = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (isNote && !expanded) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
                com.eumeter.ui.data.saidNote(kind, e.note)?.let {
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
            } } }
            // The edit affordance is a BUTTON, not an easter egg: every entry
            // row carries it, lock icon when the entry is edit-locked (the
            // sheet asks before opening a locked one).
            if (onEdit != null && metric.inputType != Metric.InputType.ALARM) {
                androidx.compose.material3.IconButton(
                    onClick  = onEdit,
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
            if (onDelete != null) {
                androidx.compose.material3.IconButton(
                    onClick  = onDelete,
                    modifier = Modifier.size(34.dp),
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = "Delete entry",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}

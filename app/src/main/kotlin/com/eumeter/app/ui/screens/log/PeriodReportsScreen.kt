package com.eumeter.app.ui.screens.log

import com.eumeter.look.EuLabel
import com.eumeter.look.euBarBleed
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.NoteType
import com.eumeter.app.domain.formatAtRecordedOffset
import com.eumeter.app.ui.toPanelEntry
import com.eumeter.ui.time.periodShapeLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Period reports, navigable by PERIOD SHAPE — the anchor the user defined.
 * Users set periods entirely freely; this navigator reflects exactly that:
 * one chip per distinct anchor ("daily · 04:00", "weekly · MON 06:00", …),
 * reports newest-first inside. Reports are machine-written and read-only.
 */
@HiltViewModel
class PeriodReportsViewModel @Inject constructor(
    noteDao: NoteDao,
    private val metricRepository: com.eumeter.app.domain.repository.MetricRepository,
) : ViewModel() {

    /**
     * Every metric as a report names one (archived ones too: an old report
     * may name them), for finding the entries behind a report's figure
     * (ui-core ReportBehind.kt).
     */
    val reportMetrics: StateFlow<List<com.eumeter.ui.data.ReportMetric>> = metricRepository.observeAll().map { all ->
        all.map { m ->
            val anchor = runCatching { org.json.JSONObject(m.config ?: "{}").optString("periodResetAnchor", "") }.getOrDefault("")
            val holds = runCatching { com.eumeter.app.domain.effectiveEntrySemantics(org.json.JSONObject(m.config ?: "{}"), m.inputType) == "state" }.getOrDefault(false)
            com.eumeter.ui.data.ReportMetric(m.id, m.name, m.unit, m.inputType.name, anchor.ifBlank { null }, holds)
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The entries behind the [section]th figure of [report], read as the report writer read them; null when it names nothing known. */
    suspend fun behindOf(report: NoteEntity, section: Int): com.eumeter.ui.data.DataBehind? {
        val parsed = com.eumeter.ui.data.parsePeriodReport(report.text)
        val span = com.eumeter.ui.data.reportSpan(report.periodAnchor, report.timestamp) ?: return null
        val metric = com.eumeter.ui.data.reportMetricFor(parsed, section, reportMetrics.value, report.periodAnchor) ?: return null
        val rows = kotlinx.coroutines.withContext(Dispatchers.IO) {
            metricRepository.getRawEntriesInRange(metric.id, span.first - com.eumeter.ui.data.REPORT_ZONE_REACH_MS, span.last + com.eumeter.ui.data.REPORT_ZONE_REACH_MS).map { it.toPanelEntry() }
        }
        fun at(ts: Long) = com.eumeter.app.domain.showAtRecordedOffset(ts, report.tzOffsetMin, com.eumeter.common.EuDate.withTime()).substringBeforeLast(' ')
        return com.eumeter.ui.data.reportBehind(parsed.sections[section], metric, rows, span, "from ${at(span.first)} to ${at(span.last)}")
    }

    data class Shape(val key: String, val label: String, val count: Int)

    data class State(
        val reports: List<NoteEntity> = emptyList(),
        val shapes : List<Shape> = emptyList(),
        val total  : Int = 0,
    )

    /** Selected shape key; null = all. "" = pre-v31 reports (no anchor stored). */
    private val _selectedShape = MutableStateFlow<String?>(null)
    val selectedShape: StateFlow<String?> = _selectedShape.asStateFlow()
    fun selectShape(key: String?) { _selectedShape.value = key }

    private val reports = noteDao.observeAll().map { list ->
        list.filter { it.type == NoteType.PERIOD_REPORT.name }
    }

    val state: StateFlow<State> = combine(reports, _selectedShape) { all, selected ->
        val shapes = all.groupBy { it.periodAnchor.orEmpty() }
            .map { (key, group) ->
                Shape(
                    key   = key,
                    label = periodShapeLabel(key.ifBlank { null }) ?: "earlier reports",
                    count = group.size,
                )
            }
            .sortedByDescending { it.count }
        val filtered = all
            .filter { selected == null || it.periodAnchor.orEmpty() == selected }
            .sortedByDescending { it.timestamp }
        State(reports = filtered, shapes = shapes, total = all.size)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State())
}

@Composable
fun PeriodReportsScreen(
    onBack: () -> Unit,
    viewModel: PeriodReportsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selected by viewModel.selectedShape.collectAsStateWithLifecycle()
    var openReport by remember { mutableStateOf<NoteEntity?>(null) }

    // THE ENTRIES BEHIND A REPORT'S FIGURE (2026-12-07): a metric's bold
    // total in an open report is a door to the entries it was added up from,
    // in this screen's place (ui-core ReportBehind.kt chooses them,
    // DataBehindPage shows them). The report stays open underneath: Back
    // from the entries lands on it again.
    val reportMetrics by viewModel.reportMetrics.collectAsStateWithLifecycle()
    var figure by remember { mutableStateOf<Pair<NoteEntity, Int>?>(null) }
    val shownFigure = figure
    val behind by androidx.compose.runtime.produceState<com.eumeter.ui.data.DataBehind?>(null, shownFigure, reportMetrics) {
        value = shownFigure?.let { (report, section) -> viewModel.behindOf(report, section) }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    if (shownFigure != null) {
        val tz = shownFigure.first.tzOffsetMin
        com.eumeter.ui.data.DataBehindPage(
            behind = behind ?: com.eumeter.ui.data.DataBehind(
                com.eumeter.ui.data.parsePeriodReport(shownFigure.first.text).sections.getOrNull(shownFigure.second)?.heading.orEmpty(), "", "", emptyList()),
            duration = false,
            alarm = false,
            onBack = { figure = null },
            // at the offset the entry was logged at; the report's own where an old entry kept none
            whenText = { e -> com.eumeter.app.domain.showAtRecordedOffset(e.timestamp, e.tzOffsetMin ?: tz, "yyyy/MM/dd HH:mm", "yyyy/MM/dd").substringBeforeLast(' ') },
            modifier = Modifier.statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp),
            barModifier = Modifier.euBarBleed(),
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.euBarBleed().fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text  = "Period reports",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text  = "${state.reports.size} of ${state.total} — grouped by the periods YOU defined",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (state.shapes.size > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                FilterChip(
                    selected = selected == null,
                    onClick  = { viewModel.selectShape(null) },
                    label    = { EuLabel("All") },
                )
                state.shapes.forEach { shape ->
                    FilterChip(
                        selected = selected == shape.key,
                        onClick  = { viewModel.selectShape(shape.key) },
                        label    = { EuLabel("${shape.label} (${shape.count})") },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        if (state.total == 0) {
            Text(
                text  = "No period reports yet — they generate automatically at each fixed-period boundary of your metrics.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
            items(state.reports, key = { it.id }) { report ->
                Surface(
                    shape    = MaterialTheme.shapes.medium,
                    color    = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clickable { openReport = report },
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(
                            text  = formatAtRecordedOffset(report.timestamp, report.tzOffsetMin, com.eumeter.common.EuDate.WITH_DAY)
                                .substringBeforeLast(' '),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text     = periodShapeLabel(report.periodAnchor)
                                ?: report.text.lineSequence().drop(1).firstOrNull { it.isNotBlank() }
                                    .orEmpty(),
                            style    = MaterialTheme.typography.labelSmall,
                            color    = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
            }
        }
    }

    openReport?.let { report ->
        AlertDialog(
            onDismissRequest = { openReport = null },
            title            = {
                Text(
                    formatAtRecordedOffset(report.timestamp, report.tzOffsetMin, com.eumeter.common.EuDate.WITH_DAY)
                        .substringBeforeLast(' '),
                )
            },
            text             = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    // the written text as before, selectable, each metric's bold figure a door to its entries
                    val parsed = remember(report.text) { com.eumeter.ui.data.parsePeriodReport(report.text) }
                    val span = remember(report.id) { com.eumeter.ui.data.reportSpan(report.periodAnchor, report.timestamp) }
                    com.eumeter.ui.data.PeriodReportBody(
                        report   = parsed,
                        canOpen  = { i -> span != null && com.eumeter.ui.data.reportMetricFor(parsed, i, reportMetrics, report.periodAnchor) != null },
                        onFigure = { i -> figure = report to i },
                    )
                }
            },
            confirmButton    = {
                TextButton(onClick = { openReport = null }) { EuLabel("Close") }
            },
        )
    }
}

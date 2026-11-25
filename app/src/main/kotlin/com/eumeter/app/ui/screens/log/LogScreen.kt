package com.eumeter.app.ui.screens.log

import com.eumeter.look.EuLabel
import com.eumeter.look.euBarBleed
import com.eumeter.ui.log.BrowseCategory
import com.eumeter.ui.log.LogHue
import com.eumeter.ui.log.LogNote
import com.eumeter.ui.log.LogPulse
import com.eumeter.ui.log.BrowseMetric
import com.eumeter.ui.log.BrowseRoom
import com.eumeter.ui.log.GridPeriodUnit
import com.eumeter.ui.log.LogDay
import com.eumeter.ui.log.LogEntry
import com.eumeter.ui.log.LogEntryKind
import com.eumeter.ui.log.LogFilter
import com.eumeter.ui.log.LogGrid
import com.eumeter.ui.log.LogGridCell
import com.eumeter.ui.log.LogGridRow
import com.eumeter.ui.log.LogViewMode
import com.eumeter.ui.log.MetricScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.eumeter.look.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.AnnotatedKind
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.NoteType
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.Pulse
import com.eumeter.app.ui.components.TagPickerSection
import com.eumeter.app.ui.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.app.ui.incompleteColor
import com.eumeter.app.ui.label
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.label
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import java.text.SimpleDateFormat
import java.util.Date

@Composable
fun LogScreen(
    onBack: () -> Unit,
    onOpenSurveyResponse: (responseId: Long) -> Unit = {},
    onOpenMetricData: (metricId: Long) -> Unit = {},
    onOpenSession: (sessionId: Long) -> Unit = {},
    onOpenQuickNotes: () -> Unit = {},
    onOpenPeriodReports: () -> Unit = {},
    onOpenRoomDetail: (roomId: Long) -> Unit = {},
    /** A standing-note version row's "Open in the editor": the real editor
     *  on that version, saving into it (Jim, 2026-10-09). */
    onOpenNoteVersion: (metricId: Long, entryId: Long) -> Unit = { _, _ -> },
    /** When set (jump-from-home), the log opens pre-filtered to this metric. */
    initialMetricId: Long? = null,
    /** Home's search, opened from here (null = no search button). */
    onSearchEverything: (() -> Unit)? = null,
    viewModel: LogViewModel = hiltViewModel(),
) {
    LaunchedEffect(initialMetricId) {
        if (initialMetricId != null) viewModel.focusMetric(initialMetricId)
    }
    val uiState           by viewModel.uiState.collectAsStateWithLifecycle()
    val availableTagNames by viewModel.availableTagNames.collectAsStateWithLifecycle()
    val timeFormat = com.eumeter.app.ui.util.DateFormatting.timeFormat()
    // Saveable, like the sheet's fields: a turn of the phone kept nothing typed.
    var showBackfillSheet by rememberSaveable { mutableStateOf(false) }

    if (showBackfillSheet) {
        val backfillMetrics = (uiState as? LogUiState.Success)?.allMetrics.orEmpty()
            .filter {
                !it.isArchived && it.inputType != PanelInputType.SPACER && it.inputType != PanelInputType.WIDGET &&
                    it.inputType != PanelInputType.SURVEY && !it.inputType.isNoteLike
            }
        val places by androidx.compose.runtime.produceState(emptyList<Pair<Long, String>>()) { value = viewModel.metricPlaces() }
        BackfillEntrySheet(
            metrics           = backfillMetrics,
            places            = places,
            latestTimestampOf = { viewModel.latestEntryTimestamp(it) },
            onDismiss         = { showBackfillSheet = false },
            onSave            = { metricId, ts, num, int, bool, text, note ->
                viewModel.addBackfillEntry(metricId, ts, num, int, bool, text, note)
                showBackfillSheet = false
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        // ── Header ─────────────────────────────────────────────────────────
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.euBarBleed()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text("Log", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            // SEARCH EVERYTHING from here (Jim, 2026-11-18): home's search,
            // one tap away from a screen you may be done with.
            if (onSearchEverything != null) IconButton(onClick = onSearchEverything) {
                Icon(androidx.compose.material.icons.Icons.Outlined.Search, contentDescription = "Search everything")
            }
            // Backfill: add data you forgot to record at the time. Entries are
            // flagged isBackfill so analysis can tell them from live logging.
            TextButton(onClick = { showBackfillSheet = true }) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                EuLabel("Past entry")
            }
        }
        HorizontalDivider(Modifier.euBarBleed(16.dp, 16.dp))

        when (val state = uiState) {
            // A blank page read as a dead one while the record loaded.
            is LogUiState.Loading -> Box(Modifier.fillMaxWidth().padding(top = 64.dp), contentAlignment = Alignment.TopCenter) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
            }
            is LogUiState.Error   -> {
                Spacer(Modifier.height(16.dp))
                Text(state.message, color = MaterialTheme.colorScheme.error)
            }
            is LogUiState.Success -> {
                // ── View-mode toggle: chronological timeline vs habit grid ──
                LogViewToggle(mode = state.viewMode, onSelect = { viewModel.setViewMode(it) })

                if (state.viewMode == LogViewMode.BROWSE) {
                    BrowseView(
                        categories      = state.browse,
                        onOpenQuickNotes = onOpenQuickNotes,
                        onOpenPeriodReports = onOpenPeriodReports,
                        rooms            = state.browseRooms,
                        onOpenRoom       = onOpenRoomDetail,
                        annotationCount = state.annotationCount,
                        onOpenKind      = { viewModel.browseTo(it) },
                        onOpenMetric    = onOpenMetricData,
                        modifier        = Modifier.weight(1f),
                    )
                } else if (state.entriesPartial) {
                    // The full rows (text, tags, lock state) are on their way
                    // for the first timeline or grid; Browse never needed them.
                    Box(Modifier.fillMaxWidth().padding(top = 64.dp), contentAlignment = Alignment.TopCenter) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    }
                } else if (state.viewMode == LogViewMode.GRID) {
                    HabitGridView(
                        grid         = state.grid,
                        gridUnit     = state.gridUnit,
                        onUnitChange = { viewModel.setGridUnit(it) },
                        viewModel    = viewModel,
                        modifier     = Modifier.weight(1f),
                    )
                } else {
                // ── Date-range filter row ──────────────────────────────────
                DateRangeFilterRow(
                    startMs   = state.filter.from,
                    endMs     = state.filter.to,
                    onSet     = { s, e -> viewModel.setDateRange(s, e) },
                    onClear   = { viewModel.clearDateRange() },
                )

                // ── Filter row: entry kinds (multi-select) ─────────────────
                val kindDisplayOrder = listOf(
                    LogEntryKind.METRIC,
                    LogEntryKind.SURVEY,
                    LogEntryKind.SESSION,
                    LogEntryKind.PULSE,
                    LogEntryKind.HUE,
                    LogEntryKind.WORD,
                    LogEntryKind.FREE_NOTE,
                    LogEntryKind.AUDIO,
                    LogEntryKind.PERIOD_REPORT,
                    LogEntryKind.LIFECYCLE,
                )
                val allKinds = LogEntryKind.entries
                val allSelected = state.filter.kinds.size == allKinds.size
                LazyRow(
                    modifier              = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = allSelected,
                            onClick  = { viewModel.toggleAllKinds() },
                            label    = { EuLabel("All") },
                        )
                    }
                    items(kindDisplayOrder) { kind ->
                        FilterChip(
                            selected = kind in state.filter.kinds,
                            onClick  = { viewModel.toggleKind(kind) },
                            label    = { EuLabel(kind.label()) },
                        )
                    }
                }

                // ── Sub-row: per-metric narrow (only when METRIC kind is on) ─
                if (LogEntryKind.METRIC in state.filter.kinds) {
                    val hasArchived = state.allMetrics.any { it.isArchived }
                    var metricSearchOpen  by remember { mutableStateOf(false) }
                    var metricSearchQuery by remember { mutableStateOf("") }
                    // Back closes the search first, as on home, before leaving the log.
                    androidx.activity.compose.BackHandler(enabled = metricSearchOpen) {
                        metricSearchOpen = false; metricSearchQuery = ""
                    }
                    val displayedMetrics = if (metricSearchQuery.isBlank()) state.metrics
                                          else state.metrics.filter {
                                              it.label().contains(metricSearchQuery, ignoreCase = true)
                                          }
                    LazyRow(
                        modifier              = Modifier.padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment     = Alignment.CenterVertically,
                    ) {
                        if (hasArchived) {
                            item {
                                FilterChip(
                                    selected = state.filter.metricScope is MetricScope.All,
                                    onClick  = { viewModel.setMetricScope(MetricScope.All) },
                                    label    = { EuLabel("All metrics") },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = state.filter.metricScope is MetricScope.Active,
                                    onClick  = { viewModel.setMetricScope(MetricScope.Active) },
                                    label    = { EuLabel("Active") },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = state.filter.metricScope is MetricScope.Archived,
                                    onClick  = { viewModel.setMetricScope(MetricScope.Archived) },
                                    label    = { EuLabel("Archived") },
                                )
                            }
                            item {
                                androidx.compose.material3.VerticalDivider(
                                    modifier = Modifier
                                        .height(20.dp)
                                        .padding(horizontal = 4.dp),
                                )
                            }
                        }
                        // Search affordance — a labelled chip (icon + text) so it
                        // reads clearly as "search metrics" rather than a bare,
                        // easily-missed icon. Toggles the search field below.
                        item {
                            FilterChip(
                                selected = metricSearchOpen,
                                onClick  = {
                                    metricSearchOpen = !metricSearchOpen
                                    if (!metricSearchOpen) metricSearchQuery = ""
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector        = if (metricSearchOpen) Icons.Outlined.Close else Icons.Outlined.Search,
                                        contentDescription = null,
                                        modifier           = Modifier.size(18.dp),
                                    )
                                },
                                label = { EuLabel(if (metricSearchOpen) "Close" else "Search") },
                            )
                        }
                        // "All" sub-chip = clear the narrow set, i.e. include every metric in scope.
                        item {
                            FilterChip(
                                selected = state.filter.metricIdNarrow.isEmpty(),
                                onClick  = { viewModel.clearMetricNarrow() },
                                label    = { EuLabel("Every metric") },
                            )
                        }
                        items(displayedMetrics) { metric ->
                            FilterChip(
                                selected = metric.id in state.filter.metricIdNarrow,
                                onClick  = { viewModel.toggleMetricNarrow(metric.id) },
                                label    = { EuLabel(metric.label()) },
                            )
                        }
                        // System rows (reset boundaries, period summaries) are
                        // hidden by default — opt in to inspect the machinery.
                        item {
                            FilterChip(
                                selected = state.filter.showSystemEntries,
                                onClick  = { viewModel.toggleSystemEntries() },
                                label    = { EuLabel("System entries") },
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = metricSearchOpen,
                        enter   = expandVertically(),
                        exit    = shrinkVertically(),
                    ) {
                        OutlinedTextField(
                            value         = metricSearchQuery,
                            onValueChange = { metricSearchQuery = it },
                            placeholder   = { Text("Search metrics") },
                            singleLine    = true,
                            trailingIcon  = if (metricSearchQuery.isNotEmpty()) ({
                                IconButton(onClick = { metricSearchQuery = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear")
                                }
                            }) else null,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            modifier      = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                        )
                    }
                }

                // ── Entry list ─────────────────────────────────────────────
                if (state.days.isEmpty()) {
                    Spacer(Modifier.height(64.dp))
                    Text(
                        text  = "No entries.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                        state.days.forEach { day ->
                            item(key = day.dateLabel) {
                                Text(
                                    text  = day.dateLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                            // KEYED (walkthrough 2026-11-21): unkeyed rows on a long
                            // record recomposed everything below a new or deleted
                            // entry, and the scroll position could jump.
                            val rowKeys = logRowKeys(day.dateLabel, day.entries)
                            itemsIndexed(day.entries, key = { i, _ -> rowKeys[i] }) { entryIdx, logEntry ->
                                // Entries blend without a boundary — a faint
                                // rule between rows keeps them separable.
                                if (entryIdx > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                    )
                                }
                                when (logEntry) {
                                    is LogEntry.PulseLogEntry -> PulseRow(
                                        pulse      = logEntry.pulse,
                                        timeFormat = timeFormat,
                                        expanded   = state.expandedKey == "pulse-${logEntry.pulse.id}",
                                        viewModel  = viewModel,
                                    )
                                    is LogEntry.MetricLogEntry -> MetricEntryRow(
                                        logEntry   = logEntry,
                                        timeFormat = timeFormat,
                                        expanded   = state.expandedKey == "entry-${logEntry.entry.id}",
                                        viewModel  = viewModel,
                                        onOpenNoteVersion = onOpenNoteVersion,
                                    )
                                    is LogEntry.NoteLogEntry -> NoteRow(
                                        note          = logEntry.note,
                                        timeFormat    = timeFormat,
                                        viewModel     = viewModel,
                                        availableTags = availableTagNames,
                                    )
                                    is LogEntry.SessionLogEntry -> SessionRow(
                                        logEntry   = logEntry,
                                        timeFormat = timeFormat,
                                        viewModel  = viewModel,
                                        onOpen     = { onOpenSession(logEntry.session.id) },
                                    )
                                    is LogEntry.HueLogEntry -> HueRow(
                                        hue        = logEntry.hue,
                                        timeFormat = timeFormat,
                                        viewModel  = viewModel,
                                    )
                                    is LogEntry.AudioLogEntry -> AudioRow(
                                        entry         = logEntry,
                                        timeFormat    = timeFormat,
                                        viewModel     = viewModel,
                                        availableTags = availableTagNames,
                                    )
                                    is LogEntry.LifecycleLogEntry -> LifecycleRow(
                                        logEntry   = logEntry,
                                        timeFormat = timeFormat,
                                    )
                                    is LogEntry.SurveyLogEntry -> SurveyResponseRow(
                                        logEntry   = logEntry,
                                        timeFormat = timeFormat,
                                        viewModel  = viewModel,
                                        onOpen     = { onOpenSurveyResponse(logEntry.response.id) },
                                    )
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
                } // end timeline mode

                // ── Locked confirmation dialog ─────────────────────────────
                if (state.pendingLockKey != null) {
                    AlertDialog(
                        onDismissRequest = { viewModel.dismissLockedEdit() },
                        title   = { Text("Locked entry") },
                        text    = { Text("This entry is past its grace window. Edit anyway?") },
                        confirmButton = {
                            TextButton(onClick = { viewModel.confirmLockedEdit() }) { EuLabel("Edit") }
                        },
                        dismissButton = {
                            TextButton(onClick = { viewModel.dismissLockedEdit() }) { EuLabel("Cancel") }
                        },
                    )
                }
            }
        }
    }
}

// ── Pulse row ─────────────────────────────────────────────────────────────────

/**
 * Small per-row annotate affordance. Annotations (a short note + tags) are
 * deliberately NOT gated by edit locks or grace windows — they can be added to
 * any observation at any time post hoc; the observation's VALUE stays locked.
 */
@Composable
private fun AnnotateIconButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
        Icon(
            imageVector        = Icons.Outlined.EditNote,
            contentDescription = "Annotate",
            tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier           = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun AnnotationDialog(
    title        : String,
    initialNote  : String,
    initialTags  : String?,
    availableTags: List<String>,
    onSave       : (note: String, tags: String?) -> Unit,
    onDismiss    : () -> Unit,
    onCreateTag  : (String) -> Unit = {},
) {
    var noteText by remember { mutableStateOf(TextFieldValue(initialNote, TextRange(initialNote.length))) }
    var tags     by remember { mutableStateOf(initialTags) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title            = { Text(title) },
        text             = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value         = noteText,
                    onValueChange = { noteText = it },
                    label         = { Text("Annotation") },
                    minLines      = 2,
                    maxLines      = 5,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                TagPickerSection(
                    currentTags   = tags,
                    availableTags = availableTags,
                    onTagsChanged = { tags = it },
                    onCreateTag   = onCreateTag,
                    startFolded   = true,
                )
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = {
                onSave(noteText.text.trim(), tags?.ifBlank { null })
                onDismiss()
            }) { EuLabel("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** The registry annotation shown under a row — visually distinct from the entry's own note. */
@Composable
private fun AnnotationLine(annotation: com.eumeter.app.data.local.entity.AnnotationEntity?) {
    annotation?.text?.takeIf { it.isNotBlank() }?.let {
        Text(
            text  = "✎ $it",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary,
        )
    }
}

/** "#tag1 #tag2" annotation-tags line shown under a row's content. */
@Composable
private fun TagsLine(tags: String?) {
    tags?.takeIf { it.isNotBlank() }?.let { t ->
        Text(
            text  = com.eumeter.ui.model.tagsDisplay(t).orEmpty(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
        )
    }
}

@Composable
private fun PulseRow(
    pulse      : LogPulse,
    timeFormat : SimpleDateFormat,
    expanded   : Boolean,
    viewModel  : LogViewModel,
) {
    val key       = "pulse-${pulse.id}"
    val isLocked  = !viewModel.isPulseEditable(pulse)

    Column(modifier = Modifier.fillMaxWidth().clickable {
        if (isLocked) viewModel.requestEdit(key, true)
        else viewModel.toggleExpanded(key)
    }) {
        Row(
            modifier          = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text  = com.eumeter.look.EuClock.time(timeFormat.format(Date(pulse.timestamp))),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 12.dp),
            )
            // COPYABLE — the record's own text (Jim: why should anything
            // not be copyable). Selection is a long press; a tap still acts.
            androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { androidx.compose.foundation.text.selection.SelectionContainer { Column {
                Text(
                    text  = "Pulse — ${pulse.value?.let { v -> if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString() } ?: "—"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                pulse.note?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text  = "\u201c$it\u201d",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
                val annotation = viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.PULSE.name to pulse.id]
                AnnotationLine(annotation)
                TagsLine(pulse.tags)
            } } }
            var showAnnotate by remember(pulse.id) { mutableStateOf(false) }
            AnnotateIconButton { showAnnotate = true }
            if (showAnnotate) {
                val availableTags by viewModel.availableTagNames.collectAsStateWithLifecycle()
                val existing = viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.PULSE.name to pulse.id]
                AnnotationDialog(
                    title         = "Edit note & tags — pulse",
                    initialNote   = existing?.text ?: "",
                    initialTags   = pulse.tags,
                    availableTags = availableTags,
                    onCreateTag   = { viewModel.addTag(it) },
                    onSave        = { note, tags -> viewModel.annotatePulse(pulse.id, note, tags) },
                    onDismiss     = { showAnnotate = false },
                )
            }
            if (isLocked) {
                IconButton(onClick = { viewModel.requestEdit(key, true) }) {
                    Icon(
                        Icons.Outlined.Lock,
                        contentDescription = "Locked — tap to edit",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                IconButton(
                    onClick = { viewModel.requestEdit(key, isLocked) },
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Edit", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        AnimatedVisibility(visible = expanded, enter = expandVertically(), exit = shrinkVertically()) {
            PulseEditDetail(pulse = pulse, viewModel = viewModel)
        }
    }
}

@Composable
private fun PulseEditDetail(pulse: LogPulse, viewModel: LogViewModel) {
    var scoreText         by remember(pulse.id) { mutableStateOf((pulse.value?.toInt() ?: 0).toString()) }
    var noteText          by remember(pulse.id) {
        val n = pulse.note ?: ""
        mutableStateOf(TextFieldValue(n, TextRange(n.length)))
    }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    Column(modifier = Modifier.padding(start = 48.dp, end = 16.dp, bottom = 12.dp)) {
        OutlinedTextField(
            value         = scoreText,
            onValueChange = { scoreText = it },
            label         = { Text("Score") },
            modifier      = Modifier.fillMaxWidth().padding(top = 8.dp),
            singleLine    = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction    = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = {
                val s = scoreText.trim().toIntOrNull()?.coerceIn(1, 100) ?: (pulse.value?.toInt() ?: 0)
                viewModel.savePulse(pulse.id, s, noteText.text.ifBlank { null })
            }),
        )
        OutlinedTextField(
            value         = noteText,
            onValueChange = { noteText = it },
            label         = { Text("Note") },
            placeholder   = { Text("optional context") },
            modifier      = Modifier.fillMaxWidth().padding(top = 8.dp),
            singleLine    = true,
        )
        // THE TIME, correctable here too. The capture patch could re-date a
        // pulse; the Log could not, so the moment the patch's few seconds
        // were up the correction was gone with it (Jim). Same treatment it
        // gets there: one quiet line, wheels only if you ask for them — and
        // the pulse's word, hue and audio move with it, because they are one
        // moment joined by sharing a timestamp.
        var editingTime by remember(pulse.id) { mutableStateOf(false) }
        if (editingTime) {
            com.eumeter.ui.time.EntryTimeField(
                timestamp   = pulse.timestamp,
                tzOffsetMin = pulse.tzOffsetMin,
                resetKey    = pulse.timestamp,
                onApply     = { newTs -> viewModel.retimePulse(pulse.id, newTs) },
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { editingTime = true }
                    .padding(vertical = 6.dp),
            ) {
                Text(
                    text  = com.eumeter.look.EuClock.time(SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                        .format(Date(pulse.timestamp))),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text  = "edit time",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(
                onClick = { showDeleteConfirm = true },
                colors  = androidx.compose.material3.ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) { EuLabel("Delete") }
            Row {
                TextButton(onClick = { viewModel.toggleExpanded("pulse-${pulse.id}") }) { EuLabel("Cancel") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    val s = scoreText.trim().toIntOrNull()?.coerceIn(1, 100) ?: (pulse.value?.toInt() ?: 0)
                    viewModel.savePulse(pulse.id, s, noteText.text.ifBlank { null })
                }) { EuLabel("Save") }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title   = { Text("Delete pulse?") },
            text    = { Text("Deleting marks, never erases — the pulse stays in your record as deleted.") },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.deletePulse(pulse.id) },
                    colors  = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { EuLabel("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { EuLabel("Cancel") }
            },
        )
    }
}

// ── MetricEntry row ───────────────────────────────────────────────────────────

@Composable
private fun MetricEntryRow(
    logEntry   : LogEntry.MetricLogEntry,
    timeFormat : SimpleDateFormat,
    expanded   : Boolean,
    viewModel  : LogViewModel,
    onOpenNoteVersion: (metricId: Long, entryId: Long) -> Unit = { _, _ -> },
) {
    val entry    = logEntry.entry
    val metric   = logEntry.metric
    val key      = "entry-${entry.id}"
    val editable = viewModel.isEditable(entry, metric)
    val isLocked = !editable
    // THE EDITOR PROPER for a standing-note version (Jim, 2026-10-09:
    // "editing a submitted standing note should let you see the editor
    // again… maybe edit icon next to lock for edit proper"). The plain
    // field below still edits the text in place; this opens the same
    // version in the real editor. A locked one still asks first.
    var confirmOpenVersion by remember(entry.id) { mutableStateOf(false) }
    if (confirmOpenVersion) {
        AlertDialog(
            onDismissRequest = { confirmOpenVersion = false },
            title   = { Text("Locked entry") },
            text    = { Text("This entry is past its grace window. Edit anyway?") },
            confirmButton = {
                TextButton(onClick = { confirmOpenVersion = false; onOpenNoteVersion(entry.metricId, entry.id) }) { EuLabel("Edit") }
            },
            dismissButton = {
                TextButton(onClick = { confirmOpenVersion = false }) { EuLabel("Cancel") }
            },
        )
    }

    val valueDisplay = entry.valueNumeric?.let { "%.4g".format(it) }
        ?: entry.valueInt?.toString()
        ?: entry.valueBool?.toString()
        ?: entry.valueText

    Column(modifier = Modifier.fillMaxWidth().clickable {
        if (isLocked) viewModel.requestEdit(key, true)
        else viewModel.toggleExpanded(key)
    }) {
        Row(
            modifier          = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text  = com.eumeter.look.EuClock.time(timeFormat.format(Date(entry.timestamp))),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 12.dp),
            )
            // COPYABLE — the record's own text (Jim: why should anything
            // not be copyable). Selection is a long press; a tap still acts.
            androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { androidx.compose.foundation.text.selection.SelectionContainer { Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text  = logEntry.metricName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (entry.isBackfill) {
                        Text(
                            text     = "· added later",
                            style    = MaterialTheme.typography.labelSmall,
                            color    = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
                valueDisplay?.let {
                    Text(
                        text  = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // Standing-note updates can be whole documents — the
                        // timeline shows a preview, the note itself lives on
                        // its panel.
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                entry.note?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text  = "“$it”",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
                val annotation = viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.METRIC_ENTRY.name to entry.id]
                AnnotationLine(annotation)
                TagsLine(entry.tags)
            } } }
            var showAnnotate by remember(entry.id) { mutableStateOf(false) }
            AnnotateIconButton { showAnnotate = true }
            if (showAnnotate) {
                val availableTags by viewModel.availableTagNames.collectAsStateWithLifecycle()
                val existing = viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.METRIC_ENTRY.name to entry.id]
                AnnotationDialog(
                    title         = "Edit note & tags — ${logEntry.metricName}",
                    initialNote   = existing?.text ?: "",
                    initialTags   = entry.tags,
                    availableTags = availableTags,
                    onCreateTag   = { viewModel.addTag(it) },
                    onSave        = { note, tags -> viewModel.annotateMetricEntry(entry.id, note, tags) },
                    onDismiss     = { showAnnotate = false },
                )
            }
            if (metric.inputType == PanelInputType.NOTE && !entry.isReset && !entry.isSummary) {
                IconButton(onClick = {
                    if (isLocked) confirmOpenVersion = true else onOpenNoteVersion(entry.metricId, entry.id)
                }) {
                    Icon(
                        Icons.Outlined.EditNote,
                        contentDescription = "Open in the editor",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            // Lock icon is always tappable — locked entries can still be edited after
            // confirming in the dialog that appears via requestEdit.
            if (isLocked) {
                IconButton(onClick = { viewModel.requestEdit(key, true) }) {
                    Icon(
                        Icons.Outlined.Lock,
                        contentDescription = "Locked — tap to edit",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                IconButton(onClick = { viewModel.requestEdit(key, false) }) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Edit", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        AnimatedVisibility(visible = expanded, enter = expandVertically(), exit = shrinkVertically()) {
            MetricEntryEditDetail(entry = entry, metric = metric, viewModel = viewModel)
        }
    }
}

@Composable
private fun MetricEntryEditDetail(
    entry    : PanelEntry,
    metric   : PanelMetric,
    viewModel: LogViewModel,
) {
    var noteText           by remember(entry.id) {
        val n = entry.note ?: ""
        mutableStateOf(TextFieldValue(n, TextRange(n.length)))
    }
    var showDeleteConfirm  by remember { mutableStateOf(false) }
    Column(modifier = Modifier.padding(start = 48.dp, end = 16.dp, bottom = 12.dp)) {
        when (metric.inputType) {
            PanelInputType.BOOLEAN -> BoolEditField(entry = entry, noteText = noteText.text, viewModel = viewModel)
            PanelInputType.NUMERIC -> NumericEditField(entry = entry, metric = metric, isInt = false, noteText = noteText.text, viewModel = viewModel)
            PanelInputType.INTEGER -> NumericEditField(entry = entry, metric = metric, isInt = true,  noteText = noteText.text, viewModel = viewModel)
            PanelInputType.STRING,
            PanelInputType.MULTIPLE_CHOICE -> TextEditField(entry = entry, noteText = noteText.text, viewModel = viewModel)
            PanelInputType.SURVEY -> {
                Text(
                    text  = "Survey responses cannot be edited here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // A timer's run is a length of time like any duration: a
            // stopwatch left running can be put right afterwards.
            PanelInputType.DURATION, PanelInputType.TIMER -> NumericEditField(entry = entry, metric = metric, isInt = true, noteText = noteText.text, viewModel = viewModel)
            // Standing-note versions are editable history like everything else:
            // a past period's final text can be corrected after unlock.
            PanelInputType.NOTE, PanelInputType.TODO ->
                TextEditField(entry = entry, noteText = noteText.text, viewModel = viewModel)
            PanelInputType.ALARM  -> {
                Text(
                    text  = "Alarm events record what actually happened — they can't be rewritten.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PanelInputType.REMINDER -> {
                Text(
                    text  = "Reminder firings record what actually happened — they can't be rewritten.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PanelInputType.SPACER, PanelInputType.WIDGET -> {}
            PanelInputType.ROOM   -> {}
        }
        // Note field (common)
        OutlinedTextField(
            value         = noteText,
            onValueChange = { noteText = it },
            label         = { Text("Note") },
            modifier      = Modifier.fillMaxWidth().padding(top = 8.dp),
            singleLine    = false,
        )
        // Recorded time — editable: THE retroactive correction. Shown and
        // parsed at the entry's recorded offset so travel doesn't skew edits.
        com.eumeter.ui.time.EntryTimeField(
            timestamp   = entry.timestamp,
            tzOffsetMin = entry.tzOffsetMin,
            onApply     = { newTs -> viewModel.saveMetricEntry(entry.id) { it.copy(timestamp = newTs) } },
            // This path saves on EVERY settle — the drift readout against
            // where the entry stood when the editor opened is the only
            // step between a stray fling and a silently re-dated entry.
            original    = remember(entry.id) { entry.timestamp },
            // Per-entry state: this editor slot is REUSED across log rows —
            // unkeyed, the previous entry's edited time leaked into the next
            // one's first settle (and its drift readout).
            resetKey    = entry.id,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.Start,
        ) {
            TextButton(
                onClick = { showDeleteConfirm = true },
                colors  = androidx.compose.material3.ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) { EuLabel("Delete") }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title   = { Text("Delete entry?") },
            text    = { Text("You can take it back from the chip that appears.") },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.deleteEntry(entry.id) },
                    colors  = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { EuLabel("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { EuLabel("Cancel") }
            },
        )
    }
}

@Composable
private fun BoolEditField(entry: PanelEntry, noteText: String, viewModel: LogViewModel) {
    var checked by remember(entry.id) { mutableStateOf(entry.valueBool ?: false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Value:", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        EuSwitch(
            checked         = checked,
            onCheckedChange = { checked = it },
        )
        Spacer(Modifier.width(16.dp))
        TextButton(onClick = { viewModel.saveMetricEntry(entry.id) { it.copy(valueBool = checked, note = noteText.ifBlank { null }) } }) {
            EuLabel("Save")
        }
    }
}

@Composable
private fun NumericEditField(entry: PanelEntry, metric: PanelMetric, isInt: Boolean, noteText: String, viewModel: LogViewModel) {
    var textVal by remember(entry.id) {
        val init = if (isInt) entry.valueInt?.toString() else entry.valueNumeric?.let { "%.4g".format(it) }
        mutableStateOf(init ?: "")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value         = textVal,
            onValueChange = { textVal = it },
            label         = { Text("Value${metric.unit?.let { " ($it)" } ?: ""}") },
            modifier      = Modifier.weight(1f),
            singleLine    = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (isInt) KeyboardType.Number else KeyboardType.Decimal,
                imeAction    = ImeAction.Done,
            ),
        )
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = {
            if (isInt) {
                textVal.toLongOrNull()?.let { v ->
                    viewModel.saveMetricEntry(entry.id) {
                        it.copy(valueInt = v, note = noteText.ifBlank { null })
                    }
                }
            } else {
                textVal.toDoubleOrNull()?.let { v ->
                    viewModel.saveMetricEntry(entry.id) {
                        it.copy(valueNumeric = v, note = noteText.ifBlank { null })
                    }
                }
            }
        }) {
            EuLabel("Save")
        }
    }
}

@Composable
private fun TextEditField(entry: PanelEntry, noteText: String, viewModel: LogViewModel) {
    var textVal by remember(entry.id) { mutableStateOf(entry.valueText ?: "") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value         = textVal,
            onValueChange = { textVal = it },
            label         = { Text("Value") },
            modifier      = Modifier.weight(1f),
            singleLine    = false,
        )
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = {
            viewModel.saveMetricEntry(entry.id) { it.copy(valueText = textVal.ifBlank { null }, note = noteText.ifBlank { null }) }
        }) {
            EuLabel("Save")
        }
    }
}

// ── Note row (Word, Quick note, or Period report) ─────────────────────────────

@Composable
private fun NoteRow(
    note         : LogNote,
    timeFormat   : SimpleDateFormat,
    viewModel    : LogViewModel,
    availableTags: List<String>,
) {
    val isPeriodReport = note.type == NoteType.PERIOD_REPORT.name
    val isFreeNote     = note.type == NoteType.FREE_NOTE.name
    val label = when {
        isPeriodReport -> "Period report"
        isFreeNote     -> "Quick note"
        else           -> "Word"
    }
    var expanded  by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier.fillMaxWidth().then(
            if (isPeriodReport) Modifier.clickable { expanded = !expanded } else Modifier,
        )
    ) {
        Row(
            modifier          = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text     = com.eumeter.look.EuClock.time(timeFormat.format(Date(note.timestamp))),
                style    = MaterialTheme.typography.labelSmall,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 12.dp, top = 2.dp),
            )
            // COPYABLE — the record's own text (Jim: why should anything
            // not be copyable). Selection is a long press; a tap still acts.
            androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { androidx.compose.foundation.text.selection.SelectionContainer { Column {
                Text(
                    text  = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text     = note.text,
                    style    = MaterialTheme.typography.bodySmall,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = when {
                        isPeriodReport && !expanded -> 3
                        isFreeNote                  -> Int.MAX_VALUE
                        else                        -> 3
                    },
                )
            } } }
            var showAnnotate by remember(note.id) { mutableStateOf(false) }
            AnnotateIconButton { showAnnotate = true }
            if (showAnnotate) {
                val existing = viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.NOTE.name to note.id]
                AnnotationDialog(
                    title         = "Edit note & tags — $label",
                    initialNote   = existing?.text ?: "",
                    initialTags   = note.tags,
                    availableTags = availableTags,
                    onCreateTag   = { viewModel.addTag(it) },
                    onSave        = { text, tags -> viewModel.annotateNote(note.id, text, tags) },
                    onDismiss     = { showAnnotate = false },
                )
            }
            if (isPeriodReport) {
                IconButton(onClick = { clipboard.setText(AnnotatedString(note.text)) }) {
                    Icon(
                        imageVector        = Icons.Outlined.ContentCopy,
                        contentDescription = "Copy report",
                        tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        AnnotationLine(viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.NOTE.name to note.id])
        // ── Tag picker: quick notes AND word notes (annotate any entry) ─────
        if (!isPeriodReport) {
            var showTagPicker by remember(note.id) {
                mutableStateOf(note.tags?.isNotBlank() == true)
            }
            if (!showTagPicker) {
                TextButton(
                    onClick  = { showTagPicker = true },
                    modifier = Modifier.padding(start = 40.dp),
                ) { Text("+ Tags", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
            } else {
                TagPickerSection(
                    currentTags   = note.tags,
                    availableTags = availableTags,
                    onTagsChanged = { viewModel.saveNoteTags(note.id, it) },
                    onCreateTag   = { viewModel.addTag(it) },
                    startFolded   = true,
                    modifier      = Modifier.padding(start = 44.dp, end = 8.dp, bottom = 4.dp),
                )
            }
        }
    }
}

// ── Audio row ───────────────────────────────────────────────────────────────────

@Composable
private fun AudioRow(
    entry         : LogEntry.AudioLogEntry,
    timeFormat    : SimpleDateFormat,
    viewModel     : LogViewModel,
    availableTags : List<String>,
) {
    val audio        = entry.audio
    val durationSec  = audio.durationMs / 1000
    val durationLabel = if (durationSec >= 60)
        "${durationSec / 60}m ${durationSec % 60}s"
    else
        "${durationSec}s"
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier          = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text     = com.eumeter.look.EuClock.time(timeFormat.format(Date(audio.timestamp))),
                style    = MaterialTheme.typography.labelSmall,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 12.dp),
            )
            // COPYABLE — the record's own text (Jim: why should anything
            // not be copyable). Selection is a long press; a tap still acts.
            androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { androidx.compose.foundation.text.selection.SelectionContainer { Column {
                Text(
                    text  = "Audio  ·  $durationLabel",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                // Subtitle: attached note preview (analogous to the hex value
                // shown under hue entries). Always rendered so the row is
                // discoverable as note-bearing — tap-expand to add one.
                val subtitle = entry.audio.text?.takeIf { it.isNotBlank() }
                    ?: "(no note — tap to add)"
                Text(
                    text     = subtitle,
                    style    = MaterialTheme.typography.bodySmall,
                    color    = if (entry.audio.text.isNullOrBlank())
                                   MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                               else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            } } }
        }
        // ── Audio tag picker — always visible, same pattern as free notes ────
        var showTagPicker by remember(audio.id) {
            mutableStateOf(audio.tags?.isNotBlank() == true)
        }
        if (!showTagPicker) {
            TextButton(
                onClick  = { showTagPicker = true },
                modifier = Modifier.padding(start = 40.dp),
            ) { Text("+ Tags", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
        } else {
            TagPickerSection(
                currentTags   = audio.tags,
                availableTags = availableTags,
                onTagsChanged = { viewModel.saveAudioTags(audio.id, it) },
                onCreateTag   = { viewModel.addTag(it) },
                startFolded   = true,
                modifier      = Modifier.padding(start = 44.dp, end = 8.dp, bottom = 4.dp),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter   = expandVertically(),
            exit    = shrinkVertically(),
        ) {
            Column(modifier = Modifier.padding(start = 56.dp, end = 8.dp, bottom = 8.dp)) {
                AudioPlayer(
                    filePath   = audio.filePath,
                    durationMs = audio.durationMs,
                )
                Spacer(Modifier.height(8.dp))
                AudioNoteEditor(
                    audioId      = audio.id,
                    existingText = entry.audio.text.orEmpty(),
                    onSave       = { text ->
                        viewModel.updateAudioText(audio.id, text)
                    },
                )
            }
        }
    }
}

@Composable
private fun AudioNoteEditor(
    audioId     : Long,
    existingText: String,
    onSave      : (String) -> Unit,
) {
    var text by remember(audioId, existingText) {
        mutableStateOf(TextFieldValue(existingText, TextRange(existingText.length)))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value         = text,
            onValueChange = { text = it },
            placeholder   = { Text("Add a note…") },
            singleLine    = false,
            maxLines      = 4,
            modifier      = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        TextButton(
            onClick = { onSave(text.text) },
            enabled = text.text != existingText,
        ) { EuLabel("Save") }
    }
}

// ── Audio player ──────────────────────────────────────────────────────────────
//
// Minimal inline player: play/pause toggle + draggable position slider.
// Holds a single MediaPlayer instance tied to the composable's lifecycle.

@Composable
private fun AudioPlayer(
    filePath: String,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val player = remember(filePath) { android.media.MediaPlayer() }
    var prepared  by remember(filePath) { mutableStateOf(false) }
    var isPlaying by remember(filePath) { mutableStateOf(false) }
    var positionMs by remember(filePath) { mutableStateOf(0) }
    // While the user is actively dragging the slider, suppress the playback-position
    // poller so the thumb doesn't jump back and forth.
    var scrubbing by remember(filePath) { mutableStateOf(false) }
    var scrubMs    by remember(filePath) { mutableStateOf(0f) }

    // Initialise the MediaPlayer for the current file.
    androidx.compose.runtime.LaunchedEffect(filePath) {
        try {
            player.reset()
            player.setDataSource(filePath)
            player.setOnCompletionListener {
                isPlaying  = false
                positionMs = 0
                try { it.seekTo(0) } catch (_: Exception) {}
            }
            player.prepare()
            prepared = true
        } catch (_: Exception) {
            prepared = false
        }
    }

    // Release the MediaPlayer when leaving composition or when the file changes.
    androidx.compose.runtime.DisposableEffect(filePath) {
        onDispose {
            try { if (player.isPlaying) player.stop() } catch (_: Exception) {}
            try { player.release() } catch (_: Exception) {}
        }
    }

    // Poll current position while playing.
    androidx.compose.runtime.LaunchedEffect(isPlaying, scrubbing) {
        while (isPlaying && !scrubbing) {
            try { positionMs = player.currentPosition } catch (_: Exception) {}
            kotlinx.coroutines.delay(100L)
        }
    }

    val totalMs   = if (durationMs > 0) durationMs.toInt() else (if (prepared) player.duration else 1)
    val sliderVal = if (scrubbing) scrubMs else positionMs.toFloat().coerceAtMost(totalMs.toFloat())

    Row(
        modifier          = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Filled tonal so the play/pause is a clearly visible round button
        // against any surrounding background, with an explicit contrasting tint
        // on the icon (don't rely on ambient LocalContentColor).
        FilledTonalIconButton(
            onClick = {
                if (!prepared) return@FilledTonalIconButton
                if (isPlaying) {
                    try { player.pause() } catch (_: Exception) {}
                    isPlaying = false
                } else {
                    try {
                        player.start()
                        isPlaying = true
                    } catch (_: Exception) {}
                }
            },
            enabled = prepared,
            colors  = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor   = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) {
            Icon(
                imageVector        = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint               = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Text(
            text     = formatMs(sliderVal.toInt()),
            style    = MaterialTheme.typography.labelSmall,
            color    = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 6.dp),
        )
        androidx.compose.material3.Slider(
            value         = sliderVal,
            onValueChange = { v ->
                scrubbing = true
                scrubMs   = v
            },
            onValueChangeFinished = {
                try { player.seekTo(scrubMs.toInt()) } catch (_: Exception) {}
                positionMs = scrubMs.toInt()
                scrubbing  = false
            },
            valueRange    = 0f..totalMs.toFloat().coerceAtLeast(1f),
            enabled       = prepared,
            modifier      = Modifier.weight(1f),
        )
        Text(
            text     = formatMs(totalMs),
            style    = MaterialTheme.typography.labelSmall,
            color    = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

private fun formatMs(ms: Int): String {
    val totalSec = ms / 1000
    val m = totalSec / 60
    val s = totalSec % 60
    return "%d:%02d".format(m, s)
}

// ── Hue row ───────────────────────────────────────────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(
    logEntry  : LogEntry.SessionLogEntry,
    timeFormat: SimpleDateFormat,
    viewModel : LogViewModel,
    /** A session IS an entry: tapping it opens the session's own record. */
    onOpen    : () -> Unit = {},
) {
    val sess = logEntry.session
    val durationMs = sess.endedAt?.let { (it - sess.startedAt - sess.pausedAccumMs).coerceAtLeast(0L) }
    val durText = durationMs?.let {
        val m = it / 60_000
        if (m >= 60) "%dh %02dm".format(m / 60, m % 60) else "${m}m"
    }
    val paramsPreview = sess.paramsJson?.let { raw ->
        runCatching {
            val o = org.json.JSONObject(raw)
            o.keys().asSequence().joinToString("  ·  ") { k ->
                "${k.substringBefore(":").trim()}: ${o.optString(k)}"
            }
        }.getOrNull()
    }?.takeIf { it.isNotBlank() }

    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(
            modifier          = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text     = com.eumeter.look.EuClock.time(timeFormat.format(Date(sess.startedAt))),
                style    = MaterialTheme.typography.labelSmall,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 12.dp),
            )
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text  = logEntry.session.roomName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text     = "· session",
                        style    = MaterialTheme.typography.labelSmall,
                        color    = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                Text(
                    text  = when {
                        durText != null -> durText +
                            (if (sess.pausedAccumMs > 0) "  (paused ${sess.pausedAccumMs / 60_000}m)" else "")
                        sess.pauseStartedAt != null -> "active — paused"
                        else -> "active"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                paramsPreview?.let {
                    Text(
                        text  = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            var showAnnotate by remember(sess.id) { mutableStateOf(false) }
            AnnotateIconButton { showAnnotate = true }
            if (showAnnotate) {
                val availableTags by viewModel.availableTagNames.collectAsStateWithLifecycle()
                val existing = viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.ROOM_SESSION.name to sess.id]
                AnnotationDialog(
                    title         = "Edit note & tags — ${logEntry.session.roomName} session",
                    initialNote   = existing?.text ?: "",
                    initialTags   = existing?.tags,
                    availableTags = availableTags,
                    onCreateTag   = { viewModel.addTag(it) },
                    onSave        = { text, tags -> viewModel.annotateSession(sess.id, text, tags) },
                    onDismiss     = { showAnnotate = false },
                )
            }
        }
        val ann = viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.ROOM_SESSION.name to sess.id]
        AnnotationLine(ann)
        ann?.let { TagsLine(it.tags) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HueRow(hue: LogHue, timeFormat: SimpleDateFormat, viewModel: LogViewModel) {
    val color = Color(hue.colorArgb)
    val hex   = "#%02X%02X%02X".format(
        (color.red   * 255).toInt(),
        (color.green * 255).toInt(),
        (color.blue  * 255).toInt(),
    )
    val clipboard = LocalClipboardManager.current
    val context   = LocalContext.current
    Column(modifier = Modifier.fillMaxWidth()) {
    Row(
        modifier          = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick     = {},
                onLongClick = {
                    clipboard.setText(AnnotatedString(hex))
                    viewModel.say("Copied $hex")
                },
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text     = com.eumeter.look.EuClock.time(timeFormat.format(Date(hue.timestamp))),
            style    = MaterialTheme.typography.labelSmall,
            color    = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Row(
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text  = "Hue",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(color),
            )
            Text(
                text  = hex,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // RECOLOUR, inside the grace window. The Log could annotate a hue —
        // note and tags — but never change the one thing a hue IS, so a
        // colour picked in a hurry was permanent the moment the capture patch
        // vanished, even with minutes of grace still on the clock (Jim).
        // Same window a pulse edit gets, and it simply stops being offered
        // when the window closes rather than appearing and refusing.
        var recolouring by remember(hue.id) { mutableStateOf(false) }
        if (viewModel.isHueEditable(hue)) {
            TextButton(onClick = { recolouring = true }) {
                Text("recolour", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
        if (recolouring) {
            AlertDialog(
                onDismissRequest = { recolouring = false },
                title = { Text("Change this hue") },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        com.eumeter.ui.capture.HueWheel(
                            onPick = { c ->
                                viewModel.recolourHue(hue.id, c.toArgb())
                                recolouring = false
                            },
                        )
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { recolouring = false }) { EuLabel("Cancel") }
                },
            )
        }
        var showAnnotate by remember(hue.id) { mutableStateOf(false) }
        AnnotateIconButton { showAnnotate = true }
        if (showAnnotate) {
            val availableTags by viewModel.availableTagNames.collectAsStateWithLifecycle()
            val existing = viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.HUE.name to hue.id]
            AnnotationDialog(
                title         = "Edit note & tags — hue",
                initialNote   = existing?.text ?: "",
                initialTags   = hue.tags,
                availableTags = availableTags,
                onCreateTag   = { viewModel.addTag(it) },
                onSave        = { note, tags -> viewModel.annotateHueEntry(hue.id, note, tags) },
                onDismiss     = { showAnnotate = false },
            )
        }
    }
        AnnotationLine(viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.HUE.name to hue.id])
        TagsLine(hue.tags)
    } // end Column
}

// ── Lifecycle row ─────────────────────────────────────────────────────────────

@Composable
private fun LifecycleRow(
    logEntry  : LogEntry.LifecycleLogEntry,
    timeFormat: SimpleDateFormat,
) {
    val (label, color) = when (logEntry.event) {
        "CREATED"    -> "Created"    to MaterialTheme.colorScheme.primary
        "ARCHIVED"   -> "Archived"   to MaterialTheme.colorScheme.onSurfaceVariant
        "UNARCHIVED" -> "Unarchived" to MaterialTheme.colorScheme.secondary
        "TYPE_CHANGED" -> "Type changed" to MaterialTheme.colorScheme.tertiary
        else         -> logEntry.event to MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier          = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text     = com.eumeter.look.EuClock.time(timeFormat.format(Date(logEntry.timestamp))),
            style    = MaterialTheme.typography.labelSmall,
            color    = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text  = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(end = 6.dp),
        )
        Text(
            text  = logEntry.metricName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        logEntry.detail?.let {
            Text(
                text     = it,
                style    = MaterialTheme.typography.labelSmall,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

// ── Survey response row ───────────────────────────────────────────────────────

/** A completed survey sitting. Tap anywhere on the row to open the response viewer. */
@Composable
private fun SurveyResponseRow(
    logEntry  : LogEntry.SurveyLogEntry,
    timeFormat: SimpleDateFormat,
    viewModel : LogViewModel,
    onOpen    : () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
    Row(
        modifier          = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text     = com.eumeter.look.EuClock.time(timeFormat.format(Date(logEntry.response.timestamp))),
            style    = MaterialTheme.typography.labelSmall,
            color    = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text  = "Survey",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(end = 6.dp),
        )
        Text(
            text     = logEntry.response.surveyTitle,
            style    = MaterialTheme.typography.bodyMedium,
            color    = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        var showAnnotate by remember(logEntry.response.id) { mutableStateOf(false) }
        AnnotateIconButton { showAnnotate = true }
        if (showAnnotate) {
            val availableTags by viewModel.availableTagNames.collectAsStateWithLifecycle()
            val existing = viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.SURVEY_RESPONSE.name to logEntry.response.id]
            AnnotationDialog(
                title         = "Edit note & tags — ${logEntry.response.surveyTitle}",
                initialNote   = existing?.text ?: "",
                // Survey responses carry no tags column; tags live on the registry row.
                initialTags   = existing?.tags,
                availableTags = availableTags,
                onCreateTag   = { viewModel.addTag(it) },
                onSave        = { text, tags -> viewModel.annotateSurveyResponse(logEntry.response.id, text, tags) },
                onDismiss     = { showAnnotate = false },
            )
        }
        Icon(
            imageVector        = Icons.AutoMirrored.Outlined.ArrowForwardIos,
            contentDescription = "View response",
            tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier           = Modifier.padding(start = 8.dp).size(12.dp),
        )
    }
    val ann = viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.SURVEY_RESPONSE.name to logEntry.response.id]
    AnnotationLine(ann)
    ann?.let { TagsLine(it.tags) }
    } // end Column
}

// ── Kind label ────────────────────────────────────────────────────────────────

private fun LogEntryKind.label(): String = when (this) {
    LogEntryKind.PULSE     -> "Pulses"
    LogEntryKind.METRIC    -> "Metrics"
    LogEntryKind.SURVEY    -> "Surveys"
    LogEntryKind.WORD      -> "Words"
    LogEntryKind.FREE_NOTE -> "Quick notes"
    LogEntryKind.PERIOD_REPORT -> "Period reports"
    LogEntryKind.SESSION   -> "Sessions"
    LogEntryKind.HUE       -> "Hues"
    LogEntryKind.AUDIO     -> "Audio"
    LogEntryKind.LIFECYCLE -> "Metric events"
}

// ── Date-range filter ─────────────────────────────────────────────────────────

/**
 * Preset presets correspond to dateStart/dateEnd values. The custom range
 * opens a [DateRangePicker] dialog to set arbitrary bounds.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRangeFilterRow(
    startMs : Long?,
    endMs   : Long?,
    onSet   : (Long?, Long?) -> Unit,
    onClear : () -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    val now    = remember { java.util.Calendar.getInstance() }
    fun startOfDay(daysBack: Int): Long {
        val c = java.util.Calendar.getInstance()
        c.set(java.util.Calendar.HOUR_OF_DAY, 0)
        c.set(java.util.Calendar.MINUTE,      0)
        c.set(java.util.Calendar.SECOND,      0)
        c.set(java.util.Calendar.MILLISECOND, 0)
        c.add(java.util.Calendar.DAY_OF_YEAR, -daysBack)
        return c.timeInMillis
    }
    fun startOfThisMonth(): Long {
        val c = java.util.Calendar.getInstance()
        c.set(java.util.Calendar.DAY_OF_MONTH, 1)
        c.set(java.util.Calendar.HOUR_OF_DAY, 0)
        c.set(java.util.Calendar.MINUTE,      0)
        c.set(java.util.Calendar.SECOND,      0)
        c.set(java.util.Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    val today = startOfDay(0)
    val isAll      = startMs == null && endMs == null
    val isToday    = startMs == today && endMs == null
    val is7d       = startMs == startOfDay(6)  && endMs == null
    val is30d      = startMs == startOfDay(29) && endMs == null
    val isMonth    = startMs == startOfThisMonth() && endMs == null
    val isCustom   = !isAll && !isToday && !is7d && !is30d && !isMonth

    LazyRow(
        modifier              = Modifier.padding(top = 8.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            FilterChip(
                selected = isAll,
                onClick  = { onClear() },
                label    = { EuLabel("All time") },
            )
        }
        item {
            FilterChip(
                selected = isToday,
                onClick  = { onSet(today, null) },
                label    = { EuLabel("Today") },
            )
        }
        item {
            FilterChip(
                selected = is7d,
                onClick  = { onSet(startOfDay(6), null) },
                label    = { EuLabel("7 days") },
            )
        }
        item {
            FilterChip(
                selected = is30d,
                onClick  = { onSet(startOfDay(29), null) },
                label    = { EuLabel("30 days") },
            )
        }
        item {
            FilterChip(
                selected = isMonth,
                onClick  = { onSet(startOfThisMonth(), null) },
                label    = { EuLabel("This month") },
            )
        }
        item {
            FilterChip(
                selected = isCustom,
                onClick  = { showPicker = true },
                label    = {
                    val label = if (isCustom) formatDateRange(startMs, endMs) else "Custom…"
                    EuLabel(label)
                },
            )
        }
    }

    if (showPicker) {
        DateRangePickerDialog(
            initialStartMs = startMs,
            initialEndMs   = endMs,
            onDismiss      = { showPicker = false },
            onConfirm      = { s, e ->
                onSet(s, e)
                showPicker = false
            },
        )
    }
    @Suppress("UNUSED_EXPRESSION") now
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRangePickerDialog(
    initialStartMs: Long?,
    initialEndMs  : Long?,
    onDismiss     : () -> Unit,
    onConfirm     : (Long?, Long?) -> Unit,
) {
    // Sensible defaults for a backwards-looking log filter:
    //   - if nothing is set, prefill "last 7 days → today"
    //   - if only the start is set (preset), prefill end = today
    //   - never prefill a start in the future
    // The picker tracks selections at UTC-midnight, so we feed start-of-day
    // UTC values rather than the inclusive +24h-1ms end values we persist.
    fun startOfDayUtc(timeMs: Long): Long {
        val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
        c.timeInMillis = timeMs
        c.set(java.util.Calendar.HOUR_OF_DAY, 0)
        c.set(java.util.Calendar.MINUTE, 0)
        c.set(java.util.Calendar.SECOND, 0)
        c.set(java.util.Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }
    val todayUtc = startOfDayUtc(System.currentTimeMillis())
    val defaultStart = initialStartMs?.let { startOfDayUtc(it) }
        ?: (todayUtc - 6L * 24 * 60 * 60 * 1000)
    val defaultEnd   = initialEndMs?.let { startOfDayUtc(it) } ?: todayUtc

    val currentYear  = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    val pickerState = androidx.compose.material3.rememberDateRangePickerState(
        initialSelectedStartDateMillis = defaultStart,
        initialSelectedEndDateMillis   = defaultEnd,
        yearRange                      = (currentYear - 10)..currentYear,
        selectableDates = object : androidx.compose.material3.SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                utcTimeMillis <= todayUtc
            override fun isSelectableYear(year: Int): Boolean =
                year <= currentYear
        },
    )
    androidx.compose.material3.DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val s = pickerState.selectedStartDateMillis
                // Make the end-of-day inclusive by adding 24h-1ms when an end day is picked.
                val e = pickerState.selectedEndDateMillis?.let { it + 24L * 60 * 60 * 1000 - 1 }
                onConfirm(s, e)
            }) { EuLabel("OK") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { EuLabel("Cancel") }
        },
    ) {
        androidx.compose.material3.DateRangePicker(
            state    = pickerState,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** Compact "Mar 5 → Mar 12" label for the custom-range chip. */
private fun formatDateRange(startMs: Long?, endMs: Long?): String {
    val fmt = SimpleDateFormat("MMM d", java.util.Locale.getDefault())
    val s   = startMs?.let { fmt.format(Date(it)) } ?: "…"
    val e   = endMs  ?.let { fmt.format(Date(it)) } ?: "now"
    return "$s → $e"
}

// ── Habit grid (data view) ──────────────────────────────────────────────────────

/** One folding section head: title, count, and a chevron that says which
 *  way it goes. The whole row toggles. */
@Composable
private fun BrowseSectionHeader(
    title   : String,
    count   : String?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier          = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 6.dp),
    ) {
        Icon(
            imageVector        = if (expanded) Icons.Outlined.KeyboardArrowUp
                                 else Icons.Outlined.KeyboardArrowDown,
            contentDescription = if (expanded) "Collapse" else "Expand",
            tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier           = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text     = title,
            style    = MaterialTheme.typography.titleMedium,
            color    = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (count != null) Text(
            text  = count,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(2.dp))
}

@Composable
private fun BrowseView(
    categories     : List<BrowseCategory>,
    annotationCount: Int,
    onOpenKind     : (LogEntryKind) -> Unit,
    onOpenMetric   : (Long) -> Unit,
    /** Quick notes get a real navigator, not just a filtered timeline. */
    onOpenQuickNotes: () -> Unit = {},
    /** Period reports navigate by period shape in their own screen. */
    onOpenPeriodReports: () -> Unit = {},
    /** Rooms are FOLDERS here — each opens its own data space. */
    rooms           : List<BrowseRoom> = emptyList(),
    onOpenRoom      : (Long) -> Unit = {},
    modifier       : Modifier = Modifier,
) {
    val dateFmt = remember { SimpleDateFormat("MMM d", java.util.Locale.getDefault()) }
    val metricCat = categories.firstOrNull { it.kind == LogEntryKind.METRIC }
    // EVERY STREAM, INCLUDING THE EMPTY ONES. This filtered on `count > 0`,
    // so a capture stream did not exist on this screen until you had already
    // used it — you could not find out that pulses, words, hues or audio were
    // a thing by looking at the place they live (Jim). The row renderer has
    // always had "none yet" ready for exactly this case; the filter is what
    // made that branch unreachable. The category list is fixed-cardinality,
    // so showing them all costs one quiet row each.
    val streams   = categories.filter { it.kind != LogEntryKind.METRIC }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = 8.dp, bottom = 24.dp),
    ) {
        // ── YOUR data types — the metrics you defined. Front and centre.
        // Every section header is a COLLAPSE toggle (state survives leaving
        // the screen): a long metric list must never bury the rooms below.
        // CLOSED BY DEFAULT (Jim, 2026-09-23): three folded headers —
        // Your data, Rooms, Captures — fit one screen, so the section you
        // came for is one tap away rather than below a long metric list.
        val allMetricRows = metricCat?.metrics.orEmpty()
        var metricsExpanded by rememberSaveable { mutableStateOf(false) }
        BrowseSectionHeader(
            title    = "Your data",
            count    = allMetricRows.size.toString(),
            expanded = metricsExpanded,
            onToggle = { metricsExpanded = !metricsExpanded },
        )
        if (metricsExpanded) {
        var browseQuery by remember { mutableStateOf("") }
        if (allMetricRows.size > 6) {
            OutlinedTextField(
                value         = browseQuery,
                onValueChange = { browseQuery = it },
                placeholder   = { Text("Search metrics…") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            )
        }
        val metricRows = allMetricRows.filter {
            browseQuery.isBlank() || it.label.contains(browseQuery, ignoreCase = true)
        }
        if (allMetricRows.isEmpty()) {
            Text(
                text  = "No metrics yet — create tiles on the home screen and everything you log lands here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        metricRows.forEach { bm ->
            Surface(
                shape    = MaterialTheme.shapes.medium,
                color    = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clickable { onOpenMetric(bm.id) },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier          = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text     = bm.label,
                            style    = MaterialTheme.typography.bodyLarge,
                            color    = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text  = bm.typeName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text  = bm.count.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (bm.count > 0) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Never a label for an absence: the ghosted 0 says it.
                        bm.latestTs?.let {
                            Text(
                                text  = dateFmt.format(Date(it)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        } // end Your data (collapsible)

        // ── Rooms — sub-apps, each a folder into its own data space. ──
        if (rooms.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            var roomsExpanded by rememberSaveable { mutableStateOf(false) }
            BrowseSectionHeader(
                title    = "Rooms",
                count    = rooms.size.toString(),
                expanded = roomsExpanded,
                onToggle = { roomsExpanded = !roomsExpanded },
            )
            if (roomsExpanded) rooms.forEach { room ->
                Surface(
                    shape    = MaterialTheme.shapes.medium,
                    color    = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clickable { onOpenRoom(room.id) },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier          = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text     = room.name,
                                style    = MaterialTheme.typography.bodyLarge,
                                color    = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                // No sessions = just a room. "0 sessions" forced the
                                // idea of sessions onto rooms that don't use them.
                                text  = if (room.sessionCount == 0) "room"
                                        else "room · ${room.sessionCount} session${if (room.sessionCount == 1) "" else "s"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        room.latestTs?.let {
                            Text(
                                text  = dateFmt.format(Date(it)),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // ── Captures + system streams — compact, one line each. ──
        if (streams.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            var streamsExpanded by rememberSaveable { mutableStateOf(false) }
            BrowseSectionHeader(
                title    = "Captures",
                count    = null,
                expanded = streamsExpanded,
                onToggle = { streamsExpanded = !streamsExpanded },
            )
            if (streamsExpanded) Text(
                text  = "One door per stream — everything of that kind, in one place.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 2.dp),
            )
            if (streamsExpanded) streams.forEach { cat ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier          = Modifier
                        .fillMaxWidth()
                        .clickable {
                            when (cat.kind) {
                                LogEntryKind.FREE_NOTE     -> onOpenQuickNotes()
                                LogEntryKind.PERIOD_REPORT -> onOpenPeriodReports()
                                else                       -> cat.kind?.let(onOpenKind)
                            }
                        }
                        .padding(vertical = 9.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text  = cat.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text  = cat.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        )
                    }
                    Text(
                        text  = buildString {
                            if (cat.count == 0) append("none yet")
                            else {
                                append("${cat.count} so far")
                                cat.latestTs?.let { append("\n${"last " + dateFmt.format(Date(it))}") }
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
            if (annotationCount > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier          = Modifier.fillMaxWidth().padding(vertical = 9.dp),
                ) {
                    Text(
                        text     = "Annotations (shown under their entries)",
                        style    = MaterialTheme.typography.bodyMedium,
                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text  = annotationCount.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** The log's views as the family's one view control (ui-core LogViewPick): glyphs, never word chips. */
@Composable
private fun LogViewToggle(mode: LogViewMode, onSelect: (LogViewMode) -> Unit) {
    com.eumeter.ui.log.LogViewPick(
        mode, onSelect, Modifier.padding(top = 8.dp),
        tooltip = { label, content -> com.eumeter.ui.note.LabelTooltip(label) { content() } },
    )
}

/**
 * Metrics × periods matrix. Columns are bucketed by [gridUnit] (Day/Week/Month),
 * applied uniformly to all rows. Each row is a metric; each cell shows logged
 * data for that period. Tapping a cell opens a detail sheet listing all entries
 * in that period — no timeline navigation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HabitGridView(
    grid        : LogGrid,
    gridUnit    : GridPeriodUnit,
    onUnitChange: (GridPeriodUnit) -> Unit,
    viewModel   : LogViewModel,
    modifier    : Modifier = Modifier,
) {
    var detailCell by remember { mutableStateOf<Pair<PanelMetric, LogGridCell>?>(null) }
    var searchText by remember { mutableStateOf("") }

    if (grid.rows.isEmpty() || grid.columnCount == 0) {
        Spacer(Modifier.height(64.dp))
        Text(
            text  = "No metric data yet.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val hScroll = rememberScrollState()
    val labelW  = 104.dp
    // Month columns carry full month names ("September") — give them room.
    val cellW   = if (gridUnit == GridPeriodUnit.MONTH) 84.dp else 58.dp
    val cellH   = 40.dp
    val columnLabels = remember(grid) {
        grid.rows.firstOrNull()?.cells?.map { it.label }.orEmpty()
    }
    val filteredRows = remember(grid.rows, searchText) {
        if (searchText.isBlank()) grid.rows
        else grid.rows.filter { row -> row.metric.label().contains(searchText, ignoreCase = true) }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        // Unit toggle: Day / Week / Month
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 4.dp),
        ) {
            GridPeriodUnit.entries.forEach { unit ->
                FilterChip(
                    selected = unit == gridUnit,
                    onClick  = { onUnitChange(unit) },
                    label    = { EuLabel(when (unit) {
                        GridPeriodUnit.DAY   -> "Day"
                        GridPeriodUnit.WEEK  -> "Week"
                        GridPeriodUnit.MONTH -> "Month"
                    }) },
                )
            }
        }
        // Search / filter
        OutlinedTextField(
            value         = searchText,
            onValueChange = { searchText = it },
            placeholder   = { Text("Filter metrics…", style = MaterialTheme.typography.bodySmall) },
            singleLine    = true,
            textStyle     = MaterialTheme.typography.bodySmall,
            leadingIcon   = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon  = if (searchText.isNotEmpty()) {
                { IconButton(onClick = { searchText = "" }) {
                    Icon(Icons.Outlined.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                } }
            } else null,
            modifier      = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        )
        // Column headers: first column = "Today" (DAY) or actual label; rest = real dates.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(labelW))
            Row(modifier = Modifier.horizontalScroll(hScroll)) {
                for (j in 0 until grid.columnCount) {
                    Text(
                        text      = when {
                            j == 0 && gridUnit == GridPeriodUnit.DAY -> "Today"
                            else -> columnLabels.getOrElse(j) { "−$j" }
                        },
                        style     = MaterialTheme.typography.labelSmall,
                        color     = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines  = 1,
                        textAlign = TextAlign.Center,
                        modifier  = Modifier.width(cellW).padding(vertical = 4.dp),
                    )
                }
            }
        }
        HorizontalDivider()
        filteredRows.forEach { row ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text     = row.metric.label(),
                    style    = MaterialTheme.typography.bodySmall,
                    color    = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(labelW).padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
                )
                Row(modifier = Modifier.horizontalScroll(hScroll)) {
                    row.cells.forEach { cell ->
                        HabitCell(
                            metric = row.metric,
                            cell   = cell,
                            width  = cellW,
                            height = cellH,
                            onTap  = { detailCell = row.metric to cell },
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
        }
        Spacer(Modifier.height(96.dp))
    }

    val detail = detailCell
    if (detail != null) {
        val (metric, cell) = detail
        val clockHidden = com.eumeter.look.EuClock.hidden
        val timeFormat = remember(clockHidden) { SimpleDateFormat(if (clockHidden) "MMM d" else "MMM d, HH:mm", java.util.Locale.getDefault()) }
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { detailCell = null },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // Scrollable: a period can hold many entries, and the sheet
                    // opens at partial height — without scroll, everything past
                    // the newest entry was silently clipped below the fold.
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text  = metric.label(),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text  = cell.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                if (cell.entries.isEmpty()) {
                    Text(
                        text  = "No entries in this period.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    cell.entries.sortedByDescending { it.timestamp }.forEach { entry ->
                        var showAnnotate by remember(entry.id) { mutableStateOf(false) }
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment     = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text  = com.eumeter.look.EuClock.time(timeFormat.format(Date(entry.timestamp))),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val value = when {
                                    entry.valueBool    != null -> if (entry.valueBool) "✓" else "✗"
                                    entry.valueNumeric != null -> "%.2g".format(entry.valueNumeric).trimEnd('0').trimEnd('.')
                                    entry.valueInt     != null -> entry.valueInt.toString()
                                    entry.valueText    != null -> entry.valueText
                                    else                       -> "—"
                                }
                                Text(
                                    text      = value ?: "—",
                                    style     = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.End,
                                    modifier  = Modifier.weight(1f).padding(start = 16.dp),
                                )
                                AnnotateIconButton { showAnnotate = true }
                            }
                            entry.note?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    text  = "“$it”",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            AnnotationLine(viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.METRIC_ENTRY.name to entry.id])
                            TagsLine(entry.tags)
                        }
                        if (showAnnotate) {
                            val availableTags by viewModel.availableTagNames.collectAsStateWithLifecycle()
                            val existing = viewModel.annotations.collectAsStateWithLifecycle().value[AnnotatedKind.METRIC_ENTRY.name to entry.id]
                            AnnotationDialog(
                                title         = "Edit note & tags — ${metric.label()}",
                                initialNote   = existing?.text ?: "",
                                initialTags   = entry.tags,
                                availableTags = availableTags,
                                onCreateTag   = { viewModel.addTag(it) },
                                onSave        = { note, tags -> viewModel.annotateMetricEntry(entry.id, note, tags) },
                                onDismiss     = { showAnnotate = false },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HabitCell(
    metric: PanelMetric,
    cell  : LogGridCell,
    width : Dp,
    height: Dp,
    onTap : () -> Unit,
) {
    val bg = when {
        !cell.hasData -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.25f)
        cell.goalMet  -> metric.completeColor()
        else          -> metric.completeColor().copy(alpha = 0.45f)
    }
    val fg = if (cell.hasData) contrastingContentColor(bg)
             else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .width(width)
            .height(height)
            .padding(2.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .clickable { onTap() }
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (cell.display.isNotEmpty()) {
            Text(
                text      = cell.display,
                style     = MaterialTheme.typography.labelMedium,
                color     = fg,
                maxLines  = 1,
                overflow  = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}
// ── Backfill: add past data ─────────────────────────────────────────────────────

/**
 * "Add past entry" — for data the user forgot to log at the time (last night's
 * sleep, a missed meal). Saved entries carry [MetricEntry.isBackfill] so they
 * stay distinguishable from live logging in the DB, data.json, and exports.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackfillEntrySheet(
    metrics: List<PanelMetric>,
    /** Metric id → where it lives, in the order things live (home page by
     *  page, cabinets, no tile). What is not listed (a room's) comes last. */
    places: List<Pair<Long, String>> = emptyList(),
    latestTimestampOf: suspend (metricId: Long) -> Long?,
    onDismiss: () -> Unit,
    onSave: (
        metricId: Long, timestampMs: Long,
        valueNumeric: Double?, valueInt: Long?, valueBool: Boolean?, valueText: String?,
        note: String?,
    ) -> Unit,
) {
    // SAVEABLE (walkthrough 2026-11-21): a turn of the phone rebuilds the
    // screen, and a past entry half filled in was lost with it. The metric
    // is kept by id and found again in [metrics].
    var metricId by rememberSaveable { mutableStateOf<Long?>(null) }
    val metric: PanelMetric? = metricId?.let { id -> metrics.firstOrNull { it.id == id } }

    // Date + time default to now; the pickers walk backwards from there.
    val nowCal = remember { java.util.Calendar.getInstance() }
    var dateMs by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }
    var hour   by rememberSaveable { mutableStateOf(nowCal.get(java.util.Calendar.HOUR_OF_DAY)) }
    var minute by rememberSaveable { mutableStateOf(nowCal.get(java.util.Calendar.MINUTE)) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    var numberText by rememberSaveable { mutableStateOf("") }
    var textValue  by rememberSaveable { mutableStateOf("") }
    var boolValue  by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var choice     by rememberSaveable { mutableStateOf<String?>(null) }
    var noteText   by rememberSaveable { mutableStateOf("") }

    val timestampMs = remember(dateMs, hour, minute) {
        java.util.Calendar.getInstance().apply {
            timeInMillis = dateMs
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, minute)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    val m = metric
    val choiceOptions = remember(m) {
        runCatching {
            val arr = org.json.JSONObject(m?.config ?: "{}").optJSONArray("options")
            buildList { if (arr != null) repeat(arr.length()) { i -> add(arr.getString(i)) } }
        }.getOrDefault(emptyList())
    }
    val valueReady = when (m?.inputType) {
        null                             -> false
        PanelInputType.BOOLEAN         -> boolValue != null
        PanelInputType.NUMERIC,
        PanelInputType.INTEGER         -> numberText.toDoubleOrNull() != null
        PanelInputType.MULTIPLE_CHOICE -> !choice.isNullOrBlank() || textValue.isNotBlank()
        else                             -> textValue.isNotBlank()
    }
    val inFuture = timestampMs > System.currentTimeMillis()

    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp)
                // Ten-plus children and a keyboard: without a scroll the
                // Save button sat below the sheet's fold, and with the
                // manifest's adjustNothing the IME covered whichever field
                // was being typed into. imePadding is the ONLY thing that
                // moves content off the keyboard in this app.
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Add past entry", style = MaterialTheme.typography.titleMedium)
            Text(
                text  = "For data you forgot to log at the time. Saved entries are marked “added later”.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // ── Metric — the field searches; below it the metrics sit in
            // their kinds, every kind folded until tapped (a big library is
            // never one endless run). Typing opens whatever matches.
            var picking     by remember { mutableStateOf(true) }
            var metricQuery by remember { mutableStateOf("") }
            OutlinedTextField(
                value         = if (picking) metricQuery else (m?.label() ?: ""),
                onValueChange = { metricQuery = it; picking = true },
                label         = { Text("Metric") },
                placeholder   = { Text("Type to search…") },
                singleLine    = true,
                trailingIcon  = {
                    IconButton(onClick = { picking = !picking }) { ExposedDropdownMenuDefaults.TrailingIcon(picking) }
                },
                modifier      = Modifier.fillMaxWidth(),
            )
            if (picking) {
                // WHERE THEY LIVE, never A–Z (Jim): one group per place
                // in the order places and tiles sit, a name only as the
                // last tie-break. Shared ordering: placedMetricGroups.
                val groups = remember(metrics, places, metricQuery) {
                    com.eumeter.ui.cabinet.placedMetricGroups(
                        items = metrics.filter { foldMatches(metricQuery, it.label(), it.inputType.displayName) },
                        places = places,
                        idOf = { it.id },
                        nameOf = { it.label() },
                        ageOf = { it.id },
                    )
                }
                FoldedGroups(groups, metricQuery, itemKey = { it.id.toString() }, maxHeight = 320.dp) { candidate ->
                    FoldRow(candidate.label(), onClick = {
                        metricId = candidate.id
                        metricQuery = ""
                        numberText = ""; textValue = ""; boolValue = null; choice = null
                        picking = false
                    })
                }
            }

            // ── When ─────────────────────────────────────────────────────
            val dayFmt  = remember { SimpleDateFormat(com.eumeter.common.EuDate.WITH_DAY, java.util.Locale.getDefault()) }
            val timeFmt = remember { SimpleDateFormat("HH:mm", java.util.Locale.getDefault()) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedButton(
                    onClick  = { showDatePicker = true },
                    modifier = Modifier.weight(1.5f),
                ) { EuLabel(dayFmt.format(Date(timestampMs))) }
                androidx.compose.material3.OutlinedButton(
                    onClick  = { showTimePicker = true },
                    modifier = Modifier.weight(1f),
                ) { EuLabel(timeFmt.format(Date(timestampMs))) }
            }
            if (inFuture) {
                Text(
                    text  = "That time is in the future.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // ── "Becomes current state" caution ──────────────────────────
            // No entry exists after the chosen time, so this backfill will be
            // the metric's LATEST entry — for until-changed / latest-value
            // metrics that IS the state panels display and taps toggle from.
            // Deliberate design: no hidden state-restoring entries are ever
            // fabricated; the user decides with eyes open instead.
            var latestTs     by remember { mutableStateOf<Long?>(null) }
            var latestLoaded by remember { mutableStateOf(false) }
            LaunchedEffect(m?.id) {
                latestLoaded = false
                latestTs     = m?.let { latestTimestampOf(it.id) }
                latestLoaded = m != null
            }
            val becomesCurrent = m != null && latestLoaded && !inFuture &&
                (latestTs == null || timestampMs > latestTs!!)
            if (becomesCurrent) {
                Text(
                    text  = "No entry exists after this time — this will become the metric's most recent entry, and tiles will show it as the current value.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            // ── Value (type-appropriate) ──────────────────────────────────
            when (m?.inputType) {
                PanelInputType.BOOLEAN -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = boolValue == true,  onClick = { boolValue = true },  label = { EuLabel("Yes") })
                    FilterChip(selected = boolValue == false, onClick = { boolValue = false }, label = { EuLabel("No") })
                }
                PanelInputType.NUMERIC, PanelInputType.INTEGER -> OutlinedTextField(
                    value           = numberText,
                    onValueChange   = { numberText = it },
                    label           = { Text("Value" + (m.unit?.let { " ($it)" } ?: "")) },
                    singleLine      = true,
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    modifier        = Modifier.fillMaxWidth(),
                )
                PanelInputType.MULTIPLE_CHOICE -> {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(choiceOptions) { option ->
                            FilterChip(
                                selected = choice == option,
                                onClick  = { choice = option; textValue = "" },
                                label    = { EuLabel(option) },
                            )
                        }
                    }
                }
                PanelInputType.STRING -> OutlinedTextField(
                    value         = textValue,
                    onValueChange = { textValue = it },
                    label         = { Text("Value") },
                    modifier      = Modifier.fillMaxWidth(),
                )
                else -> {}
            }

            OutlinedTextField(
                value         = noteText,
                onValueChange = { noteText = it },
                label         = { Text("Note (optional)") },
                modifier      = Modifier.fillMaxWidth(),
            )

            FilledTonalButton(
                enabled  = m != null && valueReady && !inFuture,
                onClick  = {
                    val mm = m ?: return@FilledTonalButton
                    val note = noteText.trim().ifBlank { null }
                    when (mm.inputType) {
                        PanelInputType.BOOLEAN ->
                            onSave(mm.id, timestampMs, null, null, boolValue, null, note)
                        PanelInputType.NUMERIC ->
                            onSave(mm.id, timestampMs, numberText.toDoubleOrNull(), null, null, null, note)
                        PanelInputType.INTEGER ->
                            onSave(mm.id, timestampMs, null, numberText.toDoubleOrNull()?.toLong(), null, null, note)
                        PanelInputType.MULTIPLE_CHOICE ->
                            onSave(mm.id, timestampMs, null, null, null, choice ?: textValue.trim(), note)
                        else ->
                            onSave(mm.id, timestampMs, null, null, null, textValue.trim(), note)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { EuLabel("Save entry") }
        }
    }

    if (showDatePicker) {
        val dpState = rememberDatePickerState(initialSelectedDateMillis = timestampMs)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton    = {
                TextButton(onClick = {
                    dpState.selectedDateMillis?.let { utcMs ->
                        // DatePicker reports UTC-midnight of the chosen date;
                        // re-anchor that calendar date in the local timezone.
                        val utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
                            .apply { timeInMillis = utcMs }
                        dateMs = java.util.Calendar.getInstance().apply {
                            set(
                                utc.get(java.util.Calendar.YEAR),
                                utc.get(java.util.Calendar.MONTH),
                                utc.get(java.util.Calendar.DAY_OF_MONTH),
                                12, 0, 0,
                            )
                        }.timeInMillis
                    }
                    showDatePicker = false
                }) { EuLabel("OK") }
            },
            dismissButton    = {
                TextButton(onClick = { showDatePicker = false }) { EuLabel("Cancel") }
            },
        ) { DatePicker(state = dpState) }
    }

    if (showTimePicker) {
        val tpState = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title            = { Text("Time") },
            text             = { TimePicker(state = tpState) },
            confirmButton    = {
                TextButton(onClick = {
                    hour   = tpState.hour
                    minute = tpState.minute
                    showTimePicker = false
                }) { EuLabel("OK") }
            },
            dismissButton    = {
                TextButton(onClick = { showTimePicker = false }) { EuLabel("Cancel") }
            },
        )
    }
}

/** One stable key per row of a day: kind and record id, made unique within
 *  the day if anything ever appears twice (a duplicate key would crash the
 *  list, so a repeat gets a counter rather than trust). */
private fun logRowKeys(day: String, entries: List<LogEntry>): List<String> {
    val seen = HashMap<String, Int>()
    return entries.map { e ->
        val base = day + "|" + when (e) {
            is LogEntry.PulseLogEntry     -> "pulse-${e.pulse.id}"
            is LogEntry.MetricLogEntry    -> "entry-${e.entry.id}"
            is LogEntry.NoteLogEntry      -> "note-${e.note.id}"
            is LogEntry.SessionLogEntry   -> "session-${e.session.id}"
            is LogEntry.HueLogEntry       -> "hue-${e.hue.id}"
            is LogEntry.AudioLogEntry     -> "audio-${e.audio.id}"
            is LogEntry.SurveyLogEntry    -> "survey-${e.response.id}"
            is LogEntry.LifecycleLogEntry -> "life-${e.metricId}-${e.event}-${e.timestamp}"
        }
        val n = seen.merge(base, 1, Int::plus)!!
        if (n == 1) base else "$base#$n"
    }
}

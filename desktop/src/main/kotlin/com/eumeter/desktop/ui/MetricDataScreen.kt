package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.width
import com.eumeter.look.EuLabel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.showAt
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.metricLabel
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.data.DataAgg
import com.eumeter.ui.data.DataBehindInput
import com.eumeter.ui.data.DataBehindPage
import com.eumeter.ui.data.DataFigure
import com.eumeter.ui.data.DataGrouping
import com.eumeter.ui.data.dataBehind
import com.eumeter.ui.data.MetricDataView
import com.eumeter.ui.data.buildBuckets
import com.eumeter.ui.data.dataViewFor
import com.eumeter.ui.data.formatDurationSecs
import com.eumeter.ui.data.formatMetricValue
import com.eumeter.ui.data.goalInfoOf
import com.eumeter.ui.data.isDurationLike
import com.eumeter.ui.data.periodInfoOf
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import org.json.JSONObject

/**
 * One metric's history — THE PHONE'S MetricDataScreen, ported line for
 * line (app/.../screens/data/MetricDataScreen.kt).
 *
 * The desktop had its own idea here: a strip of headline stats, a chart, and
 * a list of COUNTS PER PERIOD where the phone lists the entries, all inside
 * a column that could not scroll, with the grouping chips squeezed until "By
 * month" stood on end (Jim: unusable, and not what the phone shows). Every
 * one of those was an invention. This is the phone's page: one scrolling
 * column — header, range, grouping and aggregation chips, the shared per-type
 * view, then the ENTRIES NEWEST FIRST with timestamp, value, note, annotation,
 * tags, and edit / delete on every row. Only the data source differs: rows
 * from the record folder instead of Room.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MetricDataScreen(
    store: DesktopStore,
    metricUid: String,
    onBack: () -> Unit,
    /** The Log, narrowed to this metric — the phone's "Timeline" button. */
    onOpenTimeline: (metricUid: String) -> Unit = {},
    /**
     * The way out of the entries behind a figure while they are shown, else
     * null: the app's back button closes them before it leaves the page
     * (MetricsScreen hands it on, as it does its own sub-screens).
     */
    onInnerBackChange: ((() -> Unit)?) -> Unit = {},
) {
    val revision by store.revision.collectAsState()

    val metricRow = remember(revision, metricUid) {
        store.rows(T.METRICS).firstOrNull { it.isLive && it.optString("uid") == metricUid }
    }
    if (metricRow == null) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            TextButton(onClick = onBack, modifier = Modifier.handCursor()) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); EuLabel("Metrics") }
            EmptyHint("That metric is no longer in this record.")
        }
        return
    }

    val type = remember(metricRow) {
        runCatching { PanelInputType.valueOf(metricRow.optString("inputType")) }
            .getOrDefault(PanelInputType.NUMERIC)
    }
    val cfg = remember(metricRow) {
        runCatching { JSONObject(metricRow.optString("config").ifBlank { "{}" }) }.getOrDefault(JSONObject())
    }
    val isNumeric = type == PanelInputType.NUMERIC || type == PanelInputType.INTEGER || type == PanelInputType.DURATION ||
        type == PanelInputType.TIMER
    val isAlarm = type == PanelInputType.ALARM
    val isBool = type == PanelInputType.BOOLEAN
    val isTextual = type == PanelInputType.STRING || type == PanelInputType.MULTIPLE_CHOICE
    val isNote = type.isNoteLike
    val duration = remember(type) { isDurationLike(type) }
    val unit = metricRow.strOrNull("unit")

    // The phone's view model, inlined: entries newest first (resets and
    // summaries are machinery, not data), the reset rows kept aside for the
    // standing-note final-state walk, annotations by entry id.
    // A PHONE-USE metric's entries are the phone's sealed day files, read
    // now (PhoneUseFiles); every other metric's are its rows.
    val allRows = remember(revision, metricUid) {
        com.eumeter.desktop.store.PhoneUseFiles.entryRows(store.folder, metricRow)
            ?: com.eumeter.desktop.store.FamilyUseFiles.entryRows(store.folder, metricRow)      // the family's use streams (messages-use…)
            ?: com.eumeter.desktop.store.BrowserUseFiles.entryRows(store.folder, metricRow)      // eubrowser's rows, the same way
            ?: store.entriesOf(metricUid)
    }
    val entries = remember(allRows) {
        allRows.filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
            .sortedByDescending { it.optLong("timestamp") }
    }
    val resetRows = remember(allRows) { allRows.filter { it.optBoolean("isReset") } }
    val annotations = remember(revision) {
        store.rows(T.ANNOTATIONS)
            .filter { it.isLive && it.optString("entryKind") == "METRIC_ENTRY" }
            .associateBy { it.optLong("entryId") }
    }
    val panelEntries = remember(entries, metricRow) { entries.map { it.toPanelEntry(metricRow.optLong("id")) } }

    val semantics = remember(cfg, type) { com.eumeter.ui.model.effectiveEntrySemantics(cfg, type) }
    val resetMode = remember(cfg, type) { com.eumeter.ui.model.effectiveResetMode(cfg, type) }
    val isEvent = com.eumeter.ui.data.readsAsEvents(semantics, duration)
    val periodInfo = remember(metricRow, resetMode) { periodInfoOf(metricRow.strOrNull("config"), resetMode) }
    val goal = remember(metricRow) { goalInfoOf(metricRow.strOrNull("config")) }
    // Default view = the metric's own shape: events bucket by their EXACT
    // period; states show the raw series. The choice is always the user's.
    var grouping by remember(metricUid) {
        mutableStateOf(
            when {
                !isEvent -> DataGrouping.RAW
                periodInfo.hasPeriod -> DataGrouping.PERIOD
                else -> DataGrouping.DAY
            },
        )
    }
    var agg by remember(metricUid) { mutableStateOf(if (isEvent) DataAgg.SUM else DataAgg.AVG) }
    // Day-change time and week start: the RECORD's calendar (RecordSettings),
    // the same values the phone buckets by — set on either device, read here.
    val dayOffsetMs = remember(revision) { com.eumeter.desktop.store.RecordSettings.dayOffsetMs(store) }
    val weekStartDay = remember(revision) { com.eumeter.desktop.store.RecordSettings.weekStartCalendar(store) }

    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var confirmDelete by remember { mutableStateOf<JSONObject?>(null) }
    editing?.let { row ->
        EditStoredRowDialog(
            store = store, table = T.ENTRIES, uid = row.optString("uid"),
            title = metricRow.metricLabel(),
            initialText = row.strOrNull("note") ?: "",
            initialTags = row.strOrNull("tags") ?: "",
            onClose = { editing = null },
        )
    }
    confirmDelete?.let { row ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete entry?") },
            text = {
                Text(
                    (if (row.optLong("editLockedAt", 0L) > 0L) "This entry is edit-locked. " else "") +
                        "Deleting marks, never erases — the row stays in your record as deleted.",
                )
            },
            confirmButton = {
                TextButton(onClick = { store.tombstone(T.ENTRIES, row.optString("uid")); confirmDelete = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { EuLabel("Cancel") } },
        )
    }

    // THE ENTRIES BEHIND A FIGURE (2026-12-06): every figure, bar, square and
    // line of the view opens what it was worked out from, in the page's
    // place (ui-core DataBehind.kt chooses them, DataBehindPage shows them,
    // one page for the phone and here). What was tapped is kept, not the
    // answer, so an entry edited from that list is at once the entry shown.
    val view = dataViewFor(
        isAlarm = isAlarm, isNumeric = isNumeric, isBool = isBool,
        isTextual = isTextual, grouping = grouping, isEvent = isEvent,
    )
    // The goal is judged only where a bar is the goal's own period (goalJudgedIn); the header still names it.
    val judged = com.eumeter.ui.data.goalJudgedIn(goal, isEvent, grouping, periodInfo)
    // ONE "now" for the page and for the rows behind its figures: the periods run to now (and a rolling window is
    // counted back from it), so a bar and the entries it opens must be cut at the same moment.
    val pageNow = remember(metricUid, panelEntries, grouping) { System.currentTimeMillis() }
    var figure by remember(metricUid) { mutableStateOf<DataFigure?>(null) }
    androidx.compose.runtime.DisposableEffect(figure != null) {
        onInnerBackChange(if (figure != null) ({ figure = null }) else null)
        onDispose { onInnerBackChange(null) }
    }
    // Kept across the visit to the entries, so Back lands where the tap was.
    val scroll = rememberScrollState()
    figure?.let { f ->
        val behind = remember(f, view, panelEntries, grouping, agg, judged, duration, dayOffsetMs, weekStartDay, periodInfo, pageNow) {
            dataBehind(f, DataBehindInput(view, panelEntries, grouping, agg, judged, duration, dayOffsetMs, weekStartDay, periodInfo, pageNow))
        }
        val tzIds = remember(entries) { entries.associate { it.optString("uid") to it.strOrNull("tzId") } }
        DataBehindPage(
            behind = behind,
            duration = duration,
            alarm = isAlarm,
            onBack = { figure = null },
            whenText = { e -> entryWhenText(e.timestamp, e.tzOffsetMin, tzIds[e.uid]) },
            modifier = Modifier.padding(horizontal = 16.dp),
            annotationOf = { e -> annotations[e.id]?.optString("text") },
            // The list's own editor, for the entries the list offers it for.
            canOpen = { !isAlarm },
            onOpenEntry = { e -> editing = entries.firstOrNull { it.optString("uid").isNotBlank() && it.optString("uid") == e.uid } },
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp),
    ) {
        // ── Header ────────────────────────────────────────────────────────
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.handCursor()) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = metricRow.metricLabel(),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = buildString {
                        append(typeDisplayName(type))
                        unit?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                        append(" · ${entries.size} ${if (entries.size == 1) "entry" else "entries"}")
                        goal?.let { append(" · goal ${it.summary}") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // This metric in the log's Timeline: the log's own glyph (FAMILY_UI.md §4).
            com.eumeter.ui.note.LabelTooltip("Timeline") {
                androidx.compose.material3.IconButton(onClick = { onOpenTimeline(metricUid) }, modifier = Modifier.handCursor()) {
                    androidx.compose.material3.Icon(com.eumeter.look.EuIcons.Timeline, contentDescription = "Timeline")
                }
            }
        }
        entries.takeIf { it.isNotEmpty() }?.let { list ->
            Text(
                text = showAt(list.last().optLong("timestamp"), null, com.eumeter.common.EuDate.PATTERN) +
                    "  →  " + showAt(list.first().optLong("timestamp"), null, com.eumeter.common.EuDate.PATTERN),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 48.dp),
            )
        }
        Spacer(Modifier.height(10.dp))

        if (entries.isEmpty()) {
            Text(
                text = "Nothing logged yet. Every entry lands here, in the timeline, and in your backup.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }

        // ── View choice: how to slice the data. FlowRow, so the chips wrap
        // on a narrow window instead of being squeezed until they stand on
        // end — the phone's Row has the width of a phone to fill.
        if (!isNote) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DataGrouping.entries
                    .filter { it != DataGrouping.PERIOD || periodInfo.hasPeriod }
                    .forEach { g ->
                        FilterChip(
                            selected = grouping == g,
                            onClick = { grouping = g },
                            label = { EuLabel(g.label) },
                            modifier = Modifier.handCursor(),
                        )
                    }
            }
            // Custom timing is never opaque: say exactly how periods split.
            if (grouping == DataGrouping.PERIOD) {
                periodInfo.describe()?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (grouping != DataGrouping.RAW) {
                Text(
                    text = "global calendar — same day/week boundaries as every other metric",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isNumeric && grouping != DataGrouping.RAW) {
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DataAgg.entries.forEach { a ->
                        FilterChip(
                            selected = agg == a,
                            onClick = { agg = a },
                            label = { EuLabel(a.label) },
                            modifier = Modifier.handCursor(),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        val buckets = remember(panelEntries, grouping, dayOffsetMs, weekStartDay, periodInfo, pageNow) {
            buildBuckets(panelEntries, grouping, dayOffsetMs, weekStartDay, periodInfo, pageNow)
        }
        // The per-type views live in :ui-core (MetricDataViews.kt) so the
        // phone and the desktop show the SAME reading of the same history.
        MetricDataView(
            view = view,
            entries = panelEntries,
            buckets = buckets,
            agg = agg,
            goal = judged,
            unit = unit,
            duration = duration,
            onFigure = { figure = it },
            period = periodInfo,
            note = com.eumeter.ui.data.goalNotJudgedNote(goal, judged, periodInfo),
        )

        Spacer(Modifier.height(14.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        // ── Standing notes: Final states vs All edits ─────────────────────
        var noteFinalOnly by remember(metricUid) { mutableStateOf(isNote) }
        if (isNote) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = noteFinalOnly, onClick = { noteFinalOnly = true },
                    label = { EuLabel("Final states") }, modifier = Modifier.handCursor(),
                )
                FilterChip(
                    selected = !noteFinalOnly, onClick = { noteFinalOnly = false },
                    label = { EuLabel("All edits") }, modifier = Modifier.handCursor(),
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        Text(
            text = when {
                isNote && noteFinalOnly -> "Entries — one final state per period, newest first"
                isNote -> "Versions — every save, newest first"
                else -> "Entries — newest first"
            },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))

        // Final states: walk oldest→newest; each reset closes a period at the
        // LAST prior save; the newest non-reset tail is the current entry.
        val noteFinals: List<Pair<JSONObject, String>> = if (isNote && noteFinalOnly) {
            // one rule for the phone and the desktop (ui-core finalStates): periods by the entry's own clock
            val ordered = (entries + resetRows).filter { !it.optBoolean("isSummary") }.sortedBy { it.optLong("timestamp") }
            com.eumeter.ui.time.finalStates(
                ordered, { it.optLong("timestamp") },
                { if (it.has("tzOffsetMin") && !it.isNull("tzOffsetMin")) it.optInt("tzOffsetMin") else null },
                { it.optBoolean("isReset") }, { !it.strOrNull("valueText").isNullOrBlank() },
                periodInfo.anchor, periodInfo.rollingWindowMs,
            )
        } else emptyList()

        val shown = if (isNote && noteFinalOnly) noteFinals.map { it.first }.take(300) else entries.take(300)
        val noteLabels = noteFinals.associate { it.first.optString("uid") to it.second }
        shown.forEachIndexed { entryIdx, e ->
            if (entryIdx > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            }
            if (isNote && noteFinalOnly) {
                Text(
                    text = noteLabels[e.optString("uid")].orEmpty() +
                        (e.strOrNull("note")?.takeIf { it.isNotBlank() }?.let { "  ·  $it" } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            EntryRow(
                type = type, duration = duration, e = e,
                annotation = annotations[e.optLong("id")]?.optString("text"),
                onEdit = { editing = e },
                onDelete = { confirmDelete = e },
            )
        }
        if (entries.size > 300) {
            Text(
                text = "Showing the latest 300 of ${entries.size} — the timeline and your backup hold everything.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(48.dp))
    }
}

/** The phone's Metric.InputType.displayName, for the header line. */
private fun typeDisplayName(type: PanelInputType): String = when (type) {
    PanelInputType.BOOLEAN -> "Yes / No"
    PanelInputType.NUMERIC -> "Number"
    PanelInputType.INTEGER -> "Number"
    PanelInputType.STRING -> "Text Entry"
    PanelInputType.MULTIPLE_CHOICE -> "Multiple Choice"
    PanelInputType.SURVEY -> "Survey"
    PanelInputType.SPACER -> "Spacer"
    PanelInputType.WIDGET -> "Widget"
    PanelInputType.NOTE -> "Standing Note"
    PanelInputType.TODO -> "To-do list"
    PanelInputType.ROOM -> "Room"
    PanelInputType.DURATION -> "Duration"
    PanelInputType.ALARM -> "Alarm"
    PanelInputType.TIMER -> "Timer"
    PanelInputType.REMINDER -> "Reminder"
}

internal fun JSONObject.toPanelEntry(metricId: Long) = PanelEntry(
    id = optLong("id"),
    metricId = metricId,
    timestamp = optLong("timestamp"),
    valueNumeric = opt("valueNumeric")?.takeIf { !isNull("valueNumeric") }?.let { (it as? Number)?.toDouble() },
    valueInt = opt("valueInt")?.takeIf { !isNull("valueInt") }?.let { (it as? Number)?.toLong() },
    valueBool = opt("valueBool")?.takeIf { !isNull("valueBool") } as? Boolean,
    valueText = strOrNull("valueText"),
    note = strOrNull("note"),
    isSummary = optBoolean("isSummary"),
    isReset = optBoolean("isReset"),
    isBackfill = optBoolean("isBackfill"),
    tags = strOrNull("tags"),
    tzOffsetMin = opt("tzOffsetMin")?.takeIf { !isNull("tzOffsetMin") }?.let { (it as? Number)?.toInt() },
    // For the entries behind a figure: which stored row an entry is, and its lock.
    uid = strOrNull("uid"),
    editLockedAt = optLong("editLockedAt", 0L).takeIf { it > 0L },
)

// ── Entry rows — the phone's EntryRow ─────────────────────────────────────────

@Composable
private fun EntryRow(
    type: PanelInputType,
    duration: Boolean,
    e: JSONObject,
    annotation: String?,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val isNote = type.isNoteLike
    val isAlarmRow = type == PanelInputType.ALARM
    var expanded by remember(e.optString("uid")) { mutableStateOf(false) }
    val valueNumeric = e.opt("valueNumeric")?.takeIf { !e.isNull("valueNumeric") }?.let { (it as? Number)?.toDouble() }
    val valueInt = e.opt("valueInt")?.takeIf { !e.isNull("valueInt") }?.let { (it as? Number)?.toLong() }
    val valueBool = e.opt("valueBool")?.takeIf { !e.isNull("valueBool") } as? Boolean
    val valueText = e.strOrNull("valueText")
    val value = if (type == PanelInputType.REMINDER) com.eumeter.ui.reminder.reminderRowText(valueText, valueInt, e.strOrNull("note")) else when {
        isAlarmRow -> when {
            valueText == "missed" -> "missed"
            valueInt != null -> "off after " + com.eumeter.ui.data.formatExactSecs(valueInt)
            else -> valueText.orEmpty()
        }
        valueNumeric != null -> com.eumeter.ui.data.formatEntryValue(valueNumeric, duration)
        valueInt != null -> if (duration) com.eumeter.ui.data.formatExactSecs(valueInt) else valueInt.toString()
        valueBool != null -> if (valueBool) "yes" else "no"
        else -> valueText.orEmpty()
    }
    val locked = e.optLong("editLockedAt", 0L) > 0L
    val editable = !isAlarmRow
    Column(
        Modifier
            .fillMaxWidth()
            .let { if (isNote) it.clickable { expanded = !expanded } else it }
            .padding(vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            // Rendered at the RECORDED offset — the wall-clock the user lived.
            // Click the timestamp to edit the entry (lock-aware). Entries from
            // a different zone say so: "Jul 12, 14:30 (+09:00)".
            val tzOffsetMin = e.opt("tzOffsetMin")?.takeIf { !e.isNull("tzOffsetMin") }?.let { (it as? Number)?.toInt() }
            val ts = e.optLong("timestamp")
            Text(
                modifier = Modifier
                    .let { if (editable) it.clickable { onEdit() }.handCursor() else it }
                    .padding(end = 12.dp, top = 2.dp),
                text = entryWhenText(ts, tzOffsetMin, e.strOrNull("tzId")),
                style = MaterialTheme.typography.labelSmall,
                color = if (editable) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                        else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = value.ifBlank { "—" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (isNote && !expanded) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
                com.eumeter.ui.data.saidNote(type, e.strOrNull("note"))?.let {
                    Text("“$it”", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                annotation?.takeIf { it.isNotBlank() }?.let {
                    Text("✎ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
                e.strOrNull("tags")?.takeIf { it.isNotBlank() }?.let { t ->
                    Text(
                        text = t.split(" ").filter { it.isNotBlank() }.joinToString(" ") { "#$it" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                    )
                }
                if (e.optBoolean("isBackfill")) {
                    Text("added later", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
            }
            // The edit affordance is a BUTTON, not an easter egg: every entry
            // row carries it, lock icon when the entry is edit-locked.
            if (editable) {
                IconButton(onClick = onEdit, modifier = Modifier.size(34.dp).handCursor()) {
                    Icon(
                        imageVector = if (locked) Icons.Outlined.Lock else Icons.Outlined.Edit,
                        contentDescription = "Edit entry",
                        tint = if (locked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp).handCursor()) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = "Delete entry",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

/** An entry's moment as this page writes it: at the recorded offset, and saying so when that is not this machine's. */
private fun entryWhenText(ts: Long, tzOffsetMin: Int?, tzId: String?): String {
    val base = showAt(ts, tzOffsetMin, "yyyy/MM/dd HH:mm")
    val here = java.time.ZonedDateTime.now().offset.totalSeconds / 60
    return if (tzOffsetMin != null && tzOffsetMin != here) "$base (${zoneShortLabel(tzId, tzOffsetMin)})" else base
}

/** "JST" when the zone is known, else the offset "+09:00" — never a guess. */
private fun zoneShortLabel(tzId: String?, tzOffsetMin: Int): String {
    tzId?.let { id ->
        runCatching {
            java.time.ZoneId.of(id).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
        }.getOrNull()?.takeIf { it.isNotBlank() && !it.startsWith("GMT") }?.let { return it }
    }
    val sign = if (tzOffsetMin < 0) "-" else "+"
    val a = kotlin.math.abs(tzOffsetMin)
    return "%s%02d:%02d".format(sign, a / 60, a % 60)
}

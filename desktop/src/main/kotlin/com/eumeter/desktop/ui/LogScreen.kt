package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.Ops
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.showAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.AudioPlayer
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.look.EuShapes
import com.eumeter.ui.log.BrowseCategory
import com.eumeter.ui.log.GridPeriodUnit
import com.eumeter.ui.log.LogAudio
import com.eumeter.ui.log.LogEntry
import com.eumeter.ui.log.LogEntryKind
import com.eumeter.ui.log.LogFilter
import com.eumeter.ui.log.LogViewMode
import com.eumeter.ui.log.MetricScope
import com.eumeter.ui.log.buildLogState
import com.eumeter.ui.util.label
import org.json.JSONObject
import com.eumeter.look.desk.dragOut

/**
 * The log — Browse, Timeline and Grid, the same three the phone has.
 *
 * Everything that decides WHAT you see comes from :ui-core's log engine.
 * This file is the desktop rendering of that state plus the desktop-shaped
 * controls; it holds no filtering or counting rules of its own, because the
 * previous desktop log holding its own rules is why it had drifted to a
 * flat list with none of the phone's structure.
 */
@Composable
fun LogScreen(
    store: DesktopStore,
    /** Arrive narrowed to one metric — the data view's "Timeline" button. */
    initialMetricUid: String? = null,
    /** Arrive on the entries that carry one tag — a tag tapped in Tags. */
    initialTag: String? = null,
    /** In a room: its past sessions; "" the list, else the one with this uid. */
    initialSessions: String? = null,
    onConsumedInitial: () -> Unit = {},
    /** The open record of a room (its own folder), where its sessions' answers and entries are. */
    onResolveRoomStore: (roomUid: String, roomName: String) -> DesktopStore? = { _, _ -> null },
) {
    val revision by store.revision.collectAsState()
    val adapter = remember(store) { LogAdapter(store) }

    // KEPT ACROSS A TAB SWITCH (saveable, under the tab's own key in App): the view, its filter and its grid's unit
    // were plain remembers, so coming back to this tab landed on Browse at the top, whatever was being read
    // (Jim, 2026-11-27: "jumping between tabs … jumps between scroll levels")
    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(LogViewMode.BROWSE) }
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(LogFilter()) }
    androidx.compose.runtime.LaunchedEffect(initialMetricUid) {
        val uid = initialMetricUid ?: return@LaunchedEffect
        adapter.metricIdOf(uid)?.let { id ->
            val archived = store.rows(T.METRICS).firstOrNull { it.optString("uid") == uid }?.optBoolean("isArchived") == true
            filter = LogFilter(
                metricIdNarrow = setOf(id),
                metricScope = if (archived) MetricScope.Archived else MetricScope.Active,
            )
            // the phone's rule (LogViewModel): asked for one metric, the log shows its timeline, whatever view it was left on
            mode = LogViewMode.TIMELINE
        }
        onConsumedInitial()
    }
    androidx.compose.runtime.LaunchedEffect(initialTag) {
        val tag = initialTag ?: return@LaunchedEffect
        filter = LogFilter(tags = setOf(tag), metricScope = MetricScope.All)
        mode = LogViewMode.TIMELINE
        onConsumedInitial()
    }
    var gridUnit by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(GridPeriodUnit.DAY) }
    var editing by remember { mutableStateOf<LogEntry?>(null) }
    var showBackfill by remember { mutableStateOf(false) }
    // The rows behind a "During it" figure (with the visit's clock), an open period report, and its tapped figure.
    var useBehind by remember { mutableStateOf<Pair<com.eumeter.ui.data.DataBehind, Int?>?>(null) }
    var openReport by remember { mutableStateOf<com.eumeter.ui.log.LogNote?>(null) }
    var reportFigure by remember { mutableStateOf<Int?>(null) }
    var sessionsOf by remember { mutableStateOf<SessionsPlace?>(null) }
    // asked for the room's sessions ("" = the list, else one's uid): what a double click on its door opens, as on the phone
    androidx.compose.runtime.LaunchedEffect(initialSessions, store) {
        val ask = initialSessions ?: return@LaunchedEffect
        val room = store.row(T.ROOMS, store.roomUid)
        if (store.roomMode && room != null) sessionsOf = SessionsPlace(store, room.optString("name"), room.optLong("id"), ask.ifBlank { null })
        onConsumedInitial()
    }
    // "More" of the During it line, kept here so coming back from the rows finds it as it was left
    val duringMore = remember { mutableStateOf(false) }
    // One player for the whole screen: playing a second recording stops the
    // first, which is what pressing play in a list means.
    val player = remember { AudioPlayer() }
    var playingUid by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var positionMs by remember { mutableStateOf(0L) }
    DisposableEffect(Unit) { onDispose { player.stop() } }
    // Poll the line while something is playing — the position comes from
    // frames actually rendered, so this follows the sound rather than a
    // clock that keeps running when the audio does not.
    LaunchedEffect(playingUid) {
        while (playingUid != null) {
            progress = player.progress()
            positionMs = player.positionMs()
            kotlinx.coroutines.delay(100)
        }
        progress = 0f
        positionMs = 0L
    }

    val source = remember(revision) { adapter.source() }
    val roomOwned = remember(revision) { adapter.roomOwnedMetricIds() }
    // The record's own day change and week start, as the phone's log and the data pages read them: without them an
    // entry at 01:30 sat under Saturday here and under Friday on the phone (audit, 2026-12-07).
    val dayOffsetMs = remember(revision) { com.eumeter.desktop.store.RecordSettings.dayOffsetMs(store) }
    val weekStartDay = remember(revision) { com.eumeter.desktop.store.RecordSettings.weekStartCalendar(store) }
    val state = remember(source, filter, mode, gridUnit, dayOffsetMs, weekStartDay) {
        buildLogState(
            source = source,
            filter = filter,
            viewMode = mode,
            gridUnit = gridUnit,
            roomOwnedMetricIds = roomOwned,
            dayOffsetMs = dayOffsetMs,
            weekStartDay = weekStartDay,
        )
    }

    if (showBackfill) {
        BackfillDialog(
            store = store,
            onDismiss = { showBackfill = false },
            onSave = { metricRow, ts, num, int, bool, text, note ->
                Ops.logEntry(
                    store, metricRow,
                    valueNumeric = num, valueInt = int, valueBool = bool,
                    valueText = text, note = note,
                    timestamp = ts, isBackfill = true,
                )
                // The phone's invalidation rule, verbatim: summary rows are
                // stamped at their period's END, so any summary at or after
                // the backfilled moment is stale and is removed for
                // regeneration with the new entry included.
                store.rows(com.eumeter.desktop.model.T.ENTRIES)
                    .filter {
                        it.isLive &&
                            it.optString("metricUid") == metricRow.optString("uid") &&
                            it.optBoolean("isSummary") && it.timestampMs >= ts
                    }
                    .forEach {
                        store.tombstone(
                            com.eumeter.desktop.model.T.ENTRIES, it.optString("uid"),
                        )
                    }
                showBackfill = false
            },
        )
    }

    fun sessionWhere(is_: (com.eumeter.ui.log.LogSession) -> Boolean) = state.days.flatMap { it.entries }.filterIsInstance<LogEntry.SessionLogEntry>()
        .firstOrNull { is_(it.session) }?.session
    fun duringOf(sess: com.eumeter.ui.log.LogSession?): com.eumeter.ui.data.SessionUse.Summary? = if (sess == null || !com.eumeter.common.HouseRules.of(adapter.roomConfigOf(sess.roomId)).sessionWindow) null
        else {
            val to = sess.endedAt ?: System.currentTimeMillis()
            // the phone's files live in the main record, also when this log reads a room's
            val folder = if (store.roomUid.isBlank()) store.folder
                else com.eumeter.desk.EumeterDesktop.folder()?.let { java.io.File(it) } ?: store.folder
            val since = com.eumeter.desktop.store.PhoneUseFiles.dateOf(sess.startedAt, -1)
            val until = com.eumeter.desktop.store.PhoneUseFiles.dateOf(to, 1)
            val phone = com.eumeter.desktop.store.PhoneUseFiles.allEvents(folder, since, until)
                .map { com.eumeter.ui.data.SessionUse.Event(it.kind, it.pkg, it.start, it.end) }
            val msgs = com.eumeter.desktop.store.FamilyUseFiles.rows(folder, com.eumeter.common.UseRows.MESSAGES, since)
                .map { com.eumeter.ui.data.SessionUse.Event(it.kind, it.subject, it.start, it.end) }
            // only while the session ran: a pause in progress is left out, finished ones are said (SessionUse, 2026-12-08)
            com.eumeter.ui.data.SessionUse.summarise(phone, sess.startedAt, to, msgs.ifEmpty { null },
                paused = com.eumeter.ui.data.SessionUse.pausedSpans(sess.pauses, sess.pauseStartedAt, to),
                pausedUnplaced = com.eumeter.ui.data.SessionUse.pausedUnplaced(sess.pausedAccumMs, sess.pauses))
        }

    // A ROOM'S PAST SESSIONS (2027-01-01), in the log's place: their list with its find, and each one's page
    // (ui-core SessionPage, the phone's too), read from the room's own record.
    fun roomStore(roomId: Long, name: String): DesktopStore? = if (store.roomUid.isNotBlank()) store else adapter.roomUidOf(roomId)?.let { onResolveRoomStore(it, name) }

    // THE ROWS BEHIND A FIGURE (2026-12-07), in the log's place: a visit's
    // "During it" figures (ui-core SessionUse.behind) and a period report's
    // totals (ui-core ReportBehind.kt), both shown by the family's one page
    // (DataBehindPage). A period report opens as a page of its own first:
    // its log row shows only its first lines. Escape or the arrow goes back
    // one step; the log underneath keeps its view and filter.
    useBehind?.let { (behind, tz) ->
        com.eumeter.ui.data.DataBehindPage(
            behind = behind,
            duration = false,
            alarm = false,
            onBack = { useBehind = null },
            whenText = { e -> showAt(e.timestamp, tz, "yyyy/MM/dd HH:mm:ss") },
            modifier = Modifier.padding(16.dp),
        )
        return
    }
    openReport?.let { note ->
        val parsed = remember(note.text) { com.eumeter.ui.data.parsePeriodReport(note.text) }
        val span = remember(note.uid) { com.eumeter.ui.data.reportSpan(note.periodAnchor, note.timestamp) }
        val metricRows = remember(revision) { store.rows(T.METRICS).filter { it.isLive } }
        val reportMetrics = remember(metricRows) {
            metricRows.map { m ->
                val anchor = runCatching { org.json.JSONObject(m.strOrNull("config") ?: "{}").optString("periodResetAnchor", "") }.getOrDefault("")
                val holds = runCatching {
                    com.eumeter.ui.model.effectiveEntrySemantics(org.json.JSONObject(m.strOrNull("config") ?: "{}"),
                        com.eumeter.ui.model.PanelInputType.valueOf(m.optString("inputType"))) == "state"
                }.getOrDefault(false)
                com.eumeter.ui.data.ReportMetric(m.optLong("id"), m.optString("name"), m.strOrNull("unit"), m.optString("inputType"), anchor.ifBlank { null }, holds)
            }
        }
        val title = "Period report · " + showAt(note.timestamp, note.tzOffsetMin, com.eumeter.common.EuDate.WITH_DAY)
        val section = reportFigure
        val metric = section?.let { com.eumeter.ui.data.reportMetricFor(parsed, it, reportMetrics, note.periodAnchor) }
        if (section != null && metric != null && span != null) {
            val behind = remember(note.uid, section, revision) {
                val row = metricRows.first { it.optLong("id") == metric.id }
                // the metric's rows from where its data page reads them
                val rows = com.eumeter.desktop.store.PhoneUseFiles.entryRows(store.folder, row)
                    ?: com.eumeter.desktop.store.FamilyUseFiles.entryRows(store.folder, row)
                    ?: com.eumeter.desktop.store.BrowserUseFiles.entryRows(store.folder, row)
                    ?: store.entriesOf(row.optString("uid"))
                com.eumeter.ui.data.reportBehind(parsed.sections[section], metric, rows.map { it.toPanelEntry(metric.id) }, span,
                    "from ${showAt(span.first, note.tzOffsetMin)} to ${showAt(span.last, note.tzOffsetMin)}")
            }
            com.eumeter.ui.data.DataBehindPage(
                behind = behind,
                duration = false,
                alarm = false,
                onBack = { reportFigure = null },
                whenText = { e -> showAt(e.timestamp, e.tzOffsetMin ?: note.tzOffsetMin, "yyyy/MM/dd HH:mm") },
                modifier = Modifier.padding(16.dp),
            )
        } else com.eumeter.ui.data.PeriodReportPage(
            title = title,
            text = note.text,
            onBack = { openReport = null; reportFigure = null },
            modifier = Modifier.padding(16.dp),
            canOpen = { i -> span != null && com.eumeter.ui.data.reportMetricFor(parsed, i, reportMetrics, note.periodAnchor) != null },
            onFigure = { i -> reportFigure = i },
        )
        return
    }
    sessionsOf?.let { of ->
        SessionsPane(
            of, onClose = { sessionsOf = null },
            onTimeline = { filter = LogFilter(roomIdNarrow = of.roomId); mode = LogViewMode.TIMELINE; sessionsOf = null },
            during = { uid ->
                val during by androidx.compose.runtime.produceState<com.eumeter.ui.data.SessionUse.Summary?>(null, uid, source) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { duringOf(source.sessions.firstOrNull { it.uid == uid }) }
                }
                during?.takeIf { !it.isEmpty }?.let { d ->
                    // the phone's app names aren't on this computer: the package's last word stands in
                    val label = { pkg: String -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() } }
                    com.eumeter.ui.data.SessionDuringLine(d, label, duringMore) { f ->
                        val tz = source.sessions.firstOrNull { it.uid == uid }?.tzOffsetMin
                        d.window?.let { w -> useBehind = com.eumeter.ui.data.SessionUse.behind(f, w, label) { ts -> showAt(ts, tz, "yyyy/MM/dd HH:mm:ss") } to tz }
                    }
                }
            },
        )
        return
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        // ── View toggle ─────────────────────────────────────────────────
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The log's views as glyphs (ui-core LogViewPick), the words in tooltips.
            com.eumeter.ui.log.LogViewPick(
                mode, { mode = it },
                Modifier.align(Alignment.CenterVertically),
                tooltip = { label, content -> com.eumeter.ui.note.LabelTooltip(label) { content() } },
            )
            Spacer(Modifier.weight(1f))
            // Backfill — the phone's own header affordance, same words.
            TextButton(
                onClick = { showBackfill = true },
                modifier = Modifier.handCursor(),
            ) { EuLabel("+ Past entry") }
            if (state.annotationCount > 0) {
                Text(
                    "${state.annotationCount} annotations",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        when (mode) {
            LogViewMode.BROWSE -> BrowseView(
                state = state,
                onOpenKind = { kind ->
                    filter = filter.copy(kinds = setOf(kind), metricIdNarrow = emptySet())
                    mode = LogViewMode.TIMELINE
                },
                onOpenMetric = { metricId ->
                    filter = filter.copy(
                        kinds = setOf(LogEntryKind.METRIC),
                        metricIdNarrow = setOf(metricId),
                    )
                    mode = LogViewMode.TIMELINE
                },
                // Opening a room shows THAT room's record — its visits and
                // everything recorded during them. Rooms are hidden from the
                // general timeline, so this narrowing is the door in.
                onOpenRoom = open@{ roomId ->
                    // a room with sessions opens on them; its timeline is a press further
                    val room = state.browseRooms.firstOrNull { it.id == roomId }
                    if (room != null && room.sessionCount > 0) roomStore(roomId, room.name)?.let { sessionsOf = SessionsPlace(it, room.name, roomId, null); return@open }
                    filter = LogFilter(roomIdNarrow = roomId)
                    mode = LogViewMode.TIMELINE
                },
            )

            LogViewMode.TIMELINE -> TimelineView(
                state = state,
                filter = filter,
                onFilter = { filter = it },
                onEdit = { editing = it },
                playingUid = playingUid,
                progress = progress,
                positionMs = positionMs,
                onTogglePlay = { audio ->
                    if (playingUid == audio.uid) {
                        player.stop()
                        playingUid = null
                    } else {
                        val file = java.io.File(store.folder, audio.filePath)
                        if (player.play(file) { playingUid = null }) playingUid = audio.uid
                        else playingUid = null
                    }
                },
                canPlay = { audio ->
                    player.canPlay(java.io.File(store.folder, audio.filePath))
                },
                audioFile = { audio -> java.io.File(store.folder, audio.filePath).takeIf { it.isFile } },
                roomNameOf = { id -> state.browseRooms.firstOrNull { it.id == id }?.name },
                sessionLabelOf = { id ->
                    state.days.flatMap { it.entries }
                        .filterIsInstance<LogEntry.SessionLogEntry>()
                        .firstOrNull { it.session.id == id }
                        ?.let { "${it.session.roomName} · ${showAt(it.session.startedAt, it.session.tzOffsetMin)}" }
                },
                onNarrowSession = { sessionId ->
                    filter = filter.copy(sessionIdNarrow = sessionId)
                },
                duringMore = duringMore,
                onUseBehind = { behind, tz -> useBehind = behind to tz },
                onOpenReport = { note -> reportFigure = null; openReport = note },
                // WHAT THE PHONE DID DURING IT (stage 6, desktop): for a room that asked
                // ("Show what the phone did"), read from the record's sealed daily files.
                duringOf = { id -> duringOf(sessionWhere { it.id == id }) },
                onOpenSession = { sess -> roomStore(sess.roomId, sess.roomName)?.let { sessionsOf = SessionsPlace(it, sess.roomName, sess.roomId, sess.uid) } != null },
            )

            LogViewMode.GRID -> GridView(
                state = state,
                gridUnit = gridUnit,
                onUnit = { gridUnit = it },
            )
        }
    }

    editing?.let { entry -> EditEntryDialog(store, entry) { editing = null } }
}

// ── Browse ──────────────────────────────────────────────────────────────────

/** "What data do I have, and where is it?" — the index, not the stream. */
@Composable
private fun BrowseView(
    state: com.eumeter.ui.log.LogState,
    onOpenKind: (LogEntryKind) -> Unit,
    onOpenMetric: (Long) -> Unit,
    onOpenRoom: (Long) -> Unit,
) {
    ScrollableList(Modifier.fillMaxSize(), state = rememberKeptListState("log:browse")) {
        if (state.browseRooms.isNotEmpty()) {
            item {
                Text("Rooms", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
            }
            items(state.browseRooms, key = { "room-${it.id}" }) { room ->
                Surface(
                    color = SurfaceOverlay,
                    shape = EuShapes.Card,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        .clickable { onOpenRoom(room.id) }.handCursor(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(room.name, style = MaterialTheme.typography.bodyMedium,
                            color = AmberGlow)
                        Text(
                            // No sessions = just a room (the phone's wording).
                            (if (room.sessionCount == 0) "room"
                            else "room · ${room.sessionCount} session${if (room.sessionCount == 1) "" else "s"}") +
                                (room.latestTs?.let { " · latest ${showAt(it, null)}" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }

        items(state.browse, key = { it.title }) { cat -> BrowseCard(cat, onOpenKind, onOpenMetric) }
    }
}

@Composable
private fun BrowseCard(
    cat: BrowseCategory,
    onOpenKind: (LogEntryKind) -> Unit,
    onOpenMetric: (Long) -> Unit,
) {
    // an opened card stays open across a tab switch (inside the lazy list: saved by the list, per card)
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = EuShapes.Card,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(cat.title, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        cat.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "${cat.count}",
                    style = MaterialTheme.typography.titleMedium,
                    color = GoldBright,
                )
            }
            cat.latestTs?.let {
                Text(
                    "latest ${showAt(it, null)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row {
                cat.kind?.let { kind ->
                    TextButton(onClick = { onOpenKind(kind) }) { EuLabel("Open") }
                }
                if (cat.metrics.isNotEmpty()) {
                    TextButton(onClick = { expanded = !expanded }) {
                        EuLabel(if (expanded) "Hide metrics" else "By metric (${cat.metrics.size})")
                    }
                }
            }
            if (expanded) {
                cat.metrics.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().handCursor()
                            .clickable { onOpenMetric(m.id) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(m.label, Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(m.typeName, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        Text("${m.count}", style = MaterialTheme.typography.labelSmall,
                            color = GoldBright)
                    }
                }
            }
        }
    }
}

// ── Timeline ────────────────────────────────────────────────────────────────

@Composable
private fun TimelineView(
    state: com.eumeter.ui.log.LogState,
    filter: LogFilter,
    onFilter: (LogFilter) -> Unit,
    onEdit: (LogEntry) -> Unit,
    playingUid: String? = null,
    progress: Float = 0f,
    positionMs: Long = 0L,
    onTogglePlay: (LogAudio) -> Unit = {},
    canPlay: (LogAudio) -> Boolean = { false },
    /** A recording's file in the record folder, to be dragged out; null when it never arrived. */
    audioFile: (LogAudio) -> java.io.File? = { null },
    /** Names for the scope banner: which room / visit is being read. */
    roomNameOf: (Long) -> String? = { null },
    sessionLabelOf: (Long) -> String? = { null },
    onNarrowSession: (Long?) -> Unit = {},
    /** What the phone did during a visit, when its room asked for it (blocking file reads: called off the UI thread). */
    duringOf: (Long) -> com.eumeter.ui.data.SessionUse.Summary? = { null },
    /** The rows behind a tapped "During it" figure, with the visit's recorded offset for writing their moments. */
    duringMore: androidx.compose.runtime.MutableState<Boolean> = remember { mutableStateOf(false) },
    onUseBehind: (com.eumeter.ui.data.DataBehind, Int?) -> Unit = { _, _ -> },
    /** Opens a session's page; false when its room's record is not on this computer. */
    onOpenSession: (com.eumeter.ui.log.LogSession) -> Boolean = { false },
    onOpenReport: (com.eumeter.ui.log.LogNote) -> Unit = {},
) {
    Column(Modifier.fillMaxSize()) {
        // A narrowed view must SAY it is narrowed. Room content is hidden from
        // the general log, so a room's record shown without a banner reads as
        // "this is everything" when it is deliberately a slice.
        val scope = when {
            filter.sessionIdNarrow != null ->
                sessionLabelOf(filter.sessionIdNarrow!!) ?: "one visit"
            filter.roomIdNarrow != null ->
                roomNameOf(filter.roomIdNarrow!!) ?: "one room"
            else -> null
        }
        if (scope != null) {
            Surface(
                color = SurfaceOverlay,
                shape = EuShapes.Card,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(scope, style = MaterialTheme.typography.bodyMedium, color = AmberGlow)
                    Spacer(Modifier.weight(1f))
                    // Stepping OUT of a visit lands in its room, not all the
                    // way out — the record is nested, so leaving should be too.
                    if (filter.sessionIdNarrow != null) {
                        TextButton(onClick = { onNarrowSession(null) }) { EuLabel("All visits") }
                    }
                    TextButton(onClick = { onFilter(LogFilter()) }) { EuLabel("Leave") }
                }
            }
        }
        filter.sessionIdNarrow?.let { sid ->
            val during by androidx.compose.runtime.produceState<com.eumeter.ui.data.SessionUse.Summary?>(null, sid, state) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { duringOf(sid) }.getOrNull() }
            }
            during?.takeIf { !it.isEmpty }?.let { d ->
                // the phone's app names aren't on this computer: the package's last word stands in
                val label = { pkg: String -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() } }
                com.eumeter.ui.data.SessionDuringLine(d, label, duringMore) { f ->
                    val tz = state.days.flatMap { it.entries }.filterIsInstance<LogEntry.SessionLogEntry>()
                        .firstOrNull { it.session.id == sid }?.session?.tzOffsetMin
                    d.window?.let { w -> onUseBehind(com.eumeter.ui.data.SessionUse.behind(f, w, label) { ts -> showAt(ts, tz, "yyyy/MM/dd HH:mm:ss") }, tz) }
                }
            }
        }
        // ── Search, and everything else folded away ─────────────────────
        // Five stacked rows of chips sat permanently above the timeline,
        // eating the top of the screen — worst with the sidebar out, which
        // is how this window is usually run. Search stays (it is what people
        // reach for); the rest opens on request and closes again.
        var filtersOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        val activeFilters = remember(filter) {
            listOfNotNull(
                filter.kinds.takeIf { it.size != LogEntryKind.entries.size }
                    ?.let { "${it.size} stream" + if (it.size == 1) "" else "s" },
                filter.tags.takeIf { it.isNotEmpty() }?.let { "tag " + it.joinToString(", ") },
                if (filter.showSystemEntries) "system entries" else null,
                filter.metricScope.takeIf { it != MetricScope.Active }?.let { "$it metrics" },
                filter.metricIdNarrow.takeIf { it.isNotEmpty() }?.let { "1 metric" },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.eumeter.look.EuOutlinedTextField(
                value = filter.query,
                onValueChange = { onFilter(filter.copy(query = it)) },
                label = { Text("search") },
                singleLine = true,
                modifier = Modifier.weight(1f).findField(),
            )
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = { filtersOpen = !filtersOpen },
                modifier = Modifier.handCursor(),
            ) {
                EuLabel(if (filtersOpen) "Hide filters" else "Filters")
            }
        }
        // What is narrowing the view, when the controls are put away — a
        // hidden filter that silently hides entries is worse than the space
        // it saved.
        if (!filtersOpen && activeFilters.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "filtered by " + activeFilters.joinToString(", "),
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberGlow,
                )
                TextButton(
                    onClick = { onFilter(LogFilter(roomIdNarrow = filter.roomIdNarrow)) },
                    modifier = Modifier.handCursor(),
                ) {
                    Text("Clear", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (filtersOpen) {
        Spacer(Modifier.height(8.dp))

        // Kinds — the streams, multi-select as on the phone.
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                FilterChip(
                    selected = filter.kinds.size == LogEntryKind.entries.size,
                    onClick = { onFilter(filter.copy(kinds = LogEntryKind.entries.toSet(), metricIdNarrow = emptySet())) },
                    label = { EuLabel("All") },
                )
            }
            items(LogEntryKind.entries.toList(), key = { it.name }) { kind ->
                FilterChip(
                    selected = filter.kinds == setOf(kind),
                    onClick = { onFilter(filter.copy(kinds = setOf(kind))) },
                    label = { EuLabel(kind.name.lowercase().replace('_', ' ')) },
                )
            }
        }

        if (state.allTags.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(state.allTags, key = { it }) { tag ->
                    FilterChip(
                        selected = tag in filter.tags,
                        onClick = {
                            onFilter(
                                filter.copy(
                                    tags = if (tag in filter.tags) filter.tags - tag
                                    else filter.tags + tag,
                                ),
                            )
                        },
                        label = { EuLabel(tag) },
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = filter.showSystemEntries,
                onClick = { onFilter(filter.copy(showSystemEntries = !filter.showSystemEntries)) },
                label = { EuLabel("System entries") },
            )
            Spacer(Modifier.width(6.dp))
            listOf(
                "Active" to MetricScope.Active,
                "Archived" to MetricScope.Archived,
                "All" to MetricScope.All,
            ).forEach { (label, scope) ->
                FilterChip(
                    selected = filter.metricScope == scope,
                    onClick = { onFilter(filter.copy(metricScope = scope)) },
                    label = { EuLabel(label) },
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
            if (filter.metricIdNarrow.isNotEmpty()) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { onFilter(filter.copy(metricIdNarrow = emptySet())) }) {
                    EuLabel("Clear metric")
                }
            }
        }
        }
        Spacer(Modifier.height(8.dp))

        if (state.days.isEmpty()) {
            EmptyHint("Nothing matches: widen the filters, or capture something.")
            return@Column
        }
        ScrollableList(Modifier.fillMaxSize(), state = rememberKeptListState("log:timeline")) {
            state.days.forEach { day ->
                item(key = "day-${day.dateLabel}") {
                    Text(
                        day.dateLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                    )
                }
                items(day.entries, key = { entryKey(it) }) { entry ->
                    TimelineRow(
                        entry, onEdit, playingUid, progress, positionMs, onTogglePlay, canPlay, audioFile,
                        // Only offer the door when not already inside that visit.
                        onOpenSession = if (filter.sessionIdNarrow == null) {
                            { sess -> if (!onOpenSession(sess)) onNarrowSession(sess.id) }
                        } else null,
                        onOpenReport = onOpenReport,
                    )
                }
            }
        }
    }
}

private fun entryKey(entry: LogEntry): String = when (entry) {
    is LogEntry.PulseLogEntry -> "pulse-${entry.pulse.uid}"
    is LogEntry.NoteLogEntry -> "note-${entry.note.uid}"
    is LogEntry.HueLogEntry -> "hue-${entry.hue.uid}"
    is LogEntry.AudioLogEntry -> "audio-${entry.audio.uid}"
    is LogEntry.SessionLogEntry -> "session-${entry.session.uid}"
    is LogEntry.SurveyLogEntry -> "survey-${entry.response.uid}"
    is LogEntry.MetricLogEntry -> "entry-${entry.entry.uid ?: entry.entry.timestamp}"
    is LogEntry.LifecycleLogEntry -> "life-${entry.metricId}-${entry.timestamp}-${entry.event}"
}

@Composable
private fun TimelineRow(
    entry: LogEntry,
    onEdit: (LogEntry) -> Unit,
    playingUid: String? = null,
    progress: Float = 0f,
    positionMs: Long = 0L,
    onTogglePlay: (LogAudio) -> Unit = {},
    canPlay: (LogAudio) -> Boolean = { false },
    audioFile: (LogAudio) -> java.io.File? = { null },
    onOpenSession: ((com.eumeter.ui.log.LogSession) -> Unit)? = null,
    onOpenReport: (com.eumeter.ui.log.LogNote) -> Unit = {},
) {
    val editable = entry is LogEntry.PulseLogEntry || entry is LogEntry.NoteLogEntry ||
        entry is LogEntry.AudioLogEntry || entry is LogEntry.MetricLogEntry
    // A session row is not editable, but it IS a door: one visit is a data
    // point, and opening it shows what was recorded during it.
    val openable = entry is LogEntry.SessionLogEntry && onOpenSession != null
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = EuShapes.Card,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
            .then(
                when {
                    editable -> Modifier.handCursor().clickable { onEdit(entry) }
                    openable -> Modifier.handCursor().clickable {
                        onOpenSession!!((entry as LogEntry.SessionLogEntry).session)
                    }
                    else -> Modifier
                },
            ),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            accentOf(entry)?.let { accent ->
                Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
                Spacer(Modifier.width(8.dp))
            }
            // COPYABLE — the record's own text (Jim: why should anything
            // not be copyable). Selection is drag; a click still opens.
            // The WEIGHT is on a Box: SelectionContainer drops it on this Compose
            // version, and long text then squeezes the row's buttons out.
            androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { androidx.compose.foundation.text.selection.SelectionContainer { Column {
                Text(titleOf(entry), style = MaterialTheme.typography.bodyMedium)
                bodyOf(entry)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                com.eumeter.ui.model.tagsDisplay(tagsOf(entry))?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = AmberGlowDim)
                }
                if (entry is LogEntry.AudioLogEntry && playingUid == entry.audio.uid) {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = AmberGlow,
                        trackColor = SurfaceOverlay,
                    )
                    Text(
                        "${durationLabel(positionMs)} / ${durationLabel(entry.audio.durationMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } } }
            if (entry is LogEntry.AudioLogEntry) {
                val playable = remember(entry.audio.uid) { canPlay(entry.audio) }
                val playing = playingUid == entry.audio.uid
                TextButton(
                    // A recording whose file never arrived says so, rather
                    // than offering a button that cannot work.
                    enabled = playable,
                    onClick = { onTogglePlay(entry.audio) },
                    // THE RECORDING GOES OUT OF THE WINDOW from its Play button, as a copy: dragged into a folder, a
                    // mail or another program (eu-look dragOut, eu-desk DragOut; docs/FILES_ROADMAP.md 10.6). The row
                    // itself is not the handle: its words are selected by dragging over them.
                    modifier = Modifier.dragOut("eumeter") { _, _ -> audioFile(entry.audio)?.let { com.eumeter.desk.DragOut.files(listOf(it), copyOnly = true) } },
                ) { EuLabel(if (playing) "Stop" else if (playable) "Play" else "Missing") }
            }
            // A period report's row shows its first lines only: Open is the whole report, its totals doors to their entries.
            if (entry is LogEntry.NoteLogEntry && entry.note.type.uppercase() == "PERIOD_REPORT") {
                TextButton(onClick = { onOpenReport(entry.note) }) { EuLabel("Open") }
            }
            Text(
                showAt(entry.timestamp, tzOf(entry), "HH:mm"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun titleOf(entry: LogEntry): String = when (entry) {
    is LogEntry.PulseLogEntry -> "pulse" + (entry.pulse.value?.let { " ${it.toInt()}" } ?: "")
    is LogEntry.NoteLogEntry -> when (entry.note.type.uppercase()) {
        "WORD" -> entry.note.text
        "PERIOD_REPORT" -> "period report"
        else -> "quick note"
    }
    is LogEntry.HueLogEntry -> "hue"
    is LogEntry.AudioLogEntry -> {
        val secs = entry.audio.durationMs / 1000
        "recording %d:%02d".format(secs / 60, secs % 60)
    }
    is LogEntry.SessionLogEntry -> "${entry.session.roomName}: session"
    is LogEntry.SurveyLogEntry -> entry.response.surveyTitle
    is LogEntry.LifecycleLogEntry ->
        "${entry.metricName}: ${entry.event.lowercase().replace('_', ' ')}"
    is LogEntry.MetricLogEntry -> {
        val value = com.eumeter.ui.data.saidEntry(entry.metric.inputType, entry.entry)
            ?: entry.entry.valueText
            ?: entry.entry.valueNumeric?.toString()
            ?: entry.entry.valueInt?.toString()
            ?: entry.entry.valueBool?.let { if (it) "✓" else "✗" }
        listOfNotNull(entry.metric.label(), value).joinToString(" · ")
    }
}

private fun bodyOf(entry: LogEntry): String? = when (entry) {
    is LogEntry.NoteLogEntry -> entry.note.text.takeIf { entry.note.type.uppercase() != "WORD" }
    is LogEntry.AudioLogEntry -> entry.audio.text
    is LogEntry.PulseLogEntry -> entry.pulse.note
    is LogEntry.MetricLogEntry -> com.eumeter.ui.data.saidNote(entry.metric.inputType, entry.entry.note)
    is LogEntry.SessionLogEntry -> listOfNotNull(
        if (entry.session.endedAt == null) "still running" else entry.session.lengthWords(), entry.session.note).joinToString("\n")
    is LogEntry.LifecycleLogEntry -> entry.detail
    else -> null
}

private fun tagsOf(entry: LogEntry): String? = when (entry) {
    is LogEntry.NoteLogEntry -> entry.note.tags
    is LogEntry.AudioLogEntry -> entry.audio.tags
    is LogEntry.PulseLogEntry -> entry.pulse.tags
    is LogEntry.HueLogEntry -> entry.hue.tags
    is LogEntry.MetricLogEntry -> entry.entry.tags
    else -> null
}

private fun tzOf(entry: LogEntry): Int? = when (entry) {
    is LogEntry.NoteLogEntry -> entry.note.tzOffsetMin
    is LogEntry.AudioLogEntry -> entry.audio.tzOffsetMin
    is LogEntry.PulseLogEntry -> entry.pulse.tzOffsetMin
    is LogEntry.HueLogEntry -> entry.hue.tzOffsetMin
    is LogEntry.MetricLogEntry -> entry.entry.tzOffsetMin
    is LogEntry.SessionLogEntry -> entry.session.tzOffsetMin
    is LogEntry.SurveyLogEntry -> entry.response.tzOffsetMin
    else -> null
}

private fun accentOf(entry: LogEntry): Color? = when (entry) {
    is LogEntry.PulseLogEntry -> AmberGlow
    is LogEntry.MetricLogEntry -> GoldBright
    is LogEntry.HueLogEntry -> Color(entry.hue.colorArgb)
    is LogEntry.SessionLogEntry -> AmberGlowDim
    else -> null
}

// ── Grid ────────────────────────────────────────────────────────────────────

/** Metrics × periods. Columns are positional: this period, −1, −2… */
@Composable
private fun GridView(
    state: com.eumeter.ui.log.LogState,
    gridUnit: GridPeriodUnit,
    onUnit: (GridPeriodUnit) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GridPeriodUnit.entries.forEach { u ->
                FilterChip(
                    selected = gridUnit == u,
                    onClick = { onUnit(u) },
                    label = { EuLabel(u.name.lowercase().replaceFirstChar { it.uppercase() }) },
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        if (state.grid.rows.isEmpty()) {
            EmptyHint("No metrics to chart yet.")
            return@Column
        }
        ScrollableList(Modifier.fillMaxSize(), state = rememberKeptListState("log:grid")) {
            items(state.grid.rows, key = { it.metric.id }) { row ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        row.metric.label(),
                        Modifier.width(160.dp),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    // Newest on the right, so time reads left-to-right.
                    row.cells.reversed().forEach { cell ->
                        Box(
                            Modifier
                                .padding(horizontal = 2.dp)
                                .size(width = 38.dp, height = 22.dp)
                                .clip(EuShapes.Badge)
                                // lit for what the period HELD (LogEngine.buildGrid): a "no" is not lit, and a value
                                // still standing from an earlier period is lit more faintly than one logged in this one
                                .background(
                                    when {
                                        !cell.lit -> SurfaceOverlay
                                        cell.carried -> AmberGlow.copy(alpha = 0.35f)
                                        else -> AmberGlow.copy(alpha = 0.85f)
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (cell.display.isNotEmpty()) {
                                Text(
                                    cell.display,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (cell.lit && !cell.carried) BackgroundDeep else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── Editing ─────────────────────────────────────────────────────────────────

/** Which export table and row a timeline entry came from, for edits. */
private fun tableAndUidOf(entry: LogEntry): Pair<String, String>? = when (entry) {
    is LogEntry.PulseLogEntry -> T.PULSES to entry.pulse.uid
    is LogEntry.NoteLogEntry -> T.NOTES to entry.note.uid
    is LogEntry.AudioLogEntry -> T.AUDIO to entry.audio.uid
    is LogEntry.MetricLogEntry -> entry.entry.uid?.let { T.ENTRIES to it }
    else -> null
}

@Composable
private fun EditEntryDialog(store: DesktopStore, entry: LogEntry, onClose: () -> Unit) {
    val target = tableAndUidOf(entry) ?: return onClose()
    val (table, uid) = target
    EditStoredRowDialog(
        store = store, table = table, uid = uid,
        title = titleOf(entry),
        initialText = bodyOf(entry) ?: "",
        initialTags = tagsOf(entry) ?: "",
        onClose = onClose,
    )
}

/**
 * The editor for one stored row, by table and uid — what the log's
 * EditEntryDialog resolves to, and what the metric data view opens on an
 * entry row (the phone's EntryEditSheet). One editor, so a lock, a tombstone
 * and a corrected moment mean the same thing wherever an entry is edited.
 */
@Composable
internal fun EditStoredRowDialog(
    store: DesktopStore,
    table: String,
    uid: String,
    title: String,
    initialText: String,
    initialTags: String,
    onClose: () -> Unit,
) {
    val textField = when (table) {
        T.PULSES, T.ENTRIES -> "note"
        T.NOTES, T.AUDIO -> "text"
        else -> null
    }
    // The raw row: the value, the recorded moment and the lock all live on
    // it, and the log's view models do not carry them.
    val row = store.row(table, uid)
    // WHICH value field this row uses. A metric entry holds exactly one, and
    // writing back to the wrong one would create a second value on the same
    // row — so the field it already has is the field we edit.
    // BY THE METRIC'S TYPE, as the phone decides it (EntryEditSheet) — not
    // by which column the row happens to hold. Chosen by column, a row whose
    // value was null or absent showed no value field at all, and a boolean
    // entry never had one: "you can't even edit it, just add a note and
    // s***" (Jim, 2026-10-26). The column rule stays as the fallback for
    // an entry whose metric cannot be found.
    val metricRow = if (table == T.ENTRIES && row != null) {
        val mUid = row.optString("metricUid")
        val mId = row.optLong("metricId", -1L)
        store.rows(T.METRICS).firstOrNull { m ->
            (mUid.isNotBlank() && m.optString("uid") == mUid) || (mUid.isBlank() && mId > 0 && m.optLong("id") == mId)
        }
    } else null
    val metricType = metricRow?.let {
        runCatching { com.eumeter.ui.model.PanelInputType.valueOf(it.optString("inputType")) }.getOrNull()
    }
    val valueField = when {
        table != T.ENTRIES -> null
        metricType == com.eumeter.ui.model.PanelInputType.NUMERIC -> "valueNumeric"
        metricType == com.eumeter.ui.model.PanelInputType.INTEGER || metricType?.name == "DURATION" -> "valueInt"
        metricType == com.eumeter.ui.model.PanelInputType.BOOLEAN -> null
        metricType == com.eumeter.ui.model.PanelInputType.STRING ||
            metricType == com.eumeter.ui.model.PanelInputType.MULTIPLE_CHOICE ||
            metricType == com.eumeter.ui.model.PanelInputType.NOTE ||
            // a reminder's row: its words, never the seconds kept beside them (2026-12-20)
            metricType == com.eumeter.ui.model.PanelInputType.REMINDER ||
            metricType == com.eumeter.ui.model.PanelInputType.TODO -> "valueText"
        metricType != null && metricType.name in setOf("SURVEY", "ROOM", "SPACER", "WIDGET") -> null
        row?.has("valueNumeric") == true && !row.isNull("valueNumeric") -> "valueNumeric"
        row?.has("valueInt") == true && !row.isNull("valueInt") -> "valueInt"
        row?.has("valueText") == true && !row.isNull("valueText") -> "valueText"
        else -> null
    }
    val isBool = table == T.ENTRIES && metricType == com.eumeter.ui.model.PanelInputType.BOOLEAN
    val initialValue = valueField?.let { f -> row?.opt(f)?.takeIf { it != JSONObject.NULL }?.toString() } ?: ""
    // Pulses keep their score in its own column, and it is the whole point
    // of the row — editable for the same reason a metric's value is.
    val pulseScore = if (table == T.PULSES) row?.optInt("score") else null

    EditCaptureDialog(
        knownTags = store.tags(),
        onCreateTag = { store.addTag(it) },
        title = title,
        textLabel = textField?.let { "note" },
        initialText = if (metricType == com.eumeter.ui.model.PanelInputType.REMINDER) com.eumeter.ui.reminder.reminderNoteText(initialText) else initialText,
        initialTags = initialTags,
        initialValue = pulseScore?.toString() ?: initialValue,
        valueMultiline = valueField == "valueText" && metricType != com.eumeter.ui.model.PanelInputType.MULTIPLE_CHOICE,
        valueLabel = when {
            pulseScore != null -> "score (1\u2013100)"
            metricType?.name == "DURATION" -> "value (seconds)"
            valueField != null -> "value"
            else -> null
        },
        boolValue = if (isBool) row?.optBoolean("valueBool") else null,
        onFlipBool = if (isBool) { newValue, timestamp ->
            store.editRow(table, uid) {
                put("valueBool", newValue)
                timestamp?.takeIf { it > 0L }?.let { put("timestamp", it) }
            }
            onClose()
        } else null,
        initialTimestamp = row?.timestampMs?.takeIf { it > 0L },
        tzOffsetMin = row?.intOrNull("tzOffsetMin"),
        locked = row?.optLong("editLockedAt", 0L)?.let { it > 0L } ?: false,
        onDismiss = onClose,
        onDelete = { store.tombstone(table, uid); onClose() },
        onSave = { text, tags, value, timestamp ->
            // a note's or a list's version: the change shows on its session (Ops.savePastVersion)
            val written = if (valueField == "valueText" && metricType?.isNoteLike == true && value != initialValue) Ops.savePastVersion(store, uid, value) else uid
            store.editRow(table, written) {
                if (textField != null) {
                    when {
                        // the engine's stamp stays in the note's first line; only the person's words change
                        metricType == com.eumeter.ui.model.PanelInputType.REMINDER && textField == "note" ->
                            put(textField, com.eumeter.ui.reminder.reminderNoteWithText(strOrNull("note"), text) ?: JSONObject.NULL)
                        text.isNotBlank() -> put(textField, text)
                        // notes.text is REQUIRED (a blank note is a delete,
                        // not an empty field) — leave it untouched.
                        table != T.NOTES -> put(textField, JSONObject.NULL)
                    }
                }
                if (tags.isBlank()) put("tags", JSONObject.NULL) else put("tags", tags)
                // A value that no longer parses is LEFT ALONE rather than
                // written as null: the user mistyping into the field must
                // not silently erase what the row actually recorded.
                when {
                    pulseScore != null ->
                        value.trim().toIntOrNull()?.let { put("score", it.coerceIn(1, 100)) }
                    valueField == "valueNumeric" ->
                        value.trim().replace(',', '.').toDoubleOrNull()
                            ?.let { put("valueNumeric", it) }
                    valueField == "valueInt" ->
                        value.trim().toLongOrNull()?.let { put("valueInt", it) }
                    written != uid -> Unit
                    valueField == "valueText" -> put("valueText", value)
                }
                // Editing corrects the MOMENT, never the place — the offset
                // the entry was recorded at stays exactly as it was.
                timestamp?.takeIf { it > 0L && written == uid }?.let { put("timestamp", it) }
            }
            onClose()
        },
    )
}

/** "0:07" — the one duration shape used across the log. */
private fun durationLabel(ms: Long): String {
    val secs = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(secs / 60, secs % 60)
}

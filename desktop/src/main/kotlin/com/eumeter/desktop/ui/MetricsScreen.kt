package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.model.SliderState
import org.json.JSONObject
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.label

/**
 * Every metric, as its own panel.
 *
 * A panel already knows the right way to capture a metric — the user chose
 * it when they made the panel — and already shows the value that stands,
 * with the colours and goal state that go with it. So this screen is those
 * same panels in a list, not a second set of controls invented beside them.
 *
 * The last version had its own boolean/number/text widgets and its own idea
 * of a "latest value", which is how it managed to say "never logged" about
 * a metric with years of history: it was reporting on the current period
 * and calling that the whole record.
 */
@Composable
fun MetricsScreen(
    store: DesktopStore,
    /** The recent-actions strip, so captures here are undoable too. */
    recent: com.eumeter.desktop.store.RecentActions? = null,
    /**
     * The panels on this screen are the REAL panels, so the things a panel
     * opens must actually open. Left unwired, a standing-note panel here
     * drew its text and did nothing when clicked, and a survey panel was
     * inert — the same panel one tab over worked. These are routed by the
     * app to the same places the home grid routes them.
     */
    onOpenNote: (metricUid: String) -> Unit = {},
    onTakeSurvey: (surveyId: Long) -> Unit = {},
    onEnterRoom: (roomUid: String, name: String) -> Unit = { _, _ -> },
    onViewRoomData: (roomUid: String) -> Unit = {},
    /** The survey builder, for a SURVEY metric's "+ Create new survey". */
    onCreateSurvey: () -> Unit = {},
    /** A panel elsewhere asked for this metric's history. */
    initialDataUid: String? = null,
    onConsumedInitial: () -> Unit = {},
    /** What is open, as a restorable token ("data:", "editor:",
     *  "reminders:" + uid), so a restart reopens it; see HomeScreen. */
    onDeepChanged: (String?) -> Unit = {},
    initialDeep: String? = null,
    onConsumedDeep: () -> Unit = {},
    /** The Log narrowed to one metric — the data view's "Timeline" button. */
    onOpenTimeline: (metricUid: String) -> Unit = {},
    /**
     * How to leave the sub-screen this is currently showing, or null when
     * it is showing its own list. The app's back button uses it, so back
     * means "out of this history/editor" before it means "previous tab".
     */
    onInnerBackChange: ((() -> Unit)?) -> Unit = {},
) {
    val revision by store.revision.collectAsState()
    val adapter = remember(store) { HomeAdapter(store) }
    val panels = remember(revision) { adapter.metricPanels() }
    val doorInfo = remember(revision) { adapter.roomDoorInfo() }
    val metricUidById = remember(revision) { adapter.metricUidById() }

    // Editing state: the uid being edited (null = list), and the live form.
    // Null uid with a non-null form is a metric being created.
    // Kept OUTSIDE the composition (EditorDrafts) so a tab switch mid-edit
    // comes back to the same half-filled form.
    val draftKey = androidx.compose.runtime.saveable.rememberSaveable { "metrics:" + java.util.UUID.randomUUID() }
    val draft = remember(draftKey) { EditorDrafts.of(draftKey) }
    var editingUid by draft.uid
    var editingForm by draft.form
    // All / Active / Archived — the phone's tabs.
    // SAVEABLE, and each with its OWN scroll (below): a workspace switch came back on All, and one list shared by
    // the three left each where another had been scrolled (Jim, 2026-11-27: "jumps between scroll levels")
    var selectedTab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    val tabLists = List(3) { rememberKeptListState("metrics:$it") }
    /** A metric awaiting the phone's permanent-delete confirmation. */
    var pendingDelete by remember { mutableStateOf<JSONObject?>(null) }
    // The uid whose history is open, if any.
    // SAVEABLE: a workspace switch tears this screen down, and a plain
    // remember came back to the list with the history silently gone.
    var dataUid by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // The reminder metric whose manager is open, if any (a tap on its panel).
    var reminderUid by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    com.eumeter.ui.LocalDismissHandler.current.Register(reminderUid != null) { reminderUid = null }
    // Hold-to-slide and type-a-value open over the whole surface, so their
    // state lives at screen level rather than inside a panel — a panel that
    // owned it would be unmounted by the very recomposition its own capture
    // causes. Same reasoning, same overlays, as the home grid.
    var slider by remember { mutableStateOf<SliderState?>(null) }
    // Tab-confined overlays with saveable state, exactly as on the home
    // grid: the tab strip stays live while an entry box is open, and a
    // workspace switch keeps the draft.
    var manualEntry by androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = ManualEntrySaver,
    ) { mutableStateOf<ManualEntry?>(null) }
    var stringEntry by androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = StringEntrySaver,
    ) { mutableStateOf<StringEntry?>(null) }
    com.eumeter.ui.LocalDismissHandler.current.Register(manualEntry != null) { manualEntry = null }
    com.eumeter.ui.LocalDismissHandler.current.Register(stringEntry != null) { stringEntry = null }
    val roomUidById = remember(revision) { adapter.roomUidById() }

    androidx.compose.runtime.LaunchedEffect(initialDataUid) {
        initialDataUid?.let { dataUid = it; onConsumedInitial() }
    }
    // REOPENED AFTER A RESTART: whatever this tab held.
    androidx.compose.runtime.LaunchedEffect(initialDeep) {
        val d = initialDeep ?: return@LaunchedEffect
        when {
            d.startsWith("data:") -> dataUid = d.removePrefix("data:")
            d.startsWith("reminders:") -> reminderUid = d.removePrefix("reminders:")
            d.startsWith("editor:") -> {
                val uid = d.removePrefix("editor:")
                store.row(com.eumeter.desktop.model.T.METRICS, uid)?.let { metric ->
                    editingUid = uid
                    editingForm = com.eumeter.ui.model.metricFormOf(
                        name = metric.optString("name"),
                        inputType = runCatching {
                            com.eumeter.ui.model.PanelInputType.valueOf(metric.optString("inputType"))
                        }.getOrDefault(com.eumeter.ui.model.PanelInputType.BOOLEAN),
                        config = metric.strOrNull("config"),
                        unit = metric.strOrNull("unit"),
                        icon = metric.strOrNull("icon"),
                        completeColorHex = metric.strOrNull("completeColorHex"),
                        incompleteColorHex = metric.strOrNull("incompleteColorHex"),
                        description = metric.strOrNull("description"),
                        groupTag = metric.strOrNull("groupTag"),
                        tags = metric.strOrNull("tags"),
                        surveyId = metric.lngOrNull("surveyId"),
                        editLockMode = metric.strOrNull("editLockMode"),
                        editGraceMinutes = metric.optInt("editGraceMinutes", 5),
                    )
                }
            }
        }
        onConsumedDeep()
    }
    val deep: String? = when {
        editingForm != null && editingUid != null -> "editor:$editingUid"
        dataUid != null -> "data:$dataUid"
        reminderUid != null -> "reminders:$reminderUid"
        else -> null
    }
    androidx.compose.runtime.LaunchedEffect(deep, initialDeep, initialDataUid) {
        if (initialDeep == null && initialDataUid == null) onDeepChanged(deep)
    }

    // Report which way is "out" to the app's back button. Keyed on what is
    // actually open, so it is cleared the moment the sub-screen closes.
    val leaveData = dataUid
    val leaveEditor = editingForm
    // The data view's own way out of the entries behind a figure, while it shows them: back closes those first.
    var dataInner by remember { mutableStateOf<(() -> Unit)?>(null) }
    androidx.compose.runtime.DisposableEffect(leaveData, leaveEditor != null) {
        onInnerBackChange(
            when {
                leaveData != null -> ({ dataInner?.invoke() ?: run { dataUid = null } })
                leaveEditor != null -> ({ editingForm = null; editingUid = null })
                else -> null
            },
        )
        onDispose { onInnerBackChange(null) }
    }

    dataUid?.let { uid ->
        MetricDataScreen(store, uid, onBack = { dataUid = null }, onOpenTimeline = onOpenTimeline, onInnerBackChange = { dataInner = it })
        return
    }
    reminderUid?.let { uid ->
        val metric = store.row(com.eumeter.desktop.model.T.METRICS, uid)
        if (metric == null) {
            reminderUid = null
        } else {
            ReminderManagerPane(
                store = store,
                metric = metric,
                onBack = { reminderUid = null },
                onOpenSettings = {
                    // The editor opens over the manager; Save/Cancel return to it.
                    editingUid = uid
                    editingForm = com.eumeter.ui.model.metricFormOf(
                        name = metric.optString("name"),
                        inputType = runCatching {
                            com.eumeter.ui.model.PanelInputType.valueOf(metric.optString("inputType"))
                        }.getOrDefault(com.eumeter.ui.model.PanelInputType.REMINDER),
                        config = metric.strOrNull("config"),
                        unit = metric.strOrNull("unit"),
                        icon = metric.strOrNull("icon"),
                        completeColorHex = metric.strOrNull("completeColorHex"),
                        incompleteColorHex = metric.strOrNull("incompleteColorHex"),
                        description = metric.strOrNull("description"),
                        groupTag = metric.strOrNull("groupTag"),
                        tags = metric.strOrNull("tags"),
                        surveyId = metric.lngOrNull("surveyId"),
                        editLockMode = metric.strOrNull("editLockMode"),
                        editGraceMinutes = metric.optInt("editGraceMinutes", 5),
                    )
                },
            )
            return
        }
    }

    editingForm?.let { form ->
        val existing = editingUid?.let { store.row(com.eumeter.desktop.model.T.METRICS, it) }
        val editHasEntries = remember(editingUid, revision) {
            editingUid != null && store.rows(com.eumeter.desktop.model.T.ENTRIES)
                .any { it.isLive && it.optString("metricUid") == editingUid }
        }
        MetricEditorScreen(
            store = store,
            form = form,
            onFormChange = { editingForm = it },
            isNew = existing == null,
            hasEntries = editHasEntries,
            onViewData = editingUid?.let { uid -> { editingForm = null; editingUid = null; dataUid = uid } },
            metricUid = editingUid,
            onCreateSurvey = onCreateSurvey,
            onCancel = { editingForm = null; editingUid = null },
            onSave = {
                val saved = com.eumeter.desktop.store.Ops.saveMetricForm(store, form, existing)
                // A metric with no panel is invisible — it exists in the record
                // and appears nowhere. So a NEW metric is placed on the grid as
                // it is made; an edit leaves the arrangement alone.
                if (existing == null) {
                    com.eumeter.desktop.store.PanelOps.addPanelForMetric(
                        store = store,
                        metricUid = saved.optString("uid"),
                        metricId = saved.lngOrNull("id"),
                    )
                }
                editingForm = null
                editingUid = null
            },
        )
        return
    }

    if (panels.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            NewMetricButton { editingUid = null; editingForm = com.eumeter.ui.model.MetricForm() }
            Spacer(Modifier.height(12.dp))
            EmptyHint("No metrics yet — make one here, or on the phone; either way they meet in the folder.")
        }
        return
    }

    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    // Finding a metric IS what this screen is for once there are more than a
    // screenful: scrolling a long list to reach one is the slow way to do
    // the common thing.
    val archivedUids = remember(revision) {
        store.rows(com.eumeter.desktop.model.T.METRICS)
            .filter { it.isLive && it.optBoolean("isArchived") }
            .map { it.optLong("id") }.toSet()
    }
    val shown = remember(panels, query, selectedTab, archivedUids) {
        val q = query.trim()
        // All / Active / Archived, the phone's three tabs.
        val visible = panels.filter { pwm ->
            val id = pwm.metrics.firstOrNull()?.id
            when (selectedTab) {
                1 -> id == null || id !in archivedUids
                2 -> id != null && id in archivedUids
                else -> true
            }
        }
        if (q.isEmpty()) visible
        else visible.filter { pwm ->
            val m = pwm.metrics.firstOrNull() ?: return@filter false
            m.label().contains(q, ignoreCase = true) ||
                m.unit.orEmpty().contains(q, ignoreCase = true) ||
                m.tags.orEmpty().contains(q, ignoreCase = true)
        }
    }

    /** Metric row for an id — the capture is stamped against its uid. */
    fun metricRow(metricId: Long): JSONObject? =
        store.rows(com.eumeter.desktop.model.T.METRICS)
            .firstOrNull { it.optLong("id") == metricId }

    // The overlay plane, as on the home grid: TabOverlay pop-ups stack over
    // the list inside this tab's area, leaving the workspace strip live.
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            NewMetricButton { editingUid = null; editingForm = com.eumeter.ui.model.MetricForm() }
        }
        Spacer(Modifier.height(4.dp))
        val tabLabels = listOf("All", "Active", "Archived")
        androidx.compose.material3.TabRow(selectedTabIndex = selectedTab) {
            tabLabels.forEachIndexed { index, label ->
                androidx.compose.material3.Tab(
                    selected = selectedTab == index,
                    onClick  = { selectedTab = index },
                    text     = { EuLabel(label) },
                    modifier = Modifier.handCursor(),
                )
            }
        }
        // ── Permanent delete confirmation — the phone's, word for word ──
        pendingDelete?.let { row ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title   = { Text("Delete \"${com.eumeter.desktop.store.TapLog.labelOf(row)}\"?") },
                text    = { Text("This will permanently delete the metric and all its entries. This cannot be undone.") },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            com.eumeter.desktop.store.Ops.deleteMetricPermanently(store, row)
                            pendingDelete = null
                        },
                    ) { Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { pendingDelete = null }) { EuLabel("Cancel") }
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        com.eumeter.look.EuOutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("search metrics") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().findField(),
        )
        Spacer(Modifier.height(10.dp))
        if (shown.isEmpty()) {
            EmptyHint("Nothing matches \"${query.trim()}\".")
            return@Column
        }
    // (one list per sub-tab, keyed: swapping the state under one list while a wheel's scroll still ran spun forever)
    androidx.compose.runtime.key(selectedTab) {
    ScrollableList(Modifier.fillMaxSize(), state = tabLists[selectedTab.coerceIn(0, tabLists.lastIndex)]) {
        items(shown, key = { it.panel.id }) { pwm ->
            val metric = pwm.metrics.firstOrNull()
            // The ROW carries the name, so the panel repeating it inside
            // itself is noise. Only the PANEL'S copy is blanked — the row
            // above reads from the real metric, and blanking both is how
            // the last attempt erased every label on this screen.
            val plainPwm = remember(pwm) {
                pwm.copy(
                    metrics = pwm.metrics.map {
                        it.copy(name = "", config = it.config.withBlankDisplayName())
                    },
                )
            }
            // The metric's OWN colour, the same one its panel paints with —
            // so a row reads as belonging to that metric rather than being
            // one more identical grey line.
            val accent = metric?.completeColor() ?: AmberGlow
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // A slim colour edge instead of a heavy tinted card: it
                    // identifies the row without competing with the panel,
                    // which is the thing you actually came to press.
                    Box(
                        Modifier
                            .width(4.dp)
                            .height(64.dp)
                            .background(accent.copy(alpha = 0.9f)),
                    )
                    Column(
                        Modifier.weight(1f).padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    ) {
                        Text(
                            metric?.label() ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                        )
                        metric?.unit?.takeIf { it.isNotBlank() }?.let { unit ->
                            Text(
                                unit,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    // The panel itself — same renderer, same controls, same
                    // current value as on the home grid.
                    Box(Modifier.size(width = 124.dp, height = 60.dp).padding(end = 10.dp)) {
                        HomePanel(
                            store = store, pwm = plainPwm, doorInfo = doorInfo,
                            recent = recent,
                            // EVERYTHING a panel does, it does here too. This
                            // list exists so you can reach a metric through
                            // the control you chose for it; a panel that only
                            // half-works makes it a picture of that control.
                            onOpenNote = { metricId ->
                                metricUidById[metricId]?.let(onOpenNote)
                            },
                            onOpenReminders = { metricId ->
                                metricUidById[metricId]?.let { reminderUid = it }
                            },
                            onTakeSurvey = onTakeSurvey,
                            onEnterRoom = { roomId ->
                                val uid = roomUidById[roomId] ?: return@HomePanel
                                onEnterRoom(uid, doorInfo[roomId]?.name ?: "room")
                            },
                            onViewRoomData = { roomId ->
                                roomUidById[roomId]?.let(onViewRoomData)
                            },
                            onSliderActivate = { metricId, value, min, max, isInteger, unit ->
                                slider = SliderState(metricId, value, min, max, isInteger, unit)
                            },
                            onManualEntry = { metricId, isInteger, unit, current ->
                                manualEntry = ManualEntry(metricId, isInteger, unit, current)
                            },
                            onStringEntry = { metricId, label ->
                                stringEntry = StringEntry(metricId, label)
                            },
                            // Double-tap opens this metric's history, the same
                            // gesture as on the grid — and it lands on the
                            // history this screen already knows how to show.
                            onViewMetric = { uid -> dataUid = uid },
                        )
                    }
                    // Editing is reached from the metric itself rather than a
                    // separate management screen: this list already IS every
                    // metric, so a second one would only be somewhere else to
                    // look for the same thing.
                    // ONE three-dot menu, not three buttons. This window is
                    // usually run narrow, and a row of labelled buttons per
                    // metric ate the width the panel itself needs — the list
                    // is for seeing your metrics, not for managing them.
                    metric?.let { m ->
                        val row = store.rows(com.eumeter.desktop.model.T.METRICS)
                            .firstOrNull { it.optLong("id") == m.id && it.isLive }
                        val archived = row?.optBoolean("isArchived") == true
                        var menu by remember(m.id) { mutableStateOf(false) }
                        Box {
                            androidx.compose.material3.IconButton(
                                onClick = { menu = true },
                                modifier = Modifier.handCursor(),
                            ) {
                                androidx.compose.material3.Icon(
                                    Icons.Outlined.MoreVert,
                                    contentDescription = "More",
                                )
                            }
                            androidx.compose.material3.DropdownMenu(
                                expanded = menu,
                                onDismissRequest = { menu = false },
                            ) {
                                com.eumeter.look.EuMenuItem(
                                    text = { EuLabel("Data") },
                                    onClick = {
                                        menu = false
                                        row?.let { dataUid = it.optString("uid") }
                                    },
                                )
                                com.eumeter.look.EuMenuItem(
                                    text = { EuLabel("Edit") },
                                    onClick = {
                                        menu = false
                                        row ?: return@EuMenuItem
                                        editingUid = row.optString("uid")
                                        editingForm = com.eumeter.ui.model.metricFormOf(
                                            name = row.optString("name"),
                                            inputType = m.inputType,
                                            config = row.strOrNull("config"),
                                            unit = row.strOrNull("unit"),
                                            icon = row.strOrNull("icon"),
                                            completeColorHex = row.strOrNull("completeColorHex"),
                                            incompleteColorHex =
                                                row.strOrNull("incompleteColorHex"),
                                            description = row.strOrNull("description"),
                                            groupTag = row.strOrNull("groupTag"),
                                            tags = row.strOrNull("tags"),
                                            surveyId = row.lngOrNull("surveyId"),
                                            editLockMode = row.strOrNull("editLockMode"),
                                            editGraceMinutes = row.optInt("editGraceMinutes", 5),
                                        )
                                    },
                                )
                                com.eumeter.look.EuMenuItem(
                                    text = { EuLabel(if (archived) "Unarchive" else "Archive") },
                                    onClick = {
                                        menu = false
                                        row?.let {
                                            com.eumeter.desktop.store.Ops
                                                .setMetricArchived(store, it, !archived)
                                        }
                                    },
                                )
                                // Permanent delete — archived rows only, as on the phone.
                                if (archived) {
                                    com.eumeter.look.EuMenuItem(
                                        text = { Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                                        onClick = { menu = false; pendingDelete = row },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    } }
    }

    // The SAME overlays the home grid opens, reaching the same Ops. A hold
    // on a numeric panel slides its value; a panel that invites typing opens
    // its tab-confined entry box. Escape cancels without logging, as it does
    // everywhere. Every commit registers with the flash + recent list, as it
    // does on the grid — a capture from this list used to vanish silently.
    slider?.let { s ->
        com.eumeter.ui.panel.SliderOverlay(
            state = s,
            onChange = { v -> slider = s.copy(value = v) },
            onCancel = { slider = null },
            onCommit = {
                metricRow(s.metricId)?.let { row ->
                    val entry = if (s.isInteger) {
                        com.eumeter.desktop.store.Ops
                            .logEntry(store, row, valueInt = com.eumeter.ui.panel.sliderOverlayWhole(s.value))
                    } else {
                        com.eumeter.desktop.store.Ops
                            .logEntry(store, row, valueNumeric = com.eumeter.ui.panel.sliderOverlayNumeric(s.value))
                    }
                    registerCapture(
                        recent, store, row, entry,
                        if (s.isInteger) com.eumeter.ui.panel.sliderOverlayWhole(s.value).toString()
                        else trimNum(com.eumeter.ui.panel.sliderOverlayNumeric(s.value)),
                    )
                }
                slider = null
            },
        )
    }

    manualEntry?.let { m ->
        ManualEntryOverlay(
            entry = m,
            onDismiss = { manualEntry = null },
            onCommit = { text ->
                val row = metricRow(m.metricId)
                if (row != null) {
                    if (m.isInteger) {
                        text.trim().toLongOrNull()?.let { v ->
                            registerCapture(
                                recent, store, row,
                                com.eumeter.desktop.store.Ops.logEntry(store, row, valueInt = v),
                                "$v",
                            )
                        }
                    } else {
                        text.trim().toDoubleOrNull()?.let { v ->
                            registerCapture(
                                recent, store, row,
                                com.eumeter.desktop.store.Ops.logEntry(store, row, valueNumeric = v),
                                trimNum(v),
                            )
                        }
                    }
                }
                manualEntry = null
            },
        )
    }

    stringEntry?.let { s ->
        StringEntryOverlay(
            entry = s,
            onDismiss = { stringEntry = null },
            onCommit = { text ->
                metricRow(s.metricId)?.let { row ->
                    registerCapture(
                        recent, store, row,
                        com.eumeter.desktop.store.Ops.logEntry(store, row, valueText = text),
                    )
                }
                stringEntry = null
            },
        )
    }
    }
}

/**
 * The metric's config with an EMPTY displayName, so [label] resolves to
 * blank and the panel draws without a title.
 *
 * Local to rendering: this never reaches the store, so nothing is renamed —
 * the row beside it carries the real label.
 */
private fun String?.withBlankDisplayName(): String =
    runCatching {
        // remove(), not put(" "): label() ignores a blank displayName and
        // falls back to the metric's name, so a space achieved nothing.
        // The name is blanked alongside this at the call site.
        org.json.JSONObject(this ?: "{}").apply { remove("displayName") }.toString()
    }.getOrDefault("{}")

/** "Make a metric" — the door this screen never had. */
@Composable
private fun NewMetricButton(onClick: () -> Unit) {
    androidx.compose.material3.FilledTonalButton(onClick = onClick, modifier = Modifier.handCursor()) {
        EuLabel("New metric\u2026")
    }
}

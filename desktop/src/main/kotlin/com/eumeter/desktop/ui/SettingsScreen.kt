package com.eumeter.desktop.ui

import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuSetting
import com.eumeter.look.EuSettingAnchor
import com.eumeter.look.EuSettingsGroup
import com.eumeter.look.EuSettingsPages
import com.eumeter.look.rememberEuSettingsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Today
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.Icons
import com.eumeter.look.EuLabel
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.ui.cabinet.pathLabel
import androidx.compose.foundation.clickable
import com.eumeter.desktop.store.EusyncCall
import com.eumeter.desktop.model.showAt
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(store: DesktopStore, onRelink: () -> Unit, onInnerBackChange: ((() -> Unit)?) -> Unit = {}) {
    // kept above the early returns below, so a group stays open across Routines and What is recorded
    val pages = rememberEuSettingsState()
    // Settings › Routines (the phone's row): the shared routine screens in place of this page.
    // (saveable, as the group above: a tab switch comes back to the page that was open)
    var routinesOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // a routine tile's "Edit the routine" (DesktopRoutineOpen): straight to Routines
    if (DesktopRoutineOpen.uid != null) routinesOpen = true
    // the gear's "Manage routines" on home: the list
    if (DesktopRoutineOpen.list) { routinesOpen = true; DesktopRoutineOpen.list = false }
    if (routinesOpen) { RoutinesPane(store, onClose = { routinesOpen = false }); return }
    // Settings › What is recorded (docs/TRACKED.md): the shared page in place of this one
    var trackedOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (DesktopTrackedOpen.open) { trackedOpen = true; DesktopTrackedOpen.open = false }
    if (trackedOpen) { TrackedPane(store, onClose = { trackedOpen = false }, onOpenSettings = { trackedOpen = false; pages.go("notifications", "Notifications") }); return }
    val scope = rememberCoroutineScope()
    // SETTINGS, ORGANISED (FAM-6, Jim 2026-11-23): the phone's groups, in eu-look EuSettings: "What is
    // recorded" first, then the groups with their icons and one line each, and a search over every setting.
    // Every section is the one that stood in the single long column before: none removed, none renamed.
    // The window's Back and Alt+Left (and Esc) step out of a group first.
    val settingsRev by store.revision.collectAsState()
    val captureAllowed by com.eumeter.desktop.store.DesktopCapture.allowed.collectAsState()
    val browsing = remember(store.roomMode) { !store.roomMode && com.eumeter.desktop.store.BrowserUseFiles.available() }
    val inside = pages.open != null || pages.query.isNotEmpty()
    androidx.compose.runtime.DisposableEffect(inside) {
        onInnerBackChange(if (inside) ({ pages.back(); Unit }) else null)
        onDispose { onInnerBackChange(null) }
    }
    val gap = @Composable { Spacer(Modifier.height(20.dp)) }
    val groups = listOf(
        EuSettingsGroup(
            "days", "Days and recording", "Day change, week start, what is kept of browsing, routines.", Icons.Outlined.Today,
            listOfNotNull(
                EuSetting("Day change time", "day starts midnight 04:00 rolls over"),
                EuSetting("Week starts on", "monday sunday calendar week habit grid"),
                if (browsing) EuSetting("eubrowser", "browsing sites visits downloads bookmarks addresses titles kept") else null,
                if (captureAllowed.isNotEmpty()) EuSetting("Family", "apps that add without asking consent") else null,
                EuSetting("Routines", "at a time record a value ask automation"),
            ),
        ) {
        EuSettingAnchor("Day change time") {
        // The phone's "Day change time": when the logical day rolls over.
        // RECORD-WIDE (RecordSettings): set here or on the phone, the same
        // value everywhere — the calendar is the record's, not the device's.
        val recordDayChange = remember(settingsRev) { com.eumeter.desktop.store.RecordSettings.dayChangeTime(store) }
        var dayChangeDraft by remember(recordDayChange) { mutableStateOf(recordDayChange) }
        com.eumeter.look.EuOutlinedTextField(
            value = dayChangeDraft,
            onValueChange = { dayChangeDraft = it },
            label = { Text("Day change time (HH:mm)") },
            singleLine = true,
            supportingText = {
                Text("When your day rolls over — 04:00 means 4am starts the morning, not ends the night. Shared with your other devices.")
            },
            trailingIcon = {
                val valid = Regex("\\d{1,2}:\\d{2}").matches(dayChangeDraft.trim())
                if (valid && dayChangeDraft.trim() != recordDayChange) {
                    TextButton(onClick = {
                        com.eumeter.desktop.store.RecordSettings.set(
                            store, com.eumeter.desktop.store.RecordSettings.DAY_CHANGE_TIME, dayChangeDraft.trim(),
                        )
                    }) { EuLabel("Save") }
                }
            },
        )
        }
        gap()
        EuSettingAnchor("Week starts on") {
        // The phone's "Week starts on", verbatim — and the same record row.
        val weekStartDay = remember(settingsRev) { com.eumeter.desktop.store.RecordSettings.weekStartDay(store) }
        Text(
            text = "Week starts on",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "The calendar week used everywhere weeks are compared — the habit grid and by-week data views. Metrics with their own weekly reset keep their exact anchor in their \"By period\" view.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            com.eumeter.desktop.store.RecordSettings.WEEK_DAYS.forEach { day ->
                androidx.compose.material3.FilterChip(
                    selected = weekStartDay == day,
                    onClick = {
                        com.eumeter.desktop.store.RecordSettings.set(
                            store, com.eumeter.desktop.store.RecordSettings.WEEK_START_DAY, day,
                        )
                    },
                    label = { EuLabel(day.lowercase().replaceFirstChar { it.uppercase() }) },
                    modifier = Modifier.handCursor(),
                )
            }
        }
        }
        gap()
        EuSettingAnchor("eubrowser") {
        EubrowserDataSection(store)
        }
        gap()
        EuSettingAnchor("Family") {
        // ── Family: apps that add without asking (shown only when there are any) ──
        Spacer(Modifier.height(16.dp))
        FamilyCaptureSettings()
        }
        EuSettingAnchor("Routines") {
        // ── Routines (docs/ROUTINES.md) — the phone's row ────────────────
        Spacer(Modifier.height(8.dp))
        com.eumeter.look.EuNavRow("Routines", onClick = { routinesOpen = true },
            about = "At a time or when an app says so: record a value or ask for one")
        }
        },
        EuSettingsGroup(
            "appearance", "Appearance", "Theme colour, home picture, tones, layout across devices, widgets.", Icons.Outlined.Palette,
            listOfNotNull(
                EuSetting("Theme colour", "accent amber color"),
                EuSetting("Home background image", "picture wallpaper photo"),
                EuSetting("Tones follow the day and seasons", "brightness warm cool apply to all family apps"),
                EuSetting("Sync the home layout across my devices", "arrangement follow layouts"),
                EuSetting("Show unlinked apps", "other devices apps"),
                EuSetting("Widgets", "widgets show look defaults"),
            ),
        ) {
        Text("Appearance", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        EuSettingAnchor("Theme colour") {
        // ── Theme colour (Jim, 2026-09-15) — the phone's row, ported.
        Text("Theme colour", style = MaterialTheme.typography.bodyMedium)
        Text(
            "Standard amber, or your own — home is then treated as a room in that colour is. The top bar stays as it is.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        ColourPickerRow(
            selectedHex = ThemeAccent.hex,
            onSelectHex = { hex -> Prefs.setThemeColorHex(hex) },
        )
        }
        EuSettingAnchor("Home background image") {
        // ── Home background image (Jim, 2026-11-06): the phone's row. A
        // picture of your own behind the home grid and its cabinets, a file
        // of the record, carried to every device. Rooms have their own.
        Spacer(Modifier.height(8.dp))
        val backgroundFile by store.backgroundFile.collectAsState()
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Home background image", style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (backgroundFile == null) "None — the theme's plain background."
                    else "A picture of yours, behind home and its cabinets, on every device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (backgroundFile != null) {
                TextButton(onClick = { com.eumeter.desktop.store.BackgroundFiles.set(store, null) }) { EuLabel("Remove") }
            }
            TextButton(onClick = {
                pickPictureFile()?.let { com.eumeter.desktop.store.BackgroundFiles.set(store, it) }
            }) { EuLabel(if (backgroundFile == null) "Choose\u2026" else "Change\u2026") }
        }
        }
        EuSettingAnchor("Tones follow the day and seasons") {
        Spacer(Modifier.height(12.dp))
        // ── Tones (Jim, 2026-11-18): the phone's row, ported.
        EuSwitchRow(
            "Tones follow the day and seasons",
            com.eumeter.look.EuTide.enabled,
            onChange = { on -> Prefs.setTonesFollow(on) },
            modifier = Modifier.handCursor(),
            about = "The background shades a touch brighter at midday and warmer at night, and drift a little with the seasons, from the clock alone. Your colours and pictures stay as they are.",
        )
        // THE MASTER KEY (the phone's, ported): every family app's own switch
        // set to eumeter's, once — each app's file, and the running ones at
        // once over the family socket (eu-desk TonesPref). Not a lock.
        var tonesSaid by remember { mutableStateOf<String?>(null) }
        var tonesBusy by remember { mutableStateOf(false) }
        TextButton(
            enabled = !tonesBusy,
            modifier = Modifier.handCursor(),
            onClick = {
                tonesBusy = true
                val on = com.eumeter.look.EuTide.enabled
                scope.launch {
                    val live = withContext(Dispatchers.IO) { com.eumeter.desk.TonesPref.setAll(on) }
                    tonesSaid = "Tones ${if (on) "on" else "off"} for every family app" +
                        (if (live.isEmpty()) "; each takes it when it next starts." else " — now in ${live.joinToString(", ") { it.name }}, the others when they start.")
                    tonesBusy = false
                }
            },
        ) { EuLabel("Apply to all family apps") }
        Text(
            tonesSaid ?: "Sets this switch the same in every family app on this computer. Each app can still change its own.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        }
        EuSettingAnchor("Sync the home layout across my devices") {
        var followLayouts by remember { mutableStateOf(Prefs.followLayouts()) }
        EuSwitchRow(
            "Sync the home layout across my devices",
            followLayouts,
            onChange = { on -> Prefs.setFollowLayouts(on); followLayouts = on },
            modifier = Modifier.handCursor(),
            about = "On: the latest arrangement from any of your devices wins everywhere, both ways. " +
                        "Off: this device keeps its own layout.",
        )
        }
        EuSettingAnchor("Show unlinked apps") {
        // SHOW UNLINKED APPS — per device, flipped on to link, off again after.
        EuSwitchRow(
            "Show unlinked apps",
            UnlinkedApps.show,
            onChange = { on -> UnlinkedApps.set(on) },
            modifier = Modifier.handCursor(),
            about = "Apps from your other devices that this computer can't open yet. Off hides them; edit mode still shows them.",
        )
        }
        gap()
        EuSettingAnchor("Widgets") {
        // The phone's "Widgets", the same record rows.
        Text("Widgets", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        val widgetDefaults = remember(settingsRev) { com.eumeter.desktop.store.RecordSettings.widgetDefaults(store) }
        com.eumeter.ui.widget.WidgetDefaultsSettings(
            defaults = widgetDefaults,
            onDisplay = { com.eumeter.desktop.store.RecordSettings.set(store, com.eumeter.ui.widget.WidgetDefaults.KEY_DISPLAY, it.key) },
            onLook = { com.eumeter.desktop.store.RecordSettings.set(store, com.eumeter.ui.widget.WidgetDefaults.KEY_LOOK, it.key) },
        )
        }
        },
        EuSettingsGroup(
            "notifications", "Notifications", "The bell: holding notifications, keeping a copy of what arrives.", Icons.Outlined.Notifications,
            listOfNotNull(
                EuSetting("Notifications", "bell hold notifications keep a copy conversations"),
            ),
        ) {
        EuSettingAnchor("Notifications") {
        Spacer(Modifier.height(16.dp))
        DesktopNotificationsSettings()
        }
        },
        EuSettingsGroup(
            "notes", "Notes and imports", "Saving and text size, where new notes go; bringing in notes, Habits, voice notes.", Icons.Outlined.Description,
            listOfNotNull(
                EuSetting("Saving a note goes back to where you were", "save return"),
                EuSetting("Note text size", "font bigger smaller sp editor"),
                EuSetting("New notes go to", "compose unsorted drawer inbox loose notes"),
                EuSetting("Import a folder of notes…", "vault markdown obsidian"),
                EuSetting("Import from Habits…", "loop habit tracker zip"),
                EuSetting("Import voice notes…", "audio recordings"),
            ),
        ) {
        EuSettingAnchor("Saving a note goes back to where you were") {
        Text("Notes", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        var saveReturns by remember { mutableStateOf(Prefs.saveReturnsBack()) }
        EuSwitchRow(
            "Saving a note goes back to where you were",
            saveReturns,
            onChange = { on -> Prefs.setSaveReturnsBack(on); saveReturns = on },
            modifier = Modifier.handCursor(),
            about = "The phone always does this. Off, Save just saves and you stay in the note.",
        )
        }
        EuSettingAnchor("Note text size") {
        // ── Text size of the note editor's body.
        var noteSize by remember { mutableStateOf(Prefs.noteTextSize()) }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Note text size", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "The body text of the standing-note editor, in sp.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            androidx.compose.material3.TextButton(
                enabled = noteSize > 12,
                onClick = { noteSize -= 1; Prefs.setNoteTextSize(noteSize) },
            ) { EuLabel("A\u2212") }
            Text("$noteSize", style = MaterialTheme.typography.bodyMedium)
            androidx.compose.material3.TextButton(
                enabled = noteSize < 22,
                onClick = { noteSize += 1; Prefs.setNoteTextSize(noteSize) },
            ) { EuLabel("A+") }
        }
        }
        EuSettingAnchor("New notes go to") {
        // ── New notes go to (FILING_CABINET_SPEC.md §16) — the phone's row.
        var newNotesKey by remember { mutableStateOf(Prefs.newNotesGoTo()) }
        var newNotesDests by remember { mutableStateOf<List<com.eumeter.ui.cabinet.WindowDestination>?>(null) }
        val newNotesLabel = remember(newNotesKey) {
            // The whole chain ("Work › Inbox"): the tree's labels are bare names.
            com.eumeter.desktop.store.CabinetOps.fileDestinations(store, current = "").pathLabel(newNotesKey)
                ?: com.eumeter.app.domain.sync.SyncStamp.UNSORTED_CABINET_NAME
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("New notes go to", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Where a note from the compose button (Ctrl+N) starts until you file it. " +
                        "Inside a cabinet, a new note is housed there. Home is a choice here, not the default (§17).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            androidx.compose.material3.TextButton(onClick = {
                newNotesDests = com.eumeter.desktop.store.CabinetOps.fileDestinations(store, current = "")
            }) { Text(newNotesLabel, maxLines = 1) }
        }
        newNotesDests?.let { dests ->
            com.eumeter.ui.cabinet.WindowDestinationDialog(
                title = "New notes go to",
                destinations = dests,
                blurb = "Loose notes start here. You can file each one from its editor.",
                onPick = { d -> Prefs.setNewNotesGoTo(d.key); newNotesKey = d.key; newNotesDests = null },
                onDismiss = { newNotesDests = null },
            )
        }
        }
        gap()
        EuSettingAnchor("Import a folder of notes…") {
        // The one-time switch (FILING_CABINET_SPEC.md §5): a folder of
        // markdown copied in as a new cabinet. It lives here, with the other
        // record-level moves, rather than on the add menu — importing a
        // vault is not adding a panel.
        var importNote by remember { mutableStateOf<String?>(null) }
        Spacer(Modifier.height(8.dp))
        androidx.compose.material3.Button(
            onClick = {
                scope.launch {
                    val path = withContext(Dispatchers.IO) { pickFolderNative() } ?: return@launch
                    importNote = "Importing…"
                    val r = withContext(Dispatchers.IO) {
                        runCatching {
                            com.eumeter.desktop.store.CabinetFiles.importFolder(store, java.io.File(path), null)
                        }
                    }
                    importNote = r.fold(
                        { "Imported ${it.notes} notes, ${it.drawers} cabinets, ${it.files} other files" +
                            (if (it.skippedNotes > 0) " · ${it.skippedNotes} already here" else "") },
                        { "Import failed: ${it.message}" },
                    )
                }
            },
            modifier = Modifier.handCursor(),
        ) { EuLabel("Import a folder of notes…") }
        Text(
            "Copy a vault or folder of markdown in as a new cabinet — every note filed where its folder was. " +
                "One-time; the source is never touched.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        importNote?.let { note ->
            Text(note, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        }
        EuSettingAnchor("Import from Habits…") {
        // ── Import from Habits — the phone's, here too ──────────────────
        // History from the Habits app (Loop Habit Tracker) as data: one
        // archived metric per habit, one entry per checked day, kept off
        // home. A plan first; the same export twice adds nothing, and the
        // phone importing it as well converges on the same rows.
        var habitsFile by remember { mutableStateOf<java.io.File?>(null) }
        var habitsPlan by remember { mutableStateOf<com.eumeter.app.domain.sync.HabitsExport.Plan?>(null) }
        var habitsFailed by remember { mutableStateOf(false) }
        var habitsDone by remember { mutableStateOf<com.eumeter.ui.importing.HabitsImportProgress?>(null) }
        Spacer(Modifier.height(12.dp))
        androidx.compose.material3.FilledTonalButton(
            onClick = {
                scope.launch {
                    val path = withContext(Dispatchers.IO) {
                        pickFilesNative("Choose a Loop Habit Tracker export", listOf("*.zip"), multiple = false)
                    }.firstOrNull() ?: return@launch
                    val f = java.io.File(path)
                    habitsPlan = null; habitsFailed = false; habitsFile = f
                    val plan = withContext(Dispatchers.IO) { com.eumeter.desktop.store.ImportOps.habitsPlan(store, f) }
                    if (plan == null) habitsFailed = true else habitsPlan = plan
                }
            },
            modifier = Modifier.handCursor(),
        ) { EuLabel("Import from Habits…") }
        Text(
            "A Loop Habit Tracker export (.zip): each habit becomes an archived metric, " +
                "each checked day an entry. Kept off home; the file is never touched.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (habitsFile != null) com.eumeter.ui.importing.HabitsImportDialog(
            plan = habitsPlan,
            failed = habitsFailed,
            onImport = { plan ->
                habitsFile = null
                habitsDone = com.eumeter.ui.importing.HabitsImportProgress(0, plan.fresh)
                scope.launch {
                    habitsDone = withContext(Dispatchers.IO) {
                        runCatching { com.eumeter.desktop.store.ImportOps.importHabits(store, plan) }
                            .getOrElse { e -> com.eumeter.ui.importing.HabitsImportProgress(0, 0, finished = true, error = e.message ?: e.toString()) }
                    }
                }
            },
            onDismiss = { habitsFile = null },
        )
        habitsDone?.let { prog ->
            com.eumeter.ui.importing.HabitsImportProgressDialog(prog = prog, onClear = { if (prog.finished) habitsDone = null })
        }
        }
        EuSettingAnchor("Import voice notes…") {
        // ── Import voice notes — the phone's, here too ──────────────────
        var voicePicked by remember { mutableStateOf<List<com.eumeter.desktop.store.ImportOps.Picked>?>(null) }
        var voiceNote by remember { mutableStateOf<String?>(null) }
        Spacer(Modifier.height(12.dp))
        androidx.compose.material3.FilledTonalButton(
            onClick = {
                scope.launch {
                    val paths = withContext(Dispatchers.IO) {
                        pickFilesNative("Choose recordings", listOf("*.m4a", "*.mp4", "*.aac", "*.wav", "*.mp3", "*.ogg", "*.opus", "*.flac"), multiple = true)
                    }
                    if (paths.isEmpty()) return@launch
                    voicePicked = withContext(Dispatchers.IO) {
                        com.eumeter.desktop.store.ImportOps.inspect(paths.map { java.io.File(it) })
                    }
                }
            },
            modifier = Modifier.handCursor(),
        ) { EuLabel("Import voice notes…") }
        Text(
            "Recordings from another app. Each one is shown with its time and length to " +
                "confirm or correct, with a note and tags if you like, before it joins the record.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        voiceNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        voicePicked?.let { picked ->
            VoiceImportDialog(
                picked = picked,
                knownTags = remember(store) { store.tags() },
                onCreateTag = { store.addTag(it) },
                onStart = { items ->
                    voicePicked = null
                    voiceNote = "Importing…"
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching { com.eumeter.desktop.store.ImportOps.importVoice(store, items) }
                        }
                        voiceNote = r.fold(
                            { res ->
                                "Imported ${res.imported}" +
                                    (if (res.alreadyHere > 0) " · ${res.alreadyHere} already here" else "") +
                                    (if (res.notCopied.isNotEmpty()) " · could not copy: ${res.notCopied.joinToString()}" else "")
                            },
                            { "Import failed: ${it.message}" },
                        )
                    }
                },
                onDismiss = { voicePicked = null },
            )
        }
        }
        },
        EuSettingsGroup(
            "folder", "Folder and record", "The folder your record is written to, its counts, this writer.", Icons.Outlined.Folder,
            listOfNotNull(
                EuSetting("Folder", "record files location change folder refresh now last read saved"),
                EuSetting("Record", "counts tables rows"),
                EuSetting("writer id", "journal stamped edits"),
            ),
        ) {
        EuSettingAnchor("Folder") {
        Text("Folder", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        Text(store.folder.absolutePath, style = MaterialTheme.typography.bodyMedium)
        // Sync times live HERE, not in the top strip: when a sync has worked
        // there is nothing to announce, and the times only matter on the
        // occasions you come looking. Same placement as the phone.
        Text(
            "last read ${showAt(store.lastLoadedAt, null, "HH:mm:ss")}" +
                (if (store.lastSavedAt > 0) "  ·  last saved ${showAt(store.lastSavedAt, null, "HH:mm:ss")}" else ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Say what IS true: only claim eusync is carrying the record when its
        // registry actually has a record entry — never imply setup that hasn't
        // happened (the two apps' stories must agree).
        // RE-CHECKED every few seconds while the screen is open: setting
        // eusync up for the first time happens with this window sitting
        // right here, and a remembered "not there" stayed wrong until the
        // screen was reopened (Jim).
        fun carryingNow(): Boolean = runCatching {
            val f = java.io.File(
                System.getenv("XDG_CONFIG_HOME")
                    ?: (System.getProperty("user.home") + "/.config"),
                "eusync/rooms.json",
            )
            f.isFile && org.json.JSONArray(f.readText()).let { arr ->
                (0 until arr.length()).any {
                    arr.getJSONObject(it).optString("kind") == "main"
                }
            }
        }.getOrDefault(false)
        val eusyncCarrying by androidx.compose.runtime.produceState(carryingNow()) {
            while (true) {
                kotlinx.coroutines.delay(3_000)
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { carryingNow() }
            }
        }
        val eusyncInstalled by androidx.compose.runtime.produceState(
            java.io.File("/opt/eusync/bin/eusync").exists(),
        ) {
            while (true) {
                kotlinx.coroutines.delay(3_000)
                value = java.io.File("/opt/eusync/bin/eusync").exists()
            }
        }
        Text(
            when {
                eusyncCarrying ->
                    "eumeter writes your record here and never touches the " +
                        "network — the eusync companion (in your tray) carries it " +
                        "onward, picking up changes moments after you save."
                eusyncInstalled ->
                    "eumeter writes your record here and never touches the " +
                        "network. Right now it stays on this computer only — open " +
                        "eusync (the paper-plane tray app) to set up where it's " +
                        "carried. Any other channel (Syncthing, rclone) works on " +
                        "this folder too."
                else ->
                    // Affirm the choice; never "install eusync" as the cure
                    // (Jim, 2026-09-01: local-only is first-class).
                    "eumeter writes your record here and never touches the " +
                        "network. It stays on this computer only, which is " +
                        "fully supported; any channel you like (Syncthing, " +
                        "rclone, the optional eusync companion) can carry this " +
                        "folder."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row {
            TextButton(onClick = onRelink) { EuLabel("Change folder") }
            Spacer(Modifier.width(12.dp))
            FilledTonalButton(onClick = {
                scope.launch { withContext(Dispatchers.IO) { store.load() } }
            }) { EuLabel("Refresh now") }
        }
        }
        EuSettingAnchor("Record") {
        Spacer(Modifier.height(24.dp))
        Text("Record", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        store.counts().filterValues { it > 0 }.forEach { (table, n) ->
            Text("$table: $n", style = MaterialTheme.typography.bodySmall)
        }
        if (store.uidlessRows > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                "${store.uidlessRows} rows in the folder predate the sync upgrade and are " +
                    "hidden here. Run one backup on the phone with the current app — " +
                    "they gain identities and appear.",
                style = MaterialTheme.typography.bodySmall,
                color = WarmError,
            )
        }
        }
        gap()
        EuSettingAnchor("writer id") {
        Text("writer id: ${store.writerId}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "Edits made here are stamped with this id, appended to this device's " +
                "own journal in journal/, and merged into data.json — the phone " +
                "pulls them in on its next backup run, and its changes arrive here " +
                "the same way. Nothing is ever deleted from the folder by this app.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        }
        },
        EuSettingsGroup(
            "computer", "This computer", "This device's names, starting at login, keyboard shortcuts.", Icons.Outlined.Computer,
            listOfNotNull(
                EuSetting("This device", "device name your name shown in shared rooms"),
                EuSetting("Startup", "open eumeter at login start eusync alongside build"),
                EuSetting("Keyboard shortcuts", "keys hotkeys ctrl"),
            ),
        ) {
        EuSettingAnchor("This device") {
        Text("This device", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        if (com.eumeter.desktop.store.EusyncIdentity.exists()) {
            Text(
                "Names are managed in eusync (Settings → Names & identity) — " +
                    "along with a separate name for each shared room. Edits " +
                    "here still work; the newer save wins.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
        }
        var nameDraft by remember { mutableStateOf(store.deviceName) }
        com.eumeter.look.EuOutlinedTextField(
            value = nameDraft,
            onValueChange = { nameDraft = it },
            label = { Text("Device name (shown on other devices)") },
            singleLine = true,
            trailingIcon = {
                if (nameDraft.trim() != store.deviceName && nameDraft.isNotBlank()) {
                    TextButton(onClick = {
                        val name = nameDraft.trim()
                        val stamp = SyncStamp.now()
                        Prefs.setDeviceName(name, stamp)
                        store.deviceName = name
                        store.deviceNameStamp = stamp
                        store.save()
                    }) { EuLabel("Save") }
                }
            },
        )
        Spacer(Modifier.height(8.dp))
        // The PERSON, distinct from the device — shown as the recorder of
        // edits in shared rooms ("Jim · desktop").
        var userNameDraft by remember { mutableStateOf(store.userName) }
        com.eumeter.look.EuOutlinedTextField(
            value = userNameDraft,
            onValueChange = { userNameDraft = it },
            label = { Text("Your name (shown in shared rooms)") },
            singleLine = true,
            trailingIcon = {
                if (userNameDraft.trim() != store.userName) {
                    TextButton(onClick = {
                        val name = userNameDraft.trim()
                        val stamp = SyncStamp.now()
                        Prefs.setUserName(name, stamp)
                        store.userName = name
                        store.userNameStamp = stamp
                        store.save()
                    }) { EuLabel("Save") }
                }
            },
        )
        Spacer(Modifier.height(8.dp))
        }
        gap()
        EuSettingAnchor("Startup") {
        Text("Startup", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        var openAtLogin by remember { mutableStateOf(com.eumeter.desktop.EumeterAutostart.isEnabled()) }
        EuSwitchRow(
            "Open eumeter at login",
            openAtLogin,
            onChange = { on ->
                    com.eumeter.desktop.EumeterAutostart.set(on)
                    openAtLogin = com.eumeter.desktop.EumeterAutostart.isEnabled()
                },
            modifier = Modifier.handCursor(),
            about = if (com.eumeter.desktop.EumeterAutostart.installed())
                        "Opens this app when you log in."
                    else "Takes effect once eumeter is installed (the deb).",
        )
        var launchEusync by remember { mutableStateOf(Prefs.launchEusync()) }
        // Names eusync, so only where eusync is installed.
        if (EusyncCall.installed()) EuSwitchRow(
            "Start eusync alongside eumeter",
            launchEusync,
            onChange = { on -> Prefs.setLaunchEusync(on); launchEusync = on },
            modifier = Modifier.handCursor(),
            about = "Brings the eusync tray up (hidden) whenever eumeter starts — " +
                        "shared rooms stay carried without thinking about it.",
        )
        Spacer(Modifier.height(8.dp))
        // WHAT IS RUNNING — so "did the new build go in?" has an answer
        // on screen, not a guess (Jim, 2026-09-23).
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text("eumeter desktop " + BuildStamp.text, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        }
        gap()
        EuSettingAnchor("Keyboard shortcuts") {
        // ── Keyboard shortcuts — findable, not memorised (Jim) ─────────
        var shortcutsOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        TextButton(
            onClick = { shortcutsOpen = !shortcutsOpen },
            modifier = Modifier.handCursor(),
        ) {
            EuLabel("Keyboard shortcuts"); Spacer(Modifier.width(6.dp))
            Icon(if (shortcutsOpen) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        if (shortcutsOpen) {
            ShortcutRow("Ctrl+T / Ctrl+W", "new tab / close tab")
            ShortcutRow("Ctrl+Shift+T", "reopen the tab closed last, where it was")
            ShortcutRow("Ctrl+Tab / Ctrl+Shift+Tab", "next / previous tab")
            ShortcutRow("Ctrl+1 \u2026 Ctrl+9, Ctrl+0", "jump to a screen, in order")
            ShortcutRow("Ctrl+PageDown / Ctrl+PageUp", "next / previous screen")
            ShortcutRow("Alt+\u2190", "back")
            ShortcutRow("Esc", "close the open dialog / step back")
            ShortcutRow("Ctrl+F", "find in the open note, or this screen's search (F3: next match)")
            ShortcutRow("F5 or Ctrl+R", "reload the record from the folder")
            ShortcutRow("\u2191 \u2193", "scroll the home grid")
            ShortcutRow("PageUp / PageDown", "previous / next home page")
            ShortcutRow("Home / End", "first / last home page")
            ShortcutRow("Ctrl+Enter", "capture from a text field")
            Spacer(Modifier.height(10.dp))
        }
        Spacer(Modifier.height(24.dp))
        Text("Keyboard shortcuts", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        listOf(
            "Ctrl+1…9, Ctrl+0" to "switch section",
            "Ctrl+PageUp / PageDown" to "previous / next section",
            "Alt+Left" to "back to where you came from",
            "Ctrl+R  ·  F5" to "refresh from the folder",
            "Ctrl+Enter" to "capture (quick note, pulse)",
            "Ctrl+S" to "save a standing-note version",
        ).forEach { (keys, what) ->
            Row(Modifier.padding(vertical = 2.dp)) {
                Text(keys, style = MaterialTheme.typography.bodySmall,
                    color = GoldBright, modifier = Modifier.width(190.dp))
                Text(what, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        }
        },
        EuSettingsGroup(
            "sync", "Sync", "eumeter's side of eusync: what the sync button asks for, sync now, open eusync.", Icons.Outlined.Sync,
            listOfNotNull(
                EuSetting("Sync", "eusync quick sync full check now open eusync carriers backup"),
            ),
        ) {
        EuSettingAnchor("Sync") {
        // ── eusync LAST (the phone's rule): findable at the bottom of
        // Settings, never pushed — local-only is a first-class way to use it.
        Spacer(Modifier.height(24.dp))
        // ── The sync button ──────────────────────────────────────────────
        // NO SCHEDULE HERE, deliberately. All sync and backup is eusync's,
        // through and through (Jim): it runs its own timer and it is the
        // app that knows about carriers, rooms and endpoints. eumeter keeps
        // exactly one convenience control — the circle at the top — and the
        // only thing it needs to be told is which of the two speeds it
        // means.
        Text("Sync", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        Text(
            "eumeter records; eusync carries. Your record is written here as " +
                "you use the app, and eusync picks it up on its own schedule " +
                "— set that in eusync. This chooses what the sync button at " +
                "the top of the window asks for.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        var syncMode by remember { mutableStateOf(Prefs.syncMode()) }
        listOf(
            "quick" to ("Quick sync" to
                "Exchanges just what changed recently — a few seconds."),
            "full" to ("Full check" to
                "Compares every file here and in the folder. Use it when you want to " +
                    "be certain nothing is missing."),
        ).forEach { (value, text) ->
            val (label, blurb) = text
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.Top,
                modifier = Modifier.fillMaxWidth().handCursor()
                    .clickable { Prefs.setSyncMode(value); syncMode = value },
            ) {
                androidx.compose.material3.RadioButton(
                    selected = syncMode == value,
                    onClick = { Prefs.setSyncMode(value); syncMode = value },
                )
                Column(Modifier.padding(top = 12.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        blurb,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // BOTH SPEEDS, always reachable — whichever is the default, the
        // other is one click away. Same pair eusync itself offers.
        var syncSaid by remember { mutableStateOf<String?>(null) }
        Row {
            FilledTonalButton(onClick = {
                scope.launch {
                    syncSaid = withContext(Dispatchers.IO) {
                        runCatching { store.save() }
                        if (EusyncCall.requestSync(thorough = false, force = true)) {
                            kotlinx.coroutines.delay(1500)
                            runCatching { store.load() }
                            "asked eusync for a quick sync"
                        } else "eusync isn't installed — nothing was carried"
                    }
                }
            }) { EuLabel("Quick sync now") }
            Spacer(Modifier.width(12.dp))
            FilledTonalButton(onClick = {
                scope.launch {
                    syncSaid = withContext(Dispatchers.IO) {
                        runCatching { store.save() }
                        if (EusyncCall.requestSync(thorough = true)) {
                            kotlinx.coroutines.delay(1500)
                            runCatching { store.load() }
                            "asked eusync for a full check"
                        } else "eusync isn't installed — nothing was carried"
                    }
                }
            }) { EuLabel("Full check now") }
        }
        Spacer(Modifier.height(12.dp))
        // IS EUSYNC ACTUALLY THERE? Say so plainly.
        //
        // Everything above talks TO eusync, and eumeter never stated whether
        // anything was on the other end. A sync button that quietly does
        // nothing because the carrier was never installed is
        // indistinguishable from one that works.
        //
        // Recomputed while the screen is open rather than remembered once:
        // eusync can be started or quit while this window sits open, and a
        // cached answer would be the stalest thing on the screen. But ON
        // IO, POLLED — available() is a socket connect (400 ms bound), and
        // it ran inside composition, so every recomposition of Settings
        // (each keystroke in a field on it) waited on the network stack.
        val eusyncRunning by androidx.compose.runtime.produceState(false) {
            while (true) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { EusyncCall.available() }.getOrDefault(false)
                }
                kotlinx.coroutines.delay(3_000)
            }
        }
        Text(
            when {
                !EusyncCall.installed() && !eusyncRunning ->
                    "eusync isn't installed, so your record stays on this " +
                        "computer only. That is a fully supported way to use " +
                        "eumeter — everything you record is safe and private " +
                        "here. Add eusync whenever you want backup, other " +
                        "devices, or shared rooms."
                eusyncRunning ->
                    "eusync is running in your tray and carrying your record " +
                        "in the background."
                else ->
                    "eusync is installed but not running. The button below " +
                        "starts it; a sync from here starts it too, so you " +
                        "don't have to keep it open."
            },
            style = MaterialTheme.typography.bodySmall,
            // NEVER error-coloured: not having eusync is a valid choice
            // (Jim), not a fault to fix.
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        // STRAIGHT THERE. Everything about carriers, rooms, devices,
        // conflicts and the schedule lives in eusync, and until now eumeter
        // could only NAME it — the user had to go find a tray icon. One
        // button, and it works whether eusync is already in the tray (knock
        // on its socket to raise the window) or not running at all (launch
        // it).
        // Only where eusync is installed: a button that can only answer
        // "isn't installed" is a push, not a control.
        if (EusyncCall.installed()) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            FilledTonalButton(
                onClick = {
                    scope.launch {
                        syncSaid = withContext(Dispatchers.IO) {
                            if (EusyncCall.open()) null
                            else "eusync isn't installed on this computer"
                        }
                    }
                },
                modifier = Modifier.handCursor(),
            ) { EuLabel("Open eusync") }
            Spacer(Modifier.width(12.dp))
            Text(
                "Carriers, shared rooms, devices, conflicts and the sync " +
                    "schedule all live there.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Say what happened. A button that silently does nothing when eusync
        // is closed is the same failure as the old "Done with these".
        syncSaid?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        }
        },
    )
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e -> e.type == KeyEventType.KeyDown && e.key == Key.Escape && pages.back() },
    ) {
        Box(Modifier.fillMaxHeight().widthIn(max = 760.dp)) {
            EuSettingsPages(
                groups, pages, onBack = null,
                // ── What is recorded (docs/TRACKED.md; Jim, 2026-11-23): first in
                // Settings, as on the phone — every kind of data the family keeps or
                // sends, each with its real switch. It adds no setting of its own.
                lead = { com.eumeter.look.EuNavRow(com.eumeter.ui.tracked.Tracked.TITLE, onClick = { trackedOpen = true }, about = com.eumeter.ui.tracked.Tracked.ABOUT) },
                leadWords = com.eumeter.ui.tracked.Tracked.TITLE + " " + com.eumeter.ui.tracked.Tracked.ABOUT + " tracked data privacy",
            )
        }
    }
}

@Composable
private fun ShortcutRow(keys: String, does: String) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(
            keys,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(240.dp),
        )
        Text(
            does,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The confirm step for voice notes — the phone's, on the desktop: every
 * picked file, each with its time (typed, "yyyy-MM-dd HH:mm"), a note and
 * tags, and a box to leave it out. The list scrolls; Import and Cancel
 * stay in reach.
 */
@Composable
private fun VoiceImportDialog(
    picked: List<com.eumeter.desktop.store.ImportOps.Picked>,
    knownTags: List<String>,
    onCreateTag: (String) -> Unit,
    onStart: (List<com.eumeter.desktop.store.ImportOps.Item>) -> Unit,
    onDismiss: () -> Unit,
) {
    val fmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).apply { isLenient = false } }
    class VoiceRow(val p: com.eumeter.desktop.store.ImportOps.Picked) {
        var include by mutableStateOf(true)
        var whenText by mutableStateOf(fmt.format(java.util.Date(p.timestamp)))
        var note by mutableStateOf("")
        var tags by mutableStateOf("")
        fun at(): Long? = runCatching { fmt.parse(whenText.trim())?.time }.getOrNull()
    }
    val rows = remember(picked) { picked.map { VoiceRow(it) } }
    val chosen = rows.filter { it.include }
    val allTimed = chosen.all { it.at() != null }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import voice notes") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            ) {
                rows.forEach { r ->
                    Column {
                        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(checked = r.include, onCheckedChange = { r.include = it })
                            Column(Modifier.weight(1f)) {
                                Text(r.p.file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                                val s = r.p.durationMs / 1000
                                Text(
                                    (if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (r.include) {
                            com.eumeter.look.EuOutlinedTextField(
                                value = r.whenText, onValueChange = { r.whenText = it },
                                label = { Text("Recorded") },
                                supportingText = {
                                    Text(
                                        if (r.at() == null) "Use yyyy-MM-dd HH:mm" else when (r.p.source) {
                                            com.eumeter.desktop.store.ImportOps.TimeSource.FILE_NAME -> "from the file name"
                                            com.eumeter.desktop.store.ImportOps.TimeSource.FILE_NAME_DATE -> "day from the file name — check the time"
                                            com.eumeter.desktop.store.ImportOps.TimeSource.FILE_DATE -> "file date — check it"
                                        },
                                    )
                                },
                                isError = r.at() == null,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            com.eumeter.look.EuOutlinedTextField(
                                value = r.note, onValueChange = { r.note = it },
                                label = { Text("Note (optional)") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TagField(value = r.tags, onValueChange = { r.tags = it }, known = knownTags, onCreateTag = onCreateTag)
                        }
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.Button(
                enabled = chosen.isNotEmpty() && allTimed,
                onClick = {
                    onStart(chosen.map { r ->
                        com.eumeter.desktop.store.ImportOps.Item(
                            r.p.file, r.p.durationMs, r.at()!!,
                            r.note.trim().ifBlank { null }, r.tags.trim().ifBlank { null },
                        )
                    })
                },
            ) { EuLabel("Import ${chosen.size}") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

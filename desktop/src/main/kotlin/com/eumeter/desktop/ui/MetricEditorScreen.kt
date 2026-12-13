package com.eumeter.desktop.ui

import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import com.eumeter.look.EuLabel
import com.eumeter.look.euBarBleed
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import com.eumeter.look.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.isSingleReminder
import com.eumeter.ui.model.withSingleReminderNamed
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.time.AlarmScheduleFields
import com.eumeter.ui.time.SegmentedSelector
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.COLOUR_PRESETS
import com.eumeter.ui.util.parseColorOrDefault
import com.eumeter.ui.util.parseColorOrNull

// A PORT OF the phone's metric editor: CreateMetricScreen.kt (the create
// wrapper), MetricDetailScreen (ManageScreen.kt — the edit wrapper) and
// MetricTypeFields with every helper it calls (PeriodResetFields,
// NumericGoalFields, AlarmTypeFields, ReminderTypeFields,
// GoalPeriodExpander, ColourPickerRow, the "More options" tail). Same
// sections, same order, same strings, same progressive disclosure. The
// form is :ui-core's MetricForm, so the CONFIG written is identical; this
// file is only how it is drawn, and it is drawn the way the phone draws it.
//
// What could not be copied, and why:
//  - the swipe-down-to-cancel / swipe-down-to-save gestures (touch);
//  - the ring-sound library (Android's RingtoneManager — alarms ring on
//    the phone, so the sound is chosen there; the row here shows it);
//  - the hue ARC drag picker: the shared HueWheel stands in for the custom
//    colour, and there is no favourites pane (a phone-side store);
//  - "Day change time (global)" — the desktop has no such setting yet;
//  - the survey builder detour from the SURVEY type ("+ Create new survey"
//    is offered when the host passes a route to the Surveys tab).

/** The phone's InputType.description, word for word. */
internal fun typeDescription(type: PanelInputType): String = when (type) {
    PanelInputType.BOOLEAN         -> "A yes/no logged with a tap — habits, events, did-it-or-not checks."
    PanelInputType.NUMERIC,
    PanelInputType.INTEGER         -> "A number you enter, tap or slide — weight, minutes, reps, totals."
    PanelInputType.STRING          -> "Short free-text entries logged over time — one line per entry."
    PanelInputType.MULTIPLE_CHOICE -> "Pick one of your own predefined options each time you log."
    PanelInputType.SURVEY          -> "A multi-question form — each completion is one dated response."
    PanelInputType.SPACER          -> "A blank tile for visual spacing on the home grid — holds no data."
    PanelInputType.WIDGET          -> "A tile that does something on a device — flashlight, camera, an app, a website. Holds no data."
    PanelInputType.NOTE            -> "A living document you keep editing — pages, markdown, full history kept. An optional reset period logs and clears it each cycle (e.g. a daily diary)."
    PanelInputType.TODO            -> "A task list with markdown checkboxes. Tile colour follows completion; an optional reset period clears finished tasks each cycle — unchecked ones carry over, completed ones stay in history."
    PanelInputType.ROOM            -> "A separate homescreen you enter through this tile, with its own tiles and its own record. Sessions are optional per room \u2014 off unless you switch them on \u2014 and when on, starting one times the visit and makes it one data point (study or experiment data). Otherwise a room is simply somewhere to keep and record things."
    PanelInputType.DURATION        -> "How long something took, typed in. Every entry is a duration."
    PanelInputType.TIMER           -> "A countdown or a stopwatch. Tap to start the last length; tap the time to change it. A countdown rings like an alarm when it finishes. Every run is recorded, and can also be logged into a duration metric."
    PanelInputType.ALARM           -> "An alarm that rings on your schedule and records what happened: when it rang, when you turned it off, snoozes, and misses. Great for wake times and prompted check-ins."
    PanelInputType.REMINDER        -> "Gentle nudges as ordinary notifications — no ringing, your device's sound rules decide. One tile manages any number: one-offs (tap to arm), daily or weekly times, every-N-hours. Each firing is recorded, and whether you responded."
}

/** The phone's InputType.displayName. */
internal fun typeLabel(type: PanelInputType): String = when (type) {
    PanelInputType.BOOLEAN -> "Yes / No"
    PanelInputType.NUMERIC, PanelInputType.INTEGER -> "Number"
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

private val PanelInputType.isNoteLike: Boolean get() = this == PanelInputType.NOTE || this == PanelInputType.TODO

/** The phone's CreateMetricUiState.withTypeDefaults, on the shared form. */
internal fun MetricForm.withTypeDefaults(): MetricForm = when (inputType) {
    // NO COERCION for BOOLEAN — until-changed with no reset is the
    // canonical persistent boolean and stands exactly as configured.
    PanelInputType.BOOLEAN -> this
    PanelInputType.NUMERIC, PanelInputType.INTEGER ->
        copy(resetMode = if (resetMode == "none") "fixed" else resetMode)
    // Standing notes are always editable; reset defaults to never.
    PanelInputType.NOTE -> copy(editLockMode = "ALWAYS_EDITABLE", resetMode = "none")
    PanelInputType.TODO -> copy(editLockMode = "ALWAYS_EDITABLE", resetMode = "none", noteColourMode = "checkProgress")
    // Durations add up per period by default; no clocks until opted in.
    PanelInputType.DURATION ->
        copy(accumulate = true, resetMode = if (resetMode == "none") "fixed" else resetMode)
    // An alarm opens as one quiet time field, empty — nothing filled in.
    PanelInputType.ALARM -> copy(alarmItems = alarmItems.ifEmpty { listOf(AlarmEditItem(type = "none")) })
    // Reminders likewise start with one item ready to fill in.
    PanelInputType.REMINDER -> copy(reminderItems = reminderItems.ifEmpty { listOf(com.eumeter.ui.util.ReminderEditItem()) })
    else -> this
}

/** The phone's "New …" title per menu door. */
private fun newTitleFor(lockedType: PanelInputType?): String = when (lockedType) {
    PanelInputType.ROOM     -> "New room"
    PanelInputType.NOTE     -> "New standing note"
    PanelInputType.TODO     -> "New to-do list"
    PanelInputType.ALARM    -> "New alarm"
    PanelInputType.TIMER    -> "New timer"
    PanelInputType.REMINDER -> "New reminder"
    PanelInputType.SPACER   -> "New spacer"
    else                    -> "New metric"
}

/**
 * The metric editor — create and edit, the phone's two wrappers around the
 * one set of fields.
 *
 * [lockedType]: the type DECIDED BY THE ADD MENU (standing note / to-do /
 * alarm / reminder / spacer). When set, the form opens already being that
 * thing: no type picker, the title names it. [hasEntries] locks the type
 * on edit exactly as the phone does (text-family types stay switchable).
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MetricEditorScreen(
    store: DesktopStore,
    form: MetricForm,
    onFormChange: (MetricForm) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    isNew: Boolean,
    lockedType: PanelInputType? = null,
    /** Creating INTO a compound panel — the save button says so. */
    intoCompound: Boolean = false,
    /** Edit: whether the metric already has entries (locks the type). */
    hasEntries: Boolean = false,
    /** Edit: "View data →" when there is data to see. */
    onViewData: (() -> Unit)? = null,
    /** Edit: the metric's uid — an alarm, timer or reminder offers "In eutime" with it (the phone's editor does). */
    metricUid: String? = null,
    /** Create: the survey builder path for SURVEY metrics. */
    onCreateSurvey: (() -> Unit)? = null,
    /** Blocks the save with a message (the phone's state.error). */
    error: String? = null,
) {
    val nameTaken = remember(form.name, store, isNew) {
        store.rows(com.eumeter.desktop.model.T.METRICS)
            .filter { it.isLive }
            .any { it.optString("name").equals(form.name.trim(), ignoreCase = true) }
    }
    val problem = error ?: when {
        // An alarm may go unnamed: it is called after its time at save.
        form.inputType != PanelInputType.SPACER && form.inputType != PanelInputType.ALARM &&
            form.inputType != PanelInputType.TIMER &&
            !form.isSingleReminder && form.name.isBlank() -> "Give the metric a name."
        isNew && nameTaken -> "You already have a metric called that."
        form.inputType == PanelInputType.ALARM -> com.eumeter.ui.util.alarmItemsProblem(form.alarmItems)
            ?: com.eumeter.ui.util.alarmSnoozeProblem(form.alarmSnooze)
        form.inputType == PanelInputType.TIMER ->
            com.eumeter.ui.time.timerFormProblem(form.timerMode, form.timerLength)
        form.inputType == PanelInputType.MULTIPLE_CHOICE &&
            form.multipleChoiceOptions.count { it.isNotBlank() } < 2 ->
            "A multiple-choice metric needs at least two options."
        // A single reminder may go wordless: it is called after its time at save.
        form.inputType == PanelInputType.REMINDER ->
            com.eumeter.ui.util.reminderItemsProblem(
                if (form.reminderMode == "manager") form.reminderItems
                else form.withSingleReminderNamed().reminderItems.take(1),
            )
        else -> null
    }
    // The phone shows its error after a save is attempted (state.error), not
    // while the form is still being filled — same here.
    var attempted by remember { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.euBarBleed().fillMaxWidth(),
            ) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = if (isNew) newTitleFor(lockedType) else "Edit metric",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(12.dp))

            // The desktop window is wide; the phone's form is a column. Keep
            // the column at phone-like width so the same layout reads the same.
            Column(Modifier.widthIn(max = 560.dp)) {

            // An alarm's name is optional and sits behind its "More"; a
            // single reminder is named by its own words.
            if (form.inputType != PanelInputType.SPACER && form.inputType != PanelInputType.ALARM &&
                form.inputType != PanelInputType.TIMER && !form.isSingleReminder
            ) {
                com.eumeter.look.EuOutlinedTextField(
                    value         = form.name,
                    onValueChange = { onFormChange(form.copy(name = it)) },
                    label         = { Text("Name") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                    isError       = attempted && form.name.isBlank(),
                )
                Spacer(Modifier.height(12.dp))
            }

            if (!isNew && hasEntries && onViewData != null) {
                // Jump straight to this metric's entries — the quickest route
                // from a home panel's edit view to its data.
                TextButton(onClick = onViewData) { EuLabel("View data"); Spacer(Modifier.width(6.dp)); Icon(Icons.AutoMirrored.Outlined.ArrowForwardIos, contentDescription = null, modifier = Modifier.size(14.dp)) }
                Spacer(Modifier.height(4.dp))
            }

            // EUTIME, when on this computer: the same alarm, timer or reminder in
            // eutime's home and editor (the phone's "In eutime"; the record and
            // the notifying stay eumeter's — eutime asks eumeter's door).
            if (!isNew && metricUid != null && form.inputType in EUTIME_TYPES && remember { eutimeHere() }) {
                TextButton(onClick = { openInEuclock(metricUid, form.name) }) {
                    EuLabel("In eutime"); Spacer(Modifier.width(6.dp)); Icon(Icons.AutoMirrored.Outlined.ArrowForwardIos, contentDescription = null, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.height(4.dp))
            }

            // ── Type ────────────────────────────────────────────────────────
            if (isNew) {
                // Hidden entirely when the add menu already decided the type.
                if (lockedType == null) {
                    Text(
                        text  = "Type",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement   = Arrangement.spacedBy(2.dp),
                        modifier              = Modifier.fillMaxWidth(),
                    ) {
                        listOf(
                            PanelInputType.BOOLEAN,
                            PanelInputType.NUMERIC,
                            PanelInputType.DURATION,
                            PanelInputType.STRING,
                            PanelInputType.MULTIPLE_CHOICE,
                            PanelInputType.SURVEY,
                        ).forEach { type ->
                            FilterChip(
                                selected = form.inputType == type,
                                onClick  = {
                                    // A tap on the already-selected chip must not
                                    // reapply switch-defaults over explicit settings.
                                    if (form.inputType != type) onFormChange(form.copy(inputType = type).withTypeDefaults())
                                },
                                label    = { EuLabel(typeLabel(type)) },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                // Plain-language guidance for the chosen type — always visible.
                Text(
                    text  = typeDescription(form.inputType),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                // Text-family types stay switchable even after entries exist;
                // everything else locks once data is collected.
                val textFamily = listOf(
                    PanelInputType.STRING, PanelInputType.MULTIPLE_CHOICE,
                    PanelInputType.NOTE, PanelInputType.TODO,
                )
                if (hasEntries && form.inputType in textFamily) {
                    var typeSwitchExpanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded         = typeSwitchExpanded,
                        onExpandedChange = { typeSwitchExpanded = it },
                    ) {
                        com.eumeter.look.EuOutlinedTextField(
                            value          = typeLabel(form.inputType),
                            onValueChange  = {},
                            readOnly       = true,
                            label          = { Text("Type") },
                            supportingText = { Text("Text-based types are interchangeable — your entries carry over, and the switch is recorded in this metric's history.") },
                            trailingIcon   = { ExposedDropdownMenuDefaults.TrailingIcon(typeSwitchExpanded) },
                            modifier       = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        )
                        ExposedDropdownMenu(
                            expanded         = typeSwitchExpanded,
                            onDismissRequest = { typeSwitchExpanded = false },
                        ) {
                            textFamily.forEach { type ->
                                com.eumeter.look.EuMenuItem(
                                    text    = { EuLabel(typeLabel(type)) },
                                    onClick = {
                                        if (form.inputType != type) onFormChange(form.copy(inputType = type).withTypeDefaults())
                                        typeSwitchExpanded = false
                                    },
                                )
                            }
                        }
                    }
                } else if (hasEntries) {
                    com.eumeter.look.EuOutlinedTextField(
                        value          = typeLabel(form.inputType),
                        onValueChange  = {},
                        readOnly       = true,
                        enabled        = false,
                        label          = { Text("Type") },
                        supportingText = { Text("This type can't be changed after data is collected — its storage differs from other types") },
                        modifier       = Modifier.fillMaxWidth(),
                    )
                } else {
                    var typeMenuExpanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded         = typeMenuExpanded,
                        onExpandedChange = { typeMenuExpanded = it },
                    ) {
                        com.eumeter.look.EuOutlinedTextField(
                            value         = typeLabel(form.inputType),
                            onValueChange = {},
                            readOnly      = true,
                            label         = { Text("Type") },
                            trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(typeMenuExpanded) },
                            modifier      = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        )
                        ExposedDropdownMenu(
                            expanded         = typeMenuExpanded,
                            onDismissRequest = { typeMenuExpanded = false },
                        ) {
                            // Rooms are folders on this device (Rooms screen),
                            // not a type a metric is edited into.
                            PanelInputType.entries
                                .filter { it != PanelInputType.INTEGER && it != PanelInputType.ROOM }
                                .forEach { type ->
                                    com.eumeter.look.EuMenuItem(
                                        text    = { EuLabel(typeLabel(type)) },
                                        onClick = {
                                            if (form.inputType != type) onFormChange(form.copy(inputType = type).withTypeDefaults())
                                            typeMenuExpanded = false
                                        },
                                    )
                                }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            MetricTypeFields(
                store          = store,
                form           = form,
                on             = onFormChange,
                onCreateSurvey = if (isNew) onCreateSurvey else null,
                metricUid      = if (isNew) null else metricUid,
            )

            if (attempted || error != null) problem?.let { err ->
                Spacer(Modifier.height(8.dp))
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            val hideShowValue = if (isNew) {
                form.inputType == PanelInputType.SPACER || form.inputType == PanelInputType.ALARM ||
                    form.inputType == PanelInputType.TIMER || form.inputType == PanelInputType.ROOM
            } else form.inputType == PanelInputType.ROOM
            if (!hideShowValue) {
                Spacer(Modifier.height(24.dp))
                Row(
                    modifier             = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment    = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        if (form.inputType.isNoteLike) "Show note preview" else "Show current value",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    EuSwitch(
                        checked         = form.showValue,
                        onCheckedChange = { onFormChange(form.copy(showValue = it)) },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            FilledTonalButton(
                onClick  = { if (problem == null) onSave() else attempted = true },
                modifier = Modifier.fillMaxWidth().handCursor(),
            ) {
                Text(
                    if (!isNew) "Save changes"
                    else if (intoCompound) "Add to compound tile"
                    else "Create metric & tile",
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(32.dp))
            } // width column
        }
    }
}

// ── The phone's MetricTypeFields ─────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MetricTypeFields(
    store: DesktopStore,
    form: MetricForm,
    on: (MetricForm) -> Unit,
    onCreateSurvey: (() -> Unit)?,
    /** Edit: the metric's uid, so its built goal can be judged on its own entries. */
    metricUid: String? = null,
) {
    fun up(block: MetricForm.() -> MetricForm) = on(form.block())
    // The room's colour, for every picker below, when this store IS a room.
    val roomHex = remember(store.roomUid) {
        if (!store.roomMode) null else store.rows(com.eumeter.desktop.model.T.ROOMS)
            .firstOrNull { it.optString("uid") == store.roomUid }
            ?.let { runCatching { org.json.JSONObject(it.optString("config").ifBlank { "{}" }).optString("bannerColorHex") }.getOrDefault("") }
            ?.takeIf { it.isNotBlank() }
    }

    // THE ORDER, in every type below: upstream first. A control whose value
    // decides which other controls exist, or what they offer, sits ABOVE them —
    // so "Entry" and the accumulate mode lead, and the period and goal they
    // shape follow. (Jim: "the order of settings should be thought through
    // more carefully in terms of what is more fundamental and/or affects
    // downstream things.") A new control goes where this puts it, not last.
    when (form.inputType) {
        PanelInputType.NUMERIC, PanelInputType.INTEGER -> {
            SegmentedSelector(
                label    = "Number mode",
                options  = listOf(false to "New entry", true to "Accumulate"),
                selected = form.accumulate,
                onSelect = { newAccumulate ->
                    up { copy(
                        accumulate  = newAccumulate,
                        // Events can't have rolling reset — snap to none if currently rolling
                        resetMode   = if (newAccumulate && resetMode == "rolling") "none" else resetMode,
                        // Tap is only offered while accumulating — fall back to free entry
                        entryMethod = if (!newAccumulate && entryMethod == "tap") "free" else entryMethod,
                    ) }
                },
            )
            if (!form.accumulate) {
                Spacer(Modifier.height(4.dp))
                SegmentedSelector(
                    label    = "Entry",
                    options  = listOf("until-changed" to "Until changed", "timestamped" to "Timestamped"),
                    selected = form.entryBehavior,
                    onSelect = { up { copy(entryBehavior = it) } },
                )
            }
            Spacer(Modifier.height(8.dp))
            com.eumeter.look.EuOutlinedTextField(
                value         = form.unit,
                onValueChange = { up { copy(unit = it) } },
                label         = { Text("Unit (optional, e.g. min, km)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            SegmentedSelector(
                label    = "Decimal values",
                options  = listOf(true to "Allow decimals", false to "Integers only"),
                selected = form.allowDecimals,
                onSelect = { up { copy(allowDecimals = it) } },
            )
            Spacer(Modifier.height(8.dp))
            val entryMethodOptions = if (form.accumulate) listOf("tap" to "Tap", "slider" to "Slider", "free" to "Free entry") else listOf("slider" to "Slider", "free" to "Free entry")
            SegmentedSelector(
                label    = "Entry method",
                options  = entryMethodOptions,
                selected = form.entryMethod,
                onSelect = { up { copy(entryMethod = it) } },
            )
            Spacer(Modifier.height(4.dp))
            if (form.entryMethod == "tap" && form.accumulate) {
                com.eumeter.look.EuOutlinedTextField(
                    value         = form.tapIncrement,
                    onValueChange = { up { copy(tapIncrement = it) } },
                    label         = { Text("Tap increment") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
            }
            if (form.entryMethod == "slider") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.eumeter.look.EuOutlinedTextField(
                        value         = form.sliderMin,
                        onValueChange = { up { copy(sliderMin = it) } },
                        label         = { Text("Slider min") },
                        singleLine    = true,
                        modifier      = Modifier.weight(1f),
                    )
                    com.eumeter.look.EuOutlinedTextField(
                        value         = form.sliderMax,
                        onValueChange = { up { copy(sliderMax = it) } },
                        label         = { Text("Slider max") },
                        singleLine    = true,
                        modifier      = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                // Slider scale: small unobtrusive dropdown — hidden from casual users
                var sliderScaleMenuOpen by remember { mutableStateOf(false) }
                Row(
                    modifier             = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment    = Alignment.CenterVertically,
                ) {
                    Text(
                        text  = "Scale:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    )
                    Spacer(Modifier.width(4.dp))
                    Box {
                        TextButton(
                            onClick        = { sliderScaleMenuOpen = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text  = if (form.sliderScale == "log") "Log" else "Linear",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        DropdownMenu(
                            expanded         = sliderScaleMenuOpen,
                            onDismissRequest = { sliderScaleMenuOpen = false },
                        ) {
                            com.eumeter.look.EuMenuItem(
                                text    = { EuLabel("Linear") },
                                onClick = { up { copy(sliderScale = "linear") }; sliderScaleMenuOpen = false },
                            )
                            com.eumeter.look.EuMenuItem(
                                text    = { EuLabel("Log") },
                                onClick = { up { copy(sliderScale = "log") }; sliderScaleMenuOpen = false },
                            )
                        }
                    }
                }
            }
            // Reset interval comes before the goal
            PeriodResetFields(form = form, on = on, allowRolling = !form.accumulate, isEvent = form.accumulate)
            Spacer(Modifier.height(8.dp))
            NumericGoalFields(form = form, on = on)
        }
        PanelInputType.DURATION -> {
            SegmentedSelector(
                label    = "Duration mode",
                options  = listOf(false to "New entry", true to "Accumulate"),
                selected = form.accumulate,
                onSelect = { newAccumulate ->
                    up { copy(
                        accumulate = newAccumulate,
                        resetMode  = if (newAccumulate && resetMode == "rolling") "none" else resetMode,
                    ) }
                },
            )
            Spacer(Modifier.height(8.dp))
            PeriodResetFields(form = form, on = on, allowRolling = !form.accumulate, isEvent = form.accumulate)
            Spacer(Modifier.height(8.dp))
            NumericGoalFields(form = form, on = on, valueLabel = "Target minutes")
        }

        PanelInputType.ALARM -> {
            AlarmTypeFields(form = form, on = on)
        }

        PanelInputType.REMINDER -> {
            ReminderTypeFields(form = form, on = on)
        }

        PanelInputType.TIMER -> {
            TimerTypeFields(form = form, on = on)
        }

        PanelInputType.BOOLEAN -> {
            Spacer(Modifier.height(4.dp))
            SegmentedSelector(
                label    = "Entry",
                options  = listOf("until-changed" to "Until changed", "timestamped" to "Timestamped"),
                selected = form.entryBehavior,
                onSelect = { newBehavior ->
                    up {
                        copy(
                            entryBehavior = newBehavior,
                            tapMode       = if (newBehavior != "timestamped" && tapMode == "split") "toggle" else tapMode,
                            boolGoalType  = when {
                                newBehavior != "timestamped" && boolGoalType == "count"   -> ""
                                newBehavior == "timestamped" && boolGoalType == "target" -> ""
                                else -> boolGoalType
                            },
                            // Events can't have rolling reset
                            resetMode     = if (newBehavior == "timestamped" && resetMode == "rolling") "none" else resetMode,
                        )
                    }
                },
            )
            Spacer(Modifier.height(4.dp))
            val boolIsEvent = form.entryBehavior == "timestamped"
            SegmentedSelector(
                label    = if (boolIsEvent) "Period" else "Resets",
                options  = if (boolIsEvent)
                               listOf("none" to "All time", "fixed" to "Fixed")
                           else
                               listOf("none" to "Never", "rolling" to "Rolling", "fixed" to "Fixed"),
                selected = form.resetMode,
                onSelect = { newMode ->
                    up {
                        copy(
                            resetMode    = newMode,
                            // Frequency goal requires a state with reset — clear if removing reset.
                            boolGoalType = if (newMode == "none" && boolGoalType == "frequency") "" else boolGoalType,
                        )
                    }
                },
            )
            val showOptionsPanel = form.resetMode != "none" || form.entryBehavior == "timestamped"
            if (showOptionsPanel) {
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(8.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text  = "Entry options",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (form.entryBehavior == "timestamped") {
                        SegmentedSelector(
                            label    = "Tap mode",
                            options  = listOf("toggle" to "Toggle", "split" to "Split"),
                            selected = form.tapMode,
                            onSelect = { up { copy(tapMode = it) } },
                        )
                        // In timestamped+toggle there is no prior state to flip, so each
                        // tap must represent a fixed value. Let the user choose what.
                        if (form.tapMode == "toggle") {
                            Spacer(Modifier.height(4.dp))
                            SegmentedSelector(
                                label    = "Tap means",
                                options  = listOf("true" to "Yes", "false" to "No"),
                                selected = form.tapMeans.ifBlank { "true" },
                                onSelect = { up { copy(tapMeans = it) } },
                            )
                        }
                    }
                    if (form.resetMode != "none") {
                        PeriodResetSubFields(form = form, on = on)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            if (form.goalExprJson != null) {
                // A built goal stands in for these fields (its row is below, with the way back).
            } else if (form.boolGoalType.isBlank()) {
                AddGoalButton {
                    up {
                        val first = if (entryBehavior == "timestamped") "count" else "target"
                        copy(
                            boolGoalType  = first,
                            boolGoalValue = if (first == "target" && boolGoalValue.isBlank()) "true" else boolGoalValue,
                            boolGoalCount = if (first == "count" && boolGoalCount.isBlank()) "1" else boolGoalCount,
                        )
                    }
                }
            } else {
            SegmentedSelector(
                label    = "Goal",
                options  = buildList {
                    add("" to "None")
                    // Target compares against a persistent current value — meaningless for timestamped (event) entries
                    if (form.entryBehavior != "timestamped") add("target" to "Target")
                    if (form.entryBehavior == "timestamped") add("count" to "Count")  // events: count occurrences
                    if (form.entryBehavior != "timestamped" && form.resetMode != "none") add("frequency" to "Frequency")  // states with reset
                },
                selected = form.boolGoalType,
                onSelect = { newType ->
                    up {
                        copy(
                            boolGoalType            = newType,
                            boolGoalValue           = if (newType == "target" && boolGoalValue.isBlank()) "true" else boolGoalValue,
                            boolGoalCount           = if (newType == "count" && boolGoalCount.isBlank()) "1" else boolGoalCount,
                            boolGoalFrequencyCount  = if (newType == "frequency" && boolGoalFrequencyCount.isBlank()) "1" else boolGoalFrequencyCount,
                            boolGoalFrequencyTarget = if (newType == "frequency" && boolGoalFrequencyTarget.isBlank()) "true" else boolGoalFrequencyTarget,
                        )
                    }
                },
            )
            }
            if (form.boolGoalType == "target") {
                SegmentedSelector(
                    label    = "Target value",
                    options  = listOf("true" to "Yes", "false" to "No"),
                    selected = form.boolGoalValue.ifBlank { "true" },
                    onSelect = { up { copy(boolGoalValue = it) } },
                )
            }
            if (form.boolGoalType == "count") {
                Spacer(Modifier.height(4.dp))
                com.eumeter.look.EuOutlinedTextField(
                    value         = form.boolGoalCount,
                    onValueChange = { up { copy(boolGoalCount = it) } },
                    label         = { Text("Times per period") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
            }
            if (form.boolGoalType == "frequency") {
                Spacer(Modifier.height(4.dp))
                com.eumeter.look.EuOutlinedTextField(
                    value         = form.boolGoalFrequencyCount,
                    onValueChange = { up { copy(boolGoalFrequencyCount = it) } },
                    label         = { Text("Qualifying periods") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                SegmentedSelector(
                    label    = "Condition",
                    options  = listOf("true" to "Yes", "false" to "No"),
                    selected = form.boolGoalFrequencyTarget.ifBlank { "true" },
                    onSelect = { up { copy(boolGoalFrequencyTarget = it) } },
                )
                Spacer(Modifier.height(4.dp))
            }
        }
        PanelInputType.MULTIPLE_CHOICE -> {
            Text("Options", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            var newOption by remember { mutableStateOf("") }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                form.multipleChoiceOptions.forEachIndexed { index, option ->
                    AssistChip(
                        onClick = {},
                        label = {
                            Text(
                                text = option,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.widthIn(max = 160.dp)
                            )
                        },
                        trailingIcon = {
                            IconButton(onClick = {
                                up { copy(multipleChoiceOptions = multipleChoiceOptions.toMutableList().also { it.removeAt(index) }) }
                            }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Remove option")
                            }
                        },
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                com.eumeter.look.EuOutlinedTextField(
                    value         = newOption,
                    onValueChange = { newOption = it },
                    label         = { Text("Add option") },
                    singleLine    = true,
                    modifier      = Modifier.weight(1f),
                )
                FilledTonalButton(
                    onClick  = {
                        if (newOption.isNotBlank()) {
                            up { copy(multipleChoiceOptions = multipleChoiceOptions + newOption.trim()) }
                            newOption = ""
                        }
                    },
                    enabled = newOption.isNotBlank(),
                    modifier = Modifier.align(Alignment.CenterVertically),
                ) { EuLabel("Add") }
            }
            Spacer(Modifier.height(8.dp))
            FilterChip(
                selected = form.allowFreeEntry,
                onClick  = { up { copy(allowFreeEntry = !allowFreeEntry) } },
                label    = { EuLabel("Allow free-text entry") },
            )
            Spacer(Modifier.height(8.dp))
            SegmentedSelector(
                label    = "Entry",
                options  = listOf("until-changed" to "Until changed", "timestamped" to "Timestamped"),
                selected = form.entryBehavior,
                onSelect = { up { copy(entryBehavior = it) } },
            )
            Spacer(Modifier.height(4.dp))
            PeriodResetFields(form = form, on = on, isEvent = form.entryBehavior == "timestamped")
            Spacer(Modifier.height(8.dp))
            if (form.goalExprJson != null) {
                // A built goal stands in for these fields (its row is below, with the way back).
            } else if (form.satisfactionCount.isBlank()) {
                AddGoalButton { up { copy(satisfactionCount = "1") } }
            } else {
                SegmentedSelector(
                    label    = "Goal",
                    options  = listOf("" to "None", "count" to "Count"),
                    selected = "count",
                    onSelect = { sel -> up { copy(satisfactionCount = if (sel == "count") satisfactionCount else "") } },
                )
            }
            if (form.satisfactionCount.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                com.eumeter.look.EuOutlinedTextField(
                    value         = form.satisfactionCount,
                    onValueChange = { up { copy(satisfactionCount = it) } },
                    label         = { Text("Goal: entries in period") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
        }
        PanelInputType.STRING -> {
            Spacer(Modifier.height(8.dp))
            SegmentedSelector(
                label    = "Entry",
                options  = listOf("until-changed" to "Until changed", "timestamped" to "Timestamped"),
                selected = form.entryBehavior,
                onSelect = { up { copy(entryBehavior = it) } },
            )
            Spacer(Modifier.height(4.dp))
            PeriodResetFields(form = form, on = on, isEvent = form.entryBehavior == "timestamped")
            Spacer(Modifier.height(8.dp))
            if (form.goalExprJson != null) {
                // A built goal stands in for these fields (its row is below, with the way back).
            } else if (form.satisfactionCount.isBlank()) {
                AddGoalButton { up { copy(satisfactionCount = "1") } }
            } else {
                SegmentedSelector(
                    label    = "Goal",
                    options  = listOf("" to "None", "count" to "Count"),
                    selected = "count",
                    onSelect = { sel -> up { copy(satisfactionCount = if (sel == "count") satisfactionCount else "") } },
                )
            }
            if (form.satisfactionCount.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                com.eumeter.look.EuOutlinedTextField(
                    value         = form.satisfactionCount,
                    onValueChange = { up { copy(satisfactionCount = it) } },
                    label         = { Text("Goal: entries in period") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
        }
        PanelInputType.SURVEY -> {
            Spacer(Modifier.height(8.dp))
            val rev by store.revision.collectAsState()
            val surveys = remember(rev) {
                store.rows(com.eumeter.desktop.model.T.SURVEYS).filter { it.isLive }
                    .map { it.optLong("id") to it.optString("title").ifBlank { "Survey" } }
                    // A–Z by title, case-insensitive — not the store's write order.
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.second })
            }
            if (onCreateSurvey != null) {
                // Create mode: pick an existing survey, or jump into the builder.
                var surveyMenuExpanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(
                    expanded         = surveyMenuExpanded,
                    onExpandedChange = { surveyMenuExpanded = it },
                ) {
                    com.eumeter.look.EuOutlinedTextField(
                        value         = surveys.firstOrNull { it.first == form.surveyId }?.second ?: "",
                        onValueChange = {},
                        readOnly      = true,
                        label         = { Text("Survey") },
                        placeholder   = { Text("Choose a survey") },
                        trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(surveyMenuExpanded) },
                        modifier      = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded         = surveyMenuExpanded,
                        onDismissRequest = { surveyMenuExpanded = false },
                    ) {
                        surveys.forEach { (id, title) ->
                            com.eumeter.look.EuMenuItem(
                                text    = { EuLabel(title) },
                                onClick = {
                                    up { copy(surveyId = id, name = name.ifBlank { title }) }
                                    surveyMenuExpanded = false
                                },
                            )
                        }
                    }
                }
                TextButton(onClick = onCreateSurvey) { EuLabel("+ Create new survey") }
            } else {
                // Edit mode: the questionnaire link is fixed at creation and
                // edited in the survey builder, not here.
                com.eumeter.look.EuOutlinedTextField(
                    value         = surveys.firstOrNull { it.first == form.surveyId }?.second
                        ?: if (form.surveyId > 0) "(deleted survey)" else "",
                    onValueChange = {},
                    readOnly      = true,
                    enabled       = false,
                    label         = { Text("Survey") },
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(8.dp))
            PeriodResetFields(form = form, on = on, isEvent = false)
            Spacer(Modifier.height(8.dp))
            // A built goal stands in for these fields (its row is below, with the way back).
            if (form.goalExprJson == null) {
            SegmentedSelector(
                label    = "Goal",
                options  = listOf("" to "None", "count" to "Completions"),
                selected = if (form.satisfactionCount.isNotBlank()) "count" else "",
                onSelect = { sel ->
                    up { copy(satisfactionCount = if (sel == "count") (if (satisfactionCount.isBlank()) "1" else satisfactionCount) else "") }
                },
            )
            if (form.satisfactionCount.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                com.eumeter.look.EuOutlinedTextField(
                    value         = form.satisfactionCount,
                    onValueChange = { up { copy(satisfactionCount = it) } },
                    label         = { Text("Goal: completions in period") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
            } // no built goal
        }
        PanelInputType.SPACER -> {
            // Spacer colour is handled in the shared colour section below.
        }
        PanelInputType.NOTE, PanelInputType.TODO -> {
            Text("Tile colour", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // A standing note makes NO assumptions about intent — no task
                // options. A to-do list's whole point is task-driven colour.
                val colourOptions =
                    if (form.inputType == PanelInputType.TODO) listOf(
                        "checkProgress" to "Task progress", "checkDone" to "Lit when all done",
                        "lit" to "Always lit", "unlit" to "Always unlit",
                    ) else listOf(
                        "auto" to "Auto", "length" to "By length",
                        "lit" to "Always lit", "unlit" to "Always unlit",
                    )
                colourOptions.forEach { (key, chipLabel) ->
                    FilterChip(
                        selected = form.noteColourMode == key,
                        onClick  = { up { copy(noteColourMode = key) } },
                        label    = { EuLabel(chipLabel) },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            when (form.noteColourMode) {
                "auto" -> Text(
                    text  = "Auto: unlit while empty, lit once it has content — a goal takes over when set.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
                "length" -> Text(
                    text  = "Illumination grows with how much is written this period — dim when empty, fully lit at the length you set below.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
                "checkDone" -> Text(
                    text  = "Task lists (\"- [ ]\") drive the colour: the tile goes bright the moment every box is ticked. No tasks in the note — behaves like Auto.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
                "checkProgress" -> Text(
                    text  = "Task lists (\"- [ ]\") drive the colour: illumination follows progress — 3 of 4 ticked is 75% lit. No tasks — behaves like Auto.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            if (form.noteColourMode == "length") {
                Spacer(Modifier.height(2.dp))
                val chars = form.noteLengthFull.toIntOrNull() ?: 500
                val minC = 50.0
                val maxC = 5000.0
                val pos = (kotlin.math.ln(chars.toDouble().coerceIn(minC, maxC) / minC) /
                    kotlin.math.ln(maxC / minC)).toFloat()
                Text(
                    text  = "Sensitivity · fully lit at ~$chars characters (≈${(chars / 6).coerceAtLeast(1)} words)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value         = 1f - pos,
                    onValueChange = { v ->
                        val c = (minC * Math.pow(maxC / minC, (1f - v).toDouble())).toInt()
                        up { copy(noteLengthFull = c.toString()) }
                    },
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
            if (form.noteColourMode in listOf("auto", "checkDone", "checkProgress")) {
                Spacer(Modifier.height(4.dp))
            }
            PeriodResetFields(form = form, on = on, allowRolling = true, showHelper = false)
            if (form.resetMode != "none") {
                Spacer(Modifier.height(2.dp))
                Text(
                    text  = if (form.resetMode == "rolling")
                        "If the note goes unedited for this long it submits itself: its content is logged to history and the note clears — the same as pressing Submit."
                    else
                        "At each boundary the note submits itself: its content is logged to history and the note clears — the same as pressing Submit.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (form.inputType == PanelInputType.TODO) {
                Spacer(Modifier.height(8.dp))
                Text("Completed tasks clear", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "reset" to "With reset", "daily" to "Daily", "weekly" to "Weekly",
                        "monthly" to "Monthly", "never" to "Never",
                    ).forEach { (key, chipLabel) ->
                        FilterChip(
                            selected = form.todoCleanup == key,
                            onClick  = { up { copy(todoCleanup = key) } },
                            label    = { EuLabel(chipLabel) },
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text  = when (form.todoCleanup) {
                        "never" -> "Finished tasks stay on the list until you remove them — nothing sweeps them out, resets included."
                        "reset" -> "Finished tasks sweep out when the list's reset period passes (unchecked tasks always carry over)."
                        else    -> "Beyond any reset: finished tasks sweep themselves out on this cadence. Unchecked tasks always stay, and everything remains in history."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        else -> {}
    }

    // Spacer type: show only a colour picker and nothing else.
    if (form.inputType == PanelInputType.SPACER) {
        Spacer(Modifier.height(12.dp))
        Text("Spacer colour", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        ColourPickerRow(
            selectedHex = form.completeColorHex.ifBlank { null },
            onSelectHex = { hex -> up { copy(completeColorHex = hex ?: "") } },
            roomHex     = roomHex,
        )
        return
    }
    // A WIDGET holds no data and has ONE colour (Jim, 2026-10-28) — what
    // it opens and how it shows live in its panel's settings.
    if (form.inputType == PanelInputType.WIDGET) {
        Spacer(Modifier.height(12.dp))
        Text("Tile colour", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        ColourPickerRow(
            selectedHex = form.completeColorHex.ifBlank { null },
            onSelectHex = { hex -> up { copy(completeColorHex = hex ?: "") } },
            roomHex     = roomHex,
        )
        return
    }
    if (form.inputType == PanelInputType.ROOM) return

    // ── Goal period expander ─────────────────────────────────────────────────
    val hasGoal = when (form.inputType) {
        PanelInputType.NUMERIC, PanelInputType.INTEGER, PanelInputType.DURATION ->
            form.numericGoalType in setOf("count", "threshold")
        PanelInputType.BOOLEAN -> form.boolGoalType != ""
        PanelInputType.STRING, PanelInputType.MULTIPLE_CHOICE, PanelInputType.SURVEY ->
            form.satisfactionCount.isNotBlank()
        else -> false
    }
    val isEvent = when (form.inputType) {
        PanelInputType.NUMERIC, PanelInputType.INTEGER, PanelInputType.DURATION -> form.accumulate
        else -> form.entryBehavior == "timestamped"
    }
    if (hasGoal && form.goalExprJson == null) {
        GoalPeriodExpander(form = form, on = on, isEvent = isEvent)
    }

    // ── The built goal (docs/GOAL_LOGIC_SPEC.md Part 10.9) ───────────────────
    // With one, this row is the goal in a sentence and "Edit goal…", and the
    // simple fields above step aside; without one it is a quiet "Build a
    // goal…" under them. Judged on the metric's own entries when it has any.
    val goalData = remember(metricUid, store) { metricUid?.let { HomeAdapter(store).metricWithEntries(it) } }
    com.eumeter.ui.goal.MetricGoalField(
        form     = form,
        onGoal   = { g -> up { copy(goalExprJson = g) } },
        metricId = goalData?.first?.id ?: 0L,
        entries  = goalData?.second,
    )

    Spacer(Modifier.height(12.dp))

    // ── Shared fields for all types — collapsed behind one reveal so the
    //    create form leads with what's essential. Anything already customised
    //    opens expanded (editing must never hide existing configuration). ──
    var showMoreOptions by remember {
        mutableStateOf(
            form.displayName.isNotBlank() || form.description.isNotBlank() ||
            form.tags.isNotBlank() || form.incompleteColorHex.isNotBlank() ||
            form.completeColorHex.isNotBlank() || form.exportAsFile,
        )
    }
    Spacer(Modifier.height(4.dp))
    if (!showMoreOptions) {
        TextButton(onClick = { showMoreOptions = true }) {
            EuLabel("More: label, colours, tags, locking…")
        }
    }
    if (showMoreOptions) {
    var showDisplayName by remember { mutableStateOf(form.displayName.isNotBlank()) }
    LaunchedEffect(form.displayName) {
        if (form.displayName.isNotBlank()) showDisplayName = true
    }
    if (!showDisplayName) {
        TextButton(onClick = { showDisplayName = true }) { EuLabel("+ Home screen label") }
    } else {
        com.eumeter.look.EuOutlinedTextField(
            value         = form.displayName,
            onValueChange = { up { copy(displayName = it) } },
            label         = { Text("Home screen label") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
    }

    var showDescription by remember { mutableStateOf(form.description.isNotBlank()) }
    if (!showDescription) {
        TextButton(onClick = { showDescription = true }) { EuLabel("+ Description") }
    } else {
        com.eumeter.look.EuOutlinedTextField(
            value         = form.description,
            onValueChange = { up { copy(description = it) } },
            label         = { Text("Description") },
            singleLine    = false,
            maxLines      = 3,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
    }

    var showTags by remember { mutableStateOf(form.tags.isNotBlank()) }
    if (!showTags) {
        TextButton(onClick = { showTags = true }) { EuLabel("+ Tags") }
    } else {
        // Keyed on the store revision so a tag created from the "+ tag"
        // field is offered as a chip immediately.
        val tagRev by store.revision.collectAsState()
        TagField(
            value = form.tags,
            onValueChange = { up { copy(tags = it) } },
            known = remember(store, tagRev) { store.tags() },
            onCreateTag = { store.addTag(it) },
        )
        Spacer(Modifier.height(8.dp))
    }

    // ── Complete colour (always visible — defaults to amber) ─────────────
    Text("Complete colour", style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    ColourPickerRow(
        selectedHex = form.completeColorHex.ifBlank { null },
        onSelectHex = { hex -> up { copy(completeColorHex = hex ?: "") } },
        roomHex     = roomHex,
    )
    Spacer(Modifier.height(8.dp))

    // ── Incomplete colour (opt-in — defaults to warm grey) ───────────────
    var showIncompleteColour by remember { mutableStateOf(form.incompleteColorHex.isNotBlank()) }
    if (!showIncompleteColour) {
        TextButton(onClick = { showIncompleteColour = true }) { EuLabel("+ add custom incomplete colour") }
    } else {
        Row(
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier              = Modifier.fillMaxWidth(),
        ) {
            Text("Incomplete colour", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { up { copy(incompleteColorHex = "") }; showIncompleteColour = false }) {
                EuLabel("Remove")
            }
        }
        ColourPickerRow(
            selectedHex = form.incompleteColorHex.ifBlank { null },
            onSelectHex = { hex -> up { copy(incompleteColorHex = hex ?: "") } },
            roomHex     = roomHex,
        )
        Spacer(Modifier.height(8.dp))
    }
    // ── Tile look: colour and/or bar, and what each follows ──────────────
    if (com.eumeter.ui.panel.tileLookApplies(form.inputType)) {
        com.eumeter.ui.panel.TileLookEditor(
            channels        = form.tileChannels,
            onChange        = { ch -> up { copy(tileChannels = ch) } },
            completeColor   = com.eumeter.ui.util.parseColorOrDefault(form.completeColorHex.ifBlank { null }, com.eumeter.ui.theme.AmberGlow),
            incompleteColor = com.eumeter.ui.util.parseColorOrDefault(form.incompleteColorHex.ifBlank { null }, com.eumeter.ui.theme.TileGround.unlit),
            name            = form.displayName.ifBlank { form.name },
            unit            = form.unit,
            valueRange      = form.sliderMin.toDoubleOrNull()?.let { lo -> form.sliderMax.toDoubleOrNull()?.let { hi -> lo to hi } },
            goalOwner       = remember(form) { com.eumeter.ui.goal.goalOwnerOfForm(form, goalData?.first?.id ?: 0L) },
        )
    }
    // Standing notes are always editable — the edit-lock choice is hidden.
    if (!form.inputType.isNoteLike) {
        SegmentedSelector(
            label    = "Edit lock",
            options  = listOf(
                "GRACE_WINDOW"    to "Grace window",
                "ALWAYS_EDITABLE" to "Always editable",
            ),
            selected = form.editLockMode,
            onSelect = { up { copy(editLockMode = it) } },
        )
        if (form.editLockMode == "GRACE_WINDOW") {
            com.eumeter.look.EuOutlinedTextField(
                value         = form.editGraceMinutes,
                onValueChange = { up { copy(editGraceMinutes = it) } },
                label         = { Text("Grace window (minutes)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
        }
    }

    // ── Readable file in backup ──────────────────────────────────────────
    if (form.inputType != PanelInputType.SPACER && !form.inputType.isNoteLike) {
        Spacer(Modifier.height(12.dp))
        Row(
            modifier              = Modifier.fillMaxWidth(),
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Readable file in backup", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(
                    "Writes this metric's history as a plain text file alongside data.json.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            EuSwitch(
                checked         = form.exportAsFile,
                onCheckedChange = { up { copy(exportAsFile = it) } },
            )
        }
    }
    } // end More options
}

// ── NumericGoalFields ────────────────────────────────────────────────────────

@Composable
private fun AddGoalButton(onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
        Text(
            text  = "+ Add goal",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NumericGoalFields(
    form: MetricForm,
    on: (MetricForm) -> Unit,
    valueLabel: String = "Target value",
) {
    fun up(block: MetricForm.() -> MetricForm) = on(form.block())
    // A built goal stands in for these fields (its row is further down, with the way back).
    if (form.goalExprJson != null) return
    if (form.numericGoalType == "none") {
        AddGoalButton { up { copy(numericGoalType = "threshold") } }
        return
    }
    SegmentedSelector(
        label    = "Goal",
        options  = listOf(
            "none"      to "None",
            "count"     to "Count",
            "threshold" to "Threshold",
            "record"    to "Record",
        ),
        selected = form.numericGoalType,
        onSelect = { up { copy(numericGoalType = it) } },
    )
    if (form.numericGoalType == "threshold") {
        SegmentedSelector(
            label    = "Measure",
            options  = listOf("latest" to "Latest entry", "total" to "Period total"),
            selected = form.numericGoalSubtype,
            onSelect = { up { copy(numericGoalSubtype = it) } },
        )
    }
    if (form.numericGoalType == "record") {
        SegmentedSelector(
            label    = "Record",
            options  = listOf("high" to "Highest", "low" to "Lowest"),
            selected = form.numericGoalSubtype,
            onSelect = { up { copy(numericGoalSubtype = it) } },
        )
    }
    if (form.numericGoalType in setOf("count", "threshold")) {
        Spacer(Modifier.height(4.dp))
        com.eumeter.look.EuOutlinedTextField(
            value         = form.goalValue,
            onValueChange = { up { copy(goalValue = it) } },
            label         = { Text(if (form.numericGoalType == "count") "Target entries" else valueLabel) },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
    }
    if (form.numericGoalType == "threshold") {
        SegmentedSelector(
            label    = "Direction",
            options  = listOf("over" to "Over", "under" to "Under"),
            selected = form.goalDirection,
            onSelect = { up { copy(goalDirection = it) } },
        )
    }
    Spacer(Modifier.height(8.dp))
}

// ── ReminderTypeFields ───────────────────────────────────────────────────────

@Composable
private fun ReminderTypeFields(form: MetricForm, on: (MetricForm) -> Unit) {
    fun up(block: MetricForm.() -> MetricForm) = on(form.block())
    Spacer(Modifier.height(4.dp))
    Text(
        text  = "Notifications only — never rings. Your device's sound and " +
            "Do-Not-Disturb rules decide how each one arrives.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    // BOTH kinds are valid: ONE reminder (the panel is it — a one-off or a
    // cycle, tap to arm) or a MANAGER (a set behind one door, tap to open).
    val single = form.reminderMode != "manager"
    SegmentedSelector(
        label    = "Kind",
        options  = listOf("single" to "Single reminder", "manager" to "Reminder manager"),
        selected = if (single) "single" else "manager",
        // A SINGLE reminder needs its one item (the panel IS it); a manager
        // starts as an empty list — nothing is force-fed (Jim).
        onSelect = { up { copy(reminderMode = it, reminderItems = if (it == "single") reminderItems.ifEmpty { listOf(com.eumeter.ui.util.ReminderEditItem()) } else reminderItems) } },
    )
    Text(
        text  = if (single) "The tile is this one reminder — tap it to arm or disarm; long-press to edit."
                else "The tile is the door to a set — tap it to open the manager and add, edit or arm each reminder.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
    )
    Spacer(Modifier.height(8.dp))
    // SETTINGS ARE NOT THE MANAGER (Jim, 2026-09-23): a manager's set is
    // added, edited and armed in the manager the panel opens — these are
    // the panel's settings, like every other metric's. Only a SINGLE
    // reminder, which has no manager, is edited here.
    val shown = if (single) form.reminderItems.take(1) else emptyList()
    shown.forEachIndexed { index, item ->
        fun updateItem(block: com.eumeter.ui.util.ReminderEditItem.() -> com.eumeter.ui.util.ReminderEditItem) {
            up {
                if (reminderItems.getOrNull(index) == null) this
                else copy(reminderItems = reminderItems.toMutableList().also { it[index] = it[index].block() })
            }
        }
        // ONE THING, ONE FIELD (Jim, 2026-10-01: "why need a name and
        // reminder name, it's just one"): the words are the message and the
        // panel's name; left empty, it is called after its time. The
        // switch lives on the panel — a tap arms it — not here.
        com.eumeter.look.EuOutlinedTextField(
            value         = item.text,
            onValueChange = { v -> updateItem { copy(text = v) } },
            label         = { Text("Reminder") },
            placeholder   = { Text("Optional — the time names it otherwise") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        // Main time plus any extra times for the same text — the shared editor.
        com.eumeter.ui.reminder.ReminderTimesFields(item = item, verb = "reminds") { block ->
            updateItem { block() }
        }
        // ONCE IT HAS PASSED, THE PANEL GOES — a one-off that has fired,
        // with nothing coming up, takes its panel with it; the firing stays
        // in the record. Always in view (Jim, 2026-10-02: "should be
        // shown automatically, not only if you hit More").
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Remove the tile once it has passed",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            EuSwitch(
                checked = form.reminderClearWhenPassed,
                onCheckedChange = { on -> up { copy(reminderClearWhenPassed = on) } },
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

// ── TimerTypeFields ──────────────────────────────────────────────────────────

/** What the stored ring sound is, in the phone picker's words. Blank is
 *  the default: a different alarm sound every ring. */
private fun ringSoundLabel(sound: String): String = when {
    sound.isBlank() || sound == "random" -> "Random"
    sound == "system" -> "Phone's default alarm"
    sound == "timer" -> "Timer beeps"
    else -> "Custom sound"
}

/**
 * A timer in the editor, the phone's line for line: an optional name, the
 * length in view, the ring sound behind "More" (shown, and chosen on the
 * phone — the device that rings). Kept lengths and where runs are logged
 * are set from the panel's own sheet.
 */
@Composable
private fun TimerTypeFields(form: MetricForm, on: (MetricForm) -> Unit) {
    fun up(block: MetricForm.() -> MetricForm) = on(form.block())
    val countdown = form.timerMode == com.eumeter.ui.time.TIMER_MODE_COUNTDOWN
    var soundShown by remember { mutableStateOf(form.alarmSound.isNotBlank()) }
    com.eumeter.ui.time.TimerFormFields(
        name     = form.name,
        onName   = { v -> up { copy(name = v) } },
        mode     = form.timerMode,
        onMode   = { v -> up { copy(timerMode = v) } },
        length   = form.timerLength,
        onLength = { v -> up { copy(timerLength = v) } },
        extras   = if (countdown && !soundShown) listOf("Ring sound" to { soundShown = true }) else emptyList(),
    )
    if (countdown && soundShown) Row(
        modifier          = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text  = "Ring sound",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text  = ringSoundLabel(form.alarmSound) + " — chosen on the phone",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        IconButton(onClick = { soundShown = false; up { copy(alarmSound = "") } }) {
            Icon(Icons.Outlined.Close, contentDescription = "Back to the default sound")
        }
    }
}

// ── AlarmTypeFields ──────────────────────────────────────────────────────────

/**
 * The QUICK ALARM (Jim, 2026-09-23), the phone's editor line for line:
 * an optional name, the time with its repeat, and snooze in view; message
 * and sound behind the time's "More", each with a ✕ back.
 */
@Composable
private fun AlarmTypeFields(form: MetricForm, on: (MetricForm) -> Unit) {
    fun up(block: MetricForm.() -> MetricForm) = on(form.block())
    // NAME AND SNOOZE ARE IN VIEW (Jim, 2026-10-02); message and sound
    // come from More, each with a ✕ that clears it and puts it back there.
    var revealed by remember {
        mutableStateOf(buildSet {
            if (form.alarmMessage.isNotBlank()) add("message")
            if (form.alarmSound.isNotBlank()) add("sound")
        })
    }
    val more = listOf("message" to "Message on ring", "sound" to "Ring sound")
        .filter { it.first !in revealed }
        .map { (key, label) -> label to { revealed = revealed + key } }
    val autoNamed = form.name.isBlank() ||
        com.eumeter.ui.time.isAutoAlarmNameFor(form.name, com.eumeter.ui.util.firstAlarmTime(form.alarmItems))
    Spacer(Modifier.height(4.dp))
    com.eumeter.look.EuOutlinedTextField(
        value         = if (autoNamed) "" else form.name,
        onValueChange = { v -> up { copy(name = v) } },
        label         = { Text("Name (optional)") },
        placeholder   = { Text("The time names it otherwise") },
        singleLine    = true,
        modifier      = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    com.eumeter.ui.time.AlarmTimesFields(
        items  = form.alarmItems,
        update = { items -> up { copy(alarmItems = items) } },
        extras = more,
    )

    if ("message" in revealed) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            com.eumeter.look.EuOutlinedTextField(
                value         = form.alarmMessage,
                onValueChange = { v -> up { copy(alarmMessage = v) } },
                label         = { Text("Message on ring") },
                singleLine    = true,
                modifier      = Modifier.weight(1f),
            )
            IconButton(onClick = { revealed = revealed - "message"; up { copy(alarmMessage = "") } }) {
                Icon(Icons.Outlined.Close, contentDescription = "No message")
            }
        }
    }
    if ("sound" in revealed) {
        // Ring sound: the library lives on the phone (the device that rings),
        // so this row shows the choice and says where it is made.
        Spacer(Modifier.height(4.dp))
        Row(
            modifier          = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text  = "Ring sound",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text  = ringSoundLabel(form.alarmSound) + " — chosen on the phone",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
            IconButton(onClick = { revealed = revealed - "sound"; up { copy(alarmSound = "") } }) {
                Icon(Icons.Outlined.Close, contentDescription = "Back to the default sound")
            }
        }
    }
    // Snooze: its own switch; the minutes are typed freely (the switch
    // used to be "is the field non-blank", which made clearing the field
    // to type your own switch snooze off — Jim: "buggy").
    run {
        var snoozeOn by remember { mutableStateOf(form.alarmSnooze.isNotBlank()) }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier          = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text  = "Snooze",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            EuSwitch(
                checked         = snoozeOn,
                onCheckedChange = { on ->
                    snoozeOn = on
                    up { copy(alarmSnooze = if (on) alarmSnooze.ifBlank { "10" } else "") }
                },
            )
        }
        if (snoozeOn) {
            com.eumeter.look.EuOutlinedTextField(
                value         = form.alarmSnooze,
                onValueChange = { v -> up { copy(alarmSnooze = v) } },
                label         = { Text("Minutes (comma for several)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text  = "A ring, its snoozes and the final off (or miss) save as ONE event — snoozes are steps inside it, never separate alarms. Rings sound at alarm volume through silent mode and the lock screen; snoozing never stops the response clock.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
        )
    }
    Spacer(Modifier.height(8.dp))
    Text(
        text  = "Rings the next time the clock reads this. On home: tap to arm or switch off, hold to change the time.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
    )
}

// ── PeriodResetFields ────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PeriodResetFields(
    form: MetricForm,
    on: (MetricForm) -> Unit,
    allowRolling: Boolean = true,
    isEvent: Boolean = false,
    showHelper: Boolean = true,
) {
    fun up(block: MetricForm.() -> MetricForm) = on(form.block())
    SegmentedSelector(
        label    = if (isEvent) "Period" else "Resets",
        options  = if (allowRolling) listOf("none" to if (isEvent) "All time" else "Never", "rolling" to "Rolling", "fixed" to "Fixed")
                   else              listOf("none" to if (isEvent) "All time" else "Never", "fixed" to "Fixed"),
        selected = form.resetMode,
        onSelect = { up { copy(resetMode = it) } },
    )
    if (showHelper) {
        Text(
            text  = when (form.resetMode) {
                "rolling" -> "Rolling: starts fresh a set time after your last entry — a sliding window."
                "fixed"   -> "Fixed: starts fresh on a schedule — daily, weekly or monthly at a time you pick."
                else      -> if (isEvent) "All time: entries simply accumulate — nothing ever resets."
                             else "Never: the value persists until you change it."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    PeriodResetSubFields(form = form, on = on)
    // Reset value — power-user option; right-aligned small control.
    if (form.resetMode != "none") {
        Spacer(Modifier.height(6.dp))
        Row(
            modifier              = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment     = Alignment.CenterVertically,
        ) {
            Text(
                text  = "Resets to:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
            Spacer(Modifier.width(4.dp))
            when (form.inputType) {
                PanelInputType.BOOLEAN -> {
                    var menuOpen by remember { mutableStateOf(false) }
                    Box {
                        TextButton(
                            onClick        = { menuOpen = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text  = if (form.resetValue == "true") "Yes" else "No",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            com.eumeter.look.EuMenuItem(
                                text    = { EuLabel("No (default)") },
                                onClick = { up { copy(resetValue = "false") }; menuOpen = false },
                            )
                            com.eumeter.look.EuMenuItem(
                                text    = { EuLabel("Yes") },
                                onClick = { up { copy(resetValue = "true") }; menuOpen = false },
                            )
                        }
                    }
                }
                PanelInputType.NUMERIC, PanelInputType.INTEGER -> {
                    BasicTextField(
                        value         = form.resetValue.ifBlank { "0" },
                        onValueChange = { up { copy(resetValue = it) } },
                        singleLine    = true,
                        textStyle     = MaterialTheme.typography.labelSmall.copy(
                            color     = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            textAlign = TextAlign.End,
                        ),
                        modifier      = Modifier.width(56.dp),
                    )
                }
                else -> {
                    Text(
                        text  = "blank",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    )
                }
            }
        }
    }
}

/** The period detail fields without the top-level "Resets" selector. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PeriodResetSubFields(form: MetricForm, on: (MetricForm) -> Unit) {
    fun up(block: MetricForm.() -> MetricForm) = on(form.block())
    if (form.resetMode == "rolling") {
        com.eumeter.look.EuOutlinedTextField(
            value         = form.periodValue,
            onValueChange = { up { copy(periodValue = it) } },
            label         = { Text("Every") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf("minutes" to "Min", "hours" to "Hours", "days" to "Days")
                .forEachIndexed { i, (v, lbl) ->
                    SegmentedButton(
                        selected = form.periodUnit == v,
                        onClick  = { up { copy(periodUnit = v) } },
                        shape    = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                        label    = { EuLabel(lbl) },
                    )
                }
        }
    } else if (form.resetMode == "fixed") {
        Spacer(Modifier.height(4.dp))
        SegmentedSelector(
            label    = "Frequency",
            options  = listOf("daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly"),
            selected = form.fixedPeriodType,
            onSelect = { up { copy(fixedPeriodType = it) } },
        )
        com.eumeter.look.EuOutlinedTextField(
            value         = form.fixedPeriodTime,
            onValueChange = { up { copy(fixedPeriodTime = it) } },
            label         = { Text("At time (HH:MM)") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "New period starts at this time — e.g. 04:00 means 4am (start of morning, not end of night)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "Day change time (global): ${com.eumeter.desktop.store.RecordSettings.dayChangeTime(null)} — change in Settings",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
        )
        if (form.fixedPeriodType == "weekly") {
            Spacer(Modifier.height(4.dp))
            val weekDays = listOf(
                "MON" to "Mo", "TUE" to "Tu", "WED" to "We", "THU" to "Th",
                "FRI" to "Fr", "SAT" to "Sa", "SUN" to "Su"
            )
            MultiChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                weekDays.forEachIndexed { i, (value, lbl) ->
                    SegmentedButton(
                        checked         = value in form.fixedPeriodWeekdays,
                        onCheckedChange = {
                            up {
                                val newDays = if (value in fixedPeriodWeekdays)
                                    (fixedPeriodWeekdays - value).ifEmpty { listOf(value) }
                                else
                                    fixedPeriodWeekdays + value
                                copy(fixedPeriodWeekdays = newDays)
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = weekDays.size),
                        icon  = {},
                        label = { EuLabel(lbl) },
                    )
                }
            }
        }
        if (form.fixedPeriodType == "monthly") {
            Spacer(Modifier.height(4.dp))
            Text("Days", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement   = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                (1..31).forEach { day ->
                    FilterChip(
                        selected = day in form.fixedPeriodDaysOfMonth,
                        onClick  = {
                            up {
                                val newDays = if (day in fixedPeriodDaysOfMonth)
                                    (fixedPeriodDaysOfMonth - day).ifEmpty { listOf(day) }
                                else
                                    fixedPeriodDaysOfMonth + day
                                copy(fixedPeriodDaysOfMonth = newDays)
                            }
                        },
                        label    = { EuLabel(day.toString()) },
                    )
                }
            }
        }
    }
}

// ── Goal period ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PeriodGoalFields(form: MetricForm, on: (MetricForm) -> Unit) {
    fun up(block: MetricForm.() -> MetricForm) = on(form.block())
    SegmentedSelector(
        label    = "Goal window",
        options  = listOf("rolling" to "Rolling", "fixed" to "Fixed"),
        selected = if (form.goalPeriodMode == "fixed") "fixed" else "rolling",
        onSelect = { up { copy(goalPeriodMode = it) } },
    )
    if (form.goalPeriodMode != "fixed") {
        com.eumeter.look.EuOutlinedTextField(
            value         = form.goalPeriodValue,
            onValueChange = { up { copy(goalPeriodValue = it) } },
            label         = { Text("Every") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf("minutes" to "Min", "hours" to "Hours", "days" to "Days")
                .forEachIndexed { i, (v, lbl) ->
                    SegmentedButton(
                        selected = form.goalPeriodUnit == v,
                        onClick  = { up { copy(goalPeriodUnit = v) } },
                        shape    = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                        label    = { EuLabel(lbl) },
                    )
                }
        }
    } else {
        Spacer(Modifier.height(4.dp))
        SegmentedSelector(
            label    = "Frequency",
            options  = listOf("daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly"),
            selected = form.goalPeriodFixedType,
            onSelect = { up { copy(goalPeriodFixedType = it) } },
        )
        com.eumeter.look.EuOutlinedTextField(
            value         = form.goalPeriodFixedTime,
            onValueChange = { up { copy(goalPeriodFixedTime = it) } },
            label         = { Text("At time (HH:MM)") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        if (form.goalPeriodFixedType == "weekly") {
            Spacer(Modifier.height(4.dp))
            val weekDays = listOf(
                "MON" to "Mo", "TUE" to "Tu", "WED" to "We", "THU" to "Th",
                "FRI" to "Fr", "SAT" to "Sa", "SUN" to "Su"
            )
            MultiChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                weekDays.forEachIndexed { i, (value, lbl) ->
                    SegmentedButton(
                        checked         = value in form.goalPeriodFixedWeekdays,
                        onCheckedChange = {
                            up {
                                val newDays = if (value in goalPeriodFixedWeekdays)
                                    (goalPeriodFixedWeekdays - value).ifEmpty { listOf(value) }
                                else
                                    goalPeriodFixedWeekdays + value
                                copy(goalPeriodFixedWeekdays = newDays)
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = weekDays.size),
                        icon  = {},
                        label = { EuLabel(lbl) },
                    )
                }
            }
        }
        if (form.goalPeriodFixedType == "monthly") {
            Spacer(Modifier.height(4.dp))
            Text("Days", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement   = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                (1..31).forEach { day ->
                    FilterChip(
                        selected = day in form.goalPeriodFixedDaysOfMonth,
                        onClick  = {
                            up {
                                val newDays = if (day in goalPeriodFixedDaysOfMonth)
                                    (goalPeriodFixedDaysOfMonth - day).ifEmpty { listOf(day) }
                                else
                                    goalPeriodFixedDaysOfMonth + day
                                copy(goalPeriodFixedDaysOfMonth = newDays)
                            }
                        },
                        label    = { EuLabel(day.toString()) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GoalPeriodExpander(form: MetricForm, on: (MetricForm) -> Unit, isEvent: Boolean = false) {
    fun up(block: MetricForm.() -> MetricForm) = on(form.block())
    val periodWord = if (isEvent) "period" else "reset"
    var showGoalPeriod by remember { mutableStateOf(form.goalPeriodMode != "same") }
    LaunchedEffect(form.goalPeriodMode) {
        if (form.goalPeriodMode != "same") showGoalPeriod = true
    }
    if (!showGoalPeriod) {
        TextButton(onClick = {
            up { copy(goalPeriodMode = "rolling") }
            showGoalPeriod = true
        }) {
            EuLabel("+ goal schedule (now same as $periodWord)")
        }
    } else {
        Spacer(Modifier.height(4.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(8.dp),
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                modifier              = Modifier.fillMaxWidth(),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text  = "Goal schedule",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = {
                    up { copy(goalPeriodMode = "same") }
                    showGoalPeriod = false
                }) { EuLabel("Same as $periodWord") }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text  = "The goal can run on its own period, separate from the reset — e.g. reset daily but aim for a weekly total.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            PeriodGoalFields(form = form, on = on)
        }
    }
}

/**
 * A hex colour field — `RGB`, `RRGGBB`, with or without the `#`.
 *
 * The phone's parseHexInput rule verbatim (FavouriteColoursRow), so a value
 * typed on either device is accepted on both. Commits only a valid colour;
 * anything else keeps the field open with the reason.
 */
@Composable
internal fun HexField(initial: String?, onCommit: (String) -> Unit) {
    var text by remember { mutableStateOf(initial?.removePrefix("#").orEmpty()) }
    var error by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        com.eumeter.look.EuOutlinedTextField(
            value = text,
            onValueChange = { text = it.trim().take(7); error = false },
            singleLine = true,
            isError = error,
            label = { Text("Hex") },
            placeholder = { Text("3FA9F5") },
            modifier = Modifier.width(160.dp),
        )
        Spacer(Modifier.width(8.dp))
        TextButton(
            onClick = {
                val parsed = parseHexField(text)
                if (parsed == null) error = true else onCommit(parsed)
            },
            modifier = Modifier.handCursor(),
        ) { EuLabel("Use") }
    }
    if (error) Text(
        "Use 3 or 6 hex digits (0-9, A-F)",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.error,
    )
}

/** `RGB` / `RRGGBB` (any case, optional `#`) to canonical `#RRGGBB`, or null. */
internal fun parseHexField(raw: String): String? {
    val s = raw.trim().removePrefix("#").uppercase()
    if (s.isEmpty() || !s.all { it in '0'..'9' || it in 'A'..'F' }) return null
    return when (s.length) {
        3 -> "#${s[0]}${s[0]}${s[1]}${s[1]}${s[2]}${s[2]}"
        6 -> "#$s"
        else -> null
    }
}

// ── Colour picker ────────────────────────────────────────────────────────────
// Preset list lives in ui/util/ColorUtils.kt (shared). The phone's custom
// zone is the hue ARC drag picker plus favourites; here the shared HueWheel
// opens from the custom swatch (mouse has no drag-from-swatch idiom).

private val METRIC_COLOUR_PRESETS: List<String?> = COLOUR_PRESETS

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ColourPickerRow(
    selectedHex: String?,
    onSelectHex: (String?) -> Unit,
    /** THE ROOM'S OWN COLOUR, first among the presets whenever the thing
     *  being coloured lives in a room (Jim: always an option there). */
    roomHex: String? = null,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier              = Modifier.fillMaxWidth(),
        ) {
            roomHex?.takeIf { it.isNotBlank() }?.let { hex ->
                val isSelected = hex.equals(selectedHex, ignoreCase = true)
                val bg = parseColorOrDefault(hex, MaterialTheme.colorScheme.surfaceVariant)
                Box(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(bg)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                        )
                        .clickable { onSelectHex(hex) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isSelected) Icons.Outlined.Check else Icons.Outlined.MeetingRoom,
                        contentDescription = "The room's colour",
                        modifier = Modifier.size(16.dp),
                        tint = com.eumeter.ui.util.contrastingContentColor(bg),
                    )
                }
            }
            METRIC_COLOUR_PRESETS.forEach { hex ->
                val isSelected = hex == selectedHex
                val bg = parseColorOrDefault(hex, MaterialTheme.colorScheme.surfaceVariant)
                Box(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(bg)
                        .border(
                            width = if (isSelected) 2.dp else 0.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                        )
                        .clickable { onSelectHex(hex) }
                        .handCursor(),
                    contentAlignment = Alignment.Center,
                ) {
                    if (hex == null) androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.Close, contentDescription = "No colour",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                    if (isSelected && hex != null) Icon(
                        Icons.Outlined.Check, contentDescription = null,
                        modifier = Modifier.size(16.dp), tint = Color.White)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text  = "Custom",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        val isCustom = selectedHex != null && selectedHex !in METRIC_COLOUR_PRESETS
        var wheelOpen by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .padding(vertical = 4.dp)
                .size(64.dp)
                .clip(CircleShape)
                .background(
                    if (isCustom) parseColorOrDefault(selectedHex, MaterialTheme.colorScheme.surfaceVariant)
                    else MaterialTheme.colorScheme.surfaceVariant,
                )
                .border(
                    width = if (isCustom) 2.dp else 0.dp,
                    color = MaterialTheme.colorScheme.onSurface,
                    shape = CircleShape,
                )
                .clickable { wheelOpen = true }
                .handCursor(),
            contentAlignment = Alignment.Center,
        ) {
            if (isCustom) Icon(Icons.Outlined.Check, contentDescription = null,
                modifier = Modifier.size(28.dp), tint = Color.White)
            else Text("…", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (wheelOpen) {
            AlertDialog(
                onDismissRequest = { wheelOpen = false },
                title = { Text("Custom colour") },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        com.eumeter.ui.capture.HueWheel(
                            onPick = { c ->
                                onSelectHex(
                                    "#%02X%02X%02X".format(
                                        (c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt(),
                                    ),
                                )
                                wheelOpen = false
                            },
                        )
                        // TYPE IT, TOO. A wheel is for finding a colour; a
                        // hex field is for naming one you already know — a
                        // brand colour, one matched from elsewhere, or the
                        // same value used on another device. Wherever the
                        // wheel or the arcs appear, both ways in should be
                        // there (Jim); this dialog is the desktop's
                        // shared custom-colour surface, so panels, rooms and
                        // metrics all gain it at once.
                        Spacer(Modifier.height(12.dp))
                        HexField(
                            initial = selectedHex.takeIf { isCustom },
                            onCommit = { hex -> onSelectHex(hex); wheelOpen = false },
                        )
                    }
                },
                confirmButton = {
                    if (isCustom) TextButton(onClick = { onSelectHex(null); wheelOpen = false }) { EuLabel("Clear") }
                },
                dismissButton = { TextButton(onClick = { wheelOpen = false }) { EuLabel("Cancel") } },
            )
        }
    }
}

private val EUTIME_TYPES = setOf(PanelInputType.ALARM, PanelInputType.TIMER, PanelInputType.REMINDER)

private val eutimeBin = java.io.File("/opt/eutime/bin/eutime")

/** eutime is installed or running on this computer (cheap file checks). */
private fun eutimeHere(): Boolean = eutimeBin.canExecute() || com.eumeter.desk.XdgPaths.socket(com.eumeter.common.EuApps.EUTIME.name).exists()

/** eu://eutime/item/<uid>: to the running eutime over its socket, else eutime is started with it (the family's link rule). */
private fun openInEuclock(uid: String, label: String?) {
    val link = com.eumeter.common.EuLink(com.eumeter.common.EuApps.EUTIME.name, "item", uid, label?.ifBlank { null })
    com.eumeter.desk.FamilyOpen.openAsync(link) { java.awt.Toolkit.getDefaultToolkit().beep() }
}

package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.util.COLOUR_PRESETS
import com.eumeter.ui.util.parseColorOrNull

/**
 * Defining a metric — goals, periods, colours and all.
 *
 * Until this existed the desktop could RECORD but not DEFINE: it could log
 * against a metric all day and still needed the phone to say what that metric
 * was. The form and the config it produces are :ui-core's (MetricForm), the
 * same ones the phone's editor uses, so the two screens cannot disagree about
 * what a goal or a reset period means — they only differ in how they draw it.
 *
 * The drawing does differ, deliberately. A phone reveals one section at a
 * time; a desktop window can show identity, capture, goal and period side by
 * side, so the whole metric is visible at once instead of remembered across
 * screens.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MetricEditorScreen(
    store: DesktopStore,
    form: MetricForm,
    onFormChange: (MetricForm) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    isNew: Boolean,
) {
    val nameTaken = remember(form.name, store) {
        store.rows(com.eumeter.desktop.model.T.METRICS)
            .filter { it.isLive }
            .any { it.optString("name").equals(form.name.trim(), ignoreCase = true) }
    }
    val problem = when {
        form.name.isBlank() -> "Give the metric a name."
        isNew && nameTaken -> "You already have a metric called that."
        form.inputType == PanelInputType.MULTIPLE_CHOICE &&
            form.multipleChoiceOptions.count { it.isNotBlank() } < 2 ->
            "A multiple-choice metric needs at least two options."
        form.inputType == PanelInputType.REMINDER &&
            com.eumeter.ui.util.reminderItemsProblem(form.reminderItems) != null ->
            com.eumeter.ui.util.reminderItemsProblem(form.reminderItems)
        else -> null
    }

    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel, modifier = Modifier.handCursor()) { Text("← Metrics") }
            Spacer(Modifier.width(8.dp))
            Text(
                if (isNew) "New metric" else "Edit metric",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(Modifier.height(14.dp))

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Section("What it is") {
                OutlinedTextField(
                    value = form.name,
                    onValueChange = { onFormChange(form.copy(name = it)) },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = isNew && nameTaken && form.name.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp),
                )
                TypePicker(form) { onFormChange(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = form.unit,
                        onValueChange = { onFormChange(form.copy(unit = it)) },
                        label = { Text("Unit (optional)") },
                        singleLine = true,
                        modifier = Modifier.width(180.dp),
                    )
                    OutlinedTextField(
                        value = form.displayName,
                        onValueChange = { onFormChange(form.copy(displayName = it)) },
                        label = { Text("Shown as (optional)") },
                        singleLine = true,
                        modifier = Modifier.width(220.dp),
                    )
                }
                OutlinedTextField(
                    value = form.description,
                    onValueChange = { onFormChange(form.copy(description = it)) },
                    label = { Text("Description (optional)") },
                    modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp),
                )
                // Keyed on the store revision so a tag created from the
                // "+ tag" field is offered as a chip immediately.
                val tagRev by store.revision.collectAsState()
                TagField(
                    value = form.tags,
                    onValueChange = { onFormChange(form.copy(tags = it)) },
                    known = remember(store, tagRev) { store.tags() },
                    onCreateTag = { store.addTag(it) },
                )
            }

            // Colour is the metric's identity on the grid, so it sits with the
            // identity fields rather than in a styling afterthought.
            Section("Colour") {
                Text(
                    "The complete colour is the metric's own. A second colour is " +
                        "optional and only shows when a goal is set but not met.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ColourRow(
                    selected = form.completeColorHex,
                    onPick = { onFormChange(form.copy(completeColorHex = it)) },
                )
                if (form.incompleteColorHex.isBlank()) {
                    TextButton(
                        onClick = { onFormChange(form.copy(incompleteColorHex = "#6E6257")) },
                        modifier = Modifier.handCursor(),
                    ) { Text("+ add an unmet-goal colour") }
                } else {
                    ColourRow(
                        selected = form.incompleteColorHex,
                        onPick = { onFormChange(form.copy(incompleteColorHex = it)) },
                    )
                    TextButton(
                        onClick = { onFormChange(form.copy(incompleteColorHex = "")) },
                        modifier = Modifier.handCursor(),
                    ) { Text("remove") }
                }
            }

            when (form.inputType) {
                PanelInputType.NUMERIC, PanelInputType.INTEGER -> NumericSection(form, onFormChange)
                PanelInputType.BOOLEAN -> BooleanSection(form, onFormChange)
                PanelInputType.MULTIPLE_CHOICE -> ChoiceSection(form, onFormChange)
                PanelInputType.DURATION -> DurationSection(form, onFormChange)
                PanelInputType.NOTE, PanelInputType.TODO -> NoteSection(form, onFormChange)
                PanelInputType.STRING, PanelInputType.SURVEY -> TextSection(form, onFormChange)
                PanelInputType.ALARM -> AlarmSection(form, onFormChange)
                PanelInputType.REMINDER -> ReminderSection(form, onFormChange)
                PanelInputType.SPACER, PanelInputType.ROOM -> Unit
            }

            // Spacers hold no data and rooms are defined in the Rooms screen,
            // so neither has a period or a goal to configure.
            if (form.inputType != PanelInputType.SPACER && form.inputType != PanelInputType.ROOM) {
                PeriodSection(form, onFormChange)
                GoalPeriodSection(form, onFormChange)
                Section("Record") {
                    CheckRow("Show the value on the panel", form.showValue) {
                        onFormChange(form.copy(showValue = it))
                    }
                    CheckRow("Also write this metric's history as a readable file", form.exportAsFile) {
                        onFormChange(form.copy(exportAsFile = it))
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        problem?.let {
            Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSave, enabled = problem == null, modifier = Modifier.handCursor()) {
                Text("Save")
            }
            TextButton(onClick = onCancel, modifier = Modifier.handCursor()) { Text("Cancel") }
        }
    }
}

// ── Type-specific sections ──────────────────────────────────────────────────

@Composable
private fun NumericSection(form: MetricForm, on: (MetricForm) -> Unit) {
    Section("How it's captured") {
        Choice(
            label = "Entry",
            options = listOf("tap" to "Tap", "slider" to "Slider", "free" to "Typed"),
            selected = form.entryMethod,
            onSelect = { on(form.copy(entryMethod = it)) },
        )
        if (form.entryMethod == "slider") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("Min", form.sliderMin) { on(form.copy(sliderMin = it)) }
                NumberField("Max", form.sliderMax) { on(form.copy(sliderMax = it)) }
            }
            Choice(
                label = "Scale",
                options = listOf("linear" to "Linear", "log" to "Logarithmic"),
                selected = form.sliderScale,
                onSelect = { on(form.copy(sliderScale = it)) },
            )
        }
        if (form.entryMethod == "tap") {
            NumberField("Each tap adds", form.tapIncrement) { on(form.copy(tapIncrement = it)) }
        }
        CheckRow("Allow decimals", form.allowDecimals) { on(form.copy(allowDecimals = it)) }
        // "Accumulate" is the difference between a running total and a reading:
        // steps add up across the day, weight replaces itself.
        CheckRow("Entries add up over the period", form.accumulate) {
            on(form.copy(accumulate = it))
        }
    }
    NumericGoalSection(form, on, unitHint = form.unit.ifBlank { "" })
}

@Composable
private fun DurationSection(form: MetricForm, on: (MetricForm) -> Unit) {
    Section("How it's captured") {
        Text(
            "Durations are captured however suits the moment — a stopwatch, a " +
                "countdown, or typed straight in.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CheckRow("Entries add up over the period", form.accumulate) {
            on(form.copy(accumulate = it))
        }
    }
    NumericGoalSection(form, on, unitHint = "minutes")
}

@Composable
private fun NumericGoalSection(form: MetricForm, on: (MetricForm) -> Unit, unitHint: String) {
    Section("Goal") {
        Choice(
            label = "Kind",
            options = listOf(
                "none" to "None", "count" to "Times logged",
                "threshold" to "Reach a value", "record" to "Beat your record",
            ),
            selected = form.numericGoalType,
            onSelect = { on(form.copy(numericGoalType = it)) },
        )
        when (form.numericGoalType) {
            "count" -> NumberField("Times per period", form.goalValue) {
                on(form.copy(goalValue = it))
            }
            "threshold" -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(
                        if (unitHint.isBlank()) "Value" else "Value ($unitHint)",
                        form.goalValue,
                    ) { on(form.copy(goalValue = it)) }
                }
                Choice(
                    label = "Direction",
                    options = listOf("over" to "At or above", "under" to "At or below"),
                    selected = form.goalDirection,
                    onSelect = { on(form.copy(goalDirection = it)) },
                )
                Choice(
                    label = "Measured on",
                    options = listOf("latest" to "The latest entry", "total" to "The period total"),
                    selected = form.numericGoalSubtype,
                    onSelect = { on(form.copy(numericGoalSubtype = it)) },
                )
            }
            "record" -> Choice(
                label = "Beat your",
                options = listOf("high" to "Highest", "low" to "Lowest"),
                selected = form.numericGoalSubtype,
                onSelect = { on(form.copy(numericGoalSubtype = it)) },
            )
        }
    }
}

@Composable
private fun BooleanSection(form: MetricForm, on: (MetricForm) -> Unit) {
    Section("How it's captured") {
        Choice(
            label = "Tap",
            options = listOf("toggle" to "Toggles", "split" to "Separate yes / no"),
            selected = form.tapMode,
            onSelect = { on(form.copy(tapMode = it)) },
        )
        if (form.entryBehavior == "timestamped" && form.tapMode == "toggle") {
            Choice(
                label = "A tap records",
                options = listOf("true" to "Yes", "false" to "No"),
                selected = form.tapMeans,
                onSelect = { on(form.copy(tapMeans = it)) },
            )
        }
    }
    Section("Goal") {
        Choice(
            label = "Kind",
            options = listOf(
                "" to "None", "target" to "Be in a state",
                "count" to "X times per period", "frequency" to "X periods in a row",
            ),
            selected = form.boolGoalType,
            onSelect = { on(form.copy(boolGoalType = it)) },
        )
        when (form.boolGoalType) {
            "target" -> Choice(
                label = "Target",
                options = listOf("true" to "Yes", "false" to "No"),
                selected = form.boolGoalValue.ifBlank { "true" },
                onSelect = { on(form.copy(boolGoalValue = it)) },
            )
            "count" -> NumberField("Times per period", form.boolGoalCount) {
                on(form.copy(boolGoalCount = it))
            }
            "frequency" -> {
                NumberField("Qualifying periods", form.boolGoalFrequencyCount) {
                    on(form.copy(boolGoalFrequencyCount = it))
                }
                Choice(
                    label = "Counts when",
                    options = listOf("true" to "Yes", "false" to "No"),
                    selected = form.boolGoalFrequencyTarget,
                    onSelect = { on(form.copy(boolGoalFrequencyTarget = it)) },
                )
            }
        }
    }
}

@Composable
private fun ChoiceSection(form: MetricForm, on: (MetricForm) -> Unit) {
    Section("Options") {
        form.multipleChoiceOptions.forEachIndexed { i, option ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = option,
                    onValueChange = { v ->
                        on(form.copy(multipleChoiceOptions =
                            form.multipleChoiceOptions.toMutableList().also { it[i] = v }))
                    },
                    label = { Text("Option ${i + 1}") },
                    singleLine = true,
                    modifier = Modifier.widthIn(max = 360.dp),
                )
                TextButton(
                    onClick = {
                        on(form.copy(multipleChoiceOptions =
                            form.multipleChoiceOptions.filterIndexed { j, _ -> j != i }))
                    },
                    modifier = Modifier.handCursor(),
                ) { Text("Remove") }
            }
        }
        TextButton(
            onClick = { on(form.copy(multipleChoiceOptions = form.multipleChoiceOptions + "")) },
            modifier = Modifier.handCursor(),
        ) { Text("Add option") }
        CheckRow("Allow typing an answer that isn't listed", form.allowFreeEntry) {
            on(form.copy(allowFreeEntry = it))
        }
        NumberField("Entries per period to count as done (optional)", form.satisfactionCount) {
            on(form.copy(satisfactionCount = it))
        }
    }
}

@Composable
private fun TextSection(form: MetricForm, on: (MetricForm) -> Unit) {
    Section("Goal") {
        NumberField("Entries per period to count as done (optional)", form.satisfactionCount) {
            on(form.copy(satisfactionCount = it))
        }
    }
}

@Composable
private fun NoteSection(form: MetricForm, on: (MetricForm) -> Unit) {
    Section("Panel colour") {
        Choice(
            label = "Lights up by",
            options = buildList {
                add("auto" to "Activity")
                add("lit" to "Always lit")
                add("unlit" to "Never lit")
                add("length" to "How much is written")
                if (form.inputType == PanelInputType.TODO) {
                    add("checkDone" to "All tasks ticked")
                    add("checkProgress" to "Tasks ticked so far")
                }
            },
            selected = form.noteColourMode,
            onSelect = { on(form.copy(noteColourMode = it)) },
        )
        if (form.noteColourMode == "length") {
            NumberField("Fully lit at (characters)", form.noteLengthFull) {
                on(form.copy(noteLengthFull = it))
            }
        }
    }
    if (form.inputType == PanelInputType.TODO) {
        Section("Finished tasks") {
            Choice(
                label = "Sweep them",
                options = listOf(
                    "reset" to "With the reset", "daily" to "Daily",
                    "weekly" to "Weekly", "monthly" to "Monthly", "never" to "Never",
                ),
                selected = form.todoCleanup,
                onSelect = { on(form.copy(todoCleanup = it)) },
            )
            Text(
                "Ticked tasks clear on this cadence; unticked ones carry over.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AlarmSection(form: MetricForm, on: (MetricForm) -> Unit) {
    Section("Ring") {
        // Say plainly what this device does and does not do. An alarm is for
        // the device that is WITH you, which is the phone; building a
        // wake-capable scheduler and a notification surface here would be a
        // lot of machinery to do that job worse. The panel still shows the
        // schedule and the next ring, and the armed switch works — what
        // desktop does not do is ring.
        Text(
            "Alarms ring on your phone, not here. This desktop shows the " +
                "schedule and can arm or disarm it; the times themselves are " +
                "set on the phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        CheckRow("Armed", form.alarmsOn) { on(form.copy(alarmsOn = it)) }
        OutlinedTextField(
            value = form.alarmMessage,
            onValueChange = { on(form.copy(alarmMessage = it)) },
            label = { Text("Message shown on ring (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
        )
        OutlinedTextField(
            value = form.alarmSnooze,
            onValueChange = { on(form.copy(alarmSnooze = it)) },
            label = { Text("Snooze choices, minutes") },
            singleLine = true,
            supportingText = { Text("Comma-separated; blank for no snooze") },
            modifier = Modifier.width(280.dp),
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ReminderSection(form: MetricForm, on: (MetricForm) -> Unit) {
    Section("Reminders") {
        // Unlike alarms, reminders fire HERE too: plain notifications on
        // whatever sound rules this computer has, while eumeter is running.
        // So this editor is the full one — text, schedule, arm switch per
        // item — not the phone-only note the alarm section carries.
        Text(
            "Notifications only — never rings. They fire on your phone and " +
                "on this computer while eumeter runs; each device's own " +
                "sound rules apply.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        form.reminderItems.forEachIndexed { index, item ->
            fun update(
                block: com.eumeter.ui.util.ReminderEditItem.() -> com.eumeter.ui.util.ReminderEditItem,
            ) {
                on(form.copy(
                    reminderItems = form.reminderItems.toMutableList()
                        .also { it[index] = it[index].block() },
                ))
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = item.text,
                    onValueChange = { v -> update { copy(text = v) } },
                    label = { Text("Reminds you to…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).widthIn(max = 420.dp),
                )
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = { update { copy(armed = !item.armed) } },
                    modifier = Modifier.handCursor(),
                ) { Text(if (item.armed) "Armed" else "Off") }
                TextButton(
                    onClick = {
                        on(form.copy(
                            reminderItems = form.reminderItems.toMutableList()
                                .also { it.removeAt(index) },
                        ))
                    },
                    modifier = Modifier.handCursor(),
                ) { Text("remove") }
            }
            val sched = item.schedule
            Choice(
                label = "When",
                options = listOf(
                    "once" to "Once", "daily" to "Daily", "weekly" to "Weekly",
                    "monthly" to "Monthly", "interval" to "Interval",
                ),
                selected = sched.type,
                onSelect = { t -> update { copy(schedule = schedule.copy(type = t)) } },
            )
            if (sched.type == "interval") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = sched.everyValue,
                        onValueChange = { v -> update { copy(schedule = schedule.copy(everyValue = v)) } },
                        label = { Text("Every") },
                        singleLine = true,
                        modifier = Modifier.width(110.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Choice(
                        label = "Unit",
                        options = listOf(
                            "minutes" to "min", "hours" to "hours",
                            "days" to "days", "weeks" to "weeks",
                        ),
                        selected = sched.everyUnit,
                        onSelect = { u -> update { copy(schedule = schedule.copy(everyUnit = u)) } },
                    )
                }
            }
            if (sched.type != "interval" || sched.everyUnit == "days" || sched.everyUnit == "weeks") {
                OutlinedTextField(
                    value = sched.time,
                    onValueChange = { v -> update { copy(schedule = schedule.copy(time = v)) } },
                    label = { Text("At time") },
                    singleLine = true,
                    supportingText = { Text("24-hour, HH:mm") },
                    modifier = Modifier.width(160.dp),
                )
            }
            if (sched.type == "weekly") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN").forEach { d ->
                        FilterChip(
                            selected = d in sched.weekdays,
                            onClick = {
                                val next = if (d in sched.weekdays) sched.weekdays - d
                                           else sched.weekdays + d
                                update { copy(schedule = schedule.copy(weekdays = next.ifEmpty { listOf(d) })) }
                            },
                            label = { Text(d.take(1) + d.drop(1).lowercase()) },
                            modifier = Modifier.handCursor(),
                        )
                    }
                }
            }
            if (sched.type == "monthly") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..31).forEach { day ->
                        FilterChip(
                            selected = day in sched.daysOfMonth,
                            onClick = {
                                val next = if (day in sched.daysOfMonth) sched.daysOfMonth - day
                                           else sched.daysOfMonth + day
                                update { copy(schedule = schedule.copy(daysOfMonth = next.ifEmpty { listOf(day) })) }
                            },
                            label = { Text(day.toString()) },
                            modifier = Modifier.handCursor(),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        TextButton(
            onClick = {
                on(form.copy(reminderItems = form.reminderItems + com.eumeter.ui.util.ReminderEditItem()))
            },
            modifier = Modifier.handCursor(),
        ) { Text("+ Add reminder") }
    }
}

// ── Periods ─────────────────────────────────────────────────────────────────

@Composable
private fun PeriodSection(form: MetricForm, on: (MetricForm) -> Unit) {
    Section("When it resets") {
        Choice(
            label = "Reset",
            options = listOf(
                "fixed" to "On a clock", "rolling" to "A rolling window", "none" to "Never",
            ),
            selected = form.resetMode,
            onSelect = { on(form.copy(resetMode = it)) },
        )
        when (form.resetMode) {
            "fixed" -> FixedPeriodFields(
                type = form.fixedPeriodType,
                time = form.fixedPeriodTime,
                weekdays = form.fixedPeriodWeekdays,
                daysOfMonth = form.fixedPeriodDaysOfMonth,
                onType = { on(form.copy(fixedPeriodType = it)) },
                onTime = { on(form.copy(fixedPeriodTime = it)) },
                onWeekdays = { on(form.copy(fixedPeriodWeekdays = it)) },
                onDays = { on(form.copy(fixedPeriodDaysOfMonth = it)) },
            )
            "rolling" -> PeriodLengthFields(
                value = form.periodValue, unit = form.periodUnit,
                onValue = { on(form.copy(periodValue = it)) },
                onUnit = { on(form.copy(periodUnit = it)) },
            )
            "none" -> Choice(
                label = "An entry stands",
                options = listOf(
                    "until-changed" to "Until you change it",
                    "timestamped" to "As its own moment",
                ),
                selected = form.entryBehavior,
                onSelect = { on(form.copy(entryBehavior = it)) },
            )
        }
        if (form.resetMode != "none") {
            OutlinedTextField(
                value = form.resetValue,
                onValueChange = { on(form.copy(resetValue = it)) },
                label = { Text("Resets to (optional)") },
                singleLine = true,
                supportingText = { Text("Blank uses the type's own default") },
                modifier = Modifier.width(260.dp),
            )
        }
    }
}

@Composable
private fun GoalPeriodSection(form: MetricForm, on: (MetricForm) -> Unit) {
    Section("The goal's own window") {
        Text(
            "By default a goal is measured over the reset period. Give it its " +
                "own window when the two differ — “three times a week” on a " +
                "metric that resets daily.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Choice(
            label = "Window",
            options = listOf(
                "same" to "Same as reset", "rolling" to "Rolling", "fixed" to "On a clock",
            ),
            selected = form.goalPeriodMode,
            onSelect = { on(form.copy(goalPeriodMode = it)) },
        )
        when (form.goalPeriodMode) {
            "rolling" -> PeriodLengthFields(
                value = form.goalPeriodValue, unit = form.goalPeriodUnit,
                onValue = { on(form.copy(goalPeriodValue = it)) },
                onUnit = { on(form.copy(goalPeriodUnit = it)) },
            )
            "fixed" -> FixedPeriodFields(
                type = form.goalPeriodFixedType,
                time = form.goalPeriodFixedTime,
                weekdays = form.goalPeriodFixedWeekdays,
                daysOfMonth = form.goalPeriodFixedDaysOfMonth,
                onType = { on(form.copy(goalPeriodFixedType = it)) },
                onTime = { on(form.copy(goalPeriodFixedTime = it)) },
                onWeekdays = { on(form.copy(goalPeriodFixedWeekdays = it)) },
                onDays = { on(form.copy(goalPeriodFixedDaysOfMonth = it)) },
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FixedPeriodFields(
    type: String,
    time: String,
    weekdays: List<String>,
    daysOfMonth: List<Int>,
    onType: (String) -> Unit,
    onTime: (String) -> Unit,
    onWeekdays: (List<String>) -> Unit,
    onDays: (List<Int>) -> Unit,
) {
    Choice(
        label = "Every",
        options = listOf("daily" to "Day", "weekly" to "Week", "monthly" to "Month"),
        selected = type,
        onSelect = onType,
    )
    if (type == "weekly") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN").forEach { d ->
                FilterChip(
                    selected = d in weekdays,
                    // Never let the set empty out: a weekly reset with no day
                    // would never fire, which is not a thing anyone means.
                    onClick = {
                        val next = if (d in weekdays) weekdays - d else weekdays + d
                        onWeekdays(next.ifEmpty { listOf(d) })
                    },
                    label = { Text(d.take(1) + d.drop(1).lowercase()) },
                    modifier = Modifier.handCursor(),
                )
            }
        }
    }
    if (type == "monthly") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (1..31).forEach { day ->
                FilterChip(
                    selected = day in daysOfMonth,
                    onClick = {
                        val next = if (day in daysOfMonth) daysOfMonth - day else daysOfMonth + day
                        onDays(next.ifEmpty { listOf(day) })
                    },
                    label = { Text("$day") },
                    modifier = Modifier.handCursor(),
                )
            }
        }
    }
    OutlinedTextField(
        value = time,
        onValueChange = onTime,
        label = { Text("At") },
        singleLine = true,
        isError = parseClockTime(time) == null,
        supportingText = { Text("HH:MM") },
        modifier = Modifier.width(160.dp),
    )
}

@Composable
private fun PeriodLengthFields(
    value: String, unit: String,
    onValue: (String) -> Unit, onUnit: (String) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        NumberField("Every", value, onValue)
        Choice(
            label = "",
            options = listOf("minutes" to "Minutes", "hours" to "Hours", "days" to "Days"),
            selected = unit,
            onSelect = onUnit,
        )
    }
}

// ── Small shared pieces ─────────────────────────────────────────────────────

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Choice(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column {
        if (label.isNotBlank()) {
            Text(label, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (value, text) ->
                FilterChip(
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    label = { Text(text) },
                    modifier = Modifier.handCursor(),
                )
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = value.isNotBlank() && value.trim().toDoubleOrNull() == null,
        modifier = Modifier.width(220.dp),
    )
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange, modifier = Modifier.handCursor())
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ColourRow(selected: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        COLOUR_PRESETS.filterNotNull().forEach { hex ->
            val colour = parseColorOrNull(hex) ?: return@forEach
            Surface(
                color = colour,
                shape = MaterialTheme.shapes.small,
                border = if (selected.equals(hex, true)) {
                    androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface)
                } else null,
                onClick = { onPick(hex) },
                modifier = Modifier.width(34.dp).height(26.dp).handCursor(),
            ) {}
        }
    }
}

@Composable
private fun TypePicker(form: MetricForm, on: (MetricForm) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = typeLabel(form.inputType)
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.handCursor()) {
            Text("Type: $label")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            editableTypes.forEach { type ->
                DropdownMenuItem(
                    text = { Text(typeLabel(type)) },
                    onClick = {
                        open = false
                        // Re-picking the CURRENT type is a no-op: defaults
                        // are for a genuine switch, never a lever that
                        // rewrites settings on a casual reselect.
                        if (type != form.inputType) {
                            on(form.copy(inputType = type).withTypeDefaults())
                        }
                    },
                )
            }
        }
    }
}

/** ROOM metrics are made in the Rooms screen (a room is a folder, not a form),
 *  so the type picker does not offer to turn a metric into one. */
private val editableTypes = listOf(
    PanelInputType.BOOLEAN, PanelInputType.NUMERIC, PanelInputType.STRING,
    PanelInputType.MULTIPLE_CHOICE, PanelInputType.DURATION, PanelInputType.ALARM,
    PanelInputType.REMINDER,
    PanelInputType.NOTE, PanelInputType.TODO, PanelInputType.SURVEY, PanelInputType.SPACER,
)

internal fun typeLabel(type: PanelInputType): String = when (type) {
    PanelInputType.BOOLEAN -> "Yes / no"
    PanelInputType.NUMERIC, PanelInputType.INTEGER -> "Number"
    PanelInputType.STRING -> "Text"
    PanelInputType.MULTIPLE_CHOICE -> "Multiple choice"
    PanelInputType.SURVEY -> "Survey"
    PanelInputType.SPACER -> "Spacer"
    PanelInputType.NOTE -> "Standing note"
    PanelInputType.TODO -> "To-do list"
    PanelInputType.ROOM -> "Room"
    PanelInputType.DURATION -> "Duration"
    PanelInputType.ALARM -> "Alarm"
    PanelInputType.REMINDER -> "Reminder"
}

/**
 * Sensible defaults when the type changes.
 *
 * Mirrors the phone's own rule: "never resets" is the text/choice default and
 * is not meaningful for a yes/no or a number, so switching to those brings the
 * reset back rather than leaving a metric that silently never rolls over.
 */
private fun MetricForm.withTypeDefaults(): MetricForm = when (inputType) {
    // NO BOOLEAN COERCION — the branch that lived here forced an explicit
    // "until-changed + never resets" boolean to resetMode "fixed", the
    // exact inversion just removed from the phone (a persistent yes/no
    // became a daily reset-to-false). Until-changed with no reset is the
    // canonical persistent boolean and stands exactly as configured.
    PanelInputType.NUMERIC, PanelInputType.INTEGER, PanelInputType.DURATION ->
        copy(resetMode = if (resetMode == "none") "fixed" else resetMode)
    PanelInputType.NOTE, PanelInputType.TODO -> copy(resetMode = "none")
    else -> this
}

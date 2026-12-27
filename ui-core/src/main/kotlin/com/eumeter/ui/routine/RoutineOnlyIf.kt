package com.eumeter.ui.routine

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSelectable
import com.eumeter.look.EuSwitchRow
import com.eumeter.ui.model.NumericValueFilter
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.time.TimePickerField
import java.time.DayOfWeek

/*
 * "ONLY IF…" EDITED (docs/ROUTINES.md §11.2). It reads as a sentence and is
 * built from plain lines: "Only if all of these / any of these", each line
 * made in its own small chooser, each removable. One level of grouping
 * ("A group…"), so two levels in all; a deeper tree that came from
 * elsewhere is kept, read out as a sentence, and can only be removed. No
 * brackets, no operators, nothing to type but a number.
 */

/** The kinds of line a person can add, in the order offered. */
private enum class LineKind(val label: String) {
    DAYS("Days of the week"),
    BETWEEN("A time of day"),
    SESSION("A room's session"),
    METRIC("A metric"),
    RAN("A routine has run today"),
    CLOCK("The clock is hidden"),
}

private fun newLine(kind: LineKind): RoutineCondition = when (kind) {
    LineKind.DAYS -> RoutineCondition.Days(setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY))
    LineKind.BETWEEN -> RoutineCondition.Between("09:00", "17:00")
    LineKind.SESSION -> RoutineCondition.Session(null)
    LineKind.METRIC -> RoutineCondition.Metric("")
    LineKind.RAN -> RoutineCondition.Ran(null)
    LineKind.CLOCK -> RoutineCondition.ClockHidden()
}

@Composable
internal fun OnlyIfDialog(
    condition: RoutineCondition?,
    self: Routine,
    choices: List<RoutineChoice>,
    rooms: List<RoutineRoom>,
    routines: List<Routine>,
    words: Conditions.Names,
    onDone: (RoutineCondition?) -> Unit,
    onDismiss: () -> Unit,
) {
    var top by remember { mutableStateOf(Conditions.asGroup(condition)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Only if") },
        text = {
            // SCROLLS: a long condition never pushes the buttons off the screen.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBody(group = top, nested = false, self = self, choices = choices, rooms = rooms, routines = routines, words = words, onChange = { top = it })
                Spacer(Modifier.height(8.dp))
                Text(
                    "Looked at once, when the routine is started. If it isn't so, or can't be told (a metric with no entry yet), " +
                        "the routine doesn't run and nothing is recorded. Run now runs it regardless.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onDone(Conditions.tidy(top)) }) { EuLabel("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** One group's lines: "all of these / any of these" once there are two, each line with its ✕, and Add. */
@Composable
private fun GroupBody(
    group: RoutineCondition,
    nested: Boolean,
    self: Routine,
    choices: List<RoutineChoice>,
    rooms: List<RoutineRoom>,
    routines: List<Routine>,
    words: Conditions.Names,
    onChange: (RoutineCondition) -> Unit,
) {
    val lines = Conditions.childrenOf(group)
    var addMenu by remember { mutableStateOf(false) }
    /** A line being made (-1) or changed (its place). */
    var editing by remember { mutableStateOf<Pair<Int, RoutineCondition>?>(null) }
    fun put(i: Int, c: RoutineCondition) = onChange(Conditions.withChildren(group, lines.toMutableList().also { if (i < 0) it += c else it[i] = c }))
    fun drop(i: Int) = onChange(Conditions.withChildren(group, lines.filterIndexed { j, _ -> j != i }))

    Column(Modifier.fillMaxWidth()) {
        // with one line there is nothing to combine: the word appears with the second
        if (lines.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = group is RoutineCondition.All, onClick = { onChange(Conditions.asAll(group, true)) }, label = { EuLabel("All of these") })
            FilterChip(selected = group is RoutineCondition.AnyOf, onClick = { onChange(Conditions.asAll(group, false)) }, label = { EuLabel("Any of these") })
        }
        lines.forEachIndexed { i, c ->
            when {
                Conditions.isLine(c) -> {
                    val inner = (c as? RoutineCondition.Not)?.of ?: c
                    RemovableLine(
                        Conditions.line(c, words).replaceFirstChar { it.uppercase() },
                        onClick = if (inner is RoutineCondition.Unknown) null else ({ editing = i to c }),
                        removeLabel = "Remove this line",
                        onRemove = { drop(i) },
                    )
                }
                !nested && Conditions.isFlatGroup(c) -> {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("And this group:".takeIf { group is RoutineCondition.All } ?: "Or this group:",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        IconButton(onClick = { drop(i) }) { Icon(Icons.Outlined.Close, contentDescription = "Remove this group") }
                    }
                    Column(Modifier.padding(start = 16.dp)) {
                        GroupBody(group = c, nested = true, self = self, choices = choices, rooms = rooms, routines = routines, words = words, onChange = { put(i, it) })
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
                // deeper than the editor builds (it came from elsewhere): kept, read out, removable
                else -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    EuSelectable(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(Conditions.line(c, words).replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { drop(i) }) { Icon(Icons.Outlined.Close, contentDescription = "Remove this part") }
                }
            }
        }
        Box {
            if (nested) TextButton(onClick = { addMenu = true }) { EuLabel("Add to this group") }
            else FilledTonalButton(onClick = { addMenu = true }) { EuLabel("Add") }
            DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                LineKind.values().forEach { k ->
                    // the clock line has nothing to choose: it is added as it is (tap it to turn it round)
                    com.eumeter.look.EuMenuItem(text = { EuLabel(k.label) }, onClick = {
                        addMenu = false
                        if (k == LineKind.CLOCK) put(-1, newLine(k)) else editing = -1 to newLine(k)
                    })
                }
                // MIXING all and any: one level of grouping, offered once there is something to mix with
                if (!nested && lines.isNotEmpty()) {
                    HorizontalDivider()
                    com.eumeter.look.EuMenuItem(text = { EuLabel("A group…") }, onClick = {
                        addMenu = false
                        // the other word than this level's, since that is what a group is for; it starts with its first line being chosen
                        put(-1, if (group is RoutineCondition.All) RoutineCondition.AnyOf(emptyList()) else RoutineCondition.All(emptyList()))
                    })
                }
            }
        }
    }
    editing?.let { (i, c) ->
        LineDialog(
            line = c, self = self, choices = choices, rooms = rooms, routines = routines, words = words,
            onDone = { put(i, it); editing = null },
            onDismiss = { editing = null },
        )
    }
}

/** One line's own small chooser, and "Not" to turn it round; what it will read as is shown as it is built. */
@Composable
private fun LineDialog(
    line: RoutineCondition,
    self: Routine,
    choices: List<RoutineChoice>,
    rooms: List<RoutineRoom>,
    routines: List<Routine>,
    words: Conditions.Names,
    onDone: (RoutineCondition) -> Unit,
    onDismiss: () -> Unit,
) {
    val wrapper = line as? RoutineCondition.Not
    var leaf by remember(line) { mutableStateOf(wrapper?.of ?: line) }
    var not by remember(line) { mutableStateOf(wrapper != null) }
    var pickMetric by remember { mutableStateOf(false) }
    var pickRoom by remember { mutableStateOf(false) }
    var pickRoutine by remember { mutableStateOf(false) }
    val byUid = remember(choices) { choices.associateBy { it.uid } }
    val made: RoutineCondition = if (not) (wrapper?.copy(of = leaf) ?: RoutineCondition.Not(leaf)) else leaf
    val l = leaf
    val ready = when (l) {
        is RoutineCondition.Days -> l.days.isNotEmpty()
        is RoutineCondition.Metric -> l.metricUid.isNotBlank()
        else -> true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(when (l) {
                is RoutineCondition.Days -> "Days of the week"
                is RoutineCondition.Between -> "A time of day"
                is RoutineCondition.Session -> "A room's session"
                is RoutineCondition.Metric -> "A metric"
                is RoutineCondition.Ran -> "A routine has run today"
                else -> "Only if"
            })
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (l) {
                    is RoutineCondition.Days -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DayOfWeek.values().forEach { day ->
                            val on = day in l.days
                            FilterChip(
                                selected = on,
                                onClick = { leaf = l.copy(days = if (on) l.days - day else l.days + day) },
                                label = { EuLabel(day.name.take(1) + day.name.substring(1, 3).lowercase()) },
                            )
                        }
                    }
                    is RoutineCondition.Between -> {
                        TimePickerField("From", l.from) { v -> if (Routines.parseHhmm(v) != null) leaf = l.copy(from = v) }
                        TimePickerField("Until", l.to) { v -> if (Routines.parseHhmm(v) != null) leaf = l.copy(to = v) }
                        if ((Routines.parseHhmm(l.to)?.let { it.first * 60 + it.second } ?: 0) < (Routines.parseHhmm(l.from)?.let { it.first * 60 + it.second } ?: 0)) Text(
                            "Through midnight, into the next day.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is RoutineCondition.Session -> OutlinedButton(onClick = { pickRoom = true }, modifier = Modifier.fillMaxWidth()) {
                        EuLabel(l.roomUid?.let { words.room(it) ?: "A room that isn't here" } ?: "Any room")
                    }
                    is RoutineCondition.Metric -> MetricLineFields(l, byUid[l.metricUid], onPick = { pickMetric = true }, onChange = { leaf = it })
                    is RoutineCondition.Ran -> OutlinedButton(onClick = { pickRoutine = true }, modifier = Modifier.fillMaxWidth()) {
                        EuLabel(l.routineUid?.let { words.routine(it) ?: "A routine that isn't here" } ?: "This routine")
                    }
                    else -> Unit
                }
                Spacer(Modifier.height(4.dp))
                EuSwitchRow("Not", not, { not = it }, about = "Turns the line round.")
                if (ready) SelectionContainer {
                    Text(
                        "Only if " + Conditions.line(made, words),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (l is RoutineCondition.Ran) {
                    // known from any device by what it recorded today; one that records nothing leaves nothing to find
                    val target = if (l.routineUid == null) self else routines.firstOrNull { it.uid == l.routineUid }
                    if (target != null && Routines.recordMetrics(target).isEmpty()) Text(
                        "It records nothing, so each device counts its own runs.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onDone(made) }, enabled = ready) { EuLabel("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
    if (pickMetric && l is RoutineCondition.Metric) MetricPickDialog(
        title = "Which metric?",
        // every general metric, where it lives (surface, page, grid): never A–Z
        choices = choices,
        onPick = { c -> leaf = fitted(l.copy(metricUid = c.uid), c.type); pickMetric = false },
        onDismiss = { pickMetric = false },
    )
    if (pickRoom && l is RoutineCondition.Session) RoomPickDialog(
        title = "A session is running in",
        rooms = rooms.filter { it.usesSessions || it.uid == l.roomUid },
        extraTop = "Any room",
        onPick = { r -> leaf = l.copy(roomUid = r?.uid); pickRoom = false },
        onDismiss = { pickRoom = false },
    )
    if (pickRoutine && l is RoutineCondition.Ran) RoutinePickDialog(
        title = "Which routine?",
        rows = routines.filter { it.uid != self.uid }.map { RoutinePick(it) },
        extraTop = "This routine",
        onExtraTop = { leaf = l.copy(routineUid = null); pickRoutine = false },
        onPick = { r -> leaf = l.copy(routineUid = r.uid); pickRoutine = false },
        onDismiss = { pickRoutine = false },
    )
}

private fun isNumber(t: PanelInputType?) = t == PanelInputType.NUMERIC || t == PanelInputType.INTEGER

/** [c] asking something its metric's kind can answer: a Yes/No its yes or no, a number a comparison, anything else "recorded today". */
private fun fitted(c: RoutineCondition.Metric, type: PanelInputType): RoutineCondition.Metric = when {
    type == PanelInputType.BOOLEAN ->
        if (c.test is MetricTest.Number) c.copy(of = MetricOf.LATEST, test = MetricTest.IsTrue) else c.copy(of = MetricOf.LATEST)
    isNumber(type) -> if (c.test == MetricTest.IsTrue || c.test == MetricTest.IsFalse) c.copy(test = MetricTest.Recorded) else c
    else -> c.copy(of = MetricOf.LATEST, test = MetricTest.Recorded)
}

@Composable
private fun MetricLineFields(
    c: RoutineCondition.Metric,
    target: RoutineChoice?,
    onPick: () -> Unit,
    onChange: (RoutineCondition.Metric) -> Unit,
) {
    OutlinedButton(onClick = onPick, modifier = Modifier.fillMaxWidth()) {
        EuLabel(target?.name ?: if (c.metricUid.isBlank()) "Choose…" else "A metric that isn't here")
    }
    val type = target?.type ?: return
    val number = c.test as? MetricTest.Number
    Spacer(Modifier.height(8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (type == PanelInputType.BOOLEAN) {
            FilterChip(selected = c.test == MetricTest.IsTrue, onClick = { onChange(c.copy(test = MetricTest.IsTrue)) }, label = { EuLabel("Is yes") })
            FilterChip(selected = c.test == MetricTest.IsFalse, onClick = { onChange(c.copy(test = MetricTest.IsFalse)) }, label = { EuLabel("Is no") })
        }
        if (isNumber(type)) {
            val f = number?.filter ?: NumericValueFilter.Over(0.0)
            FilterChip(selected = number != null && c.of == MetricOf.LATEST,
                onClick = { onChange(c.copy(of = MetricOf.LATEST, test = MetricTest.Number(f))) }, label = { EuLabel("Latest value") })
            FilterChip(selected = number != null && c.of == MetricOf.TODAY,
                onClick = { onChange(c.copy(of = MetricOf.TODAY, test = MetricTest.Number(f))) }, label = { EuLabel("Today's total") })
        }
        FilterChip(selected = c.test == MetricTest.Recorded, onClick = { onChange(c.copy(test = MetricTest.Recorded)) }, label = { EuLabel("Recorded today") })
    }
    if (number != null && isNumber(type)) {
        // THE COMPARISON IS THE GOALS' OWN (ui-core NumericValueFilter): over, under, exactly, and a range kept when one arrives.
        val f = number.filter
        val value = when (f) {
            is NumericValueFilter.Over -> f.value; is NumericValueFilter.Under -> f.value
            is NumericValueFilter.Equals -> f.value; is NumericValueFilter.Between -> f.lo
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = f is NumericValueFilter.Over, onClick = { onChange(c.copy(test = MetricTest.Number(NumericValueFilter.Over(value)))) }, label = { EuLabel("Over") })
            FilterChip(selected = f is NumericValueFilter.Under, onClick = { onChange(c.copy(test = MetricTest.Number(NumericValueFilter.Under(value)))) }, label = { EuLabel("Under") })
            FilterChip(selected = f is NumericValueFilter.Equals, onClick = { onChange(c.copy(test = MetricTest.Number(NumericValueFilter.Equals(value)))) }, label = { EuLabel("Exactly") })
        }
        if (f !is NumericValueFilter.Between) {
            var text by remember(c.metricUid, f::class) { mutableStateOf(RoutineValues.fmt(value)) }
            com.eumeter.look.EuOutlinedTextField(
                value = text,
                onValueChange = { v ->
                    text = v
                    v.trim().replace(',', '.').toDoubleOrNull()?.let { n ->
                        onChange(c.copy(test = MetricTest.Number(when (f) {
                            is NumericValueFilter.Under -> NumericValueFilter.Under(n)
                            is NumericValueFilter.Equals -> NumericValueFilter.Equals(n)
                            else -> NumericValueFilter.Over(n)
                        })))
                    }
                },
                label = { Text("Number") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            if (c.of == MetricOf.TODAY) "Today's entries added up; today turns at eumeter's day change. Nothing yet today counts as 0."
            else "The value it holds now. After its period's reset it holds none, so no comparison is so.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

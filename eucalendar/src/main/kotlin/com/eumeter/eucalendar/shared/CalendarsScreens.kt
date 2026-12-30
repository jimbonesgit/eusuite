package com.eumeter.eucalendar.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eumeter.eucalendar.core.Dots
import com.eumeter.eucalendar.core.ReminderChoices
import com.eumeter.eucalendar.core.Shelf
import com.eumeter.look.EuLabel
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuSection
import com.eumeter.look.EuSetting
import com.eumeter.look.EuSettingAnchor
import com.eumeter.look.EuSettingsGroup
import com.eumeter.look.EuSettingsPages
import com.eumeter.look.EuSettingsState
import com.eumeter.look.EuSwitch
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuThemeRow
import com.eumeter.look.EuTonesRow
import com.eumeter.look.EuTopBar
import java.time.Instant
import java.time.format.DateTimeFormatter

/** A quiet line of explanation, selectable like everything else that is shown. */
@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) {
    SelectionContainer { Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier) }
}

private fun dot(rgb: Int) = Color(0xFF000000 or (rgb.toLong() and 0xFFFFFF))

/**
 * THE CALENDARS (docs/EUCALENDAR.md §5): every calendar in the shared space,
 * each with its dot and its switch, in the person's own order (never A to Z).
 * Yours first; then those read from calendar files, which is how Google
 * Calendar, Outlook and any other service come in without eucalendar touching
 * a network; then, on a phone, the calendars already on it; then eumeter's
 * alarms and reminders as one quiet layer.
 */
@Composable
internal fun CalendarsScreen(store: Store, back: () -> Unit) {
    val host = LocalCalHost.current
    val c = MaterialTheme.colorScheme
    var editing by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    // files that look like a newer export of a calendar already here: asked one at a time
    val asks = remember { mutableStateListOf<Store.Incoming>() }

    fun take(picked: List<Pair<String, String>>) {
        for ((name, text) in picked) {
            val inc = store.read(name, text)
            when {
                inc == null -> store.chips.say("“$name” is not a calendar file. Nothing was added from it.")
                inc.match != null -> asks += inc
                else -> store.importNew(inc)
            }
        }
    }
    fun export(name: String, text: String?) {
        if (text == null) { store.chips.say("Nothing was exported."); return }
        host.saveCalendarFile(name, text) { where -> store.chips.say(if (where == null) "Nothing was exported." else "Exported to $where.") }
    }

    // a calendar file another app opened or shared here, once the kept calendars are read (so "the same calendar again" can be seen)
    LaunchedEffect(store.handed, store.ready) {
        val h = store.handed
        if (h != null && store.ready) { store.handed = null; take(listOf(h)) }
    }

    Column(Modifier.fillMaxSize()) {
        EuTopBar("Calendars", back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            EuSection("Yours", "Made here and kept on this ${host.device}. Events you add go into one of these.")
            for (cal in store.ownCalendars) CalRow(store, cal) { editing = cal.id }
            FilledTonalButton(onClick = { naming = true }, modifier = Modifier.padding(top = 6.dp)) { EuLabel("Add a calendar") }

            Spacer(Modifier.height(22.dp))
            EuSection("From calendar files", "Google Calendar, Outlook and any other calendar can export a calendar file (.ics). " +
                "Import it and it is shown here beside yours. eucalendar never connects to a service: to bring in what changed, import a newer export and it updates the one already here.")
            val files = store.calendars.filter { it.kind == Shelf.Kind.FILE }
            for (cal in files) CalRow(store, cal) { editing = cal.id }
            Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { host.pickCalendarFiles(::take) }) { EuLabel("Import a calendar file") }
                FilledTonalButton(onClick = { export("eucalendar.ics", store.exportAllText()) }) { EuLabel("Export everything") }
            }
            Note("“Export everything” writes yours and the imported ones into one calendar file any calendar can read.", Modifier.padding(top = 4.dp))

            val dev = host.deviceCalendars
            if (dev != null) {
                Spacer(Modifier.height(22.dp))
                EuSection("On this ${host.device}", "The calendars other apps already keep on this ${host.device} (a Google or Outlook account syncs its calendar here). " +
                    "eucalendar reads them where they are and changes nothing in them.")
                if (!store.settings.device) {
                    FilledTonalButton(onClick = { store.showDevice() }, modifier = Modifier.padding(top = 6.dp)) { EuLabel("Show the calendars on this ${host.device}") }
                    Note("Android asks once whether eucalendar may read them. Until you tap this, it has not asked and reads none.", Modifier.padding(top = 4.dp))
                } else {
                    if (store.deviceList.isEmpty()) Note("None found. Either no app keeps a calendar on this ${host.device}, or Android no longer lets eucalendar read them.", Modifier.padding(top = 4.dp))
                    for (d in store.deviceList) Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(dot(d.colour), CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            SelectionContainer { Text(d.name, style = MaterialTheme.typography.bodyMedium) }
                            if (d.account.isNotBlank() && d.account != d.name) Note(d.account)
                        }
                        EuSwitch(checked = d.id !in store.settings.deviceOff, onCheckedChange = { on -> store.set { copy(deviceOff = if (on) deviceOff - d.id else deviceOff + d.id) } })
                    }
                    TextButton(onClick = { store.set { copy(device = false) } }) { EuLabel("Stop showing them") }
                }
            }

            if (store.eumeterHere) {
                Spacer(Modifier.height(22.dp))
                EuSection("eumeter", "What eumeter will ring or remind you of, on its day. They stay eumeter's: tapping one opens it in its home.")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).background(dot(Dots.EUMETER), CircleShape))
                    Spacer(Modifier.width(12.dp))
                    EuSwitchRow("Alarms and reminders", store.settings.eumeterLayer, { on -> store.set { copy(eumeterLayer = on) } }, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(72.dp))
        }
    }

    if (naming) NameDialog("New calendar", "", "Add", onDismiss = { naming = false }) { store.addOwn(it); naming = false }
    editing?.let { id ->
        val cal = store.calendar(id)
        if (cal == null) editing = null else CalDialog(store, cal, onDismiss = { editing = null }, export = { export(cal.name.replace(Regex("[/\\\\:*?\"<>|]"), " ").trim().ifBlank { "calendar" } + ".ics", store.exportText(id)) },
            update = {
                host.pickCalendarFiles { picked ->
                    val (name, text) = picked.firstOrNull() ?: return@pickCalendarFiles
                    val inc = store.read(name, text)
                    if (inc == null) store.chips.say("“$name” is not a calendar file. Nothing was changed.") else store.calendar(id)?.let { store.importInto(inc, it) }
                }
            })
    }
    asks.firstOrNull()?.let { inc ->
        val match = inc.match?.let { store.calendar(it.id) }
        if (match == null) { asks.removeAt(0); store.importNew(inc) } else AlertDialog(
            onDismissRequest = { asks.removeAt(0); store.chips.say("“${inc.fileName}” was not imported.") },
            title = { Text("The same calendar again?") },
            text = {
                Text("“${inc.fileName}” looks like a newer export of “${match.name}”" +
                    (if (inc.shared > 0) " (${inc.shared} of its events are already there)" else " (the same name)") +
                    ". Update that one, so nothing is doubled, or add this as a calendar of its own?")
            },
            confirmButton = {
                Row {
                    TextButton(onClick = { asks.removeAt(0); store.importNew(inc) }) { EuLabel("Add as new") }
                    TextButton(onClick = { asks.removeAt(0); store.importInto(inc, match) }) { EuLabel("Update") }
                }
            },
            dismissButton = { TextButton(onClick = { asks.removeAt(0); store.chips.say("“${inc.fileName}” was not imported.") }) { EuLabel("Cancel") } },
        )
    }
}

@Composable
private fun CalRow(store: Store, cal: Shelf.Cal, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(dot(Dots.COLOURS[cal.colour.coerceIn(0, Dots.COLOURS.size - 1)]), CircleShape))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(cal.name, style = MaterialTheme.typography.bodyMedium)
            val n = store.eventsOf(cal.id).count { it.recurrenceId == null }
            val events = if (n == 1) "1 event" else "$n events"
            Text(
                if (cal.kind == Shelf.Kind.FILE && cal.importedAt > 0) "$events · read in ${DateTimeFormatter.ISO_LOCAL_DATE.format(Instant.ofEpochMilli(cal.importedAt).atZone(store.zone))}" else events,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        EuSwitch(checked = cal.on, onCheckedChange = { on -> store.change(cal.id) { copy(on = on) } })
    }
}

@Composable
private fun NameDialog(title: String, start: String, confirm: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { EuOutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onDone(name.trim()) }) { EuLabel(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** One calendar: its name, its dot, its place in the list, out as a file, and (asked first) away. */
@Composable
private fun CalDialog(store: Store, cal: Shelf.Cal, onDismiss: () -> Unit, export: () -> Unit, update: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var name by remember(cal.id) { mutableStateOf(cal.name) }
    var removing by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (name.isNotBlank() && name.trim() != cal.name) store.change(cal.id) { copy(name = name.trim()) }; onDismiss() },
        title = { Text(if (cal.kind == Shelf.Kind.OWN) "Your calendar" else "Imported calendar") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EuOutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Dots.COLOURS.forEachIndexed { i, rgb ->
                        Box(
                            Modifier.size(28.dp).background(dot(rgb), CircleShape)
                                .then(if (i == cal.colour) Modifier.border(2.dp, c.onSurface, CircleShape) else Modifier)
                                .clickable { store.change(cal.id) { copy(colour = i) } },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (cal.kind == Shelf.Kind.FILE) {
                    Note("Read from “${cal.source.ifBlank { "a file" }}”. Its events are not changed here. The file you picked was copied in; the original is not touched.")
                    TextButton(onClick = { onDismiss(); update() }) { EuLabel("Update from a newer file") }
                }
                TextButton(onClick = { onDismiss(); export() }) { EuLabel("Export as a calendar file") }
                Row {
                    TextButton(onClick = { store.move(cal.id, -1) }) { EuLabel("Move up") }
                    TextButton(onClick = { store.move(cal.id, 1) }) { EuLabel("Move down") }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                if (store.removable(cal.id)) TextButton(onClick = { removing = true }) { EuLabel("Remove", color = c.error) }
                else Note("Your last calendar stays: an event needs somewhere to go.")
            }
        },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank() && name.trim() != cal.name) store.change(cal.id) { copy(name = name.trim()) }; onDismiss() }) { EuLabel("Done") } },
    )
    if (removing) com.eumeter.look.EuConfirm(
        "Remove “${cal.name}”?", "Remove",
        onConfirm = { removing = false; onDismiss(); store.remove(cal.id) }, onDismiss = { removing = false },
        text = if (cal.kind == Shelf.Kind.OWN) "Its events go with it." else "Its events go from eucalendar. The file it came from is not touched.",
        destructive = true,
    )
}

// ── settings ─────────────────────────────────────────────────────────────

/**
 * "MY DAY ENDS AT" (Jim, 2026-12-21: "eucalendar should use user-set days for where to show things … 'saturday
 * night' goes until 4am sunday by the average persons manner of speech"). One setting, one wording.
 *
 * With eumeter on the device it IS eumeter's "Day change time": shown here, changed there, followed at once
 * (Store.dayEnd). Alone it is eucalendar's own, set with the family's time dial; midnight until chosen.
 */
@Composable
private fun DayEndSetting(store: Store) {
    val s = store.settings
    val end = store.dayEnd
    var picking by remember { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(DAY_END_SETTING, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            // the setting's own field shows the time even while the clock is hidden elsewhere: it is the thing being set
            if (s.dayFollowsEumeter) Text("%02d:%02d".format(end / 60, end % 60), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 12.dp))
            else TextButton(onClick = { picking = true }) { Text("%02d:%02d".format(end / 60, end % 60), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false) }
        }
        Note(
            (if (end == 0) "Midnight: a day here is the calendar's date. Set it later and a late night stays with its day."
            else "Anything before ${dayEndWords(end)} is shown as part of the day before: a party from 22:00 to 03:00 is one evening, and “today” turns at ${dayEndWords(end)}.") +
                " The real date and time are always shown beside it (a 01:00 Sunday flight under Saturday reads “" +
                com.eumeter.common.FamilyCalendar.dayMark(java.time.LocalDate.of(2026, 12, 27)) + " 01:00”), and nothing written in a calendar file changes. All-day events stay on their dates." +
                (if (s.dayFollowsEumeter) " This is eumeter's “Day change time”: change it in eumeter's settings and eucalendar follows." else ""),
        )
    }
    if (picking) com.eumeter.ui.time.TimePickerDialog(value = "%02d:%02d".format(end / 60, end % 60), onPick = { t ->
        com.eumeter.common.FamilyDay.minuteOf(t)?.let { m -> store.set { copy(dayEnd = m) } }
    }, onDismiss = { picking = false })
}

internal val DAY_NAMES = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

/** The family's settings pages (eu-look EuSettingsPages): groups on the first page, search over every setting's words. */
@Composable
internal fun SettingsScreen(store: Store, pages: EuSettingsState, back: () -> Unit) {
    val host = LocalCalHost.current
    val s = store.settings
    val groups = listOf(
        EuSettingsGroup(
            "look", "Look", "Dark or light, and the tones.", Icons.Outlined.Palette,
            listOf(EuSetting("Theme", "dark light appearance"), EuSetting("Tones", "colour tide warm")),
        ) {
            EuSettingAnchor("Theme") { EuThemeRow(device = host.device) }
            EuSettingAnchor("Tones") { EuTonesRow() }
        },
        EuSettingsGroup(
            "calendar", "The calendar", "The day a week starts on, when your day ends, the reminder a new event begins with.", Icons.Outlined.CalendarMonth,
            listOf(EuSetting("Week starts on", "monday sunday first day"), EuSetting(DAY_END_SETTING, "midnight day change starts late night after eumeter 04:00"), EuSetting("Reminder for a new event", "default before minutes eumeter")),
        ) {
            EuSettingAnchor("Week starts on") {
                Pick("Week starts on", DAY_NAMES[Shelf.DAYS.indexOf(s.weekStart).coerceAtLeast(0)], Shelf.DAYS.mapIndexed { i, d -> d to DAY_NAMES[i] }) { d -> store.set { copy(weekStart = d) } }
                Note("eucalendar's own setting. eumeter's week start is set in eumeter; the two are not tied together yet.")
            }
            Spacer(Modifier.height(10.dp))
            EuSettingAnchor(DAY_END_SETTING) { DayEndSetting(store) }
            Spacer(Modifier.height(10.dp))
            EuSettingAnchor("Reminder for a new event") {
                Pick("Reminder for a new event", ReminderChoices.choiceWords(s.defaultReminder), (ReminderChoices.CHOICES + s.defaultReminder).distinct().map { it to ReminderChoices.choiceWords(it) }) { m -> store.set { copy(defaultReminder = m) } }
                Note("Kept with the event and written to its file. " + reminderAbout(store.eumeterHere, store.eumeterTakesSets, host.device))
            }
        },
        EuSettingsGroup(
            "family", "With eumeter", "What eucalendar shows of eumeter's, and what it lends to eumeter's calendar.", Icons.Outlined.Link,
            listOf(EuSetting("Show eumeter's alarms and reminders", "layer rings"), EuSetting("Show my events in eumeter's calendar", "dropdown glance top bar lend")),
        ) {
            if (!store.eumeterHere) Note("eumeter is not on this ${host.device}, or is not answering. These do nothing until it is; eucalendar works the same without it.", Modifier.padding(bottom = 8.dp))
            EuSettingAnchor("Show eumeter's alarms and reminders") {
                EuSwitchRow("Show eumeter's alarms and reminders", s.eumeterLayer, { on -> store.set { copy(eumeterLayer = on) } },
                    about = "On their days, as a quiet layer. Read each time from eumeter and never kept here; tapping one opens it in its home.")
            }
            EuSettingAnchor("Show my events in eumeter's calendar") {
                EuSwitchRow("Show my events in eumeter's calendar", s.lendToEumeter, { on -> store.set { copy(lendToEumeter = on) } },
                    about = "The calendar that drops down from eumeter's top bar marks the days with events and names them, with a row that opens eucalendar. " +
                        "eumeter asks each time it opens and keeps nothing; only eumeter is answered." +
                        (if (host.deviceCalendars == null) " On a computer this works while eucalendar is running." else ""))
            }
        },
        EuSettingsGroup(
            "about", "About", "What eucalendar is, and where it keeps things.", Icons.Outlined.Info,
            listOf(EuSetting("Where the calendars are kept", "files folder ics data"), EuSetting("No internet", "network offline privacy")),
        ) {
            EuSettingAnchor("No internet") {
                Column {
                    Text("No internet", style = MaterialTheme.typography.bodyMedium)
                    Note("eucalendar has no way to reach a network. Calendars come in as files you pick" +
                        (if (host.deviceCalendars != null) ", or from the calendars other apps already keep on this ${host.device}" else "") + ".")
                }
            }
            Spacer(Modifier.height(10.dp))
            EuSettingAnchor("Where the calendars are kept") {
                Column {
                    Text("Where the calendars are kept", style = MaterialTheme.typography.bodyMedium)
                    Note("One plain calendar file (.ics) per calendar, in ${host.dataDir.path}/cal, and the list of them in calendars.json beside it.")
                }
            }
        },
    )
    EuSettingsPages(groups, pages, onBack = back)
}

package com.eumeter.eucalendar.shared

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eucalendar.core.Event
import com.eumeter.eucalendar.core.EvTime
import com.eumeter.eucalendar.core.Freq
import com.eumeter.eucalendar.core.Layer
import com.eumeter.eucalendar.core.Recurrence
import com.eumeter.eucalendar.core.ReminderChoices
import com.eumeter.eucalendar.core.Rrule
import com.eumeter.eucalendar.core.Shelf
import com.eumeter.eucalendar.core.Shown
import com.eumeter.eucalendar.core.WeekdayNum
import com.eumeter.look.EuClock
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import com.eumeter.ui.time.DatePickDialog
import com.eumeter.ui.time.SegmentedSelector
import com.eumeter.ui.time.TimePickerDialog
import com.eumeter.ui.time.WeekdayRow
import com.eumeter.ui.time.isoDateLabel
import com.eumeter.ui.util.ALARM_DAY_KEYS
import com.eumeter.ui.util.AlarmEditItem
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

// ── one event, looked at ─────────────────────────────────────────────────

/**
 * AN EVENT'S PAGE. Everything on it can be selected and copied. An own event
 * has Edit and Delete; an imported one says where it came from and how it
 * changes (a newer export); one of the phone's says it is changed in its own
 * app. (eumeter's rows have their own page: EumeterPages.kt.)
 */
@Composable
internal fun DetailScreen(store: Store, row: Shown, day: LocalDate, back: () -> Unit, edit: (String, Event) -> Unit) {
    val host = LocalCalHost.current
    val c = MaterialTheme.colorScheme
    val e = row.occurrence?.event
    val own = row.layer == Layer.OWN && e != null
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        EuTopBar(if (own) "Event" else if (row.layer == Layer.DEVICE) "On this ${host.device}" else "From a calendar file", back) {
            if (own && e != null) {
                // an occurrence that was changed by itself is edited as the whole event it belongs to
                val whole = store.eventsOf(row.calendarId).firstOrNull { it.uid == e.uid && it.recurrenceId == null } ?: e
                IconButton(onClick = { edit(row.calendarId, whole) }) { Icon(EuIcons.Edit, "Edit") }
                IconButton(onClick = { asking = true }) { EuDeleteIcon("Delete") }
            }
        }
        SelectionContainer(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text(row.title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(10.dp))
                // THE REAL DATES, as the clock and the file have them: never the day it is shown under
                val (from, to) = com.eumeter.eucalendar.core.Agenda.clockDays(row, store.zone)
                val days = if (from == to) dayWords(from) else dayWords(from) + " – " + dayWords(to)
                Text(days, style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (row.allDay) "All day" else if (row.startMs == row.endMs) EuClock.time(com.eumeter.eucalendar.core.Agenda.clock(row.startMs, store.zone))
                    else EuClock.time(com.eumeter.eucalendar.core.Agenda.clock(row.startMs, store.zone) + " – " + com.eumeter.eucalendar.core.Agenda.clock(row.endMs, store.zone)),
                    style = MaterialTheme.typography.bodyLarge,
                )
                // a late night's: said where it is shown, and why
                if (!row.allDay && row.firstDay != from) Text(
                    "Shown under ${dayWords(row.firstDay)}: " + EuClock.pattern("your day ends at ${dayEndWords(store.dayEnd)}.", "your day ends after midnight."),
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                // the event's own clock, when it is not this device's
                if (row.zoneNote.isNotBlank() && !EuClock.hidden) Text(row.zoneNote, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                if (e != null) {
                    val master = store.eventsOf(row.calendarId).firstOrNull { it.uid == e.uid && it.recurrenceId == null } ?: e
                    master.rrule?.let { Line("Repeats", Recurrence.words(it, master.start.date)) }
                    if (master.repeatNotRead) Line("Repeats", "In a way eucalendar does not read yet, so it is shown once. Its rule is kept as written: ${master.rruleRaw}")
                    if (e.recurrenceId != null) Line("This day", "Changed by itself: the rest of the repeat is as it was.")
                    if (e.status == "TENTATIVE") Line("Status", "Tentative")
                }
                if (row.place.isNotBlank()) PlaceLine(store, row.place)
                if (row.note.isNotBlank()) Line("Note", row.note)
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(Color(0xFF000000 or row.colour.toLong()), CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(row.calendarName, style = MaterialTheme.typography.bodyMedium)
                }
                val cal = store.calendar(row.calendarId)
                Text(
                    when (row.layer) {
                        Layer.OWN -> "One of your own calendars, kept on this ${host.device}."
                        Layer.FILE -> "Read from the calendar file “${cal?.source?.ifBlank { null } ?: "a file"}”. It is not changed here: import a newer export of that calendar and this follows."
                        Layer.DEVICE -> "One of the calendars already on this ${host.device}. eucalendar only reads it: change it in the app it belongs to."
                        Layer.EUMETER -> "eumeter's."
                    },
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                )
                if (row.layer == Layer.DEVICE) androidx.compose.foundation.text.selection.DisableSelection {
                    FilledTonalButton(onClick = { if (!host.openDeviceEvent(row)) store.chips.say("No calendar app on this ${host.device} opened it.") }, modifier = Modifier.padding(top = 10.dp)) { EuLabel("Open in its own app") }
                }
                if (e?.reminderMin != null) {
                    Spacer(Modifier.height(14.dp))
                    if (own) {
                        Line("Reminder", ReminderChoices.choiceWords(e.reminderMin))
                        // without eumeter: one muted line, no more (with it, the action below says the same)
                        if (!store.eumeterHere) Text(reminderAbout(false, host.device), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    } else Line("Reminder", "The file asks for one ${ReminderChoices.choiceWords(e.reminderMin).replaceFirstChar { it.lowercase() }}. eucalendar does not remind for imported calendars: the service it came from does.")
                }
                if (own && e != null && store.eumeterHere) {
                    Spacer(Modifier.height(14.dp))
                    // THE WAY A REMINDER REACHES THE PERSON: eumeter's own engine reminds; a tile of reminders keeps it
                    // (the family's capture ask). eucalendar shows nothing of its own.
                    androidx.compose.foundation.text.selection.DisableSelection {
                        FilledTonalButton(onClick = { store.remindInEumeter(row.calendarId, e) }) { EuLabel("Remind me in eumeter") }
                    }
                    Text("eucalendar does not remind by itself: eumeter does. This hands eumeter one reminder for the next time this happens" +
                        (if (e.reminderMin != null) " (${ReminderChoices.choiceWords(e.reminderMin).replaceFirstChar { it.lowercase() }})" else " (when it starts)") +
                        "; eumeter asks before it adds it. A later change to the event here does not follow it there.",
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
        }
    }
    if (asking && e != null) {
        val occurrence = row.occurrence
        val master = store.eventsOf(row.calendarId).firstOrNull { it.uid == e.uid && it.recurrenceId == null } ?: e
        if (master.repeats && occurrence != null) AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Delete") },
            text = { Text("“${row.title}” repeats. Delete only ${dayWords(com.eumeter.eucalendar.core.Agenda.clockDays(row, store.zone).first)}, or every day of it?") },
            confirmButton = {
                Row {
                    TextButton(onClick = { asking = false; store.deleteOccurrence(row.calendarId, occurrence); back() }) { EuLabel("This day") }
                    TextButton(onClick = { asking = false; store.deleteEvent(row.calendarId, master); back() }) { EuLabel("Every day", color = c.error) }
                }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { EuLabel("Cancel") } },
        ) else EuConfirm("Delete “${row.title}”?", "Delete", onConfirm = { asking = false; store.deleteEvent(row.calendarId, master); back() }, onDismiss = { asking = false }, destructive = true)
    }
}

@Composable
private fun Line(label: String, text: String) {
    Spacer(Modifier.height(10.dp))
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    com.eumeter.look.EuLinkedText(text)
}

/** Where it is: a web address in it opens in the browser; a place of the world opens in the person's map app, or is copied where there is none. */
@Composable
private fun PlaceLine(store: Store, place: String) {
    val host = LocalCalHost.current
    Line("Place", place)
    if (com.eumeter.look.euAddresses(place).isNotEmpty()) return
    androidx.compose.foundation.text.selection.DisableSelection {
        if (host.device == "phone") TextButton(onClick = { if (!host.openMap(place)) store.chips.say("No map app on this phone opened it.") }) { EuLabel("Show on a map") }
        else TextButton(onClick = { host.copy(place); store.chips.say("Place copied.") }) { EuLabel("Copy the place") }
    }
}

// ── adding and changing ──────────────────────────────────────────────────

private fun iso(d: LocalDate) = d.toString()
private fun hhmm(t: LocalTime) = "%02d:%02d".format(t.hour, t.minute)
private fun dateOf(iso: String): LocalDate? = runCatching { LocalDate.parse(iso) }.getOrNull()
private fun timeOf(hhmm: String): LocalTime? = runCatching { LocalTime.parse(hhmm) }.getOrNull()

/** What the editor's repeat row reads of [r]: the plain kinds it can show; anything richer stays "as it is". */
private fun plainKind(r: Rrule?, start: LocalDate): String = when {
    r == null -> "none"
    r.byMonth.isNotEmpty() || r.byMonthDay.isNotEmpty() || r.bySetPos.isNotEmpty() || r.byDay.any { it.ordinal != 0 } -> "kept"
    r.freq == Freq.DAILY && r.byDay.isEmpty() -> "daily"
    r.freq == Freq.WEEKLY -> "weekly"
    r.freq == Freq.MONTHLY && r.byDay.isEmpty() -> "monthly"
    r.freq == Freq.YEARLY && r.byDay.isEmpty() -> "yearly"
    else -> "kept"
}

/**
 * THE EVENT EDITOR: a title, all day or from–to, a place, a note, how it
 * repeats, a reminder before it, and which of your calendars it is in.
 *
 * The day and time pickers, the segmented chooser and the weekday row are
 * eumeter's own (ui-core time/ScheduleFields.kt): one component per control.
 * eumeter's whole schedule editor is an alarm's ("rings once, then switches
 * off", every N minutes, a random window) and has no "every year" or "until";
 * so the repeat row here is built from its parts, not a second picker.
 *
 * A repeat this editor cannot show (the 2nd Tuesday, the last weekday: read
 * from a file or written elsewhere) is KEPT AS IT IS unless the person picks
 * another kind. A repeating event is edited as a whole; one day of it can be
 * deleted from its page, not changed by itself (v1).
 */
@Composable
internal fun EditorScreen(store: Store, calId: String?, event: Event?, day: LocalDate, done: (saved: Boolean) -> Unit) {
    val host = LocalCalHost.current
    val c = MaterialTheme.colorScheme
    val own = store.ownCalendars
    val deviceZone = remember { store.zone }
    val startOf = event?.start
    val endOf = event?.endOrDefault
    var title by remember { mutableStateOf(event?.summary.orEmpty()) }
    var allDay by remember { mutableStateOf(event?.allDay ?: false) }
    val nextHour = remember { LocalTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0) }
    // A NEW EVENT IS ADDED TO THE PERSON'S DAY [day]: a time before that day ends is on the next calendar date
    // (01:00 added to Saturday is written Sunday 01:00), and the fields show that real date. The date follows
    // the time this way until the person picks a date by hand.
    val dayEnd = store.dayEnd
    fun clockDate(t: LocalTime) = com.eumeter.eucalendar.core.Agenda.clockDate(day, t, dayEnd)
    var dateFollows by remember { mutableStateOf(event == null) }
    var startDate by remember { mutableStateOf(iso(startOf?.date ?: clockDate(nextHour))) }
    var startTime by remember { mutableStateOf(hhmm(startOf?.time ?: nextHour)) }
    // an all-day event's kept end is the day AFTER its last day: the field shows the last day
    var endDate by remember { mutableStateOf(iso(if (event?.allDay == true) endOf!!.date.minusDays(1) else endOf?.date ?: clockDate(nextHour).let { if (nextHour.hour == 23) it.plusDays(1) else it })) }
    var endTime by remember { mutableStateOf(hhmm(endOf?.time ?: nextHour.plusHours(1))) }
    var place by remember { mutableStateOf(event?.location.orEmpty()) }
    var note by remember { mutableStateOf(event?.description.orEmpty()) }
    val rule = event?.rrule
    var repeat by remember { mutableStateOf(plainKind(rule, startOf?.date ?: day)) }
    var every by remember { mutableStateOf((rule?.interval ?: 1).toString()) }
    var week by remember {
        val days = rule?.byDay?.map { ALARM_DAY_KEYS[it.day.value - 1] }?.ifEmpty { null } ?: listOf(ALARM_DAY_KEYS[(startOf?.date ?: day).dayOfWeek.value - 1])
        mutableStateOf(AlarmEditItem(type = "weekly", weekdays = days))
    }
    var ends by remember { mutableStateOf(if (rule?.count != null) "after" else if (rule?.until != null) "on" else "never") }
    var untilDate by remember { mutableStateOf(iso(rule?.until?.date ?: (startOf?.date ?: day).plusMonths(3))) }
    var count by remember { mutableStateOf((rule?.count ?: 10).toString()) }
    var reminder by remember { mutableStateOf(if (event != null) event.reminderMin else store.settings.defaultReminder) }
    var inCal by remember { mutableStateOf(calId?.takeIf { id -> own.any { it.id == id } } ?: own.firstOrNull()?.id ?: Shelf.FIRST_ID) }
    var problem by remember { mutableStateOf("") }
    // the zone its times are in: the event's own when it has one, else this device's
    val zoneId = startOf?.zone ?: if (event != null && startOf?.floating == true) null else deviceZone.id

    fun save() {
        val sd = dateOf(startDate); val ed = dateOf(endDate)
        val st = timeOf(startTime); val et = timeOf(endTime)
        if (sd == null || ed == null || (!allDay && (st == null || et == null))) { problem = "A day or a time is not one. Nothing was saved."; return }
        fun at(d: LocalDate, t: LocalTime?) = if (allDay || t == null) EvTime(d) else EvTime(d, t, zoneId, zoneId?.takeIf { it != "UTC" }?.let { startOf?.tzid ?: it })
        val start = at(sd, st)
        val end = if (allDay) EvTime(ed.plusDays(1)) else at(ed, et)
        if (allDay && ed < sd) { problem = "It ends before it starts. Nothing was saved."; return }
        if (!allDay && end.instant(deviceZone) < start.instant(deviceZone)) { problem = "It ends before it starts. Nothing was saved."; return }
        val n = every.trim().toIntOrNull()?.takeIf { it in 1..999 }
        val times = count.trim().toIntOrNull()?.takeIf { it in 1..9999 }
        val until = dateOf(untilDate)
        if (repeat !in setOf("none", "kept")) {
            if (n == null) { problem = "“Every” needs a number from 1. Nothing was saved."; return }
            if (ends == "after" && times == null) { problem = "“After” needs a number of times. Nothing was saved."; return }
            if (ends == "on" && (until == null || until < sd)) { problem = "It would stop repeating before it starts. Nothing was saved."; return }
        }
        val newRule: Rrule? = when (repeat) {
            "none" -> null
            "kept" -> rule
            else -> Rrule(
                freq = when (repeat) { "daily" -> Freq.DAILY; "weekly" -> Freq.WEEKLY; "monthly" -> Freq.MONTHLY; else -> Freq.YEARLY },
                interval = n ?: 1,
                count = if (ends == "after") times else null,
                until = if (ends == "on" && until != null) {
                    // a date for an all-day event; for a timed one the last moment of that day, written in UTC as the format asks
                    if (allDay) EvTime(until) else until.atTime(23, 59, 59).atZone(start.zoneId(deviceZone)).withZoneSameInstant(ZoneOffset.UTC).let { EvTime(it.toLocalDate(), it.toLocalTime(), "UTC") }
                } else null,
                byDay = if (repeat == "weekly") week.weekdays.mapNotNull { k -> ALARM_DAY_KEYS.indexOf(k).takeIf { it >= 0 }?.let { WeekdayNum(0, DayOfWeek.of(it + 1)) } }.sortedBy { it.day } else emptyList(),
                wkst = rule?.wkst ?: DayOfWeek.MONDAY,
            )
        }
        val e = (event ?: Event(uid = java.util.UUID.randomUUID().toString() + "@eucalendar", start = start)).copy(
            summary = title.trim(), location = place.trim(), description = note.trim(), start = start, end = end,
            rrule = newRule, rruleRaw = newRule?.format() ?: if (repeat == "kept") event?.rruleRaw else null,
            reminderMin = reminder,
        )
        store.saveEvent(inCal, e, wasIn = calId.takeIf { event != null }, wasKey = event?.key); done(true)
    }

    Column(Modifier.fillMaxSize()) {
        EuTopBar(if (event == null) "New event" else "Edit event", { done(false) }) {
            FilledTonalButton(onClick = ::save, modifier = Modifier.padding(end = 8.dp)) { EuLabel("Save") }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).widthIn(max = 640.dp)) {
            // a new event is ready to be typed, and the keyboard's own Done saves it
            val typing = remember { androidx.compose.ui.focus.FocusRequester() }
            if (event == null) androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { typing.requestFocus() } }
            EuOutlinedTextField(title, { title = it }, Modifier.fillMaxWidth().focusRequester(typing), label = { Text("Title") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { save() }))
            Spacer(Modifier.height(8.dp))
            EuSwitchRow("All day", allDay, { allDay = it })
            WhenRow("Starts", startDate, startTime.takeIf { !allDay }, onDate = { d ->
                // the end keeps its distance from the start
                val was = dateOf(startDate); val now = dateOf(d); val end = dateOf(endDate)
                if (was != null && now != null && end != null) endDate = iso(end.plusDays(java.time.temporal.ChronoUnit.DAYS.between(was, now)))
                startDate = d; dateFollows = false
            }, onTime = { t ->
                // still on the day it was added to: a time after midnight takes the next calendar date, and the end goes with it
                val wasDate = dateOf(startDate); val picked = timeOf(t)
                if (dateFollows && !allDay && wasDate != null && picked != null) clockDate(picked).let { d ->
                    if (d != wasDate) { dateOf(endDate)?.let { e -> endDate = iso(e.plusDays(java.time.temporal.ChronoUnit.DAYS.between(wasDate, d))) }; startDate = iso(d) }
                }
                val was = timeOf(startTime); val now = timeOf(t); val end = timeOf(endTime)
                if (was != null && now != null && end != null && startDate == endDate) {
                    val moved = end.plusMinutes(java.time.Duration.between(was, now).toMinutes())
                    // only while it stays inside the day: a length is never wrapped round midnight unasked
                    if (moved > now) endTime = hhmm(moved)
                }
                startTime = t
            })
            WhenRow("Ends", endDate, endTime.takeIf { !allDay }, onDate = { endDate = it; dateFollows = false }, onTime = { endTime = it })
            // SAID BEFORE SAVING: a start after midnight is on that calendar date, and stands in the night before
            if (!allDay) {
                val sd = dateOf(startDate); val st = timeOf(startTime)
                if (sd != null && st != null) {
                    val under = com.eumeter.common.FamilyDay.dateOf(java.time.LocalDateTime.of(sd, st), dayEnd)
                    if (under != sd) Text(
                        "This is ${dayWords(sd)} at $startTime on the clock, and is written so. It is shown in ${under.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())}'s night, because your day ends at ${dayEndWords(dayEnd)}.",
                        style = MaterialTheme.typography.bodySmall, color = c.onSurface, modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
            if (!allDay) Text(
                if (zoneId == null) "A floating time: read on whatever clock the ${host.device} shows."
                else if (zoneId == deviceZone.id) "Times are this ${host.device}'s (${deviceZone.id})." else "Times are in $zoneId, the zone this event was made in.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            EuOutlinedTextField(place, { place = it }, Modifier.fillMaxWidth(), label = { Text("Place") }, singleLine = true)
            Spacer(Modifier.height(8.dp))
            EuOutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 2, maxLines = 8)
            Spacer(Modifier.height(14.dp))

            Text("Repeat", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            SegmentedSelector(
                label = null,
                options = listOfNotNull("none" to "Never", "daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly", "yearly" to "Yearly", if (plainKind(rule, day) == "kept") "kept" to "As it is" else null),
                selected = repeat, onSelect = { repeat = it },
            )
            if (repeat == "kept" && rule != null) Text(Recurrence.words(rule, startOf?.date ?: day) + ". Kept as it is; choose another kind to change it.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            if (repeat !in setOf("none", "kept")) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Every", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(8.dp))
                    EuOutlinedTextField(every, { every = it.filter(Char::isDigit).take(3) }, Modifier.width(76.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Spacer(Modifier.width(8.dp))
                    val unit = when (repeat) { "daily" -> "day"; "weekly" -> "week"; "monthly" -> "month"; else -> "year" }
                    Text(if (every.trim() == "1") unit else unit + "s", style = MaterialTheme.typography.bodyMedium)
                }
                if (repeat == "weekly") { Spacer(Modifier.height(6.dp)); WeekdayRow(week) { change -> week = week.change() } }
                if (repeat == "monthly") Text("On day ${dateOf(startDate)?.dayOfMonth ?: ""} of the month. A month without that day is skipped.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(8.dp))
                SegmentedSelector(label = "Ends", options = listOf("never" to "Never", "on" to "On a day", "after" to "After"), selected = ends, onSelect = { ends = it })
                if (ends == "on") WhenRow("Last day", untilDate, null, onDate = { untilDate = it }, onTime = {})
                if (ends == "after") Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    EuOutlinedTextField(count, { count = it.filter(Char::isDigit).take(4) }, Modifier.width(88.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Spacer(Modifier.width(8.dp))
                    Text(if (count.trim() == "1") "time" else "times", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(14.dp))

            Pick("Reminder", ReminderChoices.choiceWords(reminder), (ReminderChoices.CHOICES + reminder).distinct().map { it to ReminderChoices.choiceWords(it) }) { reminder = it }
            if (reminder != null) Text(reminderAbout(store.eumeterHere, host.device), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            if (own.size > 1) Pick("Calendar", own.firstOrNull { it.id == inCal }?.name.orEmpty(), own.map { it.id to it.name }) { inCal = it }
            if (problem.isNotBlank()) Text(problem, style = MaterialTheme.typography.bodyMedium, color = c.error, modifier = Modifier.padding(top = 10.dp))
            Spacer(Modifier.height(72.dp))
        }
    }
}

/** A day, and a time beside it when there is one: the family's calendar and dial (ui-core DatePickDialog, TimePickerDialog). */
@Composable
private fun WhenRow(label: String, date: String, time: String?, onDate: (String) -> Unit, onTime: (String) -> Unit) {
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = { pickDate = true }) { Text(isoDateLabel(date), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
        // the editor's own field shows the time even while the clock is hidden elsewhere: it is the thing being set
        if (time != null) TextButton(onClick = { pickTime = true }) { Text(time, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false) }
    }
    if (pickDate) DatePickDialog(value = date, onPick = { if (it.isNotBlank()) onDate(it) }, onDismiss = { pickDate = false })
    if (pickTime && time != null) TimePickerDialog(value = time, onPick = onTime, onDismiss = { pickTime = false })
}

/** One of a few, in a menu: the row shows the chosen one. In the order given, never sorted. */
@Composable
internal fun <T> Pick(label: String, chosen: String, options: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Box {
            TextButton(onClick = { open = true }) { EuLabel(chosen) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for ((value, words) in options) EuMenuItem(text = { EuLabel(words) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}

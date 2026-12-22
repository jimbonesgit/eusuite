package com.eumeter.eucalendar.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eucalendar.core.Agenda
import com.eumeter.eucalendar.core.Event
import com.eumeter.eucalendar.core.Hours
import com.eumeter.look.EuViewPick
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.eumeter.eucalendar.core.Layer
import com.eumeter.eucalendar.core.Shelf
import com.eumeter.eucalendar.core.Shown
import com.eumeter.look.EuChipHost
import com.eumeter.look.EuClock
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuShapes
import com.eumeter.look.EuTheme
import com.eumeter.look.EuThemeChoice
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** A page above the month. */
sealed interface Page {
    /** One row, looked at on [day]. */
    data class Detail(val row: Shown, val day: LocalDate) : Page
    /** One of eumeter's alarms or reminders, whole, to read and change (EumeterPages.kt). */
    data class Eumeter(val row: Shown) : Page
    /** A new event on [day] ([event] null; [at]: the time of the slot pressed in a column of hours), or an own event being changed. */
    data class Edit(val calId: String?, val event: Event?, val day: LocalDate, val at: java.time.LocalTime? = null) : Page
    data object Calendars : Page
    data object Settings : Page
}

/**
 * EUCALENDAR, every screen (docs/EUCALENDAR.md §5): the month with the day
 * under it (beside it in a wide window), and above them an event's page, its
 * editor, the calendars' list and the settings. The same on the phone and
 * the computer; Back is the host's (Android's back, the window's Escape).
 */
@Composable
fun CalendarApp(store: Store) {
    val host = LocalCalHost.current
    val stack = remember { mutableStateListOf<Page>() }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selected by remember { mutableStateOf(LocalDate.now()) }
    // it opens on the person's today: at 01:00 with a day that ends at 04:00 that is still yesterday's date, known
    // once the settings are read (and once more when eumeter says its own day change for the first time)
    var movedByHand by remember { mutableStateOf(false) }
    LaunchedEffect(store.ready, store.dayEnd) {
        if (store.ready && !movedByHand && store.wantedDay == null && store.wantedEvent == null) store.today().let { selected = it; month = YearMonth.from(it) }
    }
    val settingsPages = com.eumeter.look.rememberEuSettingsState()
    // an event a link opened (a reminder of eumeter's) is a visit: left, the app it was tapped in is back
    var visit by remember { mutableStateOf(false) }
    var dayVisit by remember { mutableStateOf(false) }
    fun back() {
        val had = stack.isNotEmpty()
        if (had) stack.removeAt(stack.lastIndex)
        // a link to a day is left from the month itself; a page opened over it goes back to it first
        if (visit && stack.isEmpty() && !(had && dayVisit)) { visit = false; dayVisit = false; host.giveBack() }
    }
    host.Back(stack.isNotEmpty() || dayVisit) { if (stack.lastOrNull() != Page.Settings || !settingsPages.back()) back() }

    // a family link: eu://eucalendar/day/<date> (eumeter's "Open eucalendar"), eu://eucalendar/event/<calendar>/<uid> (a reminder's link)
    LaunchedEffect(store.wantedDay) {
        store.wantedDay?.let { movedByHand = true; selected = it; month = YearMonth.from(it); stack.clear(); visit = true; dayVisit = host.device == "phone"; store.wantedDay = null }
    }
    LaunchedEffect(store.handed) { if (store.handed != null && stack.lastOrNull() != Page.Calendars) { stack.clear(); visit = false; dayVisit = false; stack.add(Page.Calendars) } }
    LaunchedEffect(store.wantedEvent, store.ready) {
        val link = store.wantedEvent ?: return@LaunchedEffect
        val (calId, uid) = com.eumeter.common.FamilyCalendar.eventOf(link) ?: run { store.wantedEvent = null; return@LaunchedEffect }
        val on = com.eumeter.common.FamilyCalendar.eventDay(link)
        if (!store.ready) return@LaunchedEffect
        store.wantedEvent = null; dayVisit = false; movedByHand = true
        // the day the link was tapped on, as it stands there now (the only way to one of the phone's own events)
        if (on != null) store.rows(on, on).firstOrNull { it.calendarId == calId && Agenda.eventId(it) == uid }?.let {
            selected = on; month = YearMonth.from(on); stack.clear(); stack.add(Page.Detail(it, on)); visit = true
            return@LaunchedEffect
        }
        val e = store.eventsOf(calId).firstOrNull { it.uid == uid && it.recurrenceId == null } ?: store.eventsOf(calId).firstOrNull { it.uid == uid }
        if (e == null) { store.chips.say("That event is not in eucalendar any more."); return@LaunchedEffect }
        val next = com.eumeter.eucalendar.core.Occurrences.nextStart(store.eventsOf(calId), e, System.currentTimeMillis() - 3_600_000L, store.zone, dayEnd = store.dayEnd)
        // the person's day it stands under (a 01:00 start under the day before, while the day ends later)
        val day = next?.firstDay ?: if (e.allDay) e.start.date else Agenda.dayOf(e.start.instant(store.zone).toEpochMilli(), store.zone, store.dayEnd)
        selected = day; month = YearMonth.from(day); stack.clear()
        store.rows(day, day).firstOrNull { it.calendarId == calId && it.occurrence?.event?.uid == uid }?.let { stack.add(Page.Detail(it, day)); visit = true }
    }

    Box(Modifier.fillMaxSize()) {
        com.eumeter.look.EuPageMotion(stack.lastOrNull(), stack.size) { p -> when (p) {
            null -> MonthScreen(store, month, { movedByHand = true; month = it }, selected, { movedByHand = true; selected = it; if (YearMonth.from(it) != month) month = YearMonth.from(it) }, open = { stack.add(it) },
                // the day's end, from the day itself: Settings › The calendar › My day ends at
                toDayEnd = { settingsPages.go("calendar", DAY_END_SETTING); stack.add(Page.Settings) })
            is Page.Detail -> DetailScreen(store, p.row, p.day, back = ::back, edit = { calId, e -> stack.add(Page.Edit(calId, e, p.day)) })
            is Page.Eumeter -> EumeterScreen(store, p.row, back = ::back)
            is Page.Edit -> EditorScreen(store, p.calId, p.event, p.day, at = p.at, done = { saved ->
                back()
                // the page under an edited event showed what it was: back to the day, which shows what it is
                if (saved && stack.lastOrNull() is Page.Detail) back()
            })
            Page.Calendars -> CalendarsScreen(store, back = ::back)
            Page.Settings -> SettingsScreen(store, settingsPages, back = ::back)
        } }
        EuChipHost(store.chips, Modifier.align(Alignment.BottomCenter))
    }
}

internal fun weekStartOf(code: String): DayOfWeek = DayOfWeek.of((Shelf.DAYS.indexOf(code).takeIf { it >= 0 } ?: 0) + 1)

/** java.util.Calendar's day constant (SUNDAY = 1) for [d], as ui-core's monthGrid takes it. */
internal fun calendarConst(d: DayOfWeek): Int = d.value % 7 + 1

internal val DAY_TITLE: DateTimeFormatter = DateTimeFormatter.ofPattern(com.eumeter.common.EuDate.WITH_LONG_DAY)

/** "Tuesday 2026/12/08" (EuDate: the family's one way to show a date). */
internal fun dayWords(d: LocalDate): String = DAY_TITLE.format(d)

/** When a row is, on [day]: "All day", or its times as the clock reads them (a dash while eumeter hides the clock). */
@Composable
internal fun spanWords(store: Store, s: Shown, day: LocalDate): String {
    val words = Agenda.span(s, day, store.zone)
    return if (words == "All day") words else EuClock.time(words)
}

/** Today as the person's day (it turns when their day ends, not at midnight), kept true while the window stays open over that moment. */
@Composable
internal fun today(store: Store): LocalDate {
    val t by produceState(store.today(), store.dayEnd) { while (true) { value = store.today(); delay(30_000) } }
    return t
}

/** The setting's one name, wherever it is said. */
internal const val DAY_END_SETTING = "My day ends at"

/** "04:00", or "midnight": a day's end as the setting and the day say it. */
internal fun dayEndWords(minute: Int): String = if (minute == 0) "midnight" else "%02d:%02d".format(minute / 60, minute % 60)

// ── the month ────────────────────────────────────────────────────────────

@Composable
private fun MonthScreen(
    store: Store, month: YearMonth, onMonth: (YearMonth) -> Unit, selected: LocalDate, onSelect: (LocalDate) -> Unit, open: (Page) -> Unit,
    toDayEnd: () -> Unit,
) {
    val host = LocalCalHost.current
    val today = today(store)
    val view = store.settings.view
    val weekStart = weekStartOf(store.settings.weekStart)
    // the way home is there only when what is shown does not hold today
    val away = when (view) { "week" -> today !in Hours.weekOf(selected, weekStart); "day" -> selected != today; else -> month != YearMonth.from(today) }
    // the arrows step by what is shown: a month, a week, a day
    fun step(by: Long) = when (view) { "week" -> onSelect(selected.plusWeeks(by)); "day" -> onSelect(selected.plusDays(by)); else -> onMonth(month.plusMonths(by)) }
    val unit = when (view) { "week" -> "week"; "day" -> "day"; else -> "month" }
    var jumping by remember { mutableStateOf(false) }
    if (jumping) MonthJump(month, YearMonth.from(today), onPick = { jumping = false; onMonth(it) }, onDismiss = { jumping = false })
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val roomy = maxWidth >= 720.dp
    Column(Modifier.fillMaxSize()) {
        EuTopBar(
            title = monthWords(month),
            onBack = null,
            onTitle = { jumping = true },
        ) {
            // the way home: back to today, there only when the month shown is another
            if (away) TextButton(onClick = { onMonth(YearMonth.from(today)); onSelect(today) }) { EuLabel("Today") }
            // MONTH · WEEK · DAY, the family's one view control (eu-look EuViewPick: glyphs, the chosen one lit); in a
            // narrow bar it is the gear's first row
            if (roomy) EuViewPick(calViews(), view, { v -> store.set { copy(view = v) } }, Modifier.padding(end = 4.dp))
            IconButton(onClick = { step(-1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous $unit") }
            IconButton(onClick = { step(1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next $unit") }
            IconButton(onClick = { open(Page.Calendars) }) { Icon(Icons.Outlined.Layers, "Calendars") }
            // the family's gear: the calendars shown, the week, the theme, then everything
            EuGearMenu(onOpenSettings = { open(Page.Settings) }) {
                View(calViews(), view) { v -> store.set { copy(view = v) } }
                Divider()
                store.calendars.forEach { c -> Switch(c.name, c.on) { on -> store.change(c.id) { copy(on = on) } } }
                if (store.eumeterHere) Switch("eumeter's alarms and reminders", store.settings.eumeterLayer) { on -> store.set { copy(eumeterLayer = on) } }
                Divider()
                Choice("Week starts on", DAY_NAMES, Shelf.DAYS.indexOf(store.settings.weekStart).coerceAtLeast(0)) { i -> store.set { copy(weekStart = Shelf.DAYS[i]) } }
                Theme()
            }
        }
        if (view == "week") com.eumeter.look.EuEndlessPager(
            selected, index = { weekIndex(it, weekStart) }, at = { weekAt(it, weekStart) }, onValue = onSelect, modifier = Modifier.fillMaxSize(),
        ) { shown -> WeekPage(store, Hours.weekOf(shown, weekStart), today, open, toDay = { d -> onSelect(d); store.set { copy(view = "day") } }) }
        else if (view == "day") com.eumeter.look.EuEndlessPager(
            selected, index = { it.toEpochDay().toInt() }, at = { LocalDate.ofEpochDay(it.toLong()) }, onValue = onSelect, modifier = Modifier.fillMaxSize(),
        ) { shown -> DayPage(store, shown, today, open, toDayEnd) }
        else BoxWithConstraints(Modifier.fillMaxSize()) {
            val grid: @Composable (Modifier) -> Unit = { m -> com.eumeter.look.EuEndlessPager(
                month, index = { it.year * 12 + it.monthValue - 1 }, at = { YearMonth.of(it.floorDiv(12), it.mod(12) + 1) }, onValue = onMonth, modifier = m,
            ) { shown -> MonthGrid(store, shown, today, selected, onSelect, addOn = { onSelect(it); open(Page.Edit(null, null, it)) }) } }
            val pane: @Composable (Modifier) -> Unit = { m -> com.eumeter.look.EuEndlessPager(
                selected, index = { it.toEpochDay().toInt() }, at = { LocalDate.ofEpochDay(it.toLong()) }, onValue = onSelect, modifier = m,
            ) { shown -> DayPane(store, shown, today, open, toDayEnd, Modifier.fillMaxSize()) } }
            // a wide window (the computer, a tablet, a phone on its side): the day beside the month
            if (maxWidth >= 720.dp) Row(Modifier.fillMaxSize()) {
                grid(Modifier.weight(1f).fillMaxHeight())
                VerticalDivider()
                pane(Modifier.width(340.dp).fillMaxHeight())
            } else {
                // the day under the month is pulled up and down by its bar, as eumaps' list is under its map; down to
                // its name alone, for the whole month; a tap on the bar folds it or brings it back (Jim, 2026-12-17)
                val full = maxHeight
                var share by remember { mutableStateOf(store.settings.dayShare) }
                var dragging by remember { mutableStateOf(false) }
                val shown by androidx.compose.animation.core.animateFloatAsState(share, if (dragging) androidx.compose.animation.core.snap() else androidx.compose.animation.core.spring(stiffness = 500f), label = "day")
                val folded = share < FOLD
                fun keep(s: Float) { share = s; if (s >= FOLD) lastOpen = s; store.set { copy(dayShare = s) } }
                val paneH = maxOf(FOLDED_H, full * shown)
                Column(Modifier.fillMaxSize()) {
                    grid(Modifier.weight(1f).fillMaxWidth())
                    DayBar(folded,
                        onDrag = { dy -> dragging = true; share = (share - dy / full.value).coerceIn(0f, Shelf.DAY_MOST) },
                        onEnd = { dragging = false; keep(if (share < FOLD) 0f else share) },
                        onTap = { keep(if (folded) lastOpen.coerceAtLeast(0.3f) else 0f) })
                    pane(Modifier.height(paneH - DAY_BAR_H).fillMaxWidth())
                }
            }
        }
    }
}
}

/** Below this share the day is folded to its name. */
private const val FOLD = 0.12f
private val FOLDED_H = 76.dp
private val DAY_BAR_H = 18.dp
/** Where the day stood before it was folded, for the tap that brings it back. */
private var lastOpen = 0.44f

/** The bar between the month and the day: drag it, or tap it to fold the day away and bring it back. */
@Composable
private fun DayBar(folded: Boolean, onDrag: (Float) -> Unit, onEnd: () -> Unit, onTap: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val density = androidx.compose.ui.platform.LocalDensity.current
    // the gestures stay put while the day folds and opens: they ask for what is true now
    val tap by androidx.compose.runtime.rememberUpdatedState(onTap)
    val drag by androidx.compose.runtime.rememberUpdatedState(onDrag)
    val end by androidx.compose.runtime.rememberUpdatedState(onEnd)
    Box(
        Modifier.fillMaxWidth().height(DAY_BAR_H)
            .pointerInput(Unit) { detectTapGestures { tap() } }
            .pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { end() }, onDragCancel = { end() }) { ch, dy -> ch.consume(); drag(with(density) { dy.toDp().value }) } }
            .semantics { contentDescription = if (folded) "Show the day" else "Day size: drag up or down"; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        HorizontalDivider(Modifier.align(Alignment.TopCenter))
        Box(Modifier.size(36.dp, 4.dp).background(c.onSurfaceVariant.copy(alpha = 0.45f), EuShapes.Pill))
    }
}

internal fun monthWords(month: YearMonth): String =
    month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) } + " " + month.year

/** Any month in two presses: the year with its arrows, and its twelve months. Opened by the month's name. */
@Composable
private fun MonthJump(month: YearMonth, now: YearMonth, onPick: (YearMonth) -> Unit, onDismiss: () -> Unit) {
    var year by remember { mutableStateOf(month.year) }
    val c = MaterialTheme.colorScheme
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { year-- }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous year") }
                Text(year.toString(), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                IconButton(onClick = { year++ }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next year") }
            }
        },
        text = {
            Column {
                for (r in 0 until 4) Row(Modifier.fillMaxWidth()) {
                    for (k in 1..3) {
                        val m = YearMonth.of(year, r * 3 + k)
                        TextButton(onClick = { onPick(m) }, modifier = Modifier.weight(1f)) {
                            EuLabel(m.month.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault()), color = if (m == month || m == now) c.primary else c.onSurface)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/**
 * The month as a page: eumeter's own month grid (ui-core time/CalendarGlance.kt `monthGrid`: always six rows, the
 * neighbouring months' days left blank, today a lit disc) with room in each day for a few of its events.
 */
@Composable
private fun MonthGrid(
    store: Store, month: YearMonth, today: LocalDate, selected: LocalDate, onSelect: (LocalDate) -> Unit, addOn: (LocalDate) -> Unit,
) {
    val first = month.atDay(1); val last = month.atEndOfMonth()
    val rows by produceState<List<Shown>?>(null, month, store.changes) { value = store.rows(first, last) }
    val zone = store.zone
    val byDay = remember(rows) { Agenda.byDay(rows.orEmpty(), first, last) }
    val weekStart = weekStartOf(store.settings.weekStart)
    val weeks = remember(month, weekStart) { com.eumeter.ui.time.monthGrid(month.year, month.monthValue - 1, calendarConst(weekStart)) }
    Column(Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)) {
            for (i in 0 until 7) Text(
                weekStart.plus(i.toLong()).getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault()),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f),
            )
        }
        // always six rows: the page keeps its shape from month to month
        for (w in 0 until 6) Row(Modifier.weight(1f).fillMaxWidth()) {
            for (d in 0 until 7) {
                val n = weeks.getOrNull(w)?.getOrNull(d)
                if (n == null) Spacer(Modifier.weight(1f)) else {
                    val date = month.atDay(n)
                    val on = byDay[date].orEmpty()
                    // a row that starts after midnight, on the next calendar date, never looks like one of this date's own
                    val late = remember(on, date) { on.map { Agenda.lateMark(it, date, zone) } }
                    DayCell(n, date == today, date == selected, on, late, Modifier.weight(1f).fillMaxHeight(), onHold = { addOn(date) }) { onSelect(date) }
                }
            }
        }
    }
}

/**
 * One press looks at the day; holding it adds an event there. [late] is, row by row, the weekday of the real date
 * of a row that starts after midnight ("Sun" under Saturday, "" otherwise): its dot is a ring, and where the cell is
 * wide enough the weekday stands before its title.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DayCell(n: Int, isToday: Boolean, isSelected: Boolean, rows: List<Shown>, late: List<String>, modifier: Modifier, onHold: () -> Unit, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.padding(1.dp).clip(EuShapes.Small)
            .then(if (isSelected) Modifier.border(1.dp, c.primary.copy(alpha = 0.7f), EuShapes.Small) else Modifier)
            .combinedClickable(onLongClick = onHold, onLongClickLabel = "Add an event", onClick = onClick).padding(horizontal = 2.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(22.dp).then(if (isToday) Modifier.background(c.primary, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
            Text(n.toString(), style = MaterialTheme.typography.labelMedium, fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isToday) c.onPrimary else c.onSurface, maxLines = 1)
        }
        if (rows.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxSize()) {
            // as many lines as the cell has room for; a low cell (a phone on its side) shows dots instead
            val lines = ((maxHeight - 2.dp) / 15.dp).toInt().coerceIn(0, 4)
            val wide = maxWidth >= 84.dp
            if (lines == 0 || maxWidth < 34.dp) Row(Modifier.fillMaxWidth().padding(top = 1.dp), horizontalArrangement = Arrangement.Center) {
                rows.take(4).forEachIndexed { i, s -> Box(Modifier.padding(horizontal = 1.dp).size(5.dp).dot(s.colour, late.getOrNull(i).orEmpty().isNotEmpty())) }
            } else Column(Modifier.fillMaxWidth()) {
                val shown = if (rows.size > lines) lines - 1 else lines
                rows.take(shown).forEachIndexed { i, s ->
                    val mark = late.getOrNull(i).orEmpty()
                    Row(Modifier.fillMaxWidth().height(15.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(5.dp).dot(s.colour, mark.isNotEmpty()))
                        Spacer(Modifier.width(3.dp))
                        if (mark.isNotEmpty() && wide) Text("$mark ", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, color = c.onSurfaceVariant)
                        Text(s.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                            color = if (s.layer == Layer.EUMETER) c.onSurfaceVariant else c.onSurface)
                    }
                }
                if (rows.size > shown) Text("+${rows.size - shown}", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 1,
                    modifier = Modifier.height(15.dp).padding(start = 8.dp))
            }
        }
    }
}

/** A calendar's dot; a ring for a row that starts after midnight, on the next calendar date (a late night's). */
private fun Modifier.dot(colour: Int, ring: Boolean): Modifier = Color(0xFF000000 or colour.toLong()).let { if (ring) border(1.dp, it, CircleShape) else background(it, CircleShape) }

// ── the day ──────────────────────────────────────────────────────────────

/**
 * A day's head, the same over its list and over its column of hours: its name, "Today", where it ends when that is
 * after midnight (one press from the setting), "Add", and once, alone, the offer of a day that ends later. [more] is a
 * further quiet line (a clock-change night says how long it is).
 */
@Composable
internal fun DayHead(store: Store, day: LocalDate, today: LocalDate, open: (Page) -> Unit, toDayEnd: () -> Unit, more: String = "") {
    val c = MaterialTheme.colorScheme
    val end = store.dayEnd
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(dayWords(day), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (day == today) Text("Today", style = MaterialTheme.typography.labelSmall, color = c.primary)
                    // a day that ends after midnight says so, and its end is one press from here
                    val ends = if (end > 0) EuClock.phrase("Ends " + com.eumeter.common.FamilyCalendar.dayMark(day.plusDays(1)) + " " + dayEndWords(end)) else ""
                    if (ends.isNotEmpty()) {
                        if (day == today) Text(" · ", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                        Text(ends, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 1,
                            modifier = Modifier.clip(EuShapes.Small).clickable(onClickLabel = DAY_END_SETTING, onClick = toDayEnd))
                    }
                }
                if (more.isNotEmpty()) Text(more, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            }
            FilledTonalButton(onClick = { open(Page.Edit(null, null, day)) }) {
                Icon(EuIcons.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); EuLabel("Add")
            }
        }
        // offered plainly, once: alone (no eumeter to follow) and never chosen, the day ends at midnight until the person says
        if (store.ready && store.alone && store.settings.dayEnd == null && !store.settings.dayFollowsEumeter && !store.settings.dayOffered) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp)) {
            Text("Up after midnight? A late night can stay with its day: 01:00 shown as part of the night before, with its real date beside it.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            Row {
                TextButton(onClick = { store.set { copy(dayOffered = true) }; toDayEnd() }) { EuLabel("$DAY_END_SETTING…") }
                TextButton(onClick = { store.set { copy(dayOffered = true) } }) { EuLabel("Not for me") }
            }
        }
}

/** The day looked at (it stays the day looked at while the month above is turned): its name, "Add", and its rows in the day's order. */
@Composable
private fun DayPane(store: Store, day: LocalDate, today: LocalDate, open: (Page) -> Unit, toDayEnd: () -> Unit, modifier: Modifier) {
    // null while they are being read: never an empty day shown as if it were true
    val read by produceState<List<Shown>?>(null, day, store.changes, store.ready) { value = if (store.ready) Agenda.day(store.rows(day, day), day) else null }
    val rows = read
    Column(modifier) {
        DayHead(store, day, today, open, toDayEnd)
        when {
            rows == null -> Text("Reading the calendars…", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            rows.isEmpty() -> Text("Nothing on this day.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(rows, key = { it.key }) { s -> DayRow(store, s, day) { open(if (s.layer == Layer.EUMETER) Page.Eumeter(s) else Page.Detail(s, day)) } }
            }
        }
    }
}

@Composable
private fun DayRow(store: Store, s: Shown, day: LocalDate, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(Color(0xFF000000 or s.colour.toLong()), CircleShape))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.onSurface)
            val under = listOf(spanWords(store, s, day), s.place, if (s.layer == Layer.EUMETER || s.layer == Layer.DEVICE) s.calendarName else "").filter { it.isNotBlank() }.joinToString(" · ")
            Text(under, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

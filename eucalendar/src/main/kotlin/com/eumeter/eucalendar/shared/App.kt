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
import androidx.compose.foundation.shape.RoundedCornerShape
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
    /** A new event on [day] ([event] null), or an own event being changed. */
    data class Edit(val calId: String?, val event: Event?, val day: LocalDate) : Page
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
        store.wantedDay?.let { selected = it; month = YearMonth.from(it); stack.clear(); visit = true; dayVisit = host.device == "phone"; store.wantedDay = null }
    }
    LaunchedEffect(store.handed) { if (store.handed != null && stack.lastOrNull() != Page.Calendars) { stack.clear(); visit = false; dayVisit = false; stack.add(Page.Calendars) } }
    LaunchedEffect(store.wantedEvent, store.ready) {
        val link = store.wantedEvent ?: return@LaunchedEffect
        val (calId, uid) = com.eumeter.common.FamilyCalendar.eventOf(link) ?: run { store.wantedEvent = null; return@LaunchedEffect }
        val on = com.eumeter.common.FamilyCalendar.eventDay(link)
        if (!store.ready) return@LaunchedEffect
        store.wantedEvent = null; dayVisit = false
        // the day the link was tapped on, as it stands there now (the only way to one of the phone's own events)
        if (on != null) store.rows(on, on).firstOrNull { it.calendarId == calId && Agenda.eventId(it) == uid }?.let {
            selected = on; month = YearMonth.from(on); stack.clear(); stack.add(Page.Detail(it, on)); visit = true
            return@LaunchedEffect
        }
        val e = store.eventsOf(calId).firstOrNull { it.uid == uid && it.recurrenceId == null } ?: store.eventsOf(calId).firstOrNull { it.uid == uid }
        if (e == null) { store.chips.say("That event is not in eucalendar any more."); return@LaunchedEffect }
        val next = com.eumeter.eucalendar.core.Occurrences.nextStart(store.eventsOf(calId), e, System.currentTimeMillis() - 3_600_000L, store.zone)
        val day = next?.firstDay ?: e.start.date
        selected = day; month = YearMonth.from(day); stack.clear()
        store.rows(day, day).firstOrNull { it.calendarId == calId && it.occurrence?.event?.uid == uid }?.let { stack.add(Page.Detail(it, day)); visit = true }
    }

    Box(Modifier.fillMaxSize()) {
        com.eumeter.look.EuPageMotion(stack.lastOrNull(), stack.size) { p -> when (p) {
            null -> MonthScreen(store, month, { month = it }, selected, { selected = it; if (YearMonth.from(it) != month) month = YearMonth.from(it) }, open = { stack.add(it) })
            is Page.Detail -> DetailScreen(store, p.row, p.day, back = ::back, edit = { calId, e -> stack.add(Page.Edit(calId, e, p.day)) })
            is Page.Eumeter -> EumeterScreen(store, p.row, back = ::back)
            is Page.Edit -> EditorScreen(store, p.calId, p.event, p.day, done = { saved ->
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

/** Today, kept true while the window stays open over midnight. */
@Composable
internal fun today(): LocalDate {
    val t by produceState(LocalDate.now()) { while (true) { delay(30_000); value = LocalDate.now() } }
    return t
}

// ── the month ────────────────────────────────────────────────────────────

@Composable
private fun MonthScreen(
    store: Store, month: YearMonth, onMonth: (YearMonth) -> Unit, selected: LocalDate, onSelect: (LocalDate) -> Unit, open: (Page) -> Unit,
) {
    val host = LocalCalHost.current
    val today = today()
    val away = month != YearMonth.from(today)
    var jumping by remember { mutableStateOf(false) }
    if (jumping) MonthJump(month, YearMonth.from(today), onPick = { jumping = false; onMonth(it) }, onDismiss = { jumping = false })
    Column(Modifier.fillMaxSize()) {
        EuTopBar(
            title = monthWords(month),
            onBack = null,
            onTitle = { jumping = true },
        ) {
            // the way home: back to today, there only when the month shown is another
            if (away) TextButton(onClick = { onMonth(YearMonth.from(today)); onSelect(today) }) { EuLabel("Today") }
            IconButton(onClick = { onMonth(month.minusMonths(1)) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous month") }
            IconButton(onClick = { onMonth(month.plusMonths(1)) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next month") }
            IconButton(onClick = { open(Page.Calendars) }) { Icon(Icons.Outlined.Layers, "Calendars") }
            // the family's gear: the calendars shown, the week, the theme, then everything
            EuGearMenu(onOpenSettings = { open(Page.Settings) }) {
                store.calendars.forEach { c -> Switch(c.name, c.on) { on -> store.change(c.id) { copy(on = on) } } }
                if (store.eumeterHere) Switch("eumeter's alarms and reminders", store.settings.eumeterLayer) { on -> store.set { copy(eumeterLayer = on) } }
                Divider()
                Choice("Week starts on", DAY_NAMES, Shelf.DAYS.indexOf(store.settings.weekStart).coerceAtLeast(0)) { i -> store.set { copy(weekStart = Shelf.DAYS[i]) } }
                Choice("Theme", EuThemeChoice.entries.map { it.label(host.device) }, EuThemeChoice.entries.indexOf(EuTheme.choice)) { EuTheme.set(EuThemeChoice.entries[it]) }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val grid: @Composable (Modifier) -> Unit = { m -> com.eumeter.look.EuEndlessPager(
                month, index = { it.year * 12 + it.monthValue - 1 }, at = { YearMonth.of(it.floorDiv(12), it.mod(12) + 1) }, onValue = onMonth, modifier = m,
            ) { shown -> MonthGrid(store, shown, today, selected, onSelect, addOn = { onSelect(it); open(Page.Edit(null, null, it)) }) } }
            val pane: @Composable (Modifier) -> Unit = { m -> com.eumeter.look.EuEndlessPager(
                selected, index = { it.toEpochDay().toInt() }, at = { LocalDate.ofEpochDay(it.toLong()) }, onValue = onSelect, modifier = m,
            ) { shown -> DayPane(store, shown, today, open, Modifier.fillMaxSize()) } }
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
        Box(Modifier.size(36.dp, 4.dp).background(c.onSurfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(2.dp)))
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
                    DayCell(n, date == today, date == selected, byDay[date].orEmpty(), Modifier.weight(1f).fillMaxHeight(), onHold = { addOn(date) }) { onSelect(date) }
                }
            }
        }
    }
}

/** One press looks at the day; holding it adds an event there. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DayCell(n: Int, isToday: Boolean, isSelected: Boolean, rows: List<Shown>, modifier: Modifier, onHold: () -> Unit, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.padding(1.dp).clip(RoundedCornerShape(8.dp))
            .then(if (isSelected) Modifier.border(1.dp, c.primary.copy(alpha = 0.7f), RoundedCornerShape(8.dp)) else Modifier)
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
            if (lines == 0 || maxWidth < 34.dp) Row(Modifier.fillMaxWidth().padding(top = 1.dp), horizontalArrangement = Arrangement.Center) {
                for (s in rows.take(4)) Box(Modifier.padding(horizontal = 1.dp).size(5.dp).background(Color(0xFF000000 or s.colour.toLong()), CircleShape))
            } else Column(Modifier.fillMaxWidth()) {
                val shown = if (rows.size > lines) lines - 1 else lines
                for (s in rows.take(shown)) Row(Modifier.fillMaxWidth().height(15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(5.dp).background(Color(0xFF000000 or s.colour.toLong()), CircleShape))
                    Spacer(Modifier.width(3.dp))
                    Text(s.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                        color = if (s.layer == Layer.EUMETER) c.onSurfaceVariant else c.onSurface)
                }
                if (rows.size > shown) Text("+${rows.size - shown}", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 1,
                    modifier = Modifier.height(15.dp).padding(start = 8.dp))
            }
        }
    }
}

// ── the day ──────────────────────────────────────────────────────────────

/** The day looked at (it stays the day looked at while the month above is turned): its name, "Add", and its rows in the day's order. */
@Composable
private fun DayPane(store: Store, day: LocalDate, today: LocalDate, open: (Page) -> Unit, modifier: Modifier) {
    // null while they are being read: never an empty day shown as if it were true
    val read by produceState<List<Shown>?>(null, day, store.changes, store.ready) { value = if (store.ready) Agenda.day(store.rows(day, day), day) else null }
    val rows = read
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(dayWords(day), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (day == today) Text("Today", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            FilledTonalButton(onClick = { open(Page.Edit(null, null, day)) }) {
                Icon(EuIcons.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); EuLabel("Add")
            }
        }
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

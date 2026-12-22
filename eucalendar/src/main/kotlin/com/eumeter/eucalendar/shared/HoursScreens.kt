package com.eumeter.eucalendar.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarViewDay
import androidx.compose.material.icons.outlined.CalendarViewMonth
import androidx.compose.material.icons.outlined.CalendarViewWeek
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.common.FamilyCalendar
import com.eumeter.eucalendar.core.Agenda
import com.eumeter.eucalendar.core.Hours
import com.eumeter.eucalendar.core.Layer
import com.eumeter.eucalendar.core.Shown
import com.eumeter.look.EuClock
import com.eumeter.look.EuShapes
import com.eumeter.look.EuViewOption
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * THE WEEK AND THE DAY AS COLUMNS OF HOURS (docs/EUCALENDAR.md §12). Each
 * column is the person's day, from its start to the next day's start, laid
 * out by real elapsed time (core Hours): a late night is one unbroken block
 * under the evening it belongs to, the scale says the real clock and marks
 * where the clock's date turns, and a clock-change night is as long as it is.
 * The same screens on the phone and the computer.
 */

/** Month, week, day: the widest first, never by name; shown by their glyphs (eu-look EuViewPick). */
internal fun calViews(): List<EuViewOption<String>> = listOf(
    EuViewOption("month", Icons.Outlined.CalendarViewMonth, "Month"),
    EuViewOption("week", Icons.Outlined.CalendarViewWeek, "Week"),
    EuViewOption("day", Icons.Outlined.CalendarViewDay, "Day"),
)

/** Which week [d] is in, as one number to page by, and a day of the week with that number. */
internal fun weekIndex(d: LocalDate, weekStart: DayOfWeek): Int = Math.floorDiv(Hours.weekOf(d, weekStart).first().toEpochDay() - weekShift(weekStart), 7L).toInt()
internal fun weekAt(i: Int, weekStart: DayOfWeek): LocalDate = LocalDate.ofEpochDay(i * 7L + weekShift(weekStart))
/** 1970-01-01 was a Thursday: the first day on or after it that a week starts on. */
private fun weekShift(weekStart: DayOfWeek): Long = ((weekStart.value - DayOfWeek.THURSDAY.value + 7) % 7).toLong()

private val HOUR_H = 44.dp
private val GUTTER = 34.dp

/** One week: seven columns under their days' names. A press on a day's name looks at that day alone. */
@Composable
internal fun WeekPage(store: Store, days: List<LocalDate>, today: LocalDate, open: (Page) -> Unit, toDay: (LocalDate) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Spacer(Modifier.width(GUTTER))
            for (d in days) Column(
                Modifier.weight(1f).clip(EuShapes.Small).clickable(onClickLabel = "Look at this day") { toDay(d) }.padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(d.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault()), style = MaterialTheme.typography.labelSmall,
                    color = c.onSurfaceVariant.copy(alpha = 0.7f), maxLines = 1, softWrap = false)
                Box(Modifier.size(22.dp).then(if (d == today) Modifier.background(c.primary, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                    Text(d.dayOfMonth.toString(), style = MaterialTheme.typography.labelMedium, fontWeight = if (d == today) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (d == today) c.onPrimary else c.onSurface, maxLines = 1)
                }
            }
        }
        HoursGrid(store, days, today, open)
    }
}

/** One day: its head as over its list (name, Today, where it ends, Add), then its column. */
@Composable
internal fun DayPage(store: Store, day: LocalDate, today: LocalDate, open: (Page) -> Unit, toDayEnd: () -> Unit) {
    val hours = remember(day, store.dayEnd) { Hours.bounds(day, store.zone, store.dayEnd).let { (a, b) -> ((b - a) / Hours.HOUR_MS).toInt() } }
    Column(Modifier.fillMaxSize()) {
        // a night the clocks move is said, not only drawn
        DayHead(store, day, today, open, toDayEnd, more = when {
            hours < 24 -> "$hours hours long: the clocks go forward."
            hours > 24 -> "$hours hours long: the clocks go back."
            else -> ""
        })
        HoursGrid(store, listOf(day), today, open)
    }
}

/**
 * The strip of all-day rows, then the columns, scrolling together under one hour scale. The scale is the first
 * day's; a column whose hours are not the scale's (a clock-change night beside ordinary days) writes its own.
 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.HoursGrid(store: Store, days: List<LocalDate>, today: LocalDate, open: (Page) -> Unit) {
    val c = MaterialTheme.colorScheme
    val zone = store.zone
    val dayEnd = store.dayEnd
    val rows by produceState<List<Shown>?>(null, days, store.changes, store.ready, dayEnd) { value = if (store.ready) store.rows(days.first(), days.last()) else null }
    val ticks = remember(days, dayEnd) { days.map { Hours.ticks(it, zone, dayEnd) } }
    val scale = ticks.first()
    // each column is as long as its day: 24 hours, or 23 or 25 on a night the clocks move
    val spans = remember(days, dayEnd) { days.map { Hours.bounds(it, zone, dayEnd).let { (a, b) -> (b - a).toFloat() / Hours.HOUR_MS } } }
    val most = spans.max()
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(30_000); value = System.currentTimeMillis() } }
    val narrow = days.size > 1

    // ALL DAY, on top: each day's own, a few of them and then how many more
    val whole = remember(rows, days) { days.map { Hours.allDay(rows.orEmpty(), it) } }
    if (whole.any { it.isNotEmpty() }) Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 2.dp)) {
        Spacer(Modifier.width(GUTTER))
        whole.forEachIndexed { i, list ->
            Column(Modifier.weight(1f).padding(horizontal = 1.dp)) {
                val shown = if (list.size > 3) 2 else list.size
                for (s in list.take(shown)) Text(
                    s.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, color = c.onSurface,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 1.dp).clip(EuShapes.Badge).background(dotColour(s).copy(alpha = 0.30f))
                        .clickable { open(if (s.layer == Layer.EUMETER) Page.Eumeter(s) else Page.Detail(s, days[i])) }.padding(horizontal = 4.dp, vertical = 1.dp),
                )
                if (list.size > shown) Text("+${list.size - shown}", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
    HorizontalDivider()
    if (rows == null) { Text("Reading the calendars…", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant); return }

    val scroll = rememberScrollState()
    val density = LocalDensity.current
    // it opens on the morning, or a little before now when today is on show: the small hours are a scroll away
    LaunchedEffect(days, dayEnd) {
        val (start, end) = Hours.bounds(days.first(), zone, dayEnd)
        val todayAt = days.indexOf(today).takeIf { it >= 0 }?.let { Hours.bounds(days[it], zone, dayEnd).first }
        val from = if (todayAt != null) (System.currentTimeMillis() - todayAt - 90 * 60_000L) else (7 * 60 - dayEnd).coerceAtLeast(0) * 60_000L
        scroll.scrollTo(with(density) { (HOUR_H * (from.coerceIn(0, end - start).toFloat() / Hours.HOUR_MS)).roundToPx() })
    }
    Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) { Row(Modifier.fillMaxWidth().height(HOUR_H * most + 8.dp)) {
        // the scale: the real clock, hour by hour; midnight stands out, for there the date turns
        Box(Modifier.width(GUTTER).fillMaxHeight()) {
            scale.forEachIndexed { i, t ->
                if (i > 0) Text(t.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, textAlign = TextAlign.End,
                    color = if (t.turnsTo != null) c.onSurface else c.onSurfaceVariant.copy(alpha = 0.7f), fontWeight = if (t.turnsTo != null) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.width(GUTTER - 4.dp).offset(y = HOUR_H * ((t.ms - scale.first().ms).toFloat() / Hours.HOUR_MS) - 7.dp))
            }
        }
        days.forEachIndexed { i, day ->
            val own = ticks[i]
            // its own hours, from where they stop being the scale's (a night the clocks move, beside ordinary days)
            val differs = own.indices.firstOrNull { k -> own[k].label != scale.getOrNull(k)?.label } ?: if (own.size != scale.size) own.size else -1
            DayColumn(store, day, own, if (differs >= 0) differs else Int.MAX_VALUE, rows.orEmpty(), narrow, if (day == today && !EuClock.hidden) now else null, open,
                Modifier.weight(1f).height(HOUR_H * spans[i]))
        }
    } }
}

private fun dotColour(s: Shown) = Color(0xFF000000 or s.colour.toLong())

/** One day's column: its hour lines, where the date turns, its blocks side by side, now, and a press on an empty half hour to add there. */
@Composable
private fun DayColumn(
    store: Store, day: LocalDate, ticks: List<Hours.Tick>, ownLabelsFrom: Int, rows: List<Shown>, narrow: Boolean, now: Long?, open: (Page) -> Unit, modifier: Modifier,
) {
    val c = MaterialTheme.colorScheme
    val zone = store.zone
    val dayEnd = store.dayEnd
    val (start, end) = remember(day, dayEnd) { Hours.bounds(day, zone, dayEnd) }
    val blocks = remember(rows, day, dayEnd) { Hours.blocks(rows, day, zone, dayEnd) }
    val line = c.outlineVariant.copy(alpha = 0.5f)
    val turn = c.onSurfaceVariant.copy(alpha = 0.8f)
    fun y(ms: Long): Dp = HOUR_H * ((ms - start).toFloat() / Hours.HOUR_MS)
    BoxWithConstraints(
        modifier
            .semantics { contentDescription = "${dayWords(day)}: press an empty hour to add an event" }
            .drawBehind {
                drawLine(line, Offset(0f, 0f), Offset(0f, size.height), 1f)
                for (t in ticks) {
                    val py = (t.ms - start).toFloat() / Hours.HOUR_MS * HOUR_H.toPx()
                    drawLine(if (t.turnsTo != null) turn else line, Offset(0f, py), Offset(size.width, py), if (t.turnsTo != null) 2f else 1f)
                }
                val foot = (end - start).toFloat() / Hours.HOUR_MS * HOUR_H.toPx()
                drawLine(line, Offset(0f, foot), Offset(size.width, foot), 1f)
            }
            // an empty half hour pressed: a new event there, written on the date the clock has at that hour
            .pointerInput(day, dayEnd) {
                detectTapGestures { at ->
                    val ms = start + (at.y / HOUR_H.toPx() * Hours.HOUR_MS).toLong()
                    if (ms in start until end) open(Page.Edit(null, null, day, at = Hours.slotAt(ms, day, zone, dayEnd).second))
                }
            },
    ) {
        val width = maxWidth
        for (b in blocks) {
            val s = b.row
            val h = y(b.toMs) - y(b.fromMs)
            val w = width / b.lanes
            val colour = dotColour(s)
            Row(
                Modifier.offset(x = w * b.lane + 1.dp, y = y(b.fromMs)).size(w - 2.dp, (h - 1.dp).coerceAtLeast(10.dp))
                    .clip(EuShapes.Small).background(c.surface).background(colour.copy(alpha = if (s.layer == Layer.EUMETER) 0.16f else 0.30f))
                    .clickable { open(if (s.layer == Layer.EUMETER) Page.Eumeter(s) else Page.Detail(s, day)) },
            ) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(colour))
                Column(Modifier.padding(start = 3.dp, end = 2.dp)) {
                    // words are never broken letter by letter: a slim block shows what fits of its title on one line
                    val wraps = narrow && w >= 72.dp
                    Text(s.title, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, maxLines = if (wraps && h >= 40.dp) 2 else 1,
                        softWrap = wraps, overflow = TextOverflow.Clip, color = if (s.layer == Layer.EUMETER) c.onSurfaceVariant else c.onSurface)
                    // its real times, in the same words as the day's list ("Sun 01:00 – 03:10"), where there is room to read them
                    if (w >= 72.dp && h >= (if (wraps) 56.dp else 28.dp)) Text(spanWords(store, s, day), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant,
                        maxLines = if (wraps) 3 else 1, softWrap = wraps, overflow = TextOverflow.Clip)
                }
            }
        }
        // a column whose hours are not the scale's (a night the clocks move, beside ordinary days) says them itself, over its blocks
        ticks.forEachIndexed { i, t ->
            if (i >= ownLabelsFrom && t.turnsTo == null) Text(t.label, style = MaterialTheme.typography.labelSmall, color = c.onSurface, maxLines = 1, softWrap = false,
                modifier = Modifier.offset(x = 2.dp, y = y(t.ms) - 8.dp).clip(EuShapes.Badge).background(c.surfaceVariant).padding(horizontal = 3.dp))
        }
        // WHERE THE CLOCK'S DATE TURNS: said on the line itself, over everything, so nothing under it reads as the evening's date
        for (t in ticks) t.turnsTo?.let { d ->
            Text(
                FamilyCalendar.dayMark(d) + " " + d.dayOfMonth, style = MaterialTheme.typography.labelSmall, color = c.onSurface, maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.TopEnd).offset(y = y(t.ms) - 8.dp).clip(EuShapes.Badge).background(c.surfaceVariant).padding(horizontal = 3.dp),
            )
        }
        if (now != null && now in start until end) Box(Modifier.offset(y = y(now)).fillMaxWidth().height(2.dp).background(c.primary))
    }
}

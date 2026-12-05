package com.eumeter.euclock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.common.FamilyClock
import com.eumeter.look.EuLabel
import com.eumeter.look.EuPalette
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortButton
import com.eumeter.look.EuSortKey
import com.eumeter.look.EuSwitch
import com.eumeter.look.rememberEuSort
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

private enum class RingSort { NEXT, NAME }

/**
 * EVERYTHING THAT WILL RING, in one list (docs/EUTIME.md §1 "Alarms and
 * reminders"): eumeter's alarms, timers and reminders from eumeter's engine
 * — or eutime's own plain alarms where eumeter is absent. NEXT RING FIRST
 * (the family's sort control can put it by name), the day ahead drawn as a
 * strip, and a tap opens the item in eutime's editor.
 *
 * A ROW IS ITS TIME, LARGE, AND A REAL SWITCH AT THE RIGHT (usability
 * 2026-11-21, U58: the on/off was an unlabelled icon at the row's left).
 * Who rings them is not said here any more (U60): one line in Settings.
 * A switch that didn't take is said ([say]) — it never just springs back.
 */
@Composable
fun ColumnScope.AlarmsTab(
    listing: FamilyClock.Listing?,
    eumeter: Boolean?,
    ringing: Clocks,
    open: (FamilyClock.Item) -> Unit,
    /** The quick dial (the bar's "+" does the same). */
    onNewAlarm: () -> Unit = {},
    /** A new reminder: only where eumeter keeps them (null = not offered, never offered and then refused). */
    onNewReminder: (() -> Unit)? = null,
    /** A word the person must see (a change that didn't take). */
    say: (String) -> Unit = {},
    /** What an own alarm can't do on this device, while it is eutime's own that would ring (the desktop: no sound, only while open). */
    ownCaveat: String? = null,
) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val keys = listOf(EuSortKey(RingSort.NEXT, "Next ring"), EuSortKey(RingSort.NAME, "Name"))
    val sort = rememberEuSort("rings", keys, EuSort(RingSort.NEXT, true))
    val now = rememberSecond()
    val items = listing?.let { l ->
        val base = l.byNext.filter { it.kind != FamilyClock.Kind.TIMER }   // timers live on their own tab
        val sorted = if (sort.value.key == RingSort.NAME) base.sortedBy { itemTitle(it).lowercase() } else base
        if (sort.value.ascending) sorted else sorted.reversed()
    }
    fun arm(i: FamilyClock.Item, on: Boolean, index: Int? = null) {
        scope.launch {
            if (!ringing.arm(i.uid, on, index)) say(
                "${itemTitle(i)} wasn't switched ${if (on) "on" else "off"}: " +
                    (if (eumeter == true && !ringing.isOwn(i.uid)) "eumeter didn't take the change." else "the change couldn't be kept."))
        }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (ownCaveat != null && eumeter == false) {
                    Text(ownCaveat, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                }
                // the clock hidden (EuClock): the strip is a clock in itself, so it goes with it
                if (!com.eumeter.look.EuClock.hidden) DayStrip(listing, now)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                EuSortButton(sort.value, keys, onSort = { sort.set(it) })
                Spacer(Modifier.weight(1f))
                if (onNewReminder != null) NewThingButton("Reminder", onNewReminder)
            }
            HorizontalDivider()
        }
        if (items != null && items.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Nothing will ring.", color = c.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = onNewAlarm) { EuLabel("New alarm") }
            }
        }
        items(items.orEmpty(), key = { it.uid }) { i ->
            RingRow(i, now, onToggle = { arm(i, it) }, onClick = { open(i) })
            // A MANAGER IS A GROUP, ITS LINES ARE THE ENTRIES (Jim, 2026-11-21): each line
            // with its own next time, its own switch; next first, the ones with nothing to come last
            if (i.kind == FamilyClock.Kind.REMINDER && i.manager) for (l in i.lines.sortedWith(compareBy({ !it.armed || it.next == null }, { it.next ?: Long.MAX_VALUE }))) {
                Row(Modifier.fillMaxWidth().clickable { open(i) }.padding(start = 44.dp, end = 16.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        EuLabel(l.text, style = MaterialTheme.typography.bodyLarge, color = if (l.armed) c.onSurface else c.onSurfaceVariant)
                        val overdue = if (l.next == null) com.eumeter.euclock.core.Upcoming.overdueAt(l.time, now) else null
                        EuLabel(listOfNotNull(
                            if (l.armed && l.next != null) whenText(l.next!!, now).substringAfter(" · ") else null,
                            if (overdue != null) "Overdue" else null,
                            l.time?.let { FamilyClock.describe(it) } ?: "No time",
                        ).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                            color = if (overdue != null) c.error else if (l.armed && l.next != null) c.primary else c.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    EuSwitch(checked = l.armed, onCheckedChange = { arm(i, it, l.index) })
                }
            }
        }
    }
}

@Composable
private fun RingRow(i: FamilyClock.Item, now: Long, onToggle: (Boolean) -> Unit, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val group = i.kind == FamilyClock.Kind.REMINDER && i.manager
    // THE TIME IS THE ROW (an alarm with one plain time): large, in the figures the clock tab uses
    val time = if (i.kind == FamilyClock.Kind.ALARM) i.times.singleOrNull()?.takeIf { i.other == 0 }?.hhmm else null
    val title = itemTitle(i)
    // the automatic name only repeats the time ("Alarm 07:00"): not said twice
    val named = time == null || !title.endsWith(time)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        // what kind of thing it is, not a control: the switch is at the right
        Icon(when (i.kind) {
            FamilyClock.Kind.ALARM -> if (i.armed) Icons.Outlined.Alarm else Icons.Outlined.AlarmOff
            FamilyClock.Kind.REMINDER -> if (i.armed) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff
            FamilyClock.Kind.TIMER -> Icons.Outlined.Timer
        }, contentDescription = null, modifier = Modifier.size(20.dp),
            tint = if (i.ringing) c.error else if (i.armed) c.primary else c.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (time != null) Text(com.eumeter.look.EuClock.time(time), style = TabularFigures.merge(MaterialTheme.typography.headlineMedium), maxLines = 1, softWrap = false,
                color = if (i.armed) c.onSurface else c.onSurfaceVariant)
            if (named) EuLabel(title, style = if (group) MaterialTheme.typography.titleSmall else if (time != null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                color = if (i.armed) c.onSurface else c.onSurfaceVariant)
            // a group's times are its lines' (below it), never the group's own
            // a single reminder whose dated one-off has passed, not yet marked done: overdue
            val overdue = if (!group && i.kind == FamilyClock.Kind.REMINDER && i.next == null)
                com.eumeter.euclock.core.Upcoming.overdueAt(i.lines.singleOrNull()?.time ?: i.times.singleOrNull(), now) else null
            val state = when {
                group -> null
                i.ringing -> "Ringing"
                i.next != null -> whenText(i.next!!, now).substringAfter(" · ").replaceFirstChar { it.uppercase() }
                overdue != null -> "Overdue"
                else -> "Off"
            }
            val about = if (group) "${i.lines.size} ${if (i.lines.size == 1) "reminder" else "reminders"}" else i.summary
            Text(listOfNotNull(state, about.ifBlank { null }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (i.ringing) c.error else if (i.next != null && !group) c.primary else c.onSurfaceVariant)
        }
        if (!group) {
            Spacer(Modifier.width(8.dp))
            EuSwitch(checked = i.armed, onCheckedChange = onToggle)
        }
    }
}

/**
 * THE DAY AHEAD AS A STRIP: the next 24 hours left to right, a tick every
 * three hours (midnight a little taller), each ring a dot in the mark's
 * colours; the next few rings named under it.
 */
@Composable
fun DayStrip(listing: FamilyClock.Listing?, now: Long) {
    val c = MaterialTheme.colorScheme
    // every ring named by itself: a reminder set's ring is its line's (core/Upcoming)
    val strip = com.eumeter.euclock.core.Upcoming.strip(listing, now, now + Clocks.DAY_MS).map { it.at to it }
    val track = c.surfaceContainerHighest
    val tick = c.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        Text("The next 24 hours", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(28.dp)) {
            Canvas(Modifier.fillMaxWidth().height(28.dp)) {
                val y = size.height / 2f
                drawLine(track, Offset(0f, y), Offset(size.width, y), strokeWidth = 6.dp.toPx())
                val cal = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
                repeat(25) {
                    cal.add(Calendar.HOUR_OF_DAY, 1)
                    val h = cal.get(Calendar.HOUR_OF_DAY)
                    if (h % 3 == 0) {
                        val x = ((cal.timeInMillis - now).toFloat() / Clocks.DAY_MS) * size.width
                        if (x in 0f..size.width) {
                            val len = if (h == 0) 11.dp.toPx() else 6.dp.toPx()
                            drawLine(tick, Offset(x, y - len), Offset(x, y + len), strokeWidth = 1.dp.toPx())
                        }
                    }
                }
                for ((at, item) in strip) {
                    val x = ((at - now).toFloat() / Clocks.DAY_MS) * size.width
                    val col = when (item.kind) { FamilyClock.Kind.ALARM -> EuPalette.LogoOrange; FamilyClock.Kind.TIMER -> EuPalette.LogoAmber; else -> EuPalette.GoldBright }
                    drawCircle(col, 6.dp.toPx(), Offset(x, y))
                    drawCircle(Color.Black.copy(alpha = 0.25f), 6.dp.toPx(), Offset(x, y), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text("now", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(now + Clocks.DAY_MS)) + " tomorrow", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        }
        if (strip.isEmpty()) Text("Nothing rings in the next day.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        else for ((at, item) in strip.take(4)) Text(
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at)) + "  " + item.title,
            style = MaterialTheme.typography.bodySmall, color = c.onSurface,
        )
    }
}

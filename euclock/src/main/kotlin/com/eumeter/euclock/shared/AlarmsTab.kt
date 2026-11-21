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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.eumeter.look.rememberEuSort
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

private enum class RingSort { NEXT, NAME }

/**
 * EVERYTHING THAT WILL RING, in one list (docs/EUCLOCK.md §1 "Alarms and
 * reminders"): eumeter's alarms, timers and reminders from eumeter's engine
 * — or euclock's own plain alarms where eumeter is absent. NEXT RING FIRST
 * (the family's sort control can put it by name), the day ahead drawn as a
 * strip, and a tap opens the item in euclock's editor. The switch is an
 * icon, the way eumeter's alarm tile draws it.
 */
@Composable
fun ColumnScope.AlarmsTab(
    listing: FamilyClock.Listing?,
    eumeter: Boolean?,
    ringing: Clocks,
    open: (FamilyClock.Item) -> Unit,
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
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(if (eumeter == true) "The same alarms and reminders as in eumeter. eumeter rings them." else if (eumeter == false) "euclock rings these itself: eumeter isn't here." else "",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                DayStrip(listing, now)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                EuSortButton(sort.value, keys, onSort = { sort.set(it) })
            }
            HorizontalDivider()
        }
        if (items != null && items.isEmpty()) item {
            Text("Nothing will ring. Add an alarm with +.", color = c.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
        items(items.orEmpty(), key = { it.uid }) { i ->
            RingRow(i, now,
                onToggle = { scope.launch { ringing.arm(i.uid, !i.armed) } },
                onClick = { open(i) })
            // A MANAGER IS A GROUP, ITS LINES ARE THE ENTRIES (Jim, 2026-11-21): each line
            // with its own next time, its own switch; next first, the ones with nothing to come last
            if (i.kind == FamilyClock.Kind.REMINDER && i.manager) for (l in i.lines.sortedWith(compareBy({ !it.armed || it.next == null }, { it.next ?: Long.MAX_VALUE }))) {
                Row(Modifier.fillMaxWidth().clickable { open(i) }.padding(start = 56.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        EuLabel(l.text, style = MaterialTheme.typography.bodyLarge, color = if (l.armed) c.onSurface else c.onSurfaceVariant)
                        EuLabel(l.time?.let { FamilyClock.describe(it) } ?: "No time",
                            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                    Text(if (l.armed && l.next != null) whenText(l.next!!, now).substringAfter(" · ") else "Off",
                        style = MaterialTheme.typography.labelLarge, color = if (l.armed && l.next != null) c.primary else c.onSurfaceVariant)
                    IconButton(onClick = { scope.launch { ringing.arm(i.uid, !l.armed, l.index) } }) {
                        Icon(if (l.armed) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                            contentDescription = if (l.armed) "On — turn off" else "Off — turn on",
                            tint = if (l.armed) c.primary else c.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun RingRow(i: FamilyClock.Item, now: Long, onToggle: () -> Unit, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val (on, off) = when (i.kind) {
            FamilyClock.Kind.ALARM -> Icons.Outlined.Alarm to Icons.Outlined.AlarmOff
            FamilyClock.Kind.REMINDER -> Icons.Outlined.NotificationsActive to Icons.Outlined.NotificationsOff
            FamilyClock.Kind.TIMER -> Icons.Outlined.Timer to Icons.Outlined.Timer
        }
        // THE ICON IS THE SWITCH (as on eumeter's alarm tile): lit = on
        IconButton(onClick = onToggle, enabled = !(i.kind == FamilyClock.Kind.REMINDER && i.manager)) {
            Icon(if (i.armed) on else off, contentDescription = if (i.armed) "On — turn off" else "Off — turn on",
                tint = if (i.ringing) c.error else if (i.armed) c.primary else c.onSurfaceVariant)
        }
        val group = i.kind == FamilyClock.Kind.REMINDER && i.manager
        Column(Modifier.weight(1f)) {
            EuLabel(itemTitle(i), style = if (group) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
                color = if (i.armed) c.onSurface else c.onSurfaceVariant)
            Text(if (group) "${i.lines.size} ${if (i.lines.size == 1) "reminder" else "reminders"}" else i.summary,
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        // a group's times are its lines' (below it), never the group's own
        if (!group) Text(
            when {
                i.ringing -> "Ringing"
                i.next != null -> whenText(i.next!!, now).substringAfter(" · ")
                else -> "Off"
            },
            style = MaterialTheme.typography.labelLarge, color = if (i.ringing) c.error else if (i.next != null) c.primary else c.onSurfaceVariant,
        )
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

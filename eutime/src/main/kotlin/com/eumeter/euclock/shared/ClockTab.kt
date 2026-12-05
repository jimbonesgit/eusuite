package com.eumeter.euclock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.Zones
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuDragColumn
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuPalette
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The moment now, renewed every second (the clock face and the zones). */
@Composable
fun rememberSecond(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000 - now % 1000) } }
    return now
}

/**
 * THE CLOCK TAB: a large face in the family's parts (the mark's twelve dial
 * dots as the hour ticks, the quarters larger; hands in LogoOrange → LogoAmber),
 * the time and date in figures, the next ring, and other time zones if wanted.
 */
@Composable
fun ColumnScope.ClockTab(savedZones: List<String>, keepZones: (List<String>) -> Unit, listing: FamilyClock.Listing?) {
    val now = rememberSecond()
    // the next thing that will happen, named by itself ("Take pills"), never by the set it is in (core/Upcoming)
    val next = remember(listing, now / 60_000) { com.eumeter.euclock.core.Upcoming.next(listing, now) }
    var zones by remember { mutableStateOf(savedZones) }
    var adding by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item {
            ClockFace(Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f).padding(8.dp))
            Spacer(Modifier.height(12.dp))
            // the clock hidden (eu-look EuClock; docs/FAMILY_UI.md §15): "–:–", the date stays
            Text(com.eumeter.look.EuClock.time(DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(now))), fontSize = 44.sp, fontWeight = FontWeight.Light, style = TabularFigures)
            Text(java.text.SimpleDateFormat(com.eumeter.common.EuDate.WITH_LONG_DAY).format(Date(now)), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
            next?.let { n ->
                Spacer(Modifier.height(8.dp))
                Text("Next: ${n.title} · ${whenText(n.at, now)}", style = MaterialTheme.typography.bodyMedium, color = c.primary, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Other time zones", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { adding = true }) { Icon(EuIcons.Add, contentDescription = "Add a time zone") }
            }
            HorizontalDivider()
        }
        if (zones.isEmpty()) item {
            Text("None yet. Add a city to see its time beside yours.", style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
        }
        // In the person's order, changed the family's way: the grip on a
        // row, dragged (eu-look EuDragColumn, as eumeter's reminders and
        // euweather's places). Before 2026-11-21 they kept the order added.
        if (zones.isNotEmpty()) item {
            EuDragColumn(zones, onMove = { from, to ->
                zones = zones.toMutableList().apply { add(to, removeAt(from)) }; keepZones(zones)
            }) { id ->
            val z = TimeZone.getTimeZone(id)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Handle("Drag to move ${Zones.city(id)}")
                Column(Modifier.weight(1f)) {
                    EuLabel(Zones.city(id), style = MaterialTheme.typography.bodyLarge)
                    EuLabel(Zones.relative(z, TimeZone.getDefault(), now), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                Text(com.eumeter.look.EuClock.time(Zones.timeIn(z, now)), style = TabularFigures.merge(MaterialTheme.typography.headlineSmall))
                IconButton(onClick = { zones = zones - id; keepZones(zones) }) { EuDeleteIcon("Remove ${Zones.city(id)}") }
            }
            }
        }
    }
    if (adding) ZonePicker(onPick = { id -> if (id !in zones) { zones = zones + id; keepZones(zones) }; adding = false }, onDismiss = { adding = false })
}

@Composable
private fun ZonePicker(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val all = remember { Zones.all() }
    val shown = remember(q) { Zones.search(all, q).take(80) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a time zone") },
        text = {
            Column {
                com.eumeter.look.EuOutlinedTextField(q, { q = it }, singleLine = true, label = { Text("City or zone") }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it }) { id ->
                        Row(Modifier.fillMaxWidth().clickable { onPick(id) }.padding(vertical = 10.dp)) {
                            EuLabel(Zones.city(id), modifier = Modifier.weight(1f))
                            EuLabel(Zones.offset(TimeZone.getTimeZone(id), System.currentTimeMillis()), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/**
 * THE FACE, DRAWN CRISP (Jim, 2026-11-21: "the clock also seems low
 * resolution"). Before, the hands were placed once a second from whole
 * seconds and the seconds were a small dot jumping on the rim, with nothing
 * between the twelve dots — a face that read coarse, like a small picture
 * scaled up. Now every frame is vector at the face's real size: sixty fine
 * minute ticks inside the family's twelve dots (the quarters larger, the
 * mark's gradient), hands placed from the millisecond so they glide, and a
 * thin sweeping seconds hand with its counterweight.
 */
@Composable
fun ClockFace(modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // a frame clock while the face is on screen: the seconds hand sweeps
    LaunchedEffect(Unit) { while (true) { androidx.compose.runtime.withFrameMillis { }; now = System.currentTimeMillis() } }
    val ring = MaterialTheme.colorScheme.surfaceContainer
    val rim = MaterialTheme.colorScheme.outlineVariant
    val tick = MaterialTheme.colorScheme.onSurfaceVariant
    val second = MaterialTheme.colorScheme.onSurface
    val clockHidden = com.eumeter.look.EuClock.hidden
    Canvas(modifier) {
        val r = size.minDimension / 2f
        val ctr = Offset(size.width / 2f, size.height / 2f)
        drawCircle(ring, r, ctr)
        drawCircle(rim, r - 0.5.dp.toPx(), ctr, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        val brush = Brush.linearGradient(listOf(EuPalette.LogoOrange, EuPalette.LogoAmber), start = Offset(0f, size.height), end = Offset(size.width, 0f))
        fun at(frac: Double, len: Float) = Offset(ctr.x + len * cos(frac * 2 * PI - PI / 2).toFloat(), ctr.y + len * sin(frac * 2 * PI - PI / 2).toFloat())
        // the sixty minute ticks: hairlines between the hour dots
        for (m in 0 until 60) if (m % 5 != 0) drawLine(tick.copy(alpha = 0.55f), at(m / 60.0, r * 0.90f), at(m / 60.0, r * 0.95f), 1.dp.toPx(), StrokeCap.Round)
        for (h in 0 until 12) {
            val quarter = h % 3 == 0
            drawCircle(brush, if (quarter) r * 0.05f else r * 0.03f, at(h / 12.0, r * 0.84f))
        }
        // the clock hidden: the face stays, without its hands
        if (clockHidden) { drawCircle(EuPalette.LogoOrange, r * 0.045f, ctr); return@Canvas }
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val sec = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000.0
        val min = cal.get(Calendar.MINUTE) + sec / 60.0
        val hr = cal.get(Calendar.HOUR) + min / 60.0
        fun hand(frac: Double, len: Float, width: Float, paint: Brush) = drawLine(paint, ctr, at(frac, len), width, StrokeCap.Round)
        hand(hr / 12.0, r * 0.50f, r * 0.065f, brush)
        hand(min / 60.0, r * 0.74f, r * 0.042f, brush)
        // the seconds hand: thin, with a short tail through the centre
        drawLine(second, at(sec / 60.0 + 0.5, r * 0.16f), at(sec / 60.0, r * 0.80f), 1.5.dp.toPx(), StrokeCap.Round)
        drawCircle(EuPalette.LogoOrange, r * 0.045f, ctr)
        drawCircle(second, r * 0.016f, ctr)
    }
}

/** What an item is called in a line: its name, or what eumeter would call it (core/Upcoming, shared with Next). */
fun itemTitle(i: FamilyClock.Item): String = com.eumeter.euclock.core.Upcoming.title(i)

/** "at 07:30 · in 7 h 32 min", "Thu 07:30 · in 1 d 3 h". */
fun whenText(at: Long, now: Long): String {
    val a = Calendar.getInstance().apply { timeInMillis = at }
    val n = Calendar.getInstance().apply { timeInMillis = now }
    val sameDay = a.get(Calendar.YEAR) == n.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR)
    val hhmm = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))
    val day = if (sameDay) hhmm else java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(Date(at)) + " " + hhmm
    // the clock hidden (EuClock): the day alone; neither the time nor how long until it
    if (com.eumeter.look.EuClock.hidden) return if (sameDay) "today" else java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(Date(at))
    val mins = ((at - now) / 60_000L).coerceAtLeast(0L)
    val d = mins / 1440; val h = (mins % 1440) / 60; val m = mins % 60
    val gap = when { d > 0 -> "$d d $h h"; h > 0 -> "$h h $m min"; m > 0 -> "$m min"; else -> "under a minute" }
    return "$day · in $gap"
}


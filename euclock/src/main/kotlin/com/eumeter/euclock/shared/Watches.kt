package com.eumeter.euclock

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.LapRow
import com.eumeter.euclock.core.Mark
import com.eumeter.euclock.core.RunRow
import com.eumeter.euclock.core.Stopwatch
import com.eumeter.euclock.core.Tags
import com.eumeter.euclock.core.TimeText
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

// THE STOPWATCH PIECES BOTH EUCLOCKS DRAW (phone: Screens.kt; desktop:
// euclock-desktop). This folder (shared/) is compiled by the phone module and,
// as source, by euclock-desktop — one set of screens, two toolchains, the
// way ui-core is shared with eumeter. Nothing here may touch Android.

/** A stopwatch's title in a line: its name, or "Stopwatch 2" by the order it was started (as the notifications say). */
fun watchTitle(sw: Stopwatch, number: Int) = sw.name.ifBlank { "Stopwatch $number" }

/** Watch figures: every digit the same width, so a running time never jitters. */
val TabularFigures = TextStyle(fontFeatureSettings = "tnum")
internal val Tabular = TabularFigures

internal fun clockTime(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))


@Composable
internal fun StopwatchCard(
    sw: Stopwatch,
    number: Int,
    now: Mark,
    big: Boolean,
    onLap: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onLabel: () -> Unit,
    givenTo: String?,
    /** "Give to an eumeter metric…" — null where eumeter's capture can't be reached (the desktop). */
    onGive: (() -> Unit)?,
) {
    val c = MaterialTheme.colorScheme
    var allLaps by rememberSaveable(sw.id) { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.medium, color = c.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    EuLabel(watchTitle(sw, number), style = MaterialTheme.typography.titleMedium)
                    EuLabel(buildString {
                        append("Started ${clockTime(sw.started.wall)}")
                        if (sw.paused) append(" · paused")
                        if (sw.tags.isNotEmpty()) append(" · ${sw.tags.joinToString(", ")}")
                    }, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                IconButton(onClick = onLabel) { Icon(EuIcons.Edit, contentDescription = "Name and tags") }
            }
            val elapsed = sw.elapsed(now)
            Text(
                TimeText.watch(elapsed), style = Tabular,
                fontSize = if (big) 64.sp else 48.sp, fontWeight = FontWeight.Light,
                color = if (sw.paused) c.onSurfaceVariant else c.onSurface,
                maxLines = 1, softWrap = false,
                modifier = Modifier.padding(top = 4.dp),
            )
            val laps = sw.laps()
            if (laps.isNotEmpty()) {
                val (n, lapMs) = sw.currentLap(now)
                Text("Lap $n  ${TimeText.watch(lapMs)}", style = Tabular.merge(MaterialTheme.typography.titleMedium), color = c.primary)
            }
            Row(Modifier.padding(top = 12.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sw.running) {
                    FilledTonalButton(onClick = onLap) { EuLabel("Lap") }
                    OutlinedButton(onClick = onPause) { EuLabel("Pause") }
                } else {
                    FilledTonalButton(onClick = onResume) { EuLabel("Resume") }
                }
                OutlinedButton(onClick = onStop) { EuLabel("Stop") }
            }
            if (onGive != null) TextButton(onClick = onGive, contentPadding = PaddingValues(horizontal = 0.dp)) {
                EuLabel(givenTo?.let { "For $it in eumeter" } ?: "Give to an eumeter metric…",
                    color = if (givenTo != null) c.primary else c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (laps.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                val shown = if (allLaps) laps.reversed() else laps.reversed().take(3)
                for (l in shown) LapLine(l.n, l.splitMs, l.totalMs, Modifier.padding(end = 12.dp))
                if (laps.size > 3) TextButton(onClick = { allLaps = !allLaps }) {
                    EuLabel(if (allLaps) "Fewer laps" else "All ${laps.size} laps")
                }
            }
        }
    }
}

@Composable
internal fun LapLine(n: Int, splitMs: Long, totalMs: Long, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val style = Tabular.merge(MaterialTheme.typography.bodyMedium)
    Row(modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text("Lap $n", style = style, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(TimeText.watch(splitMs), style = style, color = c.onSurface, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        Text(TimeText.watch(totalMs), style = style, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

/** Name and tags, for a running stopwatch or an ended run: a small editor (Save is tonal). */
@Composable
internal fun LabelDialog(name: String, tags: List<String>, known: List<String>, onSave: (String, List<String>) -> Unit, onDismiss: () -> Unit) {
    var n by remember { mutableStateOf(name) }
    var t by remember { mutableStateOf(Tags.join(tags).replace(";", ",")) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Name and tags") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(n, { n = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(t, { t = it }, label = { Text("Tags") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Separate with commas") })
                val have = Tags.parse(t).map { it.lowercase() }.toSet()
                val offer = known.filter { it.lowercase() !in have }.take(12)
                if (offer.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in offer) SuggestionChip(onClick = { t = Tags.join(Tags.parse(t) + k).replace(";", ",") }, label = { EuLabel(k) })
                }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onSave(n, Tags.parse(t)) }) { EuLabel("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}


private fun dayKey(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun dayName(day: Long): String {
    val today = dayKey(System.currentTimeMillis())
    val yesterday = dayKey(today - 12 * 3_600_000L)
    return when (day) {
        today -> "Today"
        yesterday -> "Yesterday"
        else -> DateFormat.getDateInstance(DateFormat.FULL).format(Date(day))
    }
}

@Composable
fun HistoryPage(book: Book, onBack: () -> Unit, open: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    EuTopBar("History", onBack = onBack)
    if (book.runs.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Text("Stopped stopwatches are kept here, with their laps.", color = c.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        return
    }
    val lapCounts = remember(book.laps) { book.laps.groupingBy { it.run }.eachCount() }
    val byDay = remember(book.runs) { book.runs.sortedByDescending { it.started }.groupBy { dayKey(it.started) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        for ((day, runs) in byDay) {
            item(key = "d$day") {
                Text(dayName(day), style = MaterialTheme.typography.labelLarge, color = c.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
            }
            items(runs, key = { it.id }) { r -> RunRowView(r, lapCounts[r.id] ?: 0) { open(r.id) } }
        }
    }
}

@Composable
private fun RunRowView(r: RunRow, laps: Int, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            EuLabel(r.name.ifBlank { "Stopwatch" }, style = MaterialTheme.typography.bodyLarge,
                color = if (r.name.isBlank()) c.onSurfaceVariant else c.onSurface)
            EuLabel(buildString {
                append("${clockTime(r.started)}–${clockTime(r.ended)}")
                if (laps > 0) append(" · $laps ${if (laps == 1) "lap" else "laps"}")
                if (r.tags.isNotEmpty()) append(" · ${r.tags.joinToString(", ")}")
            }, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Text(TimeText.watch(r.elapsedMs), style = Tabular.merge(MaterialTheme.typography.titleMedium))
    }
}


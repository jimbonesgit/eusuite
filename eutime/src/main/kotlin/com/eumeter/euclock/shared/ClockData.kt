package com.eumeter.euclock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.eumeter.common.ClockUse
import com.eumeter.common.FamilyClock
import com.eumeter.common.UseRows
import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.ClockRows
import com.eumeter.euclock.core.TimeText
import com.eumeter.look.EuIcons
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import com.eumeter.look.EuWeekHours
import com.eumeter.look.EuWeekHoursData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * EUTIME'S OWN DATA PAGE (docs/EUTIME.md §1; the Mirror principle,
 * INTEGRATION.md §10.6). Every figure is worked out by eu-common's
 * ClockUse from the clock-use rows — the same rows "Let eumeter record
 * these" offers to eumeter — and the week is drawn by the family's one
 * drawing (eu-look EuWeekHours), as eumeter's data pages draw it. So the
 * page here and eumeter's metrics over these rows agree.
 *
 * Alarm answers and snoozes: eutime's own rings where it rings alone;
 * with eumeter, eumeter's alarm entries (asked through its door, never
 * kept here) AND, beneath them, the own engine's answers from before (or
 * from one eumeter didn't take) — different rings, so nothing is counted
 * twice, and none drops off the page when eumeter arrives.
 *
 * ONE PAGE on the phone and the desktop (shared/, compiled by both): each
 * hands in its book, its own engine's rows (the desktop's notifies only, so
 * none), eumeter's answers, the switch, and how a CSV leaves (the phone's
 * share sheet, the desktop's save dialog).
 */
@Composable
fun ColumnScope.ClockDataPage(
    book: Book,
    own: List<UseRows.Row>,
    /** The stopwatches you keep: each one's last run counts too (the kept history alone may be empty: no history by default). */
    watches: com.eumeter.euclock.core.WatchBook?,
    eumeter: Boolean?,
    /** eumeter's alarm answers in a window (asked off the main thread; empty when it doesn't answer). */
    answersFrom: (from: Long, to: Long) -> List<FamilyClock.Answer>,
    shareWithEumeter: Boolean,
    onShareWithEumeter: (Boolean) -> Unit,
    /** The rows as one CSV file, to send or save. */
    onExport: (csv: String) -> Unit,
    onBack: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val rows = remember(book, own, watches) { ClockRows.all(book, own, watches) }
    val s = remember(rows) { ClockUse.summary(rows) }
    var share by remember(shareWithEumeter) { mutableStateOf(shareWithEumeter) }
    var answers by remember { mutableStateOf<List<FamilyClock.Answer>>(emptyList()) }
    LaunchedEffect(eumeter) {
        if (eumeter == true) answers = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis(); runCatching { answersFrom(now - 56 * 86_400_000L, now) }.getOrDefault(emptyList())
        }
    }
    EuTopBar("Data", onBack = onBack) {
        IconButton(onClick = { onExport(UseRows.file(rows)) }) { Icon(EuIcons.Share, contentDescription = "Export the rows (CSV)") }
    }
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
        SelectionContainer {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat("runs", s.runs.toString())
                    Stat("on the watch", TimeText.length(s.runSecs * 1000))
                    Stat("laps", s.laps.toString())
                    if (s.timers > 0) Stat("own timers", s.timers.toString())
                }
                Spacer(Modifier.height(20.dp))
                EuSection("Time per tag", "A run with several tags counts to each")
                Spacer(Modifier.height(6.dp))
                val top = s.perTag.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1L
                if (s.perTag.isEmpty()) Text("No runs yet.", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                for ((tag, secs) in s.perTag) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tag.ifBlank { "untagged" }, Modifier.width(110.dp), style = MaterialTheme.typography.bodyMedium,
                        color = if (tag.isBlank()) c.onSurfaceVariant else c.onSurface, maxLines = 1)
                    Box(Modifier.weight(1f).height(14.dp)) {
                        Box(Modifier.fillMaxWidth((secs.toFloat() / top).coerceIn(0.02f, 1f)).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(c.primary))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(TimeText.length(secs * 1000), style = MaterialTheme.typography.bodySmall)
                }
                val perMetric = book.assigned.groupBy { it.metricName }.mapValues { (_, a) ->
                    a.sumOf { x -> book.runs.firstOrNull { it.id == x.target }?.elapsedMs
                        ?: book.laps.firstOrNull { "${it.run}#${it.n}" == x.target }?.splitMs ?: 0L } / 1000
                }.entries.sortedByDescending { it.value }
                if (perMetric.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    EuSection("Given to eumeter's metrics")
                    for ((name, secs) in perMetric) Text("$name — ${TimeText.length(secs * 1000)}", style = MaterialTheme.typography.bodyMedium)
                }
                if (s.starts.size >= 3) {
                    Spacer(Modifier.height(20.dp))
                    EuSection("When you start", "Each square an hour of the week, fuller where more time was started")
                    Spacer(Modifier.height(6.dp))
                    EuWeekHours(EuWeekHoursData.of(s.starts) { i -> s.startZones[i] })
                }
                if (s.lapsPerRun.any { it.second > 0 }) {
                    Spacer(Modifier.height(20.dp))
                    EuSection("Laps per run")
                    for ((start, n) in s.lapsPerRun.filter { it.second > 0 }.takeLast(12).reversed()) Text(
                        (if (com.eumeter.look.EuClock.hidden) DateFormat.getDateInstance(DateFormat.MEDIUM) else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)).format(Date(start)) + " — $n ${if (n == 1) "lap" else "laps"}",
                        style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(20.dp))
                if (eumeter == true) {
                    EuSection("Alarm answers (eumeter's, last 8 weeks)")
                    val rung = answers.filter { it.outcome != "did-not-ring" }
                    val on = rung.filter { it.answered }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Stat("rings", rung.size.toString())
                        Stat("answered", on.size.toString())
                        Stat("missed", (rung.size - on.size).toString())
                        Stat("snoozes", rung.sumOf { it.snoozes }.toString())
                    }
                    on.mapNotNull { it.latencySecs }.takeIf { it.isNotEmpty() }?.let {
                        Text("Answered in ${TimeText.length(it.average().toLong() * 1000)} on average", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                }
                // EUTIME'S OWN ANSWERS STAY (2026-11-21): the rings its own
                // engine answered — before eumeter came, or one eumeter didn't
                // take — are other rings than eumeter's, so they are shown
                // beside them, never dropped once eumeter answers.
                val ownAny = s.answered + s.missed + s.snoozes > 0
                if (eumeter != true || ownAny) {
                    if (eumeter == true) Spacer(Modifier.height(16.dp))
                    EuSection(if (eumeter == true) "Alarm answers (eutime's own, where it rang alone)" else "Alarm answers (eutime's own)")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Stat("answered", s.answered.toString())
                        Stat("missed", s.missed.toString())
                        Stat("snoozes", s.snoozes.toString())
                        s.meanAnswerSecs?.let { Stat("to answer", TimeText.length(it * 1000)) }
                    }
                    for ((week, t) in s.alarmWeeks.takeLast(8).reversed()) Text(
                        "Week of $week — ${t.first} answered, ${t.second} missed, ${t.third} snoozes", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        EuSwitchRow("Let eumeter record these", share, { share = it; onShareWithEumeter(it) },
            about = "eumeter keeps these same rows as its own data: each run, lap, timer and alarm answer, with the name of what it was. A stopwatch tied to a metric records its runs there anyway.")
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

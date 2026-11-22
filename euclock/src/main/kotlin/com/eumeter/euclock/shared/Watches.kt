package com.eumeter.euclock

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.LapRow
import com.eumeter.euclock.core.Mark
import com.eumeter.euclock.core.RunRow
import com.eumeter.euclock.core.Tags
import com.eumeter.euclock.core.Tie
import com.eumeter.euclock.core.TimeText
import com.eumeter.euclock.core.Watch
import com.eumeter.euclock.core.WatchBook
import com.eumeter.euclock.core.WatchKeeper
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

// THE STOPWATCHES, ONE SET OF SCREENS (docs/EUCLOCK.md §8). This folder
// (shared/) is compiled by the phone module and, as source, by
// euclock-desktop. Nothing here may touch Android: what differs is the
// [WatchHost] each hands in.

/**
 * WHAT THE STOPWATCH SCREENS NEED FROM THEIR DEVICE: the [keeper] (the book,
 * written at once), and the acts that also tell the device — a start or a
 * reset fires the routine trigger and a reset sends the run on its way to
 * eumeter ([flushSoon], off the main thread); the phone also puts its
 * notifications right.
 */
interface WatchHost {
    val keeper: WatchKeeper
    /** Settings › Keep every run here (off: each stopwatch keeps its last run; tied runs live in eumeter). */
    val keepRuns: Boolean
    fun start(id: String)
    fun reset(id: String)
    /** Hands the queued runs to eumeter, off the main thread (nothing when eumeter isn't there: they wait). */
    fun flushSoon()
}

/** Watch figures: every digit the same width, so a running time never jitters. */
val TabularFigures = TextStyle(fontFeatureSettings = "tnum")
internal val Tabular = TabularFigures

internal fun clockTime(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

/** The moment now, renewed every frame or so while a stopwatch runs (and once whenever the book changes). */
@Composable
fun rememberWatchNow(keeper: WatchKeeper, book: WatchBook): Mark {
    var now by remember { mutableStateOf(keeper.now()) }
    val ticking = book.anyRunning
    LaunchedEffect(book, ticking) {
        now = keeper.now()
        while (ticking) { withFrameMillis { }; now = keeper.now(); delay(40) }
    }
    return now
}

/** "Into Reading" / "This run into Reading" — what a tie says on a tile and a page. */
private fun tieWords(w: Watch): String? = w.tie?.let { if (w.general) "This run into ${it.metricName}" else "Into ${it.metricName}" }

// ── the grid ──────────────────────────────────────────────────────────────

/**
 * THE STOPWATCH PAGE: every stopwatch you keep, on eumeter's grid (hold to
 * arrange), the general one first; a tap on a tile opens it, its round
 * button starts and pauses it right there. "+ New stopwatch" adds one.
 */
@Composable
fun ColumnScope.StopwatchesPage(
    host: WatchHost,
    grid: ClockGridState,
    onPhone: Boolean,
    open: (String) -> Unit,
    adding: Boolean,
    onAdding: (Boolean) -> Unit,
) {
    val book by host.keeper.book.collectAsState()
    val now = rememberWatchNow(host.keeper, book)
    Box(Modifier.fillMaxWidth().weight(1f)) {
        ClockGrid(
            items = book.watches, keyOf = { it.id }, labelOf = { it.title },
            layout = remember { host.keeper.layout("watches") }, keep = { host.keeper.setLayout("watches", it) },
            state = grid, onPhone = onPhone, modifier = Modifier.fillMaxSize(),
        ) { w, cell ->
            WatchTile(w, now, small = cell.rowSpan < 3 || cell.colSpan < 3, waiting = book.waiting(w.id).isNotEmpty(),
                onOpen = { open(w.id) }, onHold = { grid.arranging = true },
                onToggle = { if (w.running) host.keeper.pause(w.id) else host.start(w.id) },
                onLap = { host.keeper.lap(w.id) }, onReset = { host.reset(w.id) })
        }
    }
    if (adding) NameDialog(title = "New stopwatch", name = "", confirm = "Add",
        about = "Kept on the grid: start it, reset it, use it again. Tie it to an eumeter metric from its page.",
        onSave = { n -> onAdding(false); if (n.isNotBlank()) open(host.keeper.add(n)) }, onDismiss = { onAdding(false) })
}

/** The "+ New stopwatch" in the page's bar (quiet: a text button with its icon). */
@Composable
fun NewThingButton(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        EuLabel(label)
    }
}

/**
 * ONE TILE OF THE CLOCK GRIDS (stopwatches and timers alike): the name, the
 * time large, a quiet line under it, and one round button — start / pause —
 * on the right. Tap to open; hold to arrange the grid.
 *
 * [second] is the tile's other act, by its word, under the round button: a
 * running stopwatch's **Lap**, a paused one's **Reset** (usability 2026-11-21,
 * U57: both were only inside the page).
 *
 * A TILE TOO SMALL FOR ITS BUTTON STILL STARTS (U59): at rest a tap on it
 * starts it; once it runs a tap opens it, where everything else is.
 *
 * The time never spills: its size comes down to what the tile's width holds
 * (a large font setting, a narrow tile).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClockTile(
    title: String,
    time: String,
    line: String?,
    lineAccent: Boolean,
    running: Boolean,
    dim: Boolean,
    small: Boolean,
    alarm: Boolean = false,
    onOpen: () -> Unit,
    onHold: () -> Unit,
    toggle: (() -> Unit)?,
    progress: Float? = null,
    second: Pair<String, () -> Unit>? = null,
    /** Nothing is running or paused on it: a tap on a tile too small for a button starts it. */
    atRest: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (alarm) c.errorContainer else c.surfaceContainer,
        modifier = Modifier.fillMaxSize().combinedClickable(
            onClick = if (small && atRest && toggle != null) toggle else onOpen,
            onClickLabel = if (small && atRest && toggle != null) "Start" else "Open",
            onLongClick = onHold, onLongClickLabel = "Arrange"),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 6.dp)) {
            val roomy = maxHeight >= 96.dp
            val buttons = toggle != null && !small
            // the second act stands under the round button where the tile is tall enough for both, beside it otherwise
            val stacked = maxHeight >= 82.dp
            val side = when {
                !buttons -> 0.dp
                second == null -> 44.dp
                stacked -> 60.dp
                else -> 104.dp
            }
            val wanted = if (small) 18f else if (roomy) 30f else 24f
            // figures are about 0.56 em wide: the size the width left can hold, in sp at the person's font scale
            val fits = with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth - side).toPx() / (time.length.coerceAtLeast(4) * 0.56f) / (density * fontScale) }
            Column(Modifier.fillMaxSize().padding(end = side)) {
                EuLabel(title, style = MaterialTheme.typography.labelLarge, color = if (dim) c.onSurfaceVariant else c.onSurface)
                Spacer(Modifier.weight(1f))
                Text(
                    time, style = Tabular, maxLines = 1, softWrap = false,
                    fontSize = wanted.coerceAtMost(fits).coerceAtLeast(11f).sp, fontWeight = FontWeight.Light,
                    color = if (dim) c.onSurfaceVariant else c.onSurface,
                )
                progress?.let {
                    androidx.compose.material3.LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 2.dp, end = 6.dp))
                }
                if (line != null && roomy) EuLabel(line, style = MaterialTheme.typography.labelSmall, color = if (lineAccent) c.primary else c.onSurfaceVariant)
            }
            if (buttons) {
                val round: @Composable () -> Unit = {
                    FilledTonalIconButton(onClick = toggle!!, modifier = Modifier.size(40.dp)) {
                        Icon(if (running) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = if (running) "Pause" else "Start")
                    }
                }
                val other: @Composable () -> Unit = {
                    second?.let { (word, act) ->
                        TextButton(onClick = act, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(32.dp).width(56.dp)) { EuLabel(word, style = MaterialTheme.typography.labelLarge) }
                    }
                }
                if (stacked) Column(Modifier.align(Alignment.CenterEnd), horizontalAlignment = Alignment.CenterHorizontally) { round(); other() }
                else Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) { other(); round() }
            }
        }
    }
}

@Composable
private fun WatchTile(w: Watch, now: Mark, small: Boolean, waiting: Boolean, onOpen: () -> Unit, onHold: () -> Unit, onToggle: () -> Unit,
                      onLap: () -> Unit, onReset: () -> Unit) {
    val line = when {
        w.paused -> "Paused" + (tieWords(w)?.let { " · $it" } ?: "")
        // a lap taken on the tile shows on the tile (a button that changes nothing in sight reads as dead)
        w.run != null && w.run.laps().isNotEmpty() -> w.run.currentLap(now).let { (n, ms) -> "Lap $n · " + TimeText.watch(ms, tenths = false) }
        tieWords(w) != null -> tieWords(w)
        waiting -> "Waiting for eumeter"
        w.run == null && w.last != null -> "Last " + TimeText.watch(w.last.elapsedMs, tenths = false)
        else -> null
    }
    ClockTile(
        title = w.title, time = TimeText.watch(w.elapsed(now), tenths = w.run != null),
        line = line, lineAccent = w.tie != null && !w.paused, running = w.running, dim = w.run == null || w.paused, small = small,
        onOpen = onOpen, onHold = onHold, toggle = onToggle, atRest = w.run == null,
        // the page's own words: Lap while it runs; paused, Reset — "Record" when it is tied, since that is what it then does
        second = when {
            w.running -> "Lap" to onLap
            w.paused -> (if (w.tie != null) "Record" else "Reset") to onReset
            else -> null
        },
    )
}

// ── one stopwatch ─────────────────────────────────────────────────────────

/**
 * ONE STOPWATCH, OPENED: the time large, the lap under way, the buttons
 * (Start · Lap · Pause · Resume · and Reset — "Record" when it is tied, since
 * that is what it then does: the run goes into the metric and it reads 0),
 * where its runs go, its last run, its laps. [records]: eumeter answers the
 * tie (null hides every eumeter word: euclock alone is a whole stopwatch).
 */
@Composable
fun ColumnScope.WatchPage(
    host: WatchHost,
    id: String,
    records: Boolean,
    clocks: Clocks,
    onBack: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val book by host.keeper.book.collectAsState()
    val w = book.watch(id)
    if (w == null) { LaunchedEffect(Unit) { onBack() }; return }
    val now = rememberWatchNow(host.keeper, book)
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<PickFor?>(null) }
    var untying by remember { mutableStateOf(false) }
    val waiting = book.waiting(id)
    EuTopBar(w.title, onBack = onBack) {
        IconButton(onClick = { renaming = true }) { Icon(EuIcons.Edit, contentDescription = if (w.general) "Tags" else "Name and tags") }
        if (!w.general) IconButton(onClick = { deleting = true }) { EuDeleteIcon("Delete this stopwatch") }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp)) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(TimeText.watch(w.elapsed(now)), style = Tabular, fontSize = 64.sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false,
                    color = if (w.paused || w.run == null) c.onSurfaceVariant else c.onSurface)
                val laps = w.run?.laps().orEmpty()
                if (laps.isNotEmpty()) {
                    val (n, lapMs) = w.run!!.currentLap(now)
                    Text("Lap $n  ${TimeText.watch(lapMs)}", style = Tabular.merge(MaterialTheme.typography.titleMedium), color = c.primary)
                }
                Text(when {
                    w.run == null -> if (w.last == null) "Ready" else "At 0 · ready again"
                    w.paused -> "Paused · started ${clockTime(w.run.started.wall)}"
                    else -> "Started ${clockTime(w.run.started.wall)}"
                }, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val resetWord = if (w.tie != null) "Record" else "Reset"
                    when {
                        w.run == null -> FilledTonalButton(onClick = { host.start(id) }, contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp)) {
                            EuLabel("Start", style = MaterialTheme.typography.titleMedium)
                        }
                        w.running -> {
                            FilledTonalButton(onClick = { host.keeper.lap(id) }) { EuLabel("Lap") }
                            OutlinedButton(onClick = { host.keeper.pause(id) }) { EuLabel("Pause") }
                            OutlinedButton(onClick = { host.reset(id) }) { EuLabel(resetWord) }
                        }
                        else -> {
                            FilledTonalButton(onClick = { host.keeper.resume(id) }) { EuLabel("Resume") }
                            OutlinedButton(onClick = { host.reset(id) }) { EuLabel(resetWord) }
                        }
                    }
                }
                if (w.run != null) Text(
                    if (w.tie != null) "Record ends this run, puts it into ${w.tie.metricName} in eumeter, and starts again from 0."
                    else "Reset ends this run and starts again from 0. The run stays here as the last run.",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        // where its runs go (the general stopwatch: for the run in progress; after a reset, under Last run)
        if (records && !(w.general && w.run == null)) item {
            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val tie = w.tie
                    if (tie != null) {
                        EuLabel(tieWords(w)!!, style = MaterialTheme.typography.bodyLarge, color = c.primary)
                        EuLabel(if (w.general) "When you reset it, this run goes there." else "Every run goes there, when you press Record.",
                            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    } else {
                        EuLabel("Not recorded in eumeter", style = MaterialTheme.typography.bodyLarge)
                        EuLabel(if (w.general) "Choose a metric for this run, now or after." else "Choose a metric and every run goes there.",
                            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                }
                if (w.tie == null) TextButton(onClick = { picking = PickFor.TIE }) { EuLabel("Record into eumeter…") }
                else {
                    TextButton(onClick = { picking = PickFor.TIE }) { EuLabel("Change") }
                    TextButton(onClick = { untying = true }) { EuLabel("Stop") }
                }
            }
            HorizontalDivider()
        }
        // its last run (never thrown away by a reset)
        w.last?.let { last ->
            item {
                Spacer(Modifier.height(16.dp))
                Text("Last run", style = MaterialTheme.typography.titleSmall)
                SelectionContainer {
                    Column {
                        Text(TimeText.watch(last.elapsedMs), style = Tabular.merge(MaterialTheme.typography.headlineSmall))
                        Text(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(last.started)) + " · ${clockTime(last.started)}–${clockTime(last.ended)}" +
                            (if (last.pausedMs >= 1000) " · paused ${TimeText.length(last.pausedMs)}" else ""),
                            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                }
                when {
                    w.lastInto.isNotBlank() -> Text("Recorded into ${w.lastInto} in eumeter", style = MaterialTheme.typography.bodySmall, color = c.primary)
                    waiting.any { it.run.id == last.id } -> Text(
                        "Going into ${waiting.first { it.run.id == last.id }.tie.metricName} — waiting for eumeter",
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    records -> TextButton(onClick = { picking = PickFor.LAST }, contentPadding = PaddingValues(0.dp)) { EuLabel("Record this run into…") }
                }
                if (w.run == null && w.lastLaps.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LapTable(w.lastLaps.map { Triple(it.n, it.splitMs, it.totalMs) }, last.elapsedMs)
                }
            }
        }
        // the laps of the run in progress
        val live = w.run?.laps().orEmpty()
        if (live.isNotEmpty()) item {
            Spacer(Modifier.height(16.dp))
            Text("Laps", style = MaterialTheme.typography.titleSmall)
            LapTable(live.reversed().map { Triple(it.n, it.splitMs, it.totalMs) }, null)
        }
        if (waiting.any { it.run.id != w.last?.id }) item {
            Spacer(Modifier.height(12.dp))
            Text("${waiting.count { it.run.id != w.last?.id }} earlier ${if (waiting.size == 1) "run" else "runs"} waiting for eumeter",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }

    picking?.let { why ->
        MetricPickDialog(
            clocks = clocks,
            title = when {
                why == PickFor.LAST -> "Record this run into"
                w.general -> "Record this run into"
                else -> "Record ${w.title} into"
            },
            about = when {
                why == PickFor.LAST -> "This one run goes there as a duration entry, with its name and laps."
                w.general -> "When you reset it, this run goes there. Nothing else does."
                w.last != null && w.lastInto.isBlank() && w.run == null -> "Every run goes there, from the last one on."
                else -> "Every run goes there, from this one on, as a duration entry with its name and laps."
            },
            newName = w.name.ifBlank { "Stopwatch" },
            onPick = { m ->
                picking = null
                val tie = Tie(m.uid, m.name)
                when {
                    why == PickFor.LAST -> host.keeper.recordLast(id, tie)
                    else -> {
                        host.keeper.tie(id, tie)
                        // tied at 0 with a run not yet recorded: that run goes too (the words said so)
                        if (w.run == null && !w.general) host.keeper.recordLast(id, tie)
                    }
                }
                host.flushSoon()
            },
            onDismiss = { picking = null },
        )
    }
    if (untying) EuConfirm(
        title = "Stop recording into ${w.tie?.metricName}?",
        text = "Runs stay in euclock from now on. What is already in eumeter stays there.",
        confirm = "Stop recording",
        onConfirm = { untying = false; host.keeper.tie(id, null) },
        onDismiss = { untying = false },
    )
    if (renaming) LabelDialog(w.name, w.tags, book.watches.flatMap { it.tags }.distinct(), nameShown = !w.general,
        onSave = { n, t -> host.keeper.rename(id, n, t); renaming = false }, onDismiss = { renaming = false })
    if (deleting) EuConfirm(
        title = "Delete ${w.title}?",
        text = buildString {
            append("It goes from the grid")
            if (w.run != null) append(", with the run in progress")
            append(". ")
            if (w.tie != null) append("What is already in eumeter stays there. ")
            if (waiting.isNotEmpty()) append("Runs waiting for eumeter still go. ")
            append("This can't be undone.")
        },
        confirm = "Delete", destructive = true,
        onConfirm = { deleting = false; host.keeper.remove(id); onBack() },
        onDismiss = { deleting = false },
    )
}

private enum class PickFor { TIE, LAST }

/** Laps as a table: Lap · Split · Total, newest first while running; the stretch after the last lap when [runMs] is the whole run. */
@Composable
private fun LapTable(rows: List<Triple<Int, Long, Long>>, runMs: Long?) {
    val c = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelLarge
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp)) {
        Text("Lap", style = style, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text("Split", style = style, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        Text("Total", style = style, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
    HorizontalDivider()
    SelectionContainer {
        Column {
            for ((n, split, total) in rows) LapLine(n, split, total)
            if (runMs != null) rows.maxByOrNull { it.first }?.let { lastLap ->
                val rest = runMs - lastLap.third
                if (rest > 0) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    val s = Tabular.merge(MaterialTheme.typography.bodyMedium)
                    Text("To the end", style = s, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(TimeText.watch(rest), style = s, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    Text(TimeText.watch(runMs), style = s, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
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

// ── the metric picker ─────────────────────────────────────────────────────

/**
 * EUMETER'S DURATION METRICS, TO PICK ONE (the family's chooser: FoldedGroups —
 * groups by where things live, in eumeter's order: home page by page, then
 * cabinets, then no tile; every group closed until opened; a search; never
 * A–Z). On top, a NEW duration metric named after the stopwatch. Asked of
 * eumeter right then (`clock-metrics`), so it is what eumeter has now.
 */
@Composable
fun MetricPickDialog(
    clocks: Clocks,
    title: String,
    about: String,
    newName: String,
    onPick: (FamilyClock.MetricChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var metrics by remember { mutableStateOf<List<FamilyClock.MetricChoice>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var making by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val got = clocks.metrics()
        if (got == null) failed = true else metrics = got
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                FoldRow(name = "New duration metric “$newName”", detail = "In eumeter, with no tile; put it on the home there if you like",
                    onClick = {
                        if (making) return@FoldRow
                        making = true
                        scope.launch { val m = clocks.newMetric(newName); making = false; if (m != null) onPick(m) else failed = true }
                    },
                    trailing = { Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp)) })
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                val list = metrics
                when {
                    failed -> Text("eumeter didn't answer. Is it up to date?", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    list == null -> Text("Asking eumeter…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> {
                        if (list.size > 6) FoldSearchField(query, { query = it }, placeholder = "Find a metric by name or place")
                        val shown = list.filter { foldMatches(query, it.name, it.place) }
                        // groups in eumeter's order (place by place, as it listed them), never A–Z
                        val groups = LinkedHashMap<String, MutableList<FamilyClock.MetricChoice>>()
                        shown.forEach { groups.getOrPut(it.place.ifBlank { "No tile" }) { ArrayList() } += it }
                        FoldedGroups(
                            groups = groups.map { (place, rows) -> FoldGroup("p:$place", place, rows.toList(), startsOpen = place.startsWith("Home · page 1")) },
                            query = query, itemKey = { it.uid }, maxHeight = 360.dp,
                            emptyText = "No duration metrics in eumeter yet — make one above.",
                        ) { m -> FoldRow(name = m.name, onClick = { onPick(m) }) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

// ── small editors ─────────────────────────────────────────────────────────

/** A name, asked for (Add / Save tonal, Cancel a text button). */
@Composable
fun NameDialog(title: String, name: String, confirm: String, about: String? = null, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var n by rememberSaveable { mutableStateOf(name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(n, { n = it }, label = { Text("Name") }, placeholder = { Text("Reading") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                about?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onSave(n.trim()) }, enabled = n.isNotBlank()) { EuLabel(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** Name and tags (the general stopwatch: tags only). */
@Composable
internal fun LabelDialog(name: String, tags: List<String>, known: List<String>, nameShown: Boolean = true, onSave: (String, List<String>) -> Unit, onDismiss: () -> Unit) {
    var n by remember { mutableStateOf(name) }
    var t by remember { mutableStateOf(Tags.join(tags).replace(";", ",")) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (nameShown) "Name and tags" else "Tags") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (nameShown) {
                    OutlinedTextField(n, { n = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(t, { t = it }, label = { Text("Tags") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Separate with commas") })
                val have = Tags.parse(t).map { it.lowercase() }.toSet()
                val offer = known.filter { it.lowercase() !in have }.take(12)
                if (offer.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in offer) SuggestionChip(onClick = { t = Tags.join(Tags.parse(t) + k).replace(";", ",") }, label = { EuLabel(k) })
                }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onSave(n, Tags.parse(t)) }, enabled = !nameShown || n.isNotBlank()) { EuLabel("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

// ── earlier runs (the kept history) ───────────────────────────────────────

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

/**
 * EARLIER RUNS: the runs euclock kept before the redesign, and every run
 * since while Settings › Keep every run here is on. Without it each
 * stopwatch keeps its last run and a tied one's runs live in eumeter.
 */
@Composable
fun HistoryPage(book: Book, keepRuns: Boolean, onBack: () -> Unit, open: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    EuTopBar("Earlier runs", onBack = onBack)
    if (book.runs.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Text(if (keepRuns) "Every run is kept here once it is reset." else "Each stopwatch keeps its last run. Settings › Keep every run here keeps them all.",
                color = c.onSurfaceVariant, textAlign = TextAlign.Center)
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
            items(runs, key = { it.id }) { r -> RunRowView(r, lapCounts[r.id] ?: 0, book.assignedTo(r.id).firstOrNull { it.at > 0 }?.metricName) { open(r.id) } }
        }
    }
}

@Composable
private fun RunRowView(r: RunRow, laps: Int, into: String?, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            EuLabel(r.name.ifBlank { "Stopwatch" }, style = MaterialTheme.typography.bodyLarge, color = if (r.name.isBlank()) c.onSurfaceVariant else c.onSurface)
            EuLabel(buildString {
                append("${clockTime(r.started)}–${clockTime(r.ended)}")
                if (laps > 0) append(" · $laps ${if (laps == 1) "lap" else "laps"}")
                if (into != null) append(" · in $into")
                if (r.tags.isNotEmpty()) append(" · ${r.tags.joinToString(", ")}")
            }, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Text(TimeText.watch(r.elapsedMs), style = Tabular.merge(MaterialTheme.typography.titleMedium))
    }
}

/** One earlier run: its time, laps, where it went; record it into a metric; delete it. */
@Composable
fun ColumnScope.EarlierRunPage(host: WatchHost, run: RunRow, records: Boolean, clocks: Clocks, onBack: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val history by host.keeper.history.collectAsState()
    val book by host.keeper.book.collectAsState()
    var deleting by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val laps: List<LapRow> = history.lapsOf(run.id)
    val into = history.assignedTo(run.id).firstOrNull { it.at > 0 }?.metricName
    val waiting = book.outbox.firstOrNull { it.run.id == run.id }
    EuTopBar(run.name.ifBlank { "Stopwatch" }, onBack = onBack) {
        IconButton(onClick = { deleting = true }) { EuDeleteIcon("Delete this run") }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(16.dp)) {
        item {
            SelectionContainer {
                Column {
                    Text(TimeText.watch(run.elapsedMs), style = Tabular, fontSize = 56.sp, fontWeight = FontWeight.Light)
                    Text(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(run.started)) + " · ${clockTime(run.started)}–${clockTime(run.ended)}" +
                        (if (run.pausedMs >= 1000) " · paused ${TimeText.length(run.pausedMs)}" else ""),
                        style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    if (run.tags.isNotEmpty()) Text(run.tags.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = c.primary)
                }
            }
            Spacer(Modifier.height(8.dp))
            when {
                into != null -> Text("Recorded into $into in eumeter", style = MaterialTheme.typography.bodySmall, color = c.primary)
                waiting != null -> Text("Going into ${waiting.tie.metricName} — waiting for eumeter", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                records -> TextButton(onClick = { picking = true }, contentPadding = PaddingValues(0.dp)) { EuLabel("Record this run into…") }
            }
            if (laps.isNotEmpty()) { Spacer(Modifier.height(12.dp)); LapTable(laps.map { Triple(it.n, it.splitMs, it.totalMs) }, run.elapsedMs) }
        }
    }
    if (picking) MetricPickDialog(clocks, "Record this run into", "This one run goes there as a duration entry, with its name and laps.",
        run.name.ifBlank { "Stopwatch" }, onPick = { m -> picking = false; host.keeper.recordRun(run.id, Tie(m.uid, m.name)); host.flushSoon() },
        onDismiss = { picking = false })
    if (deleting) EuConfirm(
        title = "Delete this run?",
        text = (if (laps.isEmpty()) "It is removed from euclock." else "It and its ${laps.size} ${if (laps.size == 1) "lap" else "laps"} are removed from euclock.") +
            (if (into != null) " What is in eumeter stays there." else "") + " This can't be undone.",
        confirm = "Delete", destructive = true,
        onConfirm = { deleting = false; host.keeper.deleteRun(run.id); onBack() },
        onDismiss = { deleting = false },
    )
}

/** The Settings switch both devices show: keep every run, or each stopwatch's last one. */
@Composable
fun KeepRunsRow(on: Boolean, onChange: (Boolean) -> Unit) {
    EuSwitchRow("Keep every run here", on, onChange,
        about = "Off: each stopwatch keeps its last run, and a stopwatch tied to eumeter records its runs there. On: euclock also keeps every run, under Earlier runs.")
}

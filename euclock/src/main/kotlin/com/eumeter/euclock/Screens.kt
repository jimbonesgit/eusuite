package com.eumeter.euclock

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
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

/** Watch figures: every digit the same width, so a running time never jitters. */
val TabularFigures = TextStyle(fontFeatureSettings = "tnum")
private val Tabular = TabularFigures

private fun clockTime(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

/** The moment now, renewed every frame or so while something runs (and once whenever the book changes). */
@Composable
private fun rememberNow(store: ClockStore, book: Book): Mark {
    var now by remember { mutableStateOf(store.now()) }
    val ticking = book.live.any { it.running }
    LaunchedEffect(book, ticking) {
        now = store.now()
        while (ticking) {
            withFrameMillis { }
            now = store.now()
            delay(40)
        }
    }
    return now
}

// ── the stopwatches ────────────────────────────────────────────────────────

@Composable
fun ColumnScope.WatchesPage(
    store: ClockStore,
    prefs: Prefs,
    book: Book,
    notificationsOn: Boolean,
) {
    val ctx = LocalContext.current
    val now = rememberNow(store, book)
    var labelling by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    val askAndroid = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        Notifier.sync(ctx, store.book.value)
    }

    fun start() {
        store.start()
        // the one ask, the first time: why first, in euclock's words, then Android's own question
        val needs = Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needs && notificationsOn && !prefs.askedNotifications) asking = true
    }

    val give = rememberGiveToEumeter(store)
    var picking by remember { mutableStateOf<String?>(null) }

    if (book.live.isEmpty()) {
        Column(
            Modifier.fillMaxWidth().weight(1f).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(TimeText.watch(0), style = Tabular, fontSize = 64.sp, fontWeight = FontWeight.Light,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            FilledTonalButton(onClick = { start() }, contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp)) {
                EuLabel("Start", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))
            Text("Start more while one runs. Name it and tag it now or later.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    } else {
        val big = book.live.size == 1
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // newest on top; numbered in the order they were started (as the notifications are)
            val numbered = book.live.mapIndexed { i, sw -> (i + 1) to sw }.reversed()
            items(numbered, key = { it.second.id }) { (n, sw) ->
                StopwatchCard(sw, n, now, big,
                    onLap = { store.lap(sw.id) }, onPause = { store.pause(sw.id) }, onResume = { store.resume(sw.id) },
                    onStop = {
                        val pending = book.assignedTo(sw.id).firstOrNull { it.at == 0L }
                        store.end(sw.id)
                        // given to a metric while it ran: eumeter is asked now, with its length
                        if (pending != null) store.book.value.run(sw.id)?.let { give.run(it, pending) }
                    },
                    onLabel = { labelling = sw.id },
                    givenTo = book.assignedTo(sw.id).firstOrNull { it.at == 0L }?.metricName,
                    onGive = { picking = sw.id })
            }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.Center) {
            FilledTonalButton(onClick = { start() }) { EuLabel("Start another") }
        }
    }

    picking?.let { id ->
        AssignDialog(book, title = "When it stops, give it to", onPick = { uid, name ->
            store.assign(com.eumeter.euclock.core.Assigned(id, uid, name, 0L)); picking = null
        }, onDismiss = { picking = null })
    }

    labelling?.let { id ->
        val sw = book.stopwatch(id)
        if (sw == null) labelling = null
        else LabelDialog(sw.name, sw.tags, book.knownTags(),
            onSave = { name, tags -> store.label(id, name, tags); labelling = null }, onDismiss = { labelling = null })
    }

    if (asking) EuConfirm(
        title = "Show running stopwatches in notifications?",
        text = "Each running stopwatch gets a quiet notification with Lap and Stop, so you can use it without opening euclock. " +
            "Android asks next. You can change this in Settings at any time.",
        confirm = "Continue",
        dismiss = "Not now",
        onConfirm = {
            asking = false; prefs.askedNotifications = true
            askAndroid.launch(Manifest.permission.POST_NOTIFICATIONS)
        },
        onDismiss = { asking = false; prefs.askedNotifications = true },
    )
}

@Composable
private fun StopwatchCard(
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
    onGive: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var allLaps by rememberSaveable(sw.id) { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.medium, color = c.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    EuLabel(Notifier.title(sw, number), style = MaterialTheme.typography.titleMedium)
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
            TextButton(onClick = onGive, contentPadding = PaddingValues(horizontal = 0.dp)) {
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
private fun LapLine(n: Int, splitMs: Long, totalMs: Long, modifier: Modifier = Modifier) {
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
private fun LabelDialog(name: String, tags: List<String>, known: List<String>, onSave: (String, List<String>) -> Unit, onDismiss: () -> Unit) {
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

// ── the history ────────────────────────────────────────────────────────────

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

@Composable
fun RunPage(store: ClockStore, book: Book, run: RunRow, onBack: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val give = rememberGiveToEumeter(store)
    var giving by remember { mutableStateOf<String?>(null) }
    var labelling by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val laps: List<LapRow> = book.lapsOf(run.id)
    EuTopBar(run.name.ifBlank { "Stopwatch" }, onBack = onBack) {
        IconButton(onClick = { labelling = true }) { Icon(EuIcons.Edit, contentDescription = "Name and tags") }
        IconButton(onClick = { deleting = true }) { EuDeleteIcon("Delete") }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            SelectionContainer {
                Column {
                    Text(TimeText.watch(run.elapsedMs), style = Tabular, fontSize = 56.sp, fontWeight = FontWeight.Light)
                    Text(buildString {
                        append(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(run.started)))
                        append(" · ${clockTime(run.started)}–${clockTime(run.ended)}")
                        if (run.pausedMs >= 1000) append(" · paused ${TimeText.length(run.pausedMs)}")
                    }, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    if (run.tags.isNotEmpty()) Text(run.tags.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = c.primary)
                }
            }
            // C2: the run (or any lap) given to an eumeter metric, as a duration entry through eumeter's capture
            Spacer(Modifier.height(8.dp))
            for (a in book.assignedTo(run.id)) Text(
                if (a.at == 0L) "To give to ${a.metricName.ifBlank { "a metric" }} — waiting" else "Given to ${a.metricName} in eumeter",
                style = MaterialTheme.typography.bodySmall, color = c.primary)
            val pending = book.assignedTo(run.id).firstOrNull { it.at == 0L }
            TextButton(onClick = { if (pending != null) give.run(run, pending) else giving = run.id }, contentPadding = PaddingValues(0.dp)) {
                EuLabel(if (pending != null) "Give to ${pending.metricName.ifBlank { "a metric" }} now" else "Give to an eumeter metric…")
            }
        }
        if (laps.isNotEmpty()) {
            item {
                Spacer(Modifier.height(20.dp))
                val style = MaterialTheme.typography.labelLarge
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    Text("Lap", style = style, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text("Split", style = style, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    Text("Total", style = style, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                }
                HorizontalDivider()
            }
            items(laps, key = { "l${it.n}" }) { l ->
                val target = com.eumeter.euclock.core.Assigned.lapTarget(run.id, l.n)
                Column(Modifier.clickable { giving = target }) {
                    SelectionContainer { LapLine(l.n, l.splitMs, l.totalMs) }
                    book.assignedTo(target).firstOrNull()?.let {
                        Text("Given to ${it.metricName}", style = MaterialTheme.typography.labelSmall, color = c.primary)
                    }
                }
            }
            // the stretch after the last lap, so the splits add up to the time
            val rest = run.elapsedMs - laps.last().totalMs
            if (rest > 0) item {
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    val style = Tabular.merge(MaterialTheme.typography.bodyMedium)
                    Text("To stop", style = style, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(TimeText.watch(rest), style = style, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    Text(TimeText.watch(run.elapsedMs), style = style, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                }
            }
        }
    }
    giving?.let { target ->
        AssignDialog(book, title = if (target == run.id) "Give this run to" else "Give lap ${target.substringAfter('#')} to", onPick = { uid, name ->
            giving = null
            if (target == run.id) give.run(run, com.eumeter.euclock.core.Assigned(target, uid, name, 0L))
            else laps.firstOrNull { "${run.id}#${it.n}" == target }?.let { give.lap(run, it, uid, name) }
        }, onDismiss = { giving = null })
    }
    if (labelling) LabelDialog(run.name, run.tags, book.knownTags(),
        onSave = { n, t -> store.label(run.id, n, t); labelling = false }, onDismiss = { labelling = false })
    if (deleting) EuConfirm(
        title = "Delete this run?",
        text = if (laps.isEmpty()) "It is removed from euclock's history. This can't be undone."
        else "It and its ${laps.size} ${if (laps.size == 1) "lap" else "laps"} are removed from euclock's history. This can't be undone.",
        confirm = "Delete",
        destructive = true,
        onConfirm = { deleting = false; store.delete(run.id); onBack() },
        onDismiss = { deleting = false },
    )
}

// ── settings ───────────────────────────────────────────────────────────────

@Composable
fun SettingsPage(
    theme: ThemeMode,
    setTheme: (ThemeMode) -> Unit,
    notificationsOn: Boolean,
    setNotifications: (Boolean) -> Unit,
    store: ClockStore,
    eumeter: Boolean?,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    EuTopBar("Settings", onBack = onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        EuSection("Theme")
        Spacer(Modifier.height(4.dp))
        listOf(ThemeMode.DARK to "Dark", ThemeMode.LIGHT to "Light", ThemeMode.SYSTEM to "As the phone").forEach { (mode, label) ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = theme == mode, onClick = { setTheme(mode) }, role = Role.RadioButton)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = theme == mode, onClick = null)
                Spacer(Modifier.width(12.dp))
                Text(label, style = MaterialTheme.typography.bodyLarge)
            }
        }
        com.eumeter.look.EuTonesRow()
        Spacer(Modifier.height(20.dp))
        EuSwitchRow(
            "Show in notifications", notificationsOn,
            onChange = { setNotifications(it); Notifier.sync(ctx, store.book.value) },
            about = "Each running stopwatch, quietly, with Lap and Stop",
        )
        val blocked = Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (notificationsOn && blocked) {
            Text("Android isn't letting euclock show notifications.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            }, contentPadding = PaddingValues(0.dp)) { EuLabel("Allow in Android's settings") }
        }
        Spacer(Modifier.height(20.dp))
        EuSection("What rings", when (eumeter) {
            true -> "eumeter is on this phone: it keeps every alarm, timer and reminder in its record and rings them. euclock shows and edits them, with more options."
            false -> "eumeter isn't on this phone: euclock rings its own alarms and timers. If eumeter is installed later, they move to eumeter and it rings them."
            null -> ""
        })
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, OwnEngine.get(ctx).logText().lines().takeLast(400).reversed().joinToString("\n"))
            runCatching { ctx.startActivity(Intent.createChooser(send, "Share alarm log")) }
        }, contentPadding = PaddingValues(0.dp)) { EuLabel("Share alarm log…") }
    }
}

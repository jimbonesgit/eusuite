package com.eumeter.euclock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.MoreTime
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.TimeText
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.launch

/**
 * The timers on the grid: every kept timer — whether eumeter keeps it or
 * eutime does, a length started here with one tap included (it is kept from
 * then on: [Clocks.startOnGrid]) — at rest or running; and a one-off started
 * from outside the page (the system's "set a timer") only while it runs.
 */
fun timersOf(listing: FamilyClock.Listing?): List<FamilyClock.Item> =
    listing?.items.orEmpty().filter { it.kind == FamilyClock.Kind.TIMER && (!it.quick || it.run != null) }

/** What a timer tile and page read: time left (or the length when it isn't running), "Time's up" when done. */
private fun timerTime(t: FamilyClock.Item, now: Long): String {
    val run = t.run ?: return if (t.stopwatch) TimeText.watch(0, tenths = false) else TimeText.watch(t.timerSecs * 1000, tenths = false)
    if (run.finishedAt != null) return "Time's up"
    val left = run.remainingMs(now)
    return if (left != null) TimeText.watch(left + 999, tenths = false) else TimeText.watch(run.elapsedMs(now), tenths = false)
}

/**
 * A TIMER'S ACTS, BY ITS STATE (plain, tested — the tile and the page read
 * this one list): at rest Start; running Pause · +1 min · Stop · Reset;
 * paused Resume · Stop · Reset; done, Off.
 *
 * **Reset** lets the run go and keeps nothing (the door's `discard`) — it is
 * there whenever a run is in progress, linked or not. **Stop** is shown only
 * where it is a different thing: with eumeter, which keeps a stopped run as
 * one of the timer's rows. Alone, eutime keeps no timer runs, so Stop and
 * Reset would be one act under two names.
 *
 * LINKED to a metric ([linked], docs/EUTIME.md §11), that act is **Record**:
 * the run ends into the metric (for a timer eumeter keeps it IS eumeter's
 * stop, which logs the run where the timer is linked; for a countdown of
 * eutime's own it sends the run). Not linked, and eumeter takes runs
 * ([records]): **Record into…** opens the picker right there, as on a
 * stopwatch.
 */
object TimerActs {
    const val TOGGLE = "toggle"; const val EXTEND = "extend"; const val STOP = "stop"; const val RESET = "reset"; const val OFF = "off"
    const val LINK = "link"

    data class Act(val kind: String, val word: String, val keep: Int)

    fun of(run: FamilyClock.Run?, eumeter: Boolean, linked: Boolean = false, records: Boolean = false): List<Act> = when {
        run == null -> listOfNotNull(Act(TOGGLE, "Start", 0), Act(LINK, "Record into…", 1).takeIf { records && !linked })
        run.finishedAt != null -> listOf(Act(OFF, "Off", 0))
        else -> buildList {
            add(Act(TOGGLE, if (run.running) "Pause" else "Resume", 0))
            if (run.targetMs != null && run.running) add(Act(EXTEND, "+1 min", 3))
            if (linked) add(Act(STOP, "Record", 2)) else if (eumeter) add(Act(STOP, "Stop", 2))
            if (records && !linked) add(Act(LINK, "Record into…", 4))
            add(Act(RESET, "Reset", 1))
        }
    }
}

/**
 * TIMERS (docs/EUTIME.md §8 point 4): EUTIME'S OWN GRID OF TIMERS, the
 * same design as the stopwatches — eumeter's grid (hold to arrange), one
 * tile each with its acts on its face ([TimerActs]: start / pause, +1 min,
 * Stop, Reset — as many as the tile holds), a tap opens the timer.
 * Standalone, eutime keeps them and rings them; with eumeter each is one
 * of eumeter's TIMER metrics (eumeter's engine rings it) WITH NO TILE THERE:
 * it lives on this grid. "Put on home" on its page ([PutOnHome]) is the one
 * way onto eumeter's home, where its tile is this same timer — never a
 * second set — and comes off again without the timer going anywhere.
 *
 * "+ New timer" (in the bar) opens one sheet with the presets inside it.
 * Only while there are no timers yet do the presets stand on the page.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.TimersTab(
    listing: FamilyClock.Listing?, eumeter: Boolean?, ringing: Clocks,
    /** The lengths kept for one-tap starts (s), and where a change is kept. */
    savedPresets: List<Long>, keepPresets: (List<Long>) -> Unit,
    grid: ClockGridState, onPhone: Boolean,
    layout: String?, keepLayout: (String?) -> Unit,
    open: (FamilyClock.Item) -> Unit,
    adding: Boolean, onAdding: (Boolean) -> Unit,
    /** A countdown was just started here (the phone asks for notifications the first time: a ring shows over the lock screen through one). */
    onStarted: () -> Unit = {},
    /** The lengths last started once (s), newest first, and where a change is kept (this device's). */
    savedRecent: List<Long> = emptyList(), keepRecent: (List<Long>) -> Unit = {},
    /** A word the person must see (a start or a save that didn't take). */
    say: (String) -> Unit = {},
    /** What the new-timer sheet opens with (the system's "set a timer": a length, a name). */
    prefill: Pair<Long?, String> = null to "",
) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val now = rememberSecond()
    var presets by remember { mutableStateOf(savedPresets) }
    var recent by remember { mutableStateOf(savedRecent) }
    val timers = timersOf(listing)
    val notTaken = if (eumeter == true) "eumeter didn't take it." else "it couldn't be kept."
    val records by ringing.records.collectAsState()
    var linking by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<FamilyClock.Item?>(null) }
    fun startOnce(secs: Long, name: String? = null) {
        scope.launch {
            // A LENGTH STARTED HERE STAYS ON THE GRID (Jim, 2026-11-26: "deleting as soon as reset defeats the whole
            // point of having a grid"): the resting tile of that length starts, or a new one is kept and starts. It is
            // eutime's own, eumeter here or not, so nothing is made in eumeter for it (§11).
            if (ringing.startOnGrid(secs, name)) {
                // A LENGTH USED ONCE IS ONE TAP AWAY AGAIN (U56: a finished one-off left no trace)
                recent = TimerRecent.used(recent, secs); keepRecent(recent)
                onStarted()
            } else say("The ${presetWords(secs)} timer didn't start: it couldn't be kept.")
        }
    }
    fun act(a: FamilyClock.Act, t: FamilyClock.Item, secs: Long? = null) {
        scope.launch {
            if (!ringing.timer(a, t.uid, secs = secs, name = t.name)) say("${itemTitle(t)}: that didn't take — $notTaken")
            else if (a == FamilyClock.Act.START) onStarted()
        }
    }

    if (listing != null && timers.isEmpty()) {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("Timers you keep stand here", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text("Each rings when it's done. Start as many as you like.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Text("Start one now", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                for (s in TimerRecent.offered(recent, presets)) SuggestionChip(onClick = { startOnce(s) }, label = { EuLabel(presetWords(s)) })
            }
            Spacer(Modifier.height(12.dp))
            NewThingButton("New timer") { onAdding(true) }
        }
    } else {
        // THE PRESETS STAY IN REACH WHILE TIMERS RUN (usability 2026-11-21, U56: they vanished with the
        // first timer, and a second cost "+", a chip and "Start once"). One tap starts that length's tile (kept from then on); the
        // lengths last used come first. Hidden while the grid is arranged (its own bar is there then).
        if (!grid.arranging) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EuLabel("Start", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            for (s in TimerRecent.offered(recent, presets)) SuggestionChip(onClick = { startOnce(s) }, label = { EuLabel(presetWords(s)) })
            // ANY LENGTH, hours too (Jim, 2026-11-23): the sheet where a length is typed, one tap from the row
            SuggestionChip(onClick = { onAdding(true) }, label = { EuLabel("Other…") })
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
        ClockGrid(
            items = timers, keyOf = { it.uid }, labelOf = { itemTitle(it) },
            layout = layout, keep = keepLayout, state = grid, onPhone = onPhone, modifier = Modifier.fillMaxSize(),
            // a tile goes from the grid only when the person takes it off (asked first): the timer goes with it
            onRemove = { removing = it },
            fleeting = { it.quick },
        ) { t, cell ->
            val run = t.run
            val finished = run?.finishedAt != null
            ClockTile(
                title = itemTitle(t), time = timerTime(t, now),
                line = when {
                    finished -> "Tap to turn off"
                    run?.paused == true -> "Paused" + (t.tie()?.let { " · Into ${it.words}" } ?: "")
                    t.link.isNotBlank() -> "Into ${t.tie()!!.words}"
                    t.quick -> "Once"
                    eumeter == true && t.tile -> "On eumeter's home"
                    else -> null
                },
                lineAccent = finished, dim = run == null || run.paused, alarm = finished,
                atRest = run == null, mouse = !onPhone,
                progress = run?.targetMs?.takeIf { it > 0 && !finished }?.let { target -> ((run.remainingMs(now) ?: 0L).toFloat() / target).coerceIn(0f, 1f) },
                onOpen = { if (finished) act(FamilyClock.Act.STOP, t) else open(t) },
                onHold = { grid.arranging = true },
                acts = TimerActs.of(run, eumeter == true && !ringing.isOwn(t.uid), linked = t.link.isNotBlank(), records = records).map { a ->
                    when (a.kind) {
                        TimerActs.TOGGLE -> TileAct(a.word, if (run?.running == true) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, a.keep, main = true) {
                            when {
                                run == null -> act(FamilyClock.Act.START, t, t.timerSecs.takeIf { it > 0 && !t.stopwatch })
                                run.running -> act(FamilyClock.Act.PAUSE, t)
                                else -> act(FamilyClock.Act.RESUME, t)
                            }
                        }
                        TimerActs.EXTEND -> TileAct(a.word, Icons.Outlined.MoreTime, a.keep) { act(FamilyClock.Act.EXTEND, t, 60) }
                        TimerActs.STOP -> TileAct(a.word, if (t.link.isNotBlank()) Icons.Outlined.Done else Icons.Outlined.Stop, a.keep) { act(FamilyClock.Act.STOP, t) }
                        TimerActs.RESET -> TileAct(a.word, Icons.Outlined.RestartAlt, a.keep) { act(FamilyClock.Act.DISCARD, t) }
                        TimerActs.LINK -> TileAct(a.word, Icons.Outlined.AddLink, a.keep) { linking = t.uid }
                        else -> TileAct(a.word, Icons.Outlined.NotificationsOff, a.keep, main = true) { act(FamilyClock.Act.STOP, t) }
                    }
                },
            )
        }
        }
    }
    removing?.let { t ->
        EuConfirm(
            title = "Delete ${itemTitle(t)}?",
            text = deleteWords(t, eumeter == true && !ringing.isOwn(t.uid)),
            confirm = "Delete", destructive = true,
            onConfirm = { removing = null; scope.launch { if (!ringing.delete(t)) say("${itemTitle(t)} wasn't deleted: $notTaken") } },
            onDismiss = { removing = null },
        )
    }
    // "Record into…" on a tile: the stopwatch's picker, right there
    linking?.let { uid ->
        val t = timers.firstOrNull { it.uid == uid }
        if (t == null) linking = null
        else TimerPick(ringing, t, onPick = { tie -> linking = null; scope.launch { if (!ringing.link(t, tie)) say("${itemTitle(t)}: the link wasn't kept.") } }, onClose = { linking = null })
    }
    if (adding) NewTimerDialog(
        presets = presets, prefill = prefill,
        onAdd = { secs, name ->
            onAdding(false)
            scope.launch {
                if (!ringing.save(FamilyClock.Edit(kind = FamilyClock.Kind.TIMER, name = name, timerSecs = secs)))
                    say("The ${name ?: presetWords(secs)} timer wasn't added: $notTaken")
            }
        },
        onStart = { secs, name -> onAdding(false); startOnce(secs, name) },
        onPresets = { presets = it; keepPresets(it) },
        onDismiss = { onAdding(false) },
    )
}

/**
 * "PUT ON HOME" — the family's ask, in eumessages' words (its thread menu),
 * for one timer or stopwatch. The home asks the person before it places
 * anything (eumeter: "Add to your home?"); eumeter gives one of its own
 * timers that timer's own tile, anything else a link tile that opens it
 * here. Taking the tile off the home again deletes nothing: it stays on
 * eutime's grid. Shown only where a home takes the ask ([Clocks.homeWays]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PutOnHome(clocks: Clocks, link: com.eumeter.common.EuLink, label: String) {
    // one item where the home is eumeter's (or eumeter isn't here); "Add to eumeter" AND "Add to home" where
    // eumeter is installed but another launcher is the home (Jim, 2026-11-22) — the family's shared choice (EuPin.ways)
    val ways = remember(link) { clocks.homeWays() }
    if (ways.isEmpty()) return
    val scope = rememberCoroutineScope()
    var problem by remember(link) { mutableStateOf<String?>(null) }
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (way in ways) TextButton(onClick = { scope.launch { problem = clocks.putOnHome(link, label, way) } }, contentPadding = PaddingValues(horizontal = 4.dp)) { EuLabel(way) }
        }
        problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

/** What deleting a timer does, said before it is done: one eumeter keeps is archived there; one of eutime's own is gone. */
private fun deleteWords(t: FamilyClock.Item, eumeters: Boolean): String =
    if (eumeters) "It goes from eutime and from eumeter's home; eumeter keeps it in its archive with its runs."
    else "It goes from the grid. This can't be undone."

/** A preset's words on its chip and in the kept list: "5 min", "1 h 30 min". */
private fun presetWords(s: Long) = TimeText.length(s * 1000).replace(" 00 s", "").replace(" 00 min", "")

/** The lengths last started once: a short list, newest first, kept by the host (this device's). */
object TimerRecent {
    const val KEPT = 3
    /** [recent] with [secs] just used: first, once, and no more than [KEPT]. */
    fun used(recent: List<Long>, secs: Long): List<Long> = (listOf(secs) + recent.filter { it != secs }).filter { it > 0 }.take(KEPT)
    /** What the one-tap row offers: the recent lengths first, then the presets that aren't among them. */
    fun offered(recent: List<Long>, presets: List<Long>): List<Long> = (recent.take(KEPT) + presets).filter { it > 0 }.distinct()
}

/**
 * "+ NEW TIMER": a length (the presets fill it with a tap), an optional
 * name, and two ways out — **Add** keeps it on the grid at rest, **Start**
 * keeps it on the grid and runs it now. Neither goes when it ends: a timer on
 * the grid stays until the person deletes it (2026-11-26; until then "Start
 * once" ran a one-off that left the grid at its end or at Reset). The presets
 * themselves are changed here too ("Edit presets"), where they are used.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewTimerDialog(
    presets: List<Long>,
    prefill: Pair<Long?, String>,
    onAdd: (secs: Long, name: String?) -> Unit,
    onStart: (secs: Long, name: String?) -> Unit,
    onPresets: (List<Long>) -> Unit,
    onDismiss: () -> Unit,
) {
    // kept with the screen: a length half typed is still there after a turn or a visit to another app (F2)
    var text by rememberSaveable { mutableStateOf(prefill.first?.let { TimeText.watch(it * 1000, tenths = false) }.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(prefill.second) }
    var editing by remember { mutableStateOf(false) }
    val secs = TimeText.parseLength(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New timer") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in presets) FilterChip(selected = secs == p, onClick = { text = TimeText.watch(p * 1000, tenths = false) },
                        label = { EuLabel(presetWords(p)) })
                }
                com.eumeter.look.EuOutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Length") },
                    supportingText = { Text(secs?.let { TimeText.length(it * 1000) } ?: "Minutes, or 1h 30m, or h:mm:ss") }, modifier = Modifier.fillMaxWidth())
                com.eumeter.look.EuOutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name (optional)") },
                    placeholder = { Text("Pasta") }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (secs != null && secs !in presets) TextButton(onClick = { onPresets((presets + secs).distinct().sorted()) }) { EuLabel("Keep as a preset") }
                    TextButton(onClick = { editing = !editing }) { EuLabel(if (editing) "Done with presets" else "Edit presets") }
                }
                if (editing) for (p in presets) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    EuLabel(presetWords(p), modifier = Modifier.weight(1f))
                    IconButton(onClick = { onPresets(presets - p) }) { EuDeleteIcon("Remove the ${presetWords(p)} preset") }
                }
                // the two ways out, said by what each does (U56: "Add" against "Start once" was a guess)
                Text("Both keep it on this page to use again. Start also runs it now; when it ends, it waits here at its length.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { FilledTonalButton(onClick = { secs?.let { onAdd(it, name.trim().ifBlank { null }) } }, enabled = secs != null) { EuLabel("Add") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { EuLabel("Cancel") }
                TextButton(onClick = { secs?.let { onStart(it, name.trim().ifBlank { null }) } }, enabled = secs != null) { EuLabel("Start") }
            }
        },
    )
}

/**
 * ONE TIMER, OPENED (depth; its acts are on its tile too): the time large,
 * the same acts (Start · Pause / Resume · +1 min · Stop · Reset; Off when it
 * rings), its length, whether it stands on eumeter's home too — or "Put on
 * home" — Edit (name, length, sound: the one editor) and Delete.
 */
@Composable
fun ColumnScope.TimerPage(
    uid: String, listing: FamilyClock.Listing?, eumeter: Boolean?, ringing: Clocks,
    onEdit: (FamilyClock.Item) -> Unit, onBack: () -> Unit, onStarted: () -> Unit = {},
    say: (String) -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val now = rememberSecond()
    val records by ringing.records.collectAsState()
    val t = listing?.items?.firstOrNull { it.uid == uid }
    if (t == null) { LaunchedEffect(listing) { if (listing != null) onBack() }; return }
    var deleting by remember { mutableStateOf(false) }
    val run = t.run
    val finished = run?.finishedAt != null
    val notTaken = if (eumeter == true) "eumeter didn't take it." else "it couldn't be kept."
    fun act(a: FamilyClock.Act, secs: Long? = null) {
        scope.launch { if (!ringing.timer(a, uid, secs = secs, name = t.name)) say("${itemTitle(t)}: that didn't take — $notTaken") }
    }
    EuTopBar(itemTitle(t), onBack = onBack) {
        if (!t.quick) IconButton(onClick = { onEdit(t) }) { androidx.compose.material3.Icon(EuIcons.Edit, contentDescription = "Name, length and sound") }
        if (!t.quick) IconButton(onClick = { deleting = true }) { EuDeleteIcon("Delete this timer") }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item {
            Text(timerTime(t, now), style = TabularFigures, fontSize = 64.sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false,
                color = if (finished) c.error else if (run == null || run.paused) c.onSurfaceVariant else c.onSurface)
            run?.targetMs?.takeIf { it > 0 && !finished }?.let { target ->
                LinearProgressIndicator(progress = { ((run.remainingMs(now) ?: 0L).toFloat() / target).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
            }
            Text(when {
                finished -> "Done"
                run == null -> if (t.stopwatch) "Counts up" else "Length ${TimeText.length(t.timerSecs * 1000)}"
                run.paused -> "Paused · of ${TimeText.watch(run.targetMs ?: 0, tenths = false)}"
                run.targetMs != null -> "Of ${TimeText.watch(run.targetMs!!, tenths = false)}" + com.eumeter.look.EuClock.phrase(" · rings at ${clockTime(run.dueAt ?: now)}")
                else -> "Counting up"
            }, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            // the tile's own acts (TimerActs), by their words
            val withEumeter = eumeter == true && !ringing.isOwn(uid)
            val linked = t.tie()
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in TimerActs.of(run, withEumeter, linked = linked != null, records = records)) when (a.kind) {
                    // where its runs go stands just below, with Change and Remove
                    TimerActs.LINK -> {}
                    TimerActs.OFF -> Button(onClick = { act(FamilyClock.Act.STOP) },
                        colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError)) { EuLabel(a.word) }
                    TimerActs.TOGGLE -> if (run == null) FilledTonalButton(onClick = { act(FamilyClock.Act.START, t.timerSecs.takeIf { it > 0 && !t.stopwatch }); onStarted() },
                        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp)) { EuLabel(a.word, style = MaterialTheme.typography.titleMedium) }
                    else FilledTonalButton(onClick = { act(if (run.running) FamilyClock.Act.PAUSE else FamilyClock.Act.RESUME) }) { EuLabel(a.word) }
                    TimerActs.EXTEND -> OutlinedButton(onClick = { act(FamilyClock.Act.EXTEND, 60) }) { EuLabel(a.word) }
                    TimerActs.STOP -> if (linked != null) FilledTonalButton(onClick = { act(FamilyClock.Act.STOP) }) { EuLabel(a.word) }
                        else OutlinedButton(onClick = { act(FamilyClock.Act.STOP) }) { EuLabel(a.word) }
                    else -> OutlinedButton(onClick = { act(FamilyClock.Act.DISCARD) }) { EuLabel(a.word) }
                }
            }
            if (run != null && !finished && (withEumeter || linked != null)) Text(
                if (linked != null) "Record ends this run and puts it into ${linked.words} in eumeter; so does turning it off once it has rung. Reset lets it go: nothing is recorded."
                else "Stop ends this run and eumeter keeps it. Reset lets it go: nothing is kept.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            // WHERE ITS RUNS GO (Jim, 2026-11-22: "of course. thats the whole d*** point here."): a timer is linked to
            // any duration or number metric exactly as a stopwatch is — kept or started once (a one-off: while it runs)
            if (records && !finished && (run != null || withEumeter)) {
                TimerLink(ringing, t, say)
                HorizontalDivider()
            }
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                when {
                    // a one-off started from outside this page (the system's "set a timer"): said so, and one tap keeps it
                    t.quick -> {
                        Text("Started from outside eutime: it goes when it's done, unless it is kept here.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        TextButton(onClick = {
                            // kept, it is listed under its own uid: this page (the one-off's) closes by itself
                            scope.launch { if (ringing.keepOnGrid(t.timerSecs.coerceAtLeast(1L), t.name, runId = t.uid) == null) say("${itemTitle(t)} wasn't kept: $notTaken") }
                        }, contentPadding = PaddingValues(horizontal = 4.dp)) { EuLabel("Keep on this page") }
                    }
                    eumeter == true && t.tile -> {
                        EuLabel("On eumeter's home too", style = MaterialTheme.typography.bodyLarge)
                        Text("Its tile there is this same timer: start it there or here.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                    // it lives here, on eutime's grid; onto a home only by this ask, which the home answers itself
                    else -> PutOnHome(ringing, FamilyClock.itemLink(uid), itemTitle(t))
                }
            }
        }
        // its runs, read from the metric they are recorded in: each can be changed or deleted there
        t.tie()?.let { tie -> item { LinkedRuns(ringing, tie, refresh = run == null) } }
    }
    if (deleting) EuConfirm(
        title = "Delete ${itemTitle(t)}?",
        text = deleteWords(t, eumeter == true && !ringing.isOwn(t.uid)),
        confirm = "Delete", destructive = true,
        onConfirm = { deleting = false; scope.launch { if (ringing.delete(t)) onBack() else say("${itemTitle(t)} wasn't deleted: $notTaken") } },
        onDismiss = { deleting = false },
    )
}

package com.eumeter.euclock.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.AlarmsTab
import com.eumeter.euclock.ClockTab
import com.eumeter.euclock.EditorPage
import com.eumeter.euclock.HistoryPage
import com.eumeter.euclock.LabelDialog
import com.eumeter.euclock.LapLine
import com.eumeter.euclock.StopwatchCard
import com.eumeter.euclock.Tabular
import com.eumeter.euclock.TimersTab
import com.eumeter.euclock.clockTime
import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.Mark
import com.eumeter.euclock.core.RunRow
import com.eumeter.euclock.core.TimeText
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuTopBar
import com.eumeter.look.LocalEuListMemory
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** The four tabs, in the order of the bar (the phone's). */
private enum class Tab(val key: String, val label: String) { CLOCK("clock", "Clock"), ALARMS("alarms", "Alarms"), TIMERS("timers", "Timers"), STOPWATCH("stopwatch", "Stopwatch");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

private sealed interface Page {
    data object Home : Page
    data object History : Page
    data class Run(val id: String) : Page
    data class Edit(val item: FamilyClock.Item?, val kind: FamilyClock.Kind) : Page
    data object Settings : Page
    data object Data : Page
}

private val raiseCount = mutableStateOf(0)
/** An item eumeter asked to show (eu://euclock/item/<uid>, its editor's "In euclock"): opened once the listing has it. */
private val handedItem = mutableStateOf<String?>(null)

private fun itemOf(link: String?): String? =
    com.eumeter.common.EuLink.parse(link)?.takeIf { it.app == com.eumeter.common.EuApps.EUCLOCK.name && it.kind == "item" }?.id?.ifBlank { null }

/** euclock's family socket (eu-desk): `show` (a second launch brings this one forward), `open {link}`, `hello`, `tones`. */
private val door = com.eumeter.desk.FamilySocket("euclock", offers = listOf("open", com.eumeter.common.FamilyTriggers.OP_OFFER,
    com.eumeter.desk.DeskBackup.BACKUP, com.eumeter.desk.DeskBackup.RESTORE)) { op, req ->
    when (op) {
        "show" -> { raiseCount.value++; com.eumeter.desk.SelfWindow.raise(); com.eumeter.desk.FamilySocket.ok() }
        "open" -> {
            val uid = itemOf(req.optString("link")) ?: return@FamilySocket com.eumeter.desk.FamilySocket.err("not-a-link")
            handedItem.value = uid; raiseCount.value++; com.eumeter.desk.SelfWindow.raise(); com.eumeter.desk.FamilySocket.ok()
        }
        "status" -> com.eumeter.desk.FamilySocket.ok()
        // eumeter's routines (docs/ROUTINES.md §7): the stopwatch triggers, as on the phone
        com.eumeter.common.FamilyTriggers.OP_OFFER -> com.eumeter.desk.DeskTriggers.offerAnswer(com.eumeter.euclock.core.ClockTriggerOffers.offers("this computer"))
        // eulock's sealed backups (docs/EULOCK_PROTECT.md): the stopwatch book and own alarms under "data/",
        // the settings (~/.config/euclock) under "settings/"; a restore is staged and put in place at the next start
        com.eumeter.desk.DeskBackup.BACKUP -> com.eumeter.desk.DeskBackup.answerBackup(req) { out -> writeBackup(out) }
        com.eumeter.desk.DeskBackup.RESTORE -> com.eumeter.desk.DeskBackup.answerRestore(req) { input -> com.eumeter.desk.DeskBackup.stage(DeskFiles.dir, input, "euclock", settingsDir) }
        // eumeter desktop's ask for the clock-use rows, while "Let eumeter record these" is on (DeskUse)
        DeskUse.OP -> DeskUse.answer(req)
        else -> null
    }
}

/** euclock's settings on this computer (euclock.properties: the tab, the clocks, its switches), backed up with its data. */
internal val settingsDir: java.io.File get() = java.io.File(com.eumeter.desk.XdgPaths.config, "euclock")

/**
 * Everything euclock keeps on this computer, as a tar (what a restore puts
 * back), file by file: its data under "data/", its settings under "settings/"
 * (the phone's backup carries its shared_prefs the same way).
 */
internal fun writeBackup(out: java.io.OutputStream, data: java.io.File = DeskFiles.dir, settings: java.io.File = settingsDir) {
    val tar = com.eumeter.common.TarOut(out)
    com.eumeter.common.EuTar.writeTree(data, tar, "data/", skip = { p -> p.endsWith(".tmp") })
    if (settings.isDirectory) com.eumeter.common.EuTar.writeTree(settings, tar, "settings/", skip = { p -> p.endsWith(".tmp") })
    tar.finish()
}

fun main(args: Array<String>) {
    val link = args.firstOrNull { it.startsWith("--link=") }?.removePrefix("--link=")
    if (!door.start() && !com.eumeter.desk.SelfWindow.secondCopyAllowed) {
        val req = if (link != null) org.json.JSONObject().put("op", "open").put("link", link) else org.json.JSONObject().put("op", "show")
        com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUCLOCK, req)
        return
    }
    // a backup handed back by eulock is put in place now, before the book is read (this copy holds the socket: no other runs)
    com.eumeter.desk.DeskBackup.applyPending(DeskFiles.dir, settingsDir)
    handedItem.value = itemOf(link)
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("euclock") { com.eumeter.look.EuTide.enabled = it }
    run()
}

private fun run() = application {
    // WM_CLASS pinned to "euclock" so the dock matches the desktop entry (the family's fix; inside application{})
    remember {
        runCatching {
            val toolkit = java.awt.Toolkit.getDefaultToolkit()
            val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
            field.isAccessible = true
            field.set(toolkit, "euclock")
        }
    }
    Window(
        onCloseRequest = ::exitApplication,
        title = "euclock",
        icon = painterResource("euclock-icon.png"),
        state = rememberWindowState(size = DpSize(560.dp, 860.dp)),
    ) {
        val scope = rememberCoroutineScope()
        val prefs = remember { DeskPrefs() }
        val clocks = remember { DeskClocks(scope, prefs).also { it.startEngine() } }
        val store = remember { DeskStore() }
        var theme by remember { mutableStateOf(prefs.theme) }
        val dark = when (theme) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; ThemeMode.SYSTEM -> isSystemInDarkTheme() }
        com.eumeter.look.EuFamily(dark) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                ClockDesktop(clocks, store, prefs, theme) { theme = it; prefs.theme = it }
            }
        }
    }
}

@Composable
private fun ClockDesktop(clocks: DeskClocks, store: DeskStore, prefs: DeskPrefs, theme: ThemeMode, setTheme: (ThemeMode) -> Unit) {
    val listing by clocks.listing.collectAsState()
    val eumeter by clocks.eumeter.collectAsState()
    val book by store.book.collectAsState()
    var tab by remember { mutableStateOf(Tab.of(prefs.tab) ?: Tab.CLOCK) }
    var page by remember { mutableStateOf<Page>(Page.Home) }
    var adding by remember { mutableStateOf(false) }
    var notificationsOn by remember { mutableStateOf(prefs.notifications) }
    // the phone's one editor (shared/Editor.kt) with the desktop's words and way into eumeter
    val editorPlace = remember(clocks) { DeskUse.editorPlace(clocks) }
    LaunchedEffect(Unit) { clocks.refresh() }
    val wanted = handedItem.value
    LaunchedEffect(wanted, listing) {
        val item = wanted?.let { w -> listing?.items?.firstOrNull { it.uid == w } } ?: return@LaunchedEffect
        tab = if (item.kind == FamilyClock.Kind.TIMER) Tab.TIMERS else Tab.ALARMS
        page = Page.Edit(item, item.kind); handedItem.value = null
    }

    CompositionLocalProvider(LocalEuListMemory provides prefs.listMemory) {
        Column(Modifier.fillMaxSize().onEscape { if (page != Page.Home) page = if (page is Page.Run) Page.History else Page.Home }) {
            when (val p = page) {
                Page.History -> HistoryPage(book, onBack = { page = Page.Home }, open = { page = Page.Run(it) })
                is Page.Run -> {
                    val run = book.run(p.id)
                    if (run == null) LaunchedEffect(Unit) { page = Page.History } else DeskRunPage(store, book, run, onBack = { page = Page.History })
                }
                Page.Settings -> DeskSettingsPage(theme, setTheme, notificationsOn, { prefs.notifications = it; notificationsOn = it }, eumeter, onBack = { page = Page.Home })
                Page.Data -> DeskDataPage(store, prefs, eumeter, clocks, onBack = { page = Page.Home })
                is Page.Edit -> EditorPage(p.item, p.kind, eumeter == true && !clocks.isOwn(p.item?.uid), clocks, editorPlace, onBack = { page = Page.Home })
                Page.Home -> {
                    EuTopBar("euclock", onBack = null) {
                        when (tab) {
                            Tab.ALARMS -> {
                                IconButton(onClick = { if (eumeter == true) adding = true else page = Page.Edit(null, FamilyClock.Kind.ALARM) }) {
                                    Icon(EuIcons.Add, contentDescription = "New alarm")
                                }
                                DropdownMenu(expanded = adding, onDismissRequest = { adding = false }) {
                                    DropdownMenuItem(text = { EuLabel("Alarm") }, leadingIcon = { Icon(Icons.Outlined.Alarm, null) },
                                        onClick = { adding = false; page = Page.Edit(null, FamilyClock.Kind.ALARM) })
                                    DropdownMenuItem(text = { EuLabel("Reminder") }, leadingIcon = { Icon(Icons.Outlined.Schedule, null) },
                                        onClick = { adding = false; page = Page.Edit(null, FamilyClock.Kind.REMINDER) })
                                }
                            }
                            Tab.STOPWATCH -> IconButton(onClick = { page = Page.History }) { Icon(Icons.AutoMirrored.Outlined.List, contentDescription = "History") }
                            else -> {}
                        }
                        IconButton(onClick = { page = Page.Data }) { Icon(Icons.Outlined.BarChart, contentDescription = "Data") }
                        EuGearMenu(onOpenSettings = { page = Page.Settings }) {
                            Choice("Theme", listOf("Dark", "Light", "System"), theme.ordinal) { setTheme(ThemeMode.entries[it]) }
                            Switch("Notify for euclock's own alarms and timers", notificationsOn) { prefs.notifications = it; notificationsOn = it }
                        }
                    }
                    when (tab) {
                        Tab.CLOCK -> ClockTab(prefs.zones, { prefs.zones = it }, listing?.strip?.firstOrNull { it.first >= System.currentTimeMillis() })
                        Tab.ALARMS -> AlarmsTab(listing, eumeter, clocks, open = { page = Page.Edit(it, it.kind) })
                        Tab.TIMERS -> TimersTab(listing, eumeter, clocks, prefs.presets, { prefs.presets = it },
                            open = { page = Page.Edit(it.takeIf { i -> i.uid.isNotBlank() }, it.kind) },
                            ringsWhere = "Each counts down in eumeter, which notifies when it's done.")
                        Tab.STOPWATCH -> DeskWatches(store, book)
                    }
                    NavigationBar {
                        for (t in Tab.entries) NavigationBarItem(
                            selected = tab == t, onClick = { tab = t; prefs.tab = t.key },
                            icon = { Icon(when (t) { Tab.CLOCK -> Icons.Outlined.Schedule; Tab.ALARMS -> Icons.Outlined.Alarm; Tab.TIMERS -> Icons.Outlined.HourglassBottom; Tab.STOPWATCH -> Icons.Outlined.Timer }, contentDescription = null) },
                            label = { Text(t.label, maxLines = 1, softWrap = false) },
                        )
                    }
                }
            }
        }
    }
}

/** Escape = Back (the desktop's dismiss key, as eumeter desktop's LocalDismissHandler). */
private fun Modifier.onEscape(back: () -> Unit): Modifier = this.onPreviewKeyEvent { e ->
    if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { back(); true } else false
}

/** The moment now, renewed every frame or so while something runs. */
@Composable
private fun rememberNow(store: DeskStore, book: Book): Mark {
    var now by remember { mutableStateOf(store.now()) }
    val ticking = book.live.any { it.running }
    LaunchedEffect(book, ticking) {
        now = store.now()
        while (ticking) { withFrameMillis { }; now = store.now(); delay(40) }
    }
    return now
}

/** The stopwatches: the phone's cards (shared/Watches.kt), "give to a metric" through eumeter desktop's capture door. */
@Composable
private fun ColumnScope.DeskWatches(store: DeskStore, book: Book) {
    val now = rememberNow(store, book)
    var labelling by remember { mutableStateOf<String?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    val give = remember(store) { DeskGive(store) { said = it } }
    var picking by remember { mutableStateOf<String?>(null) }
    if (book.live.isEmpty()) {
        Column(Modifier.fillMaxWidth().weight(1f).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(TimeText.watch(0), style = Tabular, fontSize = 64.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            FilledTonalButton(onClick = { store.start() }, contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp)) {
                EuLabel("Start", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))
            Text("Start more while one runs. Name it and tag it now or later. Stopped ones, with their laps, are kept in History (the list at the top).", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    } else {
        val big = book.live.size == 1
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
            FilledTonalButton(onClick = { store.start() }) { EuLabel("Start another") }
        }
    }
    picking?.let { id ->
        DeskAssignDialog(book, title = "When it stops, give it to", onPick = { uid, name ->
            store.assign(com.eumeter.euclock.core.Assigned(id, uid, name, 0L)); picking = null
        }, onDismiss = { picking = null })
    }
    said?.let { s -> EuConfirm(title = "Not given", text = s, confirm = "OK", onConfirm = { said = null }, onDismiss = { said = null }) }
    labelling?.let { id ->
        val sw = book.stopwatch(id)
        if (sw == null) labelling = null
        else LabelDialog(sw.name, sw.tags, book.knownTags(), onSave = { name, tags -> store.label(id, name, tags); labelling = null }, onDismiss = { labelling = null })
    }
}

/** One ended run: its time, laps, name and tags, delete, and giving it (or a lap) to an eumeter metric — the phone's run page. */
@Composable
private fun DeskRunPage(store: DeskStore, book: Book, run: RunRow, onBack: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var said by remember { mutableStateOf<String?>(null) }
    val give = remember(store) { DeskGive(store) { said = it } }
    var giving by remember { mutableStateOf<String?>(null) }
    var labelling by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val laps = book.lapsOf(run.id)
    EuTopBar(run.name.ifBlank { "Stopwatch" }, onBack = onBack) {
        IconButton(onClick = { labelling = true }) { Icon(EuIcons.Edit, contentDescription = "Name and tags") }
        IconButton(onClick = { deleting = true }) { EuDeleteIcon("Delete") }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            androidx.compose.foundation.text.selection.SelectionContainer {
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
            androidx.compose.material3.TextButton(onClick = { if (pending != null) give.run(run, pending) else giving = run.id }, contentPadding = PaddingValues(0.dp)) {
                EuLabel(if (pending != null) "Give to ${pending.metricName.ifBlank { "a metric" }} now" else "Give to an eumeter metric…")
            }
            Spacer(Modifier.height(12.dp))
        }
        items(laps, key = { "l${it.n}" }) { l ->
            val target = com.eumeter.euclock.core.Assigned.lapTarget(run.id, l.n)
            Column(Modifier.clickable { giving = target }) {
                androidx.compose.foundation.text.selection.SelectionContainer { LapLine(l.n, l.splitMs, l.totalMs) }
                book.assignedTo(target).firstOrNull()?.let {
                    Text("Given to ${it.metricName}", style = MaterialTheme.typography.labelSmall, color = c.primary)
                }
            }
        }
    }
    giving?.let { target ->
        DeskAssignDialog(book, title = if (target == run.id) "Give this run to" else "Give lap ${target.substringAfter('#')} to", onPick = { uid, name ->
            giving = null
            if (target == run.id) give.run(run, com.eumeter.euclock.core.Assigned(target, uid, name, 0L))
            else laps.firstOrNull { "${run.id}#${it.n}" == target }?.let { give.lap(run, it, uid, name) }
        }, onDismiss = { giving = null })
    }
    said?.let { s -> EuConfirm(title = "Not given", text = s, confirm = "OK", onConfirm = { said = null }, onDismiss = { said = null }) }
    if (labelling) LabelDialog(run.name, run.tags, book.knownTags(),
        onSave = { n, t -> store.label(run.id, n, t); labelling = false }, onDismiss = { labelling = false })
    if (deleting) EuConfirm(
        title = "Delete this run?",
        text = "It is removed from euclock's history. This can't be undone.",
        confirm = "Delete", destructive = true,
        onConfirm = { deleting = false; store.delete(run.id); onBack() },
        onDismiss = { deleting = false },
    )
}

/** Settings: the theme, the own engine's notifications, and which engine is in charge. */
@Composable
private fun DeskSettingsPage(theme: ThemeMode, setTheme: (ThemeMode) -> Unit, notifications: Boolean, setNotifications: (Boolean) -> Unit,
                             eumeter: Boolean?, onBack: () -> Unit) {
    val c = MaterialTheme.colorScheme
    EuTopBar("Settings", onBack = onBack)
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        com.eumeter.look.EuSection("Look")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m ->
                androidx.compose.material3.FilterChip(selected = theme == m, onClick = { setTheme(m) },
                    label = { EuLabel(m.name.lowercase().replaceFirstChar { it.uppercase() }) })
            }
        }
        Spacer(Modifier.height(16.dp))
        com.eumeter.look.EuSection("Alarms and timers")
        Text(when (eumeter) {
            true -> "eumeter is running: every alarm, timer and reminder here is eumeter's, and eumeter notifies for them (the phone rings)."
            false -> "eumeter isn't running: euclock keeps its own plain alarms and timers and notifies for them while it is open. When eumeter starts, they are handed over to it."
            null -> ""
        }, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        com.eumeter.look.EuSwitchRow("Notify for euclock's own alarms and timers", notifications, setNotifications)
    }
}

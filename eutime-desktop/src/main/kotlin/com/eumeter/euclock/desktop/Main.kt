package com.eumeter.euclock.desktop

import com.eumeter.look.LocalEuOpen
import com.eumeter.euclock.RingPage
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import com.eumeter.look.desk.euMouseBack
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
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
import com.eumeter.euclock.EarlierRunPage
import com.eumeter.euclock.EditorPage
import com.eumeter.euclock.HistoryPage
import com.eumeter.euclock.MetronomeTab
import com.eumeter.euclock.NewThingButton
import com.eumeter.euclock.StopwatchesPage
import com.eumeter.euclock.TimerPage
import com.eumeter.euclock.TimersTab
import com.eumeter.euclock.WatchPage
import com.eumeter.euclock.timersOf
import com.eumeter.look.EuChipHost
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

/** The tabs, in the order of the bar (the phone's). */
/** The tab bar's height: the phone's NavigationBar is 80 dp for a thumb; under a pointer 60 holds its icon over its word. */
private val DeskTabBar = 60.dp

private enum class Tab(val key: String, val label: String) { CLOCK("clock", "Clock"), ALARMS("alarms", "Alarms"), TIMERS("timers", "Timers"), STOPWATCH("stopwatch", "Stopwatch"), METRONOME("metronome", "Metronome");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

private sealed interface Page {
    data object Home : Page
    data object History : Page
    data class Run(val id: String) : Page
    data class Watch(val id: String) : Page
    data class Timer(val uid: String) : Page
    data class Ring(val uid: String, val line: Int? = null) : Page
    data class Edit(val item: FamilyClock.Item?, val kind: FamilyClock.Kind, val from: Page = Home) : Page
    data object Settings : Page
    data object Data : Page
}

private val raiseCount = mutableStateOf(0)
/** An item eumeter asked to show (eu://eutime/item/<uid>, its editor's "In eutime"): opened once the listing has it. */
private val handedItem = mutableStateOf<FamilyClock.ItemRef?>(null)

private fun itemOf(link: String?): FamilyClock.ItemRef? = FamilyClock.itemOf(com.eumeter.common.EuLink.parse(link))

/** A stopwatch a home's tile asked to show (eu://eutime/watch/<id>, "Put on home"): opened at once; one deleted since shows the Stopwatch page. */
private val handedWatch = mutableStateOf<String?>(null)

private fun watchOf(link: String?): String? =
    com.eumeter.common.EuLink.parse(link)?.takeIf { it.app == com.eumeter.common.EuApps.EUTIME.name && it.kind == FamilyClock.LINK_WATCH }?.id?.ifBlank { null }

/** Takes a family link in; false when it is none of eutime's kinds. */
private fun handLink(link: String?): Boolean {
    itemOf(link)?.let { handedItem.value = it; return true }
    watchOf(link)?.let { handedWatch.value = it; return true }
    return false
}

/** Its one page as a tab other family apps can take, and their tabs over it (docs/SHARED_TABS.md §14); closed there, eutime closes as its window would. */
private val pageTabs = com.eumeter.look.desk.OnePageTabs("eutime", closedThere = { quitNow() })
@Volatile private var quitNow: () -> Unit = {}

/** eutime's family socket (eu-desk): `show` (a second launch brings this one forward), `open {link}`, `hello`, `tones`. */
private val door = com.eumeter.desk.FamilySocket("eutime", offers = listOf("open", com.eumeter.common.FamilyTriggers.OP_OFFER,
    com.eumeter.desk.DeskBackup.BACKUP, com.eumeter.desk.DeskBackup.RESTORE, com.eumeter.desk.TabWire.OP) + com.eumeter.desk.DeskSwitches.OPS) { op, req ->
    // eumeter's "What is recorded": Data › "Let eumeter record these" (DeskSwitchOffers)
    com.eumeter.desk.DeskSwitches.answer(op, req, DeskSwitchOffers.offers())?.let { return@FamilySocket it }
    when (op) {
        "show" -> { raiseCount.value++; com.eumeter.desk.SelfWindow.raise(); com.eumeter.desk.FamilySocket.ok() }
        "open" -> {
            if (!handLink(req.optString("link"))) return@FamilySocket com.eumeter.desk.FamilySocket.err("not-a-link")
            raiseCount.value++; com.eumeter.desk.SelfWindow.raise(); com.eumeter.desk.FamilySocket.ok()
        }
        "status" -> com.eumeter.desk.FamilySocket.ok()
        com.eumeter.desk.TabWire.OP -> pageTabs.answer(req)
        // eumeter's routines (docs/ROUTINES.md §7): the stopwatch triggers, as on the phone
        com.eumeter.common.FamilyTriggers.OP_OFFER -> com.eumeter.desk.DeskTriggers.offerAnswer(com.eumeter.euclock.core.ClockTriggerOffers.offers("this computer"))
        // eusafe's sealed backups (docs/EUSAFE_PROTECT.md): the stopwatch book and own alarms under "data/",
        // the settings (~/.config/eutime) under "settings/"; a restore is staged and put in place at the next start
        com.eumeter.desk.DeskBackup.BACKUP -> com.eumeter.desk.DeskBackup.answerBackup(req) { out -> writeBackup(out) }
        com.eumeter.desk.DeskBackup.RESTORE -> com.eumeter.desk.DeskBackup.answerRestore(req) { input -> com.eumeter.desk.DeskBackup.stage(DeskFiles.dir, input, "eutime", settingsDir) }
        // eumeter desktop's ask for the clock-use rows, while "Let eumeter record these" is on (DeskUse)
        DeskUse.OP -> DeskUse.answer(req)
        else -> null
    }
}

/** eutime's settings on this computer (euclock.properties: the tab, the clocks, its switches), backed up with its data. */
internal val settingsDir: java.io.File get() = java.io.File(com.eumeter.desk.XdgPaths.config, "eutime")

/**
 * Everything eutime keeps on this computer, as a tar (what a restore puts
 * back), file by file: its data under "data/", its settings under "settings/"
 * (the phone's backup carries its shared_prefs the same way).
 */
internal fun writeBackup(out: java.io.OutputStream, data: java.io.File = DeskFiles.dir, settings: java.io.File = settingsDir) {
    val tar = com.eumeter.common.TarOut(out)
    com.eumeter.common.EuTar.writeTree(data, tar, "data/", skip = { p -> p.endsWith(".tmp") })
    if (settings.isDirectory) com.eumeter.common.EuTar.writeTree(settings, tar, "settings/", skip = { p -> p.endsWith(".tmp") })
    tar.finish()
}

/** Said once in the window when folders exist under both the old name (euclock) and the new: nothing was moved (eu-desk OldHome). */
private var oldHomeNotice: String? = null

fun main(args: Array<String>) {
    // FIRST, before anything is read or made: eutime was euclock until 2026-11-22. Its folders on this
    // computer (~/.config/euclock, ~/.local/share/euclock) are renamed to eutime's: a rename, never a copy
    // or a delete; folders under both names are left as they are and said in the window.
    oldHomeNotice = com.eumeter.desk.OldHome.adoptFor(com.eumeter.common.EuApps.EUTIME).notice
    // `--link=eu://eutime/…` or a bare link (eu-desk FamilyOpen): the window already open shows it and comes forward
    val link = com.eumeter.desk.FamilyOpen.linkArg(args)
    if (!door.start() && !com.eumeter.desk.SelfWindow.secondCopyAllowed) {
        com.eumeter.desk.FamilyOpen.handOver(com.eumeter.common.EuApps.EUTIME.name, args)
        return
    }
    // a backup handed back by eusafe is put in place now, before the book is read (this copy holds the socket: no other runs)
    com.eumeter.desk.DeskBackup.applyPending(DeskFiles.dir, settingsDir)
    handLink(link)
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eutime") { com.eumeter.look.EuTide.enabled = it }
    // eumeter's "Hide the clock" is followed here too (eu-desk DeskClock; docs/ROUTINES.md §11.4)
    com.eumeter.desk.DeskClock.follow()
    run()
}

private fun run() = application {
    // WM_CLASS pinned to "eutime" so the dock matches the desktop entry (the family's fix; inside application{})
    remember {
        runCatching {
            val toolkit = java.awt.Toolkit.getDefaultToolkit()
            val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
            field.isAccessible = true
            field.set(toolkit, "eutime")
        }
    }
    // the clocks and the book live as long as eutime, not as its window: its page may be drawn in another app's strip
    val scope = rememberCoroutineScope()
    val prefs = remember { DeskPrefs() }
    // an alarm that rang or a countdown that ended while eutime's page is lent: the host's tab wears the family's orb (docs/SHARED_TABS.md §16)
    val clocks = remember { DeskClocks(scope, prefs).also { it.onTold = pageTabs::news; it.startEngine() } }
    // a tied stopwatch's runs wait while eumeter isn't running, and go when it is (DeskClocks.refresh)
    val store = remember {
        DeskStore(prefs, clocks).also { s ->
            clocks.onRecords = { s.flushSoon() }
            // a countdown of eutime's own that ended linked to a metric: by the stopwatches' outbox
            clocks.onRun = { run, tie -> s.keeper.send(run, tie); s.flushSoon() }
        }
    }
    var theme by remember { mutableStateOf(prefs.theme) }
    val dark = when (theme) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; ThemeMode.SYSTEM -> isSystemInDarkTheme() }
    val quit = { pageTabs.quit { exitApplication() } }
    quitNow = { javax.swing.SwingUtilities.invokeLater { quit() } }
    // asked to quit on the family socket (euinstaller, for an update that waits): its own Quit (eu-desk FamilyQuit)
    com.eumeter.desk.FamilyQuit.way = quitNow
    val page: @Composable () -> Unit = {
        com.eumeter.look.EuFamily(dark) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                // "Clock hidden · Show the clock" while eumeter hides it (eu-look EuClockNote)
                com.eumeter.look.EuClockNote({ com.eumeter.desk.DeskClock.showAgain() }) { ClockDesktop(clocks, store, prefs, theme) { theme = it; prefs.theme = it } }
            }
        }
    }
    // its page lent to another family app: drawn there, in a window of its own (eu-look/desktop OnePageTabs)
    com.eumeter.look.desk.OnePageLent(pageTabs, painterResource("eutime-icon.png")) { page() }
    Window(
        onCloseRequest = { quit() },
        visible = !pageTabs.away || pageTabs.extras.guests.isNotEmpty(),
        title = "eutime",
        icon = painterResource("eutime-icon.png"),
        // made where it was left, so its first frame is there (eu-desk WindowMemory.opening)
        state = run { val o = remember { com.eumeter.desk.WindowMemory.opening("eutime", 560, 780, decorated = true) }; rememberWindowState(placement = if (o.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating, position = if (o.x != null && o.y != null) androidx.compose.ui.window.WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else androidx.compose.ui.window.WindowPosition.PlatformDefault, size = DpSize(o.width.dp, o.height.dp)) },
    ) {
        // the window reopens as it was left: size, place, maximised (eu-desk WindowMemory)
        androidx.compose.runtime.DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "eutime"); onDispose { m.close() } }
        com.eumeter.look.desk.OnePageStrip(pageTabs, window, close = { quit() }) { page() }
    }
}

@Composable
internal fun ClockDesktop(clocks: DeskClocks, store: DeskStore, prefs: DeskPrefs, theme: ThemeMode, setTheme: (ThemeMode) -> Unit) {
    val listing by clocks.listing.collectAsState()
    val eumeter by clocks.eumeter.collectAsState()
    val records by clocks.records.collectAsState()
    val history by store.keeper.history.collectAsState()
    var tab by remember { mutableStateOf(Tab.of(prefs.tab) ?: Tab.CLOCK) }
    var page by remember { mutableStateOf<Page>(Page.Home) }
    // the quick dial ("+" on Alarms): null = not showing
    var quick by remember { mutableStateOf<com.eumeter.euclock.QuickAsk?>(null) }
    // the word after an act, and every change that didn't take (the family's chip, as on the phone)
    val chips = remember { com.eumeter.look.EuChips() }
    // folders under both the old name and the new: said until read, never a passing chip
    var homeNotice by remember { mutableStateOf(oldHomeNotice) }
    homeNotice?.let { words ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { homeNotice = null },
            title = { Text("eutime was euclock") },
            text = { androidx.compose.foundation.text.selection.SelectionContainer { Text(words, Modifier.verticalScroll(rememberScrollState())) } },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { homeNotice = null }) { EuLabel("OK") } },
        )
    }
    var newTimer by remember { mutableStateOf(false) }
    var newWatch by remember { mutableStateOf(false) }
    var notificationsOn by remember { mutableStateOf(prefs.notifications) }
    val watchGrid = remember { com.eumeter.euclock.ClockGridState() }
    val timerGrid = remember { com.eumeter.euclock.ClockGridState() }
    // the metronome ticks through this computer's sound output while eutime runs; it stops with the window
    val metronome = remember { DeskMetronome(prefs) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { metronome.stop() } }
    // the phone's one editor (shared/Editor.kt) with the desktop's words and way into eumeter
    val editorPlace = remember(clocks) { DeskUse.editorPlace(clocks) { chips.say(it) } }
    LaunchedEffect(Unit) { clocks.refresh(); store.flushSoon() }
    val wanted = handedItem.value
    LaunchedEffect(wanted, listing) {
        val w = wanted ?: return@LaunchedEffect
        val l = listing ?: return@LaunchedEffect
        val timer = l.items.firstOrNull { it.uid == w.uid }?.kind == FamilyClock.Kind.TIMER
        tab = if (timer) Tab.TIMERS else Tab.ALARMS
        page = if (timer) Page.Timer(w.uid) else Page.Ring(w.uid, w.line); handedItem.value = null
    }
    val wantedWatch = handedWatch.value
    LaunchedEffect(wantedWatch) {
        val id = wantedWatch ?: return@LaunchedEffect
        tab = Tab.STOPWATCH
        page = if (store.keeper.book.value.watch(id) != null) Page.Watch(id) else Page.Home
        handedWatch.value = null
    }
    fun back() { page = when (val p = page) { is Page.Run -> Page.History; is Page.Edit -> p.from; else -> Page.Home } }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val openFamily = remember { { l: com.eumeter.common.EuLink ->
        scope.launch { if (!kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.eumeter.desk.FamilyOpen.open(l) }) chips.say("${l.app} didn't open. Is it installed on this computer?") }; Unit
    } }
    CompositionLocalProvider(LocalEuListMemory provides prefs.listMemory, LocalEuOpen provides openFamily) {
      Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().onEscape {
            if (page != Page.Home) back() else { watchGrid.arranging = false; timerGrid.arranging = false }
        }) {
            RingBar(clocks.ring)
            when (val p = page) {
                Page.History -> HistoryPage(history, prefs.keepRuns, onBack = { back() }, open = { page = Page.Run(it) })
                is Page.Run -> {
                    val run = history.run(p.id)
                    if (run == null) LaunchedEffect(Unit) { page = Page.History } else EarlierRunPage(store, run, records, clocks, onBack = { back() })
                }
                is Page.Watch -> WatchPage(store, p.id, records, clocks, onBack = { back() })
                is Page.Timer -> TimerPage(p.uid, listing, eumeter, clocks, onEdit = { page = Page.Edit(it, it.kind, from = p) }, onBack = { back() }, say = { chips.say(it) })
                is Page.Ring -> RingPage(p.uid, p.line, listing, eumeter, clocks, editorPlace, onEdit = { page = Page.Edit(it, it.kind, from = p) }, onBack = { back() }, say = { chips.say(it) })
                Page.Settings -> DeskSettingsPage(theme, setTheme, notificationsOn, { prefs.notifications = it; notificationsOn = it }, prefs, eumeter, onBack = { back() })
                Page.Data -> DeskDataPage(store, prefs, eumeter, clocks, onBack = { back() }, say = { chips.say(it) })
                is Page.Edit -> EditorPage(p.item, p.kind, eumeter == true && !clocks.isOwn(p.item?.uid), clocks, editorPlace, onBack = { back() })
                Page.Home -> {
                    EuTopBar("eutime", onBack = null) {
                        val arranging = (tab == Tab.STOPWATCH && watchGrid.arranging) || (tab == Tab.TIMERS && timerGrid.arranging)
                        if (arranging) com.eumeter.ui.grid.EditDoneButton(onDone = { watchGrid.arranging = false; timerGrid.arranging = false })
                        else when (tab) {
                            // "+" IS THE DIAL (usability U20), as on the phone; a reminder has its own worded door in the list
                            Tab.ALARMS -> IconButton(onClick = { quick = com.eumeter.euclock.QuickAsk() }) { Icon(EuIcons.Add, contentDescription = "New alarm") }
                            Tab.TIMERS -> if (timersOf(listing).isNotEmpty()) NewThingButton("New timer") { newTimer = true }
                            Tab.STOPWATCH -> NewThingButton("New stopwatch") { newWatch = true }
                            else -> {}
                        }
                        if (!arranging) {
                            // every door has a word (usability F5, U59, U115): the data page, Earlier runs and arranging are named in the gear
                            EuGearMenu(onOpenSettings = { page = Page.Settings }) {
                                if (tab == Tab.STOPWATCH || (tab == Tab.TIMERS && timersOf(listing).isNotEmpty()))
                                    Action("Arrange tiles") { if (tab == Tab.STOPWATCH) watchGrid.arranging = true else timerGrid.arranging = true }
                                if (tab == Tab.STOPWATCH && history.runs.isNotEmpty()) Action("Earlier runs") { page = Page.History }
                                Action("Data") { page = Page.Data }
                                Divider()
                                Theme(com.eumeter.look.EuThemeChoice.valueOf(theme.name)) { setTheme(ThemeMode.valueOf(it.name)) }
                                Switch("Show in notifications", notificationsOn) { prefs.notifications = it; notificationsOn = it }
                            }
                        }
                    }
                    when (tab) {
                        Tab.CLOCK -> ClockTab(prefs.zones, { prefs.zones = it }, listing)
                        Tab.ALARMS -> AlarmsTab(listing, eumeter, clocks, open = { page = if (it.kind == FamilyClock.Kind.REMINDER) Page.Ring(it.uid) else Page.Edit(it, it.kind) },
                            onNewAlarm = { quick = com.eumeter.euclock.QuickAsk() },
                            onNewReminder = if (eumeter == true) ({ page = Page.Edit(null, FamilyClock.Kind.REMINDER) }) else null,
                            say = { chips.say(it) },
                            // an own alarm here rings only while eutime is open (U62)
                            ownCaveat = com.eumeter.euclock.EditorPlace.OWN_ON_DESKTOP)
                        Tab.TIMERS -> TimersTab(listing, eumeter, clocks, prefs.presets, { prefs.presets = it },
                            grid = timerGrid, onPhone = false,
                            layout = remember { store.keeper.layout("timers") }, keepLayout = { store.keeper.setLayout("timers", it) },
                            open = { page = Page.Timer(it.uid) }, adding = newTimer, onAdding = { newTimer = it },
                            savedRecent = prefs.recentTimers, keepRecent = { prefs.recentTimers = it }, say = { chips.say(it) })
                        Tab.STOPWATCH -> StopwatchesPage(store, watchGrid, onPhone = false, open = { page = Page.Watch(it) },
                            adding = newWatch, onAdding = { newWatch = it }, records = records, clocks = clocks)
                        Tab.METRONOME -> MetronomeTab(metronome)
                    }
                    // the phone's bottom bar at a pointer's height: Material's is 80 dp for thumbs (2026-11-28, eu-look EuDesk)
                    NavigationBar(Modifier.height(DeskTabBar), windowInsets = androidx.compose.foundation.layout.WindowInsets(0)) {
                        for (t in Tab.entries) NavigationBarItem(
                            selected = tab == t, onClick = { tab = t; prefs.tab = t.key; watchGrid.arranging = false; timerGrid.arranging = false },
                            icon = { Icon(when (t) { Tab.CLOCK -> Icons.Outlined.Schedule; Tab.ALARMS -> Icons.Outlined.Alarm; Tab.TIMERS -> Icons.Outlined.HourglassBottom; Tab.STOPWATCH -> Icons.Outlined.Timer; Tab.METRONOME -> Icons.Outlined.MusicNote }, contentDescription = null) },
                            label = { com.eumeter.look.EuFitLabel(t.label, Modifier.padding(horizontal = 4.dp)) },
                        )
                    }
                }
            }
        }
        EuChipHost(chips, Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = DeskTabBar + 12.dp))
      }
    }
    com.eumeter.euclock.QuickAlarmDial(quick, clocks, chips, onEdit = { page = Page.Edit(it, it.kind) }, onClose = { quick = null })
}

/** What rings now, over every page, with its Off (the ring sounds until then: [DeskRing]). */
@Composable
internal fun RingBar(ring: DeskRing) {
    val what by ring.ringing.collectAsState()
    val problem by ring.problem.collectAsState()
    val words = what ?: return
    val c = MaterialTheme.colorScheme
    Surface(color = c.errorContainer, contentColor = c.onErrorContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            com.eumeter.look.EuSelectable(Modifier.weight(1f)) {
                Column {
                    Text(words, style = MaterialTheme.typography.titleMedium)
                    problem?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
            androidx.compose.material3.Button(onClick = { ring.off() },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError)) { EuLabel("Off") }
        }
    }
}

/** Escape, Alt+Left and the mouse's back button = Back (the desktop's dismiss key, as eumeter desktop's LocalDismissHandler). */
private fun Modifier.onEscape(back: () -> Unit): Modifier {
    val leave = { if (com.eumeter.euclock.EditorLeave.ask?.invoke() != true) back(); true }
    return this.onPreviewKeyEvent { e -> com.eumeter.look.euIsBackKey(e) && leave() }.euMouseBack(leave)
}

/** Settings: the theme, the own engine's notifications, and which engine is in charge. */
@Composable
private fun DeskSettingsPage(theme: ThemeMode, setTheme: (ThemeMode) -> Unit, notifications: Boolean, setNotifications: (Boolean) -> Unit,
                             prefs: DeskPrefs, eumeter: Boolean?, onBack: () -> Unit) {
    val c = MaterialTheme.colorScheme
    EuTopBar("Settings", onBack = onBack)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        com.eumeter.look.EuSection("Look")
        // the family's one theme control (eu-look): Dark, Light, As the device
        com.eumeter.look.EuThemeRow(com.eumeter.look.EuThemeChoice.valueOf(theme.name), { setTheme(ThemeMode.valueOf(it.name)) })
        Spacer(Modifier.height(16.dp))
        com.eumeter.look.EuSection("Alarms and timers")
        Text(when (eumeter) {
            true -> "eumeter is running: every alarm, timer and reminder here is eumeter's, and eumeter notifies for them (the phone rings)."
            false -> "eumeter isn't running: eutime keeps its own plain alarms and timers. " + com.eumeter.euclock.EditorPlace.OWN_ON_DESKTOP + " When eumeter starts, they are handed over to it."
            null -> ""
        }, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        com.eumeter.look.EuSwitchRow("Show in notifications", notifications, setNotifications)
        Spacer(Modifier.height(16.dp))
        com.eumeter.look.EuSection("Stopwatches")
        var keep by remember { mutableStateOf(prefs.keepRuns) }
        com.eumeter.euclock.KeepRunsRow(keep) { keep = it; prefs.keepRuns = it }
    }
}

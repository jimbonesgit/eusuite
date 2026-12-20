package com.eumeter.euclock

import com.eumeter.look.LocalEuOpen
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.SystemAsk
import com.eumeter.look.EuChipHost
import com.eumeter.look.EuChips
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuTopBar
import com.eumeter.look.LocalEuListMemory
import kotlinx.coroutines.delay

/** The tabs, in the order of the bar (the metronome beside the timers and the stopwatch: Jim, 2026-11-23). */
enum class Tab(val key: String, val label: String) { CLOCK("clock", "Clock"), ALARMS("alarms", "Alarms"), TIMERS("timers", "Timers"), STOPWATCH("stopwatch", "Stopwatch"), METRONOME("metronome", "Metronome");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

private sealed interface Page {
    /** How many pages lie under this one: going deeper comes in from the right, Back from the left. */
    val depth: Int get() = when (this) { Home -> 0; is Run -> 2; is Edit -> from.depth + 1; else -> 1 }
    data object Home : Page
    data object History : Page
    data class Run(val id: String) : Page
    data object Settings : Page
    data object Data : Page
    data class Watch(val id: String) : Page
    data class Timer(val uid: String) : Page
    /** An alarm or reminder looked at (a link's page); [line] = the reminder of a set that was meant. */
    data class Ring(val uid: String, val line: Int? = null) : Page
    /** The one editor; [from] is where Back goes (a timer's page, or home). */
    data class Edit(val item: FamilyClock.Item?, val kind: FamilyClock.Kind, val from: Page = Home) : Page
    /** An editor that was open when Android ended eutime: opened again once the listing has the item (its fields are kept by the editor). */
    data class Reopen(val uid: String, val kind: FamilyClock.Kind) : Page
}

/**
 * WHERE THE PERSON WAS, KEPT WITH THE SCREEN (usability 2026-11-21, F2): a
 * page left for another app comes back as it was after Android ends the
 * process — the editor with what was typed in it (shared/Editor.kt keeps its
 * fields), a stopwatch's or a timer's page, Settings. One short line each.
 */
private val PageSaver = Saver<Page, String>(
    save = { p ->
        when (p) {
            Page.Home -> "home"; Page.History -> "history"; Page.Settings -> "settings"; Page.Data -> "data"
            is Page.Run -> "run|${p.id}"; is Page.Watch -> "watch|${p.id}"; is Page.Timer -> "timer|${p.uid}"; is Page.Ring -> "ring|${p.uid}|${p.line ?: ""}"
            is Page.Edit -> "edit|${p.kind.name}|${p.item?.uid.orEmpty()}"
            is Page.Reopen -> "edit|${p.kind.name}|${p.uid}"
        }
    },
    restore = { t ->
        val parts = t.split("|")
        val arg = parts.getOrElse(1) { "" }
        when (parts[0]) {
            "history" -> Page.History; "settings" -> Page.Settings; "data" -> Page.Data
            "run" -> Page.Run(arg); "watch" -> Page.Watch(arg); "timer" -> Page.Timer(arg); "ring" -> Page.Ring(arg, parts.getOrElse(2) { "" }.toIntOrNull())
            "edit" -> {
                val kind = FamilyClock.Kind.entries.firstOrNull { it.name == arg } ?: FamilyClock.Kind.ALARM
                parts.getOrElse(2) { "" }.let { uid -> if (uid.isBlank()) Page.Edit(null, kind) else Page.Reopen(uid, kind) }
            }
            else -> Page.Home
        }
    },
)

/**
 * EUTIME'S HOME: Clock · Alarms · Timers · Stopwatch on the family's bar,
 * each tab's own actions in the top bar ("+ New timer", "+ New stopwatch",
 * + for an alarm; Done while a grid is arranged; Earlier runs; the data page;
 * the gear). Every alarm, timer and reminder comes from [Ringing]: eumeter's
 * (rung by eumeter) when it is here, eutime's own otherwise. Stopwatches are
 * kept by [ClockStore] (docs/EUTIME.md §8).
 */
@Composable
fun ClockApp(
    store: ClockStore,
    prefs: Prefs,
    theme: ThemeMode,
    setTheme: (ThemeMode) -> Unit,
    wantedRun: String?,
    wantedItem: FamilyClock.ItemRef?,
    wantedTab: String?,
    /** What the system (or the icon's long-press) asked for: an alarm, a timer, a tab (core/SystemAsk). */
    wantedAsk: SystemAsk?,
    onWantedTaken: () -> Unit,
    /** A stopwatch a family link asked for (its tile on a home). */
    wantedWatch: String? = null,
    /** What a family link opened has been left (Back, Save, Delete): back to the app it was tapped in. */
    onGiveBack: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val ringing = remember { Ringing.get(ctx) }
    // THE WORD AFTER AN ACT, and every change that didn't take (FAMILY_UI §14; usability F1): the family's chip, over whatever page is showing
    val chips = remember { EuChips() }
    // the one editor's phone words and ways into eumeter (shared/Editor.kt; the desktop gives its own)
    val editorPlace = remember(ctx) {
        EditorPlace.phone(android.text.format.DateFormat.is24HourFormat(ctx)) { item, view ->
            val opened = when (view) {
                EumeterView.EDIT -> Eumeter.openEditor(ctx, item.uid, item.name)
                EumeterView.REMINDERS -> Eumeter.openReminders(ctx, item.uid, item.name)
                EumeterView.DATA -> Eumeter.openData(ctx, item.uid, item.name)
            }
            if (!opened) chips.say("eumeter didn't open. Is it installed and up to date?")
        }
    }
    val history by store.keeper.history.collectAsState()
    val listing by ringing.listing.collectAsState()
    val eumeter by ringing.eumeter.collectAsState()
    val records by ringing.records.collectAsState()
    val ownBook by OwnEngine.get(ctx).book.collectAsState()
    var tab by remember { mutableStateOf(Tab.of(prefs.tab) ?: Tab.CLOCK) }
    var page by rememberSaveable(stateSaver = PageSaver) { mutableStateOf<Page>(Page.Home) }
    var notificationsOn by remember { mutableStateOf(prefs.notifications) }
    // the quick dial (the "+", the launcher's New alarm, the system's "set an alarm"): null = not showing
    var quick by remember { mutableStateOf<QuickAsk?>(null) }
    var newTimer by rememberSaveable { mutableStateOf(false) }
    var timerPrefill by remember { mutableStateOf<Pair<Long?, String>>(null to "") }
    var newWatch by rememberSaveable { mutableStateOf(false) }
    var askNotify by remember { mutableStateOf(false) }
    val watchGrid = remember { ClockGridState() }
    val timerGrid = remember { ClockGridState() }
    val askAndroid = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { Notifier.sync(ctx, store.keeper.book.value) }

    // eumeter's listing, looked at again every half minute while eutime is open (and after every change)
    LaunchedEffect(Unit) { while (true) { ringing.refresh(); delay(30_000L) } }
    // without eumeter, the own book is the listing: follow it as it changes
    // (with eumeter too: a countdown started once is the own engine's in both modes, and must leave the grid when it is done)
    LaunchedEffect(ownBook, eumeter) { if (eumeter != null) ringing.refresh() }

    fun pickTab(t: Tab) { tab = t; prefs.tab = t.key; watchGrid.arranging = false; timerGrid.arranging = false }
    fun needsNotifications() = Build.VERSION.SDK_INT >= 33 &&
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    fun maybeAsk() { if (needsNotifications() && notificationsOn && !prefs.askedNotifications) askNotify = true }
    // the stopwatches' device: the store, and the notification ask the first time one starts
    val host = remember(store) {
        object : WatchHost by store {
            override fun start(id: String) { store.start(id); maybeAsk() }
        }
    }

    // A LINK'S PAGE IS A VISIT (Jim, 2026-12-20): leaving the page a link opened returns to the app it was tapped in,
    // not to eutime's own tabs. Going deeper from it (a timer's editor) is still the visit.
    var visit by rememberSaveable { mutableStateOf(-1) }
    LaunchedEffect(page) { if (visit > 0 && page.depth < visit) { visit = -1; onGiveBack() } }

    LaunchedEffect(wantedRun, wantedItem, wantedWatch, wantedTab, wantedAsk, listing) {
        when {
            wantedAsk != null -> {
                page = Page.Home; watchGrid.arranging = false; timerGrid.arranging = false
                when (wantedAsk) {
                    is SystemAsk.Alarm -> { tab = Tab.ALARMS; quick = QuickAsk(wantedAsk.hhmm, wantedAsk.label, wantedAsk.days) }
                    is SystemAsk.Timer -> { tab = Tab.TIMERS; timerPrefill = wantedAsk.secs to wantedAsk.label; newTimer = true }
                    SystemAsk.ShowAlarms -> tab = Tab.ALARMS
                    SystemAsk.ShowTimers -> tab = Tab.TIMERS
                }
                onWantedTaken()
            }
            wantedRun != null -> { tab = Tab.STOPWATCH; page = if (history.run(wantedRun) != null) Page.Run(wantedRun) else Page.Home; visit = page.depth; onWantedTaken() }
            wantedWatch != null -> { tab = Tab.STOPWATCH; page = Page.Watch(wantedWatch); visit = page.depth; onWantedTaken() }
            // looked at, not edited (shared/RingPage.kt); gone since: that page says so once the listing is read
            wantedItem != null -> listing?.let { l ->
                val timer = l.items.firstOrNull { it.uid == wantedItem.uid }?.kind == FamilyClock.Kind.TIMER
                tab = if (timer) Tab.TIMERS else Tab.ALARMS
                page = if (timer) Page.Timer(wantedItem.uid) else Page.Ring(wantedItem.uid, wantedItem.line); visit = page.depth; onWantedTaken()
            }
            wantedTab != null -> { Tab.of(wantedTab)?.let { tab = it }; page = Page.Home; onWantedTaken() }
        }
    }

    // an editor open when the process was ended: back on its item as soon as the listing has it (gone meanwhile: home)
    LaunchedEffect(page, listing) {
        val p = page as? Page.Reopen ?: return@LaunchedEffect
        val l = listing ?: return@LaunchedEffect
        page = l.items.firstOrNull { it.uid == p.uid }?.let { Page.Edit(it, it.kind) } ?: Page.Home
    }

    fun back() {
        page = when (val p = page) { is Page.Run -> Page.History; is Page.Edit -> p.from; else -> Page.Home }
    }
    BackHandler(enabled = page != Page.Home || watchGrid.arranging || timerGrid.arranging) {
        if (page == Page.Home) { watchGrid.arranging = false; timerGrid.arranging = false }
        else if (page is Page.Edit && EditorLeave.ask?.invoke() == true) Unit     // an editor with changes asks first
        else back()
    }

    val openFamily = remember(ctx) { { l: com.eumeter.common.EuLink -> if (!com.eumeter.seam.EuSeam.open(ctx, l)) chips.say("${l.app} didn't open. Is it installed and up to date?") } }
    CompositionLocalProvider(LocalEuListMemory provides prefs.listMemory, LocalEuOpen provides openFamily) {
      Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
          com.eumeter.look.EuPageMotion(page, page.depth) { p ->
          // the home's tab bar keeps clear of the phone's own buttons itself; every other page does it here
          Column(Modifier.fillMaxSize().then(if (p == Page.Home) Modifier else Modifier.navigationBarsPadding())) {
            when (p) {
                Page.History -> HistoryPage(history, prefs.keepRuns, onBack = { back() }, open = { page = Page.Run(it) })
                is Page.Run -> {
                    val run = history.run(p.id)
                    if (run == null) LaunchedEffect(Unit) { page = Page.History } else EarlierRunPage(host, run, records, ringing, onBack = { back() })
                }
                is Page.Watch -> WatchPage(host, p.id, records, ringing, onBack = { back() })
                is Page.Timer -> TimerPage(p.uid, listing, eumeter, ringing, onEdit = { page = Page.Edit(it, it.kind, from = p) }, onBack = { back() }, onStarted = { maybeAsk() },
                    say = { chips.say(it) })
                is Page.Ring -> RingPage(p.uid, p.line, listing, eumeter, ringing, editorPlace, onEdit = { page = Page.Edit(it, it.kind, from = p) }, onBack = { back() }, say = { chips.say(it) })
                Page.Settings -> SettingsPage(theme, setTheme, notificationsOn, { prefs.notifications = it; notificationsOn = it }, store, eumeter, onBack = { back() })
                Page.Data -> DataPage(store, prefs, eumeter, onBack = { back() }, say = { chips.say(it) }, openRun = { page = Page.Run(it) })
                is Page.Reopen -> EuTopBar(if (p.kind == FamilyClock.Kind.TIMER) "Timer" else if (p.kind == FamilyClock.Kind.REMINDER) "Reminder" else "Alarm", onBack = { page = Page.Home })
                is Page.Edit -> EditorPage(p.item, p.kind, eumeter == true && !ringing.isOwn(p.item?.uid), ringing, editorPlace, onBack = { back() })
                Page.Home -> {
                    EuTopBar("eutime", onBack = null) {
                        val arranging = (tab == Tab.STOPWATCH && watchGrid.arranging) || (tab == Tab.TIMERS && timerGrid.arranging)
                        if (arranging) com.eumeter.ui.grid.EditDoneButton(onDone = { watchGrid.arranging = false; timerGrid.arranging = false })
                        else when (tab) {
                            // "+" IS THE DIAL (usability U20): a one-off alarm in four taps; a reminder has its own worded door in the list
                            Tab.ALARMS -> IconButton(onClick = { quick = QuickAsk() }) { Icon(EuIcons.Add, contentDescription = "New alarm") }
                            Tab.TIMERS -> if (timersOf(listing).isNotEmpty()) NewThingButton("New timer") { timerPrefill = null to ""; newTimer = true }
                            Tab.STOPWATCH -> NewThingButton("New stopwatch") { newWatch = true }
                            else -> {}
                        }
                        if (!arranging) {
                            // EVERY DOOR HAS A WORD (usability F5, U59, U115): the data page and Earlier runs were bare icons
                            // here, and arranging a grid was a hold nobody is told about. They are named in the gear.
                            EuGearMenu(onOpenSettings = { page = Page.Settings }) {
                                if (tab == Tab.STOPWATCH || (tab == Tab.TIMERS && timersOf(listing).isNotEmpty()))
                                    Action("Arrange tiles") { if (tab == Tab.STOPWATCH) watchGrid.arranging = true else timerGrid.arranging = true }
                                if (tab == Tab.STOPWATCH && history.runs.isNotEmpty()) Action("Earlier runs") { page = Page.History }
                                Action("Data") { page = Page.Data }
                                Divider()
                                Choice("Theme", listOf("Dark", "Light", "As the phone"), theme.ordinal) { setTheme(ThemeMode.entries[it]) }
                                Switch("Show in notifications", notificationsOn) { prefs.notifications = it; notificationsOn = it; Notifier.sync(ctx, store.keeper.book.value) }
                            }
                        }
                    }
                    // eutime rings these itself: anything that would stop the ring showing is said here, for as long as it is true
                    // on Timers with eumeter too: a countdown started once rings from eutime's own engine in both modes (2026-11-22)
                    if ((eumeter == false && tab == Tab.ALARMS) || tab == Tab.TIMERS) RingHealthBanner()
                    com.eumeter.look.EuPageMotion(tab, tab.ordinal, Modifier.weight(1f)) { t -> Column(Modifier.fillMaxSize()) { when (t) {
                        Tab.CLOCK -> ClockTab(prefs.zones, { prefs.zones = it }, listing)
                        Tab.ALARMS -> AlarmsTab(listing, eumeter, ringing, open = { page = if (it.kind == FamilyClock.Kind.REMINDER) Page.Ring(it.uid) else Page.Edit(it, it.kind) },
                            onNewAlarm = { quick = QuickAsk() },
                            // only eumeter keeps reminders: offered while it answers, never offered and then refused (U60)
                            onNewReminder = if (eumeter == true) ({ page = Page.Edit(null, FamilyClock.Kind.REMINDER) }) else null,
                            say = { chips.say(it) })
                        Tab.TIMERS -> TimersTab(listing, eumeter, ringing, prefs.presets, { prefs.presets = it },
                            grid = timerGrid, onPhone = true,
                            layout = remember { store.keeper.layout("timers") }, keepLayout = { store.keeper.setLayout("timers", it) },
                            open = { page = Page.Timer(it.uid) }, adding = newTimer, onAdding = { newTimer = it; if (!it) timerPrefill = null to "" },
                            onStarted = { maybeAsk() },
                            savedRecent = prefs.recentTimers, keepRecent = { prefs.recentTimers = it },
                            say = { chips.say(it) }, prefill = timerPrefill)
                        Tab.STOPWATCH -> StopwatchesPage(host, watchGrid, onPhone = true, open = { page = Page.Watch(it) },
                            adding = newWatch, onAdding = { newWatch = it }, records = records, clocks = ringing)
                        // it ticks from a foreground service: its notification (with Stop) is asked for like a running timer's
                        Tab.METRONOME -> MetronomeTab(remember { PhoneMetronome.get(ctx) }, onStarted = { maybeAsk() })
                    } } }
                    NavigationBar {
                        for (t in Tab.entries) NavigationBarItem(
                            selected = tab == t, onClick = { pickTab(t) },
                            icon = { Icon(when (t) { Tab.CLOCK -> Icons.Outlined.Schedule; Tab.ALARMS -> Icons.Outlined.Alarm; Tab.TIMERS -> Icons.Outlined.HourglassBottom; Tab.STOPWATCH -> Icons.Outlined.Timer; Tab.METRONOME -> Icons.Outlined.MusicNote }, contentDescription = null) },
                            label = { com.eumeter.look.EuFitLabel(t.label, Modifier.padding(horizontal = 4.dp)) },
                        )
                    }
                }
            }
          } }
        }
        // above the tab bar (and an editor's Save), over every page
        EuChipHost(chips, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 92.dp))
      }
    }

    QuickAlarmDial(quick, ringing, chips, onEdit = { page = Page.Edit(it, it.kind) }, onClose = { quick = null },
        onSaved = { if (eumeter != true) maybeAsk() })

    if (askNotify) EuConfirm(
        title = "Show rings and running timers in notifications?",
        text = "A ring needs a notification to show over the lock screen, and a running timer or stopwatch gets a quiet one with its buttons. Android asks next.",
        confirm = "Continue", dismiss = "Not now",
        onConfirm = { askNotify = false; prefs.askedNotifications = true; askAndroid.launch(Manifest.permission.POST_NOTIFICATIONS) },
        onDismiss = { askNotify = false; prefs.askedNotifications = true },
    )
}

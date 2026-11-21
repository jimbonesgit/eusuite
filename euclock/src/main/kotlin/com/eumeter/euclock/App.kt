package com.eumeter.euclock

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.eumeter.common.FamilyClock
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuTopBar
import com.eumeter.look.LocalEuListMemory
import kotlinx.coroutines.delay

/** The four tabs, in the order of the bar. */
enum class Tab(val key: String, val label: String) { CLOCK("clock", "Clock"), ALARMS("alarms", "Alarms"), TIMERS("timers", "Timers"), STOPWATCH("stopwatch", "Stopwatch");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

private sealed interface Page {
    data object Home : Page
    data object History : Page
    data class Run(val id: String) : Page
    data object Settings : Page
    data object Data : Page
    data class Edit(val item: FamilyClock.Item?, val kind: FamilyClock.Kind) : Page
}

/**
 * EUCLOCK'S HOME: Clock · Alarms · Timers · Stopwatch on the family's bar,
 * each tab's own actions in the top bar (+ for a new one, the history, the
 * data page, the gear). Every alarm, timer and reminder comes from [Ringing]:
 * eumeter's (rung by eumeter) when it is here, euclock's own otherwise.
 */
@Composable
fun ClockApp(
    store: ClockStore,
    prefs: Prefs,
    theme: ThemeMode,
    setTheme: (ThemeMode) -> Unit,
    wantedRun: String?,
    wantedItem: String?,
    wantedTab: String?,
    onWantedTaken: () -> Unit,
) {
    val ctx = LocalContext.current
    val ringing = remember { Ringing.get(ctx) }
    // the one editor's phone words and ways into eumeter (shared/Editor.kt; the desktop gives its own)
    val editorPlace = remember(ctx) {
        EditorPlace.phone(android.text.format.DateFormat.is24HourFormat(ctx)) { item, view ->
            when (view) {
                EumeterView.EDIT -> Eumeter.openEditor(ctx, item.uid, item.name)
                EumeterView.REMINDERS -> Eumeter.openReminders(ctx, item.uid, item.name)
                EumeterView.DATA -> Eumeter.openData(ctx, item.uid, item.name)
            }
        }
    }
    val book by store.book.collectAsState()
    val listing by ringing.listing.collectAsState()
    val eumeter by ringing.eumeter.collectAsState()
    val ownBook by OwnEngine.get(ctx).book.collectAsState()
    var tab by remember { mutableStateOf(Tab.of(prefs.tab) ?: Tab.CLOCK) }
    var page by remember { mutableStateOf<Page>(Page.Home) }
    var notificationsOn by remember { mutableStateOf(prefs.notifications) }
    var adding by remember { mutableStateOf(false) }
    var askNotify by remember { mutableStateOf(false) }
    val askAndroid = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { Notifier.sync(ctx, store.book.value) }

    // eumeter's listing, looked at again every half minute while euclock is open (and after every change)
    LaunchedEffect(Unit) { while (true) { ringing.refresh(); delay(30_000L) } }
    // without eumeter, the own book is the listing: follow it as it changes
    LaunchedEffect(ownBook, eumeter) { if (eumeter == false) ringing.refresh() }

    LaunchedEffect(wantedRun, wantedItem, wantedTab, listing) {
        when {
            wantedRun != null -> { tab = Tab.STOPWATCH; page = Page.Run(wantedRun); onWantedTaken() }
            wantedItem != null -> listing?.items?.firstOrNull { it.uid == wantedItem }?.let { item ->
                tab = if (item.kind == FamilyClock.Kind.TIMER) Tab.TIMERS else Tab.ALARMS
                page = Page.Edit(item, item.kind); onWantedTaken()
            }
            wantedTab != null -> { Tab.of(wantedTab)?.let { tab = it }; page = Page.Home; onWantedTaken() }
        }
    }
    fun pickTab(t: Tab) { tab = t; prefs.tab = t.key }
    fun needsNotifications() = Build.VERSION.SDK_INT >= 33 &&
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    fun maybeAsk() { if (needsNotifications() && notificationsOn && !prefs.askedNotifications) askNotify = true }

    BackHandler(enabled = page != Page.Home) {
        page = when (page) { is Page.Run -> Page.History; else -> Page.Home }
    }

    CompositionLocalProvider(LocalEuListMemory provides prefs.listMemory) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            when (val p = page) {
                Page.History -> HistoryPage(book, onBack = { page = Page.Home }, open = { page = Page.Run(it) })
                is Page.Run -> {
                    val run = book.run(p.id)
                    if (run == null) LaunchedEffect(Unit) { page = Page.History } else RunPage(store, book, run, onBack = { page = Page.History })
                }
                Page.Settings -> SettingsPage(theme, setTheme, notificationsOn, { prefs.notifications = it; notificationsOn = it }, store, eumeter, onBack = { page = Page.Home })
                Page.Data -> DataPage(store, prefs, eumeter, onBack = { page = Page.Home })
                is Page.Edit -> EditorPage(p.item, p.kind, eumeter == true && !ringing.isOwn(p.item?.uid), ringing, editorPlace, onBack = { page = Page.Home })
                Page.Home -> {
                    EuTopBar("euclock", onBack = null) {
                        when (tab) {
                            Tab.ALARMS -> {
                                IconButton(onClick = { if (eumeter == true) adding = true else { page = Page.Edit(null, FamilyClock.Kind.ALARM); maybeAsk() } }) {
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
                            Switch("Show in notifications", notificationsOn) { prefs.notifications = it; notificationsOn = it; Notifier.sync(ctx, store.book.value) }
                        }
                    }
                    when (tab) {
                        Tab.CLOCK -> ClockTab(prefs.zones, { prefs.zones = it }, listing?.strip?.firstOrNull { it.first >= System.currentTimeMillis() })
                        Tab.ALARMS -> AlarmsTab(listing, eumeter, ringing, open = { page = Page.Edit(it, it.kind) })
                        Tab.TIMERS -> TimersTab(listing, eumeter, ringing, prefs.presets, { prefs.presets = it }, open = { page = Page.Edit(it.takeIf { i -> i.uid.isNotBlank() }, it.kind); maybeAsk() }, onStarted = { if (eumeter != true) maybeAsk() })
                        Tab.STOPWATCH -> WatchesPage(store, prefs, book, notificationsOn)
                    }
                    NavigationBar {
                        for (t in Tab.entries) NavigationBarItem(
                            selected = tab == t, onClick = { pickTab(t) },
                            icon = { Icon(when (t) { Tab.CLOCK -> Icons.Outlined.Schedule; Tab.ALARMS -> Icons.Outlined.Alarm; Tab.TIMERS -> Icons.Outlined.HourglassBottom; Tab.STOPWATCH -> Icons.Outlined.Timer }, contentDescription = null) },
                            label = { Text(t.label, maxLines = 1, softWrap = false) },
                        )
                    }
                }
            }
        }
    }

    if (askNotify) EuConfirm(
        title = "Show rings and running timers in notifications?",
        text = "A ring needs a notification to show over the lock screen, and a running timer or stopwatch gets a quiet one with its buttons. Android asks next.",
        confirm = "Continue", dismiss = "Not now",
        onConfirm = { askNotify = false; prefs.askedNotifications = true; askAndroid.launch(Manifest.permission.POST_NOTIFICATIONS) },
        onDismiss = { askNotify = false; prefs.askedNotifications = true },
    )
}

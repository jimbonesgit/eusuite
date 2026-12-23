package com.eumeter.euweather.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import com.eumeter.look.EuThemeChoice
import com.eumeter.look.desk.euMouseBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.desk.DeskBackup
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.SelfWindow
import com.eumeter.euweather.App
import com.eumeter.euweather.LINK_PLACE
import com.eumeter.euweather.LocalDark
import com.eumeter.euweather.LocalHost
import com.eumeter.euweather.PageTurn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import com.eumeter.euweather.SETTINGS_PAGE
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Bumped to bring the window forward and count as "come back to" (a second launch, a family link). */
private val raiseCount = mutableIntStateOf(0)
/** A page a family link asked for (a place's spot, or "here"); taken by the screen. */
private val wantedPage = mutableStateOf<String?>(null)
/** Is the window there? Closed into the tray it is not composed at all (nothing of the page runs or fetches then). */
private val windowOpen = mutableStateOf(true)
/** The tray's small panel (TrayPanel): one window, made at its first open, shown and hidden (AWT thread only). */
private var trayPanel: TrayPanel? = null

/** The window, made again if it was closed into the tray, and brought forward. */
/** Its one page as a tab other family apps can take, and their tabs over it (docs/SHARED_TABS.md §14). */
private val pageTabs = com.eumeter.look.desk.OnePageTabs("euweather", closedThere = { onClosedThere() }, cameHome = { showWindow() })
/** Its page closed in another app's strip: as the window's own close. */
@Volatile private var onClosedThere: () -> Unit = {}

private fun showWindow() { trayPanel?.close(); windowOpen.value = true; raiseCount.value++; SelfWindow.raise() }

/** The page an `eu://euweather/place/<spot>` link names, or null. */
internal fun pageOf(link: String?): String? =
    EuLink.parse(link)?.takeIf { it.app == EuApps.EUWEATHER.name && it.kind == LINK_PLACE }?.id?.ifBlank { null }

/**
 * euweather's family socket (eu-desk), the phone's offers where they make
 * sense: `show` (a second launch brings this one forward), `open {link}` (a
 * place's page), `use` (the weather lived through, behind the phone's two
 * switches: DeskUse), `backup` / `restore` for eusafe's sealed backups,
 * `triggers` (the notices it tells, offered to eumeter's routines).
 * Carrying for eusync needs no op here: eusync desktop picks up the carry
 * folder itself (DeskStore). `hello` and `tones` are answered by the socket.
 */
private val door = FamilySocket("euweather", offers = listOf("open", com.eumeter.desk.TabWire.OP, DeskUse.OP, DeskBackup.BACKUP, DeskBackup.RESTORE, com.eumeter.common.FamilyTriggers.OP_OFFER) + com.eumeter.desk.DeskSwitches.OPS) { op, req ->
    // eumeter's "What is recorded": the very switches of Settings (WeatherSwitches), on the one store the window draws from
    com.eumeter.desk.DeskSwitches.answer(op, req, com.eumeter.euweather.WeatherSwitches.offers(deskStore, phone = false))?.let { return@FamilySocket it }
    when (op) {
        "show" -> { showWindow(); FamilySocket.ok() }
        "open" -> {
            val page = pageOf(req.optString("link")) ?: return@FamilySocket FamilySocket.err("not-a-link")
            wantedPage.value = page; showWindow(); FamilySocket.ok()
        }
        "status" -> FamilySocket.ok()
        com.eumeter.desk.TabWire.OP -> pageTabs.answer(req)
        DeskUse.OP -> DeskUse.answer(deskStore, req)
        // for eumeter's routines (docs/ROUTINES.md §11.1b): the notices euweather already tells, as triggers
        com.eumeter.common.FamilyTriggers.OP_OFFER -> com.eumeter.desk.DeskTriggers.offerAnswer(
            com.eumeter.euweather.core.WeatherTriggerOffers.offers("this computer", deskStore.conditions),
        )
        // the places and settings, the weather history and the carry folder under "data/" (the phone's backup:
        // the last forecasts are the service's, fetched again); a restore is staged and put in place at the next start
        DeskBackup.BACKUP -> DeskBackup.answerBackup(req) { out -> writeBackup(out) }
        DeskBackup.RESTORE -> DeskBackup.answerRestore(req) { input -> DeskBackup.stage(DeskFiles.dir, input, "euweather") }
        else -> null
    }
}

/** What a backup holds: everything in euweather's folder but the service's own answers (fetched again) and half-written files. */
internal fun backupSkips(path: String): Boolean =
    path.endsWith(".tmp") || (!path.contains('/') && (path.startsWith("forecast_") || path.startsWith("models_")))

internal fun writeBackup(out: java.io.OutputStream) {
    val tar = com.eumeter.common.TarOut(out)
    com.eumeter.common.EuTar.writeTree(DeskFiles.dir, tar, "data/", skip = ::backupSkips)
    tar.finish()
}

fun main(args: Array<String>) {
    // `--link=eu://euweather/place/…` or a bare link (eu-desk FamilyOpen): the window already open switches to that
    // place and comes forward; never a second window
    val link = com.eumeter.desk.FamilyOpen.linkArg(args)
    if (!door.start() && !SelfWindow.secondCopyAllowed) {
        com.eumeter.desk.FamilyOpen.handOver(EuApps.EUWEATHER.name, args)
        return
    }
    // a backup handed back by eusafe is put in place now, before the store is read (this copy holds the socket: no other runs)
    DeskBackup.applyPending(DeskFiles.dir)
    wantedPage.value = pageOf(link)
    // a rain, frost or conditions notice told while its page is lent: the host's tab wears the family's orb (docs/SHARED_TABS.md §16)
    DeskTelling.onTold = pageTabs::news
    // `--hidden` (the login autostart, Settings › Tray icon): straight into the tray, no window — when there is a tray to go to
    val hidden = "--hidden" in args && TrayRun.on
    windowOpen.value = !hidden
    com.eumeter.desk.ScreenLock.note = DeskTray::note
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("euweather") { com.eumeter.look.EuTide.enabled = it }
    // eumeter's "Hide the clock" is followed here too (eu-desk DeskClock; docs/ROUTINES.md §11.4)
    com.eumeter.desk.DeskClock.follow()
    // places another device carried here (eusync), taken in at start — and again each time the window is come back to
    runCatching { deskStore.carryIn() }
    run(hidden)
}

/** How long the window may stay open before it counts as "come back to" again: a forecast older than half an hour is then renewed. */
private const val LOOK_AGAIN_MS = 60 * 60_000L
/** The tray gone this long with the screen unlocked is gone: the window comes back. Looked at every [TRAY_LOOK_MS]. */
private const val TRAY_GONE_MS = 5_000L
private const val TRAY_LOOK_MS = 1_000L

private fun run(startedHidden: Boolean) = application {
    // WM_CLASS pinned to "euweather" so the dock matches the desktop entry (the family's fix; inside application{})
    remember {
        runCatching {
            val toolkit = java.awt.Toolkit.getDefaultToolkit()
            val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
            field.isAccessible = true
            field.set(toolkit, "euweather")
        }
    }
    val back = remember { DeskBack() }
    var turn by remember { mutableStateOf<PageTurn?>(null) }
    val darkSystem = isSystemInDarkTheme()
    val darkNow = when (deskStore.theme) { EuThemeChoice.DARK -> true; EuThemeChoice.LIGHT -> false; EuThemeChoice.SYSTEM -> darkSystem }
    // ── THE TRAY (TrayRun, DeskTray): while its switch is on, an icon with the weather at home and a menu ──
    val trayHost = remember { DeskHost(DeskBack(), deskStore) }
    val quit = { javax.swing.SwingUtilities.invokeLater { pageTabs.quit { exitApplication() } } }
    // asked on the family socket (euinstaller, for an update that waits): what shows of it, and its own Quit (eu-desk FamilyQuit)
    remember { com.eumeter.desk.FamilyQuit.seen = { com.eumeter.desk.FamilyQuit.Seen(window = windowOpen.value || pageTabs.away, tray = TrayRun.up) }; com.eumeter.desk.FamilyQuit.way = { quit() }; 0 }
    val panel = remember {
        TrayPanel(deskStore, trayHost, onOpen = ::showWindow, onSettings = { wantedPage.value = SETTINGS_PAGE; showWindow() }, onQuit = { quit() }, memory = PanelMemory.InPrefs(deskEnv.prefs))
            .also { trayPanel = it }
    }
    LaunchedEffect(TrayRun.on) {
        if (!TrayRun.on) { TrayRun.shown = TrayShown.OFF; panel.close(); return@LaunchedEffect }
        TrayRun.shown = TrayShown.STARTING
        // the state is the bus's, told as it changes; the words in Settings and closing the window follow it
        val tray = DeskTray(
            // the icon clicked (a screen point): open or close; the menu's "Today's graph" (no point): open
            onGraph = { x, y -> javax.swing.SwingUtilities.invokeLater { if (x != null && y != null) panel.toggle(x to y) else panel.show(null) } },
            onOpen = { javax.swing.SwingUtilities.invokeLater { showWindow() } },
            onSettings = { javax.swing.SwingUtilities.invokeLater { wantedPage.value = SETTINGS_PAGE; showWindow() } },
            onQuit = { quit() },
            onState = { s -> javax.swing.SwingUtilities.invokeLater { if (TrayRun.on) TrayRun.shown = TrayShown.of(s) } },
        )
        withContext(Dispatchers.IO) { tray.start() }
        try { TrayRun.run(tray, deskStore, trayHost) } finally { withContext(NonCancellable + Dispatchers.IO) { tray.close() } }
    }
    // never a program running where nobody can see it: the tray gone while the window is closed brings the window back —
    // once it has stayed gone [TRAY_GONE_MS] with the screen unlocked. GNOME turns its tray off at every screen lock and on
    // again at the unlock (ScreenLock): that is not the tray going, and opened then the window was found open after
    // unlocking (Jim, 2026-12-03). A tray back meanwhile ends this (the effect is keyed by its state).
    LaunchedEffect(TrayRun.shown) {
        if (TrayRun.shown != TrayShown.NO_TRAY || !TrayRun.on || windowOpen.value) return@LaunchedEffect
        var unlockedFor = 0L
        while (unlockedFor < TRAY_GONE_MS) {
            delay(TRAY_LOOK_MS)
            unlockedFor = if (withContext(Dispatchers.IO) { com.eumeter.desk.ScreenLock.locked() }) 0L else unlockedFor + TRAY_LOOK_MS
        }
        if (!windowOpen.value) { DeskTray.note("tray: gone ${TRAY_GONE_MS / 1000} s with the screen unlocked, the window comes back"); showWindow() }
    }
    // what the tray says follows the settings at once (home, units, the model, the clock or its hiding)
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { listOf(deskStore.home?.page, deskStore.units, deskStore.source, deskStore.clock, com.eumeter.look.EuClock.hidden) }
            .collect { TrayRun.poke() }
    }
    // made before the tray (its clicks reach it), its look followed, and gone with the program
    androidx.compose.runtime.SideEffect { panel.dark = darkNow }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { panel.dispose(); trayPanel = null } }
    // what is in the window closes with it, to the tray or not (docs/SHARED_TABS.md §25)
    val closeWindow = {
        if (TrayRun.on && TrayRun.up) pageTabs.windowClosing {
            windowOpen.value = false
            if (TrayRun.firstClose()) DeskNotify.post("euweather is in the tray", "The weather stays beside the clock. Quit is in its menu; Settings › Tray icon turns this off.")
        } else pageTabs.quit { exitApplication() }
    }
    onClosedThere = { javax.swing.SwingUtilities.invokeLater { closeWindow() } }
    // its page lent to another family app: drawn there, in a window of its own (eu-look/desktop OnePageTabs)
    val lentHost = remember { DeskHost(DeskBack(), deskStore) }
    com.eumeter.look.desk.OnePageLent(pageTabs, painterResource("euweather-icon.png")) {
        CompositionLocalProvider(LocalDark provides darkNow, LocalHost provides lentHost) {
            com.eumeter.look.EuFamily(darkNow) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App(deskStore, 0, null, onWantedTaken = {}, turn = null) }
            }
        }
    }
    if (windowOpen.value && (!pageTabs.away || pageTabs.extras.guests.isNotEmpty())) Window(
        // into the tray while it stands (said once, the first time); otherwise closing quits, as it always did
        onCloseRequest = { closeWindow() },
        title = "euweather",
        icon = painterResource("euweather-icon.png"),
        // made where it was left, so its first frame is there (eu-desk WindowMemory.opening)
        state = run { val o = remember { com.eumeter.desk.WindowMemory.opening("euweather", 600, 800, decorated = true) }; rememberWindowState(placement = if (o.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating, position = if (o.x != null && o.y != null) androidx.compose.ui.window.WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else androidx.compose.ui.window.WindowPosition.PlatformDefault, size = DpSize(o.width.dp, o.height.dp)) },
        // Escape is Back; Ctrl+PageUp / Ctrl+PageDown turn the pages (there is no swipe with a mouse)
        onKeyEvent = { e ->
            if (e.type != KeyEventType.KeyDown) false
            else when {
                com.eumeter.look.euIsBackKey(e) -> back.back()
                e.isCtrlPressed && e.key == Key.PageUp -> { turn = PageTurn((turn?.n ?: 0) + 1, -1); true }
                e.isCtrlPressed && e.key == Key.PageDown -> { turn = PageTurn((turn?.n ?: 0) + 1, 1); true }
                else -> false
            }
        },
    ) {
        // the window reopens as it was left: size, place, maximised (eu-desk WindowMemory)
        androidx.compose.runtime.DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "euweather"); onDispose { m.close() } }
        val store = deskStore
        val host = remember { DeskHost(back, store) }
        // "Coming back to the app" (the phone's onResume): the window gaining focus, or another family program asking for it
        var resumed by remember { mutableIntStateOf(0) }
        LaunchedEffect(Unit) {
            window.addWindowFocusListener(object : java.awt.event.WindowFocusListener {
                override fun windowGainedFocus(e: java.awt.event.WindowEvent?) { runCatching { store.carryIn() }; resumed++ }
                override fun windowLostFocus(e: java.awt.event.WindowEvent?) {}
            })
        }
        LaunchedEffect(raiseCount.value) { if (raiseCount.value > 0) resumed++ }
        // Left open: looked at again about hourly, so telling and the page shown stay current (no oftener than the phone's background)
        LaunchedEffect(Unit) { while (true) { delay(LOOK_AGAIN_MS); resumed++ } }
        // The family is warm and DARK; euweather is too unless asked otherwise (Settings › Appearance).
        val dark = darkNow
        CompositionLocalProvider(LocalDark provides dark, LocalHost provides host) {
            com.eumeter.look.EuFamily(dark) {
                Surface(Modifier.fillMaxSize().euMouseBack { back.back() }, color = MaterialTheme.colorScheme.background) {
                    // "Clock hidden · Show the clock" while eumeter hides it (eu-look EuClockNote)
                    com.eumeter.look.desk.OnePageStrip(pageTabs, window, close = { closeWindow() }) {
                        com.eumeter.look.EuClockNote({ com.eumeter.desk.DeskClock.showAgain() }) { App(store, resumed, wantedPage.value, onWantedTaken = { wantedPage.value = null }, turn = turn) }
                    }
                }
            }
        }
    }
}

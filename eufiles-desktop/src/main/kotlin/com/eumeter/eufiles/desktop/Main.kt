package com.eumeter.eufiles.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.look.desk.EuWindowEdges
import com.eumeter.look.desk.dragsEndHere
import com.eumeter.look.desk.tabDragOut
import com.eumeter.look.desk.tabDropTarget
import com.eumeter.ui.filesmanager.EufilesDark
import com.eumeter.ui.filesmanager.EufilesLight
import com.eumeter.ui.filesmanager.FilesManager

/** eufiles on the desktop: the phone's screens (shared) — with the places sidebar once the window is wide — over plain folders. */
/** A place handed in by a second launch (eumeter's file tile), opened by the running window. */
private val handedPlace = androidx.compose.runtime.mutableStateOf<com.eumeter.ui.filesmanager.Loc?>(null)
private val raiseCount = androidx.compose.runtime.mutableStateOf(0)
/**
 * STARTED ONLY FOR A TAB ELSEWHERE (`--wait`: eubrowser's address bar, another app waking a pinned folder tab): no window
 * of its own until something asks for one (`show`, a folder handed in without `quiet`, a lent folder coming home), so
 * nothing is left behind on screen when its folder goes into the other app's strip (docs/SHARED_TABS.md §22). Started so,
 * it ends once nothing of it is lent any more and no window was asked for.
 */
private val windowWanted = androidx.compose.runtime.mutableStateOf(true)
/** eufiles answering for other programs' folders, when the person turned that on (SystemFiles). */
internal val systemFiles = SystemFiles()
/** A folder a family link asked for while eufiles runs: opened in a new tab. */
private val handedFolder = androidx.compose.runtime.mutableStateOf<com.eumeter.ui.filesmanager.Loc?>(null)
/**
 * STARTED FOR SOMEONE'S ASK (the bus, for another program's "Show in folder"; `--wait`, for a tab elsewhere): the folders'
 * screens are not made until the ask says which folder, and that folder is then what eufiles starts on, its one tab, as if
 * it had been named on the command line (Jim, 2026-12-21: a new start opens what was asked for). It used to start on its
 * home and then open the folder as a second tab.
 */
private val begun = androidx.compose.runtime.mutableStateOf(true)
@Volatile private var firstAsk: com.eumeter.ui.filesmanager.Loc? = null
/** [loc] is handed in: the start itself where nothing was begun yet, else a new tab. */
private fun hand(loc: com.eumeter.ui.filesmanager.Loc) {
    if (!begun.value) { if (loc.root == "fs") EarlyListing.begin(loc.path); firstAsk = loc; begun.value = true } else handedFolder.value = loc
}

/**
 * eufiles' family socket (eu-desk): `show`, and `place {place}` — eumeter's
 * file tiles used to start a new eufiles window for every file; now a
 * running eufiles takes the file and comes forward.
 */
private val door = com.eumeter.desk.FamilySocket("eufiles", offers = listOf("place", "open", com.eumeter.desk.TabWire.OP)) { op, req ->
    when (op) {
        // other family apps' tabs in this strip (docs/SHARED_TABS.md)
        com.eumeter.desk.TabWire.OP -> hostTabs?.answer(req, ownerTabs, listed = ::folderTabs) ?: com.eumeter.desk.FamilySocket.err("not now")
        "open" -> {
            // a family link, or a plain path (a second launch handed one: "eufiles /some/folder", the desktop's "open folder")
            val loc = req.optString("path").takeIf { it.isNotEmpty() }?.let { startLoc(arrayOf(it)) }
                ?: com.eumeter.ui.filesmanager.FolderLinks.locOf(com.eumeter.common.EuLink.parse(req.optString("link")))
                ?: return@FamilySocket com.eumeter.desk.FamilySocket.err("not-a-folder")
            hand(loc)
            // `quiet`: a folder opened only to be lent at once (eubrowser's address bar): the window is not asked for
            if (!req.optBoolean("quiet")) { windowWanted.value = true; raiseCount.value++; com.eumeter.desk.SelfWindow.raise() }
            com.eumeter.desk.FamilySocket.ok()
        }
        "show" -> { begun.value = true; windowWanted.value = true; raiseCount.value++; com.eumeter.desk.SelfWindow.raise(); com.eumeter.desk.FamilySocket.ok() }
        "place" -> {
            val loc = placeArg(arrayOf("--place=" + req.optString("place")))
                ?: return@FamilySocket com.eumeter.desk.FamilySocket.err("not-a-place")
            handedPlace.value = loc; begun.value = true; windowWanted.value = true; raiseCount.value++; com.eumeter.desk.SelfWindow.raise()
            com.eumeter.desk.FamilySocket.ok()
        }
        else -> null
    }
}

/** Other family apps' tabs shown here, while the window is up. */
@Volatile private var hostTabs: com.eumeter.look.desk.HostTabs? = null

/** The strip of the window that is up. */
@Volatile private var stripNow: com.eumeter.look.StripExtras? = null

/** This app's folder tabs lent to other family apps: one for the program, whatever window is up. */
private val ownerTabs = com.eumeter.look.desk.OwnerTabs("eufiles",
    // gone to another app: its tab leaves the strip here (the last tab stays: eufiles keeps one)
    lentOut = { item -> stripNow?.let { x -> (0 until 64).firstOrNull { x.ownLink(it)?.first == item.link }?.let(x.ownClose) } },
    // home again: the folder as a tab here
    // (the one tab eufiles kept when it was lent is that tab already: no second copy)
    home = { it, _ ->
        begun.value = true; windowWanted.value = true
        val kept = stripNow?.let { x -> (0 until 64).any { i -> x.ownLink(i)?.first == it.link } } == true
        if (kept) com.eumeter.desk.SelfWindow.raise()
        else com.eumeter.ui.filesmanager.FolderLinks.locOf(com.eumeter.common.EuLink.parse(it.link))?.let { l -> handedFolder.value = l; com.eumeter.desk.SelfWindow.raise() } })

fun main(args: Array<String>) {
    // ANOTHER PROGRAM'S "CHOOSE A FILE" (eumail's Attach…): a window of its own, no door, no tabs; the chosen paths
    // go back on standard output (PickMode)
    if (PickMode.ARG in args) { PickMode.run(args); return }
    // THE DESKTOP'S FILE CHOOSER FOR OTHER PROGRAMS (PortalChooser): started by the session bus for a call, no
    // window, no door; it ends by itself when nothing has been asked for a while
    if (PortalChooser.ARG in args) { PortalChooser.asSwitched().serveUntilIdle(); kotlin.system.exitProcess(0) }
    // started to be timed (docs/FILES_ROADMAP.md, "How fast it opens"): each moment of the start, one line in the file named
    System.getenv("EUFILES_MARKS")?.takeIf { it.isNotEmpty() }?.let { f ->
        val file = java.io.File(f)
        com.eumeter.ui.filesmanager.StartMarks.out = { name -> runCatching { synchronized(file) { file.appendText("${System.currentTimeMillis()}\t$name\n") } } }
        runCatching { file.appendText("${ProcessHandle.current().info().startInstant().map { it.toEpochMilli() }.orElse(0L)}\tjvm\n") }
        com.eumeter.ui.filesmanager.StartMarks.once("main")
    }
    if (!door.start() && !com.eumeter.desk.SelfWindow.secondCopyAllowed) {
        val place = args.firstOrNull { it.startsWith("--place=") }?.removePrefix("--place=")
        if (place != null) com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUFILES, org.json.JSONObject().put("op", "place").put("place", place))
        // STARTED AGAIN WITH A LINK OR A FOLDER (another app's "open folder", the dock's %U) while a window is open:
        // that window takes it as a new tab (Jim, 2026-11-23: "a new tab in the existing window, never a new
        // window"); with neither it only comes forward. The family's one way: eu-desk FamilyOpen.
        // started by the bus for a call while a copy runs (it answers for the name itself): nothing to hand over
        else if (SystemFiles.START_ARG !in args) com.eumeter.desk.FamilyOpen.handOver("eufiles", args)
        return
    }
    // the folder this start is for is read from now, beside the window's making (EarlyListing)
    if (args.none { it.startsWith("--place=") } && linkArg(args) == null) startLoc(args)?.let { EarlyListing.begin(it.path) }
    // this app's own "Tones follow the day and seasons" (eu-desk TonesPref; eumeter may set it for all)
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eufiles") { com.eumeter.look.EuTide.enabled = it }
    // this program's theme: dark unless the person chose light or the computer's (eu-look EuTheme, eu-desk ThemePref)
    com.eumeter.look.EuTheme.keptIn(com.eumeter.desk.ThemePref.get("eufiles")) { com.eumeter.desk.ThemePref.set("eufiles", it) }
    // eumeter's "Hide the clock" is followed here too (eu-desk DeskClock; docs/ROUTINES.md §11.4)
    com.eumeter.desk.DeskClock.follow()
    if (com.eumeter.look.desk.HostTabs.WAIT in args) { windowWanted.value = false; begun.value = false }
    // IN GNOME FILES' PLACE (Settings › This computer's file manager): other programs' folders and "Show in folder";
    // started by the bus for one of those calls, no window until the call asks for one
    if (SystemFiles.START_ARG in args) { windowWanted.value = false; begun.value = false }
    systemFiles.onAsk = { ask ->
        val dir = ask.folders.firstOrNull()
        if (dir != null) {
            ask.pick?.let { com.eumeter.ui.filesmanager.Reveal.wanted = com.eumeter.ui.filesmanager.Loc("fs", it.absolutePath) }
            hand(com.eumeter.ui.filesmanager.Loc("fs", dir.absolutePath))
            windowWanted.value = true; raiseCount.value++; com.eumeter.desk.SelfWindow.raise()
        }
    }
    systemFiles.startIfOn()
    com.eumeter.ui.filesmanager.StartMarks.once("ready")
    run(args)
}

/** How long an eufiles with no window and nothing lent may go on: a moment after its last lent folder came home, a minute after a start that led to nothing. */
internal fun windowlessWait(everLent: Boolean): Long = if (everLent) 1_500L else 60_000L

private fun run(args: Array<String>) = application {
    // X11 WM_CLASS pinned to "eufiles" so the dock matches the desktop entry —
    // the family's reflection fix, and like theirs it MUST run inside
    // application{} (early AWT init freezes display-scale detection).
    remember {
        runCatching {
            val toolkit = java.awt.Toolkit.getDefaultToolkit()
            val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
            field.isAccessible = true
            field.set(toolkit, "eufiles")
        }
    }
    // TABS AND WINDOW BUTTONS IN ONE BAR (docs/SHARED_TABS.md §7), or the system's title bar: a tab's right-click menu
    // switches. Only a new window can change it, so the window is made again; what was open reopens (keepsTabs).
    val oneBar = remember { androidx.compose.runtime.mutableStateOf(com.eumeter.desk.X11.possible() && !com.eumeter.desk.BarPref.system("eufiles")) }
    // (the place eufiles was started on is for the first window only)
    val remade = remember { androidx.compose.runtime.mutableStateOf(false) }
    // closing the window closes what is in it, other programs' windows first, their questions waited for (docs/SHARED_TABS.md §25)
    val close: () -> Unit = { val h = hostTabs; val end = { com.eumeter.desk.EndSure.leaving(); h?.closing(); hostTabs = null; ownerTabs.quitting(false); exitApplication() }; if (h != null) h.closeThen(end) else end() }
    // the library the lent folders' pages read (the window's own, once it is up)
    val lib = remember { androidx.compose.runtime.mutableStateOf<DesktopLibrary?>(null) }
    // A FOLDER LENT TO ANOTHER FAMILY APP: its page, a folder view of its own over that app's page (docs/SHARED_TABS.md §13)
    lib.value?.let { l ->
        val pageLib = remember(l) { object : com.eumeter.ui.filesmanager.FilesHost by l { override val keepsTabs: Boolean get() = false; override val closeWindow: (() -> Unit)? get() = null } }
        com.eumeter.look.desk.OwnerPages(ownerTabs, painterResource("eufiles-icon.png")) { item ->
            com.eumeter.look.EuFamily(com.eumeter.look.euDark()) {
                FilesManager(pageLib, start = com.eumeter.ui.filesmanager.FolderLinks.locOf(com.eumeter.common.EuLink.parse(item.link)))
            }
        }
    }
    // started only to lend (windowWanted): done once nothing is lent any more and no window was asked for
    val everLent = remember { androidx.compose.runtime.mutableStateOf(false) }
    // NEVER LEFT RUNNING OUT OF SIGHT (docs/FAMILY_UI.md §22): one started without a window (to lend a folder, or by the
    // bus in GNOME Files' place) that a minute later has lent nothing and been asked for no window ends, as eumeter's
    // does. Until 2026-12-23 only one that had lent something ever ended: the other stayed for good, with nothing on screen.
    androidx.compose.runtime.LaunchedEffect(ownerTabs.lent.size, windowWanted.value) {
        if (ownerTabs.lent.isNotEmpty()) everLent.value = true
        else if (!windowWanted.value) { kotlinx.coroutines.delay(windowlessWait(everLent.value)); if (ownerTabs.lent.isEmpty() && !windowWanted.value) close() }
    }
    // asked to quit on the family socket (euinstaller, for an update that waits): its own Quit (eu-desk FamilyQuit)
    com.eumeter.desk.FamilyQuit.way = { javax.swing.SwingUtilities.invokeLater { close() } }
    androidx.compose.runtime.key(oneBar.value) {
    Window(
        onCloseRequest = close,
        visible = windowWanted.value,
        title = "eufiles",
        icon = painterResource("eufiles-icon.png"),
        undecorated = oneBar.value,
        // made where it was left, so its first frame is there (eu-desk WindowMemory.opening)
        state = run { val o = remember { com.eumeter.desk.WindowMemory.opening("eufiles", 1100, 820, decorated = !oneBar.value) }; rememberWindowState(placement = if (o.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating, position = if (o.x != null && o.y != null) androidx.compose.ui.window.WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else androidx.compose.ui.window.WindowPosition.PlatformDefault, size = DpSize(o.width.dp, o.height.dp)) },
    ) {
        // the window reopens as it was left: size, place, maximised (eu-desk WindowMemory)
        androidx.compose.runtime.DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "eufiles"); onDispose { m.close() } }
        val scope = rememberCoroutineScope()
        com.eumeter.ui.filesmanager.StartMarks.once("window")
        val host = remember { DesktopLibrary(scope).also { it.windowRemade = remade.value } }
        com.eumeter.ui.filesmanager.StartMarks.once("library")
        // what another program copied meanwhile is there to paste when the window comes forward (DeskClipboard)
        androidx.compose.runtime.DisposableEffect(window, host) {
            val l = object : java.awt.event.WindowAdapter() { override fun windowGainedFocus(e: java.awt.event.WindowEvent?) { host.systemClip?.read() } }
            window.addWindowFocusListener(l); onDispose { window.removeWindowFocusListener(l) }
        }
        // the last tab's ✕ is the window's close (docs/SHARED_TABS.md §16)
        host.closeWindow = close
        androidx.compose.runtime.SideEffect { if (lib.value !== host) lib.value = host }
        val extras = remember { com.eumeter.look.StripExtras() }
        val tabsHere = remember { com.eumeter.look.desk.HostTabs("eufiles", extras,
            // (other programs' tabs in this strip are last time's tabs too: opened again only where the person asked)
            if (host.reopensTabs) host.pref("guests") else null, keep = { host.setPref("guests", it) }, say = { host.lastNote = it }) }
        androidx.compose.runtime.DisposableEffect(tabsHere) {
            hostTabs = tabsHere
            stripNow = extras
            host.openInTabHere = { f -> tabsHere.openFile("euview", f) { ok -> if (!ok) host.problem = "euview couldn't open “${f.name}” in a tab here." } }
            extras.guestDrag = { id -> with(com.eumeter.look.desk.TabDragHelp) { tabDragOutFor(tabsHere, extras, id) } }
            // a folder's tab dragged out of the strip, or "Move to…": it goes to that family app (docs/SHARED_TABS.md §13)
            extras.ownDrag = { i -> Modifier.tabDragOut("own$i", { extras.ownLink(i)?.let { (link, title) -> ownerTabs.drag(ownerTabs.idOf(link), link, title) } }, me = "eufiles") {
                extras.dragsEnded++ } }
            // a tab's own acts first (Duplicate, Close, Close other tabs: ui-core TabActs), then where it may go
            extras.ownMenu = { i -> host.tabActs.menu(i) + moveTo(i, extras, host) + if (!com.eumeter.desk.X11.possible()) emptyList() else listOf((if (oneBar.value) "Use the system's title bar" else "Tabs in the title bar") to {
                com.eumeter.desk.BarPref.set("eufiles", system = oneBar.value); hostTabs?.givingBack(); remade.value = true; oneBar.value = !oneBar.value }) }
            if (oneBar.value) { extras.bar = com.eumeter.look.desk.EuWindowBar.mover(window); extras.end = { com.eumeter.look.desk.EuWindowButtons(window, close) } }
            onDispose { if (hostTabs === tabsHere) hostTabs = null; tabsHere.stop() }
        }
        com.eumeter.look.desk.HostTabsPlacing(tabsHere, window)
        // eumeter asked for one file in a cabinet's linked folder: open it once its folder list is in
        val place = handedPlace.value ?: remember { placeArg(args) }
        if (place != null) androidx.compose.runtime.LaunchedEffect(place) {
            // (the folders' lists are read a few seconds after the start: DesktopLibrary.START_WALK_MS)
            repeat(150) {
                if (host.catalog.inventories.any { "inv:${it.source.deviceId}:${it.source.uid}" == place.root }) {
                    com.eumeter.ui.filesmanager.Virtual.open(host, com.eumeter.ui.filesmanager.Item(place, place.path.substringAfterLast('/'), false))
                    return@LaunchedEffect
                }
                kotlinx.coroutines.delay(200)
            }
        }
        com.eumeter.look.EuFamily(com.eumeter.look.euDark()) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                // "Clock hidden · Show the clock" while eumeter hides it (eu-look EuClockNote)
                com.eumeter.look.EuClockNote({ com.eumeter.desk.DeskClock.showAgain() }) {
                androidx.compose.runtime.CompositionLocalProvider(com.eumeter.look.LocalStripExtras provides extras) {
                Box(Modifier.fillMaxSize().dragsEndHere(extras).tabDropTarget { d -> tabsHere.take(d.text()) }, contentAlignment = Alignment.TopCenter) {
                    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                    // a narrow window with one tab shows no strip of its own
                    if (extras.strips == 0 && (oneBar.value || extras.guests.isNotEmpty())) com.eumeter.look.FamilyTabs(listOf(com.eumeter.look.TabItem("own", "eufiles")), 0, onSelect = {}, onClose = { close() }, onNew = null, standIn = true)
                    Box(Modifier.weight(1f)) { if (begun.value) FilesManager(host, start = if (remade.value) null else firstAsk ?: placeArg(args)?.let { com.eumeter.ui.filesmanager.Loc(it.root, it.path.substringBeforeLast('/', "")) } ?: linkArg(args) ?: startLoc(args),
                        open = handedFolder.value, onOpened = { handedFolder.value = null }) }
                    }
                    if (oneBar.value) EuWindowEdges(window)
                }
                }
                }
                OpenWithDialog(host)
            }
        }
    }
    }
}

/** "eufiles /some/folder" or a file:// URI (how the desktop opens a folder with its default app). */
/** "--link=eu://eufiles/folder/…" — a family link, when eumeter started eufiles for one. */
private fun linkArg(args: Array<String>): com.eumeter.ui.filesmanager.Loc? =
    com.eumeter.desk.FamilyOpen.linkArg(args)
        ?.let { com.eumeter.ui.filesmanager.FolderLinks.locOf(com.eumeter.common.EuLink.parse(it)) }

/** The folder (or file) named on the command line, as an absolute path: the running eufiles may stand in another folder. */
internal fun pathArg(args: Array<String>): String? = com.eumeter.desk.FamilyOpen.pathArgs(args).firstOrNull()

internal fun startLoc(args: Array<String>): com.eumeter.ui.filesmanager.Loc? {
    val f = java.io.File(pathArg(args) ?: return null)
    val dir = if (f.isDirectory) f else f.parentFile ?: return null
    return com.eumeter.ui.filesmanager.Loc("fs", dir.absolutePath)
}

/** "--place=<device>:<folder>:<path>" — eumeter's "open this file from a cabinet's linked folder". */
private fun placeArg(args: Array<String>): com.eumeter.ui.filesmanager.Loc? {
    val v = args.firstOrNull { it.startsWith("--place=") }?.removePrefix("--place=") ?: return null
    val parts = v.split(':', limit = 3)
    if (parts.size < 3) return null
    return com.eumeter.ui.filesmanager.Loc("inv:${parts[0]}:${parts[1]}", parts[2])
}

/** "Move to …" for every family app that takes tabs now; the tab closes here once it is taken. */
private fun moveTo(i: Int, extras: com.eumeter.look.StripExtras, host: DesktopLibrary): List<Pair<String, () -> Unit>> {
    val (link, title) = extras.ownLink(i) ?: return emptyList()
    return ownerTabs.hosts.map { h -> "Move to $h" to { ownerTabs.moveTo(ownerTabs.idOf(link), link, title, h) { host.lastNote = "$h didn't take the tab." } } }
}

/** The folder tabs open now, each one that may be handed over (euhome's list). */
private fun folderTabs(): List<com.eumeter.desk.TabLender.Tab> {
    val x = stripNow ?: return emptyList()
    val got = java.util.concurrent.CompletableFuture<List<Pair<String, String>>>()
    java.awt.EventQueue.invokeLater { got.complete((0 until 64).mapNotNull { x.ownLink(it) }) }
    val open = runCatching { got.get(2, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(emptyList())
    return open.mapNotNull { (link, title) -> val id = ownerTabs.idOf(link); if (ownerTabs.offer(id, link, title)) com.eumeter.desk.TabLender.Tab(id, link, title) else null }
}

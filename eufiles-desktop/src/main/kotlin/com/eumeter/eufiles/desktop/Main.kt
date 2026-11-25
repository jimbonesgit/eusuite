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
/** A folder a family link asked for while eufiles runs: opened in a new tab. */
private val handedFolder = androidx.compose.runtime.mutableStateOf<com.eumeter.ui.filesmanager.Loc?>(null)

/**
 * eufiles' family socket (eu-desk): `show`, and `place {place}` — eumeter's
 * file tiles used to start a new eufiles window for every file; now a
 * running eufiles takes the file and comes forward.
 */
private val door = com.eumeter.desk.FamilySocket("eufiles", offers = listOf("place", "open", com.eumeter.desk.TabWire.OP)) { op, req ->
    when (op) {
        // other family apps' tabs in this strip (docs/SHARED_TABS.md)
        com.eumeter.desk.TabWire.OP -> hostTabs?.answer(req) ?: com.eumeter.desk.FamilySocket.err("not now")
        "open" -> {
            // a family link, or a plain path (a second launch handed one: "eufiles /some/folder", the desktop's "open folder")
            val loc = req.optString("path").takeIf { it.isNotEmpty() }?.let { startLoc(arrayOf(it)) }
                ?: com.eumeter.ui.filesmanager.FolderLinks.locOf(com.eumeter.common.EuLink.parse(req.optString("link")))
                ?: return@FamilySocket com.eumeter.desk.FamilySocket.err("not-a-folder")
            handedFolder.value = loc; raiseCount.value++; com.eumeter.desk.SelfWindow.raise()
            com.eumeter.desk.FamilySocket.ok()
        }
        "show" -> { raiseCount.value++; com.eumeter.desk.SelfWindow.raise(); com.eumeter.desk.FamilySocket.ok() }
        "place" -> {
            val loc = placeArg(arrayOf("--place=" + req.optString("place")))
                ?: return@FamilySocket com.eumeter.desk.FamilySocket.err("not-a-place")
            handedPlace.value = loc; raiseCount.value++; com.eumeter.desk.SelfWindow.raise()
            com.eumeter.desk.FamilySocket.ok()
        }
        else -> null
    }
}

/** Other family apps' tabs shown here, while the window is up. */
@Volatile private var hostTabs: com.eumeter.look.desk.HostTabs? = null

fun main(args: Array<String>) {
    if (!door.start() && !com.eumeter.desk.SelfWindow.secondCopyAllowed) {
        val place = args.firstOrNull { it.startsWith("--place=") }?.removePrefix("--place=")
        if (place != null) com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUFILES, org.json.JSONObject().put("op", "place").put("place", place))
        // STARTED AGAIN WITH A LINK OR A FOLDER (another app's "open folder", the dock's %U) while a window is open:
        // that window takes it as a new tab (Jim, 2026-11-23: "a new tab in the existing window, never a new
        // window"); with neither it only comes forward. The family's one way: eu-desk FamilyOpen.
        else com.eumeter.desk.FamilyOpen.handOver("eufiles", args)
        return
    }
    // this app's own "Tones follow the day and seasons" (eu-desk TonesPref; eumeter may set it for all)
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eufiles") { com.eumeter.look.EuTide.enabled = it }
    // this program's theme: dark unless the person chose light or the computer's (eu-look EuTheme, eu-desk ThemePref)
    com.eumeter.look.EuTheme.keptIn(com.eumeter.desk.ThemePref.get("eufiles")) { com.eumeter.desk.ThemePref.set("eufiles", it) }
    // eumeter's "Hide the clock" is followed here too (eu-desk DeskClock; docs/ROUTINES.md §11.4)
    com.eumeter.desk.DeskClock.follow()
    run(args)
}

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
    val close = { hostTabs?.closing(); hostTabs = null; exitApplication() }
    androidx.compose.runtime.key(oneBar.value) {
    Window(
        onCloseRequest = close,
        title = "eufiles",
        icon = painterResource("eufiles-icon.png"),
        undecorated = oneBar.value,
        state = rememberWindowState(size = DpSize(1100.dp, 820.dp)),
    ) {
        // the window reopens as it was left: size, place, maximised (eu-desk WindowMemory)
        androidx.compose.runtime.DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "eufiles"); onDispose { m.close() } }
        val scope = rememberCoroutineScope()
        val host = remember { DesktopLibrary(scope) }
        val extras = remember { com.eumeter.look.StripExtras() }
        val tabsHere = remember { com.eumeter.look.desk.HostTabs("eufiles", extras, host.pref("guests"), keep = { host.setPref("guests", it) }, say = { host.lastNote = it }) }
        androidx.compose.runtime.DisposableEffect(tabsHere) {
            hostTabs = tabsHere
            host.openInTabHere = { f -> tabsHere.openFile("euview", f) { ok -> if (!ok) host.problem = "euview couldn't open “${f.name}” in a tab here." } }
            extras.guestDrag = { id -> Modifier.tabDragOut(id, { tabsHere.dragOf(id) }, { extras.dragging = true } ) { extras.dragging = false; extras.dragsEnded++ } }
            extras.ownMenu = { if (!com.eumeter.desk.X11.possible()) emptyList() else listOf((if (oneBar.value) "Use the system's title bar" else "Tabs in the title bar") to {
                com.eumeter.desk.BarPref.set("eufiles", system = oneBar.value); hostTabs?.closing(); remade.value = true; oneBar.value = !oneBar.value }) }
            if (oneBar.value) { extras.bar = com.eumeter.look.desk.EuWindowBar.mover(window); extras.end = { com.eumeter.look.desk.EuWindowButtons(window, close) } }
            onDispose { if (hostTabs === tabsHere) hostTabs = null; tabsHere.stop() }
        }
        com.eumeter.look.desk.HostTabsPlacing(tabsHere, window)
        // eumeter asked for one file in a cabinet's linked folder: open it once its folder list is in
        val place = handedPlace.value ?: remember { placeArg(args) }
        if (place != null) androidx.compose.runtime.LaunchedEffect(place) {
            repeat(30) {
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
                    if (extras.strips == 0 && (oneBar.value || extras.guests.isNotEmpty())) com.eumeter.look.FamilyTabs(listOf(com.eumeter.look.TabItem("own", "eufiles")), 0, onSelect = {}, onClose = null, onNew = null, standIn = true)
                    Box(Modifier.weight(1f)) { FilesManager(host, start = if (remade.value) null else placeArg(args)?.let { com.eumeter.ui.filesmanager.Loc(it.root, it.path.substringBeforeLast('/', "")) } ?: linkArg(args) ?: startLoc(args),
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

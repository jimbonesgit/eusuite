package com.eumeter.eufiles.desktop

import androidx.compose.foundation.isSystemInDarkTheme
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
private val door = com.eumeter.desk.FamilySocket("eufiles", offers = listOf("place", "open")) { op, req ->
    when (op) {
        "open" -> {
            val loc = com.eumeter.ui.filesmanager.FolderLinks.locOf(com.eumeter.common.EuLink.parse(req.optString("link")))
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

fun main(args: Array<String>) {
    if (!door.start() && !com.eumeter.desk.SelfWindow.secondCopyAllowed) {
        val place = args.firstOrNull { it.startsWith("--place=") }?.removePrefix("--place=")
        val link = args.firstOrNull { it.startsWith("--link=") }?.removePrefix("--link=")
        val req = when {
            place != null -> org.json.JSONObject().put("op", "place").put("place", place)
            link != null -> org.json.JSONObject().put("op", "open").put("link", link)
            else -> org.json.JSONObject().put("op", "show")
        }
        com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUFILES, req)
        return
    }
    // this app's own "Tones follow the day and seasons" (eu-desk TonesPref; eumeter may set it for all)
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eufiles") { com.eumeter.look.EuTide.enabled = it }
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
    Window(
        onCloseRequest = ::exitApplication,
        title = "eufiles",
        icon = painterResource("eufiles-icon.png"),
        state = rememberWindowState(size = DpSize(1100.dp, 820.dp)),
    ) {
        val scope = rememberCoroutineScope()
        val host = remember { DesktopLibrary(scope) }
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
        com.eumeter.look.EuFamily(isSystemInDarkTheme()) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                // "Clock hidden · Show the clock" while eumeter hides it (eu-look EuClockNote)
                com.eumeter.look.EuClockNote({ com.eumeter.desk.DeskClock.showAgain() }) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.fillMaxSize()) { FilesManager(host, start = placeArg(args)?.let { com.eumeter.ui.filesmanager.Loc(it.root, it.path.substringBeforeLast('/', "")) } ?: linkArg(args) ?: startLoc(args),
                        open = handedFolder.value, onOpened = { handedFolder.value = null }) }
                }
                }
                OpenWithDialog(host)
            }
        }
    }
}

/** "eufiles /some/folder" or a file:// URI (how the desktop opens a folder with its default app). */
/** "--link=eu://eufiles/folder/…" — a family link, when eumeter started eufiles for one. */
private fun linkArg(args: Array<String>): com.eumeter.ui.filesmanager.Loc? =
    args.firstOrNull { it.startsWith("--link=") }?.removePrefix("--link=")
        ?.let { com.eumeter.ui.filesmanager.FolderLinks.locOf(com.eumeter.common.EuLink.parse(it)) }

private fun startLoc(args: Array<String>): com.eumeter.ui.filesmanager.Loc? {
    val a = args.firstOrNull { !it.startsWith("-") } ?: return null
    val path = if (a.startsWith("file://")) java.net.URI(a).path else a
    val f = java.io.File(path)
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

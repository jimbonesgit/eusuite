package com.eumeter.eustudio.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.desk.WindowMemory
import com.eumeter.look.EuFamily
import com.eumeter.look.euDark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/** Its window as one tab another family app can take, and their tabs in it (docs/SHARED_TABS.md §14). */
private val pageTabs = com.eumeter.look.desk.OnePageTabs("eustudio", closedThere = { quitNow() })
@Volatile private var quitNow: () -> Unit = {}

/** eustudio's family socket: `show`, `status`, `tab`. A second eustudio may run (another project): the first one answers. */
private val door = com.eumeter.desk.FamilySocket("eustudio", offers = listOf(com.eumeter.desk.TabWire.OP)) { op, req ->
    when (op) {
        com.eumeter.desk.TabWire.OP -> pageTabs.answer(req)
        "show", "open" -> { javax.swing.SwingUtilities.invokeLater { pageTabs.needed(); com.eumeter.desk.SelfWindow.raise() }; com.eumeter.desk.FamilySocket.ok() }
        "status" -> com.eumeter.desk.FamilySocket.ok()
        else -> null
    }
}

fun main(args: Array<String>) {
    pageTabs.started(args)
    door.start()
    // a folder given on the command line is opened (or made, when it holds no project yet)
    val given = args.firstOrNull { !it.startsWith("--") }?.let(::File)
    application {
        // MADE HERE, NOT IN main() (Jim, 2026-12-07: "sizing is wack text is tiny on startup"): Dispatchers.Main
        // wakes the AWT toolkit, and a toolkit woken before application{} has set the screen's scale
        // (sun.java2d.uiScale, from the desktop's dpi) keeps 1x for the whole run: half-size text on a 2x screen.
        // Nothing of AWT, Swing or Dispatchers.Main may be touched before this line (eumeter's Main.kt says the same).
        val studio = remember { deskStudio(CoroutineScope(SupervisorJob() + Dispatchers.Main)) }
        // WM_CLASS "eustudio", so the dock matches the program (the family's fix)
        remember {
            runCatching {
                val tk = java.awt.Toolkit.getDefaultToolkit()
                tk.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(tk, "eustudio")
            }
            if (given != null) studio.create(given, given.absoluteFile.name)
        }
        // dark unless asked otherwise, and the family's tones, kept as its siblings keep them
        remember {
            com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eustudio") { com.eumeter.look.EuTide.enabled = it }
            com.eumeter.look.EuTheme.keptIn(com.eumeter.desk.ThemePref.get("eustudio")) { com.eumeter.desk.ThemePref.set("eustudio", it) }
        }
        val quit = { pageTabs.quit { studio.audio.stop(); studio.midi.close(); exitApplication() } }
        quitNow = { javax.swing.SwingUtilities.invokeLater { quit() } }
        // asked to quit on the family socket (euinstaller, for an update that waits): its own Quit (eu-desk FamilyQuit)
        com.eumeter.desk.FamilyQuit.way = quitNow
        val page: @androidx.compose.runtime.Composable () -> Unit = {
            EuFamily(euDark()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { StudioScreen(studio) }
            }
        }
        val name = studio.project?.name?.ifEmpty { null }?.let { "$it · eustudio" } ?: "eustudio"
        pageTabs.page(com.eumeter.common.EuLink("eustudio", "page", label = "eustudio").format(), name)
        com.eumeter.look.desk.OnePageLent(pageTabs, androidx.compose.ui.res.painterResource("eustudio-icon.png"), onKey = { studioKeys(studio, it) }) { page() }
        Window(
            onCloseRequest = { quit() },
            visible = !pageTabs.aside,
            title = name,
            // the mark, S6 (Jim, 2026-12-04): the family's tile, drawn by scripts/family_icons.py lay eustudio
            icon = androidx.compose.ui.res.painterResource("eustudio-icon.png"),
            // made where it was left, so its first frame is there (eu-desk WindowMemory)
            state = run {
                val o = remember { WindowMemory.opening("eustudio", 1240, 820) }
                rememberWindowState(
                    placement = if (o.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
                    position = if (o.x != null && o.y != null) WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else WindowPosition.PlatformDefault,
                    size = DpSize(o.width.dp, o.height.dp),
                )
            },
            // every key of the window (Keys.kt), wherever the focus is
            onPreviewKeyEvent = { e -> studioKeys(studio, e) },
        ) {
            DisposableEffect(window) { val m = WindowMemory.follow(window, "eustudio"); onDispose { m.close() } }
            com.eumeter.look.desk.OnePageStrip(pageTabs, window, close = { quit() }) { page() }
        }
    }
}

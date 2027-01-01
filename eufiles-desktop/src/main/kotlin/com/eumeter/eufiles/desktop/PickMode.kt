package com.eumeter.eufiles.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.ui.filesmanager.FilesHost
import com.eumeter.ui.filesmanager.FilesManager
import com.eumeter.ui.filesmanager.Item
import com.eumeter.ui.filesmanager.Loc

/**
 * ANOTHER PROGRAM ASKS FOR FILES (Jim, 2026-12-21: "the attach button still uses nautilus not eufiles"):
 * `eufiles --pick [--multiple] [--title=…] [--wants=…] [--accept=*.ics;*.zip] [--out=<file>] [folder]` shows eufiles' own folders in a window of its own,
 * with the phone's picking (FilesHost.picking: a tap chooses, with --multiple each is ticked, then Send). The chosen
 * files' absolute paths are written to the --out file (or standard output), each followed by a NUL, and the program ends; closing the
 * window chooses nothing (exit 4, nothing written). It is its own process beside a running eufiles: no family door,
 * no tabs kept, and the linked folders are never walked or backed up from here (DesktopLibrary walks = false).
 * Only files on this computer can be chosen: a phone's folder or a list of one has no path to hand over.
 * --accept narrows it to names of those endings (the asker's filter); another file pressed is turned down in words.
 *
 * Every family app on the computer asks through eu-desk FilePick (2026-12-27), which starts this when the person
 * put eufiles in GNOME Files' place; eumail's Attach… starts it itself (its layer).
 */
internal object PickMode {
    const val ARG = "--pick"
    /** Closed without a choice (not 1: a JVM that fails on the way ends with 1, and the asker then uses its own chooser). */
    const val CANCELLED = 4

    fun run(args: Array<String>) {
        val multiple = "--multiple" in args
        val title = args.firstOrNull { it.startsWith("--title=") }?.removePrefix("--title=")?.ifBlank { null } ?: "Choose files"
        val wants = args.firstOrNull { it.startsWith("--wants=") }?.removePrefix("--wants=")?.ifBlank { null } ?: if (multiple) "files" else "a file"
        val accept = args.firstOrNull { it.startsWith("--accept=") }?.removePrefix("--accept=")?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val start = args.firstOrNull { !it.startsWith("--") }?.let { java.io.File(it) }?.takeIf { it.isDirectory }?.let { Loc("fs", it.absolutePath) }
            ?: Loc("fs", System.getProperty("user.home"))
        com.eumeter.look.EuTheme.keptIn(com.eumeter.desk.ThemePref.get("eufiles")) { }
        var chosen: List<String>? = null
        application(exitProcessOnExit = false) {
            remember {
                runCatching {
                    val toolkit = java.awt.Toolkit.getDefaultToolkit()
                    val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
                    field.isAccessible = true
                    field.set(toolkit, "eufiles")
                }
            }
            remember { com.eumeter.desk.SidewaysPush.install() }   // (this window keeps no place of its own, so it asks for itself)
            Window(onCloseRequest = ::exitApplication, title = title, icon = painterResource("eufiles-icon.png"),
                state = rememberWindowState(size = DpSize(900.dp, 680.dp))) {
                val scope = rememberCoroutineScope()
                val lib = remember { DesktopLibrary(scope, walks = false) }
                val host = remember(lib) { host(lib, multiple, wants, accept, say = { lib.problem = it }) { chosen = it; exitApplication() } }
                com.eumeter.look.EuFamily(com.eumeter.look.euDark()) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        FilesManager(host, start = start)
                    }
                }
            }
        }
        val out = chosen
        if (out.isNullOrEmpty()) kotlin.system.exitProcess(CANCELLED)
        val bytes = out.joinToString("") { it + "\u0000" }.toByteArray(Charsets.UTF_8)
        // --out=<file>: there (a log line on standard output can never be read as a path); else standard output
        val to = args.firstOrNull { it.startsWith("--out=") }?.removePrefix("--out=")?.ifBlank { null }
        if (to != null) java.io.File(to).writeBytes(bytes) else { System.out.write(bytes); System.out.flush() }
        kotlin.system.exitProcess(0)
    }

    /** [name] is one of the asked-for kinds: `*.ics` by its ending, any case; no pattern, or `*`, takes every name. */
    fun accepts(patterns: List<String>, name: String): Boolean =
        patterns.isEmpty() || patterns.any { p -> p == "*" || p == "*.*" || (p.startsWith("*") && name.endsWith(p.drop(1), ignoreCase = true)) || name.equals(p, ignoreCase = true) }

    /** [lib] as a chooser: only files on this computer, each chosen file's path handed to [done]. */
    fun host(lib: FilesHost, multiple: Boolean, wants: String, accept: List<String> = emptyList(), say: (String) -> Unit, done: (List<String>) -> Unit): FilesHost =
        object : FilesHost by lib {
            override val keepsTabs: Boolean get() = false
            override val closeWindow: (() -> Unit)? get() = null
            override val picking: Boolean get() = true
            override val pickMultiple: Boolean get() = multiple
            override val pickWants: String get() = wants
            override fun pickAccepts(item: Item): Boolean = item.loc.root == "fs" && !item.isDir && accepts(accept, item.name)
            override fun pick(item: Item) = pick(listOf(item))
            override fun pick(items: List<Item>) {
                val paths = items.filter { pickAccepts(it) }.map { it.loc.path }
                if (paths.isEmpty()) { say("Only files on this computer can be chosen here."); return }
                done(paths)
            }
        }
}

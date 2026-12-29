package com.eumeter.eureferences.desktop

import com.eumeter.look.desk.euMouseBack
import com.eumeter.eureferences.shared.DropSpot
import com.eumeter.eureferences.shared.drops
import com.eumeter.eureferences.shared.Backs
import com.eumeter.eureferences.shared.ReferencesApp
import com.eumeter.eureferences.shared.Side
import com.eumeter.eureferences.shared.Store

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.common.EuApps
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilySocket
import com.eumeter.look.EuFamily
import com.eumeter.look.EuTheme
import com.eumeter.look.euDark
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * FOR MEASURING ONLY, and only when asked for by name (`-Deureferences.times=<file>`; the play script's walk): how long
 * after each press of a mouse button, its release, or a key the window had drawn what that asked for and was free for
 * the next picture. One line each in the file. While it is on the window draws every frame, so it is never on by itself.
 */
@Composable
private fun PressTimes(to: File) {
    val at = remember { java.util.concurrent.atomic.AtomicLong(0) }; val what = remember { arrayOf("") }
    DisposableEffect(Unit) {
        val l = java.awt.event.AWTEventListener { e ->
            val w = when { e is java.awt.event.MouseEvent && e.id == java.awt.event.MouseEvent.MOUSE_PRESSED -> "pressed ${e.x},${e.y}"; e is java.awt.event.MouseEvent && e.id == java.awt.event.MouseEvent.MOUSE_RELEASED -> "released ${e.x},${e.y}"
                e is java.awt.event.KeyEvent && e.id == java.awt.event.KeyEvent.KEY_PRESSED -> "key ${java.awt.event.KeyEvent.getKeyText(e.keyCode)}"; else -> null }
            if (w != null) { what[0] = w; at.set(System.nanoTime()) }
        }
        java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(l, java.awt.AWTEvent.MOUSE_EVENT_MASK or java.awt.AWTEvent.KEY_EVENT_MASK)
        onDispose { java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(l) }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        var frames = 0; var of = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            val t = at.get(); if (t == 0L) { frames = 0; continue }
            if (t != of) { of = t; frames = 0 }
            // the second picture begun after the press: the first one, which drew what was asked for, is done
            if (++frames >= 2 && at.compareAndSet(t, 0L)) runCatching { to.appendText("%s: %.0f ms\n".format(what[0], (System.nanoTime() - t) / 1e6)) }
        }
    }
}

/** Back on the computer: the family's own (eu-look/desktop DeskBack: Escape, Alt+Left, the mouse's back button). */
class DeskBack : com.eumeter.look.desk.DeskBack(), Backs {
    @Composable override fun Register(enabled: Boolean, onBack: () -> Unit) = super.Register(enabled, onBack)
}

/** Plain text, and the same with its italics for a program that takes them (Word, LibreOffice, euoffice). */
private class Rich(private val plain: String, private val html: String) : Transferable {
    private val rich = DataFlavor("text/html;class=java.lang.String")
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(rich, DataFlavor.stringFlavor)
    override fun isDataFlavorSupported(f: DataFlavor) = f == rich || f == DataFlavor.stringFlavor
    override fun getTransferData(f: DataFlavor): Any = when (f) { rich -> html; DataFlavor.stringFlavor -> plain; else -> throw java.awt.datatransfer.UnsupportedFlavorException(f) }
}

private val onWindow = Executor { javax.swing.SwingUtilities.invokeLater(it) }
private fun aside(body: () -> Unit) { Thread { body() }.apply { isDaemon = true }.start() }

private object DeskSide : Side {
    // this computer's own name, read where the system keeps it: two computers are told apart by it on the page of
    // devices, and a library folder copied to another computer is known to be another device
    override val devicePlace: String = runCatching { File("/etc/hostname").readText().trim().take(40) }.getOrDefault("")
    override val deviceName: String get() = if (devicePlace.isEmpty()) "Computer" else "Computer ($devicePlace)"
    // the system's own dialogs block, so they are asked off the window's thread
    // (each starts in the folder the last file was picked in or saved to, not at the home folder every time: Store.dialogStart)
    override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) { val start = shown?.dialogStart() ?: Store.home(); aside { val l = Native.pickFiles(title, several, start); onWindow.execute { shown?.dialogUsed(l.firstOrNull()); done(l) } } }
    override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) { val to = if (suggested.absoluteFile.parentFile == Store.home()) File(shown?.dialogStart() ?: Store.home(), suggested.name) else suggested
        aside { val f = Native.saveFile(title, to); onWindow.execute { shown?.dialogUsed(f); done(f) } } }
    override fun copyFiles(files: List<File>): Boolean = runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(com.eumeter.desk.DragOut.Files(files), null) }.isSuccess
    override fun copy(plain: String, html: String?) { runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(if (html == null) StringSelection(plain) else Rich(plain, html), null) } }
    // the family's PDF reading, eubooks' own (eubooks-desktop PdfDesk.kt, compiled here too)
    override val pdf get() = com.eumeter.eubooks.desktop.DeskPdf
    // what a preprint became is asked of Crossref (the host "Check online" asks already) and, for arXiv's papers, of arXiv's own record (Jim, 2026-12-24); each preprint at the one that keeps it
    override val published = listOf<com.eumeter.eureferences.PublishedSource>(com.eumeter.eureferences.CrossrefPublished(), com.eumeter.eureferences.ArxivPublished())
    override val records = listOf<com.eumeter.eureferences.RecordSource>(com.eumeter.eureferences.CrossrefSource(), com.eumeter.eureferences.PubMedSource(), com.eumeter.eureferences.OpenLibrarySource())
    override fun picture(bytes: ByteArray) = runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
    override fun open(address: String) = aside { runCatching { ProcessBuilder("xdg-open", address).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() } }
    // Zotero's own folder: looked for under the person's home, by rule (ZoteroData.places). `-Deureferences.zotero=none`
    // looks nowhere (every run by hand in a made-up home that has no Zotero); `-Deureferences.zotero=<folder>` names one.
    private val zoteroWord = System.getProperty("eureferences.zotero").orEmpty()
    override val zoteroHome: File? = if (zoteroWord == "none") null else File(System.getProperty("user.home"))
    override val zoteroGiven: File? = zoteroWord.takeIf { it.isNotEmpty() && it != "none" }?.let(::File)
    // the person's own file manager, with the file marked where it can do that (the desktop's FileManager1); else its folder
    override fun showInFolder(path: String) = aside {
        val f = File(path).absoluteFile
        val marked = runCatching {
            ProcessBuilder("gdbus", "call", "--session", "--dest", "org.freedesktop.FileManager1", "--object-path", "/org/freedesktop/FileManager1",
                "--method", "org.freedesktop.FileManager1.ShowItems", "['${f.toURI().toASCIIString().replace("'", "%27")}']", "")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().let { it.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) && it.exitValue() == 0 }
        }.getOrDefault(false)
        if (!marked) f.parentFile?.let { runCatching { ProcessBuilder("xdg-open", it.path).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() } }
    }
}

/** Its one page as a tab other family apps can take, and their tabs over it (docs/SHARED_TABS.md §14). */
private val pageTabs = com.eumeter.look.desk.OnePageTabs("eureferences", closedThere = { quitNow() })
@Volatile private var quitNow: () -> Unit = {}
@Volatile private var shown: Store? = null

/** The family socket: `show`, `status`, `open {path}` (a library file or a Word document), and `tab` (shared tabs). */
private val door = FamilySocket("eureferences", offers = listOf("open", com.eumeter.desk.TabWire.OP)) { op, req ->
    when (op) {
        com.eumeter.desk.TabWire.OP -> pageTabs.answer(req)
        "show" -> { com.eumeter.desk.SelfWindow.raise(); FamilySocket.ok() }
        "status" -> FamilySocket.ok()
        // eubrowser's catch saving into the library while this window has it open: the window is the one writer
        "catch.save", "catch.undo" -> caughtHere(req)
        "open" -> {
            val paths = req.optJSONArray("paths")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: listOfNotNull(req.optString("path").ifBlank { null })
            onWindow.execute { shown?.handed(paths.map(::File)) }
            com.eumeter.desk.SelfWindow.raise(); FamilySocket.ok()
        }
        else -> null
    }
}

/** The words of a PDF's first two pages, for "is this the work's own PDF?" (the catch); null when it cannot be read. */
private fun firstPages(f: File): String? = runCatching {
    com.eumeter.eubooks.desktop.DeskPdf.open(f).use { p -> (0 until minOf(2, p.pageCount)).joinToString(" ") { i -> p.page(i).glyphs.joinToString("") { it.text } } }
}.getOrNull()

private fun caughtHere(req: org.json.JSONObject): org.json.JSONObject {
    val s = shown ?: return FamilySocket.err("eureferences is still opening. Try again in a moment.")
    val asked = com.eumeter.eureferences.Json.obj(com.eumeter.eureferences.Json.parse(req.toString()))?.entries?.associate { it.key.toString() to it.value } ?: return FamilySocket.err("not understood")
    val now = java.time.Instant.now().toString().substringBefore('.').removeSuffix("Z") + "Z"
    val a = runCatching { s.caught { shelf -> com.eumeter.eureferences.CatchSave.answer(shelf, asked, s.dir, now, "w", ::firstPages) } }
        .getOrElse { return FamilySocket.err("That did not work: ${it.message ?: it.javaClass.simpleName}. Nothing was changed.") }
        ?: return FamilySocket.err("The library is not open in eureferences' window.")
    return org.json.JSONObject(com.eumeter.eureferences.Json.line(a)).put("caught", true)
}

/** `eureferences --catch`: what eubrowser's reference button asks, over a pipe; no window (docs/EUREFERENCES_CONNECTOR.md). */
private fun catchHelper(dir: File) {
    val window: (Map<String, Any?>) -> Map<String, Any?>? = { req ->
        // The open window answers. One older than the catch does not know the words (the socket then says nothing, as it
        // does with no window at all), so the window is asked whether it is there: beside an open one nothing is written.
        val a = FamilySocket.ask(EuApps.EUREFERENCES, org.json.JSONObject(com.eumeter.eureferences.Json.line(req)), 60_000)
        when {
            a != null && a.optBoolean("caught") -> com.eumeter.eureferences.Json.obj(com.eumeter.eureferences.Json.parse(a.toString()))!!.entries.associate { it.key.toString() to it.value }
            a != null -> mapOf("ok" to false, "error" to a.optString("error").ifBlank { "eureferences' window did not take it." })
            FamilySocket.ask(EuApps.EUREFERENCES.name, "status") != null -> mapOf("ok" to false, "error" to "The eureferences window that is open is an older one. Close it and open it again, then save.")
            else -> null
        }
    }
    com.eumeter.eureferences.CatchHelper.run(com.eumeter.eureferences.CatchDesk(
        dir, com.eumeter.eureferences.CatchHelper::wholeWrite,
        com.eumeter.eureferences.CatchSources.all(System.getProperty("eureferences.catch.crossref"), System.getProperty("eureferences.catch.pubmed"), System.getProperty("eureferences.catch.openlibrary")), window, ::firstPages))
}

fun main(args: Array<String>) {
    // euoffice's door asks the rules over a pipe while a document is open (docs/EUREFERENCES.md "In euoffice"): no window, no socket
    if (args.firstOrNull() == "--editor") {
        com.eumeter.eureferences.EditorHelper.run(System.getProperty("eureferences.data")?.let(::File) ?: File(com.eumeter.desk.XdgPaths.data, "eureferences"))
        return
    }
    if (args.firstOrNull() == "--catch") {
        catchHelper(System.getProperty("eureferences.data")?.let(::File) ?: File(com.eumeter.desk.XdgPaths.data, "eureferences"))
        return
    }
    // one eureferences: a second start hands its files to the window already open
    if (!door.start() && !com.eumeter.desk.SelfWindow.secondCopyAllowed) { FamilyOpen.handOver(EuApps.EUREFERENCES.name, args); return }
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eureferences") { com.eumeter.look.EuTide.enabled = it }
    com.eumeter.desk.DeskClock.follow()
    EuTheme.keptIn(com.eumeter.desk.ThemePref.get("eureferences")) { com.eumeter.desk.ThemePref.set("eureferences", it) }
    // (-Deureferences.data points it elsewhere: tests never touch the person's)
    val dir = System.getProperty("eureferences.data")?.let(::File) ?: File(com.eumeter.desk.XdgPaths.data, "eureferences")
    // one thread for the library's file; not a daemon, so a write begun before the window closes is finished
    val work = Executors.newSingleThreadExecutor { Thread(it, "library") }
    val store = Store(dir, DeskSide, work, onWindow)
    shown = store
    val backs = DeskBack()
    FamilyOpen.pathArgs(args).map(::File).takeIf { it.isNotEmpty() }?.let { onWindow.execute { store.handed(it) } }
    application {
        // WM_CLASS "eureferences", so the dock matches the program (the family's fix)
        remember {
            runCatching {
                val tk = java.awt.Toolkit.getDefaultToolkit()
                tk.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(tk, "eureferences")
            }
        }
        val quit = { pageTabs.quit { work.shutdown(); exitApplication() } }
        quitNow = { onWindow.execute { quit() } }
        // asked to quit on the family socket (euinstaller, for an update that waits): its own Quit (eu-desk FamilyQuit)
        com.eumeter.desk.FamilyQuit.way = quitNow
        val page: @Composable () -> Unit = {
            EuFamily(euDark()) {
                Surface(Modifier.fillMaxSize().euMouseBack { backs.back() }, color = MaterialTheme.colorScheme.background) {
                    com.eumeter.look.EuClockNote({ com.eumeter.desk.DeskClock.showAgain() }) { ReferencesApp(store, backs) }
                }
            }
        }
        // its page lent to another family app: drawn there, in a window of its own (eu-look/desktop OnePageTabs)
        com.eumeter.look.desk.OnePageLent(pageTabs, androidx.compose.ui.res.painterResource("eureferences-icon.png")) { page() }
        Window(
            onCloseRequest = { quit() },
            visible = !pageTabs.away || pageTabs.extras.guests.isNotEmpty(),
            title = "eureferences",
            icon = androidx.compose.ui.res.painterResource("eureferences-icon.png"),
            // made where it was left, so its first frame is there (eu-desk WindowMemory.opening)
            state = run {
                val o = remember { com.eumeter.desk.WindowMemory.opening("eureferences", 1080, 760, decorated = true) }
                rememberWindowState(
                    placement = if (o.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating,
                    position = if (o.x != null && o.y != null) androidx.compose.ui.window.WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else androidx.compose.ui.window.WindowPosition.PlatformDefault,
                    size = DpSize(o.width.dp, o.height.dp),
                )
            },
            onPreviewKeyEvent = { backs.key(it) },
            // every key that nothing inside the window took: Ctrl+Z and F6 are heard here wherever the keyboard is, or is nowhere
            onKeyEvent = { e -> com.eumeter.eureferences.shared.windowKey(store, e) },
        ) {
            DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "eureferences"); onDispose { m.close() } }
            System.getProperty("eureferences.times")?.takeIf { it.isNotEmpty() }?.let { PressTimes(File(it)) }
            DisposableEffect(window) {
                window.dropTarget = object : java.awt.dnd.DropTarget() {
                    override fun drop(e: java.awt.dnd.DropTargetDropEvent) {
                        runCatching {
                            e.acceptDrop(java.awt.dnd.DnDConstants.ACTION_COPY)
                            @Suppress("UNCHECKED_CAST") val files = e.transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<File>
                            e.dropComplete(true); store.handed(files)
                        }.onFailure { runCatching { e.dropComplete(false) } }
                    }
                }
                onDispose { window.dropTarget = null }
            }
            // (a file let go anywhere in the window that no folder or work takes: a library file is brought in, a PDF becomes a work)
            com.eumeter.look.desk.OnePageStrip(pageTabs, window, close = { quit() }) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().drops(remember { DropSpot(files = { f, _ -> store.dropNew(f, null); true }) })) { page() }
            }
        }
    }
}

/**
 * THE SYSTEM'S OWN FILE DIALOGS (native chrome stays native, the family's rule): zenity on GNOME,
 * kdialog on KDE, Swing's chooser only where neither exists, as eucalendar desktop's. All blocking.
 */
object Native {
    private fun dialog(candidates: List<List<String>>): List<String>? {
        for (cmd in candidates) {
            try {
                val p = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                val out = p.inputStream.bufferedReader().readText().trim()
                val code = p.waitFor()
                if (code == 0 && out.isNotBlank()) return out.lines().map { it.trim() }.filter { it.isNotBlank() }
                if (code == 1) return emptyList()
            } catch (_: Exception) { /* not installed: the next one */ }
        }
        return null
    }

    fun pickFiles(title: String, several: Boolean, start: File): List<File> {
        dialog(listOf(
            listOf("zenity", "--file-selection") + (if (several) listOf("--multiple", "--separator=\n") else emptyList()) + listOf("--title=$title", "--filename=${start.absolutePath}/"),
            listOf("kdialog", "--getopenfilename", start.absolutePath) + (if (several) listOf("--multiple", "--separate-output") else emptyList()) + listOf("--title", title),
        ))?.let { return it.map(::File) }
        val ch = javax.swing.JFileChooser(start).apply { dialogTitle = title; isMultiSelectionEnabled = several }
        return if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) (if (several) ch.selectedFiles.toList() else listOf(ch.selectedFile)) else emptyList()
    }

    /** Where to save, asked of the person (the dialog itself asks before writing over a file); null when they backed out. */
    fun saveFile(title: String, suggested: File): File? {
        dialog(listOf(
            listOf("zenity", "--file-selection", "--save", "--confirm-overwrite", "--title=$title", "--filename=${suggested.absolutePath}"),
            listOf("kdialog", "--getsavefilename", suggested.absolutePath, "--title", title),
        ))?.let { return it.firstOrNull()?.let(::File) }
        val ch = javax.swing.JFileChooser(suggested.parentFile).apply { dialogTitle = title; selectedFile = suggested }
        return if (ch.showSaveDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFile else null
    }
}

package com.eumeter.eubooks.desktop

import com.eumeter.look.desk.euMouseBack
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.common.SafeFile
import com.eumeter.eubooks.BooksApp
import com.eumeter.eubooks.BooksHost
import com.eumeter.eubooks.DoorFolder
import com.eumeter.eubooks.EarlyKeys
import com.eumeter.eubooks.HandOver
import com.eumeter.eubooks.OutsideApp
import com.eumeter.eubooks.FileFolder
import com.eumeter.eubooks.KindleIn
import com.eumeter.eubooks.LookPlace
import com.eumeter.eubooks.LocalHost
import com.eumeter.eubooks.Store
import com.eumeter.look.EuFamily
import com.eumeter.look.EuTheme
import com.eumeter.look.euDark
import kotlinx.coroutines.launch
import java.io.File

/** Back on the computer: the family's own (eu-look/desktop DeskBack: Escape, Alt+Left, the mouse's back button). */
typealias DeskBack = com.eumeter.look.desk.DeskBack

/** What only the computer does: the window's Escape, the file chooser, the clipboard, the browser. */
class DeskHost(private val backs: DeskBack) : BooksHost {
    override val device = "computer"
    override val pointer = true
    /** A visible folder the person and eufiles open directly (docs/EUBOOKS.md §5½). */
    override val libraryDir = System.getProperty("eubooks.library")?.let(::File) ?: File(System.getProperty("user.home"), "Documents/eubooks")
    /** (Both folders can be pointed elsewhere with -Deubooks.library / -Deubooks.data: the tests never touch the person's.) */
    override val machine: String? get() = if (System.getProperty("eubooks.machine") != null) System.getProperty("eubooks.machine").ifEmpty { null } else listOf("/etc/machine-id", "/var/lib/dbus/machine-id").firstNotNullOfOrNull { p -> runCatching { File(p).readText().trim() }.getOrNull()?.ifEmpty { null } }
    override val dataDir = System.getProperty("eubooks.data")?.let(::File) ?: File(com.eumeter.desk.XdgPaths.data, "eubooks")

    override fun decodeImage(bytes: ByteArray): ImageBitmap? =
        runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

    /** The three every device has, and whichever of a short list of book typefaces this computer has installed. Nothing is fetched. */
    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    private val faces: List<com.eumeter.eubooks.Face> by lazy {
        val mgr = runCatching { org.jetbrains.skia.FontMgr.default }.getOrNull()
        com.eumeter.eubooks.FACES + listOf("Literata", "EB Garamond", "Noto Serif", "Gentium Book Plus", "Linux Libertine O", "Liberation Serif", "DejaVu Serif", "Noto Sans", "Atkinson Hyperlegible", "OpenDyslexic", "Ubuntu")
            .filter { name -> runCatching { (mgr?.matchFamily(name)?.count() ?: 0) > 0 }.getOrDefault(false) }
            .map { name ->
                val w = androidx.compose.ui.text.font.FontWeight; val st = androidx.compose.ui.text.font.FontStyle
                com.eumeter.eubooks.Face(name, name, androidx.compose.ui.text.font.FontFamily(
                    androidx.compose.ui.text.platform.SystemFont(name), androidx.compose.ui.text.platform.SystemFont(name, w.Bold),
                    androidx.compose.ui.text.platform.SystemFont(name, w.Normal, st.Italic), androidx.compose.ui.text.platform.SystemFont(name, w.Bold, st.Italic)))
            }
    }
    override fun typefaces() = faces

    /** A laptop's battery, as the system says it; null on a computer without one. */
    override fun battery(): Int? = runCatching {
        File("/sys/class/power_supply").listFiles { f -> f.name.startsWith("BAT") }?.firstOrNull()?.let { File(it, "capacity").readText().trim().toInt().coerceIn(0, 100) }
    }.getOrNull()

    /** The window, once there is one: for full screen. */
    @Volatile var window: androidx.compose.ui.awt.ComposeWindow? = null
    private var before = androidx.compose.ui.window.WindowPlacement.Floating
    private fun toggleFull(w: androidx.compose.ui.awt.ComposeWindow) {
        if (w.placement == androidx.compose.ui.window.WindowPlacement.Fullscreen) w.placement = before
        else { before = w.placement; w.placement = androidx.compose.ui.window.WindowPlacement.Fullscreen }
    }
    override val fullScreen: (() -> Unit)? get() { val w = window ?: return null; return { toggleFull(w) } }

    /** Decoded at a size near what is wanted where the format can (a JPEG at a half, quarter or eighth), then drawn down to it. */
    override fun decodeSmall(bytes: ByteArray, most: Int): ImageBitmap? = runCatching {
        val full = org.jetbrains.skia.Image.makeFromEncoded(bytes)
        val longest = maxOf(full.width, full.height)
        if (longest <= most) return@runCatching full.toComposeImageBitmap()
        val k = most.toFloat() / longest
        val w = (full.width * k).toInt().coerceAtLeast(1); val h = (full.height * k).toInt().coerceAtLeast(1)
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(w, h)
        surface.canvas.drawImageRect(full, org.jetbrains.skia.Rect.makeWH(full.width.toFloat(), full.height.toFloat()), org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()),
            org.jetbrains.skia.SamplingMode.LINEAR, null, true)
        val small = surface.makeImageSnapshot().toComposeImageBitmap()
        full.close(); surface.close()
        small
    }.getOrNull()

    /**
     * A WORD'S MEANING, from a dictionary already on this computer and never from the internet: WordNet (`wn`), a dictd
     * server on this computer (`dict -h 127.0.0.1`), StarDict's files (`sdcv`). Their words are shown in eubooks. Where
     * only GoldenDict is installed, the word is handed to it, after the person was asked the first time (it is another
     * program and may use the internet). None: said plainly, with what would make it work.
     */
    override val handOver = HandOver { dataDir }
    override val early = EarlyKeys()
    /** Whether a program is on this computer, and the starting of one: a test puts its own in, so none of the person's is ever run by it. */
    internal var programs: (String) -> Boolean = { cmd -> System.getenv("PATH").orEmpty().split(':').any { File(it, cmd).canExecute() } }
    internal var start: (List<String>) -> Unit = { cmd -> runCatching { ProcessBuilder(cmd).start() } }
    @Composable override fun Scrollbar(state: androidx.compose.foundation.lazy.LazyListState, modifier: Modifier) =
        com.eumeter.look.desk.EuScrollbar(androidx.compose.foundation.rememberScrollbarAdapter(state), modifier)
    @Composable override fun Scrollbar(state: androidx.compose.foundation.lazy.grid.LazyGridState, modifier: Modifier) =
        com.eumeter.look.desk.EuScrollbar(androidx.compose.foundation.rememberScrollbarAdapter(state), modifier)
    override fun lookUp(word: String): String? {
        val w = word.trim().take(80)
        if (w.isEmpty() || w.startsWith("-")) return "There is no word to look up."
        fun run(vararg cmd: String): String? = runCatching {
            val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().use { it.readText() }
            if (!p.waitFor(6, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); null } else out.trim().ifEmpty { null }
        }.getOrNull()
        val has = programs
        var asked = false
        if (has("wn")) { asked = true; run("wn", w, "-over")?.takeIf { "Overview of" in it }?.let { return it } }
        if (has("dict")) { asked = true; run("dict", "-h", "127.0.0.1", w)?.takeIf { "definition" in it && "No definitions found" !in it }?.let { return it } }
        if (has("sdcv")) { asked = true; run("sdcv", "-n", w)?.takeIf { "Nothing similar" !in it && "-->" in it }?.let { return it } }
        // GoldenDict is another program, and it may ask dictionaries on the internet: never opened unsaid (HandOver)
        if (has("goldendict")) { handOver.through("Look up", w, listOf(OutsideApp("goldendict", "GoldenDict"))) { start(listOf("goldendict", w)) }; return null }
        return if (asked) "“$w” is not in the dictionary on this computer."
            else "No dictionary is installed on this computer, and eubooks never goes on the internet. With WordNet, a dictd server with a dictionary, sdcv or GoldenDict installed, Look up shows the meaning here."
    }

    override fun chooseBooks(onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit) {
        val d = java.awt.FileDialog(null as java.awt.Frame?, "Add books", java.awt.FileDialog.LOAD)
        d.isMultipleMode = true
        d.setFilenameFilter { _, name -> com.eumeter.eubooks.core.BookFiles.named(name) || com.eumeter.eubooks.core.KindleParts.isSide(name) }
        d.isVisible = true
        val files = d.files.orEmpty().toList()
        if (files.isNotEmpty()) onChosen(files.map { f -> f.name to { f.inputStream() } })
    }

    override val pdf get() = DeskPdf

    /** Where eusync looks for it (eusync-desktop DeskSuite); its being there is the switch. */
    override val carryDir get() = File(dataDir, "carry")
    override fun eusyncHere() = listOf("/usr/share/applications/eusync.desktop", "/opt/eusync/bin/eusync", System.getProperty("user.home") + "/.local/share/applications/eusync.desktop").any { File(it).exists() }
    override var carrying: Boolean
        get() = carryDir.isDirectory
        // off: nothing more is given or taken; what was lent is only a list, and the notes' copies go with it
        set(on) { if (on) carryDir.mkdirs() else carryDir.deleteRecursively() }

    // A computer has no volume keys ([hasVolumeKeys] stays false, so View offers no switch for them), but what the open
    // book would do with them is kept all the same: a test presses them here as the phone's activity does.
    override var volumeKeys: ((Boolean) -> Unit)? = null

    override fun copy(text: String) {
        runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null) }
    }

    override fun paste(): String? = runCatching {
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String
    }.getOrNull()

    override fun chooseFiles(what: String, onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit) {
        // the system's own dialog (native chrome stays native); off the window's thread, it blocks
        Thread {
            val files = Native.pickFiles(doorDir.takeIf { it.isDirectory } ?: downloads())
            if (files.isNotEmpty()) onChosen(files.map { f -> f.name to { f.inputStream() } })
        }.apply { isDaemon = true }.start()
    }

    /** Where a file is to be saved, asked of the person: a test puts its own answer in. */
    internal var askWhere: (File) -> File? = { Native.saveFile(it) }
    override fun saveText(name: String, text: String, onDone: (String?, String?) -> Unit) {
        Thread {
            val f = askWhere(File(System.getProperty("user.home"), name))
            if (f == null) onDone(null, null) else runCatching { com.eumeter.common.SafeFile.writeText(f, text) }.fold({ onDone(f.path, null) }, { onDone(null, com.eumeter.eubooks.core.Keeper.why(it)) })
        }.apply { isDaemon = true }.start()
    }

    /** Which folder, asked of the person: a test puts its own answer in. */
    internal var folder: () -> DoorFolder? = { Native.pickFolder(File(System.getProperty("user.home")))?.let { FileFolder(it) } }
    override fun chooseFolder(what: String, onChosen: (DoorFolder?) -> Unit) {
        Thread { onChosen(folder()) }.apply { isDaemon = true }.start()
    }

    /** The door: a folder in the library, "From Kindle" (docs/EUBOOKS.md, "Bring your Kindle"). */
    override val doorDir: File get() = File(libraryDir, "From Kindle")

    override fun showFolder(dir: File) { runCatching { ProcessBuilder("xdg-open", dir.absolutePath).start() } }

    /** The person's own file in their own folder: into the wastebasket, never gone for good. */
    override fun discard(file: File): Boolean = runCatching { ProcessBuilder("gio", "trash", file.absolutePath).start().waitFor() == 0 }.getOrDefault(false) ||
        runCatching { java.awt.Desktop.getDesktop().moveToTrash(file) }.getOrDefault(false)

    override fun lookPlaces(ways: Set<String>, downloads: Boolean): List<LookPlace> {
        val out = ArrayList<LookPlace>()
        out += LookPlace("the folder", doorDir, notesOnly = false, depth = 2)
        if (downloads) out += LookPlace("Downloads", downloads(), notesOnly = true, depth = 1)
        if ("ereader" in ways) out += kindleDocuments().map { LookPlace("your Kindle", it, notesOnly = true, depth = 1) }
        // Kindle for PC run here through Wine saves its exports in its own folder
        if ("pc" in ways) File(System.getProperty("user.home"), ".wine/drive_c/users").listFiles().orEmpty()
            .map { File(it, "Documents/My Kindle Content") }.filter { it.isDirectory }
            .forEach { out += LookPlace("Kindle for PC", it, notesOnly = true, depth = 2) }
        return out
    }

    /** A Kindle e-reader's documents folder, when one is connected: mounted as a drive, or through the desktop's MTP mount (gvfs). */
    private fun kindleDocuments(): List<File> {
        val user = System.getProperty("user.name")
        // A TEST NEVER LOOKS AT A DRIVE OF THE PERSON'S (docs/TESTS.md): under a test (the build names its throwaway home
        // in eu.test.home) only the folders given in -Deubooks.drives count as places drives are mounted, and none is given
        // unless the test made one up
        val under = System.getProperty("eubooks.drives")?.split(File.pathSeparator)?.filter { it.isNotEmpty() }?.map(::File)
            ?: if (System.getProperty("eu.test.home") != null) emptyList() else null
        val drives = (under ?: listOf(File("/media/$user"), File("/run/media/$user"))).flatMap { it.listFiles().orEmpty().toList() }
            .map { File(it, "documents") }
        val mtp = if (under != null) emptyList() else System.getenv("XDG_RUNTIME_DIR")?.let { File(it, "gvfs") }?.listFiles { f -> f.name.startsWith("mtp:") }.orEmpty()
            .flatMap { dev -> dev.listFiles().orEmpty().map { File(it, "documents") } }
        // a Kindle's own drive is named "Kindle"; through MTP the device's name says it. Another drive with a
        // documents folder counts only when it holds a My Clippings file.
        return (drives + mtp).filter { d ->
            runCatching { d.isDirectory && (d.path.contains("kindle", true) || d.listFiles().orEmpty().any { it.name.contains("clippings", true) }) }.getOrDefault(false)
        }
    }

    private fun downloads(): File {
        val home = System.getProperty("user.home")
        val dirs = File(home, ".config/user-dirs.dirs")
        val named = runCatching { dirs.readLines().firstOrNull { it.startsWith("XDG_DOWNLOAD_DIR=") } }.getOrNull()
            ?.substringAfter('=')?.trim('"')?.replace("\$HOME", home)
        return named?.let(::File)?.takeIf { it.isDirectory } ?: File(home, "Downloads")
    }

    /** eubrowser's program where it is on this computer, and its door; only a test puts other answers here. */
    internal var eubrowser: () -> File? = { com.eumeter.desk.FamilyOpen.program(com.eumeter.common.EuApps.EUBROWSER.desktopProgram ?: "eubrowser") }
    internal var door: (org.json.JSONObject) -> org.json.JSONObject? = { com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUBROWSER, it, 8_000) }

    /**
     * A PDF AS IT WAS PRINTED is shown by a PDF reader, not by eubooks: eubrowser's where eubrowser is on this computer
     * (its door's `pdf`, as euview and eumail hand one over; its program started with the file when it is not running),
     * else whatever the person's desktop opens a PDF with. Off the window's thread: a door's answer may take a moment.
     */
    override fun openFile(file: File): Boolean {
        if (!file.isFile) return false
        val real = runCatching { file.canonicalFile }.getOrDefault(file.absoluteFile)
        Thread({
            val bin = eubrowser()
            when {
                bin == null -> start(listOf("xdg-open", real.path))
                door(org.json.JSONObject().put("op", "pdf").put("path", real.path))?.optBoolean("ok") != true -> start(listOf(bin.absolutePath, real.path))
            }
        }, "eubooks-open-pdf").apply { isDaemon = true; start() }
        return true
    }

    override fun openOutside(url: String) {
        // the person's own default browser, whichever it is
        runCatching { ProcessBuilder("xdg-open", url).start() }
    }

    @Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = backs.Register(enabled, onBack)
}

/** Its one page as a tab other family apps can take, and their tabs over it (docs/SHARED_TABS.md §14); closed there, eubooks closes as its window would. */
private val pageTabs = com.eumeter.look.desk.OnePageTabs("eubooks", closedThere = { quitNow() })
@Volatile private var quitNow: () -> Unit = {}

/** eubooks' family socket (eu-desk): `show` (a second launch brings this window forward), `status`, `tab` (shared tabs); `tones` is the socket's own. */
private val door = com.eumeter.desk.FamilySocket("eubooks", offers = listOf(com.eumeter.desk.TabWire.OP)) { op, req ->
    when (op) {
        com.eumeter.desk.TabWire.OP -> pageTabs.answer(req)
        "show" -> { com.eumeter.desk.SelfWindow.raise(); com.eumeter.desk.FamilySocket.ok() }
        "status" -> com.eumeter.desk.FamilySocket.ok()
        else -> null
    }
}

fun main(args: Array<String>) {
    // one eubooks: a second start hands over to the window already open
    if (!door.start() && !com.eumeter.desk.SelfWindow.secondCopyAllowed) {
        com.eumeter.desk.FamilyOpen.handOver(com.eumeter.common.EuApps.EUBOOKS.name, args)
        return
    }
    // this app's own "Tones follow the day and seasons" (eu-desk TonesPref; eumeter may set it for all)
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eubooks") { com.eumeter.look.EuTide.enabled = it }
    val backs = DeskBack()
    val host = DeskHost(backs)
    host.dataDir.mkdirs()
    // the family's theme choice, kept with eubooks' settings (Dark unless asked otherwise)
    val themeFile = File(host.dataDir, "theme.properties")
    val themeProps = SafeFile.readProperties(themeFile)
    EuTheme.keptIn(themeProps.getProperty("theme")) { v -> themeProps.setProperty("theme", v); runCatching { SafeFile.writeProperties(themeFile, themeProps) } }
    val name = runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()?.ifBlank { null } ?: "Computer"
    val store = Store(host, name)
    val kindle = KindleIn(store, host)
    val dropScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    application {
        // WM_CLASS "eubooks", so the dock matches the program (the family's fix)
        remember {
            runCatching {
                val tk = java.awt.Toolkit.getDefaultToolkit()
                tk.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(tk, "eubooks")
            }
        }
        // what is being typed and what waits is written first; where it cannot be, the person is asked before it is lost
        val quit = {
            fun end() { runCatching { store.settle() }; pageTabs.quit { exitApplication() } }
            if (store.keepAll()) end() else store.board.leaving = { end() }
        }
        quitNow = { javax.swing.SwingUtilities.invokeLater { quit() } }
        // asked to quit on the family socket (euinstaller, for an update that waits): its own Quit (eu-desk FamilyQuit)
        com.eumeter.desk.FamilyQuit.way = quitNow
        val page: @Composable () -> Unit = {
            CompositionLocalProvider(LocalHost provides host) {
                EuFamily(euDark()) {
                    Surface(Modifier.fillMaxSize().euMouseBack { backs.back() }, color = MaterialTheme.colorScheme.background) { BooksApp(store, kindle) }
                }
            }
        }
        // its page lent to another family app: drawn there, in a window of its own (eu-look/desktop OnePageTabs)
        com.eumeter.look.desk.OnePageLent(pageTabs, androidx.compose.ui.res.painterResource("eubooks-icon.png")) { page() }
        Window(
            onCloseRequest = { quit() },
            visible = !pageTabs.away || pageTabs.extras.guests.isNotEmpty(),
            title = "eubooks",
            icon = androidx.compose.ui.res.painterResource("eubooks-icon.png"),
            // made where it was left, so its first frame is there (eu-desk WindowMemory.opening): given only the
            // default size, the window was first drawn there and then moved and resized to the kept place
            state = run { val o = remember { com.eumeter.desk.WindowMemory.opening("eubooks", 760, 980, decorated = true) }; rememberWindowState(placement = if (o.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating, position = if (o.x != null && o.y != null) androidx.compose.ui.window.WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else androidx.compose.ui.window.WindowPosition.PlatformDefault, size = DpSize(o.width.dp, o.height.dp)) },
            // (every key is told to the keeper of early keys, before anything sees it and again when nothing took it)
            onPreviewKeyEvent = { host.early.before(it); backs.key(it) },
            onKeyEvent = { host.early.free(it); false },
        ) {
            DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "eubooks"); onDispose { m.close() } }
            DisposableEffect(window) { host.window = window; onDispose { host.window = null } }
            // one place to drop files: anything dropped on the window goes through the Kindle door (books into the library)
            DisposableEffect(window) {
                window.dropTarget = dropTarget { files -> dropScope.launch { kindle.receive(files.map { f -> f.name to { f.inputStream() } }) } }
                onDispose { window.dropTarget = null }
            }
            com.eumeter.look.desk.OnePageStrip(pageTabs, window, close = { quit() }) { page() }
        }
    }
}

/** A drop target for files from the person's file manager. */
private fun dropTarget(onFiles: (List<File>) -> Unit) = object : java.awt.dnd.DropTarget() {
    override fun drop(e: java.awt.dnd.DropTargetDropEvent) {
        runCatching {
            e.acceptDrop(java.awt.dnd.DnDConstants.ACTION_COPY)
            @Suppress("UNCHECKED_CAST")
            val files = (e.transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<File>)
                .flatMap { f -> if (f.isDirectory) f.walkTopDown().maxDepth(2).filter { it.isFile }.toList() else listOf(f) }
            e.dropComplete(true)
            if (files.isNotEmpty()) onFiles(files)
        }.onFailure { runCatching { e.dropComplete(false) } }
    }
}

/**
 * THE SYSTEM'S OWN FILE DIALOGS (native chrome stays native, the family's rule): zenity on GNOME,
 * kdialog on KDE, Swing's chooser only where neither exists — as euview desktop's. All blocking.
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

    fun pickFiles(start: File): List<File> {
        dialog(listOf(
            listOf("zenity", "--file-selection", "--multiple", "--separator=\n", "--title=Choose files", "--filename=${start.absolutePath}/"),
            listOf("kdialog", "--getopenfilename", start.absolutePath, "--multiple", "--separate-output", "--title", "Choose files"),
        ))?.let { return it.map(::File) }
        val ch = javax.swing.JFileChooser(start).apply { dialogTitle = "Choose files"; isMultiSelectionEnabled = true }
        return if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFiles.toList() else emptyList()
    }

    /** Where to save a file, offered as [suggested]; null when the person chose nothing. The system asks before writing over one. */
    fun saveFile(suggested: File): File? {
        dialog(listOf(
            listOf("zenity", "--file-selection", "--save", "--confirm-overwrite", "--title=Save as", "--filename=${suggested.absolutePath}"),
            listOf("kdialog", "--getsavefilename", suggested.absolutePath, "--title", "Save as"),
        ))?.let { return it.firstOrNull()?.let(::File) }
        val ch = javax.swing.JFileChooser(suggested.parentFile).apply { dialogTitle = "Save as"; selectedFile = suggested }
        return if (ch.showSaveDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFile else null
    }

    fun pickFolder(start: File): File? {
        dialog(listOf(
            listOf("zenity", "--file-selection", "--directory", "--title=Choose a folder", "--filename=${start.absolutePath}/"),
            listOf("kdialog", "--getexistingdirectory", start.absolutePath, "--title", "Choose a folder"),
        ))?.let { return it.firstOrNull()?.let(::File) }
        val ch = javax.swing.JFileChooser(start).apply { dialogTitle = "Choose a folder"; fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY }
        return if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFile else null
    }
}

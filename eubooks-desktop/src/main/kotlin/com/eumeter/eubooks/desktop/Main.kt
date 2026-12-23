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
    override val dataDir = System.getProperty("eubooks.data")?.let(::File) ?: File(com.eumeter.desk.XdgPaths.data, "eubooks")

    override fun decodeImage(bytes: ByteArray): ImageBitmap? =
        runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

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

    override fun copy(text: String) {
        runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null) }
    }

    override fun paste(): String? = runCatching {
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String
    }.getOrNull()

    override fun chooseFiles(onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit) {
        // the system's own dialog (native chrome stays native); off the window's thread, it blocks
        Thread {
            val files = Native.pickFiles(doorDir.takeIf { it.isDirectory } ?: downloads())
            if (files.isNotEmpty()) onChosen(files.map { f -> f.name to { f.inputStream() } })
        }.apply { isDaemon = true }.start()
    }

    override fun chooseFolder(onChosen: (DoorFolder?) -> Unit) {
        Thread { onChosen(Native.pickFolder(File(System.getProperty("user.home")))?.let { FileFolder(it) }) }.apply { isDaemon = true }.start()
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
        val quit = { runCatching { store.settle() }; pageTabs.quit { exitApplication() } }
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
            onPreviewKeyEvent = { backs.key(it) },
        ) {
            DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "eubooks"); onDispose { m.close() } }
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

    fun pickFolder(start: File): File? {
        dialog(listOf(
            listOf("zenity", "--file-selection", "--directory", "--title=Choose a folder", "--filename=${start.absolutePath}/"),
            listOf("kdialog", "--getexistingdirectory", start.absolutePath, "--title", "Choose a folder"),
        ))?.let { return it.firstOrNull()?.let(::File) }
        val ch = javax.swing.JFileChooser(start).apply { dialogTitle = "Choose a folder"; fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY }
        return if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFile else null
    }
}

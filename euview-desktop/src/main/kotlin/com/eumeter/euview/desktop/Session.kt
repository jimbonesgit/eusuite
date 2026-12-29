package com.eumeter.euview.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.eumeter.common.SafeFile
import com.eumeter.desk.DesktopApps
import com.eumeter.desk.XdgPaths
import com.eumeter.look.EuChips
import com.eumeter.ui.files.FileCommands
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import com.eumeter.ui.files.FilePlatform
import com.eumeter.ui.files.FileSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * THE RUNNING EUVIEW: its tabs (one file each, or the start screen), what
 * it remembers (recents, the text size) and where unsaved typing is parked.
 * Everything here is touched on the UI thread only; work that waits (a
 * dialog, a disk) goes to [io] and comes back.
 *
 * One file, one TAB of the one window (FAM-9; Jim, 2026-11-23: "we don't
 * like new windows always prefer new tab"; until then each file had a
 * window): each file keeps its own unsaved state, Back and title, and
 * closing one never asks about another. A file already open comes forward
 * instead of opening twice. ([Win] is a tab; the names stayed.)
 */
object Session {
    /** euview's own folders (eu-desk's XDG paths): data = recents and parked drafts, config = the few settings. */
    val dataDir: File get() = testDir?.let { File(it, "data") } ?: File(XdgPaths.data, "euview")
    private val prefsFile: File get() = File(testDir?.let { File(it, "config") } ?: File(XdgPaths.config, "euview"), "euview.properties")
    /** Tests that drive the real screens must never write into the folders of whoever runs them (build.gradle.kts sets this for tests only). */
    private val testDir: File? = System.getProperty("euview.testDir")?.let(::File)
    val testing: Boolean get() = testDir != null

    val drafts = DeskDrafts(DeskDraftStore(File(dataDir, "drafts")))
    private val recentStore = RecentStore(File(dataDir, "recents.json"))
    /** The page a PDF was left on, per file (the phone's resume) — only while files opened are remembered at all. */
    val resume = DeskResume(File(dataDir, "resume.json"), enabled = { keepRecents })
    /** Working copies of PDFs opened from inside another file (poppler reads files by path); each removed as its PDF closes. */
    val pdfTmp: File get() = File(dataDir, "pdf-tmp")
    val apps: DesktopApps by lazy { DesktopApps.system() }
    val ui = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** The tabs, in strip order (named before they were tabs). */
    val windows = mutableStateListOf<Win>()
    private var nextId = 1
    /** The tab on screen. */
    var current by mutableStateOf<Win?>(null)
    /** The one window, once it is up. */
    @Volatile var window: java.awt.Window? = null

    var recents by mutableStateOf<List<DeskRecent>>(emptyList())
        private set
    /** Whether files opened are remembered at all (the start screen's own switch). */
    var keepRecents by mutableStateOf(true)
        private set
    /** The viewers' text size (Ctrl + / Ctrl − / Ctrl 0), kept between runs. */
    var textScale by mutableFloatStateOf(1f)
        private set
    /** A failure to write euview's own files is said once a run, not on every file opened. */
    private var saidStoreFailure = false

    fun load() {
        val p = SafeFile.readProperties(prefsFile)
        keepRecents = p.getProperty("keepRecents") != "false"
        choices = p.stringPropertyNames().filter { it.startsWith(CHOICE) }.associate { it.removePrefix(CHOICE) to p.getProperty(it) }
        textScale = p.getProperty("textScale")?.toFloatOrNull()?.coerceIn(TEXT_MIN, TEXT_MAX) ?: 1f
        recents = if (keepRecents) recentStore.load() else emptyList()
        drafts.onFailure = { text -> ui.launch { front()?.chips?.say(text) } }
        Thread({ drafts.store.prune(); PopplerDoc.prune(pdfTmp) }, "euview-prune").apply { isDaemon = true }.start()
    }

    private fun savePrefs() {
        val p = java.util.Properties().apply { setProperty("keepRecents", keepRecents.toString()); setProperty("textScale", textScale.toString()); choices.forEach { (k, v) -> setProperty(CHOICE + k, v) } }
        runCatching { prefsFile.parentFile.mkdirs(); SafeFile.writeProperties(prefsFile, p, "euview desktop") }.onFailure { storeFailed(prefsFile) }
    }

    private fun storeFailed(f: File) {
        if (saidStoreFailure) return
        saidStoreFailure = true
        front()?.chips?.say("euview couldn't write its own file ${f.path}: recents and settings won't be kept after it closes.")
    }

    private fun saveRecents() { val list = recents; ui.launch(Dispatchers.IO) { runCatching { recentStore.save(list) }.onFailure { ui.launch { storeFailed(File(dataDir, "recents.json")) } } } }

    fun remember(src: PathSource) {
        if (!keepRecents) return
        recents = RecentRules.add(recents, DeskRecent(src.path, src.name, src.size, System.currentTimeMillis()))
        saveRecents()
    }

    fun forget(path: String) { recents = recents.filter { it.path != path }; saveRecents(); ui.launch(Dispatchers.IO) { resume.forget(path) } }

    /** Clears the list; the returned call puts it back (the chip's Undo). */
    fun clearRecents(): () -> Unit {
        val was = recents
        recents = emptyList(); saveRecents()
        return { recents = was; saveRecents() }
    }

    fun changeKeepRecents(on: Boolean) {
        keepRecents = on
        if (!on) { recents = emptyList(); saveRecents(); ui.launch(Dispatchers.IO) { resume.clear() } }
        savePrefs()
    }

    /** Small choices made where they are used and kept: each annotating tool's colour and size, the player's volume and what it does at the end. */
    @Volatile var choices: Map<String, String> = emptyMap()
        private set
    fun keepChoice(key: String, value: String) {
        if (choices[key] == value) return
        choices = choices + (key to value)
        // (a slider says many in a row: written once it rests)
        choiceWrite?.cancel(); choiceWrite = ui.launch { kotlinx.coroutines.delay(400); savePrefs() }
    }
    private var choiceWrite: kotlinx.coroutines.Job? = null
    private const val CHOICE = "choice."

    fun changeTextScale(to: Float) { textScale = to.coerceIn(TEXT_MIN, TEXT_MAX); savePrefs() }

    // ── windows ──────────────────────────────────────────────────────────────

    private fun newWindow(): Win = Win(nextId++).also { windows += it; current = it }

    /** A new tab on the start screen (the strip's +, Ctrl+T). */
    fun newTab() { newWindow().raise() }

    /** The window comes up minimised once (a lent tab that came back because euview was quit). */
    var startMinimised by mutableStateOf(false)

    /** The tab the person is looking at: never one whose page is in another app's window. */
    fun front(): Win? = current?.takeIf { it in windows && !it.away } ?: windows.lastOrNull { !it.away }

    /** Ctrl+Tab / Ctrl+Shift+Tab: the next or previous tab. */
    fun cycle(by: Int) {
        val here = windows.filter { !it.away }
        val n = here.size
        if (n < 2) return
        val i = here.indexOf(front()).coerceAtLeast(0)
        current = here[((i + by) % n + n) % n]
    }

    /** A tab dragged past its neighbour. */
    fun move(from: Int, to: Int) {
        if (from !in windows.indices || to !in windows.indices) return
        windows.add(to, windows.removeAt(from))
    }

    /**
     * Opens what a launch, a second launch, "Open a file…" or a drop asked
     * for. Each file gets a tab: [from] itself when it is still on its
     * start screen, a file already open comes forward, every other file a
     * new tab of the open window — so a tab with unsaved typing is never replaced. With
     * nothing to open, euview comes forward on its start screen.
     */
    fun open(ask: OpenAsk, from: Win? = null) {
        var spare = from?.takeIf { it.source == null }
        var last: Win? = null
        for (f in ask.files) {
            val already = windows.firstOrNull { it.source?.path == f.absolutePath }
            if (already != null) { Lending.bringHome(already); already.raise(); last = already; continue }
            val w = spare ?: windows.firstOrNull { it.source == null } ?: newWindow()
            spare = null
            // a file that won't open leaves its window on the start screen, with the reason said there
            w.show(f, edit = ask.edit)
            w.raise(); last = w
        }
        val target = last ?: from ?: windows.firstOrNull { it.source == null } ?: front() ?: newWindow()
        for (d in ask.folders) target.chips.say("${d.name} is a folder: euview opens files, one tab each.")
        if (ask.files.isEmpty()) target.raise()
    }

    /** [f] in a tab nobody is shown yet (another app asked for it as a tab of its own); null when it won't open. */
    fun openQuietly(f: File): Win? {
        val w = newWindow()
        w.awaited = true
        if (w.show(f)) return w
        close(w)
        return null
    }

    /**
     * Closing [win]: unsaved changes ask first (the window comes forward to ask). [kept]: a tab closed here is remembered
     * among the window's closed tabs, for Ctrl+Shift+T (eu-look ClosedTabs, docs/SHARED_TABS.md §30); one closed in the
     * app it was lent to is remembered there, not here.
     */
    fun requestClose(win: Win, kept: Boolean = true) {
        if (win.unsaved) {
            // its ask is in euview's own window
            Lending.bringHome(win)
            win.raise()
            win.discardAsk = Win.DiscardAsk("${win.source?.name ?: "This file"} has unsaved changes.") { close(win, kept) }
        } else close(win, kept)
    }

    /** A closed tab's file again in a tab at its old place and in front (Ctrl+Shift+T). False: the file is gone or won't open. */
    fun reopen(at: Int, path: String): Boolean {
        val f = File(path).takeIf { it.isFile } ?: return false
        windows.firstOrNull { it.source?.path == path }?.let { Lending.bringHome(it); it.raise(); return true }
        val w = Win(nextId++)
        windows.add(at.coerceIn(0, windows.size), w)
        if (!w.show(f)) { close(w); return false }
        current = w
        w.raise()
        return true
    }

    private fun close(win: Win, kept: Boolean = false) {
        win.awt = null
        Lending.closed(win)
        val i = windows.indexOf(win)
        val path = win.source?.path
        if (kept && i >= 0 && path != null && !win.awaited) Guests.extras.closed.push(com.eumeter.look.ClosedTabs.Own(i, path))
        windows.remove(win)
        // the tab before it comes up (as eumeter's strip does), else the first
        if (current === win) current = windows.getOrNull((i - 1).coerceAtLeast(0)) ?: windows.firstOrNull()
    }

    /** Ctrl+Q: every window closes; each with unsaved changes asks for itself, and euview stays until they are answered. */
    fun quit() {
        val here = windows.filter { it.lentTo == null }
        // tabs lent to other apps come home first (TabLender.OnQuit says where to), the others close
        Lending.quitting()
        here.forEach { requestClose(it) }
        if (windows.isNotEmpty() && windows.none { it.unsaved }) startMinimised = true
    }

    const val TEXT_MIN = 0.7f
    const val TEXT_MAX = 2.5f
}

/**
 * The host's Back for the shared viewers ([FilePlatform.backHandler]): Esc
 * on the desktop. As with the phone's back handlers, the one composed last
 * (the find bar over the editor over the page) answers first.
 */
class Backs {
    private val handlers = ArrayList<() -> Unit>()

    @Composable
    fun Handler(enabled: Boolean, onBack: () -> Unit) {
        val now = rememberUpdatedState(onBack)
        if (enabled) DisposableEffect(Unit) {
            val h: () -> Unit = { now.value() }
            handlers += h
            onDispose { handlers -= h }
        }
    }

    fun back(): Boolean {
        val h = handlers.lastOrNull() ?: return false
        h()
        return true
    }
}

/** One window: the file it shows (null = the start screen) and everything the person may be in the middle of there. */
@Stable
class Win(val id: Int) {
    var source by mutableStateOf<PathSource?>(null)
        private set
    /** Where euoffice is on this computer, or null: asked each time a file is shown, so installing it needs no restart. Only a test puts another answer here. */
    var euoffice: () -> File? = { com.eumeter.desk.FamilyOpen.program(com.eumeter.common.EuApps.EUOFFICE.desktopProgram ?: "euoffice") }
    /** Where eubrowser is on this computer, or null (then its reader is not offered): asked as a PDF is shown. Only a test puts another answer here. */
    var eubrowser: () -> File? = { com.eumeter.desk.FamilyOpen.program(com.eumeter.common.EuApps.EUBROWSER.desktopProgram ?: "eubrowser") }
    /** The hand-over itself ([BrowserReader.open]); only a test puts another here. */
    var toBrowserReader: (File, File) -> BrowserReader.How = { file, bin -> BrowserReader.open(file, bin) }
    /** Opened with `--edit`: start in the editor (when the file can be edited). */
    var startEdit by mutableStateOf(false)
        private set
    /** The open file has unsaved edits (the shared editor says so). */
    var unsaved by mutableStateOf(false)
    /** The folder's pictures, when the open file is one of them: walked with the arrow keys. */
    var album by mutableStateOf<List<File>?>(null)
        private set
    var full by mutableStateOf(false)
    /** A picture rewritten here (Rotate) is read again from its file, not from memory. */
    var pictureVersion by mutableIntStateOf(0)
        private set

    val chips = EuChips()
    val commands = FileCommands()
    val backs = Backs()
    val picture = PictureCtl()
    /** The PDF on screen (PdfScreen.kt puts its controls here while it is shown): what the PDF keys move. */
    var pdf by mutableStateOf<PdfCtl?>(null)
    /** The sound or video on screen (PlayerScreen.kt), likewise. */
    var play by mutableStateOf<PlayCtl?>(null)
    var awt: java.awt.Window? = null

    // ── lent to another family app (docs/SHARED_TABS.md, Lending.kt) ──────────
    /** The app whose strip it is in; null at home. */
    var lentTo by mutableStateOf<String?>(null)
    var lentHow by mutableStateOf(com.eumeter.desk.TabWire.How.LINK)
    /** Where its page stands there. */
    var place by mutableStateOf<com.eumeter.desk.TabWire.Place?>(null)
    /** Its page is in a window of its own (not merely its tab elsewhere). */
    val away: Boolean get() = awaited || (lentTo != null && lentHow != com.eumeter.desk.TabWire.How.LINK)
    /** Opened for another app that has not taken it yet (a moment): shown nowhere. */
    var awaited by mutableStateOf(false)
    /** Its name in the protocol, the same for as long as it is lent, whatever file it walks to. */
    var tabId: String? = null
    /** What it shows, one composition that moves whole between euview's window and a lent page's: typing, place and Back with it. */
    val page = androidx.compose.runtime.movableContentOf { WinContent(this) }

    class DiscardAsk(val text: String, val then: () -> Unit)
    class OpenWithAsk(val file: File, val choice: DesktopApps.Choice?)

    var discardAsk by mutableStateOf<DiscardAsk?>(null)
    var openWithAsk by mutableStateOf<OpenWithAsk?>(null)
    /** A picture's or a PDF's Info, asked from its ⋮: the lines to show (empty while they are read). */
    var info by mutableStateOf<Pair<String, List<Pair<String, String>>>?>(null)
    var askDelete by mutableStateOf<PathSource?>(null)
    /** One of this window's own dialogs is up: the window's keys wait. */
    val modal: Boolean get() = discardAsk != null || openWithAsk != null || info != null || askDelete != null || pdf?.modal == true

    private val ui get() = Session.ui

    /** This tab comes up, and the window comes forward. */
    fun raise() {
        Session.current = this
        val w = awt ?: Session.window ?: return
        java.awt.EventQueue.invokeLater {
            runCatching {
                (w as? java.awt.Frame)?.let { f -> if (f.extendedState and java.awt.Frame.ICONIFIED != 0) f.extendedState = f.extendedState and java.awt.Frame.ICONIFIED.inv() }
                com.eumeter.desk.SelfWindow.front(w)
            }
        }
    }

    val isPicture: Boolean get() = source?.let { FolderWalk.isPicture(it.name) } == true
    /** Sound or video: it has a folder to go on in, as a picture has. */
    val isPlayed: Boolean get() = source?.let { FolderWalk.isPlayed(it.name) } == true

    /**
     * Shows [file] in this window. A file that can't be opened is SAID, with
     * what is wrong, and the window stays as it was; false then.
     * [walking]: a step to the folder's next picture (the album stays, and
     * the step isn't a new entry on Recent).
     */
    fun show(file: File, edit: Boolean = false, walking: Boolean = false): Boolean {
        val problem = when {
            file.isDirectory -> "${file.name} is a folder: euview opens files."
            !file.exists() -> "${file.name} is no longer where it was (${file.absoluteFile.parent ?: "?"}): it may have been moved, renamed or deleted."
            !file.canRead() -> "This computer doesn't let you read ${file.name}: it belongs to someone else, or is locked."
            else -> null
        }
        if (problem != null) {
            if (Session.recents.any { it.path == file.absolutePath }) chips.offer(problem, "Remove from recents") { Session.forget(file.absolutePath) }
            else chips.say(problem)
            return false
        }
        val src = PathSource(file.absoluteFile)
        unsaved = false
        startEdit = edit
        source = src
        if (!walking) {
            album = null
            Session.remember(src)
            // A PICTURE OPENED ALONE walks to the folder's other pictures: looked up off the UI thread, and only
            // taken if that picture is still the one open.
            if (isPicture || isPlayed) ui.launch {
                val list = withContext(Dispatchers.IO) { runCatching { FolderWalk.siblings(src.file) }.getOrNull() }
                if (source === src && list != null) album = list
            }
        }
        if (!isPicture && !(walking && isPlayed)) full = false
        return true
    }

    /** Back to this window's start screen (the header's arrow, Esc): unsaved changes ask first. */
    fun toStart() {
        if (unsaved) discardAsk = DiscardAsk("${source?.name ?: "This file"} has unsaved changes.") { clear() }
        else clear()
    }

    private fun clear() { source = null; album = null; full = false; unsaved = false; startEdit = false }

    /** "Discard changes?" answered Discard: thrown away on purpose, so not offered back the next time the file opens. */
    fun discard(ask: DiscardAsk) {
        discardAsk = null
        source?.let { Session.drafts.discard(it) }
        unsaved = false
        ask.then()
    }

    // ── the folder's pictures ────────────────────────────────────────────────

    fun step(forward: Boolean) {
        val cur = source ?: return
        val list = album
        if (list == null) { chips.say("${cur.name} is the only ${if (isPlayed) "file that plays" else "picture"} in its folder."); return }
        val next = FolderWalk.step(list, cur.file, forward)
        if (next == null) { val what = if (isPlayed) "" else " picture"; chips.say(if (forward) "That was the last$what in this folder." else "This is the first$what in this folder.") }
        else if (!show(next, walking = true)) album = list.filter { it != next }      // gone since the folder was read: said by show, and stepped over next time
    }

    // ── what the header's ⋮ and the keys do ──────────────────────────────────

    fun pickAndOpen() {
        val start = source?.file?.parentFile ?: Session.recents.firstOrNull()?.let { File(it.path).parentFile }
        ui.launch {
            val picked = withContext(Dispatchers.IO) { runCatching { Native.pickFiles(start) } }
            picked.onSuccess { files -> if (files.isNotEmpty()) Session.open(OpenAsk(files.filter { !it.isDirectory }, files.filter { it.isDirectory }, false), from = this@Win) }
                .onFailure { chips.say("Couldn't show the file dialog: ${it.message ?: "this computer has none euview can start"}. Drop a file on this window instead.") }
        }
    }

    /** The system's "save as" for [bytes]; [done] hears whether a copy was written. Cancelling is not a failure: nothing is said. */
    fun saveCopyAs(name: String, bytes: ByteArray, done: ((Boolean) -> Unit)?) {
        val dir = source?.file?.parentFile
        ui.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val to = Native.pickSave(name, dir) ?: return@runCatching null
                    PathSource(to.absoluteFile).write(bytes)
                    to
                }
            }
            r.onSuccess { to ->
                if (to != null) chips.say("Saved a copy: ${to.name}, in ${to.absoluteFile.parent}")
                done?.invoke(to != null)
            }.onFailure { e ->
                chips.say(e.message?.takeIf { it.isNotBlank() }?.replace("Couldn't save ", "Couldn't save the copy ") ?: "Couldn't save the copy.")
                done?.invoke(false)
            }
        }
    }

    /** "Save a copy…" of the file as it is on disk (a picture, a document: anything not open in the editor). */
    fun saveCopyOfFile() {
        val src = source ?: return
        ui.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { src.file.readBytes() } }
            bytes.onSuccess { saveCopyAs(src.name, it, null) }
                .onFailure { chips.say("Couldn't read ${src.name} to save a copy of it: ${it.message ?: "it is no longer readable"}.") }
        }
    }

    /**
     * "Open in eubrowser's reader" ([BrowserReader]): the PDF as it is on disk goes to eubrowser; euview keeps showing
     * it. [unsavedHere]: annotations made here and not saved are not in the file yet, and that is said.
     */
    fun openInBrowserReader(src: PathSource, unsavedHere: Boolean = false) {
        val bin = BrowserReader.offeredFor(src, eubrowser()) ?: run { chips.say("eubrowser is no longer on this computer."); return }
        ui.launch {
            when (withContext(Dispatchers.IO) { toBrowserReader(src.file, bin) }) {
                BrowserReader.How.FAILED -> chips.say("eubrowser didn't open ${src.name}. ⋮ › Open with… lists the other programs.")
                else -> if (unsavedHere) chips.say("eubrowser shows ${src.name} as it was last saved. What you annotated here and haven't saved is still here.")
            }
        }
    }

    fun askOpenWith(src: PathSource) {
        val ask = OpenWithAsk(src.file, null)
        openWithAsk = ask
        ui.launch {
            val choice = withContext(Dispatchers.IO) {
                runCatching {
                    val c = Session.apps.choiceFor(src.mime ?: "application/octet-stream")
                    // never back to euview itself
                    fun others(l: List<DesktopApps.App>) = l.filter { it.id != "euview.desktop" }
                    c.copy(default = c.default?.takeIf { it.id != "euview.desktop" }, forType = others(c.forType), others = others(c.others))
                }.getOrNull()
            }
            if (openWithAsk === ask) {
                if (choice != null) openWithAsk = OpenWithAsk(src.file, choice)
                else { openWithAsk = null; chips.say("Couldn't read which apps this computer has for ${src.name}.") }
            }
        }
    }

    /** [always]: [app] is also the kind's default from now on, kept where the desktop keeps it (eu-desk DesktopApps.setDefault). */
    fun openWithApp(app: DesktopApps.App, always: Boolean = false) {
        val ask = openWithAsk ?: return
        val f = ask.file
        openWithAsk = null
        val kept = if (always && ask.choice != null) Session.apps.setDefault(ask.choice.mime, app) else null
        kept?.onFailure { chips.say(it.message ?: "The computer didn't keep ${app.name} as the default.") }
        Session.apps.launch(app, f)
            .onSuccess { chips.say(if (kept?.isSuccess == true) "Handed ${f.name} to ${app.name}, which opens files of this kind from now on." else "Handed ${f.name} to ${app.name}.") }
            .onFailure { chips.say("Couldn't open ${f.name} with ${app.name}" + (it.message?.let { m -> ": $m" } ?: ".")) }
    }

    fun showInFolder(src: PathSource) {
        ui.launch {
            withContext(Dispatchers.IO) { runCatching { Native.showInFolder(src.file) } }
                .onFailure { chips.say(it.message ?: "Couldn't show ${src.name} in its folder.") }
        }
    }

    fun toggleFull() {
        full = !full
        // never a screen with no way out in sight: the keys that leave it are said as it begins
        if (full) chips.say("Full screen: Esc or F11 brings the window back.")
    }

    // ── a picture's ⋮: Info, Rotate, Delete ──────────────────────────────────

    fun pictureInfo(src: PathSource) {
        info = src.name to emptyList()
        ui.launch {
            val lines = withContext(Dispatchers.IO) { runCatching { DeskImages.info(src) }.getOrDefault(listOf("Name" to src.name)) }
            if (info?.first == src.name) info = src.name to lines
        }
    }

    fun rotate(src: PathSource, clockwise: Boolean) {
        val over = src.writable
        ui.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = DeskImages.turn(src, clockwise)
                    if (over) { src.write(bytes); null } else bytes
                }
            }
            r.onSuccess { copy ->
                if (copy == null) { if (source === src) pictureVersion++; chips.say("Turned: ${src.name} itself was changed.") }
                else saveCopyAs(src.name, copy, null)
            }.onFailure { e -> chips.say(e.message?.takeIf { it.isNotBlank() } ?: "Couldn't turn ${src.name}.") }
        }
    }

    fun delete(src: PathSource) {
        val toTrash = Native.hasTrash
        ui.launch {
            withContext(Dispatchers.IO) { runCatching { Native.delete(src.file) } }
                .onSuccess {
                    chips.say(if (toTrash) "Moved ${src.name} to the Trash." else "Deleted ${src.name}, forever.")
                    Session.forget(src.path)
                    Session.drafts.discard(src)
                    if (source !== src) return@onSuccess
                    // on to the folder's next picture; with none left, back to the start screen
                    val list = album
                    val next = list?.let { FolderWalk.afterRemoving(it, src.file) }
                    val rest = list?.filter { it.absolutePath != src.path }
                    if (next != null && show(next, walking = true)) album = rest?.takeIf { it.size > 1 } else clear()
                }
                .onFailure { e -> chips.say(e.message?.takeIf { it.isNotBlank() } ?: "Couldn't delete ${src.name}.") }
        }
    }

    /** The host's own entries for a file's ⋮, in words, each with its key where it has one. */
    fun moreFor(src: FileSource, kind: FileKind): List<Pair<String, () -> Unit>> {
        if (src !is PathSource) return emptyList()
        val picture = kind == FileKind.IMAGE && !DeskImages.isSvg(src)
        return buildList {
            if (picture) {
                add("Info" to { pictureInfo(src) })
                // written over the file where this computer lets euview; else turned as a copy the person places
                val how = if (src.writable) "" else " (as a copy…)"
                add("Rotate right$how" to { rotate(src, clockwise = true) })
                add("Rotate left$how" to { rotate(src, clockwise = false) })
                // only where it can work: the folder must let the file go
                if (src.file.parentFile?.canWrite() == true) add("Delete…" to { askDelete = src })
            }
            // AN OPEN PDF: what its bar offers, in words here too, and the two things the bar has no room for.
            val pdf = pdf?.takeIf { kind == FileKind.PDF && it.ready && it.source === src }
            if (pdf != null) {
                add("Info" to { pdf.showInfo() })
                add((if (pdf.annotations.on) "Stop annotating" else "Annotate (highlight, write, draw)") to { pdf.annotations.toggle() })
                add("Go to page…   Ctrl+G" to { pdf.goAsk = true })
                add("Find…   Ctrl+F" to { pdf.openFind() })
                add("Copy this page's text   Ctrl+Shift+C" to { pdf.copyPageText() })
                add("Show this page's text…" to { pdf.textAsk = pdf.page })
                // only where eubrowser is on this computer (BrowserReader): offered, never forced
                if (BrowserReader.offeredFor(src, eubrowser()) != null) add("Open in eubrowser's reader" to { openInBrowserReader(src, unsavedHere = !pdf.annotations.changes.isEmpty) })
            }
            add("Show in folder" to { showInFolder(src) })
            add("Copy path" to { copyText(src.path); chips.say("Copied: ${src.path}") })
            // the editor has its own "Save a copy…" (of what is typed); this one copies the file as it is on disk
            if (!commands.has(FileCommands.SAVE_COPY)) add("Save a copy…   Ctrl+Shift+S" to { saveCopyOfFile() })
            if (!picture && kind != FileKind.PDF) {
                add("Larger text   Ctrl +" to { Session.changeTextScale(Session.textScale * TEXT_STEP) })
                add("Smaller text   Ctrl −" to { Session.changeTextScale(Session.textScale / TEXT_STEP) })
                if (Session.textScale != 1f) add("Normal text size   Ctrl 0" to { Session.changeTextScale(1f) })
            }
            add((if (full) "Leave full screen" else "Full screen") + "   F11" to { toggleFull() })
            // the family apps that run and take tabs
            addAll(Lending.places(this@Win))
            add("Open a file…   Ctrl+O" to { pickAndOpen() })
            add("Close   Ctrl+W" to { Session.requestClose(this@Win) })
        }
    }

    fun copyText(text: String) {
        runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null) }
            .onFailure { chips.say("Couldn't reach the clipboard: ${it.message ?: "it is held by another program"}.") }
    }

    /** What this window gives the shared viewers: files by path, the system's own doors, this window's chip and keys. */
    fun platform(): FilePlatform = FilePlatform(
        decodeImage = { bytes -> DeskImages.decode(bytes) },
        // PDF: the system's poppler tools behind ui-core's PdfDoc (Poppler.kt). The desktop's own PDF screen (bodyFor ›
        // DeskPdf: keys, sizes, find's marks, the password ask) is what shows one; this keeps the shared PdfView served too.
        openPdf = { src -> runCatching { PopplerDoc.open(src, null, Session.pdfTmp) }.getOrNull() },
        resume = Session.resume,
        renderMarkdown = { src, accent, onSurface, codeBg ->
            com.eumeter.ui.note.renderLiveMarkdown(src, accent, onSurface, codeBg, revealRange = null).text
        },
        // euoffice on this computer edits office files (FilePlatform.editInOffice): started with the file, as its menu
        // entry does. Only a document, workbook or deck that is a file here (officeFor): never a book or a web page.
        editInOffice = { src ->
            officeFor(src, euoffice())?.let { bin ->
                {
                    val started = runCatching {
                        ProcessBuilder(bin.absolutePath, (src as PathSource).file.absolutePath)
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                    }.isSuccess
                    if (!started) chips.say("euoffice didn't start. ⋮ › Open with… lists the other programs.")
                }
            }
        },
        openWith = { src ->
            (src as? PathSource)?.let { askOpenWith(it) }
                ?: chips.say("${src.name} lies inside another file: there is nothing to hand to another app yet. Its ⋮ › Save a copy… puts it in a folder first.")
        },
        backHandler = { enabled, onBack -> backs.Handler(enabled, onBack) },
        save = { src, bytes -> (src as? PathSource)?.write(bytes) ?: throw IOException("This isn't a file on this computer: there is nothing to save it to.") },
        canSave = { it is PathSource },
        onUnsavedChange = { unsaved = it },
        saveCopy = { name, _, bytes -> saveCopyAs(name, bytes, null) },
        immersive = { full },
        bodyFor = { src, kind -> deskBodyFor(this, src, kind) },
        // a file this computer won't let you change says so on entering the editor, and keeps changes as a copy
        writable = { (it as? PathSource)?.writable == true },
        saveCopyThen = { name, _, bytes, done -> saveCopyAs(name, bytes, done) },
        drafts = Session.drafts,
        say = { chips.say(it) },
        offer = { text, action, run -> chips.offer(text, action, run) },
        moreFor = { src, kind -> moreFor(src, kind) },
        commands = commands,
    )

    companion object { const val TEXT_STEP = 1.1f }
}

package com.eumeter.eucalendar.desktop

import com.eumeter.look.desk.euMouseBack
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.common.FamilyCalendar
import com.eumeter.common.FamilyCapture
import com.eumeter.common.FamilyClock
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilySocket
import com.eumeter.eucalendar.core.Agenda
import com.eumeter.eucalendar.core.Shelf
import com.eumeter.eucalendar.core.Shown
import com.eumeter.eucalendar.shared.CalHost
import com.eumeter.eucalendar.shared.CalendarApp
import com.eumeter.eucalendar.shared.DeviceCalendars
import com.eumeter.eucalendar.shared.EumeterSide
import com.eumeter.eucalendar.shared.LocalCalHost
import com.eumeter.eucalendar.shared.Store
import com.eumeter.look.EuFamily
import com.eumeter.look.EuTheme
import com.eumeter.look.euDark
import org.json.JSONObject
import java.io.File
import java.time.ZoneId

/** Back on the computer: the family's own (eu-look/desktop DeskBack: Escape, Alt+Left, the mouse's back button). */
typealias DeskBack = com.eumeter.look.desk.DeskBack

/** A calendar file larger than this is not read. */
private const val MAX_FILE = 24L * 1024 * 1024

internal fun readCalendarFile(f: File): Pair<String, String>? =
    runCatching { if (!f.isFile || f.length() > MAX_FILE) null else f.name to f.readText(Charsets.UTF_8).removePrefix("﻿") }.getOrNull()

/**
 * WHAT ONLY THE COMPUTER DOES (shared/Host.kt): the system's own file
 * dialogs, the clipboard, eumeter through its family socket. There is no store of other apps' calendars on a
 * computer, so [deviceCalendars] is null and that section is not shown.
 */
class DeskHost(private val backs: DeskBack, /** A stand-in for eumeter (tests: never the person's running eumeter). */ eumeterSide: EumeterSide? = null) : CalHost {
    override val device = "computer"
    /** (-Deucalendar.data points it elsewhere: tests never touch the person's.) */
    override val dataDir: File = System.getProperty("eucalendar.data")?.let(::File) ?: File(com.eumeter.desk.XdgPaths.data, "eucalendar")
    var store: Store? = null

    override fun pickCalendarFiles(onPicked: (List<Pair<String, String>>) -> Unit) {
        // the system's own dialog (native chrome stays native); off the window's thread, it blocks
        Thread {
            val files = Native.pickFiles(home())
            if (files.isEmpty()) return@Thread
            val read = files.map { readCalendarFile(it) }
            val bad = read.count { it == null }
            if (bad > 0) store?.chips?.say(if (bad == 1) "One file could not be read. Nothing was added from it." else "$bad files could not be read. Nothing was added from them.")
            javax.swing.SwingUtilities.invokeLater { onPicked(read.filterNotNull()) }
        }.apply { isDaemon = true }.start()
    }

    override fun saveCalendarFile(suggestedName: String, text: String, done: (String?) -> Unit) {
        Thread {
            val f = Native.saveFile(File(home(), suggestedName))
            val ok = f != null && runCatching { com.eumeter.common.SafeFile.writeText(f, text); true }.getOrDefault(false)
            javax.swing.SwingUtilities.invokeLater { done(if (ok) f!!.absolutePath else null) }
        }.apply { isDaemon = true }.start()
    }

    private fun home() = File(System.getProperty("user.home"))

    override fun copy(text: String) {
        runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null) }
    }

    override val deviceCalendars: DeviceCalendars? = null

    override val eumeter: EumeterSide = eumeterSide ?: object : EumeterSide {
        @Volatile private var known: Pair<Long, Boolean>? = null

        /** eumeter is running on this computer and answers (its socket; cached for half a minute). */
        override fun present(): Boolean {
            val now = System.currentTimeMillis()
            known?.let { (at, v) -> if (now - at < 30_000L) return v }
            val v = com.eumeter.desk.XdgPaths.socket(EuApps.EUMETER.name).exists() &&
                FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", "hello"), 800)
                    ?.optJSONArray("offers")?.let { a -> (0 until a.length()).any { a.optString(it) == FamilyClock.OP_LIST } } == true
            known = now to v
            return v
        }

        /** Its socket is there (it runs, or ran since the last sign-in), or the program is where its deb puts it. */
        override fun installed(): Boolean = com.eumeter.desk.XdgPaths.socket(EuApps.EUMETER.name).exists() || File("/opt/eumeter").isDirectory

        /**
         * eumeter's "day change time": asked of the running eumeter (`context`), else read from the word it last
         * wrote for the family (`$XDG_RUNTIME_DIR/eu/context.json`, the file eu-desk DeskClock follows).
         */
        override fun dayChange(): Int? = runCatching {
            val live = if (com.eumeter.desk.XdgPaths.socket(EuApps.EUMETER.name).exists())
                FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", "context"), 800)?.optJSONObject("context")?.toString() else null
            val word = live ?: File(com.eumeter.desk.XdgPaths.familyRuntime(), "context.json").takeIf { it.isFile }?.readText()
            word?.let { com.eumeter.common.FamilyContext.parse(it).dayChangeMinute }
        }.getOrNull()

        override fun list(fromMs: Long, toMs: Long): FamilyClock.Listing? =
            if (!present()) null
            else FamilyClock.Listing.parse(
                FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", FamilyClock.OP_LIST).put("arg", FamilyClock.window(fromMs, toMs)), 4_000)
                    ?.takeIf { it.optBoolean("ok") }?.optString(FamilyClock.KEY_JSON)?.ifBlank { null },
            )

        private fun ask(op: String, arg: String): String? = FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", op).put("arg", arg), 6_000)
            ?.takeIf { it.optBoolean("ok") }?.optString(FamilyClock.KEY_JSON)?.ifBlank { null }
        override fun reminders(act: FamilyClock.RemindersAct) = FamilyClock.RemindersPage.parse(ask(FamilyClock.OP_REMINDERS, act.toJson()))
        override fun arm(a: FamilyClock.Arm) = FamilyClock.parseOk(ask(FamilyClock.OP_ARM, a.toJson()))?.ok == true
        override fun edit(e: FamilyClock.Edit) = FamilyClock.parseOk(ask(FamilyClock.OP_EDIT, e.toJson()))?.ok == true

        override fun open(row: Shown): Boolean {
            if (row.eumeterUid.isBlank()) return false
            return FamilyOpen.open(FamilyClock.inEumeter(row.eumeterUid, row.eumeterKind, row.title))
        }

        /** eumeter's own capture ask, in its window; the reply waits while the person answers there. */
        override fun remind(text: String, atMs: Long, link: String, done: (Boolean) -> Unit) {
            Thread {
                val reply = FamilySocket.ask(
                    EuApps.EUMETER,
                    FamilyCapture.Reminder(text, atMs, link).toJson(EuApps.EUCALENDAR.name).put("op", FamilyCapture.OP),
                    FamilyCapture.ASK_WAIT_MS,
                )
                javax.swing.SwingUtilities.invokeLater { done(reply != null) }
            }.apply { isDaemon = true }.start()
        }
    }

    /** eumaps has no program on a computer: a place is copied instead (EventScreens PlaceLine). */
    override fun openMap(place: String): Boolean = false
    override fun openDeviceEvent(row: Shown): Boolean = false

    @Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = backs.Register(enabled, onBack)
}

/** Its one page as a tab other family apps can take, and their tabs over it (docs/SHARED_TABS.md §14). */
private val pageTabs = com.eumeter.look.desk.OnePageTabs("eucalendar", closedThere = { quitNow() })
@Volatile private var quitNow: () -> Unit = {}
@Volatile private var shown: Store? = null

/** A link or calendar files handed to this copy (its own arguments, or a second launch's). */
private fun take(link: String?, paths: List<String>) {
    val s = shown ?: return
    EuLink.parse(link)?.takeIf { it.app == EuApps.EUCALENDAR.name }?.let { l ->
        FamilyCalendar.dayOf(l)?.let { s.wantedDay = it }
        if (FamilyCalendar.eventOf(l) != null) s.wantedEvent = l
    }
    // one file at a time is put before the person (the calendars' page asks); a second waits for the next hand-over
    paths.firstOrNull()?.let { p ->
        val doc = readCalendarFile(File(p))
        if (doc == null) s.chips.say("“${File(p).name}” could not be read. Nothing was added.") else s.handed = doc
    }
}

/**
 * eucalendar's family socket (eu-desk): `show`, `status`, `open {link | path}`,
 * `tab` (shared tabs), and `events {arg: "from..to"}` (eu-common
 * FamilyCalendar): the days' events for the calendar that drops down from
 * eumeter's top bar, while Settings › With eumeter allows it. The socket is the
 * person's own (their runtime folder), as every family socket.
 */
private val door = FamilySocket("eucalendar", offers = listOf("open", FamilyCalendar.OP_EVENTS, com.eumeter.desk.TabWire.OP)) { op, req ->
    when (op) {
        com.eumeter.desk.TabWire.OP -> pageTabs.answer(req)
        "show" -> { com.eumeter.desk.SelfWindow.raise(); FamilySocket.ok() }
        "status" -> FamilySocket.ok()
        "open" -> {
            val paths = req.optJSONArray("paths")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: listOfNotNull(req.optString("path").ifBlank { null })
            javax.swing.SwingUtilities.invokeLater { take(req.optString("link").ifBlank { null }, paths) }
            com.eumeter.desk.SelfWindow.raise(); FamilySocket.ok()
        }
        FamilyCalendar.OP_EVENTS -> {
            val s = shown
            val window = FamilyCalendar.parseWindow(req.optString("arg").ifBlank { null })
            when {
                s == null || !s.ready -> FamilySocket.err("busy")
                !s.settings.lendToEumeter -> FamilySocket.err("off")
                window == null -> FamilySocket.err("window")
                else -> {
                    val zone = ZoneId.systemDefault()
                    // the person's days: eumeter's own day change where it has said, as every screen here (Store.dayEnd)
                    val rows = Agenda.shelfRows(s.calendars, s::eventsOf, window.first, window.second, zone, s.dayEnd)
                    FamilySocket.ok().put(FamilyCalendar.KEY_JSON, FamilyCalendar.toJson(Agenda.glance(rows, window.first, window.second, zone)))
                }
            }
        }
        else -> null
    }
}

fun main(args: Array<String>) {
    // one eucalendar: a second start hands its link or file to the window already open
    if (!door.start() && !com.eumeter.desk.SelfWindow.secondCopyAllowed) {
        FamilyOpen.handOver(EuApps.EUCALENDAR.name, args)
        return
    }
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eucalendar") { com.eumeter.look.EuTide.enabled = it }
    // eumeter's "Hide the clock" is followed here too (eu-desk DeskClock)
    com.eumeter.desk.DeskClock.follow()
    EuTheme.keptIn(com.eumeter.desk.ThemePref.get("eucalendar")) { com.eumeter.desk.ThemePref.set("eucalendar", it) }
    val backs = DeskBack()
    val host = DeskHost(backs)
    host.dataDir.mkdirs()
    val store = Store(host)
    host.store = store
    shown = store
    take(FamilyOpen.linkArg(args), FamilyOpen.pathArgs(args))
    application {
        // WM_CLASS "eucalendar", so the dock matches the program (the family's fix)
        remember {
            runCatching {
                val tk = java.awt.Toolkit.getDefaultToolkit()
                tk.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(tk, "eucalendar")
            }
        }
        val quit = { pageTabs.quit { exitApplication() } }
        quitNow = { javax.swing.SwingUtilities.invokeLater { quit() } }
        // asked to quit on the family socket (euinstaller, for an update that waits): its own Quit (eu-desk FamilyQuit)
        com.eumeter.desk.FamilyQuit.way = quitNow
        val page: @Composable () -> Unit = {
            CompositionLocalProvider(LocalCalHost provides host, com.eumeter.look.LocalEuOpen provides { FamilyOpen.openAsync(it) }) {
                EuFamily(euDark()) {
                    Surface(Modifier.fillMaxSize().euMouseBack { backs.back() }, color = MaterialTheme.colorScheme.background) {
                        // "Clock hidden · Show the clock" while eumeter hides it (eu-look EuClockNote)
                        com.eumeter.look.EuClockNote({ com.eumeter.desk.DeskClock.showAgain() }) { CalendarApp(store) }
                    }
                }
            }
        }
        // its page lent to another family app: drawn there, in a window of its own (eu-look/desktop OnePageTabs)
        com.eumeter.look.desk.OnePageLent(pageTabs, androidx.compose.ui.res.painterResource("eucalendar-icon.png")) { page() }
        Window(
            onCloseRequest = { quit() },
            visible = !pageTabs.away || pageTabs.extras.guests.isNotEmpty(),
            title = "eucalendar",
            icon = androidx.compose.ui.res.painterResource("eucalendar-icon.png"),
            // made where it was left, so its first frame is there (eu-desk WindowMemory.opening)
            state = run {
                val o = remember { com.eumeter.desk.WindowMemory.opening("eucalendar", 1000, 720, decorated = true) }
                rememberWindowState(
                    placement = if (o.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating,
                    position = if (o.x != null && o.y != null) androidx.compose.ui.window.WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else androidx.compose.ui.window.WindowPosition.PlatformDefault,
                    size = DpSize(o.width.dp, o.height.dp),
                )
            },
            onPreviewKeyEvent = { backs.key(it) },
        ) {
            DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "eucalendar"); onDispose { m.close() } }
            // the window came back to the front: eumeter may have started or stopped meanwhile
            DisposableEffect(window) {
                val l = object : java.awt.event.WindowAdapter() { override fun windowActivated(e: java.awt.event.WindowEvent?) { store.refreshOthers() } }
                window.addWindowListener(l)
                onDispose { window.removeWindowListener(l) }
            }
            com.eumeter.look.desk.OnePageStrip(pageTabs, window, close = { quit() }) { page() }
        }
    }
}

/**
 * THE SYSTEM'S OWN FILE DIALOGS (native chrome stays native, the family's rule): zenity on GNOME,
 * kdialog on KDE, Swing's chooser only where neither exists, as eubooks desktop's. All blocking.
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
            listOf("zenity", "--file-selection", "--multiple", "--separator=\n", "--title=Choose calendar files", "--filename=${start.absolutePath}/"),
            listOf("kdialog", "--getopenfilename", start.absolutePath, "--multiple", "--separate-output", "--title", "Choose calendar files"),
        ))?.let { return it.map(::File) }
        val ch = javax.swing.JFileChooser(start).apply { dialogTitle = "Choose calendar files"; isMultiSelectionEnabled = true }
        return if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFiles.toList() else emptyList()
    }

    /** Where to save, asked of the person (the dialog itself asks before writing over a file); null when they backed out. */
    fun saveFile(suggested: File): File? {
        dialog(listOf(
            listOf("zenity", "--file-selection", "--save", "--confirm-overwrite", "--title=Export a calendar file", "--filename=${suggested.absolutePath}"),
            listOf("kdialog", "--getsavefilename", suggested.absolutePath, "--title", "Export a calendar file"),
        ))?.let { return it.firstOrNull()?.let(::File) }
        val ch = javax.swing.JFileChooser(suggested.parentFile).apply { dialogTitle = "Export a calendar file"; selectedFile = suggested }
        return if (ch.showSaveDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFile else null
    }
}

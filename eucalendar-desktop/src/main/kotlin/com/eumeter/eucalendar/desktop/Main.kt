package com.eumeter.eucalendar.desktop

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
import com.eumeter.common.HiddenClock
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilySocket
import com.eumeter.eucalendar.core.Agenda
import com.eumeter.eucalendar.core.ReminderPlan
import com.eumeter.eucalendar.core.Shelf
import com.eumeter.eucalendar.core.Shown
import com.eumeter.eucalendar.shared.CalHost
import com.eumeter.eucalendar.shared.CalendarApp
import com.eumeter.eucalendar.shared.DeviceCalendars
import com.eumeter.eucalendar.shared.EumeterSide
import com.eumeter.eucalendar.shared.LocalCalHost
import com.eumeter.eucalendar.shared.ReminderSide
import com.eumeter.eucalendar.shared.Store
import com.eumeter.look.EuFamily
import com.eumeter.look.EuTheme
import com.eumeter.look.euDark
import org.json.JSONObject
import java.io.File
import java.time.ZoneId

/** Back on the desktop: Escape, given to the newest Back that is enabled (as euweather's and eubooks' DeskBack). */
class DeskBack {
    private class Holder(var enabled: Boolean, var onBack: () -> Unit)
    private val holders = ArrayList<Holder>()

    @Composable
    fun Register(enabled: Boolean, onBack: () -> Unit) {
        val h = remember { Holder(enabled, onBack) }
        h.enabled = enabled; h.onBack = onBack
        DisposableEffect(h) {
            synchronized(holders) { holders.add(h) }
            onDispose { synchronized(holders) { holders.remove(h) } }
        }
    }

    fun back(): Boolean {
        val h = synchronized(holders) { holders.lastOrNull { it.enabled } } ?: return false
        h.onBack(); return true
    }
}

/** A calendar file larger than this is not read. */
private const val MAX_FILE = 24L * 1024 * 1024

internal fun readCalendarFile(f: File): Pair<String, String>? =
    runCatching { if (!f.isFile || f.length() > MAX_FILE) null else f.name to f.readText(Charsets.UTF_8).removePrefix("﻿") }.getOrNull()

/**
 * WHAT ONLY THE COMPUTER DOES (shared/Host.kt): the system's own file
 * dialogs, the clipboard, eumeter through its family socket, reminders as
 * desktop notifications. There is no store of other apps' calendars on a
 * computer, so [deviceCalendars] is null and that section is not shown.
 */
class DeskHost(private val backs: DeskBack) : CalHost {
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

    override val eumeter: EumeterSide = object : EumeterSide {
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

        override fun list(fromMs: Long, toMs: Long): FamilyClock.Listing? =
            if (!present()) null
            else FamilyClock.Listing.parse(
                FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", FamilyClock.OP_LIST).put("arg", FamilyClock.window(fromMs, toMs)), 4_000)
                    ?.takeIf { it.optBoolean("ok") }?.optString(FamilyClock.KEY_JSON)?.ifBlank { null },
            )

        /** In eutime where it is installed (the family's home for alarms and reminders), else in eumeter itself. */
        override fun open(row: Shown): Boolean {
            if (row.eumeterUid.isBlank()) return false
            if (FamilyOpen.program(EuApps.EUTIME.name) != null && FamilyOpen.open(FamilyClock.itemLink(row.eumeterUid, row.title))) return true
            return FamilyOpen.open(EuLink(EuApps.EUMETER.name, "metric", row.eumeterUid, row.title))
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

    override val reminders: ReminderSide = object : ReminderSide {
        override val about = "A plain desktop notification from eucalendar, for your own events, shown while eucalendar is running on this computer. " +
            "It is not an alarm. With eumeter running, an event's page can hand eumeter a reminder that its own engine shows."
        override fun allowed() = true
        override fun askAllowed(done: (Boolean) -> Unit) = done(true)
        override fun rearm() = DeskReminders.replan(dataDir)
    }

    @Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = backs.Register(enabled, onBack)
}

/**
 * REMINDERS ON THE COMPUTER: while eucalendar runs, the own events' next
 * reminders are planned from the files (again whenever an event changes, and
 * every hour), and a thread shows each as it comes due (eu-desk FamilyNotify).
 * A reminder that falls while eucalendar is closed is not shown later.
 */
object DeskReminders {
    @Volatile private var planned: List<ReminderPlan.Due> = emptyList()
    @Volatile private var plannedAt = 0L
    @Volatile private var last = System.currentTimeMillis()
    @Volatile private var dir: File? = null
    @Volatile var onOpen: (calendarId: String, uid: String) -> Unit = { _, _ -> }
    private const val AHEAD_MS = 2 * 3_600_000L

    @Synchronized
    fun replan(from: File) {
        dir = from
        val shelf = Shelf(from)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        planned = runCatching {
            shelf.load().calendars.filter { it.kind == Shelf.Kind.OWN && it.on }
                .flatMap { ReminderPlan.between(it.id, shelf.read(it.id).events, last, now + AHEAD_MS, zone) }.sortedBy { it.at }
        }.getOrDefault(emptyList())
        plannedAt = now
    }

    fun start() {
        Thread({
            while (true) {
                runCatching {
                    val now = System.currentTimeMillis()
                    val d = dir
                    if (d != null && now - plannedAt > 3_600_000L) replan(d)
                    // one whose event is already over is not shown late (the computer was asleep): the phone's rule
                    for (due in planned) if (due.at > last && due.at <= now && ReminderPlan.stillWorthShowing(due, now)) {
                        com.eumeter.desk.FamilyNotify.post(
                            EuApps.EUCALENDAR.name, due.title,
                            // while eumeter hides the clock, no time of day is told here either
                            ReminderPlan.words(due, now, ZoneId.systemDefault(), clock = !HiddenClock.hidden),
                            click = { onOpen(due.calendarId, due.uid) },
                        )
                    }
                    last = now
                }
                Thread.sleep(20_000L)
            }
        }, "eucalendar-reminders").apply { isDaemon = true }.start()
    }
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
        FamilyCalendar.eventOf(l)?.let { s.wantedEvent = it }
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
                    val rows = Agenda.shelfRows(s.calendars, s::eventsOf, window.first, window.second, zone)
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
    DeskReminders.onOpen = { calId, uid -> javax.swing.SwingUtilities.invokeLater { store.wantedEvent = calId to uid; com.eumeter.desk.SelfWindow.raise() } }
    DeskReminders.start()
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
        val page: @Composable () -> Unit = {
            CompositionLocalProvider(LocalCalHost provides host) {
                EuFamily(euDark()) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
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
            onPreviewKeyEvent = { e -> e.type == KeyEventType.KeyDown && e.key == Key.Escape && backs.back() },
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

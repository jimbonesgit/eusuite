package com.eumeter.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.SelfWindow
import org.json.JSONObject

/**
 * EUMETER'S DOOR TO THE FAMILY on this computer: its family socket
 * (eu-desk), `$XDG_RUNTIME_DIR/eu/eumeter.sock`.
 *
 *  - `hello`, `status` — reveal nothing but that eumeter runs;
 *  - `show` — the window comes forward;
 *  - `open {link}` — an `eu://eumeter/…` link (a note, a metric) opens here, as a new tab (FAM-9);
 *  - `pin {link, label}` — another family app asks to put one of its things
 *    on the home; eumeter asks the person first (the app never places it);
 *  - `delete-note`, `delete-room`, `delete-cabinet` — eufiles asks eumeter
 *    to delete one of its things (docs/EUFILES_RECORD_OPS.md). eumeter
 *    shows its OWN confirmation and replies at once: ok = it is showing,
 *    "not-found" = no such live thing, "busy" = it can't show one now.
 *    Nothing is deleted until the person says yes.
 *  - `backup {dir}` — eusafe asks for the record, written as a tar into
 *    eusafe's private work folder ([com.eumeter.desk.DeskBackup]).
 *  - `triggers-wanted`, `trigger` — routine triggers from family desktop
 *    apps (docs/ROUTINES.md R2, [com.eumeter.desk.DeskTriggers]), vetted
 *    there and run by [com.eumeter.desktop.store.DesktopRoutineEngine]
 *    ([routines]); before the record is open nothing is wanted and a
 *    firing runs none.
 *  - `capture {app, kind, …}` — another family desktop app adds an entry
 *    or a reminder (eu-common FamilyCapture, [com.eumeter.desktop.store.DesktopCapture]):
 *    asked in eumeter's window the first time, "without asking" per app.
 *  - `clock-list`, `clock-edit`, `clock-arm`, `clock-delete`, `clock-timer`,
 *    `clock-answers` — eutime-desktop lists and edits eumeter's alarms,
 *    timers and reminders (eu-common FamilyClock, the phone's ops; answered
 *    by [com.eumeter.desktop.store.ClockDesk]): `{op, arg}` → `{ok, json}`.
 *    `clock-reminders`: one reminder metric whole, for eutime and eucalendar.
 *
 * It is also the single-instance lock (2026-11-18). Before it, a second
 * launch started a second eumeter on the same folder under the same writer
 * id; now the second launch brings the first forward and leaves.
 * `-Deu.secondCopy=true` lets a development run sit beside the installed one.
 */
object FamilyDoor {
    /** Set by the home grid while it stands: opens an eumeter link IN THE TAB IT IS IN (eumeter's own link
     *  tiles); false when it can't. Links from outside go through [newTab]. */
    @Volatile var onOpen: ((EuLink) -> Boolean)? = null

    /**
     * Set by the window once its saved tabs are back: opens a NEW TAB (on the
     * home of the main record) and hands it [handed]. Every link from outside
     * eumeter (another app, a second launch, the desktop's `eu://` handler)
     * opens this way, never in a new window and never over the tab in use
     * (FAM-9, Jim 2026-11-23). A link given at start-up opens the moment it
     * is set.
     */
    @Volatile var newTab: ((EuLink) -> Unit)? = null
        set(v) {
            field = v
            if (v != null) startLink?.let { startLink = null; java.awt.EventQueue.invokeLater { runCatching { v(it) } } }
        }

    /** The link a new tab was opened for, taken by the home grid that tab shows ([onOpen]). */
    val handed = androidx.compose.runtime.mutableStateOf<EuLink?>(null)

    /** `--link=eu://eumeter/…` given at start-up (or asked before the window was up), waiting for it. */
    @Volatile private var startLink: EuLink? = null

    /** [link] in a new tab, now (on the window's thread) or once the window is up. */
    private fun openInNewTab(link: EuLink) {
        val t = newTab
        if (t == null) { startLink = link; return }
        java.awt.EventQueue.invokeLater { runCatching { t(link) } }
    }

    /**
     * eufiles' ask (RecordAsk: rename, move, archive, unarchive, delete, restore; the older single deletes become one too):
     * shows eumeter's own prompt and returns null, or returns the error to reply with ("not-found", "busy"). Set by the UI.
     */
    @Volatile var onRecordAsk: ((com.eumeter.ui.files.core.RecordAsk.Request) -> String?)? = null
    /** eutime's clock ops (op, arg) → the reply JSON, or null; set by the UI once the record is open. */
    @Volatile var onClock: ((String, String?) -> String?)? = null
    /** The routine engine (set by the UI once the main record is open): what routines want, and running a firing. */
    @Volatile var routines: com.eumeter.desktop.store.DesktopRoutineEngine? = null
    /** The main record, for another family app's `capture` (DesktopCapture); null until it is open. */
    @Volatile var captureStore: com.eumeter.desktop.store.DesktopStore? = null
    /** The room in view (its own store), null on the home: a capture during its session goes into it (DesktopCapture.sessionRoom). */
    val captureRoom: com.eumeter.desktop.store.DesktopStore? get() = shell.value?.let { it.front ?: it.pages.firstOrNull() }?.room?.store ?: roomsInView.lastOrNull()
    /** The rooms whose banner is on screen, newest last (RoomModeHeader): two, when one of them stands in another app. */
    val roomsInView = java.util.concurrent.CopyOnWriteArrayList<com.eumeter.desktop.store.DesktopStore>()

    // ── EUMETER'S OWN TABS IN OTHER FAMILY APPS (docs/SHARED_TABS.md §31) ──
    /** What eumeter's windows share, while the record is open. */
    val shell = androidx.compose.runtime.mutableStateOf<com.eumeter.desktop.ui.Shell?>(null)
    /** eumeter's own window is to be seen. Not while its only tabs stand in other apps, nor when it was started for one of them (`--wait`). */
    val windowWanted = androidx.compose.runtime.mutableStateOf(true)
    val owner: com.eumeter.look.desk.OwnerTabs by lazy {
        com.eumeter.look.desk.OwnerTabs(EuApps.EUMETER.name,
            lentOut = { item -> everLent = true; shell.value?.let { sh -> sh.wsOf(item.id)?.let(sh.takeOut) } },
            home = { item, _ -> shell.value?.let { sh -> sh.wsOf(item.id)?.let(sh.putBack) } },
            closed = { item -> shell.value?.let { sh -> sh.wsOf(item.id)?.let(sh.closedAway) } },
            pinsFile = java.io.File(com.eumeter.desk.XdgPaths.config, "eumeter/lent-pins.json"))
    }
    /** The owner, once the family's door is open: a test's lone shell has no other app to talk to. */
    private val ownerUp: com.eumeter.look.desk.OwnerTabs? get() = owner.takeIf { opened }
    @Volatile private var opened = false
    /** A tab of eumeter's has stood in another app in this run. */
    @Volatile var everLent = false
        private set
    private val lentKeys = java.util.concurrent.ConcurrentHashMap<String, com.eumeter.desktop.ui.WindowKeys>()
    /** The keys of a lent tab's window. */
    fun keysOf(id: String): com.eumeter.desktop.ui.WindowKeys = lentKeys.getOrPut(id) { com.eumeter.desktop.ui.WindowKeys() }

    /** eumeter's window, shown and in front. */
    fun comeForward() {
        java.awt.EventQueue.invokeLater { windowWanted.value = true }
        SelfWindow.raise()
    }
    fun bringHome(ws: Int) { val o = ownerUp ?: return; val id = shell.value?.uidOf(ws) ?: return; o.lent.firstOrNull { it.id == id }?.let(o::bringHome) }
    /** Ctrl+W in a tab that stands in another app: closed there and here. */
    fun closeLent(ws: Int) { val id = shell.value?.uidOf(ws) ?: return; ownerUp?.closeHere(id) }
    fun known(id: String, link: String, title: String) { ownerUp?.offer(id, link, title) }
    fun gone(id: String) { ownerUp?.forget(id) }

    private fun <T> onWindow(none: T, f: (com.eumeter.desktop.ui.Shell) -> T): T {
        val got = java.util.concurrent.CompletableFuture<T>()
        java.awt.EventQueue.invokeLater { got.complete(runCatching { shell.value?.let(f) }.getOrNull() ?: none) }
        return runCatching { got.get(3, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(none)
    }
    /** The tabs open now, each one that may be handed over (euhome's list, eubrowser's address bar). */
    private fun ownTabs(): List<com.eumeter.desk.TabLender.Tab> =
        onWindow(emptyList()) { sh -> sh.all().filter { it != sh.standIn || windowWanted.value }.map { com.eumeter.desk.TabLender.Tab(sh.uidOf(it), sh.linkOf(it), sh.titleOf(it)) } }
            .filter { owner.offer(it.id, it.link, it.title) }
    /** A tab closed in another app and wanted back there: opened again from its link. */
    private fun again(link: String, title: String): String? =
        onWindow(null) { sh -> EuLink.parse(link)?.let(sh.openFor)?.let { Triple(sh.uidOf(it), sh.linkOf(it), sh.titleOf(it)) } }
            ?.let { (id, l, t) -> id.takeIf { owner.offer(id, l, t) } }
    /** Set by the UI once it is up: asks the person, then places the link. */
    @Volatile var onPin: ((EuLink) -> Boolean)? = null
    /** Other family apps' tabs in eumeter's strip (docs/SHARED_TABS.md §13): the window's host, once it is up. */
    @Volatile var tabs: com.eumeter.look.desk.HostTabs? = null
    /** eumeter's window (the strip's guests are placed over it). */
    @Volatile var window: java.awt.Frame? = null
    /** The window's own close (Main.kt): the last tab's ✕ does exactly that (docs/SHARED_TABS.md §16). */
    @Volatile var closeWindow: () -> Unit = {}

    /** Where the person is (stage 6): set by the UI; told on `context` and in context.json. */
    @Volatile var context: com.eumeter.common.FamilyContext = com.eumeter.common.FamilyContext.NONE
        private set

    /** What the UI last said, before the clock's state is laid over it. */
    @Volatile private var asked: com.eumeter.common.FamilyContext = com.eumeter.common.FamilyContext.NONE

    init {
        // a routine's "Hide the clock" starting or ending, or the clock brought back by hand
        com.eumeter.ui.time.ClockHide.listeners += { _ -> setContext(asked) }
        // the day change moved: the family's "today" moves with it
        com.eumeter.ui.time.DayStart.listeners += { _ -> setContext(asked) }
    }

    /** The room changed (or its session, or its rules): keep it, and write $XDG_RUNTIME_DIR/eu/context.json for followers that read files. */
    fun setContext(base: com.eumeter.common.FamilyContext) {
        asked = base
        // HIDE THE CLOCK (docs/ROUTINES.md §11.4): the room's rule feeds the one clock state
        // (ui-core ClockHide); what followers hear is what holds now, a routine's step included.
        val roomAsks = base.rulesOn && base.rules.hideClock
        com.eumeter.ui.time.ClockHide.update { it.copy(roomAsks = roomAsks) }
        val at = System.currentTimeMillis()
        val hidden = com.eumeter.ui.time.ClockHide.state.hidden(at)
        val now = base.copy(
            rules = base.rules.copy(hideClock = base.rules.hideClock && hidden), hideClock = hidden && !roomAsks,
            // the other desktop family apps follow this file (eu-desk DeskClock), and end on time by themselves
            hideClockUntil = com.eumeter.ui.time.ClockHide.state.until(at),
            // the family's "today" follows eumeter's day change (eu-common FamilyDay)
            dayChangeMinute = com.eumeter.ui.time.DayStart.minuteOfDay,
        )
        if (now == context) return
        context = now
        runCatching {
            com.eumeter.common.SafeFile.writeText(
                java.io.File(com.eumeter.desk.XdgPaths.familyRuntime(), "context.json"), now.toJson().toString() + "\n", ownerOnly = true)
        }
    }

    /** The answer to one request, as the socket gives it (tests). */
    internal fun answer(req: JSONObject): JSONObject = socket.answer(req)

    private val socket = FamilySocket(
        EuApps.EUMETER.name,
        offers = listOf(
            "open", "pin", "context", com.eumeter.desk.DeskClock.OP_SHOW_CLOCK,
            com.eumeter.ui.files.core.EumeterAsks.DELETE_NOTE,
            com.eumeter.ui.files.core.EumeterAsks.DELETE_ROOM,
            com.eumeter.ui.files.core.EumeterAsks.DELETE_CABINET,
            *com.eumeter.ui.files.core.RecordAsk.OPS.toTypedArray(),
            com.eumeter.desk.DeskBackup.BACKUP,
            com.eumeter.common.FamilyTriggers.OP_WANTED, com.eumeter.common.FamilyTriggers.OP_FIRE,
            *com.eumeter.common.FamilyClock.OPS.toTypedArray(),
            com.eumeter.common.FamilyCapture.OP, com.eumeter.common.FamilyCapture.OP_SET,
            com.eumeter.desk.TabWire.OP,
        ),
    ) { op, req ->
        when (op) {
            "show" -> { comeForward(); FamilySocket.ok() }
            "status" -> FamilySocket.ok()
            // another family app's tab let go over eumeter, and the words that keep it here (eumeter hosts), and the words about its own (it lends them, docs/SHARED_TABS.md §31)
            com.eumeter.desk.TabWire.OP -> tabs?.answer(req, owner, listed = ::ownTabs, again = ::again) ?: FamilySocket.err("not now")
            // where the person is: room uid and name, session, house rules — nothing else of the record
            "context" -> FamilySocket.ok().put("context", context.toJson())
            // "Show the clock" pressed in another desktop family app (eu-desk DeskClock): the same act as the gear's
            com.eumeter.desk.DeskClock.OP_SHOW_CLOCK -> { com.eumeter.ui.time.ClockHide.showAgain(); FamilySocket.ok() }
            "open" -> {
                val link = EuLink.parse(req.optString("link"))?.takeIf { it.app == EuApps.EUMETER.name }
                    ?: return@FamilySocket FamilySocket.err("not-a-link")
                comeForward()
                // a new tab in this window, never the tab in use (FAM-9)
                openInNewTab(link)
                FamilySocket.ok()
            }
            "pin" -> {
                val link = EuLink.parse(req.optString("link")) ?: return@FamilySocket FamilySocket.err("not-a-link")
                val labelled = req.optString("label").takeIf { it.isNotBlank() }?.let { link.copy(label = it) } ?: link
                comeForward()
                if (onPin?.invoke(labelled) == true) FamilySocket.ok() else FamilySocket.err("not-ready")
            }
            com.eumeter.ui.files.core.EumeterAsks.DELETE_NOTE,
            com.eumeter.ui.files.core.EumeterAsks.DELETE_ROOM,
            com.eumeter.ui.files.core.EumeterAsks.DELETE_CABINET -> {
                val asked = com.eumeter.ui.files.core.FamilyDeleteAsk.request(op) { k -> req.optString(k).takeIf { it.isNotEmpty() } }
                    ?: return@FamilySocket FamilySocket.err("not-found")
                val h = onRecordAsk ?: return@FamilySocket FamilySocket.err("busy")
                val error = runCatching { h(with(com.eumeter.ui.files.core.FamilyDeleteAsk) { asked.asRecordAsk() }) }.getOrElse { "busy" }
                if (error == null) { comeForward(); FamilySocket.ok() } else FamilySocket.err(error)
            }
            // eufiles' record navigator (docs/EUFILES_RECORD_OPS.md §5): eumeter confirms in its own window first
            in com.eumeter.ui.files.core.RecordAsk.OPS -> {
                val asked = com.eumeter.ui.files.core.RecordAsk.request(op) { k -> req.optString(k).takeIf { it.isNotEmpty() } }
                    ?: return@FamilySocket FamilySocket.err("not-found")
                val h = onRecordAsk ?: return@FamilySocket FamilySocket.err("busy")
                val error = runCatching { h(asked) }.getOrElse { "busy" }
                if (error == null) { comeForward(); FamilySocket.ok() } else FamilySocket.err(error)
            }
            // the record folder for eusafe, as a tar written into eusafe's work folder (DeskBackup)
            com.eumeter.desk.DeskBackup.BACKUP -> {
                val folder = com.eumeter.desk.EumeterDesktop.folder()?.let { java.io.File(it) }
                    ?: return@FamilySocket FamilySocket.err("failed").put("why", "eumeter has no folder chosen yet")
                com.eumeter.desk.DeskBackup.answerBackup(req) { out -> writeRecord(folder, out) }
            }
            com.eumeter.common.FamilyTriggers.OP_WANTED, com.eumeter.common.FamilyTriggers.OP_FIRE ->
                com.eumeter.desk.DeskTriggers.answer(op, req,
                    wantedBy = { app -> routines?.let { e -> runCatching { e.wantedBy(app) }.getOrNull() }.orEmpty() },
                    run = { f -> routines?.let { e -> runCatching { e.onFamilyFire(f) }.getOrDefault(0) } ?: 0 })
            // another family app adds to the record (the phone's CaptureActivity): asked in eumeter's window first
            com.eumeter.common.FamilyCapture.OP -> {
                val app = com.eumeter.desk.DeskTriggers.callerOf(req.optString(com.eumeter.common.FamilyCapture.KEY_APP))
                    ?: return@FamilySocket FamilySocket.err("not-family")
                val store = captureStore ?: return@FamilySocket FamilySocket.err("busy")
                com.eumeter.desktop.store.DesktopCapture.answer(store, app.name, req, { FamilySocket.ok() }, { FamilySocket.err(it) })
            }
            // the same app's whole set of reminders with no question (DesktopCapture.quiet)
            com.eumeter.common.FamilyCapture.OP_SET -> {
                val app = com.eumeter.desk.DeskTriggers.callerOf(req.optString(com.eumeter.common.FamilyCapture.KEY_APP))
                    ?: return@FamilySocket FamilySocket.err("not-family")
                val store = captureStore ?: return@FamilySocket FamilySocket.err("busy")
                val reply = com.eumeter.desktop.store.DesktopCapture.quiet(store, app.name, req.optString("arg").ifBlank { null }) ?: return@FamilySocket FamilySocket.err("failed")
                FamilySocket.ok().put(com.eumeter.common.FamilyClock.KEY_JSON, reply.toJson())
            }
            // eutime: eumeter's alarms, timers and reminders (ClockDesk); "busy" until the record is open
            in com.eumeter.common.FamilyClock.OPS -> {
                val h = onClock ?: return@FamilySocket FamilySocket.err("busy")
                val json = runCatching { h(op, req.optString("arg").ifBlank { null }) }.getOrNull()
                    ?: return@FamilySocket FamilySocket.err("failed")
                FamilySocket.ok().put(com.eumeter.common.FamilyClock.KEY_JSON, json)
            }
            else -> null
        }
    }

    /**
     * The record folder as a tar (docs/EUSAFE_PROTECT.md): every file, in path
     * order, each through a small buffer — never the record in memory. Left
     * out: `eusuite/` (not eumeter's), dot-names (sync tools' own folders) and
     * the family's in-flight temp files. A restore comes back into a NEW
     * folder, written by eusafe, never over this one.
     */
    fun writeRecord(folder: java.io.File, out: java.io.OutputStream) {
        val tar = com.eumeter.common.TarOut(out)
        com.eumeter.common.EuTar.writeTree(folder, tar, skip = { p ->
            p == "eusuite/" || p.trimEnd('/').substringAfterLast('/').startsWith(".")
        })
        tar.finish()
    }

    /**
     * Opens the door. False when another eumeter already runs here — it has
     * been asked to come forward, and this copy should leave.
     */
    fun start(): Boolean {
        if (socket.start()) { opened = true; owner; return true }
        if (SelfWindow.secondCopyAllowed) return true
        val link = startLink
        if (link != null) {
            // "Edit in eumeter" while eumeter already runs: that one opens it.
            startLink = null
            FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", "open").put("link", link.format()))
        }
        FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", "show"))
        return false
    }

    /**
     * `--link=eu://eumeter/…` on the command line (eufiles' "Edit in
     * eumeter" when eumeter isn't running): opened once the UI is up, or
     * handed to the running eumeter by [start]. Only plain open links: an
     * ask to delete comes over the socket, never at start-up.
     */
    fun openAtStart(args: Array<String>) {
        val text = com.eumeter.desk.FamilyOpen.linkArg(args) ?: return
        val link = EuLink.parse(text)?.takeIf { it.app == EuApps.EUMETER.name && it.id.isNotBlank() } ?: return
        if (com.eumeter.ui.files.core.FamilyDeleteAsk.request(link) != null) return
        startLink = link
    }

    fun stop() = socket.stop()
}

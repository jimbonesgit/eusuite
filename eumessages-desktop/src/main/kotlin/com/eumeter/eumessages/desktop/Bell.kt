package com.eumeter.eumessages.desktop

import com.eumeter.common.BellBook
import com.eumeter.common.DeskBell
import com.eumeter.common.FamilyContext
import com.eumeter.common.NotifBell
import com.eumeter.common.SafeFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * EUMETER'S BELL ON A COMPUTER (docs/DESKTOP_PARITY.md #2) — the phone's
 * euhome Bell, kept here because eumessages desktop is the one family program
 * that already watches the session's notification bus ([Bus]). One owner per
 * part, as on the phone: EVERY SWITCH is eumeter's (Settings › Notifications
 * on eumeter desktop, told here with every read of the bell, kept so it acts
 * while eumeter is closed); this keeps and takes down; eumeter shows it as a
 * window. The rules are eu-common's [NotifBell], the history [BellBook].
 *
 *  1. KEEPING — off / messages (emails if the person says so) / everything.
 *     Keeping takes nothing away.
 *  2. ONLY IN THE BELL — always, or while a room that asks runs its session
 *     (eumeter desktop's `context.json`, read every few seconds: only a
 *     session this computer follows counts, eumeter decides that before it
 *     writes). A notification that may go is closed the moment the desktop
 *     names it; eumessages' own delivery is held. When it ends and anything
 *     came: ONE notification says so.
 *
 * While only in the bell holds, the desktop's do-not-disturb is on ([DndHold],
 * GNOME's show-banners; nothing changes on a desktop we can't reach), so
 * what is taken down never flashes first; put back when it ends, and after a
 * crash at the next start.
 *
 * Never taken down: calls, alarms, transfers, critical ones, anything
 * resident, a conversation the person set "always through" (eumessages'
 * conversation menu, as on the phone: [NotifBell.Through]; [Bus] tells it in
 * the facts, and eumessages' own notification of it is not held), and every
 * family program's own. The family's own are KEPT in the bell but never
 * closed, on purpose: they are eumeter's alarms and reminders, the desktop's
 * stand-in for the phone's ring, and an alarm must always show
 * (feedback "alarms must ring"; the phone's euhome never takes eumeter's
 * alarm down either: its category is "alarm").
 */
class DeskBellKeeper(
    private val home: File,
    /** Tells the person one thing (the "what came" line). */
    private val post: (String, String) -> Unit,
    private val contextFile: () -> File = { File(com.eumeter.desk.XdgPaths.familyRuntime(), "context.json") },
    private val now: () -> Long = System::currentTimeMillis,
    /** The desktop's do-not-disturb, held while only in the bell (null = left alone). */
    private val dnd: DndHold? = null,
) {
    private val lock = Any()
    private val bookFile = File(home, "bell.json")
    private val stateFile = File(home, "bell-state.json")
    private val book = BellBook().apply { load(runCatching { bookFile.readText() }.getOrNull()) }

    private var settings = NotifBell.Settings.DEFAULT
    private var alwaysSince = 0L
    private var roomOnly = false
    private var roomSince = 0L
    private var roomName = ""

    init {
        runCatching {
            val o = JSONObject(stateFile.readText())
            settings = NotifBell.Settings.parse(o.optString("settings"))
            alwaysSince = o.optLong("alwaysSince"); roomOnly = o.optBoolean("roomOnly")
            roomSince = o.optLong("roomSince"); roomName = o.optString("roomName")
        }
    }

    private fun saveState() = runCatching {
        SafeFile.writeText(stateFile, JSONObject().put("settings", settings.format()).put("alwaysSince", alwaysSince)
            .put("roomOnly", roomOnly).put("roomSince", roomSince).put("roomName", roomName).toString(), ownerOnly = true)
    }

    private fun saveBook() = runCatching { SafeFile.writeText(bookFile, book.toJson(), ownerOnly = true) }

    /** Follows eumeter's context.json every few seconds (rooms come and go while nothing is notified). */
    fun start() {
        // a do-not-disturb a crashed run left on goes back first; then held again if it should be
        dnd?.let { d ->
            runCatching { d.recover() }
            quiet()
            Runtime.getRuntime().addShutdownHook(Thread({ runCatching { d.hold(false) } }, "eumessages-dnd"))
        }
        Thread({ while (true) { runCatching { followFile() }; Thread.sleep(5000) } }, "eumessages-bell").apply { isDaemon = true }.start()
    }

    fun settings(): NotifBell.Settings = synchronized(lock) { settings }

    /** Notifications only in the bell right now. */
    fun onlyInBell(): Boolean = synchronized(lock) { NotifBell.onlyInBell(settings, roomOnly) }

    /** The desktop's do-not-disturb follows only-in-the-bell. */
    private fun quiet() { dnd?.let { d -> runCatching { d.hold(onlyInBell()) } } }

    /** We hold the desktop's do-not-disturb now (what must show goes critical). */
    fun quietHeld(): Boolean = dnd?.held() == true

    /** eumeter's switches arrived. Idempotent: only a change does anything. "Always" turned off with nothing else holding: what came is said once. */
    fun setSettings(next: NotifBell.Settings) {
        val tell: Long
        synchronized(lock) {
            if (next == settings) return
            val was = settings
            val since = alwaysSince
            settings = next
            if (next.always && !was.always) alwaysSince = now()
            saveState()
            tell = if (was.always && !next.always && !roomOnly) since else 0L
        }
        quiet()
        if (tell > 0L) afterward(tell, "")
    }

    private fun followFile() {
        val f = contextFile()
        follow(if (f.exists()) FamilyContext.parse(runCatching { f.readText() }.getOrNull()) else FamilyContext.NONE)
    }

    /** Where the person is: the room's own "only in the bell" is the consent, no second switch. */
    fun follow(ctx: FamilyContext) {
        var tell: Pair<Long, String>? = null
        synchronized(lock) {
            val want = ctx.onlyInBellNow
            if (want) roomName = ctx.roomName.orEmpty()
            if (want == roomOnly) return
            if (want) {
                roomOnly = true; roomSince = ctx.since.takeIf { it > 0 } ?: now()
            } else {
                val from = roomSince; val where = roomName
                roomOnly = false; roomName = ""
                if (!settings.always) tell = from to where
            }
            saveState()
        }
        quiet()
        tell?.let { (from, where) -> afterward(from, where) }
    }

    /**
     * A notification passed on the bus: kept as the switches say. Returns
     * (the kept item's id or null, take it down?).
     */
    fun heard(pkg: String, app: String, title: String, text: String, facts: NotifBell.Facts, family: Boolean, ref: String = ""): Pair<Long?, Boolean> =
        synchronized(lock) {
            val only = NotifBell.onlyInBell(settings, roomOnly)
            if (!NotifBell.reads(settings, only)) return null to false
            val kept = if (NotifBell.keeps(settings, only, facts)) book.add(pkg, title, text, now(), now(), app, ref)?.also { saveBook() } else null
            kept?.id to (only && !family && NotifBell.takeable(facts))
        }

    /** The kept item's way back, once known (the conversation a message landed in). */
    fun setRef(id: Long, ref: String) {
        synchronized(lock) { if (book.setRef(id, ref)) saveBook() }
    }

    fun items(from: Long = 0L): List<BellBook.Item> = synchronized(lock) { book.prune(now()); book.items(from) }

    fun since(): Long = synchronized(lock) {
        when { roomOnly -> roomSince; settings.always -> alwaysSince; else -> 0L }
    }

    private fun afterward(from: Long, where: String) {
        if (from <= 0L) return
        val came = items(from)
        if (came.isEmpty()) return
        val byApp = came.groupBy { it.app.ifBlank { it.pkg } }.entries.sortedByDescending { it.value.size }
        val lines = came.take(5).joinToString("\n") { "${it.app.ifBlank { it.pkg }}: ${it.title.ifBlank { it.text }}" } +
            (if (came.size > 5) "\nand ${came.size - 5} more, in eumeter's bell" else "")
        runCatching { post(BellBook.afterwardTitle(came.size, where), byApp.take(4).joinToString(" · ") { (a, l) -> if (l.size > 1) "$a ${l.size}" else a } + "\n" + lines) }
    }

    /**
     * eumeter desktop's asks ([DeskBell]). [listening]/[trouble] = whether the
     * bus is heard; [open] opens one item where it came from.
     */
    fun answer(op: String, req: JSONObject, listening: Boolean, trouble: String, open: (BellBook.Item) -> Boolean): JSONObject? = when (op) {
        DeskBell.OP_BELL -> {
            req.optString(DeskBell.KEY_SETTINGS).takeIf { it.isNotBlank() }?.let { setSettings(NotifBell.Settings.parse(it)) }
            val json = synchronized(lock) {
                JSONObject().put("onlyInBell", NotifBell.onlyInBell(settings, roomOnly)).put("since", since())
                    .put("room", if (roomOnly) roomName else "").put("listening", listening).put("trouble", trouble)
                    .put("items", JSONArray().apply { items().forEach { put(it.json()) } })
            }
            com.eumeter.desk.FamilySocket.ok().put(DeskBell.KEY_JSON, json.toString())
        }
        DeskBell.OP_SETTINGS -> { setSettings(NotifBell.Settings.parse(req.optString(DeskBell.KEY_SETTINGS))); com.eumeter.desk.FamilySocket.ok() }
        DeskBell.OP_CLEAR -> { synchronized(lock) { book.clear(); saveBook() }; com.eumeter.desk.FamilySocket.ok() }
        DeskBell.OP_OPEN -> {
            val item = synchronized(lock) { book.get(req.optLong("id")) }
            if (item == null) com.eumeter.desk.FamilySocket.err("not-found")
            else {
                synchronized(lock) { book.remove(listOf(item.id)); saveBook() }
                if (runCatching { open(item) }.getOrDefault(false)) com.eumeter.desk.FamilySocket.ok() else com.eumeter.desk.FamilySocket.err("not-found")
            }
        }
        else -> null
    }

    companion object {
        val OPS = listOf(DeskBell.OP_BELL, DeskBell.OP_SETTINGS, DeskBell.OP_CLEAR, DeskBell.OP_OPEN)
    }
}

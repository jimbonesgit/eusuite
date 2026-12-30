package com.eumeter.desktop.store

import com.eumeter.common.FamilyCapture
import com.eumeter.common.SafeFile
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * ANOTHER FAMILY APP ADDS TO THE RECORD, on this computer (docs/DESKTOP_PARITY.md
 * #3; the phone's CaptureActivity): `capture` on eumeter's family socket
 * (eu-common [FamilyCapture]). It changes the record, so the person decides:
 * the first time an app asks, eumeter shows what and where in its window and
 * asks, with "let it add without asking" per app; that consent is this
 * computer's (never synced) and listed under Settings › Family, where it is
 * turned off. The socket can't name its caller, so the app is the one the
 * request names, and it must be a family desktop program other than eumeter.
 *
 *  - entry: a length of time into a DURATION metric (the metric it names, or
 *    one chosen in the ask; a new one, in the main record, if asked). ROOMS
 *    FOLLOW THE PHONE'S RULE (LogMetricEntryUseCase): while the room in view
 *    runs the person's own session, its metrics are offered too, and an entry
 *    into one goes into THAT ROOM'S record (the room's own store, stamped with
 *    the session), never the main record; an entry into a general metric is
 *    general recording. Decided at the write, from the room in view then
 *    ([com.eumeter.desktop.FamilyDoor.captureRoom]): a session that ended
 *    meanwhile takes its room's metrics with it;
 *  - reminder: appended to a reminders tile, read fresh at the write; a new
 *    tile on the home if asked;
 *  - an app's whole set of reminders (eu-common FamilyCapture.ReminderSet;
 *    eucalendar's events that have one): what the app handed on this computer
 *    before and no longer names goes, unasked; one the person made or changed
 *    never does. What is new is added as a single reminder is.
 */
object DesktopCapture {
    private val file get() = File(Prefs.dir, "family-capture.json")
    const val ENTRIES = " · entries"

    // ── consent (this computer's) ────────────────────────────────────────

    private fun load(): JSONObject = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
    private fun save(o: JSONObject) { runCatching { SafeFile.writeText(file, o.toString(), ownerOnly = true) } }

    private val _allowed = MutableStateFlow(allowedNow())
    /** "eutime · entries" → "*", "eumessages" → a reminders tile's uid: what may be added without asking. */
    val allowed: StateFlow<Map<String, String>> get() = _allowed
    private fun allowedNow(): Map<String, String> = load().let { o -> o.keys().asSequence().associateWith { o.optString(it) } }

    // A consent given under an app's former name (euclock, now eutime) still stands: read under every name it had.
    fun entriesAllowed(app: String): Boolean = load().let { o -> com.eumeter.common.EuApps.everNamed(app).any { o.has(it + ENTRIES) } }
    fun allowEntries(app: String) { save(load().put(app + ENTRIES, "*")); _allowed.value = allowedNow() }
    fun reminderTarget(app: String): String? = load().let { o -> com.eumeter.common.EuApps.everNamed(app).firstNotNullOfOrNull { o.optString(it).ifBlank { null } } }
    fun allowReminders(app: String, metricUid: String) { save(load().put(app, metricUid)); _allowed.value = allowedNow() }
    fun revoke(key: String) { save(load().apply { remove(key) }); _allowed.value = allowedNow() }

    // ── what can be added into ───────────────────────────────────────────

    private fun general(store: DesktopStore, type: String): List<JSONObject> =
        store.rows(T.METRICS).filter { it.isLive && !it.optBoolean("isArchived") && it.optString("inputType") == type && it.optString("roomUid").isBlank() }
            .sortedBy { it.optLong("createdAt") }

    fun durationMetrics(store: DesktopStore) = general(store, "DURATION")
    fun reminderTiles(store: DesktopStore) = general(store, "REMINDER")

    /**
     * The room a live entry goes to now: [room] (the room in view), while the
     * person's own session runs there — the phone's activeRoom + MySessions.
     * Null = general recording.
     */
    fun sessionRoom(room: DesktopStore?): DesktopStore? =
        room?.takeIf { it.roomMode && runCatching { Ops.activeSession(it) }.getOrNull() != null }

    /** A session room's own DURATION metrics (everything in a room's store is the room's). */
    fun roomDurationMetrics(room: DesktopStore?): List<JSONObject> =
        sessionRoom(room)?.rows(T.METRICS)?.filter { it.isLive && !it.optBoolean("isArchived") && it.optString("inputType") == "DURATION" }
            ?.sortedBy { it.optLong("createdAt") }.orEmpty()

    /** What the room is called, for the ask. */
    fun roomName(room: DesktopStore?): String =
        room?.rows(T.ROOMS)?.firstOrNull { it.isLive }?.optString("name")?.ifBlank { null } ?: "the room"

    // ── writing ──────────────────────────────────────────────────────────

    /**
     * An entry into [metricUid] — ONE THE PERSON ALREADY HAS. A null uid
     * writes nothing: until 2026-11-22 it made a new DURATION metric named
     * after the entry ("Stopwatch"), the line the ask offered; Jim had it
     * removed ("yes"). A metric of [room]'s (while its
     * session runs) is written into the ROOM'S store; a general one into
     * [store], the main record. A named metric found in neither (a room
     * whose session ended) writes nothing. Returns (uid, name).
     */
    fun addEntry(store: DesktopStore, e: FamilyCapture.Entry, metricUid: String?, room: DesktopStore? = null): Pair<String, String>? {
        if (store.roomMode) return null
        val inRoom = metricUid?.let { u -> roomDurationMetrics(room).firstOrNull { it.optString("uid") == u } }
        val target = if (inRoom != null) room!! else store
        val metric = inRoom
            ?: metricUid?.let { u -> durationMetrics(store).firstOrNull { it.optString("uid") == u } }
            ?: return null
        // the room's store stamps the person's session (Ops.stampSession), as any live entry in the room
        Ops.logEntry(target, metric, valueInt = e.secs, note = e.note, timestamp = e.at)
        return metric.optString("uid") to metric.optString("name")
    }

    /** Appended to [metricUid]'s reminders (read fresh), or to a new reminders tile on the home when null. Returns its name. */
    fun addReminder(store: DesktopStore, r: FamilyCapture.Reminder, metricUid: String?): String? = addReminders(store, listOf(FamilyCapture.reminderItem(r)), metricUid)

    fun addReminders(store: DesktopStore, items: List<JSONObject>, metricUid: String?): String? {
        if (store.roomMode) return null
        val metric = metricUid?.let { u -> reminderTiles(store).firstOrNull { it.optString("uid") == u } }
            ?: Ops.createMetric(store, Ops.freeMetricName(store, "Reminders"), "REMINDER").also { m ->
                store.editRow(T.METRICS, m.optString("uid")) { put("config", "{\"reminders\":[]}") }
                PanelOps.addPanelForMetric(store, m.optString("uid"), m.optLong("id"))
            }
        val uid = metric.optString("uid")
        val fresh = store.row(T.METRICS, uid) ?: return null
        val config = FamilyCapture.ReminderSet.added(fresh.optString("config").ifBlank { "{}" }, items)
        store.editRow(T.METRICS, uid) { put("config", config) }
        return fresh.optString("name")
    }

    /** What each app handed as a set on this computer (FamilyCapture.ReminderSet.change): only those are its own to take back. */
    private val handedFile get() = File(Prefs.dir, "family-handed.json")

    private fun keepHanded(app: String, list: String, folder: String) {
        val kept = runCatching { JSONObject(handedFile.readText()) }.getOrDefault(JSONObject())
        runCatching { SafeFile.writeText(handedFile, kept.put(app, list).put("in-$app", folder).toString(), ownerOnly = true) }
    }

    /** What is still [add] (nothing once it was written), whether to [ask] about it, and what to keep after a "Not now". */
    class Taken(val add: List<JSONObject>, val ask: Boolean, val refused: String, val reminded: Set<String>)

    /**
     * [set] in the place of what [app] handed on this computer before. What is new goes in through [write]; with
     * none it comes back, to be asked about. Null: it could not be written.
     */
    @Synchronized fun takeSet(store: DesktopStore, app: String, set: FamilyCapture.ReminderSet, byHand: String? = null, write: ((List<JSONObject>) -> Boolean)? = null): Taken? {
        val kept = runCatching { JSONObject(handedFile.readText()) }.getOrDefault(JSONObject())
        return store.atomically {
            val tiles = reminderTiles(store).associate { t -> t.optString("uid") to t.optString("config").ifBlank { null } }
            val folder = store.folder.absolutePath; val was = kept.optString("in-$app")
            // another record since, with none of it (an older copy opened): all is handed anew
            val before = kept.optString(app).ifBlank { null }.takeUnless { was.isNotBlank() && was != folder && tiles.values.none { it?.contains("eu://$app/") == true } }
            val c = FamilyCapture.ReminderSet.change(app, set, tiles, before, byHand = byHand)
            for ((uid, config) in c.configs) store.editRow(T.METRICS, uid) { put("config", config) }
            val written = write != null && (c.add.isEmpty() || write(c.add))
            keepHanded(app, if (written) c.all else c.handed, folder)
            if (write != null && !written) null
            else Taken(if (written) emptyList() else c.add, c.ask && !written, c.refused, FamilyCapture.ReminderSet.reminded(app, reminderTiles(store).map { it.optString("config") }))
        }
    }

    private fun into(store: DesktopStore, app: String): ((List<JSONObject>) -> Boolean)? =
        reminderTarget(app)?.takeIf { t -> reminderTiles(store).any { it.optString("uid") == t } }?.let { t -> { items -> addReminders(store, items, t) != null } }

    /** [FamilyCapture.OP_SET]: the set taken with no question; a question about an earlier set that has nothing to ask any more goes. */
    fun quiet(store: DesktopStore, app: String, arg: String?): FamilyCapture.SetReply? {
        val o = runCatching { JSONObject(arg ?: return null) }.getOrNull() ?: return null
        val set = FamilyCapture.ReminderSet.parse(app, o.optString(FamilyCapture.KEY_ITEMS)) ?: return null
        if (store.roomMode) return null
        val t = takeSet(store, app, set, o.optString(FamilyCapture.KEY_NOW).ifBlank { null }, into(store, app)) ?: return null
        if (!t.ask) _asks.value.filter { it.app == app && it.set != null }.forEach { done(it, JSONObject().put("ok", false)) }
        return FamilyCapture.SetReply(t.reminded, t.ask)
    }

    /** "Not now" to [a]: a set's reminders are not asked about again until one is set or changed. */
    fun notNow(store: DesktopStore, a: Ask, reply: JSONObject) {
        a.refused?.let { keepHanded(a.app, it, store.folder.absolutePath) }
        done(a, reply)
    }

    // ── asks waiting for the person ──────────────────────────────────────

    /** One ask on screen; [answer] completes the caller's reply. */
    /** [room] = the room in view when it was asked (its metrics are offered while its session runs). */
    class Ask(val app: String, val entry: FamilyCapture.Entry?, val reminder: FamilyCapture.Reminder?, val room: DesktopStore? = null,
              /** The new reminders of an app's [set], still to add (the rest of it is in place already). */
              val add: List<JSONObject> = emptyList(), val set: FamilyCapture.ReminderSet? = null,
              /** What to keep when the answer is "Not now" ([notNow]), and the one event asked for by hand. */
              val refused: String? = null, val byHand: String? = null) {
        val answer = CompletableFuture<JSONObject>()
    }

    private val _asks = MutableStateFlow<List<Ask>>(emptyList())
    val asks: StateFlow<List<Ask>> get() = _asks

    fun done(a: Ask, reply: JSONObject) {
        a.answer.complete(reply)
        synchronized(this) { _asks.value = _asks.value - a }
    }

    /**
     * The door's answer to `capture` from [app] (already vetted as a family
     * desktop program). Added at once when the person allowed it; otherwise
     * asked in eumeter's window, the reply waiting up to [FamilyCapture.ASK_WAIT_MS].
     * Blocking: on the socket's own thread.
     */
    fun answer(
        store: DesktopStore, app: String, req: JSONObject, ok: () -> JSONObject, err: (String) -> JSONObject,
        room: DesktopStore? = com.eumeter.desktop.FamilyDoor.captureRoom,
    ): JSONObject {
        val isSet = req.optString(FamilyCapture.KEY_KIND) == FamilyCapture.KIND_SET
        val entry = if (isSet) null else FamilyCapture.Entry.parse(req)
        val reminder = if (entry == null && !isSet) FamilyCapture.Reminder.parse(req) else null
        val set = if (isSet) FamilyCapture.ReminderSet.parse(app, req.optString(FamilyCapture.KEY_ITEMS)) else null
        if (entry == null && reminder == null && set == null) return err("malformed")
        if (store.roomMode) return err("busy")
        // an app's whole set: what it took back is gone now; with nothing new there is nothing to ask
        val byHand = req.optString(FamilyCapture.KEY_NOW).ifBlank { null }
        val taken = set?.let { s ->
            // a question about an earlier set is answered by this one
            _asks.value.filter { it.app == app && it.set != null }.forEach { done(it, err("declined")) }
            takeSet(store, app, s, byHand, into(store, app)) ?: return err("failed")
        }
        val add = taken?.add
        if (add != null && add.isEmpty()) return ok()
        if (entry != null && entry.metricUid != null && entriesAllowed(app) &&
            (roomDurationMetrics(room) + durationMetrics(store)).any { it.optString("uid") == entry.metricUid }
        ) {
            val (uid, name) = addEntry(store, entry, entry.metricUid, room) ?: return err("failed")
            return ok().put(FamilyCapture.KEY_METRIC, uid).put(FamilyCapture.KEY_METRIC_NAME, name)
        }
        if (reminder != null) reminderTarget(app)?.takeIf { t -> reminderTiles(store).any { it.optString("uid") == t } }?.let { t ->
            val name = addReminder(store, reminder, t) ?: return err("failed")
            return ok().put(FamilyCapture.KEY_METRIC, t).put(FamilyCapture.KEY_METRIC_NAME, name)
        }
        val ask = Ask(app, entry, reminder, room, add.orEmpty(), set, taken?.refused, byHand)
        synchronized(this) { _asks.value = _asks.value + ask }
        com.eumeter.desk.SelfWindow.raise()
        return runCatching { ask.answer.get(FamilyCapture.ASK_WAIT_MS, TimeUnit.MILLISECONDS) }
            .getOrElse { synchronized(this) { _asks.value = _asks.value - ask }; err("declined") }
    }
}

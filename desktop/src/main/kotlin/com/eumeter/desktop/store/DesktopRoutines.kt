package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.common.FamilyTriggers
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.strOrNull
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineChoice
import com.eumeter.ui.routine.RoutineRecent
import com.eumeter.ui.routine.RoutineStep
import com.eumeter.ui.routine.RoutineSurveyChoice
import com.eumeter.ui.routine.RoutineTrigger
import com.eumeter.ui.routine.RoutineValues
import com.eumeter.ui.routine.Routines
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * ROUTINES ON THIS COMPUTER (docs/ROUTINES.md; docs/DESKTOP_PARITY.md #1).
 *
 * A routine is record data: one row of the record's `settings` table
 * (uid = key = "routine:<uid>", value = its JSON — ui-core routine/Routine.kt),
 * merged by stamp like every settings row. So this store keeps nothing of
 * its own: it reads and writes those rows in the MAIN record (never a room
 * store — routines are general, §5.3). Kept per computer, never synced: the
 * Recent list (what a routine recorded here, for Undo) and the engine's
 * "handled through" mark and firing ledger.
 */
object DesktopRoutines {
    private val recentFile get() = File(Prefs.dir, "routine-recent.json")

    fun routines(store: DesktopStore): List<Routine> =
        store.rows(RecordSettings.TABLE).mapNotNull { Routines.routineOfRow(it) }
            .sortedWith(compareBy({ it.createdAt }, { it.uid }))

    fun get(store: DesktopStore, uid: String): Routine? = routines(store).firstOrNull { it.uid == uid }

    /** Saved as the person made it here: a fresh stamp, so it wins over older copies anywhere. */
    fun save(store: DesktopStore, r: Routine): Routine? {
        if (store.roomMode) return null
        val stamp = SyncStamp.now()
        val saved = r.copy(updatedAt = stamp)
        val key = Routines.keyOf(r.uid)
        val value = Routines.toJson(saved)
        if (store.rows(RecordSettings.TABLE).any { it.optString("uid") == key }) {
            store.editRow(RecordSettings.TABLE, key) { put("key", key); put("value", value); remove("deletedAt") }
        } else {
            store.newRow(RecordSettings.TABLE) { put("uid", key); put("key", key); put("value", value) }
        }
        return saved
    }

    /** Deleted here: a tombstone that travels (the value kept), so no device keeps or revives it. */
    fun delete(store: DesktopStore, uid: String) {
        if (store.roomMode) return
        val key = Routines.keyOf(uid)
        if (store.rows(RecordSettings.TABLE).any { it.optString("uid") == key && it.isLive }) store.tombstone(RecordSettings.TABLE, key)
    }

    /** A new routine: at 17:00 every day (the phone's default). */
    fun newRoutine(): Routine {
        val now = System.currentTimeMillis()
        return Routine(uid = SyncStamp.newUid(), name = "", trigger = RoutineTrigger.Time(17, 0), createdAt = now, updatedAt = now)
    }

    // ── Rooms, as a routine sees them (§11.3) ────────────────────────────

    /**
     * The main record's rooms for a routine's editor: which room's session
     * calls a routine (its house rules) and "a session is running in …".
     * In the order rooms LIVE (ui-core roomsInDoorOrder over the doors on
     * the main home; a room inside a room comes after it), never A–Z.
     */
    fun rooms(store: DesktopStore): List<com.eumeter.ui.routine.RoutineRoom> {
        if (store.roomMode) return emptyList()
        val rows = store.rows(T.ROOMS).filter { it.isLive && !it.optBoolean("isArchived") && it.strOrNull("uid") != null }
        val doors = RoomDoors.spotsIn(RoomDoors.mainLayout(store), null, RoomDoors.roomUidById(store))
        return com.eumeter.ui.room.roomsInDoorOrder(
            rooms = rows,
            keyOf = { it.optString("uid") },
            parentOf = { it.strOrNull("parentRoomUid") },
            nameOf = { it.optString("name").ifBlank { "Room" } },
            doors = doors,
        ).map { (row, title) ->
            val config = row.strOrNull("config")
            val rules = com.eumeter.common.HouseRules.of(config)
            com.eumeter.ui.routine.RoutineRoom(
                uid = row.optString("uid"), name = title,
                usesSessions = runCatching { JSONObject(config ?: "{}").optBoolean("requireSession", true) }.getOrDefault(true),
                startRoutines = rules.startRoutines, endRoutines = rules.endRoutines,
            )
        }
    }

    /**
     * A room's session start or end also calls [routineUid] ([on]), or no longer does:
     * written into the room's own house rules as its settings write it
     * (HouseRules.into keeps every other rule and key).
     */
    fun setRoomCall(store: DesktopStore, roomUid: String, start: Boolean, routineUid: String, on: Boolean) {
        if (store.roomMode) return
        val row = store.row(T.ROOMS, roomUid)?.takeIf { it.isLive } ?: return
        val config = row.strOrNull("config")
        val rules = com.eumeter.common.HouseRules.of(config)
        fun changed(l: List<String>) = if (on) l + routineUid else l - routineUid
        val next = if (start) rules.withStart(changed(rules.startRoutines)) else rules.withEnd(changed(rules.endRoutines))
        if (next != rules) store.editRow(T.ROOMS, roomUid) { put("config", com.eumeter.common.HouseRules.into(config, next)) }
    }

    // ── What a routine can point at: the general record only ─────────────

    fun typeOf(row: JSONObject): PanelInputType =
        runCatching { PanelInputType.valueOf(row.optString("inputType").uppercase()) }.getOrDefault(PanelInputType.STRING)

    private fun nameOf(row: JSONObject): String =
        row.optString("name").ifBlank { typeOf(row).displayName }

    /** The live, unarchived general metric [uid] names, or null. */
    fun generalMetric(store: DesktopStore, uid: String?): JSONObject? {
        if (uid.isNullOrBlank() || store.roomMode) return null
        return store.row(T.METRICS, uid)?.takeIf { it.isLive && !it.optBoolean("isArchived") && it.strOrNull("roomUid") == null }
    }

    /**
     * Every general metric a routine can use, in the order they LIVE (never
     * alphabetical) — the phone's RoutineCatalog.choices over this computer's
     * layout: home's tiles page by page, row by row, column by column,
     * compound tiles' insides in their order; then each general cabinet's
     * tiles the same way; then whatever has no tile, oldest first.
     */
    fun choices(store: DesktopStore): List<RoutineChoice> {
        val metrics = store.rows(T.METRICS)
            .filter { it.isLive && !it.optBoolean("isArchived") && it.strOrNull("roomUid") == null }
            .associateBy { it.optString("uid") }
        val drawers = store.rows(T.DRAWERS).filter { it.isLive }
        val drawerByUid = drawers.associateBy { it.optString("uid") }
        val layout = store.ownLayout() ?: store.otherLayouts().maxByOrNull { it.optLong("updatedAt") }
        val panels = layout?.optJSONArray("panels")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        val links = layout?.optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
            .groupBy { it.optLong("panelId") }
        val kids = panels.filter { it.lngOrNull("parentPanelId") != null }.groupBy { it.optLong("parentPanelId") }
        val out = LinkedHashMap<String, RoutineChoice>()
        val skip = setOf(PanelInputType.SPACER, PanelInputType.WIDGET, PanelInputType.ROOM)

        fun take(uid: String, place: String) {
            if (uid in out) return
            val m = metrics[uid] ?: return
            val type = typeOf(m)
            if (type in skip) return
            out[uid] = RoutineChoice(uid, nameOf(m), type, place)
        }
        fun walk(p: JSONObject, place: String, depth: Int = 0) {
            if (depth > 12) return
            links[p.optLong("id")].orEmpty().sortedBy { it.optInt("position") }.forEach { take(it.optString("metricUid"), place) }
            kids[p.optLong("id")].orEmpty().sortedBy { it.optInt("positionInParent") }.forEach { walk(it, place, depth + 1) }
        }
        val tops = panels.filter { it.lngOrNull("parentPanelId") == null && it.strOrNull("roomUid") == null && it.lngOrNull("roomId") == null }
        tops.filter { it.strOrNull("drawerUid") == null }
            .sortedWith(compareBy({ it.optInt("gridPage") }, { it.optInt("gridRow") }, { it.optInt("gridCol") }))
            .forEach { walk(it, "Home · page ${it.optInt("gridPage") + 1}") }
        fun roomOfCabinet(uid: String): String? {
            var cur = drawerByUid[uid]; var hops = 0
            while (cur != null && hops++ < 32) {
                cur.strOrNull("roomUid")?.let { return it }
                cur = cur.strOrNull("parentUid")?.let { drawerByUid[it] }
            }
            return null
        }
        tops.filter { it.strOrNull("drawerUid") != null }
            .filter { drawerByUid.containsKey(it.optString("drawerUid")) && roomOfCabinet(it.optString("drawerUid")) == null }
            .sortedWith(compareBy(
                { drawerByUid[it.optString("drawerUid")]?.optLong("createdAt") ?: Long.MAX_VALUE }, { it.optString("drawerUid") },
                { it.optInt("gridPage") }, { it.optInt("gridRow") }, { it.optInt("gridCol") },
            ))
            .forEach { walk(it, CabinetOps.placeOf(it.optString("drawerUid"), drawers)) }
        metrics.values.sortedWith(compareBy({ it.optLong("createdAt") }, { it.optLong("id") })).forEach { take(it.optString("uid"), "No tile") }
        return out.values.toList()
    }

    fun surveys(store: DesktopStore): List<RoutineSurveyChoice> =
        store.rows(T.SURVEYS).filter { it.isLive && !it.optBoolean("isArchived") }
            .sortedBy { it.optLong("createdAt") }
            .map { RoutineSurveyChoice(it.optString("uid"), it.optString("title").ifBlank { "Survey" }) }

    fun survey(store: DesktopStore, uid: String?): JSONObject? =
        uid?.takeIf { it.isNotBlank() }?.let { store.row(T.SURVEYS, it) }?.takeIf { it.isLive }

    // ── Recent (this computer only) ──────────────────────────────────────

    private val _recent = MutableStateFlow(loadRecent())
    val recent: StateFlow<List<RoutineRecent>> get() = _recent

    private fun loadRecent(): List<RoutineRecent> = runCatching {
        val a = JSONArray(recentFile.readText())
        (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { o -> RoutineRecent(o.optString("routine"), o.optString("entry"), o.optString("metric"), o.optString("what"), o.optLong("at")) }
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun addRecent(item: RoutineRecent) {
        val list = (listOf(item) + _recent.value.filter { it.entryUid != item.entryUid })
            .groupBy { it.routineUid }.values.flatMap { it.take(20) }
            .sortedByDescending { it.at }
        _recent.value = list
        runCatching {
            com.eumeter.common.SafeFile.writeText(recentFile, JSONArray().apply {
                list.forEach { put(JSONObject().put("routine", it.routineUid).put("entry", it.entryUid).put("metric", it.metricName).put("what", it.what).put("at", it.at)) }
            }.toString(), ownerOnly = true)
        }
    }

    fun entryLive(store: DesktopStore, uid: String): Boolean = store.row(T.ENTRIES, uid)?.isLive == true

    fun undo(store: DesktopStore, entryUid: String) {
        if (entryLive(store, entryUid)) store.tombstone(T.ENTRIES, entryUid)
    }

    // ── Asks waiting for the person ──────────────────────────────────────

    /** One Ask a routine made here: answered in eumeter's window ([com.eumeter.desktop.ui.RoutineAskHost]). */
    data class Ask(
        val id: String,
        val routineName: String,
        val metricUid: String? = null,
        val surveyUid: String? = null,
        val what: String,
    )

    private val _asks = MutableStateFlow<List<Ask>>(emptyList())
    val asks: StateFlow<List<Ask>> get() = _asks

    fun ask(a: Ask) { synchronized(this) { if (_asks.value.none { it.id == a.id }) _asks.value = _asks.value + a } }
    fun answered(id: String) { synchronized(this) { _asks.value = _asks.value.filter { it.id != id } } }
}

/**
 * THINGS THAT HAPPENED IN EUMETER HERE which a routine may be started by
 * (docs/ROUTINES.md §11.1, R3): the phone's RoutineEvents. Told by the paths
 * where they happen ([Ops.logEntry], [DesktopTimers.settleDue], the reminder
 * manager's Done), each with the store it happened in: only the main
 * record's start a routine. [tell] never throws; the listener decides at
 * once whether anything is wanted and does its work on a thread of its own.
 */
object DesktopRoutineEvents {
    sealed class Event {
        abstract val store: DesktopStore
        /** The timer, the reminders' list, or the metric recorded into. */
        abstract val metricUid: String
        /** The countdown of the timer [metricUid] reached zero at [endAt]. */
        data class TimerEnded(override val store: DesktopStore, override val metricUid: String, val endAt: Long) : Event()
        /** A reminder kept in [metricUid] was marked done at [at]; [entryUid] is its completion row. */
        data class ReminderDone(override val store: DesktopStore, override val metricUid: String, val entryUid: String, val at: Long) : Event()
        /** The entry [entryUid] of [metricUid] was written just now, dated [at]. */
        data class Recorded(override val store: DesktopStore, override val metricUid: String, val entryUid: String, val at: Long, val isBackfill: Boolean) : Event()
    }

    @Volatile var listener: ((Event) -> Unit)? = null

    fun tell(event: Event) {
        runCatching { listener?.invoke(event) }
    }
}

/**
 * FIRES ROUTINES on this computer — the phone's RoutineEngine with the
 * desktop's means (docs/ROUTINES.md §5):
 *
 *  - TIME: [tick] runs every 30 s while eumeter is open; every slot since the
 *    last look fires (none older than 30 minutes: a laptop waking does not
 *    replay the evening), with the same derived entry uids as the phone, so
 *    both devices firing one slot record one row.
 *  - ALARM: alarms are answered on the phone (the desktop shows one quiet
 *    notification and records nothing, Reminders.kt), so "when an alarm is
 *    turned off" fires on the phone only.
 *  - FAMILY: a desktop family app fires over eumeter's socket
 *    (eu-desk DeskTriggers, vetted there) → [onFamilyFire].
 *  - EUMETER'S OWN EVENTS (R3): a timer's countdown ending, a reminder
 *    marked done, an entry recorded on this computer → [onEvent], each its
 *    own slot. An entry a routine itself records may start routines too,
 *    inside the same firing and under its guard
 *    (Routines.startedByRecordIn): never the one that wrote it.
 *
 * Record steps write through [Ops.logEntry] with the derived uid (never into
 * a room: this is the main record's store). Ask steps post a notification and
 * wait in eumeter's window ([DesktopRoutines.asks]). Nothing destroys.
 */
class DesktopRoutineEngine(
    private val store: DesktopStore,
    private val notify: (String, String) -> Unit = { title, body -> DesktopNotifs.post(title, body, "appointment-soon") },
    private val stateFile: File = File(Prefs.dir, "routine-engine.json"),
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    /** Uids of the rooms with a session running (looked at only when a condition asks); null = can't say. */
    private val runningRooms: () -> Set<String>? = { runCatching { SessionsHere.runningByRoom(store).keys }.getOrNull() },
    /** When the person's day turns, minutes after midnight: the record's day-change setting (04:00 unless set). */
    private val dayChangeMinute: () -> Int = {
        com.eumeter.common.FamilyDay.minuteOf(RecordSettings.dayChangeTime(store)) ?: com.eumeter.common.FamilyDay.DEFAULT_MINUTE
    },
) {
    private val ledger = FamilyTriggers.Ledger()
    private var handled = 0L
    /** The sessions this computer followed at the last look (ui-core RoomCalls), and whether it has looked since it started. */
    private var sessions: Map<String, com.eumeter.ui.routine.RoomCalls.Live> = emptyMap()
    private var sessionsLooked = false

    init {
        runCatching {
            val o = JSONObject(stateFile.readText())
            handled = o.optLong("handled", 0L)
            ledger.load(o.optJSONObject("ledger")?.toString())
            sessions = com.eumeter.ui.routine.RoomCalls.decode(o.optJSONObject("sessions")?.toString())
            // HIDE THE CLOCK (§11.4): a step still running when eumeter was closed holds on
            val until = o.optLong("clockUntil", 0L)
            if (until > now()) com.eumeter.ui.time.ClockHide.update(now()) { it.copy(routineUntil = maxOf(it.routineUntil, until)) }
        }
    }

    private fun persist() {
        runCatching {
            com.eumeter.common.SafeFile.writeText(stateFile,
                JSONObject().put("handled", handled).put("ledger", JSONObject(ledger.toJson()))
                    .put("sessions", JSONObject(com.eumeter.ui.routine.RoomCalls.encode(sessions)))
                    .put("clockUntil", com.eumeter.ui.time.ClockHide.state.routineUntil).toString(), ownerOnly = true)
        }
    }

    /**
     * A ROOM CALLS A ROUTINE (§11.3): [live] = the running sessions this
     * computer follows. What their rooms call runs through [fire], like the
     * phone's; the routine is a general one, on and still here.
     */
    @Synchronized
    fun onSessions(live: List<com.eumeter.ui.routine.RoomCalls.Live>, rulesOf: (String) -> com.eumeter.common.HouseRules) {
        if (store.roomMode) return
        val t = now()
        val calls = com.eumeter.ui.routine.RoomCalls.calls(sessions, firstLook = !sessionsLooked, now = live, rulesOf = rulesOf, at = t, lateMs = FamilyTriggers.LATE_LIMIT_MS)
        sessionsLooked = true
        val next = com.eumeter.ui.routine.RoomCalls.remember(live)
        if (next != sessions) { sessions = next; persist() }
        for (c in calls) {
            val r = DesktopRoutines.get(store, c.routineUid)?.takeIf { it.enabled && it.isGeneral } ?: continue
            val date = Instant.ofEpochMilli(c.at).atZone(zone()).toLocalDate()
            runCatching { fire(r, c.at, date, c.slot) }
        }
    }

    /** HIDE THE CLOCK: until the step's end; a later end wins, and a new run hides again after a by-hand "show". */
    private fun hideClock(step: RoutineStep.HideClock, at: Long) {
        val end = Routines.hideClockEnd(step, at, zone()) ?: return
        if (end <= now()) return
        com.eumeter.ui.time.ClockHide.update(now()) { it.copy(routineUntil = maxOf(it.routineUntil, end), shownByHand = false) }
        persist()
    }

    private fun live(): List<Routine> = if (store.roomMode) emptyList() else DesktopRoutines.routines(store)

    /** The clock's look: every time slot since the last one fires. */
    @Synchronized
    fun tick() {
        val t = now()
        // a "Hide the clock" that has run out ends here (looked at every 30 s)
        com.eumeter.ui.time.ClockHide.settle(t)
        if (handled <= 0L) { handled = t; persist(); return }   // the first look here: nothing before now is owed
        val from = maxOf(minOf(handled, t), t - FamilyTriggers.LATE_LIMIT_MS)
        val z = zone()
        for (r in live().filter { it.enabled && it.isGeneral }) {
            // An edit means "from now on": slots before it are not owed.
            Routines.timeSlots(r, from, t, z).filter { it.at > r.updatedAt }
                .forEach { slot -> runCatching { fire(r, slot.at, slot.date, slot.label) } }
        }
        handled = t
        persist()
    }

    /**
     * RUN NOW (Jim, 2026-11-21): [routine]'s steps at once, through [fire] —
     * the path a scheduled slot takes — under a by-hand slot
     * (Routines.handSlotLabel), so each press records its own rows. The
     * schedule and the "handled through" mark are not touched. A routine
     * kept in a room, or a room store, never runs here (§5.3).
     */
    @Synchronized
    fun runNow(routine: Routine) {
        if (store.roomMode || !routine.isGeneral) return
        val t = now()
        val date = Instant.ofEpochMilli(t).atZone(zone()).toLocalDate()
        runCatching { fire(routine, t, date, Routines.handSlotLabel(t), byHand = true) }
    }

    /** What [app]'s triggers routines use here (answered to that app alone). */
    fun wantedBy(app: String): List<FamilyTriggers.Want> = Routines.wantsOf(live(), app)

    /** A vetted firing from a desktop family app; returns how many routines it runs. */
    @Synchronized
    fun onFamilyFire(f: FamilyTriggers.Fire): Int {
        val matching = Routines.routinesFor(live(), f)
        if (matching.isEmpty()) return 0
        if (!ledger.first(FamilyTriggers.ledgerKey(f), now())) return 0
        persist()
        val date = Instant.ofEpochMilli(f.at).atZone(zone()).toLocalDate()
        val slot = FamilyTriggers.slotLabel(f)
        matching.forEach { r -> runCatching { fire(r, f.at, date, slot) } }
        return matching.size
    }

    /** Could [e] start anything here? Cheap, for the teller's thread: most entries start nothing. */
    fun wanted(e: DesktopRoutineEvents.Event): Boolean {
        if (e.store !== store || store.roomMode) return false
        // a routine's own row is followed inside its firing ([record]), where its callers are known
        if (e is DesktopRoutineEvents.Event.Recorded && (e.isBackfill || SyncStamp.isRoutineUid(e.entryUid))) return false
        return live().any { r ->
            when (e) {
                is DesktopRoutineEvents.Event.TimerEnded -> Routines.startedByTimer(r, e.metricUid)
                is DesktopRoutineEvents.Event.ReminderDone -> Routines.startedByReminder(r, e.metricUid)
                is DesktopRoutineEvents.Event.Recorded -> Routines.wantsRecord(r, e.metricUid)
            }
        }
    }

    /**
     * DID THIS ENTRY CROSS A LEVEL (H7, Routines.crossed)? The metric's
     * facts without the entry and with it, read once and only when some
     * routine watches a level of this metric.
     */
    private fun crossJudge(all: List<Routine>, metricUid: String, entryUid: String, at: Long): (RoutineTrigger.Crossed) -> Boolean {
        if (!Routines.asksLevel(all, metricUid)) return { false }
        val facts = runCatching {
            val (start, end) = com.eumeter.ui.routine.Conditions.dayOf(at, zone(), dayChangeMinute())
            val rows = store.entriesOf(metricUid)
            val row = store.row(T.METRICS, metricUid)
            fun fact(l: List<JSONObject>) = com.eumeter.ui.routine.MetricFact.of(l.map(::factEntry), start, end,
                row?.strOrNull("config") ?: "{}", row?.optString("inputType"), at)
            // the entry itself first: among rows of one instant (a routine's rows carry its firing's) it is the newest
            val (own, rest) = rows.partition { it.optString("uid") == entryUid }
            fact(rest) to fact(own + rest)
        }.getOrNull() ?: return { false }
        return { t -> Routines.crossed(t, facts.first, facts.second) }
    }

    private fun factEntry(e: JSONObject) = com.eumeter.ui.routine.MetricFact.Entry(
        e.optLong("timestamp"),
        if (e.has("valueNumeric") && !e.isNull("valueNumeric")) e.optDouble("valueNumeric") else null,
        e.lngOrNull("valueInt"),
        if (e.has("valueBool") && !e.isNull("valueBool")) e.optBoolean("valueBool") else null,
        e.optBoolean("isReset"), e.optBoolean("isSummary"),
    )

    /** The room this computer is in (its uid; null = none), and whether it has been told since it started. */
    private var roomNow: String? = null
    private var roomLooked = false

    /**
     * A ROOM ENTERED OR LEFT (H7): [roomUid] is the room open in eumeter's
     * window now (null = none). The first telling is where it already was:
     * nothing starts. After that each change is a walk (Routines.roomWalks),
     * and the routines it starts run through [fire], in the main record.
     * Returns how many it started.
     */
    @Synchronized
    fun onRoom(roomUid: String?): Int {
        if (store.roomMode) return 0
        val was = roomNow
        val first = !roomLooked
        roomNow = roomUid?.takeIf { it.isNotBlank() }
        roomLooked = true
        if (first) return 0
        val t = now()
        val date = Instant.ofEpochMilli(t).atZone(zone()).toLocalDate()
        var n = 0
        for (w in Routines.roomWalks(was, roomNow)) {
            live().filter { Routines.startedByRoom(it, w.roomUid, w.enter) }.forEach { r ->
                n++
                runCatching { fire(r, t, date, Routines.roomWalkSlotLabel(w.roomUid, t, w.enter)) }
            }
        }
        return n
    }

    /**
     * A timer ended, a reminder was marked done, something was recorded on
     * this computer (R3), as the phone's RoutineEngine.onEvent: only what is
     * in the general record starts a routine, and nothing long past.
     * Returns how many routines it started.
     */
    @Synchronized
    fun onEvent(e: DesktopRoutineEvents.Event): Int {
        if (!wanted(e)) return 0
        val t = now()
        val metric = DesktopRoutines.generalMetric(store, e.metricUid) ?: return 0
        val type = DesktopRoutines.typeOf(metric)
        val z = zone()
        fun dateOf(at: Long) = Instant.ofEpochMilli(at).atZone(z).toLocalDate()
        val started = when (e) {
            is DesktopRoutineEvents.Event.TimerEnded -> {
                if (type != PanelInputType.TIMER || t - e.endAt > FamilyTriggers.LATE_LIMIT_MS) return 0
                live().filter { Routines.startedByTimer(it, e.metricUid) }
                    .onEach { r -> runCatching { fire(r, e.endAt, dateOf(e.endAt), Routines.timerSlotLabel(e.metricUid, e.endAt)) } }
            }
            is DesktopRoutineEvents.Event.ReminderDone -> {
                if (type != PanelInputType.REMINDER) return 0
                live().filter { Routines.startedByReminder(it, e.metricUid) }
                    .onEach { r -> runCatching { fire(r, e.at, dateOf(e.at), Routines.reminderSlotLabel(e.entryUid)) } }
            }
            is DesktopRoutineEvents.Event.Recorded -> {
                if (!Routines.recordable(type) || !Routines.recordFires(e.isBackfill, e.at, t)) return 0
                val all = live()
                Routines.startedByRecordIn(all, e.metricUid, emptyList(), crossJudge(all, e.metricUid, e.entryUid, e.at))
                    .onEach { r ->
                        runCatching {
                            fire(r, e.at, dateOf(e.at), Routines.recordSlotLabel(e.entryUid), startedBy = e.metricUid, byAny = Routines.startedOnlyByAny(r, e.metricUid))
                        }
                    }
            }
        }
        return started.size
    }

    /**
     * One firing, as the phone's RoutineEngine.fire: "Only if" judged once
     * at the firing's instant (not TRUE = nothing runs, nothing is
     * recorded), [byHand] runs regardless, and a routine another one runs
     * ([chain] = its callers) is judged like any other firing. [startedBy]:
     * the metric whose being recorded began this firing (R3), so an Ask for
     * that very metric is skipped (Routines.askSkipped); [byAny]: it began
     * only because anything recorded starts its routine, so every Ask in
     * it is skipped.
     */
    private fun fire(
        routine: Routine, at: Long, date: LocalDate, slot: String, byHand: Boolean = false,
        chain: List<String> = emptyList(), startedBy: String? = null, byAny: Boolean = false,
    ) {
        if (!byHand && routine.onlyIf != null && !com.eumeter.ui.routine.Conditions.holds(routine.onlyIf, facts(routine, at))) return
        com.eumeter.ui.routine.RoutineRuns.mark(routine.uid, now())
        val here = chain + routine.uid
        for (step in routine.steps) when (step) {
            // RUN ANOTHER ROUTINE (§11.1): on, general, still here; never one already running in this firing, never too deep.
            is RoutineStep.Run -> runCatching {
                if (Routines.mayRun(here, step.routineUid)) DesktopRoutines.get(store, step.routineUid)?.takeIf { it.enabled && it.isGeneral }
                    ?.let { fire(it, at, date, slot, byHand = false, chain = here, startedBy = startedBy, byAny = byAny) }
            }
            is RoutineStep.Record -> runCatching { record(routine, step, at, date, slot, here) }
            is RoutineStep.Ask -> runCatching { if (!Routines.askSkipped(step, startedBy, byAny)) ask(routine, step, slot) }
            // Blocking apps is the phone's, through euhome (docs/ROUTINES.md §8): kept here, skipped.
            is RoutineStep.BlockApps -> Unit
            is RoutineStep.HideClock -> runCatching { hideClock(step, at) }
            is RoutineStep.Unknown -> Unit
        }
    }

    /** The facts [r]'s "Only if" is judged from: the main record and the clock at [at] (the phone's RoutineEngine.facts). */
    private fun facts(r: Routine, at: Long): com.eumeter.ui.routine.ConditionFacts {
        val z = zone()
        // "today" is the person's own day (eu-common FamilyDay), not midnight's
        val dayChange = dayChangeMinute()
        val (start, end) = com.eumeter.ui.routine.Conditions.dayOf(at, z, dayChange)
        val metrics = HashMap<String, com.eumeter.ui.routine.MetricFact>()
        for (uid in com.eumeter.ui.routine.Conditions.metricUids(r.onlyIf)) {
            val row = DesktopRoutines.generalMetric(store, uid) ?: continue
            metrics[uid] = com.eumeter.ui.routine.MetricFact.of(
                store.entriesOf(uid).map { e ->
                    com.eumeter.ui.routine.MetricFact.Entry(
                        e.optLong("timestamp"),
                        if (e.has("valueNumeric") && !e.isNull("valueNumeric")) e.optDouble("valueNumeric") else null,
                        e.lngOrNull("valueInt"),
                        if (e.has("valueBool") && !e.isNull("valueBool")) e.optBoolean("valueBool") else null,
                        e.optBoolean("isReset"), e.optBoolean("isSummary"),
                    )
                }, start, end,
                row.strOrNull("config") ?: "{}", row.optString("inputType"), at,
            )
        }
        return com.eumeter.ui.routine.ConditionFacts(
            at = at, zone = z, selfUid = r.uid,
            runningRooms = if (com.eumeter.ui.routine.Conditions.asksSessions(r.onlyIf)) runningRooms() else emptySet(),
            metrics = metrics,
            lastRun = { com.eumeter.ui.routine.RoutineRuns.lastRun(it) },
            clockHidden = com.eumeter.ui.time.ClockHide.state.hidden(now()),
            dayChangeMinute = dayChange,
            // "has run today" also from what a routine RECORDED today, on any device
            ranInRecord = com.eumeter.ui.routine.Conditions.ranUids(r.onlyIf).map { it ?: r.uid }
                .filter { uid -> (if (uid == r.uid) r else DesktopRoutines.get(store, uid))?.let { ranInRecord(it, start, end) } == true }.toSet(),
        )
    }

    /** Does the record hold a row [r]'s firing wrote in [start, end), from any device? (Routines.firedInRecord) */
    private fun ranInRecord(r: Routine, start: Long, end: Long): Boolean = runCatching {
        val rows = Routines.recordMetrics(r).filter { DesktopRoutines.generalMetric(store, it) != null }.associateWith { uid ->
            store.entriesOf(uid).filter { it.optLong("timestamp") in start until end }
                .map { Routines.FiredRow(it.optString("uid"), it.strOrNull("note"), it.optLong("timestamp")) }
        }
        Routines.firedInRecord(r, rows, start, end, zone())
    }.getOrDefault(false)

    /** Does [r]'s "Only if" hold right now? Null when it has none. For what is SAID about it; never stored. */
    @Synchronized
    fun conditionHolds(r: Routine): Boolean? =
        r.onlyIf?.let { runCatching { com.eumeter.ui.routine.Conditions.holds(it, facts(r, now())) }.getOrNull() }

    /** "Not run today: condition not met", or null (Routines.notRunNote). */
    fun notRunNote(r: Routine): String? {
        if (r.onlyIf == null || store.roomMode) return null
        val dayChange = dayChangeMinute()
        val (start, end) = com.eumeter.ui.routine.Conditions.dayOf(now(), zone(), dayChange)
        return Routines.notRunNote(
            r, com.eumeter.ui.routine.RoutineRuns.lastRun(r.uid), conditionHolds(r), now(), zone(),
            dayChangeMinute = dayChange, ranInRecord = ranInRecord(r, start, end),
        )
    }

    private fun record(routine: Routine, step: RoutineStep.Record, at: Long, date: LocalDate, slot: String, chain: List<String> = listOf(routine.uid)) {
        val metric = DesktopRoutines.generalMetric(store, step.metricUid) ?: return
        val uid = SyncStamp.routineFireUid(routine.uid, step.id, slot)
        if (store.row(T.ENTRIES, uid) != null) return   // written here or elsewhere, or undone: never again
        val metricUid = metric.optString("uid")
        val v = kotlinx.coroutines.runBlocking {
            RoutineValues.valueFor(step, DesktopRoutines.typeOf(metric), metric.strOrNull("config"), routine, at, date, zone()) {
                store.entriesOf(metricUid)
                    .filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
                    .maxByOrNull { it.optLong("timestamp") }
                    ?.let { e -> if (e.has("valueNumeric") && !e.isNull("valueNumeric")) e.optDouble("valueNumeric") else e.lngOrNull("valueInt")?.toDouble() }
            }
        } ?: return
        Ops.logEntry(
            store, metric,
            valueNumeric = v.numeric, valueInt = v.int, valueBool = v.bool, valueText = v.text,
            note = Routines.NOTE_MARK + routine.name.ifBlank { "Routine" },
            timestamp = at,
            uid = uid,
        )
        DesktopRoutines.addRecent(RoutineRecent(routine.uid, uid, metric.optString("name").ifBlank { "Metric" }, v.describe, now()))
        // WHAT A ROUTINE RECORDS MAY START ROUTINES (R3), here, inside this
        // firing, where its callers are known: never one already running in
        // it (so never this one again), never too deep. The row was written
        // once (the check above), so this is reached once per firing.
        if (Routines.recordable(DesktopRoutines.typeOf(metric))) {
            val all = live()
            Routines.startedByRecordIn(all, metricUid, chain, crossJudge(all, metricUid, uid, at)).forEach { r ->
                runCatching { fire(r, at, date, Routines.recordSlotLabel(uid), chain = chain, startedBy = metricUid, byAny = Routines.startedOnlyByAny(r, metricUid)) }
            }
        }
    }

    private fun ask(routine: Routine, step: RoutineStep.Ask, slot: String) {
        val title = routine.name.ifBlank { "Routine" }
        val what = DesktopRoutines.survey(store, step.surveyUid)?.optString("title")?.ifBlank { null }
            ?: DesktopRoutines.generalMetric(store, step.metricUid)?.let { it.optString("name").ifBlank { DesktopRoutines.typeOf(it).displayName } }
            ?: return
        val id = "ask:" + routine.uid + ":" + step.id + ":" + slot
        DesktopRoutines.ask(DesktopRoutines.Ask(id, title, step.metricUid, step.surveyUid, what))
        runCatching { notify("$title: $what", "Open eumeter to answer") }
    }
}

package com.eumeter.euclock.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.common.FamilyClock
import com.eumeter.desk.FamilySocket
import com.eumeter.euclock.Clocks
import com.eumeter.euclock.EumeterView
import com.eumeter.euclock.core.OwnAlarm
import com.eumeter.euclock.core.OwnBook
import com.eumeter.euclock.core.OwnTimer
import com.eumeter.euclock.ownListing
import com.eumeter.euclock.withOwnLeftovers
import com.eumeter.euclock.holds
import com.eumeter.ui.time.ClockConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

/**
 * EVERYTHING THAT WILL RING, on the desktop ([Clocks], the phone's Ringing):
 *
 *  - eumeter desktop running — its alarms, timers and reminders, read and
 *    changed over its family socket (`$XDG_RUNTIME_DIR/eu/eumeter.sock`,
 *    FamilyClock ops answered by eumeter's ClockDesk). eumeter's own engine
 *    notifies for them (its ReminderTicker and DesktopTimers: on the
 *    desktop an alarm is one notification, the phone rings); eutime
 *    notifies for nothing of eumeter's. Its own plain alarms are handed
 *    over to eumeter, as on the phone.
 *  - eumeter not running — eutime's own plain alarms and timers, in the
 *    phone's file format (own.json): each RINGS ([DeskRing]) and is one
 *    notification, while eutime runs. Never a second engine beside eumeter's.
 */
class DeskClocks(private val scope: CoroutineScope, private val prefs: DeskPrefs,
                 /** The ring's sound output; null = this computer's (a test hands in its own). */
                 player: ((ShortArray, () -> Boolean) -> Unit)? = null) : Clocks {

    private val _eumeter = MutableStateFlow<Boolean?>(null)
    override val eumeter: StateFlow<Boolean?> = _eumeter
    private val _listing = MutableStateFlow<FamilyClock.Listing?>(null)
    override val listing: StateFlow<FamilyClock.Listing?> = _listing

    private val _own = MutableStateFlow(OwnBook.parse(DeskFiles.read("own.json")))
    val own: StateFlow<OwnBook> = _own

    @Synchronized
    private fun change(f: (OwnBook) -> OwnBook) {
        val next = f(_own.value)
        if (next == _own.value) return
        DeskFiles.write("own.json", next.toJson())
        _own.value = next
    }

    private val _records = MutableStateFlow(false)
    override val records: StateFlow<Boolean> = _records

    // ── eutime's own kept timers (eumeter not running): core/TimerShelf, own-timers.json ──

    @Volatile private var shelf = com.eumeter.euclock.core.TimerShelf.parse(DeskFiles.read(com.eumeter.euclock.core.TimerShelf.FILE))

    @Synchronized
    private fun keepShelf(next: List<com.eumeter.euclock.core.TimerDef>) {
        if (next == shelf) return
        DeskFiles.write(com.eumeter.euclock.core.TimerShelf.FILE, com.eumeter.euclock.core.TimerShelf.write(next))
        shelf = next
    }

    /** eumeter is here: each kept timer becomes one of its TIMER metrics, its place on the grid moving to the new uid. */
    @Synchronized   // one at a time (the engine's look and a screen's refresh run side by side): each timer is made once in eumeter
    private fun handOverShelf() {
        if (shelf.isEmpty()) return
        var layout = com.eumeter.ui.filesmanager.FolderLayout.decode(DeskFiles.read("layout-timers.txt"))
        // one kept on the grid by a one-tap start (TimerDef.here) stays eutime's own: never handed over
        for (d in com.eumeter.euclock.core.TimerShelf.toHandOver(shelf) { _own.value.timer(it) != null }) {
            val uid = FamilyClock.parseOk(call(FamilyClock.OP_EDIT, com.eumeter.euclock.core.TimerShelf.handOver(d).toJson()))?.takeIf { it.ok }?.uid ?: continue
            layout[d.id]?.let { c -> layout = LinkedHashMap(layout).apply { remove(d.id); put(uid, c) } }
            keepShelf(shelf.filter { it.id != d.id })
        }
        DeskFiles.write("layout-timers.txt", com.eumeter.ui.filesmanager.FolderLayout.encode(layout).orEmpty())
    }

    override suspend fun metrics(): List<FamilyClock.MetricChoice>? = withContext(Dispatchers.IO) {
        FamilyClock.MetricChoice.parseList(call(FamilyClock.OP_METRICS, FamilyClock.MetricsAsk().toJson()))
    }

    /** eumeter desktop's own add chooser (eu://eumeter/metric/new?do=new): the person makes the metric there. Nothing is made from here. */
    override suspend fun openNewMetric(): Boolean = withContext(Dispatchers.IO) {
        val link = EuLink(EuApps.EUMETER.name, "metric", "new", null, mapOf("do" to "new"))
        FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", "open").put("link", link.format()))?.optBoolean("ok") == true
    }

    // "Put on home": eumeter's family socket takes the pin and asks there, as for eufiles. Offered while eumeter runs.
    // ONE WAY on a computer (the phone has two when eumeter isn't its home app): eumeter's home is the only home here.
    override fun homeWays(): List<String> = if (com.eumeter.desk.XdgPaths.socket(EuApps.EUMETER.name).exists()) listOf("Put on home") else emptyList()
    override suspend fun putOnHome(link: EuLink, label: String, way: String): String? = withContext(Dispatchers.IO) {
        val ok = FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", "pin").put("link", link.format()).put("label", label), 3_000)?.optBoolean("ok") == true
        if (ok) null else "eumeter isn't running. Open it, then try again."
    }

    private fun ask(op: String, arg: String): FamilyClock.Ok? =
        FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", op).put("arg", arg), 4_000)
            ?.let { FamilyClock.parseOk(it.optString(FamilyClock.KEY_JSON).ifBlank { null }) }

    /** One finished run into its stopwatch's metric (`clock-entry` on eumeter desktop's socket; sent again, it changes its entry); blocking. */
    fun entry(o: com.eumeter.euclock.core.Outgoing): com.eumeter.euclock.core.WatchKeeper.Sent =
        com.eumeter.euclock.core.RunEntry.sent(ask(FamilyClock.OP_ENTRY, FamilyClock.entryJson(com.eumeter.euclock.core.RunEntry.of(o))), o)

    /** One entry eutime wrote, taken out of eumeter (a run deleted or moved here); blocking. */
    fun removeEntry(entryUid: String): com.eumeter.euclock.core.WatchKeeper.Sent =
        com.eumeter.euclock.core.RunEntry.removed(ask(FamilyClock.OP_ENTRY_DELETE, FamilyClock.entryDeleteJson(entryUid)))

    private fun offers(): List<String> =
        FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", "hello"), 800)
            ?.optJSONArray("offers")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()

    // ── eumeter's door ────────────────────────────────────────────────────

    private fun call(op: String, arg: String): String? =
        FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", op).put("arg", arg), 4_000)
            ?.takeIf { it.optBoolean("ok") }?.optString(FamilyClock.KEY_JSON)?.ifBlank { null }


    /**
     * Asks eumeter to open one of its links (its own editor, its reminder
     * manager, its data page: the phone's `do=edit` / `do=reminders` / none).
     * False when it isn't running.
     */
    fun openInEumeter(uid: String, label: String?, view: EumeterView): Boolean {
        val act = when (view) { EumeterView.EDIT -> "edit"; EumeterView.REMINDERS -> "reminders"; EumeterView.DATA -> null }
        val link = EuLink(EuApps.EUMETER.name, "metric", uid, label, act?.let { mapOf("do" to it) } ?: emptyMap())
        return FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", "open").put("link", link.format())) != null
    }

    fun answers(from: Long, to: Long): List<FamilyClock.Answer> =
        if (_eumeter.value == true) FamilyClock.Answer.parseList(call(FamilyClock.OP_ANSWERS, FamilyClock.window(from, to))) else emptyList()

    override suspend fun refresh(fresh: Boolean): Unit = withContext(Dispatchers.IO) {
        val offered = runCatching { offers() }.getOrDefault(emptyList())
        val here = FamilyClock.OP_LIST in offered
        _eumeter.value = here
        // the door as it is now (number metrics, a run's tags, entries eutime can change and take out): an older one is never sent a run
        _records.value = FamilyClock.OP_ENTRY_DELETE in offered
        _reads = FamilyClock.OP_ROW in offered
        val now = System.currentTimeMillis()
        // hand over first, so what eumeter takes is listed once; a countdown started once is never eumeter's and stays in view
        if (here) { handOver(); runCatching { handOverShelf() } }
        _listing.value = if (here) withOwnLeftovers(FamilyClock.Listing.parse(call(FamilyClock.OP_LIST, FamilyClock.window(now, now + Clocks.DAY_MS))) ?: _listing.value, _own.value, now, shelf)
            else ownListing(_own.value, now, shelf)
        if (_records.value) onRecords()
    }

    /** Told when eumeter takes stopwatch runs again: the queued ones go (Main hands in DeskStore's flush). */
    @Volatile var onRecords: () -> Unit = {}

    /** A countdown of eutime's own ended linked to a metric: its run, to send there (Main hands in DeskStore's keeper and flush). */
    @Volatile var onRun: (com.eumeter.euclock.core.RunRow, com.eumeter.euclock.core.Tie) -> Unit = { _, _ -> }

    @Volatile private var _reads = false
    override val reads: Boolean get() = _reads
    override suspend fun entries(metricUid: String, before: Long?): FamilyClock.EntryPage? = withContext(Dispatchers.IO) {
        FamilyClock.EntryPage.parse(call(FamilyClock.OP_ENTRIES, FamilyClock.EntriesAsk(metricUid, before).toJson()))
    }
    override suspend fun rowAct(act: FamilyClock.RowAct): Boolean = withContext(Dispatchers.IO) { ask(FamilyClock.OP_ROW, act.toJson())?.ok == true }

    /** A timer's link: eumeter's own `timerLink` for one of its timers (through the door), the run's own for a countdown of ours. */
    override suspend fun link(item: FamilyClock.Item, tie: com.eumeter.euclock.core.Tie?): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(item.uid))
            ask(FamilyClock.OP_EDIT, FamilyClock.Edit(uid = item.uid, kind = FamilyClock.Kind.TIMER, link = tie?.metricUid.orEmpty(), linkUnit = tie?.unit?.ifBlank { null }).toJson())?.ok == true
        else {
            val run = shelf.firstOrNull { it.id == item.uid }?.runId ?: item.uid
            change { b -> b.timer(run)?.let { b.put(it.copy(tie = tie)) } ?: b }
            _own.value.timer(run) != null
        }
        refresh(); ok
    }

    /** The timer runs of this computer as clock-use rows (own-events.csv, the phone's file): what the Data page counts. */
    private val _events = MutableStateFlow(com.eumeter.euclock.core.OwnEvents.parse(DeskFiles.read(EVENTS_FILE)))
    val events: StateFlow<List<com.eumeter.common.UseRows.Row>> = _events

    /** An own countdown ended: written down as a run, gone from the book, and — [record], and linked — its run on its way into its metric. */
    private fun endTimer(id: String, record: Boolean, at: Long = System.currentTimeMillis()) {
        val t = _own.value.timer(id) ?: return
        com.eumeter.euclock.core.ClockRows.ofTimer(t.name, t.run, at)?.let { row ->
            synchronized(_events) {
                val all = _events.value + row
                DeskFiles.write(EVENTS_FILE, com.eumeter.euclock.core.OwnEvents.write(all)); _events.value = all
            }
        }
        change { it.dropTimer(id) }
        if (record && t.tie != null) runCatching {
            t.runRow(at, java.util.TimeZone.getDefault().getOffset(t.run.startedAt) / 60_000)?.let { onRun(it, t.tie) }
        }
    }

    override fun isOwn(uid: String?): Boolean = isEumeter() && (_own.value.holds(uid) || shelf.any { it.id == uid })

    /**
     * eumeter is here: eutime's own alarms go to it (the phone's hand-over).
     * A COUNTDOWN IS NOT HANDED OVER (until 2026-11-22 a running one became a
     * "Quick timer" metric in eumeter's record): it stays eutime's own.
     */
    private fun handOver() = synchronized(handingOver) {
        // one hand-over at a time, each alarm read again when its turn comes: the engine's look and a screen's
        // refresh, side by side, each made the alarm in eumeter, and it was there twice (2026-12-13)
        _own.value.alarms.map { it.id }.forEach { id ->
            val b = _own.value
            val i = b.alarms.indexOfFirst { it.id == id }
            if (i < 0) return@forEach
            val ok = FamilyClock.parseOk(call(FamilyClock.OP_EDIT, b.handOver()[i].toJson()))?.ok == true
            if (ok) change { it.dropAlarm(id) }
        }
    }

    private val handingOver = Any()

    private fun isEumeter() = _eumeter.value == true

    override suspend fun save(e: FamilyClock.Edit): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(e.uid)) FamilyClock.parseOk(call(FamilyClock.OP_EDIT, e.toJson()))?.ok == true
        else if (e.kind == FamilyClock.Kind.TIMER) {
            keepShelf(com.eumeter.euclock.core.TimerShelf.edited(shelf, e) { UUID.randomUUID().toString() }.first); true
        } else {
            if (e.kind != FamilyClock.Kind.ALARM) return@withContext false
            // an own alarm IS an eumeter alarm config: the same patch as eumeter's (ui-core ClockConfig)
            val old = e.uid?.let { _own.value.alarm(it) }
            val base = old ?: OwnAlarm(UUID.randomUUID().toString())
            change { it.put(base.copy(name = e.name ?: base.name, config = ClockConfig.applyEdit(base.config, e))) }
            true
        }
        refresh(); ok
    }

    override suspend fun arm(uid: String, on: Boolean, index: Int?): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(uid)) FamilyClock.parseOk(call(FamilyClock.OP_ARM, FamilyClock.Arm(uid, on, index).toJson()))?.ok == true
            else { change { b -> b.alarm(uid)?.let { b.put(it.withArmed(on)) } ?: b }; true }
        refresh(); ok
    }

    override fun reminders(act: FamilyClock.RemindersAct): FamilyClock.RemindersPage? = FamilyClock.RemindersPage.parse(call(FamilyClock.OP_REMINDERS, act.toJson()))

    override suspend fun delete(item: FamilyClock.Item): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(item.uid)) FamilyClock.parseOk(call(FamilyClock.OP_DELETE, JSONObject().put("uid", item.uid).toString()))?.ok == true
            else {
                if (item.kind == FamilyClock.Kind.TIMER) {
                    val run = com.eumeter.euclock.core.TimerShelf.runOf(shelf, item.uid) ?: item.uid
                    change { it.dropTimer(run) }
                    keepShelf(shelf.filter { it.id != item.uid })
                } else change { it.dropAlarm(item.uid) }
                true
            }
        // a deleted timer's place on the grid goes with it (the grid keeps the places of tiles missing for a moment)
        if (ok && item.kind == FamilyClock.Kind.TIMER) runCatching {
            val layout = com.eumeter.ui.filesmanager.FolderLayout.decode(DeskFiles.read("layout-timers.txt"))
            if (item.uid in layout) DeskFiles.write("layout-timers.txt", com.eumeter.ui.filesmanager.FolderLayout.encode(layout - item.uid).orEmpty())
        }
        refresh(); ok
    }

    // QUICK ("Start once") IS ALWAYS EUTIME'S OWN, eumeter running or not: it makes nothing in eumeter's record (Jim, 2026-11-22)
    override suspend fun timer(act: FamilyClock.Act, uid: String?, secs: Long?, name: String?): Boolean = withContext(Dispatchers.IO) {
        timerAct(act, uid, secs, name)
    }

    /** A timer kept on eutime's grid as eutime's own (eumeter running or not). */
    override suspend fun keepOnGrid(secs: Long, name: String?): String? = withContext(Dispatchers.IO) {
        if (secs <= 0) return@withContext null
        val id = UUID.randomUUID().toString()
        runCatching { keepShelf(com.eumeter.euclock.core.TimerShelf.keptHere(shelf, secs, name, id)) }.getOrElse { return@withContext null }
        refresh(); id
    }

    private suspend fun timerAct(act: FamilyClock.Act, uid: String?, secs: Long?, name: String?): Boolean {
        val ok = if (!com.eumeter.euclock.ownTimerAct(act, isEumeter(), isOwn(uid))) FamilyClock.parseOk(call(FamilyClock.OP_TIMER, FamilyClock.TimerAct(act, uid, secs, name).toJson()))?.ok == true else {
            val now = System.currentTimeMillis()
            // a kept timer's acts go to its run; a one-off's id is its run
            val def = shelf.firstOrNull { it.id == uid }
            val run = def?.runId ?: uid
            fun begin(s: Long, n: String): String = UUID.randomUUID().toString().also { id -> change { it.put(OwnTimer(id, n, FamilyClock.Run(now, s * 1000L))) } }
            when (act) {
                FamilyClock.Act.QUICK -> secs?.let { begin(it, name.orEmpty()) }
                FamilyClock.Act.START -> if (def != null) {
                    val id = begin(secs ?: def.secs, def.name)
                    keepShelf(shelf.map { if (it.id == def.id) it.copy(runId = id) else it })
                } else secs?.let { begin(it, name.orEmpty()) }
                FamilyClock.Act.PAUSE -> run?.let { id -> change { b -> b.timer(id)?.let { b.put(it.paused(now)) } ?: b } }
                FamilyClock.Act.RESUME -> run?.let { id -> change { b -> b.timer(id)?.let { b.put(it.resumed(now)) } ?: b } }
                FamilyClock.Act.EXTEND -> run?.let { id -> change { b -> b.timer(id)?.let { b.put(it.extended((secs ?: 60) * 1000L)) } ?: b } }
                // STOP is Record (a linked run goes into its metric); DISCARD is Reset: nothing is recorded
                FamilyClock.Act.STOP, FamilyClock.Act.DISCARD -> {
                    run?.let { id -> endTimer(id, record = act == FamilyClock.Act.STOP, at = now) }
                    if (def != null) keepShelf(shelf.map { if (it.id == def.id) it.copy(runId = null) else it })
                }
            }
            true
        }
        refresh(); return ok
    }

    // ── the own engine: a ring and one notification each, while eutime runs ──

    /** An alarm rang or a countdown ended here, at that time: the orb on eutime's tab while it is lent (§16). */
    @Volatile var onTold: (Long) -> Unit = {}

    /** The sound of an own alarm or timer that came due, and its Off (Main shows what rings). */
    val ring = DeskRing(player)

    /**
     * Looks every few seconds ([look]). With eumeter running its alarms are
     * eumeter's (handed over, gone from this book); one eumeter did not take
     * stays here and rings from here (2026-12-13). A COUNTDOWN STARTED HERE IS
     * EUTIME'S OWN IN BOTH MODES since 2026-11-22 and rings from here either
     * way. Only while eutime runs: closed, nothing rings.
     */
    fun startEngine() = scope.launch(Dispatchers.IO) {
        var last = System.currentTimeMillis()
        var looked = 0L
        while (true) {
            delay(5_000L)
            val now = System.currentTimeMillis()
            if (now - looked >= 30_000L) { runCatching { refresh() }; looked = now }
            if (look(last, now)) { if (_eumeter.value == false) _listing.value = ownListing(_own.value, now, shelf) else runCatching { refresh() } }
            last = now
        }
    }

    /**
     * What came due between [last] and [now]: an own alarm RINGS and notifies
     * once (a one-off then switches itself off, eumeter's rule); an own
     * countdown that came due rings, notifies once and is done. The ring
     * sounds whether or not notifications are shown. What came due more than
     * ten minutes ago (a laptop waking) is not rung. True when the book changed.
     */
    internal fun look(last: Long, now: Long): Boolean {
        val b = _own.value
        // WHATEVER IS STILL IN THE OWN BOOK IS OURS TO RING, eumeter running or not (the phone's rule,
        // OwnEngine.arm): what eumeter took is gone from the book, so nothing is told twice
        for (a in b.alarms) {
            val at = a.ringsIn(last, now).lastOrNull() ?: continue
            if (now - at <= STALE_MS) {
                val title = a.message.ifBlank { a.name.ifBlank { "Alarm" } }
                val line = "Alarm · ${a.times.firstOrNull()?.hhmm ?: ""}".trim()
                ring.ring(if (title == "Alarm") line else "$title · $line")
                if (prefs.notifications) DeskNotify.post(title, line)
                runCatching { onTold(at) }
            }
            if (a.oneShot) change { it.put(a.withArmed(false)) }
        }
        for (t in b.timers) {
            val due = t.run.dueAt ?: continue
            if (due > now) continue
            if (now - due <= STALE_MS) {
                ring.ring(t.name.ifBlank { "Timer" } + " · Timer done")
                if (prefs.notifications) DeskNotify.post(t.name.ifBlank { "Timer" }, "Timer done")
                runCatching { onTold(due) }
            }
            // done: a finished run, recorded where it is linked; its tile is back at rest while it rings
            change { it.put(t.finished(due)) }
            endTimer(t.id, record = true, at = due)
        }
        return b != _own.value
    }

    companion object {
        private const val STALE_MS = 10 * 60_000L
        const val EVENTS_FILE = "own-events.csv"
    }
}

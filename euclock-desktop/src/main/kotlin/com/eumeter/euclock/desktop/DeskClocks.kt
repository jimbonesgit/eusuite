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
 *    desktop an alarm is one notification, the phone rings); euclock
 *    notifies for nothing of eumeter's. Its own plain alarms are handed
 *    over to eumeter, as on the phone.
 *  - eumeter not running — euclock's own plain alarms and timers, in the
 *    phone's file format (own.json), one notification each while euclock
 *    runs. Never a second engine beside eumeter's.
 */
class DeskClocks(private val scope: CoroutineScope, private val prefs: DeskPrefs) : Clocks {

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

    // ── eumeter's door ────────────────────────────────────────────────────

    private fun call(op: String, arg: String): String? =
        FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", op).put("arg", arg), 4_000)
            ?.takeIf { it.optBoolean("ok") }?.optString(FamilyClock.KEY_JSON)?.ifBlank { null }

    private fun present(): Boolean =
        FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", "hello"), 800)
            ?.optJSONArray("offers")?.let { a -> (0 until a.length()).any { a.optString(it) == FamilyClock.OP_LIST } } == true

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
        val here = runCatching { present() }.getOrDefault(false)
        _eumeter.value = here
        val now = System.currentTimeMillis()
        // hand over first, so what eumeter takes is listed once; what it didn't take (a paused countdown) stays in view
        if (here) handOver()
        _listing.value = if (here) withOwnLeftovers(FamilyClock.Listing.parse(call(FamilyClock.OP_LIST, FamilyClock.window(now, now + Clocks.DAY_MS))) ?: _listing.value, _own.value, now)
            else ownListing(_own.value, now)
    }

    override fun isOwn(uid: String?): Boolean = isEumeter() && _own.value.holds(uid)

    /** eumeter is here: euclock's own alarms and running countdowns go to it (the phone's hand-over). */
    private fun handOver() {
        val b = _own.value
        b.alarms.forEachIndexed { i, a ->
            val ok = FamilyClock.parseOk(call(FamilyClock.OP_EDIT, b.handOver()[i].toJson()))?.ok == true
            if (ok) change { it.dropAlarm(a.id) }
        }
        val now = System.currentTimeMillis()
        b.timers.filter { it.run.finishedAt == null && !it.run.paused }.forEach { t ->
            val left = (t.run.remainingMs(now) ?: 0L) / 1000L
            if (left <= 0) return@forEach
            val ok = FamilyClock.parseOk(call(FamilyClock.OP_TIMER,
                FamilyClock.TimerAct(FamilyClock.Act.QUICK, secs = left, name = t.name.ifBlank { null }).toJson()))?.ok == true
            if (ok) change { it.dropTimer(t.id) }
        }
    }

    private fun isEumeter() = _eumeter.value == true

    override suspend fun save(e: FamilyClock.Edit): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(e.uid)) FamilyClock.parseOk(call(FamilyClock.OP_EDIT, e.toJson()))?.ok == true else {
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

    override suspend fun delete(item: FamilyClock.Item): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(item.uid)) FamilyClock.parseOk(call(FamilyClock.OP_DELETE, JSONObject().put("uid", item.uid).toString()))?.ok == true
            else { change { if (item.kind == FamilyClock.Kind.TIMER) it.dropTimer(item.uid) else it.dropAlarm(item.uid) }; true }
        refresh(); ok
    }

    override suspend fun timer(act: FamilyClock.Act, uid: String?, secs: Long?, name: String?): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(uid)) FamilyClock.parseOk(call(FamilyClock.OP_TIMER, FamilyClock.TimerAct(act, uid, secs, name).toJson()))?.ok == true else {
            val now = System.currentTimeMillis()
            when (act) {
                FamilyClock.Act.QUICK, FamilyClock.Act.START -> secs?.let { s ->
                    change { it.put(OwnTimer(UUID.randomUUID().toString(), name.orEmpty(), FamilyClock.Run(now, s * 1000L))) } }
                FamilyClock.Act.PAUSE -> uid?.let { id -> change { b -> b.timer(id)?.let { b.put(it.paused(now)) } ?: b } }
                FamilyClock.Act.RESUME -> uid?.let { id -> change { b -> b.timer(id)?.let { b.put(it.resumed(now)) } ?: b } }
                FamilyClock.Act.EXTEND -> uid?.let { id -> change { b -> b.timer(id)?.let { b.put(it.extended((secs ?: 60) * 1000L)) } ?: b } }
                FamilyClock.Act.STOP, FamilyClock.Act.DISCARD -> uid?.let { id -> change { it.dropTimer(id) } }
            }
            true
        }
        refresh(); ok
    }

    // ── the own engine: one notification each, while euclock runs, eumeter absent ──

    /**
     * Looks every few seconds. An own alarm whose ring fell since the last
     * look notifies once (a one-off then switches itself off, eumeter's
     * rule); an own countdown that came due notifies once and is done (on
     * the desktop a countdown is a notification, never a ring — eumeter
     * desktop's rule). Rings older than ten minutes (a laptop waking) are
     * not announced. With eumeter running nothing here acts.
     */
    fun startEngine() = scope.launch(Dispatchers.IO) {
        var last = System.currentTimeMillis()
        var looked = 0L
        while (true) {
            delay(5_000L)
            val now = System.currentTimeMillis()
            if (now - looked >= 30_000L) { runCatching { refresh() }; looked = now }
            if (_eumeter.value != false) { last = now; continue }
            val b = _own.value
            for (a in b.alarms) {
                val at = a.ringsIn(last, now).lastOrNull() ?: continue
                if (now - at <= STALE_MS && prefs.notifications)
                    DeskNotify.post(a.message.ifBlank { a.name.ifBlank { "Alarm" } }, "Alarm · ${a.times.firstOrNull()?.hhmm ?: ""}".trim())
                if (a.oneShot) change { it.put(a.withArmed(false)) }
            }
            for (t in b.timers) {
                val due = t.run.dueAt ?: continue
                if (due > now) continue
                if (now - due <= STALE_MS && prefs.notifications)
                    DeskNotify.post(t.name.ifBlank { "Timer" }, "Timer done")
                change { it.dropTimer(t.id) }
            }
            if (b != _own.value) _listing.value = ownListing(_own.value, now)
            last = now
        }
    }

    private companion object { const val STALE_MS = 10 * 60_000L }
}

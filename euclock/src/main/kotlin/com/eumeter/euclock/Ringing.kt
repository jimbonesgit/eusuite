package com.eumeter.euclock

import android.content.Context
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.OwnAlarm
import com.eumeter.euclock.core.OwnBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * EVERYTHING THAT WILL RING, one way for the screens to see and change it,
 * whichever engine rings it:
 *  - eumeter present — eumeter's alarms, timers and reminders, read and
 *    changed through its door ([Eumeter]); eumeter's engine rings them;
 *  - eumeter absent — euclock's own plain alarms and timers ([OwnEngine]),
 *    shown in the very same shape ([FamilyClock.Item]) so the lists and the
 *    editor are one set of screens.
 */
class Ringing private constructor(private val app: Context) {

    private val _eumeter = MutableStateFlow<Boolean?>(null)
    /** null = not known yet. */
    val eumeter: StateFlow<Boolean?> = _eumeter

    private val _listing = MutableStateFlow<FamilyClock.Listing?>(null)
    val listing: StateFlow<FamilyClock.Listing?> = _listing

    private val own get() = OwnEngine.get(app)

    /** Look again (eumeter's mode, then its listing for the next day). Off the main thread. */
    suspend fun refresh(fresh: Boolean = false) = withContext(Dispatchers.IO) {
        val here = runCatching { Eumeter.present(app, fresh) }.getOrDefault(false)
        _eumeter.value = here
        val now = System.currentTimeMillis()
        _listing.value = if (here) Eumeter.list(app, now, now + DAY_MS) ?: _listing.value
            else ownListing(own.book.value, now)
        if (here) own.handOverIfEumeter()
    }

    /** The own book read as the seam's listing (eumeter absent). */
    fun ownListing(b: OwnBook, now: Long): FamilyClock.Listing {
        val ringing = b.rings.filter { it.snoozedUntil == null }.map { it.id }.toSet()
        val alarms = b.alarms.map { itemOf(it, now, it.id in ringing) }
        val timers = b.timers.map { t ->
            FamilyClock.Item(uid = t.id, kind = FamilyClock.Kind.TIMER, name = t.name, armed = true, next = t.run.dueAt,
                rings = listOfNotNull(t.run.dueAt?.takeIf { it <= now + DAY_MS }), timerSecs = (t.run.targetMs ?: 0L) / 1000L,
                run = t.run, quick = true, ringing = t.id in ringing || t.run.finishedAt != null)
        }
        return FamilyClock.Listing(now, alarms + timers)
    }

    private fun itemOf(a: OwnAlarm, now: Long, ringing: Boolean) = FamilyClock.Item(
        uid = a.id, kind = FamilyClock.Kind.ALARM, name = a.name, armed = a.armed, next = a.nextAt(now),
        rings = a.ringsIn(now, now + DAY_MS), times = a.times,
        summary = a.times.joinToString(" · ") { FamilyClock.describe(it) }.ifBlank { "No time set" },
        message = a.message, snooze = a.snooze, ringing = ringing,
    )

    private fun isEumeter() = _eumeter.value == true

    // ── changes ───────────────────────────────────────────────────────────

    /** Create or change an alarm / timer / reminder. False when it didn't take. */
    suspend fun save(e: FamilyClock.Edit): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter()) Eumeter.edit(app, e)?.ok == true else {
            if (e.kind != FamilyClock.Kind.ALARM) return@withContext false
            val old = e.uid?.let { own.book.value.alarm(it) }
            val base = old ?: own.newAlarm(emptyList())
            own.saveAlarm(base.copy(
                name = e.name ?: base.name, times = e.times ?: base.times, message = e.message ?: base.message,
                snooze = e.snooze ?: base.snooze, armed = e.armed ?: if (old == null) true else base.armed,
            ))
            true
        }
        refresh(); ok
    }

    suspend fun arm(uid: String, on: Boolean, index: Int? = null): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter()) Eumeter.arm(app, FamilyClock.Arm(uid, on, index))?.ok == true else { own.setArmed(uid, on); true }
        refresh(); ok
    }

    suspend fun delete(item: FamilyClock.Item): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter()) Eumeter.delete(app, item.uid)?.ok == true else {
            if (item.kind == FamilyClock.Kind.TIMER) own.stopTimer(item.uid) else own.deleteAlarm(item.uid); true
        }
        refresh(); ok
    }

    /** A timer act: on one of eumeter's TIMER metrics, or on an own timer. */
    suspend fun timer(act: FamilyClock.Act, uid: String? = null, secs: Long? = null, name: String? = null): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter()) Eumeter.timer(app, FamilyClock.TimerAct(act, uid, secs, name))?.ok == true else {
            when (act) {
                FamilyClock.Act.QUICK, FamilyClock.Act.START -> secs?.let { own.startTimer(it, name.orEmpty()) }
                FamilyClock.Act.PAUSE -> uid?.let { own.pauseTimer(it) }
                FamilyClock.Act.RESUME -> uid?.let { own.resumeTimer(it) }
                FamilyClock.Act.EXTEND -> uid?.let { own.extendTimer(it, secs ?: 60) }
                FamilyClock.Act.STOP, FamilyClock.Act.DISCARD -> uid?.let { own.stopTimer(it) }
            }
            true
        }
        refresh(); ok
    }

    companion object {
        const val DAY_MS = 86_400_000L
        @Volatile private var one: Ringing? = null
        fun get(ctx: Context): Ringing = one ?: synchronized(this) { one ?: Ringing(ctx.applicationContext).also { one = it } }
    }
}

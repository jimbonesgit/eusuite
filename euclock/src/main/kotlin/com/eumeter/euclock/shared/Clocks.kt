package com.eumeter.euclock

import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.OwnAlarm
import com.eumeter.euclock.core.OwnBook
import kotlinx.coroutines.flow.StateFlow

/**
 * EVERYTHING THAT WILL RING, as the shared screens see it (Alarms, Timers,
 * the Clock tab's next ring). The phone's [Ringing] answers it (eumeter's
 * seam, or euclock's own engine); euclock-desktop's answers it over
 * eumeter's family socket, or from its own plain book. The screens in
 * shared/ never know which.
 */
interface Clocks {
    /** eumeter answers the clock ops here (null = not known yet). */
    val eumeter: StateFlow<Boolean?>
    val listing: StateFlow<FamilyClock.Listing?>

    suspend fun refresh(fresh: Boolean = false)
    /** Create or change an alarm / timer / reminder. False when it didn't take. */
    suspend fun save(e: FamilyClock.Edit): Boolean
    suspend fun arm(uid: String, on: Boolean, index: Int? = null): Boolean
    suspend fun delete(item: FamilyClock.Item): Boolean
    suspend fun timer(act: FamilyClock.Act, uid: String? = null, secs: Long? = null, name: String? = null): Boolean

    companion object {
        const val DAY_MS = 86_400_000L
    }
}

/**
 * euclock's OWN plain alarms and timers (eumeter absent) read in the seam's
 * shape, so the lists and the editor are one set of screens in both modes —
 * on the phone ([Ringing]) and the desktop alike.
 */
fun ownListing(b: OwnBook, now: Long): FamilyClock.Listing {
    val ringing = b.rings.filter { it.snoozedUntil == null }.map { it.id }.toSet()
    val alarms = b.alarms.map { ownItem(it, now, it.id in ringing) }
    val timers = b.timers.map { t ->
        FamilyClock.Item(uid = t.id, kind = FamilyClock.Kind.TIMER, name = t.name, armed = true, next = t.run.dueAt,
            rings = listOfNotNull(t.run.dueAt?.takeIf { it <= now + Clocks.DAY_MS }), timerSecs = (t.run.targetMs ?: 0L) / 1000L,
            run = t.run, quick = true, ringing = t.id in ringing || t.run.finishedAt != null, sound = t.sound)
    }
    return FamilyClock.Listing(now, alarms + timers)
}

/** An own alarm is an eumeter alarm config: read by the very code eumeter's door uses (ui-core ClockConfig.itemOf). */
/** An own alarm is an eumeter alarm config (core/Own.kt), so it reads exactly as eumeter's does (ui-core ClockConfig.itemOf). */
private fun ownItem(a: OwnAlarm, now: Long, ringing: Boolean) =
    com.eumeter.ui.time.ClockConfig.itemOf(a.id, FamilyClock.Kind.ALARM, a.name, a.config, now, now, now + Clocks.DAY_MS, ringing = ringing)

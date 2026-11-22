package com.eumeter.euclock

import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.OwnAlarm
import com.eumeter.euclock.core.OwnBook
import kotlinx.coroutines.flow.StateFlow

/**
 * EVERYTHING THAT WILL RING, as the shared screens see it (Alarms, Timers,
 * the Clock tab's next ring). The phone's [Ringing] answers it (eumeter's
 * seam, or eutime's own engine); eutime-desktop's answers it over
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
    /**
     * Is [uid] still eutime's own while eumeter answers — one eumeter didn't
     * take at the hand-over (a refused edit, a sound it couldn't carry, a
     * paused countdown)? Such a one is listed beside eumeter's and changed in
     * eutime's own book, never hidden ([withOwnLeftovers]).
     */
    fun isOwn(uid: String?): Boolean = false

    /**
     * eumeter takes a stopwatch's runs here (`clock-metrics` / `clock-entry` /
     * `clock-entry-delete`): "Record into…" is shown only then. Without
     * eumeter none of it is shown, and eutime is a whole stopwatch app on its
     * own.
     */
    val records: StateFlow<Boolean>
    /** The person's duration and number metrics in the order they live (null = no answer). */
    suspend fun metrics(): List<FamilyClock.MetricChoice>?
    /**
     * Opens EUMETER'S OWN form for a new metric (the person makes it there,
     * the normal way, with their name). False when eumeter didn't open.
     * eutime never makes a metric itself.
     */
    suspend fun openNewMetric(): Boolean

    /**
     * "PUT ON HOME" IS OFFERED HERE: a home takes the family's pin ask — the
     * phone's home app (eu-seam EuPin: eumeter, or any launcher that takes
     * pin requests), eumeter desktop while it runs (its `pin`). The very ask
     * eumessages, eufiles and euweather make. NOTHING OF EUTIME'S IS EVER ON
     * A HOME UNASKED (Jim, 2026-11-22): a timer or stopwatch lives on
     * eutime's grid; this is the one way onto a home, and the home asks the
     * person itself before it places anything.
     */
    fun canPutOnHome(): Boolean = false
    /** Asks the home to take [link] under [label]. Null when the ask was made; else the words for why it wasn't. */
    suspend fun putOnHome(link: com.eumeter.common.EuLink, label: String): String? = "No home here takes it."

    companion object {
        const val DAY_MS = 86_400_000L
    }
}

/**
 * eutime's OWN plain alarms and timers (eumeter absent) read in the seam's
 * shape, so the lists and the editor are one set of screens in both modes —
 * on the phone ([Ringing]) and the desktop alike.
 */
fun ownListing(b: OwnBook, now: Long, kept: List<com.eumeter.euclock.core.TimerDef> = emptyList()): FamilyClock.Listing {
    val ringing = b.rings.filter { it.snoozedUntil == null }.map { it.id }.toSet()
    val alarms = b.alarms.map { ownItem(it, now, it.id in ringing) }
    // the timers kept on the grid (TimerShelf) with their runs, and the one-off countdowns beside them
    return FamilyClock.Listing(now, alarms + com.eumeter.euclock.core.TimerShelf.listing(kept, b, now))
}

/** An own alarm is an eumeter alarm config: read by the very code eumeter's door uses (ui-core ClockConfig.itemOf). */
/** An own alarm is an eumeter alarm config (core/Own.kt), so it reads exactly as eumeter's does (ui-core ClockConfig.itemOf). */
private fun ownItem(a: OwnAlarm, now: Long, ringing: Boolean) =
    com.eumeter.ui.time.ClockConfig.itemOf(a.id, FamilyClock.Kind.ALARM, a.name, a.config, now, now, now + Clocks.DAY_MS, ringing = ringing)

/** What an own alarm or timer left over beside eumeter's says first in its line. */
const val OWN_LEFTOVER = "Still eutime's own: eumeter didn't take it"

/**
 * EUMETER'S LISTING WITH WHAT IS STILL EUTIME'S OWN BESIDE IT. The
 * hand-over keeps an own alarm armed here when eumeter doesn't take it, and
 * a paused countdown is never handed over; before 2026-11-21 those went on
 * ringing (or sat in a notification) while the lists showed eumeter's items
 * only, so they could be neither seen nor switched off. Now they are listed,
 * said to be eutime's own, and changed in the own book ([Clocks.isOwn]).
 */
fun withOwnLeftovers(eumeters: FamilyClock.Listing?, own: OwnBook, now: Long): FamilyClock.Listing? {
    val left = ownListing(own, now).items
    if (left.isEmpty()) return eumeters
    val base = eumeters ?: FamilyClock.Listing(now, emptyList())
    val taken = base.items.map { it.uid }.toSet()
    return base.copy(items = base.items + left.filter { it.uid !in taken }.map { i ->
        i.copy(summary = if (i.summary.isBlank()) OWN_LEFTOVER else "$OWN_LEFTOVER · ${i.summary}")
    })
}

/** Is [uid] one of the own book's alarms or timers? */
fun OwnBook.holds(uid: String?): Boolean = uid != null && (alarm(uid) != null || timer(uid) != null)

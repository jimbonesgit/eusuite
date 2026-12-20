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
    /** One reminder of eumeter's read whole, or an act on it (FamilyClock.OP_REMINDERS). Blocking; null = eumeter is absent or too old. */
    fun reminders(act: FamilyClock.RemindersAct): FamilyClock.RemindersPage? = null
    suspend fun timer(act: FamilyClock.Act, uid: String? = null, secs: Long? = null, name: String? = null): Boolean

    /**
     * KEEPS A TIMER ON EUTIME'S GRID, eutime's own (eumeter there or not:
     * nothing is made in the person's record): [secs] long, named [name]; with
     * [runId], the running one-off of that id becomes it, run and all. Its
     * uid, or null when it couldn't be kept. (core TimerShelf.keptHere)
     */
    suspend fun keepOnGrid(secs: Long, name: String?, runId: String? = null): String? = null

    /**
     * A LENGTH STARTED FROM THE TIMERS PAGE (the row of lengths, the sheet's
     * Start; Jim, 2026-11-26: "I add a timer to the grid but as soon as I
     * reset it's gone"): the timer of that length resting on the grid
     * starts ([com.eumeter.euclock.core.TimerShelf.resting]); with none, a
     * new one is kept on the grid ([keepOnGrid]) and starts. Either way it
     * STAYS: when it ends or is reset it rests on its tile showing its
     * length, until the person deletes it. Only a timer started from outside
     * the page (the system's "set a timer", [FamilyClock.Act.QUICK]) is a
     * one-off that goes when it is done — and its page offers to keep it.
     */
    suspend fun startOnGrid(secs: Long, name: String?): Boolean {
        com.eumeter.euclock.core.TimerShelf.resting(timersOf(listing.value), secs, name)?.let { t ->
            return timer(FamilyClock.Act.START, t.uid, secs = t.timerSecs, name = t.name)
        }
        val uid = keepOnGrid(secs, name) ?: return false
        return timer(FamilyClock.Act.START, uid)
    }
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
     * THE WAYS ONTO A HOME OFFERED HERE, by the words each says (empty: none
     * is shown). The family's pin ask, the very one eumessages, eufiles and
     * euweather make: on the phone eu-seam EuPin.ways — "Put on home" when
     * eumeter is the home app (or isn't installed), and BOTH "Add to eumeter"
     * and "Add to home" when eumeter is installed but another launcher is the
     * home (Jim, 2026-11-22: "eu apps should always get a direct route to
     * grid"); on a computer "Put on home" while eumeter runs (its `pin`: its
     * home is the only one there). NOTHING OF EUTIME'S IS EVER ON A HOME
     * UNASKED: this is the one way there, and the home asks the person itself
     * before it places anything.
     */
    fun homeWays(): List<String> = emptyList()
    /** Asks by [way] (one of [homeWays]) to take [link] under [label]. Null when the ask was made; else the words for why it wasn't. */
    suspend fun putOnHome(link: com.eumeter.common.EuLink, label: String, way: String): String? = "No home here takes it."

    /**
     * A TIMER'S LINK to one of the person's duration or number metrics, set,
     * changed or removed ([tie] null) — as a stopwatch's (docs/EUTIME.md §11).
     * A timer eumeter keeps: eumeter's own `timerLink`, through the door (one
     * mechanism: eumeter's timer tile shows and uses the same link). A
     * countdown of eutime's own engine: its run's own link. False when it
     * didn't take.
     */
    suspend fun link(item: FamilyClock.Item, tie: com.eumeter.euclock.core.Tie?): Boolean = false

    /** A page of [metricUid]'s entries in eumeter, newest first, older than [before] (`clock-entries`); null = no answer. */
    suspend fun entries(metricUid: String, before: Long? = null): FamilyClock.EntryPage? = null
    /** The person changed or deleted one row of that list (`clock-row`). False when eumeter didn't take it. */
    suspend fun rowAct(act: FamilyClock.RowAct): Boolean = false
    /** eumeter reads a linked metric's entries here (`clock-entries` offered). */
    val reads: Boolean get() = false

    companion object {
        const val DAY_MS = 86_400_000L
    }
}

/**
 * WHOSE ENGINE TAKES A TIMER ACT (plain, tested; the phone's Ringing and the
 * desktop's DeskClocks both ask this): eutime's own when eumeter isn't there,
 * when the timer is one of eutime's own — and ALWAYS for a quick timer
 * ("Start once"), eumeter there or not. Until 2026-11-22 a one-off went to
 * eumeter, which made a TIMER metric called "Quick timer" in the person's
 * record to ring it (Jim: "the same offence" as the forced Stopwatch
 * metric). Nothing is asked of eumeter for a one-off, so nothing is written.
 */
fun ownTimerAct(act: FamilyClock.Act, eumeter: Boolean, own: Boolean): Boolean = act == FamilyClock.Act.QUICK || !eumeter || own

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
 * EUMETER'S LISTING WITH WHAT IS EUTIME'S OWN BESIDE IT. The hand-over
 * keeps an own alarm armed here when eumeter doesn't take it, and a
 * countdown started once always runs here (it is never eumeter's: §11);
 * before 2026-11-21 those went on
 * ringing (or sat in a notification) while the lists showed eumeter's items
 * only, so they could be neither seen nor switched off. Now they are listed,
 * said to be eutime's own, and changed in the own book ([Clocks.isOwn]).
 */
fun withOwnLeftovers(eumeters: FamilyClock.Listing?, own: OwnBook, now: Long, kept: List<com.eumeter.euclock.core.TimerDef> = emptyList()): FamilyClock.Listing? {
    // the timers kept on eutime's grid by eutime itself are listed as THEMSELVES (their own uid, at rest or on
    // their run): before 2026-11-26 a running one showed under its run's id, so its tile left its place and,
    // reset, came back as another
    val left = ownListing(own, now, kept).items
    if (left.isEmpty()) return eumeters
    val base = eumeters ?: FamilyClock.Listing(now, emptyList())
    val taken = base.items.map { it.uid }.toSet()
    return base.copy(items = base.items + left.filter { it.uid !in taken }.map { i ->
        // a one-off countdown is eutime's own BY DESIGN since 2026-11-22 (it makes nothing in eumeter): nothing to explain
        if (i.kind == FamilyClock.Kind.TIMER) i
        else i.copy(summary = if (i.summary.isBlank()) OWN_LEFTOVER else "$OWN_LEFTOVER · ${i.summary}")
    })
}

/** Is [uid] one of the own book's alarms or timers? */
fun OwnBook.holds(uid: String?): Boolean = uid != null && (alarm(uid) != null || timer(uid) != null)

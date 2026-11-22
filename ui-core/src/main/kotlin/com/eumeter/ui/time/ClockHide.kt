package com.eumeter.ui.time

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * HIDE THE CLOCK (Jim, 2026-11-22: "hide clock … make it possible to use
 * in limited way without knowledge of time"; docs/ROUTINES.md §11.4).
 *
 * While it is on, eumeter's own surfaces show no TIME OF DAY: the clock
 * tile, "Ran 17:02" on a routine's tile, the bell's "since 14:05" and
 * "5 minutes ago", eumeter's notifications' timestamps. Only the wall
 * clock is hidden: a running timer still counts and rings, an alarm still
 * rings, and a time the person SET (an alarm's 07:30) still reads as set.
 *
 * Two reasons can ask for it, and either is enough:
 *  - a ROOM's house rule, in force while its session runs (HouseRules.hideClock);
 *  - a ROUTINE's "Hide the clock" step, until its end ([State.routineUntil]).
 *
 * Never a trap: [showAgain] brings the clock back by hand at once, and holds
 * until both reasons have ended (the next session or run hides it again).
 *
 * OUTSIDE EUMETER (Jim, 2026-11-22, his answers 14 and 15): either reason
 * may also say "and in other apps". Then the platform's helper covers the
 * system's own clock too ([outside], told to the family; on the phone that
 * is euhome's cover, [outsideHost]). eumeter itself holds no access for it.
 *
 * One state for every surface: [hidden] is Compose state, so a face reading
 * it redraws when it changes. Each app feeds it ([update]) and hears of a
 * change ([listeners]) to tell the family. This device's behaviour; nothing
 * of it is in the record.
 */
object ClockHide {
    data class State(
        /** A room's rule is in force now. */
        val roomAsks: Boolean = false,
        /** A routine's step hides the clock until this instant (0 = none). */
        val routineUntil: Long = 0L,
        /** The person brought the clock back by hand: stands until every reason has ended. */
        val shownByHand: Boolean = false,
        /** The room's rule also says "and in other apps". */
        val roomOutside: Boolean = false,
        /** A routine's step marked "and in other apps" runs until this instant (0 = none). */
        val routineOutsideUntil: Long = 0L,
    ) {
        fun asked(now: Long): Boolean = roomAsks || routineUntil > now
        fun hidden(now: Long): Boolean = asked(now) && !shownByHand
        /** Hidden, and the system's own clock is to be covered in other apps too. */
        fun outside(now: Long): Boolean = hidden(now) && ((roomAsks && roomOutside) || routineOutsideUntil > now)
        /** When covering outside ends by itself: a routine's end, or 0 while a room's session holds it (no set end). */
        /** When hiding ends by itself: a routine's end, or 0 while a room's session holds it (or nothing is hidden). */
        fun until(now: Long): Long = if (!hidden(now) || roomAsks) 0L else routineUntil
        fun outsideUntil(now: Long): Long = if (!outside(now) || (roomAsks && roomOutside)) 0L else routineOutsideUntil
        /** As it stands at [now]: a by-hand "show" is forgotten once nothing asks, a routine's end once passed. */
        fun settled(now: Long): State = copy(
            routineUntil = if (routineUntil > now) routineUntil else 0L,
            routineOutsideUntil = if (routineOutsideUntil > now) routineOutsideUntil else 0L,
            shownByHand = shownByHand && asked(now),
        )
    }

    @Volatile var state: State = State()
        private set

    /** No time of day on eumeter's surfaces right now (Compose state). */
    var hidden: Boolean by mutableStateOf(false)
        private set

    /** The system's own clock is to be covered in other apps too, right now. */
    @Volatile var outside: Boolean = false
        private set

    /**
     * WHO COVERS THE CLOCK OUTSIDE EUMETER, on this platform; null where no
     * one can (a computer). The phone names euhome here. The editors offer
     * "…and in other apps" only while [Outside.available].
     */
    interface Outside {
        /** The helper is on this device. */
        fun available(): Boolean
        /** Its access for covering the clock is switched on. */
        fun ready(): Boolean
        /** Take the person to where that access is explained and switched on. */
        fun setUp()
    }

    @Volatile var outsideHost: Outside? = null

    /** This process feeds the state ([update]: eumeter). Otherwise it follows eumeter's word (HiddenClock). */
    @Volatile private var owner = false

    /** Told after [hidden] or [outside] changed, with [hidden] (each app: tell the family, keep the state). */
    val listeners = java.util.concurrent.CopyOnWriteArrayList<(Boolean) -> Unit>()

    @Synchronized
    fun update(now: Long = System.currentTimeMillis(), change: (State) -> State) {
        state = change(state).settled(now)
        val h = state.hidden(now)
        val o = state.outside(now)
        // this process decides (eumeter): the family's one rule for showing a time follows this state
        owner = true
        com.eumeter.common.HiddenClock.set(h, state.until(now))
        if (h != hidden || o != outside) {
            if (h != hidden) hidden = h
            outside = o
            listeners.forEach { l -> runCatching { l(h) } }
        }
    }

    /** The routine's end has come (or the clock moved): look again. */
    fun settle(now: Long = System.currentTimeMillis()) = update(now) { it }

    /** By hand: the clock is back. A routine's step is ended outright; a room's rule stands aside until its session ends. */
    fun showAgain(now: Long = System.currentTimeMillis()) = update(now) { it.copy(routineUntil = 0L, routineOutsideUntil = 0L, shownByHand = true) }

    /**
     * A routine's step hides the clock until [end] ([outside]: in other apps
     * too). A later end wins, and a new run hides again after a by-hand "show".
     */
    fun hideUntil(end: Long, outside: Boolean, now: Long = System.currentTimeMillis()) = update(now) {
        it.copy(
            routineUntil = maxOf(it.routineUntil, end),
            routineOutsideUntil = if (outside) maxOf(it.routineOutsideUntil, end) else it.routineOutsideUntil,
            shownByHand = false,
        )
    }

    /** When to look again (the nearer of a routine's ends), or null. */
    fun nextChange(now: Long = System.currentTimeMillis()): Long? =
        listOf(state.routineUntil, state.routineOutsideUntil).filter { it > now }.minOrNull()

    /** [time] (a time of day, or words holding one), or [instead] while the clock is hidden. */
    fun time(time: String, instead: String = ""): String = if (hidden) instead else time

    init {
        // A FOLLOWER (eutime, a desktop app: any process that is not eumeter) is told by eumeter
        // through HiddenClock; faces that read [hidden] here redraw the same way.
        com.eumeter.common.HiddenClock.listeners += {
            val h = com.eumeter.common.HiddenClock.hidden
            if (!owner && h != hidden) hidden = h
        }
    }
}

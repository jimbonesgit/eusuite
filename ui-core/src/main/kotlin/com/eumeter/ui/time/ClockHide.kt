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
    ) {
        fun asked(now: Long): Boolean = roomAsks || routineUntil > now
        fun hidden(now: Long): Boolean = asked(now) && !shownByHand
        /** As it stands at [now]: a by-hand "show" is forgotten once nothing asks, a routine's end once passed. */
        fun settled(now: Long): State = copy(
            routineUntil = if (routineUntil > now) routineUntil else 0L,
            shownByHand = shownByHand && asked(now),
        )
    }

    @Volatile var state: State = State()
        private set

    /** No time of day on eumeter's surfaces right now (Compose state). */
    var hidden: Boolean by mutableStateOf(false)
        private set

    /** Told after [hidden] changed (each app: tell the family, keep the state). */
    val listeners = java.util.concurrent.CopyOnWriteArrayList<(Boolean) -> Unit>()

    @Synchronized
    fun update(now: Long = System.currentTimeMillis(), change: (State) -> State) {
        state = change(state).settled(now)
        val h = state.hidden(now)
        if (h != hidden) { hidden = h; listeners.forEach { l -> runCatching { l(h) } } }
    }

    /** The routine's end has come (or the clock moved): look again. */
    fun settle(now: Long = System.currentTimeMillis()) = update(now) { it }

    /** By hand: the clock is back. A routine's step is ended outright; a room's rule stands aside until its session ends. */
    fun showAgain(now: Long = System.currentTimeMillis()) = update(now) { it.copy(routineUntil = 0L, shownByHand = true) }

    /** When to look again (a routine's end), or null. */
    fun nextChange(now: Long = System.currentTimeMillis()): Long? = state.routineUntil.takeIf { it > now }

    /** [time] (a time of day, or words holding one), or [instead] while the clock is hidden. */
    fun time(time: String, instead: String = ""): String = if (hidden) instead else time
}

package com.eumeter.euclock.core

/**
 * WHEN TO ASK THE OTHER PLAYERS AGAIN TO GO QUIETER (Jim, 2026-12-25: "the quiet music while metronome going in eutime
 * only works if you turn it on with music playing"). The ask holds for whoever is playing when it is made. A player
 * started afterwards takes the sound for itself, which ends the ask, and it played at full volume. So once that player
 * has it, the metronome asks again.
 *
 * Some player could answer every ask by taking the sound back, and the two would then pull at it without end. After
 * [QUICK] asks inside [WINDOW] ms the next one waits [REST] ms.
 */
class Quietening {
    private val asked = ArrayDeque<Long>()

    /** The sound was taken (or the ask refused, as in a call) at [now]: ask again after this many ms. */
    fun again(now: Long): Long {
        while (asked.isNotEmpty() && now - asked.first() !in 0 until WINDOW) asked.removeFirst()
        if (asked.size >= QUICK) { asked.clear(); return REST }
        asked.addLast(now)
        return SETTLE
    }

    companion object {
        /** Long enough for the new player to have begun, so that it is there to be asked. */
        const val SETTLE = 400L
        const val QUICK = 4
        const val WINDOW = 10_000L
        const val REST = 15_000L
    }
}

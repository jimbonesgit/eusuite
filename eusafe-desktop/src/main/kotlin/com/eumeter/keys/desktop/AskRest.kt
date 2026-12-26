package com.eumeter.keys.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * QUESTIONS REST, ONE RULE FOR EVERY DOOR (2026-12-24, docs/EUSAFE.md §14.35).
 *
 * A question of eusafe's comes to the front with the keyboard, over whatever the person is doing. Each door had a
 * rest of its own or none: a browser asking to be allowed while the filling is on, a login "for another site", an
 * SSH signature while locked and a terminal command could each be asked without end, by one program in a loop. Now
 * the browser's bridge, the SSH agent and the terminal command count in one place:
 *  - [NOS] questions of one asker refused, closed or left unanswered within [WINDOW_MS] rest that asker for
 *    [REST_MS]; [ALL_NOS] of all askers together rest every door;
 *  - an unlock box brought up for a program and not used counts as one ([unlockAsked]); the count of an asker is
 *    forgotten when the person answers it yes, or unlocks;
 *  - while a door rests it brings nothing to the front: its asker is refused at once ("resting" to a browser), and
 *    the window and the tray's menu say until when ([words]).
 * Memory only: quitting eusafe forgets it.
 */
class AskRest(private val clock: () -> Long = System::currentTimeMillis) {
    private val nos = HashMap<String, java.util.ArrayDeque<Long>>()
    private val all = java.util.ArrayDeque<Long>()
    private val until = HashMap<String, Long>()
    private var allUntil = 0L

    /** Until when (this clock) some door rests; null: none does. Compose state: the tray's menu follows it. */
    var restingUntil by mutableStateOf<Long?>(null); private set

    private fun trim(now: Long) {
        nos.values.forEach { q -> while (q.isNotEmpty() && now - q.first() > WINDOW_MS) q.removeFirst() }
        nos.entries.removeAll { it.value.isEmpty() }
        while (all.isNotEmpty() && now - all.first() > WINDOW_MS) all.removeFirst()
        until.entries.removeAll { it.value <= now }
        if (allUntil <= now) allUntil = 0
        restingUntil = (until.values + listOfNotNull(allUntil.takeIf { it > 0 })).maxOrNull()
    }

    /** [who]'s questions rest just now: nothing is asked and nothing comes to the front. */
    @Synchronized fun resting(who: String): Boolean { val now = clock(); trim(now); return allUntil > now || (until[who] ?: 0) > now }

    /** A question of [who]'s was refused, closed, or left unanswered. True: that began a rest. */
    @Synchronized fun no(who: String): Boolean {
        val now = clock(); trim(now)
        val q = nos.getOrPut(who) { java.util.ArrayDeque() }; q.addLast(now); all.addLast(now)
        // (no more askers remembered than a person has programs: the oldest is forgotten)
        while (nos.size > MAX_ASKERS) nos.remove(nos.keys.first())
        var began = false
        if (q.size >= NOS) { until[who] = now + REST_MS; q.clear(); began = true }
        if (all.size >= ALL_NOS) { allUntil = now + REST_MS; all.clear(); began = true }
        trim(now)
        return began
    }

    /** The person answered [who] yes: its count starts again. */
    @Synchronized fun yes(who: String) { nos.remove(who); trim(clock()) }

    /**
     * The person unlocked eusafe: the unlock boxes nobody used are forgotten, and a rest that began for them ends (2026-12-26:
     * it stood on, so that the next "Unlock to fill" the person pressed themselves did nothing for ten minutes, with
     * no word). A rest for questions the person said no to stands.
     */
    @Synchronized fun unlocked() { nos.keys.removeAll { it.startsWith(UNLOCK) }; until.keys.removeAll { it.startsWith(UNLOCK) }; trim(clock()) }

    /**
     * [who] wants the unlock box brought up. False: it rests, and nothing is brought up. Otherwise this box counts
     * against it until somebody unlocks ([unlocked]).
     */
    @Synchronized fun unlockAsked(who: String): Boolean {
        if (resting(who) || resting(UNLOCK + who)) return false
        no(UNLOCK + who)
        return true
    }

    /** Said in eusafe's window as a passing word; never in the place of words that stay there (something that did not happen). */
    fun say(model: com.eumeter.keys.ui.LockModel) { words()?.let { if (!model.noticeStays) model.notice = it } }

    /** What the window and the tray say while something rests; null: nothing does. */
    fun words(at: (Long) -> String = { java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(java.time.LocalTime.now().plusNanos((it - clock()) * 1_000_000)) }): String? {
        val t = restingUntil?.takeIf { it > clock() } ?: return null
        return "Questions from other programs rest until ${at(t)}: several were refused or left unanswered."
    }

    companion object {
        const val NOS = 3
        const val ALL_NOS = 6
        const val WINDOW_MS = 10 * 60_000L
        const val REST_MS = 10 * 60_000L
        const val MAX_ASKERS = 32
        private const val UNLOCK = "unlock:"
    }
}

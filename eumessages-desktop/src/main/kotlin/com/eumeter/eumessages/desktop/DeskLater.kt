package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.LaterWords
import com.eumeter.eumessages.Rounds
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Enter in a conversation, by whatever route there is right now (it stood inside the window's own code; it is here
 * so that a message whose time has come can go while the window is closed).
 */
internal fun deskSend(store: Store, link: Link?, c: Conv, t: String): Outcome = when {
    // through the service's own page in eubrowser: no phone needed. "Sending…" until the page says it went.
    link?.web?.canSend(c) == true -> { link.web!!.send(c, t); Outcome() }
    // through the phone: "Sending…" until the phone says it went
    link != null && link.canSend(c) -> { link.send(c, t); Outcome() }
    // no route of eumessages' own: handed to the program (Hand), never written down as sent
    else -> {
        val why = if (link != null && link.chosen && Sources.label(c.pkg).isNotBlank() && (c.pkg == Sources.SIGNAL || c.pkg == Sources.WHATSAPP || !c.key.startsWith("t:")))
            (if (link.up) "Your phone holds no way to answer ${c.title} right now (it gets one with their next message). " else "Your phone is not in reach. ") else ""
        Hand.send(store, c, t).let { Outcome(why + it.words, kept = !it.opened) }
    }
}

/** eumessages can send this by itself right now (WhatsApp's page, or the phone): the other way is handing it to the program. */
internal fun deskCanSend(link: Link?, c: Conv): Boolean = link?.web?.canSend(c) == true || link?.canSend(c) == true

/**
 * EVERYTHING EUMESSAGES DOES AT A LATER TIME ON THE COMPUTER, in one place (the phone's Later):
 *   · a message written to go later, or held a few seconds so it can be taken back,
 *   · a conversation marked "answer this later" coming back,
 *   · a round: the held notifications brought to the person at the times they chose.
 *
 * One timer is kept, for whichever of those comes next, and none at all while nothing waits. eumessages keeps
 * running with its window closed (Settings › Keep listening), so a message's time comes whether or not the window
 * is open; a computer that was asleep or off at that time does it as soon as eumessages runs again ([start]).
 *
 * A MESSAGE GOING LATER IS STILL THE PERSON'S OWN: they wrote it, for one conversation, and chose its time. When
 * its time comes and eumessages has no route of its own to that conversation, nothing is sent blind and no program
 * is opened by itself: the message waits and the person is told, with "Send in <program>" beside it.
 */
class DeskLater(
    private val store: Store,
    /** eumessages can send to this conversation by itself right now. */
    private val canSend: (Conv) -> Boolean,
    private val send: (Conv, String) -> Unit,
    /** One notification of eumessages' own (title, words), about this conversation (-1 = none). */
    private val tell: (String, String, Long) -> Unit,
    /** May eumessages raise a notification about this conversation now (the bell's rule)? */
    private val mayTell: (Long) -> Boolean = { true },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val timer by lazy { Executors.newSingleThreadScheduledExecutor { Thread(it, "eumessages-later").apply { isDaemon = true } } }
    private var next: ScheduledFuture<*>? = null
    @Volatile private var lastRound = 0L

    /** What is overdue goes now; then the timer is set for what comes next, and again whenever that changes. */
    fun start() { store.onLater = ::arm; timer.execute(::run) }

    /** When the next thing is due, null = nothing waits. */
    fun nextAt(): Long? = listOfNotNull(
        store.pending().filter { !it.waiting }.minOfOrNull { it.due },
        store.nextReminder().takeIf { it > 0 },
        if (holding()) Rounds.next(store.rounds, now()) else null,
    ).minOrNull()

    @Synchronized fun arm() {
        next?.cancel(false); next = null
        val at = nextAt() ?: return
        // never further off than a minute: a computer's sleep does not count on the timer's clock
        next = timer.schedule(::run, (at - now()).coerceIn(0, 60_000), TimeUnit.MILLISECONDS)
    }

    /** Does whatever is due now, then arms for what comes after. */
    fun run() {
        try {
            val t = now()
            for (p in store.pending().filter { !it.waiting && it.due <= t }) {
                val conv = store.conv(p.conv)
                // taken off the list BEFORE it goes, and only by the one who took it: a message never goes twice
                if (conv != null && canSend(conv)) { if (store.removePending(p.id)) send(conv, p.text) }
                else {
                    store.setWaiting(p.id)
                    if (conv != null && mayTell(conv.id)) tell(conv.title, LaterWords.couldNotGo(Sources.label(conv.pkg)), conv.id)
                }
            }
            for (c in store.dueReminders(t)) {
                val note = c.remindNote
                store.setRemind(c.id, 0)
                store.markUnread(c.id)
                if (mayTell(c.id)) tell(c.title, LaterWords.meantTo(note), c.id)
            }
            if (Rounds.due(store.rounds, t) && t - lastRound >= 20 * 60_000) { lastRound = t; bringRound() }
        } catch (_: Throwable) {
        } finally { arm() }
    }

    // ── rounds ──────────────────────────────────────────────────────────────

    /** Are notifications being held for a round right now (rounds are set, and eumessages is the one notifying)? */
    fun holding() = store.deliver && Rounds.times(store.rounds).isNotEmpty()

    /** A held message: counted, to be told at the next round. */
    fun hold(conv: Long) { store.heldPeople = store.heldPeople + conv.toString(); store.held = store.held + 1; arm() }

    /** Tells the person what was held, in one notification, and starts holding afresh. Also "Open now". */
    fun bringRound(tellIt: Boolean = true) {
        val n = store.held; val people = store.heldPeople.size
        store.heldPeople = emptySet(); store.held = 0
        if (n > 0 && tellIt) Rounds.brought(n, people).let { (title, text) -> tell(title, text, -1) }
    }
}

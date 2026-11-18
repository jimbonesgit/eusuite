package com.eumeter.eumessages

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * EVERYTHING EUMESSAGES DOES AT A LATER TIME, in one place:
 *   · a message written to go later (or held a few seconds so it can be taken back),
 *   · a conversation marked "answer this later" coming back,
 *   · a round: the held messages brought to the person at the times they chose.
 *
 * One alarm is kept, for whichever of those comes next. It is an ordinary
 * (inexact) alarm — eumessages asks for no alarm permission — so Android may
 * deliver it some minutes late when the phone is dozing; while the app is
 * alive a plain timer fires it on the second. Alarms do not survive a
 * restart of the phone; the listener service starting up again re-arms it.
 *
 * A MESSAGE GOING LATER IS STILL THE PERSON'S OWN: they wrote it, for one
 * conversation, and chose its time. When its time comes and the
 * conversation's reply path is no longer open, nothing is sent blind —
 * the message waits and the person is asked to send it in the app.
 */
object Later {
    private const val ACTION = "com.eumeter.eumessages.LATER"
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var timer: Runnable? = null

    /** Works out what comes next and sets the one alarm (and the in-app timer) for it. */
    fun arm(context: Context) {
        val app = context.applicationContext
        io.execute {
            val store = Store.get(app)
            val next = listOfNotNull(
                store.pending().filter { !it.waiting }.minOfOrNull { it.due },
                store.nextReminder().takeIf { it > 0 },
                nextRound(store.rounds, System.currentTimeMillis()),
            ).minOrNull()
            val pi = PendingIntent.getBroadcast(app, 0, Intent(app, LaterReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val alarms = app.getSystemService(AlarmManager::class.java)
            main.post {
                timer?.let { main.removeCallbacks(it) }; timer = null
                if (next == null) { alarms.cancel(pi); return@post }
                runCatching { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi) }
                val r = Runnable { run(app) {} }
                timer = r
                main.postDelayed(r, (next - System.currentTimeMillis()).coerceAtLeast(0))
            }
        }
    }

    /** Does whatever is due now, then arms for what comes after. */
    fun run(context: Context, done: () -> Unit) {
        val app = context.applicationContext
        io.execute {
            try {
                val store = Store.get(app)
                val now = System.currentTimeMillis()
                for (p in store.pending().filter { !it.waiting && it.due <= now }) {
                    val conv = store.conv(p.conv)
                    if (conv != null && InboxService.reply(app, conv.pkg, conv.key, p.text)) { store.addOutgoing(p.conv, p.text, now); store.removePending(p.id) }
                    else {
                        store.setWaiting(p.id)
                        if (conv != null) Notifier.note(app, store, conv.id, "Ready to send, but it could not go from here: tap to send it in ${appLabel(app, conv.pkg)}.")
                    }
                }
                for (c in store.dueReminders(now)) {
                    val note = c.remindNote
                    store.setRemind(c.id, 0)
                    store.markUnread(c.id)
                    Notifier.note(app, store, c.id, if (note.isBlank()) "You meant to answer this." else "You meant to answer this: $note")
                }
                roundIfDue(app, store, now)
            } finally { arm(app); done() }
        }
    }

    // ── rounds ──────────────────────────────────────────────────────────────

    private fun times(rounds: String): List<Pair<Int, Int>> = rounds.split(',').mapNotNull { t ->
        val p = t.trim().split(':'); if (p.size != 2) null else (p[0].toIntOrNull() ?: return@mapNotNull null) to (p[1].toIntOrNull() ?: return@mapNotNull null)
    }.filter { it.first in 0..23 && it.second in 0..59 }.sortedBy { it.first * 60 + it.second }

    /** The next round after [now], or null when there are no rounds. */
    fun nextRound(rounds: String, now: Long): Long? {
        val ts = times(rounds).ifEmpty { return null }
        val cal = Calendar.getInstance()
        for (day in 0..1) for ((h, m) in ts) {
            cal.timeInMillis = now; cal.add(Calendar.DAY_OF_YEAR, day)
            cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, m); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis > now) return cal.timeInMillis
        }
        return null
    }

    /** Are messages being held for a round right now (rounds are set, and eumessages is the one delivering)? */
    fun holding(store: Store) = store.deliver && times(store.rounds).isNotEmpty()

    /**
     * eumeter said where the person is (FamilyContext). The tray keeps what a
     * room's session asks to hold, and brings it (or leaves it waiting) when
     * the session ends: [Tray.follow].
     */
    fun follow(context: Context, store: Store, now: com.eumeter.common.FamilyContext) = Tray.follow(context, store, now)

    /** A held message: counted, to be told at the next round. */
    fun hold(store: Store, who: String) { store.held = store.held + 1; store.heldPeople = store.heldPeople + who }

    private var lastRound = 0L
    private fun roundIfDue(context: Context, store: Store, now: Long) {
        val ts = times(store.rounds).ifEmpty { return }
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        // within a quarter of an hour after a round's time counts as that round (an inexact alarm can be late)
        val due = ts.any { (h, m) -> minute - (h * 60 + m) in 0..15 }
        if (!due || now - lastRound < 20 * 60_000) return
        lastRound = now
        bringRound(context, store)
    }

    /** Tells the person what was held, in one notification, and starts holding afresh. Also "Open now". */
    fun bringRound(context: Context, store: Store) {
        val n = store.held; val people = store.heldPeople.size
        store.held = 0; store.heldPeople = emptySet()
        if (n > 0) Notifier.round(context, n, people)
        store.bump()
    }
}

class LaterReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Later.run(context) { pending.finish() }
    }
}

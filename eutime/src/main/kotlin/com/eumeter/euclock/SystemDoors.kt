package com.eumeter.euclock

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.widget.Toast
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.QuickAlarm
import com.eumeter.euclock.core.SystemAsk
import kotlinx.coroutines.runBlocking

// THE SYSTEM'S DOORS INTO EUTIME (usability 2026-11-21, F6: "the system can't
// reach the apps"): Android's clock intents, and the clock itself changing
// under an alarm. Nothing here rings: an alarm made through these doors is an
// ordinary save (Ringing.save — eumeter's door when eumeter is here, the own
// book otherwise), and the own engine is only ever asked to set its signals
// again (OwnEngine.reschedule, the very call every save and every resume makes).

/** An intent's clock ask, read by core/SystemAsk (tested there). [skipUi] false = always through a screen. */
internal fun systemAskOf(intent: Intent?, skipUi: Boolean): SystemAsk? {
    intent ?: return null
    fun int(key: String): Int? = if (intent.hasExtra(key)) intent.getIntExtra(key, -1) else null
    return SystemAsk.of(
        action = intent.action,
        hour = int(AlarmClock.EXTRA_HOUR), minutes = int(AlarmClock.EXTRA_MINUTES),
        message = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE),
        calendarDays = runCatching { intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS) }.getOrNull(),
        lengthSecs = int(AlarmClock.EXTRA_LENGTH),
        skipUi = skipUi && intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false),
    )
}

/**
 * "SET AN ALARM FOR 7", "START A 5 MINUTE TIMER" — from a voice assistant or
 * another app (android.intent.action.SET_ALARM / SET_TIMER; the caller must
 * hold Android's own SET_ALARM permission, as for any clock app).
 *
 *  - With EXTRA_SKIP_UI and something definite to make: it is made at once —
 *    through eumeter when eumeter is here, by eutime's own engine otherwise —
 *    and said in one line (a toast: none of our screens is showing). A save
 *    that didn't take is said the same way, never dropped.
 *  - Otherwise eutime opens on the quick dial (or the new-timer sheet) with
 *    what was asked already filled in, and the person presses OK.
 *
 * No screen of its own: it closes at once.
 */
class SystemAskActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ask = systemAskOf(intent, skipUi = true)
        if (ask != null && ask.silent) makeNow(applicationContext, ask)
        else if (ask != null) runCatching {
            // the same ask, to the screen: MainActivity reads it again and never skips its UI
            startActivity(Intent(this, MainActivity::class.java).setAction(intent.action).apply { intent.extras?.let { putExtras(it) } })
        }
        finish()
    }

    private fun makeNow(app: Context, ask: SystemAsk) {
        Thread({
            val ringing = Ringing.get(app)
            val words = runCatching {
                runBlocking {
                    // which engine is in charge is asked first: a cold start doesn't know yet
                    ringing.refresh(true)
                    when (ask) {
                        is SystemAsk.Alarm -> {
                            val hhmm = ask.hhmm!!
                            val edit = QuickAlarm.edit(hhmm, ask.label, ask.days)
                            val known = ringing.listing.value?.items.orEmpty().map { it.uid }.toSet()
                            if (edit == null || !ringing.save(edit)) "eutime couldn't set the alarm for $hhmm."
                            else {
                                val now = System.currentTimeMillis()
                                val next = ringing.listing.value?.items?.firstOrNull { it.kind == FamilyClock.Kind.ALARM && it.uid !in known }?.next
                                    ?: QuickAlarm.nextAt(hhmm, now)
                                "Alarm set for $hhmm" + (next?.let { " · " + QuickAlarm.ringsIn(it, now).replaceFirstChar { c -> c.lowercase() } } ?: "")
                            }
                        }
                        is SystemAsk.Timer -> {
                            val secs = ask.secs!!
                            if (ringing.timer(FamilyClock.Act.QUICK, secs = secs, name = ask.label.ifBlank { null }))
                                "Timer started · " + com.eumeter.euclock.core.TimeText.set(secs * 1000)
                            else "eutime couldn't start the timer."
                        }
                        else -> null
                    }
                }
            }.getOrElse { "eutime couldn't do that: ${it.message ?: it.javaClass.simpleName}" }
            if (words != null) Handler(Looper.getMainLooper()).post { Toast.makeText(app, words, Toast.LENGTH_LONG).show() }
        }, "eutime-system-ask").start()
    }
}

/**
 * THE CLOCK CHANGED UNDER THE ALARMS (usability U61): the phone crossed into
 * another time zone, or its time was set. An own alarm's signal was set for
 * an instant worked out from the OLD wall clock, so "07:00" would have rung
 * at the old zone's seven. The engine is asked for its signals again — worked
 * out afresh from the wall clock as it now reads (core OwnBook.signals;
 * QuickAlarmTest) — exactly as a save, a resume or a restart asks. With
 * eumeter here its own engine does the same for its alarms, and this only
 * re-does the hand-over check.
 */
class ClockChangeReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_TIMEZONE_CHANGED && intent.action != Intent.ACTION_TIME_CHANGED) return
        val engine = OwnEngine.get(ctx)
        engine.log(if (intent.action == Intent.ACTION_TIMEZONE_CHANGED) "clock: time zone changed to ${java.util.TimeZone.getDefault().id} — signals set again"
            else "clock: the time was set — signals set again")
        engine.reschedule()
        // the signals are set on the engine's own thread: the broadcast is held until they are (it used to be held
        // for a flat four seconds, set or not)
        val pending = goAsync()
        Thread({ runCatching { kotlinx.coroutines.runBlocking { engine.settled() } }; pending.finish() }, "eutime-clock-change").start()
    }
}

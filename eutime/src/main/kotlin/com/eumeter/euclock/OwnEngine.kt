package com.eumeter.euclock

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.eumeter.common.ClockUse
import com.eumeter.common.FamilyClock
import com.eumeter.common.SafeFile
import com.eumeter.common.UseRows
import com.eumeter.euclock.core.OwnAlarm
import com.eumeter.euclock.core.OwnBook
import com.eumeter.euclock.core.OwnEvents
import com.eumeter.euclock.core.OwnRing
import com.eumeter.euclock.core.OwnTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.TimeZone
import java.util.UUID

/**
 * EUTIME'S OWN PLAIN ALARM AND TIMER ENGINE — for a phone WITHOUT eumeter
 * (docs/EUTIME.md C4). There is exactly ONE ringing engine on a phone:
 * with eumeter installed and answering, this one STANDS ASIDE — it hands
 * its alarms (and any countdown still running) over to eumeter
 * ([handOverIfEumeter]) and keeps armed only what eumeter did not take
 * (and a ring under way, with its snooze): an alarm must ring.
 *
 * Built on the lessons eumeter's alarm paid for (feedback_alarms_must_ring,
 * the silent alarm of 2026-10-27; eumeter's AlarmEngine/AlarmRingService):
 *  - every signal is an EXACT alarm-clock signal (`setAlarmClock`; eutime
 *    holds USE_EXACT_ALARM as an alarm clock), the kind whose delivery lets
 *    the ring service start from the background;
 *  - the sound plays in a FOREGROUND RING SERVICE ([RingService]), never in
 *    a receiver's dying process; down a chain of sounds to a generated tone;
 *  - a GUARD signal 30 s after each ring (then every minute) restarts a ring
 *    that is not sounding, and the ring screen does the same when shown;
 *  - Off and Snooze stop the service FIRST and unconditionally — stopping a
 *    ring never depends on anything in memory;
 *  - everything lives in one file written at once ([SafeFile]) and is put
 *    back after a restart or a reboot ([BootReceiver]): snoozes come back,
 *    a countdown that came due while the phone was off is recorded, not rung
 *    hours late;
 *  - every step goes to `files/clock/alarm.log` (Settings › Share alarm log).
 */
class OwnEngine private constructor(private val app: Context) {

    private val dir = File(app.filesDir, "clock").apply { mkdirs() }
    private val file = File(dir, "own.json")
    private val eventsFile = File(dir, "own-events.csv")
    private val logFile = File(dir, "alarm.log")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _book = MutableStateFlow(OwnBook.parse(runCatching { if (file.exists()) file.readText() else null }.getOrNull()))
    val book: StateFlow<OwnBook> = _book

    private val _events = MutableStateFlow(OwnEvents.parse(runCatching { if (eventsFile.exists()) eventsFile.readText() else null }.getOrNull()))
    /** The own engine's rows (own timers that ran, own alarm rings): clock-use. */
    val events: StateFlow<List<UseRows.Row>> = _events

    fun log(line: String) {
        runCatching {
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
            logFile.appendText("$stamp  $line\n")
            if (logFile.length() > 400_000) logFile.writeText(logFile.readLines().takeLast(2000).joinToString("\n") + "\n")
        }
    }

    fun logText(): String = runCatching { logFile.readText() }.getOrDefault("")

    @Synchronized
    private fun change(f: (OwnBook) -> OwnBook): OwnBook {
        val before = _book.value
        val after = f(before)
        if (after != before) {
            SafeFile.writeText(file, after.toJson())
            _book.value = after
        }
        return after
    }

    @Synchronized
    private fun addEvents(rows: List<UseRows.Row>) {
        if (rows.isEmpty()) return
        val all = _events.value + rows
        SafeFile.writeText(eventsFile, OwnEvents.write(all))
        _events.value = all
    }

    /** One clock-use row, NAMED by what it was ([label]: the timer's name, the alarm's label — the thing travels with the time). */
    private fun row(kind: String, start: Long, end: Long, value: Long, label: String = ""): UseRows.Row {
        val z = TimeZone.getDefault()
        return UseRows.Row(kind, "", start, end, z.getOffset(start) / 60_000, z.id, value, label)
    }

    /** The name for a row — written after the sound has stopped; a failure here only leaves the row unnamed. */
    private fun labelOf(id: String, timer: Boolean): String = runCatching { titleOf(id, timer) }.getOrDefault("")

    // ── the plain alarms and timers (the screens call these; eumeter absent) ──

    fun saveAlarm(a: OwnAlarm) { change { it.put(a) }; reschedule() }
    fun deleteAlarm(id: String) { stopRing(id); change { it.dropAlarm(id) }; reschedule() }
    fun setArmed(id: String, on: Boolean) { change { b -> b.alarm(id)?.let { b.put(it.withArmed(on)) } ?: b }; reschedule() }

    /** A new own alarm: eumeter's defaults (on, snooze 10, random sound). */
    fun newAlarm(name: String = ""): OwnAlarm = OwnAlarm(UUID.randomUUID().toString(), name)

    /** [sound]: eumeter's `alarmSound` vocabulary ("" = random each ring). */
    fun startTimer(secs: Long, name: String = "", sound: String = ""): String {
        val id = UUID.randomUUID().toString()
        change { it.put(OwnTimer(id, name, FamilyClock.Run(System.currentTimeMillis(), secs * 1000L), sound)) }
        reschedule(); showTimers()
        return id
    }
    fun pauseTimer(id: String) { change { b -> b.timer(id)?.let { b.put(it.paused(System.currentTimeMillis())) } ?: b }; reschedule(); showTimers() }
    fun resumeTimer(id: String) { change { b -> b.timer(id)?.let { b.put(it.resumed(System.currentTimeMillis())) } ?: b }; reschedule(); showTimers() }
    fun extendTimer(id: String, secs: Long) { change { b -> b.timer(id)?.let { b.put(it.extended(secs * 1000L)) } ?: b }; reschedule(); showTimers() }

    /** A timer ended by hand (or turned off after it rang): recorded as the time it ran. */
    fun stopTimer(id: String) {
        stopRing(id)
        val t = _book.value.timer(id) ?: return
        val now = System.currentTimeMillis()
        val ran = t.run.elapsedMs(now)
        if (ran >= 1000) addEvents(listOf(row(ClockUse.TIMER, t.run.startedAt, t.run.finishedAt ?: now, ran / 1000, t.name.ifBlank { "Timer" })))
        change { it.dropTimer(id) }
        reschedule(); showTimers()
    }

    // ── signals ───────────────────────────────────────────────────────────

    private val am get() = app.getSystemService(AlarmManager::class.java)
    private val sched get() = app.getSharedPreferences("own-signals", Context.MODE_PRIVATE)

    private fun pi(action: String, id: String, kind: String): PendingIntent = PendingIntent.getBroadcast(
        app, (action + id).hashCode(),
        Intent(app, SignalReceiver::class.java).setAction(action).putExtra(SignalReceiver.EXTRA_ID, id).putExtra(SignalReceiver.EXTRA_KIND, kind),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun showIntent(): PendingIntent = PendingIntent.getActivity(
        app, 7, Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "alarms"),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun canExact(): Boolean = Build.VERSION.SDK_INT < 31 || runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)

    private fun setExact(at: Long, p: PendingIntent, alarmClock: Boolean) {
        runCatching {
            when {
                alarmClock && canExact() -> am.setAlarmClock(AlarmManager.AlarmClockInfo(at, showIntent()), p)
                canExact() -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
                else -> { log("signal: exact alarms NOT allowed — set inexact (may be late)"); am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) }
            }
        }.onFailure { log("signal: could not set: $it") }
    }

    /**
     * Sets every signal the book wants and takes away the rest. With
     * eumeter here, [handOverIfEumeter] first moves its alarms over; only
     * what stays in the book (not taken, or ringing) is still armed here.
     */
    fun reschedule() {
        scope.launch {
            val eumeter = runCatching { Eumeter.present(app) }.getOrDefault(false)
            // ALARMS MUST RING: with eumeter here, hand over FIRST, then keep armed whatever is
            // still in this book — what eumeter did not take (a refused edit, a custom sound that
            // could not be carried), a ring under way and its snooze. What eumeter took is gone
            // from the book, so nothing rings twice. (Cancelling everything left those silent.)
            if (eumeter) runCatching { handOverIfEumeter() }
            val wanted = _book.value.signals(System.currentTimeMillis())
            val before = sched.all.keys.toSet()
            val now = wanted.associate { (it.id + "|" + it.kind) to it }
            (before - now.keys).forEach { key ->
                val (id, kind) = key.split("|").let { it[0] to it.getOrElse(1) { "" } }
                runCatching { am.cancel(pi(SignalReceiver.FIRE, id, kind)) }
            }
            val e = sched.edit().clear()
            now.forEach { (key, s) ->
                setExact(s.at, pi(SignalReceiver.FIRE, s.id, s.kind), alarmClock = true)
                e.putLong(key, s.at)
            }
            e.apply()
            // custom sounds picked before the sound store: copied now while readable (RingSoundStore.adopt)
            if (!eumeter) runCatching {
                com.eumeter.ui.phone.RingSoundStore.adoptAllAsync(app, _book.value.alarms.map { it.sound } + _book.value.timers.map { it.sound } + Prefs(app).timerSound)
            }
        }
    }

    /**
     * EUMETER HAS ARRIVED: the plain own alarms become eumeter's (created
     * through its door, the same times, name, message, snooze and switch),
     * and a countdown still running becomes one of eumeter's quick timers
     * for what is left of it. Only what eumeter accepted is dropped here; a
     * ring under way is left to finish first.
     */
    fun handOverIfEumeter() {
        val b = _book.value
        if (b.alarms.isEmpty() && b.timers.isEmpty()) return
        if (!runCatching { Eumeter.present(app) }.getOrDefault(false)) return
        val ringing = b.rings.map { it.id }.toSet()
        b.alarms.filter { it.id !in ringing }.forEach { a ->
            // the audio of a custom sound goes with it, so eumeter can play it (ClockSounds.carry)
            val edit = b.handOver()[b.alarms.indexOf(a)]
            val sound = ClockSounds.carry(app, edit.sound.orEmpty())
            val ok = sound != null && Eumeter.edit(app, edit.copy(sound = sound))?.ok == true
            log("hand-over: alarm '${a.name.ifBlank { a.times.firstOrNull()?.hhmm ?: "?" }}' to eumeter — ${if (ok) "taken" else "NOT taken, kept here"}")
            if (ok) change { it.dropAlarm(a.id) }
        }
        val now = System.currentTimeMillis()
        b.timers.filter { it.id !in ringing && it.run.finishedAt == null }.forEach { t ->
            val left = (t.run.remainingMs(now) ?: 0L) / 1000L
            if (left <= 0) return@forEach
            val ok = if (t.run.paused) false else Eumeter.timer(app, FamilyClock.TimerAct(FamilyClock.Act.QUICK, secs = left, name = t.name.ifBlank { null }))?.ok == true
            log("hand-over: timer with ${left}s left — ${if (ok) "running in eumeter" else "kept here"}")
            if (ok) change { it.dropTimer(t.id) }
        }
        showTimers()
    }

    // ── a signal arrives ──────────────────────────────────────────────────

    fun onSignal(id: String, kind: String) {
        val now = System.currentTimeMillis()
        val b = _book.value
        when (kind) {
            OwnBook.Signal.SNOOZE -> {
                val r = b.ring(id) ?: run { log("signal: snooze for $id, no ring — dropped"); return }
                change { it.put(r.copy(snoozedUntil = null, ringingSince = now)) }
                ring(id, r.timer, "snooze over")
            }
            OwnBook.Signal.TIMER -> {
                val t = b.timer(id) ?: run { log("signal: timer $id gone — dropped"); return }
                val due = t.run.dueAt ?: run { log("signal: timer $id paused — dropped"); return }
                if (due > now + 1_500) { reschedule(); return }
                change { it.put(t.finished(due)).put(OwnRing(id, timer = true, firedAt = due)) }
                showTimers()
                ring(id, true, "timer finished")
            }
            else -> {
                val a = b.alarm(id) ?: run { log("signal: alarm $id gone — dropped"); return }
                if (!a.armed) { log("signal: alarm $id is off — dropped"); return }
                // ALARMS MUST RING: even if eumeter has just arrived, this one rings now (it is not
                // eumeter's yet, so nothing rings twice); it is handed over after it is answered.
                change { it.put(OwnRing(id, timer = false, firedAt = now)) }
                ring(id, false, "alarm due")
                // a one-off is over once it has rung: off for good (eumeter's rule); others re-arm
                if (a.oneShot) change { bb -> bb.put(a.withArmed(false)) }
            }
        }
        reschedule()
    }

    private fun titleOf(id: String, timer: Boolean): String {
        val b = _book.value
        return if (timer) b.timer(id)?.name?.ifBlank { null } ?: "Timer"
        else b.alarm(id)?.let { a -> a.name.ifBlank { "Alarm " + (a.times.firstOrNull()?.hhmm ?: "") }.trim() } ?: "Alarm"
    }

    /** The last sound each alarm / timer played, so a random pick never repeats it twice running (eumeter's rule). */
    private val lastSound = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * WHAT THIS RING PLAYS: picked ONCE when it starts, through the very code
     * eumeter's engine uses (ui-core/src/phone AlarmSounds.resolve: random
     * from the phone's alarm sounds by default, never the same twice running;
     * the phone's default; or the chosen sound), then kept on the ring so its
     * snoozes and restarts play the same one. "" = the phone's default alarm;
     * RingService falls down its chain from there if the sound won't play.
     */
    private fun soundOf(id: String, timer: Boolean): String {
        val r = _book.value.ring(id)
        r?.sound?.let { return it }
        val config = if (timer) org.json.JSONObject().put("alarmSound", _book.value.timer(id)?.sound.orEmpty()).toString()
            else _book.value.alarm(id)?.config
        val (uri, title) = runCatching { com.eumeter.ui.phone.AlarmSounds.resolve(app, config, avoid = lastSound[id]) }.getOrDefault(null to "alarm sound")
        uri?.let { lastSound[id] = it }
        log("ring: sound $title (${uri ?: "phone default"})")
        val picked = uri.orEmpty()
        if (r != null) change { b -> b.ring(id)?.let { b.put(it.copy(sound = picked)) } ?: b }
        return picked
    }

    private fun ring(id: String, timer: Boolean, why: String) {
        val a = _book.value.alarm(id)
        log("ring: ${titleOf(id, timer)} ($why)")
        val ok = RingService.start(app, id, titleOf(id, timer), if (timer) "" else a?.message.orEmpty(), if (timer) emptyList() else a?.snooze.orEmpty(),
            soundOf(id, timer))
        if (!ok) log("ring: Android REFUSED the ring service — the ring screen is shown instead, with its own sound")
        RingActivity.show(app)
        // the guard: is it actually sounding? (restarts a silent ring)
        setExact(System.currentTimeMillis() + 30_000L, pi(SignalReceiver.GUARD, id, if (timer) "timer" else "alarm"), alarmClock = false)
    }

    /** The guard and the ring screen: a pending, unsnoozed ring that is not sounding is rung again (within the hour). */
    fun guard(id: String) {
        val r = _book.value.ring(id) ?: return
        if (r.snoozedUntil != null) return
        val now = System.currentTimeMillis()
        if (now - r.ringingSince > RingService.MAX_RING_MS) return
        if (!RingService.playing(id)) { log("guard: ${titleOf(id, r.timer)} NOT SOUNDING — ringing again"); RingService.start(app, id, titleOf(id, r.timer), "", _book.value.alarm(id)?.snooze.orEmpty(), soundOf(id, r.timer)) }
        setExact(now + 60_000L, pi(SignalReceiver.GUARD, id, if (r.timer) "timer" else "alarm"), alarmClock = false)
    }

    private fun stopRing(id: String) {
        RingService.stop(app)
        runCatching { am.cancel(pi(SignalReceiver.GUARD, id, "alarm")) }
        runCatching { am.cancel(pi(SignalReceiver.GUARD, id, "timer")) }
    }

    /** OFF: the sound stops first, whatever else is true; then the ring is written down. */
    fun off(id: String) {
        stopRing(id)
        val r = _book.value.ring(id) ?: return
        val now = System.currentTimeMillis()
        if (r.timer) { stopTimer(id); return }
        addEvents(listOf(row(ClockUse.ANSWER, r.firedAt, now, (now - r.firedAt) / 1000, labelOf(id, false))))
        change { it.dropRing(id) }
        log("off: ${titleOf(id, false)} after ${(now - r.firedAt) / 1000}s")
        reschedule()
    }

    /** SNOOZE: the sound stops first; the same ring comes back in [minutes]. */
    fun snooze(id: String, minutes: Int) {
        stopRing(id)
        val r = _book.value.ring(id) ?: return
        if (r.timer) return
        val now = System.currentTimeMillis()
        addEvents(listOf(row(ClockUse.SNOOZE, now, now, 1, labelOf(id, false))))
        change { it.put(r.copy(snoozes = r.snoozes + now, snoozedUntil = now + minutes * 60_000L)) }
        log("snooze: ${titleOf(id, false)} for $minutes min")
        reschedule()
    }

    /** A ring nobody answered within the hour: written off as missed. */
    fun missed(id: String) {
        stopRing(id)
        val r = _book.value.ring(id) ?: return
        if (r.timer) { stopTimer(id); return }
        addEvents(listOf(row(ClockUse.MISSED, r.firedAt, System.currentTimeMillis(), 0, labelOf(id, false))))
        change { it.dropRing(id) }
        log("missed: ${titleOf(id, false)}")
        reschedule()
    }

    /** After a reboot or an update: rings long gone are written off, countdowns long due recorded, the rest re-armed. */
    fun afterBoot() {
        val now = System.currentTimeMillis()
        _book.value.rings.filter { it.snoozedUntil == null && now - it.ringingSince > LATE_MS }.forEach { missed(it.id) }
        _book.value.timers.filter { t -> t.run.dueAt?.let { now - it > LATE_MS } == true }.forEach { t ->
            log("boot: timer was due while the phone was off — recorded, not rung late")
            change { it.put(t.finished(t.run.dueAt!!)) }
            stopTimer(t.id)
        }
        // a ring still within the hour sounds again
        _book.value.rings.filter { it.snoozedUntil == null }.forEach { ring(it.id, it.timer, "after restart") }
        reschedule(); showTimers()
    }

    // ── running own timers in the notifications (quiet; the system ticks) ──

    fun showTimers() {
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(TIMER_CHANNEL) == null) nm.createNotificationChannel(
            NotificationChannel(TIMER_CHANNEL, "Running timers", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); enableVibration(false); setShowBadge(false) })
        val live = _book.value.timers.filter { it.run.finishedAt == null }
        val keep = live.map { 5000 + (it.id.hashCode() and 0xFFFFFF) }.toSet()
        runCatching { nm.activeNotifications.filter { it.notification.channelId == TIMER_CHANNEL && it.id !in keep }.forEach { nm.cancel(it.id) } }
        if (!Notifier.allowed(app)) return
        val now = System.currentTimeMillis()
        for (t in live) runCatching {
            val b = Notification.Builder(app, TIMER_CHANNEL).setSmallIcon(R.drawable.ic_stat_stopwatch)
                .setContentTitle(t.name.ifBlank { "Timer" }).setOngoing(true).setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentIntent(PendingIntent.getActivity(app, 8, Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "timers"),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            val due = t.run.dueAt
            if (due != null) b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(due).setShowWhen(true)
            else b.setShowWhen(false).setContentText("Paused · " + com.eumeter.euclock.core.TimeText.watch(t.run.remainingMs(now) ?: 0L, tenths = false) + " left")
            // its acts in the shade (2026-11-22: it had none, so a running timer could only be stopped by opening eutime)
            fun act(what: String, word: String) = Notification.Action.Builder(null, word, PendingIntent.getBroadcast(app, (t.id + what).hashCode(),
                Intent(app, ActionReceiver::class.java).setAction(what).putExtra(ActionReceiver.EXTRA_ID, t.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()
            if (due != null) b.addAction(act(ActionReceiver.TIMER_PAUSE, "Pause")) else b.addAction(act(ActionReceiver.TIMER_RESUME, "Resume"))
            b.addAction(act(ActionReceiver.TIMER_CANCEL, "Cancel"))
            nm.notify(5000 + (t.id.hashCode() and 0xFFFFFF), b.build())
        }
    }

    companion object {
        const val LATE_MS = 10 * 60_000L
        private const val TIMER_CHANNEL = "own-timers"
        @Volatile private var one: OwnEngine? = null
        fun get(ctx: Context): OwnEngine = one ?: synchronized(this) { one ?: OwnEngine(ctx.applicationContext).also { one = it } }
    }
}

/** The own engine's signals and the ring's buttons. Not exported: only eutime's own alarms and notifications reach it. */
class SignalReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val engine = OwnEngine.get(ctx)
        // the sound stops synchronously, before anything else, on Off and Snooze
        if (intent.action == OFF || intent.action == SNOOZE) RingService.stop(ctx)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    FIRE -> engine.onSignal(id, intent.getStringExtra(EXTRA_KIND) ?: OwnBook.Signal.ALARM)
                    GUARD -> engine.guard(id)
                    OFF -> engine.off(id)
                    SNOOZE -> engine.snooze(id, intent.getIntExtra(EXTRA_MINUTES, 10))
                }
            } finally { pending.finish() }
        }
    }

    companion object {
        const val FIRE = "com.eumeter.euclock.FIRE"
        const val GUARD = "com.eumeter.euclock.GUARD"
        const val OFF = "com.eumeter.euclock.OFF"
        const val SNOOZE = "com.eumeter.euclock.SNOOZE"
        const val EXTRA_ID = "id"
        const val EXTRA_KIND = "kind"
        const val EXTRA_MINUTES = "minutes"
    }
}

/** After a restart or an update: the own engine puts its signals back (and steps aside if eumeter is here). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { OwnEngine.get(ctx).afterBoot() } finally { pending.finish() }
        }
    }
}

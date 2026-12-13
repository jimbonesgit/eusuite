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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.TimeZone
import java.util.UUID

/**
 * EUTIME'S OWN PLAIN ALARM AND TIMER ENGINE (docs/EUTIME.md C4, §11).
 *
 * ALARMS: for a phone WITHOUT eumeter. One thing is rung by exactly one
 * engine: with eumeter installed and answering, this one hands its alarms
 * over ([handOverIfEumeter]) and keeps armed only what eumeter did not take
 * (and a ring under way, with its snooze): an alarm must ring.
 *
 * COUNTDOWNS: ITS OWN, ALWAYS, eumeter here or not (Jim, 2026-11-22). A
 * "Start once" timer used to be handed to eumeter, which made a TIMER metric
 * named "Quick timer" in the person's record to ring it. It makes nothing
 * now: it is a row of this engine's own file, signalled, rung and guarded
 * by the very path below — the one that has always rung every timer on a
 * phone without eumeter — and it is never handed over. (A timer the person
 * KEEPS is eumeter's metric when eumeter is there, and eumeter rings that.)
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
    fun deleteAlarm(id: String) { stopRing(id); change { it.dropAlarm(id) }; soundBeside(id); reschedule() }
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

    /** Where this countdown's run is recorded when it ends ([OwnTimer.tie]); null = nowhere. Changed at any time while it runs. */
    fun setTie(id: String, tie: com.eumeter.euclock.core.Tie?) { change { b -> b.timer(id)?.let { b.put(it.copy(tie = tie)) } ?: b }; showTimers() }

    /**
     * A timer ended by hand (or turned off after it rang): written to
     * eutime's own clock-use rows as the time it ran. [record]: it is also
     * sent into the metric it is linked to ([OwnTimer.tie]) — Record, or Off
     * after it rang. Reset / Cancel pass false: the run is let go. Unlinked,
     * nothing ever reaches eumeter. The sound is stopped FIRST; the record is
     * made after, and a failure there never touches the ring.
     */
    fun stopTimer(id: String, record: Boolean = false, silence: Boolean = true) {
        if (silence) { stopRing(id); soundBeside(id) }
        val t = _book.value.timer(id) ?: return
        val now = System.currentTimeMillis()
        val ran = t.run.elapsedMs(now)
        if (ran >= 1000) addEvents(listOf(row(ClockUse.TIMER, t.run.startedAt, t.run.finishedAt ?: now, ran / 1000, t.name.ifBlank { "Timer" })))
        change { it.dropTimer(id) }
        reschedule(); showTimers()
        if (record && t.tie != null) runCatching {
            t.runRow(now, TimeZone.getDefault().getOffset(t.run.startedAt) / 60_000)?.let { run ->
                val store = ClockStore.get(app)
                store.keeper.send(run, t.tie)
                store.flushSoon()
                log("timer: '${t.name.ifBlank { "Timer" }}' recorded into ${t.tie.metricName}")
            }
        }.onFailure { log("timer: record failed: $it") }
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
        // ONE AT A TIME, EACH READING THE BOOK AS IT IS WHEN ITS TURN COMES (2026-12-13). Two of these used to run
        // side by side: one that had read the book before an alarm was switched on could finish last, and its
        // "take away the rest" cancelled the signal the newer one had just set. The alarm showed as on and had
        // no signal behind it.
        val job = scope.launch { arming.withLock { arm() } }
        synchronized(armingJobs) { armingJobs.removeAll { it.isCompleted }; armingJobs += job }
    }

    private val arming = Mutex()
    private val armingJobs = ArrayList<Job>()

    /**
     * Waits until every [reschedule] asked for so far has set its signals (at most [limitMs]). A receiver waits
     * here before it lets go of its broadcast: after a restart nothing else keeps the process, and Android may
     * freeze it the moment the broadcast is finished, before a single alarm was set again.
     */
    suspend fun settled(limitMs: Long = 8_000L) {
        withTimeoutOrNull(limitMs) {
            while (true) {
                val waiting = synchronized(armingJobs) { armingJobs.filter { !it.isCompleted } }
                if (waiting.isEmpty()) break
                waiting.forEach { it.join() }
            }
        } ?: log("signal: setting the signals took longer than ${limitMs / 1000}s; the broadcast was let go")
    }

    private fun arm() {
        run {
            val eumeter = runCatching { Eumeter.present(app) }.getOrDefault(false)
            // ALARMS MUST RING: with eumeter here, hand over FIRST, then keep armed whatever is
            // still in this book — what eumeter did not take (a refused edit, a custom sound that
            // could not be carried), a ring under way and its snooze. What eumeter took is gone
            // from the book, so nothing rings twice. (Cancelling everything left those silent.)
            if (eumeter) runCatching { handOverIfEumeter() }
            // rings left over past their hour (the guard's chain broke, or a book from before 2026-12-13): let go
            runCatching { _book.value.staleRings(System.currentTimeMillis()).forEach { writeOff(it, "the arming") } }
            // alarms whose time passed without their signal (the phone was off, or the signal was lost): eumeter's rule
            val late = runCatching { settleLost() }.getOrElse { log("signal: could not look for lost alarms: $it"); emptyMap() }
            val wanted = _book.value.signals(System.currentTimeMillis())
            val before = sched.all.keys.toSet()
            // one that rings late keeps the signal for the time already gone (delivered at once), not its next time
            val now = wanted.associate { (it.id + "|" + it.kind) to it } +
                late.map { (id, at) -> (id + "|" + OwnBook.Signal.ALARM) to OwnBook.Signal(id, at, OwnBook.Signal.ALARM) }
            (before - now.keys).forEach { key ->
                val (id, kind) = key.split("|").let { it[0] to it.getOrElse(1) { "" } }
                runCatching { am.cancel(pi(SignalReceiver.FIRE, id, kind)) }
            }
            val e = sched.edit().clear()
            now.forEach { (key, s) ->
                setExact(s.at, pi(SignalReceiver.FIRE, s.id, s.kind), alarmClock = true)
                e.putLong(key, s.at)
            }
            e.commit()      // on this thread: the next turn reads what this one set
            // custom sounds picked before the sound store: copied now while readable (RingSoundStore.adopt)
            if (!eumeter) runCatching {
                com.eumeter.ui.phone.RingSoundStore.adoptAllAsync(app, _book.value.alarms.map { it.sound } + _book.value.timers.map { it.sound } + Prefs(app).timerSound)
            }
        }
    }

    /**
     * AN ALARM SET FOR A TIME NOW PAST THAT NEVER RANG ([OwnBook.lostAlarms], eumeter's rule): on a phone that was
     * running and lost the signal not long ago, the same signal is sent again and it rings now, late (returned:
     * id → that time); with the phone off then, or long ago, it is written down as did not ring and said out
     * loud, and a one-off is switched off: that one occurrence is over and must not come round tomorrow.
     */
    private fun settleLost(): Map<String, Long> {
        val armed = sched.all.mapNotNull { (k, v) -> if (k.endsWith("|" + OwnBook.Signal.ALARM) && v is Long) k.substringBeforeLast("|") to v else null }.toMap()
        val now = System.currentTimeMillis()
        val late = HashMap<String, Long>()
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT)
        for (l in _book.value.lostAlarms(armed, now, android.os.SystemClock.elapsedRealtime())) {
            val title = titleOf(l.id, false)
            val due = fmt.format(java.util.Date(l.at))
            if (l.verdict == com.eumeter.ui.time.LateFire.RING_LATE) {
                log("missed signal: '$title' was armed for $due and its signal NEVER ARRIVED — sent again, rings now (late)")
                late[l.id] = l.at
                continue
            }
            val off = l.verdict == com.eumeter.ui.time.LateFire.PHONE_WAS_OFF
            log(if (off) "missed alarm: '$title' was armed for $due and the PHONE WAS OFF then — not rung late, written down as did not ring"
                else "missed signal: '$title' was armed for $due and its signal NEVER ARRIVED — written down as did not ring")
            addEvents(listOf(row(ClockUse.MISSED, l.at, l.at, 0, title + " · did not ring" + if (off) " · phone was off" else "")))
            val a = _book.value.alarm(l.id)
            if (a != null && a.oneShot) change { it.put(a.withArmed(false)) }
            // the time it was set for is forgotten, so it is said once
            sched.edit().remove(l.id + "|" + OwnBook.Signal.ALARM).commit()
            runCatching { sayDidNotRing(l.id, title, due, off) }
        }
        return late
    }

    private fun sayDidNotRing(id: String, title: String, due: String, phoneOff: Boolean) {
        if (!Notifier.allowed(app)) return
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(FAILED_CHANNEL) == null) nm.createNotificationChannel(
            NotificationChannel(FAILED_CHANNEL, "Alarms that did not ring", NotificationManager.IMPORTANCE_DEFAULT))
        nm.notify(6000 + (id.hashCode() and 0xFFFFFF), Notification.Builder(app, FAILED_CHANNEL).setSmallIcon(R.drawable.ic_stat_stopwatch)
            .setContentTitle("$title did not ring")
            .setContentText(if (phoneOff) "It was set for $due. The phone was off then." else "It was set for $due and never rang.")
            .setAutoCancel(true).setContentIntent(showIntent()).build())
    }

    /** With [except] answered, the other ring that is still unanswered sounds again at once ([OwnBook.soundingBeside]). */
    private fun soundBeside(except: String) {
        val r = _book.value.soundingBeside(except, System.currentTimeMillis()) ?: return
        log("ring: ${titleOf(r.id, r.timer)} is still unanswered — sounding again")
        val a = _book.value.alarm(r.id)
        RingService.start(app, r.id, titleOf(r.id, r.timer), if (r.timer) "" else a?.message.orEmpty(), if (r.timer) emptyList() else a?.snooze.orEmpty(), soundOf(r.id, r.timer))
    }

    /**
     * EUMETER HAS ARRIVED: the plain own alarms become eumeter's (created
     * through its door, the same times, name, message, snooze and switch).
     * Only what eumeter accepted is dropped here; a ring under way is left
     * to finish first. A COUNTDOWN IS NOT HANDED OVER (until 2026-11-22 one
     * still running became a "Quick timer" metric in eumeter): it stays in
     * this book and rings from here.
     */
    fun handOverIfEumeter() = synchronized(handingOver) {
        if (_book.value.alarms.isEmpty()) return@synchronized
        if (!runCatching { Eumeter.present(app) }.getOrDefault(false)) return@synchronized
        // ONE HAND-OVER AT A TIME, EACH ALARM READ AGAIN WHEN ITS TURN COMES (2026-12-13). The screens' refresh and
        // the arming both hand over; side by side, each read the book with the alarm still in it and each made
        // it in eumeter: the alarm was there twice, and rang twice.
        val ringing = _book.value.rings.map { it.id }.toSet()
        _book.value.alarms.filter { it.id !in ringing }.map { it.id }.forEach { id ->
            val b = _book.value
            val a = b.alarm(id) ?: return@forEach
            // the audio of a custom sound goes with it, so eumeter can play it (ClockSounds.carry)
            val edit = b.handOver()[b.alarms.indexOf(a)]
            val sound = ClockSounds.carry(app, edit.sound.orEmpty())
            val ok = sound != null && Eumeter.edit(app, edit.copy(sound = sound))?.ok == true
            log("hand-over: alarm '${a.name.ifBlank { a.times.firstOrNull()?.hhmm ?: "?" }}' to eumeter — ${if (ok) "taken" else "NOT taken, kept here"}")
            if (ok) change { it.dropAlarm(a.id) }
        }
    }

    private val handingOver = Any()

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
                // the same ring signalled twice (a signal sent again for a lost one, beside the first arriving late): one ring
                b.ring(id)?.let { same ->
                    if (!same.timer && same.snoozedUntil == null && now - same.firedAt < 45_000L) { log("signal: alarm $id signalled again ${(now - same.firedAt) / 1000}s after it rang — the same ring"); reschedule(); return }
                }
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
        val (uri, title) = runCatching { com.eumeter.ui.phone.AlarmSounds.resolve(app, config, avoid = lastSound[id], timer = timer) }.getOrDefault(null to "alarm sound")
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
        // PAST ITS HOUR IT IS WRITTEN OFF HERE. The ring service writes off only the ring it is sounding: with two
        // unanswered at once (two alarms for the same minute, a countdown ending under an alarm) the other stayed
        // in the book for good, and its alarm was never signalled again (OwnBook.signals).
        if (!r.live(now)) { writeOff(r, "the guard"); return }
        if (!RingService.playing(id)) {
            log("guard: ${titleOf(id, r.timer)} NOT SOUNDING — ringing again")
            val a = _book.value.alarm(id)
            RingService.start(app, id, titleOf(id, r.timer), if (r.timer) "" else a?.message.orEmpty(), if (r.timer) emptyList() else a?.snooze.orEmpty(), soundOf(id, r.timer))
        }
        setExact(now + 60_000L, pi(SignalReceiver.GUARD, id, if (r.timer) "timer" else "alarm"), alarmClock = false)
    }

    /**
     * A ring nobody answered within its hour, found still in the book: recorded as missed and let go. The sound
     * is stopped only when it is THIS ring's (another one sounding is not this one's to silence).
     */
    private fun writeOff(r: OwnRing, by: String) {
        log("missed: ${titleOf(r.id, r.timer)} unanswered past the hour — written off by $by")
        if (RingService.playing(r.id)) RingService.stop(app)
        runCatching { am.cancel(pi(SignalReceiver.GUARD, r.id, "alarm")) }
        runCatching { am.cancel(pi(SignalReceiver.GUARD, r.id, "timer")) }
        if (r.timer) {
            // a countdown that ran to its end: a finished run, recorded where it is linked (as Off records it)
            if (_book.value.timer(r.id) != null) stopTimer(r.id, record = true, silence = false) else change { it.dropRing(r.id) }
        } else {
            addEvents(listOf(row(ClockUse.MISSED, r.firedAt, System.currentTimeMillis(), 0, labelOf(r.id, false))))
            change { it.dropRing(r.id) }
        }
        reschedule()
    }

    private fun stopRing(id: String) {
        RingService.stop(app)
        runCatching { am.cancel(pi(SignalReceiver.GUARD, id, "alarm")) }
        runCatching { am.cancel(pi(SignalReceiver.GUARD, id, "timer")) }
    }

    /** OFF: the sound stops first, whatever else is true; then the ring is written down. */
    fun off(id: String) {
        stopRing(id)
        soundBeside(id)
        val r = _book.value.ring(id) ?: return
        val now = System.currentTimeMillis()
        // a countdown that ran to its end and was turned off: a finished run, recorded where it is linked
        if (r.timer) { stopTimer(id, record = true); return }
        addEvents(listOf(row(ClockUse.ANSWER, r.firedAt, now, (now - r.firedAt) / 1000, labelOf(id, false))))
        change { it.dropRing(id) }
        log("off: ${titleOf(id, false)} after ${(now - r.firedAt) / 1000}s")
        reschedule()
    }

    /** SNOOZE: the sound stops first; the same ring comes back in [minutes]. */
    fun snooze(id: String, minutes: Int) {
        stopRing(id)
        soundBeside(id)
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
        soundBeside(id)
        val r = _book.value.ring(id) ?: return
        if (r.timer) { stopTimer(id, record = true); return }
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
            stopTimer(t.id, record = true)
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
            val into = t.tie?.let { "into ${it.metricName}" }
            if (due != null) b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(due).setShowWhen(true)
            else b.setShowWhen(false)
            b.setContentText(listOfNotNull(
                if (due == null) "Paused · " + com.eumeter.euclock.core.TimeText.watch(t.run.remainingMs(now) ?: 0L, tenths = false) + " left" else null, into,
            ).joinToString(" · ").ifBlank { null })
            // its acts in the shade (2026-11-22: it had none, so a running timer could only be stopped by opening eutime)
            fun act(what: String, word: String) = Notification.Action.Builder(null, word, PendingIntent.getBroadcast(app, (t.id + what).hashCode(),
                Intent(app, ActionReceiver::class.java).setAction(what).putExtra(ActionReceiver.EXTRA_ID, t.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()
            if (due != null) b.addAction(act(ActionReceiver.TIMER_PAUSE, "Pause")) else b.addAction(act(ActionReceiver.TIMER_RESUME, "Resume"))
            // linked: Record ends it into its metric (the tile's and the page's Record); Cancel always lets it go
            if (t.tie != null) b.addAction(act(ActionReceiver.TIMER_RECORD, "Record"))
            b.addAction(act(ActionReceiver.TIMER_CANCEL, "Cancel"))
            nm.notify(5000 + (t.id.hashCode() and 0xFFFFFF), b.build())
        }
    }

    companion object {
        const val LATE_MS = 10 * 60_000L
        private const val TIMER_CHANNEL = "own-timers"
        private const val FAILED_CHANNEL = "own-did-not-ring"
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
                engine.settled()        // the next ring is set before the broadcast is let go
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
            try { OwnEngine.get(ctx).run { afterBoot(); settled() } } finally { pending.finish() }
        }
    }
}

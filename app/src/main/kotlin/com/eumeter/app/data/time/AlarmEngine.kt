package com.eumeter.app.data.time

import android.content.Context
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import com.eumeter.ui.time.AlarmSpec
import com.eumeter.ui.time.alarmMessage
import com.eumeter.ui.time.alarmSnoozeMinutes
import com.eumeter.ui.time.alarmsOn
import com.eumeter.ui.time.nextAlarmAt
import com.eumeter.ui.time.parseAlarmSpecs
import org.json.JSONObject
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton
/**
 * Ring sound: a content URI string, or null for the system default alarm.
 *
 * The only Android-shaped piece of the alarm vocabulary — everything else
 * (AlarmSpec, parseAlarmSpecs, alarmsOn, alarmMessage, alarmSnoozeMinutes,
 * nextAlarmAt) is shared from :ui-core, where the desktop reads it too. It
 * lived here in a second, near-identical copy until then.
 */
fun alarmSoundUri(config: String?): String? =
    runCatching { JSONObject(config ?: "{}").optString("alarmSound", "").ifBlank { null } }.getOrNull()

/** The alarm-sound setting's two named values; anything else is a sound URI. */
object AlarmSounds {
    /** Blank = RANDOM (James, 2026-09-24): a different system alarm sound
     *  each ring — "keep it dynamic and interesting". The default. */
    const val RANDOM = ""
    /** The phone's own default alarm tone — what blank used to mean. */
    const val SYSTEM = "system"

    /** Every system alarm sound as (title, uri). */
    fun library(context: Context): List<Pair<String, String>> = runCatching {
        val mgr = android.media.RingtoneManager(context).apply {
            setType(android.media.RingtoneManager.TYPE_ALARM)
        }
        val cursor = mgr.cursor
        buildList {
            while (cursor.moveToNext()) {
                add(
                    cursor.getString(android.media.RingtoneManager.TITLE_COLUMN_INDEX) to
                        mgr.getRingtoneUri(cursor.position).toString(),
                )
            }
        }
    }.getOrDefault(emptyList())

    /**
     * What THIS ring plays, as (uri, title): a random pick from the library
     * for the default, never the same sound twice running when there is a
     * choice; the phone's default tone for SYSTEM; else the chosen sound.
     * A null uri means the phone's default tone.
     */
    fun resolve(context: Context, config: String?, avoid: String? = null): Pair<String?, String> {
        val setting = alarmSoundUri(config) ?: RANDOM
        fun titleOf(uri: String?): String = runCatching {
            val u = uri?.let { android.net.Uri.parse(it) }
                ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
            android.media.RingtoneManager.getRingtone(context, u)?.getTitle(context)
        }.getOrNull() ?: "alarm sound"
        return when (setting) {
            RANDOM -> {
                val lib = library(context)
                val pool = lib.filter { it.second != avoid }.ifEmpty { lib }
                pool.randomOrNull()?.let { (title, uri) -> uri to title } ?: (null to titleOf(null))
            }
            SYSTEM -> null to titleOf(null)
            else -> setting to titleOf(setting)
        }
    }

    /** The calm tone the create form used to pre-fill (Dvořák first) — kept
     *  only to recognise alarms still on that old default. */
    fun legacyCalmPick(context: Context): String? {
        val calm = listOf("dvorak", "dvořák", "sunrise", "dawn", "gentle", "calm", "peace", "soft",
                          "morning", "breeze", "ocean", "stream", "flutter", "awaken", "serene", "chime")
        val lib = library(context)
        return calm.firstNotNullOfOrNull { kw -> lib.firstOrNull { it.first.lowercase().contains(kw) } }?.second
    }
}


/**
 * Metric alarms: rings at user-chosen times and records BOTH sides of the
 * event — when it rang, and when (or whether) the user responded. A response
 * logs the latency in seconds as the entry value; an unanswered ring is
 * eventually logged as a missed entry (note only, no value) so the record
 * shows the ring happened. Pending rings survive process death; the ring
 * moment is the ring moment.
 */
@Singleton
class AlarmEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
    private val metricRepository: MetricRepository,
    private val logMetricEntry: LogMetricEntryUseCase,
    private val scheduler: TimeSignalScheduler,
    private val timerEngine: dagger.Lazy<TimerEngine>,
) {
    /** metricId → the unanswered ring. One ring + its snoozes + the final off
     *  (or miss) is ONE alarm event and produces ONE entry — snoozes are steps
     *  inside the event, never separate alarms. Latency always counts from
     *  [firedAt], the ORIGINAL ring. */
    data class PendingFire(
        val metricId: Long,
        val firedAt: Long,
        val timeLabel: String,
        val snoozeTimes: List<Long> = emptyList(),
        /** The sound this ring plays — picked once at the ring, so its
         *  snoozes play the same one — and its name for the record. */
        val soundUri: String? = null,
        val soundTitle: String? = null,
        /** When the snoozed ring comes back; null = not snoozed. A FACT of
         *  the pending ring, persisted with it: the scheduled signal dies
         *  with a reboot, and this is what re-arms it. */
        val snoozedUntil: Long? = null,
        /** When the sound now due last STARTED — the ring, or the end of
         *  its latest snooze. The guard and the alarm screen restart a
         *  silent ring only within [AlarmRingService.MAX_RING_MS] of it. */
        val ringingSince: Long = firedAt,
        /** A TIMER's finished countdown, ringing through this same path
         *  (TimerEngine). It is answered and silenced exactly as an alarm
         *  is; what it RECORDS is the timer's run, not an alarm entry. */
        val timer: Boolean = false,
        /** When SOUND was last confirmed started for this ring — reported by
         *  whatever plays it (the ring service's player, or the in-process
         *  fallback). Null = no sound was ever confirmed. This is what lets
         *  the record tell "rang, nobody answered" from "was due and never
         *  made a sound" (James, 2026-11-17: a snooze that never came back
         *  was written down as "no response"). */
        val heardAt: Long? = null,
    ) {
        val snoozeCount: Int get() = snoozeTimes.size
    }

    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
    )

    init {
        // The ring service says when its player has actually started.
        AlarmRingService.soundingListener = { metricId, at -> scope.launch { noteSounding(metricId, at) } }
    }

    private val mutex = Mutex()
    private val _pendingFires = MutableStateFlow<Map<Long, PendingFire>>(emptyMap())
    val pendingFires: StateFlow<Map<Long, PendingFire>> = _pendingFires.asStateFlow()

    /** True once the pending rings have been read back in this process. */
    @Volatile private var loaded = false

    /**
     * EVERY ANSWER WAITS FOR THE PENDING RINGS TO BE READ BACK. An Off pressed
     * in a process Android had just restarted ran before [restore] had read
     * them, found "nothing ringing", and did nothing — while the ring went on.
     */
    private suspend fun ensureLoaded() {
        if (loaded) return
        mutex.withLock { if (!loaded) loadLocked() }
    }

    /** Called once from EumeterApplication (and after boot). */
    suspend fun restore() {
        mutex.withLock { loadLocked() }
        runCatching { logLastExit() }
        // Whatever goes wrong settling a snooze, the alarms themselves
        // still get re-armed below.
        runCatching { settleSnoozes(repost = true) }
            .onFailure { AlarmLog.append(context, "restore: settling snoozes failed: $it") }
        runCatching { reseedGuards() }
        runCatching { moveLegacyDefaultToRandom() }
        runCatching { markLegacyQuickAlarmsOnce() }
        rescheduleAll()
    }

    /** Quick alarms from before the "once" flag rang daily — see
     *  configMarkingLegacyQuickAlarmOnce. Idempotent; cheap. */
    private suspend fun markLegacyQuickAlarmsOnce() {
        metricRepository.observeActive().first()
            .filter { it.inputType == Metric.InputType.ALARM }
            .forEach { m ->
                com.eumeter.ui.time.configMarkingLegacyQuickAlarmOnce(m.name, m.config)?.let { fixed ->
                    metricRepository.updateMetric(m.copy(config = fixed))
                }
            }
    }

    /** Caller must hold [mutex]. */
    private suspend fun loadLocked() {
        // [loaded] goes true only AFTER the rings are in: it is read without
        // the lock, and set first it let a guard signal that woke a dead
        // process see "no pending ring" and stand down while the stored
        // ring was still being read.
        val json = settings.pendingAlarmFires.first()
        if (json != null) _pendingFires.value = pendingFiresFromJson(json)
        loaded = true
        // A ring the service started before this engine existed.
        AlarmRingService.lastSounded?.let { (id, at) -> markHeardLocked(id, at) }
    }

    /** Caller must hold [mutex]. */
    private suspend fun markHeardLocked(metricId: Long, at: Long) {
        val f = _pendingFires.value[metricId] ?: return
        if ((f.heardAt ?: 0L) >= at) return
        _pendingFires.value = _pendingFires.value + (metricId to f.copy(heardAt = at))
        persist()
    }

    /** Sound for [metricId]'s ring has started — written onto the ring. */
    private suspend fun noteSounding(metricId: Long, at: Long) {
        ensureLoaded()
        mutex.withLock { markHeardLocked(metricId, at) }
    }

    /**
     * WHY THE LAST PROCESS ENDED, into the alarm log at every start — an
     * alarm that did not ring is usually a process that was not there, and
     * this is the system's own account of what took it (killed for memory,
     * crashed, stopped by the phone's battery manager, the user).
     */
    private fun logLastExit() {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US)
        val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 8)
        if (exits.isEmpty()) { AlarmLog.append(context, "start: process started, no earlier exit on record"); return }
        AlarmLog.append(context, "start: process started; earlier exits: " + exits.joinToString(" | ") { e ->
            "${fmt.format(java.util.Date(e.timestamp))} reason=${exitReasonName(e.reason)}" +
                (e.description?.let { " ($it)" } ?: "") + " importance=${e.importance}"
        })
    }

    /**
     * A RING THAT SHOULD BE SOUNDING HAS ITS GUARD AGAIN. The guard is a
     * chain — each look schedules the next — and a process that died
     * mid-ring broke it: nothing was left to notice the silence. Any ring
     * still inside its hour and not sounding in this process gets a guard
     * signal now; it arrives as an exact alarm, which may start the ring
     * service, and does nothing if the ring was answered meanwhile.
     */
    private suspend fun reseedGuards() {
        val now = System.currentTimeMillis()
        _pendingFires.value.values.forEach { f ->
            if (guardVerdict(f, now) == GuardVerdict.CHECK_SOUND && !AlarmRingService.playing(f.metricId)) {
                AlarmLog.append(context, "restore: metric ${f.metricId} has a ring pending and nothing sounding — guard signal sent")
                scheduler.scheduleRingGuard(f.metricId, now)
            }
        }
    }

    /** Overdue snoozes [settleSnoozes] has sent a fresh signal for in this
     *  process — see [onSnoozeRing]. Guarded by [mutex]. */
    private val resentByRestore = HashSet<Long>()

    /**
     * A SNOOZE OUTLIVES THE PROCESS AND A REBOOT. The signal that ends a
     * snooze is an AlarmManager schedule, and a reboot wipes those: a phone
     * restarted mid-snooze used to never ring again, with the ring left
     * pending and silent. The snooze time is on the pending ring, so:
     * still to come — armed again, and its notification put back (a reboot
     * clears those too); just passed — it rings now; long passed — the ring
     * is written off as missed, which is what it was.
     *
     * NOT WHEN THE PHONE WAS OFF at the moment the snooze ended (James,
     * 2026-11-17): a phone switched on afterwards does not ring late — the
     * ring is written down as did not ring, phone was off, with the notice.
     * Ringing late is for a phone that was running and lost the signal.
     *
     * "Rings now" is the SAME SIGNAL, set for a time already gone, which
     * AlarmManager delivers at once. Not a ring started from here: this
     * runs at boot and at any process start, where Android may refuse the
     * ring service; a ring that arrives as an alarm is allowed it.
     */
    private suspend fun settleSnoozes(repost: Boolean) {
        val now = System.currentTimeMillis()
        val upFor = android.os.SystemClock.elapsedRealtime()
        val waiting = ArrayList<PendingFire>()
        val lapsed = ArrayList<PendingFire>()
        val offThen = HashSet<Long>()
        val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        mutex.withLock {
            // Every (re)arm and cancel below is done under the lock: an Off
            // landing beside this either comes after and cancels it, or has
            // already ended the alarm and it is not here to be armed.
            _pendingFires.value.values.forEach { f ->
                val until = f.snoozedUntil ?: return@forEach
                val standing = snoozeStanding(until, now)
                if (standing != SnoozeStanding.WAITING && phoneWasOffAt(until, now, upFor)) {
                    AlarmLog.append(context, "snooze: metric ${f.metricId} was due ${fmt.format(java.util.Date(until))} while the PHONE WAS OFF — not rung late, written down as did not ring")
                    scheduler.cancelSnoozeRing(f.metricId)
                    scheduler.cancelRingGuard(f.metricId)
                    cancelAlarmNotification(context, f.metricId)
                    lapsed += f
                    offThen += f.metricId
                } else when (standing) {
                    SnoozeStanding.WAITING -> {
                        armSnooze(f.metricId, until)
                        waiting += f
                    }
                    SnoozeStanding.DUE -> {
                        AlarmLog.append(context, "snooze: metric ${f.metricId} was due ${fmt.format(java.util.Date(until))} and HAS NOT RUNG — signal sent again, rings now")
                        armSnooze(f.metricId, until, looksFrom = now)
                        resentByRestore += f.metricId
                    }
                    SnoozeStanding.LAPSED -> {
                        AlarmLog.append(context, "snooze: metric ${f.metricId} was due ${fmt.format(java.util.Date(until))} and NEVER RANG — more than an hour ago, written down as did not ring")
                        scheduler.cancelSnoozeRing(f.metricId)
                        scheduler.cancelRingGuard(f.metricId)
                        cancelAlarmNotification(context, f.metricId)
                        lapsed += f
                    }
                }
            }
            if (lapsed.isNotEmpty()) {
                _pendingFires.value = _pendingFires.value - lapsed.map { it.metricId }.toSet()
                persist()
            }
        }
        // One alarm failing here (its metric deleted, say) must not cost
        // the others theirs.
        if (repost) waiting.forEach { f -> runCatching { showSnoozed(f.metricId, f.snoozedUntil ?: return@forEach) } }
        lapsed.forEach { f ->
            runCatching {
                if (f.timer) timerEngine.get().onRingEnded(f.metricId, offAt = null)
                else logMissed(f, now, phoneWasOff = f.metricId in offThen)
            }
        }
    }

    /**
     * A SNOOZE IS ARMED TWICE, by two signals that share nothing: the alarm
     * clock signal that ends it, and the ring guard a little after. Either
     * alone rings the alarm; the guard, finding the snooze over and nothing
     * rung, rings it itself (James, 2026-11-17: the one signal a snooze had
     * did not bring the ring back, and nothing else was watching).
     * Caller must hold [mutex].
     */
    private fun armSnooze(metricId: Long, until: Long, looksFrom: Long = until) {
        val how = scheduler.scheduleSnoozeRing(metricId, until)
        scheduler.scheduleGuardLadder(metricId, looksFrom, kind = "ring")
        AlarmLog.append(
            context,
            "snooze: metric $metricId armed for " +
                java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(until)) +
                " ($how; guard looks ${GUARD_LADDER_MS.joinToString("/") { "${it / 1000}s" }} after)",
        )
    }

    /** The app came to the front. Throttled: the home screen resumes often. */
    @Volatile private var lastOpenAudit = 0L

    /**
     * THE SAFETY NET, run whenever eumeter comes to the front (and it is
     * the home screen, so that is every unlock): a snooze whose time has
     * passed without its ring is rung now, or — hours late — written down
     * as did not ring with a notice; an alarm whose own time passed with
     * no signal is found the same way (see [rescheduleAll]).
     */
    fun auditOnOpenAsync() { scope.launch { runCatching { auditOnOpen() } } }

    suspend fun auditOnOpen() {
        val now = System.currentTimeMillis()
        if (now - lastOpenAudit < OPEN_AUDIT_EVERY_MS) return
        lastOpenAudit = now
        ensureLoaded()
        val overdue = _pendingFires.value.values.any { f -> f.snoozedUntil?.let { now - it > OVERDUE_SNOOZE_MS } == true }
        if (overdue) runCatching { settleSnoozes(repost = false) }
        val armedOverdue = mutex.withLock { overdueArmed(armedAlarms(), now, now - android.os.SystemClock.elapsedRealtime()).isNotEmpty() }
        if (armedOverdue) runCatching { rescheduleAll() }
    }

    /**
     * ONE-TIME: alarms still on the old default — the calm tone the create
     * form pre-filled — move to RANDOM, the new default (James,
     * 2026-09-24). A sound someone picked by hand stays. Blank already
     * means random. The config edit syncs like any other; a second phone
     * making the same move converges on the same value.
     */
    private suspend fun moveLegacyDefaultToRandom() {
        if (settings.alarmSoundRandomMigrated.first()) return
        val legacy = AlarmSounds.legacyCalmPick(context)
        if (legacy != null) {
            metricRepository.observeActive().first()
                .filter { it.inputType == Metric.InputType.ALARM && alarmSoundUri(it.config) == legacy }
                .forEach { m ->
                    val cfg = runCatching { JSONObject(m.config ?: "{}") }.getOrElse { JSONObject() }
                    cfg.remove("alarmSound")
                    metricRepository.updateMetric(m.copy(config = cfg.toString()))
                }
        }
        settings.setAlarmSoundRandomMigrated()
    }

    /** (Re)arms the next ring for every live alarm metric. Call after any metric save. */
    suspend fun rescheduleAll() {
        val alarms = metricRepository.observeActive().first().filter { it.inputType == Metric.InputType.ALARM }
        val now = System.currentTimeMillis()
        // When this run of the phone began, by the wall clock: an alarm armed
        // for a time before it was due while the phone was off.
        val bootedAt = now - android.os.SystemClock.elapsedRealtime()
        val neverFired = ArrayList<Pair<Metric, Long>>()
        mutex.withLock {
            // WHAT WAS ARMED IS WRITTEN DOWN (metric → the time its signal
            // was set for), and the entry is taken off by the signal itself
            // (onFired). So an entry whose time has passed is an alarm whose
            // signal never arrived — the phone was off, the app was stopped
            // by the system, the signal was lost. Found here, at every
            // start, every re-arm and every return to the app.
            val before = armedAlarms()
            val armed = before.toMutableMap()
            overdueArmed(armed, now, bootedAt).forEach { (id, at) ->
                armed.remove(id)
                alarms.firstOrNull { it.id == id && alarmsOn(it.config) }?.let { neverFired += it to at }
            }
            alarms.forEach { metric ->
                val next = if (alarmsOn(metric.config)) nextAlarmAt(parseAlarmSpecs(metric.config), now) else null
                // A signal that is due this very moment is on its way: its
                // entry stays until it lands (or is found overdue).
                val inFlight = armed[metric.id]?.let { it <= now } == true
                if (next != null) {
                    scheduler.scheduleAlarm(metric.id, next.first)
                    if (!inFlight) {
                        armed[metric.id] = next.first
                        scheduler.scheduleGuardLadder(metric.id, next.first, kind = "fire")
                    }
                } else {
                    scheduler.cancelAlarm(metric.id)
                    scheduler.cancelFireLadder(metric.id)
                    armed.remove(metric.id)
                }
            }
            armed.keys.retainAll(alarms.map { it.id }.toSet())
            if (armed != before) settings.setArmedAlarms(armedAlarmsToJson(armed))
        }
        // A one-shot alarm written off there is switched off: armed once more
        // without it (nothing is overdue the second time round).
        val disarmed = neverFired.count { (metric, at) -> runCatching { onNeverFired(metric, at, now) }.getOrDefault(false) }
        if (disarmed > 0) rescheduleAll()
    }

    /** Caller must hold [mutex]. */
    private suspend fun armedAlarms(): Map<Long, Long> = armedAlarmsFromJson(settings.armedAlarms.first())

    /** Caller must hold [mutex]. The signal for [metricId] has arrived:
     *  the time it was awaited at is taken off — never the NEXT ring's,
     *  which a re-arm may already have written in its place. */
    private suspend fun clearArmedLocked(metricId: Long) {
        val armed = armedAlarms()
        val at = armed[metricId] ?: return
        if (at <= System.currentTimeMillis() + 5_000L) settings.setArmedAlarms(armedAlarmsToJson(armed - metricId))
    }

    /**
     * AN ARMED ALARM'S TIME PASSED AND ITS SIGNAL NEVER CAME ([lateFireVerdict]).
     *
     * The phone was running and it was not long ago: the same signal is
     * sent again, for the time already gone, and it rings now — late, and
     * said to be late in the log. Longer ago than that, ringing would only
     * confuse: it is written into the alarm's history as "did not ring",
     * and a notice says so out loud.
     *
     * THE PHONE WAS OFF at the alarm's time (James, 2026-11-17): it NEVER
     * rings late, however soon it is switched on again. It is written down
     * as did not ring, phone was off, and the notice says the same.
     *
     * True when the alarm was one-shot and has been switched off here: that
     * one occurrence is over, and it must not come round again tomorrow.
     */
    private suspend fun onNeverFired(metric: Metric, at: Long, now: Long): Boolean {
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        val due = fmt.format(java.util.Date(at))
        val verdict = lateFireVerdict(at, now, android.os.SystemClock.elapsedRealtime())
        if (verdict == LateFire.RING_LATE) {
            AlarmLog.append(context, "missed signal: '${metric.name}' was armed for $due and its signal NEVER ARRIVED — sent again, rings now (late)")
            scheduler.scheduleAlarm(metric.id, at)
            return false
        }
        val phoneOff = verdict == LateFire.PHONE_WAS_OFF
        AlarmLog.append(
            context,
            if (phoneOff) "missed alarm: '${metric.name}' was armed for $due and the PHONE WAS OFF then — not rung late, written down as did not ring"
            else "missed signal: '${metric.name}' was armed for $due and its signal NEVER ARRIVED — written down as did not ring",
        )
        logMetricEntry(
            metricId  = metric.id,
            valueText = DID_NOT_RING,
            note      = neverFiredNote(due, phoneOff),
            timestamp = at,
        )
        postAlarmFailedNotification(
            context, metric.id,
            title = "${metric.name.ifBlank { "Alarm" }} did not ring",
            text  = if (phoneOff) "It was set for ${dayAndTime(at, now)}. The phone was off then."
                    else "It was set for ${dayAndTime(at, now)} and never rang.",
        )
        val specs = parseAlarmSpecs(metric.config)
        if (specs.isEmpty() || !specs.all { it is AlarmSpec.Once }) return false
        val fresh = metricRepository.getMetricById(metric.id) ?: metric
        val cfg = runCatching { JSONObject(fresh.config ?: "{}") }.getOrElse { JSONObject() }
        cfg.put("alarmsOn", false)
        metricRepository.updateMetric(fresh.copy(config = cfg.toString()))
        return true
    }

    /** Receiver entry point: an alarm signal arrived for [metricId]. */
    suspend fun onFired(metricId: Long) {
        val metric = metricRepository.getMetricById(metricId)
        if (metric == null) {
            AlarmLog.append(context, "fire: metric $metricId not found")
            runCatching { mutex.withLock { clearArmedLocked(metricId) } }
            return
        }
        if (metric.isArchived || metric.inputType != Metric.InputType.ALARM || !alarmsOn(metric.config)) {
            AlarmLog.append(context, "fire: '${metric.name}' not armed any more (archived=${metric.isArchived}, on=${alarmsOn(metric.config)}) — signal dropped")
            scheduler.cancelAlarm(metricId)
            scheduler.cancelFireLadder(metricId)
            runCatching { mutex.withLock { clearArmedLocked(metricId) } }
            return
        }
        AlarmLog.append(context, "fire: '${metric.name}' exact=${!scheduler.exactGrantMissing()} (${AlarmLog.audioState(context)})")
        val now = System.currentTimeMillis()
        // The recorded label is the ACTUAL ring moment — honest even when the
        // OS delivered late or the ring came from an interval spec.
        val label = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(now))

        ensureLoaded()
        mutex.withLock {
            // THE SAME RING, SIGNALLED TWICE: the alarm's signal and the
            // guard that stands behind it can both arrive (the guard fires
            // the alarm itself when the signal is late). The first makes the
            // ring; the second must not write that ring off and start another.
            _pendingFires.value[metricId]?.let { same ->
                if (!same.timer && same.snoozedUntil == null && now - same.firedAt < DUPLICATE_FIRE_MS) {
                    AlarmLog.append(context, "fire: '${metric.name}' signalled again ${(now - same.firedAt) / 1000}s after it rang — the same ring, nothing new")
                    clearArmedLocked(metricId)
                    return
                }
            }
            // A ring that was never answered gets recorded as missed the moment
            // the next one lands — the gap is data, not something to hide.
            _pendingFires.value[metricId]?.let { stale ->
                scheduler.cancelSnoozeRing(metricId)
                // Whatever the stale ring left up (its snoozed notice, its
                // old ring) goes, so this ring is posted NEW — see onSnoozeRing.
                scheduler.cancelRingGuard(metricId)
                cancelAlarmNotification(context, metricId)
                if (stale.timer) Unit else logMissed(stale, now)
            }
            val (soundUri, soundTitle) = AlarmSounds.resolve(context, metric.config, avoid = lastSound[metricId])
            soundUri?.let { lastSound[metricId] = it }
            _pendingFires.value = _pendingFires.value +
                (metricId to PendingFire(metricId, now, label, soundUri = soundUri, soundTitle = soundTitle))
            persist()
            // ONLY NOW is the alarm no longer "armed and awaited": the ring
            // is on record. A process that dies before this line leaves the
            // armed entry, and the fire ladder fires the alarm again; one
            // that dies after it leaves the pending ring, and the ring
            // ladder — armed here, before any sound is attempted — rings it.
            scheduler.scheduleGuardLadder(metricId, now, kind = "ring")
            clearArmedLocked(metricId)
        }
        val fire = _pendingFires.value[metricId]
        AlarmLog.append(context, "fire: '${metric.name}' rang $label, sound ${fire?.soundTitle} (${fire?.soundUri ?: "phone default"})")
        ring(metricId, metric.name, metric.config, label, fire?.soundUri)
        // One-shot alarms disarm after ringing — the panel tap re-arms for the
        // next occurrence. Only when EVERY spec is one-shot; mixed schedules
        // keep running.
        val specs = parseAlarmSpecs(metric.config)
        if (specs.isNotEmpty() && specs.all { it is AlarmSpec.Once }) {
            // Re-read, not the row from before the ring: ringing takes a
            // moment, and writing the stale copy back would undo anything
            // saved to this alarm meanwhile.
            val fresh = metricRepository.getMetricById(metricId) ?: metric
            val cfg = runCatching { JSONObject(fresh.config ?: "{}") }.getOrElse { JSONObject() }
            cfg.put("alarmsOn", false)
            metricRepository.updateMetric(fresh.copy(config = cfg.toString()))
        }
        rescheduleAll()
    }

    /** A snoozed ring coming back: same pending fire, ring again. */
    suspend fun onSnoozeRing(metricId: Long, from: String = "its signal") {
        ensureLoaded()
        val fire = mutex.withLock {
            val f = _pendingFires.value[metricId]
            if (f == null) {
                AlarmLog.append(context, "snooze over ($from): metric $metricId has no ring pending — answered meanwhile, nothing to ring")
                return
            }
            // The signal that woke a dead process for an overdue snooze can
            // arrive beside [restore], which sends that snooze a signal of
            // its own. The first to land ends the snooze and rings; the
            // second finds it ended and stands down — one ring, not two.
            if (f.snoozedUntil == null && resentByRestore.remove(metricId)) return
            // Likewise the snooze's signal and the guard behind it: whichever
            // lands second finds the ring already back, moments ago.
            if (f.snoozedUntil == null && System.currentTimeMillis() - f.ringingSince < DUPLICATE_FIRE_MS) {
                AlarmLog.append(context, "snooze over ($from): metric $metricId is already ringing again — nothing more to do")
                return
            }
            // The snooze is over either way; a ring stored before snoozes
            // were recorded has no time to clear and rings all the same.
            if (f.snoozedUntil == null) f
            else f.copy(snoozedUntil = null, ringingSince = System.currentTimeMillis()).also {
                _pendingFires.value = _pendingFires.value + (metricId to it)
                persist()
                // Looks for the ring that is due NOW, armed before it is tried.
                scheduler.scheduleGuardLadder(metricId, it.ringingSince, kind = "ring")
            }
        }
        AlarmLog.append(context, "snooze over ($from): metric $metricId rings again")
        // THE RING MUST ARRIVE AS A NEW NOTIFICATION. Posted over the snoozed
        // one it would only be an update, and Android opens a full-screen
        // intent for a notification that is new — so the snoozed one goes
        // first, as it always had by the time a snooze ended.
        cancelAlarmNotification(context, metricId)
        val metric = metricRepository.getMetricById(metricId)
        if (metric == null) {
            // Its alarm is gone from the record: nothing to ring for, and
            // nothing left pending to sit silent on a panel that is not there.
            AlarmLog.append(context, "snooze over: metric $metricId is no longer in the record — ring dropped")
            mutex.withLock { _pendingFires.value = _pendingFires.value - metricId; persist() }
            return
        }
        // A ONE-SHOT ALARM SWITCHES ITSELF OFF THE MOMENT IT RINGS (onFired),
        // so "off" says nothing about its snooze: held to the switch, a
        // snoozed one-shot never came back. For any other alarm, switching
        // it off during the snooze still calls the ring off.
        val specs = parseAlarmSpecs(metric.config)
        val oneShot = specs.isNotEmpty() && specs.all { it is AlarmSpec.Once }
        if (!fire.timer && !alarmsOn(metric.config) && !oneShot) {
            AlarmLog.append(context, "snooze over: '${metric.name}' was switched off — no ring")
            // Called off by its own switch, not a ring that failed: it stays
            // pending as the ring that did sound, for the record's sake.
            mutex.withLock {
                _pendingFires.value[metricId]?.let { f ->
                    _pendingFires.value = _pendingFires.value + (metricId to f.copy(ringingSince = f.heardAt ?: f.firedAt))
                    persist()
                }
            }
            return
        }
        ring(metricId, metric.name, metric.config, fire.timeLabel, fire.soundUri)
    }

    /**
     * THE RING GUARD. A little after every ring starts, and each minute
     * while it should be sounding, a signal lands here and asks the one
     * question that matters: is anything actually sounding? If not — the
     * service refused, killed, or never started — the ring is started
     * again, and the notification re-posted NEW so the full-screen intent
     * puts the alarm screen up (which, in front, can start the service
     * itself). It stands down once the ring is answered, snoozed, or has
     * gone unanswered for [AlarmRingService.MAX_RING_MS].
     */
    suspend fun onRingGuard(metricId: Long) {
        ensureLoaded()
        val now = System.currentTimeMillis()
        // A snooze is being taken this instant: the ring was just silenced
        // on purpose and its snooze time is about to be written. Read as
        // "should be ringing and is not", the guard used to start the ring
        // again the moment after Snooze was pressed.
        if (metricId in snoozing) { AlarmLog.append(context, "guard: metric $metricId is being snoozed — standing down"); return }
        // Read under the lock: whatever is changing this ring has finished.
        var armedAt: Long? = null
        val fire = mutex.withLock {
            armedAt = armedAlarms()[metricId]
            _pendingFires.value[metricId]
        }
        val awaited = armedAt
        if (fire == null && awaited != null && awaited <= now) {
            // THE ALARM'S TIME HAS COME AND ITS OWN SIGNAL HAS NOT: this
            // look, set beside it, fires the alarm itself.
            AlarmLog.append(context, "guard: metric $metricId was armed for ${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(awaited))} and its signal HAS NOT ARRIVED — firing it from the guard")
            onFired(metricId)
            return
        }
        when (guardVerdict(fire, now)) {
            GuardVerdict.ANSWERED -> return   // nothing due, nothing pending: all well
            GuardVerdict.SNOOZE_WAITING -> return   // the snooze has its own ladder

            GuardVerdict.SNOOZE_OVERDUE -> {
                // THE SNOOZE IS OVER AND NOTHING HAS RUNG: its own signal
                // did not arrive. This one did, so the ring starts from here.
                AlarmLog.append(context, "guard: metric $metricId's snooze ended and its signal HAS NOT RUNG — ringing from the guard")
                onSnoozeRing(metricId, from = "the guard")
                return
            }
            GuardVerdict.PAST_CAP -> { AlarmLog.append(context, "guard: metric $metricId unanswered past the cap — standing down"); return }
            GuardVerdict.CHECK_SOUND -> Unit
        }
        if (AlarmRingService.playing(metricId)) {
            scheduler.scheduleRingGuard(metricId, now + GUARD_EVERY_MS)
            return
        }
        AlarmLog.append(context, "guard: metric $metricId should be ringing and is NOT — starting it again")
        val metric = metricRepository.getMetricById(metricId) ?: return
        cancelAlarmNotification(context, metricId)
        ring(metricId, metric.name, metric.config, fire!!.timeLabel, fire.soundUri)
    }

    /**
     * THE ALARM SCREEN'S OWN CHANCE: it is on screen (a full-screen intent
     * put it there), so the app is in front and may start the ring service
     * however the signal that fired got treated. Called when it shows a
     * ring that is not sounding.
     */
    suspend fun ringIfSilent(metricId: Long) {
        ensureLoaded()
        if (metricId in snoozing) return
        val fire = mutex.withLock { _pendingFires.value[metricId] } ?: return
        if (guardVerdict(fire, System.currentTimeMillis()) != GuardVerdict.CHECK_SOUND) return
        if (AlarmRingService.playing(metricId)) return
        val metric = metricRepository.getMetricById(metricId) ?: return
        AlarmLog.append(context, "screen: '${metric.name}' shown with nothing sounding — starting the ring from the screen")
        ring(metricId, metric.name, metric.config, fire.timeLabel, fire.soundUri)
    }

    /** Snooze the current ring: quiet now, ring again in [minutes]. The pending
     *  fire (and so the latency clock) is untouched — snoozing is not answering. */
    suspend fun snooze(metricId: Long, minutes: Int) {
        // Said first, so nothing that checks on the ring (the guard, the
        // alarm screen) takes the silence that follows for a failed ring.
        snoozing += metricId
        try { snoozeNow(metricId, minutes) } finally { snoozing -= metricId }
    }

    /** Rings being snoozed right now — see [snooze] and [onRingGuard]. */
    private val snoozing: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private suspend fun snoozeNow(metricId: Long, minutes: Int) {
        // QUIET FIRST, unconditionally — see stopRinging.
        stopRinging(metricId)
        AlarmLog.append(context, "snooze: metric $metricId for $minutes min")
        // A SNOOZE HALF DONE IS AN ALARM THAT NEVER RINGS AGAIN: silenced
        // above, and nothing scheduled to bring it back. The ring screen
        // closes as it asks for the snooze, which cancels the scope it asked
        // from — so from here it runs to the end regardless.
        withContext(NonCancellable) {
            ensureLoaded()
            val until = mutex.withLock {
                val f = _pendingFires.value[metricId]
                if (f == null) {
                    AlarmLog.append(context, "snooze: metric $metricId has NO RING PENDING — silenced, and nothing to bring back")
                    return@withContext
                }
                val now = System.currentTimeMillis()
                val until = now + minutes * 60_000L
                _pendingFires.value = _pendingFires.value +
                    (metricId to f.copy(snoozeTimes = f.snoozeTimes + now, snoozedUntil = until))
                resentByRestore -= metricId
                persist()
                // Armed under the lock, so an Off pressed at the same moment
                // is wholly before this (nothing to snooze) or wholly after
                // (and cancels it) — never a ring left scheduled for an
                // alarm that was answered.
                armSnooze(metricId, until)
                until
            }
            awaitRingNotificationGone(metricId)
            showSnoozed(metricId, until)
        }
    }

    /**
     * The ring service's notification is taken down by the system a moment
     * AFTER the service is told to stop, and by id — the id the snoozed
     * notification is about to use. Posted too soon, the snoozed one would
     * be the one removed. So: wait until the ring's is gone (bounded — a
     * notification that will not go is no reason to show nothing).
     */
    private suspend fun awaitRingNotificationGone(metricId: Long) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val id = notificationId(metricId, true)
        repeat(20) {
            val up = runCatching { mgr.activeNotifications.any { it.id == id } }.getOrDefault(false)
            if (!up) return
            delay(50L)
        }
    }

    /**
     * Puts up "Snoozed until HH:mm" — under the lock, and only while that
     * snooze is still the one on record. An Off beside it (a tap on this
     * very notification can start a dead process, with [restore] running
     * alongside) then either finds the notification and clears it, or has
     * already ended the alarm and nothing is shown.
     */
    private suspend fun showSnoozed(metricId: Long, until: Long) {
        val metric = metricRepository.getMetricById(metricId)
        val label = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(until))
        mutex.withLock {
            if (_pendingFires.value[metricId]?.snoozedUntil != until) return
            postSnoozedNotification(
                context, metricId,
                metricName = metric?.name?.ifBlank { null } ?: "Alarm",
                untilLabel = label,
                message    = alarmMessage(metric?.config),
            )
        }
    }

    /** The last sound each alarm played, so random never repeats back to back. */
    private val lastSound = java.util.concurrent.ConcurrentHashMap<Long, String>()

    /**
     * STOP THE RING — first, and whatever else is true. The sound, the
     * notification, both ways a ring can have been started. Nothing here
     * asks whether this process knows of a pending ring: not knowing was
     * exactly how an alarm rang on until the phone was switched off.
     */
    fun stopRinging(metricId: Long) {
        // The one ring service plays one ring. When this process KNOWS it is
        // sounding for another alarm, that one is not this answer's to
        // silence (a discarded timer used to cut off a ringing alarm). Not
        // knowing — a fresh process — still stops whatever is sounding.
        val other = AlarmRingService.playingMetricId?.takeIf { it != metricId }
        if (other == null) {
            AlarmRingService.stop(context)
            AlarmSoundPlayer.stop()
        } else AlarmLog.append(context, "stop: metric $metricId answered while metric $other is the one sounding — its ring goes on")
        scheduler.cancelRingGuard(metricId)
        cancelAlarmNotification(context, metricId)
    }

    /** The guard's first look comes this long after a ring starts, then every [GUARD_EVERY_MS]. */
    private val GUARD_FIRST_MS = 30_000L
    private val GUARD_EVERY_MS = 60_000L

    private fun ring(metricId: Long, name: String, config: String?, label: String, soundUri: String?) {
        // A timer's ring says what finished; it has no message or snooze of
        // its own to read out of the config.
        val timer = _pendingFires.value[metricId]?.timer == true
        val message = if (timer) "Timer done · $label" else alarmMessage(config)
        val snoozes = if (timer) emptyList() else alarmSnoozeMinutes(config)
        // Null sound = the phone's default tone (SYSTEM, or no library).
        val started = AlarmRingService.start(
            context, metricId, name, label,
            message, snoozes, soundUri,
        )
        if (!started) {
            // Android refused the foreground start (an inexact alarm, say):
            // ring the old way rather than not at all — LOOPING, in this
            // process, for as long as it lives; the notification's
            // full-screen intent puts the alarm screen up, which starts
            // the service from the front; the guard checks in 30 s.
            AlarmLog.append(context, "ring: '$name' falling back to the in-process player")
            postAlarmNotification(
                context, metricId, name, label,
                message       = message,
                snoozeMinutes = snoozes,
            )
            if (AlarmSoundPlayer.play(context, soundUri, loop = true)) {
                AlarmRingService.reportSounding(metricId)
            }
        }
        // THE GUARD: whatever happened above, something checks on it soon.
        scheduler.scheduleRingGuard(metricId, System.currentTimeMillis() + GUARD_FIRST_MS)
        // UP ON SCREEN NOW when Android lets us start it directly (eumeter in
        // front). Otherwise the full-screen intent does it over the lock
        // screen, and the heads-up does it while the phone is in use.
        runCatching {
            context.startActivity(
                android.content.Intent(context, com.eumeter.app.AlarmRingActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** " · 🔊 Oxygen" — which sound the ring played, for the record. */
    private fun soundNote(fire: PendingFire): String =
        fire.soundTitle?.let { " · \uD83D\uDD0A $it" } ?: ""

    /** Logs the response to a pending ring. Returns the entry id, or null if nothing was ringing. */
    suspend fun respond(metricId: Long): Long? {
        // OFF MEANS OFF: silence first, before any bookkeeping can bail out.
        stopRinging(metricId)
        scheduler.cancelSnoozeRing(metricId)
        AlarmLog.append(context, "off: metric $metricId")
        ensureLoaded()
        val fire = mutex.withLock {
            val f = _pendingFires.value[metricId] ?: return null
            _pendingFires.value = _pendingFires.value - metricId
            persist()
            clearSnoozeLocked(f)
            f
        }
        val now = System.currentTimeMillis()
        if (fire.timer) {
            // The run is the record, and the timer engine writes it.
            timerEngine.get().onRingEnded(metricId, offAt = now)
            return null
        }
        val latencySecs = ((now - fire.firedAt) / 1000L).coerceAtLeast(0L)
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        val offAt = fmt.format(java.util.Date(now))
        // ONE entry for the whole episode — ring, every snooze, final off.
        // Snoozes are steps inside this event, never separate alarms.
        val snoozed = if (fire.snoozeTimes.isEmpty()) ""
            else " · snoozed " + fire.snoozeTimes.joinToString(", ") { fmt.format(java.util.Date(it)) }
        val entryId = logMetricEntry(
            metricId  = metricId,
            valueInt  = latencySecs,
            valueText = "off",
            note      = "⏰ rang ${fire.timeLabel}$snoozed · off at $offAt${soundNote(fire)}",
            timestamp = fire.firedAt,
        )
        // ROUTINES hear of it only now: silent, answered and written down.
        // Never waits, never throws (AlarmAnswers).
        AlarmAnswers.tell(AlarmAnswers.Answer(metricId, fire.firedAt, now))
        return entryId
    }

    /** Explicitly writes a pending ring off as missed (panel ✕ button). */
    suspend fun dismissAsMissed(metricId: Long) {
        stopRinging(metricId)
        scheduler.cancelSnoozeRing(metricId)
        AlarmLog.append(context, "no response: metric $metricId written off by hand")
        ensureLoaded()
        val fire = mutex.withLock {
            val f = _pendingFires.value[metricId] ?: return
            _pendingFires.value = _pendingFires.value - metricId
            persist()
            clearSnoozeLocked(f)
            f
        }
        if (fire.timer) timerEngine.get().onRingEnded(metricId, offAt = null)
        else logMissed(fire, System.currentTimeMillis())
    }

    /**
     * A TIMER'S COUNTDOWN FINISHED: ring it as an alarm rings — the same
     * service, notification, screen and guard — from the signal that just
     * arrived as an exact alarm. [label] is the length that ran ("10:00").
     */
    suspend fun ringTimer(metricId: Long, name: String, config: String?, label: String) {
        ensureLoaded()
        val now = System.currentTimeMillis()
        val fire = mutex.withLock {
            // Anything this timer left up goes, so the ring is posted NEW
            // and its full-screen intent opens.
            cancelAlarmNotification(context, metricId)
            val (soundUri, soundTitle) = AlarmSounds.resolve(context, config, avoid = lastSound[metricId])
            soundUri?.let { lastSound[metricId] = it }
            val f = PendingFire(metricId, now, label, soundUri = soundUri, soundTitle = soundTitle, timer = true)
            _pendingFires.value = _pendingFires.value + (metricId to f)
            persist()
            scheduler.scheduleGuardLadder(metricId, now, kind = "ring")
            f
        }
        ring(metricId, name, config, label, fire.soundUri)
    }

    /** A finished timer's ring ended with nothing to record (its run was
     *  discarded): silence it and forget it. */
    suspend fun endTimerRing(metricId: Long) {
        stopRinging(metricId)
        ensureLoaded()
        mutex.withLock {
            if (_pendingFires.value[metricId]?.timer != true) return
            _pendingFires.value = _pendingFires.value - metricId
            persist()
        }
    }

    /**
     * Caller must hold [mutex], having just ended [fire]. A snooze arms its
     * ring and posts its notification under the lock, so either may have
     * appeared AFTER the unconditional silence an answer opens with; taken
     * down again here, an answered alarm leaves neither behind.
     */
    private fun clearSnoozeLocked(fire: PendingFire) {
        if (fire.snoozedUntil == null) return
        scheduler.cancelSnoozeRing(fire.metricId)
        cancelAlarmNotification(context, fire.metricId)
    }

    /**
     * The unanswered ring's one entry. "NO RESPONSE" IS ONLY EVER WRITTEN
     * FOR A RING THAT SOUNDED: one that was due and never made a sound — a
     * snooze that did not come back, a ring whose sound never started — is
     * written as "did not ring", and a notice says so out loud. James
     * learned of a silent snooze from the silence, and the history called
     * it "no response" (2026-11-17).
     */
    private suspend fun logMissed(fire: PendingFire, now: Long, phoneWasOff: Boolean = false) {
        // What the ring service reported may not have reached the stored ring yet.
        val heard = AlarmRingService.lastSounded?.takeIf { it.first == fire.metricId }?.second
        val f = if (heard != null && heard > (fire.heardAt ?: 0L)) fire.copy(heardAt = heard) else fire
        val outcome = unansweredOutcome(f, now)
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        logMetricEntry(
            metricId  = f.metricId,
            valueText = if (outcome is Unanswered.DidNotRing) DID_NOT_RING else "missed",
            note      = unansweredNote(f, outcome) { fmt.format(java.util.Date(it)) } +
                (if (phoneWasOff && outcome is Unanswered.DidNotRing) PHONE_WAS_OFF_NOTE else "") + soundNote(f),
            timestamp = f.firedAt,
        )
        if (outcome is Unanswered.DidNotRing) {
            val name = metricRepository.getMetricById(f.metricId)?.name?.ifBlank { null } ?: "Alarm"
            AlarmLog.append(context, "did not ring: '$name' was due ${fmt.format(java.util.Date(outcome.dueAt))} and no sound ever started")
            postAlarmFailedNotification(
                context, f.metricId,
                title = "$name did not ring",
                text  = if (phoneWasOff && outcome.afterSnooze) "Snoozed until ${dayAndTime(outcome.dueAt, now)}. The phone was off then."
                        else if (outcome.afterSnooze) "Snoozed until ${dayAndTime(outcome.dueAt, now)} — it never rang again."
                        else "It was due ${dayAndTime(outcome.dueAt, now)} and never made a sound.",
            )
        }
    }

    /** "07:10", or "Mon 07:10" when that was not today. */
    private fun dayAndTime(at: Long, now: Long): String {
        val a = Calendar.getInstance().apply { timeInMillis = at }
        val n = Calendar.getInstance().apply { timeInMillis = now }
        val sameDay = a.get(Calendar.YEAR) == n.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR)
        return java.text.SimpleDateFormat(if (sameDay) "HH:mm" else "EEE HH:mm", java.util.Locale.US).format(java.util.Date(at))
    }

    /** Caller must hold [mutex]. */
    private suspend fun persist() {
        settings.setPendingAlarmFires(pendingFiresToJson(_pendingFires.value.values))
    }
}

/** How long after its time a snooze still rings when the phone was off (or
 *  the process dead) at the moment; beyond it the ring is logged as missed. */
internal const val SNOOZE_LATE_RING_MS = 60 * 60_000L

/** A second signal for an alarm this soon after it rang is the same ring. */
internal const val DUPLICATE_FIRE_MS = 45_000L

/** A snooze this far past its time, found when the app comes to the front,
 *  has been failed by both its signals and is rung (or written off) there. */
internal const val OVERDUE_SNOOZE_MS = 45_000L

/** The front-of-app audit runs at most this often. */
internal const val OPEN_AUDIT_EVERY_MS = 30_000L

/** An armed alarm's signal is given this long to land before it counts as lost. */
internal const val FIRE_GRACE_MS = 90_000L

/** A lost alarm signal found this soon after its time still rings (late) —
 *  on a phone that was running then; found later, or on a phone that was
 *  off at the time, it is only recorded and announced ([lateFireVerdict]). */
internal const val LATE_FIRE_RING_MS = 30 * 60_000L

/** The entry value of a ring that was due and never sounded. */
internal const val DID_NOT_RING = "did not ring"

/** Added to a "did not ring" note when the phone was off at the time. */
internal const val PHONE_WAS_OFF_NOTE = " · phone was off"

/**
 * The armed alarms whose time has passed without their signal. One armed
 * for before [bootedAt] (the wall-clock moment this run of the phone began)
 * gets no grace: its signal died with the restart and is not on its way.
 */
internal fun overdueArmed(armed: Map<Long, Long>, now: Long, bootedAt: Long = Long.MIN_VALUE): Map<Long, Long> =
    armed.filterValues { now - it > FIRE_GRACE_MS || it < bootedAt }

/**
 * WAS THE PHONE OFF AT [at]? It was when the phone has been up ([upForMs],
 * time since boot, sleep included) for less long than [at] is ago: this run
 * of the phone began after that moment. However the miss is found — the
 * boot receiver, the app starting, the check on open — the answer is the same.
 */
internal fun phoneWasOffAt(at: Long, now: Long, upForMs: Long): Boolean = upForMs >= 0 && now - at > upForMs

/** What becomes of an armed alarm whose time passed without its signal. */
internal enum class LateFire { RING_LATE, PHONE_WAS_OFF, TOO_LATE }

/**
 * A phone that was OFF at the alarm's time never rings late — found at boot,
 * it is recorded and announced, nothing more (James, 2026-11-17). A phone
 * that was running and lost the signal rings late within [LATE_FIRE_RING_MS];
 * later than that it too is only recorded and announced.
 */
internal fun lateFireVerdict(dueAt: Long, now: Long, upForMs: Long): LateFire = when {
    phoneWasOffAt(dueAt, now, upForMs) -> LateFire.PHONE_WAS_OFF
    now - dueAt <= LATE_FIRE_RING_MS   -> LateFire.RING_LATE
    else                               -> LateFire.TOO_LATE
}

/** The history note of an armed alarm that was never signalled; [due] is its "HH:mm". */
internal fun neverFiredNote(due: String, phoneWasOff: Boolean): String =
    "⏰ due $due · did not ring" + if (phoneWasOff) PHONE_WAS_OFF_NOTE else ""

internal fun armedAlarmsToJson(armed: Map<Long, Long>): String =
    JSONObject().apply { armed.forEach { (id, at) -> put(id.toString(), at) } }.toString()

internal fun armedAlarmsFromJson(json: String?): Map<Long, Long> = runCatching {
    val o = JSONObject(json ?: "{}")
    o.keys().asSequence().mapNotNull { k -> k.toLongOrNull()?.let { it to o.getLong(k) } }.toMap()
}.getOrElse { emptyMap() }

/** What the ring guard finds when it looks at a ring. */
internal enum class GuardVerdict {
    /** No ring pending: it was answered. */
    ANSWERED,
    /** Snoozed, and the snooze has not ended. */
    SNOOZE_WAITING,
    /** Snoozed, the snooze HAS ended, and the ring has not come back. */
    SNOOZE_OVERDUE,
    /** Unanswered for longer than a ring goes on. */
    PAST_CAP,
    /** Should be sounding right now: check that it is. */
    CHECK_SOUND,
}

internal fun guardVerdict(f: AlarmEngine.PendingFire?, now: Long): GuardVerdict {
    if (f == null) return GuardVerdict.ANSWERED
    val until = f.snoozedUntil
    return when {
        until != null && until <= now -> GuardVerdict.SNOOZE_OVERDUE
        until != null -> GuardVerdict.SNOOZE_WAITING
        now - f.ringingSince > AlarmRingService.MAX_RING_MS -> GuardVerdict.PAST_CAP
        else -> GuardVerdict.CHECK_SOUND
    }
}

/** How a ring that ended with no answer is written down. */
internal sealed class Unanswered {
    /** It sounded, and nobody answered. */
    object NoResponse : Unanswered()
    /** It was due at [dueAt] and no sound ever started. */
    data class DidNotRing(val dueAt: Long, val afterSnooze: Boolean) : Unanswered()
}

internal fun unansweredOutcome(f: AlarmEngine.PendingFire, now: Long): Unanswered {
    val until = f.snoozedUntil
    val heard = f.heardAt
    return when {
        // Still marked snoozed after the snooze ended: the ring never came back.
        until != null && until <= now -> Unanswered.DidNotRing(until, afterSnooze = true)
        // Written off while the snooze was still running: the ring before it sounded.
        until != null -> Unanswered.NoResponse
        // Due (first ring, or back from a snooze) and no sound confirmed since.
        heard == null || heard < f.ringingSince ->
            Unanswered.DidNotRing(f.ringingSince, afterSnooze = f.snoozeTimes.isNotEmpty())
        else -> Unanswered.NoResponse
    }
}

/** The history note of an unanswered ring; [hhmm] formats a moment. */
internal fun unansweredNote(f: AlarmEngine.PendingFire, outcome: Unanswered, hhmm: (Long) -> String): String {
    val snoozed = if (f.snoozeTimes.isEmpty()) "" else " · snoozed " + f.snoozeTimes.joinToString(", ") { hhmm(it) }
    return when (outcome) {
        is Unanswered.NoResponse -> "⏰ rang ${f.timeLabel}$snoozed · no response"
        is Unanswered.DidNotRing ->
            if (outcome.afterSnooze) "⏰ rang ${f.timeLabel}$snoozed · did not ring again at ${hhmm(outcome.dueAt)}"
            else "⏰ due ${f.timeLabel} · did not ring"
    }
}

internal fun exitReasonName(reason: Int): String = when (reason) {
    1 -> "exit-self"; 2 -> "signaled"; 3 -> "low-memory"; 4 -> "crash"; 5 -> "native-crash"
    6 -> "anr"; 7 -> "initialization-failure"; 8 -> "permission-change"; 9 -> "excessive-resource-usage"
    10 -> "user-requested (force stop or swiped away)"; 11 -> "user-stopped"; 12 -> "dependency-died"
    13 -> "other (killed by the system)"; 14 -> "freezer"; 15 -> "package-state-change"; 16 -> "package-updated"
    else -> "unknown($reason)"
}

/** Where a persisted snooze stands when the pending rings are read back. */
internal enum class SnoozeStanding { WAITING, DUE, LAPSED }

internal fun snoozeStanding(snoozedUntil: Long, now: Long): SnoozeStanding = when {
    snoozedUntil > now                        -> SnoozeStanding.WAITING
    now - snoozedUntil <= SNOOZE_LATE_RING_MS -> SnoozeStanding.DUE
    else                                      -> SnoozeStanding.LAPSED
}

/** The pending rings as stored in DataStore (`pending_alarm_fires`). */
internal fun pendingFiresToJson(fires: Collection<AlarmEngine.PendingFire>): String {
    val arr = JSONArray()
    fires.forEach { f ->
        arr.put(JSONObject().apply {
            put("metricId", f.metricId)
            put("firedAt", f.firedAt)
            put("timeLabel", f.timeLabel)
            f.soundUri?.let { put("soundUri", it) }
            f.soundTitle?.let { put("soundTitle", it) }
            if (f.snoozeTimes.isNotEmpty()) put("snoozeTimes", JSONArray(f.snoozeTimes))
            f.snoozedUntil?.let { put("snoozedUntil", it) }
            put("ringingSince", f.ringingSince)
            if (f.timer) put("timer", true)
            // Always written (-1 = no sound confirmed): a stored ring WITHOUT
            // the key predates it, and is taken to have sounded.
            put("heardAt", f.heardAt ?: -1L)
        })
    }
    return arr.toString()
}

/** Reads [pendingFiresToJson] back. A value written before a field existed
 *  simply lacks its key — a ring stored without `snoozedUntil` is not
 *  snoozed. Anything unreadable is no pending rings. */
internal fun pendingFiresFromJson(json: String): Map<Long, AlarmEngine.PendingFire> = runCatching {
    val arr = JSONArray(json)
    (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        AlarmEngine.PendingFire(
            metricId    = o.getLong("metricId"),
            firedAt     = o.getLong("firedAt"),
            timeLabel   = o.optString("timeLabel", "?"),
            snoozeTimes = o.optJSONArray("snoozeTimes")?.let { arr2 ->
                (0 until arr2.length()).map { arr2.getLong(it) }
            } ?: emptyList(),
            soundUri    = o.optString("soundUri", "").ifBlank { null },
            soundTitle  = o.optString("soundTitle", "").ifBlank { null },
            snoozedUntil = if (o.has("snoozedUntil") && !o.isNull("snoozedUntil")) o.getLong("snoozedUntil") else null,
            ringingSince = o.optLong("ringingSince", o.getLong("firedAt")),
            timer        = o.optBoolean("timer", false),
            heardAt      = if (o.has("heardAt")) o.getLong("heardAt").takeIf { it >= 0 }
                           else o.optLong("ringingSince", o.getLong("firedAt")),
        )
    }.associateBy { it.metricId }
}.getOrElse { emptyMap() }

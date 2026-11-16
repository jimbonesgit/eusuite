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
    ) {
        val snoozeCount: Int get() = snoozeTimes.size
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
        // Whatever goes wrong settling a snooze, the alarms themselves
        // still get re-armed below.
        runCatching { settleSnoozes() }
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
        run {
            loaded = true
            val json = settings.pendingAlarmFires.first() ?: return@run
            _pendingFires.value = pendingFiresFromJson(json)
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
     * "Rings now" is the SAME SIGNAL, set for a time already gone, which
     * AlarmManager delivers at once. Not a ring started from here: this
     * runs at boot and at any process start, where Android may refuse the
     * ring service; a ring that arrives as an alarm is allowed it.
     */
    private suspend fun settleSnoozes() {
        val now = System.currentTimeMillis()
        val waiting = ArrayList<PendingFire>()
        val lapsed = ArrayList<PendingFire>()
        mutex.withLock {
            // Every (re)arm and cancel below is done under the lock: an Off
            // landing beside this either comes after and cancels it, or has
            // already ended the alarm and it is not here to be armed.
            _pendingFires.value.values.forEach { f ->
                val until = f.snoozedUntil ?: return@forEach
                when (snoozeStanding(until, now)) {
                    SnoozeStanding.WAITING -> {
                        scheduler.scheduleSnoozeRing(f.metricId, until)
                        waiting += f
                    }
                    SnoozeStanding.DUE -> {
                        scheduler.scheduleSnoozeRing(f.metricId, until)
                        resentByRestore += f.metricId
                    }
                    SnoozeStanding.LAPSED -> {
                        scheduler.cancelSnoozeRing(f.metricId)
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
        waiting.forEach { f -> runCatching { showSnoozed(f.metricId, f.snoozedUntil ?: return@forEach) } }
        lapsed.forEach { f -> runCatching { if (!f.timer) logMissed(f) } }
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
        val metrics = metricRepository.observeActive().first()
        metrics.filter { it.inputType == Metric.InputType.ALARM }.forEach { metric ->
            val next = if (alarmsOn(metric.config)) nextAlarmAt(parseAlarmSpecs(metric.config)) else null
            if (next != null) scheduler.scheduleAlarm(metric.id, next.first)
            else scheduler.cancelAlarm(metric.id)
        }
    }

    /** Receiver entry point: an alarm signal arrived for [metricId]. */
    suspend fun onFired(metricId: Long) {
        val metric = metricRepository.getMetricById(metricId)
        if (metric == null) { AlarmLog.append(context, "fire: metric $metricId not found"); return }
        if (metric.isArchived || metric.inputType != Metric.InputType.ALARM || !alarmsOn(metric.config)) {
            AlarmLog.append(context, "fire: '${metric.name}' not armed any more (archived=${metric.isArchived}, on=${alarmsOn(metric.config)}) — signal dropped")
            scheduler.cancelAlarm(metricId)
            return
        }
        AlarmLog.append(context, "fire: '${metric.name}' exact=${!scheduler.exactGrantMissing()} (${AlarmLog.audioState(context)})")
        val now = System.currentTimeMillis()
        // The recorded label is the ACTUAL ring moment — honest even when the
        // OS delivered late or the ring came from an interval spec.
        val label = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(now))

        ensureLoaded()
        mutex.withLock {
            // A ring that was never answered gets recorded as missed the moment
            // the next one lands — the gap is data, not something to hide.
            _pendingFires.value[metricId]?.let { stale ->
                scheduler.cancelSnoozeRing(metricId)
                // Whatever the stale ring left up (its snoozed notice, its
                // old ring) goes, so this ring is posted NEW — see onSnoozeRing.
                cancelAlarmNotification(context, metricId)
                logMissed(stale)
            }
            val (soundUri, soundTitle) = AlarmSounds.resolve(context, metric.config, avoid = lastSound[metricId])
            soundUri?.let { lastSound[metricId] = it }
            _pendingFires.value = _pendingFires.value +
                (metricId to PendingFire(metricId, now, label, soundUri = soundUri, soundTitle = soundTitle))
            persist()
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
    suspend fun onSnoozeRing(metricId: Long) {
        ensureLoaded()
        val fire = mutex.withLock {
            val f = _pendingFires.value[metricId] ?: return
            // The signal that woke a dead process for an overdue snooze can
            // arrive beside [restore], which sends that snooze a signal of
            // its own. The first to land ends the snooze and rings; the
            // second finds it ended and stands down — one ring, not two.
            if (f.snoozedUntil == null && resentByRestore.remove(metricId)) return
            // The snooze is over either way; a ring stored before snoozes
            // were recorded has no time to clear and rings all the same.
            if (f.snoozedUntil == null) f
            else f.copy(snoozedUntil = null, ringingSince = System.currentTimeMillis()).also {
                _pendingFires.value = _pendingFires.value + (metricId to it)
                persist()
            }
        }
        AlarmLog.append(context, "snooze over: metric $metricId rings again")
        // THE RING MUST ARRIVE AS A NEW NOTIFICATION. Posted over the snoozed
        // one it would only be an update, and Android opens a full-screen
        // intent for a notification that is new — so the snoozed one goes
        // first, as it always had by the time a snooze ended.
        cancelAlarmNotification(context, metricId)
        val metric = metricRepository.getMetricById(metricId) ?: return
        // A ONE-SHOT ALARM SWITCHES ITSELF OFF THE MOMENT IT RINGS (onFired),
        // so "off" says nothing about its snooze: held to the switch, a
        // snoozed one-shot never came back. For any other alarm, switching
        // it off during the snooze still calls the ring off.
        val specs = parseAlarmSpecs(metric.config)
        val oneShot = specs.isNotEmpty() && specs.all { it is AlarmSpec.Once }
        if (!fire.timer && !alarmsOn(metric.config) && !oneShot) { AlarmLog.append(context, "snooze over: '${metric.name}' was switched off — no ring"); return }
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
        val fire = _pendingFires.value[metricId]
        val now = System.currentTimeMillis()
        if (fire == null) { AlarmLog.append(context, "guard: metric $metricId answered — standing down"); return }
        if (fire.snoozedUntil != null) { AlarmLog.append(context, "guard: metric $metricId snoozed — standing down"); return }
        if (now - fire.ringingSince > AlarmRingService.MAX_RING_MS) {
            AlarmLog.append(context, "guard: metric $metricId unanswered past the cap — standing down")
            return
        }
        if (AlarmRingService.playing(metricId)) {
            scheduler.scheduleRingGuard(metricId, now + GUARD_EVERY_MS)
            return
        }
        AlarmLog.append(context, "guard: metric $metricId should be ringing and is NOT — starting it again")
        val metric = metricRepository.getMetricById(metricId) ?: return
        cancelAlarmNotification(context, metricId)
        ring(metricId, metric.name, metric.config, fire.timeLabel, fire.soundUri)
    }

    /**
     * THE ALARM SCREEN'S OWN CHANCE: it is on screen (a full-screen intent
     * put it there), so the app is in front and may start the ring service
     * however the signal that fired got treated. Called when it shows a
     * ring that is not sounding.
     */
    suspend fun ringIfSilent(metricId: Long) {
        ensureLoaded()
        val fire = _pendingFires.value[metricId] ?: return
        if (fire.snoozedUntil != null) return
        if (System.currentTimeMillis() - fire.ringingSince > AlarmRingService.MAX_RING_MS) return
        if (AlarmRingService.playing(metricId)) return
        val metric = metricRepository.getMetricById(metricId) ?: return
        AlarmLog.append(context, "screen: '${metric.name}' shown with nothing sounding — starting the ring from the screen")
        ring(metricId, metric.name, metric.config, fire.timeLabel, fire.soundUri)
    }

    /** Snooze the current ring: quiet now, ring again in [minutes]. The pending
     *  fire (and so the latency clock) is untouched — snoozing is not answering. */
    suspend fun snooze(metricId: Long, minutes: Int) {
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
                val f = _pendingFires.value[metricId] ?: return@withContext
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
                scheduler.scheduleSnoozeRing(metricId, until)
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
        AlarmRingService.stop(context)
        AlarmSoundPlayer.stop()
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
            AlarmSoundPlayer.play(context, soundUri, loop = true)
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
        return logMetricEntry(
            metricId  = metricId,
            valueInt  = latencySecs,
            valueText = "off",
            note      = "⏰ rang ${fire.timeLabel}$snoozed · off at $offAt${soundNote(fire)}",
            timestamp = fire.firedAt,
        )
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
        else logMissed(fire)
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

    private suspend fun logMissed(fire: PendingFire) {
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        val snoozed = if (fire.snoozeTimes.isEmpty()) ""
            else " · snoozed " + fire.snoozeTimes.joinToString(", ") { fmt.format(java.util.Date(it)) }
        logMetricEntry(
            metricId  = fire.metricId,
            valueText = "missed",
            note      = "⏰ rang ${fire.timeLabel}$snoozed · no response${soundNote(fire)}",
            timestamp = fire.firedAt,
        )
    }

    /** Caller must hold [mutex]. */
    private suspend fun persist() {
        settings.setPendingAlarmFires(pendingFiresToJson(_pendingFires.value.values))
    }
}

/** How long after its time a snooze still rings when the phone was off (or
 *  the process dead) at the moment; beyond it the ring is logged as missed. */
internal const val SNOOZE_LATE_RING_MS = 60 * 60_000L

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
        )
    }.associateBy { it.metricId }
}.getOrElse { emptyMap() }

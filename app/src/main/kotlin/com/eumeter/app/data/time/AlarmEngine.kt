package com.eumeter.app.data.time

import android.content.Context
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    ) {
        val snoozeCount: Int get() = snoozeTimes.size
    }

    private val mutex = Mutex()
    private val _pendingFires = MutableStateFlow<Map<Long, PendingFire>>(emptyMap())
    val pendingFires: StateFlow<Map<Long, PendingFire>> = _pendingFires.asStateFlow()

    /** Called once from EumeterApplication (and after boot). */
    suspend fun restore() {
        mutex.withLock {
            val json = settings.pendingAlarmFires.first() ?: return@withLock
            _pendingFires.value = runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    PendingFire(
                        metricId    = o.getLong("metricId"),
                        firedAt     = o.getLong("firedAt"),
                        timeLabel   = o.optString("timeLabel", "?"),
                        snoozeTimes = o.optJSONArray("snoozeTimes")?.let { arr2 ->
                            (0 until arr2.length()).map { arr2.getLong(it) }
                        } ?: emptyList(),
                    )
                }.associateBy { it.metricId }
            }.getOrElse { emptyMap() }
        }
        rescheduleAll()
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
        val metric = metricRepository.getMetricById(metricId) ?: return
        if (metric.isArchived || metric.inputType != Metric.InputType.ALARM || !alarmsOn(metric.config)) {
            scheduler.cancelAlarm(metricId)
            return
        }
        val now = System.currentTimeMillis()
        // The recorded label is the ACTUAL ring moment — honest even when the
        // OS delivered late or the ring came from an interval spec.
        val label = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(now))

        mutex.withLock {
            // A ring that was never answered gets recorded as missed the moment
            // the next one lands — the gap is data, not something to hide.
            _pendingFires.value[metricId]?.let { stale ->
                scheduler.cancelSnoozeRing(metricId)
                logMissed(stale)
            }
            _pendingFires.value = _pendingFires.value + (metricId to PendingFire(metricId, now, label))
            persist()
        }
        ring(metricId, metric.name, metric.config, label)
        // One-shot alarms disarm after ringing — the panel tap re-arms for the
        // next occurrence. Only when EVERY spec is one-shot; mixed schedules
        // keep running.
        val specs = parseAlarmSpecs(metric.config)
        if (specs.isNotEmpty() && specs.all { it is AlarmSpec.Once }) {
            val cfg = runCatching { JSONObject(metric.config ?: "{}") }.getOrElse { JSONObject() }
            cfg.put("alarmsOn", false)
            metricRepository.updateMetric(metric.copy(config = cfg.toString()))
        }
        rescheduleAll()
    }

    /** A snoozed ring coming back: same pending fire, ring again. */
    suspend fun onSnoozeRing(metricId: Long) {
        val fire = _pendingFires.value[metricId] ?: return
        val metric = metricRepository.getMetricById(metricId) ?: return
        if (!alarmsOn(metric.config)) return
        ring(metricId, metric.name, metric.config, fire.timeLabel)
    }

    /** Snooze the current ring: quiet now, ring again in [minutes]. The pending
     *  fire (and so the latency clock) is untouched — snoozing is not answering. */
    suspend fun snooze(metricId: Long, minutes: Int) {
        val fire = mutex.withLock {
            val f = _pendingFires.value[metricId] ?: return
            val bumped = f.copy(snoozeTimes = f.snoozeTimes + System.currentTimeMillis())
            _pendingFires.value = _pendingFires.value + (metricId to bumped)
            persist()
            bumped
        }
        AlarmSoundPlayer.stop()
        cancelAlarmNotification(context, fire.metricId)
        scheduler.scheduleSnoozeRing(metricId, System.currentTimeMillis() + minutes * 60_000L)
    }

    private fun ring(metricId: Long, name: String, config: String?, label: String) {
        postAlarmNotification(
            context, metricId, name, label,
            message       = alarmMessage(config),
            snoozeMinutes = alarmSnoozeMinutes(config),
        )
        AlarmSoundPlayer.play(context, alarmSoundUri(config))
    }

    /** Logs the response to a pending ring. Returns the entry id, or null if nothing was ringing. */
    suspend fun respond(metricId: Long): Long? {
        val fire = mutex.withLock {
            val f = _pendingFires.value[metricId] ?: return null
            _pendingFires.value = _pendingFires.value - metricId
            persist()
            f
        }
        AlarmSoundPlayer.stop()
        scheduler.cancelSnoozeRing(metricId)
        cancelAlarmNotification(context, metricId)
        val now = System.currentTimeMillis()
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
            note      = "⏰ rang ${fire.timeLabel}$snoozed · off at $offAt",
            timestamp = fire.firedAt,
        )
    }

    /** Explicitly writes a pending ring off as missed (panel ✕ button). */
    suspend fun dismissAsMissed(metricId: Long) {
        val fire = mutex.withLock {
            val f = _pendingFires.value[metricId] ?: return
            _pendingFires.value = _pendingFires.value - metricId
            persist()
            f
        }
        AlarmSoundPlayer.stop()
        scheduler.cancelSnoozeRing(metricId)
        cancelAlarmNotification(context, metricId)
        logMissed(fire)
    }

    private suspend fun logMissed(fire: PendingFire) {
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        val snoozed = if (fire.snoozeTimes.isEmpty()) ""
            else " · snoozed " + fire.snoozeTimes.joinToString(", ") { fmt.format(java.util.Date(it)) }
        logMetricEntry(
            metricId  = fire.metricId,
            valueText = "missed",
            note      = "⏰ rang ${fire.timeLabel}$snoozed · no response",
            timestamp = fire.firedAt,
        )
    }

    /** Caller must hold [mutex]. */
    private suspend fun persist() {
        val arr = JSONArray()
        _pendingFires.value.values.forEach { f ->
            arr.put(JSONObject().apply {
                put("metricId", f.metricId)
                put("firedAt", f.firedAt)
                put("timeLabel", f.timeLabel)
                if (f.snoozeTimes.isNotEmpty()) put("snoozeTimes", JSONArray(f.snoozeTimes))
            })
        }
        settings.setPendingAlarmFires(arr.toString())
    }
}

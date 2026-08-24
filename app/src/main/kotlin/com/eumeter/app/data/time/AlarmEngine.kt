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
import org.json.JSONObject
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One scheduled ring, in the app's shared scheduling vocabulary:
 *  - [Anchored]: the same anchor grammar reset periods use — "HH:mm" (daily),
 *    "MON,WED 06:00" (weekdays), "1,15 04:00" (days of month).
 *  - [Interval]: the rolling analogue — rings every N minutes, day-anchored
 *    at local midnight so the pattern is predictable.
 */
sealed class AlarmSpec {
    data class Anchored(val anchor: String) : AlarmSpec()
    /** One-shot: rings at the NEXT occurrence of the time, then the metric
     *  auto-disarms — tap the panel to arm it again for the next day. */
    data class Once(val hour: Int, val minute: Int) : AlarmSpec()
    /** Sub-daily repetition: every N minutes, day-anchored at local midnight. */
    data class Interval(val minutes: Int) : AlarmSpec()
    /** Multi-day repetition: every N days at a time of day ("every 2 days at 08:00");
     *  weeks are expressed as N*7. Phase is epoch-day based, so it's stable. */
    data class IntervalDays(val days: Int, val hour: Int, val minute: Int) : AlarmSpec()

    fun nextAt(now: Long): Long? = when (this) {
        is Anchored -> com.eumeter.app.domain.nextAnchorMs(anchor, now)
        is Once     -> com.eumeter.app.domain.nextAnchorMs("%02d:%02d".format(hour, minute), now)
        is Interval -> {
            if (minutes <= 0) null else {
                val intervalMs = minutes * 60_000L
                val midnight = Calendar.getInstance().apply {
                    timeInMillis = now
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0);      set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                midnight + ((now - midnight) / intervalMs + 1) * intervalMs
            }
        }
        is IntervalDays -> {
            if (days <= 0) null else {
                val cal = Calendar.getInstance().apply {
                    timeInMillis = now
                    set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
                    set(Calendar.SECOND, 0);         set(Calendar.MILLISECOND, 0)
                }
                var result: Long? = null
                repeat(days + 1) {
                    val dayNumber = ((cal.timeInMillis + cal.get(Calendar.ZONE_OFFSET) + cal.get(Calendar.DST_OFFSET)) / 86_400_000L)
                    if (result == null && dayNumber % days == 0L && cal.timeInMillis > now) {
                        result = cal.timeInMillis
                    }
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                }
                result
            }
        }
    }
}

/**
 * Parses the `alarms` array from a metric's config JSON.
 * Current format: [{"anchor":"MON,WED 07:30"}, {"anchor":"09:00"}, {"every":90}]
 * Legacy (first alarm build): [{"time":"07:30","days":"MON,WED"}] — converted.
 */
fun parseAlarmSpecs(config: String?): List<AlarmSpec> {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { JSONObject() }
    val arr = cfg.optJSONArray("alarms") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val every = o.optInt("every", -1)
        if (every > 0) {
            val unit = o.optString("unit", "")
            if (unit == "days" || unit == "weeks") {
                val tp = o.optString("time", "08:00").split(":")
                val h = tp.getOrNull(0)?.toIntOrNull() ?: 8
                val m = tp.getOrNull(1)?.toIntOrNull() ?: 0
                return@mapNotNull AlarmSpec.IntervalDays(
                    days = every * (if (unit == "weeks") 7 else 1), hour = h, minute = m,
                )
            }
            return@mapNotNull AlarmSpec.Interval(every)
        }
        val anchor = o.optString("anchor", "")
        if (anchor.isNotBlank()) {
            if (o.optBoolean("once", false)) {
                val tp = anchor.split(":")
                val h = tp.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
                val m = tp.getOrNull(1)?.toIntOrNull() ?: 0
                return@mapNotNull AlarmSpec.Once(h, m)
            }
            return@mapNotNull AlarmSpec.Anchored(anchor)
        }
        // Legacy shape
        val time = o.optString("time", "")
        if (time.isBlank()) return@mapNotNull null
        val days = o.optString("days", "").trim()
        AlarmSpec.Anchored(if (days.isBlank()) time else "$days $time")
    }
}



/** The home-panel on/off switch: alarms armed unless explicitly switched off. */
fun alarmsOn(config: String?): Boolean =
    runCatching { JSONObject(config ?: "{}").optBoolean("alarmsOn", true) }.getOrDefault(true)

/** Optional message shown on the ring (notification + panel). */
fun alarmMessage(config: String?): String? =
    runCatching { JSONObject(config ?: "{}").optString("alarmMessage", "").ifBlank { null } }.getOrNull()

/** Ring sound: a content URI string, or null for the system default alarm sound. */
fun alarmSoundUri(config: String?): String? =
    runCatching { JSONObject(config ?: "{}").optString("alarmSound", "").ifBlank { null } }.getOrNull()

/** Snooze choices in minutes; empty = snoozing not offered. */
fun alarmSnoozeMinutes(config: String?): List<Int> = runCatching {
    val arr = JSONObject(config ?: "{}").optJSONArray("snoozeMinutes") ?: return emptyList()
    (0 until arr.length()).mapNotNull { arr.optInt(it, -1).takeIf { v -> v > 0 } }
}.getOrDefault(emptyList())

/** The earliest upcoming ring across [specs], strictly after [now]. */
fun nextAlarmAt(specs: List<AlarmSpec>, now: Long = System.currentTimeMillis()): Pair<Long, AlarmSpec>? =
    specs.mapNotNull { spec -> spec.nextAt(now)?.let { it to spec } }.minByOrNull { it.first }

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

package com.eumeter.euclock.core

import com.eumeter.common.FamilyClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

/**
 * EUCLOCK'S OWN PLAIN ALARMS AND TIMERS — only for a phone WITHOUT eumeter
 * (docs/EUCLOCK.md C4; INTEGRATION.md §10.1 "one owner for things that act,
 * keeping a plain version of its own only so it works alone"). With eumeter
 * installed these step aside: they are handed over to eumeter
 * ([OwnBook.handOver]) and eumeter's engine rings everything.
 *
 * The SHAPE is the seam's own ([FamilyClock.Time], [FamilyClock.Run]) so one
 * editor and one list serve both modes, and a hand-over is a copy.
 * Pure Kotlin: the times worked out here are tested on the JVM.
 */
data class OwnAlarm(
    val id: String,
    val name: String = "",
    val times: List<FamilyClock.Time>,
    val armed: Boolean = true,
    val message: String = "",
    val snooze: List<Int> = listOf(10),
) {
    /** The next ring strictly after [now], in [zone]; null when off or nothing is to come. */
    fun nextAt(now: Long, zone: TimeZone = TimeZone.getDefault()): Long? =
        if (!armed) null else times.mapNotNull { OwnTimes.next(it, now, zone) }.minOrNull()

    /** Every ring from [from] to [to] (the day strip). */
    fun ringsIn(from: Long, to: Long, zone: TimeZone = TimeZone.getDefault()): List<Long> {
        if (!armed) return emptyList()
        val out = ArrayList<Long>()
        for (t in times) {
            var at = from
            repeat(64) {
                val n = OwnTimes.next(t, at, zone) ?: return@repeat
                if (n > to) return@repeat
                out += n; at = n
                if (t.once) return@repeat
            }
        }
        return out.distinct().sorted()
    }

    /** All its times are one-offs: after it rings it switches itself off (eumeter's rule). */
    val oneShot: Boolean get() = times.isNotEmpty() && times.all { it.once }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("armed", armed); put("message", message)
        put("times", JSONArray().apply { times.forEach { put(it.toJson()) } })
        put("snooze", JSONArray(snooze))
    }

    companion object {
        fun from(o: JSONObject): OwnAlarm? {
            val id = o.optString("id").ifBlank { return null }
            val ts = o.optJSONArray("times")?.let { a -> (0 until a.length()).mapNotNull { FamilyClock.Time.from(a.optJSONObject(it)) } } ?: emptyList()
            val sn = o.optJSONArray("snooze")?.let { a -> (0 until a.length()).map { a.optInt(it) }.filter { it > 0 } } ?: listOf(10)
            return OwnAlarm(id, o.optString("name"), ts, o.optBoolean("armed", true), o.optString("message"), sn)
        }
    }
}

/** One of euclock's own countdowns. [run] is the seam's wall-clock-anchored run. */
data class OwnTimer(val id: String, val name: String, val run: FamilyClock.Run) {
    fun toJson(): JSONObject = JSONObject().apply { put("id", id); put("name", name); put("run", run.toJson()) }
    companion object {
        fun from(o: JSONObject): OwnTimer? {
            val id = o.optString("id").ifBlank { return null }
            val run = FamilyClock.Run.from(o.optJSONObject("run")) ?: return null
            return OwnTimer(id, o.optString("name"), run)
        }
    }

    fun paused(now: Long) = if (!run.running) this else copy(run = run.copy(pauseStartedAt = now))
    fun resumed(now: Long): OwnTimer {
        val at = run.pauseStartedAt ?: return this
        return copy(run = run.copy(pausedAccum = run.pausedAccum + (now - at), pauseStartedAt = null))
    }
    fun extended(byMs: Long): OwnTimer {
        val target = run.targetMs ?: return this
        return if (run.finishedAt != null) this else copy(run = run.copy(targetMs = (target + byMs).coerceAtLeast(1_000L)))
    }
    fun finished(at: Long) = copy(run = run.copy(finishedAt = at))
}

/**
 * A RING IN PROGRESS of the own engine (an alarm, or a finished timer): one
 * ring + its snoozes + the final off is ONE event (eumeter's rule).
 * [snoozedUntil] non-null = snoozed; survives a restart.
 */
data class OwnRing(
    val id: String,
    val timer: Boolean,
    val firedAt: Long,
    val snoozes: List<Long> = emptyList(),
    val snoozedUntil: Long? = null,
    val ringingSince: Long = firedAt,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("timer", timer); put("firedAt", firedAt); put("snoozes", JSONArray(snoozes))
        snoozedUntil?.let { put("snoozedUntil", it) }; put("ringingSince", ringingSince)
    }
    companion object {
        fun from(o: JSONObject): OwnRing? {
            val id = o.optString("id").ifBlank { return null }
            val sn = o.optJSONArray("snoozes")?.let { a -> (0 until a.length()).map { a.optLong(it) } } ?: emptyList()
            return OwnRing(id, o.optBoolean("timer"), o.optLong("firedAt"), sn,
                if (o.has("snoozedUntil")) o.optLong("snoozedUntil") else null, o.optLong("ringingSince", o.optLong("firedAt")))
        }
    }
}

/** Everything the own engine keeps (one file, written safely on every change). */
data class OwnBook(
    val alarms: List<OwnAlarm> = emptyList(),
    val timers: List<OwnTimer> = emptyList(),
    val rings: List<OwnRing> = emptyList(),
) {
    fun alarm(id: String) = alarms.firstOrNull { it.id == id }
    fun timer(id: String) = timers.firstOrNull { it.id == id }
    fun ring(id: String) = rings.firstOrNull { it.id == id }

    fun put(a: OwnAlarm) = copy(alarms = if (alarms.any { it.id == a.id }) alarms.map { if (it.id == a.id) a else it } else alarms + a)
    fun put(t: OwnTimer) = copy(timers = if (timers.any { it.id == t.id }) timers.map { if (it.id == t.id) t else it } else timers + t)
    fun put(r: OwnRing) = copy(rings = rings.filter { it.id != r.id } + r)
    fun dropAlarm(id: String) = copy(alarms = alarms.filter { it.id != id }, rings = rings.filter { it.id != id })
    fun dropTimer(id: String) = copy(timers = timers.filter { it.id != id }, rings = rings.filter { it.id != id })
    fun dropRing(id: String) = copy(rings = rings.filter { it.id != id })

    /**
     * WHAT IS TO BE SIGNALLED, at [now]: each armed alarm's next ring, each
     * running timer's due moment, each snoozed ring's return. (id, at, kind).
     */
    fun signals(now: Long, zone: TimeZone = TimeZone.getDefault()): List<Signal> = buildList {
        val ringing = rings.map { it.id }.toSet()
        alarms.forEach { a -> if (a.id !in ringing) a.nextAt(now, zone)?.let { add(Signal(a.id, it, Signal.ALARM)) } }
        timers.forEach { t -> t.run.dueAt?.let { add(Signal(t.id, it, Signal.TIMER)) } }
        rings.forEach { r -> r.snoozedUntil?.let { add(Signal(r.id, it, Signal.SNOOZE)) } }
    }.sortedBy { it.at }

    data class Signal(val id: String, val at: Long, val kind: String) {
        companion object { const val ALARM = "alarm"; const val TIMER = "timer"; const val SNOOZE = "snooze" }
    }

    /** The own alarms as eumeter's edits — the hand-over when eumeter arrives. */
    fun handOver(): List<FamilyClock.Edit> = alarms.map {
        FamilyClock.Edit(kind = FamilyClock.Kind.ALARM, name = it.name.ifBlank { null }, times = it.times,
            message = it.message, snooze = it.snooze, armed = it.armed)
    }

    fun toJson(): String = JSONObject().apply {
        put("v", 1)
        put("alarms", JSONArray().apply { alarms.forEach { put(it.toJson()) } })
        put("timers", JSONArray().apply { timers.forEach { put(it.toJson()) } })
        put("rings", JSONArray().apply { rings.forEach { put(it.toJson()) } })
    }.toString()

    companion object {
        fun parse(text: String?): OwnBook = runCatching {
            val o = JSONObject(text ?: return OwnBook())
            fun <T> list(key: String, f: (JSONObject) -> T?): List<T> =
                o.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(f) } } ?: emptyList()
            OwnBook(list("alarms", OwnAlarm::from), list("timers", OwnTimer::from), list("rings", OwnRing::from))
        }.getOrDefault(OwnBook())
    }
}

/** When a [FamilyClock.Time] next rings — the same rules as eumeter's anchors, so a hand-over rings at the same minute. */
object OwnTimes {
    fun next(t: FamilyClock.Time, now: Long, zone: TimeZone = TimeZone.getDefault()): Long? {
        if (!t.valid) return null
        val cal = Calendar.getInstance(zone).apply { timeInMillis = now }
        val date = t.date
        if (t.once && date != null) {
            val p = date.split("-").mapNotNull { it.trim().toIntOrNull() }
            if (p.size != 3) return null
            cal.clear(); cal.timeZone = zone
            cal.set(p[0], p[1] - 1, p[2], t.hour, t.minute, 0)
            return cal.timeInMillis.takeIf { it > now }
        }
        cal.set(Calendar.HOUR_OF_DAY, t.hour); cal.set(Calendar.MINUTE, t.minute)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        repeat(9) {
            val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1   // Monday = 1
            val dayOk = t.once || t.days.isEmpty() || dow in t.days
            if (cal.timeInMillis > now && dayOk) return cal.timeInMillis
            cal.add(Calendar.DAY_OF_MONTH, 1)
            cal.set(Calendar.HOUR_OF_DAY, t.hour); cal.set(Calendar.MINUTE, t.minute)
        }
        return null
    }
}

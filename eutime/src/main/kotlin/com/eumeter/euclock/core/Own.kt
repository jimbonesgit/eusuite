package com.eumeter.euclock.core

import com.eumeter.common.FamilyClock
import com.eumeter.ui.time.AlarmSpec
import com.eumeter.ui.time.ClockConfig
import com.eumeter.ui.time.alarmMessage
import com.eumeter.ui.time.alarmSnoozeMinutes
import com.eumeter.ui.time.alarmsOn
import com.eumeter.ui.time.nextAlarmAt
import com.eumeter.ui.time.parseAlarmSpecs
import org.json.JSONArray
import org.json.JSONObject

/**
 * EUTIME'S OWN PLAIN ALARMS AND TIMERS — only for a phone WITHOUT eumeter
 * (docs/EUTIME.md C4; INTEGRATION.md §10.1 "one owner for things that act,
 * keeping a plain version of its own only so it works alone"). With eumeter
 * installed these step aside: they are handed over to eumeter
 * ([OwnBook.handOver]) and eumeter's engine rings everything.
 *
 * ONE ALARM MODEL (Jim, 2026-11-20: "they are shared and the same"): an
 * own alarm IS an eumeter alarm config — the same keys (`alarms`, `alarmsOn`,
 * `alarmMessage`, `alarmSound`, `snoozeMinutes`), edited by the same fields
 * (ui-core AlarmFormFields), patched by the same code (ui-core ClockConfig),
 * its rings worked out by eumeter's own rules (ui-core parseAlarmSpecs /
 * nextAlarmAt) — every N minutes, days of the month and a random window
 * included. A hand-over is a copy of the config.
 * Pure Kotlin: the times worked out here are tested on the JVM.
 */
data class OwnAlarm(
    val id: String,
    val name: String = "",
    /** eumeter's alarm config, exactly as eumeter stores it. */
    val config: String = NEW_CONFIG,
) {
    val armed: Boolean get() = alarmsOn(config)
    val message: String get() = alarmMessage(config).orEmpty()
    val snooze: List<Int> get() = alarmSnoozeMinutes(config)
    /** "" = random each ring, "system" = the phone's default alarm, else a sound URI (eumeter's `alarmSound`). */
    val sound: String get() = ClockConfig.soundOf(config)
    /** The plain times (for a title when it has no name). */
    val times: List<FamilyClock.Time> get() = ClockConfig.alarmTimes(config).first

    /** [e] applied exactly as eumeter's door applies it (ui-core ClockConfig.applyEdit); a null name keeps the name. */
    fun edited(e: FamilyClock.Edit): OwnAlarm = copy(name = e.name?.trim() ?: name, config = ClockConfig.applyEdit(config, e))

    fun withArmed(on: Boolean): OwnAlarm = copy(config = runCatching { JSONObject(config) }.getOrElse { JSONObject() }.put("alarmsOn", on).toString())

    /** The next ring strictly after [now]; null when off or nothing is to come. */
    fun nextAt(now: Long): Long? = if (!armed) null else nextAlarmAt(parseAlarmSpecs(config), now)?.first

    /** Every ring from [from] to [to] (the day strip). */
    fun ringsIn(from: Long, to: Long): List<Long> = ClockConfig.alarmRings(config, armed, from, to)

    /** All its times are one-offs: after it rings it switches itself off (eumeter's rule). */
    val oneShot: Boolean get() = parseAlarmSpecs(config).let { s -> s.isNotEmpty() && s.all { it is AlarmSpec.Once } }

    fun toJson(): JSONObject = JSONObject().apply { put("id", id); put("name", name); put("config", config) }

    companion object {
        /** A new alarm's config: eumeter's defaults (on, snooze 10). */
        val NEW_CONFIG: String = JSONObject().put("alarms", JSONArray()).put("alarmsOn", true).put("snoozeMinutes", JSONArray(listOf(10))).toString()

        fun from(o: JSONObject): OwnAlarm? {
            val id = o.optString("id").ifBlank { return null }
            o.optString("config", "").takeIf { it.isNotBlank() }?.let { return OwnAlarm(id, o.optString("name"), it) }
            // before 2026-11-20: plain times, message, snooze and a switch — kept as eumeter's config
            val ts = o.optJSONArray("times")?.let { a -> (0 until a.length()).mapNotNull { FamilyClock.Time.from(a.optJSONObject(it)) } } ?: emptyList()
            val sn = o.optJSONArray("snooze")?.let { a -> (0 until a.length()).map { a.optInt(it) }.filter { it > 0 } } ?: listOf(10)
            val c = JSONObject()
                .put("alarms", JSONArray().apply { ts.forEach { put(ClockConfig.storedOf(it)) } })
                .put("alarmsOn", o.optBoolean("armed", true))
                .put("snoozeMinutes", JSONArray(sn))
            o.optString("message").takeIf { it.isNotBlank() }?.let { c.put("alarmMessage", it) }
            return OwnAlarm(id, o.optString("name"), c.toString())
        }
    }
}

/**
 * One of eutime's own countdowns. [run] is the seam's wall-clock-anchored run.
 * [tie]: the metric of the person's this run is recorded into when it ends
 * (docs/EUTIME.md §11) — by Record, or by turning it off after it rang;
 * Reset lets it go. Null = nowhere: nothing of it ever reaches eumeter.
 */
data class OwnTimer(val id: String, val name: String, val run: FamilyClock.Run, val sound: String = "", val tie: Tie? = null) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("run", run.toJson()); if (sound.isNotBlank()) put("sound", sound)
        tie?.let { put("tie", WatchJson.tie(it)) }
    }
    companion object {
        fun from(o: JSONObject): OwnTimer? {
            val id = o.optString("id").ifBlank { return null }
            val run = FamilyClock.Run.from(o.optJSONObject("run")) ?: return null
            return OwnTimer(id, o.optString("name"), run, o.optString("sound", ""), WatchJson.tie(o.optJSONObject("tie")))
        }
    }

    /**
     * THIS RUN AS A RUN ROW, ended at [endedAt] — what goes into [tie]'s
     * metric (the stopwatch's own shape, so one outbox and one entry path
     * carry both). Null for a run under a second: a doubled tap is no run.
     * A countdown that reached its end ran its whole length, whenever it was
     * turned off.
     */
    fun runRow(endedAt: Long, zoneMin: Int): RunRow? {
        val end = run.finishedAt ?: endedAt
        val ran = run.elapsedMs(end)
        if (ran < 1000) return null
        val paused = run.pausedAccum + (run.pauseStartedAt?.takeIf { run.finishedAt == null }?.let { (end - it).coerceAtLeast(0L) } ?: 0L)
        return RunRow(id, run.startedAt, end, ran, paused, zoneMin, name.ifBlank { "Timer" })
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
    /** The sound this ring plays (a URI; null = the phone's default) — picked ONCE at the ring, so its snoozes and restarts play the same one (eumeter's rule). */
    val sound: String? = null,
) {
    /**
     * Still a ring to reckon with at [now]: snoozed (it comes back), or sounding within its hour. One left
     * unanswered past [MAX_RING_MS] is over, whether or not anything wrote it off: see [OwnBook.signals].
     */
    fun live(now: Long): Boolean = snoozedUntil != null || now - ringingSince <= MAX_RING_MS

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("timer", timer); put("firedAt", firedAt); put("snoozes", JSONArray(snoozes))
        snoozedUntil?.let { put("snoozedUntil", it) }; put("ringingSince", ringingSince)
        sound?.let { put("sound", it) }
    }
    companion object {
        /** How long an unanswered ring sounds before it is written off as missed (the ring service's hour). */
        const val MAX_RING_MS = 60 * 60_000L

        fun from(o: JSONObject): OwnRing? {
            val id = o.optString("id").ifBlank { return null }
            val sn = o.optJSONArray("snoozes")?.let { a -> (0 until a.length()).map { a.optLong(it) } } ?: emptyList()
            return OwnRing(id, o.optBoolean("timer"), o.optLong("firedAt"), sn,
                if (o.has("snoozedUntil")) o.optLong("snoozedUntil") else null, o.optLong("ringingSince", o.optLong("firedAt")),
                if (o.has("sound")) o.optString("sound") else null)   // "" = picked: the phone's default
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
    fun signals(now: Long): List<Signal> = buildList {
        // AN ALARM WAITS ONLY FOR A RING THAT IS STILL LIVE. A ring left in the book past its hour (two rang at
        // once and the one ring service wrote off only the one it was sounding; the service was refused or
        // killed) used to hold its alarm back for good: shown as on, never signalled again until a restart.
        val ringing = rings.filter { it.live(now) }.map { it.id }.toSet()
        alarms.forEach { a -> if (a.id !in ringing) a.nextAt(now)?.let { add(Signal(a.id, it, Signal.ALARM)) } }
        timers.forEach { t -> t.run.dueAt?.let { add(Signal(t.id, it, Signal.TIMER)) } }
        rings.forEach { r -> r.snoozedUntil?.let { add(Signal(r.id, it, Signal.SNOOZE)) } }
    }.sortedBy { it.at }

    /** Rings nobody answered within their hour and nothing wrote off: the engine records them as missed and lets them go. */
    fun staleRings(now: Long): List<OwnRing> = rings.filter { !it.live(now) }

    /**
     * AN ALARM THAT WAS SET FOR A TIME NOW PAST AND NEVER RANG, judged by eumeter's rule (ui-core LateFire).
     * [armed]: alarm id → the time its last signal was set for. Lost = that time is past its grace (none when
     * the phone was off then: the signal died with the restart), the alarm is still on, and no ring of it is in
     * the book. Until 2026-12-13 nothing looked: the arming simply set the next time, so an undated one-off
     * missed while the phone was off rang a day later, where eumeter writes it down as did not ring.
     */
    fun lostAlarms(armed: Map<String, Long>, now: Long, upForMs: Long): List<Lost> = armed.mapNotNull { (id, at) ->
        val a = alarm(id) ?: return@mapNotNull null
        if (!a.armed || ring(id) != null) return@mapNotNull null
        if (now - at <= com.eumeter.ui.time.FIRE_GRACE_MS && !com.eumeter.ui.time.phoneWasOffAt(at, now, upForMs)) return@mapNotNull null
        Lost(id, at, com.eumeter.ui.time.lateFireVerdict(at, now, upForMs))
    }

    data class Lost(val id: String, val at: Long, val verdict: com.eumeter.ui.time.LateFire)

    /**
     * The ring that should be SOUNDING once [except] has been answered: another one unanswered, not snoozed,
     * within its hour (the oldest first). The one ring service is stopped whole on every Off and Snooze, on
     * purpose (stopping never depends on anything); with two rings at once that silenced the other too, until
     * its guard came round up to a minute later.
     */
    fun soundingBeside(except: String, now: Long): OwnRing? =
        rings.filter { it.id != except && it.snoozedUntil == null && it.live(now) }.minByOrNull { it.ringingSince }

    data class Signal(val id: String, val at: Long, val kind: String) {
        companion object { const val ALARM = "alarm"; const val TIMER = "timer"; const val SNOOZE = "snooze" }
    }

    /** The own alarms as eumeter's edits — the hand-over when eumeter arrives. */
    fun handOver(): List<FamilyClock.Edit> = alarms.map {
        FamilyClock.Edit(kind = FamilyClock.Kind.ALARM, name = it.name.ifBlank { null }, alarms = ClockConfig.alarmsOf(it.config),
            message = it.message, snooze = it.snooze, armed = it.armed, sound = it.sound)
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

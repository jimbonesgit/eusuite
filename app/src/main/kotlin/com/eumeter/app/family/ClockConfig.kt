package com.eumeter.app.family

import com.eumeter.common.FamilyClock
import com.eumeter.ui.time.AlarmSpec
import com.eumeter.ui.time.TIMER_MODE_COUNTDOWN
import com.eumeter.ui.time.TIMER_MODE_STOPWATCH
import com.eumeter.ui.time.configWithTimer
import com.eumeter.ui.time.configWithTimerPresets
import com.eumeter.ui.time.parseAlarmSpecs
import com.eumeter.ui.time.timerMode
import com.eumeter.ui.time.timerSecs
import org.json.JSONArray
import org.json.JSONObject

/**
 * EUCLOCK'S EDITS, TRANSLATED INTO EUMETER'S OWN CONFIG (docs/EUCLOCK.md;
 * the seam shape is eu-common FamilyClock). Pure: config text in, config
 * text out, tested on the JVM (ClockConfigTest).
 *
 * The stored config stays eumeter's and is PATCHED, never rebuilt: every key
 * euclock doesn't speak of (sound, colours, links, routines' marks…) rides
 * through untouched, and an alarm's richer times — every N minutes, every N
 * days, days of the month, a random window — are kept exactly as stored,
 * whatever euclock does to the plain times beside them. The ringing engine
 * is not touched here at all: it re-arms from the saved metric as after any
 * save in eumeter's own editor.
 */
object ClockConfig {

    private fun cfg(config: String?): JSONObject = runCatching { JSONObject(config ?: "{}") }.getOrElse { JSONObject() }

    /**
     * One stored alarm object as a plain [FamilyClock.Time], or null when it
     * is one of the richer kinds (or "none"). Plain: "HH:mm" (daily, or a
     * one-off with "once"/"date") and "MON,WED HH:mm" (weekdays) — the
     * legacy {"time","days"} shape too.
     */
    fun timeOf(o: JSONObject): FamilyClock.Time? {
        if (o.optBoolean("none", false) || o.has("random") || o.optInt("every", -1) > 0) return null
        val anchor = o.optString("anchor", "").trim().ifBlank {
            val time = o.optString("time", "").trim()
            if (time.isBlank()) return null
            val days = o.optString("days", "").trim()
            if (days.isBlank()) time else "$days $time"
        }
        val parts = anchor.split(" ").filter { it.isNotBlank() }
        val once = o.optBoolean("once", false)
        return when (parts.size) {
            1 -> FamilyClock.Time.parse(parts[0], once = once, date = if (once) o.optString("date", "").ifBlank { null } else null)
            2 -> {
                if (once || !parts[0].any { it.isLetter() }) return null   // days of the month: eumeter's
                val days = parts[0].split(",").map { FamilyClock.Time.DAY_CODES.indexOf(it.trim().uppercase()) + 1 }
                if (days.any { it <= 0 }) return null
                FamilyClock.Time.parse(parts[1], days = days.toSet())
            }
            else -> null
        }
    }

    /** The stored form of a plain time, in eumeter's anchor grammar. */
    fun storedOf(t: FamilyClock.Time): JSONObject = JSONObject().apply {
        val weekly = !t.once && t.days.isNotEmpty() && t.days.size < 7
        put("anchor", if (weekly) t.days.sorted().joinToString(",") { FamilyClock.Time.DAY_CODES[it - 1] } + " " + t.hhmm else t.hhmm)
        if (t.once) { put("once", true); t.date?.let { put("date", it) } }
    }

    /** An alarm's plain times, and how many richer ones it also has. */
    fun alarmTimes(config: String?): Pair<List<FamilyClock.Time>, Int> {
        val arr = cfg(config).optJSONArray("alarms") ?: return emptyList<FamilyClock.Time>() to 0
        val plain = ArrayList<FamilyClock.Time>()
        var other = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("none", false)) continue
            val t = timeOf(o)
            if (t != null) plain += t else other++
        }
        return plain to other
    }

    /**
     * [config] with its plain times replaced by [times]: the new ones first,
     * then every richer stored object exactly as it was. A "none" marker
     * goes once there is a time.
     */
    fun withAlarmTimes(config: String?, times: List<FamilyClock.Time>): String {
        val c = cfg(config)
        val old = c.optJSONArray("alarms") ?: JSONArray()
        val out = JSONArray()
        times.filter { it.valid }.distinct().forEach { out.put(storedOf(it)) }
        for (i in 0 until old.length()) {
            val o = old.optJSONObject(i) ?: continue
            if (o.optBoolean("none", false)) continue
            if (timeOf(o) == null) out.put(o)
        }
        c.put("alarms", out)
        return c.toString()
    }

    /** The whole edit applied to a stored config of [kind]. Null fields leave things as they are. */
    fun applyEdit(config: String?, edit: FamilyClock.Edit): String {
        var text = config ?: "{}"
        when (edit.kind) {
            FamilyClock.Kind.ALARM -> {
                edit.times?.let { text = withAlarmTimes(text, it) }
                val c = cfg(text)
                edit.message?.let { if (it.isBlank()) c.remove("alarmMessage") else c.put("alarmMessage", it.trim()) }
                edit.snooze?.let { s -> val k = s.filter { it in 1..240 }.distinct(); if (k.isEmpty()) c.put("snoozeMinutes", JSONArray()) else c.put("snoozeMinutes", JSONArray(k)) }
                edit.armed?.let { c.put("alarmsOn", it) }
                text = c.toString()
            }
            FamilyClock.Kind.TIMER -> {
                val mode = when (edit.stopwatch) { true -> TIMER_MODE_STOPWATCH; false -> TIMER_MODE_COUNTDOWN; null -> timerMode(text) }
                val secs = edit.timerSecs?.takeIf { it > 0 } ?: timerSecs(text)
                text = configWithTimer(text, mode, secs)
                edit.presets?.let { text = configWithTimerPresets(text, it) }
            }
            FamilyClock.Kind.REMINDER -> text = withSingleReminder(text, edit)
        }
        return text
    }

    /**
     * A SINGLE reminder's words and time (eumeter's "single" kind: the tile
     * IS the reminder). A set (manager) is edited in eumeter's own manager;
     * its lines are only armed from euclock ([FamilyClock.OP_ARM] with an
     * index), so here a manager keeps its set and only the name may change.
     */
    fun withSingleReminder(config: String?, edit: FamilyClock.Edit): String {
        val c = cfg(config)
        val arr = c.optJSONArray("reminders") ?: JSONArray()
        val manager = c.optString("reminderMode") == "manager" || arr.length() > 1
        if (manager) return c.toString()
        val o = arr.optJSONObject(0) ?: JSONObject().put("armed", true)
        edit.text?.let { o.put("text", it.trim().take(500)) }
        if (o.optString("text").isBlank()) o.put("text", edit.name?.takeIf { it.isNotBlank() } ?: "Reminder")
        edit.times?.let { ts ->
            for (k in listOf("anchor", "once", "date", "none", "every", "unit", "time", "days", "random")) o.remove(k)
            val t = ts.firstOrNull { it.valid }
            if (t == null) o.put("none", true) else storedOf(t).let { s -> s.keys().forEach { k -> o.put(k, s.get(k)) } }
        }
        edit.armed?.let { o.put("armed", it) }
        val out = JSONArray().put(o)
        c.put("reminders", out)
        c.put("reminderMode", "single")
        return c.toString()
    }

    /** A parsed schedule as a plain time, when it is one (a reminder line's main time). */
    fun timeOf(spec: AlarmSpec?): FamilyClock.Time? = when (spec) {
        is AlarmSpec.Once -> FamilyClock.Time(spec.hour, spec.minute, once = true, date = spec.date)
        is AlarmSpec.Anchored -> timeOf(JSONObject().put("anchor", spec.anchor))
        else -> null
    }

    /** Every moment [spec] rings from [from] to [to], at most [cap]. */
    fun ringsOf(spec: AlarmSpec, from: Long, to: Long, cap: Int = 64): List<Long> {
        val out = ArrayList<Long>()
        var t = from
        while (out.size < cap) {
            val n = runCatching { spec.nextAt(t) }.getOrNull() ?: break
            if (n > to || n <= t) break
            out += n
            if (spec is AlarmSpec.Once) break
            t = n
        }
        return out
    }

    /** Every ring of an ALARM config in the window (empty when it is off). */
    fun alarmRings(config: String?, armed: Boolean, from: Long, to: Long): List<Long> =
        if (!armed) emptyList() else parseAlarmSpecs(config).flatMap { ringsOf(it, from, to) }.distinct().sorted()

    /** eumeter's words for an alarm's times: the plain ones described, the rest counted. */
    fun summary(times: List<FamilyClock.Time>, other: Int): String {
        val words = times.map { FamilyClock.describe(it) }
        val more = if (other > 0) (if (other == 1) "1 other time" else "$other other times") else null
        return (words + listOfNotNull(more)).joinToString(" · ").ifBlank { "No time set" }
    }

    /**
     * How many snoozes an alarm entry's note records — the ring's own words,
     * "⏰ rang 07:30 · snoozed 07:35, 07:45 · off at 08:01" (AlarmEngine).
     */
    fun snoozesInNote(note: String?): Int {
        val part = note?.substringAfter(" · snoozed ", "")?.substringBefore(" · ")?.trim().orEmpty()
        if (part.isBlank()) return 0
        return part.split(",").count { it.isNotBlank() }
    }
}

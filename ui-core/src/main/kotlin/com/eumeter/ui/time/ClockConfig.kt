package com.eumeter.ui.time

import com.eumeter.common.FamilyClock
import org.json.JSONArray
import org.json.JSONObject

/**
 * EUTIME'S EDITS, TRANSLATED INTO EUMETER'S OWN CONFIG (docs/EUTIME.md;
 * the seam shape is eu-common FamilyClock). Pure: config text in, config
 * text out, tested on the JVM (ClockConfigTest). Shared (ui-core) since
 * 2026-11-20: eumeter's phone ClockDoor and its desktop door (ClockDesk)
 * answer eutime from the same code.
 *
 * The stored config stays eumeter's and is PATCHED, never rebuilt: every key
 * eutime doesn't speak of (sound, colours, links, routines' marks…) rides
 * through untouched, and an alarm's richer times — every N minutes, every N
 * days, days of the month, a random window — are kept exactly as stored,
 * whatever eutime does to the plain times beside them. The ringing engine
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
                // the whole alarms array (eutime's editor is eumeter's own fields) wins over plain times
                val whole = edit.alarms
                if (whole != null) text = withAlarms(text, whole)
                else edit.times?.let { text = withAlarmTimes(text, it) }
                val c = cfg(text)
                edit.sound?.let { withSound(c, it) }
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
                edit.sound?.let { snd -> text = cfg(text).also { withSound(it, snd) }.toString() }
                // the link IS eumeter's own timerLink (one mechanism): "" removes it, null leaves it
                edit.link?.let { text = configWithTimerLink(text, it.ifBlank { null }, edit.linkUnit) }
            }
            FamilyClock.Kind.REMINDER -> text = withSingleReminder(text, edit)
        }
        return text
    }

    /**
     * [config] with its `alarms` array REPLACED by [alarms] (JSON array text,
     * eumeter's stored shape — what eumeter's own editor writes, every kind
     * of time included). Unreadable text leaves the config as it was.
     */
    fun withAlarms(config: String?, alarms: String): String {
        val c = cfg(config)
        val arr = runCatching { JSONArray(alarms) }.getOrNull() ?: return c.toString()
        c.put("alarms", arr)
        return c.toString()
    }

    /** The ring sound into [c] where eumeter's editor keeps it: `alarmSound`, absent = random (the default). */
    private fun withSound(c: JSONObject, sound: String) {
        if (sound.isBlank()) c.remove("alarmSound") else c.put("alarmSound", sound.trim())
    }

    /** The ring sound as eumeter stores it ("" = random each ring, "system" = the phone's default alarm, else a URI). */
    fun soundOf(config: String?): String = cfg(config).optString("alarmSound", "")

    /**
     * eumeter's OWN WORDS for an alarm's times — each one as its editor says
     * it (scheduleSummary: "Daily at 07:30", "Weekly Mo, Fr at 07:00",
     * "Random 08:00–20:00"), so the lists in eutime read like eumeter.
     */
    fun alarmWords(config: String?): String =
        com.eumeter.ui.util.parseAlarmEditItems(config).map { scheduleSummary(it) }.filter { it.isNotBlank() }
            .joinToString(" · ").ifBlank { "No time set" }

    /** The stored `alarms` array as text ("" when there is none). */
    fun alarmsOf(config: String?): String = cfg(config).optJSONArray("alarms")?.toString().orEmpty()

    /**
     * A SINGLE reminder's words and time (eumeter's "single" kind: the tile
     * IS the reminder). A set (manager) is edited in eumeter's own manager;
     * its lines are only armed from eutime ([FamilyClock.OP_ARM] with an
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
            for (k in listOf("anchor", "once", "date", "none", "every", "unit", "time", "from", "days", "random")) o.remove(k)
            val t = ts.firstOrNull { it.valid }
            if (t == null) o.put("none", true) else storedOf(t).let { s -> s.keys().forEach { k -> o.put(k, s.get(k)) } }
        }
        edit.armed?.let { o.put("armed", it) }
        val out = JSONArray().put(o)
        c.put("reminders", out)
        c.put("reminderMode", "single")
        return c.toString()
    }

    /** One metric's reminder set carried from [base] to [items] (both a stored `reminders` array), onto what [config] holds now. */
    fun withReminderSet(config: String?, base: String, items: String): String {
        fun read(a: String) = com.eumeter.ui.util.parseReminderEditItems(JSONObject().put("reminders", JSONArray(a)).toString())
        val merged = com.eumeter.ui.reminder.rebaseReminderItems(read(base), read(items), com.eumeter.ui.util.parseReminderEditItems(config))
        return configWithReminders(config, merged)
    }

    /** The place of the reminder that says [text], looked for at [index] first (the set may have moved); null when it is not there. */
    fun reminderAt(config: String?, index: Int, text: String?): Int? {
        val items = parseReminders(config)
        if (text == null) return index.takeIf { it in items.indices }
        val t = text.trim()
        return index.takeIf { items.getOrNull(it)?.text?.trim() == t } ?: items.indexOfFirst { it.text.trim() == t }.takeIf { it >= 0 }
    }

    /** The new name of a single reminder's metric after a change, when the old name was only its old words; null = it keeps its name. */
    fun singleNameAfter(name: String, before: String?, after: String?): String? {
        if (reminderMode(after) != "single") return null
        fun one(c: String?) = parseReminders(c).firstOrNull()?.let { it.text to timeOf(it.spec)?.hhmm }
        val was = one(before); val now = one(after) ?: return null
        if (was != null && !isSingleReminderName(name, was.first, was.second)) return null
        return singleReminderName(now.first, now.second).take(120).takeIf { it != name && now.first != was?.first }
    }

    /** What eucalendar and eutime show of a reminder metric (FamilyClock.OP_REMINDERS). [history]: its past rings, newest first. */
    fun remindersPage(uid: String, name: String, config: String?, history: List<FamilyClock.Happened>, ok: Boolean = true, why: String = ""): FamilyClock.RemindersPage {
        val back = doneReminderEntryUids(config)
        return FamilyClock.RemindersPage(uid, name, reminderMode(config) == "single", cfg(config).let { c -> JSONArray().apply { c.optJSONArray("reminders")?.let { a -> for (i in 0 until a.length()) put(a.optJSONObject(i)?.let { com.eumeter.common.FamilyCapture.ReminderSet.here(c, it) } ?: a.get(i)) } } }.toString(),
            history.take(FamilyClock.RemindersPage.HISTORY).map { it.copy(restorable = it.entry in back) }, ok, why)
    }

    /** A parsed schedule as a plain time, when it is one (a reminder line's main time). */
    fun timeOf(spec: AlarmSpec?): FamilyClock.Time? = when (spec) {
        is AlarmSpec.Once -> FamilyClock.Time(spec.hour, spec.minute, once = true, date = spec.date)
        is AlarmSpec.Anchored -> timeOf(JSONObject().put("anchor", spec.anchor))
        else -> null
    }

    /**
     * Every moment [spec] rings from [from] to [to], at most [cap]. "Once at 18:30" with no day is the next 18:30 from
     * [now], not from the window's start: in a month's window it stood on the 1st (eucalendar, 2026-12-20).
     */
    fun ringsOf(spec: AlarmSpec, from: Long, to: Long, cap: Int = 64, now: Long = System.currentTimeMillis()): List<Long> {
        val out = ArrayList<Long>()
        var t = if (spec is AlarmSpec.Once && spec.date == null) maxOf(from, now) else from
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
    fun alarmRings(config: String?, armed: Boolean, from: Long, to: Long, now: Long = System.currentTimeMillis()): List<Long> =
        if (!armed) emptyList() else parseAlarmSpecs(config).flatMap { ringsOf(it, from, to, now = now) }.distinct().sorted()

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

    /** eumeter's words in an alarm entry that never sounded (AlarmEngine's DID_NOT_RING). */
    const val DID_NOT_RING = "did not ring"

    /**
     * How one alarm entry reads on eutime's data page: "off" (answered),
     * "did-not-ring", or "missed". [hasValue] = the entry carries a response
     * latency (valueInt / valueNumeric).
     */
    fun answerOutcome(valueText: String?, hasValue: Boolean): String = when {
        valueText == "off" || (valueText == null && hasValue) -> "off"
        valueText == DID_NOT_RING -> "did-not-ring"
        else -> "missed"
    }

    /**
     * ONE LIVE ALARM / TIMER / REMINDER METRIC AS EUTIME SEES IT
     * ([FamilyClock.Item]) — the same on the phone (ClockDoor) and the
     * desktop (ClockDesk). [run] = the timer's run in flight on this device;
     * [ringing] = the device's engine says it is sounding now.
     */
    fun itemOf(
        uid: String, kind: FamilyClock.Kind, name: String, config: String?,
        now: Long, from: Long, to: Long, run: FamilyClock.Run? = null, ringing: Boolean = false,
    ): FamilyClock.Item = when (kind) {
        FamilyClock.Kind.ALARM -> {
            val (times, other) = alarmTimes(config)
            val armed = alarmsOn(config)
            FamilyClock.Item(
                uid = uid, kind = kind, name = name, armed = armed,
                next = if (armed) nextAlarmAt(parseAlarmSpecs(config), now)?.first else null,
                rings = alarmRings(config, armed, from, to, now),
                times = times, other = other, summary = alarmWords(config),
                message = alarmMessage(config).orEmpty(), snooze = alarmSnoozeMinutes(config),
                ringing = ringing, alarms = alarmsOf(config), sound = soundOf(config),
            )
        }
        FamilyClock.Kind.TIMER -> {
            val due = run?.dueAt
            val stopwatch = timerMode(config) == TIMER_MODE_STOPWATCH
            FamilyClock.Item(
                uid = uid, kind = kind, name = name, armed = run != null,
                next = due, rings = listOfNotNull(due?.takeIf { it in from..to }),
                summary = if (stopwatch) "Stopwatch" else formatTimerWords(timerSecs(config)),
                timerSecs = timerSecs(config), presets = timerPresets(config),
                stopwatch = stopwatch, run = run,
                // NEVER `quick` (2026-11-26): a "Quick timer" metric eutime made before 2026-11-22 is a timer in the
                // record like any other. Listed as a one-off it was hidden from eutime's grid while at rest and could
                // be neither edited nor deleted there — half gone. It shows on the grid now, to keep or delete.
                quick = false,
                ringing = ringing || run?.finishedAt != null, sound = soundOf(config),
                // its name is the door's to fill (it knows the record); the key and the unit are the config's
                link = timerLink(config).orEmpty(), linkUnit = timerLinkUnit(config).orEmpty(),
            )
        }
        FamilyClock.Kind.REMINDER -> {
            val items = parseReminders(config)
            val lines = items.mapIndexed { i, it -> FamilyClock.Line(i, it.text, it.armed, it.nextAt(now), timeOf(it.spec), it.link,
                rings = it.schedules.filter { s -> s.armed }.flatMap { s -> ringsOf(s.spec, from, to, now = now) }.distinct().sorted()) }
            val all = lines.flatMap { it.rings }.distinct().sorted()
            val manager = reminderMode(config) == "manager"
            FamilyClock.Item(
                uid = uid, kind = kind, name = name,
                armed = items.any { it.armed && it.spec != null },
                next = lines.mapNotNull { it.next }.minOrNull(), rings = all,
                times = if (!manager) listOfNotNull(lines.firstOrNull()?.time) else emptyList(),
                summary = if (manager) "${items.size} reminders" else lines.firstOrNull()?.time?.let { FamilyClock.describe(it) } ?: "No time",
                lines = lines, manager = manager, ringing = ringing,
            )
        }
    }

    /**
     * The config of a NEW item of [kind] (eumeter's defaults, then [edit]),
     * and the name it is given before the record makes it unique.
     */
    fun newConfig(edit: FamilyClock.Edit): String {
        // MADE IN EUTIME, whatever it is: it lives there, and has a tile in eumeter only when the person puts one
        // (FamilyClock.OWN_GRID_KEY; timers since the morning of 2026-11-22, alarms and reminders since that evening)
        val base = when (edit.kind) {
            FamilyClock.Kind.ALARM -> JSONObject().put("alarms", JSONArray()).put("alarmsOn", true)
            FamilyClock.Kind.TIMER -> JSONObject(configWithTimer("{}", TIMER_MODE_COUNTDOWN, edit.timerSecs ?: TIMER_DEFAULT_SECS))
            FamilyClock.Kind.REMINDER -> JSONObject().put("reminders", JSONArray()).put("reminderMode", "single")
        }.put(FamilyClock.OWN_GRID_KEY, true).toString()
        return applyEdit(base, edit)
    }

    fun newName(edit: FamilyClock.Edit): String = edit.name?.trim()?.takeIf { it.isNotBlank() } ?: when (edit.kind) {
        FamilyClock.Kind.ALARM -> alarmAutoName(edit.alarms?.let { alarmFirstTime(withAlarms("{}", it)) } ?: edit.times?.firstOrNull()?.hhmm)
        FamilyClock.Kind.TIMER -> timerAutoName(if (edit.stopwatch == true) TIMER_MODE_STOPWATCH else TIMER_MODE_COUNTDOWN)
        FamilyClock.Kind.REMINDER -> edit.text?.trim()?.takeIf { it.isNotBlank() } ?: reminderAutoName(edit.times?.firstOrNull()?.hhmm)
    }

    /** One of the "Quick timer" metrics eutime made before 2026-11-22 (FamilyClock.QUICK_KEY); none is made any more. */
    fun isQuick(config: String?): Boolean = cfg(config).optBoolean(FamilyClock.QUICK_KEY, false)
}

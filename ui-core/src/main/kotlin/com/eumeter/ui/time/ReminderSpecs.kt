package com.eumeter.ui.time

import com.eumeter.common.FamilyCapture
import com.eumeter.common.FamilyCapture.ReminderSet
import org.json.JSONArray
import org.json.JSONObject

// A REMINDER is an alarm that doesn't ring: it posts an ordinary
// notification and lets the device's own sound rules decide the rest. The
// scheduling vocabulary is AlarmSpec, reused whole — same anchors, same
// one-shots, same intervals — but where an ALARM metric is one armed thing
// with several ring times, a REMINDER panel is a MANAGER: a list of items,
// each with its own text, its own schedule and its own arm switch. A lone
// one-off reminder is simply a manager of one.
//
// Pure Kotlin (this half renders the panel on both platforms); the firing
// halves live per-platform — :app schedules through the same engine alarms
// use, :desktop ticks while the app runs.

/** One TIME an item fires at, with its own switch. */
data class ReminderSchedule(val spec: AlarmSpec, val armed: Boolean = true)

/**
 * One reminder: what to say, when to say it, and whether it's armed.
 *
 * SEVERAL TIMES, ONE TEXT (Jim, 2026-09-21): "water the plants" can be
 * Mon and Thu at 18:00 AND the 1st of the month at 09:00 AND once
 * tomorrow — one item, typed once, [spec] plus any number of [extra]
 * schedules. Each schedule has its own switch so a one-off among them can
 * fire and stand itself down without touching the rest; [armed] is the
 * item's master switch (the panel's tap, the manager's row switch).
 */
data class ReminderItem(
    val text: String,
    /** Null = NO TIME: the item is only its text and never fires. */
    val spec: AlarmSpec?,
    val armed: Boolean = true,
    /** The main schedule's own switch — only meaningful when [extra] is
     *  non-empty (a lone schedule's switch IS [armed]). */
    val mainArmed: Boolean = true,
    val extra: List<ReminderSchedule> = emptyList(),
    /** A family link the reminder opens when tapped (eu://…); "" = none. */
    val link: String = "",
    /** The zone of the clock in its words ("Call · 15:15"), for an event's reminder read in another one; "" = this one. */
    val zone: String = "",
) {
    /** Its words told at [moment]: a clock written in the event's zone is said as this device's. The words themselves
     *  stay one on every device (they are part of a ring's identity). */
    fun wordsAt(moment: Long): String {
        if (zone.isBlank()) return text
        val clock = Regex(" · (\\d\\d:\\d\\d)$").find(text) ?: return text
        val there = java.time.Instant.ofEpochMilli(moment).atZone(java.time.ZoneId.of(zone))
        val start = there.with(java.time.LocalTime.parse(clock.groupValues[1])).let { if (it < there) it.plusDays(1) else it }
        val here = start.withZoneSameInstant(java.time.ZoneId.systemDefault())
        return text.removeRange(clock.range) + " · %02d:%02d".format(here.hour, here.minute)
    }

    /** Every schedule, main first (index 0), each LIVE only when the item
     *  is armed and it is itself armed. */
    val schedules: List<ReminderSchedule>
        get() = listOfNotNull(spec?.let { ReminderSchedule(it, armed && (extra.isEmpty() || mainArmed)) }) +
            extra.map { it.copy(armed = armed && it.armed) }

    /** When this item next fires, across all its live schedules, or null
     *  (disarmed / every schedule exhausted). */
    fun nextAt(now: Long): Long? =
        schedules.filter { it.armed }.mapNotNull { it.spec.nextAt(now) }.minOrNull()
}

/**
 * Parses the `reminders` array from a REMINDER metric's config JSON.
 * Format mirrors the alarms array, plus text and armed per item:
 * [{"text":"water the plants","anchor":"18:00","once":true,"armed":true},
 *  {"text":"posture","every":120,"armed":true},
 *  {"text":"call home","anchor":"MON,THU 20:00","armed":false},
 *  {"text":"plants deep-soak","every":2,"unit":"weeks","time":"09:00","from":"2026-12-14","armed":true}]
 * Extra times ride on the same item under "also", each a spec object with
 * its own "armed"; "mainArmed" is the inline schedule's own switch:
 *  {"text":"stretch","anchor":"08:00","armed":true,"mainArmed":true,
 *   "also":[{"anchor":"MON,WED 18:00","armed":true},{"anchor":"21:00","once":true,"armed":false}]}
 */
fun parseReminders(config: String?): List<ReminderItem> {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { JSONObject() }
    val arr = cfg.optJSONArray("reminders") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val raw = arr.optJSONObject(i) ?: return@mapNotNull null
        val o = ReminderSet.here(cfg, raw)
        val text = o.optString("text").trim()
        if (text.isBlank()) return@mapNotNull null
        val spec = if (o.optBoolean("none", false)) null else (parseOneSpec(o) ?: return@mapNotNull null)
        ReminderItem(
            text = text, spec = spec, armed = o.optBoolean("armed", true),
            mainArmed = o.optBoolean("mainArmed", true),
            extra = parseExtraSchedules(o),
            link = o.optString("link", ""),
            zone = if (o === raw) "" else ReminderSet.zoneOf(cfg, raw),
        )
    }
}

/** The "also" array of an item object → its extra schedules, unparseable
 *  ones dropped (the same filtered view the editor shows). */
fun parseExtraSchedules(o: JSONObject): List<ReminderSchedule> {
    val arr = o.optJSONArray("also") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val e = arr.optJSONObject(i) ?: return@mapNotNull null
        val spec = parseOneSpec(e) ?: return@mapNotNull null
        ReminderSchedule(spec, e.optBoolean("armed", true))
    }
}

/** One spec object → AlarmSpec, the same field grammar parseAlarmSpecs
 *  reads — the legacy {"time","days"} shape included, so this reader and
 *  the form's (parseAlarmEditItems) always agree on WHICH items exist:
 *  the panel's tap-to-arm indexes must mean the same item the editor
 *  shows at that position. */
/** Is this stored object a reminder the parsers keep — text, and either a
 *  time that parses or an explicit "no time"? The one test every index-
 *  space walker below must share with [parseReminders]. */
private fun isKeptReminder(o: JSONObject): Boolean =
    o.optString("text").trim().isNotBlank() && (o.optBoolean("none", false) || parseOneSpec(o) != null)

private fun parseOneSpec(o: JSONObject): AlarmSpec? {
    if (o.optBoolean("none", false)) return null
    randomSpecOf(o)?.let { return it }
    val every = o.optInt("every", -1)
    if (every > 0) {
        val unit = o.optString("unit", "")
        if (unit == "days" || unit == "weeks") {
            // an event's repeat read in another zone counts in its own (ReminderSet.here)
            val there = o.optJSONObject("there")
            val tp = (there ?: o).optString("time", "08:00").split(":")
            val h = tp.getOrNull(0)?.toIntOrNull() ?: 8
            val m = tp.getOrNull(1)?.toIntOrNull() ?: 0
            return AlarmSpec.IntervalDays(
                days = every * (if (unit == "weeks") 7 else 1), hour = h, minute = m,
                from = isoDayOrNull((there ?: o).optString("from", ""))?.toString(),
                zone = there?.optString("zone"),
            )
        }
        return AlarmSpec.Interval(every)
    }
    val anchor = o.optString("anchor", "").ifBlank {
        // Legacy shape, mirrored from parseAlarmSpecs.
        val time = o.optString("time", "")
        if (time.isBlank()) return null
        val days = o.optString("days", "").trim()
        if (days.isBlank()) time else "$days $time"
    }
    if (o.optBoolean("once", false)) {
        val tp = anchor.split(":")
        val h = tp.getOrNull(0)?.toIntOrNull() ?: return null
        val m = tp.getOrNull(1)?.toIntOrNull() ?: 0
        return AlarmSpec.Once(h, m, o.optString("date", "").ifBlank { null })
    }
    return AlarmSpec.Anchored(anchor)
}

/**
 * Sets `armed` on the [index]-th PARSEABLE item — the index space the panel
 * and both engines share (parseReminders' filtered view) — by PATCHING the
 * raw stored object in place. Never re-serialises the spec: rebuilding it
 * from the parsed AlarmSpec collapsed "every 3 weeks" into "every 21 days"
 * (AlarmSpec has no unit) and dropped any key the writer didn't know, so a
 * panel tap silently rewrote the user's own setting. The stored form is
 * the user's; arming touches one flag.
 *
 * [armed] null = toggle. Returns null when [index] doesn't resolve.
 */
fun configWithReminderArmed(config: String?, index: Int, armed: Boolean? = null, now: Long = System.currentTimeMillis()): String? {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { return null }
    val arr = cfg.optJSONArray("reminders") ?: return null
    var kept = 0
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        if (!isKeptReminder(o)) continue
        if (kept == index) {
            o.put("armed", armed ?: !o.optBoolean("armed", true))
            ReminderSet.noteSwitched(cfg, o, now)
            return cfg.toString()
        }
        kept++
    }
    return null
}

// ── DONE IS CLEARED, NOT LOST (Jim, 2026-10-01: "done things should not
// continue to show up … the done area needs a button to return to undone").
// A reminder marked done leaves the set and waits under "doneReminders"
// with the uid of the row that recorded it, so Undo — right after, or from
// the history — puts it back exactly as it was. Capped: the oldest fall off.

const val DONE_REMINDERS = "doneReminders"
private const val DONE_REMINDERS_KEPT = 50

/**
 * Moves the [index]-th parseable item out of the set, tagged with
 * [entryUid] (the completion row) and [at]. Returns the new config and
 * the item's text, or null when [index] doesn't resolve.
 */
fun configWithReminderDone(config: String?, index: Int, entryUid: String, at: Long = System.currentTimeMillis()): Pair<String, String>? =
    reminderTicked(config, index, entryUid, at)?.let { it.config to it.text }

/** A tick on a reminder: the new [config], its [text], and the [ring] it answered (that row is answered; no row of its own). */
class ReminderTick(val config: String, val text: String, val ring: String? = null)

/**
 * [configWithReminderDone], and WHAT A TICK MEANS ON AN EVENT'S OWN REMINDER WITH MORE TO COME (eucalendar's, put here
 * as one reminder for all its times): one time is answered and the reminder stays. The ring that waits, when one does
 * ([rings]: its unanswered ones, row to moment); else the next time, ahead of its hour. The done copy holds that
 * time alone, so Restore brings it back.
 */
fun reminderTicked(config: String?, index: Int, entryUid: String, at: Long, rings: List<Pair<String, Long>> = emptyList()): ReminderTick? {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { return null }
    val arr = cfg.optJSONArray("reminders") ?: return null
    var kept = 0
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        if (!isKeptReminder(o)) continue
        if (kept == index) {
            val ring = ReminderSet.ringTicked(cfg, o, rings, at)
            val part = if (ring != null) ReminderSet.part(o, ring.second).put(FamilyCapture.KEY_BACK, 0L).put("tick", entryUid) else ReminderSet.tick(cfg, o, at)
            val copy = part ?: JSONObject(o.toString()).apply {
                // an event's: which coming moment this answered, so that no device puts it back
                if (o.optString("link").isNotBlank()) put(FamilyCapture.KEY_BACK, parseReminders(config).getOrNull(index)?.schedules?.mapNotNull { it.spec.nextAt(at) }?.minOrNull() ?: 0L)
            }
            if (part == null) arr.remove(i)
            val done = cfg.optJSONArray(DONE_REMINDERS) ?: JSONArray().also { cfg.put(DONE_REMINDERS, it) }
            done.put(copy.put("doneAt", at).put("entryUid", ring?.first ?: entryUid))
            while (done.length() > DONE_REMINDERS_KEPT) done.remove(0)
            return ReminderTick(cfg.toString(), o.optString("text"), ring?.first)
        }
        kept++
    }
    return null
}

/** Puts the done reminder recorded by [entryUid] back into the set, at
 *  the end, as it was. Null when nothing is waiting under that uid. */
fun configWithReminderRestored(config: String?, entryUid: String): String? {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { return null }
    val done = cfg.optJSONArray(DONE_REMINDERS) ?: return null
    for (i in 0 until done.length()) {
        val o = done.optJSONObject(i) ?: continue
        if (o.optString("entryUid") != entryUid && o.optString("tick") != entryUid) continue
        done.remove(i)
        if (o.optBoolean(FamilyCapture.KEY_PART)) { ReminderSet.restore(cfg, o); return cfg.toString() }
        val back = JSONObject(o.toString()).apply { remove("doneAt"); remove("entryUid"); remove(FamilyCapture.KEY_BACK) }
        val arr = cfg.optJSONArray("reminders") ?: JSONArray().also { cfg.put("reminders", it) }
        arr.put(back)
        return cfg.toString()
    }
    return null
}

/** The row [uid]'s done reminder is kept under: a tick that answered a ring is kept under the ring's row. */
fun doneReminderRow(config: String?, uid: String): String =
    runCatching { JSONObject(config ?: "{}").optJSONArray(DONE_REMINDERS) }.getOrNull()
        ?.let { d -> (0 until d.length()).mapNotNull { d.optJSONObject(it) }.firstOrNull { it.optString("tick") == uid } }?.optString("entryUid") ?: uid

/** The completion rows whose reminder is waiting to be restored. */
fun doneReminderEntryUids(config: String?): Set<String> {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { return emptySet() }
    val done = cfg.optJSONArray(DONE_REMINDERS) ?: return emptySet()
    return (0 until done.length()).mapNotNull { done.optJSONObject(it)?.optString("entryUid")?.takeIf { u -> u.isNotBlank() } }.toSet()
}

/** Disarms every item in [indices] (the parseReminders index space) in one
 *  pass — the engines' auto-disarm for fired one-offs. */
fun configWithRemindersDisarmed(config: String?, indices: Set<Int>): String? {
    if (indices.isEmpty()) return null
    var out: String? = config
    var changed = false
    indices.forEach { i ->
        configWithReminderArmed(out, i, armed = false)?.let { out = it; changed = true }
    }
    return if (changed) out else null
}

/**
 * Disarms ONE SCHEDULE of an item — (itemIndex, scheduleIndex) in the
 * [ReminderItem.schedules] index space, 0 = the main schedule — by
 * patching the raw config, as [configWithReminderArmed] does. An item with
 * a single schedule is switched off whole (its switch IS the item's); one
 * with extras has just that time switched off, and the item's master
 * switch follows only when its last live time goes. The engines' one-off
 * stand-down: a "once tomorrow" among weekly times fires and steps aside,
 * the weekly times stay.
 */
fun configWithReminderScheduleDisarmed(config: String?, itemIndex: Int, scheduleIndex: Int): String? {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { return null }
    val arr = cfg.optJSONArray("reminders") ?: return null
    var kept = 0
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        if (!isKeptReminder(o)) continue
        if (kept != itemIndex) { kept++; continue }
        val extras = o.optJSONArray("also")
        // Parseable extras only — the index space the item exposes.
        val liveExtras = (0 until (extras?.length() ?: 0)).mapNotNull { k ->
            extras!!.optJSONObject(k)?.takeIf { parseOneSpec(it) != null }
        }
        // The same index space as ReminderItem.schedules: the main time is
        // slot 0 only when the item HAS one (a "no time" main is absent).
        val hasMain = parseOneSpec(o) != null
        val extraIndex = if (hasMain) scheduleIndex - 1 else scheduleIndex
        if (liveExtras.isEmpty()) {
            if (!hasMain || scheduleIndex != 0) return null
            o.put("armed", false)
            return cfg.toString()
        }
        when {
            hasMain && scheduleIndex == 0 -> o.put("mainArmed", false)
            else -> (liveExtras.getOrNull(extraIndex) ?: return null).put("armed", false)
        }
        val anyLive = (hasMain && o.optBoolean("mainArmed", true)) ||
            liveExtras.any { it.optBoolean("armed", true) }
        if (!anyLive) o.put("armed", false)
        return cfg.toString()
    }
    return null
}

/** Several schedule stand-downs in one pass — see [configWithReminderScheduleDisarmed]. */
fun configWithReminderSchedulesDisarmed(config: String?, which: Set<Pair<Int, Int>>): String? {
    if (which.isEmpty()) return null
    var out: String? = config
    var changed = false
    which.forEach { (item, sched) ->
        configWithReminderScheduleDisarmed(out, item, sched)?.let { out = it; changed = true }
    }
    return if (changed) out else null
}

/**
 * The panel's KIND (Jim, 2026-09-09: "we want BOTH types of reminders as
 * valid"): a SINGLE reminder — one thing, a one-off or a cycle, the panel
 * shows it and a tap arms it, like an alarm — or a MANAGER, a set behind
 * one door that a tap opens. Stored as `reminderMode`; a config written
 * before the key existed is read by its shape (several items = manager).
 */
fun reminderMode(config: String?): String {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { JSONObject() }
    cfg.optString("reminderMode", "").takeIf { it == "single" || it == "manager" }?.let { return it }
    val n = cfg.optJSONArray("reminders")?.length() ?: 0
    return if (n > 1) "manager" else "single"
}

/**
 * The MANAGER's write: the whole set through the form's item serialiser
 * (remindersToJson — the same rows the editor's Save writes). A config
 * saved before `reminderMode` existed has no key and is read by shape, so
 * shrinking it to one item would demote it to a single reminder and lose
 * its door: stamp "manager" THEN — and only then. An explicit key is the
 * editor's decision and stands, so a set switched to "single" in the
 * metric editor while the manager sits on the back stack is not undone
 * by the manager's next write. One helper, so the phone engine and the
 * desktop pane write the same document.
 */
fun configWithReminders(config: String?, items: List<com.eumeter.ui.util.ReminderEditItem>, now: Long = System.currentTimeMillis()): String {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { JSONObject() }
    val was = JSONObject(cfg.toString())
    val out = com.eumeter.ui.util.remindersToJson(items)
    if (cfg.has(FamilyCapture.KEY_EVENTS)) {
        // An event's reminder read on another zone's clock and left alone keeps what is stored of it: only its switches are written.
        val turned = (cfg.optJSONArray("reminders") ?: JSONArray()).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
            .mapNotNull { o -> ReminderSet.here(cfg, o).takeIf { it !== o }?.let { o to unswitched(it) } }.toMutableList()
        for (i in 0 until out.length()) {
            val t = turned.firstOrNull { it.second == unswitched(out.getJSONObject(i)) } ?: continue
            turned.remove(t); val new = out.getJSONObject(i); val o = t.first
            o.put("armed", new.optBoolean("armed", true)); if (new.has("mainArmed")) o.put("mainArmed", new.getBoolean("mainArmed"))
            new.optJSONArray("also")?.let { a -> for (k in 0 until a.length()) o.optJSONArray("also")?.optJSONObject(k)?.put("armed", a.getJSONObject(k).optBoolean("armed", true)) }
            out.put(i, o)
        }
    }
    cfg.put("reminders", out)
    ReminderSet.noteSaved(was, cfg, now)
    if (!cfg.has("reminderMode")) cfg.put("reminderMode", "manager")
    return cfg.toString()
}

/** A stored reminder as the editor would hold it, its switches aside. */
private fun unswitched(o: JSONObject): com.eumeter.ui.util.ReminderEditItem? =
    com.eumeter.ui.util.parseReminderEditItems(JSONObject().put("reminders", JSONArray().put(o)).toString()).firstOrNull()
        ?.let { r -> r.copy(armed = true, mainArmed = true, also = r.also.map { it.copy(armed = true) }) }

// ── A SINGLE REMINDER IS ONE THING (Jim, 2026-10-01: "why need a name and
// reminder name, it's just one — maybe optional message only"). Its words
// name the panel; left empty, it is called after its time, like an alarm.

/** "Reminder 17:00", or "Reminder" when there is no time. */
fun reminderAutoName(time: String?): String = if (time.isNullOrBlank()) "Reminder" else "Reminder $time"

/** The one reminder's words made into the panel's name: the words
 *  themselves, or the automatic name when there are none. */
fun singleReminderName(text: String?, time: String?): String =
    text?.trim()?.takeIf { it.isNotBlank() } ?: reminderAutoName(time)

/** Does [name] merely repeat the single reminder's [text] (or its
 *  automatic name), a " (2)" style dedupe suffix allowed? Then the panel
 *  does not print it above the words it already shows. */
fun isSingleReminderName(name: String, text: String?, time: String?): Boolean {
    val own = singleReminderName(text, time)
    return Regex("^" + Regex.escape(own) + "( \\(\\d+\\))?$").matches(name.trim())
}

/** Config key: once a single reminder has fired and nothing is coming
 *  up, its panel goes — the firing stays in the record. */
const val REMINDER_CLEAR_WHEN_PASSED = "clearWhenPassed"

fun reminderClearsWhenPassed(config: String?): Boolean =
    runCatching { JSONObject(config ?: "{}").optBoolean(REMINDER_CLEAR_WHEN_PASSED, false) }.getOrDefault(false)

/** The earliest upcoming firing across [items]: (whenMs, index, item). */
fun nextReminderAt(
    items: List<ReminderItem>,
    now: Long = System.currentTimeMillis(),
): Triple<Long, Int, ReminderItem>? =
    items.mapIndexedNotNull { i, item -> item.nextAt(now)?.let { Triple(it, i, item) } }
        .minByOrNull { it.first }

/**
 * SETTINGS ARE NOT THE MANAGER (Jim, 2026-09-23). A reminder MANAGER's
 * set is kept in the manager — the metric editor shows the panel's own
 * settings (kind, name, colours) and no rows. So a settings save must not
 * rewrite the set from the form's snapshot: the form was opened some time
 * ago, and a one-off that fired and stood itself down meanwhile would be
 * re-armed by the stale copy. [newConfig] is what the editor built;
 * [storedConfig] is the row as it is NOW. For a manager, the stored set
 * wins verbatim; a single reminder (the panel IS it, edited in settings)
 * keeps the editor's write.
 */
fun configKeepingStoredReminders(newConfig: String, storedConfig: String?): String {
    val storedCfg = runCatching { JSONObject(storedConfig ?: return newConfig) }.getOrNull() ?: return newConfig
    val cfg = runCatching { JSONObject(newConfig) }.getOrElse { return newConfig }
    // THE ALARM SWITCH IS THE PANEL'S, NOT THE FORM'S. The form loads
    // `alarmsOn` when it opens and wrote it back on save — so a one-off
    // that had rung and stood itself down was re-armed by any later save
    // of its settings, which is one way "one-off alarms stay armed"
    // (Jim, 2026-10-09). Whatever the row holds now is kept.
    var touched = false
    if (cfg.has("alarms") || storedCfg.has("alarms")) {
        val storedOn = if (storedCfg.has("alarmsOn")) storedCfg.optBoolean("alarmsOn", true) else null
        val formOn = if (cfg.has("alarmsOn")) cfg.optBoolean("alarmsOn", true) else null
        if (storedOn != formOn) {
            cfg.remove("alarmsOn")
            if (storedOn != null) cfg.put("alarmsOn", storedOn)
            touched = true
        }
    }
    if (reminderMode(newConfig) == "manager") {
        storedCfg.optJSONArray("reminders")?.let {
            cfg.put("reminders", it); touched = true
            // and what is known of them: the page holds it as it was when it opened
            for (k in listOf(FamilyCapture.KEY_EVENTS, DONE_REMINDERS)) if (storedCfg.has(k)) cfg.put(k, storedCfg.get(k)) else cfg.remove(k)
        }
    }
    // Untouched = the form's own string, byte for byte.
    return if (touched) cfg.toString() else newConfig
}

/**
 * DONE FROM A NOTIFICATION: which item of the set it takes out, or -1 for
 * none (the firing is answered, the set stays as it is).
 *
 * Only a reminder made of one-offs leaves the set — a repeating one keeps
 * going: Done answered this occurrence, not the habit (Jim, 2026-10-22).
 *
 * TWO WITH THE SAME WORDS ("Call mum" today 18:00 and tomorrow 09:00): the
 * one that fired is the one whose day and time are nearest the firing
 * (walkthrough 2026-11-21).
 *
 * AN EARLY "ALSO" ANSWERS ONLY ITSELF (Jim, 2026-11-21): "if another
 * reminder is coming, don't clear it until the actual reminder and time
 * pass." Done on the 17:30 nudge of an 18:00 reminder used to take the
 * whole item out, so 18:00 never came. Now the item leaves only when none
 * of its live times is still to come after [now] (and after the firing):
 * the fired one-off has already stood itself down, so what is still armed
 * and ahead is exactly what has yet to fire. The manager's own check is
 * unaffected — marking the item done there is the person's say.
 */
fun reminderIndexDoneTakesOut(
    items: List<ReminderItem>,
    text: String?,
    firedAt: Long,
    now: Long,
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
): Int {
    val fired = java.time.Instant.ofEpochMilli(firedAt).atZone(zone)
    val firedDay = fired.toLocalDate().toString()
    val firedMinute = fired.hour * 60 + fired.minute
    val words = text?.trim()
    val index = items.withIndex().filter { (_, item) ->
        item.text == words &&
            item.schedules.isNotEmpty() &&
            item.schedules.all { it.spec is AlarmSpec.Once }
    }.minByOrNull { (_, item) ->
        item.schedules.minOf { sch ->
            val once = sch.spec as AlarmSpec.Once
            (if (once.date != null && once.date != firedDay) 100_000 else 0) +
                kotlin.math.abs(once.hour * 60 + once.minute - firedMinute)
        }
    }?.index ?: return -1
    // Another time of this reminder still to come: it stays, and fires.
    if (items[index].nextAt(maxOf(now, firedAt)) != null) return -1
    return index
}

/**
 * DONE FROM A NOTIFICATION, as a config: the set with the reminder the
 * answered firing [fireUid] (its words [text], due [firedAt]) takes out
 * moved to done under that firing's uid — or null when nothing leaves
 * (a repeat, or another of its times still to come). The phone's
 * notification Done writes exactly this; the sync tests replay it.
 */
fun configAfterReminderAnswered(config: String?, text: String?, firedAt: Long, fireUid: String, now: Long): String? {
    val index = reminderIndexDoneTakesOut(parseReminders(config), text, firedAt, now)
    if (index < 0) return null
    return configWithReminderDone(config, index, fireUid, now)?.first
}

/** The moment a DATED one-off is for (its day at its time, this device's
 *  zone), or null for one that is only a time of day. */
fun AlarmSpec.Once.momentMs(zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Long? {
    val day = date ?: return null
    return runCatching {
        val p = day.split("-").map { it.trim().toInt() }
        java.util.Calendar.getInstance(zone).apply { clear(); set(p[0], p[1] - 1, p[2], hour, minute, 0) }.timeInMillis
    }.getOrNull()
}

/**
 * OVERDUE, NOT NEXT YEAR (Jim, 2026-11-30: "a reminder passed … and now
 * says its in 364 days … obviously weird"). A reminder made only of
 * one-offs, with nothing still to come, that is still in the set — not
 * marked done — is overdue, as in any calendar: this is the latest of its
 * DATED moments that has passed, or null (something to come, a repeat, or
 * a one-off that is only a time of day, whose day was never set).
 */
fun ReminderItem.overdueSince(now: Long): Long? = overdueSinceOf(listOfNotNull(spec) + extra.map { it.spec }, now)

/** [ReminderItem.overdueSince] over the specs of one reminder (switched on
 *  or off — a fired one-off has stood itself down): none still to come,
 *  all one-offs, and the latest dated moment that has passed. */
fun overdueSinceOf(specs: List<AlarmSpec>, now: Long): Long? {
    if (specs.isEmpty() || specs.any { it !is AlarmSpec.Once }) return null
    if (specs.any { it.nextAt(now) != null && (it as AlarmSpec.Once).date != null }) return null
    return specs.mapNotNull { (it as AlarmSpec.Once).momentMs() }.filter { it <= now }.maxOrNull()
}

/** How long a missed dated one-off is still caught up on (see [missedReminderFirings]). */
const val REMINDER_CATCH_UP_MS = 24 * 3_600_000L

/**
 * MISSED, NOT DROPPED: every ARMED dated one-off whose moment has passed
 * within [window] — the phone was off or asleep through it, or the
 * reminder reached this device by sync after its moment. A one-off stands
 * down when it fires, so one still armed after its moment never fired
 * here; the engines fire it late rather than let it go silently (it was
 * `nextAt` → null → nothing scheduled → no notification, ever).
 * (item index, schedule index, moment), in the [ReminderItem.schedules]
 * index space the engines' stand-down uses.
 */
fun missedReminderFirings(
    items: List<ReminderItem>,
    now: Long,
    window: Long = REMINDER_CATCH_UP_MS,
): List<Triple<Int, Int, Long>> = buildList {
    items.forEachIndexed { i, item ->
        if (!item.armed) return@forEachIndexed
        item.schedules.forEachIndexed { j, s ->
            val once = s.spec as? AlarmSpec.Once ?: return@forEachIndexed
            if (!s.armed) return@forEachIndexed
            val at = once.momentMs() ?: return@forEachIndexed
            if (at <= now && now - at <= window) add(Triple(i, j, at))
        }
    }
}

/** How late a repeating reminder's signal may land and still be told for its own moment (see [reminderSignalAwaited], [reminderRearmFloor]). */
const val REMINDER_LATE_MS = 10 * 60_000L

/**
 * A REMINDER'S SIGNAL IS STILL AWAITED: it was armed for [awaitedAt], that
 * moment has come (not more than [REMINDER_LATE_MS] ago), the phone was
 * running then ([bootedAt] is when this run of the phone began), and the
 * signal has not been handled (handling it moves or clears the armed time).
 *
 * Arming again at such a moment must not move on to the NEXT time: Android
 * replaces the signal in flight, and that one firing was never told. Without
 * exact alarms, or while the phone dozes, a signal can be minutes behind;
 * any save, a sync landing, a tap on a reminder tile arms everything again.
 * The engine sends the same signal again instead, to land at once, and the
 * firing is told for the moment it was armed for.
 */
fun reminderSignalAwaited(awaitedAt: Long, now: Long, bootedAt: Long): Boolean =
    awaitedAt in 1..now && now - awaitedAt <= REMINDER_LATE_MS && awaitedAt >= bootedAt

/**
 * FROM WHEN THE NEXT FIRING IS LOOKED FOR, after the signal armed for
 * [scheduledAt] was handled at [now]. Never before a minute past
 * [scheduledAt] (what fell inside that minute was told with it). A signal
 * that landed late does not skip what came due while it was on its way: the
 * search starts there, not at [now], so a second time of the same reminder
 * set, five minutes after the first, is still told (at once, for its own
 * moment). No further back than [REMINDER_LATE_MS]: a signal hours late does
 * not bring a run of stale nudges.
 */
fun reminderRearmFloor(scheduledAt: Long, now: Long): Long =
    maxOf(scheduledAt + 60_000L, now - REMINDER_LATE_MS)

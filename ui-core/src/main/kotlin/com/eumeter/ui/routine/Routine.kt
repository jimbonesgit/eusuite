package com.eumeter.ui.routine

import com.eumeter.common.FamilyTriggers
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/*
 * ROUTINES (docs/ROUTINES.md): a trigger and its consequences. This file is
 * the PURE half — the model, its JSON, when a time trigger next fires, which
 * value a cycling text takes — shared as source by the phone and the
 * desktop, so both read a routine the same way. Firing (alarms, the
 * clock, notifications, the database) belongs to each app.
 *
 * STORAGE: a routine is record data. It travels as ONE row of the record's
 * `settings` array (MergeCore.MERGE_IDENTITY "settings"): uid = key =
 * "routine:<routine uid>", value = the routine's JSON, last writer wins by
 * updatedAt, carried by data.json and the journal like the calendar
 * settings. A deleted routine is the same row with `deletedAt` set — a
 * tombstone that wins by stamp like any other edit, so a deletion reaches
 * every device and an old copy can never bring it back.
 *
 * UNKNOWN FIELDS ARE KEPT. Every level (routine, trigger, step) remembers
 * the JSON it was read from and writes its own fields over a copy of it, so
 * a device on an older build never strips what a newer one added (a guard,
 * a room scope, a new step kind) when it saves.
 */

/** A routine as the person made it. [raw] is the JSON it was read from (null = new). */
data class Routine(
    val uid: String,
    val name: String,
    val enabled: Boolean = true,
    /** "general" in R1; a room's uid later (docs/ROUTINES.md §5.3). */
    val scope: String = Routines.SCOPE_GENERAL,
    /**
     * The FIRST thing that starts it (stored as "trigger"), or
     * [RoutineTrigger.Hand] when nothing does: it then runs by hand, or
     * when a room or another routine calls it (docs/ROUTINES.md §11.1).
     */
    val trigger: RoutineTrigger,
    val steps: List<RoutineStep> = emptyList(),
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val raw: String? = null,
    /** Every further trigger, in the order added (§11.1: "started by any number of triggers"). */
    val more: List<RoutineTrigger> = emptyList(),
    /** ONLY IF (§11.2): one condition tree; null = always. */
    val onlyIf: RoutineCondition? = null,
) {
    val isGeneral: Boolean get() = scope.isBlank() || scope == Routines.SCOPE_GENERAL

    /** Everything that starts it by itself, in order; empty = by hand or by call only. */
    val triggers: List<RoutineTrigger> get() = (listOf(trigger) + more).filter { it !is RoutineTrigger.Hand }

    /** This routine started by exactly [list] (none = by hand or by call only). */
    fun withTriggers(list: List<RoutineTrigger>): Routine {
        val own = list.filter { it !is RoutineTrigger.Hand }
        return copy(trigger = own.firstOrNull() ?: RoutineTrigger.Hand(), more = own.drop(1))
    }
}

sealed class RoutineTrigger {
    abstract val raw: String?

    /** "At a time": [hour]:[minute] local time on [days] (every day by default). */
    data class Time(
        val hour: Int,
        val minute: Int,
        val days: Set<DayOfWeek> = DayOfWeek.values().toSet(),
        override val raw: String? = null,
    ) : RoutineTrigger() {
        val hhmm: String get() = "%02d:%02d".format(hour, minute)
    }

    /** "When an alarm is turned off": the ALARM metric [alarmUid], or any alarm when null. */
    data class Alarm(val alarmUid: String?, override val raw: String? = null) : RoutineTrigger()

    /**
     * "When a timer ends" (R3, 2026-12-06): the countdown of the TIMER
     * metric [timerUid] reaches zero, or any timer's when null. Stored
     * `{"kind":"timer","timer":"<uid>"|"*","on":"end"}`. A stopwatch being
     * stopped is not an end; neither is a countdown stopped early.
     */
    data class Timer(val timerUid: String?, override val raw: String? = null) : RoutineTrigger()

    /**
     * "When a reminder is marked done" (R3): a reminder kept in the REMINDER
     * metric [reminderUid] is marked done, or one kept anywhere when null.
     * Stored `{"kind":"reminder","reminder":"<uid>"|"*","on":"done"}`.
     */
    data class Reminder(val reminderUid: String?, override val raw: String? = null) : RoutineTrigger()

    /**
     * "When something is recorded" (R3): a new entry of the metric
     * [metricUid] is written on this device, by hand or by a routine.
     * Stored `{"kind":"metric","metric":"<uid>","on":"record"}`. "And its
     * value is at least N" is the routine's "Only if" (§11.2: the metric's
     * latest value), judged after the entry is in the record.
     */
    data class Recorded(val metricUid: String, override val raw: String? = null) : RoutineTrigger()

    /**
     * "When anything is recorded" (H7, 2026-12-07): a new entry of ANY
     * general metric that [Routines.recordable] names is written on this
     * device. Stored `{"kind":"metric","metric":"*","on":"record"}`, which
     * a build from before reads as a trigger it cannot run. It fires often:
     * "Only if" (has not run today, a time of day) is what tames it, and
     * its Ask steps are skipped ([Routines.askSkipped]: every answer is an
     * entry, and would start it again).
     */
    data class AnyRecorded(override val raw: String? = null) : RoutineTrigger()

    /**
     * "When a value goes above / below a level" (H7): a new entry of
     * [metricUid] takes its value ([today] false: the metric's latest
     * value) or today's total ([today] true: the sum of the person's day,
     * eu-common FamilyDay) past [level], when before that entry it was not
     * past it. THE CROSSING, not the state: further entries beyond the
     * level start nothing until the value has come back ([Routines.crossed]).
     * Strict, as the goals' own "over" and "under" are. Stored
     * `{"kind":"metric","metric":"<uid>","on":"cross","dir":"above"|"below","level":n,"of":"latest"|"today"}`.
     */
    data class Crossed(
        val metricUid: String,
        val above: Boolean = true,
        val level: Double = 0.0,
        val today: Boolean = false,
        override val raw: String? = null,
    ) : RoutineTrigger()

    /**
     * "When a room is entered / left" (H7): the person walks into the room
     * [roomUid] on this device, or out of it ([enter] false); any room when
     * null. No session is needed: a session's start and end are the room's
     * own calls (§11.3). Stored `{"kind":"room","room":"<uid>"|"*","on":"enter"|"leave"}`.
     */
    data class Room(val roomUid: String?, val enter: Boolean = true, override val raw: String? = null) : RoutineTrigger()

    /**
     * "When another family app says so" (R2, eu-common FamilyTriggers): the
     * trigger [trigger] that [app] offers, with the parameter values the
     * routine asks for ([params]; absent or "*" = any). [label] and
     * [paramLabels] (value → words) are kept from the app's offer when it
     * was chosen, so the routine reads well even while the app is absent.
     */
    data class Family(
        val app: String,
        val trigger: String,
        val params: Map<String, String> = emptyMap(),
        val label: String = "",
        val paramLabels: Map<String, String> = emptyMap(),
        override val raw: String? = null,
    ) : RoutineTrigger()

    /**
     * BY HAND (§11.1): nothing starts it by itself. It runs from "Run now",
     * from its home tile, or when a room's session or another routine calls
     * it. Stored `{"kind":"hand"}` as the routine's "trigger", with an empty
     * "triggers".
     */
    data class Hand(override val raw: String? = null) : RoutineTrigger()

    /** A trigger kind this build does not know (a later stage's): kept, never fired. */
    data class Unknown(override val raw: String) : RoutineTrigger()
}

enum class RecordMode(val key: String) {
    TRUE("true"), FALSE("false"), NUMBER("number"), ADD("add"), TEXT("text");
    companion object { fun of(k: String?): RecordMode = values().firstOrNull { it.key == k } ?: TRUE }
}

enum class TextMode(val key: String) {
    /** One text, tokens expanded. */
    FIXED("fixed"),
    /** The list in order, one value per firing (deterministic — [Routines.cycleIndex]). */
    CYCLE("cycle"),
    /** "HH:mm=value" lines: the value whose time the firing has most recently passed. */
    BY_TIME("byTime");
    companion object { fun of(k: String?): TextMode = values().firstOrNull { it.key == k } ?: FIXED }
}

sealed class RoutineStep {
    /** The step's own id inside its routine — part of what it records' uid. */
    abstract val id: String
    abstract val raw: String?

    data class Record(
        override val id: String,
        val metricUid: String,
        val mode: RecordMode = RecordMode.TRUE,
        val number: Double? = null,
        val text: String = "",
        val textMode: TextMode = TextMode.FIXED,
        val list: List<String> = emptyList(),
        override val raw: String? = null,
    ) : RoutineStep()

    /** Ask for [metricUid]'s value with its own input, or start the survey [surveyUid]. */
    data class Ask(
        override val id: String,
        val metricUid: String? = null,
        val surveyUid: String? = null,
        override val raw: String? = null,
    ) : RoutineStep()

    /**
     * BLOCK APPS (docs/ROUTINES.md §8; Jim, 2026-11-21): keep apps closed
     * for a while — everything but the essentials, or a chosen list as
     * "block these" or "allow only these" — for [minutes] from when the
     * routine runs, or until [until] (HH:mm). [firm]: no way out until the
     * end (the essentials always open); gentle: a pause screen, then "open
     * anyway" for a few minutes. Carried out by euhome on the phone; a
     * computer keeps the step and skips it. [labels] (package → name) keep
     * the list readable on a device that doesn't have the apps.
     *
     * LET THROUGH (§8.6; Jim, 2026-11-21): off by default — a block then
     * only keeps apps closed. On ([through]): calls and messages from the
     * people and sets in [let] (eu-common LetThrough keys: "g:Family",
     * "p:<contact>", starred, eumessages' always-through) come as usual,
     * everyone else's wait quietly until the block ends. [letNames] keep
     * the choice readable (names only; euhome alone reads contacts).
     */
    data class BlockApps(
        override val id: String,
        val what: com.eumeter.common.AppBlocks.What = com.eumeter.common.AppBlocks.What.ESSENTIALS,
        val packages: List<String> = emptyList(),
        val labels: Map<String, String> = emptyMap(),
        val length: com.eumeter.common.AppBlocks.Length = com.eumeter.common.AppBlocks.Length.FOR,
        val minutes: Int = 60,
        val until: String = "18:30",
        val firm: Boolean = true,
        /** Firm: minutes the emergency end counts down first (Jim, 2026-11-21: a choice, 1, 5 or 15; default 1). */
        val emergencyMinutes: Int = 1,
        val through: Boolean = false,
        val let: List<String> = emptyList(),
        val letNames: Map<String, String> = emptyMap(),
        override val raw: String? = null,
    ) : RoutineStep()

    /**
     * HIDE THE CLOCK (docs/ROUTINES.md §11.4; Jim, 2026-11-22): for
     * [minutes] from when the routine runs, or until [until] (HH:mm),
     * eumeter's own surfaces show no time of day (ui-core ClockHide).
     * Alarms and timers ring as ever. A device's own behaviour: each
     * device that runs the routine hides its own clock.
     */
    data class HideClock(
        override val id: String,
        val length: com.eumeter.common.AppBlocks.Length = com.eumeter.common.AppBlocks.Length.FOR,
        val minutes: Int = 60,
        val until: String = "18:30",
        /** Also outside eumeter: the platform's helper covers the system's clock in other apps (the phone: euhome; ClockHide.outside). */
        val outside: Boolean = false,
        override val raw: String? = null,
    ) : RoutineStep()

    /**
     * RUN ANOTHER ROUTINE (docs/ROUTINES.md §11.1; Jim, 2026-11-22: "any
     * routine can have defined actions and defined triggers"): the routine
     * [routineUid] runs here, in this place of the order, under the same
     * firing's slot, if it is on and its own "Only if" holds. Never itself,
     * directly or through others ([Routines.wouldCycle], and the engines'
     * own guard: [Routines.MAX_RUN_DEPTH]).
     */
    data class Run(
        override val id: String,
        val routineUid: String,
        override val raw: String? = null,
    ) : RoutineStep()

    /** A step kind this build does not know: kept in place, skipped when firing. */
    data class Unknown(override val id: String, override val raw: String) : RoutineStep()
}

/** One firing slot of a time trigger: the instant, the local date it belongs to, its label. */
data class RoutineSlot(val at: Long, val date: LocalDate, val label: String)

object Routines {
    const val SCOPE_GENERAL = "general"
    /** The `settings` row key of a routine: "routine:<uid>". */
    const val KEY_PREFIX = "routine:"
    /** Entries a routine writes carry this at the start of their note. */
    const val NOTE_MARK = "↻ "

    fun keyOf(uid: String): String = KEY_PREFIX + uid
    fun isRoutineKey(key: String?): Boolean = key != null && key.startsWith(KEY_PREFIX) && key.length > KEY_PREFIX.length
    fun uidOfKey(key: String): String = key.removePrefix(KEY_PREFIX)

    // ── JSON ──────────────────────────────────────────────────────────────

    private fun obj(raw: String?): JSONObject =
        raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()

    private fun str(o: JSONObject, k: String): String? =
        (o.opt(k) as? String)?.takeIf { it.isNotBlank() }

    fun fromJson(text: String?): Routine? = runCatching {
        val o = JSONObject(text ?: return null)
        val uid = str(o, "uid") ?: return null
        val created = o.optLong("createdAt", 0L)
        val many = o.optJSONArray("triggers")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map(::triggerFrom).filter { it !is RoutineTrigger.Hand }
        }
        Routine(
            uid = uid,
            name = o.optString("name", ""),
            enabled = o.optBoolean("enabled", true),
            scope = str(o, "scope") ?: SCOPE_GENERAL,
            // "triggers" is the whole list when it is there; "trigger" alone is a routine from before 2026-11-22
            trigger = if (many != null) many.firstOrNull() ?: RoutineTrigger.Hand(o.optJSONObject("trigger")?.takeIf { it.optString("kind") == "hand" }?.toString())
                else triggerFrom(o.optJSONObject("trigger")),
            more = many?.drop(1).orEmpty(),
            onlyIf = Conditions.fromJson(o.opt("onlyIf")),
            steps = o.optJSONArray("steps")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::stepFrom) } }.orEmpty(),
            createdAt = created,
            updatedAt = o.optLong("updatedAt", created),
            raw = text,
        )
    }.getOrNull()

    private fun triggerFrom(o: JSONObject?): RoutineTrigger {
        if (o == null) return RoutineTrigger.Time(17, 0)
        return when (o.optString("kind")) {
            "time" -> {
                val (h, m) = parseHhmm(o.optString("at")) ?: (17 to 0)
                val days = o.optJSONArray("days")?.let { a ->
                    (0 until a.length()).mapNotNull { i -> a.optInt(i, 0).takeIf { it in 1..7 }?.let { DayOfWeek.of(it) } }.toSet()
                }?.takeIf { it.isNotEmpty() } ?: DayOfWeek.values().toSet()
                RoutineTrigger.Time(h, m, days, o.toString())
            }
            "alarm" -> RoutineTrigger.Alarm(str(o, "alarm")?.takeIf { it != "*" }, o.toString())
            "hand" -> RoutineTrigger.Hand(o.toString())
            // R3. "on" names the moment; one this build does not know (a later
            // build's "start", "cross") is NOT read as the one it does know.
            "timer" -> if (onIs(o, "end")) RoutineTrigger.Timer(str(o, "timer")?.takeIf { it != "*" }, o.toString())
                else RoutineTrigger.Unknown(o.toString())
            "reminder" -> if (onIs(o, "done")) RoutineTrigger.Reminder(str(o, "reminder")?.takeIf { it != "*" }, o.toString())
                else RoutineTrigger.Unknown(o.toString())
            "metric" -> metricTriggerFrom(o)
            "room" -> when (str(o, "on")) {
                "enter", "leave" -> str(o, "room")?.let { RoutineTrigger.Room(it.takeIf { r -> r != "*" }, str(o, "on") == "enter", o.toString()) }
                    ?: RoutineTrigger.Unknown(o.toString())
                else -> RoutineTrigger.Unknown(o.toString())
            }
            "family" -> {
                val app = str(o, "app"); val trig = str(o, "trigger")
                if (app == null || trig == null) RoutineTrigger.Unknown(o.toString())
                else RoutineTrigger.Family(app, trig, strMap(o.optJSONObject("params")), o.optString("label", ""), strMap(o.optJSONObject("paramLabels")), o.toString())
            }
            else -> RoutineTrigger.Unknown(o.toString())
        }
    }

    /**
     * A metric's trigger: "record" (one metric, or "*" = any) or "cross" (a
     * level). Anything this build cannot read whole (another moment, a
     * direction or a basis from a later build, no number) is kept unknown,
     * never read as the nearest thing it does know.
     */
    private fun metricTriggerFrom(o: JSONObject): RoutineTrigger {
        val metric = str(o, "metric") ?: return RoutineTrigger.Unknown(o.toString())
        return when (str(o, "on") ?: "record") {
            "record" -> if (metric == "*") RoutineTrigger.AnyRecorded(o.toString()) else RoutineTrigger.Recorded(metric, o.toString())
            "cross" -> {
                val dir = str(o, "dir")
                val of = str(o, "of") ?: "latest"
                val level = if (o.has("level") && !o.isNull("level")) o.optDouble("level") else Double.NaN
                if (metric == "*" || dir !in setOf("above", "below") || of !in setOf("latest", "today") || level.isNaN() || level.isInfinite())
                    RoutineTrigger.Unknown(o.toString())
                else RoutineTrigger.Crossed(metric, dir == "above", level, of == "today", o.toString())
            }
            else -> RoutineTrigger.Unknown(o.toString())
        }
    }

    /** The trigger's "on" is [known] (absent reads as it). */
    private fun onIs(o: JSONObject, known: String): Boolean = (str(o, "on") ?: known) == known

    private fun strMap(o: JSONObject?): Map<String, String> {
        o ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (k in o.keys()) (o.opt(k) as? String)?.let { out[k] = it }
        return out
    }

    private fun mapJson(m: Map<String, String>): JSONObject = JSONObject().also { o -> m.forEach { (k, v) -> o.put(k, v) } }

    private fun stepFrom(o: JSONObject): RoutineStep {
        val id = str(o, "id") ?: o.toString().hashCode().toUInt().toString(16)
        return when (o.optString("kind")) {
            "record" -> RoutineStep.Record(
                id = id,
                metricUid = o.optString("metric", ""),
                mode = RecordMode.of(o.optString("mode")),
                number = if (o.has("number") && !o.isNull("number")) o.optDouble("number").takeIf { !it.isNaN() } else null,
                text = o.optString("text", ""),
                textMode = TextMode.of(o.optString("textMode")),
                list = o.optJSONArray("list")?.let { a -> (0 until a.length()).map { a.optString(it, "") } }.orEmpty(),
                raw = o.toString(),
            )
            "ask" -> RoutineStep.Ask(id, str(o, "metric"), str(o, "survey"), o.toString())
            "block" -> RoutineStep.BlockApps(
                id = id,
                what = com.eumeter.common.AppBlocks.What.of(o.optString("what")),
                packages = o.optJSONArray("packages")?.let { a -> (0 until a.length()).map { a.optString(it, "") }.filter { it.isNotBlank() } }.orEmpty().distinct(),
                labels = strMap(o.optJSONObject("labels")),
                length = com.eumeter.common.AppBlocks.Length.of(o.optString("length")),
                minutes = o.optInt("minutes", 60),
                until = o.optString("until", "18:30"),
                firm = o.optBoolean("firm", true),
                emergencyMinutes = o.optInt("emergencyMin", 1).coerceIn(1, 60),
                through = o.optBoolean("through", false),
                let = o.optJSONArray("let")?.let { a -> (0 until a.length()).map { a.optString(it, "") }.filter { it.isNotBlank() } }.orEmpty().distinct(),
                letNames = strMap(o.optJSONObject("letNames")),
                raw = o.toString(),
            )
            "hideClock" -> RoutineStep.HideClock(
                id = id,
                length = com.eumeter.common.AppBlocks.Length.of(o.optString("length")),
                minutes = o.optInt("minutes", 60),
                until = o.optString("until", "18:30"),
                outside = o.optBoolean("outside", false),
                raw = o.toString(),
            )
            "run" -> str(o, "routine")?.let { RoutineStep.Run(id, it, o.toString()) } ?: RoutineStep.Unknown(id, o.toString())
            else -> RoutineStep.Unknown(id, o.toString())
        }
    }

    fun toJson(r: Routine): String = toJsonObject(r).toString()

    fun toJsonObject(r: Routine): JSONObject = obj(r.raw).apply {
        put("uid", r.uid)
        put("name", r.name)
        put("enabled", r.enabled)
        put("scope", r.scope.ifBlank { SCOPE_GENERAL })
        put("trigger", triggerJson(r.triggers.firstOrNull() ?: (r.trigger as? RoutineTrigger.Hand ?: RoutineTrigger.Hand())))
        put("triggers", JSONArray().also { a -> r.triggers.forEach { a.put(triggerJson(it)) } })
        // absent = always; a condition this build cannot read is written back as it came
        r.onlyIf?.let { put("onlyIf", Conditions.toJson(it)) } ?: remove("onlyIf")
        put("steps", JSONArray().also { a -> r.steps.forEach { a.put(stepJson(it)) } })
        put("createdAt", r.createdAt)
        put("updatedAt", r.updatedAt)
    }

    private fun triggerJson(t: RoutineTrigger): JSONObject = when (t) {
        is RoutineTrigger.Time -> obj(t.raw).apply {
            put("kind", "time")
            put("at", t.hhmm)
            put("days", JSONArray().also { a -> t.days.sortedBy { it.value }.forEach { a.put(it.value) } })
        }
        is RoutineTrigger.Alarm -> obj(t.raw).apply {
            put("kind", "alarm")
            put("alarm", t.alarmUid ?: "*")
            put("on", optString("on").ifBlank { "off" })
        }
        is RoutineTrigger.Family -> obj(t.raw).apply {
            put("kind", "family")
            put("app", t.app)
            put("trigger", t.trigger)
            put("params", mapJson(t.params))
            put("label", t.label)
            put("paramLabels", mapJson(t.paramLabels))
        }
        is RoutineTrigger.Timer -> obj(t.raw).apply {
            put("kind", "timer")
            put("timer", t.timerUid ?: "*")
            put("on", "end")
        }
        is RoutineTrigger.Reminder -> obj(t.raw).apply {
            put("kind", "reminder")
            put("reminder", t.reminderUid ?: "*")
            put("on", "done")
        }
        is RoutineTrigger.Recorded -> obj(t.raw).apply {
            put("kind", "metric")
            put("metric", t.metricUid)
            put("on", "record")
        }
        is RoutineTrigger.AnyRecorded -> obj(t.raw).apply {
            put("kind", "metric")
            put("metric", "*")
            put("on", "record")
        }
        is RoutineTrigger.Crossed -> obj(t.raw).apply {
            put("kind", "metric")
            put("metric", t.metricUid)
            put("on", "cross")
            put("dir", if (t.above) "above" else "below")
            put("level", t.level)
            put("of", if (t.today) "today" else "latest")
        }
        is RoutineTrigger.Room -> obj(t.raw).apply {
            put("kind", "room")
            put("room", t.roomUid ?: "*")
            put("on", if (t.enter) "enter" else "leave")
        }
        is RoutineTrigger.Hand -> obj(t.raw).apply { put("kind", "hand") }
        is RoutineTrigger.Unknown -> obj(t.raw)
    }

    private fun stepJson(s: RoutineStep): JSONObject = when (s) {
        is RoutineStep.Record -> obj(s.raw).apply {
            put("id", s.id)
            put("kind", "record")
            put("metric", s.metricUid)
            put("mode", s.mode.key)
            if (s.number != null) put("number", s.number) else remove("number")
            put("text", s.text)
            put("textMode", s.textMode.key)
            put("list", JSONArray().also { a -> s.list.forEach { a.put(it) } })
        }
        is RoutineStep.Ask -> obj(s.raw).apply {
            put("id", s.id)
            put("kind", "ask")
            if (s.metricUid != null) put("metric", s.metricUid) else remove("metric")
            if (s.surveyUid != null) put("survey", s.surveyUid) else remove("survey")
        }
        is RoutineStep.BlockApps -> obj(s.raw).apply {
            put("id", s.id)
            put("kind", "block")
            put("what", s.what.key)
            put("packages", JSONArray().also { a -> s.packages.forEach { a.put(it) } })
            put("labels", mapJson(s.labels.filterKeys { it in s.packages }))
            put("length", s.length.key)
            put("minutes", s.minutes)
            put("until", s.until)
            put("firm", s.firm)
            put("emergencyMin", s.emergencyMinutes)
            put("through", s.through)
            put("let", JSONArray().also { a -> s.let.forEach { a.put(it) } })
            put("letNames", mapJson(s.letNames.filterKeys { it in s.let }))
        }
        is RoutineStep.HideClock -> obj(s.raw).apply {
            put("id", s.id)
            put("kind", "hideClock")
            put("length", s.length.key)
            put("minutes", s.minutes)
            put("until", s.until)
            if (s.outside) put("outside", true) else remove("outside")
        }
        is RoutineStep.Run -> obj(s.raw).apply {
            put("id", s.id)
            put("kind", "run")
            put("routine", s.routineUid)
        }
        is RoutineStep.Unknown -> obj(s.raw).apply { put("id", s.id) }
    }

    // ── The settings row ──────────────────────────────────────────────────

    /** The `settings` row that carries [r] (live), stamped [stamp] by [writer]. */
    fun rowOf(r: Routine, stamp: Long, writer: String): JSONObject = JSONObject()
        .put("uid", keyOf(r.uid)).put("key", keyOf(r.uid))
        .put("value", toJson(r))
        .put("updatedAt", stamp).put("writerId", writer)

    /** [row] made a tombstone: the value kept (for the record), deletedAt set. */
    fun tombstoneOf(row: JSONObject, now: Long, stamp: Long, writer: String): JSONObject =
        JSONObject(row.toString()).put("deletedAt", now).put("updatedAt", stamp).put("writerId", writer)

    fun isDeletedRow(row: JSONObject): Boolean = row.has("deletedAt") && !row.isNull("deletedAt")

    /** The live routine a row carries; null for a tombstone, another key, or a broken value. */
    fun routineOfRow(row: JSONObject): Routine? {
        val key = str(row, "key") ?: str(row, "uid") ?: return null
        if (!isRoutineKey(key) || isDeletedRow(row)) return null
        return fromJson(row.opt("value") as? String)?.takeIf { it.uid == uidOfKey(key) }
    }

    // ── Time ──────────────────────────────────────────────────────────────

    fun parseHhmm(s: String?): Pair<Int, Int>? {
        val m = Regex("^\\s*(\\d{1,2}):(\\d{2})\\s*$").find(s ?: return null) ?: return null
        val h = m.groupValues[1].toInt(); val mm = m.groupValues[2].toInt()
        return if (h in 0..23 && mm in 0..59) h to mm else null
    }

    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** Label of a time trigger's slot — what its entries' uids are derived from. */
    fun timeSlotLabel(date: LocalDate, t: RoutineTrigger.Time): String = "t@${date.format(DATE)}@${t.hhmm}"

    /**
     * Label of a run BY HAND ("Run now", docs/ROUTINES.md §2): the moment of
     * the press. Each press is its own slot — a second press records again,
     * and a hand run never stands in for (or blocks) a scheduled slot.
     */
    fun handSlotLabel(at: Long): String = "h@$at"

    /** Label of an alarm firing: the alarm, the local date and the ring's time. */
    fun alarmSlotLabel(alarmMetricUid: String, ringAt: Long, zone: ZoneId): String {
        val z = Instant.ofEpochMilli(ringAt).atZone(zone)
        return "a@$alarmMetricUid@${z.toLocalDate().format(DATE)}@%02d:%02d".format(z.hour, z.minute)
    }

    /** Label of a timer's end: the timer and the instant its countdown reached zero. */
    fun timerSlotLabel(timerUid: String, endAt: Long): String = "tm@$timerUid@$endAt"

    /** Label of a reminder marked done: its completion row (one per marking). */
    fun reminderSlotLabel(doneEntryUid: String): String = "rd@$doneEntryUid"

    /** Label of a recorded entry: the entry itself, so one entry is one firing wherever it is seen. */
    fun recordSlotLabel(entryUid: String): String = "m@$entryUid"

    /**
     * Label of a room walked into or out of on this device at [at]: each
     * walk is its own slot (a second visit records again).
     */
    fun roomWalkSlotLabel(roomUid: String, at: Long, enter: Boolean): String =
        "rw@$roomUid@$at@" + if (enter) "enter" else "leave"

    /** The instant [t] fires on [date] in [zone] (a DST gap moves it forward, an overlap takes the first). */
    private fun instantOn(date: LocalDate, t: RoutineTrigger.Time, zone: ZoneId): Long =
        ZonedDateTime.of(date, LocalTime.of(t.hour, t.minute), zone).toInstant().toEpochMilli()

    /** The first firing of [t] strictly after [after], or null when it has no day at all. */
    fun nextFireAt(t: RoutineTrigger.Time, after: Long, zone: ZoneId): Long? {
        if (t.days.isEmpty()) return null
        var d = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        repeat(9) {
            if (d.dayOfWeek in t.days) instantOn(d, t, zone).let { if (it > after) return it }
            d = d.plusDays(1)
        }
        return null
    }

    /** Every slot of [t] in (fromExclusive, toInclusive], oldest first. */
    fun slotsBetween(t: RoutineTrigger.Time, fromExclusive: Long, toInclusive: Long, zone: ZoneId): List<RoutineSlot> {
        if (toInclusive <= fromExclusive || t.days.isEmpty()) return emptyList()
        val out = ArrayList<RoutineSlot>()
        var d = Instant.ofEpochMilli(fromExclusive).atZone(zone).toLocalDate().minusDays(1)
        val last = Instant.ofEpochMilli(toInclusive).atZone(zone).toLocalDate().plusDays(1)
        var guard = 0
        while (!d.isAfter(last) && guard++ < 400) {
            if (d.dayOfWeek in t.days) {
                val at = instantOn(d, t, zone)
                if (at > fromExclusive && at <= toInclusive) out += RoutineSlot(at, d, timeSlotLabel(d, t))
            }
            d = d.plusDays(1)
        }
        return out
    }

    /**
     * WHICH VALUE OF A CYCLE A FIRING TAKES — derived, never stored, so every
     * device agrees without a shared counter: the number of firing days of
     * the trigger from the routine's creation date (inclusive) up to the
     * firing's date (exclusive). A time trigger counts only its chosen
     * weekdays; any other trigger counts calendar days (an alarm answered
     * once a day advances once a day). Two devices firing the same slot
     * compute the same index, and so write the same text into the same row.
     */
    fun cycleIndex(r: Routine, date: LocalDate, zone: ZoneId): Long =
        cycleIndex(r.triggers.singleOrNull() ?: RoutineTrigger.Hand(), r.createdAt, date, zone)

    /** As above for one [trigger]: a routine with several triggers, or none, counts calendar days. */
    fun cycleIndex(trigger: RoutineTrigger, createdAt: Long, date: LocalDate, zone: ZoneId): Long {
        val start = Instant.ofEpochMilli(createdAt).atZone(zone).toLocalDate()
        if (!date.isAfter(start)) return 0L
        val days = ChronoUnit.DAYS.between(start, date)
        if (trigger !is RoutineTrigger.Time || trigger.days.size == 7) return days
        if (trigger.days.isEmpty()) return 0L
        val weeks = days / 7
        var n = weeks * trigger.days.size
        var d = start.plusDays(weeks * 7)
        while (d.isBefore(date)) { if (d.dayOfWeek in trigger.days) n++; d = d.plusDays(1) }
        return n
    }

    /** {time} {date} {routine} in [text], for a firing at [at]. */
    fun expandTokens(text: String, at: Long, zone: ZoneId, routineName: String): String {
        if ('{' !in text) return text
        val z = Instant.ofEpochMilli(at).atZone(zone)
        return text
            .replace("{time}", "%02d:%02d".format(z.hour, z.minute))
            .replace("{date}", z.toLocalDate().format(DATE))
            .replace("{routine}", routineName)
    }

    /** "HH:mm=value" lines → (minute of day, value), in time order; lines that are not that shape are skipped. */
    fun parseByTime(list: List<String>): List<Pair<Int, String>> = list.mapNotNull { line ->
        val i = line.indexOf('=')
        if (i <= 0) return@mapNotNull null
        val (h, m) = parseHhmm(line.substring(0, i)) ?: return@mapNotNull null
        (h * 60 + m) to line.substring(i + 1).trim()
    }.sortedBy { it.first }

    /**
     * The text a Record step writes for a firing at [at] on [date]: a fixed
     * text, the cycle's value for that firing, or the value whose time of
     * day was most recently passed (before the first, the last — yesterday
     * evening's value still holds). Tokens expanded. Null = nothing to write.
     */
    fun recordText(
        step: RoutineStep.Record, routine: Routine, at: Long, date: LocalDate, zone: ZoneId,
    ): String? {
        val raw = when (step.textMode) {
            TextMode.FIXED -> step.text
            TextMode.CYCLE -> {
                val items = step.list.map { it.trim() }.filter { it.isNotEmpty() }
                if (items.isEmpty()) return null
                items[Math.floorMod(cycleIndex(routine, date, zone), items.size.toLong()).toInt()]
            }
            TextMode.BY_TIME -> {
                val table = parseByTime(step.list)
                if (table.isEmpty()) return null
                val z = Instant.ofEpochMilli(at).atZone(zone)
                val minute = z.hour * 60 + z.minute
                (table.lastOrNull { it.first <= minute } ?: table.last()).second
            }
        }
        return expandTokens(raw, at, zone, routine.name).trim().takeIf { it.isNotEmpty() }
    }

    // ── Words ─────────────────────────────────────────────────────────────

    private val DAY_SHORT = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    fun daysLabel(days: Set<DayOfWeek>): String {
        val v = days.map { it.value }.sorted()
        return when {
            v.size == 7 -> "every day"
            v == listOf(1, 2, 3, 4, 5) -> "weekdays"
            v == listOf(6, 7) -> "weekends"
            v.isEmpty() -> "no day"
            else -> v.joinToString(", ") { DAY_SHORT[it - 1] }
        }
    }

    /**
     * One line for a list: "17:00 every day", "When Wake up is turned off".
     * [roomName]: a room's name by uid, for "When Lab is entered"; a caller
     * with no rooms to hand says "a room".
     */
    fun describe(t: RoutineTrigger, roomName: (String) -> String? = { null }, alarmName: (String) -> String?): String = when (t) {
        // the clock hidden (EuClock): a list says which days, never at what time (the editor's own field still shows it)
        is RoutineTrigger.Time -> (com.eumeter.look.EuClock.phrase(t.hhmm + " ") + daysLabel(t.days))
        is RoutineTrigger.Alarm -> if (t.alarmUid == null) "When any alarm is turned off"
            else "When ${alarmName(t.alarmUid) ?: "an alarm"} is turned off"
        is RoutineTrigger.Timer -> if (t.timerUid == null) "When any timer ends"
            else "When ${alarmName(t.timerUid) ?: "a timer"} ends"
        is RoutineTrigger.Reminder -> if (t.reminderUid == null) "When a reminder is marked done"
            else "When a reminder in ${alarmName(t.reminderUid) ?: "a list no longer here"} is marked done"
        is RoutineTrigger.Recorded -> "When ${alarmName(t.metricUid) ?: "something no longer here"} is recorded"
        is RoutineTrigger.AnyRecorded -> "When anything is recorded"
        is RoutineTrigger.Crossed -> "When " + (if (t.today) "today's total of " else "") + (alarmName(t.metricUid) ?: "something no longer here") +
            (if (t.above) " goes above " else " goes below ") + levelText(t.level)
        is RoutineTrigger.Room -> "When " + (if (t.roomUid == null) "any room" else roomName(t.roomUid) ?: "a room") +
            if (t.enter) " is entered" else " is left"
        is RoutineTrigger.Family -> familyLine(t)
        is RoutineTrigger.Hand -> "By hand"
        is RoutineTrigger.Unknown -> "A trigger this version can't run"
    }

    /** Every trigger of [r] on one line: "17:00 weekdays · When Wake up is turned off"; "By hand" when it has none. */
    fun describeTriggers(r: Routine, roomName: (String) -> String? = { null }, alarmName: (String) -> String?): String =
        r.triggers.takeIf { it.isNotEmpty() }?.joinToString(" · ") { describe(it, roomName, alarmName) } ?: "By hand"

    /** 7.0 → "7", 7.5 → "7.5": a level as the person typed it. */
    fun levelText(d: Double): String = if (d == Math.floor(d) && !d.isInfinite() && Math.abs(d) < 1e15) d.toLong().toString() else d.toString()

    /** "eumaps · Arrive at a place · Home" — the app, the trigger, the values chosen (any = left out). */
    fun familyLine(t: RoutineTrigger.Family): String {
        val values = t.params.values.filter { it.isNotBlank() && it != FamilyTriggers.ANY }.map { t.paramLabels[it] ?: it }
        // the app as it is called now: a routine kept under a former name (euclock) is the renamed app's
        return (listOf(com.eumeter.common.EuApps.current(t.app), t.label.ifBlank { t.trigger }) + values).joinToString(" · ")
    }

    // ── Family triggers (R2) ──────────────────────────────────────────────

    /**
     * Does [r] run on [fire]? On, general (rooms come with R3's scopes), and
     * triggered by exactly that app's trigger with its parameters holding.
     */
    fun matchesFire(r: Routine, fire: FamilyTriggers.Fire): Boolean =
        r.enabled && r.isGeneral && r.triggers.any { t -> t is RoutineTrigger.Family && FamilyTriggers.matches(t.app, t.trigger, t.params, fire) }

    /** The routines [fire] runs, in the store's order. */
    fun routinesFor(all: List<Routine>, fire: FamilyTriggers.Fire): List<Routine> = all.filter { matchesFire(it, fire) }

    /** What [app]'s routines want of it ([FamilyTriggers.OP_WANTED]): each live general routine's trigger and parameters, once. */
    fun wantsOf(all: List<Routine>, app: String): List<FamilyTriggers.Want> =
        all.asSequence().filter { it.enabled && it.isGeneral }
            .flatMap { r -> r.triggers.asSequence().filterIsInstance<RoutineTrigger.Family>() }
            .filter { com.eumeter.common.EuApps.current(it.app) == com.eumeter.common.EuApps.current(app) }   // a routine kept under the app's former name is still its
            .map { FamilyTriggers.Want(it.trigger, it.params.filterValues { v -> v.isNotBlank() && v != FamilyTriggers.ANY }) }
            .distinct().toList()

    // ── Which triggers start a routine (§11.1) ────────────────────────────

    /**
     * Every time slot of [r] in (fromExclusive, toInclusive], oldest first,
     * over ALL its time triggers. Two triggers that name the same minute of
     * the same day are one slot (one label, so one firing and one row).
     */
    fun timeSlots(r: Routine, fromExclusive: Long, toInclusive: Long, zone: ZoneId): List<RoutineSlot> =
        r.triggers.filterIsInstance<RoutineTrigger.Time>()
            .flatMap { slotsBetween(it, fromExclusive, toInclusive, zone) }
            .distinctBy { it.label }.sortedBy { it.at }

    /** The first time slot of [r] strictly after [after], or null when no time starts it. */
    fun nextFireAt(r: Routine, after: Long, zone: ZoneId): Long? =
        r.triggers.filterIsInstance<RoutineTrigger.Time>().mapNotNull { nextFireAt(it, after, zone) }.minOrNull()

    /**
     * WHEN THE ROUTINES' ONE SIGNAL IS TO BE SET, looked at [now] with every slot up to [handled] already fired.
     * A slot whose time has come and which has not fired yet (its signal is still on its way: a phone without
     * exact alarms, or dozing, delivers minutes late) is OWED: the answer is [now], so the signal that fires it
     * stays due. Until 2026-12-13 any look in that gap (a routine saved, a sync, the clock set) set the signal
     * for the slot AFTER it, in place of the one in flight, and the owed slot was never fired: by the next
     * signal it was past [lateLimitMs] and dropped. Slots before a routine's last edit are not owed, and
     * nothing older than [lateLimitMs] is (the engine's own rules). Null = no time starts anything.
     */
    fun signalAt(routines: List<Routine>, handled: Long, now: Long, lateLimitMs: Long, zone: ZoneId): Long? {
        val from = maxOf(minOf(handled, now), now - lateLimitMs)
        if (routines.any { r -> timeSlots(r, from, now, zone).any { it.at > r.updatedAt } }) return now
        return routines.mapNotNull { nextFireAt(it, maxOf(now, handled), zone) }.minOrNull()
    }

    /** Does the alarm [alarmUid] being turned off start [r]? (On, general, and one of its triggers names it or any alarm.) */
    fun startedByAlarm(r: Routine, alarmUid: String): Boolean =
        r.enabled && r.isGeneral && r.triggers.any { it is RoutineTrigger.Alarm && (it.alarmUid == null || it.alarmUid == alarmUid) }

    // ── eumeter's own events (R3, 2026-12-06) ─────────────────────────────

    /** Does the timer [timerUid]'s countdown ending start [r]? */
    fun startedByTimer(r: Routine, timerUid: String): Boolean =
        r.enabled && r.isGeneral && r.triggers.any { it is RoutineTrigger.Timer && (it.timerUid == null || it.timerUid == timerUid) }

    /** Does a reminder kept in [reminderUid] being marked done start [r]? */
    fun startedByReminder(r: Routine, reminderUid: String): Boolean =
        r.enabled && r.isGeneral && r.triggers.any { it is RoutineTrigger.Reminder && (it.reminderUid == null || it.reminderUid == reminderUid) }

    /**
     * Does a new entry of [metricUid] start [r]? Its own "recorded"
     * trigger, "anything is recorded", or a level of that metric which this
     * entry took its value past ([crossed] answers for one such trigger:
     * the engines judge it from the record, [Routines.crossed]).
     */
    fun startedByRecord(r: Routine, metricUid: String, crossed: (RoutineTrigger.Crossed) -> Boolean = { false }): Boolean =
        r.enabled && r.isGeneral && r.triggers.any {
            when (it) {
                is RoutineTrigger.Recorded -> it.metricUid == metricUid
                is RoutineTrigger.AnyRecorded -> true
                is RoutineTrigger.Crossed -> it.metricUid == metricUid && crossed(it)
                else -> false
            }
        }

    /** Could a new entry of [metricUid] start [r] at all? Cheap (no crossing judged): for deciding whether to look. */
    fun wantsRecord(r: Routine, metricUid: String): Boolean = startedByRecord(r, metricUid) { true }

    /**
     * Is [r] started by an entry of [metricUid] ONLY because anything
     * recorded starts it (no trigger of its own names that metric)? Its
     * Ask steps are then skipped ([askSkipped]).
     */
    fun startedOnlyByAny(r: Routine, metricUid: String): Boolean =
        r.triggers.any { it is RoutineTrigger.AnyRecorded } && r.triggers.none {
            (it is RoutineTrigger.Recorded && it.metricUid == metricUid) || (it is RoutineTrigger.Crossed && it.metricUid == metricUid)
        }

    /**
     * THE CROSSING (H7): did the entry just written take [t]'s value past
     * its level? [before] = the metric's facts WITHOUT that entry, [after]
     * = with it (ui-core MetricFact, as "Only if" reads a metric: a summary
     * row is never a value, a reset holds none, today's total is the sum of
     * the person's day). True when the value is past the level now and was
     * not before: so the first entry past it fires, further ones beyond it
     * do not, and it can fire again once the value has come back. With no
     * value before (a first entry, the first after a reset) "not past"
     * holds; today's total starts each day at 0. Strict: exactly at the
     * level is not past it.
     */
    fun crossed(t: RoutineTrigger.Crossed, before: MetricFact, after: MetricFact): Boolean {
        fun value(f: MetricFact): Double? = if (t.today) f.todayTotal else f.number.takeIf { f.state == MetricFact.State.VALUE }
        fun past(v: Double?): Boolean = v != null && !v.isNaN() && if (t.above) v > t.level else v < t.level
        // today's total with nothing recorded today is 0: "below 5" was already so, and is no crossing
        return past(value(after)) && !past(value(before))
    }

    /** Does any routine in [all] watch a level of [metricUid]? Only then are the facts for [crossed] read. */
    fun asksLevel(all: List<Routine>, metricUid: String): Boolean =
        all.any { r -> r.enabled && r.isGeneral && r.triggers.any { it is RoutineTrigger.Crossed && it.metricUid == metricUid } }

    /** Does any routine in [all] start on a room walked into or out of? */
    fun asksRooms(all: List<Routine>): Boolean = all.any { r -> r.enabled && r.isGeneral && r.triggers.any { it is RoutineTrigger.Room } }

    /** May a level be set on a metric of this kind? Numbers only. */
    fun levelable(type: com.eumeter.ui.model.PanelInputType): Boolean =
        type == com.eumeter.ui.model.PanelInputType.NUMERIC || type == com.eumeter.ui.model.PanelInputType.INTEGER

    /** Does the person walking into ([enter]) or out of the room [roomUid] start [r]? */
    fun startedByRoom(r: Routine, roomUid: String, enter: Boolean): Boolean =
        r.enabled && r.isGeneral && r.triggers.any { it is RoutineTrigger.Room && it.enter == enter && (it.roomUid == null || it.roomUid == roomUid) }

    /** One walk: into ([enter]) or out of a room. */
    data class RoomWalk(val roomUid: String, val enter: Boolean)

    /**
     * What a change of the room being in says, [before] → [now] (a room's
     * uid, null = not in a room): the old one left, then the new one
     * entered. Walking through a door inside a room leaves the outer room
     * and enters the inner one. No change, no walk.
     */
    fun roomWalks(before: String?, now: String?): List<RoomWalk> =
        if (before == now) emptyList() else listOfNotNull(before?.let { RoomWalk(it, false) }, now?.let { RoomWalk(it, true) })

    /**
     * WHAT "RECORDED" MEANS, by kind. An entry of these kinds is a value the
     * person (or a routine) put down. Not an alarm, timer or reminder: their
     * rows are rings and runs, and they have triggers of their own. Not a
     * standing note or to-do list: every save of the text is a row, so a
     * routine would run at each pause in typing. Not a spacer, widget or room
     * door: they record nothing.
     */
    fun recordable(type: com.eumeter.ui.model.PanelInputType): Boolean = when (type) {
        com.eumeter.ui.model.PanelInputType.BOOLEAN, com.eumeter.ui.model.PanelInputType.NUMERIC,
        com.eumeter.ui.model.PanelInputType.INTEGER, com.eumeter.ui.model.PanelInputType.STRING,
        com.eumeter.ui.model.PanelInputType.MULTIPLE_CHOICE, com.eumeter.ui.model.PanelInputType.SURVEY,
        com.eumeter.ui.model.PanelInputType.DURATION -> true
        else -> false
    }

    /**
     * Is an entry written at [now], dated [entryAt], something a "recorded"
     * trigger answers? Not a backfill (it describes the past, as it is kept
     * out of a room's session), and not a row dated long ago or ahead (an
     * import, a corrected clock): the same half hour a late time slot gets.
     */
    fun recordFires(isBackfill: Boolean, entryAt: Long, now: Long, lateMs: Long = FamilyTriggers.LATE_LIMIT_MS): Boolean =
        !isBackfill && entryAt <= now + 60_000L && now - entryAt <= lateMs

    /**
     * THE LOOP GUARD for "recorded" triggers. A routine's own Record step
     * writes an entry, and that entry may start routines like any other, so
     * "when Water is recorded, record Water" would run without end. The
     * firing carries its callers ([chain], the routine a trigger started
     * first, exactly as "Run another routine" does) and an entry a routine
     * wrote starts only routines that pass [mayRun]: never one already
     * running in this firing (so never itself, directly or round a ring),
     * never deeper than [MAX_RUN_DEPTH]. The routines it does start, in the
     * store's order.
     */
    fun startedByRecordIn(
        all: List<Routine>, metricUid: String, chain: List<String>,
        crossed: (RoutineTrigger.Crossed) -> Boolean = { false },
    ): List<Routine> = all.filter { mayRun(chain, it.uid) && startedByRecord(it, metricUid, crossed) }

    /**
     * In a firing that [startedByMetric] being recorded began, an Ask for
     * that same metric is skipped: it was recorded a moment ago, and the
     * answer would start the routine again, asking for ever. [byAny]: the
     * firing began because ANYTHING recorded starts its routine
     * ([startedOnlyByAny]); every answer, to any Ask (a survey's too), is
     * an entry that would start it again, so every Ask is skipped.
     */
    fun askSkipped(step: RoutineStep.Ask, startedByMetric: String?, byAny: Boolean = false): Boolean =
        startedByMetric != null && (byAny || (step.surveyUid == null && step.metricUid == startedByMetric))

    // ── Run another routine (§11.1) ───────────────────────────────────────

    /**
     * How deep "run another routine" may go below the routine a trigger
     * started: A runs B runs C runs D runs E, and E's own Run steps are
     * skipped. With [wouldCycle] refusing loops in the editor this is only
     * ever met by a chain that long, or by a loop that arrived by sync from
     * two devices editing at once.
     */
    const val MAX_RUN_DEPTH = 4

    /** The routines [r] runs, in step order. */
    fun runTargets(r: Routine): List<String> = r.steps.filterIsInstance<RoutineStep.Run>().map { it.routineUid }

    /**
     * Would [from] running [target] make a routine run itself? True when
     * [target] is [from], or reaches it through Run steps of the routines
     * in [all] (as they are saved; [from] itself as it stands in the editor).
     */
    fun wouldCycle(all: List<Routine>, from: Routine, target: String): Boolean {
        if (target == from.uid) return true
        val byUid = all.associateBy { it.uid } + (from.uid to from)
        val seen = HashSet<String>()
        val todo = ArrayDeque(listOf(target))
        while (todo.isNotEmpty()) {
            val uid = todo.removeFirst()
            if (!seen.add(uid)) continue
            for (next in byUid[uid]?.let(::runTargets).orEmpty()) {
                if (next == from.uid) return true
                todo.addLast(next)
            }
        }
        return false
    }

    /**
     * THE ENGINES' OWN GUARD, whatever the editor allowed: may the firing
     * whose callers are [chain] (the routine a trigger started first) go on
     * into [target]? Not into a routine already running in this firing,
     * and not deeper than [MAX_RUN_DEPTH].
     */
    fun mayRun(chain: List<String>, target: String): Boolean = target !in chain && chain.size <= MAX_RUN_DEPTH

    /** The routines whose Run steps call [uid], in the store's order. */
    fun callersOf(all: List<Routine>, uid: String): List<Routine> = all.filter { it.uid != uid && uid in runTargets(it) }

    // ── Not run: said live, never stored (§11.2) ──────────────────────────

    /**
     * "Not run today: condition not met" for a routine's tile and its row
     * in the list: it has an "Only if", it has not run on this device today,
     * and the condition does not hold right now ([holds]; null = not known
     * yet). Computed when shown. A routine that did not run records nothing.
     */
    fun notRunNote(
        r: Routine, lastRun: Long?, holds: Boolean?, now: Long, zone: ZoneId,
        /** When the person's day turns (eu-common FamilyDay): "today" is theirs, not midnight's. */
        dayChangeMinute: Int = com.eumeter.common.FamilyDay.DEFAULT_MINUTE,
        /** The record shows it ran today on some device ([firedInRecord]). */
        ranInRecord: Boolean = false,
    ): String? {
        if (r.onlyIf == null || holds != false || ranInRecord) return null
        if (lastRun != null && lastRun > 0 && com.eumeter.common.FamilyDay.sameDay(lastRun, now, zone, dayChangeMinute)) return null
        return NOT_RUN_NOTE
    }

    // ── "Has run today", from the record (§11.2) ──────────────────────────

    /** An entry as [firedInRecord] needs it. */
    data class FiredRow(val uid: String, val note: String?, val at: Long)

    /** The metrics [r]'s Record steps write into: where its firings leave rows. */
    fun recordMetrics(r: Routine): List<String> =
        r.steps.filterIsInstance<RoutineStep.Record>().map { it.metricUid }.filter { it.isNotBlank() }.distinct()

    /**
     * DID [r] RUN IN [start, end) ON ANY DEVICE, by what the record holds?
     * No new synced data: a Record step's entry already travels, with a uid
     * only a routine's firing makes (SyncStamp.routineFireUid). [rows] =
     * the live entries of [recordMetrics] in that span. One counts when it
     * is a routine's firing AND is this routine's: its uid is the one this
     * routine's time slot of that day derives, or (a firing by hand, an
     * alarm, a room, another app or routine, whose slot cannot be listed)
     * its note is the mark this routine writes. A routine with no Record
     * step leaves nothing to find: it stays known per device.
     */
    fun firedInRecord(r: Routine, rows: Map<String, List<FiredRow>>, start: Long, end: Long, zone: ZoneId): Boolean {
        val steps = r.steps.filterIsInstance<RoutineStep.Record>()
        if (steps.isEmpty()) return false
        val slots = timeSlots(r, start - 1, end - 1, zone)
        val mark = NOTE_MARK + r.name.ifBlank { "Routine" }
        return steps.any { step ->
            val exact = slots.map { com.eumeter.app.domain.sync.SyncStamp.routineFireUid(r.uid, step.id, it.label) }.toSet()
            rows[step.metricUid].orEmpty().any { row ->
                row.at >= start && row.at < end && com.eumeter.app.domain.sync.SyncStamp.isRoutineUid(row.uid) &&
                    (row.uid in exact || row.note?.trim() == mark.trim())
            }
        }
    }

    const val NOT_RUN_NOTE = "Not run today: condition not met"

    // ── Block apps (§8) ───────────────────────────────────────────────────

    /** When [step] fired at [at] ends ([AppBlocks.endAt]); null when it makes no block. */
    fun blockEnd(step: RoutineStep.BlockApps, at: Long, zone: ZoneId): Long? =
        com.eumeter.common.AppBlocks.endAt(at, step.length, step.minutes, step.until, zone)

    /**
     * The block [step] asks euhome for, fired at [at] in [slot]. Its id is
     * derived (routine, step, slot) as Record's entry uids are: the same
     * firing delivered twice is one block.
     */
    fun blockOf(r: Routine, step: RoutineStep.BlockApps, at: Long, slot: String, zone: ZoneId): com.eumeter.common.AppBlocks.Block? {
        val end = blockEnd(step, at, zone) ?: return null
        val what = step.what
        if (what == com.eumeter.common.AppBlocks.What.BLOCK && step.packages.isEmpty()) return null
        val z = Instant.ofEpochMilli(at).atZone(zone)
        return com.eumeter.common.AppBlocks.Block(
            id = com.eumeter.app.domain.sync.SyncStamp.routineFireUid(r.uid, step.id, slot),
            routineUid = r.uid,
            routineName = r.name.ifBlank { "Routine" },
            what = what,
            packages = if (what == com.eumeter.common.AppBlocks.What.ESSENTIALS) emptySet() else step.packages.toSet(),
            firm = step.firm,
            startAt = at,
            endAt = end,
            tzOffsetMin = z.offset.totalSeconds / 60,
            tzId = zone.id,
            through = if (step.through) step.let.toSet() else null,
            emergencyWaitS = step.emergencyMinutes.coerceIn(1, 60) * 60,
        )
    }

    /**
     * WHAT IS SAID WHEN A BLOCK WAS NOT KEPT, or null when it was. Three
     * different things were one sentence ("switched off"): euhome absent,
     * its App blocking off, and its App blocking ON with a service Android
     * has stopped answering through. Each is said as it is, with what to do.
     * [reached]: euhome answered at all. [ready]: it says something will
     * keep the apps closed. [switchedOn]: its switch in Android's
     * Accessibility settings, as eumeter reads it itself.
     */
    fun blockNotKeptNote(reached: Boolean, ready: Boolean, switchedOn: Boolean): String? = when {
        !reached -> "Blocking apps needs euhome, which isn't on this phone (or is too old)."
        ready -> null
        switchedOn -> "euhome's App blocking is switched on, but its service isn't answering, so nothing was blocked. " +
            "In Android's Accessibility settings, switch “euhome · App blocking” off and on again; euhome's page shows when it is running."
        else -> "euhome's App blocking is switched off, so nothing was blocked. Turn it on in euhome."
    }

    /** "Block 3 apps for 1 h, firm" — a step's line in a list. */
    fun blockLine(s: RoutineStep.BlockApps): String {
        val what = when (s.what) {
            com.eumeter.common.AppBlocks.What.ESSENTIALS -> "block everything but the essentials"
            com.eumeter.common.AppBlocks.What.BLOCK -> "block " + appCount(s.packages.size)
            com.eumeter.common.AppBlocks.What.ALLOW -> "allow only " + appCount(s.packages.size)
        }
        val long = when (s.length) {
            com.eumeter.common.AppBlocks.Length.FOR -> "for " + minutesLabel(s.minutes)
            com.eumeter.common.AppBlocks.Length.UNTIL -> "until " + s.until
        }
        return "$what $long" + (if (s.firm) ", firm" else ", gentle") +
            (if (s.firm && s.emergencyMinutes != 1) ", emergency end after " + minutesLabel(s.emergencyMinutes) else "") +
            if (s.through) ", lets " + com.eumeter.common.LetThrough.describe(s.let, s.letNames) + " through" else ""
    }

    // ── Hide the clock (§11.4) ────────────────────────────────────────────

    /** When [step] fired at [at] stops hiding the clock; null when it hides nothing (no minutes, no readable time). */
    fun hideClockEnd(step: RoutineStep.HideClock, at: Long, zone: ZoneId): Long? =
        com.eumeter.common.AppBlocks.endAt(at, step.length, step.minutes, step.until, zone)

    /** "hide the clock for 1 h" — a step's line in a list. */
    fun hideClockLine(s: RoutineStep.HideClock): String = "hide the clock " + when (s.length) {
        com.eumeter.common.AppBlocks.Length.FOR -> "for " + minutesLabel(s.minutes)
        com.eumeter.common.AppBlocks.Length.UNTIL -> "until " + s.until
    } + if (s.outside) ", in other apps too" else ""

    // ── Called by a room (§11.3) ──────────────────────────────────────────

    /**
     * Label of a run a ROOM asked for: the room, its session and which end
     * of it. One session's start is one slot on every device that follows
     * it, so what the routine records converges like a time slot's.
     */
    fun roomSlotLabel(roomUid: String, sessionUid: String, start: Boolean): String =
        "r@$roomUid@$sessionUid@" + if (start) "start" else "end"

    private fun appCount(n: Int) = if (n == 1) "1 app" else "$n apps"

    /** 90 → "1 h 30 min", 45 → "45 min", 120 → "2 h". */
    fun minutesLabel(m: Int): String {
        val h = m / 60; val r = m % 60
        return when { h == 0 -> "$r min"; r == 0 -> "$h h"; else -> "$h h $r min" }
    }

    /** A short id for a new step. */
    fun newStepId(): String = com.eumeter.app.domain.sync.SyncStamp.newUid().take(8)
}

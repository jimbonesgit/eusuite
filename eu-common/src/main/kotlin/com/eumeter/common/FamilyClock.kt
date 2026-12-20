package com.eumeter.common

import org.json.JSONArray
import org.json.JSONObject

/**
 * EUTIME ⇄ EUMETER: everything that rings, read and changed through the
 * seam (docs/EUTIME.md §1–§4; INTEGRATION.md §10.1 "Basics alone, richer
 * together", Jim 2026-11-20).
 *
 * eumeter keeps the record and THE ONE RINGING ENGINE on a phone: its ALARM,
 * TIMER and REMINDER metrics, rung by its alarm path. eutime is the richer
 * home and editor for them. It never schedules anything of eumeter's itself:
 * it asks eumeter's door, eumeter changes its own metric config, and its own
 * engine re-arms from that as after any save.
 *
 * This file is the SHAPE both sides read and write (plain Kotlin + org.json,
 * tested on the JVM). The ops, answered by eumeter to eutime alone (the
 * caller as Android names it, signed alike):
 *
 *  - [OP_LIST]    arg "<fromMs>..<toMs>" → [Listing]: every live alarm,
 *                 timer and reminder, with each one's next ring and its
 *                 rings inside the window (the day strip).
 *  - [OP_EDIT]    arg [Edit] → `{ok, uid}`: create (uid null) or change one.
 *  - [OP_ARM]     arg `{uid, on, index?}` → `{ok}`: the arm switch (index =
 *                 one line of a reminder set).
 *  - [OP_DELETE]  arg `{uid}` → `{ok}`: ARCHIVED in eumeter (it comes back
 *                 from eumeter's archive; nothing is lost). eutime asks first.
 *  - [OP_TIMER]   arg [TimerAct] → `{ok, uid}`: start / pause / resume /
 *                 stop / discard / extend a TIMER metric's run. `quick` IS
 *                 REFUSED (2026-11-22, Jim: "the same offence"): it made a
 *                 TIMER metric called "Quick timer" in the person's record
 *                 for every one-off countdown. A quick timer runs and rings
 *                 on eutime's own engine now and writes nothing here.
 *                 NO TILE UNASKED: everything made through [OP_EDIT] — an
 *                 alarm, a timer, a reminder — is marked ([OWN_GRID_KEY])
 *                 and eumeter gives it no home tile of its own accord.
 *  - [OP_ANSWERS] arg "<fromMs>..<toMs>" → [Answer] rows: each alarm ring in
 *                 the window — answered or not, how fast, how many snoozes
 *                 (eutime's data page).
 *  - [OP_METRICS] arg [MetricsAsk] → [MetricChoice] list: the person's
 *                 DURATION and NUMBER metrics in the order they live (home
 *                 page by page, then cabinets, then no tile — never A–Z),
 *                 for eutime's picker. IT NEVER MAKES A METRIC (2026-11-22:
 *                 the old "new" made one called "Stopwatch" at a tap, and
 *                 "Stopwatch (2)" at the next): a new metric is made in
 *                 eumeter's own editor, by the person, with their name.
 *  - [OP_ENTRY]   arg [FamilyCapture.Entry] JSON with its metric → `{ok, uid}`:
 *                 one run of a stopwatch TIED to that metric, logged by
 *                 eumeter's own entry path (which decides the room): the
 *                 length itself into a duration metric, a number of
 *                 [FamilyCapture.Entry.unit]s into a number metric, with the
 *                 run's own tags. The person chose the metric in eutime's
 *                 picker; that is the consent, so nothing asks again
 *                 (docs/EUTIME.md §8). With [FamilyCapture.Entry.entry] the
 *                 same uid again CHANGES that entry (its value, time, note,
 *                 tags) — and brings it back if it was deleted.
 *  - [OP_ENTRY_DELETE] arg `{entry}` → `{ok}`: deletes one entry eutime
 *                 wrote ([FamilyCapture.wroteEntry]; no other entry can be
 *                 named), as a delete in eumeter's own log does.
 *  - [OP_ENTRIES] arg [EntriesAsk] → [EntryPage]: a page of ONE metric's
 *                 recent entries, newest first (uid, value, time, tags,
 *                 note) — the run history of a stopwatch or timer linked to
 *                 that metric (Jim, 2026-11-22: "eutime can read
 *                 eumeter"). Only a duration or number metric ([RUN_TYPES])
 *                 can be named: the kinds a link can point at.
 *  - [OP_ROW]     arg [RowAct] → `{ok}`: the person CHANGES or DELETES one
 *                 row shown in that list — an explicit act on one entry, so
 *                 it may be one eutime did not write. The entry must belong
 *                 to the metric named, and that metric must be a duration
 *                 or number metric; nothing else can be reached. Every other
 *                 write keeps its guard ([OP_ENTRY] and [OP_ENTRY_DELETE]
 *                 take eutime's own entries only).
 *
 *  - [OP_REMINDERS] arg [RemindersAct] → [RemindersPage]: ONE REMINDER
 *                 METRIC WHOLE (2026-12-20): every reminder in it with all
 *                 its times, and what came of the past ones; and the acts of
 *                 eumeter's own reminder manager on it. What lets eutime and
 *                 eucalendar SHOW a reminder that is tapped there and let it
 *                 be changed on the spot (ui-core reminder/FamilyReminders.kt)
 *                 rather than name its set and point at another app.
 *
 * Replies carry their JSON under [KEY_JSON]. A null reply means "absent"
 * (eumeter not installed, older, or the caller not eutime) — eutime then
 * runs its own plain engine (C4).
 */
object FamilyClock {
    const val OP_LIST = "clock-list"
    const val OP_EDIT = "clock-edit"
    const val OP_ARM = "clock-arm"
    const val OP_DELETE = "clock-delete"
    const val OP_TIMER = "clock-timer"
    const val OP_ANSWERS = "clock-answers"
    const val OP_METRICS = "clock-metrics"
    const val OP_ENTRY = "clock-entry"
    const val OP_ENTRY_DELETE = "clock-entry-delete"
    const val OP_ENTRIES = "clock-entries"
    const val OP_ROW = "clock-row"
    const val OP_REMINDERS = "clock-reminders"
    val OPS = listOf(OP_LIST, OP_EDIT, OP_ARM, OP_DELETE, OP_TIMER, OP_ANSWERS, OP_METRICS, OP_ENTRY, OP_ENTRY_DELETE, OP_ENTRIES, OP_ROW, OP_REMINDERS)

    /** A metric a run can go into: the length itself, or a number of minutes / seconds / hours. */
    const val TYPE_DURATION = "DURATION"
    const val TYPE_NUMERIC = "NUMERIC"
    const val TYPE_INTEGER = "INTEGER"
    val RUN_TYPES = setOf(TYPE_DURATION, TYPE_NUMERIC, TYPE_INTEGER)

    /** `{entry}` — [OP_ENTRY_DELETE]'s arg, and the entry uid read back from one (null unless it is eutime's own). */
    fun entryDeleteJson(entryUid: String): String = JSONObject().put("entry", entryUid).toString()
    fun parseEntryDelete(arg: String?): String? = runCatching {
        JSONObject(arg ?: return null).optString("entry").takeIf { FamilyCapture.wroteEntry(EuApps.EUTIME.name, it) }
    }.getOrNull()

    const val KEY_JSON = "json"

    /**
     * The config key that marks a "Quick timer" TIMER metric eutime made in eumeter before 2026-11-22 (one per
     * one-off countdown running at once). None is made any more; the ones in a record are the person's to
     * remove, and are still read here so they get no tile and stay off eutime's grid while idle.
     */
    const val QUICK_KEY = "euclockQuick"

    /** Is this metric config one of those quick timers? */
    fun isQuick(config: String): Boolean =
        QUICK_KEY in config && runCatching { JSONObject(config).optBoolean(QUICK_KEY, false) }.getOrDefault(false)

    /**
     * The config key that marks an alarm, timer or reminder MADE IN EUTIME
     * (Jim, 2026-11-22: "eutime timers and stopwatches on its own grid
     * shouldn't automatically be forced on home"; and of alarms and
     * reminders, the same day: "also wait for put on home when new"). It
     * lives in eutime; in eumeter it has NO tile until the person puts one
     * there ("Put on home" in eutime, or eumeter's own "No tile here › Put
     * here"). The mark travels with the metric, so no device's repair gives
     * it a tile for want of one ([homeUnasked]); a tile, once put, is removed
     * like any other and the thing stays — and rings: no engine reads tiles.
     */
    const val OWN_GRID_KEY = "eutimeGrid"

    /**
     * Is this metric config one eumeter must NOT give a tile unasked —
     * something made in eutime ([OWN_GRID_KEY]) or one of the quick timers
     * it used to keep here ([QUICK_KEY])? Read by eumeter's "no tile? give
     * it one" repair.
     */
    fun homeUnasked(config: String?): Boolean {
        if (config == null || (OWN_GRID_KEY !in config && QUICK_KEY !in config)) return false
        val c = runCatching { JSONObject(config) }.getOrNull() ?: return false
        return c.optBoolean(OWN_GRID_KEY, false) || c.optBoolean(QUICK_KEY, false)
    }

    // ── "Put on home" (the family's own ask: eu-seam EuPin on the phone, eumeter's `pin` on the desktop) ──

    /** eu://eutime/item/<uid>: one alarm, timer or reminder, opened in eutime. */
    const val LINK_ITEM = "item"
    /** eu://eutime/watch/<id>: one of eutime's stopwatches. */
    const val LINK_WATCH = "watch"

    /** [line]: which reminder of a set is meant (its [Line.index]); eutime shows the set with that one marked. */
    fun itemLink(uid: String, label: String? = null, line: Int? = null) =
        EuLink(EuApps.EUTIME.name, LINK_ITEM, uid, label, line?.let { mapOf("line" to it.toString()) } ?: emptyMap())

    /** What an [itemLink] names. */
    data class ItemRef(val uid: String, val line: Int? = null)
    fun itemOf(link: EuLink?): ItemRef? =
        link?.takeIf { EuApps.byName(it.app) == EuApps.EUTIME && it.kind == LINK_ITEM && it.id.isNotBlank() }?.let { ItemRef(it.id, it.params["line"]?.toIntOrNull()) }

    /**
     * The same thing in eumeter, where there is no eutime: a reminder in its reminder manager, an alarm in its
     * own editor (eumeter has no page that only shows one), anything else on its data page.
     */
    fun inEumeter(uid: String, kind: Kind?, label: String? = null) = EuLink(EuApps.EUMETER.name, "metric", uid, label,
        when (kind) { Kind.REMINDER -> mapOf("do" to "reminders"); Kind.ALARM -> mapOf("do" to "edit"); else -> emptyMap() })

    fun watchLink(id: String, label: String? = null) = EuLink(EuApps.EUTIME.name, LINK_WATCH, id, label)

    /**
     * The uid a link asked onto the home names when it is eutime's link to
     * an alarm, timer or reminder ([itemLink]), else null. eumeter, asked to
     * pin one that is a metric of its own record, puts THAT METRIC'S OWN TILE
     * on the page (the same timer, with its acts on its face) rather than a
     * link to it; anything else stays a link tile like every family pin.
     */
    fun pinnedItem(link: EuLink?): String? =
        link?.takeIf { EuApps.byName(it.app)?.name == EuApps.EUTIME.name && it.kind == LINK_ITEM }?.id?.takeIf { it.isNotBlank() }

    enum class Kind { ALARM, TIMER, REMINDER;
        companion object { fun of(s: String?): Kind? = entries.firstOrNull { it.name.equals(s, ignoreCase = true) } }
    }

    /**
     * ONE TIME OF DAY an alarm rings at, in the shape eutime edits:
     *  - [once] true: a one-off — on [date] ("yyyy-MM-dd") when given, else
     *    the next time the clock reads it; it switches itself off after.
     *  - [days] empty and not once: every day.
     *  - [days] 1 = Monday … 7 = Sunday: those weekdays.
     * Anything richer (every N minutes, every N days, days of the month, a
     * random window) stays eumeter's: it is counted in [Item.other] and kept
     * untouched by every edit.
     */
    data class Time(
        val hour: Int,
        val minute: Int,
        val days: Set<Int> = emptySet(),
        val once: Boolean = false,
        val date: String? = null,
    ) {
        val hhmm: String get() = "%02d:%02d".format(hour, minute)
        val valid: Boolean get() = hour in 0..23 && minute in 0..59 && days.all { it in 1..7 }

        fun toJson(): JSONObject = JSONObject().apply {
            put("h", hour); put("m", minute)
            if (days.isNotEmpty()) put("days", JSONArray(days.sorted()))
            if (once) put("once", true)
            date?.let { put("date", it) }
        }

        companion object {
            fun from(o: JSONObject?): Time? {
                o ?: return null
                val h = o.optInt("h", -1); val m = o.optInt("m", -1)
                val days = o.optJSONArray("days")?.let { a -> (0 until a.length()).map { a.optInt(it) }.toSet() } ?: emptySet()
                return Time(h, m, days, o.optBoolean("once", false), o.optString("date", "").ifBlank { null }).takeIf { it.valid }
            }

            /** "07:30" → Time; null when it isn't one. */
            fun parse(hhmm: String, days: Set<Int> = emptySet(), once: Boolean = false, date: String? = null): Time? {
                val p = hhmm.trim().split(":")
                if (p.size != 2) return null
                val h = p[0].toIntOrNull() ?: return null
                val m = p[1].toIntOrNull() ?: return null
                return Time(h, m, days, once, date).takeIf { it.valid }
            }

            /** The weekday words, Monday first, as eumeter's anchors spell them. */
            val DAY_CODES = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
        }
    }

    /** A timer's run in flight, as eumeter's TimerRun holds it (wall-clock anchored). */
    data class Run(
        val startedAt: Long,
        val targetMs: Long?,
        val pausedAccum: Long = 0L,
        val pauseStartedAt: Long? = null,
        val finishedAt: Long? = null,
    ) {
        val running: Boolean get() = pauseStartedAt == null && finishedAt == null
        val paused: Boolean get() = pauseStartedAt != null && finishedAt == null
        fun elapsedMs(now: Long): Long = when {
            finishedAt != null && targetMs != null -> targetMs
            else -> ((pauseStartedAt ?: now) - startedAt - pausedAccum).coerceAtLeast(0L)
        }
        fun remainingMs(now: Long): Long? = targetMs?.let { (it - elapsedMs(now)).coerceAtLeast(0L) }
        val dueAt: Long? get() = if (targetMs != null && running) startedAt + pausedAccum + targetMs else null

        fun toJson(): JSONObject = JSONObject().apply {
            put("startedAt", startedAt)
            targetMs?.let { put("targetMs", it) }
            put("pausedAccum", pausedAccum)
            pauseStartedAt?.let { put("pauseStartedAt", it) }
            finishedAt?.let { put("finishedAt", it) }
        }

        companion object {
            fun from(o: JSONObject?): Run? {
                o ?: return null
                if (!o.has("startedAt")) return null
                return Run(
                    o.optLong("startedAt"),
                    if (o.has("targetMs")) o.optLong("targetMs") else null,
                    o.optLong("pausedAccum", 0L),
                    if (o.has("pauseStartedAt")) o.optLong("pauseStartedAt") else null,
                    if (o.has("finishedAt")) o.optLong("finishedAt") else null,
                )
            }
        }
    }

    /** One line of a reminder set (eumeter's REMINDER metric): its index there, its words, its switch. */
    data class Line(val index: Int, val text: String, val armed: Boolean, val next: Long?, val time: Time? = null,
                    /** What the reminder is about, as a family link (an appointment, a conversation); "" = nothing. */
                    val link: String = "",
                    /** This reminder's own rings inside the asked window, whatever kind of time they come from. */
                    val rings: List<Long> = emptyList()) {
        fun toJson(): JSONObject = JSONObject().apply {
            if (rings.isNotEmpty()) put("rings", JSONArray(rings))
            put("index", index); put("text", text); put("armed", armed)
            next?.let { put("next", it) }
            time?.let { put("time", it.toJson()) }
            if (link.isNotBlank()) put("link", link)
        }
        companion object {
            fun from(o: JSONObject): Line = Line(
                o.optInt("index"), o.optString("text"), o.optBoolean("armed", true),
                if (o.has("next")) o.optLong("next") else null, Time.from(o.optJSONObject("time")),
                o.optString("link").takeIf { EuLink.looksLike(it) }.orEmpty(),
                longs(o.optJSONArray("rings")),
            )
        }
    }

    /** One thing that rings, as eumeter has it. */
    data class Item(
        /** eumeter's record uid for the metric (stable across devices). */
        val uid: String,
        val kind: Kind,
        val name: String,
        val armed: Boolean,
        /** The next ring, or null (off, or nothing to come). */
        val next: Long?,
        /** Every ring inside the asked window, in time order. */
        val rings: List<Long> = emptyList(),
        /** The times eutime can edit ([Time]). */
        val times: List<Time> = emptyList(),
        /** How many of its times are richer than [Time] (kept as they are by every edit). */
        val other: Int = 0,
        /** eumeter's own words for when it rings ("Weekdays 07:30"). */
        val summary: String = "",
        val message: String = "",
        val snooze: List<Int> = emptyList(),
        /** Timer: the length a start runs (s), the kept lengths, and whether it counts up instead. */
        val timerSecs: Long = 0L,
        val presets: List<Long> = emptyList(),
        val stopwatch: Boolean = false,
        val run: Run? = null,
        /** One of eutime's quick timers (no tile in eumeter). */
        val quick: Boolean = false,
        /** Reminder: its lines, and whether it is a set ("manager") rather than one reminder. */
        val lines: List<Line> = emptyList(),
        val manager: Boolean = false,
        /** Is this ringing (or a finished timer waiting to be turned off) right now? */
        val ringing: Boolean = false,
        /**
         * ONE ALARM MODEL (Jim, 2026-11-20: "they are shared and the same"):
         * the alarm's stored `alarms` array exactly as eumeter keeps it (JSON
         * array text) — every kind of time, the richer ones included — so
         * eutime edits it with eumeter's own fields (ui-core AlarmFormFields)
         * and nothing is a subset. Blank from an older eumeter: [times] then.
         */
        val alarms: String = "",
        /** The ring sound, eumeter's `alarmSound`: "" = random each ring, "system" = the phone's default alarm, else a sound URI. */
        val sound: String = "",
        /** It has a tile in eumeter (home or a cabinet): a timer's tile is then a widget of the same timer. */
        val tile: Boolean = false,
        /**
         * TIMER: the metric its runs are also logged into ("" = none) — eumeter's own `timerLink` for a timer
         * eumeter keeps (ONE mechanism: the link set in eumeter's timer tile is this one), or eutime's own link
         * for a countdown of its own engine. [linkName] is that metric's name now; [linkUnit] what one number
         * is when it is a NUMBER metric ([FamilyCapture.UNITS]; "" for a duration metric).
         */
        val link: String = "",
        val linkName: String = "",
        val linkUnit: String = "",
    ) {
        /**
         * WHICH REMINDERS OF A SET a ring at [at] is (two may stand at the same minute): the armed lines whose next
         * ring it is, or whose time and day it is. Empty when none can be told; a lone line is always it.
         */
        fun linesAt(at: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): List<Line> {
            if (lines.isEmpty()) return emptyList()
            // told by eumeter itself, for every kind of time (an extra one, every N hours, a random one)
            lines.filter { at in it.rings }.ifEmpty { null }?.let { return it }
            val armedOnes = lines.filter { it.armed }.ifEmpty { lines }
            val c = java.util.Calendar.getInstance(zone).apply { timeInMillis = at }
            val hhmm = "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
            val day = (c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7 + 1      // Monday = 1
            fun fits(l: Line): Boolean {
                val t = l.time ?: return false
                if (t.hhmm != hhmm) return false
                if (t.once) return t.date == "%04d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
                return t.days.isEmpty() || day in t.days
            }
            return armedOnes.filter { it.next == at || fits(it) }.ifEmpty { listOfNotNull(armedOnes.singleOrNull()) }
        }

        fun toJson(): JSONObject = JSONObject().apply {
            put("uid", uid); put("kind", kind.name); put("name", name); put("armed", armed)
            if (tile) put("tile", true)
            if (link.isNotBlank()) { put("link", link); put("linkName", linkName); if (linkUnit.isNotBlank()) put("linkUnit", linkUnit) }
            next?.let { put("next", it) }
            if (rings.isNotEmpty()) put("rings", JSONArray(rings))
            if (times.isNotEmpty()) put("times", JSONArray().apply { times.forEach { put(it.toJson()) } })
            if (other > 0) put("other", other)
            if (summary.isNotBlank()) put("summary", summary)
            if (message.isNotBlank()) put("message", message)
            if (snooze.isNotEmpty()) put("snooze", JSONArray(snooze))
            if (timerSecs > 0) put("timerSecs", timerSecs)
            if (presets.isNotEmpty()) put("presets", JSONArray(presets))
            if (stopwatch) put("stopwatch", true)
            run?.let { put("run", it.toJson()) }
            if (quick) put("quick", true)
            if (lines.isNotEmpty()) put("lines", JSONArray().apply { lines.forEach { put(it.toJson()) } })
            if (manager) put("manager", true)
            if (ringing) put("ringing", true)
            if (alarms.isNotBlank()) put("alarms", alarms)
            if (sound.isNotBlank()) put("sound", sound)
        }

        companion object {
            fun from(o: JSONObject): Item? {
                val uid = o.optString("uid").ifBlank { return null }
                val kind = Kind.of(o.optString("kind")) ?: return null
                return Item(
                    uid = uid, kind = kind, name = o.optString("name"), armed = o.optBoolean("armed", true),
                    next = if (o.has("next")) o.optLong("next") else null,
                    rings = longs(o.optJSONArray("rings")),
                    times = o.optJSONArray("times")?.let { a -> (0 until a.length()).mapNotNull { Time.from(a.optJSONObject(it)) } } ?: emptyList(),
                    other = o.optInt("other", 0),
                    summary = o.optString("summary", ""),
                    message = o.optString("message", ""),
                    snooze = longs(o.optJSONArray("snooze")).map { it.toInt() },
                    timerSecs = o.optLong("timerSecs", 0L),
                    presets = longs(o.optJSONArray("presets")),
                    stopwatch = o.optBoolean("stopwatch", false),
                    run = Run.from(o.optJSONObject("run")),
                    quick = o.optBoolean("quick", false),
                    lines = o.optJSONArray("lines")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Line::from) } } ?: emptyList(),
                    manager = o.optBoolean("manager", false),
                    ringing = o.optBoolean("ringing", false),
                    alarms = o.optString("alarms", ""),
                    sound = o.optString("sound", ""),
                    tile = o.optBoolean("tile", false),
                    link = o.optString("link", ""),
                    linkName = o.optString("linkName", ""),
                    linkUnit = o.optString("linkUnit", "").takeIf { it in FamilyCapture.UNITS }.orEmpty(),
                )
            }
        }
    }

    /** [OP_LIST]'s answer. [at] = when eumeter worked it out. */
    data class Listing(val at: Long, val items: List<Item>) {
        fun toJson(): String = JSONObject().apply {
            put("v", 1); put("at", at)
            put("items", JSONArray().apply { items.forEach { put(it.toJson()) } })
        }.toString()

        /** Everything that will ring, NEXT RING FIRST; nothing to come goes last, by name. */
        val byNext: List<Item> get() = items.sortedWith(compareBy<Item>({ it.next == null }, { it.next ?: Long.MAX_VALUE }, { it.name.lowercase() }))

        /** Every ring in the window, from every item, in time order: (ms, item). */
        val strip: List<Pair<Long, Item>> get() = items.flatMap { i -> i.rings.map { it to i } }.sortedBy { it.first }

        companion object {
            fun parse(text: String?): Listing? = runCatching {
                val o = JSONObject(text ?: return null)
                val a = o.optJSONArray("items") ?: JSONArray()
                Listing(o.optLong("at"), (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Item::from) })
            }.getOrNull()
        }
    }

    /**
     * A CREATE OR A CHANGE ([OP_EDIT]). Null fields are left as they are
     * (on a create: eumeter's defaults). [times] replaces only the times
     * eutime can edit; eumeter's richer ones ([Item.other]) stay.
     */
    data class Edit(
        val uid: String? = null,
        val kind: Kind,
        val name: String? = null,
        val times: List<Time>? = null,
        val message: String? = null,
        val snooze: List<Int>? = null,
        val armed: Boolean? = null,
        val timerSecs: Long? = null,
        val presets: List<Long>? = null,
        val stopwatch: Boolean? = null,
        /** A single reminder's words. */
        val text: String? = null,
        /** The WHOLE stored `alarms` array (eumeter's shape, JSON array text): replaces every time, richer ones included. Wins over [times]. */
        val alarms: String? = null,
        /** The ring sound (alarm or timer), eumeter's `alarmSound` vocabulary ([Item.sound]); "" = back to random. */
        val sound: String? = null,
        /**
         * true: give it a tile on eumeter's main home when it has none. NOT SENT BY EUTIME ANY MORE (2026-11-22):
         * its "Put on home" is the family's pin ask ([pinnedItem]), answered by the home with its own question.
         * Still answered for an older eutime, where it was the person's tap.
         */
        val tile: Boolean? = null,
        /**
         * TIMER: the metric every run is also logged into — its record uid; "" REMOVES the link (nothing in
         * the record changes); null leaves it. [linkUnit]: for a number metric, what one number is
         * ([FamilyCapture.UNITS]); read only together with [link].
         */
        val link: String? = null,
        val linkUnit: String? = null,
    ) {
        fun toJson(): String = JSONObject().apply {
            uid?.let { put("uid", it) }
            tile?.let { put("tile", it) }
            link?.let { put("link", it); linkUnit?.let { u -> put("linkUnit", u) } }
            put("kind", kind.name)
            name?.let { put("name", it) }
            times?.let { t -> put("times", JSONArray().apply { t.forEach { put(it.toJson()) } }) }
            message?.let { put("message", it) }
            snooze?.let { put("snooze", JSONArray(it)) }
            armed?.let { put("armed", it) }
            timerSecs?.let { put("timerSecs", it) }
            presets?.let { put("presets", JSONArray(it)) }
            stopwatch?.let { put("stopwatch", it) }
            text?.let { put("text", it) }
            alarms?.let { put("alarms", it) }
            sound?.let { put("sound", it) }
        }.toString()

        companion object {
            fun parse(text: String?): Edit? = runCatching {
                val o = JSONObject(text ?: return null)
                Edit(
                    uid = o.optString("uid", "").ifBlank { null },
                    kind = Kind.of(o.optString("kind")) ?: return null,
                    name = if (o.has("name")) o.optString("name") else null,
                    times = o.optJSONArray("times")?.let { a -> (0 until a.length()).mapNotNull { Time.from(a.optJSONObject(it)) } },
                    message = if (o.has("message")) o.optString("message") else null,
                    snooze = o.optJSONArray("snooze")?.let { a -> (0 until a.length()).map { a.optInt(it) }.filter { it > 0 } },
                    armed = if (o.has("armed")) o.optBoolean("armed") else null,
                    timerSecs = if (o.has("timerSecs")) o.optLong("timerSecs") else null,
                    presets = o.optJSONArray("presets")?.let { a -> longs(a).filter { it > 0 } },
                    stopwatch = if (o.has("stopwatch")) o.optBoolean("stopwatch") else null,
                    text = if (o.has("text")) o.optString("text") else null,
                    alarms = if (o.has("alarms")) o.optString("alarms") else null,
                    sound = if (o.has("sound")) o.optString("sound") else null,
                    tile = if (o.has("tile")) o.optBoolean("tile") else null,
                    link = if (o.has("link")) o.optString("link").trim().take(200) else null,
                    linkUnit = o.optString("linkUnit").takeIf { it in FamilyCapture.UNITS },
                )
            }.getOrNull()
        }
    }

    /**
     * ONE OF THE PERSON'S METRICS A RUN CAN GO INTO, as eutime's picker lists
     * it ([OP_METRICS]): its record uid, its name, WHERE IT LIVES ("Home ·
     * page 1", a cabinet's path, "No tile") — the picker's groups, in the
     * order eumeter gives them — and its [type] ([RUN_TYPES]: a duration
     * metric takes the length; a number metric a number of minutes, seconds
     * or hours, the person's choice).
     */
    data class MetricChoice(val uid: String, val name: String, val place: String = "", val type: String = TYPE_DURATION) {
        val number: Boolean get() = type != TYPE_DURATION
        fun toJson(): JSONObject = JSONObject().put("uid", uid).put("name", name).apply {
            if (place.isNotBlank()) put("place", place)
            if (type != TYPE_DURATION) put("type", type)
        }
        companion object {
            fun listJson(rows: List<MetricChoice>): String = JSONObject().put("metrics", JSONArray().apply { rows.forEach { put(it.toJson()) } }).toString()
            fun parseList(text: String?): List<MetricChoice>? = runCatching {
                val a = JSONObject(text ?: return null).optJSONArray("metrics") ?: return null
                (0 until a.length()).mapNotNull { i ->
                    val o = a.optJSONObject(i) ?: return@mapNotNull null
                    MetricChoice(o.optString("uid").ifBlank { return@mapNotNull null }, o.optString("name"), o.optString("place", ""),
                        o.optString("type").takeIf { it in RUN_TYPES } ?: TYPE_DURATION)
                }
            }.getOrNull()
        }
    }

    /**
     * [OP_METRICS]'s arg: list them. Nothing else: the "new" this once took
     * (a metric made at a tap, called "Stopwatch" when the stopwatch had no
     * name) is refused — an older eutime that still asks gets no answer.
     */
    class MetricsAsk {
        fun toJson(): String = JSONObject().put("do", "list").toString()
        override fun equals(other: Any?) = other is MetricsAsk
        override fun hashCode() = 1
        companion object {
            fun parse(text: String?): MetricsAsk? = runCatching {
                if (JSONObject(text ?: "{}").optString("do", "list") == "list") MetricsAsk() else null
            }.getOrNull()
        }
    }

    /** [OP_ENTRY]'s arg: the capture `entry` shape, its metric named (an entry for a tie always names one). */
    fun entryJson(e: FamilyCapture.Entry): String = e.toJson(EuApps.EUTIME.name).toString()

    /** An [OP_ENTRY] arg read back; null unless it is an entry that names its metric. */
    fun parseEntry(text: String?, now: Long = System.currentTimeMillis()): FamilyCapture.Entry? = runCatching {
        FamilyCapture.Entry.parse(JSONObject(text ?: return null), now)?.takeIf { it.metricUid != null }
    }.getOrNull()

    // ── a linked metric's entries, read ([OP_ENTRIES]) and one row changed or deleted ([OP_ROW]) ──

    /** How many rows a page holds at most (the door clips an ask to this). */
    const val PAGE_MAX = 100

    /** [OP_ENTRIES]'s arg: [metric]'s entries older than [before] (ms; null = from the newest), [limit] of them. */
    data class EntriesAsk(val metric: String, val before: Long? = null, val limit: Int = 30) {
        fun toJson(): String = JSONObject().put("metric", metric).put("limit", limit).apply { before?.let { put("before", it) } }.toString()
        companion object {
            fun parse(text: String?): EntriesAsk? = runCatching {
                val o = JSONObject(text ?: return null)
                EntriesAsk(o.optString("metric").ifBlank { return null }, if (o.has("before")) o.optLong("before") else null,
                    o.optInt("limit", 30).coerceIn(1, PAGE_MAX))
            }.getOrNull()
        }
    }

    /**
     * ONE ENTRY OF A LINKED METRIC, as eumeter keeps it: [whole] is a duration
     * metric's seconds or an INTEGER metric's number, [number] a NUMERIC
     * metric's; [own] = eutime wrote it (a run it recorded).
     */
    data class EntryRow(val uid: String, val at: Long, val whole: Long? = null, val number: Double? = null,
                        val tags: List<String> = emptyList(), val note: String = "") {
        val own: Boolean get() = FamilyCapture.wroteEntry(EuApps.EUTIME.name, uid)
        fun toJson(): JSONObject = JSONObject().put("uid", uid).put("at", at).apply {
            whole?.let { put("int", it) }; number?.let { put("num", it) }
            if (tags.isNotEmpty()) put("tags", JSONArray(tags)); if (note.isNotBlank()) put("note", note)
        }
        companion object {
            fun from(o: JSONObject): EntryRow? {
                val uid = o.optString("uid").ifBlank { return null }
                return EntryRow(uid, o.optLong("at"), if (o.has("int")) o.optLong("int") else null,
                    if (o.has("num")) o.optDouble("num").takeIf { !it.isNaN() } else null,
                    o.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty(),
                    o.optString("note", ""))
            }
            /** eumeter's comma-separated tags as words. */
            fun tagsOf(text: String?): List<String> = text?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        }
    }

    /** [OP_ENTRIES]'s answer: the metric's [type] ([RUN_TYPES]) and name now, the rows newest first, and whether older ones remain. */
    data class EntryPage(val metric: String, val name: String, val type: String, val rows: List<EntryRow>, val more: Boolean = false) {
        fun toJson(): String = JSONObject().put("metric", metric).put("name", name).put("type", type).put("more", more)
            .put("rows", JSONArray().apply { rows.forEach { put(it.toJson()) } }).toString()
        companion object {
            fun parse(text: String?): EntryPage? = runCatching {
                val o = JSONObject(text ?: return null)
                val a = o.optJSONArray("rows") ?: return null
                EntryPage(o.optString("metric"), o.optString("name"), o.optString("type").takeIf { it in RUN_TYPES } ?: return null,
                    (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(EntryRow::from) }, o.optBoolean("more", false))
            }.getOrNull()
        }
    }

    /**
     * [OP_ROW]'s arg: ONE ROW of [metric]'s list, changed ([row] set: its
     * value, time, tags and note as they are to be) or deleted ([row] null).
     * The door takes it only when [entry] is an entry of [metric] and
     * [metric] is a live duration or number metric.
     */
    data class RowAct(val metric: String, val entry: String, val row: EntryRow? = null) {
        val delete: Boolean get() = row == null
        fun toJson(): String = JSONObject().put("metric", metric).put("entry", entry).put("do", if (row == null) "delete" else "edit")
            .apply { row?.let { put("row", it.copy(uid = entry).toJson()) } }.toString()
        companion object {
            fun parse(text: String?): RowAct? = runCatching {
                val o = JSONObject(text ?: return null)
                val metric = o.optString("metric").ifBlank { return null }
                val entry = o.optString("entry").ifBlank { return null }
                when (o.optString("do")) {
                    "delete" -> RowAct(metric, entry, null)
                    "edit" -> RowAct(metric, entry, (o.optJSONObject("row")?.let(EntryRow::from) ?: return null).let { r ->
                        // clipped as an entry from eutime always is
                        r.copy(uid = entry, note = r.note.trim().take(300),
                            tags = r.tags.map { it.replace(',', ' ').trim().take(60) }.filter { it.isNotBlank() }.take(30))
                    }.takeIf { it.at > 0 && (it.whole != null || it.number != null) } ?: return null)
                    else -> null
                }
            }.getOrNull()
        }
    }

    enum class Act { START, PAUSE, RESUME, STOP, DISCARD, EXTEND, QUICK;
        companion object { fun of(s: String?): Act? = entries.firstOrNull { it.name.equals(s, ignoreCase = true) } }
    }

    /**
     * One timer act ([OP_TIMER]). [secs]: START's length (null = the timer's own), EXTEND's amount.
     * QUICK is eutime's own word for a one-off ("Start once") on its own engine; eumeter's door refuses it.
     */
    data class TimerAct(val act: Act, val uid: String? = null, val secs: Long? = null, val name: String? = null) {
        fun toJson(): String = JSONObject().apply {
            put("act", act.name); uid?.let { put("uid", it) }; secs?.let { put("secs", it) }; name?.let { put("name", it) }
        }.toString()

        companion object {
            fun parse(text: String?): TimerAct? = runCatching {
                val o = JSONObject(text ?: return null)
                TimerAct(Act.of(o.optString("act")) ?: return null, o.optString("uid", "").ifBlank { null },
                    if (o.has("secs")) o.optLong("secs") else null, o.optString("name", "").ifBlank { null })
            }.getOrNull()
        }
    }

    /** The `{uid, on, index?}` of [OP_ARM]. */
    data class Arm(val uid: String, val on: Boolean, val index: Int? = null) {
        fun toJson(): String = JSONObject().apply { put("uid", uid); put("on", on); index?.let { put("index", it) } }.toString()
        companion object {
            fun parse(text: String?): Arm? = runCatching {
                val o = JSONObject(text ?: return null)
                Arm(o.optString("uid").ifBlank { return null }, o.optBoolean("on"), if (o.has("index")) o.optInt("index") else null)
            }.getOrNull()
        }
    }

    /**
     * ONE ACT ON ONE REMINDER METRIC ([OP_REMINDERS]). [act]:
     *  - "read"    nothing but the page;
     *  - "set"     the whole set, [items] carried onto the record from [base] (what the copy started from), both
     *              eumeter's stored `reminders` array as text, so a change made elsewhere meanwhile is never lost;
     *  - "arm"     the switch of reminder [index] to [on];
     *  - "done"    reminder [index] is done: it leaves the set and its completion is recorded under [entry];
     *  - "answer"  the past ring [entry] was seen to (a repeating reminder stays, only that ring is answered);
     *  - "restore" the done reminder recorded by [entry] comes back;
     *  - "note"    the person's own words on the past ring [entry]: [text].
     * [text] beside an [index] is that reminder's words: the set may have moved, and the act is for THAT reminder.
     */
    data class RemindersAct(
        val uid: String, val act: String = "read", val index: Int? = null, val text: String? = null, val on: Boolean? = null,
        val entry: String? = null, val base: String? = null, val items: String? = null,
    ) {
        fun toJson(): String = JSONObject().apply {
            put("uid", uid); put("do", act)
            index?.let { put("index", it) }; text?.let { put("text", it) }; on?.let { put("on", it) }
            entry?.let { put("entry", it) }; base?.let { put("base", it) }; items?.let { put("items", it) }
        }.toString()

        companion object {
            val ACTS = setOf("read", "set", "arm", "done", "answer", "restore", "note")
            fun parse(text: String?): RemindersAct? = runCatching {
                val o = JSONObject(text ?: return null)
                fun s(k: String) = if (o.has(k) && !o.isNull(k)) o.optString(k) else null
                val a = RemindersAct(o.optString("uid").ifBlank { return null }, o.optString("do", "read"), if (o.has("index")) o.optInt("index") else null,
                    s("text"), if (o.has("on")) o.optBoolean("on") else null, s("entry")?.takeIf { it.isNotBlank() && it.length <= 100 }, s("base"), s("items"))
                a.takeIf {
                    when (it.act) {
                        "read" -> true
                        "set" -> isArray(it.base) && isArray(it.items)
                        "arm" -> it.index != null && it.on != null
                        "done" -> it.index != null && it.entry != null
                        "answer", "restore" -> it.entry != null
                        "note" -> it.entry != null && it.text != null
                        else -> false
                    }
                }
            }.getOrNull()
            private fun isArray(t: String?) = t != null && runCatching { JSONArray(t) }.isSuccess
        }
    }

    /** One past ring of a reminder, as the record keeps it (said in words by ui-core `reminderHappened`): [secs] = how long until it was answered, null = not. */
    data class Happened(val entry: String, val at: Long, val text: String, val secs: Long?, val note: String = "", val restorable: Boolean = false) {
        fun toJson(): JSONObject = JSONObject().put("entry", entry).put("at", at).put("text", text).apply {
            secs?.let { put("secs", it) }; if (note.isNotBlank()) put("note", note); if (restorable) put("back", true)
        }
        companion object {
            fun from(o: JSONObject) = Happened(o.optString("entry"), o.optLong("at"), o.optString("text"), if (o.has("secs")) o.optLong("secs") else null,
                o.optString("note"), o.optBoolean("back", false))
        }
    }

    /** [OP_REMINDERS]'s answer: the metric as it is after the act. [reminders]: eumeter's stored array, as text. [ok] false: the act was not taken ([why]). */
    data class RemindersPage(val uid: String, val name: String, val single: Boolean, val reminders: String, val history: List<Happened>,
                             val ok: Boolean = true, val why: String = "") {
        fun toJson(): String = JSONObject().put("uid", uid).put("name", name).put("single", single).put("reminders", reminders).put("ok", ok).apply {
            if (why.isNotBlank()) put("why", why)
            put("history", JSONArray().apply { history.forEach { put(it.toJson()) } })
        }.toString()

        companion object {
            /** How many past rings a page brings. */
            const val HISTORY = 80
            fun parse(text: String?): RemindersPage? = runCatching {
                val o = JSONObject(text ?: return null)
                if (!o.has("reminders")) return null
                val h = o.optJSONArray("history") ?: JSONArray()
                RemindersPage(o.optString("uid"), o.optString("name"), o.optBoolean("single"), o.optString("reminders", "[]"),
                    (0 until h.length()).mapNotNull { h.optJSONObject(it)?.let(Happened::from) }, o.optBoolean("ok", true), o.optString("why"))
            }.getOrNull()
        }
    }

    /** [OP_REMINDERS]'s answer when there is no such reminder (any more): a page that says so, never silence (which means "no eumeter"). */
    fun remindersGone(uid: String): String = RemindersPage(uid, "", false, "[]", emptyList(), ok = false, why = "gone").toJson()

    /** One alarm ring, for eutime's data page ([OP_ANSWERS]). [outcome]: "off", "missed" or "did-not-ring". */
    data class Answer(val uid: String, val name: String, val at: Long, val outcome: String, val latencySecs: Long?, val snoozes: Int) {
        val answered: Boolean get() = outcome == "off"
        fun toJson(): JSONObject = JSONObject().apply {
            put("uid", uid); put("name", name); put("at", at); put("outcome", outcome)
            latencySecs?.let { put("latency", it) }; put("snoozes", snoozes)
        }
        companion object {
            fun listJson(rows: List<Answer>): String = JSONArray().apply { rows.forEach { put(it.toJson()) } }.toString()
            fun parseList(text: String?): List<Answer> = runCatching {
                val a = JSONArray(text ?: return emptyList())
                (0 until a.length()).mapNotNull { i ->
                    val o = a.optJSONObject(i) ?: return@mapNotNull null
                    Answer(o.optString("uid"), o.optString("name"), o.optLong("at"), o.optString("outcome"),
                        if (o.has("latency")) o.optLong("latency") else null, o.optInt("snoozes", 0))
                }
            }.getOrDefault(emptyList())
        }
    }

    // ── custom ring sounds (SoundStore): the audio goes to the app that rings ──

    /**
     * THE SOUND LIBRARY OF THE APP THAT RINGS ([OP_SOUND], answered by eumeter to
     * eutime alone; NOT in [OPS], which the desktop door also answers). A
     * custom sound is copied into eumeter's own store, never left as a grant
     * eutime holds:
     *
     *  - call `clock-sound` arg `{"do":"list"}` → [KEY_JSON] = [SoundInfo] list:
     *    every sound eumeter keeps, so both pickers show one library.
     *  - call `clock-sound` arg `{"do":"has","ref":"eusound:<hash>.<ext>"}` →
     *    `{"have":bool}`.
     *  - the audio itself STREAMS through a pipe (never a Bundle), as eusafe's
     *    backups do: `content://com.eumeter.eumeter.family/sound/<hash>.<ext>?name=…`
     *    opened "w" hands eumeter a sound (kept only if its bytes hash to the
     *    name), opened "r" reads one of eumeter's (eutime's preview).
     */
    const val OP_SOUND = "clock-sound"

    /** The first path segment of a sound pipe ([soundPath]). */
    const val SOUND_PATH = "sound"

    /** One kept sound, as the picker lists it. */
    data class SoundInfo(val ref: String, val name: String, val size: Long = 0L) {
        fun toJson(): JSONObject = JSONObject().apply { put("ref", ref); put("name", name); if (size > 0) put("size", size) }
        companion object {
            fun listJson(rows: List<SoundInfo>): String = JSONObject().put("sounds", JSONArray().apply { rows.forEach { put(it.toJson()) } }).toString()
            fun parseList(text: String?): List<SoundInfo> = runCatching {
                val a = JSONObject(text ?: return emptyList()).optJSONArray("sounds") ?: return emptyList()
                (0 until a.length()).mapNotNull { i ->
                    val o = a.optJSONObject(i) ?: return@mapNotNull null
                    val ref = o.optString("ref").takeIf { SoundStore.parse(it) != null } ?: return@mapNotNull null
                    SoundInfo(ref, o.optString("name").ifBlank { "Custom sound" }, o.optLong("size", 0L))
                }
            }.getOrDefault(emptyList())
        }
    }

    /** `{"do":"list"}` */
    fun soundListArg(): String = JSONObject().put("do", "list").toString()

    /** `{"do":"has","ref":…}` */
    fun soundHasArg(ref: SoundStore.Ref): String = JSONObject().put("do", "has").put("ref", ref.toString()).toString()

    /** A `clock-sound` ask: ("list", null) or ("has", ref); null when it is neither. */
    fun parseSoundAsk(arg: String?): Pair<String, SoundStore.Ref?>? = runCatching {
        val o = JSONObject(arg ?: return null)
        when (o.optString("do")) {
            "list" -> "list" to null
            "has" -> "has" to (SoundStore.parse(o.optString("ref")) ?: return null)
            else -> null
        }
    }.getOrNull()

    fun haveJson(have: Boolean): String = JSONObject().put("have", have).toString()
    fun parseHave(text: String?): Boolean = runCatching { JSONObject(text ?: return false).optBoolean("have", false) }.getOrDefault(false)

    /** The pipe's path for [ref]: "sound/<hash>.<ext>". */
    fun soundPath(ref: SoundStore.Ref): String = "$SOUND_PATH/${ref.fileName}"

    /** The sound a pipe's path names (its segments, as Android splits them); null for anything else — no other path, no "..", nothing extra. */
    fun soundOfPath(segments: List<String>?): SoundStore.Ref? =
        segments?.takeIf { it.size == 2 && it[0] == SOUND_PATH }?.let { SoundStore.ofFileName(it[1]) }

    /** "<from>..<to>" (an op's window arg). */
    fun window(from: Long, to: Long): String = "$from..$to"

    fun parseWindow(arg: String?): Pair<Long, Long>? =
        arg?.split("..")?.mapNotNull { it.trim().toLongOrNull() }?.takeIf { it.size == 2 && it[0] <= it[1] }?.let { it[0] to it[1] }

    /** A reply bundle's ok flag, as JSON (`{ok, uid?, why?}`). */
    fun okJson(ok: Boolean, uid: String? = null, why: String? = null): String = JSONObject().apply {
        put("ok", ok); uid?.let { put("uid", it) }; why?.let { put("why", it) }
    }.toString()

    data class Ok(val ok: Boolean, val uid: String?, val why: String?)

    fun parseOk(text: String?): Ok? = runCatching {
        val o = JSONObject(text ?: return null)
        Ok(o.optBoolean("ok"), o.optString("uid", "").ifBlank { null }, o.optString("why", "").ifBlank { null })
    }.getOrNull()

    /** Words for a set of times ("Weekdays 07:30", "Once 06:15", "Mon, Thu 18:00"), the same in both apps. */
    fun describe(t: Time): String {
        val days = when {
            t.once -> if (t.date != null) "Once on ${t.date}" else "Once"
            t.days.isEmpty() || t.days.size == 7 -> "Every day"
            t.days == setOf(1, 2, 3, 4, 5) -> "Weekdays"
            t.days == setOf(6, 7) -> "Weekends"
            else -> t.days.sorted().joinToString(", ") { DAY_WORDS[it - 1] }
        }
        // the clock hidden (HiddenClock): a list says which days, never at what time (an editor's own field still shows it)
        return if (HiddenClock.hidden) days else "$days ${t.hhmm}"
    }

    private val DAY_WORDS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    private fun longs(a: JSONArray?): List<Long> = a?.let { (0 until it.length()).map { i -> it.optLong(i) } } ?: emptyList()
}
